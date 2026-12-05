package com.example.lumiscan.core.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.example.lumiscan.BuildConfig
import com.tencent.mm.opensdk.modelmsg.SendMessageToWX
import com.tencent.mm.opensdk.modelmsg.WXFileObject
import com.tencent.mm.opensdk.modelmsg.WXImageObject
import com.tencent.mm.opensdk.modelmsg.WXMediaMessage
import com.tencent.mm.opensdk.modelmsg.WXWebpageObject
import com.tencent.mm.opensdk.openapi.IWXAPI
import com.tencent.mm.opensdk.openapi.WXAPIFactory
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * 微信分享工具类
 * 支持分享网页链接、图片、文件到微信好友/朋友圈/收藏
 */
object WeChatShareHelper {

    private const val TAG = "WeChatShareHelper"

    // 缩略图最大尺寸（微信要求 < 32KB）
    private const val THUMB_SIZE = 150
    private const val THUMB_MAX_BYTES = 32 * 1024

    /**
     * 分享目标
     */
    object ShareTarget {
        /** 分享到微信好友 */
        const val SESSION = SendMessageToWX.Req.WXSceneSession
        /** 分享到朋友圈 */
        const val TIMELINE = SendMessageToWX.Req.WXSceneTimeline
        /** 分享到收藏 */
        const val FAVORITE = SendMessageToWX.Req.WXSceneFavorite
    }

    private var wxApi: IWXAPI? = null

    /**
     * 初始化微信API（可在Application中调用）
     */
    fun init(context: Context) {
        if (wxApi == null) {
            wxApi = WXAPIFactory.createWXAPI(context.applicationContext, BuildConfig.WX_APP_ID, true)
            wxApi?.registerApp(BuildConfig.WX_APP_ID)
        }
    }

    /**
     * 获取微信API实例
     */
    private fun getApi(context: Context): IWXAPI {
        if (wxApi == null) {
            init(context)
        }
        return wxApi!!
    }

    /**
     * 检查微信是否已安装
     */
    fun isWeChatInstalled(context: Context): Boolean {
        return try {
            getApi(context).isWXAppInstalled
        } catch (e: Exception) {
            Log.e(TAG, "isWeChatInstalled error", e)
            false
        }
    }

    /**
     * 检查微信版本是否支持分享
     */
    fun isWeChatSupportShare(context: Context): Boolean {
        return try {
            getApi(context).isWXAppInstalled
        } catch (e: Exception) {
            Log.e(TAG, "isWeChatSupportShare error", e)
            false
        }
    }

    /**
     * 分享网页链接到微信
     *
     * @param context 上下文
     * @param url 网页链接
     * @param title 标题（限制512字节）
     * @param description 描述（限制1KB）
     * @param thumbBitmap 缩略图（可选，限制32KB）
     * @param target 分享目标，默认为好友
     * @return 是否成功发起分享请求
     */
    fun shareWebpage(
        context: Context,
        url: String,
        title: String,
        description: String = "",
        thumbBitmap: Bitmap? = null,
        target: Int = ShareTarget.SESSION
    ): Boolean {
        if (!isWeChatSupportShare(context)) {
            Log.w(TAG, "WeChat not installed or version too low")
            return false
        }

        return try {
            val webpageObject = WXWebpageObject().apply {
                webpageUrl = url
            }

            val msg = WXMediaMessage(webpageObject).apply {
                this.title = title.take(512)
                this.description = description.take(1024)
                thumbBitmap?.let {
                    thumbData = compressBitmapToThumb(it)
                }
            }

            val req = SendMessageToWX.Req().apply {
                transaction = buildTransaction("webpage")
                message = msg
                scene = target
            }

            getApi(context).sendReq(req)
        } catch (e: Exception) {
            Log.e(TAG, "shareWebpage error", e)
            false
        }
    }

