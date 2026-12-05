import { common } from '@kit.AbilityKit'
import { router } from '@kit.ArkUI'
import { BusinessError } from '@kit.BasicServicesKit'
import { camera } from '@kit.CameraKit'
import { image } from '@kit.ImageKit'
import { PermissionManager } from '../../common/permission/PermissionManager'
import { DetectQuad, DocumentDetectScene, DocumentDetectState, documentDetectService } from './DocumentDetectService'
import { PreviewCoordinateMapper, PreviewViewport } from './PreviewCoordinateMapper'

class EdgeFrameBuffer {
  buffer: ArrayBuffer
  width: number
  height: number
  componentText: string

  constructor(buffer: ArrayBuffer, width: number, height: number, componentText: string) {
    this.buffer = buffer
    this.width = width
    this.height = height
    this.componentText = componentText
  }
}

const EDGE_CAMERA_TEST_LOG_VERSION: string = 'edge-test-log-v20260427-1248'

@Component
struct PrimitiveEdgeLineComponent {
  @Prop startX: number = 0
  @Prop startY: number = 0
  @Prop endX: number = 0
  @Prop endY: number = 0
  @Prop lineColor: string = '#FFD54A'

  private getLineLength(): number {
    const dx = this.endX - this.startX
    const dy = this.endY - this.startY
    return Math.sqrt(dx * dx + dy * dy)
  }

  private getLineAngle(): number {
    const dx = this.endX - this.startX
    const dy = this.endY - this.startY
    return Math.atan2(dy, dx) * 180 / Math.PI
  }

  build() {
    Row()
      .width(this.getLineLength())
      .height(4)
      .backgroundColor(this.lineColor)
      .borderRadius(2)
      .position({
        x: (this.startX + this.endX) / 2 - this.getLineLength() / 2,
        y: (this.startY + this.endY) / 2 - 2
      })
      .rotate({ angle: this.getLineAngle() })
  }
}

@Component
struct PrimitiveCornerPointComponent {
  @Prop x: number = 0
  @Prop y: number = 0
  @Prop pointColor: string = '#FFD54A'

  build() {
    Circle()
      .width(12)
      .height(12)
      .fill(this.pointColor)
      .position({ x: this.x - 6, y: this.y - 6 })
  }
}

@Component
struct PrimitiveDetectOverlayComponent {
  @Prop visible: boolean = false
  @Prop lineColor: string = '#FFD54A'
  @Prop ltX: number = 0
  @Prop ltY: number = 0
  @Prop rtX: number = 0
  @Prop rtY: number = 0
  @Prop rbX: number = 0
  @Prop rbY: number = 0
  @Prop lbX: number = 0
  @Prop lbY: number = 0

  build() {
    Stack() {
      if (this.visible) {
        PrimitiveEdgeLineComponent({
          startX: this.ltX,
          startY: this.ltY,
          endX: this.rtX,
          endY: this.rtY,
          lineColor: this.lineColor
        })
        PrimitiveEdgeLineComponent({
          startX: this.rtX,
          startY: this.rtY,
          endX: this.rbX,
          endY: this.rbY,
          lineColor: this.lineColor
        })
        PrimitiveEdgeLineComponent({
          startX: this.rbX,
          startY: this.rbY,
          endX: this.lbX,
          endY: this.lbY,
          lineColor: this.lineColor
        })
        PrimitiveEdgeLineComponent({
          startX: this.lbX,
          startY: this.lbY,
          endX: this.ltX,
          endY: this.ltY,
          lineColor: this.lineColor
        })
        PrimitiveCornerPointComponent({ x: this.ltX, y: this.ltY, pointColor: this.lineColor })
        PrimitiveCornerPointComponent({ x: this.rtX, y: this.rtY, pointColor: this.lineColor })
        PrimitiveCornerPointComponent({ x: this.rbX, y: this.rbY, pointColor: this.lineColor })
        PrimitiveCornerPointComponent({ x: this.lbX, y: this.lbY, pointColor: this.lineColor })
      }
    }
    .width('100%')
    .height('100%')
    .hitTestBehavior(HitTestMode.None)
  }
}

@Component
struct RealtimeProbePanelComponent {
  @Prop arrivalCount: number = 0
  @Prop frameCount: number = 0
  @Prop skippedCount: number = 0
  @Prop edgeCount: number = -1
  @Prop lastQuadText: string = '-'
  @Prop lastArrivalText: string = '-'
  @Prop lastProcessText: string = '-'
  @Prop lastEdgeText: string = '-'
  @Prop overlayText: string = '-'
  @Prop nativeDebugText: string = '-'
  @Prop quadChangeText: string = '-'

  build() {
    Column() {
      Text(`到帧 ${this.arrivalCount}  处理 ${this.frameCount}  跳过 ${this.skippedCount}`)
        .fontSize(13)
        .fontColor('#FFFFFF')
        .maxLines(1)
      Text(`边缘数 ${this.edgeCount}  ${this.lastQuadText}`)
        .fontSize(13)
        .fontColor(this.edgeCount > 0 ? '#32D46B' : '#FFD54A')
        .maxLines(1)
      Text(`到帧 ${this.lastArrivalText}`)
        .fontSize(10)
        .fontColor('#B8C1CC')
        .maxLines(1)
      Text(`处理 ${this.lastProcessText}`)
        .fontSize(10)
        .fontColor('#B8C1CC')
        .maxLines(1)
      Text(`边缘 ${this.lastEdgeText}`)
        .fontSize(10)
        .fontColor('#B8C1CC')
        .maxLines(1)
      Text(`选框 ${this.overlayText}`)
        .fontSize(10)
        .fontColor('#B8C1CC')
        .maxLines(1)
      Text(`Native ${this.nativeDebugText}`)
        .fontSize(10)
        .fontColor('#B8C1CC')
        .maxLines(1)
      Text(`坐标 ${this.quadChangeText}`)
        .fontSize(10)
        .fontColor('#B8C1CC')
        .maxLines(1)
    }
    .padding(8)
    .width('72%')
    .backgroundColor('#DD000000')
    .borderRadius(10)
    .position({ x: '14%', y: 64 })
  }
}

