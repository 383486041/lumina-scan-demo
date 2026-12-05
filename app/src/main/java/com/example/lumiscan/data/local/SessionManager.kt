package com.example.lumiscan.data.local

import android.content.Context
import android.util.Log
import com.example.lumiscan.data.local.FavoriteDocumentStore
import com.example.lumiscan.data.local.database.AppDatabase
import com.example.lumiscan.data.local.database.entity.UserEntity
import com.example.lumiscan.data.local.database.mapper.UserMapper
import com.example.lumiscan.data.remote.dto.AuthDto
import com.example.lumiscan.data.remote.dto.UserDto
import com.example.lumiscan.data.repository.DeviceRepository
import com.example.lumiscan.data.repository.RecentDocumentStore
import com.example.lumiscan.data.sync.SyncManager
import com.example.lumiscan.data.sync.SyncWorker
import com.example.lumiscan.core.manager.OSSManager
import com.example.lumiscan.core.manager.FeatureQuotaManager
import com.example.lumiscan.core.util.FileUtil
import com.example.lumiscan.domain.model.User
import com.example.lumiscan.core.auth.PhoneAuthManager
import com.umeng.commonsdk.UMConfigure
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object SessionManager {
    private const val TAG = "SessionManager"
    private const val PREFS = "session_prefs"
    private const val KEY_LOGGED_IN = "logged_in"

    // 内存标记：当前进程是否已初始化友盟（每次 App 重启都需要重新初始化）
    @Volatile
    private var isUmengInitedInProcess = false
    private const val KEY_TOKEN = "token"
    private const val KEY_REFRESH_TOKEN = "refresh_token"
    private const val KEY_USER_ID = "user_id"
    private const val KEY_USER_PHONE = "user_phone"
    private const val KEY_USER_NICKNAME = "user_nickname"
    private const val KEY_USER_VIP_LEVEL = "user_vip_level"
    private const val KEY_USER_AVATAR = "user_avatar"
    private const val KEY_USER_VIP_EXPIRE = "user_vip_expire"
    private const val KEY_STORAGE_USED = "storage_used"
    private const val KEY_STORAGE_TOTAL = "storage_total"
    private const val KEY_TEST_VIP_OVERRIDE = "test_vip_override"
    private const val KEY_PRIVACY_ACCEPTED = "privacy_accepted"
    private const val KEY_UMENG_INIT = "umeng_inited"
    private const val KEY_ONE_CLICK_PERMISSION_DENIED = "one_click_permission_denied"

    // 测试账号手机号，用于VIP功能测试
    private const val TEST_PHONE = "13566719740"

    /**
     * 规范化手机号，去掉国家码和空白字符
     */
    private fun normalizePhone(phone: String?): String? {
        val trimmed = phone?.replace("\\s+".toRegex(), "") ?: return null
        return when {
            trimmed.startsWith("+86") -> trimmed.removePrefix("+86")
            trimmed.startsWith("86") -> trimmed.removePrefix("86")
            else -> trimmed
        }
    }

    /**
     * 判断是否为本地测试VIP账号
     */
    private fun isTestVipPhone(phone: String?): Boolean {
        return normalizePhone(phone) == TEST_PHONE
    }

    /**
     * 是否需要强制VIP（用于测试账号）
     */
    private fun shouldForceTestVip(ctx: Context, phone: String?): Boolean {
        val forceFlag = prefs(ctx).getBoolean(KEY_TEST_VIP_OVERRIDE, false)
        return forceFlag || isTestVipPhone(phone)
    }

    /**
     * 根据手机号判断是否需要模拟VIP
     * 测试账号会自动获得VIP权限
     */
    private fun getVipLevel(phone: String?, originalVipLevel: Int): Int {
        return if (isTestVipPhone(phone)) maxOf(1, originalVipLevel) else originalVipLevel
    }

    /**
     * 在返回领域模型时再做一层测试账号VIP兜底
     */
    private fun applyTestVip(ctx: Context, user: User, phoneHint: String?): User {
        val candidatePhone = user.phone.ifBlank { phoneHint ?: user.phone }
        return if (shouldForceTestVip(ctx, candidatePhone)) {
            prefs(ctx).edit().putBoolean(KEY_TEST_VIP_OVERRIDE, true).apply()
            user.copy(
                phone = candidatePhone,
                vipLevel = maxOf(1, user.vipLevel)
            )
        } else {
            user
        }
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isLoggedIn(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_LOGGED_IN, false)

    fun isPrivacyAccepted(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_PRIVACY_ACCEPTED, false)

    fun isOneClickPermissionDenied(ctx: Context): Boolean =
        prefs(ctx).getBoolean(KEY_ONE_CLICK_PERMISSION_DENIED, false)

    fun setOneClickPermissionDenied(ctx: Context, denied: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_ONE_CLICK_PERMISSION_DENIED, denied).apply()
    }

    fun acceptPrivacy(ctx: Context) {
        val alreadyAccepted = isPrivacyAccepted(ctx)
        prefs(ctx).edit()
            .putBoolean(KEY_PRIVACY_ACCEPTED, true)
            .apply()
        if (!alreadyAccepted) {
            initUmengIfNeeded(ctx.applicationContext)
            // 用户同意隐私后，初始化API上报服务（含30秒定时上报）
            com.example.lumiscan.data.remote.ApiCallReporter.init(ctx.applicationContext)
            // 登录页按需初始化号码认证，避免同意隐私后立刻触发运营商相关预热。
            com.example.lumiscan.core.auth.PhoneAuthManager.init(ctx.applicationContext)
            // 预热OSS Token
            com.example.lumiscan.core.manager.OSSManager.getInstance(ctx.applicationContext).preloadToken()
        }
    }

    fun initUmengIfNeeded(ctx: Context) {
        // 使用内存标记，确保每次 App 启动都能重新初始化推送 SDK
        if (!isUmengInitedInProcess && isPrivacyAccepted(ctx)) {
            runCatching {
                UMConfigure.submitPolicyGrantResult(ctx.applicationContext, true)
                com.pianolog.umeng.UmengClient.init(ctx.applicationContext as android.app.Application, com.example.lumiscan.BuildConfig.DEBUG)
                isUmengInitedInProcess = true

                // 如果用户已登录，设置推送别名
                if (isLoggedIn(ctx)) {
                    setupPushAlias(ctx)
                }
            }
        }
    }

    /**
     * 设置推送别名（用于定向推送）
     * 通常在用户登录成功后调用
     */
    fun setupPushAlias(ctx: Context) {
        val userId = getUserId(ctx)
        if (userId > 0) {
            com.pianolog.umeng.UmengClient.setAlias(ctx, userId.toString(), "USER_ID")
            Log.d(TAG, "Push alias set: userId=$userId")
        }
    }

    /**
     * 清除推送别名
     * 在用户登出时调用
     */
    fun clearPushAlias(ctx: Context) {
        val userId = getUserId(ctx)
        if (userId > 0) {
            com.pianolog.umeng.UmengClient.deleteAlias(ctx, userId.toString(), "USER_ID")
            Log.d(TAG, "Push alias cleared: userId=$userId")
        }
    }

    /**
     * 在用户同意隐私协议后，预热一键登录
     * 先做环境检查，再执行预取号加速：
     * 1. 进入一键登录页时可更快展示授权页
     * 2. 部分机型会在预取阶段直接弹出运营商授权提示（与常见应用行为一致）
     */
    fun initPhoneAuthIfNeeded(ctx: Context) {
        Log.d(TAG, "已关闭一键登录预热，改为登录页内按需拉起")
    }

    fun setLoggedIn(ctx: Context, value: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_LOGGED_IN, value).apply()
    }

    fun saveToken(ctx: Context, token: String?) {
        prefs(ctx).edit().putString(KEY_TOKEN, token).apply()
    }

    fun token(ctx: Context): String? = prefs(ctx).getString(KEY_TOKEN, null)

    fun saveRefreshToken(ctx: Context, refreshToken: String?) {
        prefs(ctx).edit().putString(KEY_REFRESH_TOKEN, refreshToken).apply()
    }

    fun refreshToken(ctx: Context): String? = prefs(ctx).getString(KEY_REFRESH_TOKEN, null)

    fun saveUserInfo(ctx: Context, userInfo: AuthDto.UserInfo?) {
        val editor = prefs(ctx).edit()
        if (userInfo != null) {
            editor.putLong(KEY_USER_ID, userInfo.id)
            userInfo.phone?.takeIf { it.isNotBlank() }?.let {
                val normalized = normalizePhone(it) ?: it
                editor.putString(KEY_USER_PHONE, normalized)
                if (isTestVipPhone(normalized)) {
                    editor.putBoolean(KEY_TEST_VIP_OVERRIDE, true)
                }
            }
            editor.putString(KEY_USER_NICKNAME, userInfo.nickname ?: "")
            editor.putInt(KEY_USER_VIP_LEVEL, getVipLevel(userInfo.phone, userInfo.vipLevel ?: 0))
            editor.putString(KEY_USER_VIP_EXPIRE, userInfo.vipExpireAt)

            // 同时保存到数据库
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val entity = UserMapper.fromAuthDto(userInfo)
                    AppDatabase.getDatabase(ctx.applicationContext).userDao().insertOrUpdate(entity)
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to save user info to database", e)
                }
            }
        } else {
            editor.remove(KEY_USER_ID)
            editor.remove(KEY_USER_PHONE)
            editor.remove(KEY_USER_NICKNAME)
            editor.remove(KEY_USER_VIP_LEVEL)
            editor.remove(KEY_USER_AVATAR)
            editor.remove(KEY_USER_VIP_EXPIRE)
            editor.remove(KEY_STORAGE_USED)
            editor.remove(KEY_STORAGE_TOTAL)
            editor.remove(KEY_TEST_VIP_OVERRIDE)
        }
        editor.apply()
    }

    fun getUserId(ctx: Context): Long = prefs(ctx).getLong(KEY_USER_ID, 0)

    fun saveUserId(ctx: Context, userId: Long) {
        prefs(ctx).edit().putLong(KEY_USER_ID, userId).apply()
    }

    fun getUserPhone(ctx: Context): String? = prefs(ctx).getString(KEY_USER_PHONE, null)

    fun saveUserPhone(ctx: Context, phone: String?) {
        val normalized = normalizePhone(phone)
        prefs(ctx).edit().apply {
            putString(KEY_USER_PHONE, normalized ?: phone)
            if (isTestVipPhone(normalized ?: phone)) {
                putBoolean(KEY_TEST_VIP_OVERRIDE, true)
                // 测试账号直接提升VIP等级，方便本地验证
                putInt(KEY_USER_VIP_LEVEL, maxOf(1, getUserVipLevel(ctx)))
            }
        }.apply()
    }

    fun getUserNickname(ctx: Context): String? = prefs(ctx).getString(KEY_USER_NICKNAME, null)

    fun saveUserNickname(ctx: Context, nickname: String?) {
        prefs(ctx).edit().putString(KEY_USER_NICKNAME, nickname).apply()
    }

    fun getUserAvatar(ctx: Context): String? = prefs(ctx).getString(KEY_USER_AVATAR, null)

    fun saveUserAvatar(ctx: Context, avatar: String?) {
        prefs(ctx).edit().putString(KEY_USER_AVATAR, avatar).apply()
    }

    fun getUserVipLevel(ctx: Context): Int {
        val prefs = prefs(ctx)
        val vipLevel = prefs.getInt(KEY_USER_VIP_LEVEL, 0)
        val phone = getUserPhone(ctx)
        return if (shouldForceTestVip(ctx, phone)) {
            // 如果检测到测试账号，立刻把VIP等级和标记写回，以防已有缓存为0
            if (vipLevel < 1 || !prefs.getBoolean(KEY_TEST_VIP_OVERRIDE, false)) {
                prefs.edit()
                    .putInt(KEY_USER_VIP_LEVEL, maxOf(1, vipLevel))
                    .putBoolean(KEY_TEST_VIP_OVERRIDE, true)
                    .apply()
            }
            maxOf(1, vipLevel)
        } else {
            vipLevel
        }
    }

    fun getUserVipExpire(ctx: Context): String? = prefs(ctx).getString(KEY_USER_VIP_EXPIRE, null)

    fun getStorageUsed(ctx: Context): Long = prefs(ctx).getLong(KEY_STORAGE_USED, 0)

    fun getStorageTotal(ctx: Context): Long = prefs(ctx).getLong(KEY_STORAGE_TOTAL, 0)

    fun saveStorageInfo(ctx: Context, used: Long, total: Long) {
        prefs(ctx).edit()
            .putLong(KEY_STORAGE_USED, used)
            .putLong(KEY_STORAGE_TOTAL, total)
            .apply()

        // 同时更新数据库
        val userId = getUserId(ctx)
        if (userId > 0) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    AppDatabase.getDatabase(ctx.applicationContext).userDao()
                        .updateStorage(userId, used, total)
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to update storage in database", e)
                }
            }
        }
    }

    fun logout(ctx: Context) {
        // 异步注销设备推送Token（在清空 SharedPreferences 前调用，因为需要 Token）
        CoroutineScope(Dispatchers.IO).launch {
            unregisterDeviceToken(ctx)
        }

        // 清除推送别名
        clearPushAlias(ctx)

        // 清除配额缓存
        FeatureQuotaManager.clearCache(ctx)

        prefs(ctx).edit().clear().apply()
        SyncWorker.cancel(ctx.applicationContext)
        // 清除 OSS Token 缓存，防止切换账号后使用旧 Token 签名导致 403
        OSSManager.getInstance(ctx.applicationContext).cleanup()
        clearRuntimeCaches(ctx.applicationContext)
        clearDatabaseAsync(ctx.applicationContext)
        clearLocalFilesAsync(ctx.applicationContext)
    }

    /**
     * 同步登出方法，确保所有数据清理完成后再返回
     * 应在协程中调用此方法
     */
    suspend fun logoutSync(ctx: Context) {
        // 注销设备推送Token（在清空 SharedPreferences 前调用，因为需要 Token）
        unregisterDeviceToken(ctx)

        // 清除推送别名（在清空 SharedPreferences 前调用，因为需要用户ID）
        clearPushAlias(ctx)

        // 清除配额缓存
        FeatureQuotaManager.clearCache(ctx)

        withContext(Dispatchers.IO) {
            // 1. 清空 SharedPreferences
            prefs(ctx).edit().clear().commit() // 使用 commit() 确保同步写入
            SyncWorker.cancel(ctx.applicationContext)

            // 2. 清除 OSS Token 缓存，防止切换账号后使用旧 Token 签名导致 403
            OSSManager.getInstance(ctx.applicationContext).cleanup()

            // 3. 同步清除运行时缓存
            clearRuntimeCachesSync(ctx.applicationContext)

            // 4. 同步清除数据库
            try {
                AppDatabase.getDatabase(ctx.applicationContext).clearAllTables()
                Log.d(TAG, "Database cleared successfully")
            } catch (e: Exception) {
                Log.w(TAG, "Failed to clear local database on logout", e)
            }

            // 5. 同步清除本地文件
            try {
                FileUtil.getDocumentsDir(ctx.applicationContext).deleteRecursively()
                ctx.applicationContext.getExternalFilesDir("Documents")?.deleteRecursively()
                Log.d(TAG, "Local files cleared successfully")
            } catch (e: Exception) {
                Log.w(TAG, "Failed to clear local files on logout", e)
            }
        }
    }

    private fun clearRuntimeCachesSync(appContext: Context) {
        try {
            RecentDocumentStore.getInstance(appContext).clearSync()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to clear recent documents on logout", e)
        }
        try {
            FavoriteDocumentStore.getInstance(appContext).resetForLogoutSync()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to reset favorite store on logout", e)
        }
    }

    suspend fun onLoginSuccess(ctx: Context, token: String, userId: Long, refreshToken: String? = null) {
        withContext(Dispatchers.IO) {
            saveToken(ctx, token)
            saveRefreshToken(ctx, refreshToken)
            saveUserId(ctx, userId)
            setLoggedIn(ctx, true)

            // 设置推送别名（用于定向推送）
            setupPushAlias(ctx)

            // 注册设备推送Token到服务器
            registerDeviceToken(ctx)

            // 触发全量同步并启动定期同步
            runCatching { SyncManager(ctx.applicationContext).performFullSync() }
            SyncWorker.schedule(ctx.applicationContext)

            // 登录成功后刷新配额
            FeatureQuotaManager.refreshAllQuotasAsync(ctx)
        }
    }

    private fun clearRuntimeCaches(appContext: Context) {
        try {
            RecentDocumentStore.getInstance(appContext).clear()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to clear recent documents on logout", e)
        }
        try {
            FavoriteDocumentStore.getInstance(appContext).resetForLogout()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to reset favorite store on logout", e)
        }
    }

    private fun clearDatabaseAsync(appContext: Context) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                AppDatabase.getDatabase(appContext).clearAllTables()
            } catch (e: Exception) {
                Log.w(TAG, "Failed to clear local database on logout", e)
            }
        }
    }

    private fun clearLocalFilesAsync(appContext: Context) {
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                FileUtil.getDocumentsDir(appContext).deleteRecursively()
                appContext.getExternalFilesDir("Documents")?.deleteRecursively()
            }.onFailure {
                Log.w(TAG, "Failed to clear local files on logout", it)
            }
        }
    }

    /**
     * 从数据库保存用户详细信息
     */
    suspend fun saveUserDetailToDb(ctx: Context, userDetail: UserDto.UserDetailResponse) {
        withContext(Dispatchers.IO) {
            try {
                val entity = UserMapper.fromUserDetailDto(userDetail)
                AppDatabase.getDatabase(ctx.applicationContext).userDao().insertOrUpdate(entity)

                // 同时更新 SharedPreferences
                saveUserInfo(ctx, AuthDto.UserInfo().apply {
                    id = userDetail.id
                    phone = userDetail.phone
                    nickname = userDetail.nickname
                    vipLevel = getVipLevel(userDetail.phone, userDetail.vipLevel)
                    vipExpireAt = userDetail.vipExpireAt
                })
                saveUserAvatar(ctx, userDetail.avatar)
                saveStorageInfo(ctx, userDetail.storageUsed, userDetail.storageTotal)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to save user detail to database", e)
            }
        }
    }

    fun saveUserDetailToDbAsync(ctx: Context, userDetail: UserDto.UserDetailResponse) {
        CoroutineScope(Dispatchers.IO).launch {
            saveUserDetailToDb(ctx, userDetail)
        }
    }

    /**
     * 从数据库保存用户资料信息
     */
    suspend fun saveUserProfileToDb(ctx: Context, profile: UserDto.UserProfileResponse) {
        withContext(Dispatchers.IO) {
            try {
                val entity = UserMapper.fromUserProfileDto(profile)
                AppDatabase.getDatabase(ctx.applicationContext).userDao().insertOrUpdate(entity)

                // 同时更新 SharedPreferences
                saveUserInfo(ctx, AuthDto.UserInfo().apply {
                    id = profile.id
                    phone = profile.phone
                    nickname = profile.nickname
                    vipLevel = getVipLevel(profile.phone, profile.vipLevel)
                    vipExpireAt = profile.vipExpireAt
                })
                saveUserAvatar(ctx, profile.avatar)
                saveStorageInfo(ctx, profile.storageUsed, profile.storageTotal)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to save user profile to database", e)
            }
        }
    }

    /**
     * 从数据库获取用户信息
     * 优先从数据库读取，如果数据库为空则从 SharedPreferences 读取
     */
    suspend fun getUserFromDb(ctx: Context): User? {
        return withContext(Dispatchers.IO) {
            try {
                val userId = getUserId(ctx)
                if (userId <= 0) return@withContext null

                val db = AppDatabase.getDatabase(ctx.applicationContext)
                var userEntity = db.userDao().getUserById(userId)

                val phoneHint = getUserPhone(ctx)

                // 修复数据库中手机号为空的情况
                if (userEntity != null && userEntity.phone.isNullOrBlank() && !phoneHint.isNullOrBlank()) {
                    Log.d(TAG, "Fixing empty phone in database, phone=$phoneHint")
                    db.userDao().updatePhone(userId, phoneHint)
                    // 如果是测试账号，同时更新VIP等级
                    if (isTestVipPhone(phoneHint)) {
                        val newVipLevel = maxOf(1, userEntity.vipLevel)
                        db.userDao().updateVipInfo(userId, newVipLevel, userEntity.vipExpireAt)
                        Log.d(TAG, "Test account detected, updating VIP level to $newVipLevel")
                    }
                    // 重新读取更新后的数据
                    userEntity = db.userDao().getUserById(userId)
                }

                userEntity?.let { applyTestVip(ctx, UserMapper.toUser(it), phoneHint) }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to get user from database", e)
                null
            }
        }
    }

    /**
     * 从数据库获取当前登录的用户信息
     */
    suspend fun getCurrentUserFromDb(ctx: Context): User? {
        return withContext(Dispatchers.IO) {
            try {
                val db = AppDatabase.getDatabase(ctx.applicationContext)
                var userEntity = db.userDao().getCurrentUser()

                val phoneHint = getUserPhone(ctx)

                // 修复数据库中手机号为空的情况
                if (userEntity != null && userEntity.phone.isNullOrBlank() && !phoneHint.isNullOrBlank()) {
                    Log.d(TAG, "Fixing empty phone in database (current user), phone=$phoneHint")
                    db.userDao().updatePhone(userEntity.id, phoneHint)
                    // 如果是测试账号，同时更新VIP等级
                    if (isTestVipPhone(phoneHint)) {
                        val newVipLevel = maxOf(1, userEntity.vipLevel)
                        db.userDao().updateVipInfo(userEntity.id, newVipLevel, userEntity.vipExpireAt)
                        Log.d(TAG, "Test account detected, updating VIP level to $newVipLevel")
                    }
                    // 重新读取更新后的数据
                    userEntity = db.userDao().getCurrentUser()
                }

                userEntity?.let { applyTestVip(ctx, UserMapper.toUser(it), phoneHint) }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to get current user from database", e)
                null
            }
        }
    }

    /**
     * 更新数据库中的用户头像
     */
    suspend fun updateUserAvatarInDb(ctx: Context, avatar: String?) {
        withContext(Dispatchers.IO) {
            try {
                val userId = getUserId(ctx)
                if (userId > 0) {
                    AppDatabase.getDatabase(ctx.applicationContext)
                        .userDao()
                        .updateAvatar(userId, avatar)
                    saveUserAvatar(ctx, avatar)
                }
                Unit
            } catch (e: Exception) {
                Log.e(TAG, "Failed to update user avatar in database", e)
            }
        }
    }

    /**
     * 更新数据库中的用户昵称
     */
    suspend fun updateUserNicknameInDb(ctx: Context, nickname: String?) {
        withContext(Dispatchers.IO) {
            try {
                val userId = getUserId(ctx)
                if (userId > 0) {
                    AppDatabase.getDatabase(ctx.applicationContext)
                        .userDao()
                        .updateNickname(userId, nickname)
                    saveUserNickname(ctx, nickname)
                }
                Unit
            } catch (e: Exception) {
                Log.e(TAG, "Failed to update user nickname in database", e)
            }
        }
    }

    /**
     * 更新VIP状态（支付成功后调用）
     * @param vipLevel VIP等级
     * @param vipExpireTime VIP到期时间
     */
    fun updateVipStatus(ctx: Context, vipLevel: Int, vipExpireTime: String?) {
        val editor = prefs(ctx).edit()
        editor.putInt(KEY_USER_VIP_LEVEL, vipLevel)
        editor.putString(KEY_USER_VIP_EXPIRE, vipExpireTime)
        editor.apply()

        // 同时更新数据库
        val userId = getUserId(ctx)
        if (userId > 0) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    AppDatabase.getDatabase(ctx.applicationContext)
                        .userDao()
                        .updateVipInfo(userId, vipLevel, vipExpireTime)
                    Log.d(TAG, "VIP status updated: level=$vipLevel, expire=$vipExpireTime")
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to update VIP info in database", e)
                }
            }
        }
    }

    /**
     * 判断当前用户是否是VIP
     * 直接从内存/SharedPreferences读取，无需网络请求
     */
    fun isVip(ctx: Context): Boolean {
        return getUserVipLevel(ctx) > 0
    }

    /**
     * 获取VIP名称
     */
    fun getVipName(ctx: Context): String {
        return when (getUserVipLevel(ctx)) {
            1 -> "月度VIP"
            2 -> "年度VIP"
            3 -> "永久VIP"
            else -> "普通用户"
        }
    }

    /**
     * 注册设备推送Token到服务器
     * 用于登录成功后自动注册设备
     */
    private suspend fun registerDeviceToken(ctx: Context) {
        try {
            val deviceRepository = DeviceRepository(ctx.applicationContext)
            val result = deviceRepository.registerDevice()
            if (result.isSuccess) {
                Log.d(TAG, "设备推送Token注册成功")
            } else {
                Log.w(TAG, "设备推送Token注册失败: ${result.exceptionOrNull()?.message}")
            }
        } catch (e: Exception) {
            Log.e(TAG, "设备推送Token注册异常: ${e.message}")
        }
    }

    /**
     * 注销设备推送Token
     * 用于登出时自动注销设备
     */
    private suspend fun unregisterDeviceToken(ctx: Context) {
        try {
            val deviceRepository = DeviceRepository(ctx.applicationContext)
            val result = deviceRepository.unregisterDevice()
            if (result.isSuccess) {
                Log.d(TAG, "设备推送Token注销成功")
            } else {
                Log.w(TAG, "设备推送Token注销失败: ${result.exceptionOrNull()?.message}")
            }
        } catch (e: Exception) {
            Log.e(TAG, "设备推送Token注销异常: ${e.message}")
        }
    }
}
