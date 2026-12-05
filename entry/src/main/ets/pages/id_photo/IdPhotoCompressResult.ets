/**
 * 证件照压缩结果页
 * 对齐安卓端 IdPhotoCompressResultActivity
 * 显示压缩前后大小对比、预览、保存到相册或继续调整
 */
import { router, promptAction } from '@kit.ArkUI'
import { photoAccessHelper } from '@kit.MediaLibraryKit'
import { fileIo } from '@kit.CoreFileKit'

interface CompressResultParams {
  compressedFilePath: string
  originalSizeKb: number
  compressedSizeKb: number
  idPhotoId: number
}

@Entry
@Component
struct IdPhotoCompressResult {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @State compressedFilePath: string = ''
  @State originalSizeKb: number = 0
  @State compressedSizeKb: number = 0
  private idPhotoId: number = -1

  aboutToAppear(): void {
    const params = router.getParams() as CompressResultParams
    if (params) {
      this.compressedFilePath = params.compressedFilePath || ''
      this.originalSizeKb = params.originalSizeKb || 0
      this.compressedSizeKb = params.compressedSizeKb || 0
      this.idPhotoId = params.idPhotoId || -1
    }
  }

  build() {
    Column() {
      // 顶部标题栏
      this.TitleBar()

      // 可滚动内容
      Scroll() {
        Column() {
          this.PreviewCard()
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
    .padding({ top: this.topSafeHeight })
    .backgroundColor('#F7F7F7')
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

      Text('压缩成功')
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
      // 图片预览
      if (this.compressedFilePath) {
        Image('file://' + this.compressedFilePath)
          .width('100%')
          .height(420)
          .objectFit(ImageFit.Cover)
          .borderRadius(14)
          .backgroundColor(Color.White)
      }

      Text('当前文件大小')
        .fontSize(18)
        .fontWeight(FontWeight.Bold)
        .fontColor('#2B2F3A')
        .margin({ top: 16 })

      // 压缩前后大小对比（对齐安卓端 chip 样式）
      Row() {
        // 压缩前大小（灰色 chip）
        Text(this.originalSizeKb > 0 ? this.originalSizeKb.toFixed(1) : '--')
          .fontSize(16)
          .fontColor('#8A91A6')
          .height(36)
          .constraintSize({ minWidth: 80 })
          .textAlign(TextAlign.Center)
          .padding({ left: 20, right: 20 })
          .backgroundColor('#F2F3F5')
          .borderRadius(18)

        // 箭头
        Text('→')
          .fontSize(16)
          .fontColor('#8A91A6')
          .margin({ left: 12, right: 12 })

        // 压缩后大小（蓝色 chip）
        Text(this.compressedSizeKb > 0 ? this.compressedSizeKb.toFixed(1) : '--')
          .fontSize(16)
          .fontWeight(FontWeight.Bold)
          .fontColor('#1A3CA0')
          .height(36)
          .constraintSize({ minWidth: 80 })
          .textAlign(TextAlign.Center)
          .padding({ left: 20, right: 20 })
          .backgroundColor('#E8EEFF')
          .borderRadius(18)

        // 单位
        Text('kb')
          .fontSize(16)
          .fontColor('#2B2F3A')
          .margin({ left: 8 })
      }
      .margin({ top: 12 })
      .justifyContent(FlexAlign.Center)
    }
    .width('100%')
    .backgroundColor(Color.White)
    .borderRadius(12)
    .padding(16)
    .alignItems(HorizontalAlign.Center)
  }

  @Builder
  BottomBar() {
    Row() {
      // 继续调整按钮（蓝色描边）
      Text('继续调整')
        .fontSize(16)
        .fontWeight(FontWeight.Bold)
        .fontColor('#1A3CA0')
        .height(52)
        .textAlign(TextAlign.Center)
        .layoutWeight(1)
        .border({ width: 2, color: '#1A3CA0', radius: 26 })
        .margin({ right: 8 })
        .onClick(() => router.back())

      // 保存到相册按钮（蓝色填充）
      Text('保存到相册')
        .fontSize(16)
        .fontWeight(FontWeight.Bold)
        .fontColor(Color.White)
        .height(52)
        .textAlign(TextAlign.Center)
        .layoutWeight(1)
        .backgroundColor('#1A3CA0')
        .borderRadius(26)
        .margin({ left: 8 })
        .onClick(() => this.saveToAlbum())
    }
    .width('100%')
    .padding({ left: 20, right: 20, top: 16, bottom: 32 })
    .backgroundColor(Color.White)
  }

  // ===== 业务逻辑 =====

  private async saveToAlbum(): Promise<void> {
    if (!this.compressedFilePath) {
      promptAction.showToast({ message: '文件不存在' })
      return
    }

    try {
      const context = getContext(this)
      const helper = photoAccessHelper.getPhotoAccessHelper(context)
      const uri = await helper.createAsset(photoAccessHelper.PhotoType.IMAGE, 'jpg')
      const destFile = fileIo.openSync(uri, fileIo.OpenMode.WRITE_ONLY)
      const srcFile = fileIo.openSync(this.compressedFilePath, fileIo.OpenMode.READ_ONLY)
      const stat = fileIo.statSync(this.compressedFilePath)
      const buffer = new ArrayBuffer(stat.size)
      fileIo.readSync(srcFile.fd, buffer)
      fileIo.writeSync(destFile.fd, buffer)
      fileIo.closeSync(srcFile)
      fileIo.closeSync(destFile)

      promptAction.showToast({ message: '已保存到相册' })
    } catch (err) {
      console.error(`[CompressResult] saveToAlbum failed: ${JSON.stringify(err)}`)
      promptAction.showToast({ message: '保存失败' })
    }
  }
}
