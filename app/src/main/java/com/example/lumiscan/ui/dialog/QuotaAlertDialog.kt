package com.example.lumiscan.ui.dialog

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.DialogFragment
import com.example.lumiscan.R
import com.example.lumiscan.analytics.events.ExportEvents
import com.example.lumiscan.analytics.events.PayEvents
import com.example.lumiscan.analytics.enums.TriggerReason

class QuotaAlertDialog : DialogFragment() {

    companion object {
        const val TAG = "QuotaAlertDialog"
        private const val ARG_FEATURE_NAME = "feature_name"
        private const val ARG_USED_COUNT = "used_count"
        private const val ARG_MAX_COUNT = "max_count"

        fun newInstance(
            featureName: String = "格式转换功能",
            usedCount: Int = 2,
            maxCount: Int = 2
        ): QuotaAlertDialog {
            return QuotaAlertDialog().apply {
                arguments = Bundle().apply {
                    putString(ARG_FEATURE_NAME, featureName)
                    putInt(ARG_USED_COUNT, usedCount)
                    putInt(ARG_MAX_COUNT, maxCount)
                }
            }
        }
    }

    private var featureName: String = "格式转换功能"
    private var usedCount: Int = 2
    private var maxCount: Int = 2

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        arguments?.let {
            featureName = it.getString(ARG_FEATURE_NAME, "格式转换功能")
            usedCount = it.getInt(ARG_USED_COUNT, 2)
            maxCount = it.getInt(ARG_MAX_COUNT, 2)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        dialog?.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        return inflater.inflate(R.layout.dialog_quota_alert, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // 埋点：配额超限弹窗展示
        ExportEvents.trackQuotaExceeded(requireContext(), "export")

        // 设置使用信息
        view.findViewById<TextView>(R.id.tv_usage_info).text =
            "${featureName}本月已使用 $usedCount 次"
        view.findViewById<TextView>(R.id.tv_quota_info).text =
            "免费用户本月可使用 $maxCount 次"

        // 取消按钮
        view.findViewById<View>(R.id.btn_cancel).setOnClickListener {
            dismiss()
        }

        // 升级VIP按钮
        view.findViewById<View>(R.id.btn_upgrade).setOnClickListener {
            // 埋点：从配额超限进入付费墙
            PayEvents.trackPaywallView(requireContext(), "export_quota", TriggerReason.QUOTA_EXCEEDED)

            dismiss()
            // Show the VIP upgrade dialog
            VipUpgradeDialog.newInstance()
                .show(parentFragmentManager, VipUpgradeDialog.TAG)
        }
    }

    override fun onStart() {
        super.onStart()
        // 设置固定宽度，确保弹窗不会被压缩
        val width = (resources.displayMetrics.density * 340).toInt()
        dialog?.window?.setLayout(
            width,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }
}
