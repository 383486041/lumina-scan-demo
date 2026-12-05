package com.example.lumiscan.data.remote.dto;

import android.os.Build;

import com.example.lumiscan.BuildConfig;
import com.google.gson.annotations.SerializedName;

/**
 * 认证相关DTO
 */
public class AuthDto {

    /**
     * 发送验证码请求
     */
    public static class SendSmsRequest {
        @SerializedName("phone")
        private String phone;

        @SerializedName("type")
        private String type; // login/register/reset/bind

        public SendSmsRequest(String phone, String type) {
            this.phone = phone;
            this.type = type;
        }

        public String getPhone() {
            return phone;
        }

        public void setPhone(String phone) {
            this.phone = phone;
        }

        public String getType() {
            return type;
        }

        public void setType(String type) {
            this.type = type;
        }
    }

    /**
     * 登录请求
     */
    public static class LoginRequest {
        @SerializedName("phone")
        private String phone;

        @SerializedName("code")
        private String code;

        // 设备信息字段
        @SerializedName("deviceId")
        private String deviceId;

        @SerializedName("deviceName")
        private String deviceName;

        @SerializedName("deviceType")
        private String deviceType;

        @SerializedName("deviceModel")
        private String deviceModel;

        @SerializedName("platform")
        private String platform;

        // 兼容新接口结构：设备信息对象
        @SerializedName("deviceInfo")
        private DeviceInfo deviceInfo;

        public LoginRequest(String phone, String code) {
            this.phone = phone;
            this.code = code;
        }

        /**
         * 带设备信息的构造函数
         */
        public LoginRequest(String phone, String code, String deviceId, String deviceName,
                           String deviceType, String deviceModel, String platform) {
            this.phone = phone;
            this.code = code;
            this.deviceId = deviceId;
            this.deviceName = deviceName;
            this.deviceType = deviceType;
            this.deviceModel = deviceModel;
            this.platform = platform;
        }

        /**
         * 带双格式设备信息的构造函数（旧字段 + deviceInfo）
         */
        public LoginRequest(String phone, String code, String deviceId, String deviceName,
                           String deviceType, String deviceModel, String platform, DeviceInfo deviceInfo) {
            this.phone = phone;
            this.code = code;
            this.deviceId = deviceId;
            this.deviceName = deviceName;
            this.deviceType = deviceType;
            this.deviceModel = deviceModel;
            this.platform = platform;
            this.deviceInfo = deviceInfo;
        }

        public String getPhone() {
            return phone;
        }

        public void setPhone(String phone) {
            this.phone = phone;
        }

        public String getCode() {
            return code;
        }

        public void setCode(String code) {
            this.code = code;
        }

        public String getDeviceId() {
            return deviceId;
        }

        public void setDeviceId(String deviceId) {
            this.deviceId = deviceId;
        }

        public String getDeviceName() {
            return deviceName;
        }

        public void setDeviceName(String deviceName) {
            this.deviceName = deviceName;
        }

        public String getDeviceType() {
            return deviceType;
        }

        public void setDeviceType(String deviceType) {
            this.deviceType = deviceType;
        }

        public String getDeviceModel() {
            return deviceModel;
        }

        public void setDeviceModel(String deviceModel) {
            this.deviceModel = deviceModel;
        }

        public String getPlatform() {
            return platform;
        }

        public void setPlatform(String platform) {
            this.platform = platform;
        }

        public DeviceInfo getDeviceInfo() {
            return deviceInfo;
        }

        public void setDeviceInfo(DeviceInfo deviceInfo) {
            this.deviceInfo = deviceInfo;
        }
    }

    /**
     * 登录响应
     * 兼容后端返回 token 或 jwtToken 两种字段名
     */
    public static class LoginResponse {
        @SerializedName("token")
        private String token;

        // 备用字段，兼容后端可能返回 jwtToken 的情况
        @SerializedName("jwtToken")
        private String jwtToken;

        @SerializedName("refreshToken")
        private String refreshToken;

        @SerializedName("expiresIn")
        private Long expiresIn;

        @SerializedName("userId")
        private Long userId;

        @SerializedName("uploadKey")
        private String uploadKey;

        @SerializedName("uploadKeyExpires")
        private Long uploadKeyExpires;

        /**
         * 获取 token，优先返回 jwtToken 字段，如果为空则返回 token 字段
         */
        public String getToken() {
            if (jwtToken != null && !jwtToken.isEmpty()) {
                return jwtToken;
            }
            return token;
        }

        public void setToken(String token) {
            this.token = token;
        }

        public String getRefreshToken() {
            return refreshToken;
        }

        public void setRefreshToken(String refreshToken) {
            this.refreshToken = refreshToken;
        }

