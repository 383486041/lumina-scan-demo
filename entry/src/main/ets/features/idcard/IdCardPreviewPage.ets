/**
 * 证件预览页面
 * 对齐 Android IdCardPreviewActivity
 * 支持 Swiper 横向翻页、身份证 Tab 切换、保存相册、导出
 */
import { router } from '@kit.ArkUI'
import { common } from '@kit.AbilityKit'
import { fileUri } from '@kit.CoreFileKit'
import { http } from '@kit.NetworkKit'
import { ToastUtil } from '../../common/components/ToastUtil'
import { FileHelper } from '../../common/storage/FileHelper'
import { idCardService, CertificateType } from '../../services/IdCardService'
import { DocType, DocumentModel, DocumentSource, IdCardModel, PageModel } from '../../models/index'
import { documentService } from '../../services/DocumentService'
import { ossService } from '../../services/OssService'
import { ThumbnailResolver } from '../../services/ThumbnailResolver'
import { sessionManager } from '../../services/SessionManager'
import { LoginSheetController, LoginBottomSheet } from '../auth/LoginBottomSheet'
import { PdfExporter, PaperSize } from '../export/PdfExporter'
import { shareHelper, ShareType } from '../../services/ShareHelper'
import { featureQuotaManager } from '../../services/FeatureQuotaManager'
import { VipUpgradeDialog } from '../../common/components/VipUpgradeDialog'

/** Tab 类型 */
enum TabType {
  ALL = 'all',
  FRONT = 'front',
  BACK = 'back'
}

/** 路由参数 */
interface PreviewRouteParams {
  docId: string
  title: string
}

