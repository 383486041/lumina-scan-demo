package com.example.lumiscan.ui.dialog

import android.app.Dialog
import android.graphics.Bitmap
import android.os.Bundle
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

/**
 * VIP服务协议底部弹窗
 * 从底部弹出，显示服务协议内容
 */
class VipAgreementBottomSheetDialog : BottomSheetDialogFragment() {

    private lateinit var webView: WebView
    private lateinit var progressBar: ProgressBar
    private lateinit var tvCancel: TextView
    private lateinit var tvTitle: TextView

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.dialog_vip_agreement_bottom_sheet, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        initViews(view)
        setupWebView()
        loadAgreement()
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val dialog = super.onCreateDialog(savedInstanceState) as BottomSheetDialog
        dialog.setOnShowListener {
            val bottomSheet = dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            bottomSheet?.setBackgroundResource(android.R.color.transparent)

            bottomSheet?.let { sheet ->
                val behavior = BottomSheetBehavior.from(sheet)
                // 设置为展开状态，高度为屏幕的85%
                behavior.state = BottomSheetBehavior.STATE_EXPANDED
                behavior.skipCollapsed = true
                behavior.isDraggable = false
                behavior.peekHeight = (resources.displayMetrics.heightPixels * 0.85).toInt()

                // 设置固定高度
                sheet.layoutParams.height = (resources.displayMetrics.heightPixels * 0.85).toInt()
                sheet.requestLayout()
            }
        }
        return dialog
    }

    private fun initViews(view: View) {
        webView = view.findViewById(R.id.web_view)
        progressBar = view.findViewById(R.id.progress_bar)
        tvCancel = view.findViewById(R.id.tv_cancel)
        tvTitle = view.findViewById(R.id.tv_title)

        tvCancel.setOnClickListener { dismiss() }
    }

    private fun setupWebView() {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE
        }

        webView.clearCache(true)
        webView.clearHistory()

        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                progressBar.visibility = View.VISIBLE
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                progressBar.visibility = View.GONE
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
        webView.loadUrl("https://example.com/terms/payment/agreement/index.html")
    }

    override fun onDestroyView() {
        webView.stopLoading()
        webView.destroy()
        super.onDestroyView()
    }

    companion object {
        const val TAG = "VipAgreementBottomSheet"

        @JvmStatic
        fun newInstance(): VipAgreementBottomSheetDialog {
            return VipAgreementBottomSheetDialog()
        }

        @JvmStatic
        fun show(fragmentManager: FragmentManager) {
            newInstance().show(fragmentManager, TAG)
        }
    }
}
