/**
 * PDF导出器
 * 参考: ktt-android/app/.../core/export/PdfExporter.kt
 * 手工构建 PDF 1.4 二进制文件，嵌入 JPEG 图片
 */
import { image } from '@kit.ImageKit'
import { fileIo as fs, fileUri } from '@kit.CoreFileKit'
import { common } from '@kit.AbilityKit'
import { http } from '@kit.NetworkKit'
import { util } from '@kit.ArkTS'
import { photoAccessHelper } from '@kit.MediaLibraryKit'

/**
 * 纸张大小
 */
export enum PaperSize {
  A4 = 'A4',           // 210 x 297 mm (595 x 842 pt)
  LETTER = 'LETTER',   // 216 x 279 mm (612 x 792 pt)
  FIT_IMAGE = 'FIT'    // 适应图片大小
}

/**
 * PDF导出选项
 */
export interface PdfExportOptions {
  paperSize: PaperSize
  margin: number      // 边距 (pt)
  quality: number     // 图片质量 1-100
}

/**
 * 纸张尺寸信息接口
 */
interface PaperDimensions {
  width: number
  height: number
}

/**
 * 默认导出选项
 */
export const DEFAULT_PDF_OPTIONS: PdfExportOptions = {
  paperSize: PaperSize.A4,
  margin: 20,
  quality: 90
}

/**
 * 纸张尺寸信息类
 */
class PaperSizesMap {
  private sizes: Map<string, PaperDimensions> = new Map()

  constructor() {
    this.sizes.set(PaperSize.A4, { width: 595, height: 842 } as PaperDimensions)
    this.sizes.set(PaperSize.LETTER, { width: 612, height: 792 } as PaperDimensions)
  }

  get(key: string): PaperDimensions | undefined {
    return this.sizes.get(key)
  }
}

const PAPER_SIZES = new PaperSizesMap()

/**
 * PDF 页面图片数据
 */
interface PdfPageImageData {
  jpegBytes: ArrayBuffer
  widthPx: number
  heightPx: number
}

/**
 * PDF导出器
 * 通过手工构建 PDF 1.4 格式二进制实现真正的 PDF 文件生成
 */
export class PdfExporter {
  private context: common.UIAbilityContext

  constructor(context: common.UIAbilityContext) {
    this.context = context
  }

  /**
   * 获取导出目录
   */
  private getExportDir(): string {
    const filesDir = this.context.filesDir
    const exportDir = `${filesDir}/export`
    try {
      fs.accessSync(exportDir)
    } catch {
      fs.mkdirSync(exportDir, true)
    }
    return exportDir
  }

  /**
   * 导出为 PDF（生成真实 PDF 文件）
   * @param imagePaths 图片路径列表（已经是白纸合成后的图片）
   * @param fileName 输出文件名（不含扩展名）
   * @param options 导出选项
   * @returns 导出的 PDF 文件路径，失败返回 null
   */
  async exportToPdf(
    imagePaths: string[],
    fileName: string,
    options: PdfExportOptions = DEFAULT_PDF_OPTIONS
  ): Promise<string | null> {
    if (imagePaths.length === 0) {
      return null
    }

    try {
      const exportDir = this.getExportDir()
      const outputPath = `${exportDir}/${fileName}.pdf`

      // 收集每页的 JPEG 数据和尺寸信息
      const pages: PdfPageImageData[] = []

      for (let i = 0; i < imagePaths.length; i++) {
        const srcPath = imagePaths[i]
        try {
          const srcBytes = await this.readSourceBytes(srcPath)

          // 创建图片源获取尺寸信息
          const imageSource = image.createImageSource(srcBytes)
          const imageInfo = await imageSource.getImageInfo()
          const widthPx = imageInfo.size.width
          const heightPx = imageInfo.size.height

          let jpegBytes: ArrayBuffer
          // 检查源数据是否已经是 JPEG（魔数 0xFF 0xD8），
          // 如果是则直接使用原始字节，避免大图解码为 PixelMap 导致 OOM
          const header = new Uint8Array(srcBytes)
          if (header.length >= 2 && header[0] === 0xFF && header[1] === 0xD8) {
            jpegBytes = srcBytes
            imageSource.release()
          } else {
            // 非 JPEG 图片需要转码
            const pixelMap = await imageSource.createPixelMap({ editable: false })
            const packer = image.createImagePacker()
            jpegBytes = await packer.packing(pixelMap, {
              format: 'image/jpeg',
              quality: options.quality
            })
            pixelMap.release()
            packer.release()
            imageSource.release()
          }

          const pageData: PdfPageImageData = {
            jpegBytes: jpegBytes,
            widthPx: widthPx,
            heightPx: heightPx
          }
          pages.push(pageData)
        } catch (pageErr) {
          console.warn(`[PdfExporter] page ${i + 1} failed: ${JSON.stringify(pageErr)}`)
        }
      }

      if (pages.length === 0) {
        return null
      }
      if (pages.length !== imagePaths.length) {
        console.error(`[PdfExporter] 导出中止：页面读取不完整 expected=${imagePaths.length}, actual=${pages.length}`)
        return null
      }

      // 构建 PDF 二进制
      const pdfBytes = this.buildPdf(pages, options)

      // 写入文件
      const file = fs.openSync(outputPath, fs.OpenMode.CREATE | fs.OpenMode.WRITE_ONLY | fs.OpenMode.TRUNC)
      fs.writeSync(file.fd, pdfBytes)
      fs.closeSync(file)

      return outputPath
    } catch (error) {
      console.error('PdfExporter', `exportToPdf error: ${JSON.stringify(error)}`)
      return null
    }
  }

