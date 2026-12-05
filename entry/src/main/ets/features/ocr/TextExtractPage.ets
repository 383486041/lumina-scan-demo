/**
 * 鏂囧瓧鎻愬彇/OCR椤甸潰
 * 鏀寔涓ょ妯″紡锛?
 * 1. OCR妯″紡锛堜粠鐩告満杩涘叆锛夛細浼犲叆 imagePath锛屾墽琛?OCR 璇嗗埆骞惰嚜鍔ㄤ繚瀛?
 * 2. 鏌ョ湅妯″紡锛堜粠鏂囨。鍒楄〃杩涘叆锛夛細浼犲叆 documentId + text锛岀洿鎺ユ樉绀哄凡淇濆瓨鍐呭
 */
import { router } from '@kit.ArkUI'
import { common } from '@kit.AbilityKit'
import { pasteboard } from '@kit.BasicServicesKit'
import { fileIo } from '@kit.CoreFileKit'
import { util } from '@kit.ArkTS'
import { webview } from '@kit.ArkWeb'
import { CloudOcrService } from '../../services/ocr/CloudOcrService'
import { ToastUtil } from '../../common/components/ToastUtil'
import { uploadService } from '../../services/UploadService'
import { cloudDocumentService, CloudFilePayload } from '../../services/CloudDocumentService'
import { sessionManager } from '../../services/SessionManager'
import { documentService } from '../../services/DocumentService'
import { ossService } from '../../services/OssService'
import { DocType } from '../../models/index'
import { LoginSheetController, LoginBottomSheet } from '../../features/auth/LoginBottomSheet'
import { FeatureKey } from '../../services/FeatureQuotaService'
import { RouterPath } from '../../common/router/RouterPath'
import { VipUpgradeDialog } from '../../common/components/VipUpgradeDialog'
import { featureQuotaManager } from '../../services/FeatureQuotaManager'
import { ImagePicker, PickResult } from '../../utils/ImagePicker'

