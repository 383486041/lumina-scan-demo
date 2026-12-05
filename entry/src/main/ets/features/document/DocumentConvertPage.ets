import { router, window } from '@kit.ArkUI'
import { common } from '@kit.AbilityKit'
import { http } from '@kit.NetworkKit'
import { fileIo } from '@kit.CoreFileKit'
import { webview } from '@kit.ArkWeb'
import { fileUri } from '@kit.CoreFileKit'
import { util } from '@kit.ArkTS'
import { BusinessError } from '@kit.BasicServicesKit'
import { DocumentModel, DocType, FilterMode } from '../../models/index'
import { scanDocumentService, ScanSavePageInput } from '../scan/ScanDocumentService'
import { documentService, DocumentService } from '../../services/DocumentService'
import { documentFormatsService, DocumentFormatType, FormatInfo } from '../../services/DocumentFormatsService'
import { documentConvertService } from '../../services/DocumentConvertService'
import { cloudScanService } from '../../services/cloud/CloudScanService'
import { ossService } from '../../services/OssService'
import { httpClient } from '../../common/http/HttpClient'
import { ThumbnailResolver } from '../../services/ThumbnailResolver'
import { ToastUtil } from '../../common/components/ToastUtil'
import { DateUtil } from '../../utils/index'
import { RouterPath } from '../../common/router/RouterPath'
import { LoginSheetController, LoginBottomSheet } from '../../features/auth/LoginBottomSheet'
import { requireLoginThen } from '../../common/auth/LoginGuard'
import { featureQuotaManager } from '../../services/FeatureQuotaManager'
import { FeatureKey, featureQuotaService } from '../../services/FeatureQuotaService'
import { ImagePicker } from '../../utils/ImagePicker'
import { uploadService } from '../../services/UploadService'
import { cloudDocumentService, CloudFilePayload } from '../../services/CloudDocumentService'
import { shareHelper, ShareType } from '../../services/ShareHelper'
import { sessionManager } from '../../services/SessionManager'
import { PdfExporter, PaperSize } from '../export/PdfExporter'
import { WechatImportGuideDialog } from '../../common/components/WechatImportGuideDialog'
import { VipUpgradeDialog } from '../../common/components/VipUpgradeDialog'

interface ConvertUiConfig {
  title: string
  subtitle1: string
  subtitle2: string
  icon: Resource
  bgImage: Resource
}

@Entry
@Component
struct DocumentConvertPage {
  @State format: string = 'word'
  @State source: string = ''
  @State documents: DocumentModel[] = []
  @State isLoading: boolean = false
  @State isConverting: boolean = false
  @State isGridMode: boolean = false
  @State isSortAscending: boolean = false
  @State selectedDocumentId: string = ''
  private hasShownEntryVipIntercept: boolean = false
  @State convertMessage: string = '正在转换...'
  // PDF 渲染 WebView，复用 DocumentDetailPage 的 pdf.js 渲染方案
  @State private pdfWebUrl: string = ''
  private pdfWebController: webview.WebviewController = new webview.WebviewController()
  private pdfLocalFilePath: string = ''
  private pdfPageEndResolve: (() => void) | null = null
  private lastPdfPreviewPath: string = ''
  // pendingQuotaConsume 已移除：转换成功时立即消耗配额
  private loginSheet: LoginSheetController = new LoginSheetController()
  private loginDialog: CustomDialogController = new CustomDialogController({
    builder: LoginBottomSheet({
      closeSheet: () => { this.loginDialog.close() },
      onSuccess: (userInfo) => {
        this.loginSheet.currentOptions.onSuccess?.(userInfo)
        this.loginDialog.close()
      },
      onDismiss: () => {
        this.loginSheet.currentOptions.onCancel?.()
      }
    }),
    alignment: DialogAlignment.Bottom,
    customStyle: true,
    autoCancel: true,
    maskColor: '#66000000'
  })

  aboutToAppear(): void {
    this.loginSheet.bindDialogOpener(() => { this.loginDialog.open() })
    const params = router.getParams() as Record<string, Object>
    if (params && params['format']) {
      this.format = params['format'] as string
    }
    if (params && params['source']) {
      this.source = params['source'] as string
    }
    this.loadDocuments()
    sessionManager.isVip().then((vip: boolean) => {
      if (!vip) {
        this.tryShowEntryVipIntercept()
      }
    })
  }

  onPageShow(): void {
    // 从扫描编辑页返回后刷新文档列表
    this.loadDocuments()
  }

  private async loadDocuments(): Promise<void> {
    this.isLoading = true
    try {
      let docs = await documentService.getAllDocuments()

      // 排除证件类文档和文字提取类文档（与安卓逻辑保持一致）
      docs = docs.filter(doc =>
        doc.docType !== DocType.CERTIFICATE_ID &&
        doc.docType !== DocType.CERTIFICATE_BANK &&
        doc.docType !== DocType.CERTIFICATE_HOUSEHOLD &&
        doc.docType !== DocType.CERTIFICATE_GENERAL &&
        doc.docType !== DocType.ID_PHOTO &&
        doc.docType !== DocType.TEXT
      )

      if (this.isPdfOnlySource()) {
        docs = docs.filter((doc: DocumentModel) => this.isPdfDocument(doc.docType || doc.fileFormat || ''))
      }
      if (this.isTextExtractMode()) {
        docs = docs.filter((doc: DocumentModel) => {
          const docType = doc.docType || doc.fileFormat || ''
          return this.isImageDocument(docType) || this.isPdfDocument(docType)
        })
      }

      // 排序模式：true=升序，false=降序
      if (this.isSortAscending) {
        docs.sort((a, b) => a.updatedAt - b.updatedAt)
      } else {
        docs.sort((a, b) => b.updatedAt - a.updatedAt)
      }

      ThumbnailResolver.resolveLocalPaths(docs)
      this.documents = docs

      // 异步解析云端文档缩略图（签名 + 下载到本地缓存）
      this.resolveCloudThumbnails()
    } catch (err) {
      console.error(`[DocumentConvertPage] Load documents failed: ${JSON.stringify(err)}`)
      ToastUtil.show('加载文档失败')
    } finally {
      this.isLoading = false
    }
  }

  private async resolveCloudThumbnails(): Promise<void> {
    const context = getContext(this)
    const cacheDir = context.cacheDir

    const updated = await ThumbnailResolver.resolveCloudThumbnails(this.documents, cacheDir)
    if (updated) {
      this.documents = [...this.documents]
    }
  }

  private getUiConfig(): ConvertUiConfig {
    switch (this.format) {
      case 'pdf':
        return {
          title: '转为PDF文件',
          subtitle1: '转换后可编辑修改',
          subtitle2: '支持图片/Word/Excel多文件导入',
          icon: $r('app.media.topdf'),
          bgImage: $r('app.media.bg_topdf')
        }
      case 'word':
        return {
          title: '转为Word文档',
          subtitle1: '快速生成可编辑Word',
          subtitle2: '兼容PDF/图片多场景',
          icon: $r('app.media.to_word_icon'),
          bgImage: $r('app.media.bg_toword')
        }
      case 'excel':
        return {
          title: '转为Excel表格',
          subtitle1: '智能识别表格结构',
          subtitle2: '支持PDF/图片批量导入',
          icon: $r('app.media.convert_excel_icon'),
          bgImage: $r('app.media.bg_toexcel')
        }
      case 'picture':
        return {
          title: '转为图片文件',
          subtitle1: '高清导出图像文件',
          subtitle2: '支持PDF/Word/Excel转换',
          icon: $r('app.media.import_pic'),
          bgImage: $r('app.media.bg_topic')
        }
      case 'longPicture':
        return {
          title: '转长图',
          subtitle1: '多页文档一键合并',
          subtitle2: '生成后可下拉预览长图',
          icon: $r('app.media.ic_pdf_process_long_image'),
          bgImage: $r('app.media.bg_topic')
        }
      case 'ocr':
        return {
          title: '提取文字',
          subtitle1: '先选择文档并预览确认',
          subtitle2: '确认后识别文字并进入选字',
          icon: $r('app.media.extract_words_icon'),
          bgImage: $r('app.media.bg_topic')
        }
      default:
        return {
          title: '转为Word文档',
          subtitle1: '快速生成可编辑Word',
          subtitle2: '兼容PDF/图片多场景',
          icon: $r('app.media.to_word_icon'),
          bgImage: $r('app.media.bg_toword')
        }
    }
  }

  private handleBack(): void {
    router.back()
  }

  private toggleSort(): void {
    this.isSortAscending = !this.isSortAscending
    this.loadDocuments()
  }

  private toggleViewMode(): void {
    this.isGridMode = !this.isGridMode
  }

  private isPdfOnlySource(): boolean {
    return this.source === 'pdf'
  }

  private isTextExtractMode(): boolean {
    return this.format === 'ocr'
  }

  private isLongImageMode(): boolean {
    return this.format === 'longPicture'
  }

  private getImportSuffixes(): string[] {
    if (this.isPdfOnlySource()) {
      return ['.pdf']
    }
    if (this.isTextExtractMode()) {
      return ['.jpg', '.jpeg', '.png', '.bmp', '.webp', '.pdf']
    }
    return ['.pdf', '.doc', '.docx', '.xls', '.xlsx', '.txt']
  }

  private selectDocument(doc: DocumentModel): void {
    if (this.selectedDocumentId === doc.id) {
      this.selectedDocumentId = ''
    } else {
      this.selectedDocumentId = doc.id
    }
  }

  // 鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€
  //  鏍稿績杞崲閫昏緫
  // 鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€

  private tryShowEntryVipIntercept(): void {
    if (this.hasShownEntryVipIntercept) {
      return
    }
    this.hasShownEntryVipIntercept = true
    featureQuotaManager.showVipInterceptPopup('document_convert', false).catch((err: Error) => {
      console.error(`[DocumentConvertPage] showVipInterceptPopup failed: ${err.message}`)
    })
  }

  private showVipUpgradeSheet(): void {
    VipUpgradeDialog.show()
  }

  private startConvert(): void {
    if (!this.selectedDocumentId) {
      ToastUtil.show(this.isTextExtractMode() ? '请选择需要提取文字的文档' : '请选择需要转换的文档')
      return
    }
    sessionManager.isVip().then((vip: boolean) => {
      if (!vip) {
        this.showVipUpgradeSheet()
        return
      }
      requireLoginThen(async () => {
        this.isConverting = true
        this.convertMessage = this.isTextExtractMode() || this.isLongImageMode() ? '正在准备预览...' : '正在转换...'
        this.performConvert()
      }, this.loginSheet)
    }).catch((err: Error) => {
      console.error(`[DocumentConvertPage] startConvert vip check failed: ${err.message}`)
      this.showVipUpgradeSheet()
    })
  }

