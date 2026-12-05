import { common } from '@kit.AbilityKit'
import { router } from '@kit.ArkUI'
import { image } from '@kit.ImageKit'
import { fileUri } from '@kit.CoreFileKit'
import { FileHelper } from '../../common/storage/FileHelper'
import { ToastUtil } from '../../common/components/ToastUtil'
import { shareHelper } from '../../services/ShareHelper'
import { RouterPath } from '../../common/router/RouterPath'
import { DocumentModel, DocType } from '../../models/index'
import { documentService } from '../../services/DocumentService'
import { ossService } from '../../services/OssService'
import { WatermarkResultParams } from './ScanCameraPage'

interface ExportParams {
  documentId: string
  documentTitle: string
  documentType?: string
  pageCount: number
  previewImages: string[]
  sourceImages?: string[]
}

@Entry
@Component
struct WatermarkResultPage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @State processedPath: string = ''
  @State originalPath: string = ''
  @State documentId: string = ''
  @State isShowingProcessed: boolean = true
  @State isProcessing: boolean = false
  @State isOverlayLoading: boolean = false
  @State overlayLoadingText: string = '正在处理...'
  @State imageOpacity: number = 1.0
  @State toggleIconOpacity: number = 1.0

  private context = getContext(this) as common.UIAbilityContext

  /**
   * 将沙箱路径转为 file:// URI（Image 组件需要此格式）
   */
  private toFileUri(path: string): string {
    if (!path) return ''
    if (path.startsWith('file://') || path.startsWith('http://') || path.startsWith('https://')) {
      return path
    }
    return fileUri.getUriFromPath(path)
  }

  async aboutToAppear() {
    const params = router.getParams() as WatermarkResultParams
    console.info(`[WatermarkResult] aboutToAppear: received params=${JSON.stringify(params)}`)
    if (params) {
      this.documentId = params.documentId
      const rawImagePath = params.imagePath || ''
      const rawOriginalPath = params.originalPath || ''

      // 判断是否来自文档列表（OSS URL 需要签名 + 通过 documentId 加载完整数据）
      const isFromDocList = rawImagePath.startsWith('http') || !rawImagePath
      if (isFromDocList && this.documentId) {
        console.info(`[WatermarkResult] From document list, loading via documentId=${this.documentId}`)
        await this.loadDocumentData()
      } else {
        // 来自拍照流程，路径为本地沙箱路径
        this.processedPath = this.toFileUri(rawImagePath)
        this.originalPath = this.toFileUri(rawOriginalPath)
        console.info(`[WatermarkResult] From camera, processedPath=${this.processedPath}, originalPath=${this.originalPath}`)
      }
    }
  }
  private async loadDocumentData() {
    this.isProcessing = true
    console.info(`[WatermarkResult] Loading document data for ID: ${this.documentId}`)
    try {
      const doc = await documentService.getDocumentById(this.documentId)
      if (doc) {
        console.info(`[WatermarkResult] Document found: ${doc.title}, type: ${doc.docType}`)
        const pages = await documentService.getPagesByDocumentId(this.documentId)
        console.info(`[WatermarkResult] Pages found: ${pages.length}`)
        if (pages.length > 0) {
          // 处理去水印后的图片路径
          let processedUrl = pages[0].imagePath || ''
          if (ossService.isPrivateOssUrl(processedUrl)) {
            processedUrl = await ossService.getAccessibleUrl(processedUrl)
          }
          this.processedPath = this.toFileUri(processedUrl)

          // 处理原图路径
          let originalUrl = pages[0].originalUrl || ''
          if (ossService.isPrivateOssUrl(originalUrl)) {
            originalUrl = await ossService.getAccessibleUrl(originalUrl)
          }
          this.originalPath = this.toFileUri(originalUrl)
          console.info(`[WatermarkResult] Paths loaded - Processed: ${this.processedPath?.length}, Original: ${this.originalPath?.length}`)
        }
      } else {
        console.error(`[WatermarkResult] Document NOT found for ID: ${this.documentId}`)
      }
    } catch (err) {
      console.error(`[WatermarkResult] loadDocumentData failed: ${JSON.stringify(err)}`)
      ToastUtil.error('加载文档失败')
    } finally {
      this.isProcessing = false
    }
  }


  build() {
    Stack() {
      Column() {
        // 1. 顶部标题栏 (对标 Android FrameLayout layout_header)
        Row() {
          // 返回按钮 - 圆形白色背景 (对标 bg_back_button_circle)
          Stack({ alignContent: Alignment.Center }) {
            Image($r('app.media.ic_back'))
              .width(20)
              .height(20)
          }
          .width(40)
          .height(40)
          .borderRadius(20)
          .backgroundColor(Color.White)
          .shadow({ radius: 2, color: '#20000000', offsetX: 0, offsetY: 1 })
          .onClick(() => router.back())

          // 标题居中 (对标 Android tv_title)
          Text('清除水印')
            .fontSize(18)
            .fontColor('#000000')
            .fontWeight(FontWeight.Bold)
            .layoutWeight(1)
            .textAlign(TextAlign.Center)

          // 右侧占位，保证标题居中
          Row().width(40)
        }
        .width('100%')
        .height(56)
        .padding({ left: 16, right: 16 })
        .alignItems(VerticalAlign.Center)

        // 2. 图片预览区域 - CardView 样式 (对标 Android card_preview)
        Column() {
          Column() {
            Stack() {
              // 预览图片 (对标 Android iv_preview)
              Image(this.isShowingProcessed ? this.processedPath : this.originalPath)
                .width('100%')
                .height('100%')
                .objectFit(ImageFit.Contain)
                .opacity(this.imageOpacity)

              // 加载中提示 (对标 Android layout_loading)
              if (this.isProcessing) {
                Column() {
                  LoadingProgress()
                    .width(48)
                    .height(48)
                    .color('#007AFF')

                  Text('正在处理...')
                    .fontSize(14)
                    .fontColor('#666666')
                    .margin({ top: 12 })
                }
                .justifyContent(FlexAlign.Center)
                .alignItems(HorizontalAlign.Center)
              }
            }
            .width('100%')
            .height('100%')
          }
          .width('100%')
          .height('100%')
          .padding(16)
          .backgroundColor(Color.White)
          .borderRadius(16)
          .shadow({ radius: 4, color: '#20000000', offsetX: 0, offsetY: 2 })
        }
        .layoutWeight(1)
        .padding({ left: 24, right: 24, top: 16, bottom: 16 })

        // 3. 底部操作栏 (对标 Android layout_bottom - 水平布局)
        Row() {
          // 左侧：切换原图/去水印图按钮 (对标 Android btn_toggle_image - 竖排)
          if (this.originalPath) {
            Column() {
              Image(this.isShowingProcessed
                ? $r('app.media.remark_removal_on')
                : $r('app.media.remark_removal_off'))
                .width(24)
                .height(24)
                .opacity(this.toggleIconOpacity)

              Text(this.isShowingProcessed ? '查看原图' : '查看效果')
                .fontSize(12)
                .fontColor('#007AFF')
                .margin({ top: 4 })
            }
            .justifyContent(FlexAlign.Center)
            .alignItems(HorizontalAlign.Center)
            .padding(8)
            .onClick(() => this.toggleImage())
          }

          Blank()

          // 右侧：导出按钮 (对标 Android btn_export - 蓝色圆角带图标)
          Row() {
            Image($r('app.media.ic_export'))
              .width(18)
              .height(18)
              .fillColor(Color.White)
              .margin({ right: 8 })

            Text('导出')
              .fontSize(16)
              .fontColor(Color.White)
          }
          .height(44)
          .padding({ left: 24, right: 24 })
          .backgroundColor('#0951EB')
          .borderRadius(12)
          .justifyContent(FlexAlign.Center)
          .alignItems(VerticalAlign.Center)
          .onClick(() => this.handleExport())
        }
        .width('100%')
        .padding({ left: 24, right: 24, top: 16, bottom: 24 })
        .backgroundColor(Color.White)
        .borderRadius({ topLeft: 24, topRight: 24 })
        .shadow({ radius: 4, color: '#10000000', offsetX: 0, offsetY: -2 })
        .alignItems(VerticalAlign.Center)
      }
      .width('100%')
      .height('100%')

      // 4. 全屏加载遮罩 (对标 Android loading_overlay)
      if (this.isOverlayLoading) {
        Stack() {
          // 半透明黑色背景
          Column()
            .width('100%')
            .height('100%')
            .backgroundColor('#80000000')

          // 加载卡片 (对标 Android bg_white_card)
          Column() {
            LoadingProgress()
              .width(80)
              .height(80)
              .color('#007AFF')

            Text(this.overlayLoadingText)
              .fontSize(14)
              .fontColor('#1F2329')
              .margin({ top: 12 })
          }
          .padding(24)
          .backgroundColor(Color.White)
          .borderRadius(16)
          .border({ width: 1, color: '#E0E0E0' })
          .justifyContent(FlexAlign.Center)
          .alignItems(HorizontalAlign.Center)
        }
        .width('100%')
        .height('100%')
      }
    }
    .width('100%')
    .height('100%')
    .padding({ top: this.topSafeHeight })
    .backgroundColor('#F5F5F5')
  }

  private toggleImage() {
    // 渐隐切换动画
    animateTo({ duration: 150, curve: Curve.EaseOut }, () => {
      this.imageOpacity = 0.5
      this.toggleIconOpacity = 0
    })

    setTimeout(() => {
      this.isShowingProcessed = !this.isShowingProcessed
      animateTo({ duration: 200, curve: Curve.EaseIn }, () => {
        this.imageOpacity = 1.0
        this.toggleIconOpacity = 1.0
      })
    }, 150)
  }

  private handleExport() {
    const currentPath = this.isShowingProcessed ? this.processedPath : this.originalPath
    
    const exportParams: ExportParams = {
      documentId: this.documentId || `watermark_${Date.now()}`,
      documentType: 'watermark',
      documentTitle: '去水印结果',
      pageCount: 1,
      previewImages: [currentPath],
      sourceImages: [this.originalPath]
    }

    router.pushUrl({
      url: RouterPath.EXPORT,
      params: exportParams
    }).catch((err: Error) => {
      console.warn(`[WatermarkResult] Jump to export failed, falling back to share: ${err.message}`)
      this.showExportOptions(currentPath)
    })
  }

  private showExportOptions(path: string) {
    ActionSheet.show({
      title: '导出图片',
      message: '请选择导出方式',
      autoCancel: true,
      alignment: DialogAlignment.Bottom,
      sheets: [
        {
          title: '分享图片',
          action: () => shareHelper.shareImage(path)
        },
        {
          title: '保存到相册',
          action: () => this.handleSaveToGallery(path)
        }
      ]
    })
  }

  private async handleSaveToGallery(path: string) {
    try {
      this.isOverlayLoading = true
      this.overlayLoadingText = '正在保存...'
      await FileHelper.saveToGallery(path)
      ToastUtil.success('已保存到相册')
    } catch (err) {
      ToastUtil.error('保存失败')
    } finally {
      this.isOverlayLoading = false
    }
  }
}
