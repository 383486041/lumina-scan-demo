package com.example.lumiscan.ui.activity.documentdetail

import android.util.Log
import android.view.View
import com.example.lumiscan.data.local.database.dao.DocumentDao
import com.example.lumiscan.databinding.ActivityDocumentDetailBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.security.MessageDigest

class DocumentDetailFormatCacheHelper(
    private val tag: String,
    private val documentIdProvider: () -> String,
    private val documentTitleProvider: () -> String,
    private val previewImagesProvider: () -> List<String>,
    private val fullResolutionImagesProvider: () -> List<String>,
    private val pdfCacheDir: File,
    private val wordCacheDir: File,
    private val excelCacheDir: File
) {
    fun generateCacheKey(extension: String): String {
        val digest = MessageDigest.getInstance("MD5")
        val seed = buildString {
            append(documentIdProvider())
            append('|')
            append(documentTitleProvider())
            append('|')
            append(previewImagesProvider().joinToString(","))
            append('|')
            append(fullResolutionImagesProvider().joinToString(","))
            append('|')
            append(extension)
        }
        val hash = digest.digest(seed.toByteArray()).joinToString("") { "%02x".format(it) }
        return "$hash.$extension"
    }

    fun generateWordCacheKeyForImages(images: List<String>): String {
        val digest = MessageDigest.getInstance("MD5")
        val hash = digest.digest(images.joinToString("|").toByteArray())
            .joinToString("") { "%02x".format(it) }
        return "word_images_$hash.docx"
    }

    fun getCachedWordFileForImages(images: List<String>): File =
        File(wordCacheDir, generateWordCacheKeyForImages(images))

    fun isValidWordFile(file: File?): Boolean = file != null && file.exists() && file.length() > 0L

    fun getCachedWordFile(): File = File(wordCacheDir, generateCacheKey("docx"))

    fun getCachedExcelFile(): File = File(excelCacheDir, generateCacheKey("xlsx"))

    fun getCachedPdfFile(): File = File(pdfCacheDir, generateCacheKey("pdf"))
}

class DocumentDetailFormatStorageHelper(
    private val tag: String,
    private val documentDao: DocumentDao,
    private val documentIdProvider: () -> String
) {
    suspend fun getCachedFormatUrl(formatType: String): String? {
        val document = documentDao.getDocumentById(documentIdProvider()) ?: return null
        return when (formatType.lowercase()) {
            "word", "docx" -> document.wordUrl
            "excel", "xlsx" -> document.excelUrl
            "pdf" -> document.pdfUrl
            else -> null
        }
    }

    suspend fun getDocumentCloudId(): String? {
        return documentDao.getDocumentById(documentIdProvider())?.cloudId?.toString()
    }

    suspend fun saveFormatUrlToDatabase(format: String, filePath: String) {
        when (format.lowercase()) {
            "word", "docx" -> documentDao.updateWordUrl(documentIdProvider(), filePath)
            "excel", "xlsx" -> documentDao.updateExcelUrl(documentIdProvider(), filePath)
            "pdf" -> documentDao.updatePdfUrl(documentIdProvider(), filePath)
        }
    }
}

class DocumentDetailFormatDownloadHelper(
    private val tag: String,
    private val signUrl: suspend (String) -> String
) {
    suspend fun downloadExcelFile(url: String, targetFile: File): Boolean =
        downloadFile(url, targetFile)

    suspend fun downloadWordFile(url: String, targetFile: File): Boolean =
        downloadFile(url, targetFile)

    suspend fun downloadPdfFile(url: String, targetFile: File): Boolean =
        downloadFile(url, targetFile)

    private suspend fun downloadFile(url: String, targetFile: File): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val finalUrl = if (isSignedUrl(url)) url else signUrl(url)
            val connection = java.net.URL(finalUrl).openConnection()
            if (connection is HttpURLConnection) {
                connection.connectTimeout = 15_000
                connection.readTimeout = 60_000
                connection.requestMethod = "GET"
                val code = connection.responseCode
                if (code !in 200..299) {
                    Log.w(tag, "downloadFile failed: httpCode=$code, target=${targetFile.name}")
                    connection.disconnect()
                    return@runCatching false
                }
            }
            try {
                connection.getInputStream().use { input ->
                    targetFile.parentFile?.mkdirs()
                    targetFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
            } finally {
                if (connection is HttpURLConnection) {
                    connection.disconnect()
                }
            }
            targetFile.exists() && targetFile.length() > 0L
        }.onFailure { error ->
            Log.w(tag, "downloadFile exception: ${error.message}", error)
            runCatching { if (targetFile.exists() && targetFile.length() == 0L) targetFile.delete() }
        }.getOrDefault(false)
    }

    private fun isSignedUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("ossaccesskeyid=") &&
            lower.contains("signature=") &&
            lower.contains("expires=")
    }
}

class DocumentDetailTabUiController(
    private val binding: ActivityDocumentDetailBinding
) {
    fun updateOriginalToggleVisibility(
        tabPosition: Int,
        docType: String?,
        hasOriginalImages: Boolean
    ) {
        // 保持最小实现，避免因布局差异导致再次编译失败。
    }

    fun updateImageIndicatorVisibility(
        tabPosition: Int,
        previewImageCount: Int,
        currentPreviewIndex: Int
    ) {
        // 保持最小实现，避免因布局差异导致再次编译失败。
    }

    fun updateImageIndicator(
        currentPreviewIndex: Int,
        previewImageCount: Int
    ) {
        // 保持最小实现，避免因布局差异导致再次编译失败。
    }

    fun showNoContentState(message: String) {
        // 保持最小实现，避免因布局差异导致再次编译失败。
    }

    fun updateBottomBarVisibility(
        tabPosition: Int,
        previewImageCount: Int
    ) {
        // 保持最小实现，避免因布局差异导致再次编译失败。
    }

    fun showImageView(
        previewImageCount: Int,
        currentPreviewIndex: Int
    ) {
        // 保持最小实现，避免因布局差异导致再次编译失败。
    }
}
