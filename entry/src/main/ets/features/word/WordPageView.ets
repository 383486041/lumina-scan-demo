/**
 * Word 单页渲染组件
 * 支持只读预览和编辑模式
 * 编辑模式下点击段落/单元格进入内联编辑
 */
import {
  WordPaginatedDocument,
  WordPaginatedPage,
  WordPaginatedParagraph,
  WordPaginatedTable,
  WordPaginatedRun,
  WordPaginatedImage,
  WordBlock,
  WordTableRow,
  WordTableCell,
  WordCellParagraph,
  WordBorder,
  WordTableBorders,
  ptToVp,
  safeColor
} from './WordPaginatedModels'

/** 预解析的块数据 */
interface ResolvedBlock {
  id: string
  blockType: string
  paragraph?: WordPaginatedParagraph
  table?: WordPaginatedTable
}

/** 预解析的浮动图片 */
interface ResolvedFloatingImage {
  key: string
  img: WordPaginatedImage
  x: number
  y: number
}

@Component
export struct WordPageView {
  @Prop document: WordPaginatedDocument
  @Prop page: WordPaginatedPage
  @Prop scaleFactor: number = 1
  /** 编辑模式 */
  @Prop editable: boolean = false
  /** 当前正在编辑的段落 blockId */
  @Prop activeBlockId: string = ''
  /** 当前正在编辑的单元格 "blockId:rowIndex:cellIndex" */
  @Prop activeCellId: string = ''
  /** 段落点击回调 */
  onParagraphClick?: (blockId: string) => void
  /** 单元格点击回调 */
  onCellClick?: (blockId: string, rowIndex: number, cellIndex: number) => void
  /** 段落文本变更回调 */
  onParagraphTextChange?: (blockId: string, text: string) => void
  /** 单元格文本变更回调 */
  onCellTextChange?: (blockId: string, rowIndex: number, cellIndex: number, text: string) => void

  build() {
    Column() {
      Stack() {
        ForEach(this.resolveFloatingImages(true), (item: ResolvedFloatingImage) => {
          Image(item.img.url || item.img.thumbnailUrl || '')
            .width(item.img.widthPt ? this.scaledPt(item.img.widthPt) : undefined)
            .height(item.img.heightPt ? this.scaledPt(item.img.heightPt) : undefined)
            .objectFit(ImageFit.Contain)
            .position({ x: item.x, y: item.y })
        }, (item: ResolvedFloatingImage) => item.key)

        Column() {
          ForEach(this.resolveBlocks(), (rb: ResolvedBlock) => {
            if (rb.blockType === 'table' && rb.table) {
              this.TableBlock(rb.table, rb.id)
            } else if (rb.paragraph) {
              if (this.editable && this.activeBlockId === rb.id) {
                this.ParagraphEditor(rb.paragraph, rb.id)
              } else {
                this.ParagraphBlock(rb.paragraph, rb.id)
              }
            }
          }, (rb: ResolvedBlock) => rb.id)
        }
        .width('100%')
        .alignItems(HorizontalAlign.Start)

        ForEach(this.resolveFloatingImages(false), (item: ResolvedFloatingImage) => {
          Image(item.img.url || item.img.thumbnailUrl || '')
            .width(item.img.widthPt ? this.scaledPt(item.img.widthPt) : undefined)
            .height(item.img.heightPt ? this.scaledPt(item.img.heightPt) : undefined)
            .objectFit(ImageFit.Contain)
            .position({ x: item.x, y: item.y })
        }, (item: ResolvedFloatingImage) => item.key)
      }
      .width(this.scaledPt(this.document.meta.pageWidth - this.document.meta.margins.left -
        this.document.meta.margins.right))
      .alignContent(Alignment.TopStart)
    }
    .width(this.scaledPt(this.document.meta.pageWidth))
    .constraintSize({ minHeight: this.scaledPt(this.document.meta.pageHeight) })
    .padding({
      top: this.scaledPt(this.document.meta.margins.top),
      bottom: this.scaledPt(this.document.meta.margins.bottom),
      left: this.scaledPt(this.document.meta.margins.left),
      right: this.scaledPt(this.document.meta.margins.right)
    })
    .backgroundColor('#FFFFFF')
  }

  private scaledPt(pt: number): number {
    return ptToVp(pt) * this.scaleFactor
  }

