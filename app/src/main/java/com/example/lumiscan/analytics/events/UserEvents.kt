package com.example.lumiscan.analytics.events

import android.content.Context
import com.example.lumiscan.analytics.AnalyticsService
import com.example.lumiscan.analytics.EventIds
import com.example.lumiscan.analytics.ParamKeys
import com.example.lumiscan.analytics.enums.LoginMethod
import com.example.lumiscan.analytics.enums.PermissionType

/**
 * 用户模块埋点 (精简版 - 6个事件)
 */
object UserEvents {

    /** 用户注册 */
    fun trackRegister(context: Context, method: LoginMethod) {
        AnalyticsService.track(context, EventIds.USER_REGISTER, mapOf(
            ParamKeys.REGISTER_METHOD to method.value
        ))
    }

    /** 用户登录 */
    fun trackLogin(context: Context, method: LoginMethod) {
        AnalyticsService.track(context, EventIds.USER_LOGIN, mapOf(
            ParamKeys.LOGIN_METHOD to method.value
        ))
    }

    /** 登录成功 */
    fun trackLoginSuccess(context: Context, method: LoginMethod, userId: String? = null) {
        val params = mutableMapOf<String, Any>(
            ParamKeys.LOGIN_METHOD to method.value,
            "success" to true
        )
        userId?.let { params["user_id"] = it }
        AnalyticsService.track(context, EventIds.USER_LOGIN, params)
    }

    /** 登录失败 */
    fun trackLoginFail(context: Context, method: LoginMethod, reason: String? = null) {
        val params = mutableMapOf<String, Any>(
            ParamKeys.LOGIN_METHOD to method.value,
            "success" to false
        )
        reason?.let { params[ParamKeys.ERROR_MSG] = it }
        AnalyticsService.track(context, EventIds.USER_LOGIN, params)
    }

    /** 用户登出 */
    fun trackLogout(context: Context) {
        AnalyticsService.trackCount(context, EventIds.USER_LOGOUT)
    }

    /** 更新资料 */
    fun trackProfileUpdate(context: Context) {
        AnalyticsService.trackCount(context, EventIds.USER_PROFILE_UPDATE)
    }

    /** 提交反馈 */
    fun trackFeedbackSubmit(context: Context, feedbackType: String) {
        AnalyticsService.track(context, EventIds.USER_FEEDBACK_SUBMIT, mapOf(
            ParamKeys.FEEDBACK_TYPE to feedbackType
        ))
    }

    /** 授权权限 */
    fun trackPermissionGrant(context: Context, permissionType: PermissionType) {
        AnalyticsService.track(context, EventIds.USER_PERMISSION_GRANT, mapOf(
            ParamKeys.PERMISSION_TYPE to permissionType.value
        ))
    }

    /** 授权权限（字符串参数） */
    fun trackPermissionGrant(context: Context, permissionType: String) {
        AnalyticsService.track(context, EventIds.USER_PERMISSION_GRANT, mapOf(
            ParamKeys.PERMISSION_TYPE to permissionType
        ))
    }
}
