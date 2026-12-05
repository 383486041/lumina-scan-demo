package com.example.lumiscan.data.service

import android.util.Log
import com.example.lumiscan.ui.word.model.*
import org.apache.poi.xwpf.usermodel.*
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STMerge
import java.io.File
import java.io.FileOutputStream
import java.math.BigInteger

/**
 * 将 WordPaginatedDocument 模型转换为本地 DOCX 文件
 * 用于后端导出接口不可用时的客户端兜底方案
 */
object PaginatedDocxGenerator {

    private const val TAG = "PaginatedDocxGen"

    /**
     * 从 paginated 数据生成 DOCX 文件
     * @param document paginated 文档数据
     * @param outputFile 输出文件
     * @return 生成的 DOCX 文件
     */
    fun generate(document: WordPaginatedDocument, outputFile: File): File {
        Log.d(TAG, "开始生成DOCX: blocks=${document.blockOrder?.size}, pages=${document.pages.size}")

        val xwpfDoc = XWPFDocument()

        try {
            // 设置页面布局
            setupPageLayout(xwpfDoc, document.meta)

            // 按 blockOrder 顺序写入内容
            val blockOrder = document.blockOrder ?: document.blocks.keys.toList()
            for (blockId in blockOrder) {
                val block = document.blocks[blockId] ?: continue
                when (block) {
                    is WordPaginatedParagraph -> writeParagraph(xwpfDoc, block)
                    is WordPaginatedTable -> writeTable(xwpfDoc, block)
                    else -> {
                        // Map 类型（Gson 反序列化的原始类型）
                        val map = block as? Map<*, *> ?: continue
                        when (map["type"] as? String) {
                            "paragraph" -> writeParagraphFromMap(xwpfDoc, map)
                            "table" -> writeTableFromMap(xwpfDoc, map)
                        }
                    }
                }
            }

            // 写入文件
            outputFile.parentFile?.mkdirs()
            FileOutputStream(outputFile).use { fos ->
                xwpfDoc.write(fos)
            }

            Log.d(TAG, "DOCX生成成功: ${outputFile.absolutePath}, size=${outputFile.length()}")
            return outputFile
        } finally {
            xwpfDoc.close()
        }
    }

    private fun setupPageLayout(doc: XWPFDocument, meta: WordPaginatedMeta) {
        val body = doc.document.body
        val sectPr = body.addNewSectPr()
        val pgSz = sectPr.addNewPgSz()

        // 页面尺寸（单位: twip, 1pt = 20 twip）
        val widthPt = meta.pageWidth ?: WordPaginatedMeta.DEFAULT_PAGE_WIDTH
        val heightPt = meta.pageHeight ?: WordPaginatedMeta.DEFAULT_PAGE_HEIGHT
        pgSz.w = BigInteger.valueOf((widthPt * 20).toLong())
        pgSz.h = BigInteger.valueOf((heightPt * 20).toLong())

        // 页边距（单位: twip）
        val pgMar = sectPr.addNewPgMar()
        val margins = meta.margins
        val defaultMargin = (WordPaginatedMeta.DEFAULT_MARGIN * 20).toLong()
        pgMar.top = BigInteger.valueOf(((margins?.top ?: WordPaginatedMeta.DEFAULT_MARGIN) * 20).toLong())
        pgMar.bottom = BigInteger.valueOf(((margins?.bottom ?: WordPaginatedMeta.DEFAULT_MARGIN) * 20).toLong())
        pgMar.left = BigInteger.valueOf(((margins?.left ?: WordPaginatedMeta.DEFAULT_MARGIN) * 20).toLong())
        pgMar.right = BigInteger.valueOf(((margins?.right ?: WordPaginatedMeta.DEFAULT_MARGIN) * 20).toLong())
    }

    private fun writeParagraph(doc: XWPFDocument, para: WordPaginatedParagraph) {
        val xPara = doc.createParagraph()

        // 对齐方式
        xPara.alignment = when (para.alignment) {
            "center" -> ParagraphAlignment.CENTER
            "right" -> ParagraphAlignment.RIGHT
            "justify" -> ParagraphAlignment.BOTH
            else -> ParagraphAlignment.LEFT
        }

        // 分页符
        if (para.pageBreakBefore == true) {
            xPara.isPageBreak = true
        }

        // 段落间距
        para.spacing?.let { spacing ->
            spacing.before?.let { xPara.spacingBefore = (it * 20).toInt() }
            spacing.after?.let { xPara.spacingAfter = (it * 20).toInt() }
            spacing.line?.let { lineSpacing ->
                val lineRule = spacing.lineRule ?: "auto"
                if (lineRule == "exact" || lineRule == "atLeast") {
                    xPara.spacingBetween = lineSpacing / 12.0 // 近似转换
                }
            }
            spacing.lineHeightMultiple?.let {
                xPara.spacingBetween = it
            }
        }

        // 缩进
        para.indent?.let { indent ->
            indent.left?.let { xPara.indentationLeft = (it * 20).toInt() }
            indent.right?.let { xPara.indentationRight = (it * 20).toInt() }
            indent.firstLine?.let { xPara.indentationFirstLine = (it * 20).toInt() }
            indent.hanging?.let { xPara.indentationHanging = (it * 20).toInt() }
        }

        // 写入 runs
        for (run in para.runs) {
            writeRun(xPara, run)
        }

        // 段后分页符
        if (para.pageBreakAfter == true) {
            val breakRun = xPara.createRun()
            breakRun.addBreak(BreakType.PAGE)
        }
    }

