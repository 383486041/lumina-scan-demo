import { router, window } from '@kit.ArkUI'
import { common } from '@kit.AbilityKit'
import { webview } from '@kit.ArkWeb'
import { fileIo as fs, fileUri } from '@kit.CoreFileKit'
import { http } from '@kit.NetworkKit'
import { photoAccessHelper } from '@kit.MediaLibraryKit'
import { image } from '@kit.ImageKit'
import { textRecognition } from '@kit.CoreVisionKit'
import { util } from '@kit.ArkTS'
import pdfEdit, {
  PdfEditApplyResult,
  PdfEditDocumentInfo,
  PdfNativePageInfo,
  PdfNativeTextObject
} from 'libpdf_edit.so'
import { ToastUtil } from '../../common/components/ToastUtil'
import { RouterPath } from '../../common/router/RouterPath'
import { ossService } from '../../services/OssService'
import { ImageUtil } from '../../utils/ImageUtil'
import { PdfExporter, PaperSize } from '../export/PdfExporter'
import {
  PdfEditAnnotationItem,
  PdfEditCommitData,
  PdfNativeEditOperation,
  PdfEditSessionData,
  PdfEditSessionPage,
  PdfSignatureCropSourceData,
  PdfSignatureScanResultData,
  PdfTextRegionItem,
  PdfTextRegionPayload,
  PdfEditStrokePoint,
  PDF_EDITOR_COMMIT_STORAGE_KEY,
  PDF_EDITOR_SESSION_STORAGE_KEY,
  PDF_SIGNATURE_CROP_SOURCE_STORAGE_KEY,
  PDF_SIGNATURE_SCAN_RESULT_STORAGE_KEY
} from './PdfEditModels'

enum PdfEditPanel {
  NONE = 'none',
  SIGNATURE = 'signature',
  STAMP = 'stamp',
  PRESET_STAMP = 'presetStamp',
  TEXT = 'text',
  REMOVE_TEXT = 'removeText'
}

const PDF_EDIT_VIEWER_URL: string = 'resource://rawfile/pdfjs_viewer.html?file=__INJECT__'
const PDF_OCR_TEXT_REGION_PREFIX: string = 'ocr_text_'
const PDF_OCR_MAX_TEXT_REGIONS: number = 80

class PdfPresetStampAssetItem {
  id: string = ''
  title: string = ''
  media: Resource = $r('app.media.pdf_stamp_01_unqualified')
  cacheName: string = ''
  width: number = 118
  height: number = 58
  previewWidth: number = 76
  previewHeight: number = 42
}

function createPdfPresetStampAsset(
  id: string,
  title: string,
  media: Resource,
  cacheName: string,
  width: number,
  height: number,
  previewWidth: number,
  previewHeight: number
): PdfPresetStampAssetItem {
  const item = new PdfPresetStampAssetItem()
  item.id = id
  item.title = title
  item.media = media
  item.cacheName = cacheName
  item.width = width
  item.height = height
  item.previewWidth = previewWidth
  item.previewHeight = previewHeight
  return item
}

function createPdfPresetStampAssets(): PdfPresetStampAssetItem[] {
  const items: PdfPresetStampAssetItem[] = []
  items.push(createPdfPresetStampAsset('unqualified', '不合格', $r('app.media.pdf_stamp_01_unqualified'), 'pdf_stamp_01_unqualified.png', 108, 108, 46, 46))
  items.push(createPdfPresetStampAsset('disagree', '不同意', $r('app.media.pdf_stamp_02_disagree'), 'pdf_stamp_02_disagree.png', 108, 108, 46, 46))
  items.push(createPdfPresetStampAsset('reject', '不通过', $r('app.media.pdf_stamp_03_reject'), 'pdf_stamp_03_reject.png', 108, 108, 46, 46))
  items.push(createPdfPresetStampAsset('void', '作废', $r('app.media.pdf_stamp_04_void'), 'pdf_stamp_04_void.png', 132, 54, 78, 34))
  items.push(createPdfPresetStampAsset('group18', '分组18', $r('app.media.pdf_stamp_05_group18'), 'pdf_stamp_05_group18.png', 132, 54, 78, 34))
  items.push(createPdfPresetStampAsset('cross', '叉号', $r('app.media.pdf_stamp_06_cross'), 'pdf_stamp_06_cross.png', 108, 108, 46, 46))
  items.push(createPdfPresetStampAsset('qualified', '合格', $r('app.media.pdf_stamp_07_qualified'), 'pdf_stamp_07_qualified.png', 108, 108, 46, 46))
  items.push(createPdfPresetStampAsset('agree', '同意', $r('app.media.pdf_stamp_08_agree'), 'pdf_stamp_08_agree.png', 108, 108, 46, 46))
  items.push(createPdfPresetStampAsset('signHere', '在此签名', $r('app.media.pdf_stamp_09_sign_here'), 'pdf_stamp_09_sign_here.png', 132, 48, 78, 30))
  items.push(createPdfPresetStampAsset('check', '对号', $r('app.media.pdf_stamp_10_check'), 'pdf_stamp_10_check.png', 108, 108, 46, 46))
  items.push(createPdfPresetStampAsset('revised', '已修订', $r('app.media.pdf_stamp_11_revised'), 'pdf_stamp_11_revised.png', 132, 54, 78, 34))
  items.push(createPdfPresetStampAsset('done', '已完成', $r('app.media.pdf_stamp_12_done'), 'pdf_stamp_12_done.png', 132, 54, 78, 34))
  items.push(createPdfPresetStampAsset('reviewed', '已审阅', $r('app.media.pdf_stamp_13_reviewed'), 'pdf_stamp_13_reviewed.png', 132, 54, 78, 34))
  items.push(createPdfPresetStampAsset('approved', '已批准', $r('app.media.pdf_stamp_14_approved'), 'pdf_stamp_14_approved.png', 132, 54, 78, 34))
  items.push(createPdfPresetStampAsset('accepted', '已接受', $r('app.media.pdf_stamp_15_accepted'), 'pdf_stamp_15_accepted.png', 132, 54, 78, 34))
  items.push(createPdfPresetStampAsset('received', '已接收', $r('app.media.pdf_stamp_16_received'), 'pdf_stamp_16_received.png', 132, 54, 78, 34))
  items.push(createPdfPresetStampAsset('verified', '已核实', $r('app.media.pdf_stamp_17_verified'), 'pdf_stamp_17_verified.png', 132, 54, 78, 34))
  items.push(createPdfPresetStampAsset('read', '已阅', $r('app.media.pdf_stamp_18_read'), 'pdf_stamp_18_read.png', 108, 108, 46, 46))
  items.push(createPdfPresetStampAsset('final', '最终', $r('app.media.pdf_stamp_19_final'), 'pdf_stamp_19_final.png', 132, 54, 78, 34))
  items.push(createPdfPresetStampAsset('confidential', '机密', $r('app.media.pdf_stamp_20_confidential'), 'pdf_stamp_20_confidential.png', 132, 54, 78, 34))
  items.push(createPdfPresetStampAsset('urgent', '紧急', $r('app.media.pdf_stamp_21_urgent'), 'pdf_stamp_21_urgent.png', 132, 54, 78, 34))
  items.push(createPdfPresetStampAsset('draft', '草稿', $r('app.media.pdf_stamp_22_draft'), 'pdf_stamp_22_draft.png', 132, 54, 78, 34))
  items.push(createPdfPresetStampAsset('witness', '见证人', $r('app.media.pdf_stamp_23_witness'), 'pdf_stamp_23_witness.png', 132, 48, 78, 30))
  items.push(createPdfPresetStampAsset('evidence', '证据', $r('app.media.pdf_stamp_24_evidence'), 'pdf_stamp_24_evidence.png', 132, 48, 78, 30))
  items.push(createPdfPresetStampAsset('expired', '过期', $r('app.media.pdf_stamp_25_expired'), 'pdf_stamp_25_expired.png', 132, 54, 78, 34))
  items.push(createPdfPresetStampAsset('passed', '通过', $r('app.media.pdf_stamp_26_passed'), 'pdf_stamp_26_passed.png', 108, 108, 46, 46))
  return items
}

class PdfEditRenderRect {
  x: number = 0
  y: number = 0
  width: number = 1
  height: number = 1
  scale: number = 1
}

class PdfRenderedPageMetrics {
  x: number = 0
  y: number = 0
  width: number = 0
  height: number = 0
  scale: number = 1
  pageWidth: number = 0
  pageHeight: number = 0
}

class PdfEditColorRGBA {
  red: number = 0
  green: number = 0
  blue: number = 0
  alpha: number = 255
}

class PdfVisualTextOperation {
  type: string = ''
  x: number = 0
  y: number = 0
  width: number = 0
  height: number = 0
  text: string = ''
  color: string = '#111827'
  shape: string = ''
}

class PdfEditAnnotationSnapshot {
  items: PdfEditAnnotationItem[] = []
}

class PdfTextRegionFilterStat {
  text: string = ''
  count: number = 0
}

function normalizeLocalPath(path: string): string {
  if (path.length === 0) {
    return ''
  }
  if (path.startsWith('file://')) {
    return new fileUri.FileUri(path).path
  }
  return path
}

function cloneSessionPage(source: PdfEditSessionPage): PdfEditSessionPage {
  const target = new PdfEditSessionPage()
  target.id = source.id
  target.rawImagePath = source.rawImagePath
  target.displayImagePath = source.displayImagePath
  target.rawThumbPath = source.rawThumbPath
  target.displayThumbPath = source.displayThumbPath
  target.order = source.order
  target.cloudId = source.cloudId
  target.previewVersion = source.previewVersion
  return target
}

function clonePoint(source: PdfEditStrokePoint): PdfEditStrokePoint {
  const target = new PdfEditStrokePoint()
  target.x = source.x
  target.y = source.y
  target.isBreak = source.isBreak
  target.thickness = source.thickness > 0 ? source.thickness : 4
  return target
}

function cloneAnnotation(source: PdfEditAnnotationItem): PdfEditAnnotationItem {
  const target = new PdfEditAnnotationItem()
  target.id = source.id
  target.type = source.type
  target.pageIndex = source.pageIndex
  target.x = source.x
  target.y = source.y
  target.width = source.width
  target.height = source.height
  target.normalizedX = source.normalizedX
  target.normalizedY = source.normalizedY
  target.normalizedWidth = source.normalizedWidth
  target.normalizedHeight = source.normalizedHeight
  target.text = source.text
  target.sourceText = source.sourceText
  target.sourceRegionId = source.sourceRegionId
  target.pdfX = source.pdfX
  target.pdfY = source.pdfY
  target.pdfWidth = source.pdfWidth
  target.pdfHeight = source.pdfHeight
  target.pdfPageWidth = source.pdfPageWidth
  target.pdfPageHeight = source.pdfPageHeight
  target.imagePath = source.imagePath
  target.color = source.color
  target.thickness = source.thickness
  target.rotation = source.rotation
  target.points = []
  for (let index = 0; index < source.points.length; index++) {
    target.points.push(clonePoint(source.points[index]))
  }
  return target
}

function cloneTextRegion(source: PdfTextRegionItem): PdfTextRegionItem {
  const target = new PdfTextRegionItem()
  target.id = source.id
  target.pageIndex = source.pageIndex
  target.text = source.text
  target.x = source.x
  target.y = source.y
  target.width = source.width
  target.height = source.height
  target.confidence = source.confidence
  target.source = source.source
  target.pdfX = source.pdfX
  target.pdfY = source.pdfY
  target.pdfWidth = source.pdfWidth
  target.pdfHeight = source.pdfHeight
  target.pdfPageWidth = source.pdfPageWidth
  target.pdfPageHeight = source.pdfPageHeight
  target.canDirectEdit = source.canDirectEdit
  return target
}

