package com.example.lumiscan.util

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast

/**
 * 应用商店跳转帮助类
 * 根据设备品牌自动选择合适的应用商店进行跳转
 */
object AppStoreHelper {

    private const val PACKAGE_NAME = "com.example.lumiscan"

    /**
     * 应用商店配置
     */
    private data class StoreConfig(
        val scheme: String,
        val web: String
    )

    /**
     * 各品牌应用商店配置
     */
    private val storeConfigs = mapOf(
        "xiaomi" to StoreConfig(
            scheme = "mimarket://details?id=$PACKAGE_NAME",
            web = "https://app.mi.com/details?id=$PACKAGE_NAME"
        ),
        "huawei" to StoreConfig(
            scheme = "appmarket://details?id=$PACKAGE_NAME",
            web = "https://appgallery.huawei.com/app/$PACKAGE_NAME"
        ),
        "honor" to StoreConfig(
            scheme = "hiapplink://details?id=$PACKAGE_NAME",
            web = "https://appgallery.huawei.com/app/$PACKAGE_NAME"
        ),
        "oppo" to StoreConfig(
            scheme = "oppomarket://details?packagename=$PACKAGE_NAME",
            web = "https://store.oppomobile.com/product/detail?id=$PACKAGE_NAME"
        ),
        "vivo" to StoreConfig(
            scheme = "vivomarket://details?id=$PACKAGE_NAME",
            web = "https://h5.appstore.vivo.com.cn/detail/$PACKAGE_NAME"
        ),
        "samsung" to StoreConfig(
            scheme = "samsungapps://ProductDetail/$PACKAGE_NAME",
            web = "https://galaxystore.samsung.com/detail/$PACKAGE_NAME"
        ),
        "generic" to StoreConfig(
            scheme = "market://details?id=$PACKAGE_NAME",
            web = "https://play.google.com/store/apps/details?id=$PACKAGE_NAME"
        )
    )

    /**
     * 打开应用商店
     * 优先使用 Scheme 跳转，失败则降级到 Web 链接
     */
    fun openAppStore(context: Context) {
        val brand = detectDeviceBrand()
        val config = storeConfigs[brand] ?: storeConfigs["generic"]!!

        try {
            // 先尝试 Scheme 跳转
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(config.scheme))
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            // Scheme 失败，降级到 Web 链接
            try {
                val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(config.web))
                webIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(webIntent)
            } catch (e2: Exception) {
                // Web 也失败，提示用户手动搜索
                Toast.makeText(context, "请在应用商店搜索\"光影扫描\"", Toast.LENGTH_LONG).show()
            }
        }
    }

    /**
     * 打开指定的应用商店链接
     * 如果 storeUrl 为空，则使用默认的应用商店跳转
     */
    fun openStoreUrl(context: Context, storeUrl: String?) {
        if (storeUrl.isNullOrEmpty()) {
            openAppStore(context)
            return
        }

        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(storeUrl))
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (e: Exception) {
            // 链接无法打开，降级到默认应用商店
            openAppStore(context)
        }
    }

    /**
     * 检测设备品牌
     */
    private fun detectDeviceBrand(): String {
        val manufacturer = Build.MANUFACTURER.lowercase()
        val brand = Build.BRAND.lowercase()

        return when {
            manufacturer.contains("huawei") && !brand.contains("honor") -> "huawei"
            brand.contains("honor") -> "honor"
            manufacturer.contains("xiaomi") || brand.contains("redmi") -> "xiaomi"
            manufacturer.contains("oppo") -> "oppo"
            manufacturer.contains("vivo") -> "vivo"
            manufacturer.contains("samsung") -> "samsung"
            else -> "generic"
        }
    }
}