  private async performConvert(): Promise<void> {
    this.lastServerError = ''
    try {
      const selectedDoc = this.documents.find(doc => doc.id === this.selectedDocumentId)
      if (!selectedDoc) {
        ToastUtil.show('未找到选中的文档')
        return
      }

      if (this.isTextExtractMode()) {
        await this.openTextExtractPreview(selectedDoc)
        return
      }

      if (this.isLongImageMode()) {
        await this.openLongImagePreview(selectedDoc)
        return
      }

      const docId = selectedDoc.id
      const docTitle = selectedDoc.title || '文档'
      const docType = selectedDoc.docType || selectedDoc.fileFormat || 'image'
      const isCloud = DocumentService.isCloudDocumentId(docId)
      const targetFormat = this.format
      const preferLocalImagePdf = this.isImageDocument(docType) && targetFormat === 'pdf'

      console.info(`[CONVERT_TRACE] ====== convert start ======`)
      console.info(`[CONVERT_TRACE] docId=${docId}, docType='${docType}', target='${targetFormat}', isCloud=${isCloud}`)
      console.info(`[CONVERT_TRACE] isImage=${this.isImageDocument(docType)}, isPdf=${this.isPdfDocument(docType)}, isWord=${this.isWordDocument(docType)}, isExcel=${this.isExcelDocument(docType)}`)
      console.info(`[CONVERT_TRACE] doc.docType='${selectedDoc.docType}', doc.fileFormat='${selectedDoc.fileFormat}'`)

      // 绛栫暐1: 妫€鏌ユ湇鍔＄鏄惁宸叉湁鐩爣鏍煎紡
      if (isCloud && targetFormat !== 'picture' && !preferLocalImagePdf) {
        this.convertMessage = '检查已有格式...'
        const existing = await this.tryGetExistingFormat(docId, targetFormat as DocumentFormatType)
        console.info(`[DocumentConvertPage] existing format check: found=${!!existing}, url=${existing?.url?.substring(0, 80) || '-'}`)
        if (existing) {
          try {
            console.info(`[DocumentConvertPage] found existing ${targetFormat}, downloading...`)
            this.convertMessage = '正在下载...'
            const localPath = await this.downloadFormatFile(existing.url!, targetFormat, docTitle)
            console.info(`[DocumentConvertPage] download result: localPath=${localPath || 'empty'}`)
            if (localPath) {
              this.isConverting = false
              console.info(`[DocumentConvertPage] calling share for: ${localPath}`)
              await this.shareResultFile(localPath, targetFormat, docTitle)
              return
            }
          } catch (s1Err) {
            // S1 涓嬭浇澶辫触锛堝璺ㄧ敤鎴疯矾寰?403锛夛紝闄嶇骇鍒板悗缁瓥鐣ョ户缁皾璇?
            console.warn(`[CONVERT_TRACE] S1 download failed, falling through: ${this.stringifyError(s1Err)}`)
          }
        }
      }

      // 绛栫暐2: 鍥剧墖鏂囨。 鈫?Word/Excel 浣跨敤 排版转换
      console.info(`[CONVERT_TRACE] S2 check: isImage=${this.isImageDocument(docType)} && target=${targetFormat}`)
      if (this.isImageDocument(docType) && (targetFormat === 'word' || targetFormat === 'excel')) {
        this.convertMessage = `正在转换为${targetFormat === 'word' ? 'Word' : 'Excel'}...`
        const localPath = await this.convertImageDocViaTypeset(docId, selectedDoc, targetFormat as 'word' | 'excel', docTitle)
        if (localPath) {
          this.isConverting = false
          await this.shareResultFile(localPath, targetFormat, docTitle)
          return
        }
      }

      // 绛栫暐3: 鍥剧墖鏂囨。 鈫?PDF 浼樺厛鏈湴鐢熸垚锛岀‘淇?A4 鍥哄畾绾稿紶
      if (preferLocalImagePdf) {
        this.convertMessage = '正在本地生成PDF...'
        const localPath = await this.convertImageDocToPdfLocally(docId, selectedDoc, docTitle)
        if (localPath) {
          this.isConverting = false
          await this.shareResultFile(localPath, targetFormat, docTitle)
          return
        }
      }

      // 绛栫暐3a: 鍥剧墖鏂囨。 鈫?PDF 鏈湴澶辫触鍚庡啀闄嶇骇鏈嶅姟绔鍑?
      if (preferLocalImagePdf && isCloud) {
        this.convertMessage = '正在生成PDF...'
        const localPath = await this.convertViaServerExport(docId, 'pdf', docTitle)
        if (localPath) {
          this.isConverting = false
          await this.shareResultFile(localPath, targetFormat, docTitle)
          return
        }
      }

      // 绛栫暐4: 鍥剧墖鏂囨。 鈫?鍥剧墖锛岀洿鎺ュ垎浜浘鐗囷紙鏃犻渶鏍煎紡杞崲锛?
      if (this.isImageDocument(docType) && targetFormat === 'picture') {
        this.convertMessage = '正在准备图片...'
        // 浠庢枃妗ｉ〉闈㈣幏鍙栧浘鐗囷紙鍏煎鏈湴鏂囦欢鍜屼簯绔疷RL锛?
        const pagePaths = await this.getDocumentPageImages(docId, selectedDoc)
        if (pagePaths.length > 0) {
          this.isConverting = false
          await this.shareResultFiles(pagePaths, 'picture', docTitle)
          return
        }
      }

      // 绛栫暐5: 闈炲浘鐗囨枃妗?PDF/Word/Excel) 鈫?鍥剧墖锛屾湇鍔＄杞崲鍚庝笅杞藉垎浜?
      if (!this.isImageDocument(docType) && targetFormat === 'picture') {
        if (!isCloud) {
          ToastUtil.show('本地文档暂不支持转为图片，请先同步到云端')
          this.isConverting = false
          return
        }
        this.convertMessage = '正在转换为图片...'
        const picPaths = await this.convertNonImageDocToPictures(docId, selectedDoc, docType)
        if (picPaths.length > 0) {
          this.isConverting = false
          await this.shareResultFiles(picPaths, 'picture', docTitle)
          return
        }
      }

      // 绛栫暐6: PDF鏂囨。 鈫?Word/Excel 浣跨敤涓撶敤 /convert API锛堝榻愬畨鍗撶锛?
      if (this.isPdfDocument(docType) && (targetFormat === 'word' || targetFormat === 'excel') && isCloud) {
        this.convertMessage = `正在转换为${targetFormat === 'word' ? 'Word' : 'Excel'}...`
        const localPath = await this.convertPdfViaConvertApi(docId, targetFormat as 'word' | 'excel', docTitle)
        if (localPath) {
          this.isConverting = false
          await this.shareResultFile(localPath, targetFormat, docTitle)
          return
        }
      }

      // 绛栫暐6-excel: Excel鏂囨。 鈫?Word 浣跨敤涓撶敤 /convert/excel-to-word 鎺ュ彛
      if (this.isExcelDocument(docType) && targetFormat === 'word' && isCloud) {
        console.info('[CONVERT_TRACE] S6-excel: Excel鈫扺ord via /convert/excel-to-word')
        this.convertMessage = '正在转换Excel为Word...'
        try {
          const formatsData = await documentFormatsService.getDocumentFormats(docId)
          const fileUrl = formatsData?.originalFileUrl || formatsData?.excelFormat?.url || ''
          if (fileUrl) {
            const remoteId = DocumentService.getRemoteId(docId)
            const result = await documentConvertService.convertExcelToWord(
              fileUrl, remoteId !== null ? remoteId : undefined
            )
            if (result) {
              let wordUrl = result.url || ''
              if (!wordUrl && result.taskId) {
                this.convertMessage = '等待转换完成...'
                const ready = await documentConvertService.waitForTaskReady(result.taskId, 'word', 15, 2000)
                wordUrl = ready?.url || ''
              }
              if (wordUrl) {
                this.convertMessage = '正在下载Word...'
                const localPath = await this.downloadFormatFile(wordUrl, 'word', docTitle)
                if (localPath) {
                  this.isConverting = false
                  await this.shareResultFile(localPath, targetFormat, docTitle)
                  return
                }
              }
            }
          }
        } catch (err) {
          console.warn(`[CONVERT_TRACE] S6-excel Excel鈫扺ord failed: ${this.stringifyError(err)}`)
          this.lastServerError = this.getErrorMessage(err)
        }
      }

      // 绛栫暐6a: 鏈塛ord鏍煎紡鐨勬枃妗?鈫?Excel锛岃蛋 Word鈫扙xcel 閾捐矾锛堝惈PDF宸茬敓鎴怶ord鐨勬儏鍐碉級
      if (targetFormat === 'excel' && isCloud) {
        const wordUrl = await this.getExistingWordUrl(docId)
        if (wordUrl) {
          this.convertMessage = '正在通过Word转换为Excel...'
          console.info(`[CONVERT_TRACE] S6a word-to-excel chain: wordUrl=${wordUrl.substring(0, 80)}`)
          const localPath = await this.convertWordToExcelViaApi(docId, docTitle)
          if (localPath) {
            this.isConverting = false
            await this.shareResultFile(localPath, targetFormat, docTitle)
            return
          }
        }
      }

      // 绛栫暐6b: 闈炲浘鐗囨枃妗?鈫?Word/Excel 闄嶇骇锛氶〉闈㈠浘鐗?鈫?澶稿厠Typeset
      if (!this.isImageDocument(docType) && (targetFormat === 'word' || targetFormat === 'excel')) {
        this.convertMessage = '正在通过图片识别转换...'
        console.info(`[CONVERT_TRACE] S6b typeset fallback: docType=${docType}, target=${targetFormat}`)
        const localPath = await this.convertDocViaPageTypeset(docId, selectedDoc, targetFormat as 'word' | 'excel', docTitle)
        if (localPath) {
          this.isConverting = false
          await this.shareResultFile(localPath, targetFormat, docTitle)
          return
        }
      }

      // 绛栫暐6c: Word/Excel 鈫?PDF 浣跨敤涓撶敤 /convert API
      if ((this.isWordDocument(docType) || this.isExcelDocument(docType)) && targetFormat === 'pdf' && isCloud) {
        const isWord = this.isWordDocument(docType)
        const formatLabel = isWord ? 'Word' : 'Excel'
        console.info(`[CONVERT_TRACE] S6c: ${formatLabel}鈫扨DF via /convert/${isWord ? 'word' : 'excel'}-to-pdf`)
        this.convertMessage = `正在转换${formatLabel}为PDF...`
        try {
          const formatsData = await documentFormatsService.getDocumentFormats(docId)
          const fileUrl = formatsData?.originalFileUrl ||
            (isWord ? formatsData?.wordFormat?.url : formatsData?.excelFormat?.url) || ''
          console.info(`[CONVERT_TRACE] S6c fileUrl=${fileUrl ? fileUrl.substring(0, 80) + '...' : 'EMPTY'}`)
          if (fileUrl) {
            const remoteId = DocumentService.getRemoteId(docId)
            const result = isWord
              ? await documentConvertService.convertWordToPdf(fileUrl, remoteId !== null ? remoteId : undefined)
              : await documentConvertService.convertExcelToPdf(fileUrl, remoteId !== null ? remoteId : undefined)
            if (result) {
              let pdfUrl = result.url || ''
              if (!pdfUrl && result.taskId) {
              this.convertMessage = '等待转换完成...'
                const ready = await documentConvertService.waitForTaskReady(result.taskId, 'pdf', 15, 2000)
                pdfUrl = ready?.url || ''
              }
              if (pdfUrl) {
              this.convertMessage = '正在下载PDF...'
                const localPath = await this.downloadFormatFile(pdfUrl, 'pdf', docTitle)
                if (localPath) {
                  this.isConverting = false
                  await this.shareResultFile(localPath, targetFormat, docTitle)
                  return
                }
              }
            }
          }
        } catch (err) {
          console.warn(`[CONVERT_TRACE] S6c Word鈫扨DF failed: ${this.stringifyError(err)}`)
          this.lastServerError = this.getErrorMessage(err)
        }
      }

      // 绛栫暐7: 閫氱敤鏈嶅姟绔鍑哄厹搴?
      console.info(`[CONVERT_TRACE] S7 check: isCloud=${isCloud} && target=${targetFormat}`)
      if (isCloud && targetFormat !== 'picture') {
      this.convertMessage = '正在转换...'
        const localPath = await this.convertViaServerExport(docId, targetFormat as DocumentFormatType, docTitle)
        if (localPath) {
          this.isConverting = false
          await this.shareResultFile(localPath, targetFormat, docTitle)
          return
        }
      }

      console.error(`[CONVERT_TRACE] ====== ALL strategies exhausted, docType='${docType}', target='${targetFormat}', isCloud=${isCloud}, lastErr='${this.lastServerError}' ======`)
      if (this.lastServerError) {
        ToastUtil.show(`转换失败: ${this.lastServerError}`)
        this.lastServerError = ''
      } else {
        ToastUtil.show('暂不支持该文档的转换')
      }
    } catch (err) {
      const errStr = this.stringifyError(err)
      console.error(`[DocumentConvertPage] convert failed: ${errStr}`)
      console.error(`[DocumentConvertPage] convert error full: ${JSON.stringify(err)}`)
      ToastUtil.show(`转换失败: ${this.getErrorMessage(err)}`)
    } finally {
      this.isConverting = false
    }
  }

