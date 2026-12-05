package com.example.lumiscan.ui.activity

import android.app.Activity
import android.os.Bundle
import android.os.CountDownTimer
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import com.example.lumiscan.R
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.dto.ApiResponse
import com.example.lumiscan.data.remote.dto.AuthDto
import com.example.lumiscan.data.remote.dto.UserDto
import com.example.lumiscan.databinding.ActivityChangePhoneBinding
import org.json.JSONObject
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response

/**
 * 更换手机号
 */
class ChangePhoneActivity : AppCompatActivity() {

    private lateinit var binding: ActivityChangePhoneBinding
    private val authApi = RetrofitClient.getInstance().authApi
    private val userApi = RetrofitClient.getInstance().userApi

    private var isSendingCode = false
    private var countDownTimer: CountDownTimer? = null
    private val smsCodeLength: Int by lazy { resources.getInteger(R.integer.sms_code_length) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (!SessionManager.isLoggedIn(this)) {
            Toast.makeText(this, "请先登录", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        binding = ActivityChangePhoneBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val currentPhone = SessionManager.getUserPhone(this)?.let { formatPhone(it) } ?: "--"
        binding.tvCurrentPhone.text = currentPhone

        binding.ivBack.setOnClickListener { finish() }
        binding.btnSendCode.setOnClickListener { sendSmsCode() }
        binding.btnConfirm.setOnClickListener { changePhone() }
    }

    override fun onDestroy() {
        super.onDestroy()
        countDownTimer?.cancel()
    }

    private fun sendSmsCode() {
        if (isSendingCode) return

        val phone = binding.etPhone.text?.toString()?.trim().orEmpty()
        if (!isValidPhone(phone)) {
            Toast.makeText(this, getString(R.string.change_phone_invalid_phone), Toast.LENGTH_SHORT).show()
            return
        }
        if (isSameAsCurrentPhone(phone)) {
            Toast.makeText(this, getString(R.string.change_phone_same_as_old), Toast.LENGTH_SHORT).show()
            return
        }

        isSendingCode = true
        binding.btnSendCode.isEnabled = false
        binding.btnSendCode.text = getString(R.string.change_phone_sending)

        authApi.sendSmsCode(AuthDto.SendSmsRequest(phone, "bind")).enqueue(object : Callback<ApiResponse<Any>> {
            override fun onResponse(call: Call<ApiResponse<Any>>, response: Response<ApiResponse<Any>>) {
                isSendingCode = false
                val body = response.body()
                val errorInfo = parseApiErrorInfo(response)
                if (response.isSuccessful && body?.code == 0) {
                    Toast.makeText(this@ChangePhoneActivity, getString(R.string.change_phone_send_success), Toast.LENGTH_SHORT).show()
                    startCountDown()
                } else {
                    binding.btnSendCode.isEnabled = true
                    binding.btnSendCode.text = getString(R.string.change_phone_send_code)
                    Toast.makeText(
                        this@ChangePhoneActivity,
                        resolveErrorMessage(body, errorInfo, "发送失败，请稍后重试"),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }

            override fun onFailure(call: Call<ApiResponse<Any>>, t: Throwable) {
                isSendingCode = false
                binding.btnSendCode.isEnabled = true
                binding.btnSendCode.text = getString(R.string.change_phone_send_code)
                Toast.makeText(this@ChangePhoneActivity, "发送失败，请检查网络后重试", Toast.LENGTH_SHORT).show()
            }
        })
    }

    private fun startCountDown() {
        countDownTimer?.cancel()
        binding.btnSendCode.isEnabled = false
        countDownTimer = object : CountDownTimer(60_000, 1_000) {
            override fun onTick(millisUntilFinished: Long) {
                val seconds = millisUntilFinished / 1000
                binding.btnSendCode.text = getString(R.string.change_phone_resend_in, seconds)
            }

            override fun onFinish() {
                binding.btnSendCode.isEnabled = true
                binding.btnSendCode.text = getString(R.string.change_phone_send_code)
            }
        }.start()
    }

    private fun changePhone() {
        val phone = binding.etPhone.text?.toString()?.trim().orEmpty()
        val code = binding.etCode.text?.toString()?.trim().orEmpty()

        if (!isValidPhone(phone)) {
            Toast.makeText(this, getString(R.string.change_phone_invalid_phone), Toast.LENGTH_SHORT).show()
            return
        }
        if (isSameAsCurrentPhone(phone)) {
            Toast.makeText(this, getString(R.string.change_phone_same_as_old), Toast.LENGTH_SHORT).show()
            return
        }

        if (code.length != smsCodeLength) {
            Toast.makeText(this, getString(R.string.change_phone_invalid_code, smsCodeLength), Toast.LENGTH_SHORT).show()
            return
        }

        val token = SessionManager.token(this)
        if (token.isNullOrBlank()) {
            Toast.makeText(this, "登录状态已失效，请重新登录", Toast.LENGTH_SHORT).show()
            return
        }

        setLoading(true)
        val request = UserDto.ChangePhoneRequest(newPhone = phone, code = code)
        userApi.changePhone("Bearer $token", request).enqueue(object : Callback<ApiResponse<Any>> {
            override fun onResponse(call: Call<ApiResponse<Any>>, response: Response<ApiResponse<Any>>) {
                setLoading(false)
                val body = response.body()
                val errorInfo = parseApiErrorInfo(response)
                if (response.isSuccessful && body?.code == 0) {
                    SessionManager.saveUserPhone(this@ChangePhoneActivity, phone)
                    Toast.makeText(this@ChangePhoneActivity, getString(R.string.change_phone_success), Toast.LENGTH_SHORT).show()
                    setResult(Activity.RESULT_OK)
                    finish()
                } else {
                    Toast.makeText(
                        this@ChangePhoneActivity,
                        resolveErrorMessage(body, errorInfo, getString(R.string.change_phone_failed)),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }

            override fun onFailure(call: Call<ApiResponse<Any>>, t: Throwable) {
                setLoading(false)
                Toast.makeText(this@ChangePhoneActivity, getString(R.string.change_phone_failed), Toast.LENGTH_SHORT).show()
            }
        })
    }

    private fun setLoading(loading: Boolean) {
        binding.loadingLayout.isVisible = loading
        binding.btnConfirm.isEnabled = !loading
        binding.btnSendCode.isEnabled = !loading && countDownTimer == null
    }

    private fun isValidPhone(phone: String): Boolean {
        return phone.matches(Regex("^1[3-9]\\d{9}$"))
    }

    private fun isSameAsCurrentPhone(phone: String): Boolean {
        val currentPhone = SessionManager.getUserPhone(this)
        if (currentPhone.isNullOrBlank()) return false
        val input = normalizePhoneForCompare(phone)
        val current = normalizePhoneForCompare(currentPhone)
        if (input.isBlank() || current.isBlank()) return false
        if (!current.contains("*")) {
            return input == current
        }
        if (current.length < 7 || input.length < 11) return false
        val prefix = current.take(3)
        val suffix = current.takeLast(4)
        return input.startsWith(prefix) && input.endsWith(suffix)
    }

    private fun normalizePhoneForCompare(phone: String?): String {
        val trimmed = phone?.replace("\\s+".toRegex(), "").orEmpty()
        return when {
            trimmed.startsWith("+86") -> trimmed.removePrefix("+86")
            trimmed.startsWith("86") -> trimmed.removePrefix("86")
            else -> trimmed
        }
    }

    private fun resolveErrorMessage(
        body: ApiResponse<Any>?,
        errorInfo: ApiErrorInfo?,
        fallback: String
    ): String {
        val message = when {
            !body?.message.isNullOrBlank() -> body?.message?.trim().orEmpty()
            !errorInfo?.message.isNullOrBlank() -> errorInfo?.message?.trim().orEmpty()
            else -> ""
        }
        val code = body?.code ?: errorInfo?.code
        val errorType = errorInfo?.errorType.orEmpty()

        if (isSamePhoneError(message, errorType)) {
            return getString(R.string.change_phone_same_as_old)
        }
        if (isPhoneRegisteredError(code, message, errorType)) {
            return getString(R.string.change_phone_registered)
        }
        return if (message.isNotBlank()) message else fallback
    }

    private fun isPhoneRegisteredError(code: Int?, message: String?, errorType: String?): Boolean {
        if (code == 409) return true
        val type = errorType?.uppercase().orEmpty()
        if (type == "PHONE_ALREADY_REGISTERED" || type == "PHONE_NUMBER_REGISTERED") return true
        val msg = message.orEmpty()
        if (msg.isBlank()) return false
        val keywords = listOf(
            "已注册",
            "已绑定",
            "已存在",
            "占用",
            "手机号已",
            "already registered",
            "already exists",
            "phone already"
        )
        return keywords.any { msg.contains(it, ignoreCase = true) }
    }

    private fun isSamePhoneError(message: String?, errorType: String?): Boolean {
        val type = errorType?.uppercase().orEmpty()
        if (type == "SAME_PHONE_NUMBER") return true
        val msg = message.orEmpty()
        if (msg.isBlank()) return false
        val keywords = listOf(
            "与当前手机号相同",
            "手机号相同",
            "same phone"
        )
        return keywords.any { msg.contains(it, ignoreCase = true) }
    }

    private fun parseApiErrorInfo(response: Response<*>): ApiErrorInfo? {
        if (response.isSuccessful) return null
        val raw = response.errorBody()?.string().orEmpty()
        if (raw.isBlank()) return null
        return runCatching {
            val json = JSONObject(raw)
            val code = if (json.has("code") && !json.isNull("code")) json.optInt("code") else null
            val message = json.optString("message", "")
            val data = json.optJSONObject("data")
            val errorType = data?.optString("errorType", "")?.takeIf { it.isNotBlank() }
            ApiErrorInfo(code = code, message = message, errorType = errorType)
        }.getOrNull()
    }

    private data class ApiErrorInfo(
        val code: Int?,
        val message: String?,
        val errorType: String?
    )

    private fun formatPhone(phone: String): String {
        return if (phone.length >= 11) {
            phone.replaceRange(3, 7, "****")
        } else {
            phone
        }
    }
}