    private fun writeRun(para: XWPFParagraph, run: WordPaginatedRun) {
        // 跳过图片类型的 run（本地生成不处理图片）
        if (run.type == "image") return

        val xRun = para.createRun()

        // 文本（处理 tab 字符）
        val text = run.text
        if (text == "\t") {
            xRun.addTab()
            return
        }
        if (text.contains("\t")) {
            val parts = text.split("\t")
            parts.forEachIndexed { index, part ->
                if (index > 0) xRun.addTab()
                if (part.isNotEmpty()) xRun.setText(part, if (index == 0) 0 else xRun.ctr.sizeOfTArray())
            }
        } else {
            xRun.setText(text, 0)
        }

        // 格式
        run.bold?.let { xRun.isBold = it }
        run.italic?.let { xRun.isItalic = it }
        run.underline?.let { if (it) xRun.underline = UnderlinePatterns.SINGLE }
        run.fontSize?.let { xRun.fontSize = it.toInt() }
        run.color?.let { color ->
            val cleanColor = color.removePrefix("#")
            if (cleanColor.length == 6 && cleanColor.all { it.isLetterOrDigit() }) {
                xRun.color = cleanColor
            }
        }
    }

    private fun writeTable(doc: XWPFDocument, table: WordPaginatedTable) {
        if (table.rows.isEmpty()) return

        val firstRow = table.rows[0]
        val colCount = firstRow.cells.size.coerceAtLeast(1)
        val xTable = doc.createTable(table.rows.size, colCount)

        // 表格宽度
        table.tableWidth?.let { width ->
            val tblPr = xTable.ctTbl.tblPr ?: xTable.ctTbl.addNewTblPr()
            val tblW = tblPr.addNewTblW()
            tblW.w = BigInteger.valueOf((width * 20).toLong())
            tblW.type = org.openxmlformats.schemas.wordprocessingml.x2006.main.STTblWidth.DXA
        }

        for ((rowIndex, row) in table.rows.withIndex()) {
            val xRow = xTable.getRow(rowIndex)
            for ((cellIndex, cell) in row.cells.withIndex()) {
                val xCell = if (cellIndex < xRow.tableCells.size) {
                    xRow.getCell(cellIndex)
                } else {
                    xRow.addNewTableCell()
                }

                // 单元格垂直对齐
                cell.vAlign?.let { align ->
                    xCell.verticalAlignment = when (align) {
                        "center" -> XWPFTableCell.XWPFVertAlign.CENTER
                        "bottom" -> XWPFTableCell.XWPFVertAlign.BOTTOM
                        else -> XWPFTableCell.XWPFVertAlign.TOP
                    }
                }

                // 单元格宽度
                cell.width?.let { width ->
                    xCell.ctTc.addNewTcPr().addNewTcW().apply {
                        w = BigInteger.valueOf((width * 20).toLong())
                        type = org.openxmlformats.schemas.wordprocessingml.x2006.main.STTblWidth.DXA
                    }
                }

                // 垂直合并
                cell.vMerge?.let { merge ->
                    val tcPr = xCell.ctTc.tcPr ?: xCell.ctTc.addNewTcPr()
                    val vMerge = tcPr.addNewVMerge()
                    if (merge == "restart") {
                        vMerge.setVal(STMerge.RESTART)
                    }
                    // "continue" 不设置 val 即表示继续合并
                }

                // 水平合并 (gridSpan)
                cell.gridSpan?.let { span ->
                    if (span > 1) {
                        val tcPr = xCell.ctTc.tcPr ?: xCell.ctTc.addNewTcPr()
                        tcPr.addNewGridSpan().setVal(BigInteger.valueOf(span.toLong()))
                    }
                }

                // 写入内容
                writeCellContent(xCell, cell)
            }
        }
    }