  /**
   * 构建 PDF 1.4 二进制数据
   * PDF 结构：
   *   Obj 1: Catalog
   *   Obj 2: Pages
   *   对于每页 i (从0开始)：
   *     Obj 3+i*3:   Page
   *     Obj 3+i*3+1: Image XObject (JPEG stream)
   *     Obj 3+i*3+2: Content Stream (绘制指令)
   */
  private buildPdf(
    pages: PdfPageImageData[],
    options: PdfExportOptions
  ): ArrayBuffer {
    const encoder = new util.TextEncoder()
    const chunks: ArrayBuffer[] = []
    const offsets: number[] = [] // 每个对象的字节偏移
    let currentOffset = 0

    const writeStr = (s: string): void => {
      const encoded: Uint8Array = encoder.encodeInto(s)
      const buf: ArrayBuffer = encoded.slice(0, encoded.length).buffer as ArrayBuffer
      chunks.push(buf)
      currentOffset += buf.byteLength
    }

    const writeBytes = (buf: ArrayBuffer): void => {
      chunks.push(buf)
      currentOffset += buf.byteLength
    }

    // PDF Header
    writeStr('%PDF-1.4\n%\xE2\xE3\xCF\xD3\n')

    const pageCount = pages.length
    // 每页需要 3 个对象: Page, Image XObject, Content Stream
    // Obj 1: Catalog, Obj 2: Pages, 之后每页 3 个对象
    const totalObjects = 2 + pageCount * 3

    // 构建 Pages 的 Kids 引用列表
    const kidsRefs: string[] = []
    for (let i = 0; i < pageCount; i++) {
      kidsRefs.push(`${3 + i * 3} 0 R`)
    }

    // Obj 1: Catalog
    offsets.push(currentOffset)
    writeStr('1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n')

    // Obj 2: Pages
    offsets.push(currentOffset)
    writeStr(`2 0 obj\n<< /Type /Pages /Kids [${kidsRefs.join(' ')}] /Count ${pageCount} >>\nendobj\n`)

    // 每页的对象
    for (let i = 0; i < pageCount; i++) {
      const page = pages[i]
      const pageObjNum = 3 + i * 3
      const imageObjNum = 3 + i * 3 + 1
      const contentObjNum = 3 + i * 3 + 2

      // 计算页面尺寸 (pt)
      let pageWidthPt: number
      let pageHeightPt: number

      if (options.paperSize === PaperSize.FIT_IMAGE) {
        // 适应图片：将像素按 72 DPI 转换为 pt（但限制最大为合理打印尺寸）
        // 使用 150 DPI 作为映射比例，使图片不会过大
        const dpi = 150
        pageWidthPt = Math.round(page.widthPx * 72 / dpi)
        pageHeightPt = Math.round(page.heightPx * 72 / dpi)
      } else {
        const paperDim = PAPER_SIZES.get(options.paperSize)
        pageWidthPt = paperDim ? paperDim.width : 595
        pageHeightPt = paperDim ? paperDim.height : 842
      }

      // 图片在页面上的绘制区域（考虑边距，等比缩放）
      const margin = options.margin
      const availW = pageWidthPt - 2 * margin
      const availH = pageHeightPt - 2 * margin
      const scaleW = availW / page.widthPx
      const scaleH = availH / page.heightPx
      const scale = Math.min(scaleW, scaleH, 1) // 不放大，只缩小
      const drawW = Math.round(page.widthPx * scale)
      const drawH = Math.round(page.heightPx * scale)
      // 居中
      const drawX = Math.round(margin + (availW - drawW) / 2)
      const drawY = Math.round(margin + (availH - drawH) / 2)

      // Content Stream: 绘制图片的 PDF 指令
      const contentStr =
        `q\n1 1 1 rg\n0 0 ${pageWidthPt} ${pageHeightPt} re f\nQ\n` +
        `q\n${drawW} 0 0 ${drawH} ${drawX} ${drawY} cm\n/Img${i} Do\nQ\n`
      const contentEncoded: Uint8Array = encoder.encodeInto(contentStr)
      const contentBytes: ArrayBuffer = contentEncoded.slice(0, contentEncoded.length).buffer as ArrayBuffer

      // Page object
      offsets.push(currentOffset)
      writeStr(`${pageObjNum} 0 obj\n`)
      writeStr(`<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${pageWidthPt} ${pageHeightPt}]\n`)
      writeStr(`   /Contents ${contentObjNum} 0 R\n`)
      writeStr(`   /Resources << /XObject << /Img${i} ${imageObjNum} 0 R >> >> >>\n`)
      writeStr('endobj\n')

      // Image XObject (JPEG stream)
      offsets.push(currentOffset)
      writeStr(`${imageObjNum} 0 obj\n`)
      writeStr(`<< /Type /XObject /Subtype /Image /Width ${page.widthPx} /Height ${page.heightPx}\n`)
      writeStr(`   /ColorSpace /DeviceRGB /BitsPerComponent 8\n`)
      writeStr(`   /Filter /DCTDecode /Length ${page.jpegBytes.byteLength} >>\n`)
      writeStr('stream\n')
      writeBytes(page.jpegBytes)
      writeStr('\nendstream\nendobj\n')

      // Content Stream
      offsets.push(currentOffset)
      writeStr(`${contentObjNum} 0 obj\n`)
      writeStr(`<< /Length ${contentBytes.byteLength} >>\n`)
      writeStr('stream\n')
      writeBytes(contentBytes)
      writeStr('\nendstream\nendobj\n')
    }

    // Cross-reference table
    const xrefOffset = currentOffset
    writeStr('xref\n')
    writeStr(`0 ${totalObjects + 1}\n`)
    writeStr('0000000000 65535 f \n')
    for (let i = 0; i < totalObjects; i++) {
      const offsetStr = offsets[i].toString().padStart(10, '0')
      writeStr(`${offsetStr} 00000 n \n`)
    }

    // Trailer
    writeStr('trailer\n')
    writeStr(`<< /Size ${totalObjects + 1} /Root 1 0 R >>\n`)
    writeStr('startxref\n')
    writeStr(`${xrefOffset}\n`)
    writeStr('%%EOF\n')

    // 合并所有 chunks 为单个 ArrayBuffer
    let totalSize = 0
    for (const chunk of chunks) {
      totalSize += chunk.byteLength
    }
    const result = new ArrayBuffer(totalSize)
    const resultView = new Uint8Array(result)
    let pos = 0
    for (const chunk of chunks) {
      resultView.set(new Uint8Array(chunk), pos)
      pos += chunk.byteLength
    }

    return result
  }

