package com.example.lumiscan.data.repository

import android.content.Context
import android.util.Log
import com.example.lumiscan.core.manager.OSSManager
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.api.ExportApi
import com.example.lumiscan.data.remote.api.ShareResponse
import com.example.lumiscan.data.remote.dto.CreateFormatRequest
import com.example.lumiscan.data.remote.dto.ExportDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 导出仓库
 * 管理文档导出、格式转换和分享功能
 */
class ExportRepository(private val context: Context) {

    companion object {
        private const val TAG = "ExportRepository"
    }

    private val exportApi: ExportApi = RetrofitClient.getInstance().exportApi
    private val documentApi = RetrofitClient.getInstance().getDocumentApi()
    private val ossManager by lazy { OSSManager.getInstance(context) }

    /**
     * 创建公开分享
     */
    suspend fun createPublicShare(
        documentId: String,
        password: String? = null,
        expireAt: String? = null,
        maxViewCount: Int? = null
    ): Result<ShareResponse> = withContext(Dispatchers.IO) {
        val token = SessionManager.token(context)
        if (token.isNullOrEmpty()) {
            return@withContext Result.failure(Exception("未登录"))
        }

        try {
            val request = com.example.lumiscan.data.remote.api.ShareRequest(
                password = password,
                expireAt = expireAt,
                maxViewCount = maxViewCount
            )

            val response = exportApi.createPublicShare("Bearer $token", documentId, request)

            if (response.isSuccessful && response.body()?.code == 0) {
                val data = response.body()?.data
                if (data != null) {
                    return@withContext Result.success(data)
                }
            }
            return@withContext Result.failure(
                Exception(response.body()?.message ?: "创建分享失败")
            )
        } catch (e: Exception) {
            Log.e(TAG, "Create public share error", e)
            return@withContext Result.failure(e)
        }
    }

    /**
     * 获取分享列表
     */
    suspend fun getShares(): Result<List<com.example.lumiscan.data.remote.api.ShareItem>> =
        withContext(Dispatchers.IO) {
        val token = SessionManager.token(context)
        if (token.isNullOrEmpty()) {
            return@withContext Result.failure(Exception("未登录"))
        }

        try {
            val response = exportApi.getShares("Bearer $token")
            if (response.isSuccessful && response.body()?.code == 0) {
                val list = response.body()?.data?.list ?: emptyList()
                return@withContext Result.success(list)
            }
            return@withContext Result.failure(
                Exception(response.body()?.message ?: "获取分享列表失败")
            )
        } catch (e: Exception) {
            Log.e(TAG, "Get shares error", e)
            return@withContext Result.failure(e)
        }
    }

    /**
     * 删除分享
     */
    suspend fun deleteShare(shareId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val token = SessionManager.token(context)
        if (token.isNullOrEmpty()) {
            return@withContext Result.failure(Exception("未登录"))
        }

        try {
            val response = exportApi.deleteShare("Bearer $token", shareId)
            if (response.isSuccessful && response.body()?.code == 0) {
                return@withContext Result.success(Unit)
            }
            return@withContext Result.failure(
                Exception(response.body()?.message ?: "删除分享失败")
            )
        } catch (e: Exception) {
            Log.e(TAG, "Delete share error", e)
            return@withContext Result.failure(e)
        }
    }

    // ========== 跨设备格式同步相关方法 ==========

