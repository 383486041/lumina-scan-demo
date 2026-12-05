package com.example.lumiscan.util

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.example.lumiscan.BuildConfig
import java.util.Locale
import java.util.UUID

object DeviceInfoUtil {

    private const val PREFS = "device_info_prefs"
    private const val KEY_APP_INSTANCE_ID = "app_instance_id"
    private const val PLATFORM = "android"
    private const val OS_NAME = "Android"

    @Volatile
    private var cachedAppInstanceId: String? = null

    fun getDeviceModel(): String {
        val manufacturer = Build.MANUFACTURER.orEmpty().trim()
        val model = getDeviceModelRaw().trim()
        val displayManufacturer = capitalizeString(manufacturer)
        return when {
            model.isBlank() -> displayManufacturer
            manufacturer.isBlank() -> model
            model.lowercase(Locale.ROOT).startsWith(manufacturer.lowercase(Locale.ROOT)) -> model
            else -> "$displayManufacturer $model"
        }
    }

    fun getDeviceModelRaw(): String {
        return Build.MODEL.orEmpty()
    }

    fun getDeviceName(): String {
        return getDeviceModel()
    }

    fun getDeviceName(context: Context): String {
        return try {
            Settings.Global.getString(context.applicationContext.contentResolver, "device_name")
                ?.trim()
                .orEmpty()
        } catch (e: Exception) {
            ""
        }
    }

    fun getOsVersion(): String {
        return Build.VERSION.RELEASE.orEmpty()
    }

    fun getDetailedOsVersion(): String {
        return "$OS_NAME ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
    }

    fun getDeviceType(): String {
        return PLATFORM
    }

    fun getPlatform(): String {
        return PLATFORM
    }

    fun getOsName(): String {
        return OS_NAME
    }

    fun getAppVersion(): String {
        return BuildConfig.VERSION_NAME
    }

    fun getAppBuild(): String {
        return BuildConfig.VERSION_CODE.toString()
    }

    fun getDeviceId(context: Context): String {
        cachedAppInstanceId?.let { return it }
        return synchronized(this) {
            cachedAppInstanceId?.let { return@synchronized it }

            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val existing = prefs.getString(KEY_APP_INSTANCE_ID, null)
            if (!existing.isNullOrBlank()) {
                cachedAppInstanceId = existing
                return@synchronized existing
            }

            val newId = UUID.randomUUID().toString()
            prefs.edit().putString(KEY_APP_INSTANCE_ID, newId).apply()
            cachedAppInstanceId = newId
            newId
        }
    }

    fun getManufacturer(): String {
        return capitalizeString(Build.MANUFACTURER.orEmpty())
    }

    fun getDeviceManufacturer(): String {
        return Build.MANUFACTURER.orEmpty()
    }

    fun getBrand(): String {
        return capitalizeString(Build.BRAND.orEmpty())
    }

    fun getHardware(): String {
        return Build.HARDWARE.orEmpty()
    }

    fun isEmulator(): Boolean {
        return (Build.FINGERPRINT.startsWith("generic")
                || Build.FINGERPRINT.startsWith("unknown")
                || Build.MODEL.contains("google_sdk")
                || Build.MODEL.contains("Emulator")
                || Build.MODEL.contains("Android SDK built for x86")
                || Build.MANUFACTURER.contains("Genymotion")
                || Build.BRAND.startsWith("generic") && Build.DEVICE.startsWith("generic")
                || "google_sdk" == Build.PRODUCT)
    }

    fun getDeviceSummary(context: Context): DeviceInfo {
        return DeviceInfo(
            deviceModel = getDeviceModel(),
            deviceName = getDeviceName(context),
            osVersion = getOsVersion(),
            deviceType = getDeviceType(),
            manufacturer = getManufacturer(),
            brand = getBrand(),
            deviceId = getDeviceId(context),
            isEmulator = isEmulator(),
            platform = getPlatform(),
            deviceManufacturer = getDeviceManufacturer(),
            deviceModelRaw = getDeviceModelRaw(),
            appVersion = getAppVersion(),
            appBuild = getAppBuild()
        )
    }

    fun getRequestHeaders(context: Context): Map<String, String> {
        return mapOf(
            "X-Device-Id" to getDeviceId(context),
            "X-Platform" to getPlatform(),
            "X-OS" to getOsName(),
            "X-OS-Version" to getOsVersion(),
            "X-Device-Model" to getDeviceModelRaw(),
            "X-App-Version" to getAppVersion()
        )
    }

    private fun capitalizeString(str: String): String {
        if (str.isEmpty()) return str
        return str.substring(0, 1).uppercase(Locale.getDefault()) + str.substring(1)
    }

    data class DeviceInfo(
        val deviceModel: String,
        val deviceName: String,
        val osVersion: String,
        val deviceType: String,
        val manufacturer: String,
        val brand: String,
        val deviceId: String,
        val isEmulator: Boolean,
        val platform: String,
        val deviceManufacturer: String,
        val deviceModelRaw: String,
        val appVersion: String,
        val appBuild: String
    )
}
