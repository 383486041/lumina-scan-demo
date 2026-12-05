package com.example.lumiscan.ui.dialog

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.graphics.Typeface
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentManager
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.target.Target
import com.example.lumiscan.R
import com.example.lumiscan.core.InternalRouter
import com.example.lumiscan.data.remote.dto.ActivityPopupDto
import com.example.lumiscan.data.repository.ActivityPopupRepository

/**
 * 活动弹窗 Dialog
 * 展示服务端配置的活动弹窗图片，支持点击跳转
 */
class ActivityPopupDialog : DialogFragment() {

    private var popup: ActivityPopupDto.PopupItem? = null
    private var repository: ActivityPopupRepository? = null
    private var scene: String? = null
    private var hasRecordedShown = false

    companion object {
        const val TAG = "ActivityPopupDialog"
        private const val SHARE_DIALOG_OFFSET_Y_RATIO = 0.15f
        private const val PLACEHOLDER_GROUP_OFFSET_Y_RATIO = 0.026f
        private const val PLACEHOLDER_GROUP_OFFSET_X_RATIO = 0.05f
        private const val PLACEHOLDER_SYMBOL_TEXT_SIZE_RATIO = 0.064f
        private const val PLACEHOLDER_PRICE_TEXT_SIZE_RATIO = 0.12f
        private const val PLACEHOLDER_PRICE_OFFSET_Y_RATIO = -0.03f

        fun newInstance(
            popup: ActivityPopupDto.PopupItem,
            repository: ActivityPopupRepository,
            scene: String? = null
        ): ActivityPopupDialog {
            return ActivityPopupDialog().apply {
                this.popup = popup
                this.repository = repository
                this.scene = scene
            }
        }

        fun dismissIfShowing(fragmentManager: FragmentManager) {
            (fragmentManager.findFragmentByTag(TAG) as? ActivityPopupDialog)
                ?.dismissAllowingStateLoss()
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        isCancelable = false
        dialog?.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        return inflater.inflate(R.layout.dialog_activity_popup, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val currentPopup = popup ?: run {
            dismiss()
            return
        }

        val topSpacer = view.findViewById<View>(R.id.view_popup_top_spacer)
        val popupContentLayout = view.findViewById<View>(R.id.layout_popup_content)
        hasRecordedShown = false

        // 加载弹窗图片
        val ivImage = view.findViewById<ImageView>(R.id.iv_popup_image)
        val imageContainer = view.findViewById<View>(R.id.image_container)
        val pricePlaceholderLayout = view.findViewById<LinearLayout>(R.id.layout_price_placeholder)
        val priceSymbolView = view.findViewById<TextView>(R.id.tv_price_symbol)
        val priceValueView = view.findViewById<TextView>(R.id.tv_price_placeholder)
        val closeView = view.findViewById<View>(R.id.iv_close)

        // 只限制展示宽度，图片高度交给 ImageView 按原始比例自适应，避免变形。
        val density = resources.displayMetrics.density
        val screenWidthPx = resources.displayMetrics.widthPixels
        val maxWidthPx = (screenWidthPx * 0.85).toInt()
        val defaultWidthDp = 300

        val serverWidthDp = currentPopup.imageWidth ?: defaultWidthDp
        val imageWidthPx = (serverWidthDp * density).toInt().coerceAtMost(maxWidthPx)
        val containerWidthPx = imageWidthPx
        val dialogOffsetYPx = if (scene == ActivityPopupRepository.POSITION_SHARE) {
            (imageWidthPx * SHARE_DIALOG_OFFSET_Y_RATIO).toInt()
        } else {
            0
        }
        val topSpacerLayoutParams = topSpacer.layoutParams as ConstraintLayout.LayoutParams
        topSpacerLayoutParams.height = dialogOffsetYPx
        topSpacer.layoutParams = topSpacerLayoutParams
        popupContentLayout.translationY = -dialogOffsetYPx.toFloat()

        val lp = imageContainer.layoutParams
        lp.width = containerWidthPx
        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
        imageContainer.minimumHeight = if (
            currentPopup.imageWidth != null &&
            currentPopup.imageWidth > 0 &&
            currentPopup.imageHeight != null &&
            currentPopup.imageHeight > 0
        ) {
            (imageWidthPx.toFloat() * currentPopup.imageHeight / currentPopup.imageWidth).toInt()
        } else {
            (defaultWidthDp * density).toInt()
        }
        imageContainer.layoutParams = lp

        val imageLp = ivImage.layoutParams as FrameLayout.LayoutParams
        imageLp.width = if (scene == ActivityPopupRepository.POSITION_SHARE) {
            imageWidthPx
        } else {
            ViewGroup.LayoutParams.MATCH_PARENT
        }
        imageLp.gravity = Gravity.START
        ivImage.layoutParams = imageLp
        ivImage.translationX = 0f
        val shouldShowPricePlaceholder = shouldShowPricePlaceholder(currentPopup)
        pricePlaceholderLayout.visibility = View.GONE
        if (shouldShowPricePlaceholder) {
            applyPricePlaceholderStyle(
                imageWidthPx = imageWidthPx,
                placeholderLayout = pricePlaceholderLayout,
                priceSymbolView = priceSymbolView,
                priceValueView = priceValueView
            )
        }

        Log.d(TAG, "开始加载弹窗图片: ${currentPopup.imageUrl}")

        Glide.with(this)
            .load(currentPopup.imageUrl)
            .transform(RoundedCorners((12 * resources.displayMetrics.density).toInt()))
            .listener(object : RequestListener<Drawable> {
                override fun onLoadFailed(
                    e: GlideException?,
                    model: Any?,
                    target: Target<Drawable>,
                    isFirstResource: Boolean
                ): Boolean {
                    Log.e(TAG, "弹窗图片加载失败: ${e?.message}")
                    pricePlaceholderLayout.visibility = View.GONE
                    if (isAdded) {
                        dismissAllowingStateLoss()
                    }
                    return false
                }

                override fun onResourceReady(
                    resource: Drawable,
                    model: Any,
                    target: Target<Drawable>,
                    dataSource: DataSource,
                    isFirstResource: Boolean
                ): Boolean {
                    Log.d(TAG, "弹窗图片加载成功, source=$dataSource")
                    recordShownIfNeeded(currentPopup)
                    closeView.visibility = View.VISIBLE
                    if (shouldShowPricePlaceholder) {
                        pricePlaceholderLayout.visibility = View.VISIBLE
                    }
                    return false
                }
            })
            .into(ivImage)

        // 图片点击 -> 跳转
        ivImage.setOnClickListener {
            val dismissAfterTap = shouldDismissAfterTap(currentPopup)
            if (dismissAfterTap) {
                dismiss()
            }
            handlePopupTap(currentPopup)
        }

        // 关闭按钮
        closeView.setOnClickListener {
            dismiss()
        }
    }

    override fun onStart() {
        super.onStart()
        // 弹窗宽度跟随图片容器，不再硬编码
        dialog?.window?.setLayout(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    /**
     * 处理弹窗点击跳转，委托给 InternalRouter
     */
    private fun handlePopupTap(popup: ActivityPopupDto.PopupItem) {
        val ctx = activity ?: return
        if (popup.linkType == "pay_with_agreement" || popup.linkType == "pay_without_agreement") {
            Log.d(TAG, "PopupPayTrace/tap: ${popup.paymentTraceSummary()}")
            if (popup.hasSuspiciousEmptyPaymentConfigOverride()) {
                Log.w(TAG, "PopupPayTrace/tap suspicious: 空 paymentConfig 覆盖了 actionConfig, popupId=${popup.id}")
            }
        }
        InternalRouter.navigate(
            activity = ctx,
            linkType = popup.linkType,
            linkValue = popup.linkValue,
            actionConfig = popup.actionConfig,
            paymentConfig = popup.resolvePaymentConfig()
        )
    }

    private fun shouldDismissAfterTap(popup: ActivityPopupDto.PopupItem): Boolean {
        if (popup.linkType != "internal") {
            return true
        }

        val confirmAction = popup.actionConfig?.confirmAction
        val linkValue = popup.linkValue
        return linkValue != "welcomePayment" &&
            linkValue != "agreement" &&
            confirmAction?.linkValue != "welcomePayment"
    }

    private fun recordShownIfNeeded(popup: ActivityPopupDto.PopupItem) {
        if (hasRecordedShown) return
        repository?.recordShown(popup)
        hasRecordedShown = true
    }

    private fun shouldShowPricePlaceholder(popup: ActivityPopupDto.PopupItem): Boolean {
        return false
    }

    private fun applyPricePlaceholderStyle(
        imageWidthPx: Int,
        placeholderLayout: LinearLayout,
        priceSymbolView: TextView,
        priceValueView: TextView
    ) {
        priceSymbolView.typeface = Typeface.DEFAULT_BOLD
        priceValueView.typeface = Typeface.DEFAULT_BOLD
        priceSymbolView.setTextSize(
            TypedValue.COMPLEX_UNIT_PX,
            imageWidthPx * PLACEHOLDER_SYMBOL_TEXT_SIZE_RATIO
        )
        priceValueView.setTextSize(
            TypedValue.COMPLEX_UNIT_PX,
            imageWidthPx * PLACEHOLDER_PRICE_TEXT_SIZE_RATIO
        )
        placeholderLayout.translationY = imageWidthPx * PLACEHOLDER_GROUP_OFFSET_Y_RATIO
        placeholderLayout.translationX = imageWidthPx * PLACEHOLDER_GROUP_OFFSET_X_RATIO
        priceValueView.translationY = imageWidthPx * PLACEHOLDER_PRICE_OFFSET_Y_RATIO
    }
}
