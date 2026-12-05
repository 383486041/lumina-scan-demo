package com.example.lumiscan.ui.activity

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.bitmap.CircleCrop
import com.example.lumiscan.R
import com.example.lumiscan.core.manager.OSSManager
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.local.database.AppDatabase
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.dto.ApiResponse
import com.example.lumiscan.ui.dialog.ConfirmDialogs
import com.example.lumiscan.ui.dialog.LogoutConfirmDialog
import com.example.lumiscan.util.StableGlideUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response
import java.io.File
import kotlin.math.log10
import kotlin.math.pow

/**
 * 账号与安全页
 */
class AccountSecurityActivity : AppCompatActivity() {

    private lateinit var btnLogout: Button
    private lateinit var ivAvatarPreview: ImageView
    private lateinit var tvNickname: TextView
    private lateinit var tvPhone: TextView
    private lateinit var tvCacheSize: TextView
    private lateinit var rowDeleteAccount: View
    private lateinit var rowPhone: View

    private var isLoggingOut = false
    private val profileUpdateLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                bindUserInfo()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_account_security)

        initViews()
        bindUserInfo()
        setupListeners()
        updateCacheSize()
    }

    private fun initViews() {
        findViewById<ImageView>(R.id.ivBack).setOnClickListener { finish() }

        btnLogout = findViewById(R.id.btnLogout)
        ivAvatarPreview = findViewById(R.id.ivAvatarPreview)
        tvNickname = findViewById(R.id.tvNicknameValue)
        tvPhone = findViewById(R.id.tvPhoneValue)
        tvCacheSize = findViewById(R.id.tvCacheSize)
        rowDeleteAccount = findViewById(R.id.rowDeleteAccount)
        rowPhone = findViewById(R.id.rowPhone)
    }

    private fun bindUserInfo() {
        val nickname = SessionManager.getUserNickname(this)
        val phone = SessionManager.getUserPhone(this)
        val avatar = SessionManager.getUserAvatar(this)

        // 显示昵称
        tvNickname.text = nickname?.takeIf { it.isNotBlank() }
            ?: getString(R.string.account_security_nickname_placeholder)

        // 显示手机号
        tvPhone.text = formatPhone(phone)

        // 加载头像
        loadAvatar(avatar)
    }

    private fun loadAvatar(avatarUrl: String?) {
        // 优先使用本地缓存
        val cachedAvatar = SessionManager.getUserAvatar(this)
        val sourceUrl = if (!cachedAvatar.isNullOrBlank()) {
            cachedAvatar  // 优先使用本地缓存
        } else {
            avatarUrl  // 降级使用API返回的
        }

        if (sourceUrl.isNullOrBlank()) {
            ivAvatarPreview.setImageResource(R.drawable.ic_default_avatar)
            return
        }

        // 检查是否需要签名URL（私有bucket）
        val ossManager = OSSManager.getInstance(this)
        if (ossManager.isPrivateOssUrl(sourceUrl)) {
            // 使用协程生成签名URL
            lifecycleScope.launch {
                val signedUrl = ossManager.generateSignedUrlWithAutoRefresh(sourceUrl)
                if (!isFinishing && !isDestroyed) {
                    // 使用 StableGlideUrl 避免因签名变化导致的重复加载闪烁
                    Glide.with(this@AccountSecurityActivity)
                        .load(StableGlideUrl(signedUrl, sourceUrl))
                        .transform(CircleCrop())
                        .placeholder(R.drawable.ic_default_avatar)
                        .error(R.drawable.ic_default_avatar)
                        .into(ivAvatarPreview)
                }
            }
        } else {
            // 非私有URL，直接加载
            Glide.with(this)
                .load(sourceUrl)
                .transform(CircleCrop())
                .placeholder(R.drawable.ic_default_avatar)
                .error(R.drawable.ic_default_avatar)
                .into(ivAvatarPreview)
        }
    }

    private fun setupListeners() {
        btnLogout.setOnClickListener { showLogoutConfirmDialog() }

        // 头像行点击
        findViewById<View>(R.id.rowAvatar).setOnClickListener {
            val intent = Intent(this, EditAvatarActivity::class.java)
            profileUpdateLauncher.launch(intent)
        }

        // 昵称行点击
        findViewById<View>(R.id.rowNickname).setOnClickListener {
            val currentNickname = SessionManager.getUserNickname(this) ?: ""
            val intent = Intent(this, EditNicknameActivity::class.java)
            intent.putExtra("current_nickname", currentNickname)
            profileUpdateLauncher.launch(intent)
        }

        rowPhone.setOnClickListener {
            val intent = Intent(this, ChangePhoneActivity::class.java)
            profileUpdateLauncher.launch(intent)
        }

        findViewById<View>(R.id.rowDeviceManage).setOnClickListener {
            val intent = Intent(this, DeviceManageActivity::class.java)
            startActivity(intent)
        }

        findViewById<View>(R.id.rowPermissionManage).setOnClickListener {
            val intent = Intent(this, PermissionManageActivity::class.java)
            startActivity(intent)
        }

        findViewById<View>(R.id.rowClearCache).setOnClickListener {
            showClearCacheDialog()
        }

        rowDeleteAccount.setOnClickListener {
            // 跳转到删除账号确认页面
            val intent = Intent(this, DeleteAccountActivity::class.java)
            startActivity(intent)
        }
    }

    private fun updateCacheSize() {
        val cacheSize = getTotalCacheSize()
        tvCacheSize.text = formatSize(cacheSize)
    }

    /**
     * 显示退出登录确认弹窗
     */
    private fun showLogoutConfirmDialog() {
        LogoutConfirmDialog.newInstance()
            .setOnConfirmClickListener {
                performLogout()
            }
            .show(supportFragmentManager, LogoutConfirmDialog.TAG)
    }

    private fun performLogout() {
        if (isLoggingOut) return

        isLoggingOut = true
        btnLogout.isEnabled = false
        btnLogout.text = getString(R.string.account_security_logging_out)

        val token = SessionManager.token(this)
        val authApi = RetrofitClient.getInstance().getAuthApi()

        if (token.isNullOrBlank()) {
            completeLogout()
            return
        }

        authApi.logout("Bearer $token").enqueue(object : Callback<ApiResponse<Any>> {
            override fun onResponse(
                call: Call<ApiResponse<Any>>,
                response: Response<ApiResponse<Any>>
            ) {
                if (response.isSuccessful) {
                    val body = response.body()
                    if (body?.code == 0 || response.code() == 401) {
                        completeLogout()
                    } else {
                        showLogoutFailed(body?.message ?: "Logout failed, please try again.")
                    }
                } else {
                    if (response.code() == 401) {
                        completeLogout()
                    } else {
                        showLogoutFailed("Logout failed, code: ${response.code()}")
                    }
                }
            }

            override fun onFailure(call: Call<ApiResponse<Any>>, t: Throwable) {
                showLogoutFailed("Network error: ${t.localizedMessage}")
            }
        })
    }

    private fun showLogoutFailed(message: String) {
        isLoggingOut = false
        btnLogout.isEnabled = true
        btnLogout.text = getString(R.string.account_security_logout)
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun completeLogout() {
        // 使用协程确保数据清理完成后再跳转
        lifecycleScope.launch {
            try {
                // 同步清理所有用户数据
                SessionManager.logoutSync(this@AccountSecurityActivity)
                SessionManager.setLoggedIn(this@AccountSecurityActivity, false)

                // 在主线程跳转到主界面的用户Tab（未登录状态）
                withContext(Dispatchers.Main) {
                    val intent = Intent(this@AccountSecurityActivity, MainActivity::class.java)
                    intent.putExtra(MainActivity.EXTRA_TAB_INDEX, 3) // 跳转到用户Tab
                    intent.flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TASK
                    startActivity(intent)
                    finishAffinity()
                }
            } catch (e: Exception) {
                // 即使清理失败也跳转到主界面
                android.util.Log.e("AccountSecurity", "Logout cleanup failed", e)
                withContext(Dispatchers.Main) {
                    val intent = Intent(this@AccountSecurityActivity, MainActivity::class.java)
                    intent.putExtra(MainActivity.EXTRA_TAB_INDEX, 3) // 跳转到用户Tab
                    intent.flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TASK
                    startActivity(intent)
                    finishAffinity()
                }
            }
        }
    }

    private fun formatPhone(phone: String?): String {
        if (phone.isNullOrBlank()) {
            return getString(R.string.account_security_phone_placeholder)
        }
        return if (phone.length >= 7) {
            val prefix = phone.substring(0, 3)
            val suffix = phone.takeLast(4)
            "$prefix****$suffix"
        } else {
            phone
        }
    }

    private fun getTotalCacheSize(): Long {
        var size = 0L
        
        // 应用缓存目录
        size += getDirSize(cacheDir)
        externalCacheDir?.let { size += getDirSize(it) }
        
        // 扫描和导入的文档目录
        val documentsDir = File(getExternalFilesDir(null), "Documents")
        if (documentsDir.exists()) {
            size += getDirSize(documentsDir)
        }
        
        return size
    }

    private fun getDirSize(dir: File): Long {
        var result = 0L
        dir.listFiles()?.forEach { file ->
            result += if (file.isDirectory) getDirSize(file) else file.length()
        }
        return result
    }

    private fun formatSize(bytes: Long): String {
        if (bytes <= 0) return "0KB"
        val units = arrayOf("B", "KB", "MB", "GB")
        val digitGroups = (log10(bytes.toDouble()) / log10(1024.0)).toInt().coerceAtMost(units.lastIndex)
        val value = bytes / 1024.0.pow(digitGroups.toDouble())
        return String.format("%.1f%s", value, units[digitGroups])
    }

    /**
     * 显示清除缓存确认对话框
     */
    private fun showClearCacheDialog() {
        val cacheSize = getTotalCacheSize()
        val message = getString(R.string.clear_cache_dialog_message, formatSize(cacheSize))

        ConfirmDialogs.showConfirm(
            context = this,
            title = getString(R.string.clear_cache_dialog_title),
            message = message
        ) {
            performClearCache()
        }
    }

    /**
     * 执行清除缓存操作
     */
    private fun performClearCache() {
        lifecycleScope.launch {
            try {
                // 显示加载提示
                val progressDialog = AlertDialog.Builder(this@AccountSecurityActivity)
                    .setMessage(R.string.clear_cache_processing)
                    .setCancelable(false)
                    .create()
                progressDialog.show()

                withContext(Dispatchers.IO) {
                    // 1. 清除应用缓存目录
                    clearDirectory(cacheDir)
                    externalCacheDir?.let { clearDirectory(it) }

                    // 2. 清除扫描和导入的文档目录
                    val documentsDir = File(getExternalFilesDir(null), "Documents")
                    if (documentsDir.exists()) {
                        clearDirectory(documentsDir)
                    }

                    // 3. 清除Glide图片缓存
                    try {
                        Glide.get(this@AccountSecurityActivity).clearDiskCache()
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }

                    // 4. 清除数据库中的本地文件记录
                    try {
                        val db = AppDatabase.getDatabase(this@AccountSecurityActivity)
                        db.localFileDao().let { dao ->
                            // 清除所有已完成上传的记录
                            dao.cleanupOldRecords(System.currentTimeMillis())
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }

                // 在主线程更新UI
                withContext(Dispatchers.Main) {
                    // 清除内存缓存
                    Glide.get(this@AccountSecurityActivity).clearMemory()
                    
                    progressDialog.dismiss()
                    
                    // 更新缓存大小显示
                    updateCacheSize()
                    
                    Toast.makeText(
                        this@AccountSecurityActivity,
                        R.string.clear_cache_success,
                        Toast.LENGTH_SHORT
                    ).show()
                }

            } catch (e: Exception) {
                e.printStackTrace()
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        this@AccountSecurityActivity,
                        getString(R.string.clear_cache_failed, e.localizedMessage),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    /**
     * 清空目录但保留目录本身
     */
    private fun clearDirectory(dir: File) {
        if (!dir.exists() || !dir.isDirectory) return
        
        dir.listFiles()?.forEach { file ->
            if (file.isDirectory) {
                clearDirectory(file)
                file.delete()
            } else {
                file.delete()
            }
        }
    }

}
