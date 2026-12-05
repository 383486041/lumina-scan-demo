package com.example.lumiscan.core.manager

import android.content.Context
import android.net.Uri
import android.util.Log
import com.alibaba.sdk.android.oss.ClientConfiguration
import com.alibaba.sdk.android.oss.ClientException
import com.alibaba.sdk.android.oss.OSS
import com.alibaba.sdk.android.oss.OSSClient
import com.alibaba.sdk.android.oss.ServiceException
import com.alibaba.sdk.android.oss.callback.OSSProgressCallback
import com.alibaba.sdk.android.oss.common.auth.OSSCredentialProvider
import com.alibaba.sdk.android.oss.common.auth.OSSFederationCredentialProvider
import com.alibaba.sdk.android.oss.common.auth.OSSFederationToken
import com.alibaba.sdk.android.oss.model.PutObjectRequest
import com.alibaba.sdk.android.oss.model.PutObjectResult
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.dto.OssTokenResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * OSS错误类型
 */
enum class OSSErrorType {
    TOKEN_EXPIRED,      // Token过期（需要重新登录）
    NETWORK_ERROR,      // 网络错误
    UPLOAD_FAILED,      // 上传失败（其他原因）
    NOT_LOGGED_IN,      // 未登录
    UNKNOWN             // 未知错误
}

/**
 * OSS异常，包含错误类型和用户友好的错误信息
 */
class OSSException(
    val errorType: OSSErrorType,
    val userFriendlyMessage: String,
    cause: Throwable? = null
) : Exception(userFriendlyMessage, cause)

/**
 * OSS管理器
 * 负责阿里云OSS文件上传
 */
class OSSManager(private val context: Context) {

    companion object {
        private const val TAG = "OSSManager"

        // Token刷新策略常量
        private const val TOKEN_REFRESH_ADVANCE_MS = 5 * 60 * 1000L  // 提前5分钟刷新
        private const val TOKEN_MAX_AGE_MS = 50 * 60 * 1000L         // Token最大使用时间50分钟（保底机制）

        @Volatile
        private var instance: OSSManager? = null

        fun getInstance(context: Context): OSSManager {
            return instance ?: synchronized(this) {
                instance ?: OSSManager(context.applicationContext).also { instance = it }
            }
        }

        /**
         * 获取用户友好的错误信息
         * 将任意异常转换为用户可理解的提示文本
         * @param throwable 原始异常
         * @return 用户友好的错误信息
         */
        fun getUserFriendlyError(throwable: Throwable?): String {
            if (throwable == null) return "操作失败，请稍后重试"

            // 如果已经是 OSSException，直接返回用户友好信息
            if (throwable is OSSException) {
                return throwable.userFriendlyMessage
            }

            // 检查错误信息中是否包含OSS相关关键词
            val message = throwable.message?.lowercase() ?: ""
            return when {
                // Token/签名过期
                message.contains("expired")
                    || message.contains("invalidaccesskeyid")
                    || message.contains("securitytokenexpired")
                    || message.contains("accessdenied")
                    || message.contains("signature")
                    || message.contains("token")
                    || message.contains("凭证") -> "登录过期，请重新登录"

                // 网络错误
                message.contains("network")
                    || message.contains("timeout")
                    || message.contains("connect")
                    || message.contains("socket")
                    || message.contains("unreachable")
                    || message.contains("网络") -> "网络连接失败，请检查网络设置"

                // 未登录
                message.contains("未登录")
                    || message.contains("not logged in") -> "请先登录"

                // 其他错误
                else -> "操作失败，请稍后重试"
            }
        }

        /**
         * 判断是否是需要重新登录的错误
         */
        fun isLoginRequiredError(throwable: Throwable?): Boolean {
            if (throwable == null) return false

            if (throwable is OSSException) {
                return throwable.errorType == OSSErrorType.TOKEN_EXPIRED
                    || throwable.errorType == OSSErrorType.NOT_LOGGED_IN
            }

            val message = throwable.message?.lowercase() ?: ""
            return message.contains("expired")
                || message.contains("invalidaccesskeyid")
                || message.contains("securitytokenexpired")
                || message.contains("accessdenied")
                || message.contains("token")
                || message.contains("凭证")
                || message.contains("未登录")
        }
    }

