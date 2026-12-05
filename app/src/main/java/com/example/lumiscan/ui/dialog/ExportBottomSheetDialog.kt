package com.example.lumiscan.ui.dialog

import android.app.Dialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.FragmentManager
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.example.lumiscan.R

/**
 * 导出方式选择对话框
 * 提供保存到相册和分享图片两种选项
 */
class ExportBottomSheetDialog : BottomSheetDialogFragment() {

    companion object {
        private const val TAG = "ExportBottomSheetDialog"

        fun show(
            fragmentManager: FragmentManager,
            onSaveToAlbum: () -> Unit,
            onShareImage: () -> Unit
        ): ExportBottomSheetDialog {
            val dialog = ExportBottomSheetDialog().apply {
                this.onSaveToAlbum = onSaveToAlbum
                this.onShareImage = onShareImage
            }
            dialog.show(fragmentManager, TAG)
            return dialog
        }
    }

    private var onSaveToAlbum: (() -> Unit)? = null
    private var onShareImage: (() -> Unit)? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.dialog_export_bottom_sheet, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupClickListeners(view)
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val dialog = super.onCreateDialog(savedInstanceState) as BottomSheetDialog
        dialog.setOnShowListener {
            val bottomSheet = dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            bottomSheet?.setBackgroundResource(android.R.color.transparent)

            bottomSheet?.let { sheet ->
                val behavior = BottomSheetBehavior.from(sheet)
                behavior.state = BottomSheetBehavior.STATE_EXPANDED
                behavior.skipCollapsed = true
            }
        }
        return dialog
    }

    private fun setupClickListeners(view: View) {
        view.findViewById<View>(R.id.btn_save_album)?.setOnClickListener {
            dismiss()
            onSaveToAlbum?.invoke()
        }

        view.findViewById<View>(R.id.btn_share_image)?.setOnClickListener {
            dismiss()
            onShareImage?.invoke()
        }

        view.findViewById<View>(R.id.btn_cancel)?.setOnClickListener {
            dismiss()
        }
    }
}