  /**
   * 获取页面尺寸
   */
  private getPageSize(paperSize: PaperSize): PaperDimensions {
    if (paperSize === PaperSize.FIT_IMAGE) {
      const fitDim: PaperDimensions = { width: 0, height: 0 }
      return fitDim
    }
    return PAPER_SIZES.get(paperSize) || PAPER_SIZES.get(PaperSize.A4) || { width: 595, height: 842 } as PaperDimensions
  }

  /**
   * 复制文件
   */
  private async copyFile(src: string, dest: string): Promise<void> {
    try {
      const buffer = await this.readSourceBytes(src)
      const destFile = fs.openSync(dest, fs.OpenMode.CREATE | fs.OpenMode.WRITE_ONLY)
      fs.writeSync(destFile.fd, buffer)
      fs.closeSync(destFile)
    } catch (error) {
      console.error('PdfExporter', `copyFile error: ${JSON.stringify(error)}`)
    }
  }

  /**
   * 保存图片到相册
   */
  async saveImageToGallery(imagePath: string): Promise<boolean> {
    try {
      const sourceBytes = await this.readSourceBytes(imagePath)
      const extension = this.resolveImageExtension(imagePath, sourceBytes)
      const helper = photoAccessHelper.getPhotoAccessHelper(this.context)
      const uri = await helper.createAsset(photoAccessHelper.PhotoType.IMAGE, extension)
      const destFile = fs.openSync(uri, fs.OpenMode.WRITE_ONLY)
      try {
        fs.writeSync(destFile.fd, sourceBytes)
      } finally {
        fs.closeSync(destFile)
      }
      console.info('PdfExporter', `saveImageToGallery success: ${imagePath}`)
      return true
    } catch (error) {
      console.error('PdfExporter', `saveImageToGallery error: ${JSON.stringify(error)}`)
      return false
    }
  }