@Entry
@Component
struct TextExtractPage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @StorageProp('bottomSafeHeight') bottomSafeHeight: number = 0
  @State imagePath: string = ''
  @State resolvedImageUrl: string = ''
  @State previewPdfPath: string = ''
  @State pdfWebUrl: string = ''
  @State ocrResult: string = ''
  @State isProcessing: boolean = false
  @State isSaving: boolean = false
  @State currentSegment: number = 0 // 0 for 鍏ㄦ枃, 1 for 閫夊瓧
  @State showImagePreview: boolean = false
  @State charSelected: boolean[] = []
  @State needPreviewConfirm: boolean = false
  @State isPickingFile: boolean = false
  private cloudDocumentId: string = ''
  private cloudRemoteId: number = 0
  private isViewMode: boolean = false
  private saveAsNewTextDocument: boolean = false
  private sourceTitle: string = ''
  private pdfWebController: webview.WebviewController = new webview.WebviewController()
  private sourceDocumentId: string = ''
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
    if (!params) {
      return
    }

    if ((params.source as string) === 'picker' || (params.pickFile as boolean)) {
      this.needPreviewConfirm = true
      this.showEntryVipInterceptPopup()
      this.pickTextImageFile()
      return
    }

    if (params.imagePath && ((params.requirePreviewConfirm as boolean) || (params.source as string) === 'document')) {
      this.imagePath = params.imagePath as string
      this.resolvedImageUrl = this.imagePath
      this.sourceDocumentId = (params.sourceDocumentId as string) || ''
      this.sourceTitle = (params.title as string) || ''
      this.previewPdfPath = (params.previewPdfPath as string) || ''
      if (this.previewPdfPath) {
        this.pdfWebUrl = `resource://rawfile/pdfjs_viewer.html?file=__INJECT__&page=1&t=${Date.now()}`
      }
      this.needPreviewConfirm = true
      this.showEntryVipInterceptPopup()
      this.resolveImageUrl()
      return
    }

    if (params.documentId) {
      // 鏌ョ湅妯″紡锛氫粠鏂囨。鍒楄〃杩涘叆
      this.saveAsNewTextDocument = (params.saveAsNewTextDocument as boolean) || false
      this.isViewMode = !this.saveAsNewTextDocument
      this.cloudDocumentId = params.documentId as string
      this.sourceTitle = (params.title as string) || ''
      this.ocrResult = (params.text as string) || ''
      this.initCharSelected()
      this.imagePath = (params.imagePath as string) || ''
      this.resolveImageAndText()
    } else if (params.imagePath) {
      // OCR妯″紡锛氫粠鐩告満杩涘叆
      this.imagePath = params.imagePath as string
      this.resolvedImageUrl = this.imagePath
      this.showEntryVipInterceptPopup()
      this.needPreviewConfirm = (params.requirePreviewConfirm as boolean) || false
      if (this.needPreviewConfirm) {
        this.resolveImageUrl()
      } else {
        this.startOCR(false)
      }
    }
  }

  aboutToDisappear(): void {
    CloudOcrService.getInstance().cancel()
  }

  private showEntryVipInterceptPopup(): void {
    featureQuotaManager.showVipInterceptPopup('text_extract', false).catch((err: Error) => {
      console.error(`[TextExtractPage] showVipInterceptPopup failed: ${err.message}`)
    })
  }

  private initCharSelected(): void {
    this.charSelected = new Array(this.ocrResult.length).fill(false) as boolean[]
  }

  private getSelectedText(): string {
    const selected: string[] = []
    for (let i = 0; i < this.ocrResult.length; i++) {
      if (i < this.charSelected.length && this.charSelected[i]) {
        selected.push(this.ocrResult[i])
      }
    }
    return selected.join('')
  }

  private getRemoteId(): number {
    if (this.cloudRemoteId > 0) {
      return this.cloudRemoteId
    }
    if (this.cloudDocumentId.startsWith('cloud_')) {
      return Number(this.cloudDocumentId.substring(6)) || 0
    }
    return Number(this.cloudDocumentId) || 0
  }

  private getSelectedCount(): number {
    let count = 0
    for (let i = 0; i < this.charSelected.length; i++) {
      if (this.charSelected[i]) {
        count++
      }
    }
    return count
  }

  /**
   * 鏌ョ湅妯″紡锛氳В鏋愬浘鐗嘦RL鍜孫CR鏂囨湰
   */
  private async resolveImageAndText(): Promise<void> {
    this.isProcessing = true
    try {
      // 濡傛灉娌℃湁鏂囧瓧鍐呭锛屼粠浜戠鍔犺浇鏂囨。璇︽儏
      if (!this.ocrResult && this.cloudDocumentId) {
        const doc = await documentService.getDocumentById(this.cloudDocumentId)
        if (doc?.ocrContent) {
          this.ocrResult = doc.ocrContent
          this.initCharSelected()
        }
      }

      // 浠嶇劧娌℃湁鏂囧瓧鍐呭锛屼粠 formats.text 鍔犺浇锛堝榻愬畨鍗撶 getTextExtractResult锛?
      if (!this.ocrResult && this.cloudDocumentId) {
        const remoteId = this.getRemoteId()
        if (remoteId > 0) {
          const textFromFormats = await cloudDocumentService.getOcrTextFromFormats(remoteId)
          if (textFromFormats) {
            this.ocrResult = textFromFormats
            this.initCharSelected()
          }
        }
      }

      // 鑾峰彇椤甸潰鍥剧墖锛堝師鍥撅級
      if (this.cloudDocumentId) {
        const pages = await documentService.getPagesByDocumentId(this.cloudDocumentId)
        if (pages.length > 0) {
          const pageImageUrl = pages[0].imagePath || pages[0].ossUrl || ''
          if (pageImageUrl) {
            this.imagePath = pageImageUrl
          }
        }
      }

      // 瑙ｆ瀽浜戠鍥剧墖URL锛堢鍚嶏級
      await this.resolveImageUrl()
      if (!this.ocrResult && this.imagePath) {
        await this.recognizeTextFallback()
      }
    } catch (error) {
      console.error(`[TextExtract] Resolve failed: ${error instanceof Error ? error.message : JSON.stringify(error)}`)
    } finally {
      this.isProcessing = false
    }
  }

  /**
   * 瑙ｆ瀽鍥剧墖URL锛堜簯绔疧SS闇€瑕佺鍚嶏級
   */
  private async resolveImageUrl(): Promise<void> {
    if (!this.imagePath) {
      return
    }
    if (this.imagePath.startsWith('http://') || this.imagePath.startsWith('https://')) {
      try {
        this.resolvedImageUrl = await ossService.getAccessibleUrl(this.imagePath)
      } catch {
        this.resolvedImageUrl = this.imagePath
      }
    } else {
      this.resolvedImageUrl = this.imagePath
    }
  }

  private async pickTextImageFile(): Promise<void> {
    if (this.isPickingFile) {
      return
    }
    this.isPickingFile = true
    try {
      const context = getContext(this) as common.UIAbilityContext
      const imagePicker = new ImagePicker(context)
      const result: PickResult = await imagePicker.pickDocumentsBySuffix(['.jpg', '.jpeg', '.png', '.bmp', '.webp'], 1)
      if (!result.success || result.uris.length === 0) {
        ToastUtil.showShort(result.error || '未选择文件')
        router.back()
        return
      }
      this.imagePath = result.uris[0]
      this.resolvedImageUrl = this.imagePath
      await this.resolveImageUrl()
    } catch (error) {
      const errMsg = error instanceof Error ? error.message : '未知错误'
      console.error(`[TextExtract] Pick file failed: ${errMsg}`)
      ToastUtil.error('选择文件失败')
      router.back()
    } finally {
      this.isPickingFile = false
    }
  }

  private async recognizeTextFallback(): Promise<void> {
    const ocrService = CloudOcrService.getInstance()
    const primaryResult = await ocrService.recognize(this.imagePath)
    if (primaryResult.success && primaryResult.text) {
      this.ocrResult = primaryResult.text
      this.initCharSelected()
      return
    }

    if (this.resolvedImageUrl && this.resolvedImageUrl !== this.imagePath) {
      const retryResult = await ocrService.recognize(this.resolvedImageUrl)
      if (retryResult.success && retryResult.text) {
        this.ocrResult = retryResult.text
        this.initCharSelected()
      }
    }
  }

  private async startOCR(navigateToSelection: boolean = false): Promise<void> {
    if (!this.imagePath) {
      ToastUtil.showShort('请先选择文件')
      return
    }
    this.isProcessing = true
    try {
      const ocrService = CloudOcrService.getInstance()
      const result = await ocrService.recognize(this.imagePath)
      if (result.success) {
        this.ocrResult = result.text
        this.initCharSelected()
        // OCR 鎴愬姛鍚庤嚜鍔ㄤ笂浼犲垱寤轰簯绔枃妗ｏ紙瀵归綈瀹夊崜绔€昏緫锛?        this.autoSaveToCloud()
        if (navigateToSelection) {
          this.navigateToTextSelection()
        }
      } else {
        ToastUtil.error(`识别失败: ${result.error || '未知错误'}`)
      }
    } catch (error) {
      const errMsg = error instanceof Error ? error.message : '未知错误'
      console.error(`[TextExtract] OCR failed: ${errMsg}`)
      ToastUtil.error('文字识别失败')
    } finally {
      this.isProcessing = false
    }
  }

  /**
   * OCR 鎴愬姛鍚庤嚜鍔ㄤ笂浼犲浘鐗囧苟鍒涘缓浜戠鏂囨。
   */
  private async autoSaveToCloud(): Promise<void> {
    try {
      const loggedIn = await sessionManager.isLoggedIn()
      if (!loggedIn) {
        return
      }

      const uploaded = await uploadService.uploadFile({
        uri: this.imagePath,
        mimeType: 'image/jpeg'
      })

      const filePayload: CloudFilePayload = {
        url: uploaded.url,
        fileSize: uploaded.fileSize,
        mimeType: uploaded.mimeType,
        width: uploaded.width,
        height: uploaded.height,
        enhanceMode: 'auto',
        pageNumber: 1,
        type: 'page'
      }

      const title = `文字提取_${new Date().toLocaleDateString().replace(/\//g, '')}`
      const detail = await cloudDocumentService.createDocumentFromFiles(
        title,
        DocType.TEXT,
        [filePayload]
      )

      this.cloudDocumentId = detail.document.id
      this.cloudRemoteId = detail.document.remoteId || 0
      console.info(`[TextExtract] Auto-saved, docId=${this.cloudDocumentId}`)

      // 璋冪敤 finalize 鎺ュ彛灏?OCR 鏂囧瓧鍐呭鎸佷箙鍖栧埌浜戠锛堝榻愬畨鍗撶閫昏緫锛?
      const remoteId = this.getRemoteId()
      if (remoteId > 0 && this.ocrResult) {
        try {
          await cloudDocumentService.finalizeOcr(remoteId, this.ocrResult)
          console.info(`[TextExtract] OCR text finalized, remoteId=${remoteId}`)
        } catch (e) {
          console.error(`[TextExtract] Finalize OCR failed: ${e instanceof Error ? e.message : JSON.stringify(e)}`)
        }
      }
    } catch (error) {
      console.error(`[TextExtract] Auto-save failed: ${error instanceof Error ? error.message : JSON.stringify(error)}`)
    }
  }

  private startPreviewOcr(): void {
    this.startOCR(true)
  }

  private navigateToTextSelection(): void {
    this.currentSegment = 1
    this.initCharSelected()
    this.needPreviewConfirm = false
  }

  private buildTextDocumentTitle(): string {
    if (this.sourceTitle) {
      return `${this.sourceTitle}_提取文字`
    }
    return `文字提取_${new Date().toLocaleDateString().replace(/\//g, '')}`
  }

  private async buildTextDocumentPayload(): Promise<CloudFilePayload> {
    if (this.imagePath.startsWith('http://') || this.imagePath.startsWith('https://')) {
      const remotePayload: CloudFilePayload = {
        url: this.imagePath,
        originalUrl: this.imagePath,
        processedUrl: this.imagePath,
        thumbnailUrl: this.imagePath,
        mimeType: 'image/jpeg',
        enhanceMode: 'auto',
        pageNumber: 1,
        type: 'page'
      }
      return remotePayload
    }

    const uploaded = await uploadService.uploadFile({
      uri: this.imagePath,
      mimeType: 'image/jpeg'
    })

    const localPayload: CloudFilePayload = {
      url: uploaded.url,
      fileSize: uploaded.fileSize,
      mimeType: uploaded.mimeType,
      width: uploaded.width,
      height: uploaded.height,
      enhanceMode: 'auto',
      pageNumber: 1,
      type: 'page'
    }
    return localPayload
  }

  private async createStandaloneTextDocument(): Promise<void> {
    const filePayload = await this.buildTextDocumentPayload()
    const detail = await cloudDocumentService.createDocumentFromFiles(
      this.buildTextDocumentTitle(),
      DocType.TEXT,
      [filePayload]
    )

    const newRemoteId = detail.document.remoteId || 0
    if (newRemoteId > 0 && this.ocrResult) {
      await cloudDocumentService.finalizeOcr(newRemoteId, this.ocrResult)
    }
  }

  private async copyText(): Promise<void> {
    let textToCopy: string
    if (this.currentSegment === 1) {
      textToCopy = this.getSelectedText()
      if (!textToCopy) {
        ToastUtil.showShort('请先选择要复制的文字')
        return
      }
    } else {
      textToCopy = this.ocrResult
      if (!textToCopy) {
        ToastUtil.showShort('暂无文字可复制')
        return
      }
    }
    const pasteData = pasteboard.createData(pasteboard.MIMETYPE_TEXT_PLAIN, textToCopy)
    const systemPasteboard = pasteboard.getSystemPasteboard()
    await systemPasteboard.setData(pasteData)
    ToastUtil.success('已复制到剪贴板')
  }

  private async saveDocument(): Promise<void> {
    if (this.cloudDocumentId && !this.saveAsNewTextDocument) {
      await this.saveDocumentImpl(false)
      return
    }

    const loggedIn = await sessionManager.isLoggedIn()
    if (!loggedIn) {
      this.loginSheet.show({
        onSuccess: () => {
          this.saveDocument()
        }
      })
      return
    }

    await this.saveDocumentImpl(false)
  }

  private async saveDocumentImpl(consumeQuota: boolean = false): Promise<void> {
    if (!this.ocrResult) {
      ToastUtil.showShort('暂无文字可保存')
      return
    }
    if (this.isSaving) {
      return
    }

    if (this.cloudDocumentId && !this.saveAsNewTextDocument) {
      // 文档已存在，同步更新编辑后的 OCR 文字到云端
      const remoteId = this.getRemoteId()
      if (remoteId > 0) {
        this.isSaving = true
        try {
          await cloudDocumentService.finalizeOcr(remoteId, this.ocrResult)
          ToastUtil.success('已保存')
          this.navigateToHomeAfterSave()
        } catch (e) {
          console.error(`[TextExtract] Update OCR failed: ${e instanceof Error ? e.message : JSON.stringify(e)}`)
          ToastUtil.error('保存失败')
        } finally {
          this.isSaving = false
        }
      } else {
        ToastUtil.success('已保存')
        this.navigateToHomeAfterSave()
      }
      return
    }

    const loggedIn = await sessionManager.isLoggedIn()
    if (!loggedIn) {
      this.loginSheet.show({
        onSuccess: () => {
          this.saveDocument()
        }
      })
      return
    }

    this.isSaving = true
    try {
      await this.createStandaloneTextDocument()

      ToastUtil.success('保存成功')
      if (consumeQuota) {
        featureQuotaManager.consumeAsync(FeatureKey.TEXT_EXTRACT, 1, true)
      }
      this.navigateToHomeAfterSave()
    } catch (error) {
      const errMsg = error instanceof Error ? error.message : '未知错误'
      console.error(`[TextExtract] Save failed: ${errMsg}`)
      ToastUtil.error(`保存失败: ${errMsg}`)
    } finally {
      this.isSaving = false
    }
  }

  private navigateToHomeAfterSave(): void {
    router.replaceUrl({
      url: RouterPath.MAIN
    })
  }

  private injectPdfData(): void {
    if (!this.previewPdfPath) {
      return
    }
    try {
      const stat = fileIo.statSync(this.previewPdfPath)
      const file = fileIo.openSync(this.previewPdfPath, fileIo.OpenMode.READ_ONLY)
      try {
        const buffer = new ArrayBuffer(stat.size)
        fileIo.readSync(file.fd, buffer)
        const base64Helper = new util.Base64Helper()
        const base64String = base64Helper.encodeToStringSync(new Uint8Array(buffer))
        this.pdfWebController.runJavaScript(`window.loadPdfFromBase64('${base64String}')`)
      } finally {
        fileIo.closeSync(file)
      }
    } catch (err) {
      console.error(`[TextExtract] PDF预览注入失败: ${JSON.stringify(err)}`)
    }
  }

  build() {
    Stack() {
      if (this.needPreviewConfirm && !this.ocrResult) {
        this.PreviewConfirmContent()
      } else {
        Column() {
          this.TopBar()
          this.HintBar()
          this.ContentArea()
          this.BottomBar()
        }
        .width('100%')
        .height('100%')
        .backgroundColor('#F5F5F5')
      }

      // 鏍￠獙鍥剧墖 - 鍏ㄥ睆棰勮
      if (this.showImagePreview) {
        this.ImagePreviewOverlay()
      }
    }
    .width('100%')
    .height('100%')
    .padding({ top: this.topSafeHeight })
  }

  @Builder
  PreviewConfirmContent() {
    Column() {
      Row() {
        Image($r('app.media.ic_back'))
          .width(24)
          .height(24)
          .padding(4)
          .onClick(() => router.back())

        Blank()

        Text('预览文件')
          .fontSize(18)
          .fontWeight(FontWeight.Medium)
          .fontColor('#222222')

        Blank()

        Text('重选')
          .fontSize(14)
          .fontColor('#2979FF')
          .padding(4)
          .onClick(() => this.pickTextImageFile())
      }
      .width('100%')
      .height(56)
      .padding({ left: 12, right: 16 })
      .alignItems(VerticalAlign.Center)
      .backgroundColor(Color.White)

      Stack({ alignContent: Alignment.Center }) {
        if (this.previewPdfPath && this.pdfWebUrl) {
          Web({ src: this.pdfWebUrl, controller: this.pdfWebController })
            .width('100%')
            .height('100%')
            .javaScriptAccess(true)
            .domStorageAccess(true)
            .fileAccess(true)
            .zoomAccess(true)
            .backgroundColor(Color.White)
            .onPageEnd(() => {
              if (this.pdfWebUrl.includes('__INJECT__')) {
                this.injectPdfData()
              }
            })
        } else if (this.resolvedImageUrl || this.imagePath) {
          Image(this.resolvedImageUrl || this.imagePath)
            .width('100%')
            .height('100%')
            .objectFit(ImageFit.Contain)
            .backgroundColor(Color.White)
        } else {
          Column() {
            LoadingProgress()
              .width(48)
              .height(48)
              .color('#2979FF')

            Text(this.isPickingFile ? '正在选择文件...' : '等待选择文件')
              .fontSize(14)
              .fontColor('#999999')
              .margin({ top: 12 })
          }
          .justifyContent(FlexAlign.Center)
          .alignItems(HorizontalAlign.Center)
        }

        if (this.isProcessing) {
          Column() {
            LoadingProgress()
              .width(56)
              .height(56)
              .color('#2979FF')

            Text('正在识别文字...')
              .fontSize(14)
              .fontColor('#666666')
              .margin({ top: 14 })
          }
          .width('100%')
          .height('100%')
          .backgroundColor('#CCFFFFFF')
          .justifyContent(FlexAlign.Center)
          .alignItems(HorizontalAlign.Center)
        }
      }
      .width('100%')
      .layoutWeight(1)
      .padding(16)
      .backgroundColor('#F5F5F5')

      Button('开始识别')
        .width('88%')
        .height(48)
        .enabled(!!this.imagePath && !this.isPickingFile && !this.isProcessing)
        .backgroundColor((!!this.imagePath && !this.isPickingFile && !this.isProcessing) ? '#2979FF' : '#BFC8D6')
        .fontSize(16)
        .fontColor(Color.White)
        .borderRadius(12)
        .margin({ bottom: 16 + this.bottomSafeHeight })
        .onClick(() => this.startPreviewOcr())
    }
    .width('100%')
    .height('100%')
    .backgroundColor('#F5F5F5')
  }

  @Builder
  TopBar() {
    Stack({ alignContent: Alignment.Center }) {
      Row() {
        Image($r('app.media.ic_back'))
          .width(24)
          .height(24)
          .padding(4)
          .onClick(() => router.back())

        Blank()

        Text('校验图片')
          .fontSize(14)
          .fontColor('#2979FF')
          .padding(4)
          .onClick(() => {
            if (this.resolvedImageUrl) {
              this.showImagePreview = true
            } else {
              ToastUtil.showShort('图片加载中')
            }
          })
      }
      .width('100%')
      .padding({ left: 12, right: 16 })

      Row() {
        Text('全文')
          .fontSize(14)
          .fontColor(this.currentSegment === 0 ? Color.White : '#333333')
          .backgroundColor(this.currentSegment === 0 ? '#2979FF' : Color.Transparent)
          .borderRadius(16)
          .padding({ left: 16, right: 16, top: 6, bottom: 6 })
          .onClick(() => this.currentSegment = 0)

        Text('选字')
          .fontSize(14)
          .fontColor(this.currentSegment === 1 ? Color.White : '#333333')
          .backgroundColor(this.currentSegment === 1 ? '#2979FF' : Color.Transparent)
          .borderRadius(16)
          .padding({ left: 16, right: 16, top: 6, bottom: 6 })
          .onClick(() => {
            this.currentSegment = 1
            this.initCharSelected()
          })
      }
      .backgroundColor('#EFEFEF')
      .borderRadius(16)
    }
    .width('100%')
    .height(56)
    .backgroundColor(Color.White)
  }

  @Builder
  HintBar() {
    Row() {
      Image($r('app.media.ic_info_yellow'))
        .width(16)
        .height(16)
        .margin({ right: 8 })

      Text(this.currentSegment === 0 ? '轻触文字可编辑' : '轻触文字可选择')
        .fontSize(12)
        .fontColor('#FFC107')

      Blank()

      Text(this.currentSegment === 0 ? ('共' + this.ocrResult.length + '个字符') : ('已选' + this.getSelectedCount() + '个字符'))
        .fontSize(12)
        .fontColor('#999999')
    }
    .width('100%')
    .height(40)
    .padding({ left: 16, right: 16 })
    .alignItems(VerticalAlign.Center)
  }

  @Builder
  ContentArea() {
    Stack({ alignContent: Alignment.Center }) {
      if (this.currentSegment === 0) {
        TextArea({ text: this.ocrResult, placeholder: '在此输入或编辑文本...' })
          .width('100%')
          .height('100%')
          .backgroundColor(Color.Transparent)
          .fontSize(16)
          .fontColor('#333333')
          .padding(16)
          .textAlign(TextAlign.Start)
          .onChange((value: string) => {
            this.ocrResult = value
          })
      } else {
        // 閫夊瓧妯″紡锛氶€愬瓧閫夋嫨锛堝榻愬畨鍗撶 SelectableTextLayout锛?
        Scroll() {
          Flex({ wrap: FlexWrap.Wrap, alignItems: ItemAlign.Start }) {
            ForEach(this.ocrResult.split(''), (char: string, index: number) => {
              if (char === '\n') {
                Row()
                  .width('100%')
                  .height(4)
              } else {
                Text(char)
                  .fontSize(16)
                  .fontColor(index < this.charSelected.length && this.charSelected[index] ? Color.White : '#333333')
                  .backgroundColor(index < this.charSelected.length && this.charSelected[index] ? '#0951EB' : Color.Transparent)
                  .borderRadius(4)
                  .padding(6)
                  .onClick(() => {
                    const newSelected = this.charSelected.slice()
                    if (index < newSelected.length) {
                      newSelected[index] = !newSelected[index]
                      this.charSelected = newSelected
                    }
                  })
              }
            }, (_char: string, index: number) =>
              `c${index}_${(index < this.charSelected.length && this.charSelected[index]) ? 's' : 'u'}`)
          }
          .width('100%')
        }
        .width('100%')
        .height('100%')
        .padding(16)
        .scrollBar(BarState.Auto)
      }

      if (this.isProcessing || this.isSaving) {
        Column() {
          LoadingProgress()
            .width(60)
            .height(60)
            .color('#2979FF')
          Text(this.isSaving ? '正在保存...' : (this.isViewMode ? '正在加载...' : '正在识别文字...'))
            .fontSize(14)
            .fontColor('#999999')
            .margin({ top: 16 })
        }
        .width('100%')
        .height('100%')
        .backgroundColor(Color.White)
        .justifyContent(FlexAlign.Center)
      }
    }
    .width('100%')
    .layoutWeight(1)
    .backgroundColor(Color.White)
    .borderRadius(12)
    .margin({ left: 16, right: 16, bottom: 10 })
  }

  @Builder
  BottomBar() {
    Row() {
      Column() {
        Image($r('app.media.z_ic_copy_outline'))
          .width(24)
          .height(24)
        Text('复制')
          .fontSize(12)
          .fontColor('#333333')
          .margin({ top: 4 })
      }
      .layoutWeight(1)
      .justifyContent(FlexAlign.Center)
      .onClick(() => this.copyText())

      Column() {
        Image($r('app.media.z_ic_export_outline'))
          .width(24)
          .height(24)
        Text('导出为Word')
          .fontSize(12)
          .fontColor('#333333')
          .margin({ top: 4 })
      }
      .layoutWeight(1)
      .justifyContent(FlexAlign.Center)
      .onClick(() => {
        void this.handleWordExport()
      })

      Column() {
        Image($r('app.media.ic_translate_outline'))
          .width(24)
          .height(24)
        Text('翻译')
          .fontSize(12)
          .fontColor('#333333')
          .margin({ top: 4 })
      }
      .layoutWeight(1)
      .justifyContent(FlexAlign.Center)
      .onClick(() => ToastUtil.showShort('功能开发中'))

      Blank().width(16)

      Button('保存更改')
        .width(100)
        .height(40)
        .backgroundColor('#2979FF')
        .fontSize(14)
        .fontColor(Color.White)
        .borderRadius(8)
        .onClick(() => this.saveDocument())
    }
    .width('100%')
    .height(72 + this.bottomSafeHeight)
    .backgroundColor(Color.White)
    .padding({ left: 24, right: 24, bottom: this.bottomSafeHeight })
    .alignItems(VerticalAlign.Center)
  }

  private async handleWordExport(): Promise<void> {
    const isVip = await sessionManager.isVip()
    if (!isVip) {
      VipUpgradeDialog.show()
      return
    }
    ToastUtil.showShort('功能开发中')
  }

  @Builder
  ImagePreviewOverlay() {
    Column() {
      // 椤堕儴鍏抽棴鏍?
      Row() {
        Image($r('app.media.ic_back'))
          .width(24)
          .height(24)
          .padding(4)
          .onClick(() => this.showImagePreview = false)

        Text('原图预览')
          .fontSize(16)
          .fontColor(Color.White)
          .margin({ left: 12 })

        Blank()
      }
      .width('100%')
      .height(56)
      .padding({ left: 12, right: 16 })
      .alignItems(VerticalAlign.Center)

      // 鍥剧墖灞曠ず
      Image(this.resolvedImageUrl)
        .width('100%')
        .layoutWeight(1)
        .objectFit(ImageFit.Contain)
    }
    .width('100%')
    .height('100%')
    .backgroundColor('#000000')
  }
}
