package com.example.lumiscan.ui.activity;

import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.view.View;
import android.view.WindowInsetsController;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.lumiscan.BuildConfig;
import com.example.lumiscan.R;
import com.example.lumiscan.core.auth.PhoneAuthManager;
import com.example.lumiscan.data.local.SessionManager;
import com.example.lumiscan.data.remote.RetrofitClient;
import com.example.lumiscan.data.remote.dto.ApiResponse;
import com.example.lumiscan.data.remote.dto.AuthDto;
import com.example.lumiscan.data.remote.dto.UserDto;
import com.example.lumiscan.ui.dialog.PrivacyPolicyBottomSheetDialogFragment;
import com.example.lumiscan.util.DeviceInfoUtil;

import android.widget.ScrollView;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * 手机号登录页
 */
public class PhoneLoginActivity extends AppCompatActivity {

    private ImageView ivBack;
    private ScrollView svLogin;
    private EditText etPhone;
    private EditText etCode;
    private CheckBox cbProtocol;
    private LinearLayout llProtocol;
    private TextView tvLogin;
    private TextView tvSendCode;
    private TextView tvPrivacyPolicy;
    private TextView tvOneClickLogin;

    private CountDownTimer countDownTimer;
    private boolean isSendingCode = false;
    private boolean isOneClickLoginInProgress = false;
    private boolean isFromOneClickLogin = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // 延迟初始化号码认证SDK（在用户进入登录页时才初始化，避免应用启动时申请电话权限）
        if (!PhoneAuthManager.INSTANCE.isInitialized()) {
            PhoneAuthManager.INSTANCE.init(getApplicationContext());
        }

        // 记录是否从一键登录页面切换过来
        isFromOneClickLogin = getIntent().getBooleanExtra("from_one_click_login", false);

        // 优先跳转到一键登录页面（如果SDK已初始化且环境支持）
        if (shouldRedirectToOneClickLogin()) {
            Intent intent = new Intent(this, PhoneLoginActivityNew.class);
            startActivity(intent);
            finish();
            return;
        }

        // 启用沉浸式全屏，让背景延伸到状态栏
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().setStatusBarColor(Color.TRANSPARENT);

        setContentView(R.layout.activity_phone_login_layout);