@Entry
@Component
struct EdgeCameraTestPage {
  @State hasPermission: boolean = false
  @State cameraReady: boolean = false
  @State receiverReady: boolean = false
  @State detectionRunning: boolean = false
  @State frameCount: number = 0
  @State hitCount: number = 0
  @State missCount: number = 0
  @State errorCount: number = 0
  @State skippedCount: number = 0
  @State fps: number = 0
  @State lastCostMs: number = 0
  @State avgCostMs: number = 0
  @State maxCostMs: number = 0
  @State sourceWidth: number = 0
  @State sourceHeight: number = 0
  @State previewProfileText: string = '-'
  @State detectionProfileText: string = '-'
  @State receiverFormatText: string = '-'
  @State frameComponentText: string = '-'
  @State logVersionText: string = EDGE_CAMERA_TEST_LOG_VERSION
  @State openCvEnabledText: string = '-'
  @State edgeCount: number = -1
  @State arrivalCount: number = 0
  @State lastArrivalText: string = '-'
  @State lastProcessText: string = '-'
  @State lastEdgeText: string = '-'
  @State lastQuadText: string = '-'
  @State overlayText: string = '-'
  @State nativeDebugText: string = '-'
  @State quadChangeText: string = '-'
  @State detectState: DocumentDetectState = DocumentDetectState.IDLE
  @State stable: boolean = false
  @State rawQuad: DetectQuad | null = null
  @State previewQuad: DetectQuad | null = null
  @State statusText: string = '等待相机初始化'
  @State lastError: string = ''
  @State currentScene: DocumentDetectScene = DocumentDetectScene.PPT
  @State previewAreaWidth: number = 0
  @State previewAreaHeight: number = 0
  @State previewSurfaceOffsetX: number = 0
  @State previewSurfaceOffsetY: number = 0
  @State previewSurfaceWidth: number = 0
  @State previewSurfaceHeight: number = 0
  @State overlayVisible: boolean = false
  @State overlayLtX: number = 0
  @State overlayLtY: number = 0
  @State overlayRtX: number = 0
  @State overlayRtY: number = 0
  @State overlayRbX: number = 0
  @State overlayRbY: number = 0
  @State overlayLbX: number = 0
  @State overlayLbY: number = 0

  private context: common.UIAbilityContext | null = null
  private cameraManager: camera.CameraManager | null = null
  private cameraInput: camera.CameraInput | null = null
  private previewOutput: camera.PreviewOutput | null = null
  private detectionPreviewOutput: camera.PreviewOutput | null = null
  private session: camera.PhotoSession | null = null
  private detectionImageReceiver: image.ImageReceiver | null = null
  private detectionFrameCallback: ((err: BusinessError) => void) | null = null
  private surfaceId: string = ''
  private xComponentController: XComponentController = new XComponentController()
  private isFrameProcessing: boolean = false
  private isDrainingFrame: boolean = false
  private lastFrameAt: number = 0
  private totalCostMs: number = 0
  private initStarted: boolean = false
  private yuvFailLogCount: number = 0
  private jpegFailLogCount: number = 0
  private frameFormatLogCount: number = 0
  private frameTraceLogCount: number = 0
  private drainLogCount: number = 0
  private edgeProbeLogCount: number = 0
  private overlayLogCount: number = 0
  private lastQuadSignature: string = '-'

  async aboutToAppear(): Promise<void> {
    console.info(`[EdgeCameraTest][版本] ${EDGE_CAMERA_TEST_LOG_VERSION}`)
    this.context = getContext(this) as common.UIAbilityContext
    this.hasPermission = await PermissionManager.requestCameraPermission(this.context)
    if (!this.hasPermission) {
      this.statusText = '相机权限未授权'
      return
    }
    this.startDetectService(this.currentScene)
    this.openCvEnabledText = documentDetectService.isOpenCvEnabled() ? '已启用' : '未启用'
    await this.initCamera()
  }

  async aboutToDisappear(): Promise<void> {
    documentDetectService.stop()
    this.detectionRunning = false
    await this.releaseCamera()
  }

  private startDetectService(scene: DocumentDetectScene): void {
    this.currentScene = scene
    documentDetectService.start(scene)
    this.detectionRunning = true
    this.detectState = documentDetectService.getState()
    this.statusText = `实时检测中：${this.getSceneName()}`
    this.resetStats()
  }

  private stopDetectService(): void {
    documentDetectService.stop()
    this.detectionRunning = false
    this.detectState = DocumentDetectState.IDLE
    this.stable = false
    this.rawQuad = null
    this.previewQuad = null
    this.statusText = '检测已暂停'
  }

