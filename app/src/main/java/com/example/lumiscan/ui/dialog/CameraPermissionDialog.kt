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
 * 相机权限引导弹窗
 * 用于在请求相机权限前向用户说明权限用途
 * 符合应用市场审核要求
 */
class CameraPermissionDialog : BottomSheetDialogFragment() {

    companion object {
        const val TAG = "CameraPermissionDialog"

        fun newInstance(): CameraPermissionDialog {
            return CameraPermissionDialog()
        }
    }

    private var onGrantClickListener: (() -> Unit)? = null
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
        return inflater.inflate(R.layout.dialog_camera_permission, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val btnCancel = view.findViewById<Button>(R.id.btn_cancel)
        val btnGrant = view.findViewById<Button>(R.id.btn_grant)

        btnCancel.setOnClickListener {
            dismiss()
            onCancelClickListener?.invoke()
        }

        btnGrant.setOnClickListener {
            dismiss()
            onGrantClickListener?.invoke()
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
     * 设置授权按钮点击回调
     */
    fun setOnGrantClickListener(listener: () -> Unit): CameraPermissionDialog {
        onGrantClickListener = listener
        return this
    }

    /**
     * 设置取消按钮点击回调
     */
    fun setOnCancelClickListener(listener: () -> Unit): CameraPermissionDialog {
        onCancelClickListener = listener
        return this
    }
}