    /**
     * 从云端获取文档已生成的格式列表
     * @param documentId 文档ID（云端ID）
     * @return 格式信息列表，如果获取失败返回空列表
     */
    suspend fun getDocumentFormats(documentId: String): List<ExportDto.DocumentFormatInfo> = withContext(Dispatchers.IO) {
        val token = SessionManager.token(context)
        if (token.isNullOrEmpty()) {
            Log.d(TAG, "getDocumentFormats: 未登录，返回空列表")
            return@withContext emptyList()
        }

        try {
            val response = documentApi.getDocumentFormats("Bearer $token", documentId)
            if (response.isSuccessful && response.body()?.code == 0) {
                // 服务端返回 formats 是 Map 结构，需要转换
                val formatsMap = response.body()?.data
                val formats = formatsMap?.toFormatList() ?: emptyList()
                Log.d(TAG, "getDocumentFormats: 获取到 ${formats.size} 个格式")
                formats.forEach { format ->
                    Log.d(TAG, "  - ${format.format}: status=${format.status}, downloadPath=${format.downloadPath?.take(80)}")
                }
                return@withContext formats
            } else {
                Log.w(TAG, "getDocumentFormats: 获取失败 - ${response.body()?.message}")
                return@withContext emptyList()
            }
        } catch (e: Exception) {
            Log.e(TAG, "getDocumentFormats: 异常 - ${e.message}", e)
            return@withContext emptyList()
        }
    }

    /**
     * 获取指定格式的云端URL（直接从 formats Map 获取，更高效）
     * @param documentId 文档ID（云端ID）
     * @param formatType 格式类型（word, excel, pdf）
     * @return 下载URL，如果不存在返回null
     */
    suspend fun getCloudFormatUrl(documentId: String, formatType: String): String? = withContext(Dispatchers.IO) {
        Log.d(TAG, ">>> getCloudFormatUrl: 开始请求 GET /documents/$documentId/formats (formatType=$formatType)")
        val token = SessionManager.token(context)
        if (token.isNullOrEmpty()) {
            Log.d(TAG, "getCloudFormatUrl: 未登录，跳过请求")
            return@withContext null
        }

        try {
            val response = documentApi.getDocumentFormats("Bearer $token", documentId)
            Log.d(TAG, "<<< getCloudFormatUrl: 响应码=${response.code()}, 成功=${response.isSuccessful}")
            if (response.isSuccessful && response.body()?.code == 0) {
                val url = response.body()?.data?.getFormatUrl(formatType)
                Log.d(TAG, "<<< getCloudFormatUrl: $formatType URL = ${url?.take(80)}")
                return@withContext url
            } else {
                Log.w(TAG, "<<< getCloudFormatUrl: 获取失败 - code=${response.code()}, message=${response.body()?.message}")
                return@withContext null
            }
        } catch (e: Exception) {
            Log.e(TAG, "<<< getCloudFormatUrl: 异常 - ${e.message}", e)
            return@withContext null
        }
    }