  private async initCamera(): Promise<void> {
    if (this.initStarted || this.cameraReady) {
      return
    }
    if (!this.context) {
      this.statusText = '等待页面上下文'
      console.info('[EdgeCameraTest] 初始化等待: context=false')
      return
    }
    if (!this.hasPermission) {
      this.statusText = '等待相机权限'
      console.info('[EdgeCameraTest] 初始化等待: permission=false')
      return
    }
    if (this.surfaceId.length === 0) {
      this.statusText = '等待预览Surface'
      console.info('[EdgeCameraTest] 初始化等待: surface=false')
      return
    }
    this.initStarted = true
    this.statusText = '正在初始化相机'
    const initStartAt = Date.now()
    console.info(`[EdgeCameraTest][相机初始化] start surface=${this.surfaceId}`)

    try {
      this.cameraManager = camera.getCameraManager(this.context)
      const cameras = this.cameraManager.getSupportedCameras()
      if (cameras.length === 0) {
        this.statusText = '没有可用相机'
        return
      }

      const outputCapability = this.cameraManager.getSupportedOutputCapability(cameras[0], camera.SceneMode.NORMAL_PHOTO)
      const previewProfile = this.selectBestProfile(outputCapability.previewProfiles, true)
      const detectionProfile = this.selectDetectionProfile(outputCapability.previewProfiles, previewProfile)
      this.previewProfileText = `${previewProfile.size.width}x${previewProfile.size.height}`
      this.detectionProfileText = `${detectionProfile.size.width}x${detectionProfile.size.height}`
      console.info(`[EdgeCameraTest][相机初始化] profiles preview=${this.previewProfileText}, detection=${this.detectionProfileText}, cost=${Date.now() - initStartAt}ms`)
      this.adjustSurfaceToProfile(previewProfile)

      this.cameraInput = this.cameraManager.createCameraInput(cameras[0])
      await this.cameraInput.open()
      console.info(`[EdgeCameraTest][相机初始化] inputOpen cost=${Date.now() - initStartAt}ms`)
      this.previewOutput = this.cameraManager.createPreviewOutput(previewProfile, this.surfaceId)
      this.detectionPreviewOutput = await this.createDetectionPreviewOutput(detectionProfile)
      console.info(`[EdgeCameraTest][相机初始化] outputsCreated receiverReadyCandidate=${this.detectionPreviewOutput !== null}, cost=${Date.now() - initStartAt}ms`)

      this.session = this.cameraManager.createSession(camera.SceneMode.NORMAL_PHOTO) as camera.PhotoSession
      this.session.beginConfig()
      this.session.addInput(this.cameraInput)
      this.session.addOutput(this.previewOutput)
      if (this.detectionPreviewOutput && this.session.canAddOutput(this.detectionPreviewOutput)) {
        this.session.addOutput(this.detectionPreviewOutput)
        this.receiverReady = true
      } else {
        this.receiverReady = false
        await this.releaseDetectionReceiver()
      }
      await this.session.commitConfig()
      console.info(`[EdgeCameraTest][相机初始化] commitDone receiverReady=${this.receiverReady}, cost=${Date.now() - initStartAt}ms`)
      await this.session.start()
      this.cameraReady = true
      this.statusText = this.receiverReady ? '相机已启动，检测帧已接入' : '相机已启动，但检测输出未接入'
      console.info(`[EdgeCameraTest][相机初始化] startDone cameraReady=${this.cameraReady}, receiverReady=${this.receiverReady}, total=${Date.now() - initStartAt}ms`)
    } catch (err) {
      this.initStarted = false
      this.errorCount += 1
      this.lastError = JSON.stringify(err)
      this.statusText = '相机初始化失败'
      console.warn(`[EdgeCameraTest] 相机初始化失败: ${this.lastError}`)
    }
  }

  private selectBestProfile(profiles: camera.Profile[], matchAspectRatio: boolean): camera.Profile {
    if (profiles.length <= 1) {
      return profiles[0]
    }

    const targetRatio = 16 / 9
    let bestProfile = profiles[0]
    let bestScore = -1

    for (const profile of profiles) {
      const width = profile.size.width
      const height = profile.size.height
      const resolution = width * height
      let score = resolution
      if (matchAspectRatio) {
        const ratio = Math.max(width, height) / Math.max(1, Math.min(width, height))
        const ratioDiff = Math.abs(ratio - targetRatio)
        if (ratioDiff < 0.15) {
          score += 100000000
        }
      }
      if (score > bestScore) {
        bestScore = score
        bestProfile = profile
      }
    }
    return bestProfile
  }

  private selectDetectionProfile(profiles: camera.Profile[], previewProfile: camera.Profile): camera.Profile {
    if (profiles.length <= 1) {
      return previewProfile
    }

    let bestProfile = previewProfile
    let bestScore = 999999999
    const previewRatio = Math.max(previewProfile.size.width, previewProfile.size.height) /
      Math.max(1, Math.min(previewProfile.size.width, previewProfile.size.height))

    for (const profile of profiles) {
      const width = profile.size.width
      const height = profile.size.height
      const longSide = Math.max(width, height)
      const shortSide = Math.min(width, height)
      const ratio = longSide / Math.max(1, shortSide)
      const ratioPenalty = Math.floor(Math.abs(ratio - previewRatio) * 100000)
      const targetPenalty = Math.abs(longSide - 1280) + Math.abs(shortSide - 720)
      const tooSmallPenalty = longSide < 640 || shortSide < 360 ? 1000000 : 0
      const score = ratioPenalty + targetPenalty + tooSmallPenalty
      if (score < bestScore) {
        bestScore = score
        bestProfile = profile
      }
    }
    return bestProfile
  }

  private adjustSurfaceToProfile(profile: camera.Profile): void {
    if (this.previewAreaWidth <= 0 || this.previewAreaHeight <= 0) {
      return
    }

    const profilePortraitRatio = Math.min(profile.size.width, profile.size.height) /
      Math.max(profile.size.width, profile.size.height)
    const areaRatio = this.previewAreaWidth / Math.max(1, this.previewAreaHeight)
    if (Math.abs(areaRatio - profilePortraitRatio) < 0.01) {
      this.previewSurfaceOffsetX = 0
      this.previewSurfaceOffsetY = 0
      this.previewSurfaceWidth = this.previewAreaWidth
      this.previewSurfaceHeight = this.previewAreaHeight
      return
    }

    const newHeight = Math.round(this.previewAreaWidth / profilePortraitRatio)
    const actualHeight = Math.min(newHeight, this.previewAreaHeight)
    try {
      this.xComponentController.setXComponentSurfaceRect({
        offsetX: 0,
        offsetY: 0,
        surfaceWidth: this.previewAreaWidth,
        surfaceHeight: actualHeight
      })
      this.previewSurfaceOffsetX = 0
      this.previewSurfaceOffsetY = 0
      this.previewSurfaceWidth = this.previewAreaWidth
      this.previewSurfaceHeight = actualHeight
    } catch (err) {
      console.warn(`[EdgeCameraTest] 调整预览尺寸失败: ${JSON.stringify(err)}`)
      this.previewSurfaceOffsetX = 0
      this.previewSurfaceOffsetY = 0
      this.previewSurfaceWidth = this.previewAreaWidth
      this.previewSurfaceHeight = this.previewAreaHeight
    }
  }

