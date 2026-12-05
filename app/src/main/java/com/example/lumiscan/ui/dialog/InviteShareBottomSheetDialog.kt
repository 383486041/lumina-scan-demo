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
 * 邀请好友分享底部弹窗（仅展示UI，暂不接后续接口）
 */
class InviteShareBottomSheetDialog : BottomSheetDialogFragment() {

    companion object {
        private const val TAG = "InviteShareBottomSheetDialog"

        fun show(
            fragmentManager: FragmentManager,
            onSharePoster: (() -> Unit)? = null
        ): InviteShareBottomSheetDialog {
            val existing = fragmentManager.findFragmentByTag(TAG)
            if (existing is InviteShareBottomSheetDialog) {
                return existing
            }
            val dialog = InviteShareBottomSheetDialog().apply {
                this.onSharePoster = onSharePoster
            }
            dialog.show(fragmentManager, TAG)
            return dialog
        }
    }

    private var onSharePoster: (() -> Unit)? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(R.layout.dialog_invite_share_bottom_sheet, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        view.findViewById<View>(R.id.layoutShareWechat)?.setOnClickListener {
            dismiss()
        }
        view.findViewById<View>(R.id.layoutShareMoments)?.setOnClickListener {
            dismiss()
        }
        view.findViewById<View>(R.id.layoutShareCopyLink)?.setOnClickListener {
            dismiss()
        }
        view.findViewById<View>(R.id.layoutSharePoster)?.setOnClickListener {
            dismiss()
            onSharePoster?.invoke()
        }
        view.findViewById<View>(R.id.btnCancel)?.setOnClickListener {
            dismiss()
        }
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
}