  /**
   * 批量保存图片到相册
   */
  async saveImagesToGallery(imagePaths: string[]): Promise<number> {
    let successCount = 0
    for (const path of imagePaths) {
      if (await this.saveImageToGallery(path)) {
        successCount++
      }
    }
    return successCount
  }

  readSourceBytes(source: string): Promise<ArrayBuffer> {
    if (!source) {
      throw new Error('图片路径为空')
    }

    if (source.startsWith('http://') || source.startsWith('https://')) {
      return this.downloadBytes(source)
    }

    const localPath = this.normalizeLocalPath(source)
    const srcFile = fs.openSync(localPath, fs.OpenMode.READ_ONLY)
    try {
      const srcStat = fs.statSync(localPath)
      const buffer = new ArrayBuffer(srcStat.size)
      fs.readSync(srcFile.fd, buffer)
      return Promise.resolve(buffer)
    } finally {
      fs.closeSync(srcFile)
    }
  }

  private normalizeLocalPath(source: string): string {
    if (source.startsWith('file://')) {
      return new fileUri.FileUri(source).path
    }
    return source
  }

  private async downloadBytes(url: string): Promise<ArrayBuffer> {
    const httpRequest = http.createHttp()
    try {
      const response = await httpRequest.request(url, {
        method: http.RequestMethod.GET,
        expectDataType: http.HttpDataType.ARRAY_BUFFER,
        connectTimeout: 15000,
        readTimeout: 30000,
        maxLimit: 50 * 1024 * 1024
      })
      if (response.responseCode < 200 || response.responseCode >= 300) {
        throw new Error(`下载失败: ${response.responseCode}`)
      }
      return response.result as ArrayBuffer
    } finally {
      httpRequest.destroy()
    }
  }

  private resolveImageExtension(source: string, buffer: ArrayBuffer): string {
    const normalizedSource = source.split('?')[0].toLowerCase()
    if (normalizedSource.endsWith('.png')) {
      return 'png'
    }
    if (normalizedSource.endsWith('.webp')) {
      return 'webp'
    }
    if (normalizedSource.endsWith('.jpeg') || normalizedSource.endsWith('.jpg')) {
      return 'jpg'
    }

    const header = new Uint8Array(buffer)
    if (header.length >= 12 &&
      header[0] === 0x52 && header[1] === 0x49 && header[2] === 0x46 && header[3] === 0x46 &&
      header[8] === 0x57 && header[9] === 0x45 && header[10] === 0x42 && header[11] === 0x50) {
      return 'webp'
    }
    if (header.length >= 4 &&
      header[0] === 0x89 && header[1] === 0x50 && header[2] === 0x4E && header[3] === 0x47) {
      return 'png'
    }
    if (header.length >= 2 && header[0] === 0xFF && header[1] === 0xD8) {
      return 'jpg'
    }
    return 'jpg'
  }
}

/**
 * 导出格式
 */
export enum ExportFormat {
  PDF = 'pdf',
  IMAGE = 'image',
  WORD = 'word',
  EXCEL = 'excel',
  TXT = 'txt'
}

/**
 * 导出结果
 */
export interface ExportResult {
  success: boolean
  filePath?: string
  error?: string
}