  private async createDetectionPreviewOutput(profile: camera.Profile): Promise<camera.PreviewOutput | null> {
    if (!this.cameraManager) {
      return null
    }

    let output = await this.tryCreateDetectionReceiver(profile, image.ImageFormat.JPEG, 'JPEG')
    if (output) {
      return output
    }
    return await this.tryCreateDetectionReceiver(profile, image.ImageFormat.YCBCR_422_SP, 'YCBCR_422_SP')
  }

  private async tryCreateDetectionReceiver(
    profile: camera.Profile,
    receiverFormat: image.ImageFormat,
    label: string
  ): Promise<camera.PreviewOutput | null> {
    if (!this.cameraManager) {
      return null
    }

    try {
      const receiverSize: image.Size = {
        width: profile.size.width,
        height: profile.size.height
      }
      this.detectionImageReceiver = image.createImageReceiver(receiverSize, receiverFormat, 2)
      const detectionSurfaceId = await this.detectionImageReceiver.getReceivingSurfaceId()
      this.detectionFrameCallback = (err: BusinessError): void => {
        this.arrivalCount += 1
        this.lastArrivalText = `${Date.now()} #${this.arrivalCount}`
        if (this.arrivalCount <= 10 || this.arrivalCount % 30 === 0) {
          console.info(`[EdgeCameraTest][实时探针] imageArrival count=${this.arrivalCount}, receiverReady=${this.receiverReady}, running=${documentDetectService.isRunning()}`)
        }
        if (err) {
          this.errorCount += 1
          this.lastError = JSON.stringify(err)
          console.warn(`[EdgeCameraTest][实时探针] imageArrival error=${this.lastError}, count=${this.arrivalCount}`)
          return
        }
        this.handleDetectionFrame()
      }
      this.detectionImageReceiver.on('imageArrival', this.detectionFrameCallback)
      this.receiverFormatText = label
      console.info(`[EdgeCameraTest] 检测接收器已创建: ${profile.size.width}x${profile.size.height}, ${label}`)
      return this.cameraManager.createPreviewOutput(profile, detectionSurfaceId)
    } catch (err) {
      this.errorCount += 1
      this.lastError = JSON.stringify(err)
      console.warn(`[EdgeCameraTest] 按${label}创建检测接收器失败: ${this.lastError}`)
      await this.releaseDetectionReceiver()
      return null
    }
  }

  private handleDetectionFrame(): void {
    if (!this.detectionImageReceiver || !documentDetectService.isRunning()) {
      this.lastProcessText = `未处理 receiver=${this.detectionImageReceiver !== null}, running=${documentDetectService.isRunning()}`
      console.info(`[EdgeCameraTest][实时探针] 跳过处理: ${this.lastProcessText}`)
      return
    }
    const now = Date.now()
    if (now - this.lastFrameAt < 100) {
      this.skippedCount += 1
      this.lastProcessText = `节流跳过 ${now - this.lastFrameAt}ms #${this.skippedCount}`
      this.drainLatestFrame('节流跳过')
      return
    }
    if (this.isFrameProcessing) {
      this.skippedCount += 1
      this.lastProcessText = `忙碌跳过 #${this.skippedCount}`
      this.drainLatestFrame('检测忙跳过')
      return
    }
    this.lastFrameAt = now
    this.isFrameProcessing = true
    this.lastProcessText = `开始检测 ${now} #${this.frameCount + 1}`
    this.consumeDetectionFrame()
  }

  private async consumeDetectionFrame(): Promise<void> {
    let frame: image.Image | null = null
    const startAt = Date.now()
    try {
      const receiver = this.detectionImageReceiver
      if (!receiver) {
        return
      }
      this.logFrameTrace(`开始处理: 距上次=${startAt - this.lastFrameAt}ms`)
      frame = await receiver.readLatestImage()
      const readAt = Date.now()
      this.logFrameTrace(`读取最新帧: ${readAt - startAt}ms, size=${frame.size.width}x${frame.size.height}`)
      const frameBuffer = await this.resolveFrameBuffer(frame)
      const copyAt = Date.now()
      this.logFrameTrace(`复制灰度帧: ${copyAt - readAt}ms, component=${frameBuffer.componentText}`)
      await frame.release()
      frame = null
      const releaseAt = Date.now()
      this.logFrameTrace(`释放相机帧: ${releaseAt - copyAt}ms`)
      const edgeCount = documentDetectService.probeEdgeCount(frameBuffer.buffer, frameBuffer.width, frameBuffer.height)
      this.edgeCount = edgeCount
      this.lastEdgeText = `${edgeCount} @${Date.now()}`
      this.edgeProbeLogCount += 1
      if (this.edgeProbeLogCount <= 30 || this.edgeProbeLogCount % 20 === 0) {
        console.info(`[EdgeCameraTest][实时探针] OpenCV边缘数=${edgeCount}, frame=${this.frameCount + 1}, source=${frameBuffer.width}x${frameBuffer.height}, component=${frameBuffer.componentText}, count=${this.edgeProbeLogCount}`)
      }
      this.logFrameTrace(`OpenCV边缘数: ${edgeCount}`)
      const quad = await documentDetectService.detectPreviewFrame(frameBuffer.buffer, frameBuffer.width, frameBuffer.height)
      this.nativeDebugText = documentDetectService.getLastNativeDebug()
      const costMs = Date.now() - startAt
      this.lastQuadText = quad ? `命中 confidence=${this.formatRatio(quad.confidence)}` : `未命中 ${this.nativeDebugText}`
      if (!quad) {
        console.info(`[EdgeCameraTest][Native诊断] ${this.nativeDebugText}, edgeCount=${this.edgeCount}, frame=${this.frameCount + 1}`)
      }
      this.logFrameTrace(`检测完成: total=${costMs}ms, hasQuad=${quad !== null}`)
      this.frameComponentText = frameBuffer.componentText
      this.updateFrameStats(costMs, frameBuffer.width, frameBuffer.height, quad)
    } catch (err) {
      this.errorCount += 1
      this.lastError = JSON.stringify(err)
      this.statusText = '检测帧处理失败'
      console.warn(`[EdgeCameraTest] 检测帧处理失败: ${this.lastError}`)
    } finally {
      if (frame) {
        await frame.release()
      }
      this.isFrameProcessing = false
    }
  }

