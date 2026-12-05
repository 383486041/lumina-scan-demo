package com.example.lumiscan.ui.dialog

import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.ProgressBar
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

/**
 * 翻译结果弹窗
 */
class TranslationResultDialog : BottomSheetDialogFragment() {

    companion object {
        const val TAG = "TranslationResultDialog"
        private const val ARG_ORIGINAL_TEXT = "original_text"
        private const val ARG_TRANSLATED_TEXT = "translated_text"
        private const val ARG_DIRECTION_LABEL = "direction_label"

        /**
         * 创建显示翻译结果的弹窗
         */
        fun newInstance(
            originalText: String,
            translatedText: String,
            directionLabel: String
        ): TranslationResultDialog {
            return TranslationResultDialog().apply {
                arguments = Bundle().apply {
                    putString(ARG_ORIGINAL_TEXT, originalText)
                    putString(ARG_TRANSLATED_TEXT, translatedText)
                    putString(ARG_DIRECTION_LABEL, directionLabel)
                }
            }
        }

        /**
         * 创建加载中状态的弹窗
         */
        fun newInstanceLoading(): TranslationResultDialog {
            return TranslationResultDialog()
        }
    }

    private var originalText: String = ""
    private var translatedText: String = ""
    private var directionLabel: String = ""
    private var isLoading: Boolean = true

    // Views
    private lateinit var tvTitle: TextView
    private lateinit var ivClose: ImageView
    private lateinit var layoutContent: View
    private lateinit var progressBar: ProgressBar
    private lateinit var tvOriginalLabel: TextView
    private lateinit var tvOriginal: TextView
    private lateinit var tvTranslatedLabel: TextView
    private lateinit var tvTranslated: TextView
    private lateinit var btnCopy: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        arguments?.let {
            originalText = it.getString(ARG_ORIGINAL_TEXT, "")
            translatedText = it.getString(ARG_TRANSLATED_TEXT, "")
            directionLabel = it.getString(ARG_DIRECTION_LABEL, "")
            isLoading = originalText.isEmpty() && translatedText.isEmpty()
        }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val dialog = super.onCreateDialog(savedInstanceState) as BottomSheetDialog
        dialog.setOnShowListener {
            val bottomSheet = dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            bottomSheet?.setBackgroundResource(android.R.color.transparent)
            bottomSheet?.let { sheet ->
                val targetHeight = (resources.displayMetrics.heightPixels * 0.8f).toInt()
                sheet.layoutParams = sheet.layoutParams.apply {
                    height = targetHeight
                }
                val behavior = BottomSheetBehavior.from(sheet)
                behavior.skipCollapsed = true
                behavior.peekHeight = targetHeight
                behavior.isDraggable = false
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
        return inflater.inflate(R.layout.dialog_translation_result, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        initViews(view)
        setupListeners()
        updateUI()
        setupWindowInsets(view)
    }

    private fun initViews(view: View) {
        tvTitle = view.findViewById(R.id.tv_title)
        ivClose = view.findViewById(R.id.iv_close)
        layoutContent = view.findViewById(R.id.layout_content)
        progressBar = view.findViewById(R.id.progress_bar)
        tvOriginalLabel = view.findViewById(R.id.tv_original_label)
        tvOriginal = view.findViewById(R.id.tv_original)
        tvTranslatedLabel = view.findViewById(R.id.tv_translated_label)
        tvTranslated = view.findViewById(R.id.tv_translated)
        btnCopy = view.findViewById(R.id.btn_copy)
    }

    private fun setupListeners() {
        ivClose.setOnClickListener { dismiss() }
        btnCopy.setOnClickListener { copyTranslatedText() }
    }

    private fun updateUI() {
        if (isLoading) {
            progressBar.isVisible = true
            layoutContent.isVisible = false
            tvTitle.text = "正在翻译..."
        } else {
            progressBar.isVisible = false
            layoutContent.isVisible = true
            tvTitle.text = "翻译结果"

            // 根据方向设置标签
            if (directionLabel.contains("中") && directionLabel.contains("英")) {
                if (directionLabel.startsWith("中")) {
                    tvOriginalLabel.text = "原文（中文）"
                    tvTranslatedLabel.text = "译文（英文）"
                } else {
                    tvOriginalLabel.text = "原文（英文）"
                    tvTranslatedLabel.text = "译文（中文）"
                }
            } else {
                tvOriginalLabel.text = "原文"
                tvTranslatedLabel.text = "译文"
            }

            tvOriginal.text = originalText
            tvTranslated.text = translatedText
        }
    }

    /**
     * 更新翻译结果
     */
    fun updateResult(original: String, translated: String, direction: String) {
        originalText = original
        translatedText = translated
        directionLabel = direction
        isLoading = false
        if (isAdded) {
            updateUI()
        }
    }

    /**
     * 显示错误状态
     */
    fun showError(message: String) {
        isLoading = false
        if (isAdded) {
            progressBar.isVisible = false
            layoutContent.isVisible = true
            tvTitle.text = "翻译失败"
            tvOriginalLabel.text = "错误信息"
            tvOriginal.text = message
            tvTranslatedLabel.isVisible = false
            tvTranslated.isVisible = false
            btnCopy.isVisible = false
        }
    }

    private fun copyTranslatedText() {
        val clipboard = context?.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("translated", translatedText))
        Toast.makeText(context, "已复制译文", Toast.LENGTH_SHORT).show()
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
}
