package com.example.lumiscan.util

import android.content.Context
import android.net.Uri
import android.widget.ImageView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.target.Target
import com.bumptech.glide.signature.ObjectKey
import com.example.lumiscan.core.manager.OSSManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.WeakHashMap

/**
 * OSS 图片加载工具类
 * 自动处理私有 OSS 图片的签名URL生成
 */
object OssImageLoader {

    private val latestRequestKeys = WeakHashMap<ImageView, String>()
    private val requestLock = Any()
    private val signedUrlCacheLock = Any()
    private val signedUrlCache = object : LinkedHashMap<String, SignedUrlEntry>(80, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SignedUrlEntry>?): Boolean {
            return size > 80
        }
    }

    private data class SignedUrlEntry(
        val url: String,
        val expiresAtMs: Long
    )

    /**
     * 加载 OSS 图片到 ImageView
     * 如果是私有 OSS URL，会自动生成签名URL后再加载
     *
     * @param context Context
     * @param imageUrl 图片URL（可能是OSS URL或其他URL）
     * @param imageView 目标ImageView
     * @param placeholder 占位图资源ID（可选）
     * @param errorImage 错误图资源ID（可选）
     */
    fun load(
        context: Context,
        imageUrl: String?,
        imageView: ImageView,
        placeholder: Int? = null,
        errorImage: Int? = null,
        cacheKey: String? = null
    ) {
        if (imageUrl.isNullOrBlank()) {
            placeholder?.let {
                imageView.setImageResource(it)
            }
            return
        }

        val requestKey = cacheKey?.takeIf { it.isNotBlank() } ?: imageUrl
        setLatestRequestKey(imageView, requestKey)

        val ossManager = OSSManager.getInstance(context)

        // 检查是否是私有 OSS URL
        if (ossManager.isPrivateOssUrl(imageUrl)) {
            // 异步生成签名URL后加载（带内存缓存，避免每次进入都重新签名/下载）
            CoroutineScope(Dispatchers.Main).launch {
                val signedUrl = withContext(Dispatchers.IO) {
                    getOrCreateSignedUrl(ossManager, imageUrl, requestKey)
                }
                if (isLatestRequestKey(imageView, requestKey)) {
                    loadWithGlide(context, signedUrl, imageView, placeholder, errorImage, cacheKey)
                }
            }
        } else {
            // 非私有URL直接加载
            if (isLatestRequestKey(imageView, requestKey)) {
                loadWithGlide(context, imageUrl, imageView, placeholder, errorImage, cacheKey)
            }
        }
    }

    /**
     * 使用协程加载 OSS 图片（挂起函数版本）
     * 适合在协程作用域中使用
     */
    suspend fun loadSuspend(
        context: Context,
        imageUrl: String?,
        imageView: ImageView,
        placeholder: Int? = null,
        errorImage: Int? = null,
        cacheKey: String? = null
    ) {
        if (imageUrl.isNullOrBlank()) {
            withContext(Dispatchers.Main) {
                placeholder?.let {
                    imageView.setImageResource(it)
                }
            }
            return
        }

        val requestKey = cacheKey?.takeIf { it.isNotBlank() } ?: imageUrl
        setLatestRequestKey(imageView, requestKey)

        val ossManager = OSSManager.getInstance(context)

        val finalUrl = if (ossManager.isPrivateOssUrl(imageUrl)) {
            withContext(Dispatchers.IO) {
                getOrCreateSignedUrl(ossManager, imageUrl, requestKey)
            }
        } else {
            imageUrl
        }

        withContext(Dispatchers.Main) {
            if (isLatestRequestKey(imageView, requestKey)) {
                loadWithGlide(context, finalUrl, imageView, placeholder, errorImage, cacheKey)
            }
        }
    }

    /**
     * 使用回调方式加载 OSS 图片
     * 适合 Java 代码或需要回调的场景
     */
    fun loadWithCallback(
        context: Context,
        imageUrl: String?,
        imageView: ImageView,
        placeholder: Int? = null,
        errorImage: Int? = null,
        onLoaded: (() -> Unit)? = null,
        cacheKey: String? = null
    ) {
        if (imageUrl.isNullOrBlank()) {
            placeholder?.let {
                imageView.setImageResource(it)
            }
            onLoaded?.invoke()
            return
        }

        val requestKey = cacheKey?.takeIf { it.isNotBlank() } ?: imageUrl
        setLatestRequestKey(imageView, requestKey)

        val ossManager = OSSManager.getInstance(context)

        if (ossManager.isPrivateOssUrl(imageUrl)) {
            val cachedSignedUrl = getSignedUrlFromCache(requestKey)
            if (cachedSignedUrl != null) {
                if (isLatestRequestKey(imageView, requestKey)) {
                    loadWithGlide(context, cachedSignedUrl, imageView, placeholder, errorImage, cacheKey)
                }
                onLoaded?.invoke()
            } else {
                ossManager.generateSignedUrlJava(
                    imageUrl,
                    onSuccess = { signedUrl ->
                        putSignedUrlToCache(requestKey, signedUrl)
                        if (isLatestRequestKey(imageView, requestKey)) {
                            loadWithGlide(context, signedUrl, imageView, placeholder, errorImage, cacheKey)
                        }
                        onLoaded?.invoke()
                    },
                    onError = { originalUrl ->
                        if (isLatestRequestKey(imageView, requestKey)) {
                            loadWithGlide(context, originalUrl, imageView, placeholder, errorImage, cacheKey)
                        }
                        onLoaded?.invoke()
                    }
                )
            }
        } else {
            if (isLatestRequestKey(imageView, requestKey)) {
                loadWithGlide(context, imageUrl, imageView, placeholder, errorImage, cacheKey)
            }
            onLoaded?.invoke()
        }
    }

    /**
     * 加载 OSS 图片并回调成功/失败
     */
    fun loadWithResult(
        context: Context,
        imageUrl: String?,
        imageView: ImageView,
        placeholder: Int? = null,
        errorImage: Int? = null,
        cacheKey: String? = null,
        onResult: ((Boolean) -> Unit)? = null
    ) {
        if (imageUrl.isNullOrBlank()) {
            placeholder?.let {
                imageView.setImageResource(it)
            }
            onResult?.invoke(false)
            return
        }

        val requestKey = cacheKey?.takeIf { it.isNotBlank() } ?: imageUrl
        setLatestRequestKey(imageView, requestKey)

        val ossManager = OSSManager.getInstance(context)

        if (ossManager.isPrivateOssUrl(imageUrl)) {
            CoroutineScope(Dispatchers.Main).launch {
                loadPrivateWithResignRetry(
                    context = context,
                    ossManager = ossManager,
                    originalUrl = imageUrl,
                    imageView = imageView,
                    requestKey = requestKey,
                    placeholder = placeholder,
                    errorImage = errorImage,
                    cacheKey = cacheKey,
                    onResult = onResult
                )
            }
        } else {
            if (isLatestRequestKey(imageView, requestKey)) {
                loadWithGlideAndListener(
                    context,
                    imageUrl,
                    imageView,
                    placeholder,
                    errorImage,
                    cacheKey,
                    onResult
                )
            }
        }
    }

    private suspend fun loadPrivateWithResignRetry(
        context: Context,
        ossManager: OSSManager,
        originalUrl: String,
        imageView: ImageView,
        requestKey: String,
        placeholder: Int?,
        errorImage: Int?,
        cacheKey: String?,
        onResult: ((Boolean) -> Unit)?
    ) {
        val signedUrl = withContext(Dispatchers.IO) {
            getOrCreateSignedUrl(ossManager, originalUrl, requestKey)
        }
        if (!isLatestRequestKey(imageView, requestKey)) return

        val baseCacheKey = cacheKey?.takeIf { it.isNotBlank() } ?: requestKey
        loadWithGlideAndListener(
            context = context,
            url = signedUrl,
            imageView = imageView,
            placeholder = placeholder,
            errorImage = errorImage,
            cacheKey = baseCacheKey,
            onResult = { success ->
                if (success || !isLatestRequestKey(imageView, requestKey)) {
                    onResult?.invoke(success)
                    return@loadWithGlideAndListener
                }

                CoroutineScope(Dispatchers.Main).launch {
                    if (!isLatestRequestKey(imageView, requestKey)) return@launch
                    Glide.with(context).clear(imageView)
                    val refreshedSignedUrl = withContext(Dispatchers.IO) {
                        clearSignedUrlFromCache(requestKey)
                        getOrCreateSignedUrl(ossManager, originalUrl, requestKey)
                    }
                    if (!isLatestRequestKey(imageView, requestKey)) return@launch

                    loadWithGlideAndListener(
                        context = context,
                        url = refreshedSignedUrl,
                        imageView = imageView,
                        placeholder = placeholder,
                        errorImage = errorImage,
                        cacheKey = "$baseCacheKey|resign_retry_1",
                        onResult = onResult
                    )
                }
            }
        )
    }

    /**
     * 使用 Glide 加载图片
     */
    private fun loadWithGlide(
        context: Context,
        url: String,
        imageView: ImageView,
        placeholder: Int?,
        errorImage: Int?,
        cacheKey: String?
    ) {
        var requestBuilder = Glide.with(context)
            .load(url)

        cacheKey?.takeIf { it.isNotBlank() }?.let {
            requestBuilder = requestBuilder.signature(ObjectKey(it))
        }

        placeholder?.let {
            requestBuilder = requestBuilder.placeholder(it)
        }

        errorImage?.let {
            requestBuilder = requestBuilder.error(it)
        }

        requestBuilder.into(imageView)
    }

    private fun loadWithGlideAndListener(
        context: Context,
        url: String,
        imageView: ImageView,
        placeholder: Int?,
        errorImage: Int?,
        cacheKey: String?,
        onResult: ((Boolean) -> Unit)?
    ) {
        var requestBuilder = Glide.with(context)
            .load(url)

        cacheKey?.takeIf { it.isNotBlank() }?.let {
            requestBuilder = requestBuilder.signature(ObjectKey(it))
        }

        placeholder?.let {
            requestBuilder = requestBuilder.placeholder(it)
        }

        errorImage?.let {
            requestBuilder = requestBuilder.error(it)
        }

        requestBuilder
            .listener(object : RequestListener<android.graphics.drawable.Drawable> {
                override fun onLoadFailed(
                    e: GlideException?,
                    model: Any?,
                    target: Target<android.graphics.drawable.Drawable>?,
                    isFirstResource: Boolean
                ): Boolean {
                    onResult?.invoke(false)
                    return false
                }

                override fun onResourceReady(
                    resource: android.graphics.drawable.Drawable?,
                    model: Any?,
                    target: Target<android.graphics.drawable.Drawable>?,
                    dataSource: DataSource?,
                    isFirstResource: Boolean
                ): Boolean {
                    onResult?.invoke(true)
                    return false
                }
            })
            .into(imageView)
    }

    private fun setLatestRequestKey(imageView: ImageView, key: String) {
        synchronized(requestLock) {
            latestRequestKeys[imageView] = key
        }
    }

    private fun isLatestRequestKey(imageView: ImageView, key: String): Boolean {
        synchronized(requestLock) {
            return latestRequestKeys[imageView] == key
        }
    }

    private suspend fun getOrCreateSignedUrl(
        ossManager: OSSManager,
        imageUrl: String,
        requestKey: String
    ): String {
        val cached = getSignedUrlFromCache(requestKey)
        if (cached != null) return cached

        val signedUrl = ossManager.generateSignedUrlWithAutoRefresh(imageUrl)
        putSignedUrlToCache(requestKey, signedUrl)
        return signedUrl
    }

    private fun getSignedUrlFromCache(requestKey: String): String? {
        synchronized(signedUrlCacheLock) {
            val entry = signedUrlCache[requestKey] ?: return null
            if (isSignedUrlExpired(entry)) {
                signedUrlCache.remove(requestKey)
                return null
            }
            return entry.url
        }
    }

    private fun clearSignedUrlFromCache(requestKey: String) {
        synchronized(signedUrlCacheLock) {
            signedUrlCache.remove(requestKey)
        }
    }

    private fun putSignedUrlToCache(requestKey: String, signedUrl: String) {
        val expiresAtMs = parseSignedUrlExpiresAt(signedUrl)
        synchronized(signedUrlCacheLock) {
            signedUrlCache[requestKey] = SignedUrlEntry(signedUrl, expiresAtMs)
        }
    }

    private fun isSignedUrlExpired(entry: SignedUrlEntry): Boolean {
        val now = System.currentTimeMillis()
        // 提前5分钟失效，避免临界点使用过期链接
        return entry.expiresAtMs <= now + 5 * 60 * 1000L
    }

    private fun parseSignedUrlExpiresAt(url: String): Long {
        return try {
            val uri = Uri.parse(url)
            val expiresSeconds = uri.getQueryParameter("Expires")?.toLongOrNull()
            if (expiresSeconds != null && expiresSeconds > 0) {
                expiresSeconds * 1000L
            } else {
                // 没有有效过期时间时，使用短TTL避免长期缓存
                System.currentTimeMillis() + 10 * 60 * 1000L
            }
        } catch (e: Exception) {
            System.currentTimeMillis() + 10 * 60 * 1000L
        }
    }
}