  private async openTextExtractPreview(selectedDoc: DocumentModel): Promise<void> {
    this.isConverting = true
    this.convertMessage = '正在准备预览...'
    try {
      const docId = selectedDoc.id
      const docType = selectedDoc.docType || selectedDoc.fileFormat || ''
      let pageImages: string[] = []

      if (this.isPdfDocument(docType)) {
        pageImages = await this.renderPdfToPageImages(docId, selectedDoc)
      } else {
        pageImages = await this.getDocumentPageImages(docId, selectedDoc)
      }

      let imagePath = ''
      if (pageImages.length > 0) {
        imagePath = pageImages[0]
      } else if (selectedDoc.thumbnailPath) {
        imagePath = selectedDoc.thumbnailPath
      }

      if (!imagePath) {
        ToastUtil.show('未找到可预览的页面图片')
        return
      }

      router.pushUrl({
        url: RouterPath.TEXT_EXTRACT,
        params: {
          imagePath: imagePath,
          previewPdfPath: this.isPdfDocument(docType) ? this.lastPdfPreviewPath : '',
          source: 'document',
          sourceDocumentId: docId,
          title: selectedDoc.title || '文档',
          requirePreviewConfirm: true
        }
      })
    } catch (err) {
      console.error(`[DocumentConvertPage] openTextExtractPreview failed: ${this.stringifyError(err)}`)
      ToastUtil.show('打开预览失败')
    } finally {
      this.isConverting = false
    }
  }

  private async openLongImagePreview(selectedDoc: DocumentModel): Promise<void> {
    this.isConverting = true
    this.convertMessage = '正在生成页面预览...'
    try {
      const docId = selectedDoc.id
      const docType = selectedDoc.docType || selectedDoc.fileFormat || ''
      let pageImages: string[] = []

      if (this.isPdfDocument(docType)) {
        pageImages = await this.renderPdfToPageImages(docId, selectedDoc)
      } else {
        pageImages = await this.getDocumentPageImages(docId, selectedDoc)
      }

      if (pageImages.length === 0 && DocumentService.isCloudDocumentId(docId)) {
        await this.triggerImageGeneration(docId, docType)
        pageImages = await this.downloadDocumentPageImages(docId, selectedDoc)
      }

      if (pageImages.length === 0) {
        ToastUtil.show('未找到可合并的页面图片')
        return
      }

      const now = new Date()
      const pad = (value: number): string => value.toString().padStart(2, '0')
      const title = `合并长图_${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}.jpg`
      router.pushUrl({
        url: RouterPath.LONG_IMAGE_PREVIEW,
        params: {
          title: title,
          pageImagesJson: JSON.stringify(pageImages)
        }
      })
    } catch (err) {
      console.error(`[DocumentConvertPage] openLongImagePreview failed: ${this.stringifyError(err)}`)
      ToastUtil.show('打开长图预览失败')
    } finally {
      this.isConverting = false
    }
  }

  // 鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€
  //  绛栫暐鏂规硶
  // 鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€

  /**
   * PDF鏂囨。 鈫?Word/Excel 浣跨敤涓撶敤 /convert API锛堝榻愬畨鍗撶 ConvertApi锛?
   */
  private async convertPdfViaConvertApi(docId: string, format: 'word' | 'excel', title: string): Promise<string> {
    try {
      // 鑾峰彇 PDF 鏂囦欢 URL
      const formatsData = await documentFormatsService.getDocumentFormats(docId)
      const pdfUrl = formatsData?.pdfFormat?.url || formatsData?.originalFileUrl || ''
      if (!pdfUrl) {
        console.warn(`[DocumentConvertPage] convertPdfViaConvertApi: no PDF URL found`)
        return ''
      }
      const remoteId = DocumentService.getRemoteId(docId)
      const documentId = remoteId !== null ? remoteId : undefined

      console.info(`[CONVERT_TRACE] convertPdfViaConvertApi: format=${format}, pdfUrl=${pdfUrl.substring(0, 80)}`)

      // 璋冪敤涓撶敤 convert API
      let result: import('../../services/DocumentConvertService').ConvertFormatInfo | null = null
      if (format === 'word') {
        result = await documentConvertService.convertPdfToWord(pdfUrl, documentId)
      } else {
        result = await documentConvertService.convertPdfToExcel(pdfUrl, documentId)
      }

      // 濡傛灉鐩存帴杩斿洖浜嗕笅杞?URL
      if (result?.url && documentConvertService.isReady(result)) {
        return await this.downloadFormatFile(result.url, format, title)
      }

      // 濡傛灉杩斿洖浜?taskId锛岃疆璇㈢瓑寰?
      if (result?.taskId) {
        this.convertMessage = '等待服务端处理...'
        const readyResult = await documentConvertService.waitForTaskReady(result.taskId, format, 20, 2000)
        if (readyResult?.url) {
          return await this.downloadFormatFile(readyResult.url, format, title)
        }
      }

      console.warn(`[DocumentConvertPage] convertPdfViaConvertApi: no result`)
    } catch (err) {
      const errMsg = this.stringifyError(err)
      console.error(`[DocumentConvertPage] convertPdfViaConvertApi failed: ${errMsg}`)
      this.lastServerError = errMsg
    }
    return ''
  }

  /**
   * 妫€鏌ユ枃妗ｆ槸鍚﹀凡鏈?Word 鏍煎紡锛岃繑鍥?URL
   */
  private async getExistingWordUrl(docId: string): Promise<string> {
    try {
      const formatsData = await documentFormatsService.getDocumentFormats(docId)
      if (formatsData?.wordFormat?.url && documentFormatsService.isReady(formatsData.wordFormat)) {
        return formatsData.wordFormat.url
      }
    } catch {
      // ignore
    }
    return ''
  }

  /**
   * 闈炲浘鐗囨枃妗?鈫?Word/Excel 闄嶇骇鏂规锛氳幏鍙栭〉闈㈠浘鐗?鈫?澶稿厠 Typeset 杞崲
   * 瀵归綈瀹夊崜绔?CloudScanService.convertToExcel/convertToWord 閾捐矾
   */
  private async convertDocViaPageTypeset(
    docId: string, doc: DocumentModel, format: 'word' | 'excel', title: string
  ): Promise<string> {
    try {
      const docType = doc.docType || doc.fileFormat || ''

      // PDF 鏂囨。锛氬榻愬畨鍗撶 CloudScanService 鈥斺€?鍏堟湰鍦版覆鏌?PDF 涓哄浘鐗囧啀 typeset
      if (this.isPdfDocument(docType)) {
        console.info('[CONVERT_TRACE] S6b PDF detected, rendering pages to images locally')
        const pdfImages = await this.renderPdfToPageImages(docId, doc)
        if (pdfImages.length > 0) {
          return await this.typesetPagesToFile(pdfImages, format, title)
        }
        console.warn('[DocumentConvertPage] convertDocViaPageTypeset: PDF render returned no images')
        return ''
      }

      // 闈?PDF 鏂囨。锛氳幏鍙栨枃妗ｉ〉闈㈠浘鐗?
      this.convertMessage = '正在获取文档页面...'
      const pageImages = await this.getDocumentPageImages(docId, doc)
      if (pageImages.length === 0) {
        if (DocumentService.isCloudDocumentId(docId)) {
          await this.triggerImageGeneration(docId, docType)
          const retryImages = await this.downloadDocumentPageImages(docId, doc)
          if (retryImages.length === 0) {
            console.warn(`[DocumentConvertPage] convertDocViaPageTypeset: no page images after trigger`)
            return ''
          }
          return await this.typesetPagesToFile(retryImages, format, title)
        }
        console.warn(`[DocumentConvertPage] convertDocViaPageTypeset: no page images`)
        return ''
      }
      return await this.typesetPagesToFile(pageImages, format, title)
    } catch (err) {
      console.error(`[DocumentConvertPage] convertDocViaPageTypeset failed: ${this.stringifyError(err)}`)
      return ''
    }
  }

  /**
   * 涓嬭浇 PDF 骞堕€氳繃 WebView + pdf.js 娓叉煋姣忛〉涓?JPEG 鍥剧墖
   * 锛堝鐢?DocumentDetailPage.ensureDocumentPages 鏂规锛?
   */
  private async renderPdfToPageImages(docId: string, doc: DocumentModel): Promise<string[]> {
    // 1. 获取 PDF 文件 URL
    this.convertMessage = '正在获取PDF文件...'
    const formatsData = await documentFormatsService.getDocumentFormats(docId)
    const pdfUrl = formatsData?.pdfFormat?.url || formatsData?.originalFileUrl || ''
    if (!pdfUrl) {
      console.warn('[DocumentConvertPage] renderPdfToPageImages: no PDF URL')
      return []
    }

    // 2. 下载 PDF 到本地
    this.convertMessage = '正在下载PDF...'
    const context = getContext(this) as common.UIAbilityContext
    const tmpPdfPath = `${context.cacheDir}/tmp_convert_${Date.now()}.pdf`
    try {
      const downloadUrl = await this.resolveDownloadUrl(pdfUrl)
      const pdfData = await this.downloadBinaryBytes(downloadUrl)
      this.writeBinaryToFile(tmpPdfPath, pdfData)
      console.info(`[DocumentConvertPage] renderPdfToPageImages: PDF downloaded, ${pdfData.byteLength} bytes`)
    } catch (err) {
      console.warn(`[DocumentConvertPage] renderPdfToPageImages: signed URL failed: ${this.stringifyError(err)}`)
      try {
        const pdfData = await ossService.downloadFile(pdfUrl)
        this.writeBinaryToFile(tmpPdfPath, pdfData)
      } catch (_e) {
        return []
      }
    }

    // 3. 加载 pdf.js WebView 渲染 PDF
    this.convertMessage = '正在渲染PDF页面...'
    this.pdfLocalFilePath = tmpPdfPath
    this.lastPdfPreviewPath = tmpPdfPath
    const pdfReadyPromise = new Promise<void>((resolve: () => void) => {
      this.pdfPageEndResolve = resolve
    })
    this.pdfWebUrl = `resource://rawfile/pdfjs_viewer.html?file=__INJECT__&page=1&t=${Date.now()}`
    await pdfReadyPromise

    // 4. 鑾峰彇椤垫暟
    const pageCountStr = await this.pdfWebController.runJavaScript('window.getPdfPageCount()')
    const pageCount = parseInt(pageCountStr) || 0
    console.info(`[DocumentConvertPage] renderPdfToPageImages: PDF has ${pageCount} pages`)
    if (pageCount <= 0) {
      this.pdfWebUrl = ''
      return []
    }

    // 5. 逐页渲染为 base64 JPEG 并保存
    const pagesDir = `${context.cacheDir}/pdf_render_${Date.now()}`
    try { fileIo.mkdirSync(pagesDir) } catch (_e) { /* exists */ }
    const imagePaths: string[] = []

    for (let i = 1; i <= pageCount; i++) {
      this.convertMessage = `正在渲染第 ${i}/${pageCount} 页...`
      try {
        await this.pdfWebController.runJavaScript(
          `window._pageReady = false; window._pageResult = '';
           window.renderPageToBase64(${i}, 2.0, 0.9).then(function(r) {
             window._pageResult = r || ''; window._pageReady = true;
           }).catch(function(e) {
             window._pageResult = ''; window._pageReady = true;
           });`
        )

        // 杞绛夊緟娓叉煋瀹屾垚锛堟渶澶?15 绉掞級
        let base64Jpeg: string = ''
        for (let poll = 0; poll < 30; poll++) {
          await this.sleep(500)
          const readyStr = await this.pdfWebController.runJavaScript('window._pageReady')
          if (readyStr === 'true') {
            base64Jpeg = await this.pdfWebController.runJavaScript('window._pageResult')
            break
          }
        }

        if (base64Jpeg) {
          base64Jpeg = base64Jpeg.replace(/^"|"$/g, '')
        }
        if (!base64Jpeg || base64Jpeg.length < 100 || base64Jpeg === 'null') {
          console.warn(`[DocumentConvertPage] renderPdfToPageImages: page ${i} empty`)
          continue
        }

        const cleanBase64 = base64Jpeg.replace(/^"|"$/g, '')
        const base64Helper = new util.Base64Helper()
        const imageBytes = base64Helper.decodeSync(cleanBase64)
        const pagePath = `${pagesDir}/page_${i}.jpg`
        const pageFile = fileIo.openSync(pagePath, fileIo.OpenMode.CREATE | fileIo.OpenMode.WRITE_ONLY | fileIo.OpenMode.TRUNC)
        fileIo.writeSync(pageFile.fd, imageBytes.buffer)
        fileIo.closeSync(pageFile)
        imagePaths.push(pagePath)
        console.info(`[DocumentConvertPage] renderPdfToPageImages: page ${i} rendered, ${imageBytes.byteLength} bytes`)
      } catch (pageErr) {
        console.warn(`[DocumentConvertPage] renderPdfToPageImages: page ${i} failed: ${this.stringifyError(pageErr)}`)
      }
    }

    // 6. 清理 WebView，保留临时 PDF 给预览页复用
    this.pdfWebUrl = ''
    return imagePaths
  }

