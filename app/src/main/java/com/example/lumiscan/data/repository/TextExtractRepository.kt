package com.example.lumiscan.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.example.lumiscan.core.util.FileUtil
import com.example.lumiscan.data.local.database.AppDatabase
import com.example.lumiscan.data.local.database.dao.DocumentDao
import com.example.lumiscan.data.local.database.dao.TextExtractDao
import com.example.lumiscan.data.local.database.entity.TextExtractEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * 文字提取文档仓库
 * 管理文字提取文档的存储和读取，纯本地数据，不参与云端同步
 */
class TextExtractRepository(context: Context) {

    companion object {
        private const val TAG = "TextExtractRepository"
        private const val TEXT_EXTRACT_DIR = "text_extracts"

        @Volatile
        private var instance: TextExtractRepository? = null

        fun getInstance(context: Context): TextExtractRepository {
            return instance ?: synchronized(this) {
                instance ?: TextExtractRepository(context.applicationContext).also { instance = it }
            }
        }
    }

    private val appContext = context.applicationContext
    private val textExtractDao: TextExtractDao = AppDatabase.getDatabase(appContext).textExtractDao()
    private val documentDao: DocumentDao = AppDatabase.getDatabase(appContext).documentDao()

    /**
     * 保存文字提取文档
     * @param imagePath 原图路径
     * @param ocrContent 提取的文字内容
     * @param title 标题
     * @return 保存结果
     */
    suspend fun save(
        imagePath: String,
        ocrContent: String,
        title: String
    ): Result<TextExtractEntity> = withContext(Dispatchers.IO) {
        try {
            val id = UUID.randomUUID().toString()
            val now = System.currentTimeMillis()

            // 创建专属目录
            val textExtractDir = File(FileUtil.getDocumentsDir(appContext), TEXT_EXTRACT_DIR)
            val docDir = File(textExtractDir, id)
            if (!docDir.exists()) {
                docDir.mkdirs()
            }

            // 复制原图到专属目录
            val sourceFile = File(imagePath)
            val destImageFile = File(docDir, "image.jpg")
            sourceFile.copyTo(destImageFile, overwrite = true)

            // 生成缩略图
            val thumbPath = generateThumbnail(destImageFile.absolutePath, docDir)

            val entity = TextExtractEntity(
                id = id,
                title = title,
                imagePath = destImageFile.absolutePath,
                thumbPath = thumbPath,
                ocrContent = ocrContent,
                createdAt = now,
                updatedAt = now
            )

            textExtractDao.insert(entity)
            Log.d(TAG, "文字提取文档已保存: id=$id, title=$title")

            Result.success(entity)
        } catch (e: Exception) {
            Log.e(TAG, "保存文字提取文档失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 获取所有文字提取文档
     */
    fun getAll(): Flow<List<TextExtractEntity>> {
        return textExtractDao.getAll()
    }

    /**
     * 获取所有文字提取文档（一次性）
     */
    suspend fun getAllOnce(): List<TextExtractEntity> {
        return textExtractDao.getAllOnce()
    }

    /**
     * 获取最近的文字提取文档
     */
    suspend fun getRecent(limit: Int): List<TextExtractEntity> {
        return textExtractDao.getRecent(limit)
    }

    /**
     * 根据ID获取文字提取文档
     */
    suspend fun getById(id: String): TextExtractEntity? {
        return textExtractDao.getById(id)
    }

    /**
     * 搜索文字提取文档（包括标题和内容）
     */
    fun search(query: String): Flow<List<TextExtractEntity>> {
        return textExtractDao.searchWithContent(query)
    }

    /**
     * 更新文字提取文档
     */
    suspend fun update(entity: TextExtractEntity): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val updated = entity.copy(updatedAt = System.currentTimeMillis())
            textExtractDao.update(updated)
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "更新文字提取文档失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 重命名文字提取文档
     */
    suspend fun rename(id: String, newTitle: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val entity = textExtractDao.getById(id) ?: return@withContext Result.failure(Exception("文档不存在"))
            val updated = entity.copy(title = newTitle, updatedAt = System.currentTimeMillis())
            textExtractDao.update(updated)
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "重命名文字提取文档失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 更新 OCR 内容
     */
    suspend fun updateOcrContent(id: String, newContent: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val entity = textExtractDao.getById(id) ?: return@withContext Result.failure(Exception("文档不存在"))
            val updated = entity.copy(ocrContent = newContent, updatedAt = System.currentTimeMillis())
            textExtractDao.update(updated)
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "更新OCR内容失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 更新 OCR 内容（同步版本，供 Java 调用）
     * 仅用于本地文字提取文档（TextExtractEntity）
     */
    fun updateOcrContentSync(id: String, newContent: String) = runBlocking(Dispatchers.IO) {
        try {
            val entity = textExtractDao.getById(id) ?: throw Exception("文档不存在")
            val updated = entity.copy(ocrContent = newContent, updatedAt = System.currentTimeMillis())
            textExtractDao.update(updated)
        } catch (e: Exception) {
            Log.e(TAG, "更新OCR内容失败: ${e.message}", e)
            throw e
        }
    }

    /**
     * 更新云端文档的 OCR 内容（同步版本，供 Java 调用）
     * 用于云端文字提取文档（DocumentEntity with docType="text"）
     */
    fun updateCloudDocumentOcrContentSync(docId: String, newContent: String) = runBlocking(Dispatchers.IO) {
        try {
            val entity = documentDao.getDocumentById(docId) ?: throw Exception("云端文档不存在")
            val updated = entity.copy(
                ocrContent = newContent,
                updatedAt = System.currentTimeMillis(),
                isDirty = true // 标记为脏数据，等待同步
            )
            documentDao.insertDocument(updated)
            Log.d(TAG, "云端文档 ocrContent 已更新: $docId")
        } catch (e: Exception) {
            Log.e(TAG, "更新云端文档 OCR 内容失败: ${e.message}", e)
            throw e
        }
    }

    /**
     * 删除文字提取文档
     */
    suspend fun delete(id: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val entity = textExtractDao.getById(id)
            if (entity != null) {
                // 删除文件
                val imageFile = File(entity.imagePath)
                val docDir = imageFile.parentFile
                if (docDir?.exists() == true) {
                    docDir.deleteRecursively()
                }
            }
            textExtractDao.deleteById(id)
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "删除文字提取文档失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 批量删除文字提取文档
     */
    suspend fun deleteByIds(ids: List<String>): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            ids.forEach { id ->
                val entity = textExtractDao.getById(id)
                if (entity != null) {
                    val imageFile = File(entity.imagePath)
                    val docDir = imageFile.parentFile
                    if (docDir?.exists() == true) {
                        docDir.deleteRecursively()
                    }
                }
            }
            textExtractDao.deleteByIds(ids)
            Result.success(Unit)
        } catch (e: Exception) {
            Log.e(TAG, "批量删除文字提取文档失败: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 获取文档数量
     */
    suspend fun getCount(): Int {
        return textExtractDao.getCount()
    }

    /**
     * 生成缩略图
     */
    private fun generateThumbnail(imagePath: String, destDir: File): String? {
        return try {
            val options = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            BitmapFactory.decodeFile(imagePath, options)

            val targetSize = 200
            val scale = maxOf(
                options.outWidth / targetSize,
                options.outHeight / targetSize
            ).coerceAtLeast(1)

            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = scale
            }
            val bitmap = BitmapFactory.decodeFile(imagePath, decodeOptions) ?: return null

            val thumbFile = File(destDir, "thumb.jpg")
            FileOutputStream(thumbFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 80, fos)
            }
            bitmap.recycle()

            thumbFile.absolutePath
        } catch (e: Exception) {
            Log.e(TAG, "生成缩略图失败: ${e.message}", e)
            null
        }
    }
}
