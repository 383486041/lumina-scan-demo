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
 * 证件导出格式选择对话框
 * 提供导出为图片和导出为PDF两种选项
 */
class IdCardExportBottomSheetDialog : BottomSheetDialogFragment() {

    companion object {
        private const val TAG = "IdCardExportBottomSheetDialog"

        fun show(
            fragmentManager: FragmentManager,
            onExportImage: () -> Unit,
            onExportPdf: () -> Unit
        ): IdCardExportBottomSheetDialog {
            val dialog = IdCardExportBottomSheetDialog().apply {
                this.onExportImage = onExportImage
                this.onExportPdf = onExportPdf
            }
            dialog.show(fragmentManager, TAG)
            return dialog
        }
    }

    private var onExportImage: (() -> Unit)? = null
    private var onExportPdf: (() -> Unit)? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.dialog_id_card_export, container, false)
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
        view.findViewById<View>(R.id.btn_export_image)?.setOnClickListener {
            dismiss()
            onExportImage?.invoke()
        }

        view.findViewById<View>(R.id.btn_export_pdf)?.setOnClickListener {
            dismiss()
            onExportPdf?.invoke()
        }

        view.findViewById<View>(R.id.btn_cancel)?.setOnClickListener {
            dismiss()
        }
    }
}