  /**
   * 娉ㄥ叆 PDF base64 鏁版嵁鍒?WebView锛堝鐢?DocumentDetailPage.injectLocalPdfData锛?
   */
  private injectPdfData(): void {
    if (!this.pdfLocalFilePath) {
      return
    }
    try {
      const stat = fileIo.statSync(this.pdfLocalFilePath)
      const file = fileIo.openSync(this.pdfLocalFilePath, fileIo.OpenMode.READ_ONLY)
      try {
        const buffer = new ArrayBuffer(stat.size)
        fileIo.readSync(file.fd, buffer)
        const base64Helper = new util.Base64Helper()
        const base64String = base64Helper.encodeToStringSync(new Uint8Array(buffer))
        console.info(`[DocumentConvertPage] injectPdfData: size=${stat.size}, base64Len=${base64String.length}`)
        this.pdfWebController.runJavaScript(`window.loadPdfFromBase64('${base64String}')`)
      } finally {
        fileIo.closeSync(file)
      }
    } catch (err) {
      console.error(`[DocumentConvertPage] injectPdfData failed: ${this.stringifyError(err)}`)
    }
  }

  private sleep(ms: number): Promise<void> {
    return new Promise<void>((resolve: () => void) => {
      setTimeout(() => resolve(), ms)
    })
  }

  /**
   * 灏嗛〉闈㈠浘鐗囬€氳繃澶稿厠 Typeset 杞崲涓?Word/Excel 鏂囦欢
   */
  private async typesetPagesToFile(pageImages: string[], format: 'word' | 'excel', title: string): Promise<string> {
    const base64Helper = new util.Base64Helper()
    const ext = format === 'excel' ? 'xlsx' : 'docx'
    const allBuffers: ArrayBuffer[] = []

    // 閫愰〉杞崲锛堝榻愬畨鍗撶 CloudScanService 鐨勯€愰〉 typeset 娴佺▼锛?
    for (let i = 0; i < pageImages.length; i++) {
      this.convertMessage = `正在转换第 ${i + 1}/${pageImages.length} 页...`
      const imgPath = pageImages[i]

      let fileData: ArrayBuffer
      if (imgPath.startsWith('http')) {
        const downloadUrl = await this.resolveDownloadUrl(imgPath)
        fileData = await this.downloadBinaryBytes(downloadUrl)
      } else {
        const file = fileIo.openSync(imgPath, fileIo.OpenMode.READ_ONLY)
        try {
          const stat = fileIo.statSync(file.fd)
          fileData = new ArrayBuffer(stat.size)
          fileIo.readSync(file.fd, fileData)
        } finally {
          fileIo.closeSync(file)
        }
      }

      const base64Data = base64Helper.encodeToStringSync(new Uint8Array(fileData))

      // 妫€娴嬫槸鍚︿负 PDF 鏂囦欢锛?PDF 澶撮儴锛夛紝浣跨敤 PDF 涓撶敤 dataType
      const isPdf = imgPath.endsWith('.pdf') ||
        (fileData.byteLength > 4 && new Uint8Array(fileData)[0] === 0x25 && new Uint8Array(fileData)[1] === 0x50)
      let fileBuffer: ArrayBuffer
      if (isPdf) {
        console.info(`[DocumentConvertPage] typesetPagesToFile: detected PDF input, using dataType=pdf`)
        fileBuffer = format === 'excel'
          ? await cloudScanService.convertPdfToExcel(base64Data)
          : await cloudScanService.convertPdfToWord(base64Data)
      } else {
        fileBuffer = format === 'excel'
          ? await cloudScanService.convertImageToExcel(base64Data)
          : await cloudScanService.convertImageToWord(base64Data)
      }
      allBuffers.push(fileBuffer)
      console.info(`[DocumentConvertPage] typesetPagesToFile: page ${i + 1} done, ${fileBuffer.byteLength} bytes`)
    }

    if (allBuffers.length === 0) {
      return ''
    }

    // 鍗曢〉鐩存帴淇濆瓨
    if (allBuffers.length === 1) {
      const localPath = this.getCacheFilePath(format, `${this.sanitizeFileName(title)}.${ext}`)
      this.writeBinaryToFile(localPath, allBuffers[0])
      return localPath
    }

    // 澶氶〉锛氫笂浼?OSS 鈫?鏈嶅姟绔悎骞讹紙瀵归綈瀹夊崜绔?mergeFiles 娴佺▼锛?
    this.convertMessage = '正在合并文件...'
    try {
      const fileUrls: string[] = []
      const context = getContext(this) as common.UIAbilityContext
      const mimeType = format === 'word'
        ? 'application/vnd.openxmlformats-officedocument.wordprocessingml.document'
        : 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'
      for (let j = 0; j < allBuffers.length; j++) {
        const tmpPath = `${context.cacheDir}/tmp_typeset_${j}.${ext}`
        this.writeBinaryToFile(tmpPath, allBuffers[j])
        const ossUrl = await ossService.uploadFile(tmpPath, mimeType)
        fileUrls.push(ossUrl)
      }
      const mergedUrl = format === 'word'
        ? await documentConvertService.mergeWordFiles(fileUrls)
        : await documentConvertService.mergeExcelFiles(fileUrls)
      const localPath = await this.downloadFormatFile(mergedUrl, format, title)
      return localPath
    } catch (mergeErr) {
      console.warn(`[DocumentConvertPage] typesetPagesToFile merge failed: ${this.stringifyError(mergeErr)}`)
      // 鍚堝苟澶辫触锛岃繑鍥炵涓€椤?
      const localPath = this.getCacheFilePath(format, `${this.sanitizeFileName(title)}.${ext}`)
      this.writeBinaryToFile(localPath, allBuffers[0])
      return localPath
    }
  }

  /**
   * Word鏂囨。 鈫?Excel 浣跨敤涓撶敤 /convert/word-to-excel API锛堝榻愬畨鍗撶锛?
   */
  private async convertWordToExcelViaApi(docId: string, title: string): Promise<string> {
    try {
      const formatsData = await documentFormatsService.getDocumentFormats(docId)
      const wordUrl = formatsData?.wordFormat?.url || formatsData?.originalFileUrl || ''
      if (!wordUrl) {
        console.warn(`[DocumentConvertPage] convertWordToExcelViaApi: no Word URL found`)
        return ''
      }
      const remoteId = DocumentService.getRemoteId(docId)
      const documentId = remoteId !== null ? remoteId : undefined

      console.info(`[CONVERT_TRACE] convertWordToExcelViaApi: wordUrl=${wordUrl.substring(0, 80)}`)
      const result = await documentConvertService.convertWordToExcel(wordUrl, documentId)

      if (result?.url && documentConvertService.isReady(result)) {
        return await this.downloadFormatFile(result.url, 'excel', title)
      }
      if (result?.taskId) {
        this.convertMessage = '等待服务端处理...'
        const readyResult = await documentConvertService.waitForTaskReady(result.taskId, 'excel', 20, 2000)
        if (readyResult?.url) {
          return await this.downloadFormatFile(readyResult.url, 'excel', title)
        }
      }
      console.warn(`[DocumentConvertPage] convertWordToExcelViaApi: no result`)
    } catch (err) {
      const errMsg = this.stringifyError(err)
      console.error(`[DocumentConvertPage] convertWordToExcelViaApi failed: ${errMsg}`)
      this.lastServerError = errMsg
    }
    return ''
  }

  /**
   * 鏈湴鍥剧墖鏂囨。 鈫?PDF锛堜娇鐢?PdfExporter 鍦ㄦ湰鍦扮敓鎴愶級
   */
  private async convertImageDocToPdfLocally(docId: string, doc: DocumentModel, title: string): Promise<string> {
    try {
      const imagePaths = await this.getDocumentPageImages(docId, doc)
      if (imagePaths.length === 0) {
        console.warn('[DocumentConvertPage] convertImageDocToPdfLocally: no images')
        return ''
      }
      const context = getContext(this) as common.UIAbilityContext
      const pdfExporter = new PdfExporter(context)
      const fileName = this.sanitizeFileName(title) || `convert_${Date.now()}`
      const pdfPath = await pdfExporter.exportToPdf(imagePaths, fileName, {
        paperSize: PaperSize.A4,
        margin: 20,
        quality: 90
      })
      return pdfPath || ''
    } catch (err) {
      console.error(`[DocumentConvertPage] convertImageDocToPdfLocally failed: ${this.stringifyError(err)}`)
      return ''
    }
  }

  /**
   * 妫€鏌ユ湇鍔＄鏄惁宸叉湁鐩爣鏍煎紡
   */
  private async tryGetExistingFormat(docId: string, format: DocumentFormatType): Promise<FormatInfo | null> {
    try {
      const formatsData = await documentFormatsService.getDocumentFormats(docId)
      if (!formatsData) {
        return null
      }
      const info = documentFormatsService.getFormatInfo(formatsData, format)
      if (info && documentFormatsService.isReady(info) && info.url) {
        return info
      }
    } catch (err) {
      console.warn(`[DocumentConvertPage] tryGetExistingFormat failed: ${this.stringifyError(err)}`)
    }
    return null
  }