    private fun writeCellContent(xCell: XWPFTableCell, cell: WordPaginatedTableCell) {
        // 优先使用 paragraphs（多段落支持）
        val paragraphs = cell.paragraphs
        if (paragraphs != null && paragraphs.isNotEmpty()) {
            // 删除默认空段落
            while (xCell.paragraphs.size > 0) {
                xCell.removeParagraph(0)
            }
            for (cellPara in paragraphs) {
                val xPara = xCell.addParagraph()
                cellPara.alignment?.let { align ->
                    xPara.alignment = when (align) {
                        "center" -> ParagraphAlignment.CENTER
                        "right" -> ParagraphAlignment.RIGHT
                        "justify" -> ParagraphAlignment.BOTH
                        else -> ParagraphAlignment.LEFT
                    }
                }
                for (run in cellPara.runs) {
                    writeRun(xPara, run)
                }
            }
        } else if (cell.runs.isNotEmpty()) {
            // 使用 runs（单段落）
            val xPara = xCell.paragraphs.firstOrNull() ?: xCell.addParagraph()
            for (run in cell.runs) {
                writeRun(xPara, run)
            }
        }
    }

    // ==================== Map 类型处理（Gson 反序列化的原始类型）====================

    @Suppress("UNCHECKED_CAST")
    private fun writeParagraphFromMap(doc: XWPFDocument, map: Map<*, *>) {
        val xPara = doc.createParagraph()

        (map["alignment"] as? String)?.let { align ->
            xPara.alignment = when (align) {
                "center" -> ParagraphAlignment.CENTER
                "right" -> ParagraphAlignment.RIGHT
                "justify" -> ParagraphAlignment.BOTH
                else -> ParagraphAlignment.LEFT
            }
        }

        if (map["pageBreakBefore"] == true) xPara.isPageBreak = true

        val runs = map["runs"] as? List<*> ?: return
        for (runObj in runs) {
            val runMap = runObj as? Map<*, *> ?: continue
            writeRunFromMap(xPara, runMap)
        }

        if (map["pageBreakAfter"] == true) {
            xPara.createRun().addBreak(BreakType.PAGE)
        }
    }

    private fun writeRunFromMap(para: XWPFParagraph, map: Map<*, *>) {
        if (map["type"] == "image") return

        val xRun = para.createRun()
        val text = (map["text"] as? String) ?: ""

        if (text == "\t") {
            xRun.addTab()
            return
        }
        xRun.setText(text, 0)

        (map["bold"] as? Boolean)?.let { xRun.isBold = it }
        (map["italic"] as? Boolean)?.let { xRun.isItalic = it }
        (map["underline"] as? Boolean)?.let { if (it) xRun.underline = UnderlinePatterns.SINGLE }
        val fontSize = (map["fontSize"] as? Number)?.toInt()
        if (fontSize != null && fontSize > 0) xRun.fontSize = fontSize
        (map["color"] as? String)?.let { color ->
            val clean = color.removePrefix("#")
            if (clean.length == 6) xRun.color = clean
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun writeTableFromMap(doc: XWPFDocument, map: Map<*, *>) {
        val rows = map["rows"] as? List<*> ?: return
        if (rows.isEmpty()) return

        val firstRow = rows[0] as? Map<*, *> ?: return
        val firstCells = firstRow["cells"] as? List<*> ?: return
        val colCount = firstCells.size.coerceAtLeast(1)
        val xTable = doc.createTable(rows.size, colCount)

        for ((rowIndex, rowObj) in rows.withIndex()) {
            val rowMap = rowObj as? Map<*, *> ?: continue
            val cells = rowMap["cells"] as? List<*> ?: continue
            val xRow = xTable.getRow(rowIndex)

            for ((cellIndex, cellObj) in cells.withIndex()) {
                val cellMap = cellObj as? Map<*, *> ?: continue
                val xCell = if (cellIndex < xRow.tableCells.size) {
                    xRow.getCell(cellIndex)
                } else {
                    xRow.addNewTableCell()
                }

                // 写入单元格文本
                val cellRuns = cellMap["runs"] as? List<*>
                if (cellRuns != null && cellRuns.isNotEmpty()) {
                    val xPara = xCell.paragraphs.firstOrNull() ?: xCell.addParagraph()
                    for (runObj in cellRuns) {
                        val runMap = runObj as? Map<*, *> ?: continue
                        writeRunFromMap(xPara, runMap)
                    }
                }

                val cellParas = cellMap["paragraphs"] as? List<*>
                if (cellParas != null && cellParas.isNotEmpty()) {
                    while (xCell.paragraphs.size > 0) {
                        xCell.removeParagraph(0)
                    }
                    for (paraObj in cellParas) {
                        val paraMap = paraObj as? Map<*, *> ?: continue
                        val xPara = xCell.addParagraph()
                        val paraRuns = paraMap["runs"] as? List<*> ?: continue
                        for (runObj in paraRuns) {
                            val runMap = runObj as? Map<*, *> ?: continue
                            writeRunFromMap(xPara, runMap)
                        }
                    }
                }
            }
        }
    }
}
