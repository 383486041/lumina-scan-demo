package com.example.lumiscan.ui.activity

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.lumiscan.databinding.ActivityWordEditorBinding
import com.example.lumiscan.ui.dialog.ConfirmDialogs
import com.example.lumiscan.ui.word.compose.WordPaginatedEditorScreen
import com.example.lumiscan.ui.word.viewmodel.WordPaginatedDocumentViewModel

/**
 * Word 在线编辑器 Activity
 * 独立的全屏编辑界面，用于编辑 Word 文档
 */
class WordEditorActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "WordEditorActivity"
        const val EXTRA_DOCUMENT_ID = "extra_document_id"
        const val EXTRA_DOCUMENT_TITLE = "extra_document_title"
        const val EXTRA_FORCE_PARSE = "extra_force_parse"
        const val RESULT_DOCUMENT_MODIFIED = "result_document_modified"

        fun createIntent(context: Context, documentId: String, title: String, forceParse: Boolean = false): Intent {
            return Intent(context, WordEditorActivity::class.java).apply {
                putExtra(EXTRA_DOCUMENT_ID, documentId)
                putExtra(EXTRA_DOCUMENT_TITLE, title)
                putExtra(EXTRA_FORCE_PARSE, forceParse)
            }
        }
    }

    private lateinit var binding: ActivityWordEditorBinding
    private var documentId: String = ""
    private var documentTitle: String = ""
    private var forceParse: Boolean = false
    private var hasDocumentModified = false
    private var viewModel: WordPaginatedDocumentViewModel? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Log.d(TAG, "onCreate")

        // 设置状态栏颜色为白色，图标为深色
        window.statusBarColor = Color.WHITE
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = true

        binding = ActivityWordEditorBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 提取参数
        documentId = intent.getStringExtra(EXTRA_DOCUMENT_ID).orEmpty()
        documentTitle = intent.getStringExtra(EXTRA_DOCUMENT_TITLE).orEmpty()
        forceParse = intent.getBooleanExtra(EXTRA_FORCE_PARSE, false)

        Log.d(TAG, "documentId=$documentId, title=$documentTitle")

        if (documentId.isBlank()) {
            Log.e(TAG, "documentId is blank, finishing activity")
            finish()
            return
        }

        initComposeContent()
        setupBackPressHandler()
    }

    private fun initComposeContent() {
        binding.composeView.setContent {
            MaterialTheme {
                // 获取 ViewModel 引用
                val vm: WordPaginatedDocumentViewModel = viewModel()
                LaunchedEffect(Unit) {
                    viewModel = vm
                }

                WordPaginatedEditorScreen(
                    documentId = documentId,
                    documentTitle = documentTitle.ifBlank { "Word 编辑" },
                    forceParse = forceParse,
                    showTopBar = true,
                    onExitEditor = { handleBackPress() },
                    onSaveSuccess = {
                        hasDocumentModified = true
                        Log.d(TAG, "Document saved successfully, hasDocumentModified=true")
                    }
                )
            }
        }
    }

    private fun setupBackPressHandler() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                handleBackPress()
            }
        })
    }

    private fun handleBackPress() {
        val hasUnsaved = viewModel?.hasUnsavedChanges?.value == true
        Log.d(TAG, "handleBackPress: hasUnsavedChanges=$hasUnsaved")

        if (hasUnsaved) {
            showUnsavedChangesDialog()
        } else {
            finishWithResult()
        }
    }

    private fun showUnsavedChangesDialog() {
        ConfirmDialogs.showSaveChanges(
            context = this,
            onSave = {
                saveDocument()
                finishWithResult()
            },
            onDiscard = {
                finishWithResult()
            }
        )
    }

    private fun saveDocument() {
        Log.d(TAG, "saveDocument: documentId=$documentId")
        viewModel?.saveDocument(documentId)
        hasDocumentModified = true
    }

    private fun finishWithResult() {
        Log.d(TAG, "finishWithResult: hasDocumentModified=$hasDocumentModified")
        setResult(RESULT_OK, Intent().apply {
            putExtra(RESULT_DOCUMENT_MODIFIED, hasDocumentModified)
        })
        finish()
    }
}