  private async drainLatestFrame(reason: string): Promise<void> {
    if (this.isDrainingFrame) {
      return
    }
    const receiver = this.detectionImageReceiver
    if (!receiver) {
      return
    }
    this.isDrainingFrame = true
    let frame: image.Image | null = null
    const startAt = Date.now()
    try {
      frame = await receiver.readLatestImage()
      await frame.release()
      frame = null
      this.drainLogCount += 1
      if (this.drainLogCount <= 8 || this.drainLogCount % 30 === 0) {
        console.info(`[EdgeCameraTest] 丢弃并释放帧: reason=${reason}, cost=${Date.now() - startAt}ms, count=${this.drainLogCount}`)
      }
    } catch (err) {
      this.drainLogCount += 1
      if (this.drainLogCount <= 8 || this.drainLogCount % 30 === 0) {
        console.warn(`[EdgeCameraTest] 丢弃帧失败: reason=${reason}, err=${JSON.stringify(err)}, count=${this.drainLogCount}`)
      }
    } finally {
      if (frame) {
        await frame.release()
      }
      this.isDrainingFrame = false
    }
  }

  private logFrameTrace(message: string): void {
    this.frameTraceLogCount += 1
    if (this.frameTraceLogCount <= 20 || this.frameTraceLogCount % 50 === 0) {
      console.info(`[EdgeCameraTest][帧链路] ${message}, count=${this.frameTraceLogCount}`)
    }
  }

  private async resolveFrameBuffer(frame: image.Image): Promise<EdgeFrameBuffer> {
    const width = frame.size.width
    const height = frame.size.height
    if (this.receiverFormatText === 'JPEG') {
      return await this.resolveJpegFrameBuffer(frame, width, height)
    }

    try {
      const yComponent = await frame.getComponent(image.ComponentType.YUV_Y)
      const compactBuffer = this.copyYPlaneToCompactBuffer(yComponent, width, height)
      this.logFrameFormat(`YUV_Y len=${yComponent.byteBuffer.byteLength}`)
      return new EdgeFrameBuffer(compactBuffer, width, height, `YUV_Y len=${yComponent.byteBuffer.byteLength}`)
    } catch (err) {
      this.yuvFailLogCount += 1
      if (this.yuvFailLogCount <= 3 || this.yuvFailLogCount % 60 === 0) {
        console.info(`[EdgeCameraTest] YUV_Y不可用，改用JPEG组件: ${JSON.stringify(err)}, count=${this.yuvFailLogCount}`)
      }
    }

    return await this.resolveJpegFrameBuffer(frame, width, height)
  }

  private async resolveJpegFrameBuffer(frame: image.Image, width: number, height: number): Promise<EdgeFrameBuffer> {
    const jpegComponent = await this.readJpegComponent(frame)
    const jpegBytes = new Uint8Array(jpegComponent.byteBuffer)
    const first = jpegBytes.length > 0 ? jpegBytes[0] : 0
    const second = jpegBytes.length > 1 ? jpegBytes[1] : 0
    const isCompressedJpeg = first === 255 && second === 216
    if (!isCompressedJpeg && jpegBytes.length >= width * height) {
      const rawBuffer = this.copyRawYBuffer(jpegComponent.byteBuffer, width, height)
      this.logFrameFormat(`JPEG接收器Y平面 len=${jpegBytes.length}, header=${first},${second}`)
      return new EdgeFrameBuffer(rawBuffer, width, height, `JPEG接收器Y平面 len=${jpegBytes.length}, header=${first},${second}`)
    }

    this.logFrameFormat(`JPEG压缩 len=${jpegBytes.length}, header=${first},${second}`)
    return await this.decodeJpegToGray(jpegComponent.byteBuffer)
  }

  private async readJpegComponent(frame: image.Image): Promise<image.Component> {
    try {
      const jpegComponent = await frame.getComponent(image.ComponentType.JPEG)
      const jpegBytes = new Uint8Array(jpegComponent.byteBuffer)
      const first = jpegBytes.length > 0 ? jpegBytes[0] : 0
      const second = jpegBytes.length > 1 ? jpegBytes[1] : 0
      this.logFrameFormat(`JPEG组件可读 len=${jpegBytes.length}, header=${first},${second}`)
      return jpegComponent
    } catch (err) {
      this.jpegFailLogCount += 1
      if (this.jpegFailLogCount <= 5 || this.jpegFailLogCount % 60 === 0) {
        console.warn(`[EdgeCameraTest] JPEG组件读取失败: ${JSON.stringify(err)}, count=${this.jpegFailLogCount}`)
      }
      throw new Error(JSON.stringify(err))
    }
  }

  private logFrameFormat(message: string): void {
    this.frameFormatLogCount += 1
    if (this.frameFormatLogCount <= 5 || this.frameFormatLogCount % 60 === 0) {
      console.info(`[EdgeCameraTest] 帧组件: ${message}, count=${this.frameFormatLogCount}`)
    }
  }

  private copyRawYBuffer(sourceBuffer: ArrayBuffer, width: number, height: number): ArrayBuffer {
    const targetLength = width * height
    if (sourceBuffer.byteLength >= targetLength) {
      return sourceBuffer.slice(0, targetLength)
    }
    const source = new Uint8Array(sourceBuffer)
    const targetBuffer = new ArrayBuffer(targetLength)
    const target = new Uint8Array(targetBuffer)
    target.set(source)
    return targetBuffer
  }

  private async decodeJpegToGray(jpegBuffer: ArrayBuffer): Promise<EdgeFrameBuffer> {
    const imageSource = image.createImageSource(jpegBuffer)
    const pixelMap = await imageSource.createPixelMap({
      desiredPixelFormat: image.PixelMapFormat.RGBA_8888
    })
    imageSource.release()

    const info = await pixelMap.getImageInfo()
    const width = info.size.width
    const height = info.size.height
    const rgbaBuffer = new ArrayBuffer(width * height * 4)
    await pixelMap.readPixelsToBuffer(rgbaBuffer)
    await pixelMap.release()

    const rgba = new Uint8Array(rgbaBuffer)
    const grayBuffer = new ArrayBuffer(width * height)
    const gray = new Uint8Array(grayBuffer)
    for (let i = 0; i < gray.length; i++) {
      const offset = i * 4
      gray[i] = Math.round(rgba[offset] * 0.299 + rgba[offset + 1] * 0.587 + rgba[offset + 2] * 0.114)
    }
    return new EdgeFrameBuffer(grayBuffer, width, height, `JPEG解码 ${width}x${height}`)
  }

