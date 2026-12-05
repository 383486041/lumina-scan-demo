package com.example.lumiscan.ui.activity

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import com.example.lumiscan.R
import com.example.lumiscan.core.AppLinks

class PrivacySettingsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_privacy_settings)
        initViews()
    }

    private fun initViews() {
        // 返回按钮
        findViewById<ImageView>(R.id.ivBack).setOnClickListener { finish() }

        // 用户协议
        findViewById<LinearLayout>(R.id.llUserTerms).setOnClickListener {
            WebBrowserActivity.start(this, AppLinks.USER_TERMS_URL, "用户协议")
        }

        // 隐私政策
        findViewById<LinearLayout>(R.id.llPrivacyPolicy).setOnClickListener {
            WebBrowserActivity.start(this, AppLinks.PRIVACY_POLICY_URL, "隐私政策")
        }

        // 付款服务协议
        findViewById<LinearLayout>(R.id.llPaymentAgreement).setOnClickListener {
            WebBrowserActivity.start(this, AppLinks.PAYMENT_AGREEMENT_URL, "付款服务协议")
        }

        // 已收集个人信息清单
        findViewById<LinearLayout>(R.id.llCollectedInfo).setOnClickListener {
            WebBrowserActivity.start(this, AppLinks.COLLECTED_INFO_LIST_URL, "已收集个人信息清单")
        }

        // 第三方共享个人信息清单
        findViewById<LinearLayout>(R.id.llSharedInfo).setOnClickListener {
            WebBrowserActivity.start(this, AppLinks.SHARED_INFO_LIST_URL, "第三方共享个人信息清单")
        }

        // 儿童隐私声明
        findViewById<LinearLayout>(R.id.llChildrenPrivacy).setOnClickListener {
            WebBrowserActivity.start(this, AppLinks.CHILDREN_PRIVACY_URL, "儿童隐私声明")
        }
    }

    companion object {
        fun start(context: Context) {
            context.startActivity(Intent(context, PrivacySettingsActivity::class.java))
        }
    }
}
