package com.example.lumiscan.ui.dialog

import android.app.Dialog
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.example.lumiscan.R
import com.example.lumiscan.data.local.SessionManager
import java.io.File

/**
 * 导入文件预览弹窗
 * 显示导入文件信息和将要转换后的文件信息
 */
class ImportPreviewDialog : BottomSheetDialogFragment() {

    companion object {
        const val TAG = "ImportPreviewDialog"

        private const val ARG_FILE_URI = "file_uri"
        private const val ARG_FILE_NAME = "file_name"
        private const val ARG_FILE_SIZE = "file_size"
        private const val ARG_FILE_TYPE = "file_type"
        private const val ARG_TARGET_FORMAT = "target_format"

        /**
         * 创建预览弹窗实例
         * @param fileUri 文件URI
         * @param fileName 文件名
         * @param fileSize 文件大小(字节)
         * @param fileType 文件类型 (image/word/excel/pdf/txt)
         * @param targetFormat 目标格式 (pdf/word/excel/picture)
         */
        fun newInstance(
            fileUri: Uri,
            fileName: String,
            fileSize: Long,
            fileType: String,
            targetFormat: String
        ): ImportPreviewDialog {
            return ImportPreviewDialog().apply {
                arguments = Bundle().apply {
                    putString(ARG_FILE_URI, fileUri.toString())
                    putString(ARG_FILE_NAME, fileName)
                    putLong(ARG_FILE_SIZE, fileSize)
                    putString(ARG_FILE_TYPE, fileType)
                    putString(ARG_TARGET_FORMAT, targetFormat)
                }
            }
        }
    }

    // 文件信息
    private var fileUri: Uri? = null
    private var fileName: String = ""
    private var fileSize: Long = 0
    private var fileType: String = "image"
    private var targetFormat: String = "pdf"

    // 回调
    private var onConvertClickListener: ((Uri, String) -> Unit)? = null

