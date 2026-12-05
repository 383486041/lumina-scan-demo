package com.example.lumiscan.ui.dialog

import android.app.Dialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.*
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.example.lumiscan.BuildConfig
import com.example.lumiscan.R
import com.example.lumiscan.data.local.SessionManager
import com.example.lumiscan.data.remote.RetrofitClient
import com.example.lumiscan.data.remote.dto.ApiResponse
import com.example.lumiscan.data.remote.dto.AuthDto
import com.example.lumiscan.data.remote.dto.UserDto
import com.example.lumiscan.util.DeviceInfoUtil
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response
import com.example.lumiscan.analytics.events.PageEvents
import com.example.lumiscan.analytics.events.UserEvents
import com.example.lumiscan.analytics.enums.LoginMethod

class LoginBottomSheetDialogFragment : BottomSheetDialogFragment() {

    private lateinit var viewFlipper: ViewFlipper
    private lateinit var etPhone: EditText
    private lateinit var etCode: EditText
    private lateinit var btnGetCode: Button
    private lateinit var btnLogin: Button
    private lateinit var cbProtocol: CheckBox
    private lateinit var tvPrivacyPolicy: TextView
    private lateinit var tvPhoneDisplay: TextView
    private lateinit var tvBack: TextView

    private var isSendingCode = false
    private var currentPhone = ""
    private var isLoginSuccessful = false

