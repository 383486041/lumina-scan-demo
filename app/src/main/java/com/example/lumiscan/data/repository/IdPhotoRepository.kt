package com.example.lumiscan.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import androidx.room.withTransaction
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.example.lumiscan.core.manager.OSSManager
import com.example.lumiscan.core.util.BitmapUtil
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.local.database.AppDatabase
import com.example.lumiscan.data.local.database.entity.DocumentEntity
import com.example.lumiscan.data.local.database.entity.PageEntity
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.dto.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.LinkedHashMap
import java.util.Locale
import java.util.TimeZone
import retrofit2.Response

data class ExportPhotoResult(
    val idPhoto: IdPhoto,
    val exportResponse: ExportResponse
)

/**
 * 证件照数据仓库
 * 封装所有证件照相关的API调用
 */
class IdPhotoRepository(private val context: Context) {

    companion object {
        private const val TAG = "IdPhotoRepository"
        private const val PREFS_NAME = "id_photo_prefs"
        private const val KEY_SAVED_IDS = "saved_id_photo_ids"
        private const val KEY_GALLERY_MIGRATED = "gallery_migrated"
        private const val KEY_CUSTOM_NAMES = "id_photo_custom_names"
        private const val KEY_LOCAL_PROCESSED_OVERRIDES = "id_photo_local_processed_overrides"
        private const val KEY_ID_PHOTO_DETAIL_CACHE = "id_photo_detail_cache"
        private const val KEY_AI_INVOKED_PHOTO_IDS = "ai_invoked_photo_ids"
        private const val KEY_EDIT_PREVIEW_MODES = "id_photo_edit_preview_modes"
        private const val ID_PHOTO_DOC_PREFIX = "id_photo_"
        private const val ID_PHOTO_DETAIL_CACHE_MAX_SIZE = 30
        private const val ID_PHOTO_DETAIL_CACHE_TTL_MS = 30 * 60 * 1000L
        private const val ID_PHOTO_SOURCE_UPLOAD_TARGET_BYTES = 9500L * 1024L
        private const val ID_PHOTO_SOURCE_UPLOAD_MAX_DIMENSION = 4096
        private const val ID_PHOTO_SOURCE_UPLOAD_MIN_QUALITY = 35
        private const val ID_PHOTO_SOURCE_UPLOAD_MAX_QUALITY = 92
        private const val ID_PHOTO_SOURCE_UPLOAD_SCALE_FACTOR = 0.85f
        private const val ID_PHOTO_SOURCE_UPLOAD_MAX_SCALE_ATTEMPTS = 5

        @Volatile
        private var instance: IdPhotoRepository? = null

        fun getInstance(context: Context): IdPhotoRepository {
            return instance ?: synchronized(this) {
                instance ?: IdPhotoRepository(context.applicationContext).also { instance = it }
            }
        }
    }

    private val appContext = context.applicationContext
    private val idPhotoApi by lazy { RetrofitClient.getInstance().idPhotoApi }
    private val documentApi by lazy { RetrofitClient.getInstance().documentApi }
    private val ossManager by lazy { OSSManager.getInstance(appContext) }
    private val appDatabase by lazy { AppDatabase.getDatabase(appContext) }
    private val documentDao by lazy { appDatabase.documentDao() }
    private val pageDao by lazy { appDatabase.pageDao() }
    private val documentFormatsDao by lazy { appDatabase.documentFormatsDao() }

    // 当前处理中的证件照
    private var currentIdPhoto: IdPhoto? = null
    private val detailCacheLock = Any()
    private val memoryDetailCache = LinkedHashMap<Int, CachedIdPhotoDetail>(
        ID_PHOTO_DETAIL_CACHE_MAX_SIZE + 1,
        0.75f,
        true
    )

    private data class CachedIdPhotoDetail(
        val idPhoto: IdPhoto,
        val cachedAt: Long
    )

    enum class EditPreviewMode {
        AI,
        MATTING
    }

    // ===== 合并工具方法 =====

    /**
     * 将服务端返回的部分 IdPhoto 数据合并到当前缓存中
     * 服务端部分接口只返回变化的字段，其余字段需要从 current 中保留
     */
    private fun mergeIdPhoto(
        current: IdPhoto?,
        response: IdPhoto,
        fallbackId: Int
    ): IdPhoto {
        if (current == null || current.id != fallbackId) {
            return sanitizeIdPhotoUrls(
                response.copy(id = if (response.id != 0) response.id else fallbackId)
            )
        }
        val resolvedId = if (response.id != 0) response.id else fallbackId
        val hasNewProcessed = !response.processedUrl.isNullOrBlank()
        return sanitizeIdPhotoUrls(
            IdPhoto(
            id = resolvedId,
            userId = response.userId ?: current.userId,
            specId = response.specId ?: current.specId,
            title = response.title ?: current.title,
            originalUrl = response.originalUrl.takeUnless { it.isNullOrBlank() } ?: current.originalUrl,
            processedUrl = response.processedUrl.takeUnless { it.isNullOrBlank() } ?: current.processedUrl,
            mattingUrl = response.mattingUrl.takeUnless { it.isNullOrBlank() } ?: current.mattingUrl,
            backgroundColor = response.backgroundColor.takeUnless { it.isNullOrBlank() } ?: current.backgroundColor,
            beautyParams = response.beautyParams ?: current.beautyParams,
            clothesId = response.clothesId ?: current.clothesId,
            clothesUrl = response.clothesUrl.takeUnless { it.isNullOrBlank() }
                ?: current.clothesUrl,
            exportUrls = response.exportUrls ?: current.exportUrls,
            currentStep = response.currentStep ?: current.currentStep,
            status = if (hasNewProcessed) 1 else if (response.status != 0) response.status else current.status,
            errorMessage = response.errorMessage ?: current.errorMessage,
            folderId = response.folderId ?: current.folderId,
            isFavorite = if (response.isFavorite != 0) response.isFavorite else current.isFavorite,
            metadata = response.metadata ?: current.metadata,
            createdAt = response.createdAt ?: current.createdAt,
            updatedAt = response.updatedAt ?: current.updatedAt,
            spec = response.spec ?: current.spec,
            clothes = response.clothes ?: current.clothes
        )
        )
    }

    /**
     * 清理 URL：本地持久化只存稳定主路径，避免复用带签名 query 的临时链接
     */
    private fun sanitizeUrlForStorage(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val trimmed = url.trim()
        val sanitized = trimmed.substringBefore("?").trim()
        return sanitized.takeIf { it.isNotBlank() }
    }

    private fun sanitizeExportUrls(urls: ExportUrls?): ExportUrls? {
        if (urls == null) return null
        val sanitized = ExportUrls(
            standard = sanitizeUrlForStorage(urls.standard),
            hd = sanitizeUrlForStorage(urls.hd),
            fourK = sanitizeUrlForStorage(urls.fourK),
            layout = sanitizeUrlForStorage(urls.layout)
        )
        return if (
            sanitized.standard == null &&
            sanitized.hd == null &&
            sanitized.fourK == null &&
            sanitized.layout == null
        ) {
            null
        } else {
            sanitized
        }
    }

    fun sanitizeIdPhotoUrls(idPhoto: IdPhoto): IdPhoto {
        return idPhoto.copy(
            originalUrl = sanitizeUrlForStorage(idPhoto.originalUrl),
            processedUrl = sanitizeUrlForStorage(idPhoto.processedUrl),
            mattingUrl = sanitizeUrlForStorage(idPhoto.mattingUrl),
            clothesUrl = sanitizeUrlForStorage(idPhoto.clothesUrl),
            exportUrls = sanitizeExportUrls(idPhoto.exportUrls)
        )
    }

    suspend fun getCachedIdPhoto(idPhotoId: Int): IdPhoto? = withContext(Dispatchers.IO) {
        getCachedIdPhotoInternal(idPhotoId)
    }

    private fun getCachedIdPhotoInternal(idPhotoId: Int): IdPhoto? {
        if (idPhotoId <= 0) return null
        val now = System.currentTimeMillis()

        currentIdPhoto?.takeIf { it.id == idPhotoId }?.let { cached ->
            val normalized = applyLocalProcessedOverride(sanitizeIdPhotoUrls(cached))
            putDetailCacheToMemory(normalized, now)
            return normalized
        }

        synchronized(detailCacheLock) {
            val memoryEntry = memoryDetailCache[idPhotoId]
            if (memoryEntry != null) {
                if (now - memoryEntry.cachedAt <= ID_PHOTO_DETAIL_CACHE_TTL_MS) {
                    return applyLocalProcessedOverride(memoryEntry.idPhoto)
                }
                memoryDetailCache.remove(idPhotoId)
            }
        }

        val cacheMap = getIdPhotoDetailCacheMap()
        val key = idPhotoId.toString()
        val diskEntry = cacheMap[key] ?: return null
        if (now - diskEntry.cachedAt > ID_PHOTO_DETAIL_CACHE_TTL_MS) {
            cacheMap.remove(key)
            saveIdPhotoDetailCacheMap(cacheMap)
            return null
        }
        putDetailCacheToMemory(diskEntry.idPhoto, diskEntry.cachedAt)
        return applyLocalProcessedOverride(diskEntry.idPhoto)
    }

    private fun putDetailCacheToMemory(idPhoto: IdPhoto, cachedAt: Long = System.currentTimeMillis()) {
        val id = idPhoto.id
        if (id <= 0) return
        synchronized(detailCacheLock) {
            memoryDetailCache[id] = CachedIdPhotoDetail(
                idPhoto = sanitizeIdPhotoUrls(idPhoto),
                cachedAt = cachedAt
            )
            trimMemoryDetailCacheLocked()
        }
    }

    private fun trimMemoryDetailCacheLocked() {
        while (memoryDetailCache.size > ID_PHOTO_DETAIL_CACHE_MAX_SIZE) {
            val iterator = memoryDetailCache.entries.iterator()
            if (iterator.hasNext()) {
                iterator.next()
                iterator.remove()
            } else {
                break
            }
        }
    }

    private fun cacheIdPhotoDetail(idPhoto: IdPhoto, persistDisk: Boolean) {
        val normalized = sanitizeIdPhotoUrls(idPhoto)
        val id = normalized.id
        if (id <= 0) return

        val now = System.currentTimeMillis()
        putDetailCacheToMemory(normalized, now)
        if (!persistDisk) return

        val cacheMap = getIdPhotoDetailCacheMap()
        cacheMap[id.toString()] = CachedIdPhotoDetail(
            idPhoto = normalized,
            cachedAt = now
        )
        trimIdPhotoDetailCacheMap(cacheMap, now)
        saveIdPhotoDetailCacheMap(cacheMap)
    }

    private fun trimIdPhotoDetailCacheMap(
        cacheMap: MutableMap<String, CachedIdPhotoDetail>,
        now: Long
    ) {
        val iterator = cacheMap.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (now - entry.value.cachedAt > ID_PHOTO_DETAIL_CACHE_TTL_MS) {
                iterator.remove()
            }
        }