  private resolveBlocks(): ResolvedBlock[] {
    const result: ResolvedBlock[] = []
    for (const blockId of this.page.blockIds) {
      const block = this.document.getBlock(blockId)
      if (!block) {
        continue
      }
      if (block.type === 'table') {
        result.push({ id: blockId, blockType: 'table', table: block as WordPaginatedTable })
      } else {
        result.push({ id: blockId, blockType: 'paragraph', paragraph: block as WordPaginatedParagraph })
      }
    }
    return result
  }

  // ==================== 段落渲染（只读） ====================

  @Builder
  ParagraphBlock(block: WordPaginatedParagraph, key: string) {
    Column() {
      Flex({ wrap: FlexWrap.Wrap, justifyContent: this.getFlexAlign(block.alignment) }) {
        ForEach(block.runs || [], (run: WordPaginatedRun, index: number) => {
          if (run.type === 'image' && run.imageId) {
            this.InlineImage(run)
          } else if (run.text) {
            this.TextRun(run, block)
          }
        }, (_run: WordPaginatedRun, index: number) => `${key}_r${index}`)
      }
      .width('100%')
    }
    .width('100%')
    .alignItems(this.getHorizontalAlign(block.alignment))
    .margin({
      top: block.spacing?.before ? this.scaledPt(block.spacing.before) : 0,
      bottom: block.spacing?.after ? this.scaledPt(block.spacing.after) : 0
    })
    .padding({
      left: block.indent?.left ? this.scaledPt(block.indent.left) : 0,
      right: block.indent?.right ? this.scaledPt(block.indent.right) : 0
    })
    .onClick(() => {
      if (this.editable && this.onParagraphClick) {
        this.onParagraphClick(key)
      }
    })
  }

  // ==================== 段落编辑器 ====================

  @Builder
  ParagraphEditor(block: WordPaginatedParagraph, blockId: string) {
    Column() {
      TextArea({ text: this.getBlockPlainText(block) })
        .width('100%')
        .fontSize(this.scaledPt(this.getFirstRunFontSize(block)))
        .fontWeight(this.getFirstRunBold(block) ? FontWeight.Bold : FontWeight.Normal)
        .fontStyle(this.getFirstRunItalic(block) ? FontStyle.Italic : FontStyle.Normal)
        .fontColor(this.getFirstRunColor(block))
        .backgroundColor('#F0F6FF')
        .borderRadius(4)
        .padding(4)
        .onChange((value: string) => {
          this.onParagraphTextChange?.(blockId, value)
        })
    }
    .width('100%')
    .margin({
      top: block.spacing?.before ? this.scaledPt(block.spacing.before) : 0,
      bottom: block.spacing?.after ? this.scaledPt(block.spacing.after) : 0
    })
    .padding({
      left: block.indent?.left ? this.scaledPt(block.indent.left) : 0,
      right: block.indent?.right ? this.scaledPt(block.indent.right) : 0
    })
    .border({ width: 1.5, color: '#2979FF', radius: 4 })
  }

  @Builder
  TextRun(run: WordPaginatedRun, block: WordPaginatedParagraph) {
    Text(run.text || '')
      .fontSize(this.scaledPt(run.fontSize || this.document.meta.defaultFontSize))
      .fontWeight(run.bold ? FontWeight.Bold : FontWeight.Normal)
      .fontStyle(run.italic ? FontStyle.Italic : FontStyle.Normal)
      .decoration(run.underline
        ? { type: TextDecorationType.Underline, color: this.getRunColor(run) }
        : { type: TextDecorationType.None })
      .fontColor(this.getRunColor(run))
      .letterSpacing(run.characterSpacing ? this.scaledPt(run.characterSpacing) : 0)
      .lineHeight(this.getLineHeight(block))
      .textAlign(this.getTextAlign(block.alignment))
  }

  @Builder
  InlineImage(run: WordPaginatedRun) {
    if (run.imageId) {
      this.InlineImageResolved(run, this.document.getImage(run.imageId))
    }
  }

  @Builder
  InlineImageResolved(run: WordPaginatedRun, img: WordPaginatedImage | undefined) {
    if (img) {
      Image(img.url || img.thumbnailUrl || '')
        .width(run.width ? this.scaledPt(run.width) :
          (img.widthPt ? this.scaledPt(img.widthPt) : undefined))
        .height(run.height ? this.scaledPt(run.height) :
          (img.heightPt ? this.scaledPt(img.heightPt) : undefined))
        .objectFit(ImageFit.Contain)
    }
  }

