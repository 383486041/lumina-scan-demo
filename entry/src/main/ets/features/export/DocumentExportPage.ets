/**
 * 文档导出页面
 * 保持与安卓端UI一致
 * 完整功能：分享、复制链接、打印、保存图片、导出PDF/Word/Excel/TXT
 */
import { router } from '@kit.ArkUI'
import { common } from '@kit.AbilityKit'
import { pasteboard } from '@kit.BasicServicesKit'
import { PdfExporter, PaperSize } from './PdfExporter'
import { promptAction } from '@kit.ArkUI'
import { exportService, ShareInfo } from '../../services/ExportService'
import { shareHelper, ShareType } from '../../services/ShareHelper'
import { CloudOcrService } from '../../services/ocr/CloudOcrService'
import { OCRResult } from '../../services/ocr/CloudOcrModels'
import { cloudScanService } from '../../services/cloud/CloudScanService'
import { documentConvertService } from '../../services/DocumentConvertService'
import { ossService } from '../../services/OssService'
import { http } from '@kit.NetworkKit'
import { util } from '@kit.ArkTS'
import { fileIo } from '@kit.CoreFileKit'
import { featureQuotaManager } from '../../services/FeatureQuotaManager'
import { FeatureKey } from '../../services/FeatureQuotaService'
import { documentFormatsService } from '../../services/DocumentFormatsService'
import { documentService } from '../../services/DocumentService'
import { wordPaginatedService } from '../word/WordPaginatedService'
import { RouterPath } from '../../common/router/RouterPath'
import { VipUpgradeDialog } from '../../common/components/VipUpgradeDialog'
import { sessionManager } from '../../services/SessionManager'

/**
 * 路由参数
 */
interface ExportParams {
  documentId: string
  documentTitle: string
  documentType?: string
  pageCount: number
  previewImages: string[]
  sourceImages?: string[]
  fileUrl?: string
}