        if (cacheMap.size <= ID_PHOTO_DETAIL_CACHE_MAX_SIZE) return
        val keepKeys = cacheMap.entries
            .sortedByDescending { it.value.cachedAt }
            .take(ID_PHOTO_DETAIL_CACHE_MAX_SIZE)
            .map { it.key }
            .toSet()
        val trimIterator = cacheMap.entries.iterator()
        while (trimIterator.hasNext()) {
            val key = trimIterator.next().key
            if (!keepKeys.contains(key)) {
                trimIterator.remove()
            }
        }
    }

    private fun removeIdPhotoDetailCache(idPhotoId: Int) {
        if (idPhotoId <= 0) return
        synchronized(detailCacheLock) {
            memoryDetailCache.remove(idPhotoId)
        }
        val cacheMap = getIdPhotoDetailCacheMap()
        if (cacheMap.remove(idPhotoId.toString()) != null) {
            saveIdPhotoDetailCacheMap(cacheMap)
        }
    }

    private fun migrateIdPhotoDetailCacheAfterIdChange(
        oldIdPhotoId: Int,
        newIdPhotoId: Int,
        latestIdPhoto: IdPhoto?
    ) {
        if (oldIdPhotoId <= 0 || newIdPhotoId <= 0 || oldIdPhotoId == newIdPhotoId) return
        val now = System.currentTimeMillis()

        synchronized(detailCacheLock) {
            val oldEntry = memoryDetailCache.remove(oldIdPhotoId)
            val migratedPhoto = sanitizeIdPhotoUrls(
                (latestIdPhoto ?: oldEntry?.idPhoto)?.copy(id = newIdPhotoId) ?: return@synchronized
            )
            memoryDetailCache[newIdPhotoId] = CachedIdPhotoDetail(
                idPhoto = migratedPhoto,
                cachedAt = now
            )
            trimMemoryDetailCacheLocked()
        }

        val cacheMap = getIdPhotoDetailCacheMap()
        val oldKey = oldIdPhotoId.toString()
        val newKey = newIdPhotoId.toString()
        val sourcePhoto = latestIdPhoto ?: cacheMap[oldKey]?.idPhoto ?: return
        val migratedPhoto = sanitizeIdPhotoUrls(sourcePhoto.copy(id = newIdPhotoId))
        cacheMap.remove(oldKey)
        cacheMap[newKey] = CachedIdPhotoDetail(
            idPhoto = migratedPhoto,
            cachedAt = now
        )
        trimIdPhotoDetailCacheMap(cacheMap, now)
        saveIdPhotoDetailCacheMap(cacheMap)
    }

    private fun getIdPhotoDetailCacheMap(): MutableMap<String, CachedIdPhotoDetail> {
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val json = prefs.getString(KEY_ID_PHOTO_DETAIL_CACHE, null) ?: return mutableMapOf()
        return try {
            val type = object : TypeToken<Map<String, CachedIdPhotoDetail>>() {}.type
            val rawMap = Gson().fromJson<Map<String, CachedIdPhotoDetail>>(json, type) ?: emptyMap()
            val now = System.currentTimeMillis()
            val sanitizedMap = rawMap.mapNotNull { (key, value) ->
                val normalizedPhoto = value.idPhoto.let { sanitizeIdPhotoUrls(it) }
                if (normalizedPhoto.id <= 0) {
                    null
                } else if (now - value.cachedAt > ID_PHOTO_DETAIL_CACHE_TTL_MS) {
                    null
                } else {
                    key to CachedIdPhotoDetail(
                        idPhoto = normalizedPhoto,
                        cachedAt = value.cachedAt
                    )
                }
            }.toMap().toMutableMap()
            trimIdPhotoDetailCacheMap(sanitizedMap, now)
            if (sanitizedMap.size != rawMap.size) {
                saveIdPhotoDetailCacheMap(sanitizedMap)
            }
            sanitizedMap
        } catch (e: Exception) {
            Log.w(TAG, "Parse id photo detail cache failed", e)
            mutableMapOf()
        }
    }

    private fun saveIdPhotoDetailCacheMap(cacheMap: Map<String, CachedIdPhotoDetail>) {
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_ID_PHOTO_DETAIL_CACHE, Gson().toJson(cacheMap)).apply()
    }

    private suspend fun persistCurrentIdPhoto(
        idPhoto: IdPhoto,
        previousIdHint: Int? = null
    ): IdPhoto {
        val normalized = sanitizeIdPhotoUrls(idPhoto)
        val oldId = previousIdHint?.takeIf { it > 0 }
        currentIdPhoto = normalized
        cacheIdPhotoDetail(normalized, persistDisk = true)
        if (oldId != null && oldId != normalized.id) {
            syncRecentDocumentAfterIdChange(oldId, normalized.id, normalized)
        }
        runCatching { upsertIdPhotoRecentDocument(normalized) }
            .onFailure { e ->
                Log.w(TAG, "Persist id_photo recent document failed: id=${normalized.id}", e)
            }
        return normalized
    }

    private fun prepareIdPhotoSourceForUpload(sourcePath: String): Result<File> {
        val sourceFile = File(sourcePath)
        if (!sourceFile.exists() || !sourceFile.isFile) {
            return Result.failure(Exception("图片文件不存在"))
        }

        val sourceSize = sourceFile.length()
        if (sourceSize <= ID_PHOTO_SOURCE_UPLOAD_TARGET_BYTES) {
            return Result.success(sourceFile)
        }

        Log.d(
            TAG,
            "Source image exceeds AI limit, compress before upload: size=$sourceSize, path=${sourceFile.absolutePath}"
        )

        val compressedFile = compressIdPhotoSourceFile(sourceFile)
            ?: return Result.failure(Exception("原图压缩失败，请重新选择清晰的人像照片"))

        if (compressedFile.length() <= 0L || compressedFile.length() > ID_PHOTO_SOURCE_UPLOAD_TARGET_BYTES) {
            compressedFile.delete()
            return Result.failure(Exception("原图压缩后仍超过接口限制，请重新选择图片"))
        }

        Log.d(
            TAG,
            "Source image compressed for upload: from=$sourceSize, to=${compressedFile.length()}, path=${compressedFile.absolutePath}"
        )
        return Result.success(compressedFile)
    }

    private fun compressIdPhotoSourceFile(sourceFile: File): File? {
        val baseBitmap = BitmapUtil.loadFromFile(
            filePath = sourceFile.absolutePath,
            maxWidth = ID_PHOTO_SOURCE_UPLOAD_MAX_DIMENSION,
            maxHeight = ID_PHOTO_SOURCE_UPLOAD_MAX_DIMENSION
        ) ?: return null

        var workingBitmap: Bitmap? = applyUploadExifOrientation(sourceFile, baseBitmap)
        if (workingBitmap !== baseBitmap) {
            baseBitmap.recycle()
        }

        val outputDir = File(appContext.cacheDir, "id_photo_upload").apply {
            if (!exists()) {
                mkdirs()
            }
        }
        val outputFile = File(outputDir, "id_photo_source_${System.currentTimeMillis()}.jpg")

        try {
            repeat(ID_PHOTO_SOURCE_UPLOAD_MAX_SCALE_ATTEMPTS) { attempt ->
                val bitmap = workingBitmap ?: return null
                val compressedBytes = compressBitmapToMaxBytes(bitmap, ID_PHOTO_SOURCE_UPLOAD_TARGET_BYTES)
                if (compressedBytes != null) {
                    FileOutputStream(outputFile).use { output ->
                        output.write(compressedBytes)
                        output.flush()
                    }
                    return outputFile
                }

                if (attempt == ID_PHOTO_SOURCE_UPLOAD_MAX_SCALE_ATTEMPTS - 1) {
                    return null
                }

                val scaledBitmap = scaleBitmapForUpload(bitmap, ID_PHOTO_SOURCE_UPLOAD_SCALE_FACTOR)
                    ?: return null
                if (scaledBitmap !== bitmap) {
                    bitmap.recycle()
                }
                workingBitmap = scaledBitmap
            }
        } catch (e: Exception) {
            Log.e(TAG, "Compress id photo source failed", e)
            outputFile.delete()
            return null
        } finally {
            workingBitmap?.recycle()
        }
        return null
    }

    private fun applyUploadExifOrientation(sourceFile: File, bitmap: Bitmap): Bitmap {
        return try {
            val exif = ExifInterface(sourceFile.absolutePath)
            val orientation = exif.getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
            val rotation = when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
            if (rotation == 0f) bitmap else BitmapUtil.rotateBitmap(bitmap, rotation)
        } catch (e: Exception) {
            Log.w(TAG, "Read upload image exif failed: ${sourceFile.absolutePath}", e)
            bitmap
        }
    }

    private fun compressBitmapToMaxBytes(bitmap: Bitmap, maxBytes: Long): ByteArray? {
        var low = ID_PHOTO_SOURCE_UPLOAD_MIN_QUALITY
        var high = ID_PHOTO_SOURCE_UPLOAD_MAX_QUALITY
        var bestBytes: ByteArray? = null

        while (low <= high) {
            val quality = (low + high) / 2
            val bytes = bitmap.toJpegBytes(quality)
            if (bytes.size.toLong() <= maxBytes) {
                bestBytes = bytes
                low = quality + 1
            } else {
                high = quality - 1
            }
        }

        return bestBytes
    }

    private fun scaleBitmapForUpload(bitmap: Bitmap, scaleFactor: Float): Bitmap? {
        val targetWidth = (bitmap.width * scaleFactor).toInt().coerceAtLeast(1)
        val targetHeight = (bitmap.height * scaleFactor).toInt().coerceAtLeast(1)
        if (targetWidth == bitmap.width && targetHeight == bitmap.height) {
            return null
        }
        return Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true)
    }

    private fun Bitmap.toJpegBytes(quality: Int): ByteArray {
        val output = ByteArrayOutputStream()
        compress(Bitmap.CompressFormat.JPEG, quality, output)
        return output.toByteArray()
    }

    // ===== 核心 API 方法 =====

    /**
     * 创建证件照（上传原图 + 创建记录）
     * @param imagePath 本地图片路径
     * @param specId 规格ID（可选）
     * @param title 标题（可选）
     * @param folderId 所属证件夹ID（可选）
     * @param progressCallback 上传进度回调
     * @return 创建的证件照记录
     */
    suspend fun createIdPhoto(
        imagePath: String,
        specId: Int? = null,
        title: String? = null,
        folderId: Int? = null,
        progressCallback: ((Int) -> Unit)? = null
    ): Result<IdPhoto> = withContext(Dispatchers.IO) {
        try {
            val token = getAuthHeader()
            if (token == null) {
                return@withContext Result.failure(IdPhotoException.AuthError())
            }

            val uploadSourceFile = prepareIdPhotoSourceForUpload(imagePath).getOrElse { error ->
                Log.e(TAG, "Prepare id photo source failed", error)
                return@withContext Result.failure(
                    IdPhotoException.UploadError(error.message ?: "图片压缩失败")
                )
            }

            // 1. 上传图片到OSS
            Log.d(TAG, "Uploading image to OSS: ${uploadSourceFile.absolutePath}")
            val uploadResult = try {
                ossManager.uploadFile(
                    localFilePath = uploadSourceFile.absolutePath,
                    fileType = "idphoto",
                    progressCallback = progressCallback
                )
            } finally {
                if (uploadSourceFile.absolutePath != File(imagePath).absolutePath) {
                    uploadSourceFile.delete()
                }
            }

            if (uploadResult.isFailure) {
                val error = uploadResult.exceptionOrNull()
                Log.e(TAG, "OSS upload failed", error)
                return@withContext Result.failure(
                    IdPhotoException.UploadError(error?.message ?: "图片上传失败")
                )
            }

            val imageUrl = uploadResult.getOrThrow()
            Log.d(TAG, "Image uploaded successfully: $imageUrl")

            // 2. 调用创建API
            val request = CreateIdPhotoRequest(
                originalUrl = imageUrl,
                specId = specId,
                title = title,
                folderId = folderId
            )

            val response = idPhotoApi.createIdPhoto(token, request)

            if (response.isSuccessful && response.body()?.code == 0) {
                val idPhoto = response.body()?.data
                if (idPhoto != null) {
                    val persisted = persistCurrentIdPhoto(idPhoto)
                    persisted.processedUrl?.let { saveLocalProcessedOverride(persisted.id, it) }
                    Log.d(TAG, "ID photo created: id=${persisted.id}, status=${persisted.status}")
                    Result.success(persisted)
                } else {
                    Result.failure(IdPhotoException.ProcessingError("创建失败：数据为空"))
                }
            } else {
                val errorMsg = response.body()?.message ?: "创建证件照失败"
                Log.e(TAG, "Create API failed: $errorMsg")
                Result.failure(handleApiError(response.body()?.code?.takeIf { it != 0 } ?: response.code(), errorMsg))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Create ID photo exception", e)
            Result.failure(IdPhotoException.NetworkError(e.message))
        }
    }

    /**
     * 执行抠图
     * 服务端返回 {"mattingUrl": "..."} 格式
     */
    suspend fun matting(idPhotoId: Int): Result<IdPhoto> = withContext(Dispatchers.IO) {
        try {
            val token = getAuthHeader()
                ?: return@withContext Result.failure(IdPhotoException.AuthError())

            val response = idPhotoApi.matting(token, idPhotoId)

            if (response.isSuccessful && response.body()?.code == 0) {
                val mattingResponse = response.body()?.data
                if (mattingResponse != null && mattingResponse.mattingUrl.isNotBlank()) {
                    val current = currentIdPhoto
                    val updatedIdPhoto = if (current != null && current.id == idPhotoId) {
                        current.copy(
                            mattingUrl = mattingResponse.mattingUrl,
                            currentStep = "matting",
                            status = 1
                        )
                    } else {
                        IdPhoto(
                            id = idPhotoId,
                            mattingUrl = mattingResponse.mattingUrl,
                            currentStep = "matting",
                            status = 1
                        )
                    }
                    val persisted = persistCurrentIdPhoto(updatedIdPhoto, previousIdHint = idPhotoId)
                    Log.d(TAG, "Matting completed: mattingUrl=${persisted.mattingUrl}")
                    Result.success(persisted)
                } else {
                    Result.failure(IdPhotoException.ProcessingError("抠图失败：数据为空"))
                }
            } else {
                Result.failure(handleApiError(
                    response.body()?.code?.takeIf { it != 0 } ?: response.code(),
                    response.body()?.message ?: "抠图失败"
                ))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Matting exception", e)
            Result.failure(IdPhotoException.NetworkError(e.message))
        }
    }

    /**
     * 通用人像抠图（传入自定义图片 URL）
     * 返回透明 PNG 的结果图 URL
     */
    suspend fun imageMattingByUrl(imageUrl: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            val token = getAuthHeader()
                ?: return@withContext Result.failure(IdPhotoException.AuthError())

            val request = ImageMattingRequest(imageUrl = imageUrl)
            val response = idPhotoApi.imageMattingByUrl(token, request)

            if (response.isSuccessful && response.body()?.code == 0) {
                val resultImageUrl = response.body()?.data?.imageUrl
                if (!resultImageUrl.isNullOrBlank()) {
                    Log.d(TAG, "Image segment-hd completed: imageUrl=$resultImageUrl")
                    Result.success(resultImageUrl)
                } else {
                    Result.failure(IdPhotoException.ProcessingError("通用抠图失败：数据为空"))
                }
            } else {
                Result.failure(handleApiError(
                    response.body()?.code?.takeIf { it != 0 } ?: response.code(),
                    response.body()?.message ?: "通用抠图失败"
                ))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Image matting by URL exception", e)
            Result.failure(IdPhotoException.NetworkError(e.message))
        }
    }

    /**
     * 将客户端抠图结果回写到服务端，确保后续导出文档可复用 matting_url
     */
    suspend fun syncMattingUrl(idPhotoId: Int, mattingUrl: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            if (idPhotoId <= 0 || mattingUrl.isBlank()) {
                return@withContext Result.failure(IdPhotoException.ProcessingError("回写抠图失败：参数无效"))
            }
            val stableMattingUrl = sanitizeUrlForStorage(mattingUrl) ?: mattingUrl

            val token = getAuthHeader()
                ?: return@withContext Result.failure(IdPhotoException.AuthError())

            val request = SyncMattingRequest(mattingUrl = stableMattingUrl)
            val response = idPhotoApi.syncMatting(token, idPhotoId, request)

            if (response.isSuccessful && response.body()?.code == 0) {
                val returnedUrl = response.body()?.data?.mattingUrl
                val finalUrl = sanitizeUrlForStorage(returnedUrl)
                    ?: sanitizeUrlForStorage(stableMattingUrl)
                    ?: return@withContext Result.failure(IdPhotoException.ProcessingError("回写抠图失败：URL为空"))

                val current = currentIdPhoto
                if (current != null && current.id == idPhotoId) {
                    val updated = current.copy(mattingUrl = finalUrl)
                    currentIdPhoto = updated
                    cacheIdPhotoDetail(updated, persistDisk = true)
                } else {
                    updateCachedMattingUrl(idPhotoId, finalUrl)
                }
                Result.success(finalUrl)
            } else {
                Result.failure(handleApiError(
                    response.body()?.code?.takeIf { it != 0 } ?: response.code(),
                    response.body()?.message ?: "回写抠图失败"
                ))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Sync matting url exception", e)
            Result.failure(IdPhotoException.NetworkError(e.message))
        }
    }

    /**
     * 更新处理后的图片URL（客户端上传模式）
     * 客户端本地合成图片后上传OSS，再通过此接口将URL同步到服务端
     *
     * @param idPhotoId 证件照ID
     * @param processedUrl 已上传到OSS的合成图URL
     * @param backgroundColor 背景色（仅用于更新本地缓存，服务端不需要）
     */
    suspend fun updateProcessedUrl(
        idPhotoId: Int,
        processedUrl: String,
        backgroundColor: String? = null
    ): Result<IdPhoto> = withContext(Dispatchers.IO) {
        try {
            val token = getAuthHeader()
                ?: return@withContext Result.failure(IdPhotoException.AuthError())

            val request = UpdateProcessedUrlRequest(
                processedUrl = processedUrl,
                backgroundColor = backgroundColor
            )
            val response = idPhotoApi.updateProcessedUrl(token, idPhotoId, request)

            if (response.isSuccessful && response.body()?.code == 0) {
                val signedUrl = response.body()?.data?.processedUrl ?: processedUrl
                val current = currentIdPhoto?.takeIf { it.id == idPhotoId }
                    ?: IdPhoto(id = idPhotoId)
                val updatedIdPhoto = current.copy(
                    processedUrl = signedUrl,
                    backgroundColor = backgroundColor ?: current.backgroundColor,
                    currentStep = "background"
                )
                val persisted = persistCurrentIdPhoto(updatedIdPhoto, previousIdHint = idPhotoId)
                saveLocalProcessedOverride(persisted.id, signedUrl)
                Log.d(TAG, "Processed URL updated for photo $idPhotoId")
                Result.success(persisted)
            } else {
                Result.failure(handleApiError(
                    response.body()?.code?.takeIf { it != 0 } ?: response.code(),
                    response.body()?.message ?: "更新处理图片失败"
                ))
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Update processed url exception", e)
            Result.failure(IdPhotoException.NetworkError(e.message))
        }
    }

    /**
     * 上传客户端本地合成图并更新 processed_url
     * @param idPhotoId 证件照ID
     * @param backgroundColor 最终背景色（用于更新本地缓存）
     * @param processedLocalPath 本地合成图路径
     */
    suspend fun uploadAndUpdateProcessedUrl(
        idPhotoId: Int,
        backgroundColor: String,
        processedLocalPath: String
    ): Result<IdPhoto> = withContext(Dispatchers.IO) {
        try {
            val localFile = File(processedLocalPath)
            if (!localFile.exists() || !localFile.isFile) {
                return@withContext Result.failure(
                    IdPhotoException.ProcessingError("上传失败：本地合成文件不存在")
                )
            }

            val objectKey = "id_photo_processed/$idPhotoId/${System.currentTimeMillis()}_client_bg.jpg"
            val uploadResult = ossManager.uploadFileWithObjectKey(
                localFilePath = processedLocalPath,
                objectKey = objectKey
            )
            if (uploadResult.isFailure) {
                return@withContext Result.failure(
                    IdPhotoException.UploadError(uploadResult.exceptionOrNull()?.message ?: "合成图上传失败")
                )
            }

            val uploadedUrl = uploadResult.getOrThrow()
            updateProcessedUrl(
                idPhotoId = idPhotoId,
                processedUrl = uploadedUrl,
                backgroundColor = backgroundColor
            )
        } catch (e: Exception) {
            Log.e(TAG, "Upload and update processed url exception", e)
            Result.failure(IdPhotoException.NetworkError(e.message))
        }
    }

    /**
     * 应用美颜
     * @param idPhotoId 证件照ID
     * @param params 美颜参数
     */
    suspend fun applyBeauty(
        idPhotoId: Int,
        params: BeautyParams
    ): Result<IdPhoto> = withContext(Dispatchers.IO) {
        try {
            val token = getAuthHeader()
                ?: return@withContext Result.failure(IdPhotoException.AuthError())

            val request = ApplyBeautyRequest(
                smoothing = params.smoothing,
                whitening = params.whitening,
                acneRemoval = params.acneRemoval,
                darkCircle = params.darkCircle,
                sharpening = params.sharpening,
                makeup = params.makeup
            )
            val response = idPhotoApi.applyBeauty(token, idPhotoId, request)

            if (response.isSuccessful && response.body()?.code == 0) {
                val responseData = response.body()?.data
                if (responseData != null) {
                    val merged = mergeIdPhoto(currentIdPhoto, responseData, idPhotoId)
                    val updatedIdPhoto = merged.copy(
                        beautyParams = params,
                        currentStep = "beauty"
                    )
                    val persisted = persistCurrentIdPhoto(updatedIdPhoto, previousIdHint = idPhotoId)
                    Log.d(TAG, "Beauty applied: smoothing=${params.smoothing}, whitening=${params.whitening}, sharpening=${params.sharpening}")
                    Result.success(persisted)
                } else {
                    Result.failure(IdPhotoException.ProcessingError("美颜处理失败：数据为空"))
                }
            } else {
                Result.failure(handleApiError(
                    response.body()?.code?.takeIf { it != 0 } ?: response.code(),
                    response.body()?.message ?: "美颜处理失败"
                ))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Apply beauty exception", e)
            Result.failure(IdPhotoException.NetworkError(e.message))
        }
    }

    /**
     * AI换装
     * @param idPhotoId 证件照ID
     * @param clothesId 换装模板ID
     */
    suspend fun changeClothes(
        idPhotoId: Int,
        clothesId: Int
    ): Result<IdPhoto> = withContext(Dispatchers.IO) {
        try {
            val token = getAuthHeader()
                ?: return@withContext Result.failure(IdPhotoException.AuthError())

            val request = ChangeClothesRequest(clothesId = clothesId)
            val response = idPhotoApi.changeClothes(token, idPhotoId, request)

            if (response.isSuccessful && response.body()?.code == 0) {
                val responseData = response.body()?.data
                if (responseData != null) {
                    val current = currentIdPhoto
                    val resolvedId = if (responseData.id != 0) responseData.id else idPhotoId
                    // 服务端可能将换装结果放在 processedUrl 而不是 clothesUrl
                    val effectiveClothesUrl = responseData.clothesUrl
                        ?: responseData.processedUrl
                        ?: current?.clothesUrl
                    val merged = mergeIdPhoto(current, responseData, idPhotoId)
                    val updatedIdPhoto = merged.copy(
                        id = resolvedId,
                        clothesId = responseData.clothesId ?: clothesId,
                        clothesUrl = effectiveClothesUrl,
                        currentStep = "clothes"
                    )
                    val persisted = persistCurrentIdPhoto(updatedIdPhoto, previousIdHint = idPhotoId)
                    persisted.processedUrl?.let { saveLocalProcessedOverride(persisted.id, it) }
                    Log.d(TAG, "Clothes changed to clothesId=$clothesId, clothesUrl=$effectiveClothesUrl")
                    Result.success(persisted)
                } else {
                    Result.failure(IdPhotoException.ProcessingError("换装失败：数据为空"))
                }
            } else {
                Result.failure(handleApiError(
                    response.body()?.code?.takeIf { it != 0 } ?: response.code(),
                    response.body()?.message ?: "换装失败"
                ))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Change clothes exception", e)
            Result.failure(IdPhotoException.NetworkError(e.message))
        }
    }

    /**
     * 调整规格尺寸
     * @param idPhotoId 证件照ID
     * @param specId 目标规格ID
     */
    suspend fun resizeSpec(
        idPhotoId: Int,
        specId: Int
    ): Result<IdPhoto> = withContext(Dispatchers.IO) {
        try {
            val token = getAuthHeader()
                ?: return@withContext Result.failure(IdPhotoException.AuthError())

            val request = ResizeSpecRequest(specId = specId)
            val response = idPhotoApi.resize(token, idPhotoId, request)

            if (response.isSuccessful && response.body()?.code == 0) {
                val responseData = response.body()?.data
                if (responseData != null) {
                    val merged = mergeIdPhoto(currentIdPhoto, responseData, idPhotoId)
                    val updatedIdPhoto = merged.copy(
                        specId = responseData.specId ?: specId
                    )
                    val persisted = persistCurrentIdPhoto(updatedIdPhoto, previousIdHint = idPhotoId)
                    persisted.processedUrl?.let { saveLocalProcessedOverride(persisted.id, it) }
                    Log.d(TAG, "Spec resized to specId=$specId")
                    Result.success(persisted)
                } else {
                    Result.failure(IdPhotoException.ProcessingError("调整规格失败：数据为空"))
                }
            } else {
                Result.failure(handleApiError(
                    response.body()?.code?.takeIf { it != 0 } ?: response.code(),
                    response.body()?.message ?: "调整规格失败"
                ))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Resize spec exception", e)
            Result.failure(IdPhotoException.NetworkError(e.message))
        }
    }

    /**
     * 导出证件照
     * @param idPhotoId 证件照ID
     * @param quality 导出质量：standard/hd/4k
     * @param kbMin 最小文件大小KB（可选）
     * @param kbMax 最大文件大小KB（可选）
     */
    suspend fun exportPhotoDetailed(
        idPhotoId: Int,
        quality: String = "standard",
        kbMin: Int? = null,
        kbMax: Int? = null
    ): Result<ExportPhotoResult> = withContext(Dispatchers.IO) {
        try {
            val token = getAuthHeader()
                ?: return@withContext Result.failure(IdPhotoException.AuthError())

            val request = ExportIdPhotoRequest(
                quality = quality,
                kbMin = kbMin,
                kbMax = kbMax
            )
            val response = idPhotoApi.exportPhoto(token, idPhotoId, request)

            if (response.isSuccessful && response.body()?.code == 0) {
                val exportResponse = response.body()?.data
                val exportUrl = exportResponse?.exportUrl
                if (!exportUrl.isNullOrBlank()) {
                    val normalizedExportResponse = exportResponse ?: ExportResponse(exportUrl = exportUrl)
                    val exportUrls = when (quality) {
                        "4k" -> ExportUrls(fourK = exportUrl)
                        "hd" -> ExportUrls(hd = exportUrl)
                        else -> ExportUrls(standard = exportUrl)
                    }
                    val current = currentIdPhoto
                    val idPhoto = if (current != null && current.id == idPhotoId) {
                        current.copy(exportUrls = exportUrls, currentStep = "exported")
                    } else {
                        IdPhoto(id = idPhotoId, exportUrls = exportUrls, currentStep = "exported")
                    }
                    val persisted = persistCurrentIdPhoto(idPhoto, previousIdHint = idPhotoId)
                    Log.d(TAG, "Photo exported: quality=$quality, urls=${persisted.exportUrls}")
                    Result.success(ExportPhotoResult(
                        idPhoto = persisted,
                        exportResponse = normalizedExportResponse
                    ))
                } else {
                    Result.failure(IdPhotoException.ProcessingError("导出失败：导出URL为空"))
                }
            } else {
                Result.failure(handleApiError(
                    response.body()?.code?.takeIf { it != 0 } ?: response.code(),
                    response.body()?.message ?: "导出失败"
                ))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Export photo exception", e)
            Result.failure(IdPhotoException.NetworkError(e.message))
        }
    }

    suspend fun exportPhoto(
        idPhotoId: Int,
        quality: String = "standard",
        kbMin: Int? = null,
        kbMax: Int? = null
    ): Result<IdPhoto> {
        return exportPhotoDetailed(
            idPhotoId = idPhotoId,
            quality = quality,
            kbMin = kbMin,
            kbMax = kbMax
        ).map { it.idPhoto }
    }

    /**
     * 导出全部产物（标清+高清+排版打印图）
     * @param idPhotoId 证件照ID
     */
    suspend fun exportAll(idPhotoId: Int): Result<ExportAllResponse> = withContext(Dispatchers.IO) {
        try {
            val token = getAuthHeader()
                ?: return@withContext Result.failure(IdPhotoException.AuthError())

            val response = idPhotoApi.exportAll(token, idPhotoId)

            if (response.isSuccessful && response.body()?.code == 0) {
                val data = response.body()?.data
                if (data != null) {
                    // 更新当前IdPhoto的导出URLs
                    val current = currentIdPhoto
                    if (current != null && current.id == idPhotoId) {
                        val exportUrls = ExportUrls(
                            standard = data.standardExport?.exportUrl,
                            hd = data.hdExport?.exportUrl,
                            layout = data.layout?.layoutUrl
                        )
                        val updated = current.copy(
                            processedUrl = data.processedUrl ?: current.processedUrl,
                            exportUrls = exportUrls,
                            currentStep = "exported"
                        )
                        persistCurrentIdPhoto(updated, previousIdHint = idPhotoId)
                    }
                    Log.d(TAG, "Export all completed: documentId=${data.documentId}")
                    Result.success(data)
                } else {
                    Result.failure(IdPhotoException.ProcessingError("导出全部失败：数据为空"))
                }
            } else {
                Result.failure(handleApiError(
                    response.body()?.code?.takeIf { it != 0 } ?: response.code(),
                    response.body()?.message ?: "导出全部失败"
                ))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Export all exception", e)
            Result.failure(IdPhotoException.NetworkError(e.message))
        }
    }

    /**
     * 生成排版打印图
     * @param idPhotoId 证件照ID
     * @param copies 排版张数，默认8，传0自动铺满
     */
    suspend fun generateLayout(
        idPhotoId: Int,
        copies: Int = 8
    ): Result<LayoutResponse> = withContext(Dispatchers.IO) {
        try {
            val token = getAuthHeader()
                ?: return@withContext Result.failure(IdPhotoException.AuthError())

            val request = LayoutRequest(copies = copies)
            val response = idPhotoApi.generateLayout(token, idPhotoId, request)

            if (response.isSuccessful && response.body()?.code == 0) {
                val data = response.body()?.data
                if (data != null) {
                    Log.d(TAG, "Layout generated: layoutUrl=${data.layoutUrl}")
                    Result.success(data)
                } else {
                    Result.failure(IdPhotoException.ProcessingError("生成排版失败：数据为空"))
                }
            } else {
                Result.failure(handleApiError(
                    response.body()?.code?.takeIf { it != 0 } ?: response.code(),
                    response.body()?.message ?: "生成排版失败"
                ))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Generate layout exception", e)
            Result.failure(IdPhotoException.NetworkError(e.message))
        }
    }

    /**
     * 获取证件照详情
     * @param idPhotoId 证件照ID
     */
    suspend fun getIdPhotoDetail(
        idPhotoId: Int,
        forceRefresh: Boolean = true
    ): Result<IdPhoto> = withContext(Dispatchers.IO) {
        try {
            if (!forceRefresh) {
                val cached = getCachedIdPhotoInternal(idPhotoId)
                if (cached != null) {
                    currentIdPhoto = cached
                    Log.d(TAG, "Hit id photo detail cache: id=$idPhotoId")
                    return@withContext Result.success(cached)
                }
            }

            val token = getAuthHeader()
                ?: return@withContext Result.failure(IdPhotoException.AuthError())

            val response = idPhotoApi.getIdPhotoDetail(token, idPhotoId)

            if (response.isSuccessful && response.body()?.code == 0) {
                val idPhoto = response.body()?.data
                if (idPhoto != null) {
                    val normalized = applyLocalProcessedOverride(sanitizeIdPhotoUrls(idPhoto))
                    val persisted = persistCurrentIdPhoto(normalized, previousIdHint = idPhotoId)
                    Log.d(TAG, "Got ID photo detail: id=${persisted.id}, step=${persisted.currentStep}")
                    Result.success(persisted)
                } else {
                    Result.failure(IdPhotoException.ProcessingError("获取详情失败：数据为空"))
                }
            } else {
                val fallback = getCachedIdPhotoInternal(idPhotoId)
                if (fallback != null) {
                    currentIdPhoto = fallback
                    Log.w(TAG, "Get detail API failed, fallback cache: id=$idPhotoId code=${response.code()}")
                    Result.success(fallback)
                } else {
                    Result.failure(handleApiError(
                        response.body()?.code?.takeIf { it != 0 } ?: response.code(),
                        response.body()?.message ?: "获取详情失败"
                    ))
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Get ID photo detail exception", e)
            val fallback = getCachedIdPhotoInternal(idPhotoId)
            if (fallback != null) {
                currentIdPhoto = fallback
                Log.w(TAG, "Get detail exception, fallback cache: id=$idPhotoId", e)
                Result.success(fallback)
            } else {
                Result.failure(IdPhotoException.NetworkError(e.message))
            }
        }
    }

    /**
     * 更新证件夹关联
     * @param idPhotoId 证件照ID
     * @param addToFolder true=添加到证件夹, false=从证件夹移除
     */
    suspend fun updateFolder(
        idPhotoId: Int,
        addToFolder: Boolean
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val token = getAuthHeader()
                ?: return@withContext Result.failure(IdPhotoException.AuthError())

            val request = UpdateFolderRequest(addToFolder = addToFolder)
            val response = idPhotoApi.updateFolder(token, idPhotoId, request)

            if (response.isSuccessful && response.body()?.code == 0) {
                Log.d(TAG, "Folder updated: id=$idPhotoId, addToFolder=$addToFolder")
                Result.success(Unit)
            } else {
                Result.failure(handleApiError(
                    response.body()?.code?.takeIf { it != 0 } ?: response.code(),
                    response.body()?.message ?: "更新证件夹失败"
                ))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Update folder exception", e)
            Result.failure(IdPhotoException.NetworkError(e.message))
        }
    }

    /**
     * AI 生成证件照（Seedream 4.5）
     * @param photoId 证件照ID（可选，传入后服务端会回写 processed_url）
     * @param imageUrl 用户照片URL（需先上传到OSS）
     * @param specId 规格ID（可选）
     * @param removeGlasses 是否去眼镜
     * @param clothesTemplateId 服装模板ID（字符串形式）
     * @param backgroundColor 背景色，默认白色
     * @param size 输出尺寸，默认2K
     */
    suspend fun generateAiPhoto(
        photoId: Int? = null,
        imageUrl: String,
        specId: Int? = null,
        removeGlasses: Boolean = false,
        clothesTemplateId: String? = null,
        backgroundColor: String = "#FFFFFF",
        size: String = "2K",
        retouchLevel: String = "medium"
    ): Result<GenerateAiResponse> = withContext(Dispatchers.IO) {
        try {
            val token = getAuthHeader()
                ?: return@withContext Result.failure(IdPhotoException.AuthError())

            val effectivePhotoId = photoId ?: currentIdPhoto?.id
            val request = GenerateAiRequest(
                imageUrl = imageUrl,
                specId = specId,
                removeGlasses = removeGlasses,
                clothesTemplate = clothesTemplateId,
                backgroundColor = backgroundColor,
                size = size,
                photoId = effectivePhotoId,
                retouchLevel = retouchLevel
            )
            Log.d(
                TAG,
                "generateAiPhoto request: photoId=$effectivePhotoId, backgroundColor=$backgroundColor, removeGlasses=$removeGlasses, clothesTemplateId=$clothesTemplateId"
            )
            val response = idPhotoApi.generateAi(token, request)

            if (response.isSuccessful && response.body()?.code == 0) {
                val data = response.body()?.data
                if (data != null && !data.ossUrl.isNullOrBlank()) {
                    val targetId = effectivePhotoId ?: 0
                    val current = currentIdPhoto
                    if (targetId > 0) {
                        val generatedPhoto = if (current != null && current.id == targetId) {
                            current.copy(
                                processedUrl = data.ossUrl,
                                backgroundColor = backgroundColor,
                                currentStep = "background",
                                status = 1
                            )
                        } else {
                            IdPhoto(
                                id = targetId,
                                originalUrl = imageUrl,
                                processedUrl = data.ossUrl,
                                backgroundColor = backgroundColor,
                                specId = specId,
                                currentStep = "background",
                                status = 1
                            )
                        }
                        val persisted = persistCurrentIdPhoto(generatedPhoto, previousIdHint = targetId)
                        persisted.processedUrl?.let { saveLocalProcessedOverride(persisted.id, it) }
                    }
                    Log.d(TAG, "AI photo generated: photoId=$effectivePhotoId, ossUrl=${data.ossUrl}")
                    Result.success(data)
                } else {
                    Result.failure(IdPhotoException.ProcessingError("AI生成失败：数据为空"))
                }
            } else {
                val body = response.body()
                val code = body?.code?.takeIf { it != 0 } ?: response.code()
                val message = body?.message ?: "AI生成失败"

                if (code == 402) {
                    // 配额不足：撤销 AI 调用标记，允许用户升级后重试
                    effectivePhotoId?.let { clearAiInvoked(it) }
                    val quota = body?.data?.quota
                    val paywall = body?.data?.paywall
                    Result.failure(IdPhotoException.QuotaExceeded(
                        message = message.ifBlank { "AI证件照生成本月免费次数已用完" },
                        used = quota?.used ?: 0,
                        limit = quota?.limit ?: 0,
                        remaining = quota?.remaining ?: 0,
                        recommendedSkuCode = paywall?.recommendedSkuCode
                    ))
                } else {
                    Result.failure(handleApiError(code, message))
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Generate AI photo exception", e)
            Result.failure(IdPhotoException.NetworkError(e.message))
        }
    }

    /**
     * 获取证件照分享链接
     * @param idPhotoId 证件照ID
     * @return 分享链接URL
     */
    suspend fun getShareLink(idPhotoId: Int): Result<String> = withContext(Dispatchers.IO) {
        try {
            getAuthHeader()
                ?: return@withContext Result.failure(IdPhotoException.AuthError())

            // 先获取当前证件照的导出URL
            val idPhoto = currentIdPhoto
            if (idPhoto != null && idPhoto.id == idPhotoId) {
                val exportUrl = idPhoto.exportUrls?.standard
                    ?: idPhoto.processedUrl
                    ?: idPhoto.originalUrl
                if (!exportUrl.isNullOrEmpty()) {
                    Log.d(TAG, "Share link generated: $exportUrl")
                    return@withContext Result.success(exportUrl)
                }
            }

            // 如果没有导出URL，尝试导出一次
            val exportResult = exportPhoto(idPhotoId, "standard")
            exportResult.fold(
                onSuccess = { photo ->
                    val shareUrl = photo.exportUrls?.standard
                        ?: photo.processedUrl
                        ?: photo.originalUrl
                    if (!shareUrl.isNullOrEmpty()) {
                        Result.success(shareUrl)
                    } else {
                        Result.failure(IdPhotoException.ProcessingError("无法生成分享链接"))
                    }
                },
                onFailure = { error ->
                    Result.failure(error)
                }
            )
        } catch (e: Exception) {
            Log.e(TAG, "Get share link exception", e)
            Result.failure(IdPhotoException.NetworkError(e.message))
        }
    }

    // ===== 查询类 API 方法 =====

    /**
     * 获取规格列表（无需认证）
     * @param category 分类筛选（可选）：common/exam/visa/custom
     * @param hot 只返回热门规格（可选）: "true"或"1"
     */
    suspend fun getSpecs(
        category: String? = null,
        hot: String? = null
    ): Result<IdPhotoSpecListResponse> = withContext(Dispatchers.IO) {
        try {
            val response = idPhotoApi.getSpecs(category, hot)

            if (response.isSuccessful && response.body()?.code == 0) {
                val data = response.body()?.data
                if (data != null) {
                    Log.d(TAG, "Got ${data.list.size} specs, category=$category, hot=$hot")
                    Result.success(data)
                } else {
                    Result.failure(Exception("获取规格列表失败：数据为空"))
                }
            } else {
                Result.failure(Exception(response.body()?.message ?: "获取规格列表失败"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Get specs exception", e)
            Result.failure(e)
        }
    }

    /**
     * 获取规格详情（无需认证）
     */
    suspend fun getSpecDetail(specId: Int): Result<IdPhotoSpec> = withContext(Dispatchers.IO) {
        try {
            val response = idPhotoApi.getSpecDetail(specId)

            if (response.isSuccessful && response.body()?.code == 0) {
                val spec = response.body()?.data
                if (spec != null) {
                    Result.success(spec)
                } else {
                    Result.failure(Exception("规格不存在"))
                }
            } else {
                Result.failure(Exception(response.body()?.message ?: "获取规格详情失败"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Get spec detail exception", e)
            Result.failure(e)
        }
    }

    /**
     * 获取换装模板列表（无需认证）
     * @param category 分类筛选（可选）：male/female/student/child
     */
    suspend fun getClothesList(
        category: String? = null
    ): Result<List<IdPhotoClothes>> = withContext(Dispatchers.IO) {
        try {
            val response = idPhotoApi.getClothesList(category)

            if (response.isSuccessful && response.body()?.code == 0) {
                val clothes = response.body()?.data?.list ?: emptyList()
                Log.d(TAG, "Got ${clothes.size} clothes templates, category=$category")
                Result.success(clothes)
            } else {
                Result.failure(Exception(response.body()?.message ?: "获取换装模板失败"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Get clothes list exception", e)
            Result.failure(e)
        }
    }

    /**
     * 获取美颜预设（无需认证）
     */
    suspend fun getBeautyPresets(): Result<BeautyPresetsResponse> = withContext(Dispatchers.IO) {
        try {
            val response = idPhotoApi.getBeautyPresets()

            if (response.isSuccessful && response.body()?.code == 0) {
                val data = response.body()?.data
                if (data != null) {
                    Log.d(TAG, "Got beauty presets: defaults=${data.defaults}")
                    Result.success(data)
                } else {
                    Result.failure(Exception("获取美颜预设失败：数据为空"))
                }
            } else {
                Result.failure(Exception(response.body()?.message ?: "获取美颜预设失败"))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Get beauty presets exception", e)
            Result.failure(e)
        }
    }

    /**
     * 获取用户证件照列表（证件夹）
     * @param page 页码
     * @param pageSize 每页数量
     * @param folderId 筛选指定证件夹
     * @param status 状态筛选: 0=处理中/1=完成/2=失败
     */
    suspend fun getIdPhotoList(
        page: Int = 1,
        pageSize: Int = 20,
        folderId: Int? = null,
        status: Int? = null
    ): Result<IdPhotoListResponse> = withContext(Dispatchers.IO) {
        try {
            val token = getAuthHeader()
                ?: return@withContext Result.failure(IdPhotoException.AuthError())

            val response = idPhotoApi.getIdPhotoList(token, page, pageSize, folderId, status)

            if (response.isSuccessful && response.body()?.code == 0) {
                val data = response.body()?.data
                if (data != null) {
                    val normalizedList = data.list.map {
                        applyLocalProcessedOverride(sanitizeIdPhotoUrls(it))
                    }
                    val normalizedData = data.copy(list = normalizedList)
                    Log.d(TAG, "Got ${normalizedData.list.size} id photos, total=${normalizedData.total}")
                    Result.success(normalizedData)
                } else {
                    Result.failure(Exception("获取列表失败：数据为空"))
                }
            } else {
                Result.failure(handleApiError(
                    response.body()?.code?.takeIf { it != 0 } ?: response.code(),
                    response.body()?.message ?: "获取列表失败"
                ))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Get id photo list exception", e)
            Result.failure(IdPhotoException.NetworkError(e.message))
        }
    }

    /**
     * 删除证件照
     */
    suspend fun deleteIdPhoto(idPhotoId: Int): Result<Unit> = withContext(Dispatchers.IO) {
        if (idPhotoId <= 0) {
            return@withContext Result.failure(IllegalArgumentException("证件照ID无效"))
        }

        try {
            val token = getAuthHeader()
                ?: return@withContext Result.failure(IdPhotoException.AuthError())
            val linkedDocuments = collectIdPhotoPlaceholderDocuments(idPhotoId)

            val response = idPhotoApi.deleteIdPhoto(token, idPhotoId)
            val responseBody = response.body()
            val errorMessage = resolveApiMessage(response, "删除失败")
            val apiCode = responseBody?.code
            val remoteDeleted = response.isSuccessful && apiCode == 0
            val remoteNotFound = isNotFoundResponse(
                httpCode = response.code(),
                apiCode = apiCode,
                message = errorMessage
            )

            if (!remoteDeleted && !remoteNotFound) {
                return@withContext Result.failure(handleApiError(response.body()?.code?.takeIf { it != 0 } ?: response.code(), errorMessage))
            }

            deleteLinkedCloudDocuments(token, linkedDocuments)
            val deletedDocumentIds = cascadeDeleteLocalIdPhotoDocuments(linkedDocuments)
            clearLocalIdPhotoState(idPhotoId)
            RecentDocumentStore.getInstance(appContext).markIdPhotoDeleted(idPhotoId, deletedDocumentIds)

            if (remoteNotFound && !remoteDeleted) {
                Log.w(
                    TAG,
                    "Delete id photo treat as terminal not-found: id=$idPhotoId, message=$errorMessage, cleanedDocs=$deletedDocumentIds"
                )
            } else {
                Log.d(TAG, "ID photo deleted: id=$idPhotoId, cleanedDocs=$deletedDocumentIds")
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Delete id photo exception", e)
            Result.failure(IdPhotoException.NetworkError(e.message))
        }
    }

    private suspend fun deleteLinkedCloudDocuments(
        authHeader: String,
        linkedDocuments: List<DocumentEntity>
    ) {
        val cloudIds = linkedDocuments.mapNotNull { doc ->
            doc.cloudId ?: doc.id.toLongOrNull()
        }.distinct()
        if (cloudIds.isEmpty()) {
            return
        }

        runCatching {
            val response = documentApi.batchDeleteDocuments(authHeader, BatchDeleteRequest(cloudIds))
            if (response.isSuccessful && response.body()?.code == 0) {
                Log.d(TAG, "Delete linked cloud documents success: $cloudIds")
            } else {
                Log.w(
                    TAG,
                    "Delete linked cloud documents failed: ids=$cloudIds, code=${response.code()}, message=${response.body()?.message}"
                )
            }
        }.onFailure { e ->
            Log.w(TAG, "Delete linked cloud documents exception: ids=$cloudIds", e)
        }
    }

    private suspend fun cascadeDeleteLocalIdPhotoDocuments(
        linkedDocuments: List<DocumentEntity>
    ): List<String> {
        if (linkedDocuments.isEmpty()) {
            return emptyList()
        }

        val deletedDocumentIds = linkedDocuments.map { it.id }.distinct()
        appDatabase.withTransaction {
            linkedDocuments.forEach { document ->
                pageDao.deletePagesByDocument(document.id)
                documentFormatsDao.deleteByDocumentId(document.id)
                documentDao.deleteDocumentById(document.id)
            }
        }
        return deletedDocumentIds
    }

    private suspend fun collectIdPhotoPlaceholderDocuments(idPhotoId: Int): List<DocumentEntity> {
        val linkedByIdPhoto = documentDao.getDocumentsByIdPhotoId(idPhotoId)
        val syntheticDocument = documentDao.getDocumentById("$ID_PHOTO_DOC_PREFIX$idPhotoId")
        return (linkedByIdPhoto + listOfNotNull(syntheticDocument))
            .distinctBy { it.id }
    }

    private fun clearLocalIdPhotoState(idPhotoId: Int) {
        if (currentIdPhoto?.id == idPhotoId) {
            currentIdPhoto = null
        }
        removeSavedToGallery(idPhotoId)
        removeIdPhotoDetailCache(idPhotoId)
        removeCustomName(idPhotoId)
        removeLocalProcessedOverride(idPhotoId)
        clearAiInvoked(idPhotoId)
        clearEditPreviewMode(idPhotoId)
    }

    private fun resolveApiMessage(
        response: Response<out ApiResponse<*>>,
        defaultMessage: String
    ): String {
        response.body()?.message?.takeIf { it.isNotBlank() }?.let { return it }
        val rawError = runCatching { response.errorBody()?.string() }.getOrNull()
        if (!rawError.isNullOrBlank()) {
            val parsed = runCatching { Gson().fromJson(rawError, Map::class.java) }.getOrNull()
            val message = parsed?.get("message") as? String
            if (!message.isNullOrBlank()) {
                return message
            }
        }
        return response.message().takeIf { it.isNotBlank() } ?: defaultMessage
    }

    private fun isNotFoundResponse(httpCode: Int, apiCode: Int?, message: String?): Boolean {
        if (httpCode == 401 || httpCode == 403 || httpCode == 429) {
            return false
        }
        if (httpCode == 404 || apiCode == 404) {
            return true
        }
        return (httpCode in 200..299 || httpCode in 400..499) && isNotFoundMessage(message)
    }

    private fun isNotFoundMessage(message: String?): Boolean {
        if (message.isNullOrBlank()) return false
        val normalized = message.lowercase(Locale.ROOT)
        return normalized.contains("不存在") ||
            normalized.contains("not found") ||
            normalized.contains("not exist")
    }

    /**
     * 获取当前正在编辑的证件照
     */
    fun getCurrentIdPhoto(): IdPhoto? = currentIdPhoto

    /**
     * 设置当前正在编辑的证件照
     */
    fun setCurrentIdPhoto(idPhoto: IdPhoto?) {
        val normalized = idPhoto?.let { sanitizeIdPhotoUrls(it) }
        currentIdPhoto = normalized
        normalized?.let { cacheIdPhotoDetail(it, persistDisk = false) }
    }

    fun getEditPreviewMode(idPhotoId: Int): EditPreviewMode {
        if (idPhotoId <= 0) return EditPreviewMode.AI
        val mode = getEditPreviewModeMap()[idPhotoId.toString()]
            ?.trim()
            ?.lowercase(Locale.ROOT)
        return if (mode == "matting") {
            EditPreviewMode.MATTING
        } else {
            EditPreviewMode.AI
        }
    }

    fun markEditPreviewModeMatting(idPhotoId: Int) {
        if (idPhotoId <= 0) return
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val map = getEditPreviewModeMap().toMutableMap()
        map[idPhotoId.toString()] = "matting"
        prefs.edit().putString(KEY_EDIT_PREVIEW_MODES, Gson().toJson(map)).apply()
    }

    fun clearEditPreviewMode(idPhotoId: Int) {
        if (idPhotoId <= 0) return
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val map = getEditPreviewModeMap().toMutableMap()
        if (map.remove(idPhotoId.toString()) != null) {
            prefs.edit().putString(KEY_EDIT_PREVIEW_MODES, Gson().toJson(map)).apply()
        }
    }

    /**
     * 将通用抠图返回的 mattingUrl 回写到内存+磁盘缓存，
     * 避免下次进入编辑页时重复调用抠图接口。
     */
    fun updateCachedMattingUrl(idPhotoId: Int, mattingUrl: String) {
        if (idPhotoId <= 0 || mattingUrl.isBlank()) return
        val stableUrl = sanitizeUrlForStorage(mattingUrl) ?: return
        val current = currentIdPhoto?.takeIf { it.id == idPhotoId }
            ?: getCachedIdPhotoInternal(idPhotoId)
            ?: return
        if (!current.mattingUrl.isNullOrBlank()) return
        val updated = current.copy(mattingUrl = stableUrl)
        currentIdPhoto = updated
        cacheIdPhotoDetail(updated, persistDisk = true)
    }

    /**
     * 本地更新背景色到内存+磁盘缓存（不调用服务端接口）。
     */
    fun updateCachedBackgroundColor(idPhotoId: Int, backgroundColor: String) {
        if (idPhotoId <= 0 || backgroundColor.isBlank()) return
        val normalizedColor = backgroundColor.trim()
        val current = currentIdPhoto?.takeIf { it.id == idPhotoId }
            ?: getCachedIdPhotoInternal(idPhotoId)
            ?: return
        if (current.backgroundColor.equals(normalizedColor, ignoreCase = true)) {
            return
        }
        val updated = current.copy(backgroundColor = normalizedColor)
        currentIdPhoto = updated
        cacheIdPhotoDetail(updated, persistDisk = true)
    }

    /**
     * 保存本地覆盖的 processedUrl
     * 用于服务端列表短时间未回写 processedUrl 时，保持证件夹展示一致性
     */
    fun saveLocalProcessedOverride(idPhotoId: Int, processedUrl: String) {
        if (idPhotoId <= 0 || processedUrl.isBlank()) return
        val stableUrl = sanitizeUrlForStorage(processedUrl) ?: return
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val map = getLocalProcessedOverrideMap().toMutableMap()
        map[idPhotoId.toString()] = stableUrl
        prefs.edit().putString(KEY_LOCAL_PROCESSED_OVERRIDES, Gson().toJson(map)).apply()
    }

    /**
     * 查询 photoId 是否已经触发过 generate-ai。
     */
    fun hasAiInvoked(photoId: Int): Boolean {
        if (photoId <= 0) return false
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getStringSet(KEY_AI_INVOKED_PHOTO_IDS, emptySet())
            ?.contains(photoId.toString()) == true
    }

    /**
     * 标记 photoId 已触发 generate-ai。请求发出即记录，用于防重扣费。
     */
    fun markAiInvoked(photoId: Int) {
        if (photoId <= 0) return
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val ids = prefs.getStringSet(KEY_AI_INVOKED_PHOTO_IDS, emptySet())
            ?.toMutableSet() ?: mutableSetOf()
        ids.add(photoId.toString())
        prefs.edit().putStringSet(KEY_AI_INVOKED_PHOTO_IDS, ids).apply()
    }

    /**
     * 清理单个 photoId 的 AI 调用标记（用于删除数据后的清理）。
     */
    fun clearAiInvoked(photoId: Int) {
        if (photoId <= 0) return
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val ids = prefs.getStringSet(KEY_AI_INVOKED_PHOTO_IDS, emptySet())
            ?.toMutableSet() ?: mutableSetOf()
        if (ids.remove(photoId.toString())) {
            prefs.edit().putStringSet(KEY_AI_INVOKED_PHOTO_IDS, ids).apply()
        }
    }

    // ===== 本地保存标记管理（证件夹过滤） =====

    /**
     * 标记证件照已保存到证件夹
     */
    fun markAsSavedToGallery(idPhotoId: Int) {
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedIds = getSavedToGalleryIds().toMutableSet()
        savedIds.add(idPhotoId)
        prefs.edit().putStringSet(KEY_SAVED_IDS, savedIds.map { it.toString() }.toSet()).apply()
    }

    /**
     * 检查证件照是否已保存到证件夹
     */
    fun isSavedToGallery(idPhotoId: Int): Boolean {
        return getSavedToGalleryIds().contains(idPhotoId)
    }

    /**
     * 获取所有已保存到证件夹的证件照ID
     */
    fun getSavedToGalleryIds(): Set<Int> {
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getStringSet(KEY_SAVED_IDS, emptySet())
            ?.mapNotNull { it.toIntOrNull() }?.toSet() ?: emptySet()
    }

    /**
     * 移除证件照的保存标记（删除时调用）
     */
    fun removeSavedToGallery(idPhotoId: Int) {
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedIds = getSavedToGalleryIds().toMutableSet()
        savedIds.remove(idPhotoId)
        prefs.edit().putStringSet(KEY_SAVED_IDS, savedIds.map { it.toString() }.toSet()).apply()
    }

    /**
     * 检查是否需要迁移旧数据
     * 首次使用新功能时，需要将已有的证件照全部标记为已保存
     */
    fun needsMigration(): Boolean {
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return !prefs.getBoolean(KEY_GALLERY_MIGRATED, false)
    }

    /**
     * 迁移旧数据：将现有的证件照ID添加到已保存列表
     * @param existingIds 服务器返回的已有证件照ID列表
     */
    fun migrateExistingPhotos(existingIds: List<Int>) {
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val currentIds = getSavedToGalleryIds().toMutableSet()
        currentIds.addAll(existingIds)
        prefs.edit()
            .putStringSet(KEY_SAVED_IDS, currentIds.map { it.toString() }.toSet())
            .apply()
        Log.d(TAG, "Migrated ${existingIds.size} existing photos to gallery")
    }

    /**
     * 标记迁移完成
     * 当所有页的照片都加载完毕后调用
     */
    fun markMigrationComplete() {
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_GALLERY_MIGRATED, true).apply()
        Log.d(TAG, "Migration completed")
    }

    /**
     * 保存证件照自定义名称（本地）
     */
    fun saveCustomName(idPhotoId: Int, name: String) {
        if (idPhotoId <= 0 || name.isBlank()) return
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val map = getCustomNameMap().toMutableMap()
        map[idPhotoId.toString()] = name
        prefs.edit().putString(KEY_CUSTOM_NAMES, Gson().toJson(map)).apply()
    }

    /**
     * 重命名证件照，并同步最近文档标题
     */
    suspend fun renameIdPhotoTitle(idPhotoId: Int, newTitle: String): Result<Unit> = withContext(Dispatchers.IO) {
        val safeTitle = newTitle.trim()
        if (idPhotoId <= 0 || safeTitle.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("证件照名称无效"))
        }

        try {
            saveCustomName(idPhotoId, safeTitle)

            currentIdPhoto = currentIdPhoto?.let { current ->
                if (current.id == idPhotoId) current.copy(title = safeTitle) else current
            }
            currentIdPhoto?.takeIf { it.id == idPhotoId }?.let { cacheIdPhotoDetail(it, persistDisk = true) }

            var linkedDocuments = documentDao.getDocumentsByIdPhotoId(idPhotoId)
            if (linkedDocuments.isEmpty()) {
                val cached = currentIdPhoto
                if (cached != null && cached.id == idPhotoId) {
                    upsertIdPhotoRecentDocument(cached.copy(title = safeTitle))
                    linkedDocuments = documentDao.getDocumentsByIdPhotoId(idPhotoId)
                }
            }

            if (linkedDocuments.isEmpty()) {
                Log.d(TAG, "Rename id_photo skip document sync: idPhotoId=$idPhotoId")
                return@withContext Result.success(Unit)
            }

            val documentRepository = DocumentRepository(appContext)
            val recentDocumentStore = RecentDocumentStore.getInstance(appContext)
            linkedDocuments.distinctBy { it.id }.forEach { document ->
                val renameResult = documentRepository.renameDocument(document.id, safeTitle)
                if (renameResult.isFailure) {
                    val now = System.currentTimeMillis()
                    documentDao.insertDocument(
                        document.copy(
                            title = safeTitle,
                            updatedAt = maxOf(document.updatedAt + 1, now),
                            isDirty = document.isDirty || document.cloudId != null || document.id.toLongOrNull() != null,
                            syncStatus = if (document.cloudId != null || document.id.toLongOrNull() != null) "pending" else document.syncStatus
                        )
                    )
                    Log.w(TAG, "Rename recent document fallback to local update: docId=${document.id}")
                }
                recentDocumentStore.updateDocumentTitle(document.id, safeTitle)
            }

            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "Rename id photo title failed: idPhotoId=$idPhotoId", e)
            Result.failure(e)
        }
    }

    /**
     * 当服务端返回新的 photoId 时，同步最近文档对 idPhotoId 的关联
     */
    suspend fun syncRecentDocumentAfterIdChange(
        oldIdPhotoId: Int,
        newIdPhotoId: Int,
        latestIdPhoto: IdPhoto? = null
    ) = withContext(Dispatchers.IO) {
        if (oldIdPhotoId <= 0 || newIdPhotoId <= 0 || oldIdPhotoId == newIdPhotoId) {
            return@withContext
        }

        val linkedDocuments = documentDao.getDocumentsByIdPhotoId(oldIdPhotoId)
        val now = System.currentTimeMillis()
        val normalizedPhoto = latestIdPhoto?.let { sanitizeIdPhotoUrls(it) }
        val previewUrl = normalizedPhoto?.let { resolvePreviewUrlForRecent(it) }

        if (linkedDocuments.isNotEmpty()) {
            linkedDocuments.distinctBy { it.id }.forEach { document ->
                val updatedDocument = document.copy(
                    idPhotoId = newIdPhotoId,
                    updatedAt = maxOf(document.updatedAt + 1, now),
                    thumbnailUrl = previewUrl ?: document.thumbnailUrl,
                    docType = "id_photo",
                    isDeleted = false,
                    deletedAt = null
                )
                documentDao.insertDocument(updatedDocument)

                if (!previewUrl.isNullOrBlank()) {
                    val pageId = "${updatedDocument.id}_page_1"
                    val existingPage = pageDao.getPageById(pageId)
                    if (existingPage != null) {
                        pageDao.insertPage(
                            existingPage.copy(
                                imagePath = previewUrl,
                                thumbPath = previewUrl,
                                ossUrl = previewUrl,
                                ossThumbnailUrl = previewUrl,
                                order = 1,
                                isDownloaded = false,
                                syncStatus = "synced",
                                isDirty = false
                            )
                        )
                    }
                }
            }
            Log.d(TAG, "Sync recent documents after id change: $oldIdPhotoId -> $newIdPhotoId, count=${linkedDocuments.size}")
        }

        migrateCustomNameAfterIdChange(oldIdPhotoId, newIdPhotoId)
        migrateProcessedOverrideAfterIdChange(oldIdPhotoId, newIdPhotoId)
        migrateEditPreviewModeAfterIdChange(oldIdPhotoId, newIdPhotoId)
        migrateIdPhotoDetailCacheAfterIdChange(oldIdPhotoId, newIdPhotoId, normalizedPhoto)
    }

    /**
     * 获取证件照自定义名称（本地）
     */
    fun getCustomName(idPhotoId: Int): String? {
        if (idPhotoId <= 0) return null
        return getCustomNameMap()[idPhotoId.toString()]
    }

    /**
     * 批量获取自定义名称
     */
    fun getCustomNames(ids: Collection<Int>): Map<Int, String> {
        if (ids.isEmpty()) return emptyMap()
        val rawMap = getCustomNameMap()
        return ids.mapNotNull { id ->
            rawMap[id.toString()]?.let { id to it }
        }.toMap()
    }

    /**
     * 删除单条自定义名称
     */
    fun removeCustomName(idPhotoId: Int) {
        if (idPhotoId <= 0) return
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val map = getCustomNameMap().toMutableMap()
        map.remove(idPhotoId.toString())
        prefs.edit().putString(KEY_CUSTOM_NAMES, Gson().toJson(map)).apply()
    }

    private fun getCustomNameMap(): Map<String, String> {
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val json = prefs.getString(KEY_CUSTOM_NAMES, null) ?: return emptyMap()
        return try {
            val type = object : TypeToken<Map<String, String>>() {}.type
            Gson().fromJson<Map<String, String>>(json, type) ?: emptyMap()
        } catch (e: Exception) {
            Log.w(TAG, "Parse custom names failed", e)
            emptyMap()
        }
    }

    private fun migrateCustomNameAfterIdChange(oldIdPhotoId: Int, newIdPhotoId: Int) {
        if (oldIdPhotoId <= 0 || newIdPhotoId <= 0 || oldIdPhotoId == newIdPhotoId) return
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val map = getCustomNameMap().toMutableMap()
        val oldKey = oldIdPhotoId.toString()
        val newKey = newIdPhotoId.toString()
        val oldName = map[oldKey]
        if (!oldName.isNullOrBlank() && map[newKey].isNullOrBlank()) {
            map[newKey] = oldName
        }
        if (map.remove(oldKey) != null || !oldName.isNullOrBlank()) {
            prefs.edit().putString(KEY_CUSTOM_NAMES, Gson().toJson(map)).apply()
        }
    }

    private fun applyLocalProcessedOverride(idPhoto: IdPhoto): IdPhoto {
        val overrideUrl = getLocalProcessedOverrideMap()[idPhoto.id.toString()]
        if (overrideUrl.isNullOrBlank()) return idPhoto
        // 始终优先使用本地覆盖的 processedUrl，因为服务端可能返回旧的 matting 结果
        // 而本地覆盖始终反映客户端最近一次操作（AI生成/换背景等）的最新结果
        if (idPhoto.processedUrl == overrideUrl) return idPhoto
        return idPhoto.copy(processedUrl = overrideUrl, status = 1)
    }

    private fun removeLocalProcessedOverride(idPhotoId: Int) {
        if (idPhotoId <= 0) return
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val map = getLocalProcessedOverrideMap().toMutableMap()
        map.remove(idPhotoId.toString())
        prefs.edit().putString(KEY_LOCAL_PROCESSED_OVERRIDES, Gson().toJson(map)).apply()
    }

    private fun migrateProcessedOverrideAfterIdChange(oldIdPhotoId: Int, newIdPhotoId: Int) {
        if (oldIdPhotoId <= 0 || newIdPhotoId <= 0 || oldIdPhotoId == newIdPhotoId) return
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val map = getLocalProcessedOverrideMap().toMutableMap()
        val oldKey = oldIdPhotoId.toString()
        val newKey = newIdPhotoId.toString()
        val oldUrl = map[oldKey]
        if (!oldUrl.isNullOrBlank() && map[newKey].isNullOrBlank()) {
            map[newKey] = oldUrl
        }
        if (map.remove(oldKey) != null || !oldUrl.isNullOrBlank()) {
            prefs.edit().putString(KEY_LOCAL_PROCESSED_OVERRIDES, Gson().toJson(map)).apply()
        }
    }

    fun migrateEditPreviewModeAfterIdChange(oldIdPhotoId: Int, newIdPhotoId: Int) {
        if (oldIdPhotoId <= 0 || newIdPhotoId <= 0 || oldIdPhotoId == newIdPhotoId) return
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val map = getEditPreviewModeMap().toMutableMap()
        val oldKey = oldIdPhotoId.toString()
        val newKey = newIdPhotoId.toString()
        val oldMode = map[oldKey]
        if (!oldMode.isNullOrBlank() && map[newKey].isNullOrBlank()) {
            map[newKey] = oldMode
        }
        if (map.remove(oldKey) != null || !oldMode.isNullOrBlank()) {
            prefs.edit().putString(KEY_EDIT_PREVIEW_MODES, Gson().toJson(map)).apply()
        }
    }

    private fun getLocalProcessedOverrideMap(): Map<String, String> {
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val json = prefs.getString(KEY_LOCAL_PROCESSED_OVERRIDES, null) ?: return emptyMap()
        return try {
            val type = object : TypeToken<Map<String, String>>() {}.type
            val rawMap = Gson().fromJson<Map<String, String>>(json, type) ?: emptyMap()
            val sanitizedMap = rawMap.mapNotNull { (key, value) ->
                sanitizeUrlForStorage(value)?.let { key to it }
            }.toMap()
            if (sanitizedMap != rawMap) {
                prefs.edit().putString(KEY_LOCAL_PROCESSED_OVERRIDES, Gson().toJson(sanitizedMap)).apply()
            }
            sanitizedMap
        } catch (e: Exception) {
            Log.w(TAG, "Parse local processed overrides failed", e)
            emptyMap()
        }
    }

    private fun getEditPreviewModeMap(): Map<String, String> {
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val json = prefs.getString(KEY_EDIT_PREVIEW_MODES, null) ?: return emptyMap()
        return try {
            val type = object : TypeToken<Map<String, String>>() {}.type
            val rawMap = Gson().fromJson<Map<String, String>>(json, type) ?: emptyMap()
            val normalized = rawMap.mapNotNull { (key, value) ->
                when (value.trim().lowercase(Locale.ROOT)) {
                    "ai", "matting" -> key to value.trim().lowercase(Locale.ROOT)
                    else -> null
                }
            }.toMap()
            if (normalized.size != rawMap.size) {
                prefs.edit().putString(KEY_EDIT_PREVIEW_MODES, Gson().toJson(normalized)).apply()
            }
            normalized
        } catch (e: Exception) {
            Log.w(TAG, "Parse edit preview modes failed", e)
            emptyMap()
        }
    }

    private fun resolvePreviewUrlForRecent(idPhoto: IdPhoto): String? {
        return sanitizeUrlForStorage(idPhoto.clothesUrl)
            ?: sanitizeUrlForStorage(idPhoto.processedUrl)
            ?: sanitizeUrlForStorage(idPhoto.mattingUrl)
            ?: sanitizeUrlForStorage(idPhoto.originalUrl)
    }

    /**
     * 创建证件照后，立即在本地最近文档插入/更新一条 id_photo 记录，
     * 保证未导出也能在最近文档中看到。
     */
    private suspend fun upsertIdPhotoRecentDocument(idPhoto: IdPhoto) {
        val normalizedPhoto = sanitizeIdPhotoUrls(idPhoto)
        val idPhotoId = normalizedPhoto.id
        if (idPhotoId <= 0) return

        val syntheticDocId = "$ID_PHOTO_DOC_PREFIX$idPhotoId"
        val now = System.currentTimeMillis()
        val createdAt = parseIsoDateToMillis(normalizedPhoto.createdAt) ?: now
        val updatedAt = parseIsoDateToMillis(normalizedPhoto.updatedAt) ?: now
        val previewUrl = resolvePreviewUrlForRecent(normalizedPhoto)
        val customTitle = getCustomName(idPhotoId)?.takeIf { it.isNotBlank() }
        val title = customTitle ?: normalizedPhoto.title?.takeIf { it.isNotBlank() } ?: "证件照"

        val existing = documentDao.getDocumentByIdPhotoId(idPhotoId)
            ?: documentDao.getDocumentById(syntheticDocId)

        val documentId = existing?.id ?: syntheticDocId
        val entity = if (existing != null) {
            existing.copy(
                title = title,
                folderId = existing.folderId ?: normalizedPhoto.folderId?.toString(),
                updatedAt = maxOf(existing.updatedAt, updatedAt, now),
                pageCount = maxOf(existing.pageCount, 1),
                thumbnailUrl = previewUrl ?: existing.thumbnailUrl,
                docType = "id_photo",
                idPhotoId = idPhotoId,
                isDeleted = false,
                deletedAt = null
            )
        } else {
            DocumentEntity(
                id = documentId,
                title = title,
                folderId = normalizedPhoto.folderId?.toString(),
                createdAt = createdAt,
                updatedAt = maxOf(updatedAt, now),
                pageCount = 1,
                fileSize = 0L,
                thumbnailUrl = previewUrl,
                docType = "id_photo",
                idPhotoId = idPhotoId,
                isCloud = false,
                cloudId = null,
                isFavorite = false,
                localFolderId = null,
                isSynced = true,
                syncStatus = "synced",
                lastSyncedAt = now,
                cloudUpdatedAt = null,
                isDirty = false,
                isDeleted = false,
                deletedAt = null,
                syncError = null,
                syncRetryCount = 0
            )
        }
        documentDao.insertDocument(entity)
        RecentDocumentStore.getInstance(appContext).unmarkIdPhotoDeleted(idPhotoId, entity.id)

        if (!previewUrl.isNullOrBlank()) {
            val pageId = "${documentId}_page_1"
            val existingPage = pageDao.getPageById(pageId)
            val pageEntity = if (existingPage != null) {
                existingPage.copy(
                    imagePath = previewUrl,
                    thumbPath = previewUrl,
                    ossUrl = previewUrl,
                    ossThumbnailUrl = previewUrl,
                    order = 1,
                    isDownloaded = false,
                    syncStatus = "synced",
                    isDirty = false
                )
            } else {
                PageEntity(
                    id = pageId,
                    documentId = documentId,
                    imagePath = previewUrl,
                    thumbPath = previewUrl,
                    order = 1,
                    filterMode = "NONE",
                    polygon = null,
                    cloudId = null,
                    ossUrl = previewUrl,
                    ossThumbnailUrl = previewUrl,
                    isDownloaded = false,
                    syncStatus = "synced",
                    isDirty = false,
                    cloudUpdatedAt = null,
                    originalImagePath = null
                )
            }
            pageDao.insertPage(pageEntity)
        }
    }

    private fun parseIsoDateToMillis(dateString: String?): Long? {
        if (dateString.isNullOrBlank()) return null
        return try {
            val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.getDefault())
            sdf.timeZone = TimeZone.getTimeZone("UTC")
            sdf.parse(dateString)?.time
        } catch (_: Exception) {
            null
        }
    }

    /**
     * 获取认证头
     */
    private fun getAuthHeader(): String? {
        val token = SessionManager.token(appContext)
        return if (token.isNullOrBlank()) null else "Bearer $token"
    }

    /**
     * 处理API错误
     */
    private fun handleApiError(code: Int, message: String): IdPhotoException {
        return when (code) {
            401 -> IdPhotoException.AuthError()
            402 -> IdPhotoException.QuotaExceeded(message.ifBlank { "证件照制作次数已用尽" })
            403 -> IdPhotoException.VipRequired()
            429 -> IdPhotoException.QuotaExceeded()
            404 -> IdPhotoException.NotFound(
                message.ifBlank { "证件照不存在或已删除" }
            )
            in 500..599 -> IdPhotoException.ServerError()
            else -> IdPhotoException.ProcessingError(message)
        }
    }

}

/**
 * 证件照异常类型
 */
sealed class IdPhotoException(message: String) : Exception(message) {
    class NetworkError(message: String? = null) : IdPhotoException(message ?: "网络连接失败，请检查网络")
    class AuthError(message: String = "登录已过期，请重新登录") : IdPhotoException(message)
    class VipRequired(message: String = "该功能为VIP专属") : IdPhotoException(message)
    class QuotaExceeded(
        message: String = "今日免费次数已用完",
        val used: Int = 0,
        val limit: Int = 0,
        val remaining: Int = 0,
        val recommendedSkuCode: String? = null
    ) : IdPhotoException(message)
    class NotFound(message: String = "证件照不存在或已删除") : IdPhotoException(message)
    class ProcessingError(message: String = "处理失败，请重试") : IdPhotoException(message)
    class ServerError(message: String = "服务器繁忙，请稍后重试") : IdPhotoException(message)
    class TimeoutError(message: String = "处理超时，请重试") : IdPhotoException(message)
    class UploadError(message: String = "图片上传失败") : IdPhotoException(message)
}