@Entry
@Component
struct IdCardPreviewPage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @State docId: string = ''
  @State title: string = '证件预览'
  @State allImagePaths: string[] = []
  @State displayPaths: string[] = []
  @State currentIndex: number = 0
  @State currentTab: TabType = TabType.ALL
  @State isLoading: boolean = true
  @State isSaving: boolean = false
  @State isIdCard: boolean = false
  @State showExportSheet: boolean = false

  private context: common.UIAbilityContext = getContext(this) as common.UIAbilityContext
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
  private idCard: IdCardModel | null = null
  private document: DocumentModel | null = null
  private allSourcePaths: string[] = []
  private displaySourcePaths: string[] = []
  private swiperController: SwiperController = new SwiperController()

  aboutToAppear(): void {
    this.loginSheet.bindDialogOpener(() => { this.loginDialog.open() })
    featureQuotaManager.showVipInterceptPopup('id_card_preview', false).catch((err: Error) => {
      console.error(`[IdCardPreview] showVipInterceptPopup failed: ${err.message}`)
    })
    const params = router.getParams() as PreviewRouteParams
    if (params) {
      this.docId = params.docId || ''
      this.title = params.title || '证件预览'
    }

    if (this.docId) {
      this.loadPreviewData()
    } else {
      ToastUtil.error('无效的文档ID')
    }
  }

  /**
   * 加载证件数据
   */
  private async loadPreviewData(): Promise<void> {
    this.isLoading = true
    try {
      const idCard = await idCardService.getById(this.docId)
      if (idCard) {
        this.bindLocalIdCard(idCard)
        return
      }

      const document = await documentService.getDocumentById(this.docId)
      if (!document) {
        ToastUtil.error('证件不存在')
        return
      }

      await this.bindDocumentIdCard(document)
    } catch (err) {
      console.error(`[IdCardPreview] loadPreviewData failed: ${JSON.stringify(err)}`)
      ToastUtil.error('加载失败')
    } finally {
      this.isLoading = false
    }
  }

  private bindLocalIdCard(idCard: IdCardModel): void {
    this.idCard = idCard
    this.document = null
    this.title = idCard.title
    this.isIdCard = idCard.cardType === CertificateType.CERTIFICATE_ID

    const sourcePaths = idCard.imagePaths.split(',')
      .filter((path: string) => path.length > 0)
    this.allSourcePaths = [...sourcePaths]
    this.allImagePaths = sourcePaths.map((path: string) => ThumbnailResolver.toFileUri(path))
    this.updateDisplayPaths()
  }

  private async bindDocumentIdCard(document: DocumentModel): Promise<void> {
    this.idCard = null
    this.document = document
    this.title = document.title
    this.isIdCard = document.docType === DocType.CERTIFICATE_ID

    let pages = await documentService.getPagesByDocumentId(document.id)
    if (document.source === DocumentSource.CLOUD) {
      pages = await this.resolveOssUrls(pages)
      this.allSourcePaths = pages.map((page: PageModel) => page.imagePath)
      this.allImagePaths = [...this.allSourcePaths]
    } else {
      const sourcePaths = pages.map((page: PageModel) => page.imagePath)
      this.allSourcePaths = [...sourcePaths]
      this.allImagePaths = sourcePaths.map((path: string) => ThumbnailResolver.toFileUri(path))
    }
    this.updateDisplayPaths()
  }

  private async resolveOssUrls(pages: PageModel[]): Promise<PageModel[]> {
    for (let i = 0; i < pages.length; i++) {
      if (pages[i].imagePath && ossService.isPrivateOssUrl(pages[i].imagePath)) {
        pages[i].imagePath = await ossService.getAccessibleUrl(pages[i].imagePath)
      }
      const thumbPath = pages[i].thumbPath
      if (thumbPath && ossService.isPrivateOssUrl(thumbPath)) {
        pages[i].thumbPath = await ossService.getAccessibleUrl(thumbPath)
      }
    }
    return pages
  }

  /**
   * 根据当前 Tab 更新显示的图片列表
   */
  private updateDisplayPaths(): void {
    if (!this.isIdCard || this.currentTab === TabType.ALL) {
      this.displayPaths = [...this.allImagePaths]
      this.displaySourcePaths = [...this.allSourcePaths]
    } else if (this.currentTab === TabType.FRONT && this.allImagePaths.length > 0) {
      this.displayPaths = [this.allImagePaths[0]]
      this.displaySourcePaths = this.allSourcePaths.length > 0 ? [this.allSourcePaths[0]] : []
    } else if (this.currentTab === TabType.BACK && this.allImagePaths.length > 1) {
      this.displayPaths = [this.allImagePaths[1]]
      this.displaySourcePaths = this.allSourcePaths.length > 1 ? [this.allSourcePaths[1]] : []
    } else {
      this.displayPaths = [...this.allImagePaths]
      this.displaySourcePaths = [...this.allSourcePaths]
    }
    this.currentIndex = 0
  }

  /**
   * 切换 Tab
   */
  private selectTab(tab: TabType): void {
    if (this.currentTab === tab) return
    this.currentTab = tab
    this.updateDisplayPaths()
  }

  /**
   * 将远程URL或file://URI转为本地原始路径
   */
  private async resolveToLocalPath(path: string): Promise<string> {
    if (path.startsWith('http://') || path.startsWith('https://')) {
      const tempDir = FileHelper.getTempDir()
      await FileHelper.ensureDir(tempDir)
      const tempPath = `${tempDir}/${FileHelper.generateFileName('jpg')}`
      await this.downloadRemoteImage(path, tempPath)
      return tempPath
    }
    if (path.startsWith('file://')) {
      return new fileUri.FileUri(path).path
    }
    return path
  }

  /**
   * 生成白纸合成图（对齐安卓端：在白纸上铺证件）
   * @returns 合成图路径
   */
  private async createWhitePaperImage(): Promise<string> {
    if (this.currentTab === TabType.ALL && this.isIdCard && this.allSourcePaths.length >= 2) {
      // 全部 Tab + 身份证：正反面合成到白纸
      const frontPath = await this.resolveToLocalPath(this.allSourcePaths[0])
      const backPath = await this.resolveToLocalPath(this.allSourcePaths[1])
      return await idCardService.createDualCardOnWhitePaper(frontPath, backPath)
    } else {
      // 单张证件放白纸上
      const imagePath = await this.resolveToLocalPath(this.displaySourcePaths[this.currentIndex])
      return await idCardService.createSingleCardOnWhitePaper(imagePath)
    }
  }

  /**
   * 保存当前图片到相册（白纸效果）
   */
  private async saveToAlbum(): Promise<void> {
    if (this.isSaving || this.displaySourcePaths.length === 0) return

    const isVip = await sessionManager.isVip()
    if (!isVip) {
      VipUpgradeDialog.show()
      return
    }

    // 对齐安卓端：保存相册需要登录
    if (!(await sessionManager.isLoggedIn())) {
      this.loginSheet.show({
        onSuccess: () => {
          this.saveToAlbum()
        }
      })
      return
    }

    this.isSaving = true
    try {
      console.info(`[IdCardPreview] saveToAlbum: sourcePaths=${JSON.stringify(this.allSourcePaths)}, displaySourcePaths=${JSON.stringify(this.displaySourcePaths)}, currentIndex=${this.currentIndex}, currentTab=${this.currentTab}, isIdCard=${this.isIdCard}`)
      // 生成白纸合成图
      let t0 = Date.now()
      const whitePaperPath = await this.createWhitePaperImage()
      console.info(`[IdCardPreview] createWhitePaperImage done, cost: ${Date.now() - t0}ms, result: ${whitePaperPath}`)

      FileHelper.init(this.context)
      await FileHelper.saveToGallery(whitePaperPath)
      ToastUtil.success('已保存到相册')
    } catch (err) {
      console.error(`[IdCardPreview] saveToAlbum failed: ${JSON.stringify(err)}`)
      ToastUtil.error('保存失败')
    } finally {
      this.isSaving = false
    }
  }

  private async exportImage(sourcePath: string, exportPath: string): Promise<void> {
    if (sourcePath.startsWith('http://') || sourcePath.startsWith('https://')) {
      await this.downloadRemoteImage(sourcePath, exportPath)
      return
    }

    let rawPath = sourcePath
    if (sourcePath.startsWith('file://')) {
      rawPath = new fileUri.FileUri(sourcePath).path
    }

    if (!FileHelper.exists(rawPath)) {
      throw new Error('图片文件不存在')
    }
    await FileHelper.copyFile(rawPath, exportPath)
  }

  private async downloadRemoteImage(url: string, exportPath: string): Promise<void> {
    const httpRequest = http.createHttp()
    try {
      const response = await httpRequest.request(url, {
        method: http.RequestMethod.GET,
        expectDataType: http.HttpDataType.ARRAY_BUFFER,
        connectTimeout: 10000,
        readTimeout: 15000
      })
      const data = response.result as ArrayBuffer
      if (response.responseCode !== 200 || !data || data.byteLength === 0) {
        throw new Error(`下载失败: ${response.responseCode}`)
      }
      await FileHelper.writeFile(exportPath, data)
    } finally {
      httpRequest.destroy()
    }
  }

  /**
   * 导出为 PDF（白纸效果）
   */
  private async exportToPdf(): Promise<void> {
    if (this.isSaving || this.displaySourcePaths.length === 0) return

    const isVip = await sessionManager.isVip()
    if (!isVip) {
      VipUpgradeDialog.show()
      return
    }

    if (!(await sessionManager.isLoggedIn())) {
      this.loginSheet.show({
        onSuccess: () => {
          this.exportToPdf()
        }
      })
      return
    }

    this.isSaving = true
    try {
      console.info(`[IdCardPreview] exportToPdf: sourcePaths=${JSON.stringify(this.allSourcePaths)}, currentTab=${this.currentTab}, isIdCard=${this.isIdCard}`)
      // 生成白纸合成图
      let t0 = Date.now()
      const whitePaperPath = await this.createWhitePaperImage()
      console.info(`[IdCardPreview] exportToPdf: createWhitePaperImage done, cost: ${Date.now() - t0}ms`)

      // 使用 PdfExporter 生成真实 PDF
      const pdfExporter = new PdfExporter(this.context)
      const fileName = `证件_${Date.now()}`
      const pdfPath = await pdfExporter.exportToPdf([whitePaperPath], fileName, {
        paperSize: PaperSize.FIT_IMAGE,
        margin: 0,
        quality: 95
      })

      if (pdfPath) {
        // 调起系统分享面板
        shareHelper.init(this.context)
        const result = await shareHelper.sharePdf(pdfPath, this.title)
        if (!result.success) {
          ToastUtil.error(result.message || 'PDF导出失败')
        }
      } else {
        ToastUtil.error('PDF导出失败')
      }
    } catch (err) {
      console.error(`[IdCardPreview] exportToPdf failed: ${JSON.stringify(err)}`)
      ToastUtil.error('PDF导出失败')
    } finally {
      this.isSaving = false
    }
  }

  /**
   * 显示导出选项（对齐安卓端：导出需要登录）
   */
  private async showExportOptions(): Promise<void> {
    const isVip = await sessionManager.isVip()
    if (!isVip) {
      VipUpgradeDialog.show()
      return
    }
    if (!(await sessionManager.isLoggedIn())) {
      this.loginSheet.show({
        onSuccess: () => {
          this.showExportSheet = true
        }
      })
      return
    }
    this.showExportSheet = true
  }

  /**
   * 删除证件 (已按照安卓逻辑在顶部栏移除此按钮, 这里保留方法)
   */
  private async deleteIdCard(): Promise<void> {
    try {
      if (this.idCard) {
        await idCardService.deleteById(this.docId)
      } else {
        await documentService.deleteDocument(this.docId)
      }
      ToastUtil.success('已删除')
      router.back()
    } catch (err) {
      console.error(`[IdCardPreview] delete failed: ${JSON.stringify(err)}`)
      ToastUtil.error('删除失败')
    }
  }

  /**
   * 获取页码文本
   */
  private getPageIndicatorText(): string {
    if (this.displayPaths.length <= 1) return ''
    return `${this.currentIndex + 1} / ${this.displayPaths.length}`
  }

  private goBack(): void {
    router.back()
  }

  build() {
    Column() {
      // 顶部标题栏
      Row() {
        Image($r('app.media.ic_close'))
          .width(24)
          .height(24)
          .fillColor('#333333')
          .onClick(() => this.goBack())

        Blank()

        Text(this.title)
          .fontSize(18)
          .fontWeight(FontWeight.Bold)
          .fontColor('#333333')
          .maxLines(1)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
          .constraintSize({ maxWidth: '60%' })

        Blank()

        // 占位保证标题居中
        Stack()
          .width(24)
          .height(24)
      }
      .width('100%')
      .height(this.topSafeHeight + 56)
      .padding({ left: 16, right: 16, top: this.topSafeHeight })
      .backgroundColor(Color.White)
      .shadow({ radius: 2, color: '#1A000000', offsetY: 2 })
      .zIndex(1)

      if (this.isLoading) {
        // 加载中
        Column() {
          LoadingProgress()
            .width(40)
            .height(40)
            .color('#007AFF')
          Text('加载中...')
            .fontSize(14)
            .fontColor('#999999')
            .margin({ top: 12 })
        }
        .width('100%')
        .layoutWeight(1)
        .justifyContent(FlexAlign.Center)
        .alignItems(HorizontalAlign.Center)
      } else if (this.displayPaths.length === 0) {
        // 空状态
        Column() {
          Text('暂无证件图片')
            .fontSize(14)
            .fontColor('#999999')
        }
        .width('100%')
        .layoutWeight(1)
        .justifyContent(FlexAlign.Center)
        .alignItems(HorizontalAlign.Center)
      } else {
        Stack({ alignContent: Alignment.Bottom }) {
          
          if (this.currentTab === TabType.ALL && this.isIdCard) {
            // Android 样式：上下排列的卡片 ScrollView
            Scroll() {
              Column() {
                if (this.allImagePaths.length > 0) {
                  this.CardView(this.allImagePaths[0], '正面')
                }
                if (this.allImagePaths.length > 1) {
                  this.CardView(this.allImagePaths[1], '反面')
                }
              }
              .width('100%')
              .padding({ top: 16, bottom: 80, left: 16, right: 16 }) // 底部留白给 Tab 按钮
            }
            .width('100%')
            .height('100%')
            .edgeEffect(EdgeEffect.Spring)
            .scrollBar(BarState.Off)
          } else {
            // 图片预览区域（Swiper）用于单张正面/反面查看
            Swiper(this.swiperController) {
              ForEach(this.displayPaths, (path: string, index: number) => {
                Stack({ alignContent: Alignment.Center }) {
                  Image(path)
                    .width('100%')
                    .height('100%')
                    .objectFit(ImageFit.Contain)
                }
                .width('100%')
                .height('100%')
                .padding(16)
              }, (path: string, index: number) => `${path}_${index}`)
            }
            .width('100%')
            .height('100%')
            .loop(false)
            .indicator(false)
            .index(this.currentIndex)
            .onChange((index: number) => {
              this.currentIndex = index
            })

            // 页码指示器 (当不仅仅是正反面时)
            if (this.displayPaths.length > 1 && !this.isIdCard) {
              Text(this.getPageIndicatorText())
                .fontSize(12)
                .fontColor(Color.White)
                .backgroundColor('#80000000')
                .padding({ left: 12, right: 12, top: 4, bottom: 4 })
                .borderRadius(12)
                .margin({ bottom: 80 })
            }
          }

          // 底部 Tab 切换容器 (仅在是身份证且有多张图时显示)
          if (this.isIdCard && this.allImagePaths.length >= 2) {
            Row() {
              this.TabButton('全部', TabType.ALL)
              this.TabButton('正面', TabType.FRONT)
              this.TabButton('反面', TabType.BACK)
            }
            .backgroundColor('#F0F0F0')
            .borderRadius(24)
            .padding(4)
            .margin({ bottom: 16 })
          }
        }
        .layoutWeight(1)
        .width('100%')
      }

      // 底部操作栏 (横向两个大按钮)
      Row() {
        Button('保存相册')
          .layoutWeight(1)
          .height(48)
          .backgroundColor('#F0F0F0')
          .fontColor('#333333')
          .fontSize(16)
          .margin({ right: 8 })
          .onClick(() => this.saveToAlbum())
          .enabled(!this.isSaving)
          .opacity(this.isSaving ? 0.5 : 1)

        Button('导出')
          .layoutWeight(1)
          .height(48)
          .backgroundColor('#2196F3')
          .fontColor(Color.White)
          .fontSize(16)
          .margin({ left: 8 })
          .onClick(() => this.showExportOptions())
      }
      .width('100%')
      .padding({ left: 16, right: 16, top: 16, bottom: 16 })
      .backgroundColor(Color.White)
      .shadow({ radius: 8, color: '#1A000000', offsetY: -4 })
    }
    .width('100%')
    .height('100%')
    .backgroundColor('#F5F5F5')
    .bindSheet($$this.showExportSheet, this.ExportSheet(), {
      height: SheetSize.FIT_CONTENT,
      dragBar: true
    })
  }

  // ===== 卡片视图 (ALL 模式下) =====
  @Builder
  CardView(imagePath: string, tagText: string) {
    Stack({ alignContent: Alignment.TopStart }) {
      Image(imagePath)
        .width('100%')
        .aspectRatio(1.58) // 身份证标准宽高比近似 1.58
        .objectFit(ImageFit.Contain)
        .backgroundColor(Color.White)
        .borderRadius(12)

      Text(tagText)
        .fontSize(12)
        .fontWeight(FontWeight.Bold)
        .fontColor(Color.White)
        .backgroundColor('#FF8A00')
        .padding({ left: 8, right: 8, top: 4, bottom: 4 })
        .borderRadius(8)
        .margin({ top: 8, left: 8 })
    }
    .width('100%')
    .margin({ bottom: 16 })
    .borderRadius(12)
    .shadow({ radius: 4, color: '#1A000000', offsetY: 2 })
    .backgroundColor(Color.White)
  }

  // ===== Tab 按钮 =====
  @Builder
  TabButton(label: string, tab: TabType) {
    Text(label)
      .fontSize(14)
      .fontColor(this.currentTab === tab ? Color.White : '#666666')
      .fontWeight(this.currentTab === tab ? FontWeight.Medium : FontWeight.Normal)
      .padding({ left: 24, right: 24, top: 8, bottom: 8 })
      .backgroundColor(this.currentTab === tab ? '#2196F3' : Color.Transparent)
      .borderRadius(20)
      .onClick(() => this.selectTab(tab))
  }

  // ===== 导出底部弹窗 =====
  @Builder
  ExportSheet() {
    Column() {
      Text('导出选项')
        .fontSize(16)
        .fontWeight(FontWeight.Medium)
        .fontColor('#333333')
        .margin({ top: 16, bottom: 20 })

      // 导出为图片
      Row() {
        Image($r('app.media.ic_save'))
          .width(24)
          .height(24)
          .fillColor('#333333')
          .margin({ right: 12 })
        Text('导出为图片')
          .fontSize(15)
          .fontColor('#333333')
        Blank()
        Image($r('app.media.ic_arrow_right'))
          .width(16)
          .height(16)
          .fillColor('#CCCCCC')
      }
      .width('100%')
      .height(56)
      .padding({ left: 20, right: 20 })
      .onClick(() => {
        this.showExportSheet = false
        this.saveToAlbum()
      })

      Divider().color('#F0F0F0').margin({ left: 56 })

      // 导出为 PDF
      Row() {
        Image($r('app.media.ic_pdf_dark'))
          .width(24)
          .height(24)
          .margin({ right: 12 })
        Text('导出为 PDF')
          .fontSize(15)
          .fontColor('#333333')
        Blank()
        Image($r('app.media.ic_arrow_right'))
          .width(16)
          .height(16)
          .fillColor('#CCCCCC')
      }
      .width('100%')
      .height(56)
      .padding({ left: 20, right: 20 })
      .onClick(() => {
        this.showExportSheet = false
        this.exportToPdf()
      })

      // 取消
      Button('取消')
        .type(ButtonType.Normal)
        .width('90%')
        .height(48)
        .fontSize(16)
        .fontColor('#666666')
        .backgroundColor('#F0F0F0')
        .borderRadius(24)
        .margin({ top: 16, bottom: 32 })
        .onClick(() => {
          this.showExportSheet = false
        })
    }
    .width('100%')
    .alignItems(HorizontalAlign.Center)
    .backgroundColor(Color.White)
    .borderRadius({ topLeft: 16, topRight: 16 })
  }
}
