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
 * PDF保存确认弹窗
 * 用户点击完成按钮时显示，确认是否保存编辑内容
 */
class PdfSaveConfirmDialog : BottomSheetDialogFragment() {

    companion object {
        const val TAG = "PdfSaveConfirmDialog"

        fun newInstance(): PdfSaveConfirmDialog {
            return PdfSaveConfirmDialog()
        }
    }

    private var onSaveClickListener: (() -> Unit)? = null
    private var onDiscardClickListener: (() -> Unit)? = null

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
        return inflater.inflate(R.layout.dialog_pdf_save_confirm, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val btnDiscard = view.findViewById<Button>(R.id.btnDiscard)
        val btnSave = view.findViewById<Button>(R.id.btnSave)

        btnDiscard.setOnClickListener {
            dismiss()
            onDiscardClickListener?.invoke()
        }

        btnSave.setOnClickListener {
            dismiss()
            onSaveClickListener?.invoke()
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
     * 设置保存按钮点击回调
     */
    fun setOnSaveClickListener(listener: () -> Unit): PdfSaveConfirmDialog {
        onSaveClickListener = listener
        return this
    }

    /**
     * 设置放弃按钮点击回调
     */
    fun setOnDiscardClickListener(listener: () -> Unit): PdfSaveConfirmDialog {
        onDiscardClickListener = listener
        return this
    }
}
