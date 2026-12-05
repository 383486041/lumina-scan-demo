package com.example.lumiscan.data.service

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.poi.xwpf.usermodel.XWPFDocument
import org.mozilla.universalchardet.UniversalDetector
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * TXT 文件转换服务
 * 支持：TXT -> Word / PDF / Images
 */
class TxtConversionService(private val context: Context) {

    companion object {
        private const val TAG = "TxtConversionService"
        private const val UTF16_ZERO_RATIO_THRESHOLD = 0.2
        private const val CONTROL_CHAR_RATIO_THRESHOLD = 0.02
        private val SUPPORTED_CHARSETS = setOf(
            "UTF-8",
            "UTF-16LE",
            "UTF-16BE",
            "GBK",
            "GB18030"
        )
    }

    private enum class DecodeSource {
        Bom,
        Detector,
        Fallback
    }

    private data class CharsetCandidate(
        val charsetName: String,
        val source: DecodeSource
    )

    private data class TxtDecodeResult(
        val content: String,
        val charsetName: String,
        val source: DecodeSource
    )

    private val officeToPdfService by lazy { OfficeToPdfService.getInstance(context) }
    private val officeToImageService by lazy { OfficeToImageService.getInstance(context) }

    /**
     * TXT -> Word
     */
    suspend fun convertToWord(
        txtFile: File,
        outputName: String = txtFile.nameWithoutExtension
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            createWordFromTxt(txtFile, outputName)
        }
    }

    /**
     * TXT -> PDF（先转 Word，再转 PDF）
     */
    suspend fun convertToPdf(
        txtFile: File,
        outputName: String = txtFile.nameWithoutExtension
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val wordFile = createWordFromTxt(txtFile, outputName)
            try {
                officeToPdfService.convertWordToPdf(wordFile, outputName).getOrThrow()
            } finally {
                runCatching { wordFile.delete() }
            }
        }
    }

    /**
     * TXT -> 图片（先转 Word，再转图片）
     */
    suspend fun convertToImages(
        txtFile: File,
        outputName: String = txtFile.nameWithoutExtension
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            val wordFile = createWordFromTxt(txtFile, outputName)
            try {
                officeToImageService.convertWordToImages(wordFile, outputName).getOrThrow()
            } finally {
                runCatching { wordFile.delete() }
            }
        }
    }

    private fun createWordFromTxt(txtFile: File, outputName: String): File {
        if (!txtFile.exists() || txtFile.length() <= 0) {
            throw IllegalArgumentException("TXT file is missing or empty: ${txtFile.absolutePath}")
        }

        val decodeResult = readTextWithDetectedCharset(txtFile)
        val safeName = normalizeFileName(outputName.ifBlank { txtFile.nameWithoutExtension })
        val outputFile = File(context.cacheDir, "${safeName}_${System.currentTimeMillis()}.docx")

        XWPFDocument().use { document ->
            appendTextParagraphs(document, decodeResult.content)
            FileOutputStream(outputFile).use { output ->
                document.write(output)
            }
        }

        Log.d(
            TAG,
            "TXT converted to Word: ${outputFile.absolutePath}, charset=${decodeResult.charsetName}, source=${decodeResult.source}"
        )
        return outputFile
    }

    private fun appendTextParagraphs(document: XWPFDocument, content: String) {
        val normalized = content
            .replace("\r\n", "\n")
            .replace('\r', '\n')

        val lines = normalized.split('\n', ignoreCase = false, limit = Int.MAX_VALUE)
        lines.forEach { line ->
            val paragraph = document.createParagraph()
            if (line.isNotEmpty()) {
                paragraph.createRun().setText(line)
            }
        }
    }

    private fun readTextWithDetectedCharset(file: File): TxtDecodeResult {
        val bytes = file.readBytes()
        val bomResult = decodeByBom(bytes)
        if (bomResult != null) return bomResult

        val detectedRaw = detectCharset(bytes)
        val detectedCharset = normalizeCharsetName(detectedRaw)
        val allowUtf16Fallback = shouldTryUtf16(bytes) || isUtf16DetectorResult(detectedRaw, detectedCharset)
        val candidates = buildCharsetCandidates(detectedCharset, allowUtf16Fallback, bytes)

        var lastError: Throwable? = null
        candidates.forEachIndexed { fallbackIndex, candidate ->
            Log.d(
                TAG,
                "TXT decode try: detectedCharset=$detectedCharset, source=${candidate.source}, candidate=${candidate.charsetName}, fallbackIndex=$fallbackIndex"
            )
            try {
                val decoded = strictDecode(bytes, candidate.charsetName)
                if (!isLikelyText(decoded)) {
                    val invalid = IllegalArgumentException(
                        "Decoded text quality check failed, charset=${candidate.charsetName}"
                    )
                    lastError = invalid
                    Log.w(
                        TAG,
                        "TXT decode rejected by quality check: charset=${candidate.charsetName}, source=${candidate.source}, fallbackIndex=$fallbackIndex"
                    )
                    return@forEachIndexed
                }
                Log.d(
                    TAG,
                    "TXT decode success: charset=${candidate.charsetName}, source=${candidate.source}, fallbackIndex=$fallbackIndex"
                )
                return TxtDecodeResult(
                    content = decoded,
                    charsetName = candidate.charsetName,
                    source = candidate.source
                )
            } catch (error: Exception) {
                lastError = error
                Log.w(
                    TAG,
                    "TXT decode failed: charset=${candidate.charsetName}, source=${candidate.source}, fallbackIndex=$fallbackIndex, error=${error.message}"
                )
            }
        }

        throw TxtEncodingNotSupportedException(
            "Unsupported TXT encoding, detected=$detectedCharset",
            lastError
        )
    }

    private fun decodeByBom(bytes: ByteArray): TxtDecodeResult? {
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            val content = try {
                strictDecode(bytes, "UTF-8", offset = 3)
            } catch (error: Exception) {
                throw TxtEncodingNotSupportedException("UTF-8 BOM decode failed", error)
            }
            return TxtDecodeResult(content = content, charsetName = "UTF-8", source = DecodeSource.Bom)
        }
        if (bytes.size >= 2 &&
            bytes[0] == 0xFE.toByte() &&
            bytes[1] == 0xFF.toByte()
        ) {
            val content = try {
                strictDecode(bytes, "UTF-16BE", offset = 2)
            } catch (error: Exception) {
                throw TxtEncodingNotSupportedException("UTF-16BE BOM decode failed", error)
            }
            return TxtDecodeResult(content = content, charsetName = "UTF-16BE", source = DecodeSource.Bom)
        }
        if (bytes.size >= 2 &&
            bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xFE.toByte()
        ) {
            val content = try {
                strictDecode(bytes, "UTF-16LE", offset = 2)
            } catch (error: Exception) {
                throw TxtEncodingNotSupportedException("UTF-16LE BOM decode failed", error)
            }
            return TxtDecodeResult(content = content, charsetName = "UTF-16LE", source = DecodeSource.Bom)
        }
        return null
    }

    private fun detectCharset(bytes: ByteArray): String? {
        val detector = UniversalDetector(null)
        detector.handleData(bytes, 0, bytes.size)
        detector.dataEnd()
        val detected = detector.detectedCharset
        detector.reset()
        return detected
    }

    private fun normalizeCharsetName(rawName: String?): String? {
        val value = rawName?.trim()?.replace("_", "-")?.uppercase() ?: return null
        return when (value) {
            "UTF8", "UTF-8" -> "UTF-8"
            "UTF16LE", "UTF-16LE" -> "UTF-16LE"
            "UTF16BE", "UTF-16BE" -> "UTF-16BE"
            "GB18030", "GB-18030", "GB2312", "GB-2312", "EUC-CN", "HZ-GB-2312" -> "GB18030"
            "GBK", "CP936", "MS936", "WINDOWS-936", "X-GBK" -> "GBK"
            else -> null
        }
    }

    private fun buildCharsetCandidates(
        detectedCharset: String?,
        allowUtf16Fallback: Boolean,
        bytes: ByteArray
    ): List<CharsetCandidate> {
        val result = mutableListOf<CharsetCandidate>()
        fun add(charsetName: String, source: DecodeSource) {
            if (charsetName !in SUPPORTED_CHARSETS) return
            if (result.any { it.charsetName == charsetName }) return
            result.add(CharsetCandidate(charsetName, source))
        }

        if (detectedCharset != null) {
            add(detectedCharset, DecodeSource.Detector)
        }

        add("UTF-8", DecodeSource.Fallback)
        add("GB18030", DecodeSource.Fallback)
        add("GBK", DecodeSource.Fallback)

        if (allowUtf16Fallback) {
            val utf16Order = resolveUtf16Order(bytes, detectedCharset)
            utf16Order.forEach { charset ->
                add(charset, DecodeSource.Fallback)
            }
        }

        return result
    }

    private fun resolveUtf16Order(bytes: ByteArray, detectedCharset: String?): List<String> {
        if (detectedCharset == "UTF-16LE") return listOf("UTF-16LE", "UTF-16BE")
        if (detectedCharset == "UTF-16BE") return listOf("UTF-16BE", "UTF-16LE")

        var evenZeroCount = 0
        var oddZeroCount = 0
        bytes.forEachIndexed { index, byte ->
            if (byte == 0.toByte()) {
                if (index % 2 == 0) evenZeroCount++ else oddZeroCount++
            }
        }

        return when {
            oddZeroCount > evenZeroCount * 3 / 2 -> listOf("UTF-16LE", "UTF-16BE")
            evenZeroCount > oddZeroCount * 3 / 2 -> listOf("UTF-16BE", "UTF-16LE")
            else -> listOf("UTF-16LE", "UTF-16BE")
        }
    }

    private fun shouldTryUtf16(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        val zeroCount = bytes.count { it == 0.toByte() }
        val ratio = zeroCount.toDouble() / bytes.size.toDouble()
        return ratio >= UTF16_ZERO_RATIO_THRESHOLD
    }

    private fun isUtf16DetectorResult(detectedRaw: String?, normalized: String?): Boolean {
        if (normalized == "UTF-16LE" || normalized == "UTF-16BE") return true
        return detectedRaw?.contains("UTF-16", ignoreCase = true) == true
    }

    private fun strictDecode(bytes: ByteArray, charsetName: String, offset: Int = 0): String {
        val charset = Charset.forName(charsetName)
        val decoder = charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        val decoded = decoder.decode(ByteBuffer.wrap(bytes, offset, bytes.size - offset)).toString()
        return decoded.removePrefix("\uFEFF")
    }

    private fun isLikelyText(content: String): Boolean {
        if (content.isEmpty()) return true
        val invalidControlChars = content.count { ch ->
            (ch < ' ' && ch != '\n' && ch != '\r' && ch != '\t') || ch == '\u007F'
        }
        val ratio = invalidControlChars.toDouble() / content.length.toDouble()
        return ratio <= CONTROL_CHAR_RATIO_THRESHOLD
    }

    private fun normalizeFileName(raw: String): String {
        val cleaned = raw.replace("[^a-zA-Z0-9._-]".toRegex(), "_").trim('_')
        return cleaned.ifBlank { "txt_converted" }
    }
}

class TxtEncodingNotSupportedException(
    message: String,
    cause: Throwable? = null
) : Exception(message, cause)
