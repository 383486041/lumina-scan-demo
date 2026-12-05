/**
 * Word 分页文档数据模型
 * 与服务端 API 返回的分页结构对应
 */

/** 页面边距 */
export interface WordMargins {
  top: number
  bottom: number
  left: number
  right: number
}

/** 文档元信息 */
export interface WordPaginatedMeta {
  pageWidth: number    // pt
  pageHeight: number   // pt
  margins: WordMargins
  defaultFontSize: number
  lineHeight: number
}

/** 分页信息 */
export interface WordPaginatedPage {
  pageIndex: number
  blockIds: string[]
}

/** 文本片段 */
export interface WordPaginatedRun {
  text?: string
  bold?: boolean
  italic?: boolean
  underline?: boolean
  color?: string
  fontSize?: number
  characterSpacing?: number
  // 图片 Run
  type?: string       // 'image'
  imageId?: string
  width?: number      // pt
  height?: number     // pt
  altText?: string
}

/** 段落间距 */
export interface WordSpacing {
  before?: number
  after?: number
  line?: number
  lineRule?: string     // 'auto' | 'exact'
  lineHeightMultiple?: number
}

/** 段落缩进 */
export interface WordIndent {
  left?: number
  right?: number
  firstLine?: number
  hanging?: number
}

/** 段落块 */
export interface WordPaginatedParagraph {
  type: string           // 'paragraph'
  runs: WordPaginatedRun[]
  alignment?: string     // 'left' | 'center' | 'right' | 'justify'
  spacing?: WordSpacing
  indent?: WordIndent
  style?: string
}

/** 边框 */
export interface WordBorder {
  style?: string   // 'single' | 'dashed' | 'dotted' | 'double' | 'none' | 'nil'
  width?: number   // pt
  color?: string
}

/** 表格边框集 */
export interface WordTableBorders {
  top?: WordBorder
  bottom?: WordBorder
  left?: WordBorder
  right?: WordBorder
  insideH?: WordBorder
  insideV?: WordBorder
}

/** 单元格段落 */
export interface WordCellParagraph {
  runs: WordPaginatedRun[]
  alignment?: string
  spacing?: WordSpacing
  indent?: WordIndent
}

/** 表格单元格 */
export interface WordTableCell {
  paragraphs?: WordCellParagraph[]
  runs?: WordPaginatedRun[]
  width?: number
  gridSpan?: number
  vMerge?: string      // 'restart' | 'continue'
  vAlign?: string      // 'top' | 'center' | 'bottom'
  borders?: WordTableBorders
}

/** 表格行 */
export interface WordTableRow {
  cells: WordTableCell[]
  height?: number
  heightRule?: string   // 'exact' | 'atLeast'
}

/** 表格块 */
export interface WordPaginatedTable {
  type: string           // 'table'
  rows: WordTableRow[]
  grid?: number[]
  tableWidth?: number
  alignment?: string
  borders?: WordTableBorders
}

/** 块类型联合 */
export type WordBlock = WordPaginatedParagraph | WordPaginatedTable

/** 浮动图片位置 */
export interface WordImagePosition {
  offset?: number
  align?: string        // 'left' | 'center' | 'right' | 'top' | 'bottom'
  relativeFrom?: string // 'page' | 'column' | 'paragraph'
}

/** 浮动图片 */
export interface WordPaginatedImage {
  id?: string
  url?: string
  thumbnailUrl?: string
  widthPt?: number
  heightPt?: number
  layoutType?: string    // 'anchor' | 'inline'
  behindDoc?: boolean
  anchorBlockId?: string
  positionH?: WordImagePosition
  positionV?: WordImagePosition
}

/** 序列化用的 JSON 结构 */
export interface WordDocumentJsonObject {
  meta: WordPaginatedMeta
  pages: WordPaginatedPage[]
  blocks: Record<string, object>
  blockOrder: string[]
  images: Record<string, object>
}

/** 保存请求体 */
export interface WordSaveRequestBody {
  document: WordDocumentJsonObject
}

/** 分页文档（使用 Map 替代 Record 以兼容 ArkTS 索引访问限制） */
export class WordPaginatedDocument {
  meta: WordPaginatedMeta
  pages: WordPaginatedPage[]
  blocks: Map<string, WordBlock>
  blockOrder: string[]
  images: Map<string, WordPaginatedImage>

  constructor(
    meta: WordPaginatedMeta,
    pages: WordPaginatedPage[],
    blocks: Map<string, WordBlock>,
    blockOrder: string[],
    images: Map<string, WordPaginatedImage>
  ) {
    this.meta = meta
    this.pages = pages
    this.blocks = blocks
    this.blockOrder = blockOrder
    this.images = images
  }

  getBlock(blockId: string): WordBlock | undefined {
    return this.blocks.get(blockId)
  }

  getImage(imageId: string): WordPaginatedImage | undefined {
    return this.images.get(imageId)
  }

  /** 更新段落块（返回新文档实例） */
  updateParagraph(blockId: string, newParagraph: WordPaginatedParagraph): WordPaginatedDocument {
    const newBlocks = new Map<string, WordBlock>(this.blocks)
    newBlocks.set(blockId, newParagraph)
    return new WordPaginatedDocument(this.meta, this.pages, newBlocks, this.blockOrder, this.images)
  }

  /** 更新表格块（返回新文档实例） */
  updateTable(blockId: string, newTable: WordPaginatedTable): WordPaginatedDocument {
    const newBlocks = new Map<string, WordBlock>(this.blocks)
    newBlocks.set(blockId, newTable)
    return new WordPaginatedDocument(this.meta, this.pages, newBlocks, this.blockOrder, this.images)
  }

