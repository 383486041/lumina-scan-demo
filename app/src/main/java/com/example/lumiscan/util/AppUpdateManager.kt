package com.example.lumiscan.util

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.example.lumiscan.BuildConfig
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.dto.AppUpdateDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * App 版本更新管理器
 * 负责检查版本更新、缓存管理、忽略版本记录
 */
object AppUpdateManager {

    private const val TAG = "AppUpdateManager"

    private const val PREF_NAME = "app_update_prefs"
    private const val KEY_LAST_CHECK_TIME = "last_check_time"
    private const val KEY_IGNORED_VERSION = "ignored_version"

    /** 缓存有效期：1小时 */
    private const val CACHE_DURATION = 60 * 60 * 1000L

    private fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    }

    /**
     * 检查版本更新
     * @param context Context
     * @param forceCheck 是否强制检查（忽略缓存）
     * @return 更新信息，如果无更新或检查失败返回 null
     */
    suspend fun checkUpdate(
        context: Context,
        forceCheck: Boolean = false
    ): AppUpdateDto.CheckUpdateResponse? = withContext(Dispatchers.IO) {
        try {
            // 检查是否需要跳过（缓存策略）
            if (!forceCheck && !shouldCheckUpdate(context)) {
                Log.d(TAG, "跳过检查：缓存未过期")
                return@withContext null
            }

            val currentVersion = getAppVersion(context)
            Log.d(TAG, "开始检查更新，当前版本: $currentVersion")

            val response = RetrofitClient.getInstance()
                .appUpdateApi
                .checkUpdate(version = currentVersion)

            if (response.isSuccessful) {
                val updateInfo = response.body()
                if (updateInfo != null) {
                    // 更新检查时间
                    saveLastCheckTime(context)

                    Log.d(TAG, "检查完成: hasUpdate=${updateInfo.hasUpdate}, latestVersion=${updateInfo.latestVersion}")
                    return@withContext updateInfo
                }
            } else {
                Log.e(TAG, "检查更新失败: ${response.code()} ${response.message()}")
            }

            null
        } catch (e: Exception) {
            Log.e(TAG, "检查更新异常", e)
            null
        }
    }

    /**
     * 判断是否应该显示更新弹窗
     * 考虑：是否有更新、是否强制更新、是否已忽略该版本
     */
    fun shouldShowUpdateDialog(
        context: Context,
        updateInfo: AppUpdateDto.CheckUpdateResponse
    ): Boolean {
        // 没有更新
        if (!updateInfo.hasUpdate) {
            return false
        }

        // 强制更新始终显示
        if (updateInfo.forceUpdate) {
            return true
        }

        // 检查是否已忽略该版本
        val ignoredVersion = getIgnoredVersion(context)
        if (ignoredVersion == updateInfo.latestVersion) {
            Log.d(TAG, "用户已忽略版本: ${updateInfo.latestVersion}")
            return false
        }

        return true
    }

    /**
     * 保存用户忽略的版本
     */
    fun saveIgnoredVersion(context: Context, version: String) {
        getPrefs(context).edit()
            .putString(KEY_IGNORED_VERSION, version)
            .apply()
        Log.d(TAG, "保存忽略版本: $version")
    }

    /**
     * 获取已忽略的版本
     */
    fun getIgnoredVersion(context: Context): String? {
        return getPrefs(context).getString(KEY_IGNORED_VERSION, null)
    }

    /**
     * 清除忽略版本记录
     * 用于新版本发布时重新提示
     */
    fun clearIgnoredVersion(context: Context) {
        getPrefs(context).edit()
            .remove(KEY_IGNORED_VERSION)
            .apply()
    }

    /**
     * 判断是否应该检查更新（缓存策略）
     */
    private fun shouldCheckUpdate(context: Context): Boolean {
        val lastCheckTime = getPrefs(context).getLong(KEY_LAST_CHECK_TIME, 0)
        val now = System.currentTimeMillis()
        return now - lastCheckTime > CACHE_DURATION
    }

    /**
     * 保存检查时间
     */
    private fun saveLastCheckTime(context: Context) {
        getPrefs(context).edit()
            .putLong(KEY_LAST_CHECK_TIME, System.currentTimeMillis())
            .apply()
    }

    /**
     * 获取当前应用版本号
     */
    fun getAppVersion(context: Context): String {
        return try {
            context.packageManager
                .getPackageInfo(context.packageName, 0)
                .versionName ?: BuildConfig.VERSION_NAME
        } catch (e: Exception) {
            BuildConfig.VERSION_NAME
        }
    }
}