    /**
     * 上传格式文件到OSS并同步到服务端
     * @param documentId 文档ID（云端ID）
     * @param formatType 格式类型（word, excel）
     * @param localFile 本地文件
     * @return 上传成功返回OSS URL，失败返回null
     */
    suspend fun uploadFormatToCloud(
        documentId: String,
        formatType: String,
        localFile: File
    ): String? = withContext(Dispatchers.IO) {
        val token = SessionManager.token(context)
        if (token.isNullOrEmpty()) {
            Log.w(TAG, "uploadFormatToCloud: 未登录，跳过上传")
            return@withContext null
        }

        try {
            // 1. 上传到OSS
            Log.d(TAG, "uploadFormatToCloud: 开始上传 $formatType 到OSS...")
            val ossResult = ossManager.uploadFile(localFile.absolutePath, "format")
            val ossUrl = ossResult.getOrNull()

            if (ossUrl.isNullOrEmpty()) {
                Log.e(TAG, "uploadFormatToCloud: OSS上传失败 - ${ossResult.exceptionOrNull()?.message}")
                return@withContext null
            }

            Log.d(TAG, "uploadFormatToCloud: OSS上传成功 - $ossUrl")

            // 2. 同步到服务端（使用新的 POST /documents/{docId}/formats API）
            Log.d(TAG, ">>> uploadFormatToCloud: sync via PUT /documents/$documentId/formats/$formatType/upload")
            val request = CreateFormatRequest(
                formatType = formatType,
                fileUrl = ossUrl,
                fileSize = localFile.length()
            )
            Log.d(TAG, ">>> uploadFormatToCloud: request = {format_type: $formatType, file_url: ${ossUrl.take(80)}..., file_size: ${localFile.length()}}")

            val response = documentApi.uploadDocumentFormat(
                "Bearer $token",
                documentId,
                formatType,
                request
            )

            Log.d(TAG, "<<< uploadFormatToCloud: HTTP ${response.code()}, isSuccessful=${response.isSuccessful}")
            Log.d(TAG, "<<< uploadFormatToCloud: body code=${response.body()?.code}, message=${response.body()?.message}")

            if (response.isSuccessful && response.body()?.code == 0) {
                Log.d(TAG, "✅ uploadFormatToCloud: sync success - $formatType")
                return@withContext ossUrl
            } else {
                Log.e(TAG, "❌ uploadFormatToCloud: sync failed - HTTP ${response.code()}, code=${response.body()?.code}, message=${response.body()?.message}")
                Log.w(TAG, "uploadFormatToCloud: fallback to POST /documents/$documentId/formats")
                val fallbackResponse = documentApi.createDocumentFormat(
                    "Bearer $token",
                    documentId,
                    request
                )
                Log.d(TAG, "<<< uploadFormatToCloud(fallback): HTTP ${fallbackResponse.code()}, isSuccessful=${fallbackResponse.isSuccessful}")
                Log.d(TAG, "<<< uploadFormatToCloud(fallback): body code=${fallbackResponse.body()?.code}, message=${fallbackResponse.body()?.message}")
                if (fallbackResponse.isSuccessful && fallbackResponse.body()?.code == 0) {
                    Log.d(TAG, "✅ uploadFormatToCloud: fallback sync success - $formatType")
                }
                return@withContext ossUrl
            }
        } catch (e: Exception) {
            Log.e(TAG, "uploadFormatToCloud: 异常 - ${e.message}", e)
            return@withContext null
        }
    }

    /**
     * 从云端下载格式文件
     * @param downloadUrl 下载URL
     * @param formatType 格式类型（word, excel）
     * @param documentId 文档ID（用于命名）
     * @param targetDir 目标目录
     * @return 下载后的本地文件，失败返回null
     */
    suspend fun downloadFormatFromCloud(
        downloadUrl: String,
        formatType: String,
        documentId: String,
        targetDir: File
    ): File? = withContext(Dispatchers.IO) {
        try {
            // 对URL进行签名（如果是OSS私有桶URL）
            val signedUrl = try {
                ossManager.generateSignedUrlWithAutoRefresh(downloadUrl)
            } catch (e: Exception) {
                Log.w(TAG, "URL签名失败，使用原URL: ${e.message}")
                downloadUrl
            }

            val extension = when (formatType) {
                "word" -> "docx"
                "excel" -> "xlsx"
                else -> formatType
            }

            val fileName = "${documentId.hashCode()}_cloud.$extension"
            val targetFile = File(targetDir, fileName)

            Log.d(TAG, "downloadFormatFromCloud: 开始下载 $formatType...")
            Log.d(TAG, "downloadFormatFromCloud: URL = ${signedUrl.take(100)}...")
            Log.d(TAG, "downloadFormatFromCloud: 目标文件 = ${targetFile.absolutePath}")

            val client = OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .build()

            val request = Request.Builder()
                .url(signedUrl)
                .build()

            val response = client.newCall(request).execute()
            if (response.isSuccessful) {
                response.body?.let { body ->
                    targetFile.outputStream().use { output ->
                        body.byteStream().use { input ->
                            input.copyTo(output)
                        }
                    }
                    Log.d(TAG, "downloadFormatFromCloud: 下载成功，大小=${targetFile.length()}")
                    return@withContext targetFile
                }
            } else {
                Log.e(TAG, "downloadFormatFromCloud: 下载失败，状态码=${response.code}")
            }
            return@withContext null
        } catch (e: Exception) {
            Log.e(TAG, "downloadFormatFromCloud: 异常 - ${e.message}", e)
            return@withContext null
        }
    }
}
