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

class WelcomeExitDialog : DialogFragment() {

    private var displayAmount: Double = DEFAULT_AMOUNT

    var onStayClicked: (() -> Unit)? = null
    var onExitClicked: (() -> Unit)? = null

    companion object {
        const val TAG = "WelcomeExitDialog"
        private const val ARG_AMOUNT = "amount"
        private const val DEFAULT_AMOUNT = 8.0

        fun newInstance(amount: Double? = null) = WelcomeExitDialog().apply {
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
        return inflater.inflate(R.layout.dialog_welcome_exit, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        view.findViewById<TextView>(R.id.tv_price).text = formatAmount(displayAmount)
        view.findViewById<TextView>(R.id.btn_stay).text = "优惠购买 ¥ ${formatAmount(displayAmount)}"

        view.findViewById<View>(R.id.btn_stay).setOnClickListener {
            onStayClicked?.invoke()
            dismiss()
        }

        view.findViewById<View>(R.id.iv_close_exit).setOnClickListener {
            onExitClicked?.invoke()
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
