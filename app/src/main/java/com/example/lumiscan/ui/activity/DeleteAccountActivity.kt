package com.example.lumiscan.ui.activity

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.lumiscan.R
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.dto.ApiResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response

/**
 * 删除账号确认页面
 * 要求用户输入"删除"二字才能确认删除
 */
class DeleteAccountActivity : AppCompatActivity() {

    private lateinit var etConfirmInput: EditText
    private lateinit var btnConfirmDelete: Button
    private var isDeletingAccount = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_delete_account)

        initViews()
        setupListeners()
    }

    private fun initViews() {
        etConfirmInput = findViewById(R.id.etConfirmInput)
        btnConfirmDelete = findViewById(R.id.btnConfirmDelete)
        
        findViewById<ImageView>(R.id.ivBack).setOnClickListener {
            finish()
        }
    }

    private fun setupListeners() {
        // 监听输入框文本变化
        etConfirmInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}

            override fun afterTextChanged(s: Editable?) {
                // 只有输入"删除"二字时才能点击确认按钮
                val isValid = s?.toString() == "删除"
                btnConfirmDelete.isEnabled = isValid
                
                // 根据启用状态改变按钮样式
                if (isValid) {
                    btnConfirmDelete.setBackgroundResource(R.drawable.bg_button_disabled)
                } else {
                    btnConfirmDelete.setBackgroundResource(R.drawable.bg_button_disabled)
                }
            }
        })

        // 确认删除按钮点击
        btnConfirmDelete.setOnClickListener {
            if (etConfirmInput.text.toString() == "删除") {
                performDeleteAccount()
            }
        }
    }

    /**
     * 执行删除账号操作
     */
    private fun performDeleteAccount() {
        if (isDeletingAccount) return

        val token = SessionManager.token(this)
        if (token.isNullOrBlank()) {
            Toast.makeText(this, R.string.account_delete_token_missing, Toast.LENGTH_SHORT).show()
            completeLogout()
            return
        }

        isDeletingAccount = true
        btnConfirmDelete.isEnabled = false
        btnConfirmDelete.text = getString(R.string.account_delete_in_progress)

        RetrofitClient.getInstance()
            .getUserApi()
            .deleteAccount("Bearer $token")
            .enqueue(object : Callback<ApiResponse<Any>> {
                override fun onResponse(
                    call: Call<ApiResponse<Any>>,
                    response: Response<ApiResponse<Any>>
                ) {
                    when {
                        response.isSuccessful -> {
                            val body = response.body()
                            if (body?.code == 0) {
                                onAccountDeleted()
                            } else {
                                showDeleteAccountFailed(
                                    body?.message ?: getString(R.string.account_delete_failed)
                                )
                            }
                        }
                        response.code() == 401 -> onAccountDeleted()
                        else -> showDeleteAccountFailed(
                            getString(R.string.account_delete_failed_with_code, response.code())
                        )
                    }
                }

                override fun onFailure(call: Call<ApiResponse<Any>>, t: Throwable) {
                    showDeleteAccountFailed(
                        getString(
                            R.string.account_delete_failed_with_reason,
                            t.localizedMessage ?: "unknown error"
                        )
                    )
                }
            })
    }

    /**
     * 账号删除成功
     */
    private fun onAccountDeleted() {
        Toast.makeText(this, R.string.account_delete_success, Toast.LENGTH_SHORT).show()
        completeLogout()
    }

    /**
     * 账号删除失败
     */
    private fun showDeleteAccountFailed(message: String) {
        isDeletingAccount = false
        btnConfirmDelete.isEnabled = true
        btnConfirmDelete.text = getString(R.string.account_delete_confirm_button)
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    /**
     * 完成登出，清除所有数据并返回登录页
     */
    private fun completeLogout() {
        // 使用协程确保数据清理完成后再跳转
        lifecycleScope.launch {
            try {
                // 同步清理所有用户数据
                SessionManager.logoutSync(this@DeleteAccountActivity)
                SessionManager.setLoggedIn(this@DeleteAccountActivity, false)

                // 在主线程跳转到登录页面
                withContext(Dispatchers.Main) {
                    val intent = Intent(this@DeleteAccountActivity, PhoneLoginActivity::class.java)
                    intent.flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TASK
                    startActivity(intent)
                    finishAffinity()
                }
            } catch (e: Exception) {
                // 即使清理失败也跳转到登录页面
                android.util.Log.e("DeleteAccount", "Logout cleanup failed", e)
                withContext(Dispatchers.Main) {
                    val intent = Intent(this@DeleteAccountActivity, PhoneLoginActivity::class.java)
                    intent.flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TASK
                    startActivity(intent)
                    finishAffinity()
                }
            }
        }
    }
}

