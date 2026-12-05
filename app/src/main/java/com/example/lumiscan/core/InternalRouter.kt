package com.example.lumiscan.core

import android.content.Intent
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import com.example.lumiscan.core.camera.CameraMode
import com.example.lumiscan.data.remote.dto.ActivityPopupDto
import com.example.lumiscan.ui.activity.DocumentConvertActivity
import com.example.lumiscan.ui.activity.MainActivity
import com.example.lumiscan.ui.activity.UnifiedCameraActivity
import com.example.lumiscan.ui.activity.VipSubscribeActivity
import com.example.lumiscan.ui.activity.idphoto.IdPhotoHomeActivity
import com.example.lumiscan.ui.dialog.WelcomeAgreementBottomSheetDialog
import com.example.lumiscan.ui.dialog.WelcomePaymentDialog

/**
 * 统一的内部路由处理
 * 弹窗、Banner 等场景共用
 */
object InternalRouter {

    private const val TAG = "InternalRouter"

    /**
     * 根据 linkType + linkValue 执行跳转
     * @param actionConfig 后续行为配置（兼容旧协议跳转）
     * @param paymentConfig 支付配置（支付类型优先使用）
     */
    fun navigate(
        activity: FragmentActivity,
        linkType: String,
        linkValue: String?,
        actionConfig: ActivityPopupDto.ActionConfig? = null,
        paymentConfig: ActivityPopupDto.PaymentConfig? = null
    ) {
        val actionDerivedPaymentConfig = actionConfig?.toPaymentConfig()
        val resolvedPaymentConfig = paymentConfig
            ?.takeIf { it.hasTarget() }
            ?: actionDerivedPaymentConfig
        val hasSuspiciousEmptyPaymentConfigOverride = paymentConfig != null &&
            paymentConfig.hasTarget() != true &&
            actionDerivedPaymentConfig?.hasTarget() == true
        Log.d(
            TAG,
            "PopupPayTrace/router: linkType=$linkType, linkValue=$linkValue, actionConfig=$actionConfig, " +
                "incomingPaymentConfig=${paymentConfig?.debugSummary()}, " +
                "actionDerivedPaymentConfig=${actionDerivedPaymentConfig?.debugSummary()}, " +
                "resolvedPaymentConfig=${resolvedPaymentConfig?.debugSummary()}, " +
                "suspiciousEmptyPaymentConfigOverride=$hasSuspiciousEmptyPaymentConfigOverride"
        )
        if (hasSuspiciousEmptyPaymentConfigOverride) {
            Log.w(TAG, "PopupPayTrace/router suspicious: incoming paymentConfig 为空对象但 actionConfig 可回退")
        }
        when (linkType) {
            "none" -> Unit
            "url" -> {
                val url = linkValue ?: return
                try {
                    activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                } catch (e: Exception) {
                    Toast.makeText(activity, "无法打开链接", Toast.LENGTH_SHORT).show()
                }
            }
            "internal" -> navigateInternal(activity, linkValue, actionConfig, resolvedPaymentConfig)
            "pay_with_agreement" -> navigatePaymentWithAgreement(activity, resolvedPaymentConfig)
            "pay_without_agreement" -> navigatePaymentWithoutAgreement(activity, resolvedPaymentConfig)
            else -> Log.w(TAG, "未知 linkType: $linkType")
        }
    }

