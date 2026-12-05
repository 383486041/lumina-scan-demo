package com.example.lumiscan.ui.activity

import android.os.Bundle
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.example.lumiscan.BuildConfig
import com.example.lumiscan.R
import com.example.lumiscan.ui.dialog.PrivacyPolicyBottomSheetDialogFragment

/**
 * 关于我们页面
 */
class AboutActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_about)

        initViews()
    }

    private fun initViews() {
        // 返回按钮
        findViewById<ImageView>(R.id.ivBack).setOnClickListener { finish() }

        // 版本号
        val tvVersion = findViewById<TextView>(R.id.tvVersion)
        tvVersion.text = BuildConfig.VERSION_NAME

        // 用户协议点击 - 弹出弹窗并选中用户协议Tab
        findViewById<TextView>(R.id.tvUserAgreement).setOnClickListener {
            showTermsDialog(PrivacyPolicyBottomSheetDialogFragment.TabType.USER_TERMS)
        }

        // 隐私政策点击 - 弹出弹窗并选中隐私政策Tab
        findViewById<TextView>(R.id.tvPrivacyPolicy).setOnClickListener {
            showTermsDialog(PrivacyPolicyBottomSheetDialogFragment.TabType.PRIVACY_POLICY)
        }
    }

    private fun showTermsDialog(tabType: PrivacyPolicyBottomSheetDialogFragment.TabType) {
        PrivacyPolicyBottomSheetDialogFragment.newInstance(tabType)
            .show(supportFragmentManager, PrivacyPolicyBottomSheetDialogFragment.TAG)
    }
}
