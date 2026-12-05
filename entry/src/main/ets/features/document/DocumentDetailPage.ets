/**
 * 文档详情页面
 * 四 TAB：图像 / PDF / Word / Excel
 */
import { router } from '@kit.ArkUI'
import { common } from '@kit.AbilityKit'
import { webview } from '@kit.ArkWeb'
import { fileIo, fileUri } from '@kit.CoreFileKit'
import { http } from '@kit.NetworkKit'
import { util } from '@kit.ArkTS'
import { httpClient } from '../../common/http/HttpClient'
import { cloudScanService } from '../../services/cloud/CloudScanService'
import { ToastUtil } from '../../common/components/ToastUtil'
import { RouterPath } from '../../common/router/RouterPath'
import {
  DocType,
  DocumentModel,
  DocumentSource,
  FilterMode,
  ImageEditorResult,
  PageModel,
  SyncStatus,
  isCertificateDocType
} from '../../models/index'
import {
  DocumentFormatType,
  FormatInfo,
  DocumentFormatsData,
  DocumentFormatsPageInfo,
  documentFormatsService
} from '../../services/DocumentFormatsService'
import { ConvertFormatInfo, documentConvertService } from '../../services/DocumentConvertService'
import { DocumentService, documentService } from '../../services/DocumentService'
import { ossService } from '../../services/OssService'
import { uploadService } from '../../services/UploadService'
import { cloudDocumentService } from '../../services/CloudDocumentService'
import { RemoteDataHelper } from '../../services/RemoteDataHelper'
import { sessionManager } from '../../services/SessionManager'
import { ThumbnailResolver } from '../../services/ThumbnailResolver'
import { shareHelper, ShareType } from '../../services/ShareHelper'
import { exportService } from '../../services/ExportService'
import { featureQuotaManager } from '../../services/FeatureQuotaManager'
import { FeatureKey } from '../../services/FeatureQuotaService'
import { DateUtil } from '../../utils/index'
import { LoginSheetController, LoginBottomSheet } from '../auth/LoginBottomSheet'
import { WordPaginatedDocument, WordPaginatedPage, WordPaginatedImage, WordBlock } from '../word/WordPaginatedModels'
import { wordPaginatedService } from '../word/WordPaginatedService'
import { WordPaginatedPreview } from '../word/WordPaginatedPreview'
import { PdfExporter, PaperSize } from '../export/PdfExporter'
import {
  PdfEditCommitData,
  PdfEditSessionData,
  PdfEditSessionPage,
  PDF_EDITOR_COMMIT_STORAGE_KEY,
  PDF_EDITOR_SESSION_STORAGE_KEY
} from './PdfEditModels'

enum PreviewMode {
  IMAGE_PAGER = 0,
  WEB = 1,
  FILE_CARD = 2,
  EMPTY = 3,
  WORD_NATIVE = 4
}

interface ResolvedPageItem {
  id: string
  rawImagePath: string
  displayImagePath: string
  rawThumbPath?: string
  displayThumbPath?: string
  originalImagePath?: string
  order: number
  cloudId?: number
  previewVersion?: number
}

interface RouterParams {
  documentId?: string
  autoPdfSign?: string
  pdfEditMode?: string
}

interface PageManagementRouteItem {
  id: string
  rawImagePath: string
  displayImagePath: string
  rawThumbPath?: string
  displayThumbPath?: string
  order: number
  cloudId?: number
  previewVersion?: number
}

const IMAGE_EDITOR_RESULT_STORAGE_KEY: string = 'imageEditorResult'

