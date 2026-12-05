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
import java.util.Locale

class WelcomePayFailureDialog : DialogFragment() {

    private var displayAmount: Double = DEFAULT_AMOUNT

    var onRetryClicked: (() -> Unit)? = null
    var onCloseClicked: (() -> Unit)? = null

    companion object {
        const val TAG = "WelcomePayFailureDialog"
        private const val ARG_AMOUNT = "amount"
        private const val DEFAULT_AMOUNT = 8.0

        fun newInstance(amount: Double? = null) = WelcomePayFailureDialog().apply {
            arguments = Bundle().apply {
                amount?.let { putDouble(ARG_AMOUNT, it) }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (arguments?.containsKey(ARG_AMOUNT) == true) {
            displayAmount = arguments?.getDouble(ARG_AMOUNT) ?: DEFAULT_AMOUNT
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        isCancelable = false
        dialog?.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        return inflater.inflate(R.layout.dialog_welcome_pay_failure, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        view.findViewById<TextView>(R.id.btn_retry).text = "优惠购买 ¥ ${formatAmount(displayAmount)}"

        view.findViewById<View>(R.id.btn_retry).setOnClickListener {
            onRetryClicked?.invoke()
            dismiss()
        }

        view.findViewById<View>(R.id.iv_close).setOnClickListener {
            onCloseClicked?.invoke()
            dismiss()
        }
    }

    override fun onStart() {
        super.onStart()
        val width = (resources.displayMetrics.density * 320).toInt()
        dialog?.window?.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    private fun formatAmount(amount: Double): String {
        return String.format(Locale.CHINA, "%.2f", amount)
    }
}