  /**
   * 閫氳繃 排版转换 灏嗗浘鐗囨枃妗ｈ浆鎹负 Word/Excel
   */
  private async convertImageDocViaTypeset(
    docId: string,
    doc: DocumentModel,
    format: 'word' | 'excel',
    title: string
  ): Promise<string> {
    let imageData: ArrayBuffer | null = null

    // 1. 浼樺厛浠庢湰鍦版枃浠惰幏鍙栧浘鐗囨暟鎹?
    try {
      const pages = await documentService.getPagesByDocumentId(docId)
      if (pages.length > 0) {
        const page = pages[0]
        const localPath = page.imagePath
        if (localPath && !localPath.startsWith('http')) {
          try {
            fileIo.accessSync(localPath)
            const file = fileIo.openSync(localPath, fileIo.OpenMode.READ_ONLY)
            try {
              const stat = fileIo.statSync(file.fd)
              imageData = new ArrayBuffer(stat.size)
              fileIo.readSync(file.fd, imageData)
              console.info(`[DocumentConvertPage] typeset: read local image ${imageData.byteLength} bytes`)
            } finally {
              fileIo.closeSync(file)
            }
          } catch {
            console.warn(`[DocumentConvertPage] typeset: local file not accessible: ${localPath}`)
          }
        }
      }
    } catch (err) {
      console.warn(`[DocumentConvertPage] typeset: getPages failed: ${this.stringifyError(err)}`)
    }

    // 2. 鏈湴鏂囦欢涓嶅彲鐢ㄦ椂锛屼粠 formats API 鑾峰彇 URL 涓嬭浇
    if (!imageData) {
      const formatsData = await documentFormatsService.getDocumentFormats(docId)
      let imageUrl = ''
      if (formatsData && formatsData.pages.length > 0) {
        const firstPage = formatsData.pages[0]
        imageUrl = firstPage.imageUrl || firstPage.originalImageUrl || ''
      }
      if (!imageUrl) {
        console.warn('[DocumentConvertPage] typeset: no image available')
        return ''
      }
      try {
        if (ossService.isPrivateOssUrl(imageUrl)) {
          imageData = await ossService.downloadFile(imageUrl)
        } else {
          imageData = await this.downloadBinaryBytes(imageUrl)
        }
        console.info(`[DocumentConvertPage] typeset: downloaded image ${imageData.byteLength} bytes`)
      } catch (err) {
        console.warn(`[DocumentConvertPage] typeset: image download failed, skipping: ${this.stringifyError(err)}`)
        return ''
      }
    }

    // 鍥剧墖杞?base64 鈫?璋冪敤 排版转换
    const base64Helper = new util.Base64Helper()
    const base64Data = base64Helper.encodeToStringSync(new Uint8Array(imageData))

    let fileBuffer: ArrayBuffer
    if (format === 'excel') {
      fileBuffer = await cloudScanService.convertImageToExcel(base64Data)
    } else {
      fileBuffer = await cloudScanService.convertImageToWord(base64Data)
    }
    console.info(`[DocumentConvertPage] typeset: ${format} file size=${fileBuffer.byteLength}`)

    // 淇濆瓨鍒版湰鍦扮紦瀛?
    const ext = format === 'excel' ? 'xlsx' : 'docx'
    const localPath = this.getCacheFilePath(format, `${this.sanitizeFileName(title)}.${ext}`)
    this.writeBinaryToFile(localPath, fileBuffer)

    // 寮傛涓婁紶鍒颁簯绔寔涔呭寲锛堜笉闃诲鍒嗕韩锛?
    this.uploadToCloudAsync(localPath, docId, format, ext, fileBuffer.byteLength)

    return localPath
  }

  /**
   * 閫氳繃鏈嶅姟绔?export API 杩涜鏍煎紡杞崲
   */
  private lastServerError: string = ''

  private async convertViaServerExport(docId: string, format: DocumentFormatType, title: string): Promise<string> {
    try {
      // 瑙﹀彂瀵煎嚭
      const exportInfo = await documentFormatsService.exportDocument(docId, format)
      console.info(`[DocumentConvertPage] export triggered: format=${format}, status=${exportInfo?.status || '-'}`)

      // 濡傛灉鐩存帴杩斿洖浜?URL
      if (exportInfo?.url && documentFormatsService.isReady(exportInfo)) {
        return await this.downloadFormatFile(exportInfo.url, format, title)
      }

      // 杞绛夊緟鏍煎紡灏辩华
      this.convertMessage = '等待服务端处理...'
      const readyInfo = await documentFormatsService.waitForFormatReady(docId, format, 15, 2000)
      if (readyInfo?.url) {
        return await this.downloadFormatFile(readyInfo.url, format, title)
      }

      console.warn(`[DocumentConvertPage] server export timeout: format=${format}`)
    } catch (err) {
      const errMsg = this.stringifyError(err)
      console.error(`[DocumentConvertPage] server export failed: ${errMsg}`)
      this.lastServerError = errMsg
    }
    return ''
  }

  /**
   * 涓嬭浇鏂囨。椤甸潰鍥剧墖锛堢敤浜庡浘鐗囨牸寮忚浆鎹級
   */
  private async downloadDocumentPageImages(docId: string, doc: DocumentModel): Promise<string[]> {
    const formatsData = await documentFormatsService.getDocumentFormats(docId)
    const localPaths: string[] = []

    if (formatsData && formatsData.pages.length > 0) {
      for (let i = 0; i < formatsData.pages.length; i++) {
        const page = formatsData.pages[i]
        const imgUrl = page.imageUrl || page.originalImageUrl || ''
        if (!imgUrl) {
          continue
        }
        this.convertMessage = `正在下载第 ${i + 1}/${formatsData.pages.length} 页...`
        try {
          const downloadUrl = await this.resolveDownloadUrl(imgUrl)
          const data = await this.downloadBinaryBytes(downloadUrl)
          const localPath = this.getCacheFilePath('picture', `${this.sanitizeFileName(doc.title)}_${i + 1}.jpg`)
          this.writeBinaryToFile(localPath, data)
          localPaths.push(localPath)
        } catch (err) {
          console.warn(`[DocumentConvertPage] download page ${i + 1} failed: ${this.stringifyError(err)}`)
        }
      }
    }
    return localPaths
  }

  // 鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€
  //  闈炲浘鐗囨枃妗?鈫?鍥剧墖 杞崲
  // 鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€

  /**
   * 浠庢枃妗ｉ〉闈㈣幏鍙栧浘鐗囷紙鍏煎鏈湴鏂囦欢鍜屼簯绔疷RL锛?
   */
  private async getDocumentPageImages(docId: string, doc: DocumentModel): Promise<string[]> {
    try {
      const pages = await documentService.getPagesByDocumentId(docId)
      const localPaths: string[] = []

      for (let i = 0; i < pages.length; i++) {
        const page = pages[i]
        // 鎸変紭鍏堢骇閫夋嫨鍥剧墖婧愶細澶勭悊鍚庡浘 > OSS鍘熷浘 > 鏈湴璺緞
        const imageSource = page.processedUrl || page.ossUrl || page.imagePath
        if (!imageSource) {
          continue
        }

        this.convertMessage = `正在准备第 ${i + 1}/${pages.length} 页...`

        if (!imageSource.startsWith('http')) {
          // 鏈湴鏂囦欢鐩存帴浣跨敤
          try {
            fileIo.accessSync(imageSource)
            localPaths.push(imageSource)
          } catch {
            // 鏂囦欢涓嶅瓨鍦紝璺宠繃
          }
          continue
        }

        // 杩滅▼URL涓嬭浇鍒版湰鍦扮紦瀛?
        try {
          const downloadUrl = await this.resolveDownloadUrl(imageSource)
          const fileName = `${this.sanitizeFileName(doc.title)}_${i + 1}.jpg`
          const savedPath = await this.downloadImageToFile(downloadUrl, fileName)
          localPaths.push(savedPath)
        } catch (err) {
          console.warn(`[DocumentConvertPage] download page image ${i + 1} failed: ${this.stringifyError(err)}`)
        }
      }

      return localPaths
    } catch (err) {
      console.warn(`[DocumentConvertPage] getDocumentPageImages failed: ${this.stringifyError(err)}`)
      return []
    }
  }

  /**
   * 涓嬭浇鍥剧墖骞跺啓鍏ユ枃浠讹紝杩斿洖瀹為檯鍐欏叆鐨勬枃浠惰矾寰?
   */
  private async downloadImageToFile(url: string, fileName: string): Promise<string> {
    const context = getContext(this) as common.UIAbilityContext
    const picDir = `${context.cacheDir}/picture_convert`
    try {
      fileIo.mkdirSync(picDir)
    } catch {
      // 鐩綍宸插瓨鍦?
    }
    const filePath = `${picDir}/${fileName}`

    const httpRequest = http.createHttp()
    try {
      const response = await httpRequest.request(url, {
        method: http.RequestMethod.GET,
        expectDataType: http.HttpDataType.ARRAY_BUFFER,
        connectTimeout: 15000,
        readTimeout: 60000
      })
      if (response.responseCode < 200 || response.responseCode >= 300 || !(response.result instanceof ArrayBuffer)) {
        throw new Error(`下载失败: HTTP ${response.responseCode}`)
      }
      const data = response.result as ArrayBuffer
      console.info(`[DocumentConvertPage] downloadImageToFile: ${data.byteLength} bytes 鈫?${filePath}`)

      try { fileIo.unlinkSync(filePath) } catch { /* 鏂囦欢涓嶅瓨鍦?*/ }
      const file = fileIo.openSync(filePath, fileIo.OpenMode.CREATE | fileIo.OpenMode.WRITE_ONLY)
      try {
        fileIo.writeSync(file.fd, data)
      } finally {
        fileIo.closeSync(file)
      }
      console.info(`[DocumentConvertPage] downloadImageToFile: write success`)
      return filePath
    } finally {
      httpRequest.destroy()
    }
  }

  /**
   * 闈炲浘鐗囨枃妗ｈ浆涓哄浘鐗囷細鍏堟鏌ュ凡鏈夐〉闈㈠浘鐗囷紝娌℃湁鍒欒Е鍙戞湇鍔＄杞崲鍚庨噸鏂拌幏鍙?
   */
  private async convertNonImageDocToPictures(
    docId: string,
    doc: DocumentModel,
    docType: string
  ): Promise<string[]> {
    // 1. 鍏堟鏌?formats API 鏄惁宸叉湁椤甸潰鍥剧墖
    this.convertMessage = '正在检查文档...'
    const existingPages = await this.downloadDocumentPageImages(docId, doc)
    if (existingPages.length > 0) {
      return existingPages
    }

    // 2. 瀵逛簬 PDF 鏂囨。锛氱洿鎺ラ€氳繃 WebView + pdf.js 鏈湴娓叉煋涓哄浘鐗?
    if (this.isPdfDocument(docType)) {
      console.info('[CONVERT_TRACE] S5 PDF鈫扨icture: rendering PDF locally via WebView')
      const pdfImages = await this.renderPdfToPageImages(docId, doc)
      if (pdfImages.length > 0) {
        return pdfImages
      }
    }

    // 3. 瀵逛簬 Word/Excel 鏂囨。锛氬厛杞负 PDF锛屽啀娓叉煋涓哄浘鐗?
    if (this.isWordDocument(docType) || this.isExcelDocument(docType)) {
      console.info(`[CONVERT_TRACE] S5 ${docType}鈫扨icture: converting to PDF first, then rendering`)
      // 鍏堢‘淇濇湁 PDF 鐗堟湰
      const formatsData = await documentFormatsService.getDocumentFormats(docId)
      let hasPdf = formatsData?.pdfFormat?.url && documentFormatsService.isReady(formatsData.pdfFormat)

      if (!hasPdf) {
        // Word/Excel鈫扨DF 杞崲
        const isWord = this.isWordDocument(docType)
        const fileUrl = formatsData?.originalFileUrl ||
          (isWord ? formatsData?.wordFormat?.url : formatsData?.excelFormat?.url) || ''
        if (fileUrl) {
          this.convertMessage = `正在转换${isWord ? 'Word' : 'Excel'}为PDF...`
          try {
            const remoteId = DocumentService.getRemoteId(docId)
            const result = isWord
              ? await documentConvertService.convertWordToPdf(fileUrl, remoteId !== null ? remoteId : undefined)
              : await documentConvertService.convertExcelToPdf(fileUrl, remoteId !== null ? remoteId : undefined)
            if (result?.taskId) {
              await documentConvertService.waitForTaskReady(result.taskId, 'pdf', 15, 2000)
            }
            hasPdf = true
          } catch (err) {
            console.warn(`[CONVERT_TRACE] ${isWord ? 'Word' : 'Excel'}鈫扨DF for picture failed: ${this.stringifyError(err)}`)
          }
        }
      }

      if (hasPdf) {
        const pdfImages = await this.renderPdfToPageImages(docId, doc)
        if (pdfImages.length > 0) {
          return pdfImages
        }
      }
    }

    // 4. 鍏滃簳锛氳Е鍙戞湇鍔＄鐢熸垚 鈫?鍒锋柊鑾峰彇 鈫?鏂囨。椤甸潰
    await this.triggerImageGeneration(docId, docType)
    this.convertMessage = '正在下载图片...'
    const refreshedPages = await this.downloadPageImagesWithRefresh(docId, doc)
    if (refreshedPages.length > 0) {
      return refreshedPages
    }
    return await this.getDocumentPageImages(docId, doc)
  }