@Entry
@Component
struct DocumentDetailPage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @State document: DocumentModel | null = null
  @State pages: ResolvedPageItem[] = []
  @State isLoading: boolean = true
  @State currentPageIndex: number = 0
  @State isFavorite: boolean = false
  @State currentTabIndex: number = 0
  @State previewMode: PreviewMode = PreviewMode.IMAGE_PAGER
  @State tabLoading: boolean = false
  @State tabMessage: string = ''
  /** 图像转换遮罩（独立于 tabLoading，不阻塞 WebView 渲染） */
  @State convertingOverlay: boolean = false
  @State convertingMessage: string = ''
  @State tabError: string = ''
  @State previewHint: string = ''
  @State previewTitle: string = ''
  @State previewDescription: string = ''
  @State previewOpenLabel: string = '打开预览'
  @State previewOpenUrl: string = ''
  @State currentWebUrl: string = ''
  @State docCurrentPage: number = 1
  @State docTotalPages: number = 0
  @State webLoadFailed: boolean = false
  @State showRenamePanel: boolean = false
  @State renameText: string = ''
  @State isShowingOriginal: boolean = false

  private documentId: string = ''
  private initialTabSelected: boolean = false
  private context: common.UIAbilityContext = getContext(this) as common.UIAbilityContext
  private swiperController: SwiperController = new SwiperController()
  private webController: webview.WebviewController = new webview.WebviewController()
  private loginSheetController: LoginSheetController = new LoginSheetController()
  private loginDialog: CustomDialogController = new CustomDialogController({
    builder: LoginBottomSheet({
      closeSheet: () => { this.loginDialog.close() },
      onSuccess: (userInfo) => {
        this.loginSheetController.currentOptions.onSuccess?.(userInfo)
        this.loginDialog.close()
      },
      onDismiss: () => {
        this.loginSheetController.currentOptions.onCancel?.()
      }
    }),
    alignment: DialogAlignment.Bottom,
    customStyle: true,
    autoCancel: true,
    maskColor: '#66000000'
  })
  private tabTitles: string[] = ['图像', 'PDF', 'Word', 'Excel']
  private pendingTabIndex: number = -1
  private pendingQuotaConsume: string = ''
  private previewRequestVersion: number = 0
  private latestFormats: DocumentFormatsData | null = null
  private previewWebConfigured: boolean = false
  private webPreviewSwitchSerial: number = 0
  private localFileInterceptPath: string = ''
  private wordPaginatedJson: string = ''
  @State wordDocument: WordPaginatedDocument | null = null
  @State wordDocVersion: number = 0
  private excelBase64Data: string = ''
  /** 页面变化后需要强制重新生成格式文件（跳过服务端缓存） */
  private needRegenerateFormats: boolean = false
  /** 上一次已知的页数，用于检测页面变化 */
  private previousPageCount: number = -1
  private pdfPageEndResolve: (() => void) | null = null
  private forceNextPdfPreviewReload: boolean = false
  private pendingAutoPdfSign: boolean = false
  private autoPdfSignConsumed: boolean = false
  private pendingPdfEditMode: string = ''

  aboutToAppear(): void {
    this.loginSheetController.bindDialogOpener(() => { this.loginDialog.open() })
    const params = router.getParams() as RouterParams
    if (params?.documentId) {
      this.documentId = params.documentId
      this.pendingAutoPdfSign = params.autoPdfSign === 'true' && !this.autoPdfSignConsumed
      this.pendingPdfEditMode = params.pdfEditMode || ''
      void this.loadDocument()
    }
  }

  onPageShow(): void {
    const appliedPdfEditorCommit = (!!this.documentId && this.pages.length > 0) ? this.consumePdfEditorCommit() : false
    const appliedEditorResult = !appliedPdfEditorCommit && (!!this.documentId && this.pages.length > 0)
      ? this.consumeImageEditorResult()
      : false
    if (this.documentId && !appliedPdfEditorCommit && !appliedEditorResult) {
      void this.loadDocument()
    } else if ((appliedPdfEditorCommit || appliedEditorResult) && this.currentTabIndex > 0) {
      void this.loadPreviewForCurrentTab()
    }
    // 分享面板关闭后返回，消耗配额并显示 toast
    if (this.pendingQuotaConsume) {
      const keyStr = this.pendingQuotaConsume
      this.pendingQuotaConsume = ''
      const key = this.resolveFeatureKey(keyStr)
      if (key) {
        featureQuotaManager.consumeAsync(key)
      }
    }
  }

  build() {
    Stack({ alignContent: Alignment.Bottom }) {
      Column() {
        this.TopBar()
        this.TabBarView()

        if (this.isLoading) {
          this.LoadingView()
        } else if (!this.document) {
          this.EmptyView()
        } else {
          Column() {
            this.ContentArea()

            Column() {
              if (this.shouldShowPagination()) {
                this.PaginationBar()
              }
              if (this.shouldShowDocPagination()) {
                this.DocPaginationBar()
              }
              if (this.shouldShowOriginalToggle()) {
                this.OriginalImageToggle()
              }
              if (this.shouldShowThumbnailStrip()) {
                this.ThumbnailStrip()
              }
              if (this.currentTabIndex === 0) {
                this.BottomBarImage()
              } else {
                this.BottomBarDocument()
              }
            }
            .width('100%')
          }
          .layoutWeight(1)
          .backgroundColor('#F5F5F5')
        }
      }
      .width('100%')
      .height('100%')
      .backgroundColor('#F5F5F5')

      if (this.showRenamePanel) {
        this.RenameOverlay()
      }
    }
    .width('100%')
    .height('100%')
    .backgroundColor('#F5F5F5')
  }

  private async loadDocument(): Promise<void> {
    if (!this.documentId) {
      return
    }

    this.isLoading = true
    let redirected = false
    try {
      const loadedDocument = await documentService.getDocumentById(this.documentId)
      if (loadedDocument && isCertificateDocType(loadedDocument.docType)) {
        redirected = true
        router.replaceUrl({
          url: RouterPath.ID_CARD_PREVIEW,
          params: {
            docId: loadedDocument.id,
            title: loadedDocument.title
          }
        })
        return
      }

      if (loadedDocument?.thumbnailPath) {
        const resolvedThumb = await this.resolveRawPath(loadedDocument.thumbnailPath)
        loadedDocument.thumbnailPath = this.resolveDisplayPath(resolvedThumb)
      }

      const sourcePages = loadedDocument ? await documentService.getPagesByDocumentId(this.documentId) : []
      console.info(`[DocumentDetailPage] docType=${loadedDocument?.docType}, source=${loadedDocument?.source}, pageCount=${sourcePages.length}`)
      for (let i = 0; i < sourcePages.length; i++) {
        const sp = sourcePages[i]
        console.info(`[DocumentDetailPage] page[${i}] imagePath=${sp.imagePath?.substring(0, 60)}, originalUrl=${sp.originalUrl || 'NULL'}, processedUrl=${sp.processedUrl || 'NULL'}`)
      }
      this.document = loadedDocument
      this.pages = await this.resolvePages(sourcePages)
      console.info(`[DocumentDetailPage] resolved ${this.pages.length} pages, isExamErase=${loadedDocument?.docType === DocType.EXAM_ERASE}, hasOriginal=${this.pages.some((p: ResolvedPageItem) => !!p.originalImagePath)}`)
      for (let i = 0; i < this.pages.length; i++) {
        const rp = this.pages[i]
        console.info(`[DocumentDetailPage] resolved[${i}] display=${rp.displayImagePath?.substring(0, 60)}, original=${rp.originalImagePath || 'NULL'}`)
      }

      this.isFavorite = loadedDocument?.isFavorite || false
      this.isShowingOriginal = false
      this.latestFormats = null
      // 重载 pages 后若不含可渲染图片，重置 pagesEnsured 以允许重新生成
      if (this.pagesEnsured && !this.hasRenderableImagePages()) {
        console.info('[DocumentDetailPage] loadDocument: pagesEnsured reset because reloaded pages have no renderable images')
        this.pagesEnsured = false
      }

      // 对照安卓端 clearLocalFormatCache：检测页面变化，失效旧格式
      const newPageCount = this.pages.length
      console.info(`[WORD_DEBUG] loadDocument: previousPageCount=${this.previousPageCount}, newPageCount=${newPageCount}, currentTab=${this.currentTabIndex}`)
      if (this.previousPageCount >= 0 && newPageCount !== this.previousPageCount) {
        console.info(`[WORD_DEBUG] page count changed: ${this.previousPageCount} -> ${newPageCount}, setting needRegenerateFormats=true`)
        this.needRegenerateFormats = true
        this.invalidateFormatCaches()
      } else if (this.previousPageCount >= 0 && !this.needRegenerateFormats) {
        // 页数未变化且没有编辑标记，清除强制重新生成标志
        this.needRegenerateFormats = false
      }
      this.previousPageCount = newPageCount

      if (this.currentPageIndex >= this.pages.length) {
        this.currentPageIndex = this.pages.length > 0 ? this.pages.length - 1 : 0
      }
      if (this.currentTabIndex >= this.getVisibleTabTitles().length) {
        this.currentTabIndex = 0
      }
      this.resetPreviewState()

      const appliedPdfEditorCommitAfterLoad = this.consumePdfEditorCommit()
      const appliedImageEditorResultAfterLoad = !appliedPdfEditorCommitAfterLoad ? this.consumeImageEditorResult() : false
      if (appliedPdfEditorCommitAfterLoad || appliedImageEditorResultAfterLoad) {
        console.info(
          `[DocumentDetailPage] loadDocument 后已消费编辑结果: pdf=${appliedPdfEditorCommitAfterLoad}, image=${appliedImageEditorResultAfterLoad}`
        )
      }
    } catch (err) {
      console.error(`[DocumentDetailPage] load document failed: ${JSON.stringify(err)}`)
      this.document = null
      this.pages = []
      ToastUtil.error('文档加载失败')
    } finally {
      if (!redirected) {
        this.isLoading = false
        // 对齐安卓端：根据 docType 自动选择初始 TAB（仅首次加载）
        if (!this.initialTabSelected) {
          this.initialTabSelected = true
          this.selectInitialTab()
        }
        void this.loadPreviewForCurrentTab()
        if (this.pendingAutoPdfSign) {
          this.pendingAutoPdfSign = false
          this.autoPdfSignConsumed = true
          void this.startPdfEdit()
        }
      }
    }
  }

  private async resolvePages(sourcePages: PageModel[]): Promise<ResolvedPageItem[]> {
    console.info(`[WORD_DEBUG] resolvePages: ${sourcePages.length} source pages before sort:`)
    sourcePages.forEach((p, i) => {
      console.info(`[WORD_DEBUG]   source[${i}]: id=${p.id}, order=${p.order}, imagePath=${p.imagePath?.substring(0, 50)}`)
    })
    // 云端文档：信任服务端返回的顺序（reorder API 已更新顺序）；本地文档：按 order 字段排序
    const sortedPages = this.isCloudDocument()
      ? [...sourcePages]
      : [...sourcePages].sort((left: PageModel, right: PageModel) => left.order - right.order)
    console.info(`[WORD_DEBUG] resolvePages: after sort:`)
    sortedPages.forEach((p, i) => {
      console.info(`[WORD_DEBUG]   sorted[${i}]: id=${p.id}, order=${p.order}`)
    })
    const resolved: ResolvedPageItem[] = []

    for (let index = 0; index < sortedPages.length; index++) {
      const page = sortedPages[index]
      const rawImageSource = this.document?.source === DocumentSource.CLOUD ? (page.originalUrl || page.imagePath) : page.imagePath
      const displayImageSource = this.document?.source === DocumentSource.CLOUD ? (page.processedUrl || page.imagePath) : page.imagePath
      const rawThumbSource = this.document?.source === DocumentSource.CLOUD
        ? (page.thumbPath || page.processedUrl || page.imagePath)
        : (page.thumbPath || page.imagePath)
      const rawImagePath = await this.resolveRawPath(rawImageSource)
      const displayImagePath = this.resolveDisplayPath(await this.resolveRawPath(displayImageSource))
      const rawThumbPath = await this.resolveRawPath(rawThumbSource)
      const displayThumbPath = this.resolveDisplayPath(rawThumbPath || rawImagePath)

      // 解析原图路径（用于试卷擦除等需要显示原图的场景）
      let originalImagePath: string | undefined = undefined
      if (page.originalUrl && page.originalUrl !== page.imagePath) {
        const resolvedOriginal = await this.resolveRawPath(page.originalUrl)
        if (resolvedOriginal) {
          originalImagePath = this.resolveDisplayPath(resolvedOriginal)
        }
      }

      const resolvedItem = this.applyLocalEditedOverride({
        id: page.id,
        rawImagePath: rawImagePath,
        displayImagePath: displayImagePath || this.resolveDisplayPath(rawImagePath),
        rawThumbPath: rawThumbPath || rawImagePath,
        displayThumbPath: displayThumbPath || this.resolveDisplayPath(displayImagePath || rawImagePath),
        originalImagePath: originalImagePath,
        order: page.order,
        cloudId: page.cloudId,
        previewVersion: 0
      })
      resolved.push(resolvedItem)
    }

    return resolved
  }

  private async resolveFormatPages(sourcePages: DocumentFormatsPageInfo[]): Promise<ResolvedPageItem[]> {
    const sortedPages = [...sourcePages].sort((left: DocumentFormatsPageInfo, right: DocumentFormatsPageInfo) => left.order - right.order)
    const resolved: ResolvedPageItem[] = []

    for (let index = 0; index < sortedPages.length; index++) {
      const page = sortedPages[index]
      const rawImagePath = await this.resolveRawPath(page.originalImageUrl || page.imageUrl)
      const displayImagePath = this.resolveDisplayPath(await this.resolveRawPath(page.imageUrl))
      const rawThumbPath = await this.resolveRawPath(page.thumbnailUrl || page.imageUrl)
      resolved.push({
        id: page.id || `format_page_${index}`,
        rawImagePath: rawImagePath,
        displayImagePath: displayImagePath || this.resolveDisplayPath(rawImagePath),
        rawThumbPath: rawThumbPath || rawImagePath,
        displayThumbPath: this.resolveDisplayPath(rawThumbPath || rawImagePath),
        order: page.order,
        cloudId: undefined,
        previewVersion: 0
      })
    }

    return resolved
  }

  private async resolveRawPath(path?: string): Promise<string> {
    if (!path) {
      return ''
    }
    if ((path.startsWith('http://') || path.startsWith('https://')) && ossService.isPrivateOssUrl(path)) {
      try {
        return await ossService.getAccessibleUrl(path)
      } catch (err) {
        console.warn(`[DocumentDetailPage] resolveRawPath fallback: ${JSON.stringify(err)}`)
      }
    }
    return path
  }

  private resolveDisplayPath(path: string): string {
    if (!path) {
      return ''
    }
    if (path.startsWith('http://') || path.startsWith('https://') || path.startsWith('file://')) {
      return path
    }
    return ThumbnailResolver.toFileUri(path)
  }

  private getEditedPageLocalPath(pageId: string): string {
    const safeDocumentId = this.documentId.replace(/[^a-zA-Z0-9_-]/g, '_') || 'document'
    const safePageId = pageId.replace(/[^a-zA-Z0-9_-]/g, '_') || `page_${this.currentPageIndex}`
    return `${this.context.filesDir}/documents/${safeDocumentId}/edits/${safePageId}.jpg`
  }

  private getEditedPdfLocalPath(savedAt: number): string {
    const safeDocumentId = this.documentId.replace(/[^a-zA-Z0-9_-]/g, '_') || 'document'
    const safeSavedAt = savedAt > 0 ? savedAt : Date.now()
    return `${this.context.filesDir}/documents/${safeDocumentId}/edits/pdf_${safeSavedAt}.pdf`
  }

  private copyPdfEditPageToStablePath(pageId: string, sourcePath: string, pageIndex: number): string {
    const localSource = this.normalizeLocalPath(sourcePath)
    if (localSource.length === 0 || localSource.startsWith('http://') || localSource.startsWith('https://')) {
      return sourcePath
    }
    const stablePath = this.getEditedPageLocalPath(pageId.length > 0 ? pageId : `page_${pageIndex}`)
    try {
      if (!fileIo.accessSync(localSource)) {
        return sourcePath
      }
      this.ensureDirectory(this.getParentDirectory(stablePath))
      try {
        if (fileIo.accessSync(stablePath)) {
          fileIo.unlinkSync(stablePath)
        }
      } catch (_e) {
        // ignore
      }
      if (localSource !== stablePath) {
        fileIo.copyFileSync(localSource, stablePath)
      }
      const stat = fileIo.statSync(stablePath)
      if (stat.size > 0) {
        console.info(`[DocumentDetailPage] PDF编辑页已持久化: page=${pageIndex}, path=${stablePath}, size=${stat.size}`)
        return stablePath
      }
    } catch (err) {
      console.warn(`[DocumentDetailPage] PDF编辑页持久化失败: page=${pageIndex}, err=${JSON.stringify(err)}`)
    }
    return sourcePath
  }

  private copyEditedPdfToStablePath(sourcePdfPath: string, savedAt: number): string {
    const localSource = this.normalizeLocalPath(sourcePdfPath)
    if (localSource.length === 0 || localSource.startsWith('http://') || localSource.startsWith('https://')) {
      return sourcePdfPath
    }
    const stablePath = this.getEditedPdfLocalPath(savedAt)
    try {
      if (!fileIo.accessSync(localSource)) {
        return sourcePdfPath
      }
      this.ensureDirectory(this.getParentDirectory(stablePath))
      try {
        if (fileIo.accessSync(stablePath)) {
          fileIo.unlinkSync(stablePath)
        }
      } catch (_e) {
        // ignore
      }
      if (localSource !== stablePath) {
        fileIo.copyFileSync(localSource, stablePath)
      }
      const stat = fileIo.statSync(stablePath)
      if (stat.size > 512) {
        console.info(`[DocumentDetailPage] PDF编辑结果已持久化: path=${stablePath}, size=${stat.size}`)
        return stablePath
      }
    } catch (err) {
      console.warn(`[DocumentDetailPage] PDF编辑结果持久化失败: ${JSON.stringify(err)}`)
    }
    return sourcePdfPath
  }

  private persistEditedPdfCache(sourcePdfPath: string): void {
    const localSource = this.normalizeLocalPath(sourcePdfPath)
    if (localSource.length === 0 || localSource.startsWith('http://') || localSource.startsWith('https://')) {
      return
    }
    try {
      if (!fileIo.accessSync(localSource)) {
        return
      }
      const cachedPdfPath = this.getCachedPdfFilePath()
      this.ensureDirectory(this.getPdfCacheDir())
      try {
        if (fileIo.accessSync(cachedPdfPath)) {
          fileIo.unlinkSync(cachedPdfPath)
        }
      } catch (_e) {
        // ignore
      }
      if (localSource !== cachedPdfPath) {
        fileIo.copyFileSync(localSource, cachedPdfPath)
      }
      const stat = fileIo.statSync(cachedPdfPath)
      console.info(`[DocumentDetailPage] PDF编辑结果已写入预览缓存: path=${cachedPdfPath}, size=${stat.size}`)
    } catch (err) {
      console.warn(`[DocumentDetailPage] PDF编辑结果写入预览缓存失败: ${JSON.stringify(err)}`)
    }
  }

  private refreshPdfPreviewFromEditedCache(): void {
    if (this.currentTabIndex !== 1) {
      return
    }
    const cachedPdfPath = this.getCachedPdfFilePath()
    this.forceNextPdfPreviewReload = true
    if (!this.isPdfCacheReady(cachedPdfPath)) {
      return
    }
    void this.setLocalPdfPreview(cachedPdfPath, 'PDF 预览')
    // onPageShow 随后还会触发一次 loadPreviewForCurrentTab，保留强刷标记，避免复用旧 Web URL。
    this.forceNextPdfPreviewReload = true
  }

  private applyLocalEditedOverride(page: ResolvedPageItem): ResolvedPageItem {
    if (!this.documentId || !page.id) {
      return page
    }
    const editedPath = this.getEditedPageLocalPath(page.id)
    try {
      if (!fileIo.accessSync(editedPath)) {
        return page
      }
      const displayUri = this.resolveDisplayPath(editedPath)
      return {
        id: page.id,
        rawImagePath: editedPath,
        displayImagePath: displayUri,
        rawThumbPath: editedPath,
        displayThumbPath: displayUri,
        originalImagePath: page.originalImagePath,
        order: page.order,
        cloudId: page.cloudId,
        previewVersion: page.previewVersion || 0
      }
    } catch (e) {
      console.warn(`[DocumentDetailPage] applyLocalEditedOverride failed: ${JSON.stringify(e)}`)
      return page
    }
  }

  private consumeImageEditorResult(): boolean {
    try {
      const resultStr = AppStorage.get<string>(IMAGE_EDITOR_RESULT_STORAGE_KEY)
      if (!resultStr) {
        return false
      }
      const result = JSON.parse(resultStr) as ImageEditorResult
      if (!result || result.documentId !== this.documentId) {
        return false
      }

      AppStorage.setOrCreate(IMAGE_EDITOR_RESULT_STORAGE_KEY, '')

      const targetIndex = result.pageIndex >= 0 && result.pageIndex < this.pages.length
        ? result.pageIndex
        : this.pages.findIndex((page: ResolvedPageItem) => page.id === result.pageId)
      if (targetIndex < 0 || targetIndex >= this.pages.length) {
        return false
      }

      const current = this.pages[targetIndex]
      this.pages[targetIndex] = {
        id: current.id,
        rawImagePath: result.editedLocalPath,
        displayImagePath: result.editedDisplayPath || this.resolveDisplayPath(result.editedLocalPath),
        rawThumbPath: result.editedLocalPath,
        displayThumbPath: result.editedDisplayPath || this.resolveDisplayPath(result.editedLocalPath),
        originalImagePath: current.originalImagePath,
        order: current.order,
        cloudId: result.cloudPageId || current.cloudId,
        previewVersion: result.savedAt
      }
      this.pages = [...this.pages]
      this.needRegenerateFormats = true
      this.invalidateFormatCaches()
      return true
    } catch (e) {
      console.warn(`[DocumentDetailPage] consumeImageEditorResult failed: ${JSON.stringify(e)}`)
      return false
    }
  }

  private isCloudDocument(): boolean {
    return this.document?.source === DocumentSource.CLOUD || DocumentService.isCloudDocumentId(this.documentId)
  }

  private resetPreviewState(): void {
    this.tabLoading = false
    this.tabMessage = ''
    this.convertingOverlay = false
    this.convertingMessage = ''
    this.tabError = ''
    this.previewHint = ''
    this.previewTitle = ''
    this.previewDescription = ''
    this.previewOpenLabel = '打开预览'
    this.previewOpenUrl = ''
    this.currentWebUrl = ''
    this.webLoadFailed = false
    this.webPreviewSwitchSerial += 1
    this.previewMode = PreviewMode.IMAGE_PAGER
    this.localFileInterceptPath = ''
    this.excelBase64Data = ''
    this.wordPaginatedJson = ''
    this.wordDocument = null
    this.docCurrentPage = 1
    this.docTotalPages = 0
  }

  /**
   * 对照安卓端 clearLocalFormatCache + deleteDiskFormatCaches + documentFormatsRepository.clearCache
   * 清除本地磁盘上的 PDF/Word/Excel 缓存文件，并通知服务端删除旧格式
   */
  private invalidateFormatCaches(deleteServerFormats: boolean = true): void {
    // 1. 删除本地磁盘缓存
    const formats: string[] = ['pdf', 'word', 'excel']
    for (const fmt of formats) {
      try {
        const cacheDir = fmt === 'pdf' ? this.getPdfCacheDir() : this.getOfficeCacheDir(fmt as DocumentFormatType)
        if (fileIo.accessSync(cacheDir)) {
          const entries = fileIo.listFileSync(cacheDir)
          for (const entry of entries) {
            try {
              fileIo.unlinkSync(`${cacheDir}/${entry}`)
            } catch (_e) {
              // ignore
            }
          }
          console.info(`[DocumentDetailPage] invalidateFormatCaches: cleared ${fmt} cache dir, ${entries.length} files`)
        }
      } catch (_e) {
        // dir may not exist
      }
    }

    // 2. 异步通知服务端删除旧格式（不阻塞）
    if (deleteServerFormats && this.isCloudDocument()) {
      const docId = this.documentId
      const doDelete = async () => {
        try {
          await documentFormatsService.deleteAllServerFormats(docId)
          console.info(`[DocumentDetailPage] invalidateFormatCaches: server formats deleted for ${docId}`)
        } catch (err) {
          console.warn(`[DocumentDetailPage] invalidateFormatCaches: server delete failed: ${JSON.stringify(err)}`)
        }
      }
      doDelete()
    }
  }

  private async handleTabClick(index: number): Promise<void> {
    if (index === this.currentTabIndex) {
      return
    }

    if (index > 0 && !(await sessionManager.isLoggedIn())) {
      this.pendingTabIndex = index
      this.loginSheetController.show({
        onSuccess: () => {
          const nextTab = this.pendingTabIndex >= 0 ? this.pendingTabIndex : 0
          this.pendingTabIndex = -1
          this.currentTabIndex = nextTab
          void this.loadPreviewForCurrentTab()
        }
      })
      return
    }

    this.pendingTabIndex = -1
    this.currentTabIndex = index
    void this.loadPreviewForCurrentTab()
  }

  private async loadPreviewForCurrentTab(): Promise<void> {
    if (!this.document) {
      return
    }

    if (this.currentTabIndex > 0 && !(await sessionManager.isLoggedIn())) {
      this.currentTabIndex = 0
    }

    const requestVersion = ++this.previewRequestVersion
    this.resetPreviewState()
    console.info(
      `[DocumentDetailPage] loadPreview tab=${this.currentTabIndex}, docId=${this.documentId}, ` +
      `format=${this.getDocumentFormat()}, request=${requestVersion}`
    )

    if (this.currentTabIndex === 0) {
      // 对齐安卓端：非图片类文档（Word/Excel/PDF）如果没有可渲染的图片 pages，
      // 尝试使用已生成的 PDF 渲染图像预览，否则提示切换到对应 tab
      // 注意：PDF 导入的文档 pages URL 可能指向 .pdf 文件而非图片，需要用 hasRenderableImagePages 判断
      if (!this.hasRenderableImagePages() && !this.isImageBasedDocument()) {
        await this.loadImagePreviewForOfficeDocument(requestVersion)
      } else {
        this.previewMode = PreviewMode.IMAGE_PAGER
      }
      return
    }

    if (this.currentTabIndex === 1) {
      await this.loadPdfPreview(requestVersion)
      return
    }

    if (this.currentTabIndex === 2) {
      // 优先尝试 Word 分页 JSON 预览（仅限 word 类型文档）
      const usedPaginated = await this.loadWordPaginatedPreview(requestVersion)
      if (usedPaginated || requestVersion !== this.previewRequestVersion) {
        return
      }
      // 回退到传统 Office 预览
      await this.loadOfficePreview('word', requestVersion)
      return
    }

    await this.loadOfficePreview('excel', requestVersion)
  }

  private async loadPdfPreview(requestVersion: number): Promise<void> {
    if (!this.document || requestVersion !== this.previewRequestVersion) {
      return
    }

    const directFormat = this.getDocumentFormat()
    const directUrl = this.getDirectSourceUrl()
    const cachedPdfPath = this.getCachedPdfFilePath()
    console.info(
      `[DocumentDetailPage] pdf start docId=${this.documentId}, directFormat=${directFormat}, hasDirectUrl=${directUrl ? 'Y' : 'N'}`
    )
    if (!this.needRegenerateFormats && this.isPdfCacheReady(cachedPdfPath)) {
      console.info(`[DocumentDetailPage] pdf use local cache path=${cachedPdfPath}`)
      await this.setLocalPdfPreview(cachedPdfPath, 'PDF 预览')
      return
    }

    if (!this.needRegenerateFormats && directFormat === 'pdf' && directUrl) {
      const loaded = await this.tryLoadPdfToPreview(directUrl, requestVersion, 'direct')
      if (loaded) {
        return
      }
    }

    // 对照安卓端 generatePdfInBackground：页面变化后从当前图片列表本地生成 PDF，不依赖服务端旧数据
    if (directFormat === 'image' && this.pages.length > 0) {
      console.info(`[DocumentDetailPage] pdf image document, generating fixed-paper PDF locally from ${this.pages.length} pages`)
      const localPdfOk = await this.generatePdfLocally(requestVersion)
      if (localPdfOk || requestVersion !== this.previewRequestVersion) {
        return
      }
    }

    if (this.needRegenerateFormats && this.pages.length > 0) {
      console.info(`[DocumentDetailPage] pdf needRegenerateFormats=true, generating locally from ${this.pages.length} pages`)
      const localPdfOk = await this.generatePdfLocally(requestVersion)
      if (localPdfOk || requestVersion !== this.previewRequestVersion) {
        return
      }
      // 本地生成失败，继续走服务端流程
    }

    if (!this.isCloudDocument()) {
      console.info('[DocumentDetailPage] pdf fallback to image pager because not cloud doc')
      this.previewMode = this.pages.length > 0 ? PreviewMode.IMAGE_PAGER : PreviewMode.EMPTY
      this.previewHint = this.pages.length > 0 ? '当前仅支持云端生成 PDF 预览，可继续查看页面' : '当前仅支持云端生成 PDF 预览'
      return
    }

    this.tabLoading = true
    this.tabMessage = '正在加载 PDF 预览...'
    try {
      const formatsData = await documentFormatsService.getDocumentFormats(this.documentId, false)
      if (requestVersion !== this.previewRequestVersion) {
        return
      }

      this.tabLoading = false
      this.latestFormats = formatsData
      this.applyFormatsPages(formatsData)

      const pdfFormat = documentFormatsService.getFormatInfo(formatsData, 'pdf')
      console.info(
        `[DocumentDetailPage] pdf initial status=${pdfFormat?.status || '-'}, hasUrl=${pdfFormat?.url ? 'Y' : 'N'}`
      )
      if (!this.needRegenerateFormats && pdfFormat && documentFormatsService.isReady(pdfFormat) && pdfFormat.url) {
        console.info('[DocumentDetailPage] pdf initial formats ready')
        const loaded = await this.tryLoadPdfToPreview(pdfFormat.url, requestVersion, 'formats')
        if (loaded) {
          return
        }
      }

      if (directFormat === 'image') {
        const converted = await this.tryConvertImageDocumentToPdfPreview(formatsData, requestVersion)
        if (converted) {
          return
        }
        console.warn('[DocumentDetailPage] pdf convert failed for image doc, keep image pager')
        this.previewMode = this.pages.length > 0 ? PreviewMode.IMAGE_PAGER : PreviewMode.EMPTY
        this.previewHint = this.pages.length > 0 ? 'PDF 预览暂不可用，可继续查看当前页面' : 'PDF 生成功能暂不可用'
        return
      }

      // 对齐安卓端：Word/Excel 类型文档使用专用 word-to-pdf API，而非通用 export 接口
      if (directFormat === 'word' || directFormat === 'excel') {
        const converted = await this.tryConvertOfficeToPdf(directFormat, formatsData, requestVersion)
        if (converted) {
          return
        }
        this.previewMode = PreviewMode.EMPTY
        this.previewHint = 'PDF 转换暂不可用'
        return
      }

      this.previewMode = PreviewMode.IMAGE_PAGER
      this.previewHint = '正在生成 PDF 文件...'
      console.info('[DocumentDetailPage] pdf trigger export')
      const exportedFormat = await documentFormatsService.exportDocument(this.documentId, 'pdf')
      console.info(
        `[DocumentDetailPage] pdf export response status=${exportedFormat?.status || '-'}, ` +
        `hasUrl=${exportedFormat?.url ? 'Y' : 'N'}`
      )
      if (exportedFormat?.url && documentFormatsService.isReady(exportedFormat)) {
        console.info('[DocumentDetailPage] pdf use export response url')
        const loaded = await this.tryLoadPdfToPreview(exportedFormat.url, requestVersion, 'export')
        if (loaded) {
          return
        }
      }

      const readyFormat = await documentFormatsService.waitForFormatReady(this.documentId, 'pdf')
      if (requestVersion !== this.previewRequestVersion) {
        return
      }

      console.info(
        `[DocumentDetailPage] pdf wait result status=${readyFormat?.status || '-'}, hasUrl=${readyFormat?.url ? 'Y' : 'N'}`
      )
      if (readyFormat?.url) {
        const loaded = await this.tryLoadPdfToPreview(readyFormat.url, requestVersion, 'wait')
        if (loaded) {
          return
        }
      }

      if (this.pages.length > 0) {
        this.previewMode = PreviewMode.IMAGE_PAGER
        this.previewHint = 'PDF 预览暂不可用，可继续查看当前页面'
        return
      }

      this.previewMode = PreviewMode.EMPTY
      this.previewHint = 'PDF 仍在生成中，请稍后重试'
    } catch (err) {
      if (requestVersion !== this.previewRequestVersion) {
        return
      }
      const errorMessage = this.stringifyError(err)
      const previewErrorMessage = this.buildPreviewErrorMessage(errorMessage, 'PDF 转换失败，可继续查看当前页面')
      console.error(`[DocumentDetailPage] loadPdfPreview failed: ${errorMessage}`)
      this.tabLoading = false
      this.previewMode = this.pages.length > 0 ? PreviewMode.IMAGE_PAGER : PreviewMode.EMPTY
      this.previewHint = this.pages.length > 0 ? previewErrorMessage : ''
      this.tabError = errorMessage || 'PDF 预览加载失败'
      ToastUtil.error(previewErrorMessage)
    }
  }

  /**
   * 对照安卓端 generatePdfInBackground：
   * 从当前 this.pages 图片列表本地生成 PDF，确保页面顺序与图像TAB一致
   */
  private async generatePdfLocally(requestVersion: number): Promise<boolean> {
    if (this.pages.length === 0) {
      return false
    }
    try {
      this.tabLoading = true
      this.tabMessage = '正在从当前页面生成 PDF...'
      this.previewMode = PreviewMode.IMAGE_PAGER
      this.previewHint = '正在生成 PDF 文件...'

      // 逐页下载图片到唯一临时文件，确保顺序正确
      const genTimestamp = Date.now()
      console.info(`[WORD_DEBUG] generatePdfLocally: ${this.pages.length} pages, ts=${genTimestamp}`)
      const imagePaths: string[] = []
      for (let i = 0; i < this.pages.length; i++) {
        const page = this.pages[i]
        const imagePath = page.rawImagePath || page.displayImagePath
        const urlSuffix = imagePath ? imagePath.substring(imagePath.lastIndexOf('/') + 1, imagePath.lastIndexOf('/') + 40) : 'NULL'
        console.info(`[WORD_DEBUG] pdf page[${i}]: order=${page.order}, id=${page.id}, url=${urlSuffix}`)

        if (!imagePath) {
          console.warn(`[WORD_DEBUG] pdf page[${i}]: no image path, skip`)
          continue
        }

        let localPath: string
        if (imagePath.startsWith('http')) {
          const resolvedUrl = await this.resolveBinaryDownloadUrl(imagePath)
          // 用唯一文件名避免复用旧文件
          const tempPath = `${this.context.cacheDir}/pdf_gen_${genTimestamp}_p${i}.jpg`
          const imageData = await this.downloadBinaryBytes(resolvedUrl)
          this.writeBinaryToFile(tempPath, imageData)
          console.info(`[WORD_DEBUG] pdf page[${i}]: downloaded ${imageData.byteLength} bytes -> ${tempPath}`)
          localPath = tempPath
        } else if (imagePath.startsWith('file://')) {
          localPath = this.normalizeLocalPath(imagePath)
          console.info(`[WORD_DEBUG] pdf page[${i}]: local file ${localPath}`)
        } else {
          localPath = this.normalizeLocalPath(imagePath)
          console.info(`[WORD_DEBUG] pdf page[${i}]: normalized ${localPath}`)
        }
        imagePaths.push(localPath)

        if (requestVersion !== this.previewRequestVersion) {
          return false
        }
      }

      if (imagePaths.length === 0) {
        this.tabLoading = false
        return false
      }

      console.info(`[DocumentDetailPage] generatePdfLocally: ${imagePaths.length} pages collected`)

      const pdfExporter = new PdfExporter(this.context)
      const fileName = `regen_${this.documentId.replace(/[^a-zA-Z0-9_]/g, '_')}`
      const pdfPath = await pdfExporter.exportToPdf(imagePaths, fileName, {
        paperSize: PaperSize.A4,
        margin: 20,
        quality: 90
      })

      if (requestVersion !== this.previewRequestVersion) {
        return false
      }

      if (!pdfPath) {
        console.warn('[DocumentDetailPage] generatePdfLocally: PdfExporter returned null')
        this.tabLoading = false
        return false
      }

      // 复制到标准 PDF 缓存路径
      const cachedPdfPath = this.getCachedPdfFilePath()
      this.ensureDirectory(this.getPdfCacheDir())
      try {
        fileIo.copyFileSync(pdfPath, cachedPdfPath)
      } catch (_e) {
        // 复制失败直接用原路径
      }
      const displayPath = fileIo.accessSync(cachedPdfPath) ? cachedPdfPath : pdfPath

      const pdfStat = fileIo.statSync(displayPath)
      console.info(`[WORD_DEBUG] generatePdfLocally: success, path=${displayPath}, size=${pdfStat.size}`)
      this.tabLoading = false
      await this.setLocalPdfPreview(displayPath, 'PDF 预览')
      return true
    } catch (err) {
      console.error(`[DocumentDetailPage] generatePdfLocally failed: ${this.stringifyError(err)}`)
      this.tabLoading = false
      return false
    }
  }

  private async tryConvertImageDocumentToPdfPreview(formatsData: DocumentFormatsData | null,
    requestVersion: number): Promise<boolean> {
    try {
      const pageCount = formatsData?.pages?.length || this.pages.length || this.document?.pageCount || 0
      if (requestVersion !== this.previewRequestVersion) {
        return false
      }
      if (pageCount <= 0) {
        console.warn('[DocumentDetailPage] pdf convert skipped because pageCount=0')
        return false
      }

      this.previewMode = this.pages.length > 0 ? PreviewMode.IMAGE_PAGER : PreviewMode.EMPTY
      this.previewHint = '正在生成 PDF 文件...'
      this.tabLoading = true
      this.tabMessage = '正在生成 PDF 文件...'
      console.info(`[DocumentDetailPage] pdf pdf-ocr trigger pages=${pageCount}`)

      const initialResult = await documentConvertService.exportPdfWithOcr(this.documentId)
      if (requestVersion !== this.previewRequestVersion) {
        return false
      }

      this.tabLoading = false
      console.info(
        `[DocumentDetailPage] pdf convert response status=${initialResult?.status || '-'}, ` +
        `hasUrl=${initialResult?.url ? 'Y' : 'N'}, taskId=${initialResult?.taskId || '-'}`
      )
      if (initialResult?.url && documentConvertService.isReady(initialResult)) {
        this.rememberPdfFormat(initialResult)
        console.info('[DocumentDetailPage] pdf use convert response url')
        const loaded = await this.tryLoadPdfToPreview(initialResult.url, requestVersion, 'export-pdf-ocr')
        if (loaded) {
          return true
        }
      }

      if (initialResult?.taskId) {
        this.tabLoading = true
        this.tabMessage = '正在等待 PDF 转换完成...'
        this.previewHint = '正在等待 PDF 转换完成...'
        const readyResult = await documentConvertService.waitForTaskReady(initialResult.taskId, 'pdf')
        if (requestVersion !== this.previewRequestVersion) {
          return false
        }

        this.tabLoading = false
        console.info(
          `[DocumentDetailPage] pdf convert wait result status=${readyResult?.status || '-'}, ` +
          `hasUrl=${readyResult?.url ? 'Y' : 'N'}`
        )
        if (readyResult?.url && documentConvertService.isReady(readyResult)) {
          this.rememberPdfFormat(readyResult)
          console.info('[DocumentDetailPage] pdf use convert wait url')
          const loaded = await this.tryLoadPdfToPreview(readyResult.url, requestVersion, 'convert-status')
          if (loaded) {
            return true
          }
        }
      }

      const refreshedFormats = await documentFormatsService.getDocumentFormats(this.documentId, true)
      if (requestVersion !== this.previewRequestVersion) {
        return false
      }
      this.latestFormats = refreshedFormats
      this.applyFormatsPages(refreshedFormats)
      const refreshedPdfFormat = documentFormatsService.getFormatInfo(refreshedFormats, 'pdf')
      console.info(
        `[DocumentDetailPage] pdf convert fallback formats status=${refreshedPdfFormat?.status || '-'}, ` +
        `hasUrl=${refreshedPdfFormat?.url ? 'Y' : 'N'}`
      )
      if (refreshedPdfFormat?.url && documentFormatsService.isReady(refreshedPdfFormat)) {
        const loaded = await this.tryLoadPdfToPreview(refreshedPdfFormat.url, requestVersion, 'convert-formats')
        if (loaded) {
          return true
        }
      }

      return false
    } catch (err) {
      const errorMessage = this.stringifyError(err)
      console.error(`[DocumentDetailPage] pdf convert failed: ${errorMessage}`)
      throw new Error(errorMessage)
    }
  }

  /**
   * 对齐安卓端 loadPdfFromCloudForWordType：
   * Word/Excel 类型文档通过 word-to-pdf API 转换为 PDF 预览
   */
  private async tryConvertOfficeToPdf(officeFormat: string, formatsData: DocumentFormatsData | null,
    requestVersion: number): Promise<boolean> {
    try {
      // 1. 从 formats 或原始文件 URL 获取 Office 文件 URL
      const formatKey = officeFormat === 'word' ? 'word' : 'excel'
      const formatLabel = officeFormat === 'word' ? 'Word' : 'Excel'
      const officeFormatInfo = documentFormatsService.getFormatInfo(formatsData, formatKey as DocumentFormatType)
      let officeFileUrl = (officeFormatInfo?.url && documentFormatsService.isReady(officeFormatInfo))
        ? officeFormatInfo.url : ''
      // 导入的 Word/Excel 文档 formats 中可能没有对应格式条目，回退到原始文件 URL
      if (!officeFileUrl) {
        officeFileUrl = formatsData?.originalFileUrl || this.getDirectSourceUrl()
        if (officeFileUrl) {
          console.info(`[DocumentDetailPage] ${formatLabel}→PDF: formats no ${formatKey} url, fallback to originalFileUrl/directSource`)
        }
      }
      if (!officeFileUrl) {
        console.warn(`[DocumentDetailPage] ${formatLabel}→PDF: no ${formatKey} file url available`)
        return false
      }

      this.tabLoading = true
      this.tabMessage = `正在将${formatLabel}转换为 PDF...`
      console.info(`[DocumentDetailPage] ${formatLabel}→PDF: converting with url=${officeFileUrl.substring(0, 80)}`)

      // 2. 签名 URL
      const signedUrl = await this.resolveRawPath(officeFileUrl)
      const remoteId = DocumentService.getRemoteId(this.documentId)

      // 3. 调用转换 API：Excel 走 Excel→Word→PDF 两步转换链，Word 直接转 PDF
      const convertResult = formatKey === 'excel'
        ? await documentConvertService.convertExcelToPdf(signedUrl, remoteId || undefined)
        : await documentConvertService.convertWordToPdf(signedUrl, remoteId || undefined)
      if (requestVersion !== this.previewRequestVersion) {
        return false
      }

      this.tabLoading = false
      console.info(
        `[DocumentDetailPage] ${formatLabel}→PDF response status=${convertResult?.status || '-'}, ` +
        `hasUrl=${convertResult?.url ? 'Y' : 'N'}, taskId=${convertResult?.taskId || '-'}`
      )

      // 4. 立即返回了 PDF URL
      if (convertResult?.url && documentConvertService.isReady(convertResult)) {
        const loaded = await this.tryLoadPdfToPreview(convertResult.url, requestVersion, `${formatKey}-to-pdf`)
        if (loaded) {
          return true
        }
      }

      // 5. 任务式异步转换，轮询等待
      if (convertResult?.taskId) {
        this.tabLoading = true
        this.tabMessage = `正在等待${formatLabel}转 PDF 完成...`
        const readyResult = await documentConvertService.waitForTaskReady(convertResult.taskId, 'pdf')
        if (requestVersion !== this.previewRequestVersion) {
          return false
        }
        this.tabLoading = false
        if (readyResult?.url && documentConvertService.isReady(readyResult)) {
          const loaded = await this.tryLoadPdfToPreview(readyResult.url, requestVersion, `${formatKey}-to-pdf-wait`)
          if (loaded) {
            return true
          }
        }
      }

      // 6. 刷新 formats 看看 PDF 是否已生成
      const refreshedFormats = await documentFormatsService.getDocumentFormats(this.documentId, true)
      if (requestVersion !== this.previewRequestVersion) {
        return false
      }
      const refreshedPdf = documentFormatsService.getFormatInfo(refreshedFormats, 'pdf')
      if (refreshedPdf?.url && documentFormatsService.isReady(refreshedPdf)) {
        const loaded = await this.tryLoadPdfToPreview(refreshedPdf.url, requestVersion, `${formatKey}-to-pdf-refresh`)
        if (loaded) {
          return true
        }
      }

      return false
    } catch (err) {
      const errorMessage = this.stringifyError(err)
      console.error(`[DocumentDetailPage] ${officeFormat}→PDF convert failed: ${errorMessage}`)
      this.tabLoading = false
      ToastUtil.error(`${officeFormat === 'word' ? 'Word' : 'Excel'}转PDF失败: ${errorMessage}`)
      return false
    }
  }

  private async loadOfficePreview(format: DocumentFormatType, requestVersion: number): Promise<void> {
    if (!this.document || requestVersion !== this.previewRequestVersion) {
      return
    }

    const formatLabel = this.getFormatDisplayName(format)
    if (!this.isCloudDocument()) {
      console.info(`[DocumentDetailPage] ${formatLabel} fallback to empty because not cloud doc`)
      this.previewMode = PreviewMode.EMPTY
      this.previewHint = '当前仅支持云端文档预览该格式'
      return
    }

    this.tabLoading = true
    this.tabMessage = `正在加载${formatLabel}预览...`
    try {
      const directFormat = this.getDocumentFormat()
      const directUrl = await this.getDirectPreviewUrl()
      const directSourceUrl = this.getDirectSourceUrl()
      const directSourceMismatch = (format === 'word' || format === 'excel') &&
        this.isObviouslyMismatchedOfficeSource(format, directSourceUrl || directUrl)
      console.info(
        `[DocumentDetailPage] ${formatLabel} start docId=${this.documentId}, directFormat=${directFormat}, hasDirectUrl=${directUrl ? 'Y' : 'N'}`
      )
      if (directFormat === format && directUrl && !directSourceMismatch) {
        if (requestVersion !== this.previewRequestVersion) {
          return
        }
        console.info(`[DocumentDetailPage] ${formatLabel} use direct preview url`)
        this.tabLoading = false
        await this.setOfficePreview(format, directUrl, `${formatLabel} 预览`)
        return
      }
      if (directFormat === format && directUrl && directSourceMismatch) {
        console.warn(`[DocumentDetailPage] ${formatLabel} skip mismatched direct source=${directSourceUrl || directUrl}`)
      }

      // 对照安卓端 needRegenerateFormats：页面变化后跳过服务端缓存，直接走 typeset 重新转换
      if (this.needRegenerateFormats && (format === 'word' || format === 'excel') && this.pages.length > 0) {
        console.info(`[WORD_DEBUG] ${formatLabel} needRegenerateFormats=true, pages=${this.pages.length}, forcing typeset`)
        this.tabLoading = false
        const typesetOk = await this.convertImageViaTypeset(format, requestVersion)
        console.info(`[WORD_DEBUG] ${formatLabel} typeset result=${typesetOk}`)
        if (typesetOk || requestVersion !== this.previewRequestVersion) {
          return
        }
        console.warn(`[WORD_DEBUG] ${formatLabel} typeset failed despite needRegenerate, falling through to server flow`)
        // typeset 失败，清除标志让 fallback 流程能使用服务端缓存
      }

      const formatsData = await documentFormatsService.getDocumentFormats(this.documentId, false)
      if (requestVersion !== this.previewRequestVersion) {
        return
      }

      this.tabLoading = false
      this.latestFormats = formatsData
      this.applyFormatsPages(formatsData)

      const targetFormat = documentFormatsService.getFormatInfo(formatsData, format)
      console.info(
        `[DocumentDetailPage] ${formatLabel} initial status=${targetFormat?.status || '-'}, hasUrl=${targetFormat?.url ? 'Y' : 'N'}`
      )
      if (!this.needRegenerateFormats && this.canPreviewOfficeFormat(format, targetFormat)) {
        console.info(`[DocumentDetailPage] ${formatLabel} initial formats ready`)
        await this.setOfficePreview(format, targetFormat?.url || '', `${formatLabel} 预览`)
        return
      }

      // 有图片 pages 的文档（图片类文档或已通过 ensureDocumentPages 生成 pages 的 Word/Excel/PDF 文档），
      // 服务端 export 不一定可用，直接走排版转换 本地转换
      if ((format === 'word' || format === 'excel') && this.pages.length > 0) {
        console.info(`[DocumentDetailPage] ${formatLabel} has pages, skip export, use typeset directly`)
        this.tabLoading = false
        const typesetOk = await this.convertImageViaTypeset(format, requestVersion)
        if (typesetOk || requestVersion !== this.previewRequestVersion) {
          return
        }
        // typeset 也失败，继续走 export 流程作为最后的尝试
      }

      // 非图片类文档（Word/Excel/PDF attachment）没有可渲染的图片 pages，export 接口需要 pages
      // 先通过 ensureDocumentPages 生成图片 pages（PDF→图片→上传→addPage），然后走 typeset 转换
      if (!this.isImageBasedDocument() && !this.hasRenderableImagePages()) {
        console.info(`[DocumentDetailPage] ${formatLabel} non-image doc without pages, generating pages first...`)
        const hasPages = await this.ensureDocumentPages(requestVersion)
        if (requestVersion !== this.previewRequestVersion) {
          return
        }
        if (!hasPages) {
          this.tabLoading = false
          this.previewMode = PreviewMode.EMPTY
          this.previewHint = `当前文档暂不支持${formatLabel}格式预览`
          return
        }
        // 有了 pages 后走 typeset 转换（和图片文档一样）
        if ((format === 'word' || format === 'excel') && this.pages.length > 0) {
          console.info(`[DocumentDetailPage] ${formatLabel} pages generated, use typeset for conversion`)
          this.tabLoading = false
          const typesetOk = await this.convertImageViaTypeset(format, requestVersion)
          if (typesetOk || requestVersion !== this.previewRequestVersion) {
            return
          }
        }
        // typeset 失败，fallback 到 export 流程
      }

      this.tabLoading = true
      this.tabMessage = `正在生成${formatLabel}文件...`
      console.info(`[DocumentDetailPage] ${formatLabel} trigger export`)
      const exportedFormat = await documentFormatsService.exportDocument(this.documentId, format)
      console.info(
        `[DocumentDetailPage] ${formatLabel} export response serverFormat=${exportedFormat?.serverFormat || '-'}, ` +
        `status=${exportedFormat?.status || '-'}, ` +
        `hasUrl=${exportedFormat?.url ? 'Y' : 'N'}`
      )
      if (this.canPreviewOfficeFormat(format, exportedFormat)) {
        console.info(`[DocumentDetailPage] ${formatLabel} use export response url`)
        this.tabLoading = false
        await this.setOfficePreview(format, exportedFormat?.url || '', `${formatLabel} 预览`)
        return
      }
      const readyFormat = await documentFormatsService.waitForFormatReady(this.documentId, format)
      if (requestVersion !== this.previewRequestVersion) {
        return
      }

      this.tabLoading = false
      console.info(
        `[DocumentDetailPage] ${formatLabel} wait result serverFormat=${readyFormat?.serverFormat || '-'}, ` +
        `status=${readyFormat?.status || '-'}, hasUrl=${readyFormat?.url ? 'Y' : 'N'}`
      )
      if (this.canPreviewOfficeFormat(format, readyFormat)) {
        await this.setOfficePreview(format, readyFormat?.url || '', `${formatLabel} 预览`)
        return
      }

      // 服务端 export/formats 未产出对应格式，尝试排版转换 本地转换
      if ((format === 'word' || format === 'excel') && this.pages.length > 0) {
        console.info(`[DocumentDetailPage] ${formatLabel} fallback to typeset conversion`)
        const typesetOk = await this.convertImageViaTypeset(format, requestVersion)
        if (typesetOk || requestVersion !== this.previewRequestVersion) {
          return
        }
      }

      this.previewMode = PreviewMode.EMPTY
      this.previewHint = `${formatLabel} 正在生成中，请稍后重试`
    } catch (err) {
      if (requestVersion !== this.previewRequestVersion) {
        return
      }

      // 异常时也尝试排版转换 兜底
      if ((format === 'word' || format === 'excel') && this.pages.length > 0) {
        console.info(`[DocumentDetailPage] ${formatLabel} error fallback to typeset`)
        const typesetOk = await this.convertImageViaTypeset(format, requestVersion)
        if (typesetOk || requestVersion !== this.previewRequestVersion) {
          return
        }
      }

      const errorMessage = this.stringifyError(err)
      console.error(`[DocumentDetailPage] loadOfficePreview failed: ${errorMessage}`)
      this.tabLoading = false
      this.previewMode = PreviewMode.EMPTY
      this.tabError = errorMessage || `${formatLabel} 预览加载失败`
    }
  }

  private async setWebPreview(url: string, title: string, hint: string): Promise<void> {
    const resolvedUrl = this.resolveDisplayPath(await this.resolveRawPath(url))
    this.previewMode = PreviewMode.WEB
    this.previewTitle = title
    this.previewDescription = this.buildPreviewDescription('PDF')
    this.previewHint = hint
    this.previewOpenLabel = '打开原文件'
    this.previewOpenUrl = resolvedUrl
    this.currentWebUrl = resolvedUrl
    this.webLoadFailed = false
  }

  private async setOfficePreview(format: DocumentFormatType, url: string, title: string): Promise<void> {
    const resolvedUrl = await this.resolveRawPath(url)
    if (format === 'excel') {
      try {
        const localPath = await this.resolveOfficeToLocalPath(format, resolvedUrl)
        if (localPath) {
          console.info(`[DocumentDetailPage] Excel use local viewer path=${localPath}`)
          await this.setLocalExcelPreview(localPath, title)
          return
        }
      } catch (err) {
        console.warn(`[DocumentDetailPage] Excel local viewer fallback err=${this.stringifyError(err)}`)
      }
    }

    // Word 优先尝试原生分页预览
    if (format === 'word' && this.getRemoteDocId()) {
      try {
        console.info('[DocumentDetailPage] Word: try native paginated preview')
        const doc = await wordPaginatedService.fetchDocument(this.documentId)
        this.wordDocument = doc
        this.wordDocVersion++
        this.docCurrentPage = 1
        this.docTotalPages = doc.pages.length
        this.previewMode = PreviewMode.WORD_NATIVE
        console.info(`[DocumentDetailPage] Word: native preview ready, pages=${doc.pages.length}`)
        return
      } catch (err) {
        console.warn(`[DocumentDetailPage] Word: native preview failed, fallback to Office Online: ${this.stringifyError(err)}`)
      }
    }

    const viewerUrl = this.buildOfficePreviewUrl(resolvedUrl)
    if (viewerUrl) {
      this.previewMode = PreviewMode.WEB
      this.previewTitle = title
      this.previewDescription = this.buildPreviewDescription(this.getFormatDisplayName(format))
      this.previewHint = ''
      this.previewOpenLabel = format === 'word' ? '打开 Word 原文件' : '打开 Excel 原文件'
      this.previewOpenUrl = this.resolveDisplayPath(resolvedUrl)
      this.currentWebUrl = viewerUrl
      this.webLoadFailed = false
      return
    }

    console.warn(`[DocumentDetailPage] ${this.getFormatDisplayName(format)} office preview unavailable, fallback to file card`)
    await this.setFileCardPreview(format, `${this.getFormatDisplayName(format)} 只读预览`,
      this.buildPreviewDescription(this.getFormatDisplayName(format)), url)
  }

  private async setFileCardPreview(format: DocumentFormatType, title: string, description: string, url: string): Promise<void> {
    this.previewMode = PreviewMode.FILE_CARD
    this.previewTitle = title
    this.previewDescription = description
    this.previewHint = ''
    this.previewOpenLabel = format === 'word' ? '打开 Word 预览' : '打开 Excel 预览'
    this.previewOpenUrl = this.resolveDisplayPath(await this.resolveRawPath(url))
    this.currentWebUrl = ''
    this.webLoadFailed = false
  }

  private async setLocalPdfPreview(localPath: string, title: string): Promise<void> {
    const viewerUrl = this.buildLocalPdfViewerUrl(localPath)
    const shouldForceReload = this.forceNextPdfPreviewReload
    this.forceNextPdfPreviewReload = false
    this.excelBase64Data = ''
    this.wordPaginatedJson = ''
    this.wordDocument = null
    this.previewMode = PreviewMode.WEB
    this.previewTitle = title
    this.previewDescription = this.buildPreviewDescription('PDF')
    this.previewHint = ''
    this.previewOpenLabel = '单独打开'
    this.previewOpenUrl = viewerUrl
    this.switchWebPreviewUrl(viewerUrl, shouldForceReload ? 80 : 40)
  }

  private async setLocalExcelPreview(localPath: string, title: string): Promise<void> {
    // 读取本地文件转 base64，通过 onPageEnd 注入到 viewer（避免 fetch + onInterceptRequest 兼容性问题）
    const stat = fileIo.statSync(localPath)
    const file = fileIo.openSync(localPath, fileIo.OpenMode.READ_ONLY)
    try {
      const buffer = new ArrayBuffer(stat.size)
      fileIo.readSync(file.fd, buffer)
      const base64Helper = new util.Base64Helper()
      this.excelBase64Data = base64Helper.encodeToStringSync(new Uint8Array(buffer)).replace(/[\r\n\s]/g, '')
      console.info(`[DocumentDetailPage] setLocalExcelPreview: base64 ready, size=${stat.size}, base64Len=${this.excelBase64Data.length}`)
    } finally {
      fileIo.closeSync(file)
    }
    this.previewMode = PreviewMode.WEB
    this.previewTitle = title
    this.previewDescription = this.buildPreviewDescription('Excel')
    this.previewHint = ''
    this.previewOpenLabel = '单独打开'
    this.previewOpenUrl = ''
    this.localFileInterceptPath = ''
    this.wordPaginatedJson = ''
    this.wordDocument = null
    this.switchWebPreviewUrl(`resource://rawfile/excel_viewer.html?t=${Date.now()}`, 40)
  }

  private switchWebPreviewUrl(url: string, delayMs: number): void {
    this.webPreviewSwitchSerial += 1
    const switchSerial = this.webPreviewSwitchSerial
    const requestVersion = this.previewRequestVersion
    this.currentWebUrl = ''
    this.webLoadFailed = false
    setTimeout(() => {
      if (switchSerial !== this.webPreviewSwitchSerial || requestVersion !== this.previewRequestVersion) {
        return
      }
      this.currentWebUrl = url
      this.webLoadFailed = false
      console.info(`[DocumentDetailPage] Web预览已重建: url=${url.substring(0, 80)}`)
    }, delayMs)
  }

  private async tryLoadPdfToPreview(sourceUrl: string, requestVersion: number, sourceLabel: string): Promise<boolean> {
    if (!sourceUrl || requestVersion !== this.previewRequestVersion) {
      return false
    }

    try {
      this.tabLoading = true
      this.tabMessage = '正在准备 PDF 预览...'
      console.info(`[DocumentDetailPage] pdf localize start source=${sourceLabel}`)
      const localPath = await this.resolvePdfToLocalPath(sourceUrl, sourceLabel)
      if (requestVersion !== this.previewRequestVersion || !localPath) {
        return false
      }

      console.info(`[DocumentDetailPage] pdf localize success source=${sourceLabel}, path=${localPath}`)
      this.tabLoading = false
      await this.setLocalPdfPreview(localPath, 'PDF 预览')
      return true
    } catch (err) {
      this.tabLoading = false
      console.warn(`[DocumentDetailPage] pdf localize failed source=${sourceLabel}, err=${this.stringifyError(err)}`)
      return false
    }
  }

  private rememberPdfFormat(info: ConvertFormatInfo | FormatInfo): void {
    if (!this.latestFormats) {
      this.latestFormats = {
        documentId: this.documentId,
        pageCount: this.pages.length,
        pages: []
      }
    }
    this.latestFormats.pdfFormat = {
      format: 'pdf',
      status: info.status || 'success',
      url: info.url,
      fileSize: info.fileSize,
      mimeType: info.mimeType,
      serverFormat: info.serverFormat || 'pdf'
    }
  }

  private async resolvePdfToLocalPath(sourceUrl: string, sourceLabel: string): Promise<string> {
    if (!sourceUrl) {
      return ''
    }

    if (!(sourceUrl.startsWith('http://') || sourceUrl.startsWith('https://'))) {
      const localPath = this.normalizeLocalPath(sourceUrl)
      return this.isPdfCacheReady(localPath) ? localPath : ''
    }

    const targetPath = this.getCachedPdfFilePath()
    if (this.isPdfCacheReady(targetPath)) {
      return targetPath
    }

    const downloadUrl = await this.resolveBinaryDownloadUrl(sourceUrl)
    console.info(`[DocumentDetailPage] pdf download request source=${sourceLabel}, signed=${downloadUrl !== sourceUrl ? 'Y' : 'N'}`)
    const data = await this.downloadBinaryBytes(downloadUrl)
    if (!this.isPdfBinary(data)) {
      const responseText = this.decodeBinaryPreview(data)
      console.error(`[DocumentDetailPage] pdf download invalid source=${sourceLabel}, body=${responseText}`)
      throw new Error('下载到的文件不是有效 PDF')
    }

    this.writeBinaryToFile(targetPath, data)
    return targetPath
  }

  private async resolvePdfDownloadUrl(sourceUrl: string): Promise<string> {
    return this.resolveBinaryDownloadUrl(sourceUrl)
  }

  private async resolveBinaryDownloadUrl(sourceUrl: string): Promise<string> {
    const lowerUrl = sourceUrl.toLowerCase()
    if (!ossService.isPrivateOssUrl(sourceUrl)) {
      return sourceUrl
    }
    if ((lowerUrl.includes('ossaccesskeyid=') && lowerUrl.includes('signature=')) || lowerUrl.includes('x-oss-signature=')) {
      return sourceUrl
    }
    return await ossService.getAccessibleUrl(sourceUrl)
  }

  private async resolveOfficeToLocalPath(format: DocumentFormatType, sourceUrl: string): Promise<string> {
    if (!sourceUrl) {
      return ''
    }

    const extension = this.detectOfficeExtension(sourceUrl, format)
    if (!(sourceUrl.startsWith('http://') || sourceUrl.startsWith('https://'))) {
      const localPath = this.normalizeLocalPath(sourceUrl)
      return this.isOfficeCacheReady(localPath) ? localPath : ''
    }

    const targetPath = this.getCachedOfficeFilePath(format, extension)
    if (this.isOfficeCacheReady(targetPath)) {
      return targetPath
    }

    const downloadUrl = await this.resolveBinaryDownloadUrl(sourceUrl)
    console.info(
      `[DocumentDetailPage] ${this.getFormatDisplayName(format)} localize download signed=${downloadUrl !== sourceUrl ? 'Y' : 'N'}`
    )
    const data = await this.downloadBinaryBytes(downloadUrl)
    this.writeBinaryToFile(targetPath, data)
    return targetPath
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
      console.info(`[DocumentDetailPage] binary download status=${response.responseCode}, url=${url.substring(0, Math.min(url.length, 120))}`)
      if (response.responseCode < 200 || response.responseCode >= 300 || !(response.result instanceof ArrayBuffer)) {
        throw new Error(`下载失败: ${response.responseCode}`)
      }
      return response.result as ArrayBuffer
    } finally {
      httpRequest.destroy()
    }
  }

  private writeBinaryToFile(filePath: string, data: ArrayBuffer | Uint8Array): void {
    const parentDir = this.getParentDirectory(filePath) || this.getPdfCacheDir()
    this.ensureDirectory(parentDir)
    try {
      if (fileIo.accessSync(filePath)) {
        fileIo.unlinkSync(filePath)
      }
    } catch {
      // ignore
    }
    const file = fileIo.openSync(filePath, fileIo.OpenMode.CREATE | fileIo.OpenMode.READ_WRITE)
    try {
      fileIo.truncateSync(file.fd, 0)
      fileIo.writeSync(file.fd, this.toTightArrayBuffer(data))
    } finally {
      fileIo.closeSync(file)
    }
  }

  private toTightArrayBuffer(data: ArrayBuffer | Uint8Array): ArrayBuffer {
    if (data instanceof Uint8Array) {
      const sliced = data.buffer.slice(data.byteOffset, data.byteOffset + data.byteLength)
      return sliced as ArrayBuffer
    }
    return data
  }

  private isPdfBinary(data: ArrayBuffer): boolean {
    if (!data || data.byteLength < 5) {
      return false
    }
    const header = new Uint8Array(data, 0, 5)
    return header[0] === 0x25 && header[1] === 0x50 && header[2] === 0x44 && header[3] === 0x46 && header[4] === 0x2D
  }

  private decodeBinaryPreview(data: ArrayBuffer): string {
    try {
      const decoder = new util.TextDecoder()
      const text = decoder.decodeWithStream(new Uint8Array(data, 0, Math.min(512, data.byteLength)))
      return text.length > 400 ? `${text.substring(0, 400)}...(truncated)` : text
    } catch (err) {
      return `<decode failed: ${JSON.stringify(err)}>`
    }
  }

  private normalizeLocalPath(source: string): string {
    if (source.startsWith('file://')) {
      return new fileUri.FileUri(source).path
    }
    return source
  }

  private getPdfCacheDir(): string {
    return `${this.context.filesDir}/document_pdf_cache`
  }

  private getOfficeCacheDir(format: DocumentFormatType): string {
    return `${this.context.filesDir}/document_${format}_cache`
  }

  private getCachedPdfFilePath(): string {
    // 使用 document.pageCount（服务端稳定值）而非 this.pages.length（ensureDocumentPages 后会变化）
    const pageCount = this.document?.pageCount || this.pages.length || 0
    const version = this.document?.updatedAt || 0
    const hash = this.hashString(`${this.documentId}_${version}_${pageCount}_pdf_a4_v2`)
    return `${this.getPdfCacheDir()}/${hash}_${pageCount}.pdf`
  }

  private getCachedOfficeFilePath(format: DocumentFormatType, extension: string): string {
    // 使用 document.pageCount（服务端稳定值）而非 this.pages.length（ensureDocumentPages 后会变化）
    const pageCount = this.document?.pageCount || this.pages.length || 0
    const version = this.document?.updatedAt || 0
    const hash = this.hashString(`${this.documentId}_${version}_${pageCount}_${format}_${extension}`)
    return `${this.getOfficeCacheDir(format)}/${hash}_${pageCount}.${extension}`
  }

  private isPdfCacheReady(filePath: string): boolean {
    if (!filePath) {
      return false
    }
    try {
      const stat = fileIo.statSync(filePath)
      return stat.size > 512
    } catch {
      return false
    }
  }

  private isOfficeCacheReady(filePath: string): boolean {
    if (!filePath) {
      return false
    }
    try {
      const stat = fileIo.statSync(filePath)
      return stat.size > 32
    } catch {
      return false
    }
  }

  private buildLocalPdfViewerUrl(localPath: string): string {
    this.localFileInterceptPath = localPath
    return `resource://rawfile/pdfjs_viewer.html?file=__INJECT__&page=${this.currentPageIndex + 1}&t=${Date.now()}`
  }

  private buildLocalExcelViewerUrl(localPath: string): string {
    this.localFileInterceptPath = localPath
    const localFileUrl = 'https://local-file.internal/document.xlsx'
    return `resource://rawfile/excel_viewer.html?file=${encodeURIComponent(localFileUrl)}&t=${Date.now()}`
  }

  private buildWordViewerUrl(): string {
    return `resource://rawfile/word_viewer.html?t=${Date.now()}`
  }

  private getRemoteDocId(): string {
    if (!DocumentService.isCloudDocumentId(this.documentId)) {
      return ''
    }
    const remoteId = DocumentService.getRemoteId(this.documentId)
    return remoteId ? String(remoteId) : ''
  }

  private async fetchWordPaginatedDocument(): Promise<string> {
    const remoteId = this.getRemoteDocId()
    if (!remoteId) {
      throw new Error('非云端文档，无法获取 Word 分页数据')
    }

    // 1. 尝试直接获取已解析的分页数据
    try {
      const getResponse = await httpClient.get<Object>(`/documents/${remoteId}/word/paginated`)
      const getData = getResponse.data as Record<string, Object>
      const getDoc = getData['document'] as Record<string, Object> | undefined
      if (getDoc && getDoc['pages']) {
        const jsonStr = JSON.stringify(getDoc)
        console.info(`[DocumentDetailPage] word paginated GET ok, jsonLen=${jsonStr.length}`)
        return jsonStr
      }
    } catch (err) {
      console.warn(`[DocumentDetailPage] word paginated GET failed: ${this.stringifyError(err)}`)
    }

    // 2. 触发解析
    try {
      const parseResponse = await httpClient.post<Object>(`/documents/${remoteId}/word/paginated/parse`)
      const parseData = parseResponse.data as Record<string, Object>
      const parseDoc = parseData['document'] as Record<string, Object> | undefined
      if (parseDoc && parseDoc['pages']) {
        const jsonStr = JSON.stringify(parseDoc)
        console.info(`[DocumentDetailPage] word paginated PARSE ok, jsonLen=${jsonStr.length}`)
        return jsonStr
      }
    } catch (err) {
      console.warn(`[DocumentDetailPage] word paginated PARSE failed: ${this.stringifyError(err)}`)
    }

    // 3. 等待后重试获取
    await new Promise<void>((resolve: () => void) => setTimeout(resolve, 800))
    const retryResponse = await httpClient.get<Object>(`/documents/${remoteId}/word/paginated`)
    const retryData = retryResponse.data as Record<string, Object>
    const retryDoc = retryData['document'] as Record<string, Object> | undefined
    if (retryDoc && retryDoc['pages']) {
      const jsonStr = JSON.stringify(retryDoc)
      console.info(`[DocumentDetailPage] word paginated retry GET ok, jsonLen=${jsonStr.length}`)
      return jsonStr
    }

    throw new Error('Word 分页数据获取失败')
  }

  private async loadWordPaginatedPreview(requestVersion: number): Promise<boolean> {
    if (!this.isCloudDocument() || !this.getRemoteDocId()) {
      return false
    }

    // 对照安卓端 needRegenerateFormats：页面变化后跳过服务端旧缓存，强制走 typeset 重新转换
    if (this.needRegenerateFormats) {
      console.info('[DocumentDetailPage] loadWordPaginatedPreview: needRegenerateFormats=true, skip server cache')
      return false
    }

    const docFormat = this.getDocumentFormat()
    if (docFormat !== 'word') {
      // 非 word 类型文档（如图片类），先检查服务端是否已有 Word 格式（之前 typeset 上传过）
      try {
        const formatsData = await documentFormatsService.getDocumentFormats(this.documentId, false)
        if (requestVersion !== this.previewRequestVersion) {
          return false
        }
        this.latestFormats = formatsData
        this.applyFormatsPages(formatsData)
        const wordFormat = documentFormatsService.getFormatInfo(formatsData, 'word')
        if (!wordFormat || !documentFormatsService.isReady(wordFormat) || !wordFormat.url) {
          return false // 服务端没有 Word 格式，跳过分页预览
        }
        console.info('[DocumentDetailPage] image doc has server word format, try paginated preview')
      } catch (err) {
        console.warn(`[DocumentDetailPage] word paginated check formats failed: ${this.stringifyError(err)}`)
        return false
      }
    }

    try {
      this.tabLoading = true
      this.tabMessage = '正在加载 Word 文档...'

      const doc = await wordPaginatedService.fetchDocument(this.documentId)
      if (requestVersion !== this.previewRequestVersion) {
        return false
      }

      this.wordDocument = doc
      this.wordDocVersion++
      this.docCurrentPage = 1
      this.docTotalPages = doc.pages.length
      this.previewMode = PreviewMode.WORD_NATIVE
      this.tabLoading = false
      console.info(`[WORD_DEBUG] loadWordPaginatedPreview: wordDocPages=${doc.pages.length}, blocks=${doc.blockOrder.length}`)
      doc.pages.forEach((page, i) => {
        console.info(`[WORD_DEBUG] loadWordPaginatedPreview page[${i}]: blockIds=${JSON.stringify(page.blockIds)}`)
      })
      return true
    } catch (err) {
      console.warn(`[DocumentDetailPage] word paginated preview failed: ${this.stringifyError(err)}`)
      this.tabLoading = false
      return false
    }
  }

  private injectExcelData(): void {
    let base64Str = this.excelBase64Data
    if (!base64Str) {
      return
    }
    try {
      // 移除 base64 中可能的换行符和空格（Base64Helper 可能插入 MIME 折行）
      base64Str = base64Str.replace(/[\r\n\s]/g, '')
      console.info(`[DocumentDetailPage] injecting excel data, base64Len=${base64Str.length}`)

      // 对大文件分块注入，避免单次 runJavaScript 字符串过长导致截断
      const CHUNK_SIZE = 512 * 1024 // 512KB per chunk
      if (base64Str.length <= CHUNK_SIZE) {
        this.webController.runJavaScript(
          `try { window.loadExcelFromBase64('${base64Str}'); } catch(e) { console.error('[ExcelViewer] inject error: ' + e.message); }`
        )
      } else {
        // 先在 JS 侧创建拼接变量
        this.webController.runJavaScript(`window._excelChunks = '';`)
        let offset = 0
        while (offset < base64Str.length) {
          const chunk = base64Str.substring(offset, offset + CHUNK_SIZE)
          this.webController.runJavaScript(`window._excelChunks += '${chunk}';`)
          offset += CHUNK_SIZE
        }
        this.webController.runJavaScript(
          `try { window.loadExcelFromBase64(window._excelChunks); window._excelChunks = ''; } catch(e) { console.error('[ExcelViewer] inject error: ' + e.message); }`
        )
      }
    } catch (err) {
      console.error(`[DocumentDetailPage] inject excel data failed: ${this.stringifyError(err)}`)
    }
  }

  private injectWordPaginatedData(): void {
    const jsonStr = this.wordPaginatedJson
    if (!jsonStr) {
      return
    }
    try {
      // 转 base64 避免 JSON 中的特殊字符破坏 JS 字符串
      const encoder = new util.TextEncoder()
      const encoded = encoder.encodeInto(jsonStr)
      const base64Helper = new util.Base64Helper()
      const base64String = base64Helper.encodeToStringSync(encoded)
      console.info(`[DocumentDetailPage] injecting word data, jsonLen=${jsonStr.length}, base64Len=${base64String.length}`)
      this.webController.runJavaScript(
        `try { var _b = atob('${base64String}'); var _a = new Uint8Array(_b.length); for(var _i=0;_i<_b.length;_i++) _a[_i]=_b.charCodeAt(_i); var _d = new TextDecoder('utf-8').decode(_a); window.loadWordDocument(_d); } catch(e) { document.getElementById('error').textContent = e.message; document.getElementById('error').style.display = 'flex'; document.getElementById('loading').style.display = 'none'; }`
      )
    } catch (err) {
      console.error(`[DocumentDetailPage] inject word data failed: ${this.stringifyError(err)}`)
    }
  }

  /**
   * 通过排版转换 API 将图片转换为 Excel/Word 并本地预览
   * 多页文档：逐页调用 API 后通过服务端合并
   */
  private async convertImageViaTypeset(format: 'excel' | 'word', requestVersion: number): Promise<boolean> {
    if (!this.pages.length) {
      console.warn('[typeset] no pages available')
      return false
    }

    try {
      this.tabLoading = true
      const formatLabel = format === 'excel' ? 'Excel' : 'Word'
      this.tabMessage = `正在转换为 ${formatLabel}...`

      console.info(`[WORD_DEBUG] convertImageViaTypeset start: format=${format}, totalPages=${this.pages.length}`)

      const base64Helper = new util.Base64Helper()
      const ext = format === 'excel' ? 'xlsx' : 'docx'
      const mimeType = format === 'excel'
        ? 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'
        : 'application/vnd.openxmlformats-officedocument.wordprocessingml.document'
      const cacheDir = this.getOfficeCacheDir(format)
      this.ensureDirectory(cacheDir)

      // 逐页转换
      const pageBuffers: ArrayBuffer[] = []
      for (let i = 0; i < this.pages.length; i++) {
        const page = this.pages[i]
        console.info(`[WORD_DEBUG] converting page ${i + 1}/${this.pages.length}: rawImagePath=${page.rawImagePath?.substring(0, 80)}`)
        this.tabMessage = this.pages.length > 1
          ? `正在转换第 ${i + 1}/${this.pages.length} 页为 ${formatLabel}...`
          : `正在转换为 ${formatLabel}...`

        const imageUrl = await this.resolveRawPath(page.rawImagePath)
        if (!imageUrl) {
          console.warn(`[typeset] page ${i}: resolveRawPath returned empty, skip`)
          continue
        }

        const resolvedUrl = imageUrl.startsWith('http')
          ? await this.resolveBinaryDownloadUrl(imageUrl)
          : imageUrl
        let imageData: ArrayBuffer
        if (resolvedUrl.startsWith('http')) {
          imageData = await this.downloadBinaryBytes(resolvedUrl)
        } else {
          const localFilePath = this.normalizeLocalPath(resolvedUrl)
          const stat = fileIo.statSync(localFilePath)
          const file = fileIo.openSync(localFilePath, fileIo.OpenMode.READ_ONLY)
          try {
            imageData = new ArrayBuffer(stat.size)
            fileIo.readSync(file.fd, imageData)
          } finally {
            fileIo.closeSync(file)
          }
        }

        if (requestVersion !== this.previewRequestVersion) {
          return false
        }

        const base64Data = base64Helper.encodeToStringSync(new Uint8Array(imageData))
        console.info(`[WORD_DEBUG] page ${i + 1}: base64 length=${base64Data.length}`)

        let fileBuffer: ArrayBuffer
        if (format === 'excel') {
          fileBuffer = await cloudScanService.convertImageToExcel(base64Data)
        } else {
          fileBuffer = await cloudScanService.convertImageToWord(base64Data)
        }
        console.info(`[WORD_DEBUG] page ${i + 1}: converted, fileBuffer size=${fileBuffer.byteLength}`)

        if (requestVersion !== this.previewRequestVersion) {
          return false
        }

        pageBuffers.push(fileBuffer)
      }

      if (pageBuffers.length === 0) {
        console.warn('[typeset] no pages converted successfully')
        return false
      }

      if (pageBuffers.length === 0) {
        console.warn('[typeset] no pages converted successfully')
        return false
      }

      // 单页直接使用；多页通过服务端合并
      let finalBuffer: ArrayBuffer
      const finalLocalPath = `${cacheDir}/typeset_${this.documentId.replace(/[^a-zA-Z0-9_]/g, '_')}.${ext}`

      if (pageBuffers.length === 1) {
        finalBuffer = pageBuffers[0]
        this.writeBinaryToFile(finalLocalPath, finalBuffer)
        console.info(`[WORD_DEBUG] single page, saved to ${finalLocalPath}`)
      } else {
        // 多页合并：上传每页到 OSS → 调用服务端合并 API → 下载合并结果
        this.tabMessage = `正在合并 ${pageBuffers.length} 页 ${formatLabel}...`
        console.info(`[WORD_DEBUG] merging ${pageBuffers.length} pages via server API`)

        const ossUrls: string[] = []
        for (let i = 0; i < pageBuffers.length; i++) {
          const pagePath = `${cacheDir}/typeset_page${i}_${this.documentId.replace(/[^a-zA-Z0-9_]/g, '_')}.${ext}`
          this.writeBinaryToFile(pagePath, pageBuffers[i])
          console.info(`[WORD_DEBUG] uploading page ${i + 1} to OSS, size=${pageBuffers[i].byteLength}`)
          const ossUrl = await ossService.uploadFile(pagePath, mimeType)
          ossUrls.push(ossUrl)
          console.info(`[WORD_DEBUG] page ${i + 1} uploaded: ${ossUrl.substring(0, 80)}`)

          if (requestVersion !== this.previewRequestVersion) {
            return false
          }
        }

        // 调用服务端合并 API
        const remoteId = this.getRemoteDocId()
        const docIdNum = remoteId ? parseInt(remoteId) : undefined
        let mergedUrl: string
        if (format === 'excel') {
          mergedUrl = await documentConvertService.mergeExcelFiles(ossUrls, docIdNum)
        } else {
          mergedUrl = await documentConvertService.mergeWordFiles(ossUrls, docIdNum)
        }
        console.info(`[WORD_DEBUG] merged file url: ${mergedUrl.substring(0, 80)}`)

        if (requestVersion !== this.previewRequestVersion) {
          return false
        }

        // 下载合并后的文件
        this.tabMessage = `正在加载合并后的 ${formatLabel}...`
        const mergedDownloadUrl = mergedUrl.startsWith('http')
          ? await this.resolveBinaryDownloadUrl(mergedUrl)
          : mergedUrl
        finalBuffer = await this.downloadBinaryBytes(mergedDownloadUrl)
        this.writeBinaryToFile(finalLocalPath, finalBuffer)
        console.info(`[WORD_DEBUG] merged file downloaded and saved, size=${finalBuffer.byteLength}`)

        if (requestVersion !== this.previewRequestVersion) {
          return false
        }
      }

      console.info(`[DocumentDetailPage] typeset: ${format} file size=${finalBuffer.byteLength}, pages=${pageBuffers.length}`)

      // 使用本地 viewer 预览
      if (format === 'excel') {
        this.tabLoading = false
        const fileBase64 = base64Helper.encodeToStringSync(new Uint8Array(finalBuffer))
        this.excelBase64Data = fileBase64
        console.info(`[DocumentDetailPage] typeset: excel base64 ready, len=${fileBase64.length}`)
        this.previewMode = PreviewMode.WEB
        this.previewTitle = 'Excel 预览'
        this.previewDescription = this.buildPreviewDescription('Excel')
        this.previewHint = ''
        this.previewOpenLabel = '单独打开'
        this.previewOpenUrl = ''
        this.currentWebUrl = `resource://rawfile/excel_viewer.html?t=${Date.now()}`
        this.webLoadFailed = false
        console.info(`[DocumentDetailPage] typeset: excel viewer url set, previewMode=WEB`)
        this.uploadTypesetResultToCloud(finalLocalPath, format, ext, finalBuffer.byteLength)
      } else {
        // Word: 上传到服务端 → 强制重新解析 → 获取分页数据 → 使用原生组件显示
        const wordDisplayed = await this.uploadAndDisplayWord(finalLocalPath, ext, finalBuffer.byteLength, requestVersion)
        if (!wordDisplayed && requestVersion === this.previewRequestVersion) {
          this.tabLoading = false
          console.warn('[DocumentDetailPage] typeset: word upload+parse failed, fallback to office preview')
          await this.setOfficePreview('word', finalLocalPath, 'Word 预览')
          this.uploadTypesetResultToCloud(finalLocalPath, format, ext, finalBuffer.byteLength)
        }
      }
      return true
    } catch (err) {
      console.error(`[typeset] ${format} failed: ${this.stringifyError(err)}`)
      this.tabLoading = false
      return false
    }
  }

  /**
   * 客户端合并多个 WordPaginatedDocument
   * 将每个文档的 blocks/pages/images 合并到一个文档中，block ID 添加前缀避免冲突
   */
  private mergeWordPaginatedDocuments(docs: WordPaginatedDocument[]): WordPaginatedDocument {
    if (docs.length === 0) {
      throw new Error('No documents to merge')
    }
    if (docs.length === 1) {
      return docs[0]
    }

    const mergedBlocks = new Map<string, WordBlock>()
    const mergedBlockOrder: string[] = []
    const mergedPages: WordPaginatedPage[] = []
    const mergedImages = new Map<string, WordPaginatedImage>()
    let pageIndex = 0

    for (let docIdx = 0; docIdx < docs.length; docIdx++) {
      const doc = docs[docIdx]
      const prefix = docIdx === 0 ? '' : `d${docIdx}_`

      // 复制 blocks，添加前缀
      doc.blocks.forEach((block: WordBlock, blockId: string) => {
        const newId = `${prefix}${blockId}`
        mergedBlocks.set(newId, block)
        mergedBlockOrder.push(newId)
      })

      // 复制 pages，更新 blockIds 和 pageIndex
      for (const page of doc.pages) {
        const newBlockIds = page.blockIds.map((id: string) => `${prefix}${id}`)
        mergedPages.push({
          pageIndex: pageIndex++,
          blockIds: newBlockIds
        } as WordPaginatedPage)
      }

      // 复制 images，添加前缀
      doc.images.forEach((img: WordPaginatedImage, imgId: string) => {
        const newImgId = `${prefix}${imgId}`
        mergedImages.set(newImgId, img)
      })
    }

    return new WordPaginatedDocument(
      docs[0].meta,
      mergedPages,
      mergedBlocks,
      mergedBlockOrder,
      mergedImages
    )
  }

  /**
   * 将 typeset 转换结果上传 OSS 并同步到服务端（后台执行，不阻塞预览）
   * 下次打开文档时 getDocumentFormats 即可直接拿到 URL，避免重复调用付费接口
   */
  private uploadTypesetResultToCloud(localPath: string, format: 'excel' | 'word', ext: string, fileSize: number): void {
    const mimeType = ext === 'xlsx'
      ? 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'
      : 'application/vnd.openxmlformats-officedocument.wordprocessingml.document'
    const docId = this.documentId

    const doUpload = async () => {
      try {
        // 1. 上传到 OSS
        const ossUrl = await ossService.uploadFile(localPath, mimeType)
        console.info(`[DocumentDetailPage] typeset upload: ${format} uploaded to OSS, url=${ossUrl.substring(0, 80)}`)

        // 2. 同步到服务端
        await documentFormatsService.syncUploadedFormat(docId, format, ossUrl, fileSize, mimeType)
        console.info(`[DocumentDetailPage] typeset upload: ${format} synced to server`)
      } catch (err) {
        console.warn(`[DocumentDetailPage] typeset upload: ${format} failed (non-blocking): ${this.stringifyError(err)}`)
      }
    }
    doUpload()
  }

  private uploadEditedPdfToCloud(localPath: string): void {
    if (!this.isCloudDocument() || localPath.length === 0) {
      return
    }
    const normalizedPath = this.normalizeLocalPath(localPath)
    if (normalizedPath.length === 0 || normalizedPath.startsWith('http://') || normalizedPath.startsWith('https://')) {
      return
    }
    let fileSize = 0
    try {
      const stat = fileIo.statSync(normalizedPath)
      fileSize = stat.size
      if (fileSize <= 512) {
        console.warn(`[DocumentDetailPage] PDF编辑结果过小，跳过云端同步: path=${normalizedPath}, size=${fileSize}`)
        return
      }
    } catch (err) {
      console.warn(`[DocumentDetailPage] PDF编辑结果读取失败，跳过云端同步: ${this.stringifyError(err)}`)
      return
    }
    void this.uploadEditedPdfToCloudAsync(normalizedPath, fileSize)
  }

  private async uploadEditedPdfToCloudAsync(localPath: string, fileSize: number): Promise<void> {
    try {
      const mimeType = 'application/pdf'
      const ossUrl = await ossService.uploadFile(localPath, mimeType)
      await documentFormatsService.deleteServerFormat(this.documentId, 'pdf')
      await documentFormatsService.syncUploadedFormat(this.documentId, 'pdf', ossUrl, fileSize, mimeType)
      console.info(`[DocumentDetailPage] PDF编辑结果已同步到云端: size=${fileSize}, url=${ossUrl.substring(0, 80)}`)
    } catch (err) {
      console.warn(`[DocumentDetailPage] PDF编辑结果云端同步失败: ${this.stringifyError(err)}`)
    }
  }

  /**
   * 将 typeset 生成的 Word 文件上传到服务端，触发解析，获取分页数据后使用原生组件显示
   * 返回 true 表示成功显示，false 表示需要兜底
   */
  private async uploadAndDisplayWord(localPath: string, ext: string, fileSize: number, requestVersion: number): Promise<boolean> {
    const remoteId = this.getRemoteDocId()
    if (!remoteId) {
      console.warn('[DocumentDetailPage] uploadAndDisplayWord: no remote doc id')
      return false
    }

    try {
      this.tabMessage = '正在上传 Word 文件...'
      const mimeType = 'application/vnd.openxmlformats-officedocument.wordprocessingml.document'

      // 1. 上传到 OSS
      const ossUrl = await ossService.uploadFile(localPath, mimeType)
      console.info(`[DocumentDetailPage] uploadAndDisplayWord: uploaded to OSS, url=${ossUrl.substring(0, 80)}`)
      if (requestVersion !== this.previewRequestVersion) {
        return false
      }

      // 2. 同步到服务端
      await documentFormatsService.syncUploadedFormat(this.documentId, 'word', ossUrl, fileSize, mimeType)
      console.info('[DocumentDetailPage] uploadAndDisplayWord: synced to server')
      if (requestVersion !== this.previewRequestVersion) {
        return false
      }

      // 3. 强制触发服务端重新解析（刚上传了新文件，跳过 GET 缓存）
      this.tabMessage = '正在解析 Word 文档...'
      const doc = await wordPaginatedService.fetchDocument(this.documentId, true)
      if (requestVersion !== this.previewRequestVersion) {
        return false
      }

      // 4. 使用原生组件显示
      this.wordDocument = doc
      this.wordDocVersion++
      this.docCurrentPage = 1
      this.docTotalPages = doc.pages.length
      this.previewMode = PreviewMode.WORD_NATIVE
      this.tabLoading = false
      console.info(`[WORD_DEBUG] uploadAndDisplayWord: native preview ready, wordDocPages=${doc.pages.length}, blocks=${doc.blockOrder.length}`)
      doc.pages.forEach((page, i) => {
        console.info(`[WORD_DEBUG] uploadAndDisplayWord page[${i}]: blockIds=${JSON.stringify(page.blockIds)}`)
      })
      return true
    } catch (err) {
      console.warn(`[DocumentDetailPage] uploadAndDisplayWord failed: ${this.stringifyError(err)}`)
      return false
    }
  }

  private interceptLocalFile(filePath: string, requestUrl: string): WebResourceResponse | null {
    try {
      const stat = fileIo.statSync(filePath)
      const file = fileIo.openSync(filePath, fileIo.OpenMode.READ_ONLY)
      try {
        const buffer = new ArrayBuffer(stat.size)
        fileIo.readSync(file.fd, buffer)
        let mimeType = 'application/octet-stream'
        if (requestUrl.endsWith('.pdf')) {
          mimeType = 'application/pdf'
        } else if (requestUrl.endsWith('.xlsx')) {
          mimeType = 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'
        } else if (requestUrl.endsWith('.docx')) {
          mimeType = 'application/vnd.openxmlformats-officedocument.wordprocessingml.document'
        }
        const response = new WebResourceResponse()
        response.setResponseCode(200)
        response.setReasonMessage('OK')
        response.setResponseMimeType(mimeType)
        response.setResponseHeader([
          { headerKey: 'Access-Control-Allow-Origin', headerValue: '*' },
          { headerKey: 'Access-Control-Allow-Methods', headerValue: 'GET' },
          { headerKey: 'Content-Length', headerValue: String(stat.size) }
        ])
        response.setResponseData(buffer)
        console.info(`[DocumentDetailPage] intercept local file ok size=${stat.size}, mime=${mimeType}, path=${filePath}`)
        return response
      } finally {
        fileIo.closeSync(file)
      }
    } catch (err) {
      console.error(`[DocumentDetailPage] intercept local file failed: ${this.stringifyError(err)}`)
      return null
    }
  }

  private injectLocalPdfData(): void {
    const filePath = this.localFileInterceptPath
    if (!filePath) {
      return
    }
    try {
      const stat = fileIo.statSync(filePath)
      const file = fileIo.openSync(filePath, fileIo.OpenMode.READ_ONLY)
      try {
        const buffer = new ArrayBuffer(stat.size)
        fileIo.readSync(file.fd, buffer)
        const base64Helper = new util.Base64Helper()
        const base64String = base64Helper.encodeToStringSync(new Uint8Array(buffer))
        console.info(`[WORD_DEBUG] injecting PDF data, file=${filePath}, fileSize=${stat.size}, base64Len=${base64String.length}`)
        this.webController.runJavaScript(`window.loadPdfFromBase64('${base64String}')`)
      } finally {
        fileIo.closeSync(file)
      }
    } catch (err) {
      console.error(`[DocumentDetailPage] inject PDF data failed: ${this.stringifyError(err)}`)
    }
  }

  private sleep(ms: number): Promise<void> {
    return new Promise<void>((resolve: () => void) => {
      setTimeout(() => resolve(), ms)
    })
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

  private getParentDirectory(path: string): string {
    const lastSlashIndex = path.lastIndexOf('/')
    if (lastSlashIndex <= 0) {
      return ''
    }
    return path.substring(0, lastSlashIndex)
  }

  private hashString(value: string): number {
    let hash = 0
    for (let index = 0; index < value.length; index++) {
      hash = ((hash << 5) - hash) + value.charCodeAt(index)
      hash |= 0
    }
    return Math.abs(hash)
  }

  private stringifyError(err: Object | null | undefined): string {
    if (!err) {
      return ''
    }
    if (err instanceof Error) {
      return err.message
    }

    const record = RemoteDataHelper.asRecord(err)
    const message = RemoteDataHelper.readString(record, ['message', 'error', 'description', 'details'])
    if (message) {
      return message
    }

    const stack = RemoteDataHelper.readString(record, ['stack'])
    if (stack) {
      const lines: string[] = stack.split('\n')
      const firstLine: string = lines.length > 0 ? lines[0].trim() : ''
      if (firstLine) {
        return firstLine
      }
    }

    const code = RemoteDataHelper.readString(record, ['code'])
    if (code) {
      return `错误码: ${code}`
    }

    try {
      const text = JSON.stringify(err)
      return text && text !== '{}' ? text : String(err)
    } catch {
      return String(err)
    }
  }

  private buildPreviewErrorMessage(errorMessage: string, fallback: string): string {
    const normalized = errorMessage.trim()
    if (!normalized) {
      return fallback
    }

    if (normalized.startsWith('服务端图片转PDF异常:') || normalized.startsWith('服务端PDF导出异常:')) {
      const prefix = normalized.startsWith('服务端PDF导出异常:') ? '服务端PDF导出异常:' : '服务端图片转PDF异常:'
      const detail = normalized.substring(prefix.length).trim()
      return detail ? `服务端转换失败：${this.shortenMessage(detail, 44)}` : fallback
    }

    if (normalized.includes('认证失败')) {
      return '服务端转换失败，请联系后端排查转换服务'
    }

    return this.shortenMessage(normalized, 44)
  }

  private shortenMessage(message: string, maxLength: number): string {
    if (!message || message.length <= maxLength) {
      return message
    }
    return `${message.substring(0, Math.max(0, maxLength - 3))}...`
  }

  private configurePreviewWebController(): void {
    if (this.previewWebConfigured) {
      return
    }
    this.previewWebConfigured = true
    console.info('[DocumentDetailPage] preview web controller ready')
  }

  private getDirectSourceUrl(): string {
    return this.document?.fileUrl || this.document?.previewUrl || ''
  }

  private async openOriginalPreview(): Promise<void> {
    const rawUrl = this.previewOpenUrl || this.currentWebUrl || (await this.getDirectPreviewUrl()) ||
      this.latestFormats?.originalFileUrl || ''
    if (!rawUrl) {
      ToastUtil.warning('当前没有可预览的文件地址')
      return
    }

    const resolvedUrl = this.resolveDisplayPath(await this.resolveRawPath(rawUrl))
    router.pushUrl({
      url: RouterPath.WEB_BROWSER,
      params: {
        title: this.document?.title || '文件预览',
        url: resolvedUrl
      }
    })
  }

  /**
   * 对齐安卓端 handleImageTabSelection：
   * 非图片类文档（Word/Excel/PDF）在图像 TAB 下，
   * 尝试使用已有的 PDF 格式在 WebView 中预览，否则提示用户切换到对应 TAB
   */
  /**
   * 对齐安卓端：确保文档拥有图片 pages（PDF→图片→上传→addPage）
   * 如果已有 pages 则直接返回 true
   * Word/Excel 文档：先获取/生成 PDF → PDF.js 渲染每页为 JPEG → 上传 OSS → addPage 到云端
   * 生成的 PDF 也会作为中间产物持久化到云端 formats
   */
  private pagesEnsured: boolean = false

  private async ensureDocumentPages(requestVersion: number): Promise<boolean> {
    if (this.pages.length > 0 && this.hasRenderableImagePages()) {
      return true
    }
    if (this.pagesEnsured) {
      return this.hasRenderableImagePages()
    }
    if (!this.isCloudDocument()) {
      return false
    }

    const docFormat = this.getDocumentFormat()
    const formatLabel = docFormat === 'word' ? 'Word' : docFormat === 'excel' ? 'Excel' : 'PDF'
    const remoteId = DocumentService.getRemoteId(this.documentId)
    if (!remoteId) {
      return false
    }

    try {
      this.tabLoading = true
      this.tabMessage = `正在将${formatLabel}转换为图片...`

      // 1. 获取 PDF URL（可能需要先 Word→PDF）
      const pdfUrl = await this.ensurePdfFormat(docFormat, requestVersion)
      if (!pdfUrl || requestVersion !== this.previewRequestVersion) {
        this.tabLoading = false
        return false
      }

      // 2. 下载 PDF 到本地
      this.tabMessage = '正在下载 PDF...'
      const localPdfPath = await this.resolvePdfToLocalPath(pdfUrl, 'ensurePages')
      if (!localPdfPath || requestVersion !== this.previewRequestVersion) {
        this.tabLoading = false
        return false
      }

      // 3. 使用 PDF.js WebView 渲染 PDF 并提取每页为 JPEG
      // 必须先关闭 tabLoading，否则 ContentArea 渲染 TabLoadingView 而非 Web 组件
      // 改用 convertingOverlay 遮罩显示进度，覆盖在 WebView 上方
      this.tabLoading = false
      this.convertingOverlay = true
      this.convertingMessage = '正在渲染页面图片...'
      const viewerUrl = this.buildLocalPdfViewerUrl(localPdfPath)

      // 设置 Promise 等待 onPageEnd + PDF.js 渲染完成
      const pdfReadyPromise = new Promise<void>((resolve: () => void) => {
        this.pdfPageEndResolve = resolve
      })
      this.currentWebUrl = viewerUrl
      this.previewMode = PreviewMode.WEB

      // 等待 WebView 加载 PDF（onPageEnd 注入 base64 后 resolve）
      await pdfReadyPromise
      if (requestVersion !== this.previewRequestVersion) {
        this.convertingOverlay = false
        return false
      }

      // 4. 获取页数
      const pageCountStr = await this.webController.runJavaScript('window.getPdfPageCount()')
      const pageCount = parseInt(pageCountStr) || 0
      console.info(`[DocumentDetailPage] ensurePages: PDF has ${pageCount} pages`)
      if (pageCount <= 0) {
        this.convertingOverlay = false
        return false
      }

      // 4.5. 仅 PDF 导入文档删除旧页面（页面指向 .pdf 文件，需要替换为图片）
      // Word/Excel 文档不删除旧页面，保留原始文件引用以确保对应 TAB 预览正常
      if (docFormat === 'pdf' && this.pages.length > 0 && !this.hasRenderableImagePages()) {
        this.convertingMessage = '正在清理旧页面...'
        for (const oldPage of this.pages) {
          if (oldPage.cloudId) {
            try {
              await cloudDocumentService.deletePage(remoteId, oldPage.cloudId.toString())
              console.info(`[ensurePages] deleted old PDF page cloudId=${oldPage.cloudId}`)
            } catch (delErr) {
              console.warn(`[ensurePages] delete old page failed cloudId=${oldPage.cloudId}: ${this.stringifyError(delErr)}`)
            }
          }
        }
      }

      // 5. 逐页渲染为 base64 JPEG → 保存本地
      // PDF 文档：上传 OSS + addPage 持久化到云端
      // Word/Excel 文档：仅本地生成，不修改云端数据（避免页数变化触发 invalidateFormatCaches 删除原始格式）
      const persistToCloud = docFormat === 'pdf'
      this.convertingMessage = `正在生成图片 (0/${pageCount})...`
      const pagesDir = `${this.context.cacheDir}/generated_pages_${remoteId}`
      this.ensureDirectory(pagesDir)

      const generatedPages: ResolvedPageItem[] = []

      for (let i = 1; i <= pageCount; i++) {
        if (requestVersion !== this.previewRequestVersion) {
          this.convertingOverlay = false
          return false
        }
        this.convertingMessage = `正在生成图片 (${i}/${pageCount})...`

        // 渲染单页为 base64 JPEG
        // runJavaScript 不会 await JS Promise，需要用全局变量 + 轮询方式
        console.info(`[ensurePages] rendering page ${i}...`)
        try {
          await this.webController.runJavaScript(
            `window._pageReady = false; window._pageResult = '';
             window.renderPageToBase64(${i}, 2.0, 0.9).then(function(r) {
               window._pageResult = r || ''; window._pageReady = true;
               console.log('[PDF_RENDER] page ${i} stored, len=' + (r ? r.length : 0));
             }).catch(function(e) {
               window._pageResult = ''; window._pageReady = true;
               console.error('[PDF_RENDER] page ${i} failed: ' + e.message);
             });`
          )
        } catch (jsErr) {
          console.error(`[ensurePages] runJavaScript trigger error page ${i}: ${this.stringifyError(jsErr)}`)
          continue
        }

        // 轮询等待 JS 渲染完成（最多 15 秒）
        let base64Jpeg: string = ''
        for (let poll = 0; poll < 30; poll++) {
          await this.sleep(500)
          const readyStr = await this.webController.runJavaScript('window._pageReady')
          if (readyStr === 'true') {
            base64Jpeg = await this.webController.runJavaScript('window._pageResult')
            break
          }
        }
        console.info(`[ensurePages] page ${i} result len=${base64Jpeg ? base64Jpeg.length : 0}, prefix=${base64Jpeg ? base64Jpeg.substring(0, 40) : 'NULL'}`)

        // runJavaScript 返回的字符串带引号，去掉
        if (base64Jpeg) {
          base64Jpeg = base64Jpeg.replace(/^"|"$/g, '')
        }
        if (!base64Jpeg || base64Jpeg.length < 100 || base64Jpeg === 'null') {
          console.warn(`[ensurePages] page ${i} render empty or too short`)
          continue
        }

        // 去掉首尾引号（runJavaScript 返回的是 JSON 字符串）
        const cleanBase64 = base64Jpeg.replace(/^"|"$/g, '')

        // 保存为本地 JPEG 文件
        const localImagePath = `${pagesDir}/page_${i}.jpg`
        const base64Helper = new util.Base64Helper()
        const imageBytes = base64Helper.decodeSync(cleanBase64)
        const imageFile = fileIo.openSync(localImagePath,
          fileIo.OpenMode.CREATE | fileIo.OpenMode.WRITE_ONLY | fileIo.OpenMode.TRUNC)
        fileIo.writeSync(imageFile.fd, imageBytes.buffer)
        fileIo.closeSync(imageFile)

        if (persistToCloud) {
          // 上传到 OSS
          const uploaded = await uploadService.uploadFile({
            uri: localImagePath,
            mimeType: 'image/jpeg'
          })

          // 添加到云端文档
          await cloudDocumentService.addPage(remoteId, {
            url: uploaded.url,
            processedUrl: uploaded.url,
            thumbnailUrl: uploaded.url,
            fileSize: uploaded.fileSize,
            mimeType: 'image/jpeg',
            width: uploaded.width,
            height: uploaded.height
          }, i)
        }

        // 添加到本地 pages 列表
        const displayPath = this.resolveDisplayPath(localImagePath.startsWith('/') ? `file://${localImagePath}` : localImagePath)
        generatedPages.push({
          id: `gen_page_${remoteId}_${i}`,
          rawImagePath: localImagePath,
          displayImagePath: displayPath,
          rawThumbPath: localImagePath,
          displayThumbPath: displayPath,
          order: i - 1
        })
      }

      if (generatedPages.length > 0) {
        this.pages = generatedPages
        this.pagesEnsured = true
        if (persistToCloud) {
          // 仅 PDF 文档修改了云端数据，需要清除缓存避免 loadDocument 命中过期数据
          documentService.clearCloudCache(this.documentId)
        }
        console.info(`[DocumentDetailPage] ensurePages: generated ${generatedPages.length} pages, persistToCloud=${persistToCloud}`)
      }

      this.tabLoading = false
      this.convertingOverlay = false
      return this.pages.length > 0
    } catch (err) {
      console.error(`[DocumentDetailPage] ensureDocumentPages failed: ${this.stringifyError(err)}`)
      this.tabLoading = false
      this.convertingOverlay = false
      return false
    }
  }

  /**
   * 确保文档有 PDF 格式：先检查 formats，没有则转换（Word→PDF / Excel→Word→PDF）
   */
  private async ensurePdfFormat(docFormat: string, requestVersion: number): Promise<string> {
    const formatsData = await documentFormatsService.getDocumentFormats(this.documentId, false)
    if (requestVersion !== this.previewRequestVersion) {
      return ''
    }

    // 已有 PDF
    const pdfFormat = documentFormatsService.getFormatInfo(formatsData, 'pdf')
    if (pdfFormat?.url && documentFormatsService.isReady(pdfFormat)) {
      return pdfFormat.url
    }

    // Word/Excel → PDF 转换
    if (docFormat === 'word' || docFormat === 'excel') {
      const sourceFormat = documentFormatsService.getFormatInfo(
        formatsData, (docFormat === 'word' ? 'word' : 'excel') as DocumentFormatType
      )
      let sourceUrl = (sourceFormat?.url && documentFormatsService.isReady(sourceFormat))
        ? sourceFormat.url : ''
      // 导入的 Word/Excel 文档 formats 中可能没有对应格式条目，回退到原始文件 URL
      if (!sourceUrl) {
        sourceUrl = formatsData?.originalFileUrl || this.getDirectSourceUrl()
        if (sourceUrl) {
          console.info(`[DocumentDetailPage] ensurePdfFormat: formats no ${docFormat} url, fallback to originalFileUrl/directSource`)
        }
      }
      if (sourceUrl) {
        const signedUrl = await this.resolveRawPath(sourceUrl)
        const remoteId = DocumentService.getRemoteId(this.documentId)
        // Excel 需要走 Excel→Word→PDF 两步转换链，Word 直接转 PDF
        const convertResult = docFormat === 'excel'
          ? await documentConvertService.convertExcelToPdf(signedUrl, remoteId || undefined)
          : await documentConvertService.convertWordToPdf(signedUrl, remoteId || undefined)
        if (requestVersion !== this.previewRequestVersion) {
          return ''
        }

        if (convertResult?.url && documentConvertService.isReady(convertResult)) {
          return convertResult.url
        }

        if (convertResult?.taskId) {
          const readyResult = await documentConvertService.waitForTaskReady(convertResult.taskId, 'pdf')
          if (readyResult?.url && documentConvertService.isReady(readyResult)) {
            return readyResult.url
          }
        }
      }
    }

    // PDF 类型文档直接使用 fileUrl
    if (docFormat === 'pdf') {
      return this.getDirectSourceUrl()
    }

    return ''
  }

  private async loadImagePreviewForOfficeDocument(requestVersion: number): Promise<void> {
    const docFormat = this.getDocumentFormat()
    const formatLabel = docFormat === 'word' ? 'Word' : docFormat === 'excel' ? 'Excel' : 'PDF'

    const hasPages = await this.ensureDocumentPages(requestVersion)
    if (requestVersion !== this.previewRequestVersion) {
      return
    }

    if (hasPages) {
      this.previewMode = PreviewMode.IMAGE_PAGER
      this.currentPageIndex = 0
    } else {
      this.previewMode = PreviewMode.EMPTY
      this.previewHint = `${formatLabel}文档转换图片失败，请切换到${formatLabel}标签查看`
    }
  }

  /**
   * 对齐安卓端 bindDocumentData：根据 docType 自动选择初始 TAB
   * word → Word TAB(2), excel → Excel TAB(3), pdf → PDF TAB(1), 其他 → 图像 TAB(0)
   */
  private isLimitedScanDocument(): boolean {
    return this.document?.docType === DocType.SCAN_PPT ||
      this.document?.docType === DocType.SCAN_WHITEBOARD ||
      this.document?.docType === DocType.SCAN_HANDWRITING
  }

  private getVisibleTabTitles(): string[] {
    if (this.isLimitedScanDocument()) {
      return ['图像', 'PDF']
    }
    return this.tabTitles
  }

  private getAddPageScanMode(): string {
    switch (this.document?.docType) {
      case DocType.SCAN_PPT:
        return 'ppt'
      case DocType.SCAN_WHITEBOARD:
        return 'whiteboard'
      case DocType.SCAN_HANDWRITING:
        return 'handwriting'
      default:
        return 'document'
    }
  }

  private selectInitialTab(): void {
    const format = this.getDocumentFormat()
    switch (format) {
      case 'word':
        this.currentTabIndex = 2
        break
      case 'excel':
        this.currentTabIndex = 3
        break
      case 'pdf':
        this.currentTabIndex = 1
        break
      default:
        this.currentTabIndex = 0
        break
    }
  }

  private getDocumentFormat(): string {
    const rawFormat = (this.document?.fileFormat || '').toLowerCase()
    if (rawFormat.includes('pdf')) {
      return 'pdf'
    }
    if (rawFormat.includes('word') || rawFormat === 'doc' || rawFormat === 'docx') {
      return 'word'
    }
    if (rawFormat.includes('excel') || rawFormat === 'xls' || rawFormat === 'xlsx') {
      return 'excel'
    }

    switch (this.document?.docType) {
      case DocType.PDF:
        return 'pdf'
      case DocType.WORD:
        return 'word'
      case DocType.EXCEL:
        return 'excel'
      default:
        return 'image'
    }
  }

  private normalizeFormatAlias(rawFormat?: string): string {
    const normalized = (rawFormat || '').toLowerCase()
    if (!normalized) {
      return ''
    }
    if (normalized.includes('pdf')) {
      return 'pdf'
    }
    if (normalized.includes('word') || normalized === 'doc' || normalized === 'docx') {
      return 'word'
    }
    if (normalized.includes('excel') || normalized.includes('spreadsheet') || normalized === 'xls' ||
      normalized === 'xlsx' || normalized === 'csv') {
      return 'excel'
    }
    return normalized
  }

  private applyFormatsPages(formatsData: DocumentFormatsData | null): void {
    if (this.pages.length > 0 || !formatsData || formatsData.pages.length === 0) {
      return
    }

    void this.resolveFormatPages(formatsData.pages).then((resolvedPages: ResolvedPageItem[]) => {
      if (resolvedPages.length > 0) {
        this.pages = resolvedPages
      }
    }).catch((err: Error) => {
      console.error(`[DocumentDetailPage] applyFormatsPages failed: ${err.message}`)
    })
  }
  private getCurrentPage(): ResolvedPageItem | undefined { return this.pages[this.currentPageIndex] }
  private shouldShowPagination(): boolean { return this.previewMode === PreviewMode.IMAGE_PAGER && this.pages.length > 0 }
  private shouldShowDocPagination(): boolean {
    return (this.currentTabIndex === 1 || this.currentTabIndex === 2) && this.docTotalPages > 1
  }
  private shouldShowThumbnailStrip(): boolean { return this.currentTabIndex === 0 && this.previewMode === PreviewMode.IMAGE_PAGER && this.pages.length > 0 }

  private isExamEraseDoc(): boolean {
    return this.document?.docType === DocType.EXAM_ERASE
  }

  private getExportSourceImage(page: ResolvedPageItem): string {
    return page.displayImagePath || page.rawImagePath
  }

  private hasOriginalImages(): boolean {
    return this.pages.some((page: ResolvedPageItem) => !!page.originalImagePath)
  }

  private shouldShowOriginalToggle(): boolean {
    return this.currentTabIndex === 0 && this.isExamEraseDoc() && this.hasOriginalImages()
  }

  private toggleOriginalImage(): void {
    this.isShowingOriginal = !this.isShowingOriginal
  }
  private goBack(): void { router.back() }
  private openRenamePanel(): void {
    if (!this.document) {
      return
    }
    this.renameText = this.document.title
    this.showRenamePanel = true
  }

  private closeRenamePanel(): void {
    this.showRenamePanel = false
  }

  private async confirmRename(): Promise<void> {
    const safeName = this.renameText.trim()
    if (!safeName || !this.document) {
      ToastUtil.warning('请输入文档名称')
      return
    }

    try {
      await documentService.renameDocument(this.documentId, safeName)
      this.document.title = safeName
      this.document = this.document
      this.renameText = safeName
      this.showRenamePanel = false
      ToastUtil.success('重命名成功')
    } catch (err) {
      console.error(`[DocumentDetailPage] rename failed: ${JSON.stringify(err)}`)
      ToastUtil.error('重命名失败')
    }
  }

  private async toggleFavorite(): Promise<void> {
    try {
      this.isFavorite = await documentService.toggleFavorite(this.documentId)
      if (this.document) {
        this.document.isFavorite = this.isFavorite
        this.document = this.document
      }
      ToastUtil.showShort(this.isFavorite ? '已收藏' : '已取消收藏')
    } catch (err) {
      console.error(`[DocumentDetailPage] toggle favorite failed: ${JSON.stringify(err)}`)
      ToastUtil.error('操作失败')
    }
  }

  private addPage(): void {
    if (this.getDocumentFormat() !== 'image') {
      ToastUtil.warning('当前文档不支持继续添加')
      return
    }

    router.pushUrl({
      url: RouterPath.SCAN_CAMERA,
      params: {
        mode: this.getAddPageScanMode(),
        source: 'camera',
        batchMode: true,
        documentId: this.documentId,
        addToExisting: true
      }
    })
  }

  private openPageManagement(): void {
    if (this.pages.length === 0) {
      ToastUtil.warning('当前没有可管理的页面')
      return
    }

    router.pushUrl({
      url: RouterPath.PAGE_MANAGEMENT,
      params: {
        documentId: this.documentId,
        pages: this.pages.map((page: ResolvedPageItem): PageManagementRouteItem => {
          return {
            id: page.id,
            rawImagePath: page.rawImagePath,
            displayImagePath: page.displayImagePath,
            rawThumbPath: page.rawThumbPath,
            displayThumbPath: page.displayThumbPath,
            order: page.order,
            cloudId: page.cloudId
          }
        })
      }
    })
  }

  private extractTextFromCurrentPage(): void {
    const currentPage = this.getCurrentPage()
    const textImagePath = currentPage?.displayImagePath || currentPage?.rawImagePath || ''
    if (!textImagePath) {
      ToastUtil.warning('当前页面不可提取文字')
      return
    }

    router.pushUrl({
      url: RouterPath.TEXT_EXTRACT,
      params: {
        documentId: this.documentId,
        imagePath: textImagePath,
        title: this.document?.title || '',
        saveAsNewTextDocument: true
      }
    })
  }

  private async exportDocument(): Promise<void> {
    if (!this.document) {
      return
    }

    // 非图片TAB：直接导出当前格式文件
    if (this.currentTabIndex !== 0) {
      this.openDocumentExportPage()
      return
    }

    // 非图片类文档（Word/Excel/PDF）在图像TAB下如果没有pages，先尝试从PDF生成
    if (this.pages.length === 0 && !this.isImageBasedDocument()) {
      if (this.isCloudDocument()) {
        const requestVersion = ++this.previewRequestVersion
        await this.loadImagePreviewForOfficeDocument(requestVersion)
      }
      // 生成后仍无pages，回退到导出原格式文件
      if (this.pages.length === 0) {
        this.openDocumentExportPage()
        return
      }
    }

    if (this.pages.length === 0) {
      ToastUtil.warning('当前没有可导出的页面')
      return
    }

    this.openDocumentExportPage()
  }

  private openDocumentExportPage(): void {
    if (!this.document) {
      return
    }

    const previewImages = this.pages.map((page: ResolvedPageItem) => page.displayImagePath || page.rawImagePath)
    const sourceImages = this.pages.map((page: ResolvedPageItem) => this.getExportSourceImage(page))
    const documentType = this.getExportPageDocumentType()
    const fileUrl = this.getExportPageFileUrl(documentType)

    router.pushUrl({
      url: RouterPath.DOCUMENT_EXPORT,
      params: {
        documentId: this.documentId,
        documentTitle: this.document.title,
        documentType: documentType,
        pageCount: this.pages.length > 0 ? this.pages.length : Math.max(1, this.document.pageCount || 0),
        previewImages: previewImages,
        sourceImages: sourceImages,
        fileUrl: fileUrl
      }
    })
  }

  private getExportPageDocumentType(): string {
    if (this.isLimitedScanDocument()) {
      return this.document?.docType || 'image'
    }
    const format = this.getFormatTypeFromTab()
    if (format) {
      return format
    }
    return this.getDocumentFormat()
  }

  private getExportPageFileUrl(documentType: string): string {
    if (documentType === 'pdf' || documentType === 'word' || documentType === 'excel') {
      const formatUrl = this.getCurrentFormatUrl(documentType as DocumentFormatType)
      if (formatUrl) {
        return formatUrl
      }
    }
    return this.document?.fileUrl || this.document?.previewUrl || ''
  }

  /**
   * 直接导出当前格式文件（PDF/Word/Excel）
   * 对齐安卓端：所有导出均检查并消耗 DOCUMENT_SCAN 配额
   */
  private async exportCurrentFormatFile(): Promise<void> {
    // 特殊文档（去手写/去水印）导出不消耗配额
    const featureKey = this.document?.docType === DocType.EXAM_ERASE
      ? FeatureKey.HANDWRITING_ERASE
      : (this.document?.docType === DocType.WATERMARK ? FeatureKey.WATERMARK_REMOVE : FeatureKey.DOCUMENT_SCAN)
    const doExport = async (): Promise<void> => {
      const format = this.getFormatTypeFromTab()
      if (!format) {
        ToastUtil.warning('未知的导出格式')
        return
      }

      const displayName = this.getFormatDisplayName(format)
      ToastUtil.show(`正在准备${displayName}文件...`)

      try {
        let localPath: string = ''

        // 0. 确保 latestFormats 已加载（用户可能在预览完成前点击导出）
        if (!this.latestFormats) {
          try {
            this.latestFormats = await documentFormatsService.getDocumentFormats(this.documentId, false)
          } catch (fmtErr) {
            console.warn(`[DocumentDetailPage] exportCurrentFormatFile: failed to load formats: ${JSON.stringify(fmtErr)}`)
          }
        }

        // 1. 先检查预览已缓存的本地文件
        localPath = this.findCachedFormatFile(format)

        // 2. 如果没有缓存，尝试从服务端格式URL下载
        if (!localPath) {
          const formatUrl = this.getCurrentFormatUrl(format)
          if (formatUrl) {
            if (format === 'pdf') {
              localPath = await this.resolvePdfToLocalPath(formatUrl, 'export')
            } else {
              localPath = await this.resolveOfficeToLocalPath(format, formatUrl)
            }
          }
        }

        // 2.5 对于导入的附件类文档（Word/Excel/PDF），直接使用文档原始文件URL
        if (!localPath) {
          const docFormat = this.getDocumentFormat()
          if (docFormat === format) {
            const directUrl = this.document?.fileUrl || this.document?.previewUrl ||
              this.latestFormats?.originalFileUrl || ''
            if (directUrl) {
              if (format !== 'pdf' && this.isObviouslyMismatchedOfficeSource(format, directUrl)) {
                console.warn(`[DocumentDetailPage] exportCurrentFormatFile: skip mismatched direct source for ${format}: ${directUrl}`)
              } else if (format === 'pdf') {
                localPath = await this.resolvePdfToLocalPath(directUrl, 'export')
              } else {
                localPath = await this.resolveOfficeToLocalPath(format, directUrl)
              }
            }
          }
        }

        // 3. 兜底：通过服务端导出API生成文件
        if (!localPath) {
          console.info(`[DocumentDetailPage] exportCurrentFormatFile: no cached/format file, try server export for ${format}`)
          localPath = await exportService.exportToFormat(this.documentId, format, this.context) || ''
        }

        if (!localPath) {
          ToastUtil.warning(`${displayName}文件准备失败`)
          return
        }

        // 通过系统分享面板导出
        const shareType = format === 'pdf' ? ShareType.PDF : ShareType.FILE
        shareHelper.init(this.context)
        const result = await shareHelper.shareFile(localPath, {
          type: shareType,
          title: this.document?.title || '导出文件'
        })
        if (!result.success) {
          ToastUtil.warning(result.message || '分享失败')
        } else {
          // 标记待消耗，在 onPageShow 中执行（分享面板关闭后 toast 才可见）
          this.pendingQuotaConsume = featureKey.key
        }
      } catch (err) {
        console.error(`[DocumentDetailPage] exportCurrentFormatFile failed: ${JSON.stringify(err)}`)
        ToastUtil.warning('导出失败，请重试')
      }
    }

    await featureQuotaManager.checkAndExecute(featureKey, doExport, { source: 'document_export' })
  }

  private resolveFeatureKey(key: string): FeatureKey | null {
    switch (key) {
      case FeatureKey.DOCUMENT_SCAN.key: return FeatureKey.DOCUMENT_SCAN
      case FeatureKey.HANDWRITING_ERASE.key: return FeatureKey.HANDWRITING_ERASE
      case FeatureKey.WATERMARK_REMOVE.key: return FeatureKey.WATERMARK_REMOVE
      case FeatureKey.FORMAT_CONVERT.key: return FeatureKey.FORMAT_CONVERT
      case FeatureKey.TEXT_EXTRACT.key: return FeatureKey.TEXT_EXTRACT
      default: return null
    }
  }

  private getFormatTypeFromTab(): DocumentFormatType | null {
    switch (this.currentTabIndex) {
      case 1:
        return 'pdf'
      case 2:
        return 'word'
      case 3:
        return 'excel'
      default:
        return null
    }
  }

  private getCurrentFormatUrl(format: DocumentFormatType): string {
    if (this.latestFormats) {
      const formatInfo = documentFormatsService.getFormatInfo(this.latestFormats, format)
      if (formatInfo?.url) {
        return formatInfo.url
      }
    }
    return ''
  }

  private findCachedFormatFile(format: DocumentFormatType): string {
    if (format === 'pdf') {
      const cachedPath = this.getCachedPdfFilePath()
      return this.isPdfCacheReady(cachedPath) ? cachedPath : ''
    }
    const extensions: string[] = format === 'word' ? ['docx', 'doc'] : ['xlsx', 'xls', 'csv']
    for (const ext of extensions) {
      const cachedPath = this.getCachedOfficeFilePath(format, ext)
      if (this.isOfficeCacheReady(cachedPath)) {
        return cachedPath
      }
    }
    return ''
  }

  private openImagePreview(): void {
    ToastUtil.showDeveloping()
  }
  private openImageEditor(): void {
    const currentPage = this.getCurrentPage()
    if (!currentPage?.rawImagePath) {
      ToastUtil.show('当前页面没有可编辑的图片')
      return
    }
    router.pushUrl({
      url: RouterPath.IMAGE_EDITOR,
      params: {
        imagePath: currentPage.rawImagePath,
        displayImagePath: currentPage.displayImagePath,
        pageId: currentPage.id,
        documentId: this.documentId,
        pageIndex: this.currentPageIndex,
        cloudId: currentPage.cloudId
      }
    })
  }

  private consumePdfEditorCommit(): boolean {
    try {
      const commitStr = AppStorage.get<string>(PDF_EDITOR_COMMIT_STORAGE_KEY)
      if (!commitStr) {
        return false
      }
      const commit = JSON.parse(commitStr) as PdfEditCommitData
      if (!commit || commit.documentId !== this.documentId) {
        return false
      }

      AppStorage.setOrCreate(PDF_EDITOR_COMMIT_STORAGE_KEY, '')

      if ((!commit.pages || commit.pages.length === 0) && commit.exportedPdfPath.length > 0) {
        const stablePdfPath = this.copyEditedPdfToStablePath(commit.exportedPdfPath, commit.savedAt)
        if (this.document) {
          this.document.fileUrl = stablePdfPath
          this.document.previewUrl = stablePdfPath
          this.document.updatedAt = commit.savedAt
        }
        this.needRegenerateFormats = false
        this.invalidateFormatCaches(false)
        this.persistEditedPdfCache(stablePdfPath)
        this.forceNextPdfPreviewReload = true
        this.uploadEditedPdfToCloud(stablePdfPath)
        this.refreshPdfPreviewFromEditedCache()
        console.info(`[DocumentDetailPage] consumePdfEditorCommit success, pdfPath=${stablePdfPath}`)
        return true
      }
      if (!commit.pages || commit.pages.length === 0) {
        return false
      }

      const nextPages: ResolvedPageItem[] = []
      for (let index = 0; index < commit.pages.length; index++) {
        const page = commit.pages[index]
        const rawImagePath = this.copyPdfEditPageToStablePath(page.id, page.rawImagePath, index)
        const displayImagePath = this.resolveDisplayPath(rawImagePath)
        const rawThumbPath = rawImagePath
        const displayThumbPath = this.resolveDisplayPath(rawThumbPath)
        nextPages.push({
          id: page.id,
          rawImagePath: rawImagePath,
          displayImagePath: displayImagePath,
          rawThumbPath: rawThumbPath,
          displayThumbPath: displayThumbPath,
          order: page.order,
          cloudId: page.cloudId,
          previewVersion: commit.savedAt
        })
      }

      this.pages = nextPages
      this.currentPageIndex = commit.currentPageIndex >= 0 && commit.currentPageIndex < nextPages.length
        ? commit.currentPageIndex
        : 0
      this.needRegenerateFormats = commit.exportedPdfPath.length === 0

      if (this.document) {
        this.document.thumbnailPath = nextPages[0].rawThumbPath || nextPages[0].rawImagePath
        this.document.updatedAt = commit.savedAt
        if (commit.exportedPdfPath) {
          const stablePdfPath = this.copyEditedPdfToStablePath(commit.exportedPdfPath, commit.savedAt)
          this.document.fileUrl = stablePdfPath
          this.document.previewUrl = stablePdfPath
        }
      }

      this.invalidateFormatCaches(false)
      if (commit.exportedPdfPath.length > 0) {
        const stablePdfPath = this.document?.fileUrl || commit.exportedPdfPath
        this.persistEditedPdfCache(stablePdfPath)
        this.forceNextPdfPreviewReload = true
        this.uploadEditedPdfToCloud(stablePdfPath)
        this.refreshPdfPreviewFromEditedCache()
      }
      void this.persistPdfEditorCommit(commit)
      console.info(`[DocumentDetailPage] consumePdfEditorCommit success, pageCount=${nextPages.length}`)
      return true
    } catch (e) {
      console.warn(`[DocumentDetailPage] consumePdfEditorCommit failed: ${JSON.stringify(e)}`)
      return false
    }
  }

  private async persistPdfEditorCommit(commit: PdfEditCommitData): Promise<void> {
    if (!this.document || this.isCloudDocument()) {
      return
    }
    try {
      const pageModels: PageModel[] = []
      for (let index = 0; index < commit.pages.length; index++) {
        const page = commit.pages[index]
        pageModels.push({
          id: page.id,
          documentId: this.documentId,
          imagePath: page.rawImagePath,
          thumbPath: page.rawThumbPath || page.rawImagePath,
          order: index,
          filterMode: FilterMode.NONE,
          cloudId: page.cloudId,
          isDownloaded: true,
          syncStatus: SyncStatus.SYNCED,
          isDirty: false
        })
      }
      await documentService.saveDocument(this.document, pageModels)
      console.info(`[DocumentDetailPage] persistPdfEditorCommit saved local pages=${pageModels.length}`)
    } catch (err) {
      console.warn(`[DocumentDetailPage] persistPdfEditorCommit failed: ${JSON.stringify(err)}`)
    }
  }

  private async startPdfEdit(): Promise<void> {
    if (this.currentTabIndex !== 1) {
      return
    }

    const requestVersion = this.previewRequestVersion + 1
    this.previewRequestVersion = requestVersion
    console.info(`[DocumentDetailPage] PDF编辑：开始准备自研 PDF 编辑器 requestVersion=${requestVersion}`)

    const sourcePdfPath = await this.preparePdfEditorSourcePdf(requestVersion)
    if (requestVersion !== this.previewRequestVersion) {
      return
    }
    if (sourcePdfPath.length === 0) {
      console.warn('[DocumentDetailPage] PDF编辑：PDF 文件准备失败，无法进入编辑器')
      ToastUtil.show('PDF文件准备失败，请稍后重试')
      return
    }

    if (this.hasAllRenderableImagePages()) {
      console.info(`[DocumentDetailPage] PDF编辑：使用自研编辑器打开已有 PDF，path=${sourcePdfPath}`)
      this.openPdfEditor(sourcePdfPath)
      return
    }

    const ensured = await this.ensureDocumentPages(requestVersion)
    if (!ensured || !this.hasAllRenderableImagePages()) {
      ToastUtil.show('PDF页面图片准备失败，请稍后重试')
      return
      console.warn('[DocumentDetailPage] PDF编辑：页面准备失败，继续仅用自研编辑器打开原文件')
    }

    console.info(`[DocumentDetailPage] PDF编辑：进入自研 PDF 编辑页，pageCount=${this.pages.length}`)
    this.openPdfEditor(sourcePdfPath)
  }

  private handlePdfPreviewPageChanged(page: number, total: number): void {
    const safeTotal = total > 0 ? Math.floor(total) : Math.max(1, this.pages.length)
    const rawPage = isNaN(page) ? 1 : Math.floor(page)
    const safePage = Math.max(1, Math.min(rawPage, safeTotal))
    this.docCurrentPage = safePage
    this.docTotalPages = safeTotal
    if (this.currentTabIndex === 1) {
      const maxIndex = this.pages.length > 0 ? this.pages.length - 1 : Math.max(0, safeTotal - 1)
      this.currentPageIndex = Math.max(0, Math.min(safePage - 1, maxIndex))
    }
  }

  private getPdfEditorInitialPageIndex(): number {
    const maxIndex = this.pages.length > 0 ? this.pages.length - 1 : 0
    if (this.currentTabIndex === 1 && this.docCurrentPage > 0) {
      return Math.max(0, Math.min(this.docCurrentPage - 1, maxIndex))
    }
    return Math.max(0, Math.min(this.currentPageIndex, maxIndex))
  }

  private async preparePdfEditorSourcePdf(requestVersion: number): Promise<string> {
    const cachedPdfPath = this.getCachedPdfFilePath()
    if (this.isPdfCacheReady(cachedPdfPath)) {
      return cachedPdfPath
    }

    const directFormat = this.getDocumentFormat()
    const directUrl = this.getDirectSourceUrl()
    if (directFormat === 'pdf' && directUrl.length > 0) {
      try {
        const localPath = await this.resolvePdfToLocalPath(directUrl, 'pdfEdit')
        if (requestVersion !== this.previewRequestVersion) {
          return ''
        }
        if (this.isPdfCacheReady(localPath)) {
          return localPath
        }
      } catch (err) {
        console.warn(`[DocumentDetailPage] PDF编辑：源 PDF 本地化失败: ${this.stringifyError(err)}`)
      }
    }

    if (this.isCloudDocument()) {
      try {
        const formatsData = await documentFormatsService.getDocumentFormats(this.documentId, true)
        if (requestVersion !== this.previewRequestVersion) {
          return ''
        }
        const pdfFormat = documentFormatsService.getFormatInfo(formatsData, 'pdf')
        if (pdfFormat && documentFormatsService.isReady(pdfFormat) && pdfFormat.url) {
          const localPath = await this.resolvePdfToLocalPath(pdfFormat.url, 'pdfEditFormat')
          if (requestVersion !== this.previewRequestVersion) {
            return ''
          }
          if (this.isPdfCacheReady(localPath)) {
            console.info(`[DocumentDetailPage] PDF编辑：使用云端已保存 PDF 格式进入编辑器 path=${localPath}`)
            return localPath
          }
        }
      } catch (err) {
        console.warn(`[DocumentDetailPage] PDF编辑：云端 PDF 格式本地化失败: ${this.stringifyError(err)}`)
      }
    }

    if (this.hasAllRenderableImagePages()) {
      const generated = await this.generatePdfLocally(requestVersion)
      if (generated && requestVersion === this.previewRequestVersion && this.isPdfCacheReady(cachedPdfPath)) {
        return cachedPdfPath
      }
    }

    return ''
  }

  private openPdfEditor(sourcePdfPath: string): void {
    if (sourcePdfPath.length === 0) {
      ToastUtil.show('当前没有可编辑PDF')
      return
    }

    const session = new PdfEditSessionData()
    session.documentId = this.documentId
    session.documentTitle = this.document?.title || 'PDF编辑'
    session.sourcePdfPath = sourcePdfPath
    session.editMode = this.pendingPdfEditMode
    session.currentPageIndex = this.getPdfEditorInitialPageIndex()
    session.pages = []

    for (let index = 0; index < this.pages.length; index++) {
      const page = this.pages[index]
      const sessionPage = new PdfEditSessionPage()
      sessionPage.id = page.id
      sessionPage.rawImagePath = page.rawImagePath
      sessionPage.displayImagePath = page.displayImagePath
      sessionPage.rawThumbPath = page.rawThumbPath || page.rawImagePath
      sessionPage.displayThumbPath = page.displayThumbPath || page.displayImagePath
      sessionPage.order = page.order
      sessionPage.cloudId = page.cloudId
      sessionPage.previewVersion = page.previewVersion
      session.pages.push(sessionPage)
    }

    AppStorage.setOrCreate(PDF_EDITOR_SESSION_STORAGE_KEY, JSON.stringify(session))
    router.pushUrl({
      url: RouterPath.PDF_EDITOR
    })
  }

  private openWordEditor(): void {
    if (!this.isCloudDocument() || !this.getRemoteDocId()) {
      ToastUtil.show('仅支持云端文档在线编辑')
      return
    }
    router.pushUrl({
      url: RouterPath.WORD_EDITOR,
      params: {
        documentId: this.documentId,
        documentTitle: this.document?.title || ''
      }
    })
  }

  private getFormatDisplayName(format: DocumentFormatType): string {
    switch (format) {
      case 'pdf':
        return 'PDF'
      case 'word':
        return 'Word'
      case 'excel':
        return 'Excel'
      default:
        return '文件'
    }
  }

  private buildPreviewDescription(formatLabel: string): string {
    const updatedAt = this.document?.updatedAt ? DateUtil.format(this.document.updatedAt, 'YYYY-MM-DD HH:mm') : ''
    const pageCount = this.document?.pageCount || this.pages.length
    const detailParts: string[] = []
    if (pageCount > 0) {
      detailParts.push(`共${pageCount}页`)
    }
    if (updatedAt) {
      detailParts.push(`更新于 ${updatedAt}`)
    }
    return `${formatLabel} 文件已准备完成${detailParts.length > 0 ? '，' + detailParts.join(' · ') : ''}`
  }

  private async getDirectPreviewUrl(): Promise<string> {
    const directUrl = this.document?.fileUrl || this.document?.previewUrl || ''
    if (!directUrl) {
      return ''
    }
    return this.resolveDisplayPath(await this.resolveRawPath(directUrl))
  }

  private buildOfficePreviewUrl(rawUrl: string): string {
    if (!rawUrl || !(rawUrl.startsWith('http://') || rawUrl.startsWith('https://'))) {
      return ''
    }
    return `https://view.officeapps.live.com/op/embed.aspx?src=${encodeURIComponent(rawUrl)}`
  }

  private isImageBasedDocument(): boolean {
    return this.getDocumentFormat() === 'image'
  }

  /**
   * 检查当前 pages 是否包含可被 Image 组件渲染的图片（非 PDF 文件）
   * PDF 导入的文档其 pages URL 可能指向 .pdf 文件，Image 组件无法渲染
   */
  private hasRenderableImagePages(): boolean {
    if (this.pages.length === 0) {
      return false
    }
    return this.pages.some((page: ResolvedPageItem) => {
      const path = (page.rawImagePath || '').toLowerCase().split('?')[0]
      return path.length > 0 && !path.endsWith('.pdf')
    })
  }

  private hasAllRenderableImagePages(): boolean {
    const expectedPageCount = this.getExpectedPdfEditPageCount()
    if (this.pages.length === 0) {
      return false
    }
    if (expectedPageCount > 0 && this.pages.length < expectedPageCount) {
      console.warn(`[DocumentDetailPage] PDF编辑页面数不足 expected=${expectedPageCount}, actual=${this.pages.length}`)
      return false
    }
    for (let index = 0; index < this.pages.length; index++) {
      const path = (this.pages[index].rawImagePath || '').toLowerCase().split('?')[0]
      if (path.length === 0 || path.endsWith('.pdf')) {
        console.warn(`[DocumentDetailPage] PDF编辑存在不可渲染页面 index=${index}, path=${path}`)
        return false
      }
    }
    return true
  }

  private getExpectedPdfEditPageCount(): number {
    if (this.document && this.document.pageCount > 0) {
      return this.document.pageCount
    }
    return this.pages.length
  }

  private canPreviewOfficeFormat(format: DocumentFormatType, info?: FormatInfo | null): boolean {
    if (!info?.url || !documentFormatsService.isReady(info)) {
      return false
    }
    if (info.serverFormat && this.normalizeFormatAlias(info.serverFormat) !== format) {
      console.warn(
        `[DocumentDetailPage] ${this.getFormatDisplayName(format)} format mismatch serverFormat=${info.serverFormat}, url=${info.url}`
      )
      return false
    }
    return this.isCompatibleOfficeSource(format, info.url, info.mimeType || '')
  }

  private isCompatibleOfficeSource(format: DocumentFormatType, url: string, mimeType: string): boolean {
    const normalizedUrl = url.split('?')[0].toLowerCase()
    const normalizedMime = mimeType.toLowerCase()
    if (normalizedMime.includes('pdf') || normalizedUrl.endsWith('.pdf')) {
      return false
    }
    if (format === 'word') {
      return normalizedMime.includes('word') ||
        normalizedMime.includes('officedocument.wordprocessingml') ||
        normalizedMime.includes('application/msword') ||
        normalizedUrl.includes('/formats/word/') ||
        normalizedUrl.endsWith('.doc') ||
        normalizedUrl.endsWith('.docx')
    }
    return normalizedMime.includes('excel') ||
      normalizedMime.includes('spreadsheet') ||
      normalizedMime.includes('sheet') ||
      normalizedUrl.includes('/formats/excel/') ||
      normalizedUrl.endsWith('.xls') ||
      normalizedUrl.endsWith('.xlsx') ||
      normalizedUrl.endsWith('.csv')
  }

  private isObviouslyMismatchedOfficeSource(format: DocumentFormatType, url: string): boolean {
    const normalizedUrl = url.split('?')[0].toLowerCase()
    if (!normalizedUrl) {
      return false
    }
    if (format === 'word') {
      return normalizedUrl.endsWith('.pdf') ||
        normalizedUrl.endsWith('.xls') ||
        normalizedUrl.endsWith('.xlsx') ||
        normalizedUrl.endsWith('.csv') ||
        normalizedUrl.includes('/formats/pdf/') ||
        normalizedUrl.includes('/formats/excel/')
    }
    if (format === 'excel') {
      return normalizedUrl.endsWith('.pdf') ||
        normalizedUrl.endsWith('.doc') ||
        normalizedUrl.endsWith('.docx') ||
        normalizedUrl.includes('/formats/pdf/') ||
        normalizedUrl.includes('/formats/word/')
    }
    return false
  }

  private detectOfficeExtension(sourceUrl: string, format: DocumentFormatType): string {
    const normalizedUrl = sourceUrl.split('?')[0].toLowerCase()
    if (normalizedUrl.endsWith('.xlsx')) {
      return 'xlsx'
    }
    if (normalizedUrl.endsWith('.xls')) {
      return 'xls'
    }
    if (normalizedUrl.endsWith('.csv')) {
      return 'csv'
    }
    if (format === 'word') {
      return 'docx'
    }
    return 'xlsx'
  }

  @Builder
  TopBar() {
    Row() {
      Image($r('app.media.ic_back'))
        .width(24)
        .height(24)
        .margin({ left: 16, right: 12 })
        .onClick(() => this.goBack())

      Text(this.document?.title || '扫描文档...')
        .fontSize(18)
        .fontWeight(FontWeight.Bold)
        .fontColor('#000000')
        .maxLines(1)
        .textOverflow({ overflow: TextOverflow.Ellipsis })
        .layoutWeight(1)
        .textAlign(TextAlign.Start)

      Image($r('app.media.ic_edit1'))
        .width(24)
        .height(24)
        .margin({ right: 16 })
        .onClick(() => this.openRenamePanel())

      Image(this.isFavorite ? $r('app.media.ic_collectioned') : $r('app.media.ic_collection'))
        .width(24)
        .height(24)
        .margin({ right: 16 })
        .onClick(() => {
          void this.toggleFavorite()
        })
    }
    .width('100%')
    .height(this.topSafeHeight + 56)
    .padding({ top: this.topSafeHeight })
    .backgroundColor('#FFFFFF')
    .shadow({ radius: 2, color: '#1A000000', offsetY: 1 })
  }

  @Builder
  TabBarView() {
    Row() {
      ForEach(this.getVisibleTabTitles(), (title: string, index: number) => {
        Stack({ alignContent: Alignment.Bottom }) {
          Text(title)
            .fontSize(14)
            .fontColor(this.currentTabIndex === index ? '#2979FF' : '#666666')
            .fontWeight(this.currentTabIndex === index ? FontWeight.Medium : FontWeight.Normal)
            .width('100%')
            .height('100%')
            .textAlign(TextAlign.Center)

          if (this.currentTabIndex === index) {
            Divider()
              .vertical(false)
              .strokeWidth(2)
              .color('#2979FF')
              .width('100%')
          }
        }
        .layoutWeight(1)
        .height(48)
        .onClick(() => {
          void this.handleTabClick(index)
        })
      }, (title: string) => title)
    }
    .width('100%')
    .height(48)
    .backgroundColor('#FFFFFF')
  }

  @Builder
  ContentArea() {
    Stack() {
      Column() {
        if (this.tabLoading) {
          this.TabLoadingView()
        } else if (this.previewMode === PreviewMode.WORD_NATIVE && this.wordDocument) {
          this.WordNativeContent()
        } else if (this.previewMode === PreviewMode.WEB && this.currentWebUrl) {
          this.WebPreviewContent()
        } else if (this.previewMode === PreviewMode.FILE_CARD) {
          this.FileCardContent()
        } else if (this.previewMode === PreviewMode.IMAGE_PAGER && this.pages.length > 0) {
          this.ImagePagerContent()
        } else {
          this.EmptyPreviewContent()
        }
      }
      .width('100%')
      .height('100%')

      // 图像转换遮罩：覆盖在 WebView 上方，让用户看到进度而非空白
      if (this.convertingOverlay) {
        Column() {
          LoadingProgress()
            .width(40)
            .height(40)
          Text(this.convertingMessage || '正在转换中...')
            .fontSize(14)
            .fontColor('#666666')
            .margin({ top: 12 })
        }
        .width('100%')
        .height('100%')
        .justifyContent(FlexAlign.Center)
        .alignItems(HorizontalAlign.Center)
        .backgroundColor('#F5F5F5')
      }
    }
    .layoutWeight(1)
    .width('100%')
    .backgroundColor('#F5F5F5')
  }

  @Builder
  WordNativeContent() {
    WordPaginatedPreview({
      document: this.wordDocument!,
      docVersion: this.wordDocVersion,
      targetPage: this.docCurrentPage,
      onPageChanged: (currentPage: number, totalPages: number) => {
        this.docCurrentPage = currentPage
        this.docTotalPages = totalPages
      }
    })
  }

  @Builder
  ImagePagerContent() {
    Stack({ alignContent: Alignment.Top }) {
      Swiper(this.swiperController) {
        ForEach(this.pages, (page: ResolvedPageItem) => {
          Image(this.isShowingOriginal && page.originalImagePath ? page.originalImagePath : page.displayImagePath)
            .width('100%')
            .height('100%')
            .objectFit(ImageFit.Contain)
            .backgroundColor('#FFFFFF')
        }, (page: ResolvedPageItem) => `${page.id}_${page.previewVersion || 0}_${this.isShowingOriginal}`)
      }
      .width('100%')
      .height('100%')
      .indicator(false)
      .index(this.currentPageIndex)
      .onChange((index: number) => {
        this.currentPageIndex = index
      })

      if (this.previewHint) {
        Row() {
          Text(this.previewHint)
            .fontSize(12)
            .fontColor('#FFFFFF')
        }
        .padding({ left: 12, right: 12, top: 8, bottom: 8 })
        .backgroundColor('#99000000')
        .borderRadius(14)
        .margin({ top: 12 })
      }
    }
    .width('100%')
    .height('100%')
    .padding(16)
  }

  @Builder
  WebPreviewContent() {
    Stack({ alignContent: Alignment.Bottom }) {
      Web({ src: this.currentWebUrl, controller: this.webController })
        .width('100%')
        .height('100%')
        .javaScriptAccess(true)
        .domStorageAccess(true)
        .fileAccess(true)
        .zoomAccess(true)
        .javaScriptProxy({
          object: {
            onPageChanged: (page: number, total: number) => {
              if (this.currentTabIndex === 1) {
                this.handlePdfPreviewPageChanged(page, total)
              } else {
                this.docCurrentPage = page
                this.docTotalPages = total
              }
            }
          },
          name: 'android',
          methodList: ['onPageChanged'],
          controller: this.webController
        })
        .onInterceptRequest((event) => {
          if (!event) {
            return null
          }
          const requestUrl = event.request.getRequestUrl()
          console.info(`[EXCEL_DEBUG] onInterceptRequest url=${requestUrl.substring(0, 120)}`)
          if (requestUrl.includes('local-file.internal') && this.localFileInterceptPath) {
            console.info(`[EXCEL_DEBUG] intercepting local-file.internal, interceptPath=${this.localFileInterceptPath}`)
            return this.interceptLocalFile(this.localFileInterceptPath, requestUrl)
          }
          return null
        })
        .onControllerAttached(() => {
          console.info(`[EXCEL_DEBUG] onControllerAttached, currentWebUrl=${this.currentWebUrl.substring(0, 80)}`)
          this.configurePreviewWebController()
        })
        .onPageEnd(() => {
          console.info(`[EXCEL_DEBUG] onPageEnd, url=${this.currentWebUrl.substring(0, 80)}, hasLocalFile=${this.localFileInterceptPath ? 'Y' : 'N'}`)
          if (this.localFileInterceptPath && this.currentWebUrl.includes('__INJECT__')) {
            this.injectLocalPdfData()
            // PDF 注入后通知等待者
            if (this.pdfPageEndResolve) {
              // 给 PDF.js 一点时间渲染
              setTimeout(() => {
                if (this.pdfPageEndResolve) {
                  this.pdfPageEndResolve()
                  this.pdfPageEndResolve = null
                }
              }, 1500)
            }
          }
          if (this.excelBase64Data && this.currentWebUrl.includes('excel_viewer.html')) {
            this.injectExcelData()
          }
          if (this.wordPaginatedJson && this.currentWebUrl.includes('word_viewer.html')) {
            this.injectWordPaginatedData()
          }
        })
        .onProgressChange((event) => {
          if (event) {
            this.webLoadFailed = false
          }
        })
        .onErrorReceive((event) => {
          const isMainFrame = event?.request ? event.request.isMainFrame() : true
          const requestUrl = event?.request ? event.request.getRequestUrl() : ''
          const errorInfo = event?.error
          const errorCode = errorInfo?.getErrorCode?.() ?? -1
          const errorMsg = errorInfo?.getErrorInfo?.() ?? ''
          console.error(`[EXCEL_DEBUG] onErrorReceive mainFrame=${isMainFrame}, url=${requestUrl.substring(0, 120)}, code=${errorCode}, msg=${errorMsg}`)
          if (!isMainFrame) {
            return
          }
          this.webLoadFailed = true
        })
        .onConsole((event) => {
          if (event) {
            try {
              const msg = event.message
              const text = msg.getMessage()
              const level = msg.getMessageLevel()
              // MessageLevel: Debug=1, Info=2, Log=3, Error=4, Warn=5
              if (level === 4) {
                console.error(`[EXCEL_DEBUG][WebConsole] ${text}`)
              } else if (level === 5) {
                console.warn(`[EXCEL_DEBUG][WebConsole] ${text}`)
              } else {
                console.info(`[EXCEL_DEBUG][WebConsole] ${text}`)
              }
            } catch (_e) {
              // ignore
            }
          }
          return false
        })

      if (this.webLoadFailed) {
        Row() {
          Text('页内预览失败，可尝试打开原文件')
            .layoutWeight(1)
            .fontSize(12)
            .fontColor('#666666')
          Text('打开')
            .fontSize(13)
            .fontWeight(FontWeight.Medium)
            .fontColor('#2979FF')
            .onClick(() => {
              void this.openOriginalPreview()
            })
        }
        .width('100%')
        .padding(16)
        .backgroundColor('#FFFFFF')
      }
    }
    .width('100%')
    .height('100%')
    .padding(16)
  }

  @Builder
  FileCardContent() {
    Column() {
      Image(this.currentTabIndex === 2 ? $r('app.media.to_word_icon') : $r('app.media.convert_excel_icon'))
        .width(120)
        .height(120)
        .margin({ bottom: 20 })

      Text(this.previewTitle || '文件预览')
        .fontSize(20)
        .fontWeight(FontWeight.Bold)
        .fontColor('#1F1F1F')

      Text(this.previewDescription || '文件已生成，可打开查看')
        .fontSize(13)
        .fontColor('#666666')
        .textAlign(TextAlign.Center)
        .margin({ top: 12, left: 32, right: 32 })

      Button(this.previewOpenLabel)
        .width(180)
        .height(44)
        .fontSize(15)
        .fontWeight(FontWeight.Medium)
        .fontColor('#FFFFFF')
        .backgroundColor('#2979FF')
        .borderRadius(22)
        .margin({ top: 24 })
        .onClick(() => {
          void this.openOriginalPreview()
        })
    }
    .width('100%')
    .height('100%')
    .justifyContent(FlexAlign.Center)
    .alignItems(HorizontalAlign.Center)
    .padding(24)
  }

  @Builder
  EmptyPreviewContent() {
    Column() {
      Image($r('app.media.ic_empty_document'))
        .width(88)
        .height(88)
        .opacity(0.7)

      Text(this.tabError || this.previewHint || '当前没有可预览内容')
        .fontSize(14)
        .fontColor('#999999')
        .textAlign(TextAlign.Center)
        .margin({ top: 16, left: 24, right: 24 })

      if (this.currentTabIndex > 0) {
        Button('重试')
          .width(132)
          .height(40)
          .fontSize(14)
          .fontColor('#2979FF')
          .backgroundColor('#EAF1FF')
          .borderRadius(20)
          .margin({ top: 18 })
          .onClick(() => {
            void this.loadPreviewForCurrentTab()
          })
      }
    }
    .width('100%')
    .height('100%')
    .justifyContent(FlexAlign.Center)
    .alignItems(HorizontalAlign.Center)
    .padding(24)
  }

  @Builder
  PaginationBar() {
    Row() {
      Image($r('app.media.ic_chevron_left'))
        .width(32)
        .height(32)
        .padding(6)
        .backgroundColor('#FFFFFF')
        .borderRadius(16)
        .opacity(this.currentPageIndex > 0 ? 1 : 0.35)
        .onClick(() => {
          if (this.currentPageIndex > 0) {
            this.currentPageIndex--
            this.swiperController.changeIndex(this.currentPageIndex)
          }
        })

      Text(`${this.currentPageIndex + 1}/${Math.max(1, this.pages.length)}`)
        .fontSize(15)
        .fontColor('#333333')
        .margin({ left: 24, right: 24 })

      Image($r('app.media.ic_chevron_right'))
        .width(32)
        .height(32)
        .padding(6)
        .backgroundColor('#FFFFFF')
        .borderRadius(16)
        .opacity(this.currentPageIndex < this.pages.length - 1 ? 1 : 0.35)
        .onClick(() => {
          if (this.currentPageIndex < this.pages.length - 1) {
            this.currentPageIndex++
            this.swiperController.changeIndex(this.currentPageIndex)
          }
        })
    }
    .margin({ top: 4, bottom: 8 })
    .justifyContent(FlexAlign.Center)
    .width('100%')
  }

  @Builder
  DocPaginationBar() {
    Row() {
      Image($r('app.media.ic_chevron_left'))
        .width(32)
        .height(32)
        .padding(6)
        .backgroundColor('#FFFFFF')
        .borderRadius(16)
        .opacity(this.docCurrentPage > 1 ? 1 : 0.35)
        .onClick(() => {
          if (this.docCurrentPage <= 1) {
            return
          }
          if (this.currentTabIndex === 1) {
            // PDF tab: 调用 PDF.js 的 prevPage
            try {
              this.webController.runJavaScript('window.prevPage()')
            } catch (err) {
              console.warn(`[DocPagination] prevPage failed`)
            }
          } else if (this.currentTabIndex === 2 && this.wordDocument) {
            // Word tab: 通过 WordPaginatedPreview 的 goToPage
            this.docCurrentPage--
          }
        })

      Text(`${this.docCurrentPage}/${this.docTotalPages}`)
        .fontSize(15)
        .fontColor('#333333')
        .margin({ left: 24, right: 24 })

      Image($r('app.media.ic_chevron_right'))
        .width(32)
        .height(32)
        .padding(6)
        .backgroundColor('#FFFFFF')
        .borderRadius(16)
        .opacity(this.docCurrentPage < this.docTotalPages ? 1 : 0.35)
        .onClick(() => {
          if (this.docCurrentPage >= this.docTotalPages) {
            return
          }
          if (this.currentTabIndex === 1) {
            // PDF tab: 调用 PDF.js 的 nextPage
            try {
              this.webController.runJavaScript('window.nextPage()')
            } catch (err) {
              console.warn(`[DocPagination] nextPage failed`)
            }
          } else if (this.currentTabIndex === 2 && this.wordDocument) {
            // Word tab
            this.docCurrentPage++
          }
        })
    }
    .margin({ top: 4, bottom: 8 })
    .justifyContent(FlexAlign.Center)
    .width('100%')
  }

  @Builder
  ThumbnailStrip() {
    Row() {
      List({ space: 10 }) {
        ForEach(this.pages, (page: ResolvedPageItem, index: number) => {
          ListItem() {
            Image(page.displayThumbPath || page.displayImagePath)
              .width(56)
              .height(56)
              .objectFit(ImageFit.Contain)
              .backgroundColor(Color.White)
              .borderRadius(6)
              .border({
                width: 1.5,
                color: this.currentPageIndex === index ? '#2979FF' : '#E8E8E8',
                radius: 6
              })
              .onClick(() => {
                this.currentPageIndex = index
                this.swiperController.changeIndex(index)
              })
          }
        }, (page: ResolvedPageItem) => `${page.id}_${page.previewVersion || 0}`)
      }
      .listDirection(Axis.Horizontal)
      .width('100%')
      .height(72)
      .padding({ left: 12, right: 12, top: 8, bottom: 8 })
      .backgroundColor('#FFFFFF')
      .borderRadius(16)
      .scrollBar(BarState.Off)
    }
    .width('100%')
    .padding({ left: 16, right: 16, top: 4, bottom: 8 })
  }

  @Builder
  OriginalImageToggle() {
    Row() {
      Text('显示原图')
        .fontSize(14)
        .fontColor('#333333')
        .margin({ right: 8 })

      Toggle({ type: ToggleType.Switch, isOn: this.isShowingOriginal })
        .selectedColor('#0951EB')
        .switchPointColor(Color.White)
        .onChange((isOn: boolean) => {
          this.isShowingOriginal = isOn
        })
    }
    .height(40)
    .padding({ left: 20, right: 20 })
    .justifyContent(FlexAlign.End)
    .alignItems(VerticalAlign.Center)
    .width('100%')
  }

  @Builder
  BottomBarImage() {
    Row() {
      Row() {
        this.ToolbarButton($r('app.media.ic_add_document1'), '继续添加', () => {
          if (this.isImageBasedDocument()) {
            this.addPage()
          } else {
            ToastUtil.showShort('功能开发中')
          }
        })
        this.ToolbarButton($r('app.media.ic_edit_doc1'), '编辑', () => {
          if (this.isImageBasedDocument()) {
            this.openImageEditor()
          } else {
            ToastUtil.showShort('功能开发中')
          }
        })
        this.ToolbarButton($r('app.media.ic_page_manage1'), '页面管理', () => {
          if (this.isImageBasedDocument()) {
            this.openPageManagement()
          } else {
            ToastUtil.showShort('功能开发中')
          }
        })
        this.ToolbarButton($r('app.media.ic_text_extract1'), '提取文字', () => this.extractTextFromCurrentPage())
      }
      .layoutWeight(1)
      .justifyContent(FlexAlign.SpaceEvenly)

      Image($r('app.media.detail_bottom'))
        .width(100)
        .height(40)
        .objectFit(ImageFit.Contain)
        .margin({ right: 12 })
        .onClick(() => {
          void this.exportDocument()
        })
    }
    .width('100%')
    .padding({ top: 20, bottom: 24 })
    .backgroundColor('#FFFFFF')
    .borderRadius({ topLeft: 24, topRight: 24 })
    .shadow({ radius: 8, color: '#1A000000', offsetY: -2 })
  }

  @Builder
  BottomBarDocument() {
    Row() {
      if (this.currentTabIndex === 2) {
        Row() {
          Row() {
            Image($r('app.media.ic_edit1'))
              .width(22)
              .height(22)

            Text('在线编辑')
              .fontSize(14)
              .fontColor('#333333')
              .margin({ left: 6 })
          }
          .onClick(() => this.openWordEditor())
        }
        .layoutWeight(1)
        .justifyContent(FlexAlign.Center)
      } else if (this.currentTabIndex === 1) {
        Row() {
          this.ToolbarButton($r('app.media.ic_add_document1'), '继续添加', () => this.addPage())
          this.ToolbarButton($r('app.media.ic_page_manage1'), '页面管理', () => this.openPageManagement())
          this.ToolbarButton($r('app.media.ic_text_extract1'), '提取文字', () => this.extractTextFromCurrentPage())
          this.ToolbarButton($r('app.media.ic_edit_doc1'), '编辑', () => {
            void this.startPdfEdit()
          })
        }
        .layoutWeight(1)
        .justifyContent(FlexAlign.SpaceEvenly)
      } else {
        Row() {
          this.ToolbarButton($r('app.media.ic_add_document1'), '继续添加', () => this.addPage())
          this.ToolbarButton($r('app.media.ic_page_manage1'), '页面管理', () => this.openPageManagement())
          this.ToolbarButton($r('app.media.ic_text_extract1'), '提取文字', () => this.extractTextFromCurrentPage())
        }
        .layoutWeight(1)
        .justifyContent(FlexAlign.SpaceEvenly)
      }

      Image($r('app.media.detail_bottom'))
        .width(100)
        .height(40)
        .objectFit(ImageFit.Contain)
        .margin({ right: 12 })
        .onClick(() => {
          void this.exportDocument()
        })
    }
    .width('100%')
    .padding({ top: 20, bottom: 24 })
    .backgroundColor('#FFFFFF')
    .borderRadius({ topLeft: 24, topRight: 24 })
    .shadow({ radius: 8, color: '#1A000000', offsetY: -2 })
  }

  @Builder
  ToolbarButton(icon: Resource, label: string, onClick: () => void) {
    Column() {
      Image(icon)
        .width(22)
        .height(22)

      Text(label)
        .fontSize(11)
        .fontColor('#333333')
        .margin({ top: 4 })
    }
    .width(56)
    .justifyContent(FlexAlign.Center)
    .alignItems(HorizontalAlign.Center)
    .onClick(onClick)
  }

  @Builder
  LoadingView() {
    Column() {
      LoadingProgress()
        .width(40)
        .height(40)
      Text('正在加载...')
        .fontSize(14)
        .fontColor('#666666')
        .margin({ top: 12 })
    }
    .width('100%')
    .layoutWeight(1)
    .justifyContent(FlexAlign.Center)
    .alignItems(HorizontalAlign.Center)
  }

  @Builder
  TabLoadingView() {
    Column() {
      LoadingProgress()
        .width(40)
        .height(40)

      Text(this.tabMessage || '正在处理中...')
        .fontSize(14)
        .fontColor('#666666')
        .margin({ top: 12 })
    }
    .width('100%')
    .height('100%')
    .justifyContent(FlexAlign.Center)
    .alignItems(HorizontalAlign.Center)
  }

  @Builder
  EmptyView() {
    Column() {
      Image($r('app.media.ic_empty_document'))
        .width(88)
        .height(88)
        .opacity(0.7)

      Text('文档不存在')
        .fontSize(16)
        .fontColor('#999999')
        .margin({ top: 16 })
    }
    .width('100%')
    .layoutWeight(1)
    .justifyContent(FlexAlign.Center)
    .alignItems(HorizontalAlign.Center)
  }

  @Builder
  RenameOverlay() {
    Stack({ alignContent: Alignment.Center }) {
      Column()
        .width('100%')
        .height('100%')
        .backgroundColor('#66000000')
        .onClick(() => this.closeRenamePanel())

      Column() {
        Row() {
          Text('重命名文档')
            .fontSize(18)
            .fontWeight(FontWeight.Bold)
            .fontColor('#1F1F1F')
            .layoutWeight(1)

          Text('取消')
            .fontSize(15)
            .fontColor('#999999')
            .onClick(() => this.closeRenamePanel())
        }
        .width('100%')

        TextInput({ text: this.renameText, placeholder: '请输入文档名称' })
          .width('100%')
          .height(48)
          .fontSize(15)
          .fontColor('#333333')
          .backgroundColor('#F5F7FA')
          .borderRadius(14)
          .padding({ left: 14, right: 14 })
          .margin({ top: 20 })
          .maxLength(50)
          .onChange((value: string) => {
            this.renameText = value
          })

        Button('确定')
          .width('100%')
          .height(46)
          .fontSize(16)
          .fontWeight(FontWeight.Medium)
          .fontColor('#FFFFFF')
          .backgroundColor(this.renameText.trim() ? '#2979FF' : '#B8D1FF')
          .borderRadius(23)
          .margin({ top: 20 })
          .enabled(!!this.renameText.trim())
          .onClick(() => {
            void this.confirmRename()
          })
      }
      .width('84%')
      .padding(20)
      .backgroundColor('#FFFFFF')
      .borderRadius(18)
    }
    .width('100%')
    .height('100%')
    .zIndex(10)
  }
}
