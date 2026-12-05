package com.example.lumiscan.ui.activity

import android.app.Activity
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.lumiscan.R
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.dto.ApiResponse
import com.example.lumiscan.data.remote.dto.UserDto
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response

/**
 * 编辑昵称页面
 */
class EditNicknameActivity : AppCompatActivity() {

    private lateinit var etNickname: EditText
    private lateinit var tvCharCount: TextView
    private lateinit var btnSave: Button

    private var isUpdating = false
    private var originalNickname: String = ""

    companion object {
        private const val MAX_NICKNAME_LENGTH = 20
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_edit_nickname)

        originalNickname = intent.getStringExtra("current_nickname") ?: ""

        initViews()
        setupListeners()
        loadCurrentNickname()
    }

    private fun initViews() {
        findViewById<ImageView>(R.id.ivBack).setOnClickListener { finish() }

        etNickname = findViewById(R.id.etNickname)
        tvCharCount = findViewById(R.id.tvCharCount)
        btnSave = findViewById(R.id.btnSave)

        // 设置焦点并弹出键盘
        etNickname.requestFocus()
    }

    private fun setupListeners() {
        etNickname.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                updateCharCount(s?.length ?: 0)
                updateSaveButtonState()
            }

            override fun afterTextChanged(s: Editable?) {}
        })

        btnSave.setOnClickListener {
            saveNickname()
        }
    }

    private fun loadCurrentNickname() {
        etNickname.setText(originalNickname)
        etNickname.setSelection(originalNickname.length)
        updateCharCount(originalNickname.length)
    }

    private fun updateCharCount(count: Int) {
        tvCharCount.text = "$count/$MAX_NICKNAME_LENGTH"
    }

    private fun updateSaveButtonState() {
        val newNickname = etNickname.text.toString().trim()
        btnSave.isEnabled = newNickname.isNotBlank() && newNickname != originalNickname
    }

    private fun saveNickname() {
        if (isUpdating) {
            return
        }

        val newNickname = etNickname.text.toString().trim()
        
        if (newNickname.isBlank()) {
            Toast.makeText(this, "昵称不能为空", Toast.LENGTH_SHORT).show()
            return
        }

        if (newNickname.length > MAX_NICKNAME_LENGTH) {
            Toast.makeText(this, "昵称不能超过${MAX_NICKNAME_LENGTH}个字符", Toast.LENGTH_SHORT).show()
            return
        }

        if (newNickname == originalNickname) {
            Toast.makeText(this, "昵称未修改", Toast.LENGTH_SHORT).show()
            return
        }

        isUpdating = true
        btnSave.isEnabled = false
        btnSave.text = "保存中..."

        val token = SessionManager.token(this)
        if (token.isNullOrBlank()) {
            showUpdateError("未登录，请重新登录")
            return
        }

        val userApi = RetrofitClient.getInstance().getUserApi()
        val request = UserDto.UpdateProfileRequest(
            nickname = newNickname,
            avatar = null
        )

        userApi.updateProfile("Bearer $token", request)
            .enqueue(object : Callback<ApiResponse<Any>> {
                override fun onResponse(
                    call: Call<ApiResponse<Any>>,
                    response: Response<ApiResponse<Any>>
                ) {
                    if (response.isSuccessful) {
                        val body = response.body()
                        if (body?.code == 0) {
                            handleUpdateSuccess(newNickname)
                        } else {
                            showUpdateError(body?.message ?: "更新失败")
                        }
                    } else {
                        if (response.code() == 401) {
                            showUpdateError("登录已过期，请重新登录")
                        } else {
                            showUpdateError("更新失败: ${response.code()}")
                        }
                    }
                }

                override fun onFailure(call: Call<ApiResponse<Any>>, t: Throwable) {
                    showUpdateError("网络错误: ${t.message}")
                }
            })
    }

    private fun handleUpdateSuccess(newNickname: String) {
        // 更新本地缓存
        SessionManager.saveUserNickname(this, newNickname)

        Toast.makeText(this, "昵称已更新", Toast.LENGTH_SHORT).show()

        // 返回结果
        setResult(Activity.RESULT_OK)
        finish()
    }

    private fun showUpdateError(message: String) {
        isUpdating = false
        btnSave.isEnabled = true
        btnSave.text = "保存"
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}