    var onLoginSuccess: (() -> Unit)? = null
    var onDismissWithoutLogin: (() -> Unit)? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.dialog_login_bottom_sheet, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // 埋点：登录页展示
        PageEvents.trackLogin(requireContext())
        initViews(view)
        setupListeners()
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val dialog = super.onCreateDialog(savedInstanceState) as BottomSheetDialog
        dialog.setOnShowListener {
            val bottomSheet = dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            bottomSheet?.setBackgroundResource(android.R.color.transparent)
            
            bottomSheet?.let { sheet ->
                val behavior = BottomSheetBehavior.from(sheet)
                behavior.state = BottomSheetBehavior.STATE_EXPANDED
                behavior.skipCollapsed = true
            }
        }
        return dialog
    }

    private fun initViews(view: View) {
        viewFlipper = view.findViewById(R.id.view_flipper)
        etPhone = view.findViewById(R.id.et_phone)
        etCode = view.findViewById(R.id.et_code)
        btnGetCode = view.findViewById(R.id.btn_get_code)
        btnLogin = view.findViewById(R.id.btn_login)
        cbProtocol = view.findViewById(R.id.cb_protocol)
        tvPrivacyPolicy = view.findViewById(R.id.tv_privacy_policy)
        tvPhoneDisplay = view.findViewById(R.id.tv_phone_display)
        tvBack = view.findViewById(R.id.tv_back)
        
        viewFlipper.setInAnimation(requireContext(), R.anim.right_in_activity)
        viewFlipper.setOutAnimation(requireContext(), R.anim.slide_out_left)
    }

    private fun setupListeners() {
        btnGetCode.setOnClickListener {
            val phone = etPhone.text.toString().trim()
            if (!cbProtocol.isChecked) {
                Toast.makeText(requireContext(), "请先勾选并同意隐私政策", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            SessionManager.acceptPrivacy(requireContext())
            if (!validatePhone(phone)) {
                Toast.makeText(requireContext(), "请输入正确的手机号", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            
            if (isSendingCode) return@setOnClickListener

            currentPhone = phone
            sendVerificationCode(phone)
        }

        btnLogin.setOnClickListener {
             val code = etCode.text.toString().trim()
             if (!cbProtocol.isChecked) {
                 Toast.makeText(requireContext(), "请先勾选并同意隐私政策", Toast.LENGTH_SHORT).show()
                 return@setOnClickListener
             }
             SessionManager.acceptPrivacy(requireContext())
             if (code.length !in 4..6) {
                 Toast.makeText(requireContext(), "请输入4位或6位验证码", Toast.LENGTH_SHORT).show()
                 return@setOnClickListener
             }
             login(currentPhone, code)
        }
        
        tvBack.setOnClickListener {
            viewFlipper.setInAnimation(requireContext(), R.anim.slide_in_left)
            viewFlipper.setOutAnimation(requireContext(), R.anim.right_out_activity)
            viewFlipper.showPrevious()
            
            viewFlipper.postDelayed({
                if (isAdded) {
                    viewFlipper.setInAnimation(requireContext(), R.anim.right_in_activity)
                    viewFlipper.setOutAnimation(requireContext(), R.anim.slide_out_left)
                }
            }, 500)
        }
        
        tvPrivacyPolicy.setOnClickListener {
            PrivacyPolicyBottomSheetDialogFragment.newInstance()
                .show(childFragmentManager, PrivacyPolicyBottomSheetDialogFragment.TAG)
        }
    }

    private fun validatePhone(phone: String): Boolean {
        return phone.length == 11 && phone.matches(Regex("^1[3-9]\\d{9}$"))
    }

    private fun sendVerificationCode(phone: String) {
        isSendingCode = true
        btnGetCode.isEnabled = false
        btnGetCode.text = "发送中..."

        val request = AuthDto.SendSmsRequest(phone, "login")
        RetrofitClient.getInstance().authApi.sendSmsCode(request).enqueue(object : Callback<ApiResponse<Any>> {
            override fun onResponse(call: Call<ApiResponse<Any>>, response: Response<ApiResponse<Any>>) {
                 if (response.isSuccessful && response.body()?.code == 0) {
                     Toast.makeText(requireContext(), "验证码已发送", Toast.LENGTH_SHORT).show()
                     tvPhoneDisplay.text = "已发送至 $phone"
                     viewFlipper.showNext()
                 } else {
                     val msg = response.body()?.message ?: "发送失败"
                     Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
                 }
                 isSendingCode = false
                 btnGetCode.isEnabled = true
                 btnGetCode.text = "获取验证码"
            }

            override fun onFailure(call: Call<ApiResponse<Any>>, t: Throwable) {
                Toast.makeText(requireContext(), "网络请求失败: ${t.message}", Toast.LENGTH_SHORT).show()
                isSendingCode = false
                btnGetCode.isEnabled = true
                btnGetCode.text = "获取验证码"
            }
        })
    }

    private fun login(phone: String, code: String) {
        btnLogin.isEnabled = false
        btnLogin.text = "登录中..."
        
        val deviceInfo = DeviceInfoUtil.getDeviceSummary(requireContext())
        val appVersion = getAppVersion()
        val requestDeviceInfo = AuthDto.DeviceInfo(
            deviceInfo.deviceName,
            deviceInfo.deviceModel,
            deviceInfo.osVersion,
            appVersion,
            deviceInfo.deviceId
        ).apply {
            platform = "android"
        }

        val request = AuthDto.LoginRequest(
            phone, code, 
            deviceInfo.deviceId, 
            deviceInfo.deviceName, 
            deviceInfo.deviceType, 
            deviceInfo.deviceModel, 
            "android",
            requestDeviceInfo
        )
        
        RetrofitClient.getInstance().authApi.loginWithSms(request).enqueue(object : Callback<ApiResponse<AuthDto.LoginResponse>> {
            override fun onResponse(call: Call<ApiResponse<AuthDto.LoginResponse>>, response: Response<ApiResponse<AuthDto.LoginResponse>>) {
                if (response.isSuccessful && response.body()?.code == 0) {
                    val loginData = response.body()?.data
                    if (loginData != null) {
                        val userInfo = loginData.user
                        userInfo?.phone = phone

                        SessionManager.saveToken(requireContext(), loginData.token)
                        SessionManager.saveRefreshToken(requireContext(), loginData.refreshToken)
                        SessionManager.saveUserInfo(requireContext(), userInfo)
                        SessionManager.saveUserPhone(requireContext(), phone)
                        SessionManager.setLoggedIn(requireContext(), true)
                        refreshUserDetail(loginData.token)

                        // 埋点：登录成功
                        UserEvents.trackLoginSuccess(requireContext(), LoginMethod.SMS, userInfo?.id?.toString())

                        Toast.makeText(requireContext(), "登录成功", Toast.LENGTH_SHORT).show()
                        isLoginSuccessful = true
                        onLoginSuccess?.invoke()
                        dismiss()
                    } else {
                         // 埋点：登录失败
                         UserEvents.trackLoginFail(requireContext(), LoginMethod.SMS, "登录数据异常")
                         Toast.makeText(requireContext(), "登录数据异常", Toast.LENGTH_SHORT).show()
                    }
                } else {
                    val msg = response.body()?.message ?: "登录失败"
                    // 埋点：登录失败
                    UserEvents.trackLoginFail(requireContext(), LoginMethod.SMS, msg)
                    Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
                }
                btnLogin.isEnabled = true
                btnLogin.text = "登录"
            }

            override fun onFailure(call: Call<ApiResponse<AuthDto.LoginResponse>>, t: Throwable) {
                // 埋点：登录失败
                UserEvents.trackLoginFail(requireContext(), LoginMethod.SMS, t.message ?: "网络错误")
                Toast.makeText(requireContext(), "登录失败: ${t.message}", Toast.LENGTH_SHORT).show()
                btnLogin.isEnabled = true
                btnLogin.text = "登录"
            }
        })
    }

    private fun getAppVersion(): String {
        return try {
            val versionName = requireContext().packageManager
                .getPackageInfo(requireContext().packageName, 0).versionName
            versionName ?: BuildConfig.VERSION_NAME
        } catch (_: Exception) {
            BuildConfig.VERSION_NAME
        }
    }

    private fun refreshUserDetail(token: String?) {
        if (token.isNullOrBlank()) return
        val authHeader = "Bearer $token"
        RetrofitClient.getInstance().userApi.getUserDetail(authHeader)
            .enqueue(object : Callback<ApiResponse<UserDto.UserDetailResponse>> {
                override fun onResponse(
                    call: Call<ApiResponse<UserDto.UserDetailResponse>>,
                    response: Response<ApiResponse<UserDto.UserDetailResponse>>
                ) {
                    val data = response.body()?.data ?: return
                    if (response.isSuccessful && response.body()?.code == 0) {
                        SessionManager.saveUserDetailToDbAsync(requireContext(), data)
                    }
                }

                override fun onFailure(
                    call: Call<ApiResponse<UserDto.UserDetailResponse>>,
                    t: Throwable
                ) {
                    // No-op.
                }
            })
    }

    override fun onDismiss(dialog: android.content.DialogInterface) {
        super.onDismiss(dialog)
        // 如果未登录成功就关闭弹窗，触发取消回调
        if (!isLoginSuccessful) {
            onDismissWithoutLogin?.invoke()
        }
    }
}
