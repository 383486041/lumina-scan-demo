import { common } from '@kit.AbilityKit'
import { fileUri } from '@kit.CoreFileKit'
import { image } from '@kit.ImageKit'
import { router } from '@kit.ArkUI'
import { ToastUtil } from '../../common/components/ToastUtil'
import { ImageUtil, CropRegion, ImageInfo } from '../../utils/ImageUtil'
import {
  PdfSignatureCropSourceData,
  PdfSignatureScanResultData,
  PDF_SIGNATURE_CROP_SOURCE_STORAGE_KEY,
  PDF_SIGNATURE_SCAN_RESULT_STORAGE_KEY
} from './PdfEditModels'

class PdfSignatureCropParams {
  mode?: string = undefined
  imagePath?: string = undefined
  returnToScanPage?: string = undefined
}

@Entry
@Component
struct PdfSignatureCropPage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @StorageProp('bottomSafeHeight') bottomSafeHeight: number = 0
  @State private mode: string = 'signature'
  @State private imagePath: string = ''
  @State private rotation: number = 0
  @State private isProcessing: boolean = false
  @State private previewWidth: number = 360
  @State private previewHeight: number = 520
  @State private imagePixelWidth: number = 0
  @State private imagePixelHeight: number = 0
  @State private displayImageX: number = 0
  @State private displayImageY: number = 0
  @State private displayImageWidth: number = 360
  @State private displayImageHeight: number = 360
  @State private cropX: number = 42
  @State private cropY: number = 190
  @State private cropWidth: number = 276
  @State private cropHeight: number = 150

  private context: common.UIAbilityContext = getContext(this) as common.UIAbilityContext
  private returnToScanPage: boolean = false
  private cropStartX: number = 0
  private cropStartY: number = 0
  private cropStartWidth: number = 0
  private cropStartHeight: number = 0

  async aboutToAppear(): Promise<void> {
    this.readSource()
    await this.loadImageInfo()
    this.updateDisplayImageFrame()
    this.resetCropToDefault()
  }

  private readSource(): void {
    const sourceText = AppStorage.get<string>(PDF_SIGNATURE_CROP_SOURCE_STORAGE_KEY)
    if (sourceText && sourceText.length > 0) {
      try {
        const source = JSON.parse(sourceText) as PdfSignatureCropSourceData
        this.mode = source.mode === 'stamp' ? 'stamp' : 'signature'
        this.imagePath = source.imagePath || ''
        this.returnToScanPage = source.returnToScanPage
      } catch (err) {
        console.error(`[PdfSignatureCropPage] 读取裁剪来源失败: ${JSON.stringify(err)}`)
      }
    }

    const params = router.getParams() as PdfSignatureCropParams
    if (params) {
      if (params.mode === 'stamp') {
        this.mode = 'stamp'
      }
      if (params.imagePath && params.imagePath.length > 0) {
        this.imagePath = params.imagePath
      }
      if (params.returnToScanPage === 'true') {
        this.returnToScanPage = true
      }
    }
  }

  private async loadImageInfo(): Promise<void> {
    if (this.imagePath.length === 0) {
      return
    }
    const info: ImageInfo | null = await ImageUtil.getImageInfo(this.imagePath)
    if (info === null) {
      return
    }
    this.imagePixelWidth = info.width
    this.imagePixelHeight = info.height
  }

  private getDisplayUri(): string {
    if (this.imagePath.length === 0) {
      return ''
    }
    if (this.imagePath.startsWith('file://')) {
      return this.imagePath
    }
    return fileUri.getUriFromPath(this.imagePath)
  }

  private getPromptText(): string {
    return '对准签名/印章扫描提取'
  }

  private getEffectiveImageWidth(): number {
    if (this.rotation === 90 || this.rotation === 270) {
      return this.imagePixelHeight > 0 ? this.imagePixelHeight : 1
    }
    return this.imagePixelWidth > 0 ? this.imagePixelWidth : 1
  }

  private getEffectiveImageHeight(): number {
    if (this.rotation === 90 || this.rotation === 270) {
      return this.imagePixelWidth > 0 ? this.imagePixelWidth : 1
    }
    return this.imagePixelHeight > 0 ? this.imagePixelHeight : 1
  }

  private updateDisplayImageFrame(): void {
    const imageWidth = this.getEffectiveImageWidth()
    const imageHeight = this.getEffectiveImageHeight()
    const imageRatio = imageWidth / Math.max(1, imageHeight)
    const previewRatio = this.previewWidth / Math.max(1, this.previewHeight)
    if (imageRatio > previewRatio) {
      this.displayImageWidth = this.previewWidth
      this.displayImageHeight = this.previewWidth / imageRatio
      this.displayImageX = 0
      this.displayImageY = (this.previewHeight - this.displayImageHeight) / 2
    } else {
      this.displayImageHeight = this.previewHeight
      this.displayImageWidth = this.previewHeight * imageRatio
      this.displayImageX = (this.previewWidth - this.displayImageWidth) / 2
      this.displayImageY = 0
    }
  }

  private getMinCropSize(): number {
    return this.mode === 'stamp' ? 96 : 72
  }

  private resetCropToDefault(): void {
    this.updateDisplayImageFrame()
    if (this.mode === 'stamp') {
      const side = Math.min(this.displayImageWidth * 0.58, this.displayImageHeight * 0.58)
      this.cropWidth = side
      this.cropHeight = side
    } else {
      this.cropWidth = this.displayImageWidth * 0.78
      this.cropHeight = Math.min(this.displayImageHeight * 0.36, this.cropWidth * 0.48)
    }
    this.cropX = this.displayImageX + (this.displayImageWidth - this.cropWidth) / 2
    this.cropY = this.displayImageY + (this.displayImageHeight - this.cropHeight) / 2
    this.clampCropFrame()
  }

  private rotateLeft(): void {
    this.rotation = (this.rotation + 270) % 360
    this.resetCropToDefault()
  }

  private rotateRight(): void {
    this.rotation = (this.rotation + 90) % 360
    this.resetCropToDefault()
  }

  private useFullImage(): void {
    this.updateDisplayImageFrame()
    this.cropX = this.displayImageX
    this.cropY = this.displayImageY
    this.cropWidth = this.displayImageWidth
    this.cropHeight = this.displayImageHeight
    this.clampCropFrame()
  }

  private rememberCropFrame(): void {
    this.cropStartX = this.cropX
    this.cropStartY = this.cropY
    this.cropStartWidth = this.cropWidth
    this.cropStartHeight = this.cropHeight
  }

  private moveCropFrame(dx: number, dy: number): void {
    this.cropX = this.cropStartX + dx
    this.cropY = this.cropStartY + dy
    this.clampCropFrame()
  }

  private resizeCropFrame(dx: number, dy: number): void {
    const minSize = this.getMinCropSize()
    this.cropWidth = Math.max(minSize, this.cropStartWidth + dx)
    this.cropHeight = Math.max(minSize, this.cropStartHeight + dy)
    this.clampCropFrame()
  }

  private resizeCropTop(dy: number): void {
    const minSize = this.getMinCropSize()
    const bottom = this.cropStartY + this.cropStartHeight
    const nextY = Math.max(this.displayImageY, Math.min(this.cropStartY + dy, bottom - minSize))
    this.cropY = nextY
    this.cropHeight = bottom - nextY
    this.clampCropFrame()
  }

  private resizeCropBottom(dy: number): void {
    const minSize = this.getMinCropSize()
    const maxHeight = this.displayImageY + this.displayImageHeight - this.cropStartY
    this.cropHeight = Math.max(minSize, Math.min(this.cropStartHeight + dy, maxHeight))
    this.cropY = this.cropStartY
    this.cropX = this.cropStartX
    this.cropWidth = this.cropStartWidth
    this.clampCropFrame()
  }

  private resizeCropLeft(dx: number): void {
    const minSize = this.getMinCropSize()
    const right = this.cropStartX + this.cropStartWidth
    const nextX = Math.max(this.displayImageX, Math.min(this.cropStartX + dx, right - minSize))
    this.cropX = nextX
    this.cropWidth = right - nextX
    this.clampCropFrame()
  }

  private resizeCropRight(dx: number): void {
    const minSize = this.getMinCropSize()
    const maxWidth = this.displayImageX + this.displayImageWidth - this.cropStartX
    this.cropWidth = Math.max(minSize, Math.min(this.cropStartWidth + dx, maxWidth))
    this.cropX = this.cropStartX
    this.cropY = this.cropStartY
    this.cropHeight = this.cropStartHeight
    this.clampCropFrame()
  }

  private clampCropFrame(): void {
    this.updateDisplayImageFrame()
    const minSize = this.getMinCropSize()
    this.cropWidth = Math.max(minSize, Math.min(this.cropWidth, this.displayImageWidth))
    this.cropHeight = Math.max(minSize, Math.min(this.cropHeight, this.displayImageHeight))
    this.cropX = Math.max(this.displayImageX, Math.min(this.cropX, this.displayImageX + this.displayImageWidth - this.cropWidth))
    this.cropY = Math.max(this.displayImageY, Math.min(this.cropY, this.displayImageY + this.displayImageHeight - this.cropHeight))
  }

  private updatePreviewArea(area: Area): void {
    const width = this.lengthToNumber(area.width)
    const height = this.lengthToNumber(area.height)
    if (width <= 1 || height <= 1) {
      return
    }
    const oldWidth = this.previewWidth
    const oldHeight = this.previewHeight
    this.previewWidth = width
    this.previewHeight = height
    this.updateDisplayImageFrame()
    if (oldWidth <= 1 || oldHeight <= 1) {
      this.resetCropToDefault()
      return
    }
    this.cropX = this.displayImageX + (this.cropX / oldWidth * width)
    this.cropY = this.displayImageY + (this.cropY / oldHeight * height)
    this.cropWidth = this.cropWidth / oldWidth * width
    this.cropHeight = this.cropHeight / oldHeight * height
    this.clampCropFrame()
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

  private async confirmCrop(): Promise<void> {
    if (this.isProcessing) {
      return
    }
    if (this.imagePath.length === 0) {
      ToastUtil.show('未找到待裁剪图片')
      return
    }
    this.isProcessing = true
    try {
      let pixelMap = await ImageUtil.loadFromFile(this.imagePath, { maxWidth: 2400, maxHeight: 2400 })
      if (pixelMap === null) {
        ToastUtil.show('图片读取失败')
        this.isProcessing = false
        return
      }
      if (this.rotation !== 0) {
        const rotated = await ImageUtil.rotate(pixelMap, this.rotation)
        if (rotated !== null) {
          pixelMap = rotated
        }
      }
      const info = await pixelMap.getImageInfo()
      const region = this.resolveCropRegion(info.size.width, info.size.height)
      const cropped = await ImageUtil.crop(pixelMap, region)
      if (cropped === null) {
        ToastUtil.show('裁剪失败')
        this.isProcessing = false
        return
      }
      await this.removeBrightBackground(cropped)
      const outputPath = `${this.context.cacheDir}/pdf_${this.mode}_scan_${Date.now()}.png`
      const saved = await ImageUtil.saveToFile(cropped, outputPath, { format: 'png', quality: 100 })
      if (!saved) {
        ToastUtil.show('保存裁剪结果失败')
        this.isProcessing = false
        return
      }
      const result = new PdfSignatureScanResultData()
      result.mode = this.mode
      result.imagePath = outputPath
      AppStorage.setOrCreate(PDF_SIGNATURE_SCAN_RESULT_STORAGE_KEY, JSON.stringify(result))
      AppStorage.setOrCreate(PDF_SIGNATURE_CROP_SOURCE_STORAGE_KEY, '')
      console.info(`[PdfSignatureCropPage] 扫描裁剪完成: mode=${this.mode}, path=${outputPath}, returnToScan=${this.returnToScanPage}`)
      router.back()
    } catch (err) {
      console.error(`[PdfSignatureCropPage] 确认裁剪失败: ${JSON.stringify(err)}`)
      ToastUtil.show('确认裁剪失败')
    }
    this.isProcessing = false
  }

  private resolveCropRegion(width: number, height: number): CropRegion {
    const region: CropRegion = {
      x: 0,
      y: 0,
      width: width,
      height: height
    }
    if (this.displayImageWidth <= 1 || this.displayImageHeight <= 1) {
      return region
    }

    const cropLeft = Math.max(this.displayImageX, this.cropX)
    const cropTop = Math.max(this.displayImageY, this.cropY)
    const cropRight = Math.min(this.displayImageX + this.displayImageWidth, this.cropX + this.cropWidth)
    const cropBottom = Math.min(this.displayImageY + this.displayImageHeight, this.cropY + this.cropHeight)
    const normalizedX = Math.max(0, (cropLeft - this.displayImageX) / Math.max(1, this.displayImageWidth))
    const normalizedY = Math.max(0, (cropTop - this.displayImageY) / Math.max(1, this.displayImageHeight))
    const normalizedW = Math.max(0.02, (cropRight - cropLeft) / Math.max(1, this.displayImageWidth))
    const normalizedH = Math.max(0.02, (cropBottom - cropTop) / Math.max(1, this.displayImageHeight))

    region.x = Math.max(0, Math.round(width * normalizedX))
    region.y = Math.max(0, Math.round(height * normalizedY))
    region.width = Math.min(width - region.x, Math.max(1, Math.round(width * normalizedW)))
    region.height = Math.min(height - region.y, Math.max(1, Math.round(height * normalizedH)))
    return region
  }

  private async removeBrightBackground(pixelMap: image.PixelMap): Promise<void> {
    try {
      const info = await pixelMap.getImageInfo()
      const width = info.size.width
      const height = info.size.height
      const pixels = new ArrayBuffer(width * height * 4)
      await pixelMap.readPixelsToBuffer(pixels)
      const view = new Uint8Array(pixels)
      for (let index = 0; index < view.length; index += 4) {
        const red = view[index]
        const green = view[index + 1]
        const blue = view[index + 2]
        const maxValue = Math.max(red, Math.max(green, blue))
        const minValue = Math.min(red, Math.min(green, blue))
        const chroma = maxValue - minValue
        const luma = (red * 299 + green * 587 + blue * 114) / 1000
        const isRedInk = red > 120 && red > green + 34 && red > blue + 34
        const isDarkInk = luma < 145
        const isLightBackground = luma > 214 && chroma < 70
        const isGrayBackground = luma > 172 && chroma < 30
        const isNearWhite = red > 188 && green > 188 && blue > 188
        if (!isRedInk && !isDarkInk && (isLightBackground || isGrayBackground || isNearWhite)) {
          view[index + 3] = 0
        }
      }
      await pixelMap.writeBufferToPixels(pixels)
    } catch (err) {
      console.warn(`[PdfSignatureCropPage] 白底透明化失败，保留原图: ${JSON.stringify(err)}`)
    }
  }

  @Builder
  ToolItem(icon: Resource, text: string, action: () => void) {
    Column() {
      Image(icon)
        .width(24)
        .height(24)
        .objectFit(ImageFit.Contain)
      Text(text)
        .fontSize(15)
        .fontColor(Color.White)
        .margin({ top: 6 })
    }
    .width(54)
    .height(62)
    .alignItems(HorizontalAlign.Center)
    .justifyContent(FlexAlign.Center)
    .onClick(action)
  }

  build() {
    Column() {
      Row() {
        Image($r('app.media.ic_signature_back_white'))
          .width(24)
          .height(24)
          .objectFit(ImageFit.Contain)
          .onClick(() => {
            router.back()
          })
        Text('识别范围')
          .fontSize(20)
          .fontWeight(FontWeight.Bold)
          .fontColor(Color.White)
          .layoutWeight(1)
          .margin({ left: 10 })
      }
      .height(82 + this.topSafeHeight)
      .padding({ top: this.topSafeHeight + 12, left: 24, right: 22 })
      .alignItems(VerticalAlign.Center)
      .backgroundColor('#000000')

      Stack() {
        Rect()
          .width('100%')
          .height('100%')
          .fill('#000000')

        Column() {
          Blank()
          Divider()
            .strokeWidth(1)
            .color('#25FFFFFF')
          Blank()
          Divider()
            .strokeWidth(1)
            .color('#25FFFFFF')
          Blank()
        }
        .width('100%')
        .height('100%')

        Row() {
          Blank()
          Divider()
            .vertical(true)
            .strokeWidth(1)
            .color('#25FFFFFF')
          Blank()
          Divider()
            .vertical(true)
            .strokeWidth(1)
            .color('#25FFFFFF')
          Blank()
        }
        .width('100%')
        .height('100%')

        if (this.imagePath.length > 0) {
          Image(this.getDisplayUri())
            .width(this.displayImageWidth)
            .height(this.displayImageHeight)
            .objectFit(ImageFit.Contain)
            .rotate({ angle: this.rotation })
            .opacity(0.88)
            .position({ x: this.displayImageX, y: this.displayImageY })
        }

        Rect()
          .width(this.cropWidth)
          .height(this.cropHeight)
          .fill('#18FFFFFF')
          .stroke('#1E63FF')
          .strokeWidth(1.5)
          .position({ x: this.cropX, y: this.cropY })
          .gesture(
            PanGesture()
              .onActionStart(() => {
                this.rememberCropFrame()
              })
              .onActionUpdate((event: GestureEvent) => {
                this.moveCropFrame(event.offsetX, event.offsetY)
              })
          )

        Rect()
          .width(26)
          .height(8)
          .fill('#FFFFFF')
          .stroke('#1E63FF')
          .strokeWidth(1.5)
          .borderRadius(4)
          .position({ x: this.cropX + this.cropWidth / 2 - 13, y: this.cropY - 4 })
          .gesture(
            PanGesture()
              .onActionStart(() => {
                this.rememberCropFrame()
              })
              .onActionUpdate((event: GestureEvent) => {
                this.resizeCropTop(event.offsetY)
              })
          )

        Rect()
          .width(26)
          .height(8)
          .fill('#FFFFFF')
          .stroke('#1E63FF')
          .strokeWidth(1.5)
          .borderRadius(4)
          .position({ x: this.cropX + this.cropWidth / 2 - 13, y: this.cropY + this.cropHeight - 4 })
          .gesture(
            PanGesture()
              .onActionStart(() => {
                this.rememberCropFrame()
              })
              .onActionUpdate((event: GestureEvent) => {
                this.resizeCropBottom(event.offsetY)
              })
          )

        Rect()
          .width(8)
          .height(26)
          .fill('#FFFFFF')
          .stroke('#1E63FF')
          .strokeWidth(1.5)
          .borderRadius(4)
          .position({ x: this.cropX - 4, y: this.cropY + this.cropHeight / 2 - 13 })
          .gesture(
            PanGesture()
              .onActionStart(() => {
                this.rememberCropFrame()
              })
              .onActionUpdate((event: GestureEvent) => {
                this.resizeCropLeft(event.offsetX)
              })
          )

        Rect()
          .width(8)
          .height(26)
          .fill('#FFFFFF')
          .stroke('#1E63FF')
          .strokeWidth(1.5)
          .borderRadius(4)
          .position({ x: this.cropX + this.cropWidth - 4, y: this.cropY + this.cropHeight / 2 - 13 })
          .gesture(
            PanGesture()
              .onActionStart(() => {
                this.rememberCropFrame()
              })
              .onActionUpdate((event: GestureEvent) => {
                this.resizeCropRight(event.offsetX)
              })
          )
      }
      .width('100%')
      .layoutWeight(1)
      .onAreaChange((_oldValue: Area, newValue: Area) => {
        this.updatePreviewArea(newValue)
      })

      Row() {
        Row() {
          this.ToolItem($r('app.media.ic_signature_crop_rotate_left'), '左转', () => {
            this.rotateLeft()
          })
          this.ToolItem($r('app.media.ic_signature_crop_rotate_right'), '右转', () => {
            this.rotateRight()
          })
          this.ToolItem($r('app.media.ic_signature_crop_full'), '全部', () => {
            this.useFullImage()
          })
        }
        .width(244)
        .justifyContent(FlexAlign.SpaceBetween)
        .alignItems(VerticalAlign.Center)

        Blank()
          .layoutWeight(1)

        Stack() {
          Rect()
            .width(112)
            .height(56)
            .fill('#1E63FF')
            .borderRadius(12)
          if (this.isProcessing) {
            Text('处理中')
              .fontSize(13)
              .fontColor(Color.White)
          } else {
            Image($r('app.media.ic_signature_confirm_white'))
              .width(30)
              .height(30)
              .objectFit(ImageFit.Contain)
          }
        }
        .width(112)
        .height(56)
        .onClick(() => {
          if (!this.isProcessing) {
            void this.confirmCrop()
          }
        })
      }
      .height(102 + this.bottomSafeHeight)
      .padding({ left: 28, right: 24, bottom: this.bottomSafeHeight + 16 })
      .backgroundColor('#000000')
      .alignItems(VerticalAlign.Center)
    }
    .width('100%')
    .height('100%')
    .backgroundColor('#000000')
  }
}
