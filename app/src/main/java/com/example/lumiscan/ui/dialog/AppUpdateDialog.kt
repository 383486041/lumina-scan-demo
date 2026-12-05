package com.example.lumiscan.ui.dialog

import android.app.Dialog
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import com.example.lumiscan.R
import com.example.lumiscan.data.remote.dto.AppUpdateDto
import com.example.lumiscan.util.AppStoreHelper
import com.example.lumiscan.util.AppUpdateManager

/**
 * App 版本更新弹窗
 * 支持强制更新和可选更新两种模式
 */
class AppUpdateDialog(
    context: Context,
    private val updateInfo: AppUpdateDto.CheckUpdateResponse
) : Dialog(context, R.style.Theme_Transparent_Dialog) {

    private var onDismissCallback: (() -> Unit)? = null

    init {
        initView()
    }

    private fun initView() {
        setContentView(R.layout.dialog_update_push)

        // 根据是否强制更新设置弹窗行为
        val isForceUpdate = updateInfo.forceUpdate
        setCancelable(!isForceUpdate)
        setCanceledOnTouchOutside(!isForceUpdate)

        // 关闭按钮
        val ivClose = findViewById<View>(R.id.iv_close)
        if (isForceUpdate) {
            ivClose?.visibility = View.GONE
        } else {
            ivClose?.visibility = View.VISIBLE
            ivClose?.setOnClickListener {
                // 保存忽略版本
                AppUpdateManager.saveIgnoredVersion(context, updateInfo.latestVersion)
                dismiss()
            }
        }

        // 版本号
        findViewById<TextView>(R.id.tv_version_name)?.text = "v${updateInfo.latestVersion}"

        // 更新内容
        val updateContent = updateInfo.getFormattedFeatures()
        findViewById<TextView>(R.id.tv_update_content)?.text = updateContent

        // 更新按钮
        findViewById<View>(R.id.btn_update)?.setOnClickListener {
            performUpdate()
        }

        // 设置窗口属性
        window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT
            )
        }
    }

    /**
     * 执行更新操作
     * 优先使用 downloadUrl 下载 APK，否则跳转应用商店
     */
    private fun performUpdate() {
        val downloadUrl = updateInfo.downloadUrl

        if (!downloadUrl.isNullOrEmpty()) {
            // 有下载链接，打开浏览器下载
            try {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(downloadUrl))
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            } catch (e: Exception) {
                Toast.makeText(context, "无法打开下载链接", Toast.LENGTH_SHORT).show()
                // 降级到应用商店
                AppStoreHelper.openStoreUrl(context, updateInfo.storeUrl)
            }
        } else {
            // 没有下载链接，跳转应用商店
            AppStoreHelper.openStoreUrl(context, updateInfo.storeUrl)
        }

        // 非强制更新时关闭弹窗
        if (!updateInfo.forceUpdate) {
            dismiss()
        }
    }

    /**
     * 设置弹窗关闭回调
     */
    fun setOnDismissCallback(callback: () -> Unit): AppUpdateDialog {
        onDismissCallback = callback
        return this
    }

    override fun dismiss() {
        super.dismiss()
        onDismissCallback?.invoke()
    }

    companion object {
        /**
         * 显示更新弹窗
         * @param context Context
         * @param updateInfo 更新信息
         * @param onDismiss 弹窗关闭回调
         */
        fun show(
            context: Context,
            updateInfo: AppUpdateDto.CheckUpdateResponse,
            onDismiss: (() -> Unit)? = null
        ): AppUpdateDialog? {
            val activity = context as? Activity
            if (activity != null && (activity.isFinishing || activity.isDestroyed)) {
                return null
            }
            return AppUpdateDialog(context, updateInfo).apply {
                onDismiss?.let { setOnDismissCallback(it) }
                show()
            }
        }
    }
}