        public Long getExpiresIn() {
            return expiresIn;
        }

        public void setExpiresIn(Long expiresIn) {
            this.expiresIn = expiresIn;
        }
        
        public Long getUserId() {
            return userId;
        }
        
        public void setUserId(Long userId) {
            this.userId = userId;
        }

        /**
         * 兼容旧代码：构造一个简单的UserInfo对象
         * 只包含userId，其他信息需要通过 /user/detail 接口获取
         */
        public UserInfo getUser() {
            if (userId != null) {
                UserInfo user = new UserInfo();
                user.setId(userId);
                // 其他字段暂时为空，需要调用 /user/detail 获取完整信息
                return user;
            }
            return null;
        }

        public void setUser(UserInfo user) {
            // 为了兼容性保留，但实际不使用
        }
        
        public String getUploadKey() {
            return uploadKey;
        }
        
        public void setUploadKey(String uploadKey) {
            this.uploadKey = uploadKey;
        }
        
        public Long getUploadKeyExpires() {
            return uploadKeyExpires;
        }
        
        public void setUploadKeyExpires(Long uploadKeyExpires) {
            this.uploadKeyExpires = uploadKeyExpires;
        }
    }

    /**
     * 用户信息
     */
    public static class UserInfo {
        @SerializedName("id")
        private long id;

        @SerializedName("phone")
        private String phone;

        @SerializedName("nickname")
        private String nickname;

        @SerializedName("vipLevel")
        private Integer vipLevel;

        @SerializedName("vipExpireTime")
        private String vipExpireAt;

        public long getId() {
            return id;
        }

        public void setId(long id) {
            this.id = id;
        }

        public String getPhone() {
            return phone;
        }

        public void setPhone(String phone) {
            this.phone = phone;
        }

        public String getNickname() {
            return nickname;
        }

        public void setNickname(String nickname) {
            this.nickname = nickname;
        }

        public Integer getVipLevel() {
            return vipLevel;
        }

        public void setVipLevel(Integer vipLevel) {
            this.vipLevel = vipLevel;
        }

        public String getVipExpireAt() {
            return vipExpireAt;
        }

        public void setVipExpireAt(String vipExpireAt) {
            this.vipExpireAt = vipExpireAt;
        }
    }

    /**
     * 刷新Token请求
     */
    public static class RefreshTokenRequest {
        @SerializedName("refreshToken")
        private String refreshToken;

        public RefreshTokenRequest(String refreshToken) {
            this.refreshToken = refreshToken;
        }

        public String getRefreshToken() {
            return refreshToken;
        }

        public void setRefreshToken(String refreshToken) {
            this.refreshToken = refreshToken;
        }
    }

    /**
     * 一键登录请求
     */
    public static class OneClickLoginRequest {
        @SerializedName("accessToken")
        private String accessToken;

        @SerializedName("uuid")
        private String uuid;

        @SerializedName("deviceInfo")
        private OneClickDeviceInfo deviceInfo;

        public OneClickLoginRequest(String accessToken, String uuid, OneClickDeviceInfo deviceInfo) {
            this.accessToken = accessToken;
            this.uuid = uuid;
            this.deviceInfo = deviceInfo;
        }

        public String getAccessToken() {
            return accessToken;
        }

        public void setAccessToken(String accessToken) {
            this.accessToken = accessToken;
        }

        public String getUuid() {
            return uuid;
        }

        public void setUuid(String uuid) {
            this.uuid = uuid;
        }

        public OneClickDeviceInfo getDeviceInfo() {
            return deviceInfo;
        }

        public void setDeviceInfo(OneClickDeviceInfo deviceInfo) {
            this.deviceInfo = deviceInfo;
        }
    }

    /**
     * 一键登录设备信息
     */
    public static class OneClickDeviceInfo {
        @SerializedName("platform")
        private String platform = "android";

        @SerializedName("deviceManufacturer")
        private String deviceManufacturer;

        @SerializedName("deviceModel")
        private String deviceModel;

        @SerializedName("deviceModelRaw")
        private String deviceModelRaw;

        @SerializedName("deviceName")
        private String deviceName;

        @SerializedName("osVersion")
        private String osVersion;

        @SerializedName("appVersion")
        private String appVersion;

        @SerializedName("appBuild")
        private String appBuild;

        @SerializedName("deviceId")
        private String deviceId;

        public OneClickDeviceInfo(String deviceModel, String deviceName, String osVersion, String appVersion) {
            this(deviceModel, deviceName, osVersion, appVersion, null);
        }