  /** 序列化为可发送到服务端的 JSON 对象 */
  toJsonObject(): WordDocumentJsonObject {
    const blocksObj: Record<string, object> = {}
    this.blocks.forEach((v: WordBlock, k: string) => {
      blocksObj[k] = v as object
    })
    const imagesObj: Record<string, object> = {}
    this.images.forEach((v: WordPaginatedImage, k: string) => {
      imagesObj[k] = v as object
    })
    const result: WordDocumentJsonObject = {
      meta: this.meta,
      pages: this.pages,
      blocks: blocksObj,
      blockOrder: this.blockOrder,
      images: imagesObj
    }
    return result
  }
}

/** pt 转 vp（鸿蒙使用 vp 单位） */
const PT_TO_VP: number = 1.333

export function ptToVp(pt: number): number {
  return (pt || 0) * PT_TO_VP
}

/** 解析安全颜色值 */
export function safeColor(color: string | undefined): string {
  if (!color) {
    return ''
  }
  const c = color.replace(/^#/, '')
  if (/^[0-9a-fA-F]{6}$/.test(c)) {
    return '#' + c
  }
  if (/^[0-9a-fA-F]{3}$/.test(c)) {
    return '#' + c
  }
  return color
}

/** 获取段落纯文本 */
export function getParagraphPlainText(para: WordPaginatedParagraph): string {
  let text = ''
  for (const run of para.runs) {
    if (run.text && run.type !== 'image') {
      text += run.text
    }
  }
  return text
}

/** 用新文本替换段落所有 run（保留首个 run 的格式） */
export function paragraphWithNewText(para: WordPaginatedParagraph, newText: string): WordPaginatedParagraph {
  const firstRun = para.runs.length > 0 ? para.runs[0] : {} as WordPaginatedRun
  const newRun: WordPaginatedRun = {
    text: newText,
    bold: firstRun.bold,
    italic: firstRun.italic,
    underline: firstRun.underline,
    color: firstRun.color,
    fontSize: firstRun.fontSize
  }
  return {
    type: para.type,
    runs: [newRun],
    alignment: para.alignment,
    spacing: para.spacing,
    indent: para.indent,
    style: para.style
  }
}

/** 获取单元格纯文本 */
export function getCellPlainText(cell: WordTableCell): string {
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

/** 用新文本替换单元格（返回新表格） */
export function tableWithCellText(
  table: WordPaginatedTable,
  rowIndex: number,
  cellIndex: number,
  newText: string
): WordPaginatedTable {
  const newRows: WordTableRow[] = []
  for (let ri = 0; ri < table.rows.length; ri++) {
    if (ri !== rowIndex) {
      newRows.push(table.rows[ri])
      continue
    }
    const row = table.rows[ri]
    const newCells: WordTableCell[] = []
    for (let ci = 0; ci < row.cells.length; ci++) {
      if (ci !== cellIndex) {
        newCells.push(row.cells[ci])
        continue
      }
      const cell = row.cells[ci]
      const firstRun: WordPaginatedRun = (cell.runs && cell.runs.length > 0)
        ? cell.runs[0]
        : { text: '' }
      const newRun: WordPaginatedRun = {
        text: newText,
        bold: firstRun.bold,
        italic: firstRun.italic,
        underline: firstRun.underline,
        color: firstRun.color,
        fontSize: firstRun.fontSize
      }
      newCells.push({
        runs: [newRun],
        width: cell.width,
        gridSpan: cell.gridSpan,
        vMerge: cell.vMerge,
        vAlign: cell.vAlign,
        borders: cell.borders
      })
    }
    newRows.push({ cells: newCells, height: row.height, heightRule: row.heightRule })
  }
  return {
    type: table.type,
    rows: newRows,
    grid: table.grid,
    tableWidth: table.tableWidth,
    alignment: table.alignment,
    borders: table.borders
  }
}

/** 解析文档 JSON */
export function parseWordPaginatedDocument(jsonStr: string): WordPaginatedDocument {
  const raw = JSON.parse(jsonStr) as Record<string, Object>
  const rawMeta = raw['meta'] as WordPaginatedMeta | undefined
  const meta: WordPaginatedMeta = {
    pageWidth: rawMeta?.pageWidth || 595.28,
    pageHeight: rawMeta?.pageHeight || 841.89,
    margins: rawMeta?.margins || { top: 52, bottom: 52, left: 52, right: 52 },
    defaultFontSize: rawMeta?.defaultFontSize || 12,
    lineHeight: rawMeta?.lineHeight || 1.15
  }
  const pages = (raw['pages'] || []) as WordPaginatedPage[]
  const blockOrder = (raw['blockOrder'] || []) as string[]

  // 将 JSON 对象转为 Map
  const blocks = new Map<string, WordBlock>()
  const rawBlocks = raw['blocks'] as Record<string, Object> | undefined
  if (rawBlocks) {
    const blockKeys = Object.keys(rawBlocks)
    for (const key of blockKeys) {
      blocks.set(key, rawBlocks[key] as WordBlock)
    }
  }

  const images = new Map<string, WordPaginatedImage>()
  const rawImages = raw['images'] as Record<string, Object> | undefined
  if (rawImages) {
    const imgKeys = Object.keys(rawImages)
    for (const key of imgKeys) {
      images.set(key, rawImages[key] as WordPaginatedImage)
    }
  }

  return new WordPaginatedDocument(meta, pages, blocks, blockOrder, images)
}