  // ==================== 表格渲染 ====================

  @Builder
  TableBlock(table: WordPaginatedTable, key: string) {
    Column() {
      ForEach(table.rows || [], (row: WordTableRow, ri: number) => {
        this.TableRowView(row, ri, table, key)
      }, (_row: WordTableRow, ri: number) => `${key}_tr${ri}`)
    }
    .width(table.tableWidth ? this.scaledPt(table.tableWidth) : '100%')
    .alignItems(table.alignment === 'center' ? HorizontalAlign.Center :
      (table.alignment === 'right' ? HorizontalAlign.End : HorizontalAlign.Start))
  }

  @Builder
  TableRowView(row: WordTableRow, ri: number, table: WordPaginatedTable, tableKey: string) {
    Row() {
      ForEach(row.cells || [], (cell: WordTableCell, ci: number) => {
        if (!cell.vMerge || cell.vMerge.toLowerCase() !== 'continue') {
          this.TableCellView(cell, ci, ri, table, tableKey)
        }
      }, (_cell: WordTableCell, ci: number) => `${tableKey}_tr${ri}_td${ci}`)
    }
    .width('100%')
    .constraintSize({ minHeight: row.height ? this.scaledPt(row.height) : 0 })
  }

  @Builder
  TableCellView(cell: WordTableCell, ci: number, ri: number, table: WordPaginatedTable, tableKey: string) {
    Column() {
      if (this.editable && this.activeCellId === `${tableKey}:${ri}:${ci}`) {
        // 编辑模式
        TextArea({ text: this.getCellText(cell) })
          .width('100%')
          .fontSize(this.scaledPt(this.document.meta.defaultFontSize))
          .backgroundColor('#F0F6FF')
          .borderRadius(2)
          .padding(2)
          .onChange((value: string) => {
            this.onCellTextChange?.(tableKey, ri, ci, value)
          })
      } else if (cell.paragraphs && cell.paragraphs.length > 0) {
        ForEach(cell.paragraphs, (para: WordCellParagraph, pi: number) => {
          this.CellParagraphView(para, `${tableKey}_tr${ri}_td${ci}_p${pi}`)
        }, (_p: WordCellParagraph, pi: number) => `${tableKey}_tr${ri}_td${ci}_p${pi}`)
      } else if (cell.runs && cell.runs.length > 0) {
        Flex({ wrap: FlexWrap.Wrap }) {
          ForEach(cell.runs, (run: WordPaginatedRun, rri: number) => {
            if (run.text) {
              Text(run.text)
                .fontSize(this.scaledPt(run.fontSize || this.document.meta.defaultFontSize))
                .fontWeight(run.bold ? FontWeight.Bold : FontWeight.Normal)
                .fontStyle(run.italic ? FontStyle.Italic : FontStyle.Normal)
                .fontColor(this.getRunColor(run))
            }
          }, (_r: WordPaginatedRun, rri: number) => `${tableKey}_tr${ri}_td${ci}_r${rri}`)
        }
      }
    }
    .layoutWeight(this.getCellWeight(cell, ci, table))
    .constraintSize({ minWidth: cell.width ? this.scaledPt(cell.width) : 0 })
    .padding({
      left: this.scaledPt(2),
      right: this.scaledPt(2),
      top: this.scaledPt(1),
      bottom: this.scaledPt(1)
    })
    .alignItems(cell.vAlign === 'center' ? HorizontalAlign.Center :
      (cell.vAlign === 'bottom' ? HorizontalAlign.End : HorizontalAlign.Start))
    .border(this.buildCellBorder(cell, table))
    .onClick(() => {
      if (this.editable && this.onCellClick) {
        this.onCellClick(tableKey, ri, ci)
      }
    })
  }

