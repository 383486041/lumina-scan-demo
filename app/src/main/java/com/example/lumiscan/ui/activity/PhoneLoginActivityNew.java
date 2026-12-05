package com.example.lumiscan.ui.activity;

import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.example.lumiscan.BuildConfig;
import com.example.lumiscan.R;
import com.example.lumiscan.core.auth.PhoneAuthManager;
import com.example.lumiscan.data.local.SessionManager;
import com.example.lumiscan.data.remote.RetrofitClient;
import com.example.lumiscan.data.remote.dto.ApiResponse;
import com.example.lumiscan.data.remote.dto.AuthDto;
import com.example.lumiscan.data.remote.dto.UserDto;
import com.example.lumiscan.util.DeviceInfoUtil;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * 一键登录页面
 * 使用阿里云SDK自带的授权页
 *
 * 注意：阿里云号码认证SDK不需要READ_PHONE_STATE权限
 * 一键登录是通过运营商蜂窝数据网关获取手机号，而非读取设备电话状态
 */
public class PhoneLoginActivityNew extends AppCompatActivity {

    private boolean isLoginInProgress = false;
    private boolean isSwitchingToSmsLogin = false;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // SDK已在Application中初始化，这里做兜底检查
        if (!PhoneAuthManager.INSTANCE.isInitialized()) {
            PhoneAuthManager.INSTANCE.init(getApplicationContext());
        }

        // 检测是否支持一键登录（无SIM卡则不支持）
        if (!PhoneAuthManager.INSTANCE.isOneClickLoginSupported(this)) {
            goToSmsLogin();
            return;
        }

        // 如果之前一键登录失败过，直接跳转到普通登录页
        if (SessionManager.INSTANCE.isOneClickPermissionDenied(this)) {
            goToSmsLogin();
            return;
        }

        // 设置一个空白/透明背景，SDK授权页会覆盖在上面
        setContentView(R.layout.activity_one_click_login_empty);

        // 直接初始化授权页（SDK已预热，可以快速显示）
        initAuthPage();
    }

    /**
     * 初始化并启动授权页
     */
    private void initAuthPage() {
        // 设置切换账号回调
        PhoneAuthManager.INSTANCE.setOnSwitchAccountListener(() -> {
            isSwitchingToSmsLogin = true;
            runOnUiThread(() -> goToSmsLogin());
            return kotlin.Unit.INSTANCE;
        });

        // 配置SDK授权页UI样式
        PhoneAuthManager.INSTANCE.configAuthUI(this);

        // 启动SDK授权页
        launchAuthPage();
    }

    /**
     * 启动SDK授权页获取登录Token
     */
    private void launchAuthPage() {
        if (isLoginInProgress) {
            return;
        }
        isLoginInProgress = true;

        PhoneAuthManager.INSTANCE.getLoginToken(this, 5000,
                token -> {
                    // 获取Token成功，调用后端API
                    android.util.Log.d("PhoneLoginActivityNew", "一键登录Token获取成功");
                    requestOneClickLogin(token);
                    return kotlin.Unit.INSTANCE;
                },
                (code, msg) -> {
                    // 获取Token失败
                    android.util.Log.e("PhoneLoginActivityNew", "一键登录失败: code=" + code + ", msg=" + msg);
                    runOnUiThread(() -> {
                        isLoginInProgress = false;

                        // 如果是切换到验证码登录，不显示失败提示
                        if (isSwitchingToSmsLogin) {
                            return;
                        }

                        if ("USER_CANCEL".equals(code)) {
                            // 用户取消，关闭页面
                            finish();
                        } else {
                            // 所有其他失败情况（权限被拒、无法打开授权页、网络错误等）都降级到普通登录页
                            // 标记一键登录不可用，后续直接使用普通登录
                            SessionManager.INSTANCE.setOneClickPermissionDenied(PhoneLoginActivityNew.this, true);
                            goToSmsLogin();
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
                isLoginInProgress = false;

                if (response.isSuccessful() && response.body() != null && response.body().getCode() == 0) {
                    AuthDto.LoginResponse loginData = response.body().getData();
                    if (loginData != null) {
                        android.util.Log.d("PhoneLoginActivityNew", "一键登录成功");

                        // 获取用户信息
                        AuthDto.UserInfo userInfo = loginData.getUser();

                        // 保存登录信息
                        SessionManager.INSTANCE.saveToken(PhoneLoginActivityNew.this, loginData.getToken());
                        SessionManager.INSTANCE.saveRefreshToken(PhoneLoginActivityNew.this, loginData.getRefreshToken());
                        SessionManager.INSTANCE.saveUserInfo(PhoneLoginActivityNew.this, userInfo);
                        SessionManager.INSTANCE.setLoggedIn(PhoneLoginActivityNew.this, true);
                        refreshUserDetail(loginData.getToken());
                        SessionManager.INSTANCE.acceptPrivacy(PhoneLoginActivityNew.this);

                        Toast.makeText(PhoneLoginActivityNew.this, "登录成功", Toast.LENGTH_SHORT).show();
                        goMain();
                    } else {
                        Toast.makeText(PhoneLoginActivityNew.this, "登录失败，数据异常", Toast.LENGTH_SHORT).show();
                        finish();
                    }
                } else {
                    String message = response.body() != null ? response.body().getMessage() : "登录失败，请重试";
                    Toast.makeText(PhoneLoginActivityNew.this, message, Toast.LENGTH_SHORT).show();
                    finish();
                }
            }

            @Override
            public void onFailure(Call<ApiResponse<AuthDto.LoginResponse>> call, Throwable t) {
                isLoginInProgress = false;
                t.printStackTrace();
                Toast.makeText(PhoneLoginActivityNew.this, "网络请求失败: " + t.getMessage(), Toast.LENGTH_SHORT).show();
                finish();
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
                                    PhoneLoginActivityNew.this,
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

    /**
     * 跳转到验证码登录页
     */
    private void goToSmsLogin() {
        Intent intent = new Intent(this, PhoneLoginActivity.class);
        intent.putExtra("from_one_click_login", true);
        startActivity(intent);
        finish();
    }

    /**
     * 跳转到主页
     */
    private void goMain() {
        MainActivity.start(this, MainActivity.TAB_HOME, true);
        finish();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        // 确保关闭SDK授权页
        PhoneAuthManager.INSTANCE.quitLoginPage();
    }
}