  /**
   * 瑙﹀彂鏈嶅姟绔敓鎴愰〉闈㈠浘鐗?
   */
  private async triggerImageGeneration(docId: string, docType: string): Promise<void> {
    try {
      // Word 鏂囨。鍏堣Е鍙?Word 鈫?PDF 杞崲
      if (this.isWordDocument(docType)) {
        this.convertMessage = '正在转换文档格式...'
        const formatsData = await documentFormatsService.getDocumentFormats(docId)
        const fileUrl = formatsData?.originalFileUrl || formatsData?.wordFormat?.url || ''
        if (fileUrl) {
          const remoteId = DocumentService.getRemoteId(docId)
          const result = await documentConvertService.convertWordToPdf(
            fileUrl, remoteId !== null ? remoteId : undefined
          )
          if (result?.taskId) {
            this.convertMessage = '等待文档转换完成...'
            await documentConvertService.waitForTaskReady(result.taskId, 'pdf', 15, 2000)
          }
        }
      }

      // 瑙﹀彂鏍煎紡瀵煎嚭锛堜績浣挎湇鍔＄鐢熸垚椤甸潰鍥剧墖锛?
      const format = this.getSourceFormatType(docType)
      if (format) {
        this.convertMessage = '正在生成图片...'
        await documentFormatsService.exportDocument(docId, format)
        this.convertMessage = '等待服务端处理...'
        await documentFormatsService.waitForFormatReady(docId, format, 15, 2000)
      }
    } catch (err) {
      console.warn(`[DocumentConvertPage] triggerImageGeneration failed: ${this.stringifyError(err)}`)
    }
  }

  /**
   * 寮哄埗鍒锋柊 formats 骞朵笅杞介〉闈㈠浘鐗?
   */
  private async downloadPageImagesWithRefresh(docId: string, doc: DocumentModel): Promise<string[]> {
    const formatsData = await documentFormatsService.getDocumentFormats(docId, true)
    const localPaths: string[] = []
    if (!formatsData || formatsData.pages.length === 0) {
      return localPaths
    }

    for (let i = 0; i < formatsData.pages.length; i++) {
      const page = formatsData.pages[i]
      const imgUrl = page.imageUrl || page.originalImageUrl || ''
      if (!imgUrl) {
        continue
      }
      this.convertMessage = `正在下载第 ${i + 1}/${formatsData.pages.length} 页...`
      try {
        const downloadUrl = await this.resolveDownloadUrl(imgUrl)
        const data = await this.downloadBinaryBytes(downloadUrl)
        const localPath = this.getCacheFilePath('picture', `${this.sanitizeFileName(doc.title)}_${i + 1}.jpg`)
        this.writeBinaryToFile(localPath, data)
        localPaths.push(localPath)
      } catch (err) {
        console.warn(`[DocumentConvertPage] download page ${i + 1} failed: ${this.stringifyError(err)}`)
      }
    }
    return localPaths
  }

  private isWordDocument(docType: string): boolean {
    return docType === 'word' || docType === DocType.WORD
  }

  private isExcelDocument(docType: string): boolean {
    return docType === 'excel' || docType === DocType.EXCEL
  }

  private getSourceFormatType(docType: string): DocumentFormatType | null {
    if (this.isPdfDocument(docType)) {
      return 'pdf'
    }
    if (this.isWordDocument(docType)) {
      return 'word'
    }
    if (this.isExcelDocument(docType)) {
      return 'excel'
    }
    return null
  }

  // 鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€
  //  鏂囦欢涓嬭浇涓庣紦瀛?
  // 鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€

  /**
   * 涓嬭浇鏍煎紡鏂囦欢鍒版湰鍦扮紦瀛?
   */
  private async downloadFormatFile(url: string, format: string, title: string): Promise<string> {
    const ext = this.getFormatExtension(format)
    const localPath = this.getCacheFilePath(format, `${this.sanitizeFileName(title)}.${ext}`)
    console.info(`[DocumentConvertPage] downloadFormatFile: url=${url.substring(0, 80)}, target=${localPath}`)

    let data: ArrayBuffer
    if (ossService.isPrivateOssUrl(url)) {
      // 浼樺厛浣跨敤 query-string 绛惧悕 URL 涓嬭浇锛堝吋瀹硅法鐢ㄦ埛璺緞绛夊満鏅級
      try {
        const signedUrl = await this.resolveDownloadUrl(url)
        data = await this.downloadBinaryBytes(signedUrl)
      } catch (err) {
        console.warn(`[DocumentConvertPage] signed URL download failed, trying header-based: ${this.stringifyError(err)}`)
        try {
          data = await ossService.downloadFile(url)
        } catch (err2) {
          // 鍏滃簳锛氬甫 Bearer Token 鐩存帴涓嬭浇锛堟湇鍔＄杩斿洖鐨勫彲鑳芥槸 API 鍙揪鐨勫湴鍧€锛?
          console.warn(`[DocumentConvertPage] header-based download also failed, trying with bearer token`)
          data = await this.downloadWithBearerToken(url)
        }
      }
    } else {
      data = await this.downloadBinaryBytes(url)
    }
    console.info(`[DocumentConvertPage] downloadFormatFile: got ${data.byteLength} bytes`)
    this.writeBinaryToFile(localPath, data)
    console.info(`[DocumentConvertPage] downloadFormatFile: written to ${localPath}`)
    return localPath
  }

  /**
   * 甯?Bearer Token 涓嬭浇浜岃繘鍒舵枃浠讹紙鐢ㄤ簬鏈嶅姟绔繑鍥炵殑鍙椾繚鎶?URL锛?
   */
  private async downloadWithBearerToken(url: string, retried: boolean = false): Promise<ArrayBuffer> {
    const token = await sessionManager.getToken()
    const httpRequest = http.createHttp()
    try {
      const response = await httpRequest.request(url, {
        method: http.RequestMethod.GET,
        header: token ? { 'Authorization': `Bearer ${token}` } as Record<string, string> : {} as Record<string, string>,
        expectDataType: http.HttpDataType.ARRAY_BUFFER,
        connectTimeout: 15000,
        readTimeout: 60000,
        maxLimit: 50 * 1024 * 1024
      })
      if (response.responseCode === 401 && !retried) {
        const refreshed = await httpClient.refreshAccessToken()
        if (refreshed) {
          return await this.downloadWithBearerToken(url, true)
        }
      }
      if (response.responseCode < 200 || response.responseCode >= 300 || !(response.result instanceof ArrayBuffer)) {
        throw new Error(`下载失败: HTTP ${response.responseCode}`)
      }
      return response.result as ArrayBuffer
    } finally {
      httpRequest.destroy()
    }
  }

  private async resolveDownloadUrl(url: string): Promise<string> {
    if (!url || !url.startsWith('http')) {
      return url
    }
    if (!ossService.isPrivateOssUrl(url)) {
      return url
    }
    // 鍘绘帀鍙兘宸茶繃鏈熺殑绛惧悕鍙傛暟锛屽缁堥噸鏂扮鍚?
    const cleanUrl = url.split('?')[0]
    return await ossService.getAccessibleUrl(cleanUrl)
  }

  private async downloadBinaryBytes(url: string): Promise<ArrayBuffer> {
    const httpRequest = http.createHttp()
    try {
      const response = await httpRequest.request(url, {
        method: http.RequestMethod.GET,
        expectDataType: http.HttpDataType.ARRAY_BUFFER,
        connectTimeout: 15000,
        readTimeout: 60000,
        maxLimit: 50 * 1024 * 1024
      })
      if (response.responseCode < 200 || response.responseCode >= 300 || !(response.result instanceof ArrayBuffer)) {
        throw new Error(`下载失败: HTTP ${response.responseCode}`)
      }
      return response.result as ArrayBuffer
    } finally {
      httpRequest.destroy()
    }
  }

  // 鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€
  //  浜戠鎸佷箙鍖?
  // 鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€

  /**
   * 寮傛涓婁紶鍒?OSS 骞跺悓姝ュ埌鏈嶅姟绔紙涓嶉樆濉炵敤鎴锋搷浣滐級
   */
  private uploadToCloudAsync(localPath: string, docId: string, format: 'word' | 'excel', ext: string, fileSize: number): void {
    if (!DocumentService.isCloudDocumentId(docId)) {
      return
    }
    const mimeType = ext === 'xlsx'
      ? 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'
      : 'application/vnd.openxmlformats-officedocument.wordprocessingml.document'

    const doUpload = async () => {
      try {
        const ossUrl = await ossService.uploadFile(localPath, mimeType)
        console.info(`[DocumentConvertPage] cloud upload: ${format} 鈫?OSS ok, url=${ossUrl.substring(0, 80)}`)
        await documentFormatsService.syncUploadedFormat(docId, format, ossUrl, fileSize, mimeType)
        console.info(`[DocumentConvertPage] cloud upload: ${format} synced to server`)
      } catch (err) {
        console.warn(`[DocumentConvertPage] cloud upload failed (non-blocking): ${this.stringifyError(err)}`)
      }
    }
    doUpload()
  }

  // 鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€
  //  绯荤粺鍒嗕韩
  // 鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€

  /**
   * 鍒嗕韩鍗曚釜杞崲缁撴灉鏂囦欢锛堜娇鐢ㄧ郴缁熷垎浜潰鏉匡級
   */
  private async shareResultFile(filePath: string, format: string, title: string): Promise<void> {
    console.info(`[DocumentConvertPage] share file: ${filePath}, format=${format}`)

    // 杞崲鎴愬姛鍗虫秷鑰楅厤棰濓紙涓嶄緷璧栧垎浜粨鏋滐紝瀵归綈瀹夊崜绔級
    featureQuotaManager.consumeAsync(FeatureKey.FORMAT_CONVERT)

    const context = getContext(this) as common.UIAbilityContext
    const shareType = format === 'picture' ? ShareType.IMAGE :
      format === 'pdf' ? ShareType.PDF : ShareType.FILE

    shareHelper.init(context)
    await shareHelper.shareFile(filePath, { type: shareType, title: title })
  }

  /**
   * 鍒嗕韩澶氫釜鏂囦欢
   */
  private async shareResultFiles(filePaths: string[], format: string, title: string): Promise<void> {
    if (filePaths.length === 0) {
      ToastUtil.show('没有可分享的文件')
      return
    }
    if (filePaths.length === 1) {
      return this.shareResultFile(filePaths[0], format, title)
    }
    const context = getContext(this) as common.UIAbilityContext
    const shareType = format === 'picture' ? ShareType.IMAGE :
      format === 'pdf' ? ShareType.PDF : ShareType.FILE

    // 杞崲鎴愬姛鍗虫秷鑰楅厤棰?
    featureQuotaManager.consumeAsync(FeatureKey.FORMAT_CONVERT)

    shareHelper.init(context)
    await shareHelper.shareFiles(filePaths, { type: shareType, title: title })
  }