@Entry
@Component
struct DocumentExportPage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @State documentId: string = ''
  @State documentTitle: string = '未命名文档'
  @State documentType: string = ''
  @State pageCount: number = 1
  @State previewImages: string[] = []
  @State sourceImages: string[] = []
  @State fileUrl: string = ''
  @State isExporting: boolean = false
  @State loadingText: string = '加载中...'
  @State shareUrl: string = ''
  @State shareThumbnailUrl: string = ''
  @State isPreparingShare: boolean = false

  private context: common.UIAbilityContext = getContext(this) as common.UIAbilityContext
  private pdfExporter: PdfExporter = new PdfExporter(this.context)
  private pendingQuotaConsume: string = ''

  aboutToAppear(): void {
    this.loadParams()
    this.resolveSourceImages()
    this.prepareShare()
    featureQuotaManager.showVipInterceptPopup('document_export', false).catch((err: Error) => {
      console.error(`[DocumentExportPage] showVipInterceptPopup failed: ${err.message}`)
    })
  }

  onPageShow(): void {
    // 分享面板关闭后，页面恢复时消耗配额并显示 toast
    if (this.pendingQuotaConsume) {
      const featureKey = this.resolveExportFeatureKey(this.pendingQuotaConsume)
      this.pendingQuotaConsume = ''
      if (featureKey) {
        featureQuotaManager.consumeAsync(featureKey)
      }
    }
  }

  /**
   * 加载路由参数
   */
  private loadParams(): void {
    try {
      const params = router.getParams() as ExportParams
      if (params) {
        this.documentId = params.documentId || ''
        this.documentTitle = params.documentTitle || '未命名文档'
        this.documentType = params.documentType || ''
        this.pageCount = params.pageCount || 1
        this.previewImages = params.previewImages || []
        this.sourceImages = params.sourceImages && params.sourceImages.length > 0
          ? params.sourceImages : this.previewImages
        this.fileUrl = params.fileUrl || ''
        console.info(`[DocumentExportPage] loadParams: documentId=${this.documentId}, documentType=${this.documentType}, fileUrl=${this.fileUrl || '(empty)'}, pageCount=${this.pageCount}`)
      }
    } catch (error) {
      console.error('[DocumentExportPage]', `loadParams error: ${JSON.stringify(error)}`)
    }
  }

  /**
   * 对 sourceImages 中的私有 OSS URL 进行签名，确保后续下载可用
   */
  private async resolveSourceImages(): Promise<void> {
    const resolved: string[] = []
    for (const url of this.sourceImages) {
      if (url && (url.startsWith('http://') || url.startsWith('https://')) && ossService.isPrivateOssUrl(url)) {
        try {
          resolved.push(await ossService.getAccessibleUrl(url))
        } catch (_e) {
          resolved.push(url)
        }
      } else {
        resolved.push(url)
      }
    }
    this.sourceImages = resolved
  }

  /**
   * 准备分享链接（页面加载时异步执行）
   */
  private prepareShare(): void {
    if (!this.documentId) {
      return
    }
    if (!exportService.hasRemoteId(this.documentId)) {
      console.info('[DocumentExportPage] local document, skip prepareShare')
      return
    }

    this.isPreparingShare = true
    exportService.preparePublicShare(this.documentId, this.documentType)
      .then((info: ShareInfo | null) => {
        if (info) {
          this.shareUrl = info.shareUrl
          this.shareThumbnailUrl = info.thumbnailUrl || ''
          console.info(`[DocumentExportPage] share prepared: ${info.shareUrl}`)
        }
      })
      .catch((err: Error) => {
        console.error(`[DocumentExportPage] prepareShare error: ${err.message}`)
      })
      .finally(() => {
        this.isPreparingShare = false
      })
  }

  private goBack(): void {
    router.back()
  }

  private showToast(message: string): void {
    promptAction.showToast({ message: message, duration: 2000 })
  }

  private getDisplayPageCount(): number {
    if (this.sourceImages.length > 0) {
      return this.sourceImages.length
    }
    if (this.previewImages.length > 0) {
      return this.previewImages.length
    }
    return this.pageCount
  }

  // ===================== 快捷分享处理 =====================

  /**
   * 微信分享（HarmonyOS 使用系统分享面板替代）
   */
  private handleWechatShare(): void {
    void this.guardDocumentFeatureAction(async (): Promise<void> => {
      this.handleMoreShareCore()
    })
  }

  /**
   * 复制链接到剪贴板
   */
  private handleCopyLink(): void {
    void this.guardDocumentFeatureAction(async (): Promise<void> => {
      this.handleCopyLinkCore()
    })
  }

  private handleCopyLinkCore(): void {
    if (this.shareUrl) {
      this.doCopyLink(this.shareUrl)
      return
    }
    if (this.isPreparingShare) {
      this.showToast('分享链接准备中，请稍后再试')
      return
    }
    // 尝试重新获取分享链接
    this.showToast('分享链接准备中，请稍后再试')
    this.prepareShare()
  }

  private doCopyLink(url: string): void {
    try {
      const pasteData = pasteboard.createData(pasteboard.MIMETYPE_TEXT_PLAIN, url)
      const systemPasteboard = pasteboard.getSystemPasteboard()
      systemPasteboard.setData(pasteData).then(() => {
        this.showToast('链接已复制到剪贴板')
      }).catch((err: Error) => {
        console.error(`[DocumentExportPage] copyLink setData error: ${err.message}`)
        this.showToast('复制失败')
      })
    } catch (err) {
      console.error(`[DocumentExportPage] copyLink error: ${JSON.stringify(err)}`)
      this.showToast('复制失败')
    }
  }

  /**
   * 打印（生成PDF后通过系统分享/打印）
   */
  private handlePrint(): void {
    void this.guardDocumentFeatureAction(async (): Promise<void> => {
      this.handlePrintCore()
    })
  }

  private handlePrintCore(): void {
    if (this.sourceImages.length === 0) {
      this.showToast('没有可打印的内容')
      return
    }
    if (this.isExporting) {
      return
    }
    this.doPrint()
  }

  private doPrint(): void {
    this.isExporting = true
    this.loadingText = '正在准备打印...'
    this.doExportPdfForPrint()
  }

  private async doExportPdfForPrint(): Promise<void> {
    try {
      const fileName = this.generateFileName()
      const result = await this.pdfExporter.exportToPdf(
        this.sourceImages, fileName,
        { paperSize: PaperSize.A4, margin: 20, quality: 90 }
      )
      if (result) {
        shareHelper.init(this.context)
        await shareHelper.shareFile(result, { type: ShareType.PDF, title: '打印文档' })
      } else {
        this.showToast('打印准备失败')
      }
    } catch (err) {
      console.error(`[DocumentExportPage] print error: ${JSON.stringify(err)}`)
      this.showToast('打印准备失败')
    } finally {
      this.isExporting = false
    }
  }

  /**
   * 更多分享（系统分享面板）
   */
  private handleMoreShare(): void {
    void this.guardDocumentFeatureAction(async (): Promise<void> => {
      this.handleMoreShareCore()
    })
  }

  private handleMoreShareCore(): void {
    if (this.shareUrl) {
      shareHelper.init(this.context)
      shareHelper.shareText(this.shareUrl, this.documentTitle)
      return
    }
    if (this.isPreparingShare) {
      this.showToast('分享链接准备中，请稍后再试')
      return
    }
    this.showToast('分享链接准备中，请稍后再试')
    this.prepareShare()
  }

  // ===================== 导出操作 =====================

  /**
   * 是否为非图片类型文档（PDF/Word/Excel）
   */
  private isNonImageDocument(): boolean {
    return this.documentType === 'pdf' || this.documentType === 'word' || this.documentType === 'excel'
  }

  private isLimitedScanDocument(): boolean {
    return this.documentType === 'scan_ppt' ||
      this.documentType === 'scan_whiteboard' ||
      this.documentType === 'scan_handwriting'
  }

  private getExportIconForType(): Resource {
    switch (this.documentType) {
      case 'pdf': return $r('app.media.ic_pdf_export')
      case 'word': return $r('app.media.ic_word')
      case 'excel': return $r('app.media.ic_excel')
      default: return $r('app.media.ic_image')
    }
  }

  private getExportLabelForType(): string {
    switch (this.documentType) {
      case 'pdf': return '以PDF导出'
      case 'word': return '以Word文件导出'
      case 'excel': return '以Excel文件导出'
      default: return '导出'
    }
  }

  /**
   * 特殊文档（去手写/去水印）导出不消耗配额
   */
  private isSpecialDocument(): boolean {
    return this.documentType === 'exam_erase' || this.documentType === 'watermark'
  }

  private resolveExportFeatureKey(documentType: string): FeatureKey | null {
    if (documentType === 'exam_erase') {
      return FeatureKey.HANDWRITING_ERASE
    }
    if (documentType === 'watermark') {
      return FeatureKey.WATERMARK_REMOVE
    }
    return FeatureKey.DOCUMENT_SCAN
  }

  /**
   * 带配额检查执行导出（特殊文档跳过检查）
   */
  private checkQuotaAndExport(action: () => Promise<void>): void {
    void this.guardDocumentFeatureAction(action)
  }

  private async guardDocumentFeatureAction(action: () => Promise<void>): Promise<void> {
    const isVip = await sessionManager.isVip()
    if (isVip) {
      await action()
      return
    }

    VipUpgradeDialog.show()
  }

  /**
   * 保存图片到相册
   */
  private handleSaveImages(): void {
    if (this.sourceImages.length === 0) {
      this.showToast('没有可保存的图片')
      return
    }
    if (this.isExporting) {
      return
    }
    this.checkQuotaAndExport(async (): Promise<void> => {
      await this.doSaveImages()
    })
  }

  private async doSaveImages(): Promise<void> {
    this.isExporting = true
    this.loadingText = '正在打开系统保存面板...'
    try {
      const shareImagePaths = await this.prepareImagesForSystemSave()
      if (shareImagePaths.length === 0) {
        this.showToast('没有可保存的图片')
        return
      }

      shareHelper.init(this.context)
      this.showToast('请在系统面板中选择“保存到图库”')
      const result = shareImagePaths.length === 1
        ? await shareHelper.shareImage(shareImagePaths[0], this.documentTitle)
        : await shareHelper.shareFiles(shareImagePaths, {
            type: ShareType.IMAGE,
            title: this.documentTitle || '保存为图片'
          })

      if (result.success) {
        this.onExportSucceeded()
      } else {
        this.showToast(result.message || '打开系统保存面板失败')
      }
    } catch (error) {
      console.error('[DocumentExportPage]', `saveImages error: ${JSON.stringify(error)}`)
      this.showToast('打开系统保存面板失败')
    } finally {
      this.isExporting = false
    }
  }

  private async prepareImagesForSystemSave(): Promise<string[]> {
    const cacheDir = `${this.context.cacheDir}/export_image_share`
    this.ensureDirectory(cacheDir)

    const localPaths: string[] = []
    const fileName = this.generateFileName()
    for (let i = 0; i < this.sourceImages.length; i++) {
      const source = this.sourceImages[i]
      const buffer = await this.pdfExporter.readSourceBytes(source)
      const ext = this.resolveImageExtension(source, buffer)
      const filePath = `${cacheDir}/${fileName}_${i + 1}.${ext}`
      const file = fileIo.openSync(filePath,
        fileIo.OpenMode.CREATE | fileIo.OpenMode.WRITE_ONLY | fileIo.OpenMode.TRUNC)
      try {
        fileIo.writeSync(file.fd, buffer)
      } finally {
        fileIo.closeSync(file)
      }
      localPaths.push(filePath)
    }
    return localPaths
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

  private ensureDirectory(path: string): void {
    try {
      if (!fileIo.accessSync(path)) {
        fileIo.mkdirSync(path, true)
      }
    } catch {
      try {
        fileIo.mkdirSync(path, true)
      } catch {
        // directory may already exist
      }
    }
  }

  /**
   * 导出PDF
   */
  private handleExportPdf(): void {
    if (this.sourceImages.length === 0) {
      this.showToast('没有可导出的图片')
      return
    }
    if (this.isExporting) {
      return
    }
    this.checkQuotaAndExport(async (): Promise<void> => {
      await this.doExportPdf()
    })
  }

  private async doExportPdf(): Promise<void> {
    this.isExporting = true
    this.loadingText = '正在生成PDF...'
    try {
      const fileName = this.generateFileName()
      const result = await this.pdfExporter.exportToPdf(
        this.sourceImages, fileName,
        { paperSize: PaperSize.A4, margin: 20, quality: 90 }
      )
      if (result) {
        shareHelper.init(this.context)
        await shareHelper.shareFile(result, { type: ShareType.PDF, title: '以PDF导出' })
        this.onExportSucceeded(true)
      } else {
        this.showToast('PDF导出失败')
      }
    } catch (error) {
      console.error('[DocumentExportPage]', `exportPdf error: ${JSON.stringify(error)}`)
      this.showToast('PDF导出失败')
    } finally {
      this.isExporting = false
    }
  }

  /**
   * 导出Word（对齐安卓端：本地 Typeset 从图片生成）
   */
  private handleExportWord(): void {
    if (this.sourceImages.length === 0) {
      this.showToast('没有可导出的图片')
      return
    }
    if (this.isExporting) {
      return
    }
    this.checkQuotaAndExport(async (): Promise<void> => {
      await this.doExportOfficeLocally('word', 'Word')
    })
  }

  /**
   * 导出Excel（对齐安卓端：本地 Typeset 从图片生成）
   */
  private handleExportExcel(): void {
    if (this.sourceImages.length === 0) {
      this.showToast('没有可导出的图片')
      return
    }
    if (this.isExporting) {
      return
    }
    this.checkQuotaAndExport(async (): Promise<void> => {
      await this.doExportOfficeLocally('excel', 'Excel')
    })
  }

  /**
   * 本地 Office 导出：通过 Typeset 将页面图片转为 Word/Excel
   * 对齐安卓端 startExportWord / startExportExcel（本地 转换，非服务端 export-enhanced）
   */
  private async doExportOfficeLocally(format: 'word' | 'excel', displayName: string): Promise<void> {
    this.isExporting = true
    this.loadingText = `正在生成${displayName}文件...`
    try {
      const allBuffers: ArrayBuffer[] = []
      for (let i = 0; i < this.sourceImages.length; i++) {
        this.loadingText = `正在转换第 ${i + 1}/${this.sourceImages.length} 页...`
        const imgPath = this.sourceImages[i]
        try {
          const base64 = await this.imageFileToBase64(imgPath)
          const buf = format === 'word'
            ? await cloudScanService.convertImageToWord(base64)
            : await cloudScanService.convertImageToExcel(base64)
          allBuffers.push(buf)
        } catch (convertErr) {
          console.warn(`[DocumentExportPage] ${displayName} convert page ${i + 1} failed: ${JSON.stringify(convertErr)}`)
        }
      }

      if (allBuffers.length === 0) {
        this.showToast('未能识别到文字内容')
        return
      }

      // 如果多页，尝试合并；单页直接保存
      const context = getContext(this) as common.UIAbilityContext
      const fileName = this.generateFileName()
      const ext = format === 'word' ? 'docx' : 'xlsx'
      const filePath = `${context.cacheDir}/${fileName}.${ext}`

      if (allBuffers.length === 1) {
        const file = fileIo.openSync(filePath, fileIo.OpenMode.CREATE | fileIo.OpenMode.WRITE_ONLY)
        fileIo.writeSync(file.fd, allBuffers[0])
        fileIo.closeSync(file)
      } else {
        // 多页：先保存各页到临时文件，上传 OSS，调用服务端合并
        this.loadingText = `正在合并${displayName}文件...`
        const mergedPath = await this.mergeOfficeFiles(allBuffers, format, ext, context)
        if (!mergedPath) {
          // 合并失败，降级只保存第一页
          const file = fileIo.openSync(filePath, fileIo.OpenMode.CREATE | fileIo.OpenMode.WRITE_ONLY)
          fileIo.writeSync(file.fd, allBuffers[0])
          fileIo.closeSync(file)
        } else {
          // mergedPath 已写入目标路径
          if (mergedPath !== filePath) {
            fileIo.copyFileSync(mergedPath, filePath)
          }
        }
      }

      shareHelper.init(context)
      await shareHelper.shareFile(filePath, { type: ShareType.FILE, title: `以${displayName}导出` })
        this.onExportSucceeded(true)
    } catch (err) {
      console.error(`[DocumentExportPage] doExportOfficeLocally ${format} error: ${JSON.stringify(err)}`)
      this.showToast(`${displayName}导出失败`)
    } finally {
      this.isExporting = false
    }
  }

  /**
   * 多页 Office 文件合并（上传各分片到 OSS → 调用服务端合并接口）
   */
  private async mergeOfficeFiles(
    buffers: ArrayBuffer[], format: 'word' | 'excel', ext: string,
    context: common.UIAbilityContext
  ): Promise<string | null> {
    try {
      const fileUrls: string[] = []
      for (let i = 0; i < buffers.length; i++) {
        this.loadingText = `正在上传第 ${i + 1}/${buffers.length} 页...`
        const tmpPath = `${context.cacheDir}/tmp_merge_${i}.${ext}`
        const file = fileIo.openSync(tmpPath, fileIo.OpenMode.CREATE | fileIo.OpenMode.WRITE_ONLY)
        fileIo.writeSync(file.fd, buffers[i])
        fileIo.closeSync(file)
        const mimeType = format === 'word'
          ? 'application/vnd.openxmlformats-officedocument.wordprocessingml.document'
          : 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'
        const ossUrl = await ossService.uploadFile(tmpPath, mimeType)
        fileUrls.push(ossUrl)
      }

      this.loadingText = '正在合并文件...'
      const mergedUrl = format === 'word'
        ? await documentConvertService.mergeWordFiles(fileUrls)
        : await documentConvertService.mergeExcelFiles(fileUrls)

      // 下载合并结果
      const resultPath = `${context.cacheDir}/${this.generateFileName()}.${ext}`
      const mergeHttpReq: http.HttpRequest = http.createHttp()
      try {
        const mergeResp: http.HttpResponse = await mergeHttpReq.request(mergedUrl, {
          method: http.RequestMethod.GET,
          expectDataType: http.HttpDataType.ARRAY_BUFFER,
          connectTimeout: 15000,
          readTimeout: 60000
        })
        if (mergeResp.responseCode >= 200 && mergeResp.responseCode < 300 && mergeResp.result instanceof ArrayBuffer) {
          const outFile = fileIo.openSync(resultPath, fileIo.OpenMode.CREATE | fileIo.OpenMode.WRITE_ONLY)
          fileIo.writeSync(outFile.fd, mergeResp.result as ArrayBuffer)
          fileIo.closeSync(outFile)
          return resultPath
        }
      } finally {
        mergeHttpReq.destroy()
      }
    } catch (err) {
      console.warn(`[DocumentExportPage] mergeOfficeFiles failed: ${JSON.stringify(err)}`)
    }
    return null
  }

  /**
   * 读取图片并转为 Base64（兼容本地路径和远程 URL）
   */
  private async imageFileToBase64(imagePath: string): Promise<string> {
    let buf: ArrayBuffer
    if (imagePath.startsWith('http://') || imagePath.startsWith('https://')) {
      // 远程 URL：先下载到内存
      const dlReq: http.HttpRequest = http.createHttp()
      try {
        const resp: http.HttpResponse = await dlReq.request(imagePath, {
          method: http.RequestMethod.GET,
          expectDataType: http.HttpDataType.ARRAY_BUFFER,
          connectTimeout: 15000,
          readTimeout: 30000,
          maxLimit: 50 * 1024 * 1024
        })
        if (resp.responseCode < 200 || resp.responseCode >= 300 || !(resp.result instanceof ArrayBuffer)) {
          throw new Error(`下载图片失败: HTTP ${resp.responseCode}`)
        }
        buf = resp.result as ArrayBuffer
      } finally {
        dlReq.destroy()
      }
    } else {
      // 本地文件
      const file = fileIo.openSync(imagePath, fileIo.OpenMode.READ_ONLY)
      const stat = fileIo.statSync(file.fd)
      buf = new ArrayBuffer(stat.size)
      fileIo.readSync(file.fd, buf)
      fileIo.closeSync(file)
    }
    const base64Helper = new util.Base64Helper()
    return base64Helper.encodeToStringSync(new Uint8Array(buf))
  }

  /**
   * 导出TXT
   */
  private handleExportTxt(): void {
    if (this.sourceImages.length === 0) {
      this.showToast('没有可导出的图片')
      return
    }
    if (this.isExporting) {
      return
    }
    this.checkQuotaAndExport(async (): Promise<void> => {
      await this.doExportTxtLocally()
    })
  }

  /**
   * 本地 TXT 导出：对页面图片 OCR 提取文字（对齐安卓端 exportTxtFromWord 本地流程）
   */
  private async doExportTxtLocally(): Promise<void> {
    this.isExporting = true
    this.loadingText = '正在识别文字...'
    try {
      const allTexts: string[] = []
      for (let i = 0; i < this.sourceImages.length; i++) {
        this.loadingText = `正在识别第 ${i + 1}/${this.sourceImages.length} 页...`
        const imgPath = this.sourceImages[i]
        try {
          const result: OCRResult = await CloudOcrService.getInstance().recognize(imgPath)
          if (result.success && result.text) {
            allTexts.push(result.text)
          }
        } catch (ocrErr) {
          console.warn(`[DocumentExportPage] OCR page ${i + 1} failed: ${JSON.stringify(ocrErr)}`)
        }
      }

      if (allTexts.length === 0) {
        this.showToast('未能识别到文字内容')
        return
      }

      // 写入 TXT 文件
      const context = getContext(this) as common.UIAbilityContext
      const fileName = this.generateFileName()
      const txtPath = `${context.cacheDir}/${fileName}.txt`
      const file = fileIo.openSync(txtPath, fileIo.OpenMode.CREATE | fileIo.OpenMode.WRITE_ONLY)
      const content = allTexts.join('\n\n')
      fileIo.writeSync(file.fd, content)
      fileIo.closeSync(file)

      // 分享
      shareHelper.init(context)
      await shareHelper.shareFile(txtPath, { type: ShareType.FILE, title: '以TXT导出' })
        this.onExportSucceeded(true)
    } catch (err) {
      console.error(`[DocumentExportPage] doExportTxtLocally error: ${JSON.stringify(err)}`)
      this.showToast('TXT导出失败')
    } finally {
      this.isExporting = false
    }
  }

  /**
   * 通用格式导出（通过服务端API）
   */
  private async doExportFormat(format: string, displayName: string): Promise<void> {
    if (!exportService.hasRemoteId(this.documentId)) {
      this.showToast('文档尚未同步到云端，暂无法导出该格式')
      return
    }

    this.isExporting = true
    this.loadingText = `正在生成${displayName}文件...`
    try {
      const filePath = await exportService.exportToFormat(this.documentId, format, this.context)
      if (filePath) {
        shareHelper.init(this.context)
        await shareHelper.shareFile(filePath, { type: ShareType.FILE, title: `以${displayName}导出` })
        this.onExportSucceeded(true)
      } else {
        this.showToast(`${displayName}导出失败`)
      }
    } catch (err) {
      console.error(`[DocumentExportPage] doExportFormat ${format} error: ${JSON.stringify(err)}`)
      this.showToast(`${displayName}导出失败`)
    } finally {
      this.isExporting = false
    }
  }

  /**
   * 导出原始文件（非图片类型文档：PDF/Word/Excel 直接传原文件）
   */
  private handleExportOriginalFile(): void {
    if (this.isExporting) {
      return
    }
    this.checkQuotaAndExport(async (): Promise<void> => {
      await this.doExportOriginalFile()
    })
  }

  private async doExportOriginalFile(): Promise<void> {
    const label = this.getExportLabelForType()
    const format = this.documentType
    this.isExporting = true
    this.loadingText = '正在准备文件...'
    try {
      const context = getContext(this) as common.UIAbilityContext
      let localPath = ''

      console.info(`[DocumentExportPage] doExportOriginalFile: documentId=${this.documentId}, format=${format}`)

      // Word 特殊处理：先触发服务端重新生成 DOCX，再获取新 URL
      if (format === 'word') {
        localPath = await this.exportWordViaServer(context)
      }

      // PDF/Excel 或 Word 服务端生成失败时：直接下载原始文件
      if (!localPath) {
        localPath = await this.tryDownloadOriginalFile(context, format)
      }

      // 兜底：通过服务端 export-enhanced API
      if (!localPath) {
        console.info(`[DocumentExportPage] trying exportService.exportToFormat`)
        localPath = await exportService.exportToFormat(this.documentId, format, context) || ''
      }

      console.info(`[DocumentExportPage] doExportOriginalFile: final localPath=${localPath || '(empty)'}`)

      if (!localPath) {
        this.showToast('文件准备失败')
        return
      }

      const shareType = this.documentType === 'pdf' ? ShareType.PDF : ShareType.FILE
      shareHelper.init(context)
      await shareHelper.shareFile(localPath, { type: shareType, title: label })
        this.onExportSucceeded(true)
    } catch (err) {
      console.error(`[DocumentExportPage] doExportOriginalFile error: ${JSON.stringify(err)}`)
      this.showToast('导出失败')
    } finally {
      this.isExporting = false
    }
  }

  /**
   * Word 专用：触发服务端重新生成 DOCX，然后获取新 URL 下载
   */
  private async exportWordViaServer(context: common.UIAbilityContext): Promise<string> {
    try {
      // 1. 触发服务端重新生成 DOCX
      console.info(`[DocumentExportPage] word: triggering server export...`)
      this.loadingText = '正在生成Word文件...'
      await wordPaginatedService.exportDocument(this.documentId)

      // 2. 等待格式就绪，获取新的下载 URL
      console.info(`[DocumentExportPage] word: waiting for format ready...`)
      const formatInfo = await documentFormatsService.waitForFormatReady(this.documentId, 'word', 15, 1500)
      if (formatInfo?.url) {
        console.info(`[DocumentExportPage] word: format ready, url=${formatInfo.url.substring(0, 80)}...`)
        this.loadingText = '正在下载文件...'
        let url = formatInfo.url
        if (ossService.isPrivateOssUrl(url)) {
          url = await ossService.getAccessibleUrl(url)
        }
        return await this.downloadOriginalFile(url, context)
      }
      console.warn(`[DocumentExportPage] word: format not ready or no url`)
    } catch (err) {
      console.warn(`[DocumentExportPage] word server export failed: ${JSON.stringify(err)}`)
    }
    return ''
  }

  /**
   * 收集候选 URL 依次尝试下载（适用于 PDF/Excel 等有原始文件的类型）
   */
  private async tryDownloadOriginalFile(context: common.UIAbilityContext, format: string): Promise<string> {
    const candidateUrls: string[] = []

    try {
      const formats = await documentFormatsService.getDocumentFormats(this.documentId, false)
      if (formats) {
        let formatUrl = ''
        if (format === 'pdf') {
          formatUrl = formats.pdfFormat?.url || ''
        } else if (format === 'word') {
          formatUrl = formats.wordFormat?.url || ''
        } else if (format === 'excel') {
          formatUrl = formats.excelFormat?.url || ''
        }
        if (formatUrl) {
          candidateUrls.push(formatUrl)
        }
        if (formats.originalFileUrl && !candidateUrls.includes(formats.originalFileUrl)) {
          candidateUrls.push(formats.originalFileUrl)
        }
      }
    } catch (_e) { /* ignore */ }

    try {
      const doc = await documentService.getDocumentById(this.documentId)
      if (doc) {
        for (const u of [doc.coverUrl, doc.fileUrl, doc.previewUrl]) {
          if (u && !candidateUrls.includes(u)) {
            candidateUrls.push(u)
          }
        }
      }
    } catch (_e) { /* ignore */ }

    if (this.fileUrl && !candidateUrls.includes(this.fileUrl)) {
      candidateUrls.push(this.fileUrl)
    }

    console.info(`[DocumentExportPage] candidateUrls count=${candidateUrls.length}`)
    for (let i = 0; i < candidateUrls.length; i++) {
      let url = candidateUrls[i]
      console.info(`[DocumentExportPage] trying url[${i}]: ${url.substring(0, 100)}...`)
      if (ossService.isPrivateOssUrl(url)) {
        try {
          url = await ossService.getAccessibleUrl(url)
        } catch (_e) { /* keep original */ }
      }
      const result = await this.downloadOriginalFile(url, context)
      if (result) {
        return result
      }
    }
    return ''
  }

  private async downloadOriginalFile(url: string, context: common.UIAbilityContext): Promise<string> {
    const ext = this.documentType === 'pdf' ? 'pdf' : this.documentType === 'word' ? 'docx' : 'xlsx'
    const filePath = `${context.cacheDir}/${this.generateFileName()}.${ext}`
    console.info(`[DocumentExportPage] downloadOriginalFile: url=${url.substring(0, 100)}..., ext=${ext}, dest=${filePath}`)
    const dlReq: http.HttpRequest = http.createHttp()
    try {
      const resp: http.HttpResponse = await dlReq.request(url, {
        method: http.RequestMethod.GET,
        expectDataType: http.HttpDataType.ARRAY_BUFFER,
        connectTimeout: 15000,
        readTimeout: 60000
      })
      console.info(`[DocumentExportPage] downloadOriginalFile: HTTP ${resp.responseCode}, resultType=${typeof resp.result}, isArrayBuffer=${resp.result instanceof ArrayBuffer}`)
      if (resp.responseCode >= 200 && resp.responseCode < 300 && resp.result instanceof ArrayBuffer) {
        const buf = resp.result as ArrayBuffer
        console.info(`[DocumentExportPage] downloadOriginalFile: file size=${buf.byteLength}`)
        const file = fileIo.openSync(filePath, fileIo.OpenMode.CREATE | fileIo.OpenMode.WRITE_ONLY)
        fileIo.writeSync(file.fd, buf)
        fileIo.closeSync(file)
        return filePath
      }
    } catch (dlErr) {
      console.error(`[DocumentExportPage] downloadOriginalFile failed: ${JSON.stringify(dlErr)}`)
    } finally {
      dlReq.destroy()
    }
    return ''
  }

  // ===================== 辅助方法 =====================

  /**
   * 导出成功后消耗配额
   * @param deferred 是否延迟到分享面板关闭后消耗（通过分享面板导出时为 true）
   */
  private onExportSucceeded(deferred: boolean = false): void {
    const featureKey = this.resolveExportFeatureKey(this.documentType)
    if (!featureKey) {
      return
    }
    if (deferred) {
      this.pendingQuotaConsume = featureKey.key
    } else {
      featureQuotaManager.consumeAsync(featureKey)
    }
  }

  /**
   * 生成安全的文件名
   */
  private generateFileName(): string {
    const safeTitle = this.documentTitle
      .replace(/[\\/:*?"<>|]/g, '_')
      .substring(0, 32) || 'document'
    const timestamp = Date.now()
    return `${safeTitle}_${timestamp}`
  }

  /**
   * 再拍一次
   */
  private startScanCamera(): void {
    router.pushUrl({ url: RouterPath.SCAN_CAMERA })
  }

  /**
   * 回到首页
   */
  private goToMainPage(): void {
    router.replaceUrl({ url: RouterPath.MAIN })
  }

  // ===================== UI 构建 =====================

  build() {
    Stack({ alignContent: Alignment.Center }) {
      // 背景图
      Image($r('app.media.login_bg'))
        .width('100%')
        .height('100%')
        .objectFit(ImageFit.Cover)
        .expandSafeArea([SafeAreaType.SYSTEM], [SafeAreaEdge.TOP, SafeAreaEdge.BOTTOM])

      Column() {
        // 顶部标题栏
        Row() {
          Row() {
            Image($r('app.media.ic_back'))
              .width(20)
              .height(20)
            Text('返回')
              .fontSize(16)
              .fontColor('#333333')
              .margin({ left: 4 })
          }
          .onClick(() => this.goBack())
          .height('100%')
          .alignItems(VerticalAlign.Center)
          .padding({ left: 8, right: 8 })
          .zIndex(1)

          Text('文件导出分享')
            .fontSize(18)
            .fontWeight(FontWeight.Bold)
            .fontColor('#000000')
            .width('100%')
            .textAlign(TextAlign.Center)
            .position({ x: 0, y: 16 })
        }
        .width('100%')
        .height(this.topSafeHeight + 56)
        .padding({ top: this.topSafeHeight })
        .position({ x: 0, y: 0 })
        .zIndex(10)

        Scroll() {
          Column() {
            // 文档预览卡片

            Row() {
              Stack({ alignContent: Alignment.BottomEnd }) {
                Image(this.previewImages.length > 0 ? this.previewImages[0] : $r('app.media.ic_empty_document'))
                  .width(80)
                  .height(100)
                  .objectFit(ImageFit.Cover)
                  .backgroundColor('#E0E0E0')
                  .borderRadius(14.6)

                Text(`共 ${this.getDisplayPageCount()} 页`)
                  .fontSize(10)
                  .fontColor('#FFFFFF')
                  .backgroundColor('#80000000')
                  .padding({ left: 6, right: 6, top: 3, bottom: 3 })
                  .borderRadius(8)
                  .margin({ right: 6, bottom: 7 })
              }
              .width(80)
              .height(100)

              Column() {
                Text(this.documentTitle)
                  .fontSize(16)
                  .fontWeight(FontWeight.Bold)
                  .fontColor('#000000')
                  .maxLines(1)
                  .textOverflow({ overflow: TextOverflow.Ellipsis })

                Text(`共 ${this.getDisplayPageCount()} 页`)
                  .fontSize(14)
                  .fontColor('#666666')
                  .margin({ top: 4 })
              }
              .layoutWeight(1)
              .alignItems(HorizontalAlign.Start)
              .justifyContent(FlexAlign.Center)
              .margin({ left: 16 })
            }
            .width('100%')
            .padding(16)
            .backgroundColor('#CCFFFFFF')
            .borderRadius(20)
            .shadow({ radius: 4, color: '#1A000000', offsetY: 2 })
            .margin({ bottom: 16 })

            // 选择导出方式标题
            Text('选择导出方式')
              .fontSize(16)
              .fontColor('#333333')
              .width('100%')
              .margin({ bottom: 12 })

            // 导出方式卡片
            Column() {
              // 快捷分享
              Row() {
                this.ShareIconItem($r('app.media.ic_wechat'), '微信好友', () => this.handleWechatShare())
                this.ShareIconItem($r('app.media.ic_link1'), '复制链接', () => this.handleCopyLink())
                this.ShareIconItem($r('app.media.print'), '打印', () => this.handlePrint())
                this.ShareIconItem($r('app.media.ic_more_share1'), '更多', () => this.handleMoreShare())
              }
              .width('100%')
              .justifyContent(FlexAlign.SpaceAround)
              .padding({ top: 16, bottom: 12 })

              // 分割线
              Divider()
                .color('#F7F7F7')
                .strokeWidth(1)
                .margin({ left: 16, right: 16, bottom: 8 })

              // 导出选项列表
              Column() {
                if (this.isLimitedScanDocument()) {
                  this.ExportListItem($r('app.media.ic_image'), '保存为图片', () => this.handleSaveImages())
                  this.ExportListItem($r('app.media.ic_pdf_export'), '以PDF导出', () => this.handleExportPdf())
                } else if ((this.documentType === 'pdf' || this.documentType === 'word' || this.documentType === 'excel') && this.sourceImages.length === 0) {
                  // 非图片文档且无图片页（从文档管理页进入）：只显示对应格式的导出选项
                  this.ExportListItem(this.getExportIconForType(), this.getExportLabelForType(), () => this.handleExportOriginalFile())
                } else {
                  this.ExportListItem($r('app.media.ic_image'), '保存为图片', () => this.handleSaveImages())
                  this.ExportListItem($r('app.media.ic_pdf_export'), '以PDF导出', () => this.handleExportPdf())
                  this.ExportListItem($r('app.media.ic_excel'), '以Excel文件导出', () => this.handleExportExcel())
                  this.ExportListItem($r('app.media.ic_word'), '以Word文件导出', () => this.handleExportWord())
                  this.ExportListItem($r('app.media.ic_txt1'), '以TXT文件导出', () => this.handleExportTxt())
                }
              }
              .width('100%')
              .padding({ bottom: 8 })
            }
            .width('100%')
            .backgroundColor(Color.White)
            .borderRadius(20)

            // 底部操作按钮
            Row() {
              Button('再拍一次', { type: ButtonType.Normal })
                .width('46%')
                .height(46)
                .backgroundColor('#F0F0F0')
                .fontColor('#333333')
                .fontSize(14)
                .borderRadius(8)
                .onClick(() => this.startScanCamera())

              Button('回到首页', { type: ButtonType.Normal })
                .width('46%')
                .height(46)
                .backgroundColor('#F0F0F0')
                .fontColor('#333333')
                .fontSize(14)
                .borderRadius(8)
                .onClick(() => this.goToMainPage())
            }
            .width('100%')
            .justifyContent(FlexAlign.SpaceBetween)
            .margin({ top: 24, bottom: 24 })

          }
          .width('100%')
          .padding({ left: 16, right: 16 })
          .justifyContent(FlexAlign.Start)
        }
        .width('100%')
        .layoutWeight(1)
        .scrollBar(BarState.Off)
        .align(Alignment.Top)
        .margin({ top: this.topSafeHeight + 56 })
      }
      .width('100%')
      .height('100%')

      // 加载动画
      if (this.isExporting) {
        Column() {
          Column() {
            LoadingProgress()
              .width(48)
              .height(48)
              .color(Color.White)
            Text(this.loadingText)
              .fontSize(14)
              .fontColor(Color.White)
              .margin({ top: 12 })
          }
          .backgroundColor('#CC000000')
          .padding(24)
          .borderRadius(16)
        }
        .width('100%')
        .height('100%')
        .justifyContent(FlexAlign.Center)
        .backgroundColor('#66000000')
        .onClick(() => {}) // 拦截点击
      }
    }
  }

  @Builder
  ShareIconItem(icon: Resource, label: string, onClick: () => void) {
    Column() {
      Image(icon)
        .width(46)
        .height(46)
      Text(label)
        .fontSize(14)
        .fontColor('#333333')
        .margin({ top: 8 })
    }
    .onClick(onClick)
  }

  @Builder
  ExportListItem(icon: Resource, label: string, onClick: () => void) {
    Row() {
      Image(icon)
        .width(40)
        .height(40)
        .objectFit(ImageFit.Contain)

      Text(label)
        .fontSize(16)
        .fontColor('#000000')
        .margin({ left: 16 })
        .layoutWeight(1)

      Image($r('app.media.ic_arrow_right'))
        .width(24)
        .height(24)
        .fillColor('#CCCCCC')
    }
    .width('100%')
    .height(56)
    .padding({ left: 16, right: 16 })
    .onClick(onClick)
  }
}
