package com.example.lumiscan.ui.activity

import android.Manifest
import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import java.io.File

class PdfSignFileHelper(
    private val contentResolver: ContentResolver,
    private val cacheDir: File
) {
    fun getFileName(uri: Uri): String? {
        return queryDisplayName(uri) ?: uri.lastPathSegment
    }

    fun getFileSize(uri: Uri): Long {
        contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (index >= 0 && cursor.moveToFirst()) {
                return cursor.getLong(index)
            }
        }
        return 0L
    }

    fun getFileType(uri: Uri, fileName: String): String {
        val mime = contentResolver.getType(uri).orEmpty()
        return when {
            mime.contains("pdf") || fileName.endsWith(".pdf", true) -> "pdf"
            mime.contains("word") || fileName.endsWith(".docx", true) || fileName.endsWith(".doc", true) -> "word"
            mime.contains("sheet") || fileName.endsWith(".xlsx", true) || fileName.endsWith(".xls", true) -> "excel"
            mime.startsWith("image/") -> "image"
            fileName.endsWith(".txt", true) -> "txt"
            else -> "file"
        }
    }

    fun copyUriToCache(uri: Uri, fileName: String): File? {
        return runCatching {
            val safeName = fileName.ifBlank { "import_${System.currentTimeMillis()}" }
            val target = File(cacheDir, safeName)
            contentResolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
            target
        }.getOrNull()
    }

    private fun queryDisplayName(uri: Uri): String? {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) {
                return cursor.getString(index)
            }
        }
        return null
    }
}

class PdfSignLaunchCoordinator(
    private val activity: AppCompatActivity,
    private val onPdfEdited: (String?, List<String>) -> Unit,
    private val onFileSelected: (Uri, String) -> Unit,
    private val onCameraPhotoReady: (Uri) -> Unit
) {
    lateinit var filePickerLauncher: ActivityResultLauncher<Intent>
        private set
    lateinit var albumPickerLauncher: ActivityResultLauncher<Intent>
        private set
    lateinit var cameraPermissionLauncher: ActivityResultLauncher<String>
        private set

    private var pendingCameraCallback: (() -> Unit)? = null

    fun registerLaunchers() {
        filePickerLauncher = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val uri = result.data?.data ?: return@registerForActivityResult
            onFileSelected(uri, "file")
        }
        albumPickerLauncher = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val uri = result.data?.data ?: return@registerForActivityResult
            onFileSelected(uri, "album")
        }
        cameraPermissionLauncher = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                pendingCameraCallback?.invoke()
            }
            pendingCameraCallback = null
        }
    }

    fun launchCamera() {
        pendingCameraCallback = null
    }

    fun cacheEditedPdf(
        editedPath: String?,
        currentEditingDocumentId: String?,
        currentEditingSourcePath: String?
    ): String? {
        val source = editedPath?.takeIf { it.isNotBlank() } ?: currentEditingSourcePath ?: return null
        val sourceFile = File(source)
        if (!sourceFile.exists() || sourceFile.length() <= 0L) return null
        val documentId = currentEditingDocumentId?.ifBlank { "temp" } ?: "temp"
        val target = editedPdfCacheFileForDocument(documentId)
        target.parentFile?.mkdirs()
        sourceFile.copyTo(target, overwrite = true)
        return target.absolutePath
    }

    fun editedPdfCacheFileForDocument(documentId: String): File {
        return File(activity.cacheDir, "pdf_sign_edited/doc_$documentId.pdf")
    }
}

class PdfSignShareImportCoordinator(
    private val activity: AppCompatActivity,
    private val fileHelper: PdfSignFileHelper,
    private val pdfImportService: Any,
    private val wordImportService: Any,
    private val uploadManager: Any,
    private val documentApi: Any,
    private val isPdfSignMode: () -> Boolean,
    private val importPdfForCurrentMode: (Uri, String) -> Unit,
    private val showLoading: () -> Unit,
    private val hideLoading: () -> Unit
) {
    fun handleIncomingShare(intent: Intent) = Unit
}
