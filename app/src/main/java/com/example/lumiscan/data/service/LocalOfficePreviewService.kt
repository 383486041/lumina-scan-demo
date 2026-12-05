package com.example.lumiscan.data.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.poi.hwpf.HWPFDocument
import org.apache.poi.hwpf.converter.WordToHtmlConverter
import org.apache.poi.hwpf.converter.PicturesManager
import org.apache.poi.hwpf.usermodel.Picture
import org.apache.poi.openxml4j.exceptions.OLE2NotOfficeXmlFileException
import org.apache.poi.xwpf.usermodel.ParagraphAlignment
import org.apache.poi.xwpf.usermodel.UnderlinePatterns
import org.apache.poi.xwpf.usermodel.XWPFDocument
import org.apache.poi.xwpf.usermodel.IBodyElement
import org.apache.poi.xwpf.usermodel.XWPFParagraph
import org.apache.poi.xwpf.usermodel.XWPFPicture
import org.apache.poi.xwpf.usermodel.XWPFPictureData
import org.apache.poi.xwpf.usermodel.XWPFRun
import org.apache.poi.xwpf.usermodel.XWPFTable
import org.apache.poi.xssf.usermodel.XSSFCellStyle
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.apache.poi.ss.usermodel.HorizontalAlignment
import org.apache.poi.ss.util.CellRangeAddress
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.StringWriter
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

/**
 * 本地Office文件预览服务
 * 使用Apache POI将Word/Excel转换为HTML以便在WebView中本地预览
 *
 * Word预览特点：
 * - A4纸张布局，模拟真实Office Word界面
 * - 支持段落格式（对齐、缩进、间距）
 * - 支持字体样式（加粗、斜体、下划线、颜色、大小）
 * - 支持图片嵌入
 * - 支持表格
 *
 * Excel预览特点：
 * - 完整表格结构
 * - 单元格样式（背景色、边框、对齐）
 * - 合并单元格支持
 * - 多工作表切换
 */
class LocalOfficePreviewService(private val context: Context) {

    companion object {
        private const val TAG = "LocalOfficePreview"
        private const val DEBUG_EXPORT_WORD_JSON = true

        // A4纸张尺寸 (mm) - 用于模拟Word布局
        private const val A4_WIDTH_MM = 210
        private const val A4_HEIGHT_MM = 297
        private const val A4_MARGIN_MM = 25.4 // 约1英寸边距

        // EMU (English Metric Units) 转换常量
        private const val EMU_PER_POINT = 12700.0  // 1 point = 12700 EMU
        private const val EMU_PER_CM = 360000.0    // 1 cm = 360000 EMU

        // 流式显示用的分隔符，用于分隔文本内容和浮动图片HTML
        const val FLOATING_IMAGES_SEPARATOR = "<!--FLOATING_IMAGES_SEPARATOR-->"
    }

    /**
     * 浮动图片信息
     * 用于存储印章等浮动定位的图片
     */
    private data class FloatingImage(
        val base64Data: String,      // Base64编码的图片数据
        val mimeType: String,        // MIME类型
        val widthPt: Double,         // 宽度（点）
        val heightPt: Double,        // 高度（点）
        val posXPt: Double,          // X位置（点）
        val posYPt: Double,          // Y位置（点）
        val behindDoc: Boolean,      // 是否在文字下方
        val relativeHeight: Long,    // 相对层级高度
        val relativeFromH: String,   // 水平定位相对于: page, margin, column, character
        val relativeFromV: String,   // 垂直定位相对于: page, margin, paragraph, line
        val paragraphIndex: Int,     // 所在段落索引（用于估算位置）
        val totalParagraphs: Int     // 总段落数
    )

    private data class TabState(var index: Int = 0)

    /**
     * 将Word文档转换为A4纸布局的HTML字符串
     * 模拟Microsoft Word的显示效果，支持自动分页
     */
    suspend fun convertWordToHtml(wordFile: File): Result<String> = withContext(Dispatchers.IO) {
        try {
            if (!wordFile.exists()) {
                return@withContext Result.failure(Exception("Word文件不存在"))
            }

            // 尝试修复可能损坏的Word文件（仅针对docx）
            val fileToOpen = try {
                repairWordFileIfNeeded(wordFile)
            } catch (e: Exception) {
                Log.w(TAG, "修复Word文件失败，使用原文件: ${e.message}")
                wordFile
            }

            if (isOle2WordFile(fileToOpen)) {
                return@withContext convertDocToHtml(fileToOpen)
            }

            FileInputStream(fileToOpen).use { fis ->
                val document = try {
                    XWPFDocument(fis)
                } catch (e: OLE2NotOfficeXmlFileException) {
                    Log.w(TAG, "检测到DOC格式，改用HWPF解析")
                    return@withContext convertDocToHtml(fileToOpen)
                }
                val htmlBuilder = StringBuilder()

                // 收集所有浮动图片（印章等）
                val floatingImages = mutableListOf<FloatingImage>()

                // HTML头部 - A4纸张布局样式
                htmlBuilder.append(generateWordHtmlHead())

                // 文档容器开始
                htmlBuilder.append("<div class=\"document-container\" id=\"doc-container\">\n")
                htmlBuilder.append("<div class=\"page\" id=\"page-1\">\n")

                // 浮动图片容器（用于渲染印章等浮动元素）
                htmlBuilder.append("<div class=\"floating-images-container\">\n")
                val floatingImagesPlaceholder = htmlBuilder.length // 记录位置，稍后插入
                htmlBuilder.append("</div>\n")

                htmlBuilder.append("<div class=\"page-content\">\n")

                // 按文档元素顺序遍历（段落和表格混合）
                val bodyElements = document.bodyElements
                val totalParagraphs = document.paragraphs.size
                var paragraphIndex = 0
                var leadingBlankCount = 0
                var hasSeenContent = false

                for (element in bodyElements) {
                    when (element) {
                        is XWPFParagraph -> {
                            val isBlank = isParagraphEffectivelyBlank(element)
                            val shouldSkip = !hasSeenContent && isBlank && leadingBlankCount >= 1
                            if (!hasSeenContent && isBlank) {
                                leadingBlankCount++
                            } else if (!isBlank) {
                                hasSeenContent = true
                            }
                            if (shouldSkip) {
                                paragraphIndex++
                                continue
                            }
                            // 检测段落前的分页符（段落属性中的pageBreak）
                            if (element.isPageBreak) {
                                htmlBuilder.append("<div class=\"page-break\" data-type=\"paragraph\"></div>\n")
                                Log.d(TAG, "检测到段落级分页符，段落索引: $paragraphIndex")
                            }

                            // 检测段落内Run中的分页符
                            val hasRunPageBreak = hasPageBreakInRuns(element)
                            if (hasRunPageBreak) {
                                htmlBuilder.append("<div class=\"page-break\" data-type=\"run\"></div>\n")
                                Log.d(TAG, "检测到Run级分页符，段落索引: $paragraphIndex")
                            }

                            // 提取段落中的浮动图片，传入段落索引信息
                            extractFloatingImagesFromParagraph(
                                element, document, floatingImages,
                                paragraphIndex, totalParagraphs
                            )
                            val paragraphHtml = convertParagraphToHtml(element, document)
                            htmlBuilder.append(paragraphHtml)
                            paragraphIndex++
                        }
                        is XWPFTable -> {
                            val tableHtml = convertTableToHtml(element)
                            htmlBuilder.append(tableHtml)
                        }
                    }
                }

                // 文档容器结束
                htmlBuilder.append("</div>\n") // .page-content
                htmlBuilder.append("</div>\n") // .page
                htmlBuilder.append("</div>\n") // .document-container

                // 在占位符位置插入浮动图片HTML
                if (floatingImages.isNotEmpty()) {
                    val floatingHtml = StringBuilder()
                    for (img in floatingImages) {
                        floatingHtml.append(renderFloatingImage(img))
                    }
                    htmlBuilder.insert(floatingImagesPlaceholder, floatingHtml.toString())
                    Log.d(TAG, "渲染了 ${floatingImages.size} 个浮动图片（印章等）")
                }

                // 添加分页JavaScript
                htmlBuilder.append(generatePaginationScript())

                // HTML尾部
                htmlBuilder.append("</body>\n</html>")

                if (DEBUG_EXPORT_WORD_JSON) {
                    saveWordDebugJson(document, fileToOpen, floatingImages)
                }

                document.close()

                Log.d(TAG, "Word转HTML成功（A4布局），文档包含 ${document.paragraphs.size} 个段落，${document.tables.size} 个表格")
                Result.success(htmlBuilder.toString())
            }
        } catch (e: Exception) {
            Log.e(TAG, "Word转HTML失败", e)
            Result.failure(e)
        }
    }

    /**
     * 将单页Word文档转换为HTML内容片段（用于流式显示）
     * 不包含完整的HTML文档结构，只返回页面内容，可直接注入到WebView占位符中
     *
     * @param wordFile 单页Word文件
     * @return HTML内容片段（格式：文本内容 + FLOATING_IMAGES_SEPARATOR + 浮动图片HTML）
     */
    suspend fun convertWordPageToHtml(wordFile: File): Result<String> = withContext(Dispatchers.IO) {
        try {
            if (!wordFile.exists()) {
                return@withContext Result.failure(Exception("Word文件不存在"))
            }

            // 尝试修复可能损坏的Word文件
            val fileToOpen = try {
                repairWordFileIfNeeded(wordFile)
            } catch (e: Exception) {
                Log.w(TAG, "修复Word文件失败，使用原文件: ${e.message}")
                wordFile
            }

            if (isOle2WordFile(fileToOpen)) {
                return@withContext convertDocPageToHtml(fileToOpen)
            }

            FileInputStream(fileToOpen).use { fis ->
                val document = try {
                    XWPFDocument(fis)
                } catch (e: OLE2NotOfficeXmlFileException) {
                    Log.w(TAG, "检测到DOC格式，改用HWPF解析")
                    return@withContext convertDocPageToHtml(fileToOpen)
                }

                val htmlBuilder = StringBuilder()

                // 收集浮动图片（印章等）
                val floatingImages = mutableListOf<FloatingImage>()
                val totalParagraphs = document.paragraphs.size
                var paragraphIndex = 0
                var leadingBlankCount = 0
                var hasSeenContent = false

                // 按文档元素顺序遍历（段落和表格混合）
                val bodyElements = document.bodyElements

                for (element in bodyElements) {
                    when (element) {
                        is XWPFParagraph -> {
                            val isBlank = isParagraphEffectivelyBlank(element)
                            val shouldSkip = !hasSeenContent && isBlank && leadingBlankCount >= 1
                            if (!hasSeenContent && isBlank) {
                                leadingBlankCount++
                            } else if (!isBlank) {
                                hasSeenContent = true
                            }
                            if (shouldSkip) {
                                paragraphIndex++
                                continue
                            }
                            // 提取段落中的浮动图片（印章等）
                            extractFloatingImagesFromParagraph(
                                element, document, floatingImages,
                                paragraphIndex, totalParagraphs
                            )
                            val paragraphHtml = convertParagraphToHtml(element, document)
                            htmlBuilder.append(paragraphHtml)
                            paragraphIndex++
                        }
                        is XWPFTable -> {
                            val tableHtml = convertTableToHtml(element)
                            htmlBuilder.append(tableHtml)
                        }
                    }
                }

                document.close()

                // 构建浮动图片HTML
                val floatingHtml = StringBuilder()
                if (floatingImages.isNotEmpty()) {
                    for (img in floatingImages) {
                        // 对于单页文档，印章位置直接相对于当前页面，不需要跨页分配
                        floatingHtml.append(renderFloatingImageForSinglePage(img))
                    }
                    Log.d(TAG, "单页Word提取了 ${floatingImages.size} 个浮动图片（印章等）")
                }

                // 返回格式：文本内容 + 分隔符 + 浮动图片HTML
                val result = htmlBuilder.toString() + FLOATING_IMAGES_SEPARATOR + floatingHtml.toString()

                Log.d(TAG, "单页Word转HTML内容片段成功，包含 ${totalParagraphs} 个段落，${floatingImages.size} 个浮动图片")
                Result.success(result)
            }
        } catch (e: Exception) {
            Log.e(TAG, "单页Word转HTML失败", e)
            Result.failure(e)
        }
    }