  private copyYPlaneToCompactBuffer(component: image.Component, width: number, height: number): ArrayBuffer {
    const rowStride = component.rowStride > 0 ? component.rowStride : width
    const pixelStride = component.pixelStride > 0 ? component.pixelStride : 1
    const source = new Uint8Array(component.byteBuffer)
    const targetBuffer = new ArrayBuffer(width * height)
    const target = new Uint8Array(targetBuffer)

    for (let y = 0; y < height; y++) {
      const sourceRow = y * rowStride
      const targetRow = y * width
      for (let x = 0; x < width; x++) {
        target[targetRow + x] = source[sourceRow + x * pixelStride]
      }
    }
    return targetBuffer
  }

  private updateFrameStats(costMs: number, width: number, height: number, quad: DetectQuad | null): void {
    this.frameCount += 1
    this.lastProcessText = `已处理 ${Date.now()} #${this.frameCount}`
    this.sourceWidth = width
    this.sourceHeight = height
    this.lastCostMs = costMs
    this.totalCostMs += costMs
    this.avgCostMs = Math.round(this.totalCostMs / Math.max(1, this.frameCount))
    this.maxCostMs = Math.max(this.maxCostMs, costMs)
    this.updateFps()

    this.rawQuad = quad
    this.previewQuad = this.mapDetectQuadToPreview(quad)
    this.updatePrimitiveOverlay(this.previewQuad)
    this.updateQuadChangeText(quad)
    this.updateOverlayDebugText(quad)
    this.detectState = documentDetectService.getState()
    this.stable = documentDetectService.isLatestQuadStable()
    if (quad) {
      this.hitCount += 1
      this.statusText = this.stable ? '检测稳定' : '检测命中，等待稳定'
    } else {
      this.missCount += 1
      this.statusText = '当前帧未命中'
    }
  }

  private updateFps(): void {
    const now = Date.now()
    if (this.lastFrameAt > 0) {
      const interval = now - this.lastFrameAt
      if (interval > 0) {
        this.fps = Math.round(10000 / interval) / 10
      }
    }
    this.lastFrameAt = now
  }

  private mapDetectQuadToPreview(quad: DetectQuad | null): DetectQuad | null {
    const viewport = this.getPreviewViewport()
    return PreviewCoordinateMapper.mapQuadToPreview(quad, viewport)
  }

  private updatePrimitiveOverlay(quad: DetectQuad | null): void {
    const viewport = this.getPreviewViewport()
    if (!quad || viewport.width <= 0 || viewport.height <= 0) {
      this.overlayVisible = false
      return
    }

    this.overlayLtX = viewport.x + quad.leftTop.x * viewport.width
    this.overlayLtY = viewport.y + quad.leftTop.y * viewport.height
    this.overlayRtX = viewport.x + quad.rightTop.x * viewport.width
    this.overlayRtY = viewport.y + quad.rightTop.y * viewport.height
    this.overlayRbX = viewport.x + quad.rightBottom.x * viewport.width
    this.overlayRbY = viewport.y + quad.rightBottom.y * viewport.height
    this.overlayLbX = viewport.x + quad.leftBottom.x * viewport.width
    this.overlayLbY = viewport.y + quad.leftBottom.y * viewport.height
    this.overlayVisible = true
  }

  private updateQuadChangeText(quad: DetectQuad | null): void {
    const signature = this.buildQuadSignature(quad)
    const changed = signature !== this.lastQuadSignature
    this.quadChangeText = `${changed ? '变化' : '未变'} ${signature}`
    if (changed || this.frameCount <= 20 || this.frameCount % 20 === 0) {
      console.info(`[EdgeCameraTest][选框坐标] ${this.quadChangeText}, previous=${this.lastQuadSignature}, frame=${this.frameCount}`)
    }
    this.lastQuadSignature = signature
  }

  private buildQuadSignature(quad: DetectQuad | null): string {
    if (!quad) {
      return 'null'
    }
    const lt = this.formatPoint(quad.leftTop.x, quad.leftTop.y)
    const rt = this.formatPoint(quad.rightTop.x, quad.rightTop.y)
    const rb = this.formatPoint(quad.rightBottom.x, quad.rightBottom.y)
    const lb = this.formatPoint(quad.leftBottom.x, quad.leftBottom.y)
    return `${lt}|${rt}|${rb}|${lb}`
  }

  private getOverlayLineLength(startX: number, startY: number, endX: number, endY: number): number {
    const dx = endX - startX
    const dy = endY - startY
    return Math.max(1, Math.sqrt(dx * dx + dy * dy))
  }

  private getOverlayLineAngle(startX: number, startY: number, endX: number, endY: number): number {
    const dx = endX - startX
    const dy = endY - startY
    return Math.atan2(dy, dx) * 180 / Math.PI
  }

  private getOverlayColor(): string {
    return this.stable ? '#32D46B' : '#FFD54A'
  }

  private updateOverlayDebugText(quad: DetectQuad | null): void {
    let text = ''
    if (!quad) {
      text = '无Native四边形'
    } else if (!this.previewQuad) {
      text = '映射后为空'
    } else if (this.previewAreaWidth <= 0 || this.previewAreaHeight <= 0) {
      text = `预览区域无效 ${this.previewAreaWidth}x${this.previewAreaHeight}`
    } else {
      text = `可绘制 ${Math.round(this.previewAreaWidth)}x${Math.round(this.previewAreaHeight)}`
    }
    this.overlayText = text
    this.overlayLogCount += 1
    if (this.overlayLogCount <= 30 || this.overlayLogCount % 20 === 0) {
      console.info(`[EdgeCameraTest][选框显示] ${text}, hasRaw=${quad !== null}, hasPreview=${this.previewQuad !== null}, area=${this.previewAreaWidth}x${this.previewAreaHeight}, surface=${this.previewSurfaceWidth}x${this.previewSurfaceHeight}, count=${this.overlayLogCount}`)
    }
  }

