import { router } from '@kit.ArkUI'
import { common } from '@kit.AbilityKit'
import { fileUri } from '@kit.CoreFileKit'
import { ImageUtil } from '../../utils/ImageUtil'
import { ToastUtil } from '../../common/components/ToastUtil'
import { FileHelper } from '../../common/storage/FileHelper'
import { ThumbnailResolver } from '../../services/ThumbnailResolver'
import { RouterPath } from '../../common/router/RouterPath'
import { shareHelper } from '../../services/ShareHelper'

@Entry
@Component
struct LongImagePreviewPage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @StorageProp('bottomSafeHeight') bottomSafeHeight: number = 0
  @State title: string = '合并长图.jpg'
  @State longImagePath: string = ''
  @State longImageUri: string = ''
  @State isMerging: boolean = true
  @State mergeMessage: string = '正在合并长图...'
  @State isSaving: boolean = false
  private pageImages: string[] = []

  aboutToAppear(): void {
    const context = getContext(this) as common.UIAbilityContext
    FileHelper.init(context)
    shareHelper.init(context)
    const params = router.getParams() as Record<string, Object>
    if (params) {
      this.title = (params['title'] as string) || this.title
      const pageImagesJson = (params['pageImagesJson'] as string) || ''
      this.pageImages = this.parsePageImages(pageImagesJson)
    }
    this.buildLongImage()
  }

  private parsePageImages(jsonText: string): string[] {
    if (!jsonText) {
      return []
    }
    try {
      const parsed = JSON.parse(jsonText) as string[]
      const result: string[] = []
      for (let i = 0; i < parsed.length; i++) {
        const item = parsed[i]
        if (item && item.length > 0) {
          result.push(item)
        }
      }
      return result
    } catch (err) {
      console.error(`[LongImagePreviewPage] 解析页面图片失败: ${JSON.stringify(err)}`)
      return []
    }
  }

  private async buildLongImage(): Promise<void> {
    if (this.pageImages.length === 0) {
      this.isMerging = false
      this.mergeMessage = '没有可合并的页面'
      ToastUtil.error('没有可合并的页面')
      return
    }

    this.isMerging = true
    this.mergeMessage = '正在合并长图...'
    try {
      const context = getContext(this) as common.UIAbilityContext
      const outputDir = `${context.cacheDir}/long_image_cache`
      await FileHelper.ensureDir(outputDir)
      const outputPath = `${outputDir}/${this.title}`
      const merged = await ImageUtil.mergeVerticalToFile(this.pageImages, outputPath, {
        maxWidth: 1440,
        maxHeight: 32000,
        quality: 92
      })
      if (!merged) {
        ToastUtil.error('合并长图失败')
        this.mergeMessage = '合并长图失败'
        return
      }
      this.longImagePath = outputPath
      this.longImageUri = ThumbnailResolver.toFileUri(outputPath)
      this.mergeMessage = ''
    } catch (err) {
      console.error(`[LongImagePreviewPage] 合并长图失败: ${JSON.stringify(err)}`)
      ToastUtil.error('合并长图失败')
      this.mergeMessage = '合并长图失败'
    } finally {
      this.isMerging = false
    }
  }

  private async saveToAlbum(): Promise<void> {
    if (!this.longImagePath || this.isSaving) {
      return
    }
    this.isSaving = true
    try {
      const result = await shareHelper.shareImage(this.longImagePath, this.title)
      if (!result.success) {
        ToastUtil.error(result.message || '打开保存面板失败')
      }
    } catch (err) {
      console.error(`[LongImagePreviewPage] 打开保存面板失败: ${JSON.stringify(err)}`)
      ToastUtil.error('打开保存面板失败')
    } finally {
      this.isSaving = false
    }
  }

  private openCrop(): void {
    if (!this.longImagePath) {
      return
    }
    router.pushUrl({
      url: RouterPath.IMAGE_EDITOR,
      params: {
        imagePath: this.longImagePath,
        displayImagePath: fileUri.getUriFromPath(this.longImagePath)
      }
    })
  }

  @Builder
  private buildHeader(): void {
    Row() {
      Row() {
        Image($r('app.media.ic_back'))
          .width(26)
          .height(26)
          .fillColor('#1F2329')
      }
      .width(56)
      .height(56)
      .justifyContent(FlexAlign.Center)
      .alignItems(VerticalAlign.Center)
      .onClick(() => router.back())

      Text(this.title)
        .fontSize(20)
        .fontWeight(FontWeight.Medium)
        .fontColor('#1F2329')
        .maxLines(1)
        .textOverflow({ overflow: TextOverflow.Ellipsis })
        .layoutWeight(1)
        .textAlign(TextAlign.Center)

      Blank()
        .width(56)
        .height(56)
    }
    .width('100%')
    .height(70)
    .padding({ left: 24, right: 24 })
    .margin({ top: this.topSafeHeight })
    .backgroundColor(Color.White)
  }

  @Builder
  private buildPreviewContent(): void {
    Stack({ alignContent: Alignment.Center }) {
      if (this.longImageUri) {
        Scroll() {
          Column() {
            Image(this.longImageUri)
              .width('100%')
              .objectFit(ImageFit.Contain)
              .backgroundColor(Color.White)
          }
          .width('100%')
          .backgroundColor(Color.White)
        }
        .width('100%')
        .height('100%')
        .scrollBar(BarState.Auto)
        .backgroundColor(Color.White)
      } else {
        Column() {
          LoadingProgress()
            .width(42)
            .height(42)
            .color('#3E49F4')
            .visibility(this.isMerging ? Visibility.Visible : Visibility.Hidden)
          Text(this.mergeMessage)
            .fontSize(15)
            .fontColor('#6B7280')
            .margin({ top: 16 })
        }
        .alignItems(HorizontalAlign.Center)
      }
    }
    .layoutWeight(1)
    .width('100%')
    .backgroundColor(Color.White)
  }

  @Builder
  private buildBottomBar(): void {
    Row() {
      Column() {
        Image($r('app.media.ic_crop'))
          .width(26)
          .height(26)
        Text('裁剪')
          .fontSize(16)
          .fontColor('#1F2329')
          .margin({ top: 4 })
      }
      .width(74)
      .height(64)
      .justifyContent(FlexAlign.Center)
      .alignItems(HorizontalAlign.Center)
      .enabled(!!this.longImagePath)
      .opacity(this.longImagePath ? 1 : 0.45)
      .onClick(() => this.openCrop())

      Button('保存相册')
        .width(188)
        .height(58)
        .borderRadius(14)
        .backgroundColor(this.longImagePath && !this.isSaving ? '#3E49F4' : '#AEB4C2')
        .fontColor(Color.White)
        .fontSize(20)
        .fontWeight(FontWeight.Medium)
        .enabled(!!this.longImagePath && !this.isSaving)
        .onClick(() => {
          void this.saveToAlbum()
        })
    }
    .width('100%')
    .height(96 + this.bottomSafeHeight)
    .padding({ left: 44, right: 36, bottom: this.bottomSafeHeight })
    .justifyContent(FlexAlign.SpaceBetween)
    .alignItems(VerticalAlign.Center)
    .backgroundColor(Color.White)
  }

  build() {
    Column() {
      this.buildHeader()
      this.buildPreviewContent()
      this.buildBottomBar()
    }
    .width('100%')
    .height('100%')
    .backgroundColor(Color.White)
  }
}