        // 设置状态栏为浅色模式（深色图标），因为登录页背景较浅
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            getWindow().getInsetsController().setSystemBarsAppearance(
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
                    WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            );
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            );
        }

        initViews();
        setupListeners();
        setupEdgeToEdge();
    }

    /**
     * 设置边到边显示，让内容避开状态栏
     */
    private void setupEdgeToEdge() {
        // 为内容容器添加顶部和底部内边距，避开状态栏，并在键盘弹出时将内容顶起
        LinearLayout contentContainer = findViewById(R.id.ll_content_container);
        if (contentContainer != null) {
            ViewCompat.setOnApplyWindowInsetsListener(contentContainer, (v, windowInsets) -> {
                int statusBarHeight = windowInsets.getInsets(WindowInsetsCompat.Type.statusBars()).top;
                // 获取键盘的高度
                int imeHeight = windowInsets.getInsets(WindowInsetsCompat.Type.ime()).bottom;
                // 获取底部导航栏的高度（如果没有开启全面屏手势）
                int navBarHeight = windowInsets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom;
                
                // 底部边距取键盘高度和导航栏高度中的最大值
                int bottomPadding = Math.max(imeHeight, navBarHeight);
                
                v.setPadding(v.getPaddingLeft(), statusBarHeight, v.getPaddingRight(), bottomPadding);
                
                // 当键盘弹出时，自动滚动到底部
                if (imeHeight > 0 && svLogin != null) {
                    svLogin.post(() -> svLogin.fullScroll(View.FOCUS_DOWN));
                }
                
                return windowInsets;
            });
        }
    }

    private void initViews() {
        ivBack = findViewById(R.id.iv_back);
        svLogin = findViewById(R.id.sv_login);
        etPhone = findViewById(R.id.et_phone);
        etCode = findViewById(R.id.et_code);
        cbProtocol = findViewById(R.id.cb_protocol);
        llProtocol = findViewById(R.id.ll_protocol);
        tvLogin = findViewById(R.id.tv_login);
        tvSendCode = findViewById(R.id.tv_send_code);
        tvPrivacyPolicy = findViewById(R.id.tv_privacy_policy);
        tvOneClickLogin = findViewById(R.id.tv_one_click_login);

        // 同意协议后才允许点击登录（背景颜色通过 selector 控制）
        tvLogin.setEnabled(cbProtocol.isChecked());
        tvLogin.setAlpha(1f); // 禁止系统自动降低透明度
    }

    private void setupListeners() {
        // 返回按钮 - 直接关闭页面返回上一页（主页）
        // 如果是从一键登录降级过来的，不再返回一键登录页
        ivBack.setOnClickListener(v -> {
            finish();
        });

        cbProtocol.setOnCheckedChangeListener((buttonView, isChecked) -> {
            tvLogin.setEnabled(isChecked);
        });
        llProtocol.setOnClickListener(v -> {
            boolean newState = !cbProtocol.isChecked();
            cbProtocol.setChecked(newState);
        });

        // 发送验证码
        tvSendCode.setOnClickListener(v -> {
            // 检查是否勾选协议
            if (!cbProtocol.isChecked()) {
                Toast.makeText(this, "请先勾选并同意隐私政策", Toast.LENGTH_SHORT).show();
                return;
            }

            SessionManager.INSTANCE.acceptPrivacy(this);

            String phone = etPhone.getText().toString().trim();
            if (!validatePhone(phone)) {
                Toast.makeText(this, "请输入正确的手机号", Toast.LENGTH_SHORT).show();
                return;
            }

            if (isSendingCode) {
                return;
            }

            sendVerificationCode(phone);
        });

        // 隐私政策点击
        tvPrivacyPolicy.setOnClickListener(v -> {
            PrivacyPolicyBottomSheetDialogFragment.Companion.newInstance()
                .show(getSupportFragmentManager(), PrivacyPolicyBottomSheetDialogFragment.TAG);
        });

        // 登录
        tvLogin.setOnClickListener(v -> {
            if (!cbProtocol.isChecked()) {
                Toast.makeText(this, "请先勾选并同意隐私政策", Toast.LENGTH_SHORT).show();
                return;
            }

            SessionManager.INSTANCE.acceptPrivacy(this);

            String phone = etPhone.getText().toString().trim();
            String code = etCode.getText().toString().trim();

            if (!validatePhone(phone)) {
                Toast.makeText(this, "请输入正确的手机号", Toast.LENGTH_SHORT).show();
                return;
            }

            if (!(code.length() == 4 || code.length() == 6)) {
                Toast.makeText(this, "请输入4位或6位验证码", Toast.LENGTH_SHORT).show();
                return;
            }

            login(phone, code);
        });

        // 一键登录
        tvOneClickLogin.setOnClickListener(v -> {
            if (!cbProtocol.isChecked()) {
                Toast.makeText(this, "请先勾选并同意隐私政策", Toast.LENGTH_SHORT).show();
                return;
            }

            SessionManager.INSTANCE.acceptPrivacy(this);
            oneClickLogin();
        });
    }

    private boolean validatePhone(String phone) {
        return phone.length() == 11 && phone.matches("^1[3-9]\\d{9}$");
    }

    private void sendVerificationCode(String phone) {
        isSendingCode = true;
        tvSendCode.setEnabled(false);

        AuthDto.SendSmsRequest request = new AuthDto.SendSmsRequest(phone, "login");
        RetrofitClient.getInstance().getAuthApi().sendSmsCode(request).enqueue(new Callback<ApiResponse<Object>>() {
            @Override
            public void onResponse(Call<ApiResponse<Object>> call, Response<ApiResponse<Object>> response) {
                if (response.isSuccessful() && response.body() != null && response.body().getCode() == 0) {
                    Toast.makeText(PhoneLoginActivity.this, "验证码已发送", Toast.LENGTH_SHORT).show();
                    startCountDown();
                } else {
                    String message = response.body() != null ? response.body().getMessage() : "发送失败，请重试";
                    Toast.makeText(PhoneLoginActivity.this, message, Toast.LENGTH_SHORT).show();
                    isSendingCode = false;
                    tvSendCode.setEnabled(true);
                }
            }

            @Override
            public void onFailure(Call<ApiResponse<Object>> call, Throwable t) {
                t.printStackTrace();
                Toast.makeText(PhoneLoginActivity.this, "网络请求失败: " + t.getMessage(), Toast.LENGTH_SHORT).show();
                isSendingCode = false;
                tvSendCode.setEnabled(true);
            }
        });
    }

    private void startCountDown() {
        if (countDownTimer != null) {
            countDownTimer.cancel();
        }

        countDownTimer = new CountDownTimer(60000, 1000) {
            @Override
            public void onTick(long millisUntilFinished) {
                long seconds = millisUntilFinished / 1000;
                tvSendCode.setText(seconds + "秒后重新发送");
            }

            @Override
            public void onFinish() {
                tvSendCode.setText("发送验证码");
                tvSendCode.setEnabled(true);
                isSendingCode = false;
            }
        }.start();
    }

    private void login(String phone, String code) {
        // 获取设备信息
        DeviceInfoUtil.DeviceInfo deviceInfo = DeviceInfoUtil.INSTANCE.getDeviceSummary(this);
        String appVersion = getAppVersion();

        // 构造新结构 deviceInfo（兼容后端新解析）
        AuthDto.DeviceInfo requestDeviceInfo = new AuthDto.DeviceInfo(
            deviceInfo.getDeviceName(),
            deviceInfo.getDeviceModel(),
            deviceInfo.getOsVersion(),
            appVersion,
            deviceInfo.getDeviceId()
        );
        requestDeviceInfo.setPlatform("android");

        // 创建双格式设备信息登录请求（旧字段 + deviceInfo）
        AuthDto.LoginRequest request = new AuthDto.LoginRequest(
            phone,
            code,
            deviceInfo.getDeviceId(),
            deviceInfo.getDeviceName(),
            deviceInfo.getDeviceType(),
            deviceInfo.getDeviceModel(),
            "android",
            requestDeviceInfo
        );

        RetrofitClient.getInstance().getAuthApi().loginWithSms(request).enqueue(new Callback<ApiResponse<AuthDto.LoginResponse>>() {
            @Override
            public void onResponse(Call<ApiResponse<AuthDto.LoginResponse>> call, Response<ApiResponse<AuthDto.LoginResponse>> response) {
                android.util.Log.d("PhoneLoginActivity", "========== Login Response ==========");
                android.util.Log.d("PhoneLoginActivity", "Response code: " + response.code());
                android.util.Log.d("PhoneLoginActivity", "Is successful: " + response.isSuccessful());

                if (response.isSuccessful() && response.body() != null && response.body().getCode() == 0) {
                    android.util.Log.d("PhoneLoginActivity", "API response code: " + response.body().getCode());
                    android.util.Log.d("PhoneLoginActivity", "API response message: " + response.body().getMessage());

                    AuthDto.LoginResponse loginData = response.body().getData();
                    if (loginData != null) {
                        // 打印登录数据详情
                        android.util.Log.d("PhoneLoginActivity", "Login data received:");
                        android.util.Log.d("PhoneLoginActivity", "  Token: " + (loginData.getToken() != null ? loginData.getToken().substring(0, Math.min(30, loginData.getToken().length())) + "..." : "NULL"));
                        android.util.Log.d("PhoneLoginActivity", "  RefreshToken: " + (loginData.getRefreshToken() != null ? "exists" : "NULL"));
                        android.util.Log.d("PhoneLoginActivity", "  User: " + (loginData.getUser() != null ? "exists" : "NULL"));

                        // 获取用户信息并设置手机号（后端登录接口不返回手机号，需要手动设置）
                        AuthDto.UserInfo userInfo = loginData.getUser();
                        if (userInfo != null) {
                            // 关键：将用户输入的手机号设置到UserInfo，用于测试账号VIP检测
                            userInfo.setPhone(phone);
                            android.util.Log.d("PhoneLoginActivity", "  User ID: " + userInfo.getId());
                            android.util.Log.d("PhoneLoginActivity", "  User Phone: " + userInfo.getPhone());
                            android.util.Log.d("PhoneLoginActivity", "  User Nickname: " + userInfo.getNickname());
                        }

                        // 保存登录信息
                        SessionManager.INSTANCE.saveToken(PhoneLoginActivity.this, loginData.getToken());
                        SessionManager.INSTANCE.saveRefreshToken(PhoneLoginActivity.this, loginData.getRefreshToken());
                        SessionManager.INSTANCE.saveUserInfo(PhoneLoginActivity.this, userInfo);
                        SessionManager.INSTANCE.saveUserPhone(PhoneLoginActivity.this, phone);
                        SessionManager.INSTANCE.setLoggedIn(PhoneLoginActivity.this, true);
                        refreshUserDetail(loginData.getToken());

                        android.util.Log.d("PhoneLoginActivity", "Login info saved successfully");
                        android.util.Log.d("PhoneLoginActivity", "========================================");

                        Toast.makeText(PhoneLoginActivity.this, "登录成功", Toast.LENGTH_SHORT).show();
                        goMain();
                    } else {
                        android.util.Log.e("PhoneLoginActivity", "Login data is NULL!");
                        Toast.makeText(PhoneLoginActivity.this, "登录失败，数据异常", Toast.LENGTH_SHORT).show();
                    }
                } else {
                    String message = response.body() != null ? response.body().getMessage() : "登录失败，请重试";
                    android.util.Log.e("PhoneLoginActivity", "Login failed: " + message);
                    Toast.makeText(PhoneLoginActivity.this, message, Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public void onFailure(Call<ApiResponse<AuthDto.LoginResponse>> call, Throwable t) {
                t.printStackTrace();
                Toast.makeText(PhoneLoginActivity.this, "网络请求失败: " + t.getMessage(), Toast.LENGTH_SHORT).show();
            }
        });
    }

    /**
     * 一键登录
     */
    private void oneClickLogin() {
        if (isOneClickLoginInProgress) {
            return;
        }

        // 检查SDK是否初始化
        if (!PhoneAuthManager.INSTANCE.isInitialized()) {
            Toast.makeText(this, "一键登录服务未初始化", Toast.LENGTH_SHORT).show();
            return;
        }

        // 检查环境是否支持
        if (!PhoneAuthManager.INSTANCE.checkEnvironment()) {
            Toast.makeText(this, "当前网络环境不支持一键登录，请使用验证码登录", Toast.LENGTH_SHORT).show();
            return;
        }

        isOneClickLoginInProgress = true;
        tvOneClickLogin.setEnabled(false);
        tvOneClickLogin.setText("正在获取手机号...");

        PhoneAuthManager.INSTANCE.getLoginToken(this, 5000,
            token -> {
                // 获取Token成功，调用后端API
                android.util.Log.d("PhoneLoginActivity", "一键登录Token获取成功: " + token.substring(0, Math.min(30, token.length())) + "...");
                requestOneClickLogin(token);
                return kotlin.Unit.INSTANCE;
            },
            (code, msg) -> {
                // 获取Token失败
                android.util.Log.e("PhoneLoginActivity", "一键登录Token获取失败: code=" + code + ", msg=" + msg);
                runOnUiThread(() -> {
                    isOneClickLoginInProgress = false;
                    tvOneClickLogin.setEnabled(true);
                    tvOneClickLogin.setText("本机号码一键登录");

                    if ("USER_CANCEL".equals(code)) {
                        // 用户取消，不显示错误提示
                    } else {
                        Toast.makeText(this, "一键登录失败：" + msg, Toast.LENGTH_SHORT).show();
                    }
                });
                return kotlin.Unit.INSTANCE;
            }
        );
    }

    /**
     * 请求后端一键登录接口
     */
    private void requestOneClickLogin(String accessToken) {
        // 获取设备信息
        String uuid = DeviceInfoUtil.INSTANCE.getDeviceId(this);
        String appVersion = getAppVersion();
        DeviceInfoUtil.DeviceInfo deviceSummary = DeviceInfoUtil.INSTANCE.getDeviceSummary(this);

        AuthDto.OneClickDeviceInfo deviceInfo = new AuthDto.OneClickDeviceInfo(
            deviceSummary.getDeviceModel(),
            deviceSummary.getDeviceName(),
            deviceSummary.getOsVersion(),
            appVersion,
            deviceSummary.getDeviceId()
        );
        deviceInfo.setPlatform("android");

        AuthDto.OneClickLoginRequest request = new AuthDto.OneClickLoginRequest(
            accessToken,
            uuid,
            deviceInfo
        );

        RetrofitClient.getInstance().getAuthApi().loginWithOneClick(request).enqueue(new Callback<ApiResponse<AuthDto.LoginResponse>>() {
            @Override
            public void onResponse(Call<ApiResponse<AuthDto.LoginResponse>> call, Response<ApiResponse<AuthDto.LoginResponse>> response) {
                isOneClickLoginInProgress = false;
                tvOneClickLogin.setEnabled(true);
                tvOneClickLogin.setText("本机号码一键登录");

                android.util.Log.d("PhoneLoginActivity", "========== OneClick Login Response ==========");
                android.util.Log.d("PhoneLoginActivity", "Response code: " + response.code());

                if (response.isSuccessful() && response.body() != null && response.body().getCode() == 0) {
                    AuthDto.LoginResponse loginData = response.body().getData();
                    if (loginData != null) {
                        android.util.Log.d("PhoneLoginActivity", "一键登录成功");

                        // 获取用户信息
                        AuthDto.UserInfo userInfo = loginData.getUser();

                        // 保存登录信息
                        SessionManager.INSTANCE.saveToken(PhoneLoginActivity.this, loginData.getToken());
                        SessionManager.INSTANCE.saveRefreshToken(PhoneLoginActivity.this, loginData.getRefreshToken());
                        SessionManager.INSTANCE.saveUserInfo(PhoneLoginActivity.this, userInfo);
                        SessionManager.INSTANCE.setLoggedIn(PhoneLoginActivity.this, true);
                        refreshUserDetail(loginData.getToken());

                        Toast.makeText(PhoneLoginActivity.this, "登录成功", Toast.LENGTH_SHORT).show();
                        goMain();
                    } else {
                        android.util.Log.e("PhoneLoginActivity", "一键登录数据为空");
                        Toast.makeText(PhoneLoginActivity.this, "登录失败，数据异常", Toast.LENGTH_SHORT).show();
                    }
                } else {
                    String message = response.body() != null ? response.body().getMessage() : "登录失败，请重试";
                    android.util.Log.e("PhoneLoginActivity", "一键登录失败: " + message);
                    Toast.makeText(PhoneLoginActivity.this, message, Toast.LENGTH_SHORT).show();
                }
            }

            @Override
            public void onFailure(Call<ApiResponse<AuthDto.LoginResponse>> call, Throwable t) {
                isOneClickLoginInProgress = false;
                tvOneClickLogin.setEnabled(true);
                tvOneClickLogin.setText("本机号码一键登录");

                t.printStackTrace();
                Toast.makeText(PhoneLoginActivity.this, "网络请求失败: " + t.getMessage(), Toast.LENGTH_SHORT).show();
            }
        });
    }

    private String getAppVersion() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return BuildConfig.VERSION_NAME;
        }
    }

    private void refreshUserDetail(String token) {
        if (token == null || token.isEmpty()) {
            return;
        }
        String authHeader = "Bearer " + token;
        RetrofitClient.getInstance().getUserApi().getUserDetail(authHeader)
                .enqueue(new Callback<ApiResponse<UserDto.UserDetailResponse>>() {
                    @Override
                    public void onResponse(
                            Call<ApiResponse<UserDto.UserDetailResponse>> call,
                            Response<ApiResponse<UserDto.UserDetailResponse>> response
                    ) {
                        if (response.isSuccessful()
                                && response.body() != null
                                && response.body().getCode() == 0
                                && response.body().getData() != null) {
                            SessionManager.INSTANCE.saveUserDetailToDbAsync(
                                    PhoneLoginActivity.this,
                                    response.body().getData()
                            );
                        }
                    }

                    @Override
                    public void onFailure(
                            Call<ApiResponse<UserDto.UserDetailResponse>> call,
                            Throwable t
                    ) {
                        // No-op.
                    }
                });
    }

    private void goMain() {
        // 启动MainActivity并显示首页，清除任务栈
        MainActivity.start(this, MainActivity.TAB_HOME, true);
        finish();
    }

    @Override
    public void onBackPressed() {
        // 直接返回上一页（主页），不再返回一键登录页
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (countDownTimer != null) {
            countDownTimer.cancel();
        }
    }

    /**
     * 判断是否应该重定向到一键登录页面
     * 条件：SDK已初始化且环境支持一键登录，且用户未拒绝过权限
     */
    private boolean shouldRedirectToOneClickLogin() {
        // 检查是否从一键登录页面切换过来的（避免循环跳转）
        if (getIntent().getBooleanExtra("from_one_click_login", false)) {
            return false;
        }
        // 检查用户是否之前拒绝了一键登录权限（直接使用普通登录）
        if (SessionManager.INSTANCE.isOneClickPermissionDenied(this)) {
            return false;
        }
        // 检查设备是否支持一键登录（有SIM卡）
        if (!PhoneAuthManager.INSTANCE.isOneClickLoginSupported(this)) {
            return false;
        }
        // SDK已初始化则跳转到一键登录页
        return PhoneAuthManager.INSTANCE.isInitialized();
    }
}
