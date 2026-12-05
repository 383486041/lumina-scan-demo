/**
 * 证件照压缩页面（改文件大小）
 * 对齐安卓端 IdPhotoCompressActivity
 * 加载源图、显示文件大小、设定目标压缩范围、执行本地压缩
 */
import { router, promptAction } from '@kit.ArkUI'
import { image } from '@kit.ImageKit'
import { fileIo } from '@kit.CoreFileKit'
import { ossService } from '../../services/OssService'
import { RouterPath } from '../../common/router/RouterPath'

interface CompressNavParams {
  idPhotoId: number
  previewUrl: string
  specText: string
}

@Entry
@Component
struct IdPhotoCompress {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @State previewUrl: string = ''
  @State specText: string = '--'
  @State currentSizeKb: number = 0
  @State minKb: string = ''
  @State maxKb: string = ''
  @State isLoading: boolean = false
  @State loadingText: string = '处理中...'

  private idPhotoId: number = -1
  private cachedPixelMap: image.PixelMap | null = null
  private cachedImageBuffer: ArrayBuffer | null = null

  aboutToAppear(): void {
    const params = router.getParams() as CompressNavParams
    if (params) {
      this.idPhotoId = params.idPhotoId || -1
      this.previewUrl = params.previewUrl || ''
      this.specText = params.specText || '--'
    }
    if (this.previewUrl) {
      this.loadSourceImage()
    }
  }

  build() {
    Stack() {
      Column() {
        // 顶部标题栏
        this.TitleBar()

        // 可滚动内容
        Scroll() {
          Column() {
            // 图片预览卡片
            this.PreviewCard()
            // 目标文件大小输入
            this.TargetSizeCard()
          }
          .width('100%')
          .padding({ left: 16, right: 16, top: 12, bottom: 16 })
        }
        .layoutWeight(1)
        .scrollBar(BarState.Off)

        // 底部操作栏
        this.BottomBar()
      }
      .width('100%')
      .height('100%')
      .backgroundColor('#F7F7F7')

      // 加载遮罩
      if (this.isLoading) {
        this.LoadingOverlay()
      }
    }
    .width('100%')
    .height('100%')
    .padding({ top: this.topSafeHeight })
  }

  @Builder
  TitleBar() {
    Row() {
      Row() {
        Image($r('app.media.ic_back'))
          .width(24).height(24)
      }
      .width(40).height(40)
      .justifyContent(FlexAlign.Center)
      .borderRadius(20)
      .backgroundColor('#F0F0F0')
      .onClick(() => router.back())

      Text('改文件大小')
        .fontSize(18)
        .fontWeight(FontWeight.Bold)
        .fontColor('#1F2028')
        .layoutWeight(1)
        .textAlign(TextAlign.Center)
        .margin({ right: 40 })
    }
    .width('100%')
    .height(56)
    .padding({ left: 16, right: 16 })
    .alignItems(VerticalAlign.Center)
  }

  @Builder
  PreviewCard() {
    Column() {
      // 图片预览 420dp 高
      Image(this.previewUrl)
        .width('100%')
        .height(420)
        .objectFit(ImageFit.Cover)
        .borderRadius(14)
        .backgroundColor(Color.White)

      Text('当前文件大小')
        .fontSize(18)
        .fontWeight(FontWeight.Bold)
        .fontColor('#2B2F3A')
        .margin({ top: 16 })

      Text(`${this.specText}   |   ${this.currentSizeKb > 0 ? this.currentSizeKb.toFixed(1) + 'kb' : '--'}`)
        .fontSize(14)
        .fontColor('#8A91A6')
        .margin({ top: 8 })
    }
    .width('100%')
    .backgroundColor(Color.White)
    .borderRadius(12)
    .padding(16)
    .alignItems(HorizontalAlign.Center)
  }

  @Builder
  TargetSizeCard() {
    Column() {
      Text('目标文件大小')
        .fontSize(18)
        .fontWeight(FontWeight.Bold)
        .fontColor('#1F2028')

      Row() {
        Text('文件大小')
          .fontSize(16)
          .fontColor('#333333')

        TextInput({ placeholder: '最小', text: this.minKb })
          .type(InputType.Number)
          .width(0)
          .layoutWeight(1)
          .height(44)
          .margin({ left: 16 })
          .textAlign(TextAlign.Center)
          .fontSize(16)
          .fontColor('#333333')
          .placeholderColor('#B3B7C4')
          .backgroundColor('#F2F3F5')
          .borderRadius(8)
          .onChange((value: string) => { this.minKb = value })

        Text('-')
          .fontSize(18)
          .fontColor('#333333')
          .margin({ left: 12, right: 12 })

        TextInput({ placeholder: '最大', text: this.maxKb })
          .type(InputType.Number)
          .width(0)
          .layoutWeight(1)
          .height(44)
          .textAlign(TextAlign.Center)
          .fontSize(16)
          .fontColor('#333333')
          .placeholderColor('#B3B7C4')
          .backgroundColor('#F2F3F5')
          .borderRadius(8)
          .onChange((value: string) => { this.maxKb = value })

        Text('kb')
          .fontSize(16)
          .fontColor('#111111')
          .margin({ left: 10 })
      }
      .width('100%')
      .margin({ top: 16 })
      .alignItems(VerticalAlign.Center)
    }
    .width('100%')
    .backgroundColor(Color.White)
    .borderRadius(12)
    .padding(16)
    .margin({ top: 12 })
  }

