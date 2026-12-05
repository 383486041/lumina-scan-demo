package com.example.lumiscan.data.remote.api;

import com.example.lumiscan.data.remote.dto.ApiResponse;
import com.example.lumiscan.data.remote.dto.AuthDto;

import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.Header;
import retrofit2.http.POST;

/**
 * 认证相关API接口
 */
public interface AuthApi {

    /**
     * 发送短信验证码
     */
    @POST("auth/sms/send")
    Call<ApiResponse<Object>> sendSmsCode(@Body AuthDto.SendSmsRequest request);

    /**
     * 手机号登录（验证码）
     */
    @POST("auth/login/sms")
    Call<ApiResponse<AuthDto.LoginResponse>> loginWithSms(@Body AuthDto.LoginRequest request);

    /**
     * 刷新Token
     */
    @POST("auth/refresh")
    Call<ApiResponse<AuthDto.RefreshTokenResponse>> refreshToken(@Body AuthDto.RefreshTokenRequest request);

    /**
     * 退出登录
     */
    @POST("auth/logout")
    Call<ApiResponse<Object>> logout(@Header("Authorization") String authorization);

    /**
     * 手机号一键登录
     */
    @POST("auth/login/oneclick")
    Call<ApiResponse<AuthDto.LoginResponse>> loginWithOneClick(@Body AuthDto.OneClickLoginRequest request);

    /**
     * 统一登录接口（支持短信/密码/UUID三种方式）
     * 推荐使用此接口替代 loginWithSms
     */
    @POST("auth/login")
    Call<ApiResponse<AuthDto.LoginResponse>> login(@Body AuthDto.UnifiedLoginRequest request);

    /**
     * 用户注册
     */
    @POST("auth/register")
    Call<ApiResponse<AuthDto.LoginResponse>> register(@Body AuthDto.RegisterRequest request);

    /**
     * 删除账号（软删除）
     */
    @POST("auth/delete")
    Call<ApiResponse<AuthDto.DeleteAccountResponse>> deleteAccount(@Header("Authorization") String authorization);
}