  // 鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€
  //  宸ュ叿鏂规硶
  // 鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€

  private isImageDocument(docType: string): boolean {
    return docType === 'image' || docType === DocType.IMAGE
  }

  private isPdfDocument(docType: string): boolean {
    return docType === 'pdf' || docType === DocType.PDF
  }

  private getFormatExtension(format: string): string {
    switch (format) {
      case 'word': return 'docx'
      case 'excel': return 'xlsx'
      case 'pdf': return 'pdf'
      case 'picture': return 'jpg'
      case 'longPicture': return 'jpg'
      default: return 'bin'
    }
  }


  private getCacheFilePath(format: string, fileName: string): string {
    const context = getContext(this) as common.UIAbilityContext
    const formatDir = `${context.cacheDir}/document_${format}_cache`
    console.info(`[CONVERT_WRITE] getCacheFilePath: filesDir=${context.filesDir}, cacheDir=${context.cacheDir}, formatDir=${formatDir}`)
    this.ensureDir(formatDir)
    return `${formatDir}/${fileName}`
  }

  private ensureDir(dirPath: string): void {
    try {
      const stat = fileIo.statSync(dirPath)
      console.info(`[CONVERT_WRITE] ensureDir: ${dirPath} exists, isDir=${stat.isDirectory()}, isFile=${stat.isFile()}`)
      if (!stat.isDirectory()) {
        console.warn(`[CONVERT_WRITE] ensureDir: path exists but is NOT a directory, removing`)
        fileIo.unlinkSync(dirPath)
        fileIo.mkdirSync(dirPath, true)
      }
    } catch {
      console.info(`[CONVERT_WRITE] ensureDir: ${dirPath} not found, creating`)
      try {
        fileIo.mkdirSync(dirPath, true)
        console.info(`[CONVERT_WRITE] ensureDir: created ok`)
      } catch (err) {
        console.error(`[CONVERT_WRITE] ensureDir: mkdirSync failed: code=${(err as Record<string, Object>)['code']}, msg=${(err as Record<string, Object>)['message']}`)
      }
    }
  }

  private writeBinaryToFile(filePath: string, data: ArrayBuffer): void {
    const lastSlash = filePath.lastIndexOf('/')
    const parentDir = lastSlash > 0 ? filePath.substring(0, lastSlash) : ''
    console.info(`[CONVERT_WRITE] writeBinaryToFile: path=${filePath}, parentDir=${parentDir}, dataLen=${data.byteLength}`)

    if (parentDir) {
      this.ensureDir(parentDir)
    }

    // 鍒犻櫎宸插瓨鍦ㄧ殑鏃ф枃浠?
    try {
      fileIo.unlinkSync(filePath)
      console.info(`[CONVERT_WRITE] unlinked old file`)
    } catch {
      // 涓嶅瓨鍦紝姝ｅ父
    }

    try {
      console.info(`[CONVERT_WRITE] openSync: ${filePath}`)
      const file = fileIo.openSync(filePath, fileIo.OpenMode.CREATE | fileIo.OpenMode.WRITE_ONLY | fileIo.OpenMode.TRUNC)
      console.info(`[CONVERT_WRITE] openSync ok, fd=${file.fd}`)
      try {
        fileIo.writeSync(file.fd, data)
        console.info(`[CONVERT_WRITE] writeSync ok`)
      } finally {
        fileIo.closeSync(file)
      }
    } catch (err) {
      const e = err as Record<string, Object>
      console.error(`[CONVERT_WRITE] openSync/writeSync FAILED: code=${e['code']}, message=${e['message']}`)
      // 闄嶇骇锛氬皾璇曠敤涓存椂鏂囦欢璺緞
      const context = getContext(this) as common.UIAbilityContext
      const fallbackPath = `${context.tempDir}/${filePath.substring(lastSlash + 1)}`
      console.info(`[CONVERT_WRITE] fallback to tempDir: ${fallbackPath}`)
      const file = fileIo.openSync(fallbackPath, fileIo.OpenMode.CREATE | fileIo.OpenMode.WRITE_ONLY | fileIo.OpenMode.TRUNC)
      try {
        fileIo.writeSync(file.fd, data)
        console.info(`[CONVERT_WRITE] fallback writeSync ok`)
      } finally {
        fileIo.closeSync(file)
      }
      throw new Error(`写入失败，降级到 ${fallbackPath}`)
    }
  }

  private sanitizeFileName(name: string): string {
    // HarmonyOS fileIo 瀵逛腑鏂囨枃浠跺悕鏀寔涓嶄匠锛屼娇鐢ㄦ椂闂存埑浣滀负鏂囦欢鍚?
    return `convert_${Date.now()}`
  }

  private stringifyError(err: Object | null | undefined): string {
    if (!err) {
      return 'unknown'
    }
    try {
      const e = err as Record<string, Object>
      if (e['message']) {
        return String(e['message'])
      }
      return JSON.stringify(err)
    } catch {
      return String(err)
    }
  }

  private getErrorMessage(err: Object | null | undefined): string {
    const msg = this.stringifyError(err)
    return msg.length > 80 ? `${msg.substring(0, 80)}...` : msg
  }

  // 鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€
  //  瀵煎叆鐩稿叧
  // 鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€

  private openFilePicker(): void {
    requireLoginThen(async () => {
      try {
        const context = getContext(this) as common.UIAbilityContext
        const imagePicker = new ImagePicker(context)
        const result = await imagePicker.pickDocumentsBySuffix(
          this.getImportSuffixes(), 1
        )
        if (!result.success || result.uris.length === 0) {
          return
        }
        this.isLoading = true
        const uri = result.uris[0]
        const ext = uri.substring(uri.lastIndexOf('.')).toLowerCase()
        const mimeType = this.getDocMimeType(ext)
        const docType = this.getDocTypeFromExt(ext)
        const title = this.formatImportTitle(ext)
        const uploaded = await uploadService.uploadFile({ uri, mimeType })
        const isAttachment = docType === DocType.WORD || docType === DocType.EXCEL || docType === DocType.TEXT
        const filePayload: CloudFilePayload = {
          url: uploaded.url,
          fileSize: uploaded.fileSize,
          mimeType: uploaded.mimeType,
          type: isAttachment ? 'attachment' : 'page'
        }
        const detail = await cloudDocumentService.createDocumentFromFiles(
          title,
          docType,
          [filePayload],
          undefined,
          docType === DocType.PDF
        )
        // 瀵煎叆鐨?Word/Excel 闇€瑕佸皢鍘熷鏂囦欢 URL 鍚屾鍒版湇鍔＄ formats锛屽惁鍒欓瑙堟椂鏃犳硶鑾峰彇鏂囦欢鍦板潃
        if ((docType === DocType.WORD || docType === DocType.EXCEL) && detail?.document?.id) {
          const formatType: DocumentFormatType = docType === DocType.WORD ? 'word' : 'excel'
          try {
            await documentFormatsService.syncUploadedFormat(
              detail.document.id, formatType, uploaded.url, uploaded.fileSize, uploaded.mimeType
            )
          } catch (syncErr) {
            console.warn(`[DocumentConvertPage] syncUploadedFormat failed: ${JSON.stringify(syncErr)}`)
          }
        }
        ToastUtil.success('文档导入成功')
        await this.loadDocuments()
      } catch (err) {
        console.error(`[DocumentConvertPage] openFilePicker failed: ${JSON.stringify(err)}`)
        ToastUtil.error('导入失败')
      } finally {
        this.isLoading = false
      }
    }, this.loginSheet)
  }

  private getDocMimeType(ext: string): string {
    switch (ext) {
      case '.pdf': return 'application/pdf'
      case '.doc': return 'application/msword'
      case '.docx': return 'application/vnd.openxmlformats-officedocument.wordprocessingml.document'
      case '.xls': return 'application/vnd.ms-excel'
      case '.xlsx': return 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'
      case '.txt': return 'text/plain'
      default: return 'application/octet-stream'
    }
  }

  private getDocTypeFromExt(ext: string): DocType {
    switch (ext) {
      case '.pdf': return DocType.PDF
      case '.doc':
      case '.docx': return DocType.WORD
      case '.xls':
      case '.xlsx': return DocType.EXCEL
      case '.txt': return DocType.TEXT
      default: return DocType.IMAGE
    }
  }

  private getExtLabel(ext: string): string {
    switch (ext) {
      case '.doc':
      case '.docx': return 'Word'
      case '.xls':
      case '.xlsx': return 'Excel'
      case '.pdf': return 'PDF'
      case '.txt': return 'TXT'
      default: return ext.replace('.', '').toUpperCase()
    }
  }

  private formatImportTitle(ext: string): string {
    const now = new Date()
    const pad = (n: number): string => n.toString().padStart(2, '0')
    const dateStr = `${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}_${pad(now.getHours())}${pad(now.getMinutes())}${pad(now.getSeconds())}`
    const label = this.getExtLabel(ext)
    return `导入（${label}）${dateStr}`
  }

  private openCamera(): void {
    router.pushUrl({
      url: RouterPath.SCAN_CAMERA,
      params: {
        mode: 'document',
        source: 'camera'
      }
    })
  }

  private openAlbum(): void {
    requireLoginThen(async () => {
      try {
        const context = getContext(this) as common.UIAbilityContext
        const imagePicker = new ImagePicker(context)
        const result = await imagePicker.pickFromGallery({ maxSelectNumber: 20, imageOnly: true })
        if (!result.success || result.uris.length === 0) return

        this.isLoading = true
        ToastUtil.showShort('正在导入并增强...')
        const pages: ScanSavePageInput[] = result.uris.map((uri: string): ScanSavePageInput => {
          const page: ScanSavePageInput = { sourcePath: uri, filterMode: FilterMode.AUTO, rotation: 0 }
          return page
        })
        const saveResult = await scanDocumentService.save({ pages })
        this.isLoading = false
        await this.loadDocuments()
        // 鑷姩閫変腑鏂板垱寤虹殑鏂囨。
        this.selectedDocumentId = saveResult.documentId
      } catch (err) {
        console.error(`[DocumentConvertPage] openAlbum failed: ${JSON.stringify(err)}`)
        ToastUtil.show('导入失败')
      } finally {
        this.isLoading = false
      }
    }, this.loginSheet)
  }

  private openWechatImport(): void {
    WechatImportGuideDialog.show()
  }

  // 鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€
  //  UI 鐩稿叧
  // 鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€鈹€

  @Builder
  ImportOptionItem(icon: Resource, text: string, onClick: () => void) {
    Column() {
      Image(icon)
        .width(40)
        .height(40)
        .objectFit(ImageFit.Contain)

      Text(text)
        .fontSize(12)
        .fontColor('#333333')
        .margin({ top: 8 })
    }
    .layoutWeight(1)
    .alignItems(HorizontalAlign.Center)
    .onClick(() => {
      onClick()
    })
  }

  getDocTypeLabel(type: string): string {
    switch (type) {
      case DocType.TEXT:
        return '普通文档'
      case DocType.IMAGE:
        return '图片文档'
      case DocType.PDF:
        return 'PDF文档'
      case DocType.CERTIFICATE_ID:
        return '身份证'
      case DocType.CERTIFICATE_BANK:
        return '银行卡'
      case DocType.CERTIFICATE_HOUSEHOLD:
        return '户口本'
      case DocType.CERTIFICATE_GENERAL:
        return '通用证件'
      default:
        return '文档'
    }
  }

  private formatDocInfo(doc: DocumentModel): string {
    const dateStr = DateUtil.format(doc.updatedAt, 'YYYY/MM/DD')
    const timeStr = DateUtil.format(doc.updatedAt, 'HH:mm')
    const dateTime = `${dateStr}  ${timeStr}`
    if (doc.fileSize > 0) {
      const sizeStr = this.formatFileSize(doc.fileSize)
      return `${dateTime}  ·  ${sizeStr}`
    }
    return dateTime
  }

