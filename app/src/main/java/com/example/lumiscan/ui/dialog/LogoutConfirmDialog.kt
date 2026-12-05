package com.example.lumiscan.ui.dialog

import android.app.Dialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.example.lumiscan.R

/**
 * 退出登录确认弹窗
 * 现代化底部弹窗设计，带有图标、说明和提示信息
 */
class LogoutConfirmDialog : BottomSheetDialogFragment() {

    companion object {
        const val TAG = "LogoutConfirmDialog"

        fun newInstance(): LogoutConfirmDialog {
            return LogoutConfirmDialog()
        }
    }

    private var onConfirmClickListener: (() -> Unit)? = null
    private var onCancelClickListener: (() -> Unit)? = null

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val dialog = super.onCreateDialog(savedInstanceState) as BottomSheetDialog
        dialog.setOnShowListener {
            val bottomSheet = dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            bottomSheet?.setBackgroundResource(android.R.color.transparent)
            bottomSheet?.let { sheet ->
                val behavior = BottomSheetBehavior.from(sheet)
                behavior.skipCollapsed = true
                behavior.state = BottomSheetBehavior.STATE_EXPANDED
            }
        }
        return dialog
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.dialog_logout_confirm, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val btnCancel = view.findViewById<Button>(R.id.btnCancel)
        val btnConfirm = view.findViewById<Button>(R.id.btnConfirm)

        btnCancel.setOnClickListener {
            dismiss()
            onCancelClickListener?.invoke()
        }

        btnConfirm.setOnClickListener {
            dismiss()
            onConfirmClickListener?.invoke()
        }

        // 处理底部导航栏内边距
        ViewCompat.setOnApplyWindowInsetsListener(view) { v, windowInsets ->
            val navigationBarInsets = windowInsets.getInsets(WindowInsetsCompat.Type.navigationBars())
            v.updatePadding(bottom = navigationBarInsets.bottom)
            windowInsets
        }
        ViewCompat.requestApplyInsets(view)
    }

    /**
     * 设置确认退出按钮点击回调
     */
    fun setOnConfirmClickListener(listener: () -> Unit): LogoutConfirmDialog {
        onConfirmClickListener = listener
        return this
    }

    /**
     * 设置取消按钮点击回调
     */
    fun setOnCancelClickListener(listener: () -> Unit): LogoutConfirmDialog {
        onCancelClickListener = listener
        return this
    }
}