    private val ossApi = RetrofitClient.getInstance().ossApi
    private var ossClient: OSS? = null
    private var currentTokenResponse: OssTokenResponse? = null
    private var tokenExpirationTime: Long = 0
    private var tokenFetchTime: Long = 0  // Token获取时间，用于保底机制

    /**
     * 上传文件到OSS
     * @param localFilePath 本地文件路径
     * @param fileType 文件类型（用于生成OSS路径）："image", "document", "avatar"等
     * @param progressCallback 上传进度回调
     * @return OSS文件URL
     */
    suspend fun uploadFile(
        localFilePath: String,
        fileType: String = "image",
        progressCallback: ((progress: Int) -> Unit)? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            // 1. 检查文件
            val file = File(localFilePath)
            if (!file.exists() || !file.isFile) {
                return@withContext Result.failure(Exception("文件不存在: $localFilePath"))
            }

            // 2. 获取或刷新OSS凭证
            val tokenResponse = getValidOssToken().getOrElse { 
                return@withContext Result.failure(it)
            }

            // 3. 初始化OSS客户端
            val client = getOrCreateOssClient(tokenResponse)

            // 4. 生成OSS对象路径
            val objectKey = generateObjectKey(file, fileType, tokenResponse.uploadPath)
            Log.d(TAG, "Uploading to OSS: $objectKey")

            // 5. 创建上传请求
            val putRequest = PutObjectRequest(tokenResponse.bucket, objectKey, localFilePath)

            // 6. 设置进度回调
            progressCallback?.let { callback ->
                putRequest.progressCallback = OSSProgressCallback<PutObjectRequest> { _, currentSize, totalSize ->
                    val progress = ((currentSize * 100) / totalSize).toInt()
                    callback(progress)
                    Log.d(TAG, "Upload progress: $progress% ($currentSize/$totalSize)")
                }
            }

            // 7. 执行上传
            uploadFileInternal(client, putRequest)

            // 8. 构建完整URL
            val fileUrl = buildFileUrl(tokenResponse, objectKey)
            Log.d(TAG, "Upload success: $fileUrl")

            Result.success(fileUrl)
        } catch (e: Exception) {
            Log.e(TAG, "Upload failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 上传文件到OSS，使用指定对象路径。
     * 会自动追加 uploadPath 前缀，确保符合服务端下发的上传策略。
     *
     * @param localFilePath 本地文件路径
     * @param objectKey 指定对象路径（例如 id_photo_processed/{photoId}/xxx.jpg）
     * @param progressCallback 上传进度回调
     * @return OSS文件URL
     */
    suspend fun uploadFileWithObjectKey(
        localFilePath: String,
        objectKey: String,
        progressCallback: ((progress: Int) -> Unit)? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val file = File(localFilePath)
            if (!file.exists() || !file.isFile) {
                return@withContext Result.failure(Exception("文件不存在: $localFilePath"))
            }

            val tokenResponse = getValidOssToken().getOrElse {
                return@withContext Result.failure(it)
            }
            val client = getOrCreateOssClient(tokenResponse)

            val normalizedObjectKey = normalizeObjectKey(tokenResponse.uploadPath, objectKey)
            Log.d(TAG, "Uploading to OSS with custom objectKey: $normalizedObjectKey")

            val putRequest = PutObjectRequest(tokenResponse.bucket, normalizedObjectKey, localFilePath)
            progressCallback?.let { callback ->
                putRequest.progressCallback = OSSProgressCallback<PutObjectRequest> { _, currentSize, totalSize ->
                    val progress = if (totalSize > 0) ((currentSize * 100) / totalSize).toInt() else 0
                    callback(progress)
                }
            }

            uploadFileInternal(client, putRequest)
            val fileUrl = buildFileUrl(tokenResponse, normalizedObjectKey)
            Result.success(fileUrl)
        } catch (e: Exception) {
            Log.e(TAG, "Upload with custom objectKey failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 批量上传文件
     * @param localFilePaths 本地文件路径列表
     * @param fileType 文件类型
     * @param progressCallback 总体进度回调
     * @return OSS文件URL列表
     */
    suspend fun uploadFiles(
        localFilePaths: List<String>,
        fileType: String = "image",
        progressCallback: ((current: Int, total: Int) -> Unit)? = null
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        try {
            val uploadedUrls = mutableListOf<String>()
            
            localFilePaths.forEachIndexed { index, path ->
                progressCallback?.invoke(index, localFilePaths.size)
                
                val result = uploadFile(path, fileType)
                if (result.isSuccess) {
                    uploadedUrls.add(result.getOrThrow())
                } else {
                    // 如果某个文件上传失败，返回失败
                    return@withContext Result.failure(
                        result.exceptionOrNull() ?: Exception("上传文件失败: $path")
                    )
                }
            }
            
            progressCallback?.invoke(localFilePaths.size, localFilePaths.size)
            Result.success(uploadedUrls)
        } catch (e: Exception) {
            Log.e(TAG, "Batch upload failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 获取有效的OSS Token
     * 刷新策略：
     * 1. 提前5分钟刷新（基于服务器返回的过期时间）
     * 2. 保底机制：无论服务器返回什么过期时间，token使用超过50分钟必须刷新
     */
    private suspend fun getValidOssToken(): Result<OssTokenResponse> = withContext(Dispatchers.IO) {
        try {
            val currentTime = System.currentTimeMillis()

            // 检查是否有缓存的token
            if (currentTokenResponse != null) {
                val tokenAge = currentTime - tokenFetchTime
                val timeUntilExpiry = tokenExpirationTime - currentTime

                // 条件1：基于服务器过期时间，提前5分钟刷新
                val notExpiringSoon = timeUntilExpiry > TOKEN_REFRESH_ADVANCE_MS
                // 条件2：保底机制 - token使用时间不超过50分钟
                val notTooOld = tokenAge < TOKEN_MAX_AGE_MS

                if (notExpiringSoon && notTooOld) {
                    Log.d(TAG, "Using cached OSS token (age: ${tokenAge / 1000}s, expires in: ${timeUntilExpiry / 1000}s)")
                    return@withContext Result.success(currentTokenResponse!!)
                }

                // 记录刷新原因
                val reason = when {
                    !notExpiringSoon -> "approaching expiration"
                    !notTooOld -> "max age exceeded (${tokenAge / 1000}s > ${TOKEN_MAX_AGE_MS / 1000}s)"
                    else -> "unknown"
                }
                Log.d(TAG, "Token refresh needed: $reason")
            }

            // 获取登录token
            val authToken = SessionManager.token(context)
            if (authToken.isNullOrEmpty()) {
                return@withContext Result.failure(Exception("未登录，无法获取OSS凭证"))
            }

            // 请求新的OSS token
            Log.d(TAG, "Fetching new OSS token from server...")
            val call = ossApi.getStsToken("Bearer $authToken")
            val response = suspendCancellableCoroutine<Result<OssTokenResponse>> { continuation ->
                try {
                    val result = call.execute()
                    if (result.isSuccessful && result.body()?.code == 0) {
                        val tokenData = result.body()?.data
                        if (tokenData != null) {
                            continuation.resume(Result.success(tokenData))
                        } else {
                            continuation.resume(Result.failure(Exception("OSS凭证数据为空")))
                        }
                    } else {
                        val errorMsg = result.body()?.message ?: "获取OSS凭证失败"
                        continuation.resume(Result.failure(Exception(errorMsg)))
                    }
                } catch (e: Exception) {
                    continuation.resume(Result.failure(e))
                }
            }

            if (response.isSuccess) {
                val tokenResponse = response.getOrThrow()
                currentTokenResponse = tokenResponse
                tokenFetchTime = System.currentTimeMillis()  // 记录获取时间，用于保底机制
                // 解析过期时间（假设返回ISO8601格式）
                tokenExpirationTime = parseExpirationTime(tokenResponse.expiration)
                Log.d(TAG, "OSS token fetched successfully, expires at: ${Date(tokenExpirationTime)}, max age: ${TOKEN_MAX_AGE_MS / 1000}s")
            }

            response
        } catch (e: Exception) {
            Log.e(TAG, "Failed to get OSS token: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * 获取或创建OSS客户端
     * 使用动态凭证提供者，始终从 currentTokenResponse 获取最新token
     */
    private fun getOrCreateOssClient(tokenResponse: OssTokenResponse): OSS {
        if (ossClient != null) {
            return ossClient!!
        }

        // 创建动态凭证提供者 - 每次从 currentTokenResponse 获取最新token
        val credentialProvider = object : OSSFederationCredentialProvider() {
            override fun getFederationToken(): OSSFederationToken {
                // 使用 currentTokenResponse 而非闭包捕获的 tokenResponse
                // 这样当 getValidOssToken() 刷新 token 后，这里能获取到最新的凭证
                val latestToken = currentTokenResponse ?: tokenResponse
                return OSSFederationToken(
                    latestToken.accessKeyId,
                    latestToken.accessKeySecret,
                    latestToken.stsToken,
                    latestToken.expiration
                )
            }
        }

        // 配置
        val conf = ClientConfiguration().apply {
            connectionTimeout = 15 * 1000 // 连接超时15秒
            socketTimeout = 15 * 1000 // socket超时15秒
            maxConcurrentRequest = 5 // 最大并发请求数
            maxErrorRetry = 2 // 失败后最多重试2次
        }

        // 创建OSS客户端
        val endpoint = "https://${tokenResponse.region}.aliyuncs.com"
        ossClient = OSSClient(context, endpoint, credentialProvider, conf)
        
        Log.d(TAG, "OSS client created with endpoint: $endpoint, bucket: ${tokenResponse.bucket}")
        return ossClient!!
    }

    /**
     * 内部上传文件方法
     */
    private suspend fun uploadFileInternal(
        client: OSS,
        request: PutObjectRequest
    ): PutObjectResult = suspendCancellableCoroutine { continuation ->
        try {
            val task = client.asyncPutObject(request, object : com.alibaba.sdk.android.oss.callback.OSSCompletedCallback<PutObjectRequest, PutObjectResult> {
                override fun onSuccess(request: PutObjectRequest, result: PutObjectResult) {
                    Log.d(TAG, "OSS upload success: ${request.objectKey}")
                    continuation.resume(result)
                }

                override fun onFailure(
                    request: PutObjectRequest,
                    clientException: ClientException?,
                    serviceException: ServiceException?
                ) {
                    val error = clientException ?: serviceException
                    Log.e(TAG, "OSS upload failed - clientException: ${clientException?.message}, serviceException: ${serviceException?.errorCode} - ${serviceException?.message}")

                    // 转换为用户友好的错误
                    val ossException = convertToOSSException(clientException, serviceException)
                    continuation.resumeWithException(ossException)
                }
            })

            continuation.invokeOnCancellation {
                task.cancel()
                Log.d(TAG, "OSS upload cancelled")
            }
        } catch (e: Exception) {
            continuation.resumeWithException(e)
        }
    }

    /**
     * 生成OSS对象路径
     * 格式: uploadPath/filename（不再追加fileType/date层级，以符合后端白名单）
     * 参考头像上传流程的做法
     */
    private fun generateObjectKey(file: File, fileType: String, uploadPath: String): String {
        val timestamp = System.currentTimeMillis()
        val randomString = UUID.randomUUID().toString().substring(0, 8)
        val extension = file.extension.ifEmpty { "bin" }
        // ???? avatar_ ?????????????
        val filename = if (fileType == "avatar") {
            "avatar_${randomString}.${extension}"
        } else {
            "${timestamp}_${randomString}.${extension}"
        }

        val cleanUploadPath = uploadPath.trimEnd('/')
        return "$cleanUploadPath/$filename"
    }

    private fun normalizeObjectKey(uploadPath: String, requestedObjectKey: String): String {
        val cleanUploadPath = uploadPath.trim().trim('/')
        val cleanRequested = requestedObjectKey.trim().trimStart('/')
        if (cleanUploadPath.isBlank()) return cleanRequested
        return if (cleanRequested == cleanUploadPath || cleanRequested.startsWith("$cleanUploadPath/")) {
            cleanRequested
        } else {
            "$cleanUploadPath/$cleanRequested"
        }
    }

    /**
     * 构建文件完整URL
     * 优先使用CDN域名，否则使用OSS基础URL
     */
    private fun buildFileUrl(tokenResponse: OssTokenResponse, objectKey: String): String {
        val baseUrl = tokenResponse.cdnDomain?.takeIf { it.isNotBlank() }
            ?: tokenResponse.ossBaseUrl

        // 确保URL格式正确
        val cleanBaseUrl = baseUrl.trim().trimEnd('/')
        val cleanObjectKey = objectKey.trim().trimStart('/')

        return "$cleanBaseUrl/$cleanObjectKey"
    }

    /**
     * 生成带签名的临时访问URL
     * 用于服务端下载私有bucket中的文件
     * @param objectKey OSS对象路径
     * @param expireSeconds 签名有效期（秒），默认1小时
     * @return 签名URL
     */
    fun generateSignedUrl(objectKey: String, expireSeconds: Long = 3600): String? {
        val client = ossClient
        val tokenResponse = currentTokenResponse

        if (client == null || tokenResponse == null) {
            Log.w(TAG, "OSS client or token not initialized")
            return null
        }

        return try {
            // presignConstrainedObjectURL 参数：bucketName, objectKey, 过期时间(秒)
            val signedUrl = client.presignConstrainedObjectURL(
                tokenResponse.bucket,
                objectKey,
                expireSeconds
            )
            Log.d(TAG, "Generated signed URL for: $objectKey")
            signedUrl
        } catch (e: Exception) {
            Log.e(TAG, "Failed to generate signed URL: ${e.message}", e)
            null
        }
    }

    /**
     * 从CDN URL提取objectKey
     * 注意：需要移除URL中的查询参数（如签名参数），否则会导致双重编码问题
     */
    fun extractObjectKey(cdnUrl: String): String? {
        return try {
            val tokenResponse = currentTokenResponse ?: return null
            val cdnDomain = tokenResponse.cdnDomain?.trimEnd('/')
            val ossBaseUrl = tokenResponse.ossBaseUrl.trimEnd('/')

            // 先移除查询参数，避免签名参数被当作objectKey的一部分
            val urlWithoutQuery = cdnUrl.substringBefore("?")

            val rawObjectKey = when {
                cdnDomain != null && urlWithoutQuery.startsWith(cdnDomain) -> urlWithoutQuery.removePrefix("$cdnDomain/")
                urlWithoutQuery.startsWith(ossBaseUrl) -> urlWithoutQuery.removePrefix("$ossBaseUrl/")
                else -> null
            }

            // 保持服务端返回的编码路径，避免解码后与 OSS 对象 key 不一致
            rawObjectKey
        } catch (e: Exception) {
            Log.e(TAG, "Failed to extract object key: ${e.message}", e)
            null
        }
    }

    /**
     * 根据CDN URL生成签名URL
     */
    fun generateSignedUrlFromCdn(cdnUrl: String, expireSeconds: Long = 3600): String? {
        val objectKey = extractObjectKey(cdnUrl) ?: return null
        return generateSignedUrl(objectKey, expireSeconds)
    }

    /**
     * 根据CDN URL生成签名URL（带自动刷新凭证）
     * 用于需要访问私有bucket资源的场景，如头像加载
     * @param cdnUrl CDN URL
     * @param expireSeconds 签名有效期（秒）
     * @return 签名URL，失败返回原URL
     */
    suspend fun generateSignedUrlWithAutoRefresh(cdnUrl: String, expireSeconds: Long = 3600): String {
        // 如果URL为空或不是OSS URL，直接返回原URL
        if (cdnUrl.isBlank()) return cdnUrl

        // FORCE REFRESH: Always re-sign STS URLs to ensure the token is valid.
        // Even if the URL signature hasn't expired, the underlying STS token might have.
        // We rely on getValidOssToken() to ensure we have a fresh token for the new signature.

        return try {
            // 确保有有效的OSS凭证
            val tokenResult = getValidOssToken()
            if (tokenResult.isFailure) {
                Log.w(TAG, "Failed to get OSS token for signed URL, using original URL")
                return cdnUrl
            }

            // 确保OSS客户端已初始化
            val tokenResponse = tokenResult.getOrThrow()
            getOrCreateOssClient(tokenResponse)

            // 生成签名URL
            val signedUrl = generateSignedUrlFromCdn(cdnUrl, expireSeconds)
            if (signedUrl.isNullOrBlank()) {
                Log.w(TAG, "Failed to generate signed URL, using original URL")
                cdnUrl
            } else {
                Log.d(TAG, "Generated signed URL with auto refresh for: $cdnUrl")
                signedUrl
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error generating signed URL with auto refresh: ${e.message}", e)
            cdnUrl
        }
    }

    /**
     * 检查URL是否已过期或即将过期
     * @return true if expired or close to expiration (within 5 mins), false otherwise
     */
    private fun isUrlExpired(url: String): Boolean {
        return try {
            val uri = Uri.parse(url)
            val expiresStr = uri.getQueryParameter("Expires")
            // 如果没有Expires参数，视作需要重新签名（或者是永久URL，但在签名逻辑中我们假设它应该是签名的）
            // 但如果真的是永久URL，extractObjectKey会处理，重新签名也没坏处（除了多一次计算）
            if (expiresStr.isNullOrBlank()) return true

            val expires = expiresStr.toLong()
            val currentSeconds = System.currentTimeMillis() / 1000
            // 如果剩余时间少于5分钟，视为过期，提前刷新
            expires < (currentSeconds + 300)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to check url expiration: ${e.message}")
            true // 出错则视为过期
        }
    }

    /**
     * 判断URL是否需要签名（是否是私有OSS资源）
     */
    fun isPrivateOssUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        return url.contains("your-oss-bucket.oss-cn-hangzhou.aliyuncs.com") ||
               url.contains("cdn.example.com")
    }

    /**
     * Java 兼容方法：异步获取签名 URL
     * 用于 Java 代码中需要访问私有 OSS 资源的场景
     * @param cdnUrl 原始 CDN URL
     * @param onSuccess 成功回调，返回签名后的 URL
     * @param onError 失败回调，返回原始 URL
     */
    fun generateSignedUrlJava(
        cdnUrl: String,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        if (cdnUrl.isBlank() || !isPrivateOssUrl(cdnUrl)) {
            // 不需要签名的 URL 直接返回
            onSuccess(cdnUrl)
            return
        }

        GlobalScope.launch(Dispatchers.IO) {
            try {
                val signedUrl = generateSignedUrlWithAutoRefresh(cdnUrl)
                withContext(Dispatchers.Main) {
                    onSuccess(signedUrl)
                }
            } catch (e: Exception) {
                Log.e(TAG, "生成签名 URL 失败: ${e.message}", e)
                withContext(Dispatchers.Main) {
                    // 失败时返回原始 URL
                    onError(cdnUrl)
                }
            }
        }
    }

    /**
     * 解析过期时间字符串
     * 支持格式: ISO8601 (2025-01-01T00:00:00.000Z 或 2025-01-01T00:00:00Z) 或时间戳
     */
    private fun parseExpirationTime(expiration: String): Long {
        return try {
            if (expiration.contains("T")) {
                // ISO8601格式 - 支持有无毫秒
                val format = if (expiration.contains(".")) {
                    SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
                } else {
                    SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
                }
                format.timeZone = TimeZone.getTimeZone("UTC")
                format.parse(expiration)?.time ?: (System.currentTimeMillis() + 3600000)
            } else {
                // 时间戳格式
                expiration.toLongOrNull() ?: (System.currentTimeMillis() + 3600000)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse expiration time: $expiration", e)
            // 默认1小时后过期
            System.currentTimeMillis() + 3600000
        }
    }

    /**
     * 将OSS SDK异常转换为用户友好的OSSException
     */
    private fun convertToOSSException(
        clientException: ClientException?,
        serviceException: ServiceException?
    ): OSSException {
        // 服务端异常 - 通常是token/签名相关
        if (serviceException != null) {
            val errorCode = serviceException.errorCode?.uppercase() ?: ""
            val errorMessage = serviceException.message ?: ""

            // Token/签名过期相关的错误码
            val isTokenExpired = errorCode in listOf(
                "INVALIDACCESSKEYID",
                "SECURITYTOKENEXPIRED",
                "ACCESSDENIED",
                "SIGNATUREDOESNOTMATCH",
                "REQUESTTIMETTOOEWED",
                "INVALIDTOKEN"
            ) || errorMessage.contains("expired", ignoreCase = true)
              || errorMessage.contains("token", ignoreCase = true)
              || errorMessage.contains("signature", ignoreCase = true)

            if (isTokenExpired) {
                return OSSException(
                    errorType = OSSErrorType.TOKEN_EXPIRED,
                    userFriendlyMessage = "登录过期，请重新登录",
                    cause = serviceException
                )
            }
        }

        // 客户端异常 - 通常是网络问题
        if (clientException != null) {
            val message = clientException.message?.lowercase() ?: ""
            val isNetworkError = message.contains("network")
                || message.contains("timeout")
                || message.contains("connect")
                || message.contains("socket")
                || message.contains("unreachable")

            if (isNetworkError) {
                return OSSException(
                    errorType = OSSErrorType.NETWORK_ERROR,
                    userFriendlyMessage = "网络连接失败，请检查网络设置",
                    cause = clientException
                )
            }
        }

        // 其他错误
        return OSSException(
            errorType = OSSErrorType.UPLOAD_FAILED,
            userFriendlyMessage = "上传失败，请稍后重试",
            cause = clientException ?: serviceException
        )
    }

    /**
     * 清理资源
     */
    fun cleanup() {
        ossClient = null
        currentTokenResponse = null
        tokenExpirationTime = 0
        tokenFetchTime = 0
    }

    /**
     * 预热OSS Token
     * 在应用启动时调用，提前获取token，避免首次操作时的延迟
     * 在后台执行，不阻塞主线程，静默失败
     */
    fun preloadToken() {
        // 检查是否已登录
        val authToken = SessionManager.token(context)
        if (authToken.isNullOrEmpty()) {
            Log.d(TAG, "Skipping OSS token preload: user not logged in")
            return
        }

        GlobalScope.launch(Dispatchers.IO) {
            try {
                Log.d(TAG, "Preloading OSS token on app startup...")
                val result = getValidOssToken()
                if (result.isSuccess) {
                    Log.d(TAG, "OSS token preloaded successfully")
                } else {
                    Log.w(TAG, "OSS token preload failed: ${result.exceptionOrNull()?.message}")
                }
            } catch (e: Exception) {
                Log.w(TAG, "OSS token preload error: ${e.message}")
            }
        }
    }
}