  private formatFileSize(bytes: number): string {
    if (bytes <= 0) {
      return '0B'
    }
    if (bytes < 1024) {
      return `${bytes}B`
    }
    if (bytes < 1024 * 1024) {
      return `${(bytes / 1024).toFixed(1)}KB`
    }
    if (bytes < 1024 * 1024 * 1024) {
      return `${(bytes / (1024 * 1024)).toFixed(2)}MB`
    }
    return `${(bytes / (1024 * 1024 * 1024)).toFixed(2)}GB`
  }

  private getDocThumbnail(doc: DocumentModel): string | Resource {
    switch (doc.docType) {
      case DocType.WORD:
        return $r('app.media.word_list_icon')
      case DocType.EXCEL:
        return $r('app.media.excel_list_icon')
      case DocType.PDF:
        return $r('app.media.pdf_list_icon')
      case DocType.TEXT:
        return $r('app.media.text_list_icon')
      default:
        return doc.thumbnailPath ? doc.thumbnailPath : $r('app.media.document_iron')
    }
  }

  private hasSpecialDocIcon(docType: DocType): boolean {
    return docType === DocType.WORD || docType === DocType.EXCEL ||
      docType === DocType.PDF || docType === DocType.TEXT
  }

  @Builder
  DocumentListItem(doc: DocumentModel) {
    Row() {
      // 缩略图 - 对齐主页列表尺寸
      Image(this.getDocThumbnail(doc))
        .width(48)
        .height(48)
        .objectFit(this.hasSpecialDocIcon(doc.docType) ? ImageFit.Contain : ImageFit.Cover)
        .borderRadius(6)
        .backgroundColor('#EEF1F4')
        .border({ width: 0.5, color: '#F2F2F2' })

      // 文档信息
      Column() {
        Text(doc.title)
          .fontSize(12)
          .fontWeight(FontWeight.Bold)
          .fontColor(Color.Black)
          .maxLines(1)
          .textOverflow({ overflow: TextOverflow.Ellipsis })

        Text(this.formatDocInfo(doc))
          .fontSize(9)
          .fontColor('#999999')
          .margin({ top: 4 })
          .maxLines(1)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
      }
      .alignItems(HorizontalAlign.Start)
      .layoutWeight(1)
      .height(48)
      .justifyContent(FlexAlign.Center)
      .margin({ left: 12 })

      // 选中状态
      if (this.selectedDocumentId === doc.id) {
        Stack() {
          Circle()
            .width(18)
            .height(18)
            .fill('#1E90FF')
          Text('✓')
            .fontSize(10)
            .fontColor(Color.White)
            .fontWeight(FontWeight.Bold)
        }
        .margin({ left: 8 })
      } else {
        Circle()
          .width(18)
          .height(18)
          .fill(Color.Transparent)
          .stroke('#CCCCCC')
          .strokeWidth(1.5)
          .margin({ left: 8 })
      }
    }
    .width('100%')
    .padding({ left: 8, right: 8, top: 10, bottom: 10 })
    .backgroundColor(Color.White)
    .borderRadius(12)
    .margin({ bottom: 8 })
    .onClick(() => this.selectDocument(doc))
  }

  @Builder
  DocumentGridItem(doc: DocumentModel) {
    Column() {
      Stack({ alignContent: Alignment.TopStart }) {
        Image(this.getDocThumbnail(doc))
          .width('100%')
          .aspectRatio(1)
          .objectFit(this.hasSpecialDocIcon(doc.docType) || !doc.thumbnailPath ? ImageFit.Contain : ImageFit.Cover)
          .backgroundColor('#EEF1F4')
          .borderRadius(8)

        // 选中状态
        if (this.selectedDocumentId === doc.id) {
          Stack() {
            Circle()
              .width(18)
              .height(18)
              .fill('#1E90FF')
            Text('✓')
              .fontSize(10)
              .fontColor(Color.White)
              .fontWeight(FontWeight.Bold)
          }
          .position({ x: '100%', y: '100%' })
          .translate({ x: -24, y: -24 })
        } else {
          Circle()
            .width(18)
            .height(18)
            .fill(Color.Transparent)
            .stroke('#CCCCCC')
            .strokeWidth(1.5)
            .position({ x: '100%', y: '100%' })
            .translate({ x: -24, y: -24 })
        }
      }
      .width('100%')
      .padding({ left: 6, right: 6, top: 6, bottom: 0 })

      // 文档名称
      Text(doc.title)
        .fontSize(9)
        .fontWeight(FontWeight.Bold)
        .fontColor('#333333')
        .maxLines(1)
        .textOverflow({ overflow: TextOverflow.Ellipsis })
        .margin({ top: 3 })
        .textAlign(TextAlign.Center)
        .width('100%')
    }
    .width('100%')
    .padding(8)
    .backgroundColor(Color.White)
    .borderRadius(12)
    .onClick(() => this.selectDocument(doc))
  }

  build() {
    Stack({ alignContent: Alignment.TopStart }) {
      // 隐藏 WebView 用于 PDF 渲染为图片，保留真实尺寸避免 pdf.js 渲染空白
      if (this.pdfWebUrl) {
        Web({ src: this.pdfWebUrl, controller: this.pdfWebController })
          .width(360)
          .height(640)
          .opacity(0.01)
          .position({ x: -1000, y: -1000 })
          .javaScriptAccess(true)
          .domStorageAccess(true)
          .fileAccess(true)
          .zoomAccess(false)
          .onPageEnd(() => {
            if (this.pdfLocalFilePath && this.pdfWebUrl.includes('__INJECT__')) {
              this.injectPdfData()
              setTimeout(() => {
                if (this.pdfPageEndResolve) {
                  this.pdfPageEndResolve()
                  this.pdfPageEndResolve = null
                }
              }, 1500)
            }
          })
      }

      // 动态获取对应的格式背景图
      Image(this.getUiConfig().bgImage)
        .width('100%')
        .height('100%')
        .objectFit(ImageFit.Cover)
        .expandSafeArea([SafeAreaType.SYSTEM], [SafeAreaEdge.TOP, SafeAreaEdge.BOTTOM])

      Column() {
        // 1. 顶部返回按钮与标题区域
        Column() {
          // 返回按钮
          Row() {
            Image($r('app.media.ic_back'))
              .width(40)
              .height(40)
              .padding(8)
              .onClick(() => this.handleBack())
          }
          .width('100%')
          .padding({ left: 16, top: 16 })

          // 标题信息
          Row() {
            Column() {
              Text(this.getUiConfig().title)
                .fontSize(28)
                .fontWeight(FontWeight.Bold)
                .fontColor('#333333')
                .margin({ bottom: 8 })

              Text(this.getUiConfig().subtitle1)
                .fontSize(13)
                .fontColor('#666666')
                .margin({ bottom: 4 })

              Text(this.getUiConfig().subtitle2)
                .fontSize(13)
                .fontColor('#666666')
            }
            .alignItems(HorizontalAlign.Start)
            .layoutWeight(1)
          }
          .width('100%')
          .padding({ left: 24, right: 24, top: 8, bottom: 24 })
        }
        .width('100%')

        // 2. 导入选项区域
        Row() {
          this.ImportOptionItem($r('app.media.import_document_iron'), '本地文档', () => { this.openFilePicker() })
          this.ImportOptionItem($r('app.media.ic_camera'), '拍照导入', () => { this.openCamera() })
          this.ImportOptionItem($r('app.media.ic_album'), '相册导入', () => { this.openAlbum() })
          this.ImportOptionItem($r('app.media.ic_wechat'), '微信导入', () => { this.openWechatImport() })
        }
        .width('100%')
        .padding({ left: 24, right: 24, bottom: 16 })
        .margin({ bottom: 8 })

        // 3. 最近使用列表区域
        Column() {
          // 列表控制头
          Row() {
            Text('最近使用')
              .fontSize(17)
              .fontWeight(FontWeight.Bold)
              .fontColor('#333333')
              .layoutWeight(1)

            // 排序按钮
            Image(this.isSortAscending ? $r('app.media.ic_sort_time') : $r('app.media.descending_order_sort'))
              .width(32)
              .height(32)
              .padding(4)
              .onClick(() => this.toggleSort())

            // 视图切换按钮
            Image(this.isGridMode ? $r('app.media.ic_tab_document') : $r('app.media.ic_view_grid'))
              .width(32)
              .height(32)
              .padding(4)
              .margin({ left: 8 })
              .onClick(() => this.toggleViewMode())
          }
          .width('100%')
          .padding({ left: 16, right: 16, top: 16, bottom: 8 })

          // 列表内容
          if (this.isLoading) {
            Column() {
              LoadingProgress()
                .width(40)
                .height(40)
                .color('#1E90FF')
            }
            .width('100%')
            .layoutWeight(1)
            .justifyContent(FlexAlign.Center)
          } else if (this.documents.length === 0) {
            Column() {
              Image($r('app.media.ic_empty_box'))
                .width(80)
                .height(80)

              Text(this.isTextExtractMode() ? '还没有可提取文字的文件' : '暂无可转换文件')
                .fontSize(16)
                .fontWeight(FontWeight.Bold)
                .fontColor('#333333')
                .margin({ top: 12 })

              Text('请先扫描或导入文档后再试')
                .fontSize(13)
                .fontColor('#666666')
                .margin({ top: 4 })
            }
            .width('100%')
            .layoutWeight(1)
            .justifyContent(FlexAlign.Center)
          } else {
            if (this.isGridMode) {
              Grid() {
                ForEach(this.documents, (doc: DocumentModel) => {
                  GridItem() {
                    this.DocumentGridItem(doc)
                  }
                })
              }
              .columnsTemplate('1fr 1fr 1fr')
              .columnsGap(10)
              .rowsGap(10)
              .padding({ left: 12, right: 12, top: 4, bottom: 16 })
              .layoutWeight(1)
            } else {
              List() {
                ForEach(this.documents, (doc: DocumentModel) => {
                  ListItem() {
                    this.DocumentListItem(doc)
                  }
                })
              }
              .padding({ left: 12, right: 12, top: 4, bottom: 16 })
              .layoutWeight(1)
              .scrollBar(BarState.Off)
            }
          }
        }
        .layoutWeight(1)

        // 4. 底部固定按钮
        Column() {
          Button(this.isTextExtractMode() || this.isLongImageMode() ? (this.isConverting ? '正在准备...' : '下一步') : (this.isConverting ? '正在转换...' : '开始转换'))
            .width(287)
            .height(46)
            .backgroundColor('#1E90FF')
            .fontColor(Color.White)
            .fontSize(16)
            .borderRadius(23)
            .enabled(!this.isConverting && this.selectedDocumentId !== '')
            .opacity(!this.isConverting && this.selectedDocumentId !== '' ? 1 : 0.6)
            .onClick(() => this.startConvert())
        }
        .width('100%')
        .padding({ top: 24, bottom: 24 })
        .backgroundColor(Color.Transparent)
      }
      .width('100%')
      .height('100%')
      .padding({ top: 32 }) // 预留状态栏空间

      // 5. 加载遮罩
      if (this.isConverting) {
        Column() {
          Column() {
            LoadingProgress()
              .width(80)
              .height(80)
              .color(Color.White)

            Text(this.convertMessage)
              .fontColor(Color.White)
              .fontSize(16)
              .margin({ top: 16 })
          }
          .padding(24)
          .backgroundColor('#CC000000')
          .borderRadius(16)
        }
        .width('100%')
        .height('100%')
        .backgroundColor('#80000000')
        .justifyContent(FlexAlign.Center)
        .alignItems(HorizontalAlign.Center)
      }
    }
    .width('100%')
    .height('100%')
  }
}
