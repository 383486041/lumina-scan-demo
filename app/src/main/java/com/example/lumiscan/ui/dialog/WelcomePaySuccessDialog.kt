package com.example.lumiscan.ui.dialog

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.DialogFragment
import com.example.lumiscan.R

class WelcomePaySuccessDialog : DialogFragment() {

    var onConfirmClicked: (() -> Unit)? = null

    companion object {
        const val TAG = "WelcomePaySuccessDialog"
        fun newInstance() = WelcomePaySuccessDialog()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        isCancelable = false
        dialog?.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        return inflater.inflate(R.layout.dialog_welcome_pay_success, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        view.findViewById<View>(R.id.btn_confirm).setOnClickListener {
            onConfirmClicked?.invoke()
            dismiss()
        }
    }

    override fun onStart() {
        super.onStart()
        val width = (resources.displayMetrics.density * 300).toInt()
        dialog?.window?.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog?.window?.attributes = dialog?.window?.attributes?.apply {
            gravity = Gravity.CENTER
            y = 0
        }
    }
}