  @Builder
  CellParagraphView(para: WordCellParagraph, key: string) {
    Flex({ wrap: FlexWrap.Wrap, justifyContent: this.getFlexAlign(para.alignment) }) {
      ForEach(para.runs || [], (run: WordPaginatedRun, index: number) => {
        if (run.text) {
          Text(run.text)
            .fontSize(this.scaledPt(run.fontSize || this.document.meta.defaultFontSize))
            .fontWeight(run.bold ? FontWeight.Bold : FontWeight.Normal)
            .fontStyle(run.italic ? FontStyle.Italic : FontStyle.Normal)
            .fontColor(this.getRunColor(run))
            .letterSpacing(run.characterSpacing ? this.scaledPt(run.characterSpacing) : 0)
        }
      }, (_r: WordPaginatedRun, index: number) => `${key}_r${index}`)
    }
    .width('100%')
    .margin({
      top: para.spacing?.before ? this.scaledPt(para.spacing.before) : 0,
      bottom: para.spacing?.after ? this.scaledPt(para.spacing.after) : 0
    })
  }

  // ==================== 浮动图片 ====================

  private resolveFloatingImages(behind: boolean): ResolvedFloatingImage[] {
    const result: ResolvedFloatingImage[] = []
    const blockIds = new Set<string>(this.page.blockIds)
    this.document.images.forEach((img: WordPaginatedImage, key: string) => {
      if (img.layoutType !== 'anchor') {
        return
      }
      if (img.anchorBlockId && !blockIds.has(img.anchorBlockId)) {
        return
      }
      if ((img.behindDoc === true) !== behind) {
        return
      }
      if (!img.url && !img.thumbnailUrl) {
        return
      }
      result.push({
        key: `float_${behind}_${key}`,
        img: img,
        x: this.calcFloatingX(img),
        y: this.calcFloatingY(img)
      })
    })
    return result
  }

  // ==================== 工具方法 ====================

  private getRunColor(run: WordPaginatedRun): string {
    if (run.color) {
      const c = safeColor(run.color)
      if (c && c !== '#000000' && c !== '#000') {
        return c
      }
    }
    return '#000000'
  }

  private getLineHeight(block: WordPaginatedParagraph): number {
    const spacing = block.spacing
    if (spacing) {
      if (spacing.lineHeightMultiple) {
        return this.scaledPt(this.document.meta.defaultFontSize) * spacing.lineHeightMultiple
      }
      if (spacing.line && spacing.lineRule === 'auto') {
        return this.scaledPt(this.document.meta.defaultFontSize) * (spacing.line / 240)
      }
      if (spacing.line && spacing.lineRule === 'exact') {
        return this.scaledPt(spacing.line)
      }
    }
    return this.scaledPt(this.document.meta.defaultFontSize) * this.document.meta.lineHeight
  }

  private getTextAlign(alignment?: string): TextAlign {
    switch (alignment) {
      case 'center': return TextAlign.Center
      case 'right': return TextAlign.End
      case 'justify': return TextAlign.JUSTIFY
      default: return TextAlign.Start
    }
  }

  private getFlexAlign(alignment?: string): FlexAlign {
    switch (alignment) {
      case 'center': return FlexAlign.Center
      case 'right': return FlexAlign.End
      default: return FlexAlign.Start
    }
  }

  private getHorizontalAlign(alignment?: string): HorizontalAlign {
    switch (alignment) {
      case 'center': return HorizontalAlign.Center
      case 'right': return HorizontalAlign.End
      default: return HorizontalAlign.Start
    }
  }

  private getBlockPlainText(block: WordPaginatedParagraph): string {
    let text = ''
    for (const run of block.runs) {
      if (run.text && run.type !== 'image') {
        text += run.text
      }
    }
    return text
  }

  private getFirstRunFontSize(block: WordPaginatedParagraph): number {
    if (block.runs.length > 0 && block.runs[0].fontSize) {
      return block.runs[0].fontSize
    }
    return this.document.meta.defaultFontSize
  }

  private getFirstRunBold(block: WordPaginatedParagraph): boolean {
    return block.runs.length > 0 && block.runs[0].bold === true
  }

  private getFirstRunItalic(block: WordPaginatedParagraph): boolean {
    return block.runs.length > 0 && block.runs[0].italic === true
  }

  private getFirstRunColor(block: WordPaginatedParagraph): string {
    if (block.runs.length > 0 && block.runs[0].color) {
      return safeColor(block.runs[0].color) || '#000000'
    }
    return '#000000'
  }

