package com.example.lumiscan.ui.dialog

import android.app.Dialog
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.example.lumiscan.R
import com.example.lumiscan.data.local.WechatImportState

/**
 * 微信导入引导弹窗
 * 引导用户从微信分享文件到本应用
 *
 * 支持两种模式：
 * 1. 导入到文件夹：从 FolderDetailActivity 打开，传入 folderId 和 folderName
 * 2. 导入转换：从 DocumentConvertActivity 打开，不传入文件夹信息
 */
class WechatImportGuideDialog : BottomSheetDialogFragment() {

    companion object {
        const val TAG = "WechatImportGuideDialog"
        private const val WECHAT_PACKAGE_NAME = "com.tencent.mm"
        private const val ARG_FOLDER_ID = "arg_folder_id"
        private const val ARG_FOLDER_NAME = "arg_folder_name"
        private const val ARG_HINT_TEXT = "arg_hint_text"

        /**
         * 创建实例（导入转换模式）
         */
        fun newInstance(): WechatImportGuideDialog {
            return WechatImportGuideDialog()
        }

        fun newInstance(hintText: String): WechatImportGuideDialog {
            return WechatImportGuideDialog().apply {
                arguments = Bundle().apply {
                    putString(ARG_HINT_TEXT, hintText)
                }
            }
        }

        /**
         * 创建实例（导入到文件夹模式）
         * @param folderId 文件夹ID
         * @param folderName 文件夹名称
         */
        fun newInstance(folderId: String?, folderName: String?): WechatImportGuideDialog {
            return WechatImportGuideDialog().apply {
                arguments = Bundle().apply {
                    putString(ARG_FOLDER_ID, folderId)
                    putString(ARG_FOLDER_NAME, folderName)
                }
            }
        }
    }

    private var folderId: String? = null
    private var folderName: String? = null
    private var hintText: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 获取参数
        arguments?.let { args ->
            folderId = args.getString(ARG_FOLDER_ID)
            folderName = args.getString(ARG_FOLDER_NAME)
            hintText = args.getString(ARG_HINT_TEXT)
        }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val dialog = super.onCreateDialog(savedInstanceState) as BottomSheetDialog
        dialog.setOnShowListener {
            val bottomSheet = dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            bottomSheet?.setBackgroundResource(android.R.color.transparent)
            bottomSheet?.let { sheet ->
                val behavior = BottomSheetBehavior.from(sheet)
                behavior.skipCollapsed = true
                behavior.state = BottomSheetBehavior.STATE_EXPANDED
            }
        }
        return dialog
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.dialog_wechat_import_guide, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val btnCancel = view.findViewById<Button>(R.id.btn_cancel)
        val btnOpenWechat = view.findViewById<Button>(R.id.btn_open_wechat)
        val tvHint = view.findViewById<TextView>(R.id.tv_import_hint)

        if (!hintText.isNullOrBlank()) {
            tvHint.text = hintText
        }

        btnCancel.setOnClickListener {
            dismiss()
        }

        btnOpenWechat.setOnClickListener {
            openWechat()
            dismiss()
        }

        // 处理底部导航栏内边距
        ViewCompat.setOnApplyWindowInsetsListener(view) { v, windowInsets ->
            val navigationBarInsets = windowInsets.getInsets(WindowInsetsCompat.Type.navigationBars())
            v.updatePadding(bottom = navigationBarInsets.bottom)
            windowInsets
        }
        ViewCompat.requestApplyInsets(view)
    }

    /**
     * 打开微信
     */
    private fun openWechat() {
        val context = context ?: return

        // 如果是从文件夹详情页面打开的，设置待导入的文件夹状态
        if (folderId != null) {
            WechatImportState.setPendingFolder(folderId, folderName)
            android.util.Log.d(TAG, "设置待导入文件夹: folderId=$folderId, folderName=$folderName")
        } else {
            // 如果是从转换页面打开的，清除之前可能存在的状态
            WechatImportState.clearPendingFolder()
        }

        try {
            val intent = context.packageManager.getLaunchIntentForPackage(WECHAT_PACKAGE_NAME)
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(intent)
            } else {
                Toast.makeText(context, "未安装微信", Toast.LENGTH_SHORT).show()
                // 打开失败，清除状态
                WechatImportState.clearPendingFolder()
            }
        } catch (e: Exception) {
            Toast.makeText(context, "无法打开微信", Toast.LENGTH_SHORT).show()
            // 打开失败，清除状态
            WechatImportState.clearPendingFolder()
        }
    }
}