  private getPreviewViewport(): PreviewViewport {
    return new PreviewViewport(0, 0, Math.max(0, this.previewAreaWidth), Math.max(0, this.previewAreaHeight))
  }

  private resetStats(): void {
    this.frameCount = 0
    this.hitCount = 0
    this.missCount = 0
    this.errorCount = 0
    this.skippedCount = 0
    this.fps = 0
    this.lastCostMs = 0
    this.avgCostMs = 0
    this.maxCostMs = 0
    this.totalCostMs = 0
    this.lastFrameAt = 0
    this.yuvFailLogCount = 0
    this.frameFormatLogCount = 0
    this.edgeProbeLogCount = 0
    this.arrivalCount = 0
    this.lastQuadSignature = '-'
    this.rawQuad = null
    this.previewQuad = null
    this.overlayVisible = false
    this.frameComponentText = '-'
    this.edgeCount = -1
    this.lastArrivalText = '-'
    this.lastProcessText = '-'
    this.lastEdgeText = '-'
    this.lastQuadText = '-'
    this.overlayText = '-'
    this.nativeDebugText = '-'
    this.quadChangeText = '-'
    this.lastError = ''
  }

  private async releaseCamera(): Promise<void> {
    try {
      if (this.session) {
        await this.session.stop()
        await this.session.release()
      }
    } catch (err) {
      console.warn(`[EdgeCameraTest] 释放会话失败: ${JSON.stringify(err)}`)
    }
    this.session = null

    try {
      if (this.cameraInput) {
        await this.cameraInput.close()
      }
    } catch (err) {
      console.warn(`[EdgeCameraTest] 关闭相机输入失败: ${JSON.stringify(err)}`)
    }
    this.cameraInput = null

    try {
      if (this.previewOutput) {
        await this.previewOutput.release()
      }
    } catch (err) {
      console.warn(`[EdgeCameraTest] 释放预览输出失败: ${JSON.stringify(err)}`)
    }
    this.previewOutput = null

    try {
      if (this.detectionPreviewOutput) {
        await this.detectionPreviewOutput.release()
      }
    } catch (err) {
      console.warn(`[EdgeCameraTest] 释放检测输出失败: ${JSON.stringify(err)}`)
    }
    this.detectionPreviewOutput = null

    await this.releaseDetectionReceiver()
    this.cameraReady = false
    this.receiverReady = false
    this.initStarted = false
  }

  private async releaseDetectionReceiver(): Promise<void> {
    try {
      if (this.detectionImageReceiver) {
        if (this.detectionFrameCallback) {
          this.detectionImageReceiver.off('imageArrival', this.detectionFrameCallback)
        }
        await this.detectionImageReceiver.release()
      }
    } catch (err) {
      console.warn(`[EdgeCameraTest] 释放检测接收器失败: ${JSON.stringify(err)}`)
    }
    this.detectionImageReceiver = null
    this.detectionFrameCallback = null
    this.isFrameProcessing = false
  }

  private getSceneName(): string {
    if (this.currentScene === DocumentDetectScene.DOCUMENT) {
      return '文档'
    }
    if (this.currentScene === DocumentDetectScene.WHITEBOARD) {
      return '白板'
    }
    if (this.currentScene === DocumentDetectScene.HANDWRITING) {
      return '手写板'
    }
    return '屏幕/PPT'
  }

  private formatRatio(value: number): string {
    return `${Math.round(value * 1000) / 10}%`
  }

  private formatPoint(x: number, y: number): string {
    return `${Math.round(x * 1000) / 1000},${Math.round(y * 1000) / 1000}`
  }

  private getHitRateText(): string {
    const total = this.hitCount + this.missCount
    if (total <= 0) {
      return '-'
    }
    return this.formatRatio(this.hitCount / total)
  }

  private getConfidenceText(): string {
    if (!this.rawQuad) {
      return '-'
    }
    return this.formatRatio(this.rawQuad.confidence)
  }

  private getAreaText(): string {
    if (!this.rawQuad) {
      return '-'
    }
    const area = this.resolveQuadArea(this.rawQuad)
    return this.formatRatio(area)
  }

  private resolveQuadArea(quad: DetectQuad): number {
    const a = quad.leftTop.x * quad.rightTop.y - quad.rightTop.x * quad.leftTop.y
    const b = quad.rightTop.x * quad.rightBottom.y - quad.rightBottom.x * quad.rightTop.y
    const c = quad.rightBottom.x * quad.leftBottom.y - quad.leftBottom.x * quad.rightBottom.y
    const d = quad.leftBottom.x * quad.leftTop.y - quad.leftTop.x * quad.leftBottom.y
    return Math.abs((a + b + c + d) / 2)
  }

  private getRawQuadText(): string {
    if (!this.rawQuad) {
      return '-'
    }
    return `LT ${this.formatPoint(this.rawQuad.leftTop.x, this.rawQuad.leftTop.y)}`
  }

  private getRawQuadText2(): string {
    if (!this.rawQuad) {
      return '-'
    }
    return `RT ${this.formatPoint(this.rawQuad.rightTop.x, this.rawQuad.rightTop.y)}`
  }

  private getRawQuadText3(): string {
    if (!this.rawQuad) {
      return '-'
    }
    return `RB ${this.formatPoint(this.rawQuad.rightBottom.x, this.rawQuad.rightBottom.y)}`
  }

  private getRawQuadText4(): string {
    if (!this.rawQuad) {
      return '-'
    }
    return `LB ${this.formatPoint(this.rawQuad.leftBottom.x, this.rawQuad.leftBottom.y)}`
  }

