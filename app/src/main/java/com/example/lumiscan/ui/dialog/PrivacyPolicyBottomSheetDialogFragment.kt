package com.example.lumiscan.ui.dialog

import android.app.Dialog
import android.graphics.Typeface
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ImageView
import android.widget.TextView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.example.lumiscan.R
import com.example.lumiscan.core.AppLinks

class PrivacyPolicyBottomSheetDialogFragment : BottomSheetDialogFragment() {

    private lateinit var webView: WebView
    private lateinit var ivClose: ImageView
    private lateinit var tabPrivacyPolicy: TextView
    private lateinit var tabUserTerms: TextView

    // 当前选中的Tab类型
    private var currentTab = TabType.PRIVACY_POLICY

    enum class TabType {
        PRIVACY_POLICY,
        USER_TERMS
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.dialog_privacy_policy_bottom_sheet, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        initViews(view)
        setupWebView()
        setupTabs()

        // 恢复之前选中的Tab
        arguments?.getString(ARG_INITIAL_TAB)?.let { tabName ->
            try {
                currentTab = TabType.valueOf(tabName)
            } catch (e: IllegalArgumentException) {
                currentTab = TabType.PRIVACY_POLICY
            }
        }
        switchToTab(currentTab)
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
                behavior.peekHeight = (resources.displayMetrics.heightPixels * 0.85).toInt()

                // 设置固定高度
                sheet.layoutParams.height = (resources.displayMetrics.heightPixels * 0.85).toInt()
                sheet.requestLayout()
            }
        }
        return dialog
    }

    private fun initViews(view: View) {
        webView = view.findViewById(R.id.webview)
        ivClose = view.findViewById(R.id.iv_close)
        tabPrivacyPolicy = view.findViewById(R.id.tab_privacy_policy)
        tabUserTerms = view.findViewById(R.id.tab_user_terms)

        ivClose.setOnClickListener {
            dismiss()
        }
    }

    private fun setupWebView() {
        webView.apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    // 用户协议页面没有设置viewport和font-size，需要注入CSS来统一显示效果
                    if (url?.contains("userterms") == true) {
                        val css = """
                            var style = document.createElement('style');
                            style.innerHTML = 'body { font-size: 15px !important; line-height: 1.75 !important; }' +
                                'h1 { font-size: 28px !important; }' +
                                'h2 { font-size: 20px !important; }' +
                                'h3 { font-size: 16px !important; }';
                            document.head.appendChild(style);

                            var viewport = document.querySelector('meta[name=viewport]');
                            if (!viewport) {
                                viewport = document.createElement('meta');
                                viewport.name = 'viewport';
                                viewport.content = 'width=device-width, initial-scale=1.0';
                                document.head.appendChild(viewport);
                            }
                        """.trimIndent()
                        view?.evaluateJavascript(css, null)
                    }
                }
            }
        }
    }

    private fun setupTabs() {
        tabPrivacyPolicy.setOnClickListener {
            if (currentTab != TabType.PRIVACY_POLICY) {
                switchToTab(TabType.PRIVACY_POLICY)
            }
        }

        tabUserTerms.setOnClickListener {
            if (currentTab != TabType.USER_TERMS) {
                switchToTab(TabType.USER_TERMS)
            }
        }
    }

    private fun switchToTab(tabType: TabType) {
        currentTab = tabType

        when (tabType) {
            TabType.PRIVACY_POLICY -> {
                // 更新Tab样式
                tabPrivacyPolicy.setBackgroundResource(R.drawable.bg_terms_segment_selected)
                tabPrivacyPolicy.setTextColor(0xFF333333.toInt())
                tabPrivacyPolicy.setTypeface(null, Typeface.BOLD)

                tabUserTerms.background = null
                tabUserTerms.setTextColor(0xFF999999.toInt())
                tabUserTerms.setTypeface(null, Typeface.NORMAL)

                // 加载隐私政策
                webView.loadUrl(AppLinks.PRIVACY_POLICY_URL)
            }
            TabType.USER_TERMS -> {
                // 更新Tab样式
                tabUserTerms.setBackgroundResource(R.drawable.bg_terms_segment_selected)
                tabUserTerms.setTextColor(0xFF333333.toInt())
                tabUserTerms.setTypeface(null, Typeface.BOLD)

                tabPrivacyPolicy.background = null
                tabPrivacyPolicy.setTextColor(0xFF999999.toInt())
                tabPrivacyPolicy.setTypeface(null, Typeface.NORMAL)

                // 加载用户协议
                webView.loadUrl(AppLinks.USER_TERMS_URL)
            }
        }
    }

    override fun onDestroyView() {
        webView.destroy()
        super.onDestroyView()
    }

    companion object {
        const val TAG = "PrivacyPolicyBottomSheet"
        private const val ARG_INITIAL_TAB = "initial_tab"

        @JvmOverloads
        @JvmStatic
        fun newInstance(initialTab: TabType = TabType.PRIVACY_POLICY): PrivacyPolicyBottomSheetDialogFragment {
            return PrivacyPolicyBottomSheetDialogFragment().apply {
                arguments = Bundle().apply {
                    putString(ARG_INITIAL_TAB, initialTab.name)
                }
            }
        }
    }
}
