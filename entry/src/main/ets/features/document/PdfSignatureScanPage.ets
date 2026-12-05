import { common } from '@kit.AbilityKit'
import { camera } from '@kit.CameraKit'
import { fileIo as fs, fileUri } from '@kit.CoreFileKit'
import { image } from '@kit.ImageKit'
import { photoAccessHelper } from '@kit.MediaLibraryKit'
import { router } from '@kit.ArkUI'
import { PermissionManager } from '../../common/permission/PermissionManager'
import { ToastUtil } from '../../common/components/ToastUtil'
import { RouterPath } from '../../common/router/RouterPath'
import {
  PdfSignatureCropSourceData,
  PDF_SIGNATURE_CROP_SOURCE_STORAGE_KEY,
  PDF_SIGNATURE_SCAN_RESULT_STORAGE_KEY
} from './PdfEditModels'

class PdfSignatureScanParams {
  mode?: string = undefined
}

@Entry
@Component
struct PdfSignatureScanPage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @StorageProp('bottomSafeHeight') bottomSafeHeight: number = 0
  @State private mode: string = 'signature'
  @State private flashOn: boolean = false
  @State private captureFlashOn: boolean = false
  @State private statusText: string = '等待扫描'
  @State private hasPermission: boolean = false
  @State private cameraReady: boolean = false
  @State private isCapturing: boolean = false

  private context: common.UIAbilityContext = getContext(this) as common.UIAbilityContext
  private cameraManager: camera.CameraManager | null = null
  private cameraInput: camera.CameraInput | null = null
  private previewOutput: camera.PreviewOutput | null = null
  private photoOutput: camera.PhotoOutput | null = null
  private session: camera.PhotoSession | null = null
  private surfaceId: string = ''
  private photoListenerBound: boolean = false
  private xComponentController: XComponentController = new XComponentController()

  async aboutToAppear(): Promise<void> {
    const params = router.getParams() as PdfSignatureScanParams
    this.mode = params && params.mode === 'stamp' ? 'stamp' : 'signature'
    this.statusText = this.getPromptText()
    this.hasPermission = await PermissionManager.requestCameraPermission(this.context)
    if (!this.hasPermission) {
      this.statusText = '未获得相机权限'
      ToastUtil.show('请先授权相机权限')
      return
    }
    if (this.surfaceId.length > 0) {
      await this.initCamera()
    }
  }

  async aboutToDisappear(): Promise<void> {
    await this.releaseCamera()
  }

  onPageShow(): void {
    const resultText = AppStorage.get<string>(PDF_SIGNATURE_SCAN_RESULT_STORAGE_KEY)
    if (resultText && resultText.length > 0) {
      router.back()
    }
  }

  private getPromptText(): string {
    return this.mode === 'stamp' ? '对准签名/印章扫描提取' : '对准签名/印章扫描提取'
  }

  private getScanFrameWidth(): number {
    return this.mode === 'stamp' ? 150 : 280
  }

  private getScanFrameHeight(): number {
    return this.mode === 'stamp' ? 150 : 170
  }

  private selectBestProfile(profiles: camera.Profile[], preferPreview: boolean): camera.Profile {
    let bestProfile = profiles[0]
    let bestScore = 999999999
    const targetLong = preferPreview ? 1280 : 2400
    const targetShort = preferPreview ? 720 : 1600
    for (let index = 0; index < profiles.length; index++) {
      const profile = profiles[index]
      const width = profile.size.width
      const height = profile.size.height
      const longSide = Math.max(width, height)
      const shortSide = Math.min(width, height)
      const ratio = longSide / Math.max(1, shortSide)
      const ratioPenalty = Math.floor(Math.abs(ratio - 16 / 9) * 100000)
      const sizePenalty = Math.abs(longSide - targetLong) + Math.abs(shortSide - targetShort)
      const score = ratioPenalty + sizePenalty
      if (score < bestScore) {
        bestScore = score
        bestProfile = profile
      }
    }
    return bestProfile
  }

  private async initCamera(): Promise<void> {
    if (this.cameraReady || this.surfaceId.length === 0 || !this.hasPermission) {
      return
    }
    try {
      this.statusText = '正在打开相机...'
      this.cameraManager = camera.getCameraManager(this.context)
      const cameras = this.cameraManager.getSupportedCameras()
      if (cameras.length === 0) {
        this.statusText = '未找到可用相机'
        ToastUtil.show('未找到可用相机')
        return
      }
      const targetCamera = cameras.find((item: camera.CameraDevice) =>
        item.cameraPosition === camera.CameraPosition.CAMERA_POSITION_BACK
      ) || cameras[0]
      const outputCapability = this.cameraManager.getSupportedOutputCapability(targetCamera, camera.SceneMode.NORMAL_PHOTO)
      const previewProfile = this.selectBestProfile(outputCapability.previewProfiles, true)
      const photoProfile = this.selectBestProfile(outputCapability.photoProfiles, false)

      this.cameraInput = this.cameraManager.createCameraInput(targetCamera)
      await this.cameraInput.open()
      this.previewOutput = this.cameraManager.createPreviewOutput(previewProfile, this.surfaceId)
      this.photoOutput = this.cameraManager.createPhotoOutput(photoProfile)
      this.bindPhotoListener()

      this.session = this.cameraManager.createSession(camera.SceneMode.NORMAL_PHOTO) as camera.PhotoSession
      this.session.beginConfig()
      this.session.addInput(this.cameraInput)
      this.session.addOutput(this.previewOutput)
      this.session.addOutput(this.photoOutput)
      await this.session.commitConfig()
      try {
        if (this.session.isFocusModeSupported(camera.FocusMode.FOCUS_MODE_CONTINUOUS_AUTO)) {
          this.session.setFocusMode(camera.FocusMode.FOCUS_MODE_CONTINUOUS_AUTO)
        }
      } catch (focusErr) {
        console.warn(`[PdfSignatureScanPage] 设置连续对焦失败: ${JSON.stringify(focusErr)}` )
      }
      await this.session.start()
      this.cameraReady = true
      this.statusText = this.getPromptText()
      console.info(`[PdfSignatureScanPage] 相机已启动: preview=${previewProfile.size.width}x${previewProfile.size.height}, photo=${photoProfile.size.width}x${photoProfile.size.height}` )
    } catch (err) {
      console.error(`[PdfSignatureScanPage] 相机初始化失败: ${JSON.stringify(err)}` )
      this.statusText = '相机初始化失败'
      ToastUtil.show('相机初始化失败')
      await this.releaseCamera()
    }
  }

  private bindPhotoListener(): void {
    if (!this.photoOutput || this.photoListenerBound) {
      return
    }
    this.photoListenerBound = true
    this.photoOutput.on('photoAvailable', async (err, photo) => {
      if (err) {
        console.error(`[PdfSignatureScanPage] 拍照失败: ${JSON.stringify(err)}` )
        this.isCapturing = false
        ToastUtil.show('拍照失败')
        return
      }
      try {
        const mainImage = photo.main
        const component = await mainImage.getComponent(image.ComponentType.JPEG)
        const outputPath = `${this.context.cacheDir}/pdf_signature_capture_${Date.now()}.jpg`
        const file = fs.openSync(outputPath, fs.OpenMode.CREATE | fs.OpenMode.WRITE_ONLY | fs.OpenMode.TRUNC)
        fs.writeSync(file.fd, component.byteBuffer)
        fs.closeSync(file)
        console.info(`[PdfSignatureScanPage] 拍照完成: ${outputPath}` )
        this.openCropPage(outputPath, true)
      } catch (processErr) {
        console.error(`[PdfSignatureScanPage] 照片处理失败: ${JSON.stringify(processErr)}` )
        ToastUtil.show('照片处理失败')
      } finally {
        this.isCapturing = false
        if (this.captureFlashOn && !this.flashOn) {
          this.setFlashModeEnabled(false)
        }
        try {
          await photo.release()
        } catch (releaseErr) {
          console.warn(`[PdfSignatureScanPage] 释放照片失败: ${JSON.stringify(releaseErr)}` )
        }
      }
    })
  }

  private async releaseCamera(): Promise<void> {
    try {
      if (this.session) {
        await this.session.stop()
        await this.session.release()
        this.session = null
      }
      if (this.cameraInput) {
        await this.cameraInput.close()
        this.cameraInput = null
      }
      if (this.previewOutput) {
        await this.previewOutput.release()
        this.previewOutput = null
      }
      if (this.photoOutput) {
        await this.photoOutput.release()
        this.photoOutput = null
      }
    } catch (err) {
      console.error(`[PdfSignatureScanPage] 释放相机失败: ${JSON.stringify(err)}` )
    }
    this.cameraReady = false
    this.photoListenerBound = false
  }

  private setFlashModeEnabled(enabled: boolean): void {
    try {
      if (this.session) {
        if (enabled && this.session.isFlashModeSupported(camera.FlashMode.FLASH_MODE_OPEN)) {
          this.session.setFlashMode(camera.FlashMode.FLASH_MODE_OPEN)
        } else if (!enabled && this.session.isFlashModeSupported(camera.FlashMode.FLASH_MODE_CLOSE)) {
          this.session.setFlashMode(camera.FlashMode.FLASH_MODE_CLOSE)
        }
      }
    } catch (err) {
      console.warn(`[PdfSignatureScanPage] 闪光灯切换失败: ${JSON.stringify(err)}` )
    }
  }

  private toggleFlash(): void {
    this.flashOn = !this.flashOn
    this.setFlashModeEnabled(this.flashOn)
    this.statusText = this.flashOn ? '闪光灯已开启' : '闪光灯已关闭'
  }

  private toggleCaptureFlash(): void {
    this.captureFlashOn = !this.captureFlashOn
    this.statusText = this.captureFlashOn ? '拍照闪光已开启' : '拍照闪光已关闭'
  }

  private async openAlbum(): Promise<void> {
    const imagePath = await this.pickImageToCache()
    if (imagePath.length === 0) {
      return
    }
    this.openCropPage(imagePath, true)
  }

  private async captureCurrentFrame(): Promise<void> {
    if (!this.photoOutput || !this.session || !this.cameraReady) {
      ToastUtil.show('相机未准备好，请稍后重试')
      return
    }
    if (this.isCapturing) {
      return
    }
    this.isCapturing = true
    this.statusText = '正在拍摄...'
    try {
      if (this.captureFlashOn && !this.flashOn) {
        this.setFlashModeEnabled(true)
      }
      await this.photoOutput.capture({
        quality: camera.QualityLevel.QUALITY_LEVEL_HIGH,
        rotation: camera.ImageRotation.ROTATION_0
      })
    } catch (err) {
      console.error(`[PdfSignatureScanPage] 发起拍照失败: ${JSON.stringify(err)}` )
      this.isCapturing = false
      if (this.captureFlashOn && !this.flashOn) {
        this.setFlashModeEnabled(false)
      }
      ToastUtil.show('拍照失败')
    }
  }

  private openCropPage(imagePath: string, returnToScanPage: boolean): void {
    const source = new PdfSignatureCropSourceData()
    source.mode = this.mode
    source.imagePath = imagePath
    source.returnToScanPage = returnToScanPage
    AppStorage.setOrCreate(PDF_SIGNATURE_CROP_SOURCE_STORAGE_KEY, JSON.stringify(source))
    router.pushUrl({
      url: RouterPath.PDF_SIGNATURE_CROP,
      params: {
        mode: source.mode,
        imagePath: source.imagePath,
        returnToScanPage: returnToScanPage ? 'true' : 'false'
      }
    })
  }

  private async pickImageToCache(): Promise<string> {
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
        fileName = `pdf_scan_${Date.now()}.png`
      }
      const imagePath = `${this.context.cacheDir}/pdf_scan_source_${Date.now()}_${fileName}`
      try {
        fs.closeSync(sourceFile)
      } catch (closeErr) {
        console.warn(`[PdfSignatureScanPage] 关闭相册源文件失败: ${JSON.stringify(closeErr)}` )
      }

      const destUri = fileUri.getUriFromPath(imagePath)
      await fs.copy(sourceUri, destUri)
      return imagePath
    } catch (err) {
      console.error(`[PdfSignatureScanPage] 选择相册图片失败: ${JSON.stringify(err)}` )
      ToastUtil.show('选择相册图片失败')
      return ''
    }
  }

  build() {
    Column() {
      Row() {
        Image($r('app.media.ic_close'))
          .width(18)
          .height(18)
          .objectFit(ImageFit.Contain)
          .fillColor(Color.White)
          .onClick(() => {
            router.back()
          })

        Text('扫描兔')
          .fontSize(20)
          .fontWeight(FontWeight.Bold)
          .fontColor(Color.White)
          .layoutWeight(1)
          .margin({ left: 12 })

        Image(this.flashOn ? $r('app.media.ic_flash_on') : $r('app.media.ic_flash_off'))
          .width(22)
          .height(22)
          .objectFit(ImageFit.Contain)
          .fillColor(Color.White)
          .margin({ right: 18 })
          .onClick(() => {
            this.toggleFlash()
          })

        Image(this.captureFlashOn ? $r('app.media.ic_flash_on') : $r('app.media.ic_flash_off'))
          .width(22)
          .height(22)
          .objectFit(ImageFit.Contain)
          .fillColor(Color.White)
          .opacity(this.captureFlashOn ? 1 : 0.72)
          .onClick(() => {
            this.toggleCaptureFlash()
          })
      }
      .height(82 + this.topSafeHeight)
      .padding({ top: this.topSafeHeight + 12, left: 22, right: 22 })
      .alignItems(VerticalAlign.Center)
      .backgroundColor('#000000')

      Stack() {
        XComponent({
          id: 'pdfSignatureScanPreview',
          type: XComponentType.SURFACE,
          controller: this.xComponentController
        })
          .width('100%')
          .height('100%')
          .onLoad(async () => {
            this.surfaceId = this.xComponentController.getXComponentSurfaceId()
            await this.initCamera()
          })

        Rect()
          .width('100%')
          .height('100%')
          .fill('#33000000')

        Column() {
          Blank()
          Divider()
            .strokeWidth(1)
            .color('#55FFFFFF')
          Blank()
          Divider()
            .strokeWidth(1)
            .color('#55FFFFFF')
          Blank()
        }
        .width('100%')
        .height('100%')

        Row() {
          Blank()
          Divider()
            .vertical(true)
            .strokeWidth(1)
            .color('#55FFFFFF')
          Blank()
          Divider()
            .vertical(true)
            .strokeWidth(1)
            .color('#55FFFFFF')
          Blank()
        }
        .width('100%')
        .height('100%')

        Rect()
          .width(this.getScanFrameWidth())
          .height(this.getScanFrameHeight())
          .fill('#18FFFFFF')
          .stroke('#FFFFFF')
          .strokeWidth(2)
          .strokeDashArray([8, 8])
          .borderRadius(8)

        Text(this.getPromptText())
          .fontSize(14)
          .fontColor(Color.White)
          .position({ x: 0, y: '78%' })
          .width('100%')
          .textAlign(TextAlign.Center)
      }
      .width('100%')
      .layoutWeight(1)

      Stack() {
        Stack() {
          Circle()
            .width(68)
            .height(68)
            .fill(Color.Transparent)
            .stroke(Color.White)
            .strokeWidth(4)
          Circle()
            .width(50)
            .height(50)
            .fill(this.isCapturing ? '#E5E7EB' : Color.White)
        }
        .align(Alignment.Center)
        .onClick(() => {
          void this.captureCurrentFrame()
        })

        Column() {
          Image($r('app.media.ic_album'))
            .width(24)
            .height(24)
            .objectFit(ImageFit.Contain)
            .fillColor(Color.White)
          Text('相册导入')
            .fontSize(13)
            .fontColor(Color.White)
            .margin({ top: 6 })
        }
        .position({ x: '73%', y: 38 })
        .alignItems(HorizontalAlign.Center)
        .onClick(() => {
          void this.openAlbum()
        })
      }
      .height(148 + this.bottomSafeHeight)
      .width('100%')
      .padding({ bottom: this.bottomSafeHeight })
      .backgroundColor('#000000')
    }
    .width('100%')
    .height('100%')
    .backgroundColor('#000000')
  }
}