@Entry
@Component
struct PdfEditPage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @StorageProp('bottomSafeHeight') bottomSafeHeight: number = 0
  @State private title: string = 'PDF编辑'
  @State private statusText: string = '正在准备 PDF 编辑器...'
  @State private isLoading: boolean = true
  @State private isSaving: boolean = false
  @State private isDocumentReady: boolean = false
  @State private activePanel: PdfEditPanel = PdfEditPanel.NONE
  @State private presetStampAssets: PdfPresetStampAssetItem[] = createPdfPresetStampAssets()
  @State private isSignatureComposer: boolean = false
  @State private showBrushSizePanel: boolean = false
  @State private signatureColor: string = '#111827'
  @State private signatureThickness: number = 4
  @State private signatureDraftPoints: PdfEditStrokePoint[] = []
  @State private selectedAnnotationId: string = ''
  @State private hasUnsavedChanges: boolean = false
  @State private currentPageIndex: number = 0
  @State private totalPages: number = 0
  @State private textDraft: string = '文本'
  @State private textColor: string = '#111827'
  @State private annotations: PdfEditAnnotationItem[] = []
  @State private textRegions: PdfTextRegionItem[] = []
  @State private textRegionsPageIndex: number = -1
  @State private selectedTextRegionId: string = ''
  @State private editingTextRegionId: string = ''
  @State private editingTextValue: string = ''
  @State private selectedEditableTextValue: string = ''
  @State private isLoadingTextRegions: boolean = false
  @State private isPdfiumDirectEditEnabled: boolean = false
  @State private nativeTextSupportMessage: string = 'PDFium 未集成，无法直接编辑 PDF'
  @State private textLayerPageWidth: number = 0
  @State private textLayerPageHeight: number = 0
  @State private previewAreaWidth: number = 0
  @State private previewAreaHeight: number = 0
  @State private previewZoom: number = 1
  @State private canUndoEdit: boolean = false
  @State private canRedoEdit: boolean = false
  @State private renderedPageX: number = 0
  @State private renderedPageY: number = 0
  @State private renderedPageWidth: number = 0
  @State private renderedPageHeight: number = 0
  @State private renderedPageScale: number = 1
  @State private dragPreviewId: string = ''
  @State private dragPreviewOffsetX: number = 0
  @State private dragPreviewOffsetY: number = 0
  @State private previewPdfVersion: number = 0

  private context: common.UIAbilityContext = getContext(this) as common.UIAbilityContext
  private webController: webview.WebviewController = new webview.WebviewController()
  private documentId: string = ''
  private editMode: string = ''
  private pdfPath: string = ''
  private draftPreviewPdfPath: string = ''
  private pages: PdfEditSessionPage[] = []
  private transformStartX: number = 0
  private transformStartY: number = 0
  private transformStartWidth: number = 0
  private transformStartHeight: number = 0
  private transformStartRotation: number = 0
  private annotationTouchActiveId: string = ''
  private annotationTouchStartX: number = 0
  private annotationTouchStartY: number = 0
  private pendingBlankTextCreate: boolean = false
  private textRegionRequestSerial: number = 0
  private nativeMissingDialogShown: boolean = false
  private isGeneratingDraftPreview: boolean = false
  private isHuaweiOcrInitialized: boolean = false
  private isHuaweiOcrInitAttempted: boolean = false
  private lastTextRegionClickId: string = ''
  private lastTextRegionClickAt: number = 0
  private undoSnapshots: PdfEditAnnotationSnapshot[] = []
  private redoSnapshots: PdfEditAnnotationSnapshot[] = []

  aboutToAppear(): void {
    this.prepareEditor()
  }

  onPageShow(): void {
    this.consumeSignatureScanResult()
  }

  aboutToDisappear(): void {
    void this.setPreferredOrientation(window.Orientation.PORTRAIT)
    void this.releaseHuaweiOcrService()
  }

  private async setPreferredOrientation(orientation: window.Orientation): Promise<void> {
    try {
      const context = getContext(this) as common.UIAbilityContext
      const lastWindow = await window.getLastWindow(context)
      await lastWindow.setPreferredOrientation(orientation)
    } catch (err) {
      console.warn(`[PdfEditPage] 切换窗口方向失败: ${JSON.stringify(err)}`)
    }
  }

  private resetRenderedPageMetrics(): void {
    this.renderedPageX = 0
    this.renderedPageY = 0
    this.renderedPageWidth = 0
    this.renderedPageHeight = 0
    this.renderedPageScale = 1
  }

  private schedulePortraitPreviewRelayout(): void {
    this.resetRenderedPageMetrics()
    setTimeout(() => {
      if (this.isSignatureComposer || !this.isDocumentReady) {
        return
      }
      this.previewPdfVersion = Date.now()
    }, 260)
    setTimeout(() => {
      if (this.isSignatureComposer || !this.isDocumentReady) {
        return
      }
      void this.webController.runJavaScript(`window.setEditorZoom && window.setEditorZoom(${this.previewZoom})`)
      void this.refreshRenderedPageMetrics()
    }, 780)
    setTimeout(() => {
      if (this.isSignatureComposer || !this.isDocumentReady) {
        return
      }
      void this.refreshRenderedPageMetrics()
      if (this.isTextRegionMode()) {
        void this.loadTextRegionsForCurrentPage()
      }
    }, 1220)
  }

  private async restorePortraitEditorAfterSignature(): Promise<void> {
    await this.setPreferredOrientation(window.Orientation.PORTRAIT)
    this.schedulePortraitPreviewRelayout()
  }

  private async prepareEditor(): Promise<void> {
    this.isLoading = true
    this.isDocumentReady = false
    this.statusText = '正在读取 PDF 编辑会话...'
    try {
      const session = this.readSession()
      if (session === null) {
        this.statusText = '未找到 PDF 编辑会话'
        this.isLoading = false
        ToastUtil.show('未找到 PDF 编辑会话')
        return
      }

      this.documentId = session.documentId
      this.editMode = session.editMode
      this.title = this.resolveEditorTitle()
      this.pages = []
      for (let index = 0; index < session.pages.length; index++) {
        this.pages.push(cloneSessionPage(session.pages[index]))
      }
      this.currentPageIndex = this.clampPageIndex(session.currentPageIndex)

      this.pdfPath = normalizeLocalPath(session.sourcePdfPath)
      if (this.pdfPath.length === 0 || !this.isLocalFileReady(this.pdfPath)) {
        this.statusText = 'PDF 文件不存在或不可读取'
        this.isLoading = false
        ToastUtil.show('PDF 文件不可读取')
        return
      }

      this.isDocumentReady = true
      this.checkPdfNativeEditAvailability()
      this.isLoading = false
      this.statusText = this.isPdfiumDirectEditEnabled
        ? 'PDF已打开，可直接编辑结构化文字对象'
        : 'PDF已打开；直接文字编辑需要集成 PDFium'
      AppStorage.setOrCreate(PDF_EDITOR_SESSION_STORAGE_KEY, '')
      this.applyInitialEditMode()
      console.info(`[PdfEditPage] 自研 PDF 编辑器已打开: path=${this.pdfPath}, pages=${this.pages.length}`)
    } catch (err) {
      this.isLoading = false
      this.statusText = 'PDF 编辑器初始化失败'
      console.error(`[PdfEditPage] 初始化失败: ${JSON.stringify(err)}`)
      ToastUtil.show('PDF 编辑器初始化失败')
    }
  }

  private readSession(): PdfEditSessionData | null {
    const sessionStr = AppStorage.get<string>(PDF_EDITOR_SESSION_STORAGE_KEY)
    if (!sessionStr || sessionStr.length === 0) {
      return null
    }

    const parsed = JSON.parse(sessionStr) as PdfEditSessionData
    if (!parsed || parsed.documentId.length === 0) {
      return null
    }

    const session = new PdfEditSessionData()
    session.documentId = parsed.documentId
    session.documentTitle = parsed.documentTitle || ''
    session.sourcePdfPath = parsed.sourcePdfPath || ''
    session.editMode = parsed.editMode || ''
    const parsedPageIndex = parsed.currentPageIndex
    session.currentPageIndex = isNaN(parsedPageIndex) || parsedPageIndex < 0 ? 0 : Math.floor(parsedPageIndex)
    session.pages = []
    if (parsed.pages) {
      for (let index = 0; index < parsed.pages.length; index++) {
        session.pages.push(cloneSessionPage(parsed.pages[index]))
      }
    }
    return session
  }

  private clampPageIndex(pageIndex: number): number {
    if (isNaN(pageIndex) || pageIndex < 0) {
      return 0
    }
    const maxIndex = this.pages.length > 0 ? this.pages.length - 1 : 0
    return Math.max(0, Math.min(Math.floor(pageIndex), maxIndex))
  }

  private resolveEditorTitle(): string {
    if (this.editMode === 'removeWatermark') {
      return 'PDF去水印'
    }
    return 'PDF编辑'
  }

  private applyInitialEditMode(): void {
    if (this.editMode !== 'removeWatermark') {
      return
    }
    this.activePanel = PdfEditPanel.REMOVE_TEXT
    this.statusText = this.isPdfiumDirectEditEnabled ? '点击红框选择并删除文字水印' : '正在 OCR 识别图片文字...'
    setTimeout(() => {
      void this.loadTextRegionsForCurrentPage()
    }, 260)
  }

  private isLocalFileReady(path: string): boolean {
    try {
      const stat = fs.statSync(path)
      return stat.size > 512
    } catch {
      return false
    }
  }

  private getPreviewPdfPath(): string {
    if (this.draftPreviewPdfPath.length > 0 && this.isLocalFileReady(this.draftPreviewPdfPath)) {
      return this.draftPreviewPdfPath
    }
    return this.pdfPath
  }

  private injectPdfToWeb(): void {
    const previewPath = this.getPreviewPdfPath()
    if (!this.isDocumentReady || previewPath.length === 0) {
      return
    }
    this.injectPdfPathToWeb(previewPath, 'auto')
  }

  private injectPdfPathToWeb(previewPath: string, reason: string): void {
    if (!this.isDocumentReady || previewPath.length === 0) {
      return
    }
    try {
      const stat = fs.statSync(previewPath)
      const file = fs.openSync(previewPath, fs.OpenMode.READ_ONLY)
      try {
        const buffer = new ArrayBuffer(stat.size)
        fs.readSync(file.fd, buffer)
        const base64Helper = new util.Base64Helper()
        const base64String = base64Helper.encodeToStringSync(new Uint8Array(buffer))
        this.webController.runJavaScript(`window.loadPdfFromBase64('${base64String}')`)
        if (this.previewZoom > 1.01) {
          setTimeout(() => {
            void this.webController.runJavaScript(`window.setEditorZoom && window.setEditorZoom(${this.previewZoom})`)
          }, 120)
        }
        console.info(`[PdfEditPage] PDF 注入预览完成: reason=${reason}, path=${previewPath}, size=${stat.size}, base64Len=${base64String.length}`)
        setTimeout(() => {
          void this.refreshRenderedPageMetrics()
        }, 520)
        setTimeout(() => {
          if (this.isTextRegionMode()) {
            void this.loadTextRegionsForCurrentPage()
          }
        }, 800)
      } finally {
        fs.closeSync(file)
      }
    } catch (err) {
      console.error(`[PdfEditPage] PDF 注入预览失败: ${JSON.stringify(err)}`)
      this.statusText = 'PDF 预览加载失败'
    }
  }

  private togglePanel(panel: PdfEditPanel): void {
    const wasTextRegionMode = this.isTextRegionMode()
    this.activePanel = this.activePanel === panel ? PdfEditPanel.NONE : panel
    console.info(`[PdfEditPage] 切换编辑面板: panel=${panel}, active=${this.activePanel}, pdfium=${this.isPdfiumDirectEditEnabled}`)
    this.selectedAnnotationId = ''
    this.selectedEditableTextValue = ''
    this.selectedTextRegionId = ''
    this.editingTextRegionId = ''
    this.editingTextValue = ''
    if (this.isTextRegionMode()) {
      this.checkPdfNativeEditAvailability()
      void this.loadTextRegionsForCurrentPage()
    } else {
      this.clearTextRegions()
    }
    if (wasTextRegionMode !== this.isTextRegionMode()) {
      this.previewPdfVersion = Date.now()
    }
  }

  private checkPdfNativeEditAvailability(): void {
    this.isPdfiumDirectEditEnabled = false
    this.nativeTextSupportMessage = 'PDFium 未集成，无法直接编辑 PDF'
    try {
      const enabled = pdfEdit.isPdfiumEnabled()
      if (!enabled) {
        const nativeReason = pdfEdit.getLastError()
        this.nativeTextSupportMessage = 'PDFium 未集成，无法直接编辑 PDF'
        console.warn(`[PdfEditPage] Native PDF 直接编辑不可用: ${nativeReason}`)
        return
      }
      const info: PdfEditDocumentInfo = pdfEdit.openDocument(this.pdfPath)
      if (info.ok && info.pdfiumEnabled) {
        this.isPdfiumDirectEditEnabled = true
        this.nativeTextSupportMessage = ''
        console.info(`[PdfEditPage] Native PDF 直接编辑已启用: pages=${info.pageCount}, path=${info.path}`)
      } else {
        this.nativeTextSupportMessage = info.errorCode === 'pdfium_missing'
          ? 'PDFium 未集成，无法直接编辑 PDF'
          : '当前 PDF 不支持直接文字编辑'
        console.warn(`[PdfEditPage] Native PDF 直接编辑初始化失败: code=${info.errorCode}, message=${info.message}`)
      }
    } catch (err) {
      this.isPdfiumDirectEditEnabled = false
      this.nativeTextSupportMessage = 'Native PDF 直接编辑初始化失败'
      console.warn(`[PdfEditPage] Native PDF 直接编辑初始化异常: ${JSON.stringify(err)}`)
    }
  }

  private handlePdfPageChanged(page: number, total: number): void {
    const nextPageIndex = page > 0 ? page - 1 : 0
    const changed = nextPageIndex !== this.currentPageIndex
    this.currentPageIndex = nextPageIndex
    this.totalPages = total
    if (changed) {
      this.selectedAnnotationId = ''
      this.selectedTextRegionId = ''
      this.editingTextRegionId = ''
      this.editingTextValue = ''
      this.clearTextRegions()
      if (this.isTextRegionMode()) {
        void this.loadTextRegionsForCurrentPage()
      } else {
        void this.refreshRenderedPageMetrics()
      }
    }
  }

  private isTextRegionMode(): boolean {
    return this.activePanel === PdfEditPanel.TEXT || this.activePanel === PdfEditPanel.REMOVE_TEXT
  }

  private isEditingPanelActive(): boolean {
    return this.activePanel !== PdfEditPanel.NONE
  }

  private cancelCurrentEditMode(): void {
    this.commitActiveDragIfNeeded()
    this.activePanel = PdfEditPanel.NONE
    this.selectedAnnotationId = ''
    this.selectedEditableTextValue = ''
    this.selectedTextRegionId = ''
    this.editingTextRegionId = ''
    this.editingTextValue = ''
    this.clearTextRegions()
    this.previewPdfVersion = Date.now()
    this.statusText = '已退出编辑状态'
    console.info('[PdfEditPage] 已取消当前编辑状态，保留已产生的编辑内容')
  }

  private hasInteractiveOverlayAnnotations(): boolean {
    for (let index = 0; index < this.annotations.length; index++) {
      const item = this.annotations[index]
      if (item.pageIndex === this.currentPageIndex &&
        (item.type === 'signature' || item.type === 'signatureImage' || item.type === 'stamp' ||
          item.type === 'presetStamp' || item.type === 'removeText')) {
        return true
      }
    }
    return false
  }

  private shouldEnablePdfWebPreview(): boolean {
    return !this.isSignatureComposer && !this.isTextRegionMode() && !this.hasInteractiveOverlayAnnotations()
  }

  private getTextModePrompt(): string {
    if (this.isLoadingTextRegions) {
      return this.getTextRegionLoadingTitle()
    }
    if (this.textRegions.length === 0) {
      return this.isPdfiumDirectEditEnabled ? '当前页没有可编辑文字对象' : '当前页没有识别到图片文字'
    }
    if (this.hasOcrTextRegions(this.textRegions)) {
      return this.activePanel === PdfEditPanel.REMOVE_TEXT ? '点击红框遮盖图片文字' : '点击蓝框替换图片文字'
    }
    if (this.activePanel === PdfEditPanel.REMOVE_TEXT) {
      if (this.editMode === 'removeWatermark') {
        return '点击红框删除文字水印'
      }
      return '点击红框删除对应文字'
    }
    return '点击蓝框编辑对应文字'
  }

  private getTextRegionTapStatus(): string {
    if (this.hasOcrTextRegions(this.textRegions)) {
      return this.activePanel === PdfEditPanel.REMOVE_TEXT ? '请点击红框遮盖图片文字' : '请点击蓝框替换图片文字'
    }
    return this.isPdfiumDirectEditEnabled ? '请点击 PDF 页面文字进行编辑' : '正在 OCR 识别图片文字...'
  }

  private getTextRegionLoadingTitle(): string {
    if (this.statusText.startsWith('正在 OCR') || this.statusText.startsWith('正在读取当前页文字')) {
      return this.statusText
    }
    if (this.shouldPreferRenderedOcrTextRegions()) {
      return '正在 OCR 识别当前页文字...'
    }
    return '正在读取当前页文字区域...'
  }

  private getTextRegionLoadingDetail(): string {
    if (this.activePanel === PdfEditPanel.REMOVE_TEXT) {
      return '识别完成后会显示可删除红框'
    }
    return '识别完成后会显示可编辑蓝框'
  }

  private getTextModeDetail(): string {
    if (this.textRegions.length === 0) {
      return this.isPdfiumDirectEditEnabled
        ? '图片型 PDF 没有结构化文字对象，会自动尝试 OCR 识别。'
        : '未启用 PDFium 直接编辑，将使用 OCR 识别图片文字并扁平化保存。'
    }
    if (this.hasOcrTextRegions(this.textRegions)) {
      return `OCR 识别到 ${this.textRegions.length} 个图片文字区域，保存时会以遮罩和叠字方式生成新 PDF`
    }
    return this.activePanel === PdfEditPanel.REMOVE_TEXT
      ? this.getRemoveTextModeDetail()
      : `当前页 ${this.textRegions.length} 个可编辑文字对象`
  }

  private getRemoveTextModeDetail(): string {
    if (this.editMode === 'removeWatermark') {
      return `当前页 ${this.textRegions.length} 个可删除文字对象，可逐个点击去除文字水印`
    }
    return `当前页 ${this.textRegions.length} 个可删除文字对象`
  }

  private getPreviewZoomLabel(): string {
    return `${Math.round(this.previewZoom * 100)}%`
  }

  private setPreviewZoom(nextZoom: number): void {
    let targetZoom = nextZoom
    if (Number.isNaN(targetZoom) || targetZoom < 1) {
      targetZoom = 1
    }
    if (targetZoom > 2.2) {
      targetZoom = 2.2
    }
    targetZoom = Math.round(targetZoom * 100) / 100
    if (Math.abs(targetZoom - this.previewZoom) < 0.01) {
      return
    }
    this.previewZoom = targetZoom
    if (this.isDocumentReady) {
      void this.webController.runJavaScript(`window.setEditorZoom && window.setEditorZoom(${targetZoom})`)
      setTimeout(() => {
        void this.refreshRenderedPageMetrics()
      }, 220)
      if (this.isTextRegionMode()) {
        setTimeout(() => {
          void this.loadTextRegionsForCurrentPage()
        }, 420)
      }
    }
  }

  private zoomPreviewIn(): void {
    this.setPreviewZoom(this.previewZoom + 0.25)
  }

  private zoomPreviewOut(): void {
    this.setPreviewZoom(this.previewZoom - 0.25)
  }

  private getTextAssistPrompt(): string {
    if (this.isLoadingTextRegions) {
      return this.getTextRegionLoadingTitle()
    }
    if (this.activePanel === PdfEditPanel.REMOVE_TEXT) {
      if (this.editMode === 'removeWatermark') {
        return '点击红框删除文字水印'
      }
      return '点击红框删除对应文字'
    }
    return this.hasTextAssistInput() ? '编辑选中文字内容' : '点击蓝框编辑对应文字'
  }

  private getTextAssistPanelHeight(): number {
    if (this.activePanel === PdfEditPanel.TEXT && this.hasTextAssistInput()) {
      return 112
    }
    return 58
  }

  private getTextFloatingActionX(): number {
    const width = this.previewAreaWidth > 0 ? this.previewAreaWidth : 360
    return Math.max(16, width - 132)
  }

  private getTextFloatingActionY(): number {
    const height = this.previewAreaHeight > 0 ? this.previewAreaHeight : 560
    return Math.max(16, height - 76)
  }

  private createAnnotationSnapshot(): PdfEditAnnotationSnapshot {
    const snapshot = new PdfEditAnnotationSnapshot()
    snapshot.items = []
    for (let index = 0; index < this.annotations.length; index++) {
      snapshot.items.push(cloneAnnotation(this.annotations[index]))
    }
    return snapshot
  }

  private restoreAnnotationSnapshot(snapshot: PdfEditAnnotationSnapshot): void {
    const nextItems: PdfEditAnnotationItem[] = []
    for (let index = 0; index < snapshot.items.length; index++) {
      nextItems.push(cloneAnnotation(snapshot.items[index]))
    }
    this.annotations = nextItems
    this.selectedAnnotationId = ''
    this.selectedTextRegionId = ''
    this.editingTextRegionId = ''
    this.editingTextValue = ''
    this.hasUnsavedChanges = this.annotations.length > 0
    if (this.isTextRegionMode()) {
      setTimeout(() => {
        void this.loadTextRegionsForCurrentPage()
      }, 60)
    }
  }

  private pushUndoSnapshot(): void {
    this.undoSnapshots.push(this.createAnnotationSnapshot())
    if (this.undoSnapshots.length > 30) {
      this.undoSnapshots.shift()
    }
    this.redoSnapshots = []
    this.refreshUndoRedoState()
  }

  private refreshUndoRedoState(): void {
    this.canUndoEdit = this.undoSnapshots.length > 0
    this.canRedoEdit = this.redoSnapshots.length > 0
  }

  private undoEdit(): void {
    if (this.undoSnapshots.length === 0) {
      return
    }
    const snapshot = this.undoSnapshots.pop()
    if (snapshot === undefined) {
      this.refreshUndoRedoState()
      return
    }
    this.redoSnapshots.push(this.createAnnotationSnapshot())
    this.restoreAnnotationSnapshot(snapshot)
    this.refreshUndoRedoState()
    this.refreshDraftPreviewAfterUndoRedo()
    this.statusText = '已撤销一步编辑'
  }

  private redoEdit(): void {
    if (this.redoSnapshots.length === 0) {
      return
    }
    const snapshot = this.redoSnapshots.pop()
    if (snapshot === undefined) {
      this.refreshUndoRedoState()
      return
    }
    this.undoSnapshots.push(this.createAnnotationSnapshot())
    this.restoreAnnotationSnapshot(snapshot)
    this.refreshUndoRedoState()
    this.refreshDraftPreviewAfterUndoRedo()
    this.statusText = '已恢复一步编辑'
  }

  private refreshDraftPreviewAfterUndoRedo(): void {
    if (!this.isPdfiumDirectEditEnabled) {
      return
    }
    if (this.buildNativeEditOperations().length > 0) {
      void this.refreshDraftPdfPreviewAfterTextEdit()
      return
    }
    this.resetDraftPdfPreview('undo-redo-empty')
    if (this.isTextRegionMode()) {
      setTimeout(() => {
        void this.loadTextRegionsForCurrentPage()
      }, 180)
    }
  }

  private resetDraftPdfPreview(reason: string): void {
    this.draftPreviewPdfPath = ''
    this.previewPdfVersion = Date.now()
    this.injectPdfToWeb()
    setTimeout(() => {
      this.injectPdfToWeb()
    }, 260)
    console.info(`[PdfEditPage] 已恢复原 PDF 预览: reason=${reason}`)
  }

  private showNativeDirectEditBlockedDialog(): void {
    if (this.nativeMissingDialogShown) {
      return
    }
    this.nativeMissingDialogShown = true
    AlertDialog.show({
      title: '直接文字编辑未启用',
      message: '文字/删文字已切换为 Native PDF 直接编辑模式，但当前安装包没有集成 PDFium。请放入 entry/src/main/cpp/thirdparty/pdfium/arm64-v8a/include 与 lib/libpdfium.so 后重新构建，否则不会显示可编辑文字框。',
      primaryButton: {
        value: '知道了',
        action: () => {
        }
      }
    })
  }

  private shouldShowTextModeEmptyState(): boolean {
    return this.isTextRegionMode() && !this.isLoadingTextRegions && this.textRegions.length === 0
  }

  private clearTextRegions(): void {
    this.textRegions = []
    this.textRegionsPageIndex = -1
    this.isLoadingTextRegions = false
    this.textLayerPageWidth = 0
    this.textLayerPageHeight = 0
  }

  private shouldPreferRenderedOcrTextRegions(): boolean {
    if (this.activePanel === PdfEditPanel.REMOVE_TEXT) {
      return true
    }
    return !this.isPdfiumDirectEditEnabled
  }

  private async loadTextRegionsForCurrentPage(): Promise<void> {
    if (!this.isDocumentReady || !this.isTextRegionMode()) {
      return
    }
    const requestPageIndex = this.currentPageIndex
    this.textRegionRequestSerial += 1
    const requestSerial = this.textRegionRequestSerial
    this.isLoadingTextRegions = true
    this.textRegions = []
    this.textRegionsPageIndex = requestPageIndex
    this.selectedTextRegionId = ''
    this.editingTextRegionId = ''
    this.editingTextValue = ''
    const preferRenderedOcr = this.shouldPreferRenderedOcrTextRegions()
    this.statusText = preferRenderedOcr ? '正在 OCR 识别当前页文字...' : '正在读取当前页文字区域...'
    try {
      await this.refreshRenderedPageMetrics()
      let payload = new PdfTextRegionPayload()
      if (preferRenderedOcr) {
        console.info(`[PdfEditPage] 使用渲染页 OCR 坐标读取文字区域 page=${requestPageIndex}, panel=${this.activePanel}`)
        payload = await this.readOcrTextRegionsForPage(requestPageIndex, 1, 1, true)
      }
      if (payload.regions.length === 0 && !preferRenderedOcr) {
        payload = await this.readTextRegionsOnce(requestPageIndex)
      }
      if (payload.regions.length === 0 && !preferRenderedOcr && this.isPdfiumDirectEditEnabled) {
        await this.sleep(240)
        if (requestSerial === this.textRegionRequestSerial && requestPageIndex === this.currentPageIndex) {
          payload = await this.readTextRegionsOnce(requestPageIndex)
        }
      }
      if (payload.regions.length === 0 &&
        !preferRenderedOcr &&
        requestSerial === this.textRegionRequestSerial &&
        requestPageIndex === this.currentPageIndex &&
        this.isTextRegionMode()) {
        this.statusText = '正在 OCR 识别当前渲染页文字...'
        payload = await this.readOcrTextRegionsForPage(requestPageIndex, payload.pageWidth, payload.pageHeight, true)
      }
      if (requestSerial !== this.textRegionRequestSerial || requestPageIndex !== this.currentPageIndex || !this.isTextRegionMode()) {
        return
      }
      this.textLayerPageWidth = payload.pageWidth
      this.textLayerPageHeight = payload.pageHeight
      const candidateRegions: PdfTextRegionItem[] = []
      for (let index = 0; index < payload.regions.length; index++) {
        const region = payload.regions[index]
        if (region.pageIndex === requestPageIndex && !this.hasDeletedTextOperationForRegion(region.id)) {
          candidateRegions.push(cloneTextRegion(region))
        }
      }
      const nextRegions: PdfTextRegionItem[] = this.sanitizeTextRegions(candidateRegions)
      this.textRegions = nextRegions
      this.textRegionsPageIndex = requestPageIndex
      if (nextRegions.length > 0) {
        this.statusText = this.hasOcrTextRegions(nextRegions)
          ? `OCR 已识别当前页 ${nextRegions.length} 个图片文字区域`
          : `已识别当前页 ${nextRegions.length} 个文字区域`
      } else {
        this.statusText = '当前页没有识别到可编辑文字'
      }
      console.info(`[PdfEditPage] 文字区域读取完成 page=${requestPageIndex}, regions=${nextRegions.length}, pageSize=${payload.pageWidth}x${payload.pageHeight}, directEngine=${this.isPdfiumDirectEditEnabled}`)
    } catch (err) {
      console.warn(`[PdfEditPage] 文字区域读取失败: ${JSON.stringify(err)}`)
      this.textRegions = []
      this.statusText = '文字区域读取失败'
    } finally {
      if (requestSerial === this.textRegionRequestSerial) {
        this.isLoadingTextRegions = false
      }
    }
  }

  private async readTextRegionsOnce(pageIndex: number): Promise<PdfTextRegionPayload> {
    const payload = new PdfTextRegionPayload()
    if (!this.isPdfiumDirectEditEnabled) {
      this.nativeTextSupportMessage = this.nativeTextSupportMessage.length > 0
        ? this.nativeTextSupportMessage
        : 'PDFium 未集成，无法直接编辑 PDF'
      payload.pageWidth = 1
      payload.pageHeight = 1
      return payload
    }
    const pageInfo: PdfNativePageInfo = pdfEdit.getPageInfo(this.pdfPath, pageIndex)
    if (pageInfo.ok && pageInfo.pageWidth > 0 && pageInfo.pageHeight > 0) {
      payload.pageWidth = pageInfo.pageWidth
      payload.pageHeight = pageInfo.pageHeight
    } else {
      console.warn(`[PdfEditPage] Native 页面信息读取失败 page=${pageIndex}, code=${pageInfo.errorCode}, message=${pageInfo.message}`)
    }
    const nativeRegions: PdfNativeTextObject[] = pdfEdit.getPageTextObjects(this.pdfPath, pageIndex)
    for (let index = 0; index < nativeRegions.length; index++) {
      const source = nativeRegions[index]
      const region = this.convertNativeTextObject(source, pageIndex, index)
      if (payload.pageWidth <= 0 && region.pdfPageWidth > 0) {
        payload.pageWidth = region.pdfPageWidth
      }
      if (payload.pageHeight <= 0 && region.pdfPageHeight > 0) {
        payload.pageHeight = region.pdfPageHeight
      }
      if (region.text.length > 0 && region.width > 0.001 && region.height > 0.001) {
        payload.regions.push(region)
      }
    }
    if (payload.pageWidth <= 0) {
      payload.pageWidth = 1
    }
    if (payload.pageHeight <= 0) {
      payload.pageHeight = 1
    }
    return payload
  }

  private convertNativeTextObject(source: PdfNativeTextObject, pageIndex: number, index: number): PdfTextRegionItem {
    const region = new PdfTextRegionItem()
    region.id = source.id.length > 0 ? source.id : `native_text_${pageIndex}_${index}`
    region.pageIndex = pageIndex
    region.text = source.text
    region.confidence = source.confidence > 0 ? source.confidence : 1
    region.source = source.source.length > 0 ? source.source : 'nativePdfText'
    region.pdfX = source.x
    region.pdfY = source.y
    region.pdfWidth = source.width
    region.pdfHeight = source.height
    region.pdfPageWidth = source.pageWidth
    region.pdfPageHeight = source.pageHeight
    region.canDirectEdit = true
    if (source.pageWidth > 1 && source.pageHeight > 1) {
      const normalizedLeft = this.clamp01(source.x / source.pageWidth)
      const normalizedTop = this.clamp01(source.y / source.pageHeight)
      const normalizedRight = this.clamp01((source.x + source.width) / source.pageWidth)
      const normalizedBottom = this.clamp01((source.y + source.height) / source.pageHeight)
      region.x = normalizedLeft
      region.y = normalizedTop
      region.width = Math.max(0, normalizedRight - normalizedLeft)
      region.height = Math.max(0, normalizedBottom - normalizedTop)
    } else {
      region.x = this.clamp01(source.x)
      region.y = this.clamp01(source.y)
      region.width = this.clamp01(source.width)
      region.height = this.clamp01(source.height)
      region.pdfPageWidth = 1
      region.pdfPageHeight = 1
    }
    return region
  }

  private async readOcrTextRegionsForPage(pageIndex: number, fallbackPageWidth: number, fallbackPageHeight: number, useRenderedPage: boolean): Promise<PdfTextRegionPayload> {
    const payload = new PdfTextRegionPayload()
    payload.pageWidth = fallbackPageWidth > 1 ? fallbackPageWidth : 1
    payload.pageHeight = fallbackPageHeight > 1 ? fallbackPageHeight : 1
    let pixelMap: image.PixelMap | null = null
    try {
      const imagePath = await this.prepareOcrPageImagePath(pageIndex, useRenderedPage)
      if (imagePath.length === 0) {
        console.warn(`[PdfEditPage] OCR 页面图片为空 page=${pageIndex}`)
        return payload
      }
      const ocrReady = await this.ensureHuaweiOcrServiceReady()
      if (!ocrReady) {
        console.warn(`[PdfEditPage] 华为 OCR 服务不可用 page=${pageIndex}`)
        return payload
      }
      pixelMap = await ImageUtil.loadFromFile(imagePath, { maxWidth: 4096, maxHeight: 4096 })
      if (pixelMap === null) {
        console.warn(`[PdfEditPage] OCR 页面图片解码失败 page=${pageIndex}, path=${imagePath}`)
        return payload
      }
      const imageInfo = await pixelMap.getImageInfo()
      const imageWidth = imageInfo.size.width > 1 ? imageInfo.size.width : 1
      const imageHeight = imageInfo.size.height > 1 ? imageInfo.size.height : 1
      if (payload.pageWidth <= 1) {
        payload.pageWidth = imageWidth
      }
      if (payload.pageHeight <= 1) {
        payload.pageHeight = imageHeight
      }
      const visionInfo: textRecognition.VisionInfo = {
        pixelMap: pixelMap
      }
      const textConfiguration: textRecognition.TextRecognitionConfiguration = {
        isDirectionDetectionSupported: false
      }
      const result: textRecognition.TextRecognitionResult = await textRecognition.recognizeText(visionInfo, textConfiguration)
      if (result.value.trim().length === 0) {
        console.warn(`[PdfEditPage] 华为 OCR 未识别到文字 page=${pageIndex}`)
        return payload
      }
      this.appendHuaweiOcrLineRegions(payload, pageIndex, result, imageWidth, imageHeight)
      if (payload.regions.length === 0) {
        this.appendPlainOcrTextRegions(payload, pageIndex, result.value)
      }
      console.info(`[PdfEditPage] 华为 OCR 识别完成 page=${pageIndex}, regions=${payload.regions.length}, imageSize=${imageWidth}x${imageHeight}, renderedPage=${useRenderedPage}`)
    } catch (err) {
      console.warn(`[PdfEditPage] 华为 OCR 识别失败 page=${pageIndex}, err=${JSON.stringify(err)}`)
    } finally {
      if (pixelMap !== null) {
        pixelMap.release()
      }
    }
    return payload
  }

  private async ensureHuaweiOcrServiceReady(): Promise<boolean> {
    if (this.isHuaweiOcrInitialized) {
      return true
    }
    if (!canIUse('SystemCapability.AI.OCR.TextRecognition')) {
      console.warn('[PdfEditPage] 当前设备不支持华为 OCR 文字识别能力')
      return false
    }
    if (this.isHuaweiOcrInitAttempted) {
      return false
    }
    this.isHuaweiOcrInitAttempted = true
    try {
      const initResult = await textRecognition.init()
      this.isHuaweiOcrInitialized = initResult
      console.info(`[PdfEditPage] 华为 OCR 初始化结果=${initResult}`)
      return initResult
    } catch (err) {
      console.warn(`[PdfEditPage] 华为 OCR 初始化失败: ${JSON.stringify(err)}`)
      this.isHuaweiOcrInitialized = false
      return false
    }
  }

  private async releaseHuaweiOcrService(): Promise<void> {
    if (!this.isHuaweiOcrInitialized) {
      return
    }
    try {
      await textRecognition.release()
      console.info('[PdfEditPage] 华为 OCR 已释放')
    } catch (err) {
      console.warn(`[PdfEditPage] 华为 OCR 释放失败: ${JSON.stringify(err)}`)
    }
    this.isHuaweiOcrInitialized = false
    this.isHuaweiOcrInitAttempted = false
  }

  private async prepareOcrPageImagePath(pageIndex: number, useRenderedPage: boolean): Promise<string> {
    if (useRenderedPage) {
      return await this.renderPdfPageImageForOcr(pageIndex)
    }
    if (pageIndex >= 0 && pageIndex < this.pages.length) {
      const page = this.pages[pageIndex]
      try {
        const localPath = await this.preparePageImagePath(page, pageIndex, Date.now())
        if (localPath.length > 0) {
          return localPath
        }
      } catch (err) {
        console.warn(`[PdfEditPage] OCR 原图准备失败，将使用 PDF 页面渲染兜底 page=${pageIndex}, err=${JSON.stringify(err)}`)
      }
    }
    return await this.renderPdfPageImageForOcr(pageIndex)
  }

  private async renderPdfPageImageForOcr(pageIndex: number): Promise<string> {
    try {
      await this.webController.runJavaScript(
        `window._pdfEditOcrReady = false; window._pdfEditOcrResult = '';
         window.renderPageToBase64(${pageIndex + 1}, 2.0, 0.94).then(function(r) {
           window._pdfEditOcrResult = r || ''; window._pdfEditOcrReady = true;
         }).catch(function(e) {
           window._pdfEditOcrResult = ''; window._pdfEditOcrReady = true;
         });`
      )
      let base64Jpeg = ''
      for (let poll = 0; poll < 40; poll++) {
        await this.sleep(250)
        const readyStr = await this.webController.runJavaScript('window._pdfEditOcrReady')
        if (readyStr === 'true') {
          base64Jpeg = await this.webController.runJavaScript('window._pdfEditOcrResult')
          break
        }
      }
      const cleanBase64 = this.normalizeRunJavaScriptString(base64Jpeg)
      if (cleanBase64.startsWith('NODOC') || cleanBase64.startsWith('RENDER_ERROR')) {
        console.warn(`[PdfEditPage] OCR 页面渲染不可用 page=${pageIndex}, result=${cleanBase64}`)
        return ''
      }
      if (cleanBase64.length < 100) {
        return ''
      }
      const base64Helper = new util.Base64Helper()
      const imageBytes = base64Helper.decodeSync(cleanBase64)
      const outputPath = `${this.context.cacheDir}/pdf_edit_ocr_page_${Date.now()}_p${pageIndex}.jpg`
      this.writeBinaryToFile(outputPath, this.copyBytesToArrayBuffer(imageBytes))
      return outputPath
    } catch (err) {
      console.warn(`[PdfEditPage] 渲染 OCR 页面图片失败 page=${pageIndex}, err=${JSON.stringify(err)}`)
      return ''
    }
  }

  private appendHuaweiOcrLineRegions(
    payload: PdfTextRegionPayload,
    pageIndex: number,
    result: textRecognition.TextRecognitionResult,
    imageWidth: number,
    imageHeight: number
  ): void {
    let regionIndex = 0
    for (let blockIndex = 0; blockIndex < result.blocks.length; blockIndex++) {
      const block = result.blocks[blockIndex]
      for (let lineIndex = 0; lineIndex < block.lines.length; lineIndex++) {
        if (regionIndex >= PDF_OCR_MAX_TEXT_REGIONS) {
          return
        }
        const line = block.lines[lineIndex]
        const appended = this.appendHuaweiOcrLineRegion(payload, pageIndex, line, imageWidth, imageHeight, regionIndex)
        if (appended) {
          regionIndex += 1
        }
      }
    }
  }

  private appendHuaweiOcrLineRegion(
    payload: PdfTextRegionPayload,
    pageIndex: number,
    line: textRecognition.TextLine,
    imageWidth: number,
    imageHeight: number,
    regionIndex: number
  ): boolean {
    const text = line.value.trim()
    if (text.length === 0 || line.cornerPoints.length === 0) {
      return false
    }
    let minX = imageWidth
    let minY = imageHeight
    let maxX = 0
    let maxY = 0
    for (let pointIndex = 0; pointIndex < line.cornerPoints.length; pointIndex++) {
      const point = line.cornerPoints[pointIndex]
      minX = Math.min(minX, point.x)
      minY = Math.min(minY, point.y)
      maxX = Math.max(maxX, point.x)
      maxY = Math.max(maxY, point.y)
    }
    if (maxX <= minX || maxY <= minY) {
      return false
    }
    const pageWidth = payload.pageWidth > 1 ? payload.pageWidth : imageWidth
    const pageHeight = payload.pageHeight > 1 ? payload.pageHeight : imageHeight
    const boxWidth = maxX - minX
    const boxHeight = maxY - minY
    const padX = Math.max(2, Math.min(16, Math.max(boxWidth * 0.04, boxHeight * 0.18)))
    const padY = Math.max(1, Math.min(10, boxHeight * 0.18))
    const left = this.clamp01((minX - padX) / imageWidth)
    const top = this.clamp01((minY - padY) / imageHeight)
    const right = this.clamp01((maxX + padX) / imageWidth)
    const bottom = this.clamp01((maxY + padY) / imageHeight)
    const region = new PdfTextRegionItem()
    region.id = `${PDF_OCR_TEXT_REGION_PREFIX}${pageIndex}_${regionIndex}`
    region.pageIndex = pageIndex
    region.text = text
    region.source = 'ocrImageText'
    region.confidence = 1
    region.canDirectEdit = false
    region.x = left
    region.y = top
    region.width = Math.max(0.001, right - left)
    region.height = Math.max(0.001, bottom - top)
    region.pdfPageWidth = pageWidth
    region.pdfPageHeight = pageHeight
    region.pdfX = region.x * pageWidth
    region.pdfY = region.y * pageHeight
    region.pdfWidth = region.width * pageWidth
    region.pdfHeight = region.height * pageHeight
    payload.regions.push(region)
    return true
  }

  private appendPlainOcrTextRegions(payload: PdfTextRegionPayload, pageIndex: number, rawText: string): void {
    const lines = rawText.split('\n')
    const paragraphs: string[] = []
    for (let index = 0; index < lines.length; index++) {
      const text = lines[index].trim()
      if (text.length > 0) {
        paragraphs.push(text)
      }
    }
    const count = Math.min(paragraphs.length, PDF_OCR_MAX_TEXT_REGIONS)
    if (count <= 0) {
      return
    }
    const top = 0.07
    const usableHeight = 0.86
    const bandHeight = usableHeight / count
    const pageWidth = payload.pageWidth > 1 ? payload.pageWidth : 1
    const pageHeight = payload.pageHeight > 1 ? payload.pageHeight : 1
    for (let index = 0; index < count; index++) {
      const text = paragraphs[index]
      const regionHeight = Math.max(0.035, Math.min(0.18, bandHeight * 0.72))
      const region = new PdfTextRegionItem()
      region.id = `${PDF_OCR_TEXT_REGION_PREFIX}${pageIndex}_${index}`
      region.pageIndex = pageIndex
      region.text = text
      region.source = 'ocrImageText'
      region.confidence = 0.45
      region.canDirectEdit = false
      region.x = 0.06
      region.y = this.clamp01(top + bandHeight * index + Math.max(0, (bandHeight - regionHeight) * 0.5))
      region.width = 0.88
      region.height = this.clamp01(regionHeight)
      region.pdfPageWidth = pageWidth
      region.pdfPageHeight = pageHeight
      region.pdfX = region.x * pageWidth
      region.pdfY = region.y * pageHeight
      region.pdfWidth = region.width * pageWidth
      region.pdfHeight = region.height * pageHeight
      payload.regions.push(region)
    }
  }

  private sanitizeTextRegions(source: PdfTextRegionItem[]): PdfTextRegionItem[] {
    const stats: PdfTextRegionFilterStat[] = []
    for (let index = 0; index < source.length; index++) {
      const normalized = this.normalizeTextForRegionFilter(source[index].text)
      if (normalized.length === 0) {
        continue
      }
      let matched = false
      for (let statIndex = 0; statIndex < stats.length; statIndex++) {
        if (stats[statIndex].text === normalized) {
          stats[statIndex].count += 1
          matched = true
          break
        }
      }
      if (!matched) {
        const stat = new PdfTextRegionFilterStat()
        stat.text = normalized
        stat.count = 1
        stats.push(stat)
      }
    }

    const result: PdfTextRegionItem[] = []
    let filteredCount = 0
    for (let index = 0; index < source.length; index++) {
      const region = source[index]
      const normalized = this.normalizeTextForRegionFilter(region.text)
      const repeatCount = this.getRegionTextRepeatCount(stats, normalized)
      if (this.shouldKeepTextRegionAfterFilter(region, normalized, repeatCount)) {
        result.push(this.compactDenseTextRegion(region, normalized))
      } else {
        filteredCount += 1
      }
    }
    if (filteredCount > 0) {
      console.info(`[PdfEditPage] 文字区域降噪: source=${source.length}, kept=${result.length}, filtered=${filteredCount}`)
    }
    return result
  }

  private normalizeTextForRegionFilter(value: string): string {
    return value.trim().replace(/\s/g, '').toLowerCase()
  }

  private compactDenseTextRegion(region: PdfTextRegionItem, normalizedText: string): PdfTextRegionItem {
    const next = cloneTextRegion(region)
    if (!this.isOcrTextRegion(next) && next.source !== 'pdfTextLayer') {
      return next
    }
    const textLength = Math.max(1, normalizedText.length)
    let maxWidth = 0
    if (textLength <= 2) {
      maxWidth = Math.max(0.008, next.height * 2.6)
    } else if (textLength <= 4) {
      maxWidth = Math.max(0.012, next.height * (textLength * 0.85 + 1.2))
    }
    if (maxWidth <= 0 || next.width <= maxWidth) {
      return next
    }
    const centerX = next.x + next.width * 0.5
    next.width = Math.max(0.003, Math.min(next.width, maxWidth))
    next.x = this.clamp01(centerX - next.width * 0.5)
    if (next.x + next.width > 1) {
      next.x = Math.max(0, 1 - next.width)
    }
    if (next.pdfPageWidth > 1) {
      next.pdfX = next.x * next.pdfPageWidth
      next.pdfWidth = next.width * next.pdfPageWidth
    }
    return next
  }

  private getRegionTextRepeatCount(stats: PdfTextRegionFilterStat[], text: string): number {
    for (let index = 0; index < stats.length; index++) {
      if (stats[index].text === text) {
        return stats[index].count
      }
    }
    return 0
  }

  private shouldKeepTextRegionAfterFilter(region: PdfTextRegionItem, normalizedText: string, repeatCount: number): boolean {
    if (normalizedText.length === 0 || normalizedText === '...' || normalizedText === '…') {
      return false
    }
    if (region.width <= 0.001 || region.height <= 0.001) {
      return false
    }
    const area = region.width * region.height
    if (this.isOcrTextRegion(region)) {
      return area <= 0.35
    }
    if (area > 0.08) {
      return false
    }
    if (repeatCount >= 4 && this.isLikelyWatermarkText(normalizedText)) {
      return false
    }
    if (region.height > 0.18 && region.width > 0.055 && normalizedText.length <= 24 &&
      this.isLikelyWatermarkText(normalizedText)) {
      return false
    }
    if (region.width > 0.78 && normalizedText.length <= 18 && this.isLikelyWatermarkText(normalizedText)) {
      return false
    }
    return true
  }

  private isLikelyWatermarkText(normalizedText: string): boolean {
    if (normalizedText.indexOf('ncss') >= 0 || normalizedText.indexOf('学信') >= 0) {
      return true
    }
    if (normalizedText.indexOf('.cn') >= 0 && normalizedText.length <= 16) {
      return true
    }
    return false
  }

  private normalizeRunJavaScriptString(value: string): string {
    let text = value || ''
    if (text.length >= 2 && text.startsWith('"') && text.endsWith('"')) {
      try {
        text = JSON.parse(text) as string
      } catch {
        text = text.substring(1, text.length - 1)
      }
    }
    return text
  }

  private parseRenderedPageMetrics(value: string): PdfRenderedPageMetrics {
    const metrics = new PdfRenderedPageMetrics()
    const normalized = this.normalizeRunJavaScriptString(value)
    if (normalized.length === 0) {
      return metrics
    }
    try {
      const parsed = JSON.parse(normalized) as PdfRenderedPageMetrics
      if (!parsed) {
        return metrics
      }
      if (typeof parsed.x === 'number' && !Number.isNaN(parsed.x)) {
        metrics.x = parsed.x
      }
      if (typeof parsed.y === 'number' && !Number.isNaN(parsed.y)) {
        metrics.y = parsed.y
      }
      if (typeof parsed.width === 'number' && !Number.isNaN(parsed.width)) {
        metrics.width = parsed.width
      }
      if (typeof parsed.height === 'number' && !Number.isNaN(parsed.height)) {
        metrics.height = parsed.height
      }
      if (typeof parsed.scale === 'number' && !Number.isNaN(parsed.scale) && parsed.scale > 0) {
        metrics.scale = parsed.scale
      }
      if (typeof parsed.pageWidth === 'number' && !Number.isNaN(parsed.pageWidth)) {
        metrics.pageWidth = parsed.pageWidth
      }
      if (typeof parsed.pageHeight === 'number' && !Number.isNaN(parsed.pageHeight)) {
        metrics.pageHeight = parsed.pageHeight
      }
    } catch (err) {
      console.warn(`[PdfEditPage] 解析 PDF 页面渲染矩形失败: ${JSON.stringify(err)}`)
    }
    return metrics
  }

  private applyRenderedPageMetrics(metrics: PdfRenderedPageMetrics): void {
    if (metrics.width <= 1 || metrics.height <= 1) {
      return
    }
    this.renderedPageX = metrics.x
    this.renderedPageY = metrics.y
    this.renderedPageWidth = metrics.width
    this.renderedPageHeight = metrics.height
    this.renderedPageScale = metrics.scale > 0 ? metrics.scale : 1
    if (metrics.pageWidth > 1) {
      this.textLayerPageWidth = metrics.pageWidth
    }
    if (metrics.pageHeight > 1) {
      this.textLayerPageHeight = metrics.pageHeight
    }
  }

  private async refreshRenderedPageMetrics(): Promise<void> {
    if (!this.isDocumentReady) {
      return
    }
    try {
      const pageNum = this.currentPageIndex + 1
      const result = await this.webController.runJavaScript(`window.getRenderedPageMetrics ? window.getRenderedPageMetrics(${pageNum}) : ''`)
      const metrics = this.parseRenderedPageMetrics(result)
      this.applyRenderedPageMetrics(metrics)
      if (metrics.width > 1 && metrics.height > 1) {
        console.info(`[PdfEditPage] 页面渲染矩形同步 page=${this.currentPageIndex}, rect=${Math.round(metrics.x)},${Math.round(metrics.y)},${Math.round(metrics.width)}x${Math.round(metrics.height)}, pdf=${Math.round(metrics.pageWidth)}x${Math.round(metrics.pageHeight)}, scale=${metrics.scale}`)
      }
    } catch (err) {
      console.warn(`[PdfEditPage] 读取 PDF 页面渲染矩形失败: ${JSON.stringify(err)}`)
    }
  }

  private clamp01(value: number): number {
    if (Number.isNaN(value) || value < 0) {
      return 0
    }
    if (value > 1) {
      return 1
    }
    return value
  }

  private sleep(ms: number): Promise<void> {
    return new Promise<void>((resolve: () => void) => {
      setTimeout(() => {
        resolve()
      }, ms)
    })
  }

  private resolveTextLayerDisplayRect(): PdfEditRenderRect {
    const rect = new PdfEditRenderRect()
    if (this.renderedPageWidth > 1 && this.renderedPageHeight > 1) {
      rect.x = this.renderedPageX
      rect.y = this.renderedPageY
      rect.width = this.renderedPageWidth
      rect.height = this.renderedPageHeight
      rect.scale = this.renderedPageScale > 0 ? this.renderedPageScale : 1
      return rect
    }
    const containerWidth = this.previewAreaWidth > 1 ? this.previewAreaWidth : 360
    const containerHeight = this.previewAreaHeight > 1 ? this.previewAreaHeight : 640
    const pageWidth = this.textLayerPageWidth > 1 ? this.textLayerPageWidth : containerWidth
    const pageHeight = this.textLayerPageHeight > 1 ? this.textLayerPageHeight : containerHeight
    const scale = Math.min(containerWidth / pageWidth, containerHeight / pageHeight) * this.previewZoom
    rect.width = pageWidth * scale
    rect.height = pageHeight * scale
    rect.x = (containerWidth - rect.width) / 2
    rect.y = (containerHeight - rect.height) / 2
    rect.scale = scale
    return rect
  }

  private getTextRegionX(region: PdfTextRegionItem): number {
    const rect = this.resolveTextLayerDisplayRect()
    return rect.x + region.x * rect.width
  }

  private getTextRegionY(region: PdfTextRegionItem): number {
    const rect = this.resolveTextLayerDisplayRect()
    return rect.y + region.y * rect.height
  }

  private getTextRegionLocalX(region: PdfTextRegionItem): number {
    const rect = this.resolveTextLayerDisplayRect()
    return region.x * rect.width
  }

  private getTextRegionLocalY(region: PdfTextRegionItem): number {
    const rect = this.resolveTextLayerDisplayRect()
    return region.y * rect.height
  }

  private getTextRegionWidth(region: PdfTextRegionItem): number {
    const rect = this.resolveTextLayerDisplayRect()
    return Math.max(4, region.width * rect.width)
  }

  private getTextRegionHeight(region: PdfTextRegionItem): number {
    const rect = this.resolveTextLayerDisplayRect()
    return Math.max(4, region.height * rect.height)
  }

  private getTextRegionInsetX(): number {
    return 0
  }

  private getTextRegionInsetY(): number {
    return 0
  }

  private getTextRegionPadX(region: PdfTextRegionItem): number {
    const width = this.getTextRegionWidth(region)
    const height = this.getTextRegionHeight(region)
    const textLength = Math.max(1, region.text.trim().length)
    if (this.isOcrTextRegion(region) || region.source === 'pdfTextLayer') {
      if (textLength <= 2) {
        return Math.max(1.5, Math.min(4, height * 0.18))
      }
      if (textLength <= 8) {
        return Math.max(1.5, Math.min(5, Math.max(width * 0.035, height * 0.16)))
      }
      return Math.max(1, Math.min(4, Math.max(width * 0.018, height * 0.10)))
    }
    if (textLength <= 2) {
      return Math.max(3, Math.min(8, Math.max(width * 0.18, height * 0.32)))
    }
    if (textLength <= 6) {
      return Math.max(2, Math.min(7, Math.max(width * 0.08, height * 0.22)))
    }
    if (textLength <= 18) {
      return Math.max(1.5, Math.min(6, Math.max(width * 0.04, height * 0.16)))
    }
    return Math.max(1.5, Math.min(4, Math.max(width * 0.012, height * 0.10)))
  }

  private getTextRegionPadY(region: PdfTextRegionItem): number {
    const height = this.getTextRegionHeight(region)
    const textLength = Math.max(1, region.text.trim().length)
    if (this.isOcrTextRegion(region) || region.source === 'pdfTextLayer') {
      if (textLength <= 2) {
        return Math.max(1, Math.min(3, height * 0.12))
      }
      return Math.max(1, Math.min(4, height * 0.12))
    }
    if (textLength <= 2) {
      return Math.max(1.5, Math.min(5, height * 0.18))
    }
    if (textLength <= 18) {
      return Math.max(1.2, Math.min(4, height * 0.12))
    }
    return Math.max(1, Math.min(3, height * 0.08))
  }

  private getTextRegionHitPadding(region: PdfTextRegionItem): number {
    const height = this.getTextRegionHeight(region)
    if (this.isOcrTextRegion(region) || region.source === 'pdfTextLayer') {
      return Math.max(4, Math.min(10, height * 0.42))
    }
    return Math.max(this.getTextRegionPadX(region), Math.min(16, height * 0.50))
  }

  private getTextRegionDrawLocalX(region: PdfTextRegionItem): number {
    return this.getTextRegionLocalX(region) + this.getTextRegionInsetX() - this.getTextRegionPadX(region)
  }

  private getTextRegionDrawLocalY(region: PdfTextRegionItem): number {
    return this.getTextRegionLocalY(region) + this.getTextRegionInsetY() - this.getTextRegionPadY(region)
  }

  private getTextRegionDrawWidth(region: PdfTextRegionItem): number {
    return Math.max(2, this.getTextRegionWidth(region) - this.getTextRegionInsetX() * 2 + this.getTextRegionPadX(region) * 2)
  }

  private getTextRegionDrawHeight(region: PdfTextRegionItem): number {
    return Math.max(2, this.getTextRegionHeight(region) - this.getTextRegionInsetY() * 2 + this.getTextRegionPadY(region) * 2)
  }

  private getTextRegionKey(region: PdfTextRegionItem): string {
    return `${region.id}_${Math.round(region.x * 10000)}_${Math.round(region.y * 10000)}`
  }

  private shouldRenderTextRegion(region: PdfTextRegionItem): boolean {
    if (this.selectedTextRegionId === region.id || this.editingTextRegionId === region.id) {
      return true
    }
    const text = region.text.trim()
    if (text.length === 0 || text === '...' || text === '…') {
      return false
    }
    const width = this.getTextRegionWidth(region)
    const height = this.getTextRegionHeight(region)
    return width >= 5 && height >= 3
  }

  private findTextRegionAt(x: number, y: number): PdfTextRegionItem | null {
    for (let index = this.textRegions.length - 1; index >= 0; index--) {
      const region = this.textRegions[index]
      if (region.pageIndex !== this.currentPageIndex) {
        continue
      }
      const regionX = this.getTextRegionX(region)
      const regionY = this.getTextRegionY(region)
      const regionWidth = this.getTextRegionWidth(region)
      const regionHeight = this.getTextRegionHeight(region)
      const hitPadding = this.getTextRegionHitPadding(region)
      if (x >= regionX - hitPadding && x <= regionX + regionWidth + hitPadding &&
        y >= regionY - hitPadding && y <= regionY + regionHeight + hitPadding) {
        return region
      }
    }
    return this.hitTestNativeTextRegionAt(x, y)
  }

  private hitTestNativeTextRegionAt(x: number, y: number): PdfTextRegionItem | null {
    if (!this.isPdfiumDirectEditEnabled || this.pdfPath.length === 0) {
      return null
    }
    const rect = this.resolveTextLayerDisplayRect()
    if (rect.width <= 1 || rect.height <= 1) {
      return null
    }
    if (x < rect.x || x > rect.x + rect.width || y < rect.y || y > rect.y + rect.height) {
      return null
    }
    const pageWidth = this.textLayerPageWidth > 1 ? this.textLayerPageWidth : 1
    const pageHeight = this.textLayerPageHeight > 1 ? this.textLayerPageHeight : 1
    const pdfX = ((x - rect.x) / rect.width) * pageWidth
    const pdfY = ((y - rect.y) / rect.height) * pageHeight
    try {
      const nativeRegion: PdfNativeTextObject | null = pdfEdit.hitTestText(this.pdfPath, this.currentPageIndex, pdfX, pdfY)
      if (nativeRegion === null) {
        return null
      }
      return this.convertNativeTextObject(nativeRegion, this.currentPageIndex, 0)
    } catch (error) {
      console.warn(`[PdfEditPage] Native 文字命中测试失败: ${JSON.stringify(error)}`)
      return null
    }
  }

  private getTextRegionFillColor(region: PdfTextRegionItem): string {
    if (this.selectedTextRegionId === region.id || this.editingTextRegionId === region.id) {
      return this.activePanel === PdfEditPanel.REMOVE_TEXT ? '#12EF4444' : '#121677FF'
    }
    return '#00FFFFFF'
  }

  private getTextRegionStrokeColor(region: PdfTextRegionItem): string {
    if (this.selectedTextRegionId === region.id || this.editingTextRegionId === region.id) {
      return this.activePanel === PdfEditPanel.REMOVE_TEXT ? '#EF4444' : '#1677FF'
    }
    return this.activePanel === PdfEditPanel.REMOVE_TEXT ? '#8AEF4444' : '#8A1677FF'
  }

  private getTextRegionStrokeWidth(region: PdfTextRegionItem): number {
    if (this.selectedTextRegionId === region.id || this.editingTextRegionId === region.id) {
      return 1.2
    }
    return 0.7
  }

  private getTextRegionStrokeDash(region: PdfTextRegionItem): number[] {
    if (this.selectedTextRegionId === region.id || this.editingTextRegionId === region.id) {
      return [6, 3]
    }
    return [4, 3]
  }

  private isPointInAnyTextRegion(x: number, y: number): boolean {
    return this.findTextRegionAt(x, y) !== null
  }

  private syncTextAnnotationNormalizedRect(item: PdfEditAnnotationItem): void {
    const rect = this.resolveTextLayerDisplayRect()
    if (rect.width <= 1 || rect.height <= 1) {
      return
    }
    item.normalizedX = this.clamp01((item.x - rect.x) / rect.width)
    item.normalizedY = this.clamp01((item.y - rect.y) / rect.height)
    item.normalizedWidth = this.clamp01(item.width / rect.width)
    item.normalizedHeight = this.clamp01(item.height / rect.height)
  }

  private isVisualRectAnnotationType(type: string): boolean {
    return type === 'text' || type === 'presetStamp' || type === 'stamp' || type === 'signatureImage'
  }

  private resolveTextAnnotationWidth(value: string): number {
    const length = value.length > 0 ? value.length : 2
    return Math.max(72, Math.min(240, length * 18 + 32))
  }

  private isEditableTextAnnotationType(type: string): boolean {
    return type === 'text' || type === 'textReplace'
  }

  private isSelectedEditableTextAnnotation(): boolean {
    if (this.selectedAnnotationId.length === 0) {
      return false
    }
    for (let index = 0; index < this.annotations.length; index++) {
      const item = this.annotations[index]
      if (item.id === this.selectedAnnotationId && this.isEditableTextAnnotationType(item.type)) {
        return true
      }
    }
    return false
  }

  private isSelectedTextReplaceAnnotation(): boolean {
    if (this.selectedAnnotationId.length === 0) {
      return false
    }
    for (let index = 0; index < this.annotations.length; index++) {
      const item = this.annotations[index]
      if (item.id === this.selectedAnnotationId && item.type === 'textReplace') {
        return true
      }
    }
    return false
  }

  private getSelectedEditableTextAnnotationText(): string {
    if (this.selectedAnnotationId.length === 0) {
      return ''
    }
    for (let index = 0; index < this.annotations.length; index++) {
      const item = this.annotations[index]
      if (item.id === this.selectedAnnotationId && this.isEditableTextAnnotationType(item.type)) {
        return item.text
      }
    }
    return ''
  }

  private updateSelectedEditableTextAnnotationText(value: string): void {
    if (this.selectedAnnotationId.length === 0) {
      return
    }
    const nextItems: PdfEditAnnotationItem[] = []
    for (let index = 0; index < this.annotations.length; index++) {
      const item = cloneAnnotation(this.annotations[index])
      if (item.id === this.selectedAnnotationId && this.isEditableTextAnnotationType(item.type)) {
        item.text = value
        if (item.type === 'text') {
          item.width = Math.max(item.width, this.resolveTextAnnotationWidth(value))
          this.syncTextAnnotationNormalizedRect(item)
        }
      }
      nextItems.push(item)
    }
    this.annotations = nextItems
    this.selectedEditableTextValue = value
    this.textDraft = value.length > 0 ? value : '文本'
    this.hasUnsavedChanges = true
  }

  private hasTextAssistInput(): boolean {
    return this.editingTextRegionId.length > 0 || this.isSelectedEditableTextAnnotation()
  }

  private getTextAssistInputValue(): string {
    if (this.editingTextRegionId.length > 0) {
      return this.editingTextValue
    }
    return this.selectedEditableTextValue
  }

  private isEditingTextInputActive(): boolean {
    return this.editingTextRegionId.length > 0 || this.isSelectedEditableTextAnnotation()
  }

  private handleTextAssistInputChange(value: string): void {
    if (this.editingTextRegionId.length > 0) {
      this.editingTextValue = value
      return
    }
    if (this.isSelectedEditableTextAnnotation()) {
      this.updateSelectedEditableTextAnnotationText(value)
    }
  }

  private commitTextAssistInput(): void {
    if (this.editingTextRegionId.length > 0) {
      const region = this.findSelectedTextRegion()
      if (region !== null) {
        this.applyTextRegionReplace(region, this.editingTextValue)
      }
      return
    }
    if (this.isSelectedEditableTextAnnotation()) {
      this.updateSelectedEditableTextAnnotationText(this.selectedEditableTextValue)
      this.statusText = '文字内容已更新'
      console.info(`[PdfEditPage] 已更新文字标注: id=${this.selectedAnnotationId}, text=${this.selectedEditableTextValue}`)
    }
  }

  private finishTextAssistInput(): void {
    if (this.editingTextRegionId.length > 0) {
      const region = this.findSelectedTextRegion()
      if (region !== null && this.editingTextValue !== region.text) {
        this.applyTextRegionReplace(region, this.editingTextValue)
        return
      }
      this.editingTextRegionId = ''
      this.editingTextValue = ''
      this.selectedTextRegionId = ''
      return
    }
    if (this.isSelectedEditableTextAnnotation()) {
      this.updateSelectedEditableTextAnnotationText(this.selectedEditableTextValue)
      this.selectedAnnotationId = ''
      this.selectedEditableTextValue = ''
      this.statusText = '文字内容已更新，可拖动或缩放'
    }
  }

  private setTextColor(color: string): void {
    this.textColor = color
    if (this.editingTextRegionId.length > 0) {
      return
    }
    if (!this.isSelectedEditableTextAnnotation()) {
      return
    }
    const nextItems: PdfEditAnnotationItem[] = []
    for (let index = 0; index < this.annotations.length; index++) {
      const item = cloneAnnotation(this.annotations[index])
      if (item.id === this.selectedAnnotationId && this.isEditableTextAnnotationType(item.type)) {
        item.color = color
      }
      nextItems.push(item)
    }
    this.annotations = nextItems
    this.hasUnsavedChanges = true
  }

  private handleTextRegionClick(region: PdfTextRegionItem): void {
    const now = Date.now()
    if (this.lastTextRegionClickId === region.id && now - this.lastTextRegionClickAt < 260) {
      return
    }
    this.lastTextRegionClickId = region.id
    this.lastTextRegionClickAt = now
    if (!region.canDirectEdit && !this.isOcrTextRegion(region)) {
      ToastUtil.show('当前文字对象不支持直接编辑')
      return
    }
    this.selectedAnnotationId = ''
    this.selectedTextRegionId = region.id
    if (this.activePanel === PdfEditPanel.REMOVE_TEXT) {
      this.confirmTextRegionDelete(region)
      return
    }
    this.editingTextRegionId = region.id
    this.editingTextValue = this.findTextOperationValue(region.id, region.text)
    this.statusText = this.isOcrTextRegion(region) ? 'OCR 图片文字将以遮罩方式替换' : '请在下方编辑选中文字'
  }

  private confirmTextRegionDelete(region: PdfTextRegionItem): void {
    this.statusText = '请确认是否删除选中文字'
    AlertDialog.show({
      title: '删除文字',
      message: `确定删除“${this.getDeleteTextPreview(region.text)}”吗？`,
      primaryButton: {
        value: '取消',
        action: () => {
          this.statusText = '点击页面文字删除'
        }
      },
      secondaryButton: {
        value: '删除',
        action: () => {
          this.applyTextRegionDelete(region)
        }
      }
    })
  }

  private getDeleteTextPreview(text: string): string {
    const trimmed = text.trim()
    if (trimmed.length === 0) {
      return '空文字对象'
    }
    if (trimmed.length > 24) {
      return `${trimmed.substring(0, 24)}...`
    }
    return trimmed
  }

  private findTextOperationValue(regionId: string, fallback: string): string {
    for (let index = 0; index < this.annotations.length; index++) {
      const item = this.annotations[index]
      if (item.sourceRegionId === regionId && item.type === 'textReplace') {
        return item.text
      }
    }
    return fallback
  }

  private hasDeletedTextOperationForRegion(regionId: string): boolean {
    for (let index = 0; index < this.annotations.length; index++) {
      const item = this.annotations[index]
      if (item.sourceRegionId === regionId && item.type === 'textDelete' &&
        item.pageIndex === this.currentPageIndex) {
        return true
      }
    }
    return false
  }

  private isOcrTextRegion(region: PdfTextRegionItem): boolean {
    return region.source === 'ocrImageText' || region.id.startsWith(PDF_OCR_TEXT_REGION_PREFIX)
  }

  private isOcrTextOperation(item: PdfEditAnnotationItem): boolean {
    return item.sourceRegionId.startsWith(PDF_OCR_TEXT_REGION_PREFIX)
  }

  private hasOcrTextOperations(): boolean {
    for (let index = 0; index < this.annotations.length; index++) {
      if (this.isOcrTextOperation(this.annotations[index])) {
        return true
      }
    }
    return false
  }

  private hasOcrTextRegions(regions: PdfTextRegionItem[]): boolean {
    for (let index = 0; index < regions.length; index++) {
      if (this.isOcrTextRegion(regions[index])) {
        return true
      }
    }
    return false
  }

  private findSelectedTextRegion(): PdfTextRegionItem | null {
    if (this.editingTextRegionId.length === 0) {
      return null
    }
    for (let index = 0; index < this.textRegions.length; index++) {
      if (this.textRegions[index].id === this.editingTextRegionId) {
        return cloneTextRegion(this.textRegions[index])
      }
    }
    return null
  }

  private applyTextRegionReplace(region: PdfTextRegionItem, value: string): void {
    const text = value
    this.pushUndoSnapshot()
    const item = this.createTextOperation(region, 'textReplace')
    item.text = text
    item.color = this.textColor
    this.expandTextReplaceOperationTarget(item, region, text)
    this.replaceTextOperation(item)
    this.selectedTextRegionId = ''
    this.editingTextRegionId = ''
    this.editingTextValue = ''
    this.hasUnsavedChanges = true
    this.statusText = this.isOcrTextRegion(region)
      ? (text.length > 0 ? '图片文字替换已加入编辑' : '图片文字遮盖已加入编辑')
      : (text.length > 0 ? '文字替换已加入编辑' : '文字清空已加入编辑')
    console.info(`[PdfEditPage] 添加文字替换 page=${region.pageIndex}, region=${region.id}, textLen=${text.length}`)
    void this.refreshDraftPdfPreviewAfterTextEdit()
  }

  private applyTextRegionDelete(region: PdfTextRegionItem): void {
    this.pushUndoSnapshot()
    const item = this.createTextOperation(region, 'textDelete')
    item.color = '#FFFFFF'
    this.replaceTextOperation(item)
    this.removeTextRegionFromCurrentList(region.id)
    this.selectedTextRegionId = ''
    this.editingTextRegionId = ''
    this.editingTextValue = ''
    this.hasUnsavedChanges = true
    this.statusText = this.isOcrTextRegion(region) ? '图片文字遮盖已加入编辑' : '文字删除已加入编辑'
    console.info(`[PdfEditPage] 添加文字删除 page=${region.pageIndex}, region=${region.id}, text=${region.text}`)
    void this.refreshDraftPdfPreviewAfterTextEdit()
  }

  private createTextOperation(region: PdfTextRegionItem, type: string): PdfEditAnnotationItem {
    const item = new PdfEditAnnotationItem()
    item.id = `${type}_${Date.now()}_${Math.floor(Math.random() * 10000)}`
    item.type = type
    item.pageIndex = region.pageIndex
    item.normalizedX = region.x
    item.normalizedY = region.y
    item.normalizedWidth = region.width
    item.normalizedHeight = region.height
    item.x = this.getTextRegionX(region)
    item.y = this.getTextRegionY(region)
    item.width = this.getTextRegionWidth(region)
    item.height = this.getTextRegionHeight(region)
    item.sourceText = region.text
    item.sourceRegionId = region.id
    item.pdfX = region.pdfX
    item.pdfY = region.pdfY
    item.pdfWidth = region.pdfWidth
    item.pdfHeight = region.pdfHeight
    item.pdfPageWidth = region.pdfPageWidth
    item.pdfPageHeight = region.pdfPageHeight
    item.thickness = 1
    return item
  }

  private expandTextReplaceOperationTarget(item: PdfEditAnnotationItem, region: PdfTextRegionItem, text: string): void {
    if (region.pdfPageWidth <= 1 || region.pdfPageHeight <= 1 || region.pdfWidth <= 0 || region.pdfHeight <= 0) {
      return
    }
    const sourceLength = Math.max(1, region.text.trim().length)
    const nextLength = Math.max(1, text.trim().length)
    const lengthRatio = Math.max(1, nextLength / sourceLength)
    const heightPad = Math.max(1.2, Math.min(4.0, region.pdfHeight * 0.22))
    const basePadX = Math.max(1.6, Math.min(8.0, Math.max(region.pdfWidth * 0.35, region.pdfHeight * 0.42)))
    const extraWidth = Math.max(0, region.pdfWidth * (lengthRatio - 1) * 0.78)
    const leftPad = basePadX
    const rightPad = basePadX + extraWidth
    const nextLeft = Math.max(0, region.pdfX - leftPad)
    const nextTop = Math.max(0, region.pdfY - heightPad)
    const nextRight = Math.min(region.pdfPageWidth, region.pdfX + region.pdfWidth + rightPad)
    const nextBottom = Math.min(region.pdfPageHeight, region.pdfY + region.pdfHeight + heightPad)
    item.pdfX = nextLeft
    item.pdfY = nextTop
    item.pdfWidth = Math.max(region.pdfWidth, nextRight - nextLeft)
    item.pdfHeight = Math.max(region.pdfHeight, nextBottom - nextTop)
  }

  private replaceTextOperation(item: PdfEditAnnotationItem): void {
    const nextAnnotations: PdfEditAnnotationItem[] = []
    for (let index = 0; index < this.annotations.length; index++) {
      const current = this.annotations[index]
      const sameRegion = current.pageIndex === item.pageIndex && current.sourceRegionId === item.sourceRegionId &&
        (current.type === 'textDelete' || current.type === 'textReplace')
      if (!sameRegion) {
        nextAnnotations.push(cloneAnnotation(current))
      }
    }
    nextAnnotations.push(cloneAnnotation(item))
    this.annotations = nextAnnotations
  }

  private removeTextRegionFromCurrentList(regionId: string): void {
    const nextRegions: PdfTextRegionItem[] = []
    for (let index = 0; index < this.textRegions.length; index++) {
      if (this.textRegions[index].id !== regionId) {
        nextRegions.push(cloneTextRegion(this.textRegions[index]))
      }
    }
    this.textRegions = nextRegions
  }

  private getLineLength(startX: number, startY: number, endX: number, endY: number): number {
    const dx = endX - startX
    const dy = endY - startY
    return Math.sqrt(dx * dx + dy * dy)
  }

  private getLineAngle(startX: number, startY: number, endX: number, endY: number): number {
    return Math.atan2(endY - startY, endX - startX) * 180 / Math.PI
  }

  private getDraftLineLength(index: number): number {
    if (index <= 0 || index >= this.signatureDraftPoints.length) {
      return 0
    }
    const start = this.signatureDraftPoints[index - 1]
    const end = this.signatureDraftPoints[index]
    return this.getLineLength(start.x, start.y, end.x, end.y)
  }

  private getDraftLineCenterX(index: number): number {
    const start = this.signatureDraftPoints[index - 1]
    const end = this.signatureDraftPoints[index]
    return (start.x + end.x) / 2
  }

  private getDraftLineCenterY(index: number): number {
    const start = this.signatureDraftPoints[index - 1]
    const end = this.signatureDraftPoints[index]
    return (start.y + end.y) / 2
  }

  private getDraftLineAngle(index: number): number {
    const start = this.signatureDraftPoints[index - 1]
    const end = this.signatureDraftPoints[index]
    return this.getLineAngle(start.x, start.y, end.x, end.y)
  }

  private getDraftPointThickness(index: number): number {
    if (index < 0 || index >= this.signatureDraftPoints.length) {
      return this.signatureThickness
    }
    const point = this.signatureDraftPoints[index]
    return point.thickness > 0 ? point.thickness : this.signatureThickness
  }

  private getDraftLineThickness(index: number): number {
    return this.getDraftPointThickness(index)
  }

  private getAnnotationLineLength(item: PdfEditAnnotationItem, index: number): number {
    if (index <= 0 || index >= item.points.length) {
      return 0
    }
    const start = item.points[index - 1]
    const end = item.points[index]
    return this.getLineLength(start.x * item.width, start.y * item.height, end.x * item.width, end.y * item.height)
  }

  private getAnnotationLineCenterX(item: PdfEditAnnotationItem, index: number): number {
    const start = item.points[index - 1]
    const end = item.points[index]
    return (start.x * item.width + end.x * item.width) / 2
  }

  private getAnnotationLineCenterY(item: PdfEditAnnotationItem, index: number): number {
    const start = item.points[index - 1]
    const end = item.points[index]
    return (start.y * item.height + end.y * item.height) / 2
  }

  private getAnnotationLineAngle(item: PdfEditAnnotationItem, index: number): number {
    const start = item.points[index - 1]
    const end = item.points[index]
    return this.getLineAngle(start.x * item.width, start.y * item.height, end.x * item.width, end.y * item.height)
  }

  private getAnnotationPointThickness(item: PdfEditAnnotationItem, index: number): number {
    if (index < 0 || index >= item.points.length) {
      return item.thickness
    }
    const point = item.points[index]
    return point.thickness > 0 ? point.thickness : item.thickness
  }

  private getAnnotationLineThickness(item: PdfEditAnnotationItem, index: number): number {
    return this.getAnnotationPointThickness(item, index)
  }

  private addSignatureDraftPoint(x: number, y: number, isBreak: boolean): void {
    const point = new PdfEditStrokePoint()
    point.x = x
    point.y = y
    point.isBreak = isBreak
    point.thickness = this.signatureThickness
    const nextPoints: PdfEditStrokePoint[] = []
    for (let index = 0; index < this.signatureDraftPoints.length; index++) {
      nextPoints.push(clonePoint(this.signatureDraftPoints[index]))
    }
    nextPoints.push(point)
    this.signatureDraftPoints = nextPoints
  }

  private clearSignatureDraft(): void {
    this.signatureDraftPoints = []
  }

  private exitSignatureComposer(): void {
    this.signatureDraftPoints = []
    this.showBrushSizePanel = false
    this.isSignatureComposer = false
    void this.restorePortraitEditorAfterSignature()
  }

  private enterSignatureComposer(): void {
    this.signatureDraftPoints = []
    this.showBrushSizePanel = false
    this.isSignatureComposer = true
    void this.setPreferredOrientation(window.Orientation.LANDSCAPE)
  }

  private completeSignatureComposer(): void {
    if (this.signatureDraftPoints.length < 2) {
      return
    }
    const item = new PdfEditAnnotationItem()
    item.id = `sign_${Date.now()}`
    item.type = 'signature'
    item.pageIndex = this.currentPageIndex
    item.x = 116
    item.y = 230
    item.width = 132
    item.height = 58
    item.color = this.signatureColor
    item.thickness = this.signatureThickness
    item.rotation = 0
    item.points = []
    const bounds = this.getSignatureDraftBounds()
    const contentWidth = Math.max(1, bounds.width)
    const contentHeight = Math.max(1, bounds.height)
    for (let index = 0; index < this.signatureDraftPoints.length; index++) {
      const source = this.signatureDraftPoints[index]
      const point = new PdfEditStrokePoint()
      point.x = (source.x - bounds.x) / contentWidth
      point.y = (source.y - bounds.y) / contentHeight
      point.isBreak = source.isBreak
      point.thickness = source.thickness > 0 ? source.thickness : this.signatureThickness
      item.points.push(point)
    }
    this.appendAnnotation(item)
    this.selectedAnnotationId = item.id
    this.signatureDraftPoints = []
    this.showBrushSizePanel = false
    this.isSignatureComposer = false
    void this.restorePortraitEditorAfterSignature()
    this.hasUnsavedChanges = true
    this.statusText = '已添加手写签名，可拖动、缩放或旋转'
  }

  private getSignatureDraftBounds(): PdfEditAnnotationItem {
    const bounds = new PdfEditAnnotationItem()
    if (this.signatureDraftPoints.length === 0) {
      bounds.x = 0
      bounds.y = 0
      bounds.width = 1
      bounds.height = 1
      return bounds
    }
    let minX = this.signatureDraftPoints[0].x
    let maxX = this.signatureDraftPoints[0].x
    let minY = this.signatureDraftPoints[0].y
    let maxY = this.signatureDraftPoints[0].y
    for (let index = 1; index < this.signatureDraftPoints.length; index++) {
      const point = this.signatureDraftPoints[index]
      minX = Math.min(minX, point.x)
      maxX = Math.max(maxX, point.x)
      minY = Math.min(minY, point.y)
      maxY = Math.max(maxY, point.y)
    }
    bounds.x = minX
    bounds.y = minY
    bounds.width = Math.max(1, maxX - minX)
    bounds.height = Math.max(1, maxY - minY)
    return bounds
  }

  private appendAnnotation(item: PdfEditAnnotationItem): void {
    const nextItems: PdfEditAnnotationItem[] = []
    for (let index = 0; index < this.annotations.length; index++) {
      nextItems.push(cloneAnnotation(this.annotations[index]))
    }
    nextItems.push(cloneAnnotation(item))
    this.annotations = nextItems
  }

  private selectAnnotation(id: string): void {
    this.selectedAnnotationId = id
    this.selectedTextRegionId = ''
    this.editingTextRegionId = ''
    this.editingTextValue = ''
    this.selectedEditableTextValue = ''
    for (let index = 0; index < this.annotations.length; index++) {
      const item = this.annotations[index]
      if (item.id === id && this.isEditableTextAnnotationType(item.type)) {
        this.activePanel = PdfEditPanel.TEXT
        this.selectedEditableTextValue = item.text
        this.textDraft = item.text.length > 0 ? item.text : '文本'
        console.info(`[PdfEditPage] 选中文字标注，可再次编辑: id=${item.id}, type=${item.type}, text=${item.text}`)
        return
      }
    }
  }

  private clearSelectedAnnotation(): void {
    if (this.selectedAnnotationId.length > 0) {
      this.selectedAnnotationId = ''
      this.selectedEditableTextValue = ''
      console.info('[PdfEditPage] 点击空白区域，取消标注选中')
    }
    if (this.selectedTextRegionId.length > 0 || this.editingTextRegionId.length > 0) {
      this.selectedTextRegionId = ''
      this.editingTextRegionId = ''
      this.editingTextValue = ''
    }
  }

  private removeAnnotation(id: string): void {
    this.pushUndoSnapshot()
    const nextItems: PdfEditAnnotationItem[] = []
    let removedTextOperation = false
    for (let index = 0; index < this.annotations.length; index++) {
      const item = this.annotations[index]
      if (item.id !== id) {
        nextItems.push(cloneAnnotation(item))
      } else if (item.type === 'textDelete' || item.type === 'textReplace') {
        removedTextOperation = true
      }
    }
    this.annotations = nextItems
    if (this.selectedAnnotationId === id) {
      this.selectedAnnotationId = ''
      this.selectedEditableTextValue = ''
    }
    this.hasUnsavedChanges = true
    if (removedTextOperation && this.isTextRegionMode()) {
      void this.loadTextRegionsForCurrentPage()
    }
  }

  private updateAnnotationMove(id: string, dx: number, dy: number): void {
    this.dragPreviewId = id
    this.dragPreviewOffsetX = dx
    this.dragPreviewOffsetY = dy
    this.hasUnsavedChanges = true
  }

  private commitAnnotationMove(id: string): void {
    if (this.dragPreviewId !== id) {
      return
    }
    const targetX = this.transformStartX + this.dragPreviewOffsetX
    const targetY = this.transformStartY + this.dragPreviewOffsetY
    const nextItems: PdfEditAnnotationItem[] = []
    for (let index = 0; index < this.annotations.length; index++) {
      const item = cloneAnnotation(this.annotations[index])
      if (item.id === id) {
        item.x = targetX
        item.y = targetY
        if (this.isVisualRectAnnotationType(item.type)) {
          this.syncTextAnnotationNormalizedRect(item)
        }
      }
      nextItems.push(item)
    }
    this.annotations = nextItems
    this.dragPreviewId = ''
    this.dragPreviewOffsetX = 0
    this.dragPreviewOffsetY = 0
    this.hasUnsavedChanges = true
    console.info(`[PdfEditPage] 标注拖动已提交: id=${id}, x=${targetX}, y=${targetY}`)
  }

  private startAnnotationMove(id: string): void {
    this.selectAnnotation(id)
    this.rememberTransformStartById(id)
    this.dragPreviewId = id
    this.dragPreviewOffsetX = 0
    this.dragPreviewOffsetY = 0
  }

  private getAnnotationDragOffsetX(item: PdfEditAnnotationItem): number {
    if (this.dragPreviewId === item.id) {
      return this.dragPreviewOffsetX
    }
    return 0
  }

  private getAnnotationDragOffsetY(item: PdfEditAnnotationItem): number {
    if (this.dragPreviewId === item.id) {
      return this.dragPreviewOffsetY
    }
    return 0
  }

  private getAnnotationRenderKey(item: PdfEditAnnotationItem): string {
    if (this.dragPreviewId === item.id) {
      return item.id
    }
    return `${item.id}_${Math.round(item.x)}_${Math.round(item.y)}_${Math.round(item.width)}_${Math.round(item.height)}_${Math.round(item.rotation)}`
  }

  private commitActiveDragIfNeeded(): void {
    if (this.dragPreviewId.length > 0) {
      this.commitAnnotationMove(this.dragPreviewId)
    }
  }

  private isMovableAnnotation(item: PdfEditAnnotationItem): boolean {
    return item.type === 'signature' || item.type === 'signatureImage' || item.type === 'stamp' || item.type === 'presetStamp' ||
      item.type === 'removeText' || item.type === 'text'
  }

  private isTouchInsideTextLayer(x: number, y: number): boolean {
    const rect = this.resolveTextLayerDisplayRect()
    return rect.width > 1 && rect.height > 1 && x >= rect.x && x <= rect.x + rect.width &&
      y >= rect.y && y <= rect.y + rect.height
  }

  private addFreeTextAnnotationAt(x: number, y: number): void {
    const rect = this.resolveTextLayerDisplayRect()
    if (rect.width <= 1 || rect.height <= 1) {
      return
    }
    const item = new PdfEditAnnotationItem()
    item.id = `text_${Date.now()}_${Math.floor(Math.random() * 10000)}`
    item.type = 'text'
    item.pageIndex = this.currentPageIndex
    item.text = ''
    item.color = this.textColor
    item.width = 160
    item.height = 40
    item.x = Math.max(rect.x, Math.min(x - item.width * 0.5, rect.x + rect.width - item.width))
    item.y = Math.max(rect.y, Math.min(y - item.height * 0.5, rect.y + rect.height - item.height))
    item.thickness = 1
    this.syncTextAnnotationNormalizedRect(item)
    this.pushUndoSnapshot()
    this.appendAnnotation(item)
    this.selectedAnnotationId = item.id
    this.selectedEditableTextValue = ''
    this.selectedTextRegionId = ''
    this.editingTextRegionId = ''
    this.editingTextValue = ''
    this.hasUnsavedChanges = true
    this.statusText = '请输入新增文字'
    console.info(`[PdfEditPage] 已在空白处创建自由文字框: id=${item.id}, x=${item.x}, y=${item.y}`)
  }

  private findTextReplaceAnnotationAt(x: number, y: number): PdfEditAnnotationItem | null {
    for (let index = this.annotations.length - 1; index >= 0; index--) {
      const item = this.annotations[index]
      if (item.pageIndex !== this.currentPageIndex || item.type !== 'textReplace') {
        continue
      }
      if (this.isPointInAnnotationBody(item, x, y)) {
        return item
      }
    }
    return null
  }

  private isPointInAnnotationBody(item: PdfEditAnnotationItem, x: number, y: number): boolean {
    const hitPadding = 12
    return x >= item.x - hitPadding && x <= item.x + item.width + hitPadding &&
      y >= item.y - hitPadding && y <= item.y + item.height + hitPadding
  }

  private isPointInSelectedControl(item: PdfEditAnnotationItem, x: number, y: number): boolean {
    if (this.selectedAnnotationId !== item.id) {
      return false
    }
    const localX = x - item.x
    const localY = y - item.y
    const controlSize = 28
    if (localX >= -controlSize && localX <= controlSize && localY >= -controlSize && localY <= controlSize) {
      return true
    }
    if (localX >= item.width - controlSize && localX <= item.width + controlSize &&
      localY >= -controlSize && localY <= controlSize) {
      return true
    }
    if (localX >= item.width - controlSize && localX <= item.width + controlSize &&
      localY >= item.height - controlSize && localY <= item.height + controlSize) {
      return true
    }
    return false
  }

  private isPointInCurrentSelectedControl(x: number, y: number): boolean {
    if (this.selectedAnnotationId.length === 0) {
      return false
    }
    for (let index = 0; index < this.annotations.length; index++) {
      const item = this.annotations[index]
      if (item.id === this.selectedAnnotationId) {
        return this.isPointInSelectedControl(item, x, y)
      }
    }
    return false
  }

  private findSelectedDeleteControlAt(x: number, y: number): string {
    if (this.selectedAnnotationId.length === 0) {
      return ''
    }
    for (let index = 0; index < this.annotations.length; index++) {
      const item = this.annotations[index]
      if (item.id !== this.selectedAnnotationId || item.pageIndex !== this.currentPageIndex) {
        continue
      }
      const localX = x - item.x
      const localY = y - item.y
      const controlSize = 28
      if (localX >= -controlSize && localX <= controlSize && localY >= -controlSize && localY <= controlSize) {
        return item.id
      }
    }
    return ''
  }

  private findMovableAnnotationAt(x: number, y: number): PdfEditAnnotationItem | null {
    for (let index = this.annotations.length - 1; index >= 0; index--) {
      const item = this.annotations[index]
      if (item.pageIndex !== this.currentPageIndex) {
        continue
      }
      if (!this.isMovableAnnotation(item)) {
        continue
      }
      if (this.isPointInSelectedControl(item, x, y)) {
        return null
      }
      if (this.isPointInAnnotationBody(item, x, y)) {
        return item
      }
    }
    return null
  }

  private handleAnnotationLayerTouch(event: TouchEvent): void {
    if (event.touches.length === 0) {
      return
    }
    if (this.isTextRegionMode() && this.isLoadingTextRegions) {
      this.statusText = this.getTextRegionLoadingTitle()
      return
    }
    const touch = event.touches[0]
    if (event.type === TouchType.Down) {
      this.pendingBlankTextCreate = false
      this.annotationTouchStartX = touch.x
      this.annotationTouchStartY = touch.y
      const deleteControlId = this.findSelectedDeleteControlAt(touch.x, touch.y)
      if (deleteControlId.length > 0) {
        this.annotationTouchActiveId = ''
        this.removeAnnotation(deleteControlId)
        return
      }
      const item = this.findMovableAnnotationAt(touch.x, touch.y)
      if (item === null) {
        this.annotationTouchActiveId = ''
        if (this.isTextRegionMode()) {
          const hitRegion = this.findTextRegionAt(touch.x, touch.y)
          if (hitRegion !== null) {
            this.handleTextRegionClick(hitRegion)
            return
          }
          if (this.activePanel === PdfEditPanel.TEXT) {
            if (this.isEditingTextInputActive()) {
              this.finishTextAssistInput()
              return
            }
            this.clearSelectedAnnotation()
            if (this.isTouchInsideTextLayer(touch.x, touch.y)) {
              this.pendingBlankTextCreate = true
              this.statusText = '松手后在空白处添加文字'
            } else {
              this.statusText = this.getTextRegionTapStatus()
            }
            return
          }
          if (!this.isPointInCurrentSelectedControl(touch.x, touch.y)) {
            this.selectedTextRegionId = ''
            this.editingTextRegionId = ''
            this.editingTextValue = ''
            this.statusText = this.getTextRegionTapStatus()
          }
          return
        }
        if (!this.isPointInCurrentSelectedControl(touch.x, touch.y)) {
          this.clearSelectedAnnotation()
        }
        return
      }
      this.annotationTouchActiveId = item.id
      this.annotationTouchStartX = touch.x
      this.annotationTouchStartY = touch.y
      this.startAnnotationMove(item.id)
      console.info(`[PdfEditPage] 标注覆盖层命中: id=${item.id}, type=${item.type}, touch=${touch.x},${touch.y}, item=${item.x},${item.y}`)
    } else if (event.type === TouchType.Move) {
      if (this.pendingBlankTextCreate) {
        const dx = touch.x - this.annotationTouchStartX
        const dy = touch.y - this.annotationTouchStartY
        if (Math.sqrt(dx * dx + dy * dy) > 8) {
          this.pendingBlankTextCreate = false
        }
      }
      if (this.annotationTouchActiveId.length === 0) {
        return
      }
      this.updateAnnotationMove(
        this.annotationTouchActiveId,
        touch.x - this.annotationTouchStartX,
        touch.y - this.annotationTouchStartY
      )
    } else if (event.type === TouchType.Up || event.type === TouchType.Cancel) {
      if (this.pendingBlankTextCreate && event.type === TouchType.Up &&
        this.activePanel === PdfEditPanel.TEXT && !this.isEditingTextInputActive()) {
        const dx = touch.x - this.annotationTouchStartX
        const dy = touch.y - this.annotationTouchStartY
        if (Math.sqrt(dx * dx + dy * dy) <= 8 && this.isTouchInsideTextLayer(touch.x, touch.y)) {
          this.addFreeTextAnnotationAt(touch.x, touch.y)
        }
      }
      this.pendingBlankTextCreate = false
      if (this.annotationTouchActiveId.length > 0) {
        console.info(`[PdfEditPage] 标注覆盖层结束拖动: id=${this.annotationTouchActiveId}`)
        this.commitAnnotationMove(this.annotationTouchActiveId)
      }
      this.annotationTouchActiveId = ''
    }
  }

  private updateAnnotationResize(id: string, dx: number, dy: number): void {
    const nextItems: PdfEditAnnotationItem[] = []
    const delta = Math.max(dx, dy)
    for (let index = 0; index < this.annotations.length; index++) {
      const item = cloneAnnotation(this.annotations[index])
      if (item.id === id) {
        item.width = Math.max(48, this.transformStartWidth + delta)
        item.height = Math.max(24, this.transformStartHeight + delta * 0.45)
        if (this.isVisualRectAnnotationType(item.type)) {
          this.syncTextAnnotationNormalizedRect(item)
        }
      }
      nextItems.push(item)
    }
    this.annotations = nextItems
    this.hasUnsavedChanges = true
  }

  private updateAnnotationRotate(id: string, dx: number): void {
    const nextItems: PdfEditAnnotationItem[] = []
    for (let index = 0; index < this.annotations.length; index++) {
      const item = cloneAnnotation(this.annotations[index])
      if (item.id === id) {
        item.rotation = this.transformStartRotation - dx * 0.35
      }
      nextItems.push(item)
    }
    this.annotations = nextItems
    this.hasUnsavedChanges = true
  }

  private rememberTransformStart(item: PdfEditAnnotationItem): void {
    this.transformStartX = item.x
    this.transformStartY = item.y
    this.transformStartWidth = item.width
    this.transformStartHeight = item.height
    this.transformStartRotation = item.rotation
  }

  private rememberTransformStartById(id: string): void {
    for (let index = 0; index < this.annotations.length; index++) {
      const item = this.annotations[index]
      if (item.id === id) {
        this.rememberTransformStart(item)
        return
      }
    }
  }

  private addRemoveTextMask(): void {
    const item = new PdfEditAnnotationItem()
    item.id = `mask_${Date.now()}`
    item.type = 'removeText'
    item.pageIndex = this.currentPageIndex
    item.x = 86
    item.y = 210
    item.width = 210
    item.height = 46
    item.color = '#FFFFFF'
    this.appendAnnotation(item)
    this.selectedAnnotationId = item.id
    this.hasUnsavedChanges = true
    this.statusText = '已添加删文字遮罩'
  }

  private async importSignatureImage(): Promise<void> {
    try {
      const imagePath = await this.pickImageToCache('pdf_signature')
      if (imagePath.length === 0) {
        return
      }
      const item = new PdfEditAnnotationItem()
      item.id = `sign_img_${Date.now()}`
      item.type = 'signatureImage'
      item.pageIndex = this.currentPageIndex
      item.x = 116
      item.y = 230
      item.width = 132
      item.height = 58
      item.imagePath = imagePath
      this.appendAnnotation(item)
      this.selectedAnnotationId = item.id
      this.hasUnsavedChanges = true
      this.statusText = '已导入相册签名，可拖动或缩放'
    } catch (err) {
      console.error(`[PdfEditPage] 导入相册签名失败: ${JSON.stringify(err)}`)
      ToastUtil.show('导入相册签名失败')
    }
  }

  private async importStampImage(): Promise<void> {
    try {
      const imagePath = await this.pickImageToCache('pdf_stamp')
      if (imagePath.length === 0) {
        return
      }
      const item = new PdfEditAnnotationItem()
      item.id = `stamp_${Date.now()}`
      item.type = 'stamp'
      item.pageIndex = this.currentPageIndex
      item.x = 120
      item.y = 210
      item.width = 118
      item.height = 118
      item.imagePath = imagePath
      this.appendAnnotation(item)
      this.selectedAnnotationId = item.id
      this.hasUnsavedChanges = true
      this.statusText = '已导入印章图片，可拖动或缩放'
    } catch (err) {
      console.error(`[PdfEditPage] 导入印章失败: ${JSON.stringify(err)}`)
      ToastUtil.show('导入印章失败')
    }
  }

  private openSignatureScan(mode: string): void {
    router.pushUrl({
      url: RouterPath.PDF_SIGNATURE_SCAN,
      params: {
        mode: mode
      }
    })
  }

  private async openSignatureAlbum(mode: string): Promise<void> {
    const prefix = mode === 'stamp' ? 'pdf_scan_stamp' : 'pdf_scan_signature'
    const imagePath = await this.pickImageToCache(prefix)
    if (imagePath.length === 0) {
      return
    }
    const source = new PdfSignatureCropSourceData()
    source.mode = mode === 'stamp' ? 'stamp' : 'signature'
    source.imagePath = imagePath
    source.returnToScanPage = false
    AppStorage.setOrCreate(PDF_SIGNATURE_CROP_SOURCE_STORAGE_KEY, JSON.stringify(source))
    router.pushUrl({
      url: RouterPath.PDF_SIGNATURE_CROP,
      params: {
        mode: source.mode,
        imagePath: source.imagePath,
        returnToScanPage: 'false'
      }
    })
  }

  private getPresetStampAssetCachePath(item: PdfPresetStampAssetItem): string {
    return `${this.context.cacheDir}/${item.cacheName}`
  }

  private async ensurePresetStampAssetFile(item: PdfPresetStampAssetItem): Promise<string> {
    const targetPath = this.getPresetStampAssetCachePath(item)
    try {
      if (fs.accessSync(targetPath)) {
        return targetPath
      }
    } catch {
    }

    try {
      const bytes = await this.context.resourceManager.getMediaContent(item.media)
      this.writeBinaryToFile(targetPath, this.copyBytesToArrayBuffer(bytes))
      return targetPath
    } catch (err) {
      console.error(`[PdfEditPage] 读取内置图章失败: id=${item.id}, err=${JSON.stringify(err)}`)
      ToastUtil.show('图章加载失败')
      return ''
    }
  }

  private async addPresetStampAsset(item: PdfPresetStampAssetItem): Promise<void> {
    const imagePath = await this.ensurePresetStampAssetFile(item)
    if (imagePath.length === 0) {
      return
    }

    const annotation = new PdfEditAnnotationItem()
    annotation.id = `preset_stamp_asset_${item.id}_${Date.now()}`
    annotation.type = 'stamp'
    annotation.pageIndex = this.currentPageIndex
    annotation.x = 120
    annotation.y = 210
    annotation.width = item.width
    annotation.height = item.height
    annotation.imagePath = imagePath
    this.syncTextAnnotationNormalizedRect(annotation)
    this.pushUndoSnapshot()
    this.appendAnnotation(annotation)
    this.selectedAnnotationId = annotation.id
    this.activePanel = PdfEditPanel.NONE
    this.hasUnsavedChanges = true
    this.statusText = `已添加${item.title}图章，可拖动或缩放`
  }

  private consumeSignatureScanResult(): void {
    const resultText = AppStorage.get<string>(PDF_SIGNATURE_SCAN_RESULT_STORAGE_KEY)
    if (!resultText || resultText.length === 0) {
      return
    }
    AppStorage.setOrCreate(PDF_SIGNATURE_SCAN_RESULT_STORAGE_KEY, '')
    try {
      const parsed = JSON.parse(resultText) as PdfSignatureScanResultData
      if (!parsed || parsed.imagePath.length === 0) {
        return
      }
      this.addImportedScanAnnotation(parsed.mode, parsed.imagePath)
    } catch (err) {
      console.error(`[PdfEditPage] 读取扫描签名结果失败: ${JSON.stringify(err)}`)
    }
  }

  private addImportedScanAnnotation(mode: string, imagePath: string): void {
    const item = new PdfEditAnnotationItem()
    if (mode === 'stamp') {
      item.id = `stamp_scan_${Date.now()}`
      item.type = 'stamp'
      item.x = 120
      item.y = 210
      item.width = 118
      item.height = 118
      this.statusText = '已添加扫描印章，可拖动或缩放'
    } else {
      item.id = `sign_scan_${Date.now()}`
      item.type = 'signatureImage'
      item.x = 116
      item.y = 230
      item.width = 132
      item.height = 58
      this.statusText = '已添加扫描签名，可拖动或缩放'
    }
    item.pageIndex = this.currentPageIndex
    item.imagePath = normalizeLocalPath(imagePath)
    this.appendAnnotation(item)
    this.selectedAnnotationId = item.id
    this.activePanel = PdfEditPanel.NONE
    this.hasUnsavedChanges = true
    console.info(`[PdfEditPage] 扫描结果已添加到 PDF 编辑页: mode=${mode}, path=${item.imagePath}`)
  }

  private async pickImageToCache(prefix: string): Promise<string> {
    try {
      const selectOptions = new photoAccessHelper.PhotoSelectOptions()
      selectOptions.MIMEType = photoAccessHelper.PhotoViewMIMETypes.IMAGE_TYPE
      selectOptions.maxSelectNumber = 1
      const picker = new photoAccessHelper.PhotoViewPicker()
      const result = await picker.select(selectOptions)
      if (result.photoUris.length === 0) {
        return ''
      }

      const sourceUri = result.photoUris[0]
      const sourceFile = fs.openSync(sourceUri, fs.OpenMode.READ_ONLY)
      let fileName = sourceFile.name
      if (fileName.length === 0) {
        fileName = `${prefix}_${Date.now()}.png`
      }
      const imagePath = `${this.context.cacheDir}/${prefix}_${Date.now()}_${fileName}`
      try {
        fs.closeSync(sourceFile)
      } catch (closeErr) {
        console.warn(`[PdfEditPage] 关闭相册源文件失败: ${JSON.stringify(closeErr)}`)
      }

      const destUri = fileUri.getUriFromPath(imagePath)
      await fs.copy(sourceUri, destUri)
      return imagePath
    } catch (err) {
      console.error(`[PdfEditPage] 选择图片失败: ${JSON.stringify(err)}`)
      return ''
    }
  }

  private goBack(): void {
    if (!this.hasUnsavedChanges) {
      router.back()
      return
    }
    AlertDialog.show({
      title: '放弃编辑',
      message: '当前 PDF 编辑尚未保存，确定退出吗？',
      primaryButton: {
        value: '继续编辑',
        action: () => {
        }
      },
      secondaryButton: {
        value: '放弃退出',
        fontColor: '#E11D48',
        action: () => {
          router.back()
        }
      }
    })
  }

  private async savePdf(): Promise<void> {
    this.commitActiveDragIfNeeded()
    if (this.annotations.length === 0) {
      console.info(`[PdfEditPage] 无新增 PDF 编辑，保留当前 PDF 不重建: path=${this.pdfPath}, pages=${this.pages.length}`)
      AppStorage.setOrCreate(PDF_EDITOR_COMMIT_STORAGE_KEY, '')
      this.hasUnsavedChanges = false
      this.statusText = '没有新的编辑，已保留原 PDF'
      router.back()
      return
    }
    if (this.isPdfiumDirectEditEnabled && !this.hasFlattenOnlyAnnotations()) {
      await this.savePdfWithNativeDirectEdit()
      return
    }
    if (!this.isPdfiumDirectEditEnabled && this.hasDirectTextOperations()) {
      this.statusText = this.nativeTextSupportMessage
      ToastUtil.show('PDFium 未集成，无法直接编辑文字')
      console.warn('[PdfEditPage] 文字直接编辑已阻断：PDFium 未集成')
      return
    }
    await this.savePdfWithFlatten()
  }

  private hasFlattenOnlyAnnotations(): boolean {
    for (let index = 0; index < this.annotations.length; index++) {
      const item = this.annotations[index]
      if (item.type === 'signature' || item.type === 'signatureImage' || item.type === 'stamp' ||
        item.type === 'presetStamp' || item.type === 'removeText' || this.isOcrTextOperation(item)) {
        return true
      }
    }
    return false
  }

  private hasDirectTextOperations(): boolean {
    for (let index = 0; index < this.annotations.length; index++) {
      const item = this.annotations[index]
      if ((item.type === 'textDelete' || item.type === 'textReplace') && !this.isOcrTextOperation(item)) {
        return true
      }
    }
    return false
  }

  private async savePdfWithNativeDirectEdit(): Promise<void> {
    if (this.isSaving) {
      return
    }
    this.isSaving = true
    this.statusText = '正在直接写入 PDF...'
    try {
      const operations = this.buildNativeEditOperations()
      if (operations.length === 0) {
        throw new Error('没有可写入 PDF 的编辑操作')
      }
      const savedAt = Date.now()
      const outputPath = `${this.context.filesDir}/document_pdf_cache/pdf_direct_edit_${this.getSafeFileSegment(this.documentId)}_${savedAt}.pdf`
      this.ensureParentDir(outputPath)
      const operationsJson = JSON.stringify(operations)
      console.warn(`[PdfEditPage][Native保存入口] pdf=${this.pdfPath}, output=${outputPath}, ops=${operations.length}, jsonLen=${operationsJson.length}, summary=${this.summarizeNativeOperations(operations)}`)
      const result: PdfEditApplyResult = pdfEdit.applyOperations(this.pdfPath, outputPath, operationsJson)
      console.warn(`[PdfEditPage][Native保存结果] ok=${result.ok}, enabled=${result.pdfiumEnabled}, changedPages=${result.changedPages}, code=${result.errorCode}, message=${result.message}, output=${result.outputPath}`)
      if (!result.ok) {
        const message = result.message.length > 0 ? result.message : 'Native PDF 保存失败'
        throw new Error(message)
      }
      const exportedPdfPath = result.outputPath.length > 0 ? result.outputPath : outputPath
      const commitData = new PdfEditCommitData()
      commitData.documentId = this.documentId
      commitData.currentPageIndex = this.currentPageIndex
      commitData.savedAt = savedAt
      commitData.exportedPdfPath = exportedPdfPath
      commitData.pages = []
      commitData.annotations = []
      for (let index = 0; index < this.annotations.length; index++) {
        commitData.annotations.push(cloneAnnotation(this.annotations[index]))
      }
      AppStorage.setOrCreate(PDF_EDITOR_COMMIT_STORAGE_KEY, JSON.stringify(commitData))
      this.hasUnsavedChanges = false
      this.statusText = 'PDF已保存'
      ToastUtil.show('PDF已保存')
      console.info(`[PdfEditPage] Native PDF 保存完成: output=${exportedPdfPath}, operations=${operations.length}`)
      router.back()
    } catch (err) {
      const message = err instanceof Error ? err.message : `${err}`
      const stack = err instanceof Error && err.stack !== undefined ? err.stack : ''
      console.error(`[PdfEditPage] Native PDF 保存失败: message=${message}, stack=${stack}`)
      this.statusText = '保存失败，请重试'
      ToastUtil.show('保存失败，请重试')
    } finally {
      this.isSaving = false
    }
  }

  private async refreshDraftPdfPreviewAfterTextEdit(): Promise<void> {
    if (this.isGeneratingDraftPreview || !this.isPdfiumDirectEditEnabled || this.hasOcrTextOperations()) {
      return
    }
    this.isGeneratingDraftPreview = true
    this.statusText = '正在生成保存后预览...'
    try {
      const operations = this.buildNativeEditOperations()
      if (operations.length === 0) {
        this.resetDraftPdfPreview('draft-empty-operations')
        this.statusText = '已恢复原 PDF 预览'
        return
      }
      const savedAt = Date.now()
      const outputPath = `${this.context.filesDir}/document_pdf_cache/pdf_direct_edit_preview_${this.getSafeFileSegment(this.documentId)}_${savedAt}.pdf`
      this.ensureParentDir(outputPath)
      const operationsJson = JSON.stringify(operations)
      console.warn(`[PdfEditPage][草稿预览入口] pdf=${this.pdfPath}, output=${outputPath}, ops=${operations.length}, jsonLen=${operationsJson.length}, summary=${this.summarizeNativeOperations(operations)}`)
      const result: PdfEditApplyResult = pdfEdit.applyOperations(this.pdfPath, outputPath, operationsJson)
      console.warn(`[PdfEditPage][草稿预览结果] ok=${result.ok}, enabled=${result.pdfiumEnabled}, changedPages=${result.changedPages}, code=${result.errorCode}, message=${result.message}, output=${result.outputPath}`)
      if (!result.ok) {
        const message = result.message.length > 0 ? result.message : '保存后预览生成失败'
        throw new Error(message)
      }
      const previewPath = result.outputPath.length > 0 ? result.outputPath : outputPath
      if (!this.isLocalFileReady(previewPath)) {
        throw new Error('保存后预览文件为空')
      }
      const keepPanel = this.activePanel
      this.draftPreviewPdfPath = previewPath
      this.activePanel = keepPanel
      this.selectedAnnotationId = ''
      this.selectedEditableTextValue = ''
      this.selectedTextRegionId = ''
      this.editingTextRegionId = ''
      this.editingTextValue = ''
      this.previewPdfVersion = savedAt
      this.statusText = keepPanel === PdfEditPanel.REMOVE_TEXT ? '已删除文字，可继续点击红框删除' : '已更新文字，可继续点击蓝框编辑'
      this.injectPdfPathToWeb(previewPath, 'draft-immediate')
      setTimeout(() => {
        this.injectPdfPathToWeb(previewPath, 'draft-delayed')
      }, 260)
      setTimeout(() => {
        if (this.isTextRegionMode()) {
          void this.loadTextRegionsForCurrentPage()
        }
      }, 420)
      console.info(`[PdfEditPage] 保存后预览已生成: path=${previewPath}, operations=${operations.length}`)
    } catch (err) {
      const message = err instanceof Error ? err.message : `${err}`
      console.error(`[PdfEditPage] 保存后预览生成失败: ${message}`)
      this.statusText = '保存后预览生成失败，请重试'
      ToastUtil.show('保存后预览生成失败')
    } finally {
      this.isGeneratingDraftPreview = false
    }
  }

  private summarizeNativeOperations(operations: PdfNativeEditOperation[]): string {
    const parts: string[] = []
    const limit = Math.min(operations.length, 8)
    for (let index = 0; index < limit; index++) {
      const operation = operations[index]
      const imageFlag = operation.imagePath.length > 0 ? 1 : 0
      parts.push(`${index}:${operation.type}/p${operation.pageIndex}/obj=${operation.objectId}/textLen=${operation.text.length}/img=${imageFlag}/box=${operation.x},${operation.y},${operation.width},${operation.height}`)
    }
    if (operations.length > limit) {
      parts.push(`more=${operations.length - limit}`)
    }
    return parts.join('|')
  }

  private buildNativeEditOperations(): PdfNativeEditOperation[] {
    const operations: PdfNativeEditOperation[] = []
    for (let index = 0; index < this.annotations.length; index++) {
      const source = this.annotations[index]
      const operation = this.createNativeEditOperation(source)
      if (operation.type.length > 0) {
        operations.push(operation)
      }
    }
    return operations
  }

  private createNativeEditOperation(source: PdfEditAnnotationItem): PdfNativeEditOperation {
    const operation = new PdfNativeEditOperation()
    operation.pageIndex = source.pageIndex
    operation.objectId = source.sourceRegionId
    operation.text = source.text
    operation.x = source.pdfX
    operation.y = source.pdfY
    operation.width = source.pdfWidth
    operation.height = source.pdfHeight
    operation.pageWidth = source.pdfPageWidth
    operation.pageHeight = source.pdfPageHeight
    operation.imagePath = source.imagePath
    operation.rotation = source.rotation
    if (source.type === 'textDelete') {
      operation.type = 'deleteTextObject'
      return operation
    }
    if (source.type === 'textReplace') {
      operation.type = 'replaceTextObject'
      return operation
    }
    if (source.type === 'text') {
      if (source.text.length === 0) {
        return operation
      }
      operation.type = 'insertTextObject'
      operation.objectId = source.id
      operation.x = source.normalizedX
      operation.y = source.normalizedY
      operation.width = source.normalizedWidth
      operation.height = source.normalizedHeight
      operation.pageWidth = 1
      operation.pageHeight = 1
      return operation
    }
    if (source.type === 'signature' || source.type === 'signatureImage' || source.type === 'stamp') {
      operation.type = 'insertImageObject'
      operation.objectId = source.id
      operation.x = source.normalizedX
      operation.y = source.normalizedY
      operation.width = source.normalizedWidth
      operation.height = source.normalizedHeight
      operation.pageWidth = 1
      operation.pageHeight = 1
      return operation
    }
    return operation
  }

  private async savePdfWithFlatten(): Promise<void> {
    this.commitActiveDragIfNeeded()
    if (this.annotations.length === 0) {
      console.info(`[PdfEditPage] 无新增 PDF 编辑，保留当前 PDF 不重建: path=${this.pdfPath}, pages=${this.pages.length}`)
      AppStorage.setOrCreate(PDF_EDITOR_COMMIT_STORAGE_KEY, '')
      this.hasUnsavedChanges = false
      this.statusText = '没有新的编辑，已保留原 PDF'
      router.back()
      return
    }
    if (this.isSaving) {
      return
    }
    this.isSaving = true
    this.statusText = '正在合成签名到 PDF...'
    try {
      if (this.pages.length === 0) {
        throw new Error('当前没有可保存的 PDF 页面')
      }
      const savedAt = Date.now()
      console.info(`[PdfEditPage] 开始保存 PDF: pages=${this.pages.length}, annotations=${this.annotations.length}, currentPage=${this.currentPageIndex}`)
      const committedPages = await this.renderEditedPagesToImages(savedAt)
      const exportImagePaths = this.collectExportImagePaths(committedPages)
      if (committedPages.length !== this.pages.length || exportImagePaths.length !== this.pages.length) {
        throw new Error(`页面保存不完整: source=${this.pages.length}, commit=${committedPages.length}, export=${exportImagePaths.length}`)
      }
      let exportedPdfPath = this.pdfPath
      const exporter = new PdfExporter(this.context)
      const pdfPath = await exporter.exportToPdf(
        exportImagePaths,
        `pdf_edit_${this.getSafeFileSegment(this.documentId)}_${savedAt}`,
        {
          paperSize: PaperSize.FIT_IMAGE,
          margin: 0,
          quality: 90
        }
      )
      if (pdfPath !== null && pdfPath.length > 0) {
        exportedPdfPath = pdfPath
      } else {
        throw new Error('PDF 导出失败')
      }
      console.info(`[PdfEditPage] PDF 导出完成: pageCount=${exportImagePaths.length}, pdf=${exportedPdfPath}`)

      const commitData = new PdfEditCommitData()
      commitData.documentId = this.documentId
      commitData.currentPageIndex = this.currentPageIndex
      commitData.savedAt = savedAt
      commitData.exportedPdfPath = exportedPdfPath
      commitData.pages = []
      for (let index = 0; index < committedPages.length; index++) {
        commitData.pages.push(cloneSessionPage(committedPages[index]))
      }
      commitData.annotations = []
      for (let index = 0; index < this.annotations.length; index++) {
        commitData.annotations.push(cloneAnnotation(this.annotations[index]))
      }
      AppStorage.setOrCreate(PDF_EDITOR_COMMIT_STORAGE_KEY, JSON.stringify(commitData))
      this.hasUnsavedChanges = false
      this.statusText = 'PDF已保存'
      ToastUtil.show('PDF已保存')
      router.back()
    } catch (err) {
      console.error(`[PdfEditPage] 保存 PDF 失败: ${JSON.stringify(err)}`)
      this.statusText = '保存失败，请重试'
      ToastUtil.show('保存失败，请重试')
    } finally {
      this.isSaving = false
    }
  }

  private async renderEditedPagesToImages(savedAt: number): Promise<PdfEditSessionPage[]> {
    const nextPages: PdfEditSessionPage[] = []
    for (let pageIndex = 0; pageIndex < this.pages.length; pageIndex++) {
      const page = cloneSessionPage(this.pages[pageIndex])
      const pageAnnotations = this.collectAnnotationsForPage(pageIndex)
      if (pageAnnotations.length > 0) {
        const renderedPath = await this.renderPageWithAnnotations(page, pageIndex, pageAnnotations, savedAt)
        if (renderedPath.length > 0) {
          this.applyPageImagePath(page, renderedPath, savedAt)
        } else {
          throw new Error(`页面合成失败: page=${pageIndex}`)
        }
      } else {
        const localPath = await this.preparePageImagePath(page, pageIndex, savedAt)
        if (localPath.length > 0) {
          this.applyPageImagePath(page, localPath, savedAt)
        } else {
          throw new Error(`页面本地化失败: page=${pageIndex}`)
        }
      }
      nextPages.push(page)
    }
    return nextPages
  }

  private collectAnnotationsForPage(pageIndex: number): PdfEditAnnotationItem[] {
    const pageAnnotations: PdfEditAnnotationItem[] = []
    for (let index = 0; index < this.annotations.length; index++) {
      const item = this.annotations[index]
      if (item.pageIndex === pageIndex) {
        pageAnnotations.push(cloneAnnotation(item))
      }
    }
    return pageAnnotations
  }

  private async renderPageWithAnnotations(
    page: PdfEditSessionPage,
    pageIndex: number,
    pageAnnotations: PdfEditAnnotationItem[],
    savedAt: number
  ): Promise<string> {
    const textOperations = this.collectVisualTextOperations(pageAnnotations)
    const pixelAnnotations = this.collectPixelAnnotations(pageAnnotations)
    let sourcePath = ''
    if (textOperations.length > 0) {
      sourcePath = await this.renderPdfPageWithTextOperations(page, pageIndex, textOperations, savedAt)
    }
    if (sourcePath.length === 0) {
      sourcePath = await this.preparePageImagePath(page, pageIndex, savedAt)
    }
    if (sourcePath.length === 0) {
      console.warn(`[PdfEditPage] 页面没有可合成图片，跳过 page=${pageIndex}`)
      return ''
    }
    if (pixelAnnotations.length === 0) {
      return sourcePath
    }
    const pixelMap = await ImageUtil.loadFromFile(sourcePath, { maxWidth: 4096, maxHeight: 4096 })
    if (pixelMap === null) {
      console.warn(`[PdfEditPage] 页面图片解码失败，跳过 page=${pageIndex}, path=${sourcePath}`)
      return ''
    }
    try {
      const imageInfo = await pixelMap.getImageInfo()
      const imageWidth = imageInfo.size.width
      const imageHeight = imageInfo.size.height
      const pixelBuffer = new ArrayBuffer(imageWidth * imageHeight * 4)
      await pixelMap.readPixelsToBuffer(pixelBuffer)
      const pixels = new Uint8Array(pixelBuffer)
      const displayRect = this.resolvePageDisplayRect(imageWidth, imageHeight)
      console.info(
        `[PdfEditPage] 合成页面 page=${pageIndex}, image=${imageWidth}x${imageHeight}, ` +
          `display=${Math.round(displayRect.x)},${Math.round(displayRect.y)},${Math.round(displayRect.width)}x${Math.round(displayRect.height)}, ` +
          `scale=${displayRect.scale}, annotations=${pixelAnnotations.length}`
      )
      for (let index = 0; index < pixelAnnotations.length; index++) {
        const item = pixelAnnotations[index]
        console.info(`[PdfEditPage] 绘制标注 page=${pageIndex}, type=${item.type}, x=${item.x}, y=${item.y}, w=${item.width}, h=${item.height}, points=${item.points.length}`)
        await this.drawAnnotationToPixels(pixels, imageWidth, imageHeight, displayRect, item)
      }
      await pixelMap.writeBufferToPixels(pixelBuffer)
      const outputPath = this.getEditedPageLocalPath(page, pageIndex, savedAt)
      const primarySaved = await this.saveEditedPixelMap(pixelMap, outputPath, pageIndex)
      if (primarySaved) {
        return outputPath
      }
      const fallbackPath = `${this.context.cacheDir}/pdf_edit_flatten_${savedAt}_p${pageIndex}.jpg`
      console.warn(`[PdfEditPage] 页面合成图主路径写入失败，切换缓存路径 page=${pageIndex}, primary=${outputPath}, fallback=${fallbackPath}`)
      const fallbackSaved = await this.saveEditedPixelMap(pixelMap, fallbackPath, pageIndex)
      if (!fallbackSaved) {
        console.warn(`[PdfEditPage] 页面合成图写入失败 page=${pageIndex}, primary=${outputPath}, fallback=${fallbackPath}`)
        return ''
      }
      return fallbackPath
    } finally {
      pixelMap.release()
    }
  }

  private collectVisualTextOperations(items: PdfEditAnnotationItem[]): PdfEditAnnotationItem[] {
    const result: PdfEditAnnotationItem[] = []
    for (let index = 0; index < items.length; index++) {
      if (this.isVisualTextOperation(items[index])) {
        result.push(cloneAnnotation(items[index]))
      }
    }
    return result
  }

  private collectPixelAnnotations(items: PdfEditAnnotationItem[]): PdfEditAnnotationItem[] {
    const result: PdfEditAnnotationItem[] = []
    for (let index = 0; index < items.length; index++) {
      if (!this.isVisualTextOperation(items[index])) {
        result.push(cloneAnnotation(items[index]))
      }
    }
    return result
  }

  private isVisualTextOperation(item: PdfEditAnnotationItem): boolean {
    return (item.type === 'textDelete' || item.type === 'textReplace' || item.type === 'presetStamp') &&
      item.normalizedWidth > 0 && item.normalizedHeight > 0
  }

  private shouldRenderOcrTextOperationPreview(item: PdfEditAnnotationItem): boolean {
    return (item.type === 'textDelete' || item.type === 'textReplace') && this.isOcrTextOperation(item) &&
      item.pageIndex === this.currentPageIndex && item.width > 1 && item.height > 1
  }

  private getOcrTextOperationPreviewFontSize(item: PdfEditAnnotationItem): number {
    return Math.max(8, Math.min(28, item.height * 0.62))
  }

  private async renderPdfPageWithTextOperations(
    page: PdfEditSessionPage,
    pageIndex: number,
    textOperations: PdfEditAnnotationItem[],
    savedAt: number
  ): Promise<string> {
    if (textOperations.length === 0) {
      return ''
    }
    const operationsJson = this.buildVisualTextOperationsJson(textOperations)
    const outputPath = this.getEditedPageLocalPath(page, pageIndex, savedAt)
    try {
      const escapedOperations = this.escapeJavaScriptString(operationsJson)
      await this.webController.runJavaScript(
        `window._pdfEditTextReady = false; window._pdfEditTextResult = '';
         window.renderEditedPageToBase64(${pageIndex + 1}, '${escapedOperations}', 2.0, 0.94).then(function(r) {
           window._pdfEditTextResult = r || ''; window._pdfEditTextReady = true;
         }).catch(function(e) {
           window._pdfEditTextResult = ''; window._pdfEditTextReady = true;
         });`
      )
      let base64Jpeg = ''
      for (let poll = 0; poll < 40; poll++) {
        await this.sleep(250)
        const readyStr = await this.webController.runJavaScript('window._pdfEditTextReady')
        if (readyStr === 'true') {
          base64Jpeg = await this.webController.runJavaScript('window._pdfEditTextResult')
          break
        }
      }
      const cleanBase64 = this.normalizeRunJavaScriptString(base64Jpeg)
      if (cleanBase64.length < 100) {
        console.warn(`[PdfEditPage] 文字编辑页渲染结果为空 page=${pageIndex}, operations=${textOperations.length}`)
        return ''
      }
      const base64Helper = new util.Base64Helper()
      const imageBytes = base64Helper.decodeSync(cleanBase64)
      this.writeBinaryToFile(outputPath, this.copyBytesToArrayBuffer(imageBytes))
      console.info(`[PdfEditPage] 文字编辑已写入页面图 page=${pageIndex}, operations=${textOperations.length}, path=${outputPath}`)
      return outputPath
    } catch (err) {
      console.warn(`[PdfEditPage] 文字编辑页渲染失败 page=${pageIndex}, err=${JSON.stringify(err)}`)
      return ''
    }
  }

  private buildVisualTextOperationsJson(items: PdfEditAnnotationItem[]): string {
    const operations: PdfVisualTextOperation[] = []
    for (let index = 0; index < items.length; index++) {
      const item = items[index]
      const operation = new PdfVisualTextOperation()
      operation.type = item.type
      operation.x = this.clamp01(item.normalizedX)
      operation.y = this.clamp01(item.normalizedY)
      operation.width = this.clamp01(item.normalizedWidth)
      operation.height = this.clamp01(item.normalizedHeight)
      operation.text = item.text
      operation.color = item.color.length > 0 ? item.color : '#111827'
      operation.shape = item.sourceRegionId
      operations.push(operation)
    }
    return JSON.stringify(operations)
  }

  private escapeJavaScriptString(value: string): string {
    return value
      .replace(/\\/g, '\\\\')
      .replace(/'/g, "\\'")
      .replace(/\r/g, '\\r')
      .replace(/\n/g, '\\n')
  }

  private async drawAnnotationToPixels(
    pixels: Uint8Array,
    imageWidth: number,
    imageHeight: number,
    displayRect: PdfEditRenderRect,
    item: PdfEditAnnotationItem
  ): Promise<void> {
    if (item.type === 'signature') {
      this.drawSignatureToPixels(pixels, imageWidth, imageHeight, displayRect, item)
    } else if (item.type === 'removeText' || item.type === 'textDelete' || item.type === 'textReplace') {
      this.drawMaskToPixels(pixels, imageWidth, imageHeight, displayRect, item)
    } else if (item.type === 'stamp' || item.type === 'signatureImage') {
      await this.drawImageAnnotationToPixels(pixels, imageWidth, imageHeight, displayRect, item)
    }
  }

  private drawSignatureToPixels(
    pixels: Uint8Array,
    imageWidth: number,
    imageHeight: number,
    displayRect: PdfEditRenderRect,
    item: PdfEditAnnotationItem
  ): void {
    if (item.points.length === 0) {
      return
    }
    const color = this.parseColor(item.color)
    const targetX = (item.x - displayRect.x) / displayRect.scale
    const targetY = (item.y - displayRect.y) / displayRect.scale
    const targetWidth = item.width / displayRect.scale
    const targetHeight = item.height / displayRect.scale
    for (let index = 1; index < item.points.length; index++) {
      const current = item.points[index]
      const previous = item.points[index - 1]
      if (current.isBreak) {
        continue
      }
      const lineWidth = Math.max(1, this.getAnnotationLineThickness(item, index) / displayRect.scale)
      const startX = this.rotateLocalX(previous.x * targetWidth, previous.y * targetHeight, targetWidth, targetHeight, item.rotation) + targetX
      const startY = this.rotateLocalY(previous.x * targetWidth, previous.y * targetHeight, targetWidth, targetHeight, item.rotation) + targetY
      const endX = this.rotateLocalX(current.x * targetWidth, current.y * targetHeight, targetWidth, targetHeight, item.rotation) + targetX
      const endY = this.rotateLocalY(current.x * targetWidth, current.y * targetHeight, targetWidth, targetHeight, item.rotation) + targetY
      this.drawLine(pixels, imageWidth, imageHeight, startX, startY, endX, endY, lineWidth, color)
    }
  }

  private drawMaskToPixels(
    pixels: Uint8Array,
    imageWidth: number,
    imageHeight: number,
    displayRect: PdfEditRenderRect,
    item: PdfEditAnnotationItem
  ): void {
    const color = this.parseColor(item.color.length > 0 ? item.color : '#FFFFFF')
    const startX = Math.max(0, Math.floor((item.x - displayRect.x) / displayRect.scale))
    const startY = Math.max(0, Math.floor((item.y - displayRect.y) / displayRect.scale))
    const endX = Math.min(imageWidth - 1, Math.ceil((item.x + item.width - displayRect.x) / displayRect.scale))
    const endY = Math.min(imageHeight - 1, Math.ceil((item.y + item.height - displayRect.y) / displayRect.scale))
    for (let y = startY; y <= endY; y++) {
      for (let x = startX; x <= endX; x++) {
        this.writePixel(pixels, imageWidth, imageHeight, x, y, color)
      }
    }
  }

  private async drawImageAnnotationToPixels(
    pixels: Uint8Array,
    imageWidth: number,
    imageHeight: number,
    displayRect: PdfEditRenderRect,
    item: PdfEditAnnotationItem
  ): Promise<void> {
    const imagePath = normalizeLocalPath(item.imagePath)
    if (imagePath.length === 0) {
      console.warn(`[PdfEditPage] 图片标注路径为空，跳过合成: id=${item.id}, type=${item.type}`)
      return
    }
    const pixelMap = await ImageUtil.loadFromFile(imagePath, { maxWidth: 2048, maxHeight: 2048 })
    if (pixelMap === null) {
      console.warn(`[PdfEditPage] 图片标注加载失败，跳过合成: id=${item.id}, path=${imagePath}`)
      return
    }
    try {
      const info = await pixelMap.getImageInfo()
      const sourceWidth = info.size.width
      const sourceHeight = info.size.height
      if (sourceWidth <= 0 || sourceHeight <= 0) {
        console.warn(`[PdfEditPage] 图片标注尺寸异常，跳过合成: id=${item.id}, size=${sourceWidth}x${sourceHeight}`)
        return
      }
      const sourceBuffer = new ArrayBuffer(sourceWidth * sourceHeight * 4)
      await pixelMap.readPixelsToBuffer(sourceBuffer)
      const sourcePixels = new Uint8Array(sourceBuffer)
      const targetX = (item.x - displayRect.x) / displayRect.scale
      const targetY = (item.y - displayRect.y) / displayRect.scale
      const targetWidth = Math.max(1, item.width / displayRect.scale)
      const targetHeight = Math.max(1, item.height / displayRect.scale)
      const left = Math.max(0, Math.floor(targetX))
      const top = Math.max(0, Math.floor(targetY))
      const right = Math.min(imageWidth - 1, Math.ceil(targetX + targetWidth))
      const bottom = Math.min(imageHeight - 1, Math.ceil(targetY + targetHeight))
      for (let y = top; y <= bottom; y++) {
        for (let x = left; x <= right; x++) {
          const localX = x - targetX
          const localY = y - targetY
          const sourceLocalX = this.rotateLocalX(localX, localY, targetWidth, targetHeight, -item.rotation)
          const sourceLocalY = this.rotateLocalY(localX, localY, targetWidth, targetHeight, -item.rotation)
          if (sourceLocalX < 0 || sourceLocalY < 0 || sourceLocalX >= targetWidth || sourceLocalY >= targetHeight) {
            continue
          }
          const sourceX = Math.min(sourceWidth - 1, Math.max(0, Math.floor(sourceLocalX * sourceWidth / targetWidth)))
          const sourceY = Math.min(sourceHeight - 1, Math.max(0, Math.floor(sourceLocalY * sourceHeight / targetHeight)))
          const sourceOffset = (sourceY * sourceWidth + sourceX) * 4
          const alpha = sourcePixels[sourceOffset + 3]
          if (alpha <= 0) {
            continue
          }
          this.blendPixel(
            pixels,
            imageWidth,
            imageHeight,
            x,
            y,
            sourcePixels[sourceOffset],
            sourcePixels[sourceOffset + 1],
            sourcePixels[sourceOffset + 2],
            alpha
          )
        }
      }
      console.info(`[PdfEditPage] 图片标注已合成: id=${item.id}, type=${item.type}, src=${sourceWidth}x${sourceHeight}, dst=${Math.round(targetWidth)}x${Math.round(targetHeight)}`)
    } catch (err) {
      console.warn(`[PdfEditPage] 图片标注合成失败: id=${item.id}, type=${item.type}, err=${JSON.stringify(err)}`)
    } finally {
      pixelMap.release()
    }
  }

  private drawLine(
    pixels: Uint8Array,
    imageWidth: number,
    imageHeight: number,
    startX: number,
    startY: number,
    endX: number,
    endY: number,
    lineWidth: number,
    color: PdfEditColorRGBA
  ): void {
    const deltaX = endX - startX
    const deltaY = endY - startY
    const steps = Math.max(1, Math.ceil(Math.max(Math.abs(deltaX), Math.abs(deltaY))))
    for (let step = 0; step <= steps; step++) {
      const ratio = step / steps
      const x = startX + deltaX * ratio
      const y = startY + deltaY * ratio
      this.drawCircle(pixels, imageWidth, imageHeight, x, y, lineWidth / 2, color)
    }
  }

  private drawCircle(
    pixels: Uint8Array,
    imageWidth: number,
    imageHeight: number,
    centerX: number,
    centerY: number,
    radius: number,
    color: PdfEditColorRGBA
  ): void {
    const safeRadius = Math.max(1, radius)
    const left = Math.max(0, Math.floor(centerX - safeRadius))
    const right = Math.min(imageWidth - 1, Math.ceil(centerX + safeRadius))
    const top = Math.max(0, Math.floor(centerY - safeRadius))
    const bottom = Math.min(imageHeight - 1, Math.ceil(centerY + safeRadius))
    const radiusSquared = safeRadius * safeRadius
    for (let y = top; y <= bottom; y++) {
      for (let x = left; x <= right; x++) {
        const dx = x - centerX
        const dy = y - centerY
        if (dx * dx + dy * dy <= radiusSquared) {
          this.writePixel(pixels, imageWidth, imageHeight, x, y, color)
        }
      }
    }
  }

  private writePixel(
    pixels: Uint8Array,
    imageWidth: number,
    imageHeight: number,
    x: number,
    y: number,
    color: PdfEditColorRGBA
  ): void {
    if (x < 0 || y < 0 || x >= imageWidth || y >= imageHeight) {
      return
    }
    const offset = (y * imageWidth + x) * 4
    const alpha = color.alpha / 255
    pixels[offset] = Math.round(color.red * alpha + pixels[offset] * (1 - alpha))
    pixels[offset + 1] = Math.round(color.green * alpha + pixels[offset + 1] * (1 - alpha))
    pixels[offset + 2] = Math.round(color.blue * alpha + pixels[offset + 2] * (1 - alpha))
    pixels[offset + 3] = 255
  }

  private blendPixel(
    pixels: Uint8Array,
    imageWidth: number,
    imageHeight: number,
    x: number,
    y: number,
    red: number,
    green: number,
    blue: number,
    alphaValue: number
  ): void {
    if (x < 0 || y < 0 || x >= imageWidth || y >= imageHeight) {
      return
    }
    const offset = (y * imageWidth + x) * 4
    const alpha = alphaValue / 255
    pixels[offset] = Math.round(red * alpha + pixels[offset] * (1 - alpha))
    pixels[offset + 1] = Math.round(green * alpha + pixels[offset + 1] * (1 - alpha))
    pixels[offset + 2] = Math.round(blue * alpha + pixels[offset + 2] * (1 - alpha))
    pixels[offset + 3] = 255
  }

  private rotateLocalX(x: number, y: number, width: number, height: number, angle: number): number {
    if (Math.abs(angle) < 0.01) {
      return x
    }
    const radians = angle * Math.PI / 180
    const centerX = width / 2
    const centerY = height / 2
    const dx = x - centerX
    const dy = y - centerY
    return centerX + dx * Math.cos(radians) - dy * Math.sin(radians)
  }

  private rotateLocalY(x: number, y: number, width: number, height: number, angle: number): number {
    if (Math.abs(angle) < 0.01) {
      return y
    }
    const radians = angle * Math.PI / 180
    const centerX = width / 2
    const centerY = height / 2
    const dx = x - centerX
    const dy = y - centerY
    return centerY + dx * Math.sin(radians) + dy * Math.cos(radians)
  }

  private parseColor(value: string): PdfEditColorRGBA {
    const result = new PdfEditColorRGBA()
    let hex = value
    if (hex.startsWith('#')) {
      hex = hex.substring(1)
    }
    if (hex.length === 3) {
      result.red = this.hexPairToNumber(hex.charAt(0), hex.charAt(0))
      result.green = this.hexPairToNumber(hex.charAt(1), hex.charAt(1))
      result.blue = this.hexPairToNumber(hex.charAt(2), hex.charAt(2))
      return result
    }
    if (hex.length >= 6) {
      result.red = this.hexPairToNumber(hex.charAt(0), hex.charAt(1))
      result.green = this.hexPairToNumber(hex.charAt(2), hex.charAt(3))
      result.blue = this.hexPairToNumber(hex.charAt(4), hex.charAt(5))
    }
    return result
  }

  private hexPairToNumber(first: string, second: string): number {
    return this.hexCharToNumber(first) * 16 + this.hexCharToNumber(second)
  }

  private hexCharToNumber(value: string): number {
    const lower = value.toLowerCase()
    if (lower === '0') {
      return 0
    }
    if (lower === '1') {
      return 1
    }
    if (lower === '2') {
      return 2
    }
    if (lower === '3') {
      return 3
    }
    if (lower === '4') {
      return 4
    }
    if (lower === '5') {
      return 5
    }
    if (lower === '6') {
      return 6
    }
    if (lower === '7') {
      return 7
    }
    if (lower === '8') {
      return 8
    }
    if (lower === '9') {
      return 9
    }
    if (lower === 'a') {
      return 10
    }
    if (lower === 'b') {
      return 11
    }
    if (lower === 'c') {
      return 12
    }
    if (lower === 'd') {
      return 13
    }
    if (lower === 'e') {
      return 14
    }
    if (lower === 'f') {
      return 15
    }
    return 0
  }

  private resolvePageDisplayRect(imageWidth: number, imageHeight: number): PdfEditRenderRect {
    const rect = new PdfEditRenderRect()
    const containerWidth = this.previewAreaWidth > 1 ? this.previewAreaWidth : 360
    const containerHeight = this.previewAreaHeight > 1 ? this.previewAreaHeight : 640
    const scale = Math.min(containerWidth / imageWidth, containerHeight / imageHeight)
    rect.width = imageWidth * scale
    rect.height = imageHeight * scale
    rect.x = (containerWidth - rect.width) / 2
    rect.y = (containerHeight - rect.height) / 2
    rect.scale = scale
    return rect
  }

  private applyPageImagePath(page: PdfEditSessionPage, imagePath: string, savedAt: number): void {
    page.rawImagePath = imagePath
    page.displayImagePath = this.resolveDisplayPath(imagePath)
    page.rawThumbPath = imagePath
    page.displayThumbPath = this.resolveDisplayPath(imagePath)
    page.previewVersion = savedAt
  }

  private async preparePageImagePath(
    page: PdfEditSessionPage,
    pageIndex: number,
    savedAt: number
  ): Promise<string> {
    const localPath = this.resolvePageImagePath(page)
    if (localPath.length > 0) {
      return localPath
    }

    const remoteUrl = this.resolveRemotePageImageUrl(page)
    if (remoteUrl.length === 0) {
      return ''
    }

    const outputPath = `${this.context.cacheDir}/pdf_edit_source_${savedAt}_p${pageIndex}.jpg`
    const data = await this.downloadPageImageBytes(remoteUrl)
    this.writeBinaryToFile(outputPath, data)
    console.info(`[PdfEditPage] 页面图片已本地化 page=${pageIndex}, size=${data.byteLength}, path=${outputPath}`)
    return outputPath
  }

  private resolveRemotePageImageUrl(page: PdfEditSessionPage): string {
    const candidates: string[] = [
      page.rawImagePath,
      page.displayImagePath,
      page.rawThumbPath,
      page.displayThumbPath
    ]
    for (let index = 0; index < candidates.length; index++) {
      const candidate = candidates[index]
      if (this.isRemoteImageSource(candidate)) {
        return candidate
      }
    }
    return ''
  }

  private isRemoteImageSource(value: string): boolean {
    if (value.length === 0 || value.startsWith('file://') || value.startsWith('resource://')) {
      return false
    }
    const lower = value.toLowerCase()
    if (lower.startsWith('http://') || lower.startsWith('https://')) {
      return true
    }
    return lower.includes('.jpg') || lower.includes('.jpeg') || lower.includes('.png') ||
      lower.includes('ossaccesskey') || lower.includes('x-oss-')
  }

  private async downloadPageImageBytes(sourceUrl: string): Promise<ArrayBuffer> {
    if (ossService.isPrivateOssUrl(sourceUrl)) {
      const signedUrl = await this.resolveBinaryDownloadUrl(sourceUrl)
      if (signedUrl !== sourceUrl) {
        return await this.downloadHttpBytes(signedUrl)
      }
      return await ossService.downloadFile(sourceUrl)
    }
    return await this.downloadHttpBytes(sourceUrl)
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

  private async downloadHttpBytes(url: string): Promise<ArrayBuffer> {
    const httpRequest = http.createHttp()
    try {
      const response = await httpRequest.request(url, {
        method: http.RequestMethod.GET,
        expectDataType: http.HttpDataType.ARRAY_BUFFER,
        connectTimeout: 15000,
        readTimeout: 60000,
        maxLimit: 50 * 1024 * 1024
      })
      if (response.responseCode < 200 || response.responseCode >= 300) {
        throw new Error(`下载页面图片失败: ${response.responseCode}`)
      }
      return response.result as ArrayBuffer
    } finally {
      httpRequest.destroy()
    }
  }

  private writeBinaryToFile(filePath: string, data: ArrayBuffer): void {
    this.ensureParentDir(filePath)
    try {
      if (fs.accessSync(filePath)) {
        fs.unlinkSync(filePath)
      }
    } catch {
    }
    const file = fs.openSync(filePath, fs.OpenMode.CREATE | fs.OpenMode.WRITE_ONLY)
    try {
      fs.writeSync(file.fd, data)
    } finally {
      fs.closeSync(file)
    }
  }

  private copyBytesToArrayBuffer(source: Uint8Array): ArrayBuffer {
    const buffer = new ArrayBuffer(source.byteLength)
    const target = new Uint8Array(buffer)
    for (let index = 0; index < source.byteLength; index++) {
      target[index] = source[index]
    }
    return buffer
  }

  private collectExportImagePaths(pages: PdfEditSessionPage[]): string[] {
    const imagePaths: string[] = []
    for (let index = 0; index < pages.length; index++) {
      const pagePath = this.resolvePageImagePath(pages[index])
      if (pagePath.length > 0) {
        imagePaths.push(pagePath)
      }
    }
    return imagePaths
  }

  private async saveEditedPixelMap(pixelMap: image.PixelMap, outputPath: string, pageIndex: number): Promise<boolean> {
    const packedData = await this.packEditedPixelMap(pixelMap, pageIndex)
    if (packedData === null) {
      return false
    }
    try {
      this.writeBinaryToFile(outputPath, packedData)
    } catch (err) {
      console.warn(`[PdfEditPage] 页面合成图写入文件失败 page=${pageIndex}, path=${outputPath}, err=${JSON.stringify(err)}`)
      return false
    }
    try {
      const stat = fs.statSync(outputPath)
      if (stat.size > 0) {
        console.info(`[PdfEditPage] 页面合成图写入完成 page=${pageIndex}, size=${stat.size}, path=${outputPath}`)
        return true
      }
      console.warn(`[PdfEditPage] 页面合成图文件为空 page=${pageIndex}, path=${outputPath}`)
    } catch (err) {
      console.warn(`[PdfEditPage] 页面合成图写入后校验失败 page=${pageIndex}, path=${outputPath}, err=${JSON.stringify(err)}`)
    }
    return false
  }

  private async packEditedPixelMap(pixelMap: image.PixelMap, pageIndex: number): Promise<ArrayBuffer | null> {
    const imagePacker = image.createImagePacker()
    try {
      const packOptions: image.PackingOption = {
        format: 'image/jpeg',
        quality: 94
      }
      const packedData = await imagePacker.packing(pixelMap, packOptions)
      if (packedData.byteLength > 0) {
        return packedData
      }
      console.warn(`[PdfEditPage] 页面合成图 JPEG 编码结果为空 page=${pageIndex}`)
    } catch (err) {
      console.warn(`[PdfEditPage] 页面合成图 JPEG 编码失败 page=${pageIndex}, err=${JSON.stringify(err)}`)
    } finally {
      imagePacker.release()
    }
    return null
  }

  private resolvePageImagePath(page: PdfEditSessionPage): string {
    const candidates: string[] = [
      page.rawImagePath,
      page.displayImagePath,
      page.rawThumbPath,
      page.displayThumbPath
    ]
    for (let index = 0; index < candidates.length; index++) {
      const candidate = normalizeLocalPath(candidates[index])
      if (candidate.length === 0 || candidate.startsWith('http://') || candidate.startsWith('https://')) {
        continue
      }
      try {
        if (fs.accessSync(candidate)) {
          return candidate
        }
      } catch {
      }
    }
    return ''
  }

  private resolveDisplayPath(path: string): string {
    if (path.length === 0) {
      return ''
    }
    if (path.startsWith('file://')) {
      return path
    }
    return fileUri.getUriFromPath(path)
  }

  private getEditedPageLocalPath(page: PdfEditSessionPage, pageIndex: number, savedAt: number): string {
    const safeDocumentId = this.getSafeFileSegment(this.documentId)
    const safePageId = this.getSafeFileSegment(page.id.length > 0 ? page.id : `page_${pageIndex}`)
    return `${this.context.filesDir}/documents/${safeDocumentId}/edits/${safePageId}_${savedAt}.jpg`
  }

  private ensureParentDir(path: string): void {
    const lastSlash = path.lastIndexOf('/')
    if (lastSlash <= 0) {
      return
    }
    const dir = path.substring(0, lastSlash)
    try {
      fs.accessSync(dir)
    } catch {
      fs.mkdirSync(dir, true)
    }
  }

  private getSafeFileSegment(value: string): string {
    const replaced = value.replace(/[^a-zA-Z0-9_-]/g, '_')
    return replaced.length > 0 ? replaced : 'document'
  }

  private updatePreviewArea(area: Area): void {
    const width = this.lengthToNumber(area.width)
    const height = this.lengthToNumber(area.height)
    if (width > 1 && height > 1) {
      const changed = Math.abs(width - this.previewAreaWidth) > 1 || Math.abs(height - this.previewAreaHeight) > 1
      this.previewAreaWidth = width
      this.previewAreaHeight = height
      if (changed && this.isDocumentReady) {
        setTimeout(() => {
          void this.refreshRenderedPageMetrics()
        }, 120)
      }
    }
  }

  private lengthToNumber(value: Length): number {
    if (typeof value === 'number') {
      return value
    }
    const text = `${value}`.replace('vp', '').replace('px', '')
    const parsed = Number(text)
    if (Number.isNaN(parsed)) {
      return 0
    }
    return parsed
  }

  @Builder
  PresetStampAnnotationView(item: PdfEditAnnotationItem) {
    Row() {
      Text(item.text)
        .fontSize(item.text === '已阅' ? 24 : 17)
        .fontWeight(FontWeight.Medium)
        .fontColor(item.color.length > 0 ? item.color : '#16A34A')
        .textAlign(TextAlign.Center)
        .maxLines(1)
    }
    .width(item.width)
    .height(item.height)
    .justifyContent(FlexAlign.Center)
    .alignItems(VerticalAlign.Center)
    .border({
      width: 2,
      color: item.color.length > 0 ? item.color : '#16A34A'
    })
    .borderRadius(item.sourceRegionId === 'oval' ? 999 : 6)
  }

  @Builder
  BrushSizeOption(size: number) {
    Stack() {
      Circle()
        .width(38)
        .height(38)
        .fill(Color.White)
        .stroke(this.signatureThickness === size ? '#1677FF' : '#E5E7EB')
        .strokeWidth(this.signatureThickness === size ? 2 : 1)
      Row()
        .width(24)
        .height(size)
        .backgroundColor('#4B5563')
        .borderRadius(size / 2)
    }
    .width(42)
    .height(42)
    .onClick(() => {
      this.signatureThickness = size
      this.showBrushSizePanel = false
    })
  }

  @Builder
  CurrentBrushPreview() {
    Column() {
      Image($r('app.media.ic_pdf_tool_pen'))
        .width(17)
        .height(17)
      Row()
        .width(24)
        .height(this.signatureThickness)
        .backgroundColor(this.signatureColor)
        .borderRadius(this.signatureThickness / 2)
        .margin({ top: 3 })
    }
    .width(44)
    .height(44)
    .justifyContent(FlexAlign.Center)
    .alignItems(HorizontalAlign.Center)
  }

  @Builder
  TextRegionLoadingOverlay() {
    Stack() {
      Column() {
        LoadingProgress()
          .width(36)
          .height(36)
          .color('#1677FF')
        Text(this.getTextRegionLoadingTitle())
          .fontSize(14)
          .fontWeight(FontWeight.Medium)
          .fontColor('#111827')
          .margin({ top: 12 })
          .maxLines(1)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
        Text(this.getTextRegionLoadingDetail())
          .fontSize(12)
          .fontColor('#6B7280')
          .margin({ top: 6 })
          .maxLines(1)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
      }
      .width(236)
      .padding({ left: 18, right: 18, top: 18, bottom: 18 })
      .backgroundColor('#FFFFFFFF')
      .borderRadius(16)
      .shadow({ radius: 16, color: '#22000000', offsetX: 0, offsetY: 4 })
      .alignItems(HorizontalAlign.Center)
    }
    .width('100%')
    .height('100%')
    .backgroundColor('#18FFFFFF')
    .alignContent(Alignment.Center)
    .hitTestBehavior(HitTestMode.Default)
    .onClick(() => {
      this.statusText = this.getTextRegionLoadingTitle()
    })
  }

  build() {
    if (this.isSignatureComposer) {
      Column() {
        Row() {
          Text('退出')
            .fontSize(15)
            .fontColor('#111827')
            .width(96)
            .height(48)
            .textAlign(TextAlign.Center)
            .onClick(() => {
              this.exitSignatureComposer()
            })

          Text('添加签名')
            .fontSize(18)
            .fontWeight(FontWeight.Bold)
            .fontColor('#111827')
            .layoutWeight(1)
            .textAlign(TextAlign.Center)

          Text('完成')
            .fontSize(15)
            .fontColor(this.signatureDraftPoints.length > 1 ? '#1677FF' : '#9CA3AF')
            .width(96)
            .height(48)
            .textAlign(TextAlign.Center)
            .onClick(() => {
              this.completeSignatureComposer()
            })
        }
        .width('100%')
        .height(50 + this.topSafeHeight)
        .padding({ top: this.topSafeHeight, left: 12, right: 12 })
        .alignItems(VerticalAlign.Center)

        Stack() {
          Text('签名区域')
            .fontSize(52)
            .fontColor('#07000000')
            .textAlign(TextAlign.Center)

          ForEach(this.signatureDraftPoints, (point: PdfEditStrokePoint, index: number) => {
            if (index > 0 && !point.isBreak) {
              Row()
                .width(this.getDraftLineLength(index))
                .height(this.getDraftLineThickness(index))
                .backgroundColor(this.signatureColor)
                .borderRadius(this.getDraftLineThickness(index) / 2)
                .position({
                  x: this.getDraftLineCenterX(index) - this.getDraftLineLength(index) / 2,
                  y: this.getDraftLineCenterY(index) - this.getDraftLineThickness(index) / 2
                })
                .rotate({ angle: this.getDraftLineAngle(index) })
            }
            Circle()
              .width(this.getDraftPointThickness(index))
              .height(this.getDraftPointThickness(index))
              .fill(this.signatureColor)
              .position({
                x: point.x - this.getDraftPointThickness(index) / 2,
                y: point.y - this.getDraftPointThickness(index) / 2
              })
          }, (point: PdfEditStrokePoint, index: number) => `draft_${index}_${Math.round(point.x)}_${Math.round(point.y)}`)
        }
        .width('90%')
        .layoutWeight(1)
        .backgroundColor(Color.White)
        .borderRadius(12)
        .shadow({ radius: 10, color: '#10000000', offsetX: 0, offsetY: 3 })
        .onTouch((event: TouchEvent) => {
          if (event.touches.length === 0) {
            return
          }
          const touch = event.touches[0]
          if (event.type === TouchType.Down) {
            this.addSignatureDraftPoint(touch.x, touch.y, true)
          } else if (event.type === TouchType.Move) {
            this.addSignatureDraftPoint(touch.x, touch.y, false)
          }
        })

        Stack() {
          Row() {
            Stack() {
              this.CurrentBrushPreview()
            }
              .width(44)
              .height(44)
              .onClick(() => {
                this.showBrushSizePanel = !this.showBrushSizePanel
              })

            Stack() {
              Image($r('app.media.ic_pdf_chevron_down'))
                .width(18)
                .height(18)
            }
              .width(24)
              .height(44)
              .onClick(() => {
                this.showBrushSizePanel = !this.showBrushSizePanel
              })

            Circle().width(20).height(20).fill('#111827').margin({ left: 18 }).onClick(() => { this.signatureColor = '#111827' })
            Circle().width(20).height(20).fill('#2F80ED').margin({ left: 10 }).onClick(() => { this.signatureColor = '#2F80ED' })
            Circle().width(20).height(20).fill('#F00000').margin({ left: 10 }).onClick(() => { this.signatureColor = '#F00000' })
            Circle().width(20).height(20).fill('#F59E0B').margin({ left: 10 }).onClick(() => { this.signatureColor = '#F59E0B' })

            Blank().layoutWeight(1)

            Text('清空')
              .fontSize(15)
              .fontColor('#374151')
              .width(72)
              .height(44)
              .textAlign(TextAlign.Center)
              .onClick(() => {
                this.clearSignatureDraft()
              })
          }
          .width('90%')
          .height(64)
          .alignItems(VerticalAlign.Center)

          if (this.showBrushSizePanel) {
            Row() {
              this.BrushSizeOption(3)
              this.BrushSizeOption(5)
              this.BrushSizeOption(7)
            }
            .width(154)
            .height(58)
            .padding({ left: 10, right: 10 })
            .backgroundColor(Color.White)
            .borderRadius(29)
            .shadow({ radius: 10, color: '#22000000', offsetX: 0, offsetY: 3 })
            .position({ x: 34, y: -56 })
            .alignItems(VerticalAlign.Center)
            .justifyContent(FlexAlign.SpaceAround)
          }
        }
        .width('100%')
        .height(76 + this.bottomSafeHeight)
        .padding({ bottom: this.bottomSafeHeight })
        .alignContent(Alignment.Center)
      }
      .width('100%')
      .height('100%')
      .backgroundColor('#F6F7F9')
    } else {
    Column() {
      Row() {
        Stack() {
          Image($r('app.media.ic_pdf_nav_back'))
            .width(22)
            .height(22)
        }
          .width(40)
          .height(40)
          .backgroundColor(Color.Transparent)
          .onClick(() => {
            this.goBack()
          })

        Text(this.title)
          .fontSize(17)
          .fontWeight(FontWeight.Bold)
          .fontColor('#222222')
          .textAlign(TextAlign.Center)
        .layoutWeight(1)
        .padding({ left: 12, right: 12 })

        Button(this.isEditingPanelActive() ? '取消编辑' : '保存')
          .width(this.isEditingPanelActive() ? 78 : 64)
          .height(36)
          .fontSize(15)
          .backgroundColor(Color.Transparent)
          .fontColor(this.isEditingPanelActive() ? '#374151' : '#1677FF')
          .enabled(this.isDocumentReady && !this.isSaving)
          .onClick(() => {
            if (this.isEditingPanelActive()) {
              this.cancelCurrentEditMode()
            } else {
              void this.savePdf()
            }
          })
      }
      .width('100%')
      .height(58 + this.topSafeHeight)
      .padding({ left: 16, right: 16, top: this.topSafeHeight })
      .backgroundColor(Color.White)

      if (this.isLoading) {
        Column() {
          LoadingProgress()
            .width(42)
            .height(42)
          Text(this.statusText)
            .fontSize(14)
            .fontColor('#6B7280')
            .margin({ top: 14 })
        }
        .width('100%')
        .layoutWeight(1)
        .justifyContent(FlexAlign.Center)
        .backgroundColor('#F3F4F6')
      } else if (this.isDocumentReady) {
        Stack() {
          Web({ src: `${PDF_EDIT_VIEWER_URL}&singlePage=true&lockPage=true&page=${this.currentPageIndex + 1}&t=${this.previewPdfVersion}`, controller: this.webController })
            .width('100%')
            .height('100%')
            .enabled(this.shouldEnablePdfWebPreview())
            .zIndex(0)
            .javaScriptAccess(true)
            .domStorageAccess(true)
            .fileAccess(true)
            .zoomAccess(true)
            .javaScriptProxy({
              object: {
                onPageChanged: (page: number, total: number) => {
                  this.handlePdfPageChanged(page, total)
                }
              },
              name: 'android',
              methodList: ['onPageChanged'],
              controller: this.webController
            })
            .onPageEnd(() => {
              this.injectPdfToWeb()
            })

          if (this.isLoadingTextRegions && this.isTextRegionMode()) {
            Stack() {
              this.TextRegionLoadingOverlay()
            }
            .width('100%')
            .height('100%')
            .zIndex(55)
          }

          if (this.shouldShowTextModeEmptyState()) {
            Column() {
              Text(this.isPdfiumDirectEditEnabled ? '当前页没有可直接编辑文字' : '直接文字编辑不可用')
                .fontSize(16)
                .fontWeight(FontWeight.Bold)
                .fontColor('#111827')
              Text(this.getTextModeDetail())
                .fontSize(12)
                .fontColor('#6B7280')
                .lineHeight(18)
                .textAlign(TextAlign.Center)
                .margin({ top: 8 })
              if (this.isPdfiumDirectEditEnabled) {
                Button('重新检测')
                  .height(34)
                  .margin({ top: 12 })
                  .backgroundColor('#111827')
                  .fontColor(Color.White)
                  .onClick(() => {
                    void this.loadTextRegionsForCurrentPage()
                  })
              }
            }
            .width(this.previewAreaWidth > 32 ? this.previewAreaWidth - 32 : 328)
            .padding({ left: 16, right: 16, top: 16, bottom: 16 })
            .backgroundColor('#F9FAFBEE')
            .borderRadius(14)
            .border({ width: 1, color: '#E5E7EB' })
            .position({ x: 16, y: 24 })
            .zIndex(25)
            .onClick(() => {
              ToastUtil.show(this.isPdfiumDirectEditEnabled ? '当前页没有可直接编辑文字对象' : this.nativeTextSupportMessage)
            })
          }

          if (this.isTextRegionMode()) {
            Stack() {
              ForEach(this.textRegions, (region: PdfTextRegionItem) => {
                if (region.pageIndex === this.currentPageIndex && this.shouldRenderTextRegion(region)) {
                  Stack() {
                    Rect()
                      .width(this.getTextRegionDrawWidth(region))
                      .height(this.getTextRegionDrawHeight(region))
                      .fill(this.getTextRegionFillColor(region))
                      .stroke(this.getTextRegionStrokeColor(region))
                      .strokeWidth(this.getTextRegionStrokeWidth(region))
                      .strokeDashArray(this.getTextRegionStrokeDash(region))
                  }
                  .width(this.getTextRegionDrawWidth(region))
                  .height(this.getTextRegionDrawHeight(region))
                  .position({ x: this.getTextRegionDrawLocalX(region), y: this.getTextRegionDrawLocalY(region) })
                  .hitTestBehavior(HitTestMode.Default)
                  .onClick(() => {
                    this.handleTextRegionClick(region)
                  })
                }
              }, (region: PdfTextRegionItem) => this.getTextRegionKey(region))
            }
            .width(this.resolveTextLayerDisplayRect().width)
            .height(this.resolveTextLayerDisplayRect().height)
            .position({
              x: this.resolveTextLayerDisplayRect().x,
              y: this.resolveTextLayerDisplayRect().y
            })
            .clip(true)
            .zIndex(24)
            .hitTestBehavior(HitTestMode.Transparent)
          }

          ForEach(this.annotations, (item: PdfEditAnnotationItem) => {
            if (this.shouldRenderOcrTextOperationPreview(item)) {
              Stack() {
                Rect()
                  .width(item.width)
                  .height(item.height)
                  .fill('#FFFFFF')
                if (item.type === 'textReplace' && item.text.length > 0) {
                  Text(item.text)
                    .width(item.width)
                    .height(item.height)
                    .fontSize(this.getOcrTextOperationPreviewFontSize(item))
                    .fontColor(item.color.length > 0 ? item.color : '#111827')
                    .textAlign(TextAlign.Start)
                    .maxLines(2)
                    .padding({ left: 4, right: 4 })
                }
                Rect()
                  .width(item.width)
                  .height(item.height)
                  .fill(Color.Transparent)
                  .stroke(item.type === 'textDelete' ? '#33EF4444' : '#331677FF')
                  .strokeWidth(0.8)
                  .strokeDashArray([4, 3])
              }
              .width(item.width)
              .height(item.height)
              .position({ x: item.x, y: item.y })
              .zIndex(29)
              .hitTestBehavior(HitTestMode.None)
            } else if (item.pageIndex === this.currentPageIndex &&
              (item.type === 'stamp' || item.type === 'signatureImage' || item.type === 'presetStamp')) {
              Stack() {
                if (item.type === 'presetStamp') {
                  this.PresetStampAnnotationView(item)
                } else {
                  Image(fileUri.getUriFromPath(item.imagePath))
                    .width(item.width)
                    .height(item.height)
                    .objectFit(ImageFit.Contain)
                }
                if (this.selectedAnnotationId === item.id) {
                  Rect()
                    .width(item.width)
                    .height(item.height)
                    .fill(Color.Transparent)
                    .stroke('#0EA5E9')
                    .strokeWidth(1.5)
                  Stack() {
                    Circle()
                      .width(18)
                      .height(18)
                      .fill(Color.White)
                      .stroke('#0EA5E9')
                      .strokeWidth(1.5)
                    Image($r('app.media.ic_pdf_control_delete'))
                      .width(18)
                      .height(18)
                  }
                  .width(18)
                  .height(18)
                  .position({ x: -9, y: -9 })
                  .onClick(() => {
                    this.removeAnnotation(item.id)
                  })
                  Stack() {
                    Circle()
                      .width(18)
                      .height(18)
                      .fill(Color.White)
                      .stroke('#0EA5E9')
                      .strokeWidth(1.5)
                    Image($r('app.media.ic_pdf_control_rotate'))
                      .width(18)
                      .height(18)
                  }
                  .width(18)
                  .height(18)
                  .position({ x: item.width - 9, y: -9 })
                  .gesture(
                    PanGesture()
                      .onActionStart(() => {
                        this.rememberTransformStartById(item.id)
                      })
                      .onActionUpdate((event: GestureEvent) => {
                        this.updateAnnotationRotate(item.id, event.offsetX)
                      })
                  )
                  Stack() {
                    Circle()
                      .width(18)
                      .height(18)
                      .fill(Color.White)
                      .stroke('#0EA5E9')
                      .strokeWidth(1.5)
                    Image($r('app.media.ic_pdf_control_resize'))
                      .width(18)
                      .height(18)
                  }
                  .width(18)
                  .height(18)
                  .position({ x: item.width - 9, y: item.height - 9 })
                  .gesture(
                    PanGesture()
                      .onActionStart(() => {
                        this.rememberTransformStartById(item.id)
                      })
                      .onActionUpdate((event: GestureEvent) => {
                        this.updateAnnotationResize(item.id, event.offsetX, event.offsetY)
                      })
                  )
                }
              }
                .width(item.width)
                .height(item.height)
                .position({ x: item.x, y: item.y })
                .translate({ x: this.getAnnotationDragOffsetX(item), y: this.getAnnotationDragOffsetY(item) })
                .rotate({ angle: item.rotation })
                .onClick(() => {
                  this.selectAnnotation(item.id)
                })
                .gesture(
                  PanGesture()
                    .onActionStart(() => {
                      this.startAnnotationMove(item.id)
                    })
                    .onActionUpdate((event: GestureEvent) => {
                      this.updateAnnotationMove(item.id, event.offsetX, event.offsetY)
                    })
                    .onActionEnd(() => {
                      this.commitAnnotationMove(item.id)
                    })
                )
            } else if (item.pageIndex === this.currentPageIndex && item.type === 'text') {
              Stack() {
                Text(item.text)
                  .width(item.width)
                  .height(item.height)
                  .fontSize(Math.max(12, Math.min(28, item.height * 0.52)))
                  .fontColor(item.color)
                  .textAlign(TextAlign.Center)
                  .maxLines(2)
                  .padding({ left: 6, right: 6, top: 4, bottom: 4 })
                Rect()
                  .width(item.width)
                  .height(item.height)
                  .fill(Color.Transparent)
                  .stroke('#1677FF')
                  .strokeWidth(this.selectedAnnotationId === item.id ? 1.2 : 0.8)
                  .strokeDashArray(this.selectedAnnotationId === item.id ? [6, 3] : [4, 3])
                if (this.selectedAnnotationId === item.id) {
                  Stack() {
                    Circle()
                      .width(18)
                      .height(18)
                      .fill(Color.White)
                      .stroke('#1677FF')
                      .strokeWidth(1.2)
                    Image($r('app.media.ic_pdf_control_delete'))
                      .width(18)
                      .height(18)
                  }
                  .width(18)
                  .height(18)
                  .position({ x: -9, y: -9 })
                  .onClick(() => {
                    this.removeAnnotation(item.id)
                  })

                  Stack() {
                    Circle()
                      .width(18)
                      .height(18)
                      .fill(Color.White)
                      .stroke('#1677FF')
                      .strokeWidth(1.2)
                    Image($r('app.media.ic_pdf_control_resize'))
                      .width(18)
                      .height(18)
                  }
                  .width(18)
                  .height(18)
                  .position({ x: item.width - 9, y: item.height - 9 })
                  .gesture(
                    PanGesture()
                      .onActionStart(() => {
                        this.selectAnnotation(item.id)
                        this.rememberTransformStartById(item.id)
                      })
                      .onActionUpdate((event: GestureEvent) => {
                        this.updateAnnotationResize(item.id, event.offsetX, event.offsetY)
                      })
                  )
                }
              }
              .width(item.width)
              .height(item.height)
              .position({ x: item.x, y: item.y })
              .translate({ x: this.getAnnotationDragOffsetX(item), y: this.getAnnotationDragOffsetY(item) })
              .zIndex(this.selectedAnnotationId === item.id ? 42 : 31)
              .onClick(() => {
                this.selectAnnotation(item.id)
              })
              .gesture(
                PanGesture()
                  .onActionStart(() => {
                    this.startAnnotationMove(item.id)
                  })
                  .onActionUpdate((event: GestureEvent) => {
                    this.updateAnnotationMove(item.id, event.offsetX, event.offsetY)
                  })
                  .onActionEnd(() => {
                    this.commitAnnotationMove(item.id)
                  })
              )
            } else if (item.pageIndex === this.currentPageIndex && item.type === 'removeText') {
              Stack() {
                Rect()
                  .width(item.width)
                  .height(item.height)
                  .fill(item.color)
                if (this.selectedAnnotationId === item.id) {
                  Rect()
                    .width(item.width)
                    .height(item.height)
                    .fill(Color.Transparent)
                    .stroke('#0EA5E9')
                    .strokeWidth(1.5)
                  Stack() {
                    Circle()
                      .width(18)
                      .height(18)
                      .fill(Color.White)
                      .stroke('#0EA5E9')
                      .strokeWidth(1.5)
                    Image($r('app.media.ic_pdf_control_delete'))
                      .width(18)
                      .height(18)
                  }
                  .width(18)
                  .height(18)
                  .position({ x: -9, y: -9 })
                  .onClick(() => {
                    this.removeAnnotation(item.id)
                  })
                }
              }
                .width(item.width)
                .height(item.height)
                .position({ x: item.x, y: item.y })
                .translate({ x: this.getAnnotationDragOffsetX(item), y: this.getAnnotationDragOffsetY(item) })
                .onClick(() => {
                  this.selectAnnotation(item.id)
                })
                .gesture(
                  PanGesture()
                    .onActionStart(() => {
                      this.startAnnotationMove(item.id)
                    })
                    .onActionUpdate((event: GestureEvent) => {
                      this.updateAnnotationMove(item.id, event.offsetX, event.offsetY)
                    })
                    .onActionEnd(() => {
                      this.commitAnnotationMove(item.id)
                    })
                )
            } else if (item.pageIndex === this.currentPageIndex && item.type === 'signature') {
              Stack() {
                ForEach(item.points, (point: PdfEditStrokePoint, index: number) => {
                  if (index > 0 && !point.isBreak) {
                    Row()
                      .width(this.getAnnotationLineLength(item, index))
                      .height(this.getAnnotationLineThickness(item, index))
                      .backgroundColor(item.color)
                      .borderRadius(this.getAnnotationLineThickness(item, index) / 2)
                      .position({
                        x: this.getAnnotationLineCenterX(item, index) - this.getAnnotationLineLength(item, index) / 2,
                        y: this.getAnnotationLineCenterY(item, index) - this.getAnnotationLineThickness(item, index) / 2
                      })
                      .rotate({ angle: this.getAnnotationLineAngle(item, index) })
                  }
                  Circle()
                    .width(this.getAnnotationPointThickness(item, index))
                    .height(this.getAnnotationPointThickness(item, index))
                    .fill(item.color)
                    .position({
                      x: point.x * item.width - this.getAnnotationPointThickness(item, index) / 2,
                      y: point.y * item.height - this.getAnnotationPointThickness(item, index) / 2
                    })
                }, (point: PdfEditStrokePoint, index: number) => `${item.id}_${index}_${Math.round(point.x)}_${Math.round(point.y)}`)

                Rect()
                  .width(item.width)
                  .height(item.height)
                  .fill('#01FFFFFF')
                  .enabled(false)
                  .onClick(() => {
                    this.selectAnnotation(item.id)
                  })
                  .gesture(
                    PanGesture()
                      .onActionStart(() => {
                        console.info(`[PdfEditPage] 手写签名主体开始拖动: id=${item.id}, x=${item.x}, y=${item.y}`)
                        this.startAnnotationMove(item.id)
                      })
                      .onActionUpdate((event: GestureEvent) => {
                        this.updateAnnotationMove(item.id, event.offsetX, event.offsetY)
                      })
                      .onActionEnd(() => {
                        this.commitAnnotationMove(item.id)
                      })
                  )

                if (this.selectedAnnotationId === item.id) {
                  Rect()
                    .width(item.width)
                    .height(item.height)
                    .fill(Color.Transparent)
                    .stroke('#0EA5E9')
                    .strokeWidth(1.5)
                    .enabled(false)
                    .onClick(() => {
                      this.selectAnnotation(item.id)
                    })
                    .gesture(
                      PanGesture()
                        .onActionStart(() => {
                          console.info(`[PdfEditPage] 手写签名边框开始拖动: id=${item.id}, x=${item.x}, y=${item.y}`)
                          this.startAnnotationMove(item.id)
                        })
                        .onActionUpdate((event: GestureEvent) => {
                          this.updateAnnotationMove(item.id, event.offsetX, event.offsetY)
                        })
                        .onActionEnd(() => {
                          this.commitAnnotationMove(item.id)
                        })
                    )

                  Stack() {
                    Circle()
                      .width(18)
                      .height(18)
                      .fill(Color.White)
                      .stroke('#0EA5E9')
                      .strokeWidth(1.5)
                    Image($r('app.media.ic_pdf_control_delete'))
                      .width(18)
                      .height(18)
                  }
                  .width(18)
                  .height(18)
                  .position({ x: -9, y: -9 })
                    .onClick(() => {
                      this.removeAnnotation(item.id)
                    })

                  Stack() {
                    Circle()
                      .width(18)
                      .height(18)
                      .fill(Color.White)
                      .stroke('#0EA5E9')
                      .strokeWidth(1.5)
                    Image($r('app.media.ic_pdf_control_rotate'))
                      .width(18)
                      .height(18)
                  }
                  .width(18)
                  .height(18)
                  .position({ x: item.width - 9, y: -9 })
                    .gesture(
                      PanGesture()
                        .onActionStart(() => {
                          console.info(`[PdfEditPage] 手写签名开始旋转: id=${item.id}, rotation=${item.rotation}`)
                          this.selectAnnotation(item.id)
                          this.rememberTransformStartById(item.id)
                        })
                        .onActionUpdate((event: GestureEvent) => {
                          this.updateAnnotationRotate(item.id, event.offsetX)
                        })
                    )

                  Stack() {
                    Circle()
                      .width(18)
                      .height(18)
                      .fill(Color.White)
                      .stroke('#0EA5E9')
                      .strokeWidth(1.5)
                    Image($r('app.media.ic_pdf_control_resize'))
                      .width(18)
                      .height(18)
                  }
                  .width(18)
                  .height(18)
                  .position({ x: item.width - 9, y: item.height - 9 })
                    .gesture(
                      PanGesture()
                        .onActionStart(() => {
                          console.info(`[PdfEditPage] 手写签名开始缩放: id=${item.id}, w=${item.width}, h=${item.height}`)
                          this.selectAnnotation(item.id)
                          this.rememberTransformStartById(item.id)
                        })
                        .onActionUpdate((event: GestureEvent) => {
                          this.updateAnnotationResize(item.id, event.offsetX, event.offsetY)
                        })
                    )
                }
              }
              .width(item.width)
              .height(item.height)
              .backgroundColor('#01FFFFFF')
              .position({ x: item.x, y: item.y })
              .translate({ x: this.getAnnotationDragOffsetX(item), y: this.getAnnotationDragOffsetY(item) })
              .rotate({ angle: item.rotation })
              .zIndex(this.selectedAnnotationId === item.id ? 40 : 30)
              .onClick(() => {
                this.selectAnnotation(item.id)
              })
              .gesture(
                PanGesture()
                  .onActionStart(() => {
                    this.startAnnotationMove(item.id)
                  })
                  .onActionUpdate((event: GestureEvent) => {
                    this.updateAnnotationMove(item.id, event.offsetX, event.offsetY)
                  })
                  .onActionEnd(() => {
                    this.commitAnnotationMove(item.id)
                  })
              )
            }
          }, (item: PdfEditAnnotationItem) => this.getAnnotationRenderKey(item))
        }
        .width('100%')
        .layoutWeight(1)
        .backgroundColor('#F3F4F6')
        .clip(true)
        .onTouch((event: TouchEvent) => {
          this.handleAnnotationLayerTouch(event)
        })
        .onAreaChange((_oldValue: Area, newValue: Area) => {
          this.updatePreviewArea(newValue)
        })
      } else {
        Column() {
          Text('PDF 编辑器不可用')
            .fontSize(18)
            .fontWeight(FontWeight.Bold)
            .fontColor('#111827')
          Text(this.statusText)
            .fontSize(13)
            .fontColor('#6B7280')
            .margin({ top: 10 })
            .textAlign(TextAlign.Center)
        }
        .width('100%')
        .layoutWeight(1)
        .justifyContent(FlexAlign.Center)
        .padding({ left: 24, right: 24 })
        .backgroundColor('#F3F4F6')
      }

      if (this.isTextRegionMode()) {
        Column() {
          if (this.hasTextAssistInput()) {
            Row() {
              TextInput({ text: this.getTextAssistInputValue(), placeholder: this.editingTextRegionId.length > 0 ? '输入替换文字' : '输入文字' })
                .height(40)
                .layoutWeight(1)
                .defaultFocus(this.editingTextRegionId.length > 0 || this.isSelectedEditableTextAnnotation())
                .onChange((value: string) => {
                  this.handleTextAssistInputChange(value)
                })
                .onSubmit(() => {
                  this.commitTextAssistInput()
                })
              Button(this.editingTextRegionId.length > 0 ? '替换' : '完成')
                .height(40)
                .margin({ left: 8 })
                .backgroundColor('#111827')
                .fontColor(Color.White)
                .onClick(() => {
                  this.commitTextAssistInput()
                })
            }
            .width('100%')
            .height(44)
            .margin({ bottom: 8 })
          }

          Row() {
            if (this.isLoadingTextRegions) {
              LoadingProgress()
                .width(22)
                .height(22)
                .color('#1677FF')
                .margin({ right: 8 })
            }
            Text(this.getTextAssistPrompt())
              .fontSize(15)
              .fontColor('#6B7280')
              .textAlign(TextAlign.Center)
              .maxLines(1)
              .textOverflow({ overflow: TextOverflow.Ellipsis })
              .layoutWeight(1)

            Stack() {
              Circle()
                .width(36)
                .height(36)
                .fill('#F8FAFC')
                .stroke('#E5E7EB')
                .strokeWidth(1)
              Image($r('app.media.ic_undo'))
                .width(20)
                .height(20)
                .opacity(this.canUndoEdit ? 1 : 0.28)
            }
            .width(36)
            .height(36)
            .margin({ left: 12 })
            .enabled(this.canUndoEdit)
            .opacity(this.canUndoEdit ? 1 : 0.6)
            .onClick(() => {
              this.undoEdit()
            })

            Stack() {
              Circle()
                .width(36)
                .height(36)
                .fill('#F8FAFC')
                .stroke('#E5E7EB')
                .strokeWidth(1)
              Image($r('app.media.ic_redo'))
                .width(20)
                .height(20)
                .opacity(this.canRedoEdit ? 1 : 0.28)
            }
            .width(36)
            .height(36)
            .margin({ left: 8 })
            .enabled(this.canRedoEdit)
            .opacity(this.canRedoEdit ? 1 : 0.6)
            .onClick(() => {
              this.redoEdit()
            })
          }
          .width('100%')
          .height(36)
          .alignItems(VerticalAlign.Center)
        }
        .width('100%')
        .height(this.getTextAssistPanelHeight())
        .padding({ left: 28, right: 28, top: 10, bottom: 10 })
        .backgroundColor(Color.White)
        .borderRadius({ topLeft: 24, topRight: 24 })
      } else if (this.activePanel === PdfEditPanel.SIGNATURE) {
        Row() {
          Column() {
            Image($r('app.media.ic_pdf_tool_handwrite'))
              .width(22)
              .height(22)
            Text('手写签名')
              .fontSize(10)
              .fontColor('#374151')
              .margin({ top: 4 })
          }
          .height(54)
            .layoutWeight(1)
            .justifyContent(FlexAlign.Center)
            .alignItems(HorizontalAlign.Center)
            .onClick(() => {
              this.enterSignatureComposer()
            })

          Column() {
            Image($r('app.media.ic_pdf_tool_scan_signature'))
              .width(22)
              .height(22)
            Text('扫描签名')
              .fontSize(10)
              .fontColor('#374151')
              .margin({ top: 4 })
          }
          .height(54)
            .layoutWeight(1)
            .justifyContent(FlexAlign.Center)
            .alignItems(HorizontalAlign.Center)
            .onClick(() => {
              this.openSignatureScan('signature')
            })

          Column() {
            Image($r('app.media.ic_pdf_tool_import_signature'))
              .width(22)
              .height(22)
            Text('导入相册签名')
              .fontSize(9)
              .fontColor('#374151')
              .maxLines(1)
              .margin({ top: 4 })
          }
          .height(54)
            .layoutWeight(1)
            .justifyContent(FlexAlign.Center)
            .alignItems(HorizontalAlign.Center)
            .onClick(() => {
              void this.openSignatureAlbum('signature')
            })
        }
        .width('calc(100% - 32vp)')
        .height(76)
        .margin({ left: 16, right: 16, top: 10, bottom: 10 })
        .padding({ left: 10, right: 10 })
        .backgroundColor(Color.White)
        .borderRadius(14)
      } else if (this.activePanel === PdfEditPanel.STAMP) {
        Row() {
          Column() {
            Image($r('app.media.ic_pdf_tool_stamp'))
              .width(22)
              .height(22)
            Text('扫描印章')
              .fontSize(10)
              .fontColor('#374151')
              .margin({ top: 4 })
          }
          .height(54)
            .layoutWeight(1)
            .justifyContent(FlexAlign.Center)
            .alignItems(HorizontalAlign.Center)
            .onClick(() => {
              this.openSignatureScan('stamp')
            })

          Column() {
            Image($r('app.media.ic_pdf_tool_import_signature'))
              .width(22)
              .height(22)
            Text('导入相册印章')
              .fontSize(9)
              .fontColor('#374151')
              .maxLines(1)
              .margin({ top: 4 })
          }
          .height(54)
            .layoutWeight(1)
            .justifyContent(FlexAlign.Center)
            .alignItems(HorizontalAlign.Center)
            .onClick(() => {
              void this.openSignatureAlbum('stamp')
            })
        }
        .width('calc(100% - 32vp)')
        .height(76)
        .margin({ left: 16, right: 16, top: 10, bottom: 10 })
        .padding({ left: 10, right: 10 })
        .backgroundColor(Color.White)
        .borderRadius(14)
      } else if (this.activePanel === PdfEditPanel.PRESET_STAMP) {
        Column() {
          Row() {
            Text('图章')
              .fontSize(14)
              .fontWeight(FontWeight.Medium)
              .fontColor('#111827')
            Text('点击添加到当前 PDF 页面')
              .fontSize(11)
              .fontColor('#6B7280')
              .margin({ left: 8 })
            Blank()
          }
          .width('100%')
          .height(24)
          .alignItems(VerticalAlign.Center)

          Scroll() {
            Row({ space: 10 }) {
              ForEach(this.presetStampAssets, (item: PdfPresetStampAssetItem) => {
                Column() {
                  Image(item.media)
                    .width(item.previewWidth)
                    .height(item.previewHeight)
                    .objectFit(ImageFit.Contain)
                  Text(item.title)
                    .fontSize(10)
                    .fontColor('#374151')
                    .maxLines(1)
                    .textOverflow({ overflow: TextOverflow.Ellipsis })
                    .margin({ top: 4 })
                }
                .width(92)
                .height(70)
                .justifyContent(FlexAlign.Center)
                .alignItems(HorizontalAlign.Center)
                .padding({ left: 6, right: 6, top: 6, bottom: 5 })
                .backgroundColor('#F8FAFC')
                .border({ width: 1, color: '#E5E7EB' })
                .borderRadius(12)
                .onClick(() => {
                  void this.addPresetStampAsset(item)
                })
              }, (item: PdfPresetStampAssetItem) => item.id)
            }
            .padding({ left: 2, right: 2 })
          }
          .width('100%')
          .height(76)
          .scrollable(ScrollDirection.Horizontal)
          .scrollBar(BarState.Off)
        }
        .width('calc(100% - 32vp)')
        .height(118)
        .margin({ left: 16, right: 16, top: 10, bottom: 10 })
        .padding({ left: 14, right: 14, top: 10, bottom: 8 })
        .backgroundColor(Color.White)
        .borderRadius(14)
      } else if (this.activePanel === PdfEditPanel.REMOVE_TEXT) {
        Column() {
          Row() {
            Image($r('app.media.ic_pdf_tool_delete_text'))
              .width(21)
              .height(21)
            Text('删文字')
              .fontSize(15)
              .fontWeight(FontWeight.Medium)
              .fontColor('#111827')
              .margin({ left: 8 })
            Text(this.isPdfiumDirectEditEnabled ? 'Native PDFium' : 'Native 未就绪')
              .fontSize(10)
              .fontColor(this.isPdfiumDirectEditEnabled ? '#2563EB' : '#EA580C')
              .padding({ left: 7, right: 7, top: 2, bottom: 2 })
              .backgroundColor(this.isPdfiumDirectEditEnabled ? '#DBEAFE' : '#FFEDD5')
              .borderRadius(999)
              .margin({ left: 8 })
            Blank()
            Row() {
              Text('－')
                .fontSize(16)
                .fontColor(this.previewZoom <= 1.01 ? '#CBD5E1' : '#111827')
                .width(30)
                .height(28)
                .textAlign(TextAlign.Center)
                .onClick(() => {
                  this.zoomPreviewOut()
                })
              Text(this.getPreviewZoomLabel())
                .fontSize(11)
                .fontColor('#475569')
                .width(42)
                .textAlign(TextAlign.Center)
              Text('＋')
                .fontSize(15)
                .fontColor(this.previewZoom >= 2.19 ? '#CBD5E1' : '#111827')
                .width(30)
                .height(28)
                .textAlign(TextAlign.Center)
                .onClick(() => {
                  this.zoomPreviewIn()
                })
            }
            .height(30)
            .padding({ left: 2, right: 2 })
            .backgroundColor('#F1F5F9')
            .borderRadius(999)
          }
          .width('100%')
          .height(32)
          .alignItems(VerticalAlign.Center)

          Row() {
            Column() {
              Text(this.getTextModePrompt())
                .fontSize(13)
                .fontColor('#111827')
                .maxLines(1)
                .textOverflow({ overflow: TextOverflow.Ellipsis })
              Text(this.getTextModeDetail())
                .fontSize(11)
                .fontColor('#6B7280')
                .maxLines(1)
                .textOverflow({ overflow: TextOverflow.Ellipsis })
                .margin({ top: 4 })
            }
            .layoutWeight(1)
            Text('刷新')
              .fontSize(13)
              .fontColor('#1677FF')
              .width(54)
              .textAlign(TextAlign.Center)
              .onClick(() => {
                void this.loadTextRegionsForCurrentPage()
              })
          }
          .width('100%')
          .height(40)
          .margin({ top: 8 })
        }
        .width('calc(100% - 32vp)')
        .height(104)
        .margin({ left: 16, right: 16, top: 10, bottom: 10 })
        .padding({ left: 16, right: 16, top: 10, bottom: 10 })
        .backgroundColor(Color.White)
        .borderRadius(20)
      }

      Row() {
        Column() {
          Image($r('app.media.ic_pdf_tool_signature'))
            .width(20)
            .height(20)
          Text('签名')
            .fontSize(10)
            .fontColor(this.activePanel === PdfEditPanel.SIGNATURE ? '#1677FF' : '#374151')
            .margin({ top: 3 })
        }
          .height(58)
          .layoutWeight(1)
          .justifyContent(FlexAlign.Center)
          .alignItems(HorizontalAlign.Center)
          .onClick(() => {
            this.togglePanel(PdfEditPanel.SIGNATURE)
          })
        Column() {
          Image($r('app.media.ic_pdf_tool_stamp'))
            .width(20)
            .height(20)
          Text('印章')
            .fontSize(10)
            .fontColor(this.activePanel === PdfEditPanel.STAMP ? '#1677FF' : '#374151')
            .margin({ top: 3 })
        }
          .height(58)
          .layoutWeight(1)
          .justifyContent(FlexAlign.Center)
          .alignItems(HorizontalAlign.Center)
          .onClick(() => {
            this.togglePanel(PdfEditPanel.STAMP)
          })
        Column() {
          Image($r('app.media.ic_pdf_tool_seal'))
            .width(20)
            .height(20)
          Text('图章')
            .fontSize(10)
            .fontColor(this.activePanel === PdfEditPanel.PRESET_STAMP ? '#1677FF' : '#374151')
            .margin({ top: 3 })
        }
          .height(58)
          .layoutWeight(1)
          .justifyContent(FlexAlign.Center)
          .alignItems(HorizontalAlign.Center)
          .onClick(() => {
            this.togglePanel(PdfEditPanel.PRESET_STAMP)
          })
        Column() {
          Image($r('app.media.ic_pdf_tool_text'))
            .width(20)
            .height(20)
          Text('文字')
            .fontSize(10)
            .fontColor(this.activePanel === PdfEditPanel.TEXT ? '#1677FF' : '#374151')
            .margin({ top: 3 })
        }
          .height(58)
          .layoutWeight(1)
          .justifyContent(FlexAlign.Center)
          .alignItems(HorizontalAlign.Center)
          .onClick(() => {
            this.togglePanel(PdfEditPanel.TEXT)
          })
        Column() {
          Image($r('app.media.ic_pdf_tool_delete_text'))
            .width(20)
            .height(20)
          Text('删文字')
            .fontSize(10)
            .fontColor(this.activePanel === PdfEditPanel.REMOVE_TEXT ? '#1677FF' : '#374151')
            .margin({ top: 3 })
        }
          .height(58)
          .layoutWeight(1)
          .justifyContent(FlexAlign.Center)
          .alignItems(HorizontalAlign.Center)
          .onClick(() => {
            this.togglePanel(PdfEditPanel.REMOVE_TEXT)
          })
        Stack() {
          Column() {
            Image($r('app.media.ic_pdf_tool_export'))
              .width(20)
              .height(20)
            Text(this.isSaving ? '保存中' : '导出')
              .fontSize(14)
              .fontColor('#111827')
              .margin({ top: 2 })
          }
          .justifyContent(FlexAlign.Center)
          .alignItems(HorizontalAlign.Center)
        }
          .height(48)
          .layoutWeight(1)
          .opacity(this.isDocumentReady && !this.isSaving ? 1 : 0.45)
          .backgroundColor('#FFFFFF')
          .border({ width: 1, color: '#9CA3AF', radius: 8 })
          .onClick(() => {
            if (this.isDocumentReady && !this.isSaving) {
              void this.savePdf()
            }
          })
      }
      .width('100%')
      .height(82 + this.bottomSafeHeight)
      .padding({ left: 8, right: 8, top: 8, bottom: 8 + this.bottomSafeHeight })
      .backgroundColor(Color.White)
    }
    .width('100%')
    .height('100%')
    .backgroundColor('#F3F4F6')
    }
  }
}