  build() {
    Stack() {
      if (this.hasPermission) {
        XComponent({
          id: 'edgeCameraTestPreview',
          type: XComponentType.SURFACE,
          controller: this.xComponentController
        })
          .width('100%')
          .height('100%')
          .onLoad(async () => {
            this.surfaceId = this.xComponentController.getXComponentSurfaceId()
            console.info(`[EdgeCameraTest] XComponent已加载: surface=${this.surfaceId}`)
            try {
              const rect = this.xComponentController.getXComponentSurfaceRect()
              this.previewSurfaceOffsetX = rect.offsetX ? rect.offsetX : 0
              this.previewSurfaceOffsetY = rect.offsetY ? rect.offsetY : 0
              this.previewSurfaceWidth = rect.surfaceWidth
              this.previewSurfaceHeight = rect.surfaceHeight
            } catch (err) {
              console.warn(`[EdgeCameraTest] 获取预览 Surface 信息失败: ${JSON.stringify(err)}`)
            }
            await this.initCamera()
          })
          .onAreaChange((_: Area, newArea: Area) => {
            this.previewAreaWidth = newArea.width as number
            this.previewAreaHeight = newArea.height as number
            if (this.surfaceId.length > 0 && this.hasPermission && !this.cameraReady) {
              this.initCamera()
            }
          })

        PrimitiveDetectOverlayComponent({
          visible: this.overlayVisible,
          lineColor: this.getOverlayColor(),
          ltX: this.overlayLtX,
          ltY: this.overlayLtY,
          rtX: this.overlayRtX,
          rtY: this.overlayRtY,
          rbX: this.overlayRbX,
          rbY: this.overlayRbY,
          lbX: this.overlayLbX,
          lbY: this.overlayLbY
        })
      } else {
        Column() {
          Text('相机权限未开启')
            .fontSize(18)
            .fontColor('#FFFFFF')
          Button('重新申请权限')
            .type(ButtonType.Capsule)
            .margin({ top: 18 })
            .onClick(async () => {
              if (this.context) {
                this.hasPermission = await PermissionManager.requestCameraPermission(this.context)
                if (this.hasPermission) {
                  this.startDetectService(this.currentScene)
                  await this.initCamera()
                }
              }
            })
        }
        .width('100%')
        .height('100%')
        .justifyContent(FlexAlign.Center)
        .alignItems(HorizontalAlign.Center)
        .backgroundColor('#101216')
      }

      Row() {
        Text('×')
          .fontSize(36)
          .fontColor('#FFFFFF')
          .width(48)
          .height(48)
          .textAlign(TextAlign.Center)
          .onClick(() => {
            router.back()
          })
        Blank()
      }
      .width('100%')
      .padding({ left: 12, right: 12, top: 10 })
      .position({ x: 0, y: 0 })

      RealtimeProbePanelComponent({
        arrivalCount: this.arrivalCount,
        frameCount: this.frameCount,
        skippedCount: this.skippedCount,
        edgeCount: this.edgeCount,
        lastQuadText: this.lastQuadText,
        lastArrivalText: this.lastArrivalText,
        lastProcessText: this.lastProcessText,
        lastEdgeText: this.lastEdgeText,
        overlayText: this.overlayText,
        nativeDebugText: this.nativeDebugText,
        quadChangeText: this.quadChangeText
      })

      Column() {
        Row({ space: 8 }) {
          Button('屏幕/PPT')
            .type(ButtonType.Capsule)
            .fontSize(12)
            .height(30)
            .fontColor(this.currentScene === DocumentDetectScene.PPT ? '#101216' : '#FFFFFF')
            .backgroundColor(this.currentScene === DocumentDetectScene.PPT ? '#FFD54A' : '#33424D')
            .onClick(() => {
              this.startDetectService(DocumentDetectScene.PPT)
            })
          Button('文档')
            .type(ButtonType.Capsule)
            .fontSize(12)
            .height(30)
            .fontColor(this.currentScene === DocumentDetectScene.DOCUMENT ? '#101216' : '#FFFFFF')
            .backgroundColor(this.currentScene === DocumentDetectScene.DOCUMENT ? '#FFD54A' : '#33424D')
            .onClick(() => {
              this.startDetectService(DocumentDetectScene.DOCUMENT)
            })
          Button('白板')
            .type(ButtonType.Capsule)
            .fontSize(12)
            .height(30)
            .fontColor(this.currentScene === DocumentDetectScene.WHITEBOARD ? '#101216' : '#FFFFFF')
            .backgroundColor(this.currentScene === DocumentDetectScene.WHITEBOARD ? '#FFD54A' : '#33424D')
            .onClick(() => {
              this.startDetectService(DocumentDetectScene.WHITEBOARD)
            })
          Button('手写')
            .type(ButtonType.Capsule)
            .fontSize(12)
            .height(30)
            .fontColor(this.currentScene === DocumentDetectScene.HANDWRITING ? '#101216' : '#FFFFFF')
            .backgroundColor(this.currentScene === DocumentDetectScene.HANDWRITING ? '#FFD54A' : '#33424D')
            .onClick(() => {
              this.startDetectService(DocumentDetectScene.HANDWRITING)
            })
        }
        .width('100%')
        .justifyContent(FlexAlign.Center)
        .margin({ bottom: 10 })

        Row({ space: 12 }) {
          Button(this.detectionRunning ? '暂停检测' : '启动检测')
            .type(ButtonType.Capsule)
            .height(36)
            .layoutWeight(1)
            .fontColor('#FFFFFF')
            .backgroundColor(this.detectionRunning ? '#8E3B36' : '#226D45')
            .onClick(() => {
              if (this.detectionRunning) {
                this.stopDetectService()
              } else {
                this.startDetectService(this.currentScene)
              }
            })
          Button('清空数据')
            .type(ButtonType.Capsule)
            .height(36)
            .layoutWeight(1)
            .fontColor('#FFFFFF')
            .backgroundColor('#33424D')
            .onClick(() => {
              this.resetStats()
            })
        }
        .width('100%')
      }
      .padding(14)
      .width('100%')
      .backgroundColor('#D9000000')
      .position({ x: 0, y: '78%' })
    }
    .width('100%')
    .height('100%')
    .backgroundColor('#000000')
  }
}
