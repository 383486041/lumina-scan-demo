package com.example.lumiscan.analytics.events

import android.content.Context
import com.example.lumiscan.analytics.AnalyticsService
import com.example.lumiscan.analytics.EventIds
import com.example.lumiscan.analytics.ParamKeys
import com.example.lumiscan.analytics.enums.PaymentMethod
import com.example.lumiscan.analytics.enums.PlanType
import com.example.lumiscan.analytics.enums.TriggerReason

/**
 * 支付模块埋点 (精简版 - 12个事件) ⭐核心转化漏斗
 */
object PayEvents {

    /** 查看订阅页/付费墙 */
    fun trackPaywallView(context: Context, source: String, reason: TriggerReason = TriggerReason.MANUAL_CLICK) {
        AnalyticsService.track(context, EventIds.PAY_PAYWALL_VIEW, mapOf(
            ParamKeys.ENTRY_SOURCE to source,
            ParamKeys.TRIGGER_REASON to reason.value
        ))
    }

    /** 选择套餐 */
    fun trackPlanSelect(context: Context, productId: String, planType: PlanType, priceCents: Int) {
        AnalyticsService.track(context, EventIds.PAY_PLAN_SELECT, mapOf(
            ParamKeys.PRODUCT_ID to productId,
            ParamKeys.PLAN_TYPE to planType.value,
            ParamKeys.PRICE to priceCents
        ))
    }

    /** 选择套餐（字符串参数） */
    fun trackPlanSelect(context: Context, productId: String, planType: String, priceCents: Int) {
        AnalyticsService.track(context, EventIds.PAY_PLAN_SELECT, mapOf(
            ParamKeys.PRODUCT_ID to productId,
            ParamKeys.PLAN_TYPE to planType,
            ParamKeys.PRICE to priceCents
        ))
    }

    /** 点击支付按钮 */
    fun trackPurchaseClick(context: Context, productId: String, method: PaymentMethod) {
        AnalyticsService.track(context, EventIds.PAY_PURCHASE_CLICK, mapOf(
            ParamKeys.PRODUCT_ID to productId,
            ParamKeys.PAYMENT_METHOD to method.value
        ))
    }

    /** 点击支付按钮（字符串参数） */
    fun trackPurchaseClick(context: Context, productId: String, method: String) {
        AnalyticsService.track(context, EventIds.PAY_PURCHASE_CLICK, mapOf(
            ParamKeys.PRODUCT_ID to productId,
            ParamKeys.PAYMENT_METHOD to method
        ))
    }

    /** 开始支付（调用SDK） */
    fun trackPurchaseStart(context: Context, productId: String, method: PaymentMethod) {
        AnalyticsService.track(context, EventIds.PAY_PURCHASE_START, mapOf(
            ParamKeys.PRODUCT_ID to productId,
            ParamKeys.PAYMENT_METHOD to method.value
        ))
    }

    /** 支付成功 */
    fun trackPurchaseSuccess(context: Context, productId: String, transactionId: String, priceCents: Int, method: PaymentMethod) {
        AnalyticsService.track(context, EventIds.PAY_PURCHASE_SUCCESS, mapOf(
            ParamKeys.PRODUCT_ID to productId,
            ParamKeys.TRANSACTION_ID to transactionId,
            ParamKeys.PRICE to priceCents,
            ParamKeys.PAYMENT_METHOD to method.value
        ))
    }

    /** 支付失败 */
    fun trackPurchaseFail(context: Context, productId: String, errorCode: String?, errorMsg: String?, method: PaymentMethod) {
        AnalyticsService.track(context, EventIds.PAY_PURCHASE_FAIL, mapOf(
            ParamKeys.PRODUCT_ID to productId,
            ParamKeys.ERROR_CODE to (errorCode ?: ""),
            ParamKeys.ERROR_MSG to (errorMsg ?: ""),
            ParamKeys.PAYMENT_METHOD to method.value
        ))
    }

    /** 取消支付 */
    fun trackPurchaseCancel(context: Context, productId: String, method: PaymentMethod) {
        AnalyticsService.track(context, EventIds.PAY_PURCHASE_CANCEL, mapOf(
            ParamKeys.PRODUCT_ID to productId,
            ParamKeys.PAYMENT_METHOD to method.value
        ))
    }

    /** 开始验证收据 */
    fun trackReceiptVerifyStart(context: Context, orderId: Long) {
        AnalyticsService.track(context, EventIds.PAY_RECEIPT_VERIFY_START, mapOf(
            ParamKeys.ORDER_ID to orderId
        ))
    }

    /** 验证成功 */
    fun trackReceiptVerifySuccess(context: Context, orderId: Long) {
        AnalyticsService.track(context, EventIds.PAY_RECEIPT_VERIFY_SUCCESS, mapOf(
            ParamKeys.ORDER_ID to orderId
        ))
    }

    /** 点击恢复购买 */
    fun trackRestoreClick(context: Context) {
        AnalyticsService.trackCount(context, EventIds.PAY_RESTORE_CLICK)
    }

    /** 恢复成功 */
    fun trackRestoreSuccess(context: Context) {
        AnalyticsService.trackCount(context, EventIds.PAY_RESTORE_SUCCESS)
    }

    /** VIP到期提醒 */
    fun trackVipExpireRemind(context: Context) {
        AnalyticsService.trackCount(context, EventIds.PAY_VIP_EXPIRE_REMIND)
    }
}