        public OneClickDeviceInfo(String deviceModel, String deviceName, String osVersion, String appVersion, String deviceId) {
            this.deviceModel = deviceModel;
            this.deviceName = deviceName;
            this.osVersion = osVersion;
            this.appVersion = appVersion;
            this.deviceId = deviceId;
            fillDeviceDefaults();
        }

        private void fillDeviceDefaults() {
            this.deviceManufacturer = Build.MANUFACTURER;
            this.deviceModelRaw = Build.MODEL;
            this.appBuild = String.valueOf(BuildConfig.VERSION_CODE);
        }

        public String getPlatform() {
            return platform;
        }

        public void setPlatform(String platform) {
            this.platform = platform;
        }

        public String getDeviceManufacturer() {
            return deviceManufacturer;
        }

        public void setDeviceManufacturer(String deviceManufacturer) {
            this.deviceManufacturer = deviceManufacturer;
        }

        public String getDeviceModel() {
            return deviceModel;
        }

        public void setDeviceModel(String deviceModel) {
            this.deviceModel = deviceModel;
        }

        public String getDeviceModelRaw() {
            return deviceModelRaw;
        }

        public void setDeviceModelRaw(String deviceModelRaw) {
            this.deviceModelRaw = deviceModelRaw;
        }

        public String getDeviceName() {
            return deviceName;
        }

        public void setDeviceName(String deviceName) {
            this.deviceName = deviceName;
        }

        public String getOsVersion() {
            return osVersion;
        }

        public void setOsVersion(String osVersion) {
            this.osVersion = osVersion;
        }

        public String getAppVersion() {
            return appVersion;
        }

        public void setAppVersion(String appVersion) {
            this.appVersion = appVersion;
        }

        public String getAppBuild() {
            return appBuild;
        }

        public void setAppBuild(String appBuild) {
            this.appBuild = appBuild;
        }

        public String getDeviceId() {
            return deviceId;
        }

        public void setDeviceId(String deviceId) {
            this.deviceId = deviceId;
        }
    }

    /**
     * 刷新Token响应
     * 注意：如果后端返回 jwtToken，需要将下面的 "token" 改为 "jwtToken"
     */
    public static class RefreshTokenResponse {
        @SerializedName("token")
        private String token;

        // 备用字段，兼容后端可能返回 jwtToken 的情况
        @SerializedName("jwtToken")
        private String jwtToken;

        @SerializedName("expiresIn")
        private long expiresIn;

        /**
         * 获取 token，优先返回 token 字段，如果为空则返回 jwtToken 字段
         */
        public String getToken() {
            if (token != null && !token.isEmpty()) {
                return token;
            }
            return jwtToken;
        }

        public void setToken(String token) {
            this.token = token;
        }

        public long getExpiresIn() {
            return expiresIn;
        }

        public void setExpiresIn(long expiresIn) {
            this.expiresIn = expiresIn;
        }
    }

    /**
     * 统一登录请求（支持短信/密码/UUID三种方式）
     * API v1.2 推荐使用此接口
     */
    public static class UnifiedLoginRequest {
        // 短信验证码登录字段
        @SerializedName("phone")
        private String phone;

        @SerializedName("code")
        private String code;

        // 密码登录字段
        @SerializedName("password")
        private String password;

        // UUID游客登录字段
        @SerializedName("uuid")
        private String uuid;

        // 设备信息（三种方式都可以携带）
        @SerializedName("deviceInfo")
        private DeviceInfo deviceInfo;

        /**
         * 短信验证码登录构造函数
         */
        public UnifiedLoginRequest(String phone, String code, DeviceInfo deviceInfo) {
            this.phone = phone;
            this.code = code;
            this.deviceInfo = deviceInfo;
        }

        /**
         * 密码登录构造函数
         */
        public static UnifiedLoginRequest createPasswordLogin(String phone, String password, DeviceInfo deviceInfo) {
            UnifiedLoginRequest request = new UnifiedLoginRequest();
            request.phone = phone;
            request.password = password;
            request.deviceInfo = deviceInfo;
            return request;
        }

        /**
         * UUID游客登录构造函数
         */
        public static UnifiedLoginRequest createUuidLogin(String uuid, DeviceInfo deviceInfo) {
            UnifiedLoginRequest request = new UnifiedLoginRequest();
            request.uuid = uuid;
            request.deviceInfo = deviceInfo;
            return request;
        }

        /**
         * 私有构造函数，用于静态工厂方法
         */
        private UnifiedLoginRequest() {
        }

        public String getPhone() {
            return phone;
        }

        public void setPhone(String phone) {
            this.phone = phone;
        }

        public String getCode() {
            return code;
        }

        public void setCode(String code) {
            this.code = code;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }

        public String getUuid() {
            return uuid;
        }

        public void setUuid(String uuid) {
            this.uuid = uuid;
        }