    /**
     * 分享图片到微信
     *
     * @param context 上下文
     * @param filePath 图片文件路径
     * @param target 分享目标，默认为好友
     * @return 是否成功发起分享请求
     */
    fun shareImage(
        context: Context,
        filePath: String,
        target: Int = ShareTarget.SESSION
    ): Boolean {
        if (!isWeChatSupportShare(context)) {
            Log.w(TAG, "WeChat not installed or version too low")
            return false
        }

        val imageFile = File(filePath)
        if (!imageFile.exists()) {
            Log.e(TAG, "Image file not found: $filePath")
            return false
        }

        return try {
            val imageObject = WXImageObject().apply {
                imagePath = imageFile.absolutePath
            }

            // 加载原图用于生成缩略图
            val originalBitmap = BitmapFactory.decodeFile(filePath)

            val msg = WXMediaMessage(imageObject).apply {
                originalBitmap?.let {
                    thumbData = compressBitmapToThumb(it)
                    it.recycle()
                }
            }

            val req = SendMessageToWX.Req().apply {
                transaction = buildTransaction("image")
                message = msg
                scene = target
            }

            getApi(context).sendReq(req)
        } catch (e: Exception) {
            Log.e(TAG, "shareImage error", e)
            false
        }
    }

    /**
     * 分享图片到微信（使用Bitmap）
     *
     * @param context 上下文
     * @param bitmap 图片Bitmap
     * @param target 分享目标，默认为好友
     * @return 是否成功发起分享请求
     */
    fun shareImage(
        context: Context,
        bitmap: Bitmap,
        target: Int = ShareTarget.SESSION
    ): Boolean {
        if (!isWeChatSupportShare(context)) {
            Log.w(TAG, "WeChat not installed or version too low")
            return false
        }

        return try {
            val imageObject = WXImageObject(bitmap)

            val msg = WXMediaMessage(imageObject).apply {
                thumbData = compressBitmapToThumb(bitmap)
            }

            val req = SendMessageToWX.Req().apply {
                transaction = buildTransaction("image")
                message = msg
                scene = target
            }

            getApi(context).sendReq(req)
        } catch (e: Exception) {
            Log.e(TAG, "shareImage error", e)
            false
        }
    }

    /**
     * 分享文件到微信
     *
     * @param context 上下文
     * @param filePath 文件路径
     * @param title 文件标题（可选，默认使用文件名）
     * @param target 分享目标，默认为好友
     * @return 是否成功发起分享请求
     */
    fun shareFile(
        context: Context,
        filePath: String,
        title: String? = null,
        target: Int = ShareTarget.SESSION
    ): Boolean {
        if (!isWeChatSupportShare(context)) {
            Log.w(TAG, "WeChat not installed or version too low")
            return false
        }

        val file = File(filePath)
        if (!file.exists()) {
            Log.e(TAG, "File not found: $filePath")
            return false
        }

        return try {
            val fileObject = WXFileObject().apply {
                this.filePath = file.absolutePath
            }

            val msg = WXMediaMessage(fileObject).apply {
                this.title = title ?: file.name
            }

            val req = SendMessageToWX.Req().apply {
                transaction = buildTransaction("file")
                message = msg
                scene = target
            }

            getApi(context).sendReq(req)
        } catch (e: Exception) {
            Log.e(TAG, "shareFile error", e)
            false
        }
    }

    /**
     * 压缩Bitmap为缩略图字节数组
     * 微信要求缩略图小于32KB
     */
    private fun compressBitmapToThumb(bitmap: Bitmap): ByteArray {
        // 先缩放到合适尺寸
        val scale = minOf(
            THUMB_SIZE.toFloat() / bitmap.width,
            THUMB_SIZE.toFloat() / bitmap.height
        ).coerceAtMost(1f)

        val scaledWidth = (bitmap.width * scale).toInt().coerceAtLeast(1)
        val scaledHeight = (bitmap.height * scale).toInt().coerceAtLeast(1)

        val thumbBitmap = Bitmap.createScaledBitmap(bitmap, scaledWidth, scaledHeight, true)

        // 压缩到32KB以下
        var quality = 90
        var bytes: ByteArray
        do {
            val baos = ByteArrayOutputStream()
            thumbBitmap.compress(Bitmap.CompressFormat.JPEG, quality, baos)
            bytes = baos.toByteArray()
            quality -= 10
        } while (bytes.size > THUMB_MAX_BYTES && quality > 10)

        if (thumbBitmap != bitmap) {
            thumbBitmap.recycle()
        }

        return bytes
    }

    /**
     * 生成唯一事务标识
     */
    private fun buildTransaction(type: String): String {
        return "${type}_${System.currentTimeMillis()}"
    }
}