  private getCellText(cell: WordTableCell): string {
    if (cell.paragraphs && cell.paragraphs.length > 0) {
      let text = ''
      for (const p of cell.paragraphs) {
        for (const run of p.runs) {
          if (run.text) {
            text += run.text
          }
        }
      }
      return text
    }
    if (cell.runs && cell.runs.length > 0) {
      let text = ''
      for (const run of cell.runs) {
        if (run.text) {
          text += run.text
        }
      }
      return text
    }
    return ''
  }

  private getCellWeight(cell: WordTableCell, ci: number, table: WordPaginatedTable): number {
    const grid = table.grid
    if (grid && grid.length > ci) {
      const span = cell.gridSpan || 1
      let total = 0
      for (let i = ci; i < ci + span && i < grid.length; i++) {
        total += grid[i]
      }
      return total
    }
    return 1
  }

  private buildCellBorder(cell: WordTableCell, table: WordPaginatedTable): BorderOptions {
    const cellBorders = cell.borders || {} as WordTableBorders
    const tableBorders = table.borders || {} as WordTableBorders
    const defaultBorder: WordBorder = { style: 'single', width: 0.5, color: '000000' }

    const resolveBorderWidth = (cellB?: WordBorder, tableB1?: WordBorder, tableB2?: WordBorder): number => {
      const b = cellB || tableB1 || tableB2 || defaultBorder
      if (!b.style || b.style === 'none' || b.style === 'nil') {
        return 0
      }
      const w = b.width ? ptToVp(b.width) * this.scaleFactor : this.scaleFactor * 0.5
      return Math.max(w, 0.5)
    }

    const resolveBorderColor = (cellB?: WordBorder, tableB1?: WordBorder, tableB2?: WordBorder): string => {
      const b = cellB || tableB1 || tableB2 || defaultBorder
      return safeColor(b.color) || '#000000'
    }

    return {
      width: {
        top: resolveBorderWidth(cellBorders.top, tableBorders.top, tableBorders.insideH),
        bottom: resolveBorderWidth(cellBorders.bottom, tableBorders.bottom, tableBorders.insideH),
        left: resolveBorderWidth(cellBorders.left, tableBorders.left, tableBorders.insideV),
        right: resolveBorderWidth(cellBorders.right, tableBorders.right, tableBorders.insideV)
      },
      color: {
        top: resolveBorderColor(cellBorders.top, tableBorders.top, tableBorders.insideH),
        bottom: resolveBorderColor(cellBorders.bottom, tableBorders.bottom, tableBorders.insideH),
        left: resolveBorderColor(cellBorders.left, tableBorders.left, tableBorders.insideV),
        right: resolveBorderColor(cellBorders.right, tableBorders.right, tableBorders.insideV)
      }
    }
  }

  private calcFloatingX(img: WordPaginatedImage): number {
    const marginLeft = this.scaledPt(this.document.meta.margins.left)
    const contentWidth = this.scaledPt(this.document.meta.pageWidth - this.document.meta.margins.left -
      this.document.meta.margins.right)
    const w = img.widthPt ? this.scaledPt(img.widthPt) : 0
    if (img.positionH) {
      if (img.positionH.offset !== undefined && img.positionH.offset !== null) {
        const rel = img.positionH.relativeFrom || 'column'
        if (rel === 'page') {
          return this.scaledPt(img.positionH.offset) - marginLeft
        }
        return this.scaledPt(img.positionH.offset)
      }
      if (img.positionH.align === 'center') {
        return (contentWidth - w) / 2
      }
      if (img.positionH.align === 'right') {
        return contentWidth - w
      }
    }
    return 0
  }

  private calcFloatingY(img: WordPaginatedImage): number {
    const marginTop = this.scaledPt(this.document.meta.margins.top)
    const contentHeight = this.scaledPt(this.document.meta.pageHeight - this.document.meta.margins.top -
      this.document.meta.margins.bottom)
    const h = img.heightPt ? this.scaledPt(img.heightPt) : 0
    if (img.positionV) {
      if (img.positionV.offset !== undefined && img.positionV.offset !== null) {
        const rel = img.positionV.relativeFrom || 'paragraph'
        if (rel === 'page') {
          return this.scaledPt(img.positionV.offset) - marginTop
        }
        return this.scaledPt(img.positionV.offset)
      }
      if (img.positionV.align === 'center') {
        return (contentHeight - h) / 2
      }
      if (img.positionV.align === 'bottom') {
        return contentHeight - h
      }
    }
    return 0
  }
}