    private fun navigateInternal(
        activity: FragmentActivity,
        linkValue: String?,
        actionConfig: ActivityPopupDto.ActionConfig? = null,
        paymentConfig: ActivityPopupDto.PaymentConfig? = null
    ) {
        when (linkValue) {
            "subscription" -> {
                // 内部路由也复用统一订阅页入口，避免再回到旧会员中心。
                VipSubscribeActivity.start(activity, entrySource = "internal_router")
            }
            "welcomePayment" -> {
                showPaymentDialog(activity, paymentConfig, allowDefaultFallback = true)
            }
            "scan" -> {
                UnifiedCameraActivity.start(activity, CameraMode.DOCUMENT_SCAN)
            }
            "certificate" -> {
                UnifiedCameraActivity.start(activity, CameraMode.ID_CARD_SCAN)
            }
            "idPhotoHome" -> {
                activity.startActivity(Intent(activity, IdPhotoHomeActivity::class.java))
            }
            "ocr" -> {
                UnifiedCameraActivity.start(activity, CameraMode.TEXT_EXTRACT)
            }
            "convertWord" -> {
                DocumentConvertActivity.start(activity, "word")
            }
            "convertExcel" -> {
                DocumentConvertActivity.start(activity, "excel")
            }
            "convertPdf" -> {
                DocumentConvertActivity.start(activity, "pdf")
            }
            "handwritingRemoval" -> {
                UnifiedCameraActivity.start(activity, CameraMode.EXAM_ERASE)
            }
            "watermarkRemoval" -> {
                UnifiedCameraActivity.start(activity, CameraMode.WATERMARK_REMOVE)
            }
            "tools" -> {
                if (activity is MainActivity) {
                    activity.switchToTab(MainActivity.TAB_TOOL)
                }
            }
            "documents" -> {
                if (activity is MainActivity) {
                    activity.switchToTab(MainActivity.TAB_DOCUMENT)
                }
            }
            "agreement" -> {
                val confirmAction = actionConfig?.confirmAction
                if (confirmAction != null) {
                    Log.d(TAG, "agreement: confirmAction=${confirmAction.linkType}/${confirmAction.linkValue}")
                    WelcomeAgreementBottomSheetDialog.showWithAction(activity.supportFragmentManager) {
                        navigate(
                            activity = activity,
                            linkType = confirmAction.linkType,
                            linkValue = confirmAction.linkValue,
                            paymentConfig = paymentConfig
                        )
                    }
                } else if (paymentConfig?.hasTarget() == true) {
                    Log.d(TAG, "agreement: 使用支付配置打开支付弹窗")
                    WelcomeAgreementBottomSheetDialog.showWithAction(activity.supportFragmentManager) {
                        showPaymentDialog(activity, paymentConfig, allowDefaultFallback = false)
                    }
                } else {
                    Log.d(TAG, "agreement: 无 confirmAction，走默认流程")
                    WelcomeAgreementBottomSheetDialog.show(activity.supportFragmentManager)
                }
            }
            else -> Log.w(TAG, "未知 linkValue: $linkValue")
        }
    }

    private fun navigatePaymentWithAgreement(
        activity: FragmentActivity,
        paymentConfig: ActivityPopupDto.PaymentConfig?
    ) {
        if (paymentConfig?.hasTarget() != true) {
            Log.w(TAG, "PopupPayTrace/missing pay_with_agreement: paymentConfig=${paymentConfig?.debugSummary()}")
            Toast.makeText(activity, "支付配置缺失", Toast.LENGTH_SHORT).show()
            return
        }
        showPaymentAgreementConfirmDialog(activity) {
            showPaymentDialog(activity, paymentConfig, allowDefaultFallback = false)
        }
    }

    private fun navigatePaymentWithoutAgreement(
        activity: FragmentActivity,
        paymentConfig: ActivityPopupDto.PaymentConfig?
    ) {
        if (paymentConfig?.hasTarget() != true) {
            Log.w(TAG, "PopupPayTrace/missing pay_without_agreement: paymentConfig=${paymentConfig?.debugSummary()}")
            Toast.makeText(activity, "支付配置缺失", Toast.LENGTH_SHORT).show()
            return
        }
        showPaymentDialog(activity, paymentConfig, allowDefaultFallback = false)
    }

    private fun showPaymentDialog(
        activity: FragmentActivity,
        paymentConfig: ActivityPopupDto.PaymentConfig?,
        allowDefaultFallback: Boolean
    ) {
        if (paymentConfig?.hasTarget() == true) {
            WelcomePaymentDialog.show(
                fragmentManager = activity.supportFragmentManager,
                paymentConfig = paymentConfig
            )
            return
        }

        if (!allowDefaultFallback) {
            Log.w(
                TAG,
                "PopupPayTrace/showPaymentDialog missing: paymentConfig=${paymentConfig?.debugSummary()}, allowDefaultFallback=$allowDefaultFallback"
            )
            Toast.makeText(activity, "支付配置缺失", Toast.LENGTH_SHORT).show()
            return
        }

        WelcomePaymentDialog.show(activity.supportFragmentManager)
    }

    private fun showPaymentAgreementConfirmDialog(
        activity: FragmentActivity,
        onConfirm: () -> Unit
    ) {
        if (activity.isFinishing || activity.isDestroyed) {
            Log.w(TAG, "showPaymentAgreementConfirmDialog: activity 已结束，忽略展示")
            return
        }

        WelcomeAgreementBottomSheetDialog.showWithAction(activity.supportFragmentManager, onConfirm)
    }
}
