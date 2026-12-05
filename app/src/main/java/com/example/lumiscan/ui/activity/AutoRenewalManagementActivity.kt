package com.example.lumiscan.ui.activity

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit
import androidx.core.view.WindowCompat
import androidx.core.view.isVisible
import com.example.lumiscan.R
import com.example.lumiscan.databinding.ActivityAutoRenewalManagementBinding

/**
 * 自动续费管理页。
 *
 * 当前只实现页面级状态，不调用后端取消接口；取消状态保存在本地，用于产品交互验证。
 */
class AutoRenewalManagementActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAutoRenewalManagementBinding
    private lateinit var orderNo: String
    private lateinit var expireDate: String
    private lateinit var nextChargeDate: String

    companion object {
        private const val PREF_NAME = "auto_renewal_page_state"
        private const val KEY_CANCELLED_PREFIX = "cancelled_"

        private const val EXTRA_PRODUCT_NAME = "extra_product_name"
        private const val EXTRA_EXPIRE_DATE = "extra_expire_date"
        private const val EXTRA_NEXT_CHARGE_DATE = "extra_next_charge_date"
        private const val EXTRA_ORDER_NO = "extra_order_no"
        private const val EXTRA_PRICE = "extra_price"

        fun start(
            context: Context,
            productName: String,
            expireDate: String,
            nextChargeDate: String,
            orderNo: String,
            price: String
        ) {
            context.startActivity(
                Intent(context, AutoRenewalManagementActivity::class.java).apply {
                    putExtra(EXTRA_PRODUCT_NAME, productName)
                    putExtra(EXTRA_EXPIRE_DATE, expireDate)
                    putExtra(EXTRA_NEXT_CHARGE_DATE, nextChargeDate)
                    putExtra(EXTRA_ORDER_NO, orderNo)
                    putExtra(EXTRA_PRICE, price)
                }
            )
        }

        fun isCancelled(context: Context, orderNo: String): Boolean {
            return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_CANCELLED_PREFIX + orderNo, false)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, true)
        window.statusBarColor = Color.WHITE
        window.navigationBarColor = Color.WHITE
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }

        binding = ActivityAutoRenewalManagementBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val productName = intent.getStringExtra(EXTRA_PRODUCT_NAME).orEmpty().ifBlank { "连续包月" }
        expireDate = intent.getStringExtra(EXTRA_EXPIRE_DATE).orEmpty().ifBlank { "-" }
        nextChargeDate = intent.getStringExtra(EXTRA_NEXT_CHARGE_DATE).orEmpty().ifBlank { expireDate }
        orderNo = intent.getStringExtra(EXTRA_ORDER_NO).orEmpty().ifBlank { "-" }
        val price = intent.getStringExtra(EXTRA_PRICE).orEmpty().ifBlank { "¥0.01" }

        binding.btnBack.setOnClickListener { finish() }
        binding.tvProductName.text = productName
        binding.tvExpireDate.text = expireDate
        binding.tvOrderNo.text = orderNo
        binding.tvNextCharge.text = "$nextChargeDate  $price"
        binding.tvDialogDesc.text = "当前包月仍可使用至 $expireDate，到期后不再自动扣费。"
        binding.tvDialogTip.text = "当前包月权益仍保留至到期日"

        binding.btnCancelRenew.setOnClickListener {
            binding.dialogMask.isVisible = true
        }
        binding.btnDialogKeep.setOnClickListener {
            binding.dialogMask.isVisible = false
        }
        binding.dialogMask.setOnClickListener {
            binding.dialogMask.isVisible = false
        }
        binding.btnDialogConfirm.setOnClickListener {
            markCancelled()
            binding.dialogMask.isVisible = false
            renderState()
        }

        renderState()
    }

    private fun markCancelled() {
        getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit {
            putBoolean(KEY_CANCELLED_PREFIX + orderNo, true)
        }
    }

    private fun renderState() = with(binding) {
        val cancelled = isCancelled(this@AutoRenewalManagementActivity, orderNo)
        tvRenewBadge.text = if (cancelled) "自动续费已取消" else "自动续费已开启"
        tvRenewBadge.setTextColor(if (cancelled) 0xFFFF4D4F.toInt() else 0xFF30B566.toInt())
        tvRenewBadge.setBackgroundResource(
            if (cancelled) R.drawable.bg_auto_renew_badge_off else R.drawable.bg_auto_renew_badge_on
        )

        rowNextCharge.isVisible = !cancelled
        dividerNextCharge.isVisible = !cancelled
        tvCancelNotice.isVisible = !cancelled
        btnCancelRenew.isVisible = !cancelled
        tvCancelledTip.isVisible = cancelled

        if (cancelled) {
            tvNextChargeLabel.text = "续费状态"
        }
    }
}
