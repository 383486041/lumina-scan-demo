package com.example.lumiscan.ui.dialog

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.DialogFragment
import com.example.lumiscan.R

class WelcomeDialog : DialogFragment() {

    companion object {
        const val TAG = "WelcomeDialog"

        fun newInstance(): WelcomeDialog {
            return WelcomeDialog()
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        isCancelable = false
        dialog?.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        return inflater.inflate(R.layout.dialog_welcome_gift, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // Close button
        view.findViewById<View>(R.id.iv_close).setOnClickListener {
            dismiss()
        }

        // Buy button (transparent view overlaid on the card's button graphic)
        view.findViewById<View>(R.id.btn_buy).setOnClickListener {
            WelcomeAgreementBottomSheetDialog.show(parentFragmentManager)
        }
    }

    override fun onStart() {
        super.onStart()
        // Set fixed width so the dialog won't shrink to content
        val width = (resources.displayMetrics.density * 340).toInt()
        dialog?.window?.setLayout(
            width,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }
}
