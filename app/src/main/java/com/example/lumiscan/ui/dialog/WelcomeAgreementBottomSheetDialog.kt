package com.example.lumiscan.ui.dialog

import android.app.Dialog
import android.content.DialogInterface
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ProgressBar
import android.widget.TextView
import androidx.fragment.app.FragmentManager
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.example.lumiscan.R
import com.example.lumiscan.core.AppLinks

class WelcomeAgreementBottomSheetDialog : BottomSheetDialogFragment() {

    private lateinit var webView: WebView
    private lateinit var progressBar: ProgressBar
    private lateinit var tvCancel: TextView
    private lateinit var btnAgree: View

    private var onAgreeAction: (() -> Unit)? = null
    private var pendingPostDismissAction: (() -> Unit)? = null
    private var shouldRunPendingActionAfterDismiss = false

    companion object {
        const val TAG = "WelcomeAgreementBottomSheet"
        private const val LOG_TAG = "WelcomeAgreement"

        @JvmStatic
        fun show(fragmentManager: FragmentManager) {
            Log.d(LOG_TAG, "show() 被调用, onAgreeAction=null")
            WelcomeAgreementBottomSheetDialog().show(fragmentManager, TAG)
        }

        @JvmStatic
        fun showWithAction(fragmentManager: FragmentManager, onAgree: () -> Unit) {
            Log.d(LOG_TAG, "showWithAction() 被调用, onAgreeAction!=null")
            WelcomeAgreementBottomSheetDialog().apply {
                this.onAgreeAction = onAgree
            }.show(fragmentManager, TAG)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        isCancelable = false
        return inflater.inflate(R.layout.dialog_welcome_agreement_bottom_sheet, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        initViews(view)
        setupWebView()
        loadAgreement()
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val dialog = super.onCreateDialog(savedInstanceState) as BottomSheetDialog
        dialog.setCanceledOnTouchOutside(false)
        dialog.setOnShowListener {
            val bottomSheet = dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            bottomSheet?.setBackgroundResource(android.R.color.transparent)

            bottomSheet?.let { sheet ->
                val behavior = BottomSheetBehavior.from(sheet)
                behavior.state = BottomSheetBehavior.STATE_EXPANDED
                behavior.skipCollapsed = true
                behavior.isDraggable = false
                behavior.peekHeight = (resources.displayMetrics.heightPixels * 0.90).toInt()

                sheet.layoutParams.height = (resources.displayMetrics.heightPixels * 0.90).toInt()
                sheet.requestLayout()
            }
        }
        return dialog
    }

    private fun initViews(view: View) {
        webView = view.findViewById(R.id.webview)
        progressBar = view.findViewById(R.id.progress_bar)
        tvCancel = view.findViewById(R.id.tv_cancel)
        btnAgree = view.findViewById(R.id.btn_agree)

        tvCancel.setOnClickListener { dismiss() }
        
        btnAgree.setOnClickListener {
            Log.d(LOG_TAG, "同意按钮点击, onAgreeAction=${if (onAgreeAction != null) "有" else "null"}")
            Log.d(LOG_TAG, "isAdded=$isAdded, isDetached=$isDetached")
            try {
                val fm = parentFragmentManager
                pendingPostDismissAction = onAgreeAction ?: { WelcomePaymentDialog.show(fm) }
                shouldRunPendingActionAfterDismiss = true
                dismissAllowingStateLoss()
            } catch (e: Exception) {
                Log.e(LOG_TAG, "同意按钮处理异常", e)
            }
        }
    }

    override fun onDismiss(dialog: DialogInterface) {
        super.onDismiss(dialog)
        if (!shouldRunPendingActionAfterDismiss) {
            return
        }
        shouldRunPendingActionAfterDismiss = false
        val action = pendingPostDismissAction ?: return
        pendingPostDismissAction = null
        Handler(Looper.getMainLooper()).post {
            try {
                Log.d(LOG_TAG, "协议弹窗已关闭，开始执行后续动作")
                action.invoke()
            } catch (e: Exception) {
                Log.e(LOG_TAG, "执行协议弹窗后续动作失败", e)
            }
        }
    }

    private fun setupWebView() {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
        }

        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                progressBar.visibility = View.VISIBLE
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                progressBar.visibility = View.GONE
                
                // Add CSS for proper viewing since original might lack viewport
                val css = """
                    var style = document.createElement('style');
                    style.innerHTML = 'body { font-size: 15px !important; line-height: 1.75 !important; padding-bottom: 80px !important; }' +
                        'h1 { font-size: 24px !important; text-align: center; }' +
                        'h2 { font-size: 20px !important; }' +
                        'h3 { font-size: 16px !important; }';
                    document.head.appendChild(style);

                    var viewport = document.querySelector('meta[name=viewport]');
                    if (!viewport) {
                        viewport = document.createElement('meta');
                        viewport.name = 'viewport';
                        viewport.content = 'width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no';
                        document.head.appendChild(viewport);
                    }
                """.trimIndent()
                view?.evaluateJavascript(css, null)
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                super.onProgressChanged(view, newProgress)
                if (newProgress >= 100) {
                    progressBar.visibility = View.GONE
                }
            }
        }
    }

    private fun loadAgreement() {
        webView.loadUrl(AppLinks.PAYMENT_AGREEMENT_URL)
    }

    override fun onDestroyView() {
        if (!shouldRunPendingActionAfterDismiss) {
            pendingPostDismissAction = null
        }
        webView.stopLoading()
        webView.destroy()
        super.onDestroyView()
    }
}