    /**
     * 将Word文档按分页符拆分为多个页面HTML片段
     * 用于多页场景下逐页渲染，避免浮动图片跨页定位异常
     */
    suspend fun convertWordToPageHtmls(wordFile: File): Result<List<String>> = withContext(Dispatchers.IO) {
        try {
            if (!wordFile.exists()) {
                return@withContext Result.failure(Exception("Word文件不存在"))
            }

            val fileToOpen = try {
                repairWordFileIfNeeded(wordFile)
            } catch (e: Exception) {
                Log.w(TAG, "修复Word文件失败，使用原文件: ${e.message}")
                wordFile
            }

            if (isOle2WordFile(fileToOpen)) {
                return@withContext Result.failure(Exception("DOC格式暂不支持按页拆分"))
            }

            FileInputStream(fileToOpen).use { fis ->
                val document = XWPFDocument(fis)
                val pages = splitBodyElementsByPageBreaks(document.bodyElements)
                val pageHtmls = pages.map { pageElements ->
                    buildPageHtml(pageElements, document)
                }
                if (DEBUG_EXPORT_WORD_JSON) {
                    saveWordDebugJson(document, fileToOpen, emptyList())
                }
                document.close()
                Result.success(pageHtmls)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Word按页拆分失败", e)
            Result.failure(e)
        }
    }

    /**
     * 将DOC格式单页文档转换为HTML内容片段
     */
    private fun convertDocPageToHtml(wordFile: File): Result<String> {
        return try {
            FileInputStream(wordFile).use { fis ->
                val document = HWPFDocument(fis)
                val htmlDoc = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument()
                val converter = WordToHtmlConverter(htmlDoc)

                converter.setPicturesManager(PicturesManager { content, pictureType, _, _, _ ->
                    val mime = pictureType?.mime ?: "image/png"
                    val base64 = Base64.encodeToString(content, Base64.NO_WRAP)
                    "data:$mime;base64,$base64"
                })

                converter.processDocument(document)

                val transformer = TransformerFactory.newInstance().newTransformer().apply {
                    setOutputProperty(OutputKeys.ENCODING, "UTF-8")
                    setOutputProperty(OutputKeys.METHOD, "html")
                    setOutputProperty(OutputKeys.INDENT, "yes")
                }

                val writer = StringWriter()
                transformer.transform(DOMSource(htmlDoc), StreamResult(writer))

                val rawHtml = writer.toString()
                val bodyContent = extractBodyContent(rawHtml)
                val sizedBodyContent = applyDocImageSizes(bodyContent, document)

                if (DEBUG_EXPORT_WORD_JSON) {
                    saveDocDebugJson(document, wordFile, rawHtml)
                }

                Result.success(sizedBodyContent)
            }
        } catch (e: Exception) {
            Log.e(TAG, "DOC单页转HTML失败", e)
            Result.failure(e)
        }
    }

    private fun splitBodyElementsByPageBreaks(bodyElements: List<IBodyElement>): List<List<IBodyElement>> {
        val pages = mutableListOf<MutableList<IBodyElement>>()
        var current = mutableListOf<IBodyElement>()

        for (element in bodyElements) {
            current.add(element)
            if (element is XWPFParagraph) {
                if (element.isPageBreak || hasPageBreakInRuns(element)) {
                    if (current.isNotEmpty()) {
                        pages.add(current)
                    }
                    current = mutableListOf()
                }
            }
        }

        if (current.isNotEmpty()) {
            pages.add(current)
        }

        return if (pages.isNotEmpty()) pages else listOf(bodyElements)
    }

    private fun buildPageHtml(elements: List<IBodyElement>, document: XWPFDocument): String {
        val htmlBuilder = StringBuilder()
        val floatingImages = mutableListOf<FloatingImage>()
        val totalParagraphs = elements.count { it is XWPFParagraph }
        var paragraphIndex = 0
        var leadingBlankCount = 0
        var hasSeenContent = false

        for (element in elements) {
            when (element) {
                is XWPFParagraph -> {
                    val isBlank = isParagraphEffectivelyBlank(element)
                    val shouldSkip = !hasSeenContent && isBlank && leadingBlankCount >= 1
                    if (!hasSeenContent && isBlank) {
                        leadingBlankCount++
                    } else if (!isBlank) {
                        hasSeenContent = true
                    }
                    if (shouldSkip) {
                        paragraphIndex++
                        continue
                    }
                    extractFloatingImagesFromParagraph(
                        element, document, floatingImages,
                        paragraphIndex, totalParagraphs
                    )
                    htmlBuilder.append(convertParagraphToHtml(element, document))
                    paragraphIndex++
                }
                is XWPFTable -> {
                    htmlBuilder.append(convertTableToHtml(element))
                }
            }
        }

        val floatingHtml = StringBuilder()
        if (floatingImages.isNotEmpty()) {
            for (img in floatingImages) {
                floatingHtml.append(renderFloatingImageForSinglePage(img))
            }
        }

        return htmlBuilder.toString() + FLOATING_IMAGES_SEPARATOR + floatingHtml.toString()
    }

    /**
     * 生成流式显示用的Word基础HTML结构
     * 使用与原有预览完全相同的A4纸张样式
     *
     * @param pageCount 总页数
     * @return 带占位符的完整HTML文档
     */
    fun generateStreamingWordHtml(pageCount: Int): String {
        // 使用1-based索引，与原有分页逻辑保持一致
        val placeholders = (1..pageCount).joinToString("\n") { pageNum ->
            """<div class="page" id="page-$pageNum">
                <div class="floating-images-container" id="floating-$pageNum"></div>
                <div class="page-content">
                    <div class="loading-placeholder">
                        <div class="loading-text">第${pageNum}页加载中...</div>
                    </div>
                </div>
                <div class="page-number">$pageNum</div>
            </div>"""
        }

        return """
<!DOCTYPE html>
<html>
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=0.5, maximum-scale=3.0, user-scalable=yes">
    <style>
        :root {
            --page-width: 210mm;
            --page-height: 297mm;
            --page-margin: 25.4mm;
            --page-number-height: 8mm;
        }

        * { box-sizing: border-box; margin: 0; padding: 0; }

        html, body {
            background: #f5f5f5;
            min-height: 100vh;
        }

        /* 文档容器 - 水平滚动，底部留出分页控件空间 */
        .document-container {
            display: flex;
            flex-direction: row;
            align-items: flex-start;
            padding: 16px 12px 80px 12px;
            height: calc(100vh - 80px);
            overflow-x: auto;
            overflow-y: hidden;
            scroll-snap-type: x mandatory;
            width: 100%;
        }

        /* A4纸张页面 - 等比缩小以适应屏幕 */
        .page {
            width: auto;
            max-width: var(--page-width);
            height: calc(100vh - 176px);
            aspect-ratio: 210 / 297;
            padding: calc(var(--page-margin) * 0.8);
            background: white;
            box-shadow: 0 2px 8px rgba(0,0,0,0.3), 0 0 0 1px rgba(0,0,0,0.1);
            margin-right: 20px;
            position: relative;
            overflow: hidden;
            flex-shrink: 0;
            scroll-snap-align: center;
            scroll-snap-stop: always;
            box-sizing: border-box;
        }

        /* 页面内容区域 */
        .page-content {
            overflow: hidden;
            position: relative;
            z-index: 5;
            height: 100%;
        }

        /* 加载占位符 */
        .loading-placeholder {
            display: flex;
            align-items: center;
            justify-content: center;
            height: 100%;
        }
        .loading-text {
            color: #999;
            font-size: 14px;
        }

        /* 页码显示 */
        .page-number {
            position: absolute;
            bottom: 8px;
            left: 0;
            right: 0;
            text-align: center;
            font-size: 9pt;
            color: #666;
            font-family: 'Times New Roman', serif;
            height: var(--page-number-height);
            line-height: var(--page-number-height);
        }

        /* 段落基础样式 */
        .paragraph {
            font-family: 'Times New Roman', 'SimSun', '宋体', serif;
            font-size: 12pt;
            line-height: 1.15;
            color: #000;
            margin-bottom: 8pt;
            text-align: justify;
            word-wrap: break-word;
            word-break: break-all;
            padding-left: 0;
            padding-right: 0;
        }

        .paragraph + .paragraph {
            margin-top: 0;
        }

        /* 标题样式 */
        .heading1 {
            font-size: 16pt;
            font-weight: bold;
            text-align: center;
            margin: 16px 0 10px 0;
            color: #000;
            font-family: 'Arial', 'SimHei', '黑体', sans-serif;
            text-indent: 0;
        }

        .heading2 {
            font-size: 14pt;
            font-weight: bold;
            margin: 12px 0 8px 0;
            color: #000;
            font-family: 'Arial', 'SimHei', '黑体', sans-serif;
            text-indent: 0;
        }

        .heading3 {
            font-size: 12pt;
            font-weight: bold;
            margin: 10px 0 6px 0;
            color: #000;
            font-family: 'Arial', 'SimHei', '黑体', sans-serif;
            text-indent: 0;
        }

        .heading4 {
            font-size: 11pt;
            font-weight: bold;
            margin: 8px 0 5px 0;
            color: #000;
            text-indent: 0;
        }

        /* 对齐方式 */
        .align-left { text-align: left; }
        .align-center { text-align: center; }
        .align-right { text-align: right; }
        .align-justify { text-align: justify; }

        .indent-first { text-indent: 2em; }

        /* 文本样式 */
        .bold { font-weight: bold; }
        .italic { font-style: italic; }
        .underline { text-decoration: underline; }
        .strike { text-decoration: line-through; }

        /* 表格样式 */
        .word-table {
            width: 100%;
            border-collapse: collapse;
            margin: 8pt 0;
            font-size: inherit;
        }

        .word-table th,
        .word-table td {
            border: 1px solid #000;
            padding: 2pt 4pt;
            text-align: left;
            vertical-align: top;
        }

        .word-table th {
            background-color: #f0f0f0;
            font-weight: bold;
        }

        /* 图片样式 */
        .word-image {
            max-width: 100%;
            height: auto;
            display: block;
            margin: 12pt auto;
        }

        .image-inline {
            display: inline;
            vertical-align: middle;
            max-height: 1.5em;
        }

        .tab-placeholder {
            display: inline-block;
            width: 0;
        }

        /* 浮动图片容器（印章等） */
        .floating-images-container {
            position: absolute;
            top: 0;
            left: 0;
            width: 100%;
            height: 100%;
            pointer-events: none;
            overflow: visible;
            z-index: 10;
        }

        /* 浮动图片（印章） - 在文字上层 */
        .floating-image {
            position: absolute;
            pointer-events: none;
        }

        /* 在文字下层的浮动图片 */
        .floating-image.behind-text {
            z-index: 0;
        }

        /* 在文字上层的浮动图片（默认） */
        .floating-image.above-text {
            z-index: 10;
        }
    </style>
</head>
<body>
<div class="document-container" id="doc-container">
$placeholders
</div>
<script>
function getPxPerMm() {
    if (window.__pxPerMm) return window.__pxPerMm;
    var probe = document.createElement('div');
    probe.style.width = '100mm';
    probe.style.height = '1px';
    probe.style.position = 'absolute';
    probe.style.visibility = 'hidden';
    document.body.appendChild(probe);
    var pxPerMm = probe.getBoundingClientRect().width / 100;
    document.body.removeChild(probe);
    window.__pxPerMm = pxPerMm || 3.78;
    return window.__pxPerMm;
}

function twipsToPx(twips) {
    var mm = twips * 0.0176388889;
    return mm * getPxPerMm();
}

function applyTabs(root) {
    var scope = root || document;
    var paragraphs = scope.querySelectorAll('.paragraph');
    paragraphs.forEach(function(p) {
        var tabs = p.querySelectorAll('.tab-placeholder');
        if (!tabs.length) return;
        var attr = p.getAttribute('data-tab-stops') || '';
        var stops = attr.split(',').map(function(v) { return parseInt(v, 10); }).filter(function(v) { return !isNaN(v); });
        var defaultInterval = 720;
        var pRect = p.getBoundingClientRect();
        tabs.forEach(function(tabEl, idx) {
            var stopTwips;
            if (idx < stops.length) {
                stopTwips = stops[idx];
            } else if (stops.length > 0) {
                stopTwips = stops[stops.length - 1] + defaultInterval * (idx - stops.length + 1);
            } else {
                stopTwips = defaultInterval * (idx + 1);
            }
            var targetPx = pRect.left + twipsToPx(stopTwips);
            var tabRect = tabEl.getBoundingClientRect();
            var width = targetPx - tabRect.left;
            if (width < 0) width = 0;
            tabEl.style.width = width + 'px';
        });
    });
}

// 替换指定页面内容（pageIndex是0-based，需要转换为1-based的page ID）
// htmlContent格式: 文本内容<!--FLOATING_IMAGES_SEPARATOR-->浮动图片HTML
function replacePage(pageIndex, htmlContent) {
    var pageNum = pageIndex + 1;  // 转换为1-based
    var page = document.getElementById('page-' + pageNum);
    if (page) {
        // 分离文本内容和浮动图片
        var separator = '<!--FLOATING_IMAGES_SEPARATOR-->';
        var parts = htmlContent.split(separator);
        var textContent = parts[0] || '';
        var floatingContent = parts[1] || '';

        // 更新文本内容
        var contentDiv = page.querySelector('.page-content');
        if (contentDiv) {
            contentDiv.innerHTML = textContent;
            applyTabs(contentDiv);
        }

        // 更新浮动图片（印章等）
        var floatingDiv = page.querySelector('.floating-images-container');
        if (floatingDiv && floatingContent) {
            floatingDiv.innerHTML = floatingContent;
            console.log('页面 ' + pageNum + ' 注入了浮动图片');
        }
    }
}

// 分页导航函数
window.prevPage = function() {
    var container = document.getElementById('doc-container');
    var width = container.clientWidth;
    container.scrollBy({ left: -width, behavior: 'smooth' });
};

window.nextPage = function() {
    var container = document.getElementById('doc-container');
    var width = container.clientWidth;
    container.scrollBy({ left: width, behavior: 'smooth' });
};

window.goToPage = function(pageNum) {
    var pages = document.querySelectorAll('.page');
    var total = pages.length;
    if (total === 0) return;
    var targetPage = Math.max(1, Math.min(pageNum, total));
    var targetElement = document.getElementById('page-' + targetPage);
    if (targetElement) {
        targetElement.scrollIntoView({ behavior: 'smooth', inline: 'center' });
    }
};

window.getTotalPages = function() {
    return document.querySelectorAll('.page').length;
};

// 监听页面滚动，更新当前页码
(function() {
    var container = document.getElementById('doc-container');
    if (!container) return;

    var observer = new IntersectionObserver(function(entries) {
        entries.forEach(function(entry) {
            if (entry.isIntersecting) {
                var pageId = entry.target.id;
                if (pageId && pageId.startsWith('page-')) {
                    var pageNum = parseInt(pageId.split('-')[1]);
                    var total = document.querySelectorAll('.page').length;
                    if (window.android && window.android.onPageChanged) {
                        window.android.onPageChanged(pageNum, total);
                    }
                }
            }
        });
    }, { root: container, threshold: 0.5 });

    var pages = document.querySelectorAll('.page');
    pages.forEach(function(page) {
        observer.observe(page);
    });

    // 初始化页码
    if (pages.length > 0 && window.android && window.android.onPageChanged) {
        window.android.onPageChanged(1, pages.length);
    }
})();
</script>
</body>
</html>
""".trimIndent()
    }

    /**
     * 生成Word HTML头部样式 - 模拟A4纸布局，支持自动分页
     */
    private fun generateWordHtmlHead(extraStyles: String = ""): String {
        return """
<!DOCTYPE html>
<html>
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=0.5, maximum-scale=3.0, user-scalable=yes">
    <style>
        :root {
            --page-width: 210mm;
            --page-height: 297mm;
            --page-margin: 25.4mm;
            --page-number-height: 8mm;
        }

        * { box-sizing: border-box; margin: 0; padding: 0; }

        html, body {
            background: #f5f5f5;
            min-height: 100vh;
        }

        /* 文档容器 - 水平滚动，底部留出分页控件空间 */
        .document-container {
            display: flex;
            flex-direction: row;
            align-items: flex-start;
            padding: 16px 12px 80px 12px;
            height: calc(100vh - 80px);
            overflow-x: auto;
            overflow-y: hidden;
            scroll-snap-type: x mandatory;
            width: 100%;
        }

        /* A4纸张页面 - 等比缩小以适应屏幕 */
        .page {
            width: auto;
            max-width: var(--page-width);
            height: calc(100vh - 176px);
            aspect-ratio: 210 / 297;
            padding: calc(var(--page-margin) * 0.8);
            background: white;
            box-shadow: 0 2px 8px rgba(0,0,0,0.3), 0 0 0 1px rgba(0,0,0,0.1);
            margin-right: 20px;
            position: relative;
            overflow: hidden;
            flex-shrink: 0;
            scroll-snap-align: center;
            scroll-snap-stop: always;
            box-sizing: border-box;
        }

        /* 页面内容区域 */
        .page-content {
            overflow: hidden;
            position: relative;
            z-index: 5; /* 确保文字在behind-text图片上方，在above-text图片下方 */
        }

        /* 页码显示 */
        .page-number {
            position: absolute;
            bottom: 8px;
            left: 0;
            right: 0;
            text-align: center;
            font-size: 9pt;
            color: #666;
            font-family: 'Times New Roman', serif;
            height: var(--page-number-height);
            line-height: var(--page-number-height);
        }

        /* 段落基础样式 */
        .paragraph {
            font-family: 'Times New Roman', 'SimSun', '宋体', serif;
            font-size: 12pt;
            line-height: 1.15;
            color: #000;
            margin-bottom: 8pt;
            text-align: justify;
            word-wrap: break-word;
            word-break: break-all;
            padding-left: 0;
            padding-right: 0;
        }

        /* 段落间距 */
        .paragraph + .paragraph {
            margin-top: 0;
        }

        /* 标题样式 */
        .heading1 {
            font-size: 16pt;
            font-weight: bold;
            text-align: center;
            margin: 16px 0 10px 0;
            color: #000;
            font-family: 'Arial', 'SimHei', '黑体', sans-serif;
            text-indent: 0;
        }

        .heading2 {
            font-size: 14pt;
            font-weight: bold;
            margin: 12px 0 8px 0;
            color: #000;
            font-family: 'Arial', 'SimHei', '黑体', sans-serif;
            text-indent: 0;
        }

        .heading3 {
            font-size: 12pt;
            font-weight: bold;
            margin: 10px 0 6px 0;
            color: #000;
            font-family: 'Arial', 'SimHei', '黑体', sans-serif;
            text-indent: 0;
        }

        .heading4 {
            font-size: 11pt;
            font-weight: bold;
            margin: 8px 0 5px 0;
            color: #000;
            text-indent: 0;
        }

        /* 对齐方式 */
        .align-left { text-align: left; }
        .align-center { text-align: center; }
        .align-right { text-align: right; }
        .align-justify { text-align: justify; }

        /* 首行缩进 */
        .indent-first { text-indent: 2em; }

        /* 文本样式 */
        .bold { font-weight: bold; }
        .italic { font-style: italic; }
        .underline { text-decoration: underline; }
        .strike { text-decoration: line-through; }

        /* 表格样式 */
        .word-table {
            width: 100%;
            border-collapse: collapse;
            margin: 8pt 0;
            font-size: inherit;
        }

        .word-table th,
        .word-table td {
            border: 1px solid #000;
            padding: 2pt 4pt;
            text-align: left;
            vertical-align: top;
        }

        .word-table th {
            background-color: #f0f0f0;
            font-weight: bold;
        }

        /* 图片样式 */
        .word-image {
            max-width: 100%;
            height: auto;
            display: block;
            margin: 12pt auto;
        }

        .image-inline {
            display: inline;
            vertical-align: middle;
            max-height: 1.5em;
        }

        .tab-placeholder {
            display: inline-block;
            width: 0;
        }

        /* 浮动图片容器（印章等） */
        .floating-images-container {
            position: absolute;
            top: 0;
            left: 0;
            width: 100%;
            height: 100%;
            pointer-events: none;
            overflow: visible;
        }

        /* 浮动图片（印章） - 在文字上层 */
        .floating-image {
            position: absolute;
            pointer-events: none;
        }

        /* 在文字下层的浮动图片 */
        .floating-image.behind-text {
            z-index: 0;
        }

        /* 在文字上层的浮动图片（默认） */
        .floating-image.above-text {
            z-index: 10;
        }

        /* 列表样式 */
        .word-list {
            margin: 6pt 0;
            padding-left: 2em;
        }

        .word-list li {
            margin: 3pt 0;
        }
    </style>
$extraStyles
</head>
<body>
"""
    }

    private fun convertDocToHtml(wordFile: File): Result<String> {
        return try {
            FileInputStream(wordFile).use { fis ->
                val document = HWPFDocument(fis)
                val htmlDoc = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument()
                val converter = WordToHtmlConverter(htmlDoc)

                converter.setPicturesManager(PicturesManager { content, pictureType, _, _, _ ->
                    val mime = pictureType?.mime ?: "image/png"
                    val base64 = Base64.encodeToString(content, Base64.NO_WRAP)
                    "data:$mime;base64,$base64"
                })

                converter.processDocument(document)

                val transformer = TransformerFactory.newInstance().newTransformer().apply {
                    setOutputProperty(OutputKeys.ENCODING, "UTF-8")
                    setOutputProperty(OutputKeys.METHOD, "html")
                    setOutputProperty(OutputKeys.INDENT, "yes")
                }

                val writer = StringWriter()
                transformer.transform(DOMSource(htmlDoc), StreamResult(writer))

                val rawHtml = writer.toString()
                val styleBlocks = extractStyleBlocks(rawHtml)
                val bodyContent = extractBodyContent(rawHtml)
                val sizedBodyContent = applyDocImageSizes(bodyContent, document)

                val htmlBuilder = StringBuilder()
                htmlBuilder.append(generateWordHtmlHead(styleBlocks))
                htmlBuilder.append("<div class=\"document-container\" id=\"doc-container\">\n")
                htmlBuilder.append("<div class=\"page\" id=\"page-1\">\n")
                htmlBuilder.append("<div class=\"page-content\">\n")
                htmlBuilder.append(sizedBodyContent)
                htmlBuilder.append("</div>\n")
                htmlBuilder.append("</div>\n")
                htmlBuilder.append("</div>\n")
                htmlBuilder.append(generatePaginationScript())
                htmlBuilder.append("</body>\n</html>")

                if (DEBUG_EXPORT_WORD_JSON) {
                    saveDocDebugJson(document, wordFile, rawHtml)
                }

                Result.success(htmlBuilder.toString())
            }
        } catch (e: Exception) {
            Log.e(TAG, "DOC转HTML失败", e)
            Result.failure(e)
        }
    }

    private fun extractStyleBlocks(html: String): String {
        val regex = Regex("(?is)<style[^>]*>.*?</style>")
        return regex.findAll(html).joinToString("\n") { it.value }
    }

    private fun extractBodyContent(html: String): String {
        val lower = html.lowercase()
        val bodyStart = lower.indexOf("<body")
        if (bodyStart == -1) return html
        val bodyTagEnd = lower.indexOf(">", bodyStart)
        if (bodyTagEnd == -1) return html
        val bodyEnd = lower.indexOf("</body>", bodyTagEnd)
        if (bodyEnd == -1) return html.substring(bodyTagEnd + 1)
        return html.substring(bodyTagEnd + 1, bodyEnd)
    }

    /**
     * 生成分页JavaScript - 将内容自动分配到多个A4页面
     */
    private fun generatePaginationScript(): String {
        return """
<script>
(function() {
    var hasPaginated = false;

    function getPxPerMm() {
        if (window.__pxPerMm) return window.__pxPerMm;
        var probe = document.createElement('div');
        probe.style.width = '100mm';
        probe.style.height = '1px';
        probe.style.position = 'absolute';
        probe.style.visibility = 'hidden';
        document.body.appendChild(probe);
        var pxPerMm = probe.getBoundingClientRect().width / 100;
        document.body.removeChild(probe);
        window.__pxPerMm = pxPerMm || 3.78;
        return window.__pxPerMm;
    }

    function twipsToPx(twips) {
        var mm = twips * 0.0176388889;
        return mm * getPxPerMm();
    }

    function applyTabs(root) {
        var scope = root || document;
        var paragraphs = scope.querySelectorAll('.paragraph');
        paragraphs.forEach(function(p) {
            var tabs = p.querySelectorAll('.tab-placeholder');
            if (!tabs.length) return;
            var attr = p.getAttribute('data-tab-stops') || '';
            var stops = attr.split(',').map(function(v) { return parseInt(v, 10); }).filter(function(v) { return !isNaN(v); });
            var defaultInterval = 720;
            var pRect = p.getBoundingClientRect();
            tabs.forEach(function(tabEl, idx) {
                var stopTwips;
                if (idx < stops.length) {
                    stopTwips = stops[idx];
                } else if (stops.length > 0) {
                    stopTwips = stops[stops.length - 1] + defaultInterval * (idx - stops.length + 1);
                } else {
                    stopTwips = defaultInterval * (idx + 1);
                }
                var targetPx = pRect.left + twipsToPx(stopTwips);
                var tabRect = tabEl.getBoundingClientRect();
                var width = targetPx - tabRect.left;
                if (width < 0) width = 0;
                tabEl.style.width = width + 'px';
            });
        });
    }

    function runPaginateOnce() {
        if (hasPaginated) return;
        hasPaginated = true;
        // 双 RAF 确保布局稳定
        requestAnimationFrame(function() {
            applyTabs();
            requestAnimationFrame(paginateContent);
        });
    }

    function waitForAssetsAndPaginate() {
        var images = Array.from(document.images || []);
        var pending = images.filter(function(img) { return !img.complete; });

        var done = function() {
            if (document.fonts && document.fonts.ready) {
                document.fonts.ready.then(runPaginateOnce).catch(runPaginateOnce);
            } else {
                runPaginateOnce();
            }
        };

        // 兜底超时，避免卡住
        var timeoutId = setTimeout(done, 1200);

        if (pending.length === 0) {
            clearTimeout(timeoutId);
            done();
            return;
        }

        var remaining = pending.length;
        var onAssetDone = function() {
            remaining--;
            if (remaining <= 0) {
                clearTimeout(timeoutId);
                done();
            }
        };

        pending.forEach(function(img) {
            img.addEventListener('load', onAssetDone, { once: true });
            img.addEventListener('error', onAssetDone, { once: true });
        });
    }

    // 等待资源加载完成后再分页，避免图片高度为0导致分页错误
    window.onload = function() {
        waitForAssetsAndPaginate();
    };

    // 暴露给Android的导航函数
    window.prevPage = function() {
        var container = document.getElementById('doc-container');
        var width = container.clientWidth;
        container.scrollBy({ left: -width, behavior: 'smooth' });
    };

    window.nextPage = function() {
        var container = document.getElementById('doc-container');
        var width = container.clientWidth;
        container.scrollBy({ left: width, behavior: 'smooth' });
    };

    // 跳转到指定页码（1-based index）
    window.goToPage = function(pageNum) {
        var pages = document.querySelectorAll('.page');
        var total = pages.length;
        if (total === 0) return;

        // 确保页码在有效范围内
        var targetPage = Math.max(1, Math.min(pageNum, total));
        var targetElement = document.getElementById('page-' + targetPage);
        if (targetElement) {
            targetElement.scrollIntoView({ behavior: 'smooth', inline: 'center' });
        }
    };

    // 获取当前总页数
    window.getTotalPages = function() {
        return document.querySelectorAll('.page').length;
    };

    function paginateContent() {
        var container = document.getElementById('doc-container');
        var firstPage = document.getElementById('page-1');
        var content = firstPage && firstPage.querySelector('.page-content');

        if (!container || !firstPage || !content) return;

        // 动态计算页面内容区域高度（使用实际像素高度）
        var pageStyle = getComputedStyle(firstPage);
        var pageTotalHeight = firstPage.clientHeight;
        var paddingTop = parseFloat(pageStyle.paddingTop) || 0;
        var paddingBottom = parseFloat(pageStyle.paddingBottom) || 0;
        var pageHeight = pageTotalHeight - paddingTop - paddingBottom;
        var minScale = 0.85;

        var contentHeight = content.scrollHeight;

        // 如果内容不超过一页，只添加页码
        if (contentHeight <= pageHeight) {
            addPageNumber(firstPage, 1, 1);
            if (window.android && window.android.onPageChanged) {
                window.android.onPageChanged(1, 1);
            }
            return;
        }

        var sourceElements = Array.from(content.children);

        // 保存浮动图片（印章等）供分页后重新分配
        var floatingImagesContainer = firstPage.querySelector('.floating-images-container');
        var floatingImages = floatingImagesContainer ? Array.from(floatingImagesContainer.querySelectorAll('.floating-image')) : [];
        console.log('保存浮动图片数量: ' + floatingImages.length);

        container.innerHTML = '';

        // 监听页面滚动
        var observer = new IntersectionObserver(function(entries) {
            entries.forEach(function(entry) {
                if (entry.isIntersecting) {
                    var pageId = entry.target.id;
                    if (pageId && pageId.startsWith('page-')) {
                        var pageNum = parseInt(pageId.split('-')[1]);
                        var total = document.querySelectorAll('.page').length;
                        if (window.android && window.android.onPageChanged) {
                            window.android.onPageChanged(pageNum, total);
                        }
                    }
                }
            });
        }, { root: container, threshold: 0.5 });

        var pages = [];
        var currentPage = null;
        var currentPageContent = null;

        function createPage() {
            var page = document.createElement('div');
            page.className = 'page';
            page.id = 'page-' + (pages.length + 1);

            // 为每个页面创建浮动图片容器（用于印章等）
            var floatingContainer = document.createElement('div');
            floatingContainer.className = 'floating-images-container';

            var pageContent = document.createElement('div');
            pageContent.className = 'page-content';

            page.appendChild(floatingContainer);
            page.appendChild(pageContent);
            container.appendChild(page);
            observer.observe(page);

            pages.push(page);
            currentPage = page;
            currentPageContent = pageContent;
            resetPageScale(currentPageContent);
        }

        function resetPageScale(pageContent) {
            if (!pageContent) return;
            if (pageContent.dataset && pageContent.dataset.scale) {
                delete pageContent.dataset.scale;
            }
            pageContent.style.transform = '';
            pageContent.style.transformOrigin = '';
            pageContent.style.width = '';
            pageContent.style.height = '';
        }

        function applyPageScale(pageContent, scale) {
            pageContent.style.transformOrigin = 'top left';
            pageContent.style.transform = 'scale(' + scale + ')';
            pageContent.style.width = (100 / scale) + '%';
            pageContent.style.height = (100 / scale) + '%';
            if (pageContent.dataset) {
                pageContent.dataset.scale = scale.toFixed(3);
            }
        }

        function tryFitPageScale(pageContent) {
            if (!pageContent) return false;
            var scale = pageHeight / pageContent.scrollHeight;
            if (scale >= 1) {
                resetPageScale(pageContent);
                return true;
            }
            if (scale >= minScale) {
                applyPageScale(pageContent, scale);
                return true;
            }
            resetPageScale(pageContent);
            return false;
        }

        function isSplittableElement(el) {
            if (!el || !el.classList) return false;
            if (el.classList.contains('word-table')) return false;
            if (el.querySelector && el.querySelector('table')) return false;
            return el.classList.contains('paragraph') ||
                   el.classList.contains('heading1') ||
                   el.classList.contains('heading2') ||
                   el.classList.contains('heading3') ||
                   el.classList.contains('heading4');
        }

        function cloneEmptyElement(el) {
            var clone = el.cloneNode(false);
            clone.innerHTML = '';
            return clone;
        }

        function appendNodeWithSplit(node, paragraph) {
            paragraph.appendChild(node);
            if (currentPageContent.scrollHeight <= pageHeight) {
                return null;
            }

            var pageHasOnlyParagraph = currentPageContent.children.length === 1 &&
                                       currentPageContent.firstChild === paragraph;
            var paragraphHasOnlyNode = paragraph.childNodes.length === 1 &&
                                       paragraph.firstChild === node;
            if (pageHasOnlyParagraph && paragraphHasOnlyNode) {
                return null;
            }

            paragraph.removeChild(node);

            if (node.nodeType === Node.TEXT_NODE) {
                return splitTextNode(node, paragraph);
            }

            if (node.nodeType === Node.ELEMENT_NODE) {
                return splitElementNode(node, paragraph);
            }

            return node;
        }

        function splitTextNode(node, paragraph) {
            var text = node.textContent || '';
            if (!text) return null;

            var low = 0;
            var high = text.length;
            var fit = 0;

            while (low <= high) {
                var mid = Math.floor((low + high) / 2);
                var test = text.substring(0, mid);
                var testNode = document.createTextNode(test);
                paragraph.appendChild(testNode);
                var fits = currentPageContent.scrollHeight <= pageHeight;
                paragraph.removeChild(testNode);

                if (fits) {
                    fit = mid;
                    low = mid + 1;
                } else {
                    high = mid - 1;
                }
            }

            if (fit <= 0) {
                return node;
            }

            var fittingText = text.substring(0, fit);
            paragraph.appendChild(document.createTextNode(fittingText));
            var remainingText = text.substring(fit);
            return remainingText ? document.createTextNode(remainingText) : null;
        }

        function splitElementNode(node, paragraph) {
            if (!node.childNodes || node.childNodes.length === 0) {
                return node;
            }

            var wrapper = node.cloneNode(false);
            paragraph.appendChild(wrapper);
            if (currentPageContent.scrollHeight > pageHeight) {
                paragraph.removeChild(wrapper);
                return node;
            }

            var children = Array.from(node.childNodes).map(function(child) {
                return child.cloneNode(true);
            });

            while (children.length > 0) {
                var child = children.shift();
                var overflowChild = appendNodeWithSplit(child, wrapper);
                if (overflowChild) {
                    var remainingNode = node.cloneNode(false);
                    remainingNode.appendChild(overflowChild);
                    children.forEach(function(rest) { remainingNode.appendChild(rest); });
                    return remainingNode;
                }
            }

            return null;
        }

        function appendBlockElement(el) {
            currentPageContent.appendChild(el);
            if (currentPageContent.scrollHeight <= pageHeight) {
                tryFitPageScale(currentPageContent);
                return;
            }

            if (tryFitPageScale(currentPageContent)) {
                return;
            }

            var pageHasOnlyBlock = currentPageContent.children.length === 1;
            if (pageHasOnlyBlock) {
                return;
            }

            currentPageContent.removeChild(el);
            resetPageScale(currentPageContent);
            createPage();
            currentPageContent.appendChild(el);
            tryFitPageScale(currentPageContent);
        }

        function appendParagraphWithSplit(el) {
            currentPageContent.appendChild(el);
            if (currentPageContent.scrollHeight <= pageHeight || tryFitPageScale(currentPageContent)) {
                return;
            }
            currentPageContent.removeChild(el);
            resetPageScale(currentPageContent);

            var nodes = Array.from(el.childNodes).map(function(child) {
                return child.cloneNode(true);
            });

            var paragraph = cloneEmptyElement(el);
            currentPageContent.appendChild(paragraph);

            while (nodes.length > 0) {
                var node = nodes.shift();
                var overflow = appendNodeWithSplit(node, paragraph);
                if (overflow) {
                    if (tryFitPageScale(currentPageContent)) {
                        nodes.unshift(overflow);
                        continue;
                    }
                    resetPageScale(currentPageContent);
                    createPage();
                    paragraph = cloneEmptyElement(el);
                    currentPageContent.appendChild(paragraph);
                    nodes.unshift(overflow);
                }
            }
        }

        createPage();

        sourceElements.forEach(function(el) {
            // 检测分页符标记 - 强制另起一页
            if (el.classList && el.classList.contains('page-break')) {
                createPage();
                return;
            }

            var cloned = el.cloneNode(true);
            if (isSplittableElement(cloned)) {
                appendParagraphWithSplit(cloned);
            } else {
                appendBlockElement(cloned);
            }
        });

        var totalPages = pages.length;

        // 将浮动图片（印章等）分配到正确的页面
        if (floatingImages.length > 0 && totalPages > 0) {
            console.log('开始分配浮动图片到 ' + totalPages + ' 个页面');
            floatingImages.forEach(function(img) {
                var ratio = parseFloat(img.getAttribute('data-paragraph-ratio')) || 0;
                // 根据段落比例计算应该在哪一页
                // 比例 0-1 映射到页码 1-totalPages
                var targetPageIndex = Math.min(Math.floor(ratio * totalPages), totalPages - 1);
                var targetPage = pages[targetPageIndex];

                if (targetPage) {
                    var floatingContainer = targetPage.querySelector('.floating-images-container');
                    if (floatingContainer) {
                        // 克隆图片并添加到目标页面
                        var clonedImg = img.cloneNode(true);
                        floatingContainer.appendChild(clonedImg);
                        console.log('浮动图片分配到页面 ' + (targetPageIndex + 1) + ', ratio=' + ratio);
                    }
                }
            });
        }

        pages.forEach(function(page, index) {
            addPageNumber(page, index + 1, totalPages);
        });

        // 分页完成后，主动通知Android端初始化页码（默认第1页）
        if (window.android && window.android.onPageChanged) {
            window.android.onPageChanged(1, totalPages);
        }
    }

    function addPageNumber(page, current, total) {
        var pageNum = document.createElement('div');
        pageNum.className = 'page-number';
        pageNum.textContent = current + ' / ' + total;
        page.appendChild(pageNum);
    }
})();
</script>
"""
    }

    /**
     * 检测段落内的Run是否包含分页符
     * Word中的分页符可以存在于Run的br元素中，type为"page"
     */
    private fun hasPageBreakInRuns(paragraph: XWPFParagraph): Boolean {
        try {
            for (run in paragraph.runs) {
                val ctr = run.ctr ?: continue
                // 检查br元素（换行/分页符）
                val brList = ctr.brList
                for (br in brList) {
                    // STBrType.PAGE 表示分页符
                    if (br.type == org.openxmlformats.schemas.wordprocessingml.x2006.main.STBrType.PAGE) {
                        return true
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "检测Run分页符失败: ${e.message}")
        }
        return false
    }

    /**
     * 转换段落为HTML
     */
    @Suppress("UNUSED_PARAMETER")
    private fun convertParagraphToHtml(paragraph: XWPFParagraph, document: XWPFDocument): String {
        val text = paragraph.text ?: ""
        val hasTabs = paragraph.runs.any { run ->
            val runText = run.text() ?: ""
            runText.contains("\t") || (run.ctr?.tabList?.isNotEmpty() == true)
        }

        // 跳过完全空白的段落，但保留可能包含图片的段落
        val hasImages = paragraph.runs.any { it.embeddedPictures.isNotEmpty() }
        if (text.isBlank() && !hasImages && !hasTabs) {
            return "<div class=\"paragraph\">&nbsp;</div>\n"
        }

        val sb = StringBuilder()

        // 判断是否是标题
        val styleName = paragraph.style?.lowercase() ?: ""
        val styleId = paragraph.styleID?.lowercase() ?: ""

        val cssClasses = mutableListOf<String>()
        var tag = "div"
        val tabStops = getParagraphTabStops(paragraph)
        val tabState = TabState()

        when {
            styleName.contains("heading1") || styleName.contains("标题1") ||
            styleId.contains("heading1") || styleId == "1" -> {
                cssClasses.add("heading1")
            }
            styleName.contains("heading2") || styleName.contains("标题2") ||
            styleId.contains("heading2") || styleId == "2" -> {
                cssClasses.add("heading2")
            }
            styleName.contains("heading3") || styleName.contains("标题3") ||
            styleId.contains("heading3") || styleId == "3" -> {
                cssClasses.add("heading3")
            }
            styleName.contains("heading4") || styleName.contains("标题4") -> {
                cssClasses.add("heading4")
            }
            else -> {
                cssClasses.add("paragraph")
            }
        }

        // 对齐方式
        when (paragraph.alignment) {
            ParagraphAlignment.CENTER -> cssClasses.add("align-center")
            ParagraphAlignment.RIGHT -> cssClasses.add("align-right")
            ParagraphAlignment.BOTH, ParagraphAlignment.DISTRIBUTE -> cssClasses.add("align-justify")
            else -> {} // 默认左对齐
        }

        // 首行缩进检测
        val indentation = paragraph.indentationFirstLine
        if (indentation > 0) {
            cssClasses.add("indent-first")
        }

        val attributes = mutableListOf<String>()
        attributes.add("class=\"${cssClasses.joinToString(" ")}\"")
        if (tabStops.isNotEmpty()) {
            attributes.add("data-tab-stops=\"${tabStops.joinToString(",")}\"")
        }
        sb.append("<$tag ${attributes.joinToString(" ")}>")

        // 处理段落中的每个Run（文本片段）
        for (run in paragraph.runs) {
            val runHtml = convertRunToHtml(run, document, tabState)
            sb.append(runHtml)
        }

        sb.append("</$tag>\n")

        return sb.toString()
    }

    private fun isParagraphEffectivelyBlank(paragraph: XWPFParagraph): Boolean {
        val text = paragraph.text ?: ""
        val hasTabs = paragraph.runs.any { run ->
            val runText = run.text() ?: ""
            runText.contains("\t") || (run.ctr?.tabList?.isNotEmpty() == true)
        }
        val hasImages = paragraph.runs.any { it.embeddedPictures.isNotEmpty() }
        return text.isBlank() && !hasImages && !hasTabs
    }

    private fun getParagraphTabStops(paragraph: XWPFParagraph): List<Int> {
        return try {
            val tabs = paragraph.ctp?.pPr?.tabs?.tabList ?: emptyList()
            tabs.mapNotNull { tab ->
                val pos = tab.pos
                when (pos) {
                    is java.math.BigInteger -> pos.toInt()
                    is Number -> pos.toInt()
                    else -> null
                }
            }.sorted()
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * 从段落中提取浮动图片（印章等）
     * 浮动图片使用 anchor 元素定位，需要提取位置和层级信息
     *
     * @param paragraph 段落
     * @param document 文档
     * @param floatingImages 收集浮动图片的列表
     * @param paragraphIndex 当前段落索引
     * @param totalParagraphs 总段落数
     */
    private fun extractFloatingImagesFromParagraph(
        paragraph: XWPFParagraph,
        document: XWPFDocument,
        floatingImages: MutableList<FloatingImage>,
        paragraphIndex: Int,
        totalParagraphs: Int
    ) {
        try {
            val allPictures = document.allPictures

            for (run in paragraph.runs) {
                val ctr = run.ctr ?: continue
                val drawingList = ctr.drawingList

                for (drawing in drawingList) {
                    // 只处理 anchor 元素（浮动图片）
                    val anchorList = drawing.anchorList
                    for (anchor in anchorList) {
                        try {
                            val floatingImage = extractFloatingImageFromAnchor(
                                anchor, document, allPictures,
                                paragraphIndex, totalParagraphs
                            )
                            if (floatingImage != null) {
                                floatingImages.add(floatingImage)
                                Log.d(TAG, "提取浮动图片: pos=(${floatingImage.posXPt}, ${floatingImage.posYPt}), " +
                                        "size=(${floatingImage.widthPt}x${floatingImage.heightPt}), " +
                                        "behind=${floatingImage.behindDoc}, " +
                                        "paragraph=${paragraphIndex}/${totalParagraphs}")
                            }
                        } catch (e: Exception) {
                            Log.w(TAG, "提取anchor浮动图片失败: ${e.message}")
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "从段落提取浮动图片失败: ${e.message}")
        }
    }

    /**
     * 从 anchor 元素提取浮动图片信息
     */
    private fun extractFloatingImageFromAnchor(
        anchor: org.openxmlformats.schemas.drawingml.x2006.wordprocessingDrawing.CTAnchor,
        document: XWPFDocument,
        allPictures: List<XWPFPictureData>,
        paragraphIndex: Int,
        totalParagraphs: Int
    ): FloatingImage? {
        // 提取 embed ID
        val embedId = extractEmbedIdFromGraphic(anchor.graphic) ?: return null

        // 查找图片数据
        val pictureData = findPictureDataByRelationId(embedId, document, allPictures) ?: return null

        // 提取定位信息
        val behindDoc = anchor.behindDoc
        val relativeHeight = anchor.relativeHeight

        // 提取尺寸信息 (EMU)
        val extent = anchor.extent
        val widthEmu = extent?.cx ?: 0
        val heightEmu = extent?.cy ?: 0
        val widthPt = widthEmu / EMU_PER_POINT
        val heightPt = heightEmu / EMU_PER_POINT

        // 提取位置信息
        var posXPt = 0.0
        var posYPt = 0.0
        var relativeFromH = "page"
        var relativeFromV = "page"

        try {
            // 从 positionH 和 positionV 获取位置偏移和相对锚点
            val posH = anchor.positionH
            val posV = anchor.positionV

            // 水平位置
            if (posH != null) {
                // 获取相对定位锚点
                relativeFromH = try {
                    posH.relativeFrom?.toString()?.lowercase() ?: "page"
                } catch (e: Exception) { "page" }

                val posOffset = posH.posOffset
                if (posOffset != null) {
                    posXPt = posOffset.toDouble() / EMU_PER_POINT
                }
            }

            // 垂直位置
            if (posV != null) {
                // 获取相对定位锚点
                relativeFromV = try {
                    posV.relativeFrom?.toString()?.lowercase() ?: "page"
                } catch (e: Exception) { "page" }

                val posOffset = posV.posOffset
                if (posOffset != null) {
                    posYPt = posOffset.toDouble() / EMU_PER_POINT
                }
            }

            Log.d(TAG, "浮动图片定位: relativeFromH=$relativeFromH, relativeFromV=$relativeFromV, " +
                    "posX=$posXPt, posY=$posYPt")
        } catch (e: Exception) {
            Log.w(TAG, "提取位置信息失败: ${e.message}")
        }

        // 转换图片为 Base64
        val data = pictureData.data ?: return null
        val mimeType = getPictureMimeType(pictureData)
        val base64Data = Base64.encodeToString(data, Base64.NO_WRAP)

        return FloatingImage(
            base64Data = base64Data,
            mimeType = mimeType,
            widthPt = widthPt,
            heightPt = heightPt,
            posXPt = posXPt,
            posYPt = posYPt,
            behindDoc = behindDoc,
            relativeHeight = relativeHeight,
            relativeFromH = relativeFromH,
            relativeFromV = relativeFromV,
            paragraphIndex = paragraphIndex,
            totalParagraphs = totalParagraphs
        )
    }

    /**
     * 渲染浮动图片为HTML
     * 根据 relativeFrom 属性和段落位置使用不同的定位策略
     * 所有尺寸和位置使用百分比，确保随页面缩放
     */
    private fun renderFloatingImage(img: FloatingImage): String {
        val layerClass = if (img.behindDoc) "behind-text" else "above-text"
        val style = StringBuilder()

        // A4页面尺寸常量（pt）
        val pageWidthPt = 595.0
        val pageHeightPt = 842.0
        val contentWidthPt = 451.0
        val contentHeightPt = 698.0
        val marginPt = 72.0

        // 计算段落在页面中的相对位置（0.0 到 1.0）
        val paragraphRatio = if (img.totalParagraphs > 0) {
            img.paragraphIndex.toDouble() / img.totalParagraphs.toDouble()
        } else 0.0

        // 将pt位置转换为百分比
        fun ptToPercentX(pt: Double): Double = (pt / pageWidthPt * 100).coerceIn(0.0, 100.0)
        fun ptToPercentY(pt: Double): Double = (pt / pageHeightPt * 100).coerceIn(0.0, 100.0)
        val marginPercent = ptToPercentX(marginPt)

        // 根据水平定位方式处理 X 位置（全部使用百分比）
        when {
            img.relativeFromH.contains("margin") || img.relativeFromH.contains("column") -> {
                val leftPercent = marginPercent + ptToPercentX(img.posXPt)
                style.append("left: ${String.format("%.2f", leftPercent)}%; ")
            }
            img.relativeFromH.contains("page") -> {
                val leftPercent = ptToPercentX(img.posXPt)
                style.append("left: ${String.format("%.2f", leftPercent)}%; ")
            }
            img.relativeFromH.contains("right") -> {
                val rightPercent = ptToPercentX(-img.posXPt)
                style.append("right: ${String.format("%.2f", rightPercent)}%; ")
            }
            else -> {
                val leftPercent = marginPercent + ptToPercentX(img.posXPt)
                style.append("left: ${String.format("%.2f", leftPercent)}%; ")
            }
        }

        // 根据垂直定位方式处理 Y 位置（全部使用百分比）
        when {
            img.relativeFromV.contains("page") -> {
                val topPercent = ptToPercentY(img.posYPt)
                style.append("top: ${String.format("%.2f", topPercent)}%; ")
            }
            img.relativeFromV.contains("margin") -> {
                val topPercent = marginPercent + ptToPercentY(img.posYPt)
                style.append("top: ${String.format("%.2f", topPercent)}%; ")
            }
            img.relativeFromV.contains("bottom") -> {
                val bottomPercent = marginPercent + ptToPercentY(-img.posYPt)
                style.append("bottom: ${String.format("%.2f", bottomPercent)}%; ")
            }
            img.relativeFromV.contains("paragraph") || img.relativeFromV.contains("line") -> {
                val contentHeightPercent = contentHeightPt / pageHeightPt * 100
                val basePercent = paragraphRatio * contentHeightPercent
                val offsetPercent = ptToPercentY(img.posYPt)
                val topPercent = (marginPercent + basePercent + offsetPercent).coerceIn(0.0, 100.0)
                style.append("top: ${String.format("%.2f", topPercent)}%; ")
            }
            else -> {
                if (paragraphRatio > 0.5) {
                    val bottomPercent = (1 - paragraphRatio) * 70 + ptToPercentY(img.posYPt)
                    style.append("bottom: ${String.format("%.2f", bottomPercent.coerceIn(5.0, 80.0))}%; ")
                } else {
                    val topPercent = marginPercent + ptToPercentY(img.posYPt)
                    style.append("top: ${String.format("%.2f", topPercent.coerceIn(5.0, 80.0))}%; ")
                }
            }
        }

        // 尺寸 - 等比缩放到内容区域，避免手写签名被放大变形
        val (widthPercent, heightPercent) = scaleFloatingImageSize(
            widthPt = img.widthPt,
            heightPt = img.heightPt,
            contentWidthPt = contentWidthPt,
            contentHeightPt = contentHeightPt
        )
        style.append("width: ${String.format("%.2f", widthPercent)}%; ")
        style.append("height: ${String.format("%.2f", heightPercent)}%; ")

        // z-index
        style.append("z-index: ${if (img.behindDoc) 0 else (10 + img.relativeHeight / 1000)}; ")

        // 添加段落比例数据属性，用于分页时正确分配印章到对应页面
        val paragraphRatioAttr = "data-paragraph-ratio=\"${String.format("%.4f",
            if (img.totalParagraphs > 0) img.paragraphIndex.toDouble() / img.totalParagraphs else 0.0)}\" " +
            "data-paragraph-index=\"${img.paragraphIndex}\" " +
            "data-total-paragraphs=\"${img.totalParagraphs}\""

        Log.d(TAG, "渲染浮动图片: size=${img.widthPt}x${img.heightPt}pt -> ${widthPercent}%x${heightPercent}%")

        return "<img class=\"floating-image $layerClass\" " +
                "$paragraphRatioAttr " +
                "src=\"data:${img.mimeType};base64,${img.base64Data}\" " +
                "style=\"$style\" />\n"
    }

    /**
     * 渲染单页文档的浮动图片为HTML
     * 与 renderFloatingImage 类似，但针对单页文档优化：
     * - 不需要 data-paragraph-ratio 等跨页分配属性
     * - 所有尺寸和位置使用百分比，确保随页面缩放
     */
    private fun renderFloatingImageForSinglePage(img: FloatingImage): String {
        val layerClass = if (img.behindDoc) "behind-text" else "above-text"
        val style = StringBuilder()

        // A4页面尺寸常量（pt）
        // 页面宽度210mm ≈ 595pt，高度297mm ≈ 842pt
        // 内容宽度（减去边距25.4mm*2）≈ 451pt，内容高度 ≈ 698pt
        val pageWidthPt = 595.0
        val pageHeightPt = 842.0
        val contentWidthPt = 451.0
        val contentHeightPt = 698.0
        val marginPt = 72.0  // 25.4mm ≈ 72pt

        // 计算段落在页面中的相对位置（0.0 到 1.0）
        val paragraphRatio = if (img.totalParagraphs > 0) {
            img.paragraphIndex.toDouble() / img.totalParagraphs.toDouble()
        } else 0.0

        // 将pt位置转换为百分比
        fun ptToPercentX(pt: Double): Double = (pt / pageWidthPt * 100).coerceIn(0.0, 100.0)
        fun ptToPercentY(pt: Double): Double = (pt / pageHeightPt * 100).coerceIn(0.0, 100.0)
        val marginPercent = ptToPercentX(marginPt)

        // 根据水平定位方式处理 X 位置（全部使用百分比）
        when {
            img.relativeFromH.contains("margin") || img.relativeFromH.contains("column") -> {
                val leftPercent = marginPercent + ptToPercentX(img.posXPt)
                style.append("left: ${String.format("%.2f", leftPercent)}%; ")
            }
            img.relativeFromH.contains("page") -> {
                val leftPercent = ptToPercentX(img.posXPt)
                style.append("left: ${String.format("%.2f", leftPercent)}%; ")
            }
            img.relativeFromH.contains("right") -> {
                val rightPercent = ptToPercentX(-img.posXPt)
                style.append("right: ${String.format("%.2f", rightPercent)}%; ")
            }
            else -> {
                val leftPercent = marginPercent + ptToPercentX(img.posXPt)
                style.append("left: ${String.format("%.2f", leftPercent)}%; ")
            }
        }

        // 根据垂直定位方式处理 Y 位置（全部使用百分比）
        when {
            img.relativeFromV.contains("page") -> {
                val topPercent = ptToPercentY(img.posYPt)
                style.append("top: ${String.format("%.2f", topPercent)}%; ")
            }
            img.relativeFromV.contains("margin") -> {
                val topPercent = marginPercent + ptToPercentY(img.posYPt)
                style.append("top: ${String.format("%.2f", topPercent)}%; ")
            }
            img.relativeFromV.contains("bottom") -> {
                val bottomPercent = marginPercent + ptToPercentY(-img.posYPt)
                style.append("bottom: ${String.format("%.2f", bottomPercent)}%; ")
            }
            img.relativeFromV.contains("paragraph") || img.relativeFromV.contains("line") -> {
                val contentHeightPercent = contentHeightPt / pageHeightPt * 100
                val basePercent = paragraphRatio * contentHeightPercent
                val offsetPercent = ptToPercentY(img.posYPt)
                val topPercent = (marginPercent + basePercent + offsetPercent).coerceIn(0.0, 100.0)
                style.append("top: ${String.format("%.2f", topPercent)}%; ")
            }
            else -> {
                if (paragraphRatio > 0.5) {
                    val bottomPercent = (1 - paragraphRatio) * 70 + ptToPercentY(img.posYPt)
                    style.append("bottom: ${String.format("%.2f", bottomPercent.coerceIn(5.0, 80.0))}%; ")
                } else {
                    val topPercent = marginPercent + ptToPercentY(img.posYPt)
                    style.append("top: ${String.format("%.2f", topPercent.coerceIn(5.0, 80.0))}%; ")
                }
            }
        }

        // 尺寸 - 等比缩放到内容区域，避免手写签名被放大变形
        val (widthPercent, heightPercent) = scaleFloatingImageSize(
            widthPt = img.widthPt,
            heightPt = img.heightPt,
            contentWidthPt = contentWidthPt,
            contentHeightPt = contentHeightPt
        )
        style.append("width: ${String.format("%.2f", widthPercent)}%; ")
        style.append("height: ${String.format("%.2f", heightPercent)}%; ")

        // z-index
        style.append("z-index: ${if (img.behindDoc) 0 else (10 + img.relativeHeight / 1000)}; ")

        Log.d(TAG, "渲染单页浮动图片: size=${img.widthPt}x${img.heightPt}pt -> ${widthPercent}%x${heightPercent}%")

        return "<img class=\"floating-image $layerClass\" " +
                "src=\"data:${img.mimeType};base64,${img.base64Data}\" " +
                "style=\"$style\" />\n"
    }

    private fun scaleFloatingImageSize(
        widthPt: Double,
        heightPt: Double,
        contentWidthPt: Double,
        contentHeightPt: Double
    ): Pair<Double, Double> {
        if (widthPt <= 0 || heightPt <= 0 || contentWidthPt <= 0 || contentHeightPt <= 0) {
            return Pair(5.0, 5.0)
        }

        val rawWidthPercent = widthPt / contentWidthPt * 100
        val rawHeightPercent = heightPt / contentHeightPt * 100
        val maxWidthPercent = 60.0
        val maxHeightPercent = 40.0

        val scale = minOf(
            1.0,
            maxWidthPercent / rawWidthPercent,
            maxHeightPercent / rawHeightPercent
        )

        val widthPercent = (rawWidthPercent * scale).coerceAtLeast(1.0)
        val heightPercent = (rawHeightPercent * scale).coerceAtLeast(1.0)
        return Pair(widthPercent, heightPercent)
    }

    /**
     * 获取图片的MIME类型
     */
    private fun getPictureMimeType(pictureData: XWPFPictureData): String {
        return when (pictureData.pictureType) {
            org.apache.poi.xwpf.usermodel.Document.PICTURE_TYPE_PNG -> "image/png"
            org.apache.poi.xwpf.usermodel.Document.PICTURE_TYPE_JPEG -> "image/jpeg"
            org.apache.poi.xwpf.usermodel.Document.PICTURE_TYPE_GIF -> "image/gif"
            org.apache.poi.xwpf.usermodel.Document.PICTURE_TYPE_BMP -> "image/bmp"
            org.apache.poi.xwpf.usermodel.Document.PICTURE_TYPE_TIFF -> "image/tiff"
            org.apache.poi.xwpf.usermodel.Document.PICTURE_TYPE_WMF -> "image/x-wmf"
            org.apache.poi.xwpf.usermodel.Document.PICTURE_TYPE_EMF -> "image/x-emf"
            else -> {
                val fileName = pictureData.fileName.lowercase()
                when {
                    fileName.endsWith(".png") -> "image/png"
                    fileName.endsWith(".jpg") || fileName.endsWith(".jpeg") -> "image/jpeg"
                    fileName.endsWith(".gif") -> "image/gif"
                    fileName.endsWith(".bmp") -> "image/bmp"
                    else -> "image/png"
                }
            }
        }
    }

    /**
     * 通过 relationId 查找图片数据
     */
    private fun findPictureDataByRelationId(
        relationId: String,
        document: XWPFDocument,
        allPictures: List<XWPFPictureData>
    ): XWPFPictureData? {
        try {
            val part = document.packagePart
            val relationship = part?.getRelationship(relationId)
            val targetUri = relationship?.targetURI?.toString() ?: return null

            for (pictureData in allPictures) {
                if (targetUri.contains(pictureData.fileName)) {
                    return pictureData
                }
            }

            // 尝试通过索引匹配
            val indexMatch = Regex("rId(\\d+)").find(relationId)
            if (indexMatch != null) {
                val index = indexMatch.groupValues[1].toIntOrNull()
                if (index != null && index > 0 && index <= allPictures.size) {
                    return allPictures[index - 1]
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "通过relationId查找图片失败: $relationId, ${e.message}")
        }
        return null
    }

    /**
     * 从 XWPFRun 中提取 Drawing 元素包含的内联图片
     * 注意：此方法只处理 inline 图片，浮动图片(anchor)由 extractFloatingImagesFromParagraph 处理
     *
     * @param run 文本片段
     * @param document 用于通过 rId 查找图片数据
     * @return 提取的图片HTML列表
     */
    private fun extractDrawingImages(run: XWPFRun, document: XWPFDocument): List<String> {
        val images = mutableListOf<String>()
        try {
            val ctr = run.ctr ?: return images
            val allPictures = document.allPictures

            val drawingList = ctr.drawingList
            for (drawing in drawingList) {
                // 只处理 inline 元素（内联图片）
                // anchor 元素（浮动图片）由 extractFloatingImagesFromParagraph 单独处理
                val inlineList = drawing.inlineList
                for (inline in inlineList) {
                    val embedId = extractEmbedIdFromGraphic(inline?.graphic)
                    if (embedId != null) {
                        val extent = inline?.extent
                        val widthPt = extent?.cx?.toDouble()?.div(EMU_PER_POINT)
                        val heightPt = extent?.cy?.toDouble()?.div(EMU_PER_POINT)
                        val imageHtml = convertRelationIdToImageHtml(
                            embedId,
                            document,
                            allPictures,
                            widthPt,
                            heightPt
                        )
                        if (imageHtml != null) {
                            images.add(imageHtml)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "提取Drawing图片失败: ${e.message}")
        }
        return images
    }

    /**
     * 从 Graphic 元素中提取图片的 embed ID (rId)
     * 通过 XML 字符串解析来获取 blip 元素的 embed 属性
     */
    private fun extractEmbedIdFromGraphic(graphic: org.openxmlformats.schemas.drawingml.x2006.main.CTGraphicalObject?): String? {
        if (graphic == null) return null
        try {
            // 将 graphic 转换为 XML 字符串，然后解析出 embed 属性
            val xmlText = graphic.toString()
            // 查找 r:embed="rIdX" 或 embed="rIdX" 模式
            val embedPattern = Regex("""(?:r:)?embed\s*=\s*["']([^"']+)["']""")
            val match = embedPattern.find(xmlText)
            return match?.groupValues?.get(1)
        } catch (e: Exception) {
            Log.w(TAG, "解析graphic的embedId失败: ${e.message}")
        }
        return null
    }

    /**
     * 通过 relationId (rId) 查找图片数据并转换为HTML
     */
    private fun convertRelationIdToImageHtml(
        relationId: String,
        document: XWPFDocument,
        allPictures: List<XWPFPictureData>,
        widthPt: Double? = null,
        heightPt: Double? = null
    ): String? {
        try {
            // 通过 document 的 part 获取 relation 对应的图片
            val part = document.packagePart
            val relationship = part?.getRelationship(relationId)
            val targetUri = relationship?.targetURI?.toString() ?: return null

            // 在 allPictures 中查找匹配的图片
            for (pictureData in allPictures) {
                if (targetUri.contains(pictureData.fileName)) {
                    return convertPictureDataToHtml(pictureData, widthPt, heightPt)
                }
            }

            // 如果没找到，尝试直接使用 relationId 索引
            // 某些情况下 rId 的数字部分对应图片索引
            val indexMatch = Regex("rId(\\d+)").find(relationId)
            if (indexMatch != null) {
                val index = indexMatch.groupValues[1].toIntOrNull()
                if (index != null && index > 0 && index <= allPictures.size) {
                    return convertPictureDataToHtml(allPictures[index - 1], widthPt, heightPt)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "通过relationId获取图片失败: $relationId, ${e.message}")
        }
        return null
    }

    /**
     * 将 XWPFPictureData 转换为 HTML img 标签
     */
    private fun convertPictureDataToHtml(
        pictureData: XWPFPictureData,
        widthPt: Double? = null,
        heightPt: Double? = null
    ): String {
        val data = pictureData.data ?: return ""

        // 确定 MIME 类型
        val mimeType = when (pictureData.pictureType) {
            org.apache.poi.xwpf.usermodel.Document.PICTURE_TYPE_PNG -> "image/png"
            org.apache.poi.xwpf.usermodel.Document.PICTURE_TYPE_JPEG -> "image/jpeg"
            org.apache.poi.xwpf.usermodel.Document.PICTURE_TYPE_GIF -> "image/gif"
            org.apache.poi.xwpf.usermodel.Document.PICTURE_TYPE_BMP -> "image/bmp"
            org.apache.poi.xwpf.usermodel.Document.PICTURE_TYPE_TIFF -> "image/tiff"
            org.apache.poi.xwpf.usermodel.Document.PICTURE_TYPE_WMF -> "image/x-wmf"
            org.apache.poi.xwpf.usermodel.Document.PICTURE_TYPE_EMF -> "image/x-emf"
            else -> {
                // 尝试通过文件名扩展名判断
                val fileName = pictureData.fileName.lowercase()
                when {
                    fileName.endsWith(".png") -> "image/png"
                    fileName.endsWith(".jpg") || fileName.endsWith(".jpeg") -> "image/jpeg"
                    fileName.endsWith(".gif") -> "image/gif"
                    fileName.endsWith(".bmp") -> "image/bmp"
                    else -> "image/png"
                }
            }
        }

        val base64 = Base64.encodeToString(data, Base64.NO_WRAP)
        val styleParts = mutableListOf<String>()
        if (widthPt != null && widthPt > 0) {
            styleParts.add("width: ${String.format("%.2f", widthPt)}pt")
            if (heightPt != null && heightPt > 0) {
                styleParts.add("height: ${String.format("%.2f", heightPt)}pt")
            } else {
                styleParts.add("height: auto")
            }
        } else if (heightPt != null && heightPt > 0) {
            styleParts.add("height: ${String.format("%.2f", heightPt)}pt")
        }
        styleParts.add("max-width: 100%")
        return "<img class=\"word-image\" src=\"data:$mimeType;base64,$base64\" style=\"${styleParts.joinToString("; ")}\" />"
    }

    /**
     * 转换Run（文本片段）为HTML，保留格式
     * @param run 文本片段
     * @param document 用于获取图片数据（处理Drawing中引用的图片）
     */
    private fun convertRunToHtml(run: XWPFRun, document: XWPFDocument? = null, tabState: TabState? = null): String {
        val sb = StringBuilder()

        // 1. 处理内联图片 (embeddedPictures)
        for (picture in run.embeddedPictures) {
            val imageHtml = convertPictureToHtml(picture)
            sb.append(imageHtml)
        }

        // 2. 处理 Drawing 中的图片（印章、浮动图片等）
        if (document != null) {
            val drawingImages = extractDrawingImages(run, document)
            for (imageHtml in drawingImages) {
                sb.append(imageHtml)
            }
        }

        // 处理文本
        val text = run.text() ?: ""
        val tabCount = run.ctr?.tabList?.size ?: 0
        if (text.isEmpty()) {
            if (tabCount > 0 && tabState != null) {
                repeat(tabCount) {
                    sb.append(buildTabPlaceholder(tabState))
                }
            }
            return sb.toString()
        }

        val parts = text.split("\t")
        for (index in parts.indices) {
            val part = parts[index]
            if (part.isNotEmpty()) {
                sb.append(buildStyledTextHtml(run, part))
            }
            if (index < parts.size - 1 && tabState != null) {
                sb.append(buildTabPlaceholder(tabState))
            }
        }

        if (tabCount > parts.size - 1 && tabState != null) {
            repeat(tabCount - (parts.size - 1)) {
                sb.append(buildTabPlaceholder(tabState))
            }
        }

        return sb.toString()
    }

    private fun buildTabPlaceholder(tabState: TabState): String {
        val index = tabState.index++
        return "<span class=\"tab-placeholder\" data-tab-index=\"$index\"></span>"
    }

    private fun buildStyledTextHtml(run: XWPFRun, text: String): String {
        if (text.isEmpty()) return ""

        val styles = mutableListOf<String>()
        val cssStyles = mutableListOf<String>()

        if (run.isBold) {
            styles.add("bold")
        }

        if (run.isItalic) {
            styles.add("italic")
        }

        if (run.underline != UnderlinePatterns.NONE) {
            styles.add("underline")
        }

        if (run.isStrikeThrough) {
            styles.add("strike")
        }

        val fontSize = run.fontSizeAsDouble
        if (fontSize != null && fontSize > 0) {
            cssStyles.add("font-size: ${fontSize}pt")
        }

        val color = run.color
        if (color != null && color != "000000") {
            cssStyles.add("color: #$color")
        }

        val fontFamily = run.fontFamily
        if (fontFamily != null) {
            cssStyles.add("font-family: '$fontFamily', serif")
        }

        val escapedText = escapeHtml(text)
        if (styles.isEmpty() && cssStyles.isEmpty()) {
            return escapedText
        }

        val sb = StringBuilder()
        sb.append("<span")
        if (styles.isNotEmpty()) {
            sb.append(" class=\"${styles.joinToString(" ")}\"")
        }
        if (cssStyles.isNotEmpty()) {
            sb.append(" style=\"${cssStyles.joinToString("; ")}\"")
        }
        sb.append(">")
        sb.append(escapedText)
        sb.append("</span>")
        return sb.toString()
    }

    /**
     * 转换图片为HTML（Base64内嵌）
     */
    private fun convertPictureToHtml(picture: XWPFPicture): String {
        return try {
            val pictureData = picture.pictureData ?: return ""
            val data = pictureData.data ?: return ""

            // 获取图片类型
            val mimeType = when (pictureData.pictureType) {
                org.apache.poi.xwpf.usermodel.Document.PICTURE_TYPE_PNG -> "image/png"
                org.apache.poi.xwpf.usermodel.Document.PICTURE_TYPE_JPEG -> "image/jpeg"
                org.apache.poi.xwpf.usermodel.Document.PICTURE_TYPE_GIF -> "image/gif"
                org.apache.poi.xwpf.usermodel.Document.PICTURE_TYPE_BMP -> "image/bmp"
                else -> "image/png"
            }

            // 转换为Base64
            val base64 = Base64.encodeToString(data, Base64.NO_WRAP)

            // 获取图片尺寸
            val width = picture.width
            val widthStyle = if (width > 0) {
                val widthPt = width / 9525.0 // EMU to points
                "max-width: ${widthPt.toInt()}pt"
            } else {
                "max-width: 100%"
            }

            "<img class=\"word-image\" src=\"data:$mimeType;base64,$base64\" style=\"$widthStyle\" />"
        } catch (e: Exception) {
            Log.w(TAG, "转换图片失败", e)
            ""
        }
    }

    /**
     * 转换表格为HTML
     */
    private fun convertTableToHtml(table: XWPFTable): String {
        val sb = StringBuilder()
        sb.append("<table class=\"word-table\">\n")

        for ((rowIndex, row) in table.rows.withIndex()) {
            sb.append("<tr>\n")
            for (cell in row.tableCells) {
                val cellText = cell.text?.trim() ?: ""
                val tag = if (rowIndex == 0) "th" else "td"

                // 获取单元格样式
                val cellStyles = mutableListOf<String>()

                // 垂直对齐
                try {
                    val vAlign = cell.verticalAlignment
                    when (vAlign) {
                        org.apache.poi.xwpf.usermodel.XWPFTableCell.XWPFVertAlign.CENTER ->
                            cellStyles.add("vertical-align: middle")
                        org.apache.poi.xwpf.usermodel.XWPFTableCell.XWPFVertAlign.BOTTOM ->
                            cellStyles.add("vertical-align: bottom")
                        else -> {}
                    }
                } catch (e: Exception) { /* ignore */ }

                val styleAttr = if (cellStyles.isNotEmpty()) {
                    " style=\"${cellStyles.joinToString("; ")}\""
                } else ""

                sb.append("<$tag$styleAttr>")
                sb.append(escapeHtml(cellText).replace("\n", "<br>"))
                sb.append("</$tag>\n")
            }
            sb.append("</tr>\n")
        }

        sb.append("</table>\n")
        return sb.toString()
    }

    /**
     * 将Excel文档转换为HTML字符串
     * 支持完整的表格结构、单元格样式和合并单元格
     */
    suspend fun convertExcelToHtml(excelFile: File): Result<String> = withContext(Dispatchers.IO) {
        try {
            if (!excelFile.exists()) {
                return@withContext Result.failure(Exception("Excel文件不存在"))
            }

            FileInputStream(excelFile).use { fis ->
                val workbook = XSSFWorkbook(fis)
                val htmlBuilder = StringBuilder()

                // HTML头部 - 模拟Excel界面
                htmlBuilder.append(generateExcelHtmlHead())

                // 生成工作表标签栏
                if (workbook.numberOfSheets > 1) {
                    htmlBuilder.append("<div class=\"sheet-tabs\">\n")
                    for (i in 0 until workbook.numberOfSheets) {
                        val sheetName = workbook.getSheetAt(i).sheetName ?: "Sheet${i + 1}"
                        val activeClass = if (i == 0) " active" else ""
                        htmlBuilder.append("<div class=\"sheet-tab$activeClass\" onclick=\"showSheet($i)\">")
                        htmlBuilder.append(escapeHtml(sheetName))
                        htmlBuilder.append("</div>\n")
                    }
                    htmlBuilder.append("</div>\n")
                }

                // 遍历所有工作表
                for (sheetIndex in 0 until workbook.numberOfSheets) {
                    val sheet = workbook.getSheetAt(sheetIndex)
                    val sheetName = sheet.sheetName ?: "Sheet${sheetIndex + 1}"
                    val displayStyle = if (sheetIndex == 0) "" else " style=\"display:none;\""

                    htmlBuilder.append("<div class=\"sheet-content\" id=\"sheet-$sheetIndex\"$displayStyle>\n")

                    // 收集合并单元格信息
                    val mergedRegions = mutableListOf<CellRangeAddress>()
                    for (i in 0 until sheet.numMergedRegions) {
                        mergedRegions.add(sheet.getMergedRegion(i))
                    }

                    // 创建一个集合记录被合并的单元格（非首单元格）
                    val mergedCells = mutableSetOf<Pair<Int, Int>>()
                    val mergeStartCells = mutableMapOf<Pair<Int, Int>, CellRangeAddress>()
                    for (region in mergedRegions) {
                        mergeStartCells[Pair(region.firstRow, region.firstColumn)] = region
                        for (r in region.firstRow..region.lastRow) {
                            for (c in region.firstColumn..region.lastColumn) {
                                if (r != region.firstRow || c != region.firstColumn) {
                                    mergedCells.add(Pair(r, c))
                                }
                            }
                        }
                    }

                    htmlBuilder.append("<div class=\"table-container\">\n")
                    htmlBuilder.append("<table class=\"excel-table\">\n")

                    // 获取实际数据范围
                    val firstRow = sheet.firstRowNum
                    val dataLastRow = minOf(sheet.lastRowNum, firstRow + 500) // 限制最多500行数据

                    // 计算数据的最大列数
                    var dataCols = 0
                    for (rowIndex in firstRow..dataLastRow) {
                        val row = sheet.getRow(rowIndex)
                        if (row != null) {
                            dataCols = maxOf(dataCols, row.lastCellNum.toInt())
                        }
                    }
                    dataCols = minOf(dataCols, 50) // 限制最多50列数据

                    // 扩展显示范围：增加额外的空白行和列，便于用户缩放浏览
                    val extraCols = 10 // 额外显示10列空白
                    val extraRows = 20 // 额外显示20行空白
                    val displayCols = maxOf(dataCols + extraCols, 15) // 至少显示15列
                    val displayRows = maxOf(dataLastRow + extraRows, 30) // 至少显示30行

                    // 列标题行（A, B, C...）
                    htmlBuilder.append("<tr class=\"col-header-row\">\n")
                    htmlBuilder.append("<th class=\"row-header corner-cell\"></th>\n") // 左上角空单元格
                    for (colIndex in 0 until displayCols) {
                        val colName = getExcelColumnName(colIndex)
                        htmlBuilder.append("<th class=\"col-header\">$colName</th>\n")
                    }
                    htmlBuilder.append("</tr>\n")

                    // 数据行 + 空白行
                    for (rowIndex in 0 until displayRows) {
                        val row = if (rowIndex <= dataLastRow) sheet.getRow(rowIndex) else null
                        htmlBuilder.append("<tr>\n")

                        // 行号
                        htmlBuilder.append("<td class=\"row-header\">${rowIndex + 1}</td>\n")

                        for (colIndex in 0 until displayCols) {
                            // 检查是否是被合并的单元格（非首单元格）
                            if (mergedCells.contains(Pair(rowIndex, colIndex))) {
                                continue // 跳过被合并的单元格
                            }

                            val cell = row?.getCell(colIndex)
                            val cellValue = getCellValueAsString(cell)

                            // 检查是否是合并区域的首单元格
                            val mergeRegion = mergeStartCells[Pair(rowIndex, colIndex)]
                            val colspan = mergeRegion?.let { it.lastColumn - it.firstColumn + 1 } ?: 1
                            val rowspan = mergeRegion?.let { it.lastRow - it.firstRow + 1 } ?: 1

                            // 获取单元格样式
                            val cellStyles = getCellStyles(cell)

                            val spanAttrs = StringBuilder()
                            if (colspan > 1) spanAttrs.append(" colspan=\"$colspan\"")
                            if (rowspan > 1) spanAttrs.append(" rowspan=\"$rowspan\"")

                            htmlBuilder.append("<td$spanAttrs$cellStyles>")
                            htmlBuilder.append(escapeHtml(cellValue))
                            htmlBuilder.append("</td>\n")
                        }
                        htmlBuilder.append("</tr>\n")
                    }

                    htmlBuilder.append("</table>\n")
                    htmlBuilder.append("</div>\n") // .table-container
                    htmlBuilder.append("</div>\n") // .sheet-content
                }

                // JavaScript for sheet switching
                htmlBuilder.append("""
<script>
function showSheet(index) {
    var contents = document.querySelectorAll('.sheet-content');
    var tabs = document.querySelectorAll('.sheet-tab');
    for (var i = 0; i < contents.length; i++) {
        contents[i].style.display = (i === index) ? 'block' : 'none';
        tabs[i].className = 'sheet-tab' + (i === index ? ' active' : '');
    }
}
</script>
""")

                // HTML尾部
                htmlBuilder.append("</body>\n</html>")

                workbook.close()

                Log.d(TAG, "Excel转HTML成功（增强版），共 ${workbook.numberOfSheets} 个工作表")
                Result.success(htmlBuilder.toString())
            }
        } catch (e: Exception) {
            Log.e(TAG, "Excel转HTML失败", e)
            Result.failure(e)
        }
    }

    /**
     * 将单页Excel文档转换为HTML内容片段（用于流式显示）
     * 不包含完整的HTML文档结构，只返回表格内容
     *
     * @param excelFile 单页Excel文件
     * @return HTML内容片段（表格）
     */
    suspend fun convertExcelPageToHtml(excelFile: File): Result<String> = withContext(Dispatchers.IO) {
        try {
            if (!excelFile.exists()) {
                return@withContext Result.failure(Exception("Excel文件不存在"))
            }

            FileInputStream(excelFile).use { fis ->
                val workbook = XSSFWorkbook(fis)
                val htmlBuilder = StringBuilder()

                // 只处理第一个工作表
                if (workbook.numberOfSheets > 0) {
                    val sheet = workbook.getSheetAt(0)

                    // 收集合并单元格信息
                    val mergedRegions = mutableListOf<CellRangeAddress>()
                    for (i in 0 until sheet.numMergedRegions) {
                        mergedRegions.add(sheet.getMergedRegion(i))
                    }

                    val mergedCells = mutableSetOf<Pair<Int, Int>>()
                    val mergeStartCells = mutableMapOf<Pair<Int, Int>, CellRangeAddress>()
                    for (region in mergedRegions) {
                        mergeStartCells[Pair(region.firstRow, region.firstColumn)] = region
                        for (r in region.firstRow..region.lastRow) {
                            for (c in region.firstColumn..region.lastColumn) {
                                if (r != region.firstRow || c != region.firstColumn) {
                                    mergedCells.add(Pair(r, c))
                                }
                            }
                        }
                    }

                    htmlBuilder.append("<table class=\"excel-table\">\n")

                    val firstRow = sheet.firstRowNum
                    val dataLastRow = minOf(sheet.lastRowNum, firstRow + 100)

                    var dataCols = 0
                    for (rowIndex in firstRow..dataLastRow) {
                        val row = sheet.getRow(rowIndex)
                        if (row != null) {
                            dataCols = maxOf(dataCols, row.lastCellNum.toInt())
                        }
                    }
                    dataCols = minOf(dataCols, 30)

                    // 列标题行
                    htmlBuilder.append("<tr class=\"col-header-row\">\n")
                    htmlBuilder.append("<th class=\"row-header corner-cell\"></th>\n")
                    for (colIndex in 0 until dataCols) {
                        val colName = getExcelColumnName(colIndex)
                        htmlBuilder.append("<th class=\"col-header\">$colName</th>\n")
                    }
                    htmlBuilder.append("</tr>\n")

                    // 数据行
                    for (rowIndex in firstRow..dataLastRow) {
                        val row = sheet.getRow(rowIndex)
                        htmlBuilder.append("<tr>\n")
                        htmlBuilder.append("<td class=\"row-header\">${rowIndex + 1}</td>\n")

                        for (colIndex in 0 until dataCols) {
                            if (mergedCells.contains(Pair(rowIndex, colIndex))) {
                                continue
                            }

                            val cell = row?.getCell(colIndex)
                            val cellValue = getCellValueAsString(cell)

                            val mergeRegion = mergeStartCells[Pair(rowIndex, colIndex)]
                            val colspan = mergeRegion?.let { it.lastColumn - it.firstColumn + 1 } ?: 1
                            val rowspan = mergeRegion?.let { it.lastRow - it.firstRow + 1 } ?: 1
                            val cellStyles = getCellStyles(cell)

                            val spanAttrs = StringBuilder()
                            if (colspan > 1) spanAttrs.append(" colspan=\"$colspan\"")
                            if (rowspan > 1) spanAttrs.append(" rowspan=\"$rowspan\"")

                            htmlBuilder.append("<td$spanAttrs$cellStyles>")
                            htmlBuilder.append(escapeHtml(cellValue))
                            htmlBuilder.append("</td>\n")
                        }
                        htmlBuilder.append("</tr>\n")
                    }

                    htmlBuilder.append("</table>\n")
                }

                workbook.close()

                Log.d(TAG, "单页Excel转HTML内容片段成功")
                Result.success(htmlBuilder.toString())
            }
        } catch (e: Exception) {
            Log.e(TAG, "单页Excel转HTML失败", e)
            Result.failure(e)
        }
    }

    /**
     * 生成流式显示用的Excel基础HTML结构
     * 使用与原有预览相同的Excel表格样式
     *
     * @param pageCount 总页数
     * @return 带占位符的完整HTML文档
     */
    fun generateStreamingExcelHtml(pageCount: Int): String {
        return """
<!DOCTYPE html>
<html>
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=0.6, maximum-scale=4.0, user-scalable=yes">
    <style>
        * { box-sizing: border-box; margin: 0; padding: 0; }

        html, body {
            font-family: 'Segoe UI', 'Microsoft YaHei', '微软雅黑', Arial, sans-serif;
            font-size: 11pt;
            background: #e0e0e0;
            min-height: 100vh;
        }

        /* 工作表标签栏 */
        .sheet-tabs {
            display: flex;
            background: #217346;
            padding: 0 8px;
            overflow-x: auto;
            -webkit-overflow-scrolling: touch;
            position: sticky;
            top: 0;
            z-index: 10;
        }

        .sheet-tab {
            padding: 10px 20px;
            color: rgba(255,255,255,0.8);
            cursor: pointer;
            white-space: nowrap;
            font-size: 13px;
            border-bottom: 3px solid transparent;
            transition: all 0.2s;
        }

        .sheet-tab:hover {
            color: white;
            background: rgba(255,255,255,0.1);
        }

        .sheet-tab.active {
            color: white;
            background: rgba(255,255,255,0.2);
            border-bottom-color: white;
            font-weight: 500;
        }

        /* 工作表内容容器 */
        .sheet-content {
            background: white;
            display: none;
        }

        /* 表格容器 - 支持滚动 */
        .table-container {
            overflow: auto;
            -webkit-overflow-scrolling: touch;
            background: white;
            max-height: calc(100vh - 44px);
            min-height: 200px;
        }

        /* 加载占位符 */
        .loading-placeholder {
            display: flex;
            align-items: center;
            justify-content: center;
            min-height: 200px;
            padding: 60px 0;
        }
        .loading-text {
            color: #999;
            font-size: 14px;
        }

        /* Excel表格样式 */
        .excel-table {
            border-collapse: collapse;
            font-size: 12px;
            white-space: nowrap;
            background: white;
        }

        .excel-table th,
        .excel-table td {
            border: 1px solid #e0e0e0;
            padding: 3px 6px;
            min-width: 72px;
            height: 22px;
            max-width: 300px;
            overflow: hidden;
            text-overflow: ellipsis;
            vertical-align: middle;
        }

        /* 空单元格样式 */
        .excel-table td:empty {
            background: white;
        }

        /* 列标题（A, B, C...） */
        .col-header-row {
            position: sticky;
            top: 0;
            z-index: 2;
        }

        .col-header {
            background: #f3f3f3;
            color: #444;
            font-weight: normal;
            text-align: center;
            border: 1px solid #c8c8c8;
            min-width: 72px;
            height: 20px;
            font-size: 11px;
        }

        /* 行号 */
        .row-header {
            background: #f3f3f3;
            color: #444;
            font-weight: normal;
            text-align: center;
            width: 46px;
            min-width: 46px;
            max-width: 46px;
            border: 1px solid #c8c8c8;
            position: sticky;
            left: 0;
            z-index: 1;
            font-size: 11px;
        }

        /* 左上角固定单元格 */
        .corner-cell {
            z-index: 3;
            background: #f3f3f3;
        }

        /* 选中行/列高亮效果 */
        .excel-table tr:hover td:not(.row-header) {
            background-color: #f5f9fe;
        }

        .excel-table td:hover {
            background-color: #e8f4fc !important;
            outline: 1px solid #4a90d9;
            outline-offset: -1px;
        }

        /* 单元格对齐 */
        .align-left { text-align: left; }
        .align-center { text-align: center; }
        .align-right { text-align: right; }

        /* 文本样式 */
        .bold { font-weight: bold; }
        .italic { font-style: italic; }
        .underline { text-decoration: underline; }
    </style>
</head>
<body>
<div class="sheet-tabs" id="sheet-tabs"></div>
<div id="sheet-container">
    <div class="loading-placeholder" id="sheet-loading">
        <div class="loading-text">正在加载表格...</div>
    </div>
</div>
<script>
function showSheet(index) {
    var contents = document.querySelectorAll('.sheet-content');
    var tabs = document.querySelectorAll('.sheet-tab');
    for (var i = 0; i < contents.length; i++) {
        contents[i].style.display = (i === index) ? 'block' : 'none';
        if (tabs[i]) {
            tabs[i].className = 'sheet-tab' + (i === index ? ' active' : '');
        }
    }
}

function ensureSheet(pageIndex) {
    var sheetId = 'sheet-' + pageIndex;
    var existing = document.getElementById(sheetId);
    if (existing) {
        return existing;
    }

    var container = document.getElementById('sheet-container');
    var tabs = document.getElementById('sheet-tabs');
    var loading = document.getElementById('sheet-loading');
    if (loading) {
        loading.parentNode.removeChild(loading);
    }

    var sheet = document.createElement('div');
    sheet.className = 'sheet-content';
    sheet.id = sheetId;
    var tableContainer = document.createElement('div');
    tableContainer.className = 'table-container';
    tableContainer.innerHTML =
        '<div class="loading-placeholder"><div class="loading-text">表格加载中...</div></div>';
    sheet.appendChild(tableContainer);
    container.appendChild(sheet);

    var tab = document.createElement('div');
    tab.className = 'sheet-tab';
    tab.textContent = 'page' + (pageIndex + 1);
    tab.onclick = function() { showSheet(pageIndex); };
    tabs.appendChild(tab);

    if (document.querySelectorAll('.sheet-content').length === 1) {
        showSheet(0);
    }

    return sheet;
}

// 替换指定页面内容（pageIndex是0-based）
function replacePage(pageIndex, htmlContent) {
    var sheet = ensureSheet(pageIndex);
    var container = sheet.querySelector('.table-container');
    if (container) {
        container.innerHTML = htmlContent;
    }
}
</script>
</body>
</html>
""".trimIndent()
    }

    /**
     * 生成Excel HTML头部样式 - 模拟Excel界面
     */
    private fun generateExcelHtmlHead(): String {
        return """
<!DOCTYPE html>
<html>
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=0.6, maximum-scale=4.0, user-scalable=yes">
    <style>
        * { box-sizing: border-box; margin: 0; padding: 0; }

        html, body {
            font-family: 'Segoe UI', 'Microsoft YaHei', '微软雅黑', Arial, sans-serif;
            font-size: 11pt;
            background: #e0e0e0;
            min-height: 100vh;
        }

        /* 工作表标签栏 */
        .sheet-tabs {
            display: flex;
            background: #217346;
            padding: 0 8px;
            overflow-x: auto;
            -webkit-overflow-scrolling: touch;
            position: sticky;
            bottom: 0;
            z-index: 10;
        }

        .sheet-tab {
            padding: 10px 20px;
            color: rgba(255,255,255,0.8);
            cursor: pointer;
            white-space: nowrap;
            font-size: 13px;
            border-bottom: 3px solid transparent;
            transition: all 0.2s;
        }

        .sheet-tab:hover {
            color: white;
            background: rgba(255,255,255,0.1);
        }

        .sheet-tab.active {
            color: white;
            background: rgba(255,255,255,0.2);
            border-bottom-color: white;
            font-weight: 500;
        }

        /* 工作表内容容器 */
        .sheet-content {
            background: white;
        }

        /* 表格容器 - 支持滚动 */
        .table-container {
            overflow: auto;
            -webkit-overflow-scrolling: touch;
            max-height: calc(100vh - 44px);
            background: white;
        }

        /* Excel表格样式 */
        .excel-table {
            border-collapse: collapse;
            font-size: 12px;
            white-space: nowrap;
            background: white;
        }

        .excel-table th,
        .excel-table td {
            border: 1px solid #e0e0e0;
            padding: 3px 6px;
            min-width: 72px;
            height: 22px;
            max-width: 300px;
            overflow: hidden;
            text-overflow: ellipsis;
            vertical-align: middle;
        }

        /* 空单元格样式 */
        .excel-table td:empty {
            background: white;
        }

        /* 列标题（A, B, C...） */
        .col-header-row {
            position: sticky;
            top: 0;
            z-index: 2;
        }

        .col-header {
            background: #f3f3f3;
            color: #444;
            font-weight: normal;
            text-align: center;
            border: 1px solid #c8c8c8;
            min-width: 72px;
            height: 20px;
            font-size: 11px;
        }

        /* 行号 */
        .row-header {
            background: #f3f3f3;
            color: #444;
            font-weight: normal;
            text-align: center;
            width: 46px;
            min-width: 46px;
            max-width: 46px;
            border: 1px solid #c8c8c8;
            position: sticky;
            left: 0;
            z-index: 1;
            font-size: 11px;
        }

        /* 左上角固定单元格 */
        .corner-cell {
            z-index: 3;
            background: #f3f3f3;
        }

        /* 选中行/列高亮效果 */
        .excel-table tr:hover td:not(.row-header) {
            background-color: #f5f9fe;
        }

        .excel-table td:hover {
            background-color: #e8f4fc !important;
            outline: 1px solid #4a90d9;
            outline-offset: -1px;
        }

        /* 单元格对齐 */
        .align-left { text-align: left; }
        .align-center { text-align: center; }
        .align-right { text-align: right; }

        /* 单元格文本样式 */
        .bold { font-weight: bold; }
        .italic { font-style: italic; }
        .underline { text-decoration: underline; }

        /* 移动端适配 */
        @media screen and (max-width: 600px) {
            .excel-table th,
            .excel-table td {
                padding: 2px 4px;
                font-size: 11px;
                min-width: 60px;
            }
        }
    </style>
</head>
<body>
"""
    }

    /**
     * 获取Excel列名 (0->A, 1->B, ... 25->Z, 26->AA, ...)
     */
    private fun getExcelColumnName(colIndex: Int): String {
        val sb = StringBuilder()
        var index = colIndex
        while (index >= 0) {
            sb.insert(0, ('A' + (index % 26)))
            index = index / 26 - 1
        }
        return sb.toString()
    }

    /**
     * 获取单元格样式属性
     * 注意：Android没有java.awt包，因此不能使用POI的颜色相关API（会触发NoClassDefFoundError）
     * 只处理不依赖java.awt的样式属性
     */
    private fun getCellStyles(cell: org.apache.poi.ss.usermodel.Cell?): String {
        if (cell == null) return ""

        val classes = mutableListOf<String>()

        try {
            val cellStyle = cell.cellStyle as? XSSFCellStyle ?: return ""

            // 字体样式（不涉及颜色）
            try {
                val font = cell.sheet.workbook.getFontAt(cellStyle.fontIndex)
                if (font != null) {
                    // 加粗
                    if (font.bold) {
                        classes.add("bold")
                    }
                    // 斜体
                    if (font.italic) {
                        classes.add("italic")
                    }
                    // 下划线
                    if (font.underline != org.apache.poi.ss.usermodel.Font.U_NONE) {
                        classes.add("underline")
                    }
                }
            } catch (e: Exception) {
                // 忽略字体获取错误
            }

            // 水平对齐
            when (cellStyle.alignment) {
                HorizontalAlignment.CENTER, HorizontalAlignment.CENTER_SELECTION -> classes.add("align-center")
                HorizontalAlignment.RIGHT -> classes.add("align-right")
                else -> {} // 默认左对齐
            }

        } catch (e: Exception) {
            Log.w(TAG, "获取单元格样式失败", e)
        }

        return if (classes.isNotEmpty()) {
            " class=\"${classes.joinToString(" ")}\""
        } else {
            ""
        }
    }

    /**
     * 获取单元格值为字符串
     */
    private fun getCellValueAsString(cell: org.apache.poi.ss.usermodel.Cell?): String {
        if (cell == null) return ""

        return try {
            when (cell.cellType) {
                org.apache.poi.ss.usermodel.CellType.STRING -> cell.stringCellValue ?: ""
                org.apache.poi.ss.usermodel.CellType.NUMERIC -> {
                    if (org.apache.poi.ss.usermodel.DateUtil.isCellDateFormatted(cell)) {
                        cell.localDateTimeCellValue?.toString() ?: ""
                    } else {
                        val value = cell.numericCellValue
                        if (value == value.toLong().toDouble()) {
                            value.toLong().toString()
                        } else {
                            value.toString()
                        }
                    }
                }
                org.apache.poi.ss.usermodel.CellType.BOOLEAN -> cell.booleanCellValue.toString()
                org.apache.poi.ss.usermodel.CellType.FORMULA -> {
                    try {
                        cell.stringCellValue ?: cell.numericCellValue.toString()
                    } catch (e: Exception) {
                        cell.cellFormula ?: ""
                    }
                }
                org.apache.poi.ss.usermodel.CellType.BLANK -> ""
                else -> ""
            }
        } catch (e: Exception) {
            Log.w(TAG, "读取单元格值失败", e)
            ""
        }
    }

    /**
     * 转义HTML特殊字符
     */
    private fun escapeHtml(text: String): String {
        return text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")
            .replace("\n", "<br>")
    }

    /**
     * 将HTML保存为本地文件
     */
    suspend fun saveHtmlToFile(html: String, fileName: String): File = withContext(Dispatchers.IO) {
        val previewDir = getPreviewDir()
        val htmlFile = File(previewDir, "$fileName.html")
        htmlFile.writeText(html, Charsets.UTF_8)
        htmlFile
    }

    private fun saveJsonToFile(json: String, fileName: String): File {
        val previewDir = getPreviewDir()
        val jsonFile = File(previewDir, "$fileName.json")
        jsonFile.writeText(json, Charsets.UTF_8)
        return jsonFile
    }

    private fun getPreviewDir(): File {
        val externalDir = context.getExternalFilesDir("office_preview")
        val dir = externalDir ?: File(context.cacheDir, "office_preview")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    private fun saveWordDebugJson(
        document: XWPFDocument,
        wordFile: File,
        floatingImages: List<FloatingImage>
    ) {
        try {
            val json = buildWordDebugJson(document, wordFile, floatingImages)
            val fileName = "word_debug_${wordFile.nameWithoutExtension}_${System.currentTimeMillis()}"
            val jsonFile = saveJsonToFile(json.toString(2), fileName)
            Log.d(TAG, "Word解析JSON已保存: ${jsonFile.absolutePath}")
        } catch (e: Exception) {
            Log.w(TAG, "保存Word解析JSON失败: ${e.message}")
        }
    }

    private fun buildWordDebugJson(
        document: XWPFDocument,
        wordFile: File,
        floatingImages: List<FloatingImage>
    ): JSONObject {
        val root = JSONObject()
        root.put("fileName", wordFile.name)
        root.put("filePath", wordFile.absolutePath)
        root.put("paragraphCount", document.paragraphs.size)
        root.put("tableCount", document.tables.size)

        val elements = JSONArray()
        val allPictures = document.allPictures
        var paragraphIndex = 0

        for (element in document.bodyElements) {
            when (element) {
                is XWPFParagraph -> {
                    val pObj = JSONObject()
                    pObj.put("type", "paragraph")
                    pObj.put("index", paragraphIndex)
                    pObj.put("text", element.text ?: "")
                    pObj.put("alignment", element.alignment?.toString() ?: "")

                    val runsArr = JSONArray()
                    for (run in element.runs) {
                        val runObj = JSONObject()
                        runObj.put("text", run.text() ?: "")
                        runObj.put("tabCount", run.ctr?.tabList?.size ?: 0)

                        val embeddedArr = JSONArray()
                        for (picture in run.embeddedPictures) {
                            val picObj = JSONObject()
                            val picData = picture.pictureData
                            picObj.put("fileName", picData?.fileName ?: "")
                            picObj.put("pictureType", picData?.pictureType ?: -1)
                            picObj.put("mimeType", picData?.let { getPictureMimeType(it) } ?: "")
                            picObj.put("widthEmu", picture.width)
                            picObj.put("heightEmu", picture.depth)
                            picObj.put("widthPt", picture.width.toDouble() / EMU_PER_POINT)
                            picObj.put("heightPt", picture.depth.toDouble() / EMU_PER_POINT)
                            embeddedArr.put(picObj)
                        }
                        runObj.put("embeddedPictures", embeddedArr)

                        val drawingArr = JSONArray()
                        val ctr = run.ctr
                        val drawingList = ctr?.drawingList ?: emptyList()
                        for (drawing in drawingList) {
                            val inlineList = drawing.inlineList
                            for (inline in inlineList) {
                                val embedId = extractEmbedIdFromGraphic(inline?.graphic) ?: continue
                                val picData = findPictureDataByRelationId(embedId, document, allPictures)
                                val extent = inline?.extent
                                val widthEmu = extent?.cx?.toLong() ?: 0L
                                val heightEmu = extent?.cy?.toLong() ?: 0L
                                val inlineObj = JSONObject()
                                inlineObj.put("embedId", embedId)
                                inlineObj.put("fileName", picData?.fileName ?: "")
                                inlineObj.put("pictureType", picData?.pictureType ?: -1)
                                inlineObj.put("mimeType", picData?.let { getPictureMimeType(it) } ?: "")
                                inlineObj.put("widthEmu", widthEmu)
                                inlineObj.put("heightEmu", heightEmu)
                                inlineObj.put("widthPt", widthEmu.toDouble() / EMU_PER_POINT)
                                inlineObj.put("heightPt", heightEmu.toDouble() / EMU_PER_POINT)
                                drawingArr.put(inlineObj)
                            }
                        }
                        runObj.put("drawingInline", drawingArr)

                        runsArr.put(runObj)
                    }
                    pObj.put("runs", runsArr)
                    elements.put(pObj)
                    paragraphIndex++
                }
                is XWPFTable -> {
                    val tObj = JSONObject()
                    tObj.put("type", "table")
                    tObj.put("rowCount", element.numberOfRows)
                    tObj.put("cellCount", element.numberOfRows.let { rows ->
                        if (rows <= 0) 0 else element.rows.sumOf { it.tableCells.size }
                    })
                    elements.put(tObj)
                }
            }
        }

        root.put("elements", elements)

        val floatingArr = JSONArray()
        for (img in floatingImages) {
            val imgObj = JSONObject()
            imgObj.put("mimeType", img.mimeType)
            imgObj.put("widthPt", img.widthPt)
            imgObj.put("heightPt", img.heightPt)
            imgObj.put("posXPt", img.posXPt)
            imgObj.put("posYPt", img.posYPt)
            imgObj.put("relativeFromH", img.relativeFromH)
            imgObj.put("relativeFromV", img.relativeFromV)
            imgObj.put("behindDoc", img.behindDoc)
            imgObj.put("relativeHeight", img.relativeHeight)
            imgObj.put("paragraphIndex", img.paragraphIndex)
            imgObj.put("totalParagraphs", img.totalParagraphs)
            floatingArr.put(imgObj)
        }
        root.put("floatingImages", floatingArr)

        return root
    }

    private fun saveDocDebugJson(document: HWPFDocument, wordFile: File, rawHtml: String? = null) {
        try {
            val json = buildDocDebugJson(document, wordFile, rawHtml)
            val fileName = "word_debug_${wordFile.nameWithoutExtension}_${System.currentTimeMillis()}"
            val jsonFile = saveJsonToFile(json.toString(2), fileName)
            Log.d(TAG, "Word解析JSON已保存: ${jsonFile.absolutePath}")
        } catch (e: Exception) {
            Log.w(TAG, "保存DOC解析JSON失败: ${e.message}")
        }
    }

    private fun buildDocDebugJson(document: HWPFDocument, wordFile: File, rawHtml: String? = null): JSONObject {
        val root = JSONObject()
        root.put("fileName", wordFile.name)
        root.put("filePath", wordFile.absolutePath)
        root.put("format", "doc")
        root.put("paragraphCount", document.range?.numParagraphs() ?: 0)

        val pictures = runCatching { document.picturesTable?.allPictures ?: emptyList<Picture>() }
            .getOrElse { emptyList() }
        root.put("pictureCount", pictures.size)

        val picArr = JSONArray()
        for (pic in pictures) {
            val picObj = JSONObject()
            picObj.put("mimeType", pic.mimeType ?: "")
            picObj.put("suggestFileExtension", pic.suggestFileExtension() ?: "")
            val dxaGoal = runCatching { pic.dxaGoal }.getOrDefault(-1)
            val dyaGoal = runCatching { pic.dyaGoal }.getOrDefault(-1)
            picObj.put("dxaGoal", dxaGoal)
            picObj.put("dyaGoal", dyaGoal)
            if (dxaGoal > 0) {
                picObj.put("widthPt", dxaGoal / 20.0)
            }
            if (dyaGoal > 0) {
                picObj.put("heightPt", dyaGoal / 20.0)
            }
            picObj.put("horizontalScalingFactor", runCatching { pic.horizontalScalingFactor }.getOrDefault(-1))
            picObj.put("verticalScalingFactor", runCatching { pic.verticalScalingFactor }.getOrDefault(-1))
            picObj.put("widthPx", pic.width)
            picObj.put("heightPx", pic.height)
            picArr.put(picObj)
        }
        root.put("pictures", picArr)

        val drawings = runCatching { document.officeDrawingsMain?.officeDrawings?.toList() ?: emptyList() }
            .getOrElse { emptyList() }
        val drawingArr = JSONArray()
        for (drawing in drawings) {
            val dObj = JSONObject()
            val left = drawing.rectangleLeft
            val right = drawing.rectangleRight
            val top = drawing.rectangleTop
            val bottom = drawing.rectangleBottom
            dObj.put("leftTwips", left)
            dObj.put("rightTwips", right)
            dObj.put("topTwips", top)
            dObj.put("bottomTwips", bottom)
            val widthTwips = right - left
            val heightTwips = bottom - top
            if (widthTwips > 0) {
                dObj.put("widthPt", widthTwips / 20.0)
            }
            if (heightTwips > 0) {
                dObj.put("heightPt", heightTwips / 20.0)
            }
            drawingArr.put(dObj)
        }
        root.put("officeDrawings", drawingArr)

        if (!rawHtml.isNullOrBlank()) {
            root.put("imgTags", extractImgTagInfo(rawHtml))
        }

        return root
    }

    private fun extractImgTagInfo(html: String): JSONArray {
        val result = JSONArray()
        val imgRegex = Regex("(?i)<img\\b[^>]*>")
        val widthRegex = Regex("(?i)\\bwidth\\s*=\\s*\"?([0-9.]+)\"?")
        val heightRegex = Regex("(?i)\\bheight\\s*=\\s*\"?([0-9.]+)\"?")
        val styleRegex = Regex("(?i)\\bstyle\\s*=\\s*\"([^\"]*)\"")
        val classRegex = Regex("(?i)\\bclass\\s*=\\s*\"([^\"]*)\"")

        imgRegex.findAll(html).forEachIndexed { index, match ->
            val tag = match.value
            val obj = JSONObject()
            obj.put("index", index)
            obj.put("tag", tag)
            obj.put("widthAttr", widthRegex.find(tag)?.groupValues?.get(1) ?: "")
            obj.put("heightAttr", heightRegex.find(tag)?.groupValues?.get(1) ?: "")
            obj.put("style", styleRegex.find(tag)?.groupValues?.get(1) ?: "")
            obj.put("class", classRegex.find(tag)?.groupValues?.get(1) ?: "")
            result.put(obj)
        }

        return result
    }

    private fun applyDocImageSizes(html: String, document: HWPFDocument): String {
        val drawings = runCatching { document.officeDrawingsMain?.officeDrawings?.toList() ?: emptyList() }
            .getOrElse { emptyList() }
        val pictures = runCatching { document.picturesTable?.allPictures?.toList() ?: emptyList<Picture>() }
            .getOrElse { emptyList() }
        if (drawings.isEmpty() && pictures.isEmpty()) return html

        var picIndex = 0
        val imgRegex = Regex("(?i)<img\\b[^>]*>")
        return imgRegex.replace(html) { match ->
            if (picIndex >= maxOf(drawings.size, pictures.size)) {
                return@replace match.value
            }
            val (widthPt, heightPt) = if (picIndex < drawings.size) {
                val drawing = drawings[picIndex]
                val widthTwips = drawing.rectangleRight - drawing.rectangleLeft
                val heightTwips = drawing.rectangleBottom - drawing.rectangleTop
                Pair(widthTwips / 20.0, heightTwips / 20.0)
            } else {
                val pic = pictures.getOrNull(picIndex)
                Pair(
                    runCatching { pic?.dxaGoal?.div(20.0) ?: -1.0 }.getOrDefault(-1.0),
                    runCatching { pic?.dyaGoal?.div(20.0) ?: -1.0 }.getOrDefault(-1.0)
                )
            }
            picIndex++
            if (widthPt <= 0.0 || heightPt <= 0.0) {
                return@replace match.value
            }
            val sizeStyle = "width: ${String.format("%.2f", widthPt)}pt; height: ${String.format("%.2f", heightPt)}pt;"
            val tag = match.value
            val styleRegex = Regex("(?i)style\\s*=\\s*\"([^\"]*)\"")
            if (styleRegex.containsMatchIn(tag)) {
                return@replace styleRegex.replace(tag) { styleMatch ->
                    val existing = styleMatch.groupValues[1].trim()
                    val merged = if (existing.isEmpty()) sizeStyle else "$existing; $sizeStyle"
                    "style=\"$merged\""
                }
            }
            val trimmed = tag.trimEnd()
            val end = if (trimmed.endsWith("/>")) "/>" else ">"
            val prefix = trimmed.dropLast(end.length)
            "$prefix style=\"$sizeStyle\"$end"
        }
    }

    // ========== Word文件修复相关 ==========

    /**
     * 修复Word文件中的媒体文件扩展名问题
     * 云端API生成的Word文件中，图片扩展名可能是.undefined，导致POI无法解析
     * 此方法会检测并修复这些问题
     */
    private fun repairWordFileIfNeeded(wordFile: File): File {
        if (isOle2WordFile(wordFile)) {
            Log.d(TAG, "检测到DOC格式，跳过修复")
            return wordFile
        }
        // 先检查是否需要修复
        val needsRepair = checkWordFileNeedsRepair(wordFile)
        if (!needsRepair) {
            Log.d(TAG, "Word文件无需修复")
            return wordFile
        }

        Log.d(TAG, "检测到Word文件需要修复，开始修复...")

        // 创建修复后的文件
        val repairedFile = File(wordFile.parentFile, "${wordFile.nameWithoutExtension}_repaired.docx")

        // 收集文件名映射：原文件名 -> 新文件名
        val fileNameMapping = mutableMapOf<String, String>()

        ZipFile(wordFile).use { zipFile ->
            ZipOutputStream(FileOutputStream(repairedFile)).use { zipOut ->
                var contentTypesXml: String? = null
                val newExtensions = mutableSetOf<Pair<String, String>>()

                // 第一遍：处理媒体文件，收集映射关系
                val entries = zipFile.entries().toList()
                for (entry in entries) {
                    val entryName = entry.name

                    if (entryName == "[Content_Types].xml") {
                        contentTypesXml = zipFile.getInputStream(entry).bufferedReader().readText()
                        continue
                    }

                    if (entryName.startsWith("word/media/") && entryName.endsWith(".undefined")) {
                        val inputStream = zipFile.getInputStream(entry)
                        val bytes = inputStream.readBytes()
                        inputStream.close()

                        val detectedType = detectImageType(bytes)
                        val newExtension = detectedType.first
                        val contentType = detectedType.second

                        // 提取文件名部分用于映射
                        val oldFileName = entryName.substringAfterLast("/")
                        val newFileName = oldFileName.replace(".undefined", ".$newExtension")
                        fileNameMapping[oldFileName] = newFileName

                        val newEntryName = entryName.replace(".undefined", ".$newExtension")
                        Log.d(TAG, "修复媒体文件: $oldFileName -> $newFileName")

                        newExtensions.add(Pair(newExtension, contentType))

                        zipOut.putNextEntry(ZipEntry(newEntryName))
                        zipOut.write(bytes)
                        zipOut.closeEntry()
                    }
                }

                // 第二遍：处理其他文件，更新引用
                for (entry in entries) {
                    val entryName = entry.name

                    // 跳过已处理的媒体文件和Content_Types
                    if (entryName == "[Content_Types].xml") continue
                    if (entryName.startsWith("word/media/") && entryName.endsWith(".undefined")) continue

                    val inputStream = zipFile.getInputStream(entry)

                    // 需要更新引用的文件
                    if (entryName.endsWith(".xml") || entryName.endsWith(".rels")) {
                        var content = inputStream.bufferedReader().readText()
                        inputStream.close()

                        // 替换所有 .undefined 引用为正确的扩展名
                        for ((oldName, newName) in fileNameMapping) {
                            content = content.replace(oldName, newName)
                        }

                        zipOut.putNextEntry(ZipEntry(entryName))
                        zipOut.write(content.toByteArray(Charsets.UTF_8))
                        zipOut.closeEntry()
                    } else {
                        // 其他文件直接复制
                        zipOut.putNextEntry(ZipEntry(entryName))
                        inputStream.copyTo(zipOut)
                        inputStream.close()
                        zipOut.closeEntry()
                    }
                }

                // 处理[Content_Types].xml
                var finalContentTypes = contentTypesXml ?: getDefaultContentTypesXml()

                // 添加新的扩展名映射
                for ((ext, contentType) in newExtensions) {
                    if (!finalContentTypes.contains("Extension=\"$ext\"")) {
                        val newDefault = "<Default Extension=\"$ext\" ContentType=\"$contentType\"/>"
                        finalContentTypes = finalContentTypes.replace("</Types>", "$newDefault\n</Types>")
                        Log.d(TAG, "添加内容类型: $ext -> $contentType")
                    }
                }

                // 移除.undefined的引用
                finalContentTypes = finalContentTypes.replace(
                    Regex("<Default Extension=\"undefined\"[^/]*/?>"),
                    ""
                )

                zipOut.putNextEntry(ZipEntry("[Content_Types].xml"))
                zipOut.write(finalContentTypes.toByteArray(Charsets.UTF_8))
                zipOut.closeEntry()
            }
        }

        Log.d(TAG, "Word文件修复完成: ${repairedFile.absolutePath}, 映射: $fileNameMapping")
        return repairedFile
    }

    /**
     * 检查Word文件是否需要修复
     */
    private fun checkWordFileNeedsRepair(wordFile: File): Boolean {
        if (isOle2WordFile(wordFile)) {
            return false
        }
        return try {
            ZipFile(wordFile).use { zipFile ->
                val entries = zipFile.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.name.endsWith(".undefined")) {
                        return@use true
                    }
                }
                false
            }
        } catch (e: Exception) {
            Log.w(TAG, "检查Word文件失败: ${e.message}")
            false
        }
    }

    /**
     * 通过文件头检测图片类型
     */
    private fun detectImageType(bytes: ByteArray): Pair<String, String> {
        if (bytes.size < 8) {
            return Pair("png", "image/png") // 默认
        }

        // JPEG: FF D8 FF
        if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()) {
            return Pair("jpeg", "image/jpeg")
        }

        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if (bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()) {
            return Pair("png", "image/png")
        }

        // GIF: 47 49 46 38
        if (bytes[0] == 0x47.toByte() && bytes[1] == 0x49.toByte() &&
            bytes[2] == 0x46.toByte() && bytes[3] == 0x38.toByte()) {
            return Pair("gif", "image/gif")
        }

        // BMP: 42 4D
        if (bytes[0] == 0x42.toByte() && bytes[1] == 0x4D.toByte()) {
            return Pair("bmp", "image/bmp")
        }

        // WEBP: 52 49 46 46 ... 57 45 42 50
        if (bytes.size >= 12 &&
            bytes[0] == 0x52.toByte() && bytes[1] == 0x49.toByte() &&
            bytes[2] == 0x46.toByte() && bytes[3] == 0x46.toByte() &&
            bytes[8] == 0x57.toByte() && bytes[9] == 0x45.toByte() &&
            bytes[10] == 0x42.toByte() && bytes[11] == 0x50.toByte()) {
            return Pair("webp", "image/webp")
        }

        // 默认返回PNG
        return Pair("png", "image/png")
    }

    private fun isOle2WordFile(wordFile: File): Boolean {
        return try {
            FileInputStream(wordFile).use { fis ->
                val header = ByteArray(8)
                val read = fis.read(header)
                read >= 8 &&
                    header[0] == 0xD0.toByte() &&
                    header[1] == 0xCF.toByte() &&
                    header[2] == 0x11.toByte() &&
                    header[3] == 0xE0.toByte() &&
                    header[4] == 0xA1.toByte() &&
                    header[5] == 0xB1.toByte() &&
                    header[6] == 0x1A.toByte() &&
                    header[7] == 0xE1.toByte()
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * 获取默认的[Content_Types].xml内容
     */
    private fun getDefaultContentTypesXml(): String {
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Default Extension="jpeg" ContentType="image/jpeg"/>
<Default Extension="jpg" ContentType="image/jpeg"/>
<Default Extension="png" ContentType="image/png"/>
<Default Extension="gif" ContentType="image/gif"/>
<Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
<Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>
<Override PartName="/word/settings.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.settings+xml"/>
<Override PartName="/word/fontTable.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.fontTable+xml"/>
<Override PartName="/docProps/core.xml" ContentType="application/vnd.openxmlformats-package.core-properties+xml"/>
<Override PartName="/docProps/app.xml" ContentType="application/vnd.openxmlformats-officedocument.extended-properties+xml"/>
</Types>"""
    }
}