  @Builder
  BottomBar() {
    Row() {
      // 重新选择
      Text('重新选择')
        .fontSize(15)
        .fontColor('#343A4E')
        .height(44)
        .padding({ left: 16, right: 16 })
        .onClick(() => {
          router.pushUrl({
            url: RouterPath.ID_PHOTO_GALLERY,
            params: { editAction: 'compress' }
          })
        })

      Blank()

      // 导出按钮
      Image($r('app.media.detail_bottom'))
        .width(120)
        .height(44)
        .objectFit(ImageFit.Contain)
        .onClick(() => this.compressLocally())
    }
    .width('100%')
    .padding({ left: 32, right: 20, top: 16, bottom: 28 })
    .backgroundColor(Color.White)
    .shadow({ radius: 4, color: '#10000000', offsetY: -2 })
  }

  @Builder
  LoadingOverlay() {
    Column() {
      Column() {
        LoadingProgress().width(40).height(40)
        Text(this.loadingText)
          .fontSize(14)
          .fontColor('#333333')
          .margin({ top: 10 })
      }
      .backgroundColor(Color.White)
      .borderRadius(12)
      .padding(24)
    }
    .width('100%')
    .height('100%')
    .backgroundColor('#80000000')
    .justifyContent(FlexAlign.Center)
  }

  // ===== 业务逻辑 =====

  /**
   * 下载源图获取原始大小（对齐安卓端 loadSourceImage）
   */
  private async loadSourceImage(): Promise<void> {
    try {
      // 获取可访问的签名URL
      const signedUrl = await ossService.getAccessibleUrl(this.previewUrl)
      // 更新预览URL为签名URL，使Image组件能正常加载
      this.previewUrl = signedUrl
      // 下载图片获取原始字节
      const httpModule = await import('@ohos.net.http')
      const req = httpModule.default.createHttp()
      const response = await req.request(signedUrl, {
        method: httpModule.default.RequestMethod.GET,
        expectDataType: httpModule.default.HttpDataType.ARRAY_BUFFER
      })
      req.destroy()

      if (response.responseCode === 200 && response.result instanceof ArrayBuffer) {
        this.cachedImageBuffer = response.result as ArrayBuffer
        this.currentSizeKb = this.cachedImageBuffer.byteLength / 1024.0

        // 解码为 PixelMap 用于后续压缩
        const imageSource = image.createImageSource(this.cachedImageBuffer)
        this.cachedPixelMap = await imageSource.createPixelMap()
        imageSource.release()
      }
    } catch (err) {
      console.error(`[IdPhotoCompress] loadSourceImage failed: ${JSON.stringify(err)}`)
    }
  }

  /**
   * 本地压缩（对齐安卓端 compressLocally + BitmapUtil.compressToKbRange）
   * 使用二分法查找最优 JPEG 质量
   */
  private async compressLocally(): Promise<void> {
    const minVal = this.minKb.trim() ? parseInt(this.minKb.trim()) : -1
    const maxVal = this.maxKb.trim() ? parseInt(this.maxKb.trim()) : -1

    if (minVal < 0 && maxVal < 0) {
      promptAction.showToast({ message: '请至少输入一个目标文件大小' })
      return
    }
    if ((minVal >= 0 && minVal <= 0) || (maxVal >= 0 && maxVal <= 0)) {
      promptAction.showToast({ message: '文件大小需大于0' })
      return
    }
    if (minVal > 0 && maxVal > 0 && minVal > maxVal) {
      promptAction.showToast({ message: '最小值不能大于最大值' })
      return
    }
    if (!this.cachedPixelMap) {
      promptAction.showToast({ message: '图片加载中，请稍候再试' })
      return
    }

    this.isLoading = true
    this.loadingText = '正在压缩...'

    try {
      const targetMinBytes = minVal > 0 ? minVal * 1024 : 0
      const targetMaxBytes = maxVal > 0 ? maxVal * 1024 : Number.MAX_SAFE_INTEGER

      // 二分法查找最优 JPEG 质量
      let low = 1
      let high = 100
      let bestQuality = -1
      let bestBuffer: ArrayBuffer | null = null

      const packer = image.createImagePacker()

      while (low <= high) {
        const mid = Math.floor((low + high) / 2)
        const buffer = await packer.packing(this.cachedPixelMap!, { format: 'image/jpeg', quality: mid })
        const size = buffer.byteLength

        if (size >= targetMinBytes && size <= targetMaxBytes) {
          bestQuality = mid
          bestBuffer = buffer
          low = mid + 1 // 在范围内尝试更高质量
        } else if (size > targetMaxBytes) {
          high = mid - 1
        } else {
          low = mid + 1
        }
      }

      packer.release()

      if (bestQuality < 0 || !bestBuffer) {
        promptAction.showToast({ message: '压缩失败，无法达到目标大小范围' })
        this.isLoading = false
        return
      }

      // 保存到临时文件
      const context = getContext(this)
      const filePath = `${context.tempDir}/ID_Photo_Compress_${Date.now()}.jpg`
      const file = fileIo.openSync(filePath, fileIo.OpenMode.CREATE | fileIo.OpenMode.WRITE_ONLY)
      fileIo.writeSync(file.fd, bestBuffer)
      fileIo.closeSync(file)

      const compressedSizeKb = bestBuffer.byteLength / 1024.0
      this.isLoading = false

      // 跳转结果页
      router.pushUrl({
        url: RouterPath.ID_PHOTO_COMPRESS_RESULT,
        params: {
          compressedFilePath: filePath,
          originalSizeKb: this.currentSizeKb,
          compressedSizeKb: compressedSizeKb,
          idPhotoId: this.idPhotoId
        }
      })
    } catch (err) {
      console.error(`[IdPhotoCompress] compress failed: ${JSON.stringify(err)}`)
      promptAction.showToast({ message: '压缩失败' })
      this.isLoading = false
    }
  }
}