    // Views
    private lateinit var ivClose: ImageView
    private lateinit var ivSourceIcon: ImageView
    private lateinit var tvSourceName: TextView
    private lateinit var tvSourceInfo: TextView
    private lateinit var ivTargetIcon: ImageView
    private lateinit var tvTargetName: TextView
    private lateinit var tvTargetInfo: TextView
    private lateinit var tvVipBadge: TextView
    private lateinit var tvConvertHint: TextView
    private lateinit var btnCancel: Button
    private lateinit var btnConvert: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        arguments?.let {
            fileUri = it.getString(ARG_FILE_URI)?.let { uri -> Uri.parse(uri) }
            fileName = it.getString(ARG_FILE_NAME, "")
            fileSize = it.getLong(ARG_FILE_SIZE, 0)
            fileType = it.getString(ARG_FILE_TYPE, "image")
            targetFormat = it.getString(ARG_TARGET_FORMAT, "pdf")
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
        return inflater.inflate(R.layout.dialog_import_preview, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        initViews(view)
        setupListeners()
        updateUI()
        setupWindowInsets(view)
    }

    private fun initViews(view: View) {
        ivClose = view.findViewById(R.id.iv_close)
        ivSourceIcon = view.findViewById(R.id.iv_source_icon)
        tvSourceName = view.findViewById(R.id.tv_source_name)
        tvSourceInfo = view.findViewById(R.id.tv_source_info)
        ivTargetIcon = view.findViewById(R.id.iv_target_icon)
        tvTargetName = view.findViewById(R.id.tv_target_name)
        tvTargetInfo = view.findViewById(R.id.tv_target_info)
        tvVipBadge = view.findViewById(R.id.tv_vip_badge)
        tvConvertHint = view.findViewById(R.id.tv_convert_hint)
        btnCancel = view.findViewById(R.id.btn_cancel)
        btnConvert = view.findViewById(R.id.btn_convert)
    }

    private fun setupListeners() {
        ivClose.setOnClickListener { dismiss() }
        btnCancel.setOnClickListener { dismiss() }
        btnConvert.setOnClickListener { onConvertClick() }
    }

    private fun updateUI() {
        // 设置源文件信息
        tvSourceName.text = fileName
        tvSourceInfo.text = "${getFileTypeLabel(fileType)} · ${formatFileSize(fileSize)}"
        ivSourceIcon.setImageResource(getSourceFileIcon(fileType))

        // 设置目标文件信息
        val targetFileName = getTargetFileName(fileName, targetFormat)
        tvTargetName.text = targetFileName
        tvTargetInfo.text = "${getTargetFormatLabel(targetFormat)} · 预计大小待定"
        ivTargetIcon.setImageResource(getTargetFileIcon(targetFormat))

        // VIP标识
        val vipLevel = context?.let { SessionManager.getUserVipLevel(it) } ?: 0
        tvVipBadge.isVisible = vipLevel <= 0
    }

    private fun setupWindowInsets(view: View) {
        val contentContainer = view.findViewById<View>(R.id.content_container)
        val originalPaddingBottom = contentContainer.paddingBottom

        ViewCompat.setOnApplyWindowInsetsListener(view) { _, windowInsets ->
            val navigationBarInsets = windowInsets.getInsets(WindowInsetsCompat.Type.navigationBars())
            contentContainer.updatePadding(bottom = originalPaddingBottom + navigationBarInsets.bottom)
            windowInsets
        }
        ViewCompat.requestApplyInsets(view)
    }

    private fun onConvertClick() {
        val uri = fileUri
        if (uri == null) {
            Toast.makeText(context, "文件无效", Toast.LENGTH_SHORT).show()
            return
        }

        // 检查VIP状态
        val vipLevel = context?.let { SessionManager.getUserVipLevel(it) } ?: 0
        if (vipLevel <= 0) {
            // 显示VIP升级弹窗
            VipUpgradeDialog.newInstance()
                .show(parentFragmentManager, VipUpgradeDialog.TAG)
            return
        }

        // 调用转换回调
        onConvertClickListener?.invoke(uri, targetFormat)
        dismiss()
    }

    /**
     * 设置转换点击回调
     */
    fun setOnConvertClickListener(listener: (Uri, String) -> Unit) {
        onConvertClickListener = listener
    }

    // 工具方法

    private fun getFileTypeLabel(type: String): String {
        return when (type.lowercase()) {
            "image", "jpg", "jpeg", "png", "webp", "gif", "bmp" -> "图片文件"
            "pdf" -> "PDF文件"
            "word", "doc", "docx" -> "Word文档"
            "excel", "xls", "xlsx" -> "Excel表格"
            "txt" -> "TXT文本文档"
            else -> "文档文件"
        }
    }

    private fun getTargetFormatLabel(format: String): String {
        return when (format.lowercase()) {
            "pdf" -> "PDF文件"
            "word" -> "Word文档"
            "excel" -> "Excel表格"
            "picture" -> "图片文件"
            else -> "文档文件"
        }
    }

    private fun getSourceFileIcon(type: String): Int {
        return when (type.lowercase()) {
            "image", "jpg", "jpeg", "png", "webp", "gif", "bmp" -> R.drawable.ic_image
            "pdf" -> R.drawable.ic_pdf
            "word", "doc", "docx" -> R.drawable.ic_word
            "excel", "xls", "xlsx" -> R.drawable.excel_placeholder
            "txt" -> R.drawable.ic_txt
            else -> R.drawable.document_iron
        }
    }

    private fun getTargetFileIcon(format: String): Int {
        return when (format.lowercase()) {
            "pdf" -> R.drawable.ic_pdf
            "word" -> R.drawable.ic_word
            "excel" -> R.drawable.excel_placeholder
            "picture" -> R.drawable.ic_image
            else -> R.drawable.document_iron
        }
    }

    private fun getTargetFileName(originalName: String, format: String): String {
        val baseName = originalName.substringBeforeLast(".")
        val extension = when (format.lowercase()) {
            "pdf" -> ".pdf"
            "word" -> ".docx"
            "excel" -> ".xlsx"
            "picture" -> ".jpg"
            else -> ".pdf"
        }
        return "$baseName$extension"
    }

    private fun formatFileSize(bytes: Long): String {
        return when {
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> String.format("%.1f KB", bytes / 1024.0)
            bytes < 1024 * 1024 * 1024 -> String.format("%.1f MB", bytes / (1024.0 * 1024))
            else -> String.format("%.1f GB", bytes / (1024.0 * 1024 * 1024))
        }
    }
}