        public DeviceInfo getDeviceInfo() {
            return deviceInfo;
        }

        public void setDeviceInfo(DeviceInfo deviceInfo) {
            this.deviceInfo = deviceInfo;
        }
    }

    /**
     * 设备信息（统一定义）
     */
    public static class DeviceInfo {
        @SerializedName("platform")
        private String platform = "android";

        @SerializedName("deviceManufacturer")
        private String deviceManufacturer;

        @SerializedName("deviceName")
        private String deviceName;

        @SerializedName("deviceModel")
        private String deviceModel;

        @SerializedName("deviceModelRaw")
        private String deviceModelRaw;

        @SerializedName("osVersion")
        private String osVersion;

        @SerializedName("appVersion")
        private String appVersion;

        @SerializedName("appBuild")
        private String appBuild;

        @SerializedName("deviceId")
        private String deviceId;

        public DeviceInfo(String deviceName, String deviceModel, String osVersion, String appVersion) {
            this(deviceName, deviceModel, osVersion, appVersion, null);
        }

        public DeviceInfo(String deviceName, String deviceModel, String osVersion, String appVersion, String deviceId) {
            this.deviceName = deviceName;
            this.deviceModel = deviceModel;
            this.osVersion = osVersion;
            this.appVersion = appVersion;
            this.deviceId = deviceId;
            fillDeviceDefaults();
        }

        private void fillDeviceDefaults() {
            this.deviceManufacturer = Build.MANUFACTURER;
            this.deviceModelRaw = Build.MODEL;
            this.appBuild = String.valueOf(BuildConfig.VERSION_CODE);
        }

        public String getPlatform() {
            return platform;
        }

        public void setPlatform(String platform) {
            this.platform = platform;
        }

        public String getDeviceManufacturer() {
            return deviceManufacturer;
        }

        public void setDeviceManufacturer(String deviceManufacturer) {
            this.deviceManufacturer = deviceManufacturer;
        }

        public String getDeviceName() {
            return deviceName;
        }

        public void setDeviceName(String deviceName) {
            this.deviceName = deviceName;
        }

        public String getDeviceModel() {
            return deviceModel;
        }

        public void setDeviceModel(String deviceModel) {
            this.deviceModel = deviceModel;
        }

        public String getDeviceModelRaw() {
            return deviceModelRaw;
        }

        public void setDeviceModelRaw(String deviceModelRaw) {
            this.deviceModelRaw = deviceModelRaw;
        }

        public String getOsVersion() {
            return osVersion;
        }

        public void setOsVersion(String osVersion) {
            this.osVersion = osVersion;
        }

        public String getAppVersion() {
            return appVersion;
        }

        public void setAppVersion(String appVersion) {
            this.appVersion = appVersion;
        }

        public String getAppBuild() {
            return appBuild;
        }

        public void setAppBuild(String appBuild) {
            this.appBuild = appBuild;
        }

        public String getDeviceId() {
            return deviceId;
        }

        public void setDeviceId(String deviceId) {
            this.deviceId = deviceId;
        }
    }

    /**
     * 用户注册请求
     */
    public static class RegisterRequest {
        @SerializedName("phone")
        private String phone;

        @SerializedName("password")
        private String password;

        @SerializedName("code")
        private String code;

        public RegisterRequest(String phone, String password, String code) {
            this.phone = phone;
            this.password = password;
            this.code = code;
        }

        public String getPhone() {
            return phone;
        }

        public void setPhone(String phone) {
            this.phone = phone;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }

        public String getCode() {
            return code;
        }

        public void setCode(String code) {
            this.code = code;
        }
    }

    /**
     * 删除账号响应
     */
    public static class DeleteAccountResponse {
        @SerializedName("success")
        private boolean success;

        @SerializedName("message")
        private String message;

        @SerializedName("data")
        private DeleteAccountData data;

        public boolean isSuccess() {
            return success;
        }

        public void setSuccess(boolean success) {
            this.success = success;
        }

        public String getMessage() {
            return message;
        }

        public void setMessage(String message) {
            this.message = message;
        }

        public DeleteAccountData getData() {
            return data;
        }

        public void setData(DeleteAccountData data) {
            this.data = data;
        }

        /**
         * 删除账号数据
         */
        public static class DeleteAccountData {
            @SerializedName("originalId")
            private Long originalId;

            @SerializedName("deletedAt")
            private String deletedAt;

            public Long getOriginalId() {
                return originalId;
            }

            public void setOriginalId(Long originalId) {
                this.originalId = originalId;
            }

            public String getDeletedAt() {
                return deletedAt;
            }

            public void setDeletedAt(String deletedAt) {
                this.deletedAt = deletedAt;
            }
        }
    }
}
