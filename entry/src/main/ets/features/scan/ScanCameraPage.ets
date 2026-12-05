/**
 * 扫描相机页面
 * 文档扫描首期迁移版：拍照、相册导入、PDF 导入
 */
import { common, Want } from '@kit.AbilityKit'
import { router, window } from '@kit.ArkUI'
import { camera } from '@kit.CameraKit'
import { image } from '@kit.ImageKit'
import { customScan, scanBarcode, scanCore } from '@kit.ScanKit'
import { pasteboard, BusinessError } from '@kit.BasicServicesKit'
import { PermissionManager } from '../../common/permission/PermissionManager'
import { ToastUtil } from '../../common/components/ToastUtil'
import { RouterPath } from '../../common/router/RouterPath'
import { FileHelper } from '../../common/storage/FileHelper'
import { DocType, DocumentSource, FilterMode } from '../../models/index'
import { cloudDocumentService } from '../../services/CloudDocumentService'
import { documentService } from '../../services/DocumentService'
import { sessionManager } from '../../services/SessionManager'
import { uploadService } from '../../services/UploadService'
import { LoginSheetController, LoginBottomSheet } from '../auth/LoginBottomSheet'
import { ImagePicker } from '../../utils/ImagePicker'
import { scanDocumentService, ScanSavePageInput } from './ScanDocumentService'
import { idCardService } from '../../services/IdCardService'
import { cloudScanService } from '../../services/cloud/CloudScanService'
import { CropRegion, ImageUtil } from '../../utils/ImageUtil'
import { ThumbnailResolver } from '../../services/ThumbnailResolver'
import { DocumentDetectOverlay } from './DocumentDetectOverlay'
import { DetectPoint, DetectQuad, DocumentDetectScene, DocumentDetectState, documentDetectService } from './DocumentDetectService'
import { PreviewCoordinateMapper, PreviewViewport } from './PreviewCoordinateMapper'

export enum ScanMode {
  DOCUMENT = 'document',
  PPT = 'ppt',
  WHITEBOARD = 'whiteboard',
  HANDWRITING = 'handwriting',
  ID_CARD = 'idcard',
  QR_CODE = 'qrcode',
  TEXT_EXTRACT = 'text',
  EXAM_ERASE = 'exam_erase',
  WATERMARK_REMOVE = 'watermark_remove',
  ID_PHOTO = 'id_photo'
}

type ScanSource = 'camera' | 'album' | 'pdf'
const SCAN_ALBUM_MAX_SELECT_NUMBER: number = 50

/** 证件引导框比例配置 */
interface GuideFrameConfig {
  aspectRatio: number
  widthPercent: number
}

/** 证件类型卡片 */
interface CardTypeItem {
  index: number
  name: string
  icon: Resource
}

/** 引导框尺寸配置 */
const GUIDE_CONFIGS: GuideFrameConfig[] = [
  { aspectRatio: 4 / 3, widthPercent: 0.90 },
  { aspectRatio: 1.585, widthPercent: 0.90 },
  { aspectRatio: 1.585, widthPercent: 0.90 },
  { aspectRatio: 1 / 1.42, widthPercent: 0.70 },
]

enum FlashMode {
  OFF = 0,
  ON = 1,
  AUTO = 2
}

const PPT_GUIDE_WIDTH: number = 311
const PPT_GUIDE_HEIGHT: number = 235
const PPT_TEMP_DISABLE_CROP: boolean = false
const PPT_CROP_MARGIN_RATIO: number = 0.05
const PPT_BLANK_MEAN_THRESHOLD: number = 232
const PPT_BLANK_VARIANCE_THRESHOLD: number = 120
const PPT_BLANK_BRIGHT_PIXEL_RATIO: number = 0.94
const PPT_FALLBACK_ASPECT_RATIO: number = 16 / 9

export interface WatermarkResultParams {
  imagePath: string
  originalPath: string
  documentId: string
}

@Entry
@Component
struct ScanCameraPage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @State hasPermission: boolean = false
  @State isCapturing: boolean = false
  @State isProcessing: boolean = false
  @State flashMode: FlashMode = FlashMode.OFF
  @State scanMode: ScanMode = ScanMode.DOCUMENT
  @State capturedImages: string[] = []
  @State isBatchMode: boolean = false
  @State currentSource: ScanSource = 'camera'
  @State pageTitle: string = '文档扫描'
  @State selectedModeIndex: number = 0
  @State scrollViewWidth: number = 0
  @State indicatorWidth: number = 72
  @State leftSpacerWidth: number = 150
  @State rightSpacerWidth: number = 150
  @State currentDetectQuad: DetectQuad | null = null
  @State isCurrentDetectQuadStable: boolean = false
  @State detectStatusText: string = '正在实时检测PPT区域'
  @State captureStatusText: string = '拍摄中...'

  // === 扫码状态 ===
  @State isQrScanning: boolean = false
  @State showQrResult: boolean = false
  @State qrContent: string = ''
  @State qrType: string = ''
  @State qrIsUrl: boolean = false

  // === 证件扫描状态 ===
  @State cardTypeIndex: number = 1
  @State cardTypeSelected: boolean = false  // 新增：标记用户是否已选择证件类型
  @State isIdCardCaptureMode: boolean = false
  @State idCardSide: number = 1
  @State idCardCapturedPaths: string[] = []

  // === 证件照状态 ===
  @State cameraPosition: camera.CameraPosition = camera.CameraPosition.CAMERA_POSITION_BACK
  @State selectedSpecName: string = '一寸照'
  @State selectedSpecSize: string = '25x35mm'
  private currentIdPhotoSpecJson: string = ''

  // === 购物车预览状态 ===
  @State showCartPreview: boolean = false

  private context: common.UIAbilityContext | null = null
  private imagePicker: ImagePicker | null = null
  private loginSheetController: LoginSheetController = new LoginSheetController()
  private loginDialog: CustomDialogController = new CustomDialogController({
    builder: LoginBottomSheet({
      closeSheet: () => { this.loginDialog.close() },
      onSuccess: (userInfo) => {
        this.loginSheetController.currentOptions.onSuccess?.(userInfo)
        this.loginDialog.close()
      },
      onDismiss: () => {
        this.loginSheetController.currentOptions.onCancel?.()
      }
    }),
    alignment: DialogAlignment.Bottom,
    customStyle: true,
    autoCancel: true,
    maskColor: '#66000000'
  })
  private cameraManager: camera.CameraManager | null = null
  private cameraInput: camera.CameraInput | null = null
  private previewOutput: camera.PreviewOutput | null = null
  private detectionPreviewOutput: camera.PreviewOutput | null = null
  private photoOutput: camera.PhotoOutput | null = null
  private session: camera.PhotoSession | null = null
  private detectionImageReceiver: image.ImageReceiver | null = null
  private detectionFrameCallback: ((err: BusinessError) => void) | null = null
  private isDetectionFrameProcessing: boolean = false
  private captureResetTimer: number = -1
  private lastCaptureRequestAt: number = 0
  private pageAppearAt: number = 0
  private cameraInitSequence: number = 0
  private captureSequence: number = 0
  private activeCaptureSequence: number = 0
  private surfaceId: string = ''
  private xComponentController: XComponentController = new XComponentController()
  private qrScanInitialized: boolean = false
  private qrSurfaceWidth: number = 0
  private qrSurfaceHeight: number = 0
  private previewSurfaceOffsetX: number = 0
  private previewSurfaceOffsetY: number = 0
  private previewSurfaceWidth: number = 0
  private previewSurfaceHeight: number = 0
  private photoListenerBound: boolean = false
  private documentId: string = ''
  private folderId: string = ''
  private addToExisting: boolean = false
  private initialSourceHandled: boolean = false
  private modeScroller: Scroller = new Scroller()
  private isSnapScrolling: boolean = false
  private initialScrollDone: boolean = false
  private tabOffsets: number[] = [0, 0, 0, 0, 0, 0, 0, 0, 0, 0]
  private tabWidths: number[] = [0, 0, 0, 0, 0, 0, 0, 0, 0, 0]
  private modeLabels: string[] = ['文档扫描', '拍PPT', '拍白板', '拍手写板', '证件扫描', '扫码', '提取文字', '试卷擦除', '去水印', '证件照']
  private modeModes: ScanMode[] = [
    ScanMode.DOCUMENT,
    ScanMode.PPT,
    ScanMode.WHITEBOARD,
    ScanMode.HANDWRITING,
    ScanMode.ID_CARD,
    ScanMode.QR_CODE,
    ScanMode.TEXT_EXTRACT,
    ScanMode.EXAM_ERASE,
    ScanMode.WATERMARK_REMOVE,
    ScanMode.ID_PHOTO
  ]
  private pptGuideX: number = 0
  private pptGuideY: number = 0
  private pptGuideWidth: number = 0
  private pptGuideHeight: number = 0
  private idCardGalleryFirstPath: string | null = null
  private cardTypes: CardTypeItem[] = [
    { index: 1, name: '身份证', icon: $r('app.media.z_idcard') },
    { index: 0, name: '单页证件', icon: $r('app.media.z_general') },
    { index: 2, name: '银行卡', icon: $r('app.media.z_bankcard') },
    { index: 3, name: '户口本', icon: $r('app.media.z_household') },
  ]

  async aboutToAppear(): Promise<void> {
    this.pageAppearAt = Date.now()
    console.info('[ScanCamera][耗时] 页面 aboutToAppear 开始')
    this.loginSheetController.bindDialogOpener(() => { this.loginDialog.open() })
    this.context = getContext(this) as common.UIAbilityContext
    this.imagePicker = new ImagePicker(this.context)

    const params = router.getParams() as Record<string, Object>
    console.info(`[ScanCamera] aboutToAppear: params=${JSON.stringify(params)}`)
    if (params?.mode) {
      this.scanMode = params.mode as ScanMode
      console.info(`[ScanCamera] Initial scanMode set to: ${this.scanMode}`)
      const modeIdx = this.modeModes.indexOf(this.scanMode)
      if (modeIdx >= 0) {
        this.selectedModeIndex = modeIdx
        this.indicatorWidth = this.modeLabels[modeIdx].length * 16 + 8
      }
      if (this.scanMode === ScanMode.ID_PHOTO) {
        this.cameraPosition = camera.CameraPosition.CAMERA_POSITION_FRONT
      }
    }
    if (params?.batchMode) {
      this.isBatchMode = params.batchMode as boolean
    }
    if (params?.source) {
      this.currentSource = params.source as ScanSource
    }
    if (params?.documentId) {
      this.documentId = params.documentId as string
      this.addToExisting = params.addToExisting as boolean
      this.pageTitle = '继续添加'
      this.isBatchMode = true
    }
    if (params?.folderId) {
      this.folderId = params.folderId as string
    }
    if (params?.spec) {
      const specJson = params.spec as string
      this.currentIdPhotoSpecJson = specJson
      try {
        const parsed = JSON.parse(specJson) as Record<string, Object>
        this.selectedSpecName = (parsed['name'] || '一寸照') as string
        const wMm = (parsed['widthMm'] || 25) as number
        const hMm = (parsed['heightMm'] || 35) as number
        this.selectedSpecSize = `${wMm}x${hMm}mm`
      } catch (_e) {
        console.warn('[ScanCamera] Failed to parse spec param')
      }
    }

    const permissionStartAt = Date.now()
    await this.requestPermission()
    this.logCost('aboutToAppear 等待权限', permissionStartAt)

    const sourceStartAt = Date.now()
    await this.handleInitialSource()
    this.logCost('aboutToAppear 初始来源处理', sourceStartAt)
    this.logCost('aboutToAppear 总耗时', this.pageAppearAt)
  }

  async aboutToDisappear(): Promise<void> {
    this.loginSheetController.close()
    documentDetectService.stop()
    await this.stopQrScan()
    await this.releaseCamera()
  }

  private async requestPermission(): Promise<void> {
    if (!this.context) {
      return
    }
    const startAt = Date.now()
    this.hasPermission = await PermissionManager.requestCameraPermission(this.context)
    this.logCost(`权限请求 hasPermission=${this.hasPermission}`, startAt)
  }

  private async handlePermissionButtonClick(): Promise<void> {
    await this.requestPermission()
    if (this.hasPermission) {
      return
    }
    ToastUtil.warning('相机权限未开启，请在系统设置中允许相机权限')
    this.openAppPermissionSettings()
  }

  private openAppPermissionSettings(): void {
    if (!this.context) {
      return
    }
    try {
      const want: Want = {
        bundleName: 'com.huawei.hmos.settings',
        abilityName: 'com.huawei.hmos.settings.MainAbility',
        uri: 'application_info_entry',
        parameters: {
          pushParams: this.context.abilityInfo.bundleName
        }
      }
      this.context.startAbility(want)
    } catch (err) {
      console.error(`[ScanCamera] 打开应用权限设置失败: ${JSON.stringify(err)}`)
    }
  }

  private logCost(label: string, startAt: number): void {
    const elapsed = Date.now() - startAt
    console.info(`[ScanCamera][耗时] ${label}: ${elapsed}ms`)
  }

  private logSincePage(label: string): void {
    if (this.pageAppearAt <= 0) {
      console.info(`[ScanCamera][耗时] ${label}: 页面起点未记录`)
      return
    }
    const elapsed = Date.now() - this.pageAppearAt
    console.info(`[ScanCamera][耗时] ${label}: 距页面进入 ${elapsed}ms`)
  }

  private async handleInitialSource(): Promise<void> {
    if (this.initialSourceHandled) {
      return
    }
    this.initialSourceHandled = true

    if (this.currentSource === 'album') {
      this.handleAlbumImport()
    } else if (this.currentSource === 'pdf') {
      this.handlePdfImport()
    }
  }

  /**
   * 选择最佳 Profile
   * @param matchAspectRatio true=优先匹配 16:9 宽高比, false=只选最高分辨率
   */
  private selectBestProfile(profiles: camera.Profile[], matchAspectRatio: boolean): camera.Profile {
    if (profiles.length <= 1) {
      return profiles[0]
    }

    // 固定使用 16:9 作为目标比例（相机 profile 标准比例为 4:3 和 16:9）
    // 不使用 surface 实际比例（现代手机 ~20:9），否则两种标准比例都不在阈值内
    const targetRatio = 16 / 9

    let bestProfile = profiles[0]
    let bestScore = -1

    for (const profile of profiles) {
      const w = profile.size.width
      const h = profile.size.height
      const resolution = w * h
      let score = resolution

      if (matchAspectRatio) {
        const ratio = Math.max(w, h) / Math.min(w, h)
        const ratioDiff = Math.abs(ratio - targetRatio)
        // 宽高比匹配（误差<0.15）的 profile 大幅加分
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

  /**
   * 调整 XComponent surface 尺寸以匹配预览 profile 宽高比
   * 防止相机画面被拉伸变形（手机屏幕 ~20:9，相机 profile 16:9 或 4:3）
   */
  private adjustSurfaceToProfile(profile: camera.Profile): void {
    if (this.qrSurfaceWidth <= 0 || this.qrSurfaceHeight <= 0) {
      return
    }

    // profile 是横向的（如 1920x1080），转为竖屏比例
    const profilePortraitRatio = Math.min(profile.size.width, profile.size.height) /
      Math.max(profile.size.width, profile.size.height)
    const surfaceRatio = this.qrSurfaceWidth / this.qrSurfaceHeight

    // 比例已经接近则无需调整
    if (Math.abs(surfaceRatio - profilePortraitRatio) < 0.01) {
      this.previewSurfaceOffsetX = 0
      this.previewSurfaceOffsetY = 0
      this.previewSurfaceWidth = this.qrSurfaceWidth
      this.previewSurfaceHeight = this.qrSurfaceHeight
      return
    }

    // 宽度不变，缩小高度以匹配 profile 宽高比（底部空间由 UI 覆盖层填充）
    const newHeight = Math.round(this.qrSurfaceWidth / profilePortraitRatio)
    const actualHeight = Math.min(newHeight, this.qrSurfaceHeight)
    try {
      this.xComponentController.setXComponentSurfaceRect({
        offsetX: 0,
        offsetY: 0,
        surfaceWidth: this.qrSurfaceWidth,
        surfaceHeight: actualHeight
      })
      this.previewSurfaceOffsetX = 0
      this.previewSurfaceOffsetY = 0
      this.previewSurfaceWidth = this.qrSurfaceWidth
      this.previewSurfaceHeight = actualHeight
      console.info(`[ScanCamera] surface adjusted: ${this.qrSurfaceWidth}x${actualHeight} (profile ${profile.size.width}x${profile.size.height})`)
    } catch (e) {
      console.warn(`[ScanCamera] adjustSurfaceToProfile failed: ${JSON.stringify(e)}`)
      this.previewSurfaceOffsetX = 0
      this.previewSurfaceOffsetY = 0
      this.previewSurfaceWidth = this.qrSurfaceWidth
      this.previewSurfaceHeight = this.qrSurfaceHeight
    }
  }

  private async initCamera(): Promise<void> {
    this.cameraInitSequence += 1
    const initSequence = this.cameraInitSequence
    const initStartAt = Date.now()
    console.info(`[ScanCamera][耗时][相机初始化#${initSequence}] 开始: mode=${this.scanMode}, surfaceReady=${this.surfaceId.length > 0}, hasPermission=${this.hasPermission}`)
    this.logSincePage(`相机初始化#${initSequence} 开始`)
    if (!this.context || !this.surfaceId || !this.hasPermission) {
      this.logCost(`相机初始化#${initSequence} 前置条件不足`, initStartAt)
      return
    }
    // QR 模式使用 customScan，不启动普通相机
    if (this.scanMode === ScanMode.QR_CODE) {
      this.logCost(`相机初始化#${initSequence} QR模式跳过`, initStartAt)
      return
    }

    try {
      let stageStartAt = Date.now()
      this.cameraManager = camera.getCameraManager(this.context)
      const cameras = this.cameraManager.getSupportedCameras()
      if (cameras.length === 0) {
        ToastUtil.error('未找到可用相机')
        return
      }
      this.logCost(`相机初始化#${initSequence} 获取相机列表`, stageStartAt)

      stageStartAt = Date.now()
      const targetCamera = cameras.find((item: camera.CameraDevice) =>
        item.cameraPosition === this.cameraPosition
      ) || cameras.find((item: camera.CameraDevice) =>
        item.cameraPosition === camera.CameraPosition.CAMERA_POSITION_BACK
      ) || cameras[0]

      const outputCapability = this.cameraManager.getSupportedOutputCapability(targetCamera, camera.SceneMode.NORMAL_PHOTO)
      this.logCost(`相机初始化#${initSequence} 获取输出能力`, stageStartAt)

      stageStartAt = Date.now()
      this.cameraInput = this.cameraManager.createCameraInput(targetCamera)
      await this.cameraInput.open()
      this.logCost(`相机初始化#${initSequence} 打开相机输入`, stageStartAt)

      // 选择最佳预览 Profile：优先匹配 16:9 宽高比，其次选最高分辨率
      stageStartAt = Date.now()
      const previewProfile = this.selectBestProfile(outputCapability.previewProfiles, true)
      const detectionProfile = this.selectDetectionProfile(outputCapability.previewProfiles, previewProfile)
      // 拍照 Profile：选最高分辨率以获得清晰照片
      const photoProfile = this.selectBestProfile(outputCapability.photoProfiles, false)
      console.info(`[ScanCamera] preview: ${previewProfile.size.width}x${previewProfile.size.height}, detection: ${detectionProfile.size.width}x${detectionProfile.size.height}, photo: ${photoProfile.size.width}x${photoProfile.size.height}`)
      this.logCost(`相机初始化#${initSequence} 选择Profile`, stageStartAt)

      // 调整 surface 尺寸匹配预览 profile 宽高比，防止画面拉伸变形
      this.adjustSurfaceToProfile(previewProfile)

      stageStartAt = Date.now()
      this.previewOutput = this.cameraManager.createPreviewOutput(previewProfile, this.surfaceId)
      this.detectionPreviewOutput = await this.createDetectionPreviewOutput(detectionProfile)
      this.photoOutput = this.cameraManager.createPhotoOutput(photoProfile)
      if (!this.photoListenerBound) {
        this.bindPhotoListener()
      }
      this.logCost(`相机初始化#${initSequence} 创建输出`, stageStartAt)

      stageStartAt = Date.now()
      this.session = this.cameraManager.createSession(camera.SceneMode.NORMAL_PHOTO) as camera.PhotoSession
      this.session.beginConfig()
      this.session.addInput(this.cameraInput)
      this.session.addOutput(this.previewOutput)
      this.session.addOutput(this.photoOutput)
      if (this.detectionPreviewOutput && this.session.canAddOutput(this.detectionPreviewOutput)) {
        this.session.addOutput(this.detectionPreviewOutput)
        console.info('[ScanCamera] 文档实时检测预览输出已接入')
      } else {
        console.warn(`[ScanCamera] 第二路预览输出未接入，降级为PPT引导框: detection=${detectionProfile.size.width}x${detectionProfile.size.height}, preview=${previewProfile.size.width}x${previewProfile.size.height}, photo=${photoProfile.size.width}x${photoProfile.size.height}`)
        await this.releaseDetectionReceiver()
      }
      await this.session.commitConfig()
      this.logCost(`相机初始化#${initSequence} 会话配置提交`, stageStartAt)
      this.updateDocumentDetectionForMode()
      // 设置设备支持的对焦模式，避免系统反复尝试不支持的 AutoFocus 刷屏日志
      stageStartAt = Date.now()
      try {
        if (this.session.isFocusModeSupported(camera.FocusMode.FOCUS_MODE_CONTINUOUS_AUTO)) {
          this.session.setFocusMode(camera.FocusMode.FOCUS_MODE_CONTINUOUS_AUTO)
        } else if (this.session.isFocusModeSupported(camera.FocusMode.FOCUS_MODE_AUTO)) {
          this.session.setFocusMode(camera.FocusMode.FOCUS_MODE_AUTO)
        } else if (this.session.isFocusModeSupported(camera.FocusMode.FOCUS_MODE_MANUAL)) {
          this.session.setFocusMode(camera.FocusMode.FOCUS_MODE_MANUAL)
        }
      } catch (focusErr) {
        console.warn(`[ScanCamera] setFocusMode skipped: ${JSON.stringify(focusErr)}`)
      }
      this.logCost(`相机初始化#${initSequence} 设置对焦`, stageStartAt)
      stageStartAt = Date.now()
      await this.session.start()
      this.logCost(`相机初始化#${initSequence} 启动会话`, stageStartAt)
      this.logCost(`相机初始化#${initSequence} 总耗时`, initStartAt)
    } catch (err) {
      console.error(`[ScanCamera] init failed: ${JSON.stringify(err)}`)
      this.logCost(`相机初始化#${initSequence} 失败前耗时`, initStartAt)
      ToastUtil.error('相机初始化失败')
    }
  }

  private bindPhotoListener(): void {
    if (!this.photoOutput) {
      return
    }
    this.photoListenerBound = true
    this.photoOutput.on('photoAvailable', async (err, photo) => {
      const callbackStartAt = Date.now()
      const callbackSequence = this.activeCaptureSequence
      this.clearCaptureResetTimer()
      if (err) {
        console.error(`[ScanCamera] capture error: ${JSON.stringify(err)}`)
        this.isCapturing = false
        ToastUtil.error('拍照失败')
        return
      }
      const waitPhotoCost = this.lastCaptureRequestAt > 0 ? Date.now() - this.lastCaptureRequestAt : -1
      console.info(`[ScanCamera][耗时][拍照#${callbackSequence}] photoAvailable到达: 距拍照请求 ${waitPhotoCost}ms`)

      try {
        this.captureStatusText = '正在读取照片...'
        let stageStartAt = Date.now()
        const mainImage = photo.main
        const imageComponent = await mainImage.getComponent(image.ComponentType.JPEG)
        const draftDir = `${FileHelper.getCacheDir()}/scan_drafts`
        await FileHelper.ensureDir(draftDir)
        const filePath = `${draftDir}/${FileHelper.generateFileName('jpg')}`
        await FileHelper.writeFile(filePath, imageComponent.byteBuffer)
        this.logCost(`拍照#${callbackSequence} 读取JPEG并写入缓存`, stageStartAt)
        let processedPath = filePath
        if (this.scanMode === ScanMode.PPT && this.currentSource === 'camera') {
          const latestStableQuad = documentDetectService.getLatestStableQuad()
          const shouldRunPerspective = this.detectionImageReceiver !== null || latestStableQuad !== null
          if (shouldRunPerspective) {
            this.captureStatusText = '正在校正PPT...'
            stageStartAt = Date.now()
            processedPath = await documentDetectService.warpCapturedPhoto(filePath, draftDir)
            this.logCost(`拍照#${callbackSequence} PPT透视校正`, stageStartAt)
          } else {
            console.info(`[ScanCamera][耗时][拍照#${callbackSequence}] 未接入实时检测，跳过照片级边缘重检测`)
          }
          if (processedPath === filePath) {
            this.captureStatusText = '正在裁切PPT...'
            stageStartAt = Date.now()
            processedPath = await this.cropPptImageIfNeeded(filePath, draftDir)
            this.logCost(`拍照#${callbackSequence} PPT兜底裁切`, stageStartAt)
          }
        }

        if (this.scanMode === ScanMode.ID_CARD) {
          this.captureStatusText = '正在处理证件...'
          stageStartAt = Date.now()
          await this.onIdCardPhotoTaken(processedPath)
          this.logCost(`拍照#${callbackSequence} 证件处理`, stageStartAt)
        } else if (this.scanMode === ScanMode.ID_PHOTO) {
          this.captureStatusText = '正在进入证件照编辑...'
          this.onIdPhotoTaken(processedPath)
        } else if (this.scanMode === ScanMode.TEXT_EXTRACT) {
          this.captureStatusText = '正在进入文字识别...'
          this.navigateToTextExtract(processedPath)
        } else if (this.scanMode === ScanMode.EXAM_ERASE) {
          this.captureStatusText = '正在处理试卷...'
          stageStartAt = Date.now()
          await this.onExamErasePhotoTaken(processedPath)
          this.logCost(`拍照#${callbackSequence} 试卷处理`, stageStartAt)
        } else if (this.scanMode === ScanMode.WATERMARK_REMOVE) {
          this.captureStatusText = '正在处理水印...'
          stageStartAt = Date.now()
          await this.onWatermarkRemovePhotoTaken(processedPath)
          this.logCost(`拍照#${callbackSequence} 水印处理`, stageStartAt)
        } else {
          this.capturedImages = [...this.capturedImages, processedPath]
          if (!this.isBatchMode) {
            this.captureStatusText = '正在保存...'
            stageStartAt = Date.now()
            await this.saveCapturedImages([processedPath])
            this.logCost(`拍照#${callbackSequence} 保存文档`, stageStartAt)
          } else {
            ToastUtil.showShort(`已拍摄 ${this.capturedImages.length} 张`)
          }
        }
      } catch (error) {
        console.error(`[ScanCamera] process photo failed: ${JSON.stringify(error)}`)
        ToastUtil.error('照片处理失败')
      } finally {
        this.isCapturing = false
        this.captureStatusText = '拍摄中...'
        this.logCost(`拍照#${callbackSequence} photoAvailable总处理`, callbackStartAt)
        try {
          await photo.release()
        } catch (releaseErr) {
          console.warn(`[ScanCamera] release photo failed: ${JSON.stringify(releaseErr)}`)
        }
      }
    })
  }

  private scheduleCaptureResetTimer(): void {
    this.clearCaptureResetTimer()
    this.captureResetTimer = setTimeout(() => {
      if (this.isCapturing) {
        console.warn('[ScanCamera] 拍照回调超时，已复位拍照状态')
        this.isCapturing = false
        ToastUtil.error('拍照超时，请重试')
      }
      this.captureResetTimer = -1
    }, 8000)
  }

  private clearCaptureResetTimer(): void {
    if (this.captureResetTimer !== -1) {
      clearTimeout(this.captureResetTimer)
      this.captureResetTimer = -1
    }
  }

  private async onExamErasePhotoTaken(filePath: string): Promise<void> {
    if (this.isBatchMode) {
      this.capturedImages = [...this.capturedImages, filePath]
      ToastUtil.showShort(`已拍摄 ${this.capturedImages.length} 张`)
    } else {
      await this.processExamEraseSingle(filePath)
    }
  }

  private async processExamEraseSingle(filePath: string): Promise<void> {
    this.isProcessing = true
    try {
      const imageSource = image.createImageSource(filePath)
      const pixelMap = await imageSource.createPixelMap({
        editable: true,
        desiredPixelFormat: image.PixelMapFormat.RGBA_8888
      })
      imageSource.release()

      const result = await cloudScanService.removeHandwritingWithRetry(pixelMap)
      if (result) {
        const processedPath = `${FileHelper.getCacheDir()}/exam_erase_${Date.now()}.jpg`
        await ImageUtil.saveToFile(result.pixelMap, processedPath)

        const saveResult = await scanDocumentService.save({
          pages: [{ sourcePath: processedPath, originalPath: filePath, filterMode: FilterMode.NONE, skipEnhance: true }],
          title: `试卷擦除_${Date.now()}`,
          docType: DocType.EXAM_ERASE
        })

        router.replaceUrl({
          url: RouterPath.DOCUMENT_DETAIL,
          params: { documentId: saveResult.documentId }
        })
      } else {
        ToastUtil.error('试卷擦除失败')
      }
    } catch (err) {
      console.error(`[ScanCamera] exam erase failed: ${JSON.stringify(err)}`)
      ToastUtil.error('试卷擦除失败')
    } finally {
      this.isProcessing = false
    }
  }

  private async onWatermarkRemovePhotoTaken(filePath: string): Promise<void> {
    console.info(`[ScanCamera] onWatermarkRemovePhotoTaken: start processing ${filePath}`)
    this.isProcessing = true
    try {
      const imageSource = image.createImageSource(filePath)
      const pixelMap = await imageSource.createPixelMap({
        editable: true,
        desiredPixelFormat: image.PixelMapFormat.RGBA_8888
      })
      imageSource.release()
      console.info('[ScanCamera] pixelMap created, calling removeWatermarkWithRetry')

      const result = await cloudScanService.removeWatermarkWithRetry(pixelMap)
      if (result) {
        console.info('[ScanCamera] removeWatermark OK')
        const processedPath = `${FileHelper.getCacheDir()}/watermark_remove_${Date.now()}.jpg`
        await ImageUtil.saveToFile(result.pixelMap, processedPath)
        console.info(`[ScanCamera] Processed image saved to: ${processedPath}`)

        console.info('[ScanCamera] Saving to database as WATERMARK type...')
        const saveResult = await scanDocumentService.save({
          pages: [{ sourcePath: processedPath, originalPath: filePath, filterMode: FilterMode.NONE }],
          title: `去水印_${Date.now()}`,
          docType: DocType.WATERMARK
        })
        console.info(`[ScanCamera] Save success, documentId=${saveResult.documentId}`)

        const routeParams: WatermarkResultParams = {
          imagePath: processedPath,
          originalPath: filePath,
          documentId: saveResult.documentId
        }
        router.pushUrl({
          url: RouterPath.WATERMARK_RESULT,
          params: routeParams
        }, (err) => {
          if (err) {
            console.error(`[ScanCamera] Navigation FAILED: ${err.code} ${err.message}`)
            ToastUtil.error('打开结果页失败')
          } else {
            console.info('[ScanCamera] Navigation SUCCESS')
          }
        })
      } else {
        console.error('[ScanCamera] removeWatermark returned null')
        ToastUtil.error('去水印失败')
      }
    } catch (err) {
      console.error(`[ScanCamera] watermark remove CATCH error: ${JSON.stringify(err)}`)
      ToastUtil.error('去水印失败')
    } finally {
      this.isProcessing = false
    }
  }

  private async releaseCamera(): Promise<void> {
    this.clearCaptureResetTimer()
    this.isCapturing = false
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
      if (this.detectionPreviewOutput) {
        await this.detectionPreviewOutput.release()
        this.detectionPreviewOutput = null
      }
      await this.releaseDetectionReceiver()
      this.photoListenerBound = false
    } catch (err) {
      console.error(`[ScanCamera] release failed: ${JSON.stringify(err)}`)
    }
  }

  // ==================== 扫码功能 ====================

  /**
   * 启动扫码（释放普通相机，初始化 customScan 并开始扫描）
   */
  private async startQrScan(): Promise<void> {
    if (!this.surfaceId || !this.hasPermission) return

    // 先释放普通相机，让出 surface
    await this.releaseCamera()

    if (!this.qrScanInitialized) {
      try {
        customScan.init({
          scanTypes: [scanCore.ScanType.ALL],
          enableMultiMode: true,
          enableAlbum: false
        })
        this.qrScanInitialized = true
      } catch (err) {
        console.error(`[ScanCamera] customScan init failed: ${JSON.stringify(err)}`)
        ToastUtil.error('扫码初始化失败')
        return
      }
    }

    await this.doQrScan()
  }

  /**
   * 执行一次扫码（customScan.start 识别到条码后 resolve）
   */
  private async doQrScan(): Promise<void> {
    if (!this.qrScanInitialized || this.scanMode !== ScanMode.QR_CODE) return

    try {
      this.isQrScanning = true
      this.showQrResult = false

      const viewControl: customScan.ViewControl = {
        width: this.qrSurfaceWidth || 1080,
        height: this.qrSurfaceHeight || 1920,
        surfaceId: this.surfaceId
      }
      const results: Array<scanBarcode.ScanResult> = await customScan.start(viewControl)

      if (results && results.length > 0 && results[0].originalValue) {
        this.handleQrScanResult(results[0])
      }
    } catch (error) {
      const err = error as BusinessError
      console.warn(`[ScanCamera] QR scan: ${err.code} ${err.message}`)
    } finally {
      if (!this.showQrResult) {
        this.isQrScanning = false
      }
    }
  }

  /**
   * 停止扫码并释放 customScan 资源
   */
  private async stopQrScan(): Promise<void> {
    this.isQrScanning = false
    this.showQrResult = false

    if (!this.qrScanInitialized) return

    try {
      await customScan.stop()
      await customScan.release()
    } catch (err) {
      console.warn(`[ScanCamera] stop QR scan: ${JSON.stringify(err)}`)
    }
    this.qrScanInitialized = false
  }

  /** 处理扫码结果 */
  private handleQrScanResult(result: scanBarcode.ScanResult): void {
    const content = result.originalValue
    if (!content) return

    this.isQrScanning = false
    this.qrContent = content
    this.qrType = result.scanType === scanCore.ScanType.QR_CODE ? '二维码' : '条形码'
    this.qrIsUrl = /^(https?:\/\/)?[\w][\w.-]*\.[a-z]{2,}(\/\S*)?$/i.test(content)
    this.showQrResult = true
  }

  /** 继续扫描 */
  private async continueQrScan(): Promise<void> {
    this.showQrResult = false
    await this.doQrScan()
  }

  /** 复制扫码内容到剪贴板 */
  private async copyQrContent(): Promise<void> {
    try {
      const pasteData = pasteboard.createData(pasteboard.MIMETYPE_TEXT_PLAIN, this.qrContent)
      const systemPasteboard = pasteboard.getSystemPasteboard()
      await systemPasteboard.setData(pasteData)
      ToastUtil.success('已复制到剪贴板')
    } catch (err) {
      ToastUtil.error('复制失败')
    }
  }

  /** 打开 URL */
  private async openQrUrl(): Promise<void> {
    let url = this.qrContent
    if (!url.startsWith('http://') && !url.startsWith('https://')) {
      url = 'https://' + url
    }
    try {
      const want: Want = {
        action: 'ohos.want.action.viewData',
        uri: url
      }
      if (this.context) {
        await this.context.startAbility(want)
      }
    } catch (err) {
      ToastUtil.error('打开链接失败')
    }
  }

  /**
   * 从 QR 模式切换到其他模式：停止扫码 → 重新初始化普通相机
   */
  private async switchFromQrMode(): Promise<void> {
    await this.stopQrScan()
    if (this.surfaceId) {
      await this.initCamera()
    }
  }

  // ==================== 扫码功能 END ====================

  private shouldShowBatchToggle(): boolean {
    return !this.addToExisting && (
      this.scanMode === ScanMode.DOCUMENT ||
      this.scanMode === ScanMode.PPT ||
      this.scanMode === ScanMode.WHITEBOARD ||
      this.scanMode === ScanMode.HANDWRITING ||
      this.scanMode === ScanMode.EXAM_ERASE
    )
  }

  private shouldShowBatchPreview(): boolean {
    return this.isBatchMode &&
      this.capturedImages.length > 0 &&
      (
        this.scanMode === ScanMode.DOCUMENT ||
        this.scanMode === ScanMode.PPT ||
        this.scanMode === ScanMode.WHITEBOARD ||
        this.scanMode === ScanMode.HANDWRITING ||
        this.scanMode === ScanMode.EXAM_ERASE
      )
  }

  private getScanDocumentDocType(): DocType | undefined {
    switch (this.scanMode) {
      case ScanMode.PPT:
        return DocType.SCAN_PPT
      case ScanMode.WHITEBOARD:
        return DocType.SCAN_WHITEBOARD
      case ScanMode.HANDWRITING:
        return DocType.SCAN_HANDWRITING
      default:
        return undefined
    }
  }

  private getScanDocumentTitle(): string | undefined {
    switch (this.scanMode) {
      case ScanMode.PPT:
        return `PPT_${Date.now()}`
      case ScanMode.WHITEBOARD:
        return `白板_${Date.now()}`
      case ScanMode.HANDWRITING:
        return `手写板_${Date.now()}`
      default:
        return undefined
    }
  }

  private async cropPptImageIfNeeded(filePath: string, outputDir: string): Promise<string> {
    if (this.scanMode !== ScanMode.PPT || this.currentSource !== 'camera') {
      return filePath
    }
    if (PPT_TEMP_DISABLE_CROP) {
      console.warn('[ScanCamera] 拍PPT裁切已临时停用，当前直接使用原图进入后续增强链路')
      return filePath
    }
    try {
      const imageSource = image.createImageSource(filePath)
      const pixelMap = await imageSource.createPixelMap({
        editable: true,
        desiredPixelFormat: image.PixelMapFormat.RGBA_8888
      })
      imageSource.release()

      const imageInfo = await pixelMap.getImageInfo()
      const sourceWidth = imageInfo.size.width
      const sourceHeight = imageInfo.size.height

      const cropRegion = this.resolveFallbackPptCropRegion(sourceWidth, sourceHeight)
      const croppedPixelMap = await ImageUtil.crop(pixelMap, cropRegion)
      if (!croppedPixelMap) {
        return filePath
      }
      if (await this.isLikelyBlankPptCrop(croppedPixelMap)) {
        console.warn('[ScanCamera] cropPptImageIfNeeded detected blank crop, fallback to original image')
        return filePath
      }

      const croppedPath = `${outputDir}/${FileHelper.generateFileName('jpg')}`
      const saved = await ImageUtil.saveToFile(croppedPixelMap, croppedPath)
      return saved ? croppedPath : filePath
    } catch (err) {
      console.error(`[ScanCamera] cropPptImageIfNeeded failed: ${JSON.stringify(err)}`)
      return filePath
    }
  }

  private async createDetectionPreviewOutput(profile: camera.Profile): Promise<camera.PreviewOutput | null> {
    if (!this.cameraManager) {
      return null
    }
    try {
      const receiverSize: image.Size = {
        width: profile.size.width,
        height: profile.size.height
      }
      this.detectionImageReceiver = image.createImageReceiver(receiverSize, image.ImageFormat.YCBCR_422_SP, 2)
      const detectionSurfaceId = await this.detectionImageReceiver.getReceivingSurfaceId()
      this.detectionFrameCallback = (err: BusinessError): void => {
        if (err) {
          return
        }
        this.handleDetectionFrame()
      }
      this.detectionImageReceiver.on('imageArrival', this.detectionFrameCallback)
      console.info(`[ScanCamera] 文档实时检测帧接收器已创建: ${profile.size.width}x${profile.size.height}, format=${profile.format}`)
      return this.cameraManager.createPreviewOutput(profile, detectionSurfaceId)
    } catch (err) {
      console.warn(`[ScanCamera] 创建文档实时检测输出失败，降级为引导框: ${JSON.stringify(err)}`)
      await this.releaseDetectionReceiver()
      return null
    }
  }

  private resolveFallbackPptCropRegion(sourceWidth: number, sourceHeight: number): CropRegion {
    const safeWidth = Math.max(1, sourceWidth)
    const safeHeight = Math.max(1, sourceHeight)
    const imageRatio = safeWidth / safeHeight
    let cropWidth = Math.floor(safeWidth * 0.92)
    let cropHeight = Math.floor(cropWidth / PPT_FALLBACK_ASPECT_RATIO)

    if (cropHeight > safeHeight * 0.76) {
      cropHeight = Math.floor(safeHeight * 0.76)
      cropWidth = Math.floor(cropHeight * PPT_FALLBACK_ASPECT_RATIO)
    }
    if (imageRatio > PPT_FALLBACK_ASPECT_RATIO * 1.35) {
      cropHeight = Math.floor(safeHeight * 0.88)
      cropWidth = Math.floor(cropHeight * PPT_FALLBACK_ASPECT_RATIO)
    }

    cropWidth = this.clampNumber(cropWidth, 80, safeWidth)
    cropHeight = this.clampNumber(cropHeight, 80, safeHeight)
    const cropX = Math.max(0, Math.floor((safeWidth - cropWidth) / 2))
    const cropY = Math.max(0, Math.floor((safeHeight - cropHeight) * 0.45))
    const region: CropRegion = {
      x: cropX,
      y: cropY,
      width: Math.min(cropWidth, safeWidth - cropX),
      height: Math.min(cropHeight, safeHeight - cropY)
    }
    return region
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
      console.warn(`[ScanCamera] 释放文档实时检测接收器失败: ${JSON.stringify(err)}`)
    }
    this.detectionImageReceiver = null
    this.detectionFrameCallback = null
    this.isDetectionFrameProcessing = false
    this.currentDetectQuad = null
    this.isCurrentDetectQuadStable = false
    this.detectStatusText = '正在实时检测PPT区域'
  }

  private updateDocumentDetectionForMode(): void {
    if (this.scanMode === ScanMode.PPT && this.detectionImageReceiver) {
      documentDetectService.start(DocumentDetectScene.PPT)
      this.currentDetectQuad = this.getFallbackPptQuad()
      this.isCurrentDetectQuadStable = false
      this.detectStatusText = '实时检测已启动，请将PPT完整放入画面'
      return
    }
    documentDetectService.stop()
    this.currentDetectQuad = this.scanMode === ScanMode.PPT ? this.getFallbackPptQuad() : null
    this.isCurrentDetectQuadStable = false
    if (this.scanMode === ScanMode.PPT) {
      this.detectStatusText = '已启用PPT引导框，点击拍照后自动裁切'
    } else {
      this.detectStatusText = '正在实时检测PPT区域'
    }
  }

  private handleDetectionFrame(): void {
    if (this.scanMode !== ScanMode.PPT || !this.detectionImageReceiver || !documentDetectService.isRunning()) {
      return
    }
    if (this.isDetectionFrameProcessing) {
      return
    }
    this.isDetectionFrameProcessing = true
    this.consumeDetectionFrame()
  }

  private async consumeDetectionFrame(): Promise<void> {
    if (!this.detectionImageReceiver) {
      return
    }
    let frame: image.Image | null = null
    try {
      frame = await this.detectionImageReceiver.readLatestImage()
      const width = frame.size.width
      const height = frame.size.height
      const yComponent = await frame.getComponent(image.ComponentType.YUV_Y)
      const compactBuffer = this.copyYPlaneToCompactBuffer(yComponent, width, height)
      const quad = await documentDetectService.detectPreviewFrame(compactBuffer, width, height)
      const mappedQuad = this.mapDetectQuadToPreview(quad)
      this.currentDetectQuad = mappedQuad ? mappedQuad : this.getFallbackPptQuad()
      this.isCurrentDetectQuadStable = documentDetectService.isLatestQuadStable()
      this.updateDetectStatusText(quad, documentDetectService.getState())
    } catch (err) {
      console.warn(`[ScanCamera] 文档实时检测帧处理失败: ${JSON.stringify(err)}`)
      this.currentDetectQuad = this.getFallbackPptQuad()
      this.detectStatusText = '已切换PPT引导框，请继续拍摄'
    } finally {
      if (frame) {
        await frame.release()
      }
      this.isDetectionFrameProcessing = false
    }
  }

  private mapDetectQuadToPreview(quad: DetectQuad | null): DetectQuad | null {
    const viewport = this.getPreviewViewport()
    return PreviewCoordinateMapper.mapQuadToPreview(quad, viewport)
  }

  private getPreviewViewport(): PreviewViewport {
    return PreviewCoordinateMapper.resolveViewport(
      this.previewSurfaceOffsetX,
      this.previewSurfaceOffsetY,
      this.previewSurfaceWidth,
      this.previewSurfaceHeight,
      this.qrSurfaceWidth,
      this.qrSurfaceHeight
    )
  }

  private getPreviewOverlayX(): number {
    return this.getPreviewViewport().x
  }

  private getPreviewOverlayY(): number {
    return this.getPreviewViewport().y
  }

  private getPreviewOverlayWidth(): number {
    return this.getPreviewViewport().width
  }

  private getPreviewOverlayHeight(): number {
    return this.getPreviewViewport().height
  }

  private getFallbackPptQuad(): DetectQuad {
    const viewport = this.getPreviewViewport()
    const contentWidth = viewport.width > 0 ? viewport.width : this.qrSurfaceWidth
    const contentHeight = viewport.height > 0 ? viewport.height : this.qrSurfaceHeight
    const contentRatio = contentWidth > 0 && contentHeight > 0 ? contentWidth / contentHeight : 9 / 16
    let widthRatio = 0.86
    let heightRatio = widthRatio * contentRatio / PPT_FALLBACK_ASPECT_RATIO
    if (heightRatio > 0.58) {
      heightRatio = 0.58
      widthRatio = heightRatio * PPT_FALLBACK_ASPECT_RATIO / Math.max(0.1, contentRatio)
    }
    widthRatio = this.clampNumber(widthRatio, 0.55, 0.92)
    heightRatio = this.clampNumber(heightRatio, 0.24, 0.62)

    const left = (1 - widthRatio) / 2
    const top = Math.max(0.16, (1 - heightRatio) * 0.43)
    const right = Math.min(0.98, left + widthRatio)
    const bottom = Math.min(0.92, top + heightRatio)
    return new DetectQuad(
      new DetectPoint(left, top),
      new DetectPoint(right, top),
      new DetectPoint(right, bottom),
      new DetectPoint(left, bottom),
      0.2,
      Math.round(contentWidth),
      Math.round(contentHeight),
      Date.now()
    )
  }

  private updateDetectStatusText(quad: DetectQuad | null, state: DocumentDetectState): void {
    if (!quad) {
      this.detectStatusText = '正在寻找PPT边缘，请按引导框对准'
      return
    }
    if (state === DocumentDetectState.STABLE) {
      this.detectStatusText = '已锁定PPT区域，拍照后将自动校正'
      return
    }
    if (state === DocumentDetectState.LOST) {
      this.detectStatusText = '检测框短暂丢失，正在恢复'
      return
    }
    if (state === DocumentDetectState.DEGRADED) {
      this.detectStatusText = '实时检测暂不可用，当前将直接保留原图'
      return
    }
    this.detectStatusText = '正在识别PPT区域，请保持画面稳定'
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

  private async isLikelyBlankPptCrop(pixelMap: image.PixelMap): Promise<boolean> {
    try {
      const imageInfo = await pixelMap.getImageInfo()
      const width = imageInfo.size.width
      const height = imageInfo.size.height
      if (width <= 0 || height <= 0) {
        return true
      }

      const sampleStep = Math.max(1, Math.floor(Math.min(width, height) / 160))
      const buffer = new ArrayBuffer(width * height * 4)
      await pixelMap.readPixelsToBuffer(buffer)
      const pixels = new Uint8Array(buffer)

      let sampleCount = 0
      let luminanceSum = 0
      let luminanceSquareSum = 0
      let brightCount = 0

      for (let y = 0; y < height; y += sampleStep) {
        for (let x = 0; x < width; x += sampleStep) {
          const index = (y * width + x) * 4
          const red = pixels[index]
          const green = pixels[index + 1]
          const blue = pixels[index + 2]
          const luminance = red * 0.299 + green * 0.587 + blue * 0.114
          luminanceSum += luminance
          luminanceSquareSum += luminance * luminance
          if (luminance >= 245) {
            brightCount += 1
          }
          sampleCount += 1
        }
      }

      if (sampleCount <= 0) {
        return true
      }

      const mean = luminanceSum / sampleCount
      const variance = luminanceSquareSum / sampleCount - mean * mean
      const brightRatio = brightCount / sampleCount
      console.info(`[ScanCamera] PPT crop stats: mean=${mean}, variance=${variance}, brightRatio=${brightRatio}`)
      return mean >= PPT_BLANK_MEAN_THRESHOLD &&
        variance <= PPT_BLANK_VARIANCE_THRESHOLD &&
        brightRatio >= PPT_BLANK_BRIGHT_PIXEL_RATIO
    } catch (err) {
      console.warn(`[ScanCamera] isLikelyBlankPptCrop failed: ${JSON.stringify(err)}`)
      return false
    }
  }

  private clampNumber(value: number, min: number, max: number): number {
    return Math.max(min, Math.min(max, value))
  }

  private async capture(): Promise<void> {
    const unimplementedModes: number[] = [] // 移除 6

    if (unimplementedModes.includes(this.selectedModeIndex)) {
      ToastUtil.showShort('该功能开发中')
      return
    }

    if (!this.photoOutput) {
      console.warn(`[ScanCamera] capture ignored: photoOutput is null, mode=${this.scanMode}`)
      ToastUtil.error('相机未准备好，请稍后重试')
      return
    }

    if (this.isCapturing) {
      const now = Date.now()
      if (now - this.lastCaptureRequestAt > 8000) {
        console.warn('[ScanCamera] capture state stale, reset before retry')
        this.isCapturing = false
      } else {
        console.info('[ScanCamera] capture ignored: previous capture is still running')
        return
      }
    }

    if (!this.session) {
      console.warn(`[ScanCamera] capture ignored: session is null, mode=${this.scanMode}`)
      ToastUtil.error('相机会话未准备好，请稍后重试')
      return
    }

    this.currentSource = 'camera'
    this.isCapturing = true
    this.captureSequence += 1
    this.activeCaptureSequence = this.captureSequence
    this.captureStatusText = '拍摄中...'
    this.lastCaptureRequestAt = Date.now()
    this.scheduleCaptureResetTimer()
    if (this.scanMode === ScanMode.PPT) {
      ToastUtil.showShort('正在拍照，请保持稳定')
    }
    try {
      const captureCallStartAt = Date.now()
      console.info(`[ScanCamera] capture request: mode=${this.scanMode}, sequence=${this.activeCaptureSequence}`)
      await this.photoOutput.capture({
        quality: camera.QualityLevel.QUALITY_LEVEL_HIGH,
        rotation: camera.ImageRotation.ROTATION_0
      })
      this.logCost(`拍照#${this.activeCaptureSequence} capture调用返回`, captureCallStartAt)
      console.info('[ScanCamera] capture request accepted')
    } catch (err) {
      this.clearCaptureResetTimer()
      console.error(`[ScanCamera] capture failed: ${JSON.stringify(err)}`)
      this.isCapturing = false
      ToastUtil.error('拍照失败')
    }
  }

  private toggleFlash(): void {
    this.flashMode = this.flashMode === FlashMode.OFF ? FlashMode.ON : FlashMode.OFF

    // QR 模式下通过 customScan 控制闪光灯
    if (this.scanMode === ScanMode.QR_CODE && this.qrScanInitialized) {
      try {
        if (this.flashMode === FlashMode.ON) {
          customScan.openFlashLight()
        } else {
          customScan.closeFlashLight()
        }
      } catch (err) {
        console.warn(`[ScanCamera] flash toggle: ${JSON.stringify(err)}`)
      }
    }

    const labels = ['闪光灯关闭', '闪光灯开启']
    ToastUtil.showShort(labels[this.flashMode])
  }

  private navigateToEditor(images: string[], source: ScanSource): void {
    router.pushUrl({
      url: RouterPath.SCAN_EDITOR,
      params: {
        images: images,
        mode: this.scanMode,
        source: source,
        documentId: this.documentId,
        addToExisting: this.addToExisting,
        folderId: this.folderId
      }
    })
  }

  private async navigateToTextExtract(imagePath: string): Promise<void> {
    router.pushUrl({
      url: RouterPath.TEXT_EXTRACT,
      params: { imagePath: imagePath }
    })
  }

  private onCaptureButtonClick(): void {
    console.info(`[ScanCamera] 拍照按钮点击: mode=${this.scanMode}, photoOutputReady=${this.photoOutput !== null}, sessionReady=${this.session !== null}, isCapturing=${this.isCapturing}`)
    this.capture()
  }

  private async handleAlbumImport(): Promise<void> {
    if (!this.imagePicker) {
      return
    }
    this.currentSource = 'album'
    const maxSelect = (this.scanMode === ScanMode.TEXT_EXTRACT || this.scanMode === ScanMode.ID_PHOTO) ? 1 : SCAN_ALBUM_MAX_SELECT_NUMBER
    const result = await this.imagePicker.pickFromGallery({
      maxSelectNumber: maxSelect,
      imageOnly: true
    })
    if (!result.success || result.uris.length === 0) {
      if (result.error) {
        ToastUtil.showShort(result.error)
      }
      return
    }
    if (this.scanMode === ScanMode.TEXT_EXTRACT) {
      this.navigateToTextExtract(result.uris[0])
      return
    }
    if (this.scanMode === ScanMode.ID_PHOTO) {
      router.pushUrl({
        url: RouterPath.ID_PHOTO_CLOTHES_SELECT,
        params: {
          imagePath: result.uris[0],
          specJson: this.currentIdPhotoSpecJson
        }
      })
      return
    }
    // 直接扫描增强并创建文档，跳转到文档详情页
    try {
      this.isProcessing = true
      ToastUtil.showShort('正在导入并增强...')
      const pages: ScanSavePageInput[] = result.uris.map((uri: string): ScanSavePageInput => {
        const page: ScanSavePageInput = { sourcePath: uri, filterMode: FilterMode.AUTO, rotation: 0 }
        return page
      })
      const scanDocTitle = this.getScanDocumentTitle()
      const scanDocType = this.getScanDocumentDocType()
      const saveResult = await scanDocumentService.save({
        pages,
        documentId: this.addToExisting ? this.documentId : undefined,
        addToExisting: this.addToExisting,
        folderId: this.folderId,
        title: scanDocTitle,
        docType: scanDocType
      })
      if (this.addToExisting) {
        router.back()
      } else {
        router.replaceUrl({
          url: RouterPath.DOCUMENT_DETAIL,
          params: { documentId: saveResult.documentId }
        })
      }
    } catch (err) {
      console.error(`[ScanCameraPage] album import failed: ${JSON.stringify(err)}`)
      ToastUtil.error('导入失败')
    } finally {
      this.isProcessing = false
    }
  }

  private async saveCapturedImages(imagePaths: string[]): Promise<void> {
    if (this.isProcessing || imagePaths.length === 0) {
      return
    }

    let targetDocumentSource: DocumentSource | null = null
    if (this.documentId) {
      const targetDocument = await documentService.getDocumentById(this.documentId)
      if (!targetDocument) {
        ToastUtil.error('目标文档不存在')
        return
      }
      if (targetDocument.docType === DocType.PDF) {
        ToastUtil.warning('PDF 文档不支持继续添加')
        return
      }
      targetDocumentSource = targetDocument.source
    }

    const needCloudSave = this.addToExisting && targetDocumentSource === DocumentSource.CLOUD
    if (needCloudSave && !(await sessionManager.isLoggedIn())) {
      this.loginSheetController.show({
        onSuccess: async () => {
          await this.commitCapturedImages(imagePaths)
        }
      })
      return
    }

    await this.commitCapturedImages(imagePaths)
  }

  private async commitCapturedImages(imagePaths: string[]): Promise<void> {
    const isExamErase = this.scanMode === ScanMode.EXAM_ERASE
    const isWatermark = this.scanMode === ScanMode.WATERMARK_REMOVE
    const isSpecialMode = isExamErase || isWatermark
    const scanDocTitle = this.getScanDocumentTitle()
    const scanDocType = this.getScanDocumentDocType()

    const doSave = async (): Promise<void> => {
      this.isProcessing = true
      try {
        const cloudFunction = isExamErase ? 'handwriting_remover' :
          (isWatermark ? 'watermark_remover' : 'auto_select')

        const result = await scanDocumentService.save({
          pages: imagePaths.map((path: string) => {
            const savePage: ScanSavePageInput = {
              sourcePath: path,
              originalPath: isSpecialMode ? path : undefined,
              filterMode: FilterMode.AUTO,
              rotation: 0,
              cloudFunctionOption: cloudFunction
            }
            return savePage
          }),
          documentId: this.documentId || undefined,
          folderId: this.folderId || undefined,
          addToExisting: this.addToExisting,
          title: isExamErase ? `试卷擦除_${Date.now()}` :
            (isWatermark ? `去水印_${Date.now()}` : scanDocTitle),
          docType: isExamErase ? DocType.EXAM_ERASE :
            (isWatermark ? DocType.WATERMARK : scanDocType)
        })

        if (this.addToExisting) {
          ToastUtil.success(result.source === DocumentSource.CLOUD ? '已添加到云端文档' : '已添加到本地文档')
        } else {
          ToastUtil.success(result.source === DocumentSource.CLOUD ? '已保存到云端' : '已保存到本地')
        }

        if (this.addToExisting) {
          router.replaceUrl({
            url: RouterPath.DOCUMENT_DETAIL,
            params: { documentId: result.documentId }
          })
          return
        }

        if (isWatermark) {
          const watermarkParams: WatermarkResultParams = {
            imagePath: imagePaths[0],
            originalPath: imagePaths[0],
            documentId: result.documentId
          }
          router.replaceUrl({
            url: RouterPath.WATERMARK_RESULT,
            params: watermarkParams
          })
          return
        }

        if (this.scanMode === ScanMode.ID_PHOTO) {
          router.replaceUrl({
            url: RouterPath.ID_PHOTO_EDIT,
            params: { documentId: result.documentId }
          })
          return
        }

        router.replaceUrl({
          url: RouterPath.DOCUMENT_DETAIL,
          params: { documentId: result.documentId }
        })
      } catch (err) {
        const errMsg = err instanceof Error ? err.message : JSON.stringify(err)
        console.error(`[ScanCamera] save failed: ${errMsg}`)
        ToastUtil.error(`保存失败: ${errMsg}`)
      } finally {
        if (!this.isBatchMode) {
          this.capturedImages = []
        }
        this.isProcessing = false
      }
    }

    await doSave()
  }

  private async handlePdfImport(): Promise<void> {
    if (this.addToExisting) {
      ToastUtil.warning('PDF 文档不支持继续添加')
      return
    }
    if (!this.imagePicker) {
      return
    }

    const result = await this.imagePicker.pickPdf()
    if (!result.success || result.uris.length === 0) {
      if (result.error) {
        ToastUtil.showShort(result.error)
      }
      return
    }

    const pdfUri = result.uris[0]
    this.currentSource = 'pdf'
    await this.ensureLoggedIn(async () => {
      await this.createPdfDocument(pdfUri)
    })
  }

  private async createPdfDocument(pdfUri: string): Promise<void> {
    this.isProcessing = true
    try {
      const uploaded = await uploadService.uploadFile({
        uri: pdfUri,
        mimeType: 'application/pdf'
      })
      const detail = await cloudDocumentService.createDocumentFromFiles(
        `PDF文档_${Date.now()}`,
        DocType.PDF,
        [{
          url: uploaded.url,
          fileSize: uploaded.fileSize,
          mimeType: uploaded.mimeType
        }],
        this.folderId,
        true
      )
      ToastUtil.success('PDF 导入成功')
      router.replaceUrl({
        url: RouterPath.DOCUMENT_DETAIL,
        params: {
          documentId: detail.document.id
        }
      })
    } catch (err) {
      console.error(`[ScanCamera] import pdf failed: ${JSON.stringify(err)}`)
      ToastUtil.error('PDF 导入失败')
    } finally {
      this.isProcessing = false
    }
  }

  private async ensureLoggedIn(action: () => Promise<void>): Promise<void> {
    if (await sessionManager.isLoggedIn()) {
      await action()
      return
    }

    this.loginSheetController.show({
      onSuccess: async () => {
        await action()
      }
    })
  }

  private async finishBatchCapture(): Promise<void> {
    if (this.capturedImages.length === 0) {
      ToastUtil.warning('请先拍摄或导入图片')
      return
    }
    await this.saveCapturedImages(this.capturedImages)
  }

  private goBack(): void {
    if (this.idCardGalleryFirstPath !== null) {
      this.idCardGalleryFirstPath = null
      ToastUtil.showShort('已取消身份证导入')
      return
    }
    if (this.isIdCardCaptureMode) {
      this.exitIdCardCaptureMode()
      return
    }
    router.back()
  }

  private handleModeClick(index: number): void {
    if (index === this.selectedModeIndex) {
      return
    }
    this.selectMode(index)
  }

  private selectMode(index: number): void {
    const prevIndex = this.selectedModeIndex
    const previousMode = this.modeModes[prevIndex]
    const nextMode = this.modeModes[index]

    // 离开 QR 模式：停止扫码，重新启动普通相机
    if (previousMode === ScanMode.QR_CODE && nextMode !== ScanMode.QR_CODE) {
      this.switchFromQrMode()
    }
    // 切换模式时退出证件拍摄模式
    if (previousMode === ScanMode.ID_CARD && nextMode !== ScanMode.ID_CARD) {
      this.exitIdCardCaptureMode()
    }
    
    // 证件照模式切换前后摄像头
    if (nextMode === ScanMode.ID_PHOTO && previousMode !== ScanMode.ID_PHOTO) {
      this.cameraPosition = camera.CameraPosition.CAMERA_POSITION_FRONT;
      this.releaseCamera().then(() => this.initCamera());
    } else if (previousMode === ScanMode.ID_PHOTO && nextMode !== ScanMode.ID_PHOTO) {
      this.cameraPosition = camera.CameraPosition.CAMERA_POSITION_BACK;
      this.releaseCamera().then(() => this.initCamera());
    }

    this.selectedModeIndex = index
    this.scanMode = this.modeModes[index]
    this.scrollToModeCenter(index, true)
    this.updateIndicatorWidth(index)
    this.updateDocumentDetectionForMode()

    // 进入 QR 模式：启动扫码
    if (nextMode === ScanMode.QR_CODE && this.surfaceId) {
      this.startQrScan()
    }
  }

  private scrollToModeCenter(index: number, animate: boolean): void {
    if (this.scrollViewWidth <= 0 || this.tabWidths[index] <= 0) {
      return
    }
    const tabCenter = this.tabOffsets[index] + this.tabWidths[index] / 2
    const scrollTarget = Math.max(0, tabCenter - this.scrollViewWidth / 2)
    if (animate) {
      this.modeScroller.scrollTo({
        xOffset: scrollTarget,
        yOffset: 0,
        animation: { duration: 250, curve: Curve.EaseOut }
      })
    } else {
      this.modeScroller.scrollTo({ xOffset: scrollTarget, yOffset: 0 })
    }
  }

  private snapToNearestTab(): void {
    if (this.scrollViewWidth <= 0) {
      this.isSnapScrolling = false
      return
    }
    const measuredCount = this.tabWidths.filter((w: number) => w > 0).length
    if (measuredCount < this.modeLabels.length) {
      this.isSnapScrolling = false
      return
    }

    const currentOffset = this.modeScroller.currentOffset()
    const centerX = currentOffset.xOffset + this.scrollViewWidth / 2

    let nearestIndex = 0
    let nearestDist = Infinity
    for (let i = 0; i < this.modeLabels.length; i++) {
      const tabCenter = this.tabOffsets[i] + this.tabWidths[i] / 2
      const dist = Math.abs(tabCenter - centerX)
      if (dist < nearestDist) {
        nearestDist = dist
        nearestIndex = i
      }
    }

    if (nearestIndex !== this.selectedModeIndex) {
      this.selectMode(nearestIndex)
    } else {
      this.scrollToModeCenter(nearestIndex, true)
    }
    setTimeout(() => {
      this.isSnapScrolling = false
    }, 400)
  }

  private updateIndicatorWidth(index: number): void {
    let targetWidth = 72
    if (this.tabWidths[index] > 0) {
      // 这里的 tabWidths[index] 包含了文字宽度 + 两侧一共 32 的 padding
      // 安卓版本逻辑：指示器宽度 += 8dp (两侧各 4dp)
      // 所以对应的鸿蒙逻辑：指示器宽度 = (tabWidths[index] - 32) + 8 = tabWidths[index] - 24
      targetWidth = this.tabWidths[index] - 24
    } else {
      const label = this.modeLabels[index]
      targetWidth = label.length * 16 + 8
    }

    animateTo({ duration: 250, curve: Curve.EaseOut }, () => {
      this.indicatorWidth = targetWidth
    })
  }

  private updateSpacerWidths(): void {
    if (this.scrollViewWidth <= 0) {
      return
    }
    const firstTabWidth = this.tabWidths[0] > 0 ? this.tabWidths[0] : 92
    const lastIndex = this.modeLabels.length - 1
    const lastTabWidth = this.tabWidths[lastIndex] > 0 ? this.tabWidths[lastIndex] : 77
    this.leftSpacerWidth = (this.scrollViewWidth - firstTabWidth) / 2
    this.rightSpacerWidth = (this.scrollViewWidth - lastTabWidth) / 2
  }

  // ===== 证件扫描方法 =====

  private enterIdCardCaptureMode(): void {
    // 检查用户是否已选择证件类型
    if (!this.cardTypeSelected) {
      ToastUtil.showShort('请先选择证件类型')
      return
    }
    
    this.isIdCardCaptureMode = true
    this.idCardSide = 1
    this.idCardCapturedPaths = []
  }

  private exitIdCardCaptureMode(): void {
    this.isIdCardCaptureMode = false
    this.cardTypeSelected = false  // 退出拍摄模式时重置选择状态
    this.idCardSide = 1
    this.idCardCapturedPaths = []
    this.idCardGalleryFirstPath = null
  }

  private setCardType(index: number): void {
    this.cardTypeIndex = index
    this.cardTypeSelected = true  // 用户已选择证件类型
    this.idCardSide = 1
    this.idCardCapturedPaths = []
  }

  private async onIdCardPhotoTaken(filePath: string): Promise<void> {
    this.idCardCapturedPaths = [...this.idCardCapturedPaths, filePath]
    if (this.cardTypeIndex === 1 && this.idCardSide === 1) {
      this.idCardSide = 2
      ToastUtil.showShort('国徽面已拍摄，请拍摄人像面')
    } else {
      await this.processIdCardAndNavigateToPreview()
    }
  }

  private async processIdCardAndNavigateToPreview(): Promise<void> {
    this.isProcessing = true
    try {
      const result = await idCardService.processAndSave(this.idCardCapturedPaths, this.cardTypeIndex)
      if (result.success) {
        router.replaceUrl({
          url: RouterPath.ID_CARD_PREVIEW,
          params: { docId: result.id, title: result.title }
        })
      } else {
        ToastUtil.error('保存失败')
      }
    } catch (err) {
      const errMsg = err instanceof Error ? err.message : JSON.stringify(err)
      console.error(`[ScanCamera] ID card save failed: ${errMsg}`)
      ToastUtil.error(errMsg || '处理失败')
    } finally {
      this.isProcessing = false
      this.exitIdCardCaptureMode()
    }
  }

  private async handleIdCardGalleryImport(): Promise<void> {
    if (!this.imagePicker) return
    
    // 检查用户是否已选择证件类型
    if (!this.cardTypeSelected) {
      ToastUtil.showShort('请先选择证件类型')
      return
    }
    
    if (this.cardTypeIndex === 1) {
      if (this.idCardGalleryFirstPath === null) {
        ToastUtil.showShort('请选择身份证国徽面')
      }
      await this.handleIdCardGalleryImportStep()
    } else {
      await this.handleIdCardSingleGalleryImport()
    }
  }

  private async handleIdCardGalleryImportStep(): Promise<void> {
    const result = await this.imagePicker!.pickFromGallery({ maxSelectNumber: 1, imageOnly: true })
    if (!result.success || result.uris.length === 0) return

    this.isProcessing = true
    try {
      const draftDir = `${FileHelper.getCacheDir()}/idcard_drafts`
      await FileHelper.ensureDir(draftDir)
      const filePath = `${draftDir}/${FileHelper.generateFileName('jpg')}`
      await FileHelper.copyFile(result.uris[0], filePath)

      if (this.idCardGalleryFirstPath === null) {
        this.idCardGalleryFirstPath = filePath
        this.isProcessing = false
        ToastUtil.showShort('国徽面已选择，请继续选择人像面')
        await this.handleIdCardGalleryImportStep()
      } else {
        const firstPath = this.idCardGalleryFirstPath!
        this.idCardGalleryFirstPath = null
        this.idCardCapturedPaths = [firstPath, filePath]
        await this.processIdCardAndNavigateToPreview()
      }
    } catch (err) {
      console.error(`[ScanCamera] ID card gallery import failed: ${JSON.stringify(err)}`)
      this.idCardGalleryFirstPath = null
      this.isProcessing = false
      ToastUtil.error('导入失败')
    }
  }

  private async handleIdCardSingleGalleryImport(): Promise<void> {
    const result = await this.imagePicker!.pickFromGallery({ maxSelectNumber: 1, imageOnly: true })
    if (!result.success || result.uris.length === 0) return

    this.isProcessing = true
    try {
      const draftDir = `${FileHelper.getCacheDir()}/idcard_drafts`
      await FileHelper.ensureDir(draftDir)
      const filePath = `${draftDir}/${FileHelper.generateFileName('jpg')}`
      await FileHelper.copyFile(result.uris[0], filePath)

      this.idCardCapturedPaths = [filePath]
      await this.processIdCardAndNavigateToPreview()
    } catch (err) {
      console.error(`[ScanCamera] ID card gallery import failed: ${JSON.stringify(err)}`)
      this.isProcessing = false
      ToastUtil.error('导入失败')
    }
  }

  private getIdCardCaptureTitle(): string {
    if (this.cardTypeIndex === 1) {
      return this.idCardSide === 1 ? '证件拍摄 1/2 · 国徽面' : '证件拍摄 2/2 · 人像面'
    }
    const names: string[] = ['通用证件', '身份证', '银行卡', '户口本']
    return `${names[this.cardTypeIndex]} 1/1 · 标准`
  }

  private getIdCardCaptureHint(): string {
    if (this.cardTypeIndex === 1) {
      return this.idCardSide === 1 ? '请将国徽对准中央区域' : '请将人像对准中央区域'
    }
    const hints: string[] = ['请将证件完整置于框内', '', '请将银行卡完整置于框内', '请将户口本完整置于框内']
    return hints[this.cardTypeIndex] || '请将证件完整置于框内'
  }

  private getGuideFrameWidth(): string {
    const config = GUIDE_CONFIGS[this.cardTypeIndex] || GUIDE_CONFIGS[0]
    return `${config.widthPercent * 100}%`
  }

  private getGuideFrameAspectRatio(): number {
    const config = GUIDE_CONFIGS[this.cardTypeIndex] || GUIDE_CONFIGS[0]
    return config.aspectRatio
  }

  private getIdCardPreviewImage(): Resource {
    switch (this.cardTypeIndex) {
      case 1: return $r('app.media.ic_id_card')
      case 2: return $r('app.media.ic_bank_card')
      case 3: return $r('app.media.ic_house_hold')
      default: return $r('app.media.z_general')
    }
  }

  build() {
    Stack({ alignContent: Alignment.Bottom }) {
      if (this.hasPermission) {
        XComponent({
          id: 'scanCameraPreview',
          type: XComponentType.SURFACE,
          controller: this.xComponentController
        })
          .width('100%')
          .height('100%')
          .onLoad(async () => {
            const surfaceLoadStartAt = Date.now()
            console.info('[ScanCamera][耗时] XComponent onLoad 开始')
            this.logSincePage('XComponent onLoad 开始')
            this.surfaceId = this.xComponentController.getXComponentSurfaceId()
            try {
              const rect = this.xComponentController.getXComponentSurfaceRect()
              this.previewSurfaceOffsetX = rect.offsetX ? rect.offsetX : 0
              this.previewSurfaceOffsetY = rect.offsetY ? rect.offsetY : 0
              this.qrSurfaceWidth = rect.surfaceWidth
              this.qrSurfaceHeight = rect.surfaceHeight
            } catch (_) {
              // fallback: use default dimensions
            }
            this.logCost('XComponent surface 准备', surfaceLoadStartAt)
            this.logSincePage('XComponent surface 准备完成')
            if (this.scanMode === ScanMode.QR_CODE) {
              await this.startQrScan()
            } else {
              const initFromLoadStartAt = Date.now()
              await this.initCamera()
              this.logCost('XComponent onLoad 等待相机初始化', initFromLoadStartAt)
            }
          })
      } else {
        Column() {
          Text('相机未授权，仍可从相册或 PDF 导入')
            .fontSize(15)
            .fontColor('#E9ECF1')
            .textAlign(TextAlign.Center)
          Button('开启相机权限')
            .type(ButtonType.Capsule)
            .backgroundColor('#2B6DF8')
            .fontColor(Color.White)
            .margin({ top: 20 })
            .onClick(() => this.handlePermissionButtonClick())
        }
        .width('100%')
        .height('100%')
        .justifyContent(FlexAlign.Center)
        .alignItems(HorizontalAlign.Center)
        .backgroundColor('#111315')
      }

      Column({ space: 0 }) {
        Row() {
          Image($r('app.media.ic_close'))
            .width(40)
            .height(40)
            .padding(8)
            .fillColor(Color.White)
            .onClick(() => this.goBack())

          Image($r('app.media.camera_logo'))
            .height(24)
            .objectFit(ImageFit.Contain)
            .margin({ left: 8 })

          Blank()

          Image(this.flashMode === FlashMode.OFF ? $r('app.media.ic_flash_off') : $r('app.media.ic_flash_on'))
            .width(40)
            .height(40)
            .padding(8)
            .fillColor(Color.White)
            .onClick(() => this.toggleFlash())
        }
        .width('100%')
        .padding({ left: 16, right: 16, top: this.topSafeHeight + 16, bottom: 24 })
        .backgroundColor('#000000')

        // ===== 中间内容区域 (动态切换) =====
        Stack({ alignContent: Alignment.Top }) {
          if (this.scanMode === ScanMode.ID_CARD) {
            if (this.isIdCardCaptureMode) {
              this.IdCardCaptureGuideArea()
            } else {
              this.IdCardSelectionArea()
            }
          } else if (this.scanMode === ScanMode.PPT) {
            this.PptCaptureGuideArea()
          } else if (this.scanMode === ScanMode.ID_PHOTO) {
            this.IdPhotoCaptureGuideArea()
          } else if (this.scanMode === ScanMode.QR_CODE) {
            this.QrCodeCaptureGuideArea()
          } else if (this.scanMode === ScanMode.TEXT_EXTRACT) {
            this.TextExtractCaptureGuideArea()
          } else {
            // 普通模式/文档模式/试卷擦除
            Column() {
              if (this.shouldShowBatchToggle()) {
                this.DocumentPageModeToggle()
              }
              Blank()
            }
            .width('100%')
            .height('100%')
            .alignItems(HorizontalAlign.Center)
          }

        }
        .width('100%')
        .layoutWeight(1)

        // ===== 底部控制面板 (共享) =====
        Column() {
          if (!this.addToExisting) {
            // 共享的模式滚轮
            this.ModeRollerArea()
          }

          // 根据模式显示不同的操作按钮区
          if (this.scanMode === ScanMode.QR_CODE) {
            this.QrCaptureControlArea()
          } else if (this.scanMode === ScanMode.ID_PHOTO) {
            this.IdPhotoCaptureControlArea()
          } else if (this.scanMode === ScanMode.ID_CARD && this.isIdCardCaptureMode) {
            this.IdCardCaptureControlArea()
          } else if (this.scanMode === ScanMode.ID_CARD) {
            this.IdCardSelectionControlArea()
          } else {
            this.DocumentCaptureControlArea()
          }
        }
        .width('100%')
        .padding({ top: 16, bottom: 16 })
        .backgroundColor('#000000')
      }
      .width('100%')
      .height('100%')

      if (this.scanMode === ScanMode.PPT && this.hasPermission) {
        DocumentDetectOverlay({
          quad: this.currentDetectQuad,
          isStable: this.isCurrentDetectQuadStable,
          statusText: this.detectStatusText,
          previewX: this.getPreviewOverlayX(),
          previewY: this.getPreviewOverlayY(),
          previewWidth: this.getPreviewOverlayWidth(),
          previewHeight: this.getPreviewOverlayHeight()
        })
          .width('100%')
          .height('100%')
          .hitTestBehavior(HitTestMode.None)
      }

      if (this.shouldShowBatchPreview()) {
        Column() {
          // 堆叠缩略图区域（点击进入预览）
          Stack({ alignContent: Alignment.TopStart }) {
            // 底层卡片（>=3张时显示）
            if (this.capturedImages.length >= 3) {
              Column()
                .width(48)
                .height(64)
                .backgroundColor(Color.White)
                .borderRadius(6)
                .opacity(0.4)
                .offset({ x: 8, y: 8 })
            }

            // 中层卡片（>=2张时显示）
            if (this.capturedImages.length >= 2) {
              Column()
                .width(48)
                .height(64)
                .backgroundColor(Color.White)
                .borderRadius(6)
                .opacity(0.6)
                .offset({ x: 4, y: 4 })
            }

            // 顶层卡片（最新拍摄的缩略图）
            Image(ThumbnailResolver.toFileUri(this.capturedImages[this.capturedImages.length - 1]))
              .width(48)
              .height(64)
              .objectFit(ImageFit.Cover)
              .borderRadius(6)
              .border({ width: 2, color: Color.White })

            // 数量角标
            Text(`${this.capturedImages.length}`)
              .width(20)
              .height(20)
              .backgroundColor('#FF4D4F')
              .fontColor(Color.White)
              .fontSize(11)
              .fontWeight(FontWeight.Bold)
              .textAlign(TextAlign.Center)
              .borderRadius(10)
              .position({ x: 38, y: -8 })
          }
          .onClick(() => {
            this.showCartPreview = true
          })

          // 完成按钮（圆角矩形，位于堆叠下方）
          Text('完成')
            .width(56)
            .height(28)
            .backgroundColor('#2B6DF8')
            .fontColor(Color.White)
            .fontSize(12)
            .fontWeight(FontWeight.Bold)
            .textAlign(TextAlign.Center)
            .borderRadius(8)
            .margin({ top: 8 })
            .onClick(() => this.finishBatchCapture())
        }
        .alignItems(HorizontalAlign.Center)
        .position({ bottom: 140, right: 16 })
      }

      if (this.isCapturing || this.isProcessing) {
        Column() {
          Image($r('app.media.loading'))
            .width(120)
            .height(120)
            .objectFit(ImageFit.Contain)
          Text(this.isProcessing ? '正在处理...' : this.captureStatusText)
            .fontSize(16)
            .fontColor(Color.White)
            .margin({ top: 16 })
        }
        .width('100%')
        .height('100%')
        .backgroundColor('#CC000000')
        .justifyContent(FlexAlign.Center)
        .alignItems(HorizontalAlign.Center)
        .onClick(() => {}) // 拦截点击事件
      }

      // 扫码结果面板
      if (this.showQrResult) {
        this.QrResultPanel()
      }

      // 购物车预览面板
      if (this.showCartPreview) {
        this.CartPreviewPanel()
      }
    }
    .width('100%')
    .height('100%')
    .backgroundColor('#000000')
    .expandSafeArea([SafeAreaType.SYSTEM], [SafeAreaEdge.TOP, SafeAreaEdge.BOTTOM])
  }

  @Builder
  ModeRollerArea() {
    Stack({ alignContent: Alignment.Bottom }) {
      Scroll(this.modeScroller) {
        Row() {
          Row().width(this.leftSpacerWidth)

          ForEach(this.modeLabels, (label: string, index: number) => {
            Text(label)
              .fontSize(this.selectedModeIndex === index ? 16 : 15)
              .fontColor(this.selectedModeIndex === index ? '#FFFFFF' : '#80FFFFFF')
              .padding({ left: 16, right: 16, top: 8, bottom: 8 })
              .onClick(() => this.handleModeClick(index))
              .onAreaChange((_: Area, newArea: Area) => {
                this.tabWidths[index] = newArea.width as number
                this.tabOffsets[index] = (newArea.position as Position).x as number
                if (index === this.selectedModeIndex) {
                  this.updateIndicatorWidth(index)
                }
                if (index === 0 || index === this.modeLabels.length - 1) {
                  this.updateSpacerWidths()
                }
              })
          }, (label: string) => label)

          Row().width(this.rightSpacerWidth)
        }
        .padding({ bottom: 12 })
      }
      .scrollable(ScrollDirection.Horizontal)
      .scrollBar(BarState.Off)
      .width('100%')
      .onScrollStop(() => {
        if (!this.isSnapScrolling) {
          this.isSnapScrolling = true
          this.snapToNearestTab()
        }
      })
      .onAreaChange((_: Area, newArea: Area) => {
        const newWidth = newArea.width as number
        if (newWidth > 0) {
          this.scrollViewWidth = newWidth
          this.updateSpacerWidths()
          if (!this.initialScrollDone) {
            this.initialScrollDone = true
            setTimeout(() => {
              this.scrollToModeCenter(this.selectedModeIndex, false)
            }, 200)
          }
        }
      })

      Row()
        .width(this.indicatorWidth)
        .height(3)
        .backgroundColor('#FFFFFF')
        .borderRadius(1.5)
        .margin({ bottom: 4 })
    }
    .width('100%')
    .margin({ bottom: 16 })
  }

  @Builder
  PptCaptureGuideArea() {
    Column() {
      if (this.shouldShowBatchToggle()) {
        this.DocumentPageModeToggle()
      }

      Blank()

      Blank()
    }
    .width('100%')
    .height('100%')
    .alignItems(HorizontalAlign.Center)
  }

  @Builder
  DocumentPageModeToggle() {
    Row() {
      Row() {
        Image($r('app.media.single_page_icon'))
          .width(20)
          .height(20)
        Text('单页')
          .fontSize(13)
          .fontColor(this.isBatchMode ? '#80FFFFFF' : Color.White)
          .margin({ left: 2 })
      }
      .padding({ left: 10, right: 12, top: 4, bottom: 4 })
      .height(30)
      .backgroundColor(this.isBatchMode ? Color.Transparent : '#0951EB')
      .borderRadius(6)
      .onClick(() => { this.isBatchMode = false })

      Row() {
        Image($r('app.media.muti_page_icon'))
          .width(20)
          .height(20)
        Text('多页')
          .fontSize(13)
          .fontColor(this.isBatchMode ? Color.White : '#80FFFFFF')
          .margin({ left: 2 })
      }
      .padding({ left: 10, right: 12, top: 4, bottom: 4 })
      .height(30)
      .backgroundColor(this.isBatchMode ? '#0951EB' : Color.Transparent)
      .borderRadius(6)
      .onClick(() => { this.isBatchMode = true })
    }
    .backgroundColor('#80545454')
    .padding(2)
    .borderRadius(6)
    .margin({ top: 12 })
  }

  @Builder
  DocumentCaptureControlArea() {
    Row() {
      if (!this.addToExisting && (this.scanMode === ScanMode.DOCUMENT)) {
        Column() {
          Image($r('app.media.ic_pdf_dark')).width(36).height(36)
          Text('导入pdf').fontSize(12).fontColor(Color.White).margin({ top: 4 })
        }
        .onClick(() => this.handlePdfImport())
        .width(60)
      } else {
        Column().width(60)
      }

      Stack() {
        Circle().width(72).height(72).fill(Color.Transparent).strokeWidth(4).stroke('#FFFFFF')
        Circle().width(56).height(56).fill('#FFFFFF')
      }
      .onClick(() => this.onCaptureButtonClick())

      if (this.scanMode === ScanMode.QR_CODE) {
        Column().width(60)
      } else {
        Column() {
          Image($r('app.media.ic_album_dark')).width(36).height(36)
          Text('相册导入').fontSize(12).fontColor(Color.White).margin({ top: 4 })
        }
        .onClick(() => this.handleAlbumImport())
        .width(60)
      }
    }
    .width('100%')
    .height(80)
    .padding({ left: 32, right: 32 })
    .justifyContent(FlexAlign.SpaceBetween)
    .alignItems(VerticalAlign.Center)
  }

  @Builder
  QrCaptureControlArea() {
    Row() {
      // 左侧占位
      Column().width(60)

      // 中间：扫码状态指示（无拍照按钮，自动扫描）
      Column() {
        if (this.isQrScanning) {
          Stack() {
            Circle().width(72).height(72).fill(Color.Transparent).strokeWidth(4).stroke('#80FFFFFF')
            LoadingProgress().width(36).height(36).color(Color.White)
          }
        } else {
          Stack() {
            Circle().width(72).height(72).fill(Color.Transparent).strokeWidth(4).stroke('#FFFFFF')
            Circle().width(56).height(56).fill('#FFFFFF')
          }
          .onClick(() => {
            if (this.showQrResult) {
              this.continueQrScan()
            } else {
              this.startQrScan()
            }
          })
        }
      }

      // 右侧占位
      Column().width(60)
    }
    .width('100%')
    .height(80)
    .padding({ left: 32, right: 32 })
    .justifyContent(FlexAlign.SpaceBetween)
    .alignItems(VerticalAlign.Center)
  }

  @Builder
  QrCodeCaptureGuideArea() {
    Flex({ direction: FlexDirection.Column, alignItems: ItemAlign.Center, justifyContent: FlexAlign.SpaceBetween }) {
      // 扫描框区域
      Column() {
        Stack() {
          this.QrCornerMarks()
        }
        .width(280)
        .height(280)
      }
      .margin({ top: 100 })

      // 提示信息区域
      Column() {
        Column() {
          Text('扫二维码/商品码/快递码')
            .fontSize(16)
            .fontColor(Color.White)
            .fontWeight(FontWeight.Bold)

          Text('请确认二维码正规性后再扫描，谨防欺诈等违规信息')
            .fontSize(12)
            .fontColor('#CCFFFFFF')
            .margin({ top: 6 })
            .textAlign(TextAlign.Center)
        }
        .width('85%')
        .padding(16)
        .backgroundColor('#66000000')
        .backgroundBlurStyle(BlurStyle.Thin)
        .borderRadius(12)
      }
      .margin({ bottom: 40 })
    }
    .width('100%')
    .height('100%')
  }

  @Builder
  QrCornerMarks() {
    Stack() {
      // 左上
      Row().width(40).height(3).backgroundColor(Color.White).position({ left: 0, top: 0 })
      Row().width(3).height(40).backgroundColor(Color.White).position({ left: 0, top: 0 })
      // 右上
      Row().width(40).height(3).backgroundColor(Color.White).position({ right: 0, top: 0 })
      Row().width(3).height(40).backgroundColor(Color.White).position({ right: 0, top: 0 })
      // 左下
      Row().width(40).height(3).backgroundColor(Color.White).position({ left: 0, bottom: 0 })
      Row().width(3).height(40).backgroundColor(Color.White).position({ left: 0, bottom: 0 })
      // 右下
      Row().width(40).height(3).backgroundColor(Color.White).position({ right: 0, bottom: 0 })
      Row().width(3).height(40).backgroundColor(Color.White).position({ right: 0, bottom: 0 })
    }
    .width('100%')
    .height('100%')
  }

  @Builder
  CartPreviewPanel() {
    Column() {
      // 顶部标题栏
      Row() {
        Text('已拍摄照片')
          .fontSize(17)
          .fontWeight(FontWeight.Bold)
          .fontColor(Color.White)

        Blank()

        Text(`${this.capturedImages.length}张`)
          .fontSize(14)
          .fontColor('#80FFFFFF')
          .margin({ right: 12 })

        Image($r('app.media.ic_close'))
          .fillColor(Color.White)
          .width(24)
          .height(24)
          .onClick(() => {
            this.showCartPreview = false
          })
      }
      .width('100%')
      .padding({ left: 20, right: 20, top: 16, bottom: 12 })

      // 图片网格列表
      Scroll() {
        Flex({ wrap: FlexWrap.Wrap, justifyContent: FlexAlign.Start }) {
          ForEach(this.capturedImages, (imagePath: string, index: number) => {
            Stack({ alignContent: Alignment.TopEnd }) {
              Image(ThumbnailResolver.toFileUri(imagePath))
                .width('100%')
                .height('100%')
                .objectFit(ImageFit.Cover)
                .borderRadius(8)

              // 删除按钮
              Column() {
                Image($r('app.media.ic_close'))
                  .fillColor(Color.White)
                  .width(12)
                  .height(12)
              }
              .width(22)
              .height(22)
              .backgroundColor('#CC000000')
              .borderRadius(11)
              .justifyContent(FlexAlign.Center)
              .alignItems(HorizontalAlign.Center)
              .margin({ top: 4, right: 4 })
              .onClick(() => {
                this.capturedImages.splice(index, 1)
                if (this.capturedImages.length === 0) {
                  this.showCartPreview = false
                }
              })

              // 页码
              Text(`${index + 1}`)
                .fontSize(11)
                .fontColor(Color.White)
                .backgroundColor('#80000000')
                .padding({ left: 6, right: 6, top: 2, bottom: 2 })
                .borderRadius(4)
                .position({ left: 4, bottom: 4 })
            }
            .width('30%')
            .aspectRatio(0.75)
            .margin({ left: '1.5%', right: '1.5%', bottom: 12 })
          }, (imagePath: string, index: number) => `${imagePath}_${index}`)
        }
        .width('100%')
        .padding({ left: 12, right: 12 })
      }
      .layoutWeight(1)
      .scrollBar(BarState.Off)

      // 底部操作栏
      Row() {
        Button('清空全部')
          .type(ButtonType.Normal)
          .height(44)
          .fontSize(14)
          .fontColor('#FF4D4F')
          .backgroundColor('#33FF4D4F')
          .borderRadius(22)
          .layoutWeight(1)
          .onClick(() => {
            this.capturedImages = []
            this.showCartPreview = false
          })

        Column().width(12)

        Button('完成')
          .type(ButtonType.Normal)
          .height(44)
          .fontSize(14)
          .fontColor(Color.White)
          .backgroundColor('#2B6DF8')
          .borderRadius(22)
          .layoutWeight(1)
          .onClick(() => {
            this.showCartPreview = false
            this.finishBatchCapture()
          })
      }
      .width('100%')
      .padding({ left: 20, right: 20, top: 12, bottom: 34 })
    }
    .width('100%')
    .height('100%')
    .backgroundColor('#E6000000')
    .expandSafeArea([SafeAreaType.SYSTEM], [SafeAreaEdge.TOP, SafeAreaEdge.BOTTOM])
    .onClick(() => {}) // 拦截点击
  }

  @Builder
  QrResultPanel() {
    Column() {
      Column() {
        Image($r('app.media.scan_success'))
          .width(120)
          .height(120)
          .margin({ top: 32 })

        Text('扫描成功')
          .fontSize(20)
          .fontWeight(FontWeight.Bold)
          .fontColor('#FFFFFF')
          .margin({ top: 16 })

        Text(this.qrType)
          .fontSize(12)
          .fontColor('#FFFFFF')
          .backgroundColor('#007AFF')
          .padding({ left: 12, right: 12, top: 4, bottom: 4 })
          .borderRadius(12)
          .margin({ top: 12 })

        Row() {
          Text('扫描内容')
            .fontSize(14)
            .fontColor('#999999')
        }
        .width('100%')
        .justifyContent(FlexAlign.Start)
        .margin({ top: 24 })

        Row() {
          Text(this.qrContent)
            .fontSize(14)
            .fontColor('#333333')
            .maxLines(3)
            .textOverflow({ overflow: TextOverflow.Ellipsis })
            .layoutWeight(1)
            .lineHeight(20)

          Image($r('app.media.ic_copy'))
            .width(40)
            .height(40)
            .padding(8)
            .fillColor('#999999')
            .onClick(() => this.copyQrContent())
        }
        .width('100%')
        .backgroundColor('#FFFFFF')
        .borderRadius(8)
        .padding(14)
        .margin({ top: 10 })
        .alignItems(VerticalAlign.Center)

        Row({ space: 16 }) {
          Button('重新扫描')
            .type(ButtonType.Normal)
            .layoutWeight(1)
            .height(46)
            .fontSize(15)
            .fontColor('#007AFF')
            .backgroundColor('#FFFFFF')
            .borderWidth(1)
            .borderColor('#007AFF')
            .borderRadius(12)
            .onClick(() => this.continueQrScan())

          Button('扫描完成')
            .type(ButtonType.Normal)
            .layoutWeight(1)
            .height(46)
            .fontSize(15)
            .fontWeight(FontWeight.Bold)
            .fontColor('#FFFFFF')
            .backgroundColor('#007AFF')
            .borderRadius(12)
            .onClick(() => {
              this.showQrResult = false
              this.isQrScanning = false
            })
        }
        .width('100%')
        .margin({ top: 28, bottom: 32 })
      }
      .width(320)
      .padding({ left: 24, right: 24 })
      .backgroundColor('#CC181818')
      .borderRadius(16)
    }
    .width('100%')
    .height('100%')
    .backgroundColor('#80000000')
    .justifyContent(FlexAlign.Center)
    .alignItems(HorizontalAlign.Center)
    .onClick(() => {}) // 拦截穿透
  }

  @Builder
  TextExtractCaptureGuideArea() {
    Flex({ direction: FlexDirection.Column, alignItems: ItemAlign.Center }) {
      Row() {
        Image($r('app.media.ic_info_yellow'))
          .width(18)
          .height(18)
        Text('对准文字拍照识别')
          .fontSize(14)
          .fontColor(Color.White)
          .margin({ left: 8 })
      }
      .padding({ left: 18, right: 18, top: 10, bottom: 10 })
      .backgroundColor('#66000000')
      .borderRadius(20)
      .margin({ top: 16 })
    }
    .width('100%')
    .height('100%')
  }

  @Builder
  IdCardSelectionControlArea() {
    Row() {
      // 左侧空白 (占位保持 shutter 居中)
      Column().width(60)

      // 中间：拍照按钮
      Stack() {
        Circle().width(72).height(72).fill(Color.Transparent).strokeWidth(4).stroke('#FFFFFF')
        Circle().width(56).height(56).fill('#FFFFFF')
      }
      .onClick(() => this.onCaptureButtonClick())

      // 右侧：相册导入
      Column() {
        Image($r('app.media.ic_album_dark'))
          .width(36)
          .height(36)
        Text('相册导入')
          .fontSize(12)
          .fontColor(Color.White)
          .margin({ top: 4 })
      }
      .onClick(() => this.handleIdCardGalleryImport())
      .width(60)
    }
    .width('100%')
    .height(80)
    .padding({ left: 32, right: 32 })
    .justifyContent(FlexAlign.SpaceBetween)
    .alignItems(VerticalAlign.Center)
  }

  @Builder
  IdCardCaptureControlArea() {
    Row() {
      // 左侧：返回按钮
      Column() {
        Image($r('app.media.ic_back'))
          .width(32)
          .height(32)
        Text('返回')
          .fontSize(10)
          .fontColor(Color.White)
          .margin({ top: 4 })
      }
      .width(60)
      .height(60)
      .justifyContent(FlexAlign.Center)
      .alignItems(HorizontalAlign.Center)
      .onClick(() => this.exitIdCardCaptureMode())

      // 中间：拍照按钮
      Stack() {
        Circle().width(72).height(72).fill(Color.Transparent).strokeWidth(4).stroke('#FFFFFF')
        Circle().width(56).height(56).fill('#FFFFFF')
      }
      .onClick(() => this.onCaptureButtonClick())

      // 右侧：相册导入
      Column() {
        Image($r('app.media.ic_album_dark'))
          .width(32)
          .height(32)
        Text('相册导入')
          .fontSize(10)
          .fontColor(Color.White)
          .margin({ top: 4 })
      }
      .width(60)
      .height(60)
      .justifyContent(FlexAlign.Center)
      .alignItems(HorizontalAlign.Center)
      .onClick(() => this.handleIdCardGalleryImport())
    }
    .width('100%')
    .height(80)
    .padding({ left: 32, right: 32 })
    .justifyContent(FlexAlign.SpaceBetween)
    .alignItems(VerticalAlign.Center)
  }


  @Builder
  ActionButton(title: string, backgroundColor: ResourceColor, textColor: ResourceColor, onClick: () => void) {
    Column() {
      Text(title)
        .fontSize(14)
        .fontWeight(FontWeight.Medium)
        .fontColor(textColor)
    }
    .width(72)
    .height(46)
    .backgroundColor(backgroundColor)
    .borderRadius(18)
    .justifyContent(FlexAlign.Center)
    .alignItems(HorizontalAlign.Center)
    .onClick(onClick)
  }

  // ===== 证件类型选择视图 =====
  @Builder
  IdCardSelectionArea() {
    Column() {
      Blank().layoutWeight(1.8) // 增加顶部权重，将主体下移

      // 证件预览卡片
      Column() {
        if (this.cardTypeIndex === 0) {
          Column() {
            Image($r('app.media.ic_id_simgle'))
              .width(70) // 缩小宽度
              .height(120) // 缩小高度
              .objectFit(ImageFit.Contain)
          }
          .width(100)
          .height(150)
          .backgroundColor('#FFFFFF')
          .borderRadius(8)
          .justifyContent(FlexAlign.Center)
          .alignItems(HorizontalAlign.Center)
        } else {
          Image(this.getIdCardPreviewImage())
            .width('100%')
            .height('100%')
            .objectFit(ImageFit.Contain)
        }
      }
      .width(300)
      .height(190)
      .backgroundColor('#10FFFFFF') // 进一步降低背景色 alpha
      .backgroundBlurStyle(BlurStyle.Thin) // 降低模糊强度，使其更透明
      .borderRadius(16)
      .padding(20)
      .justifyContent(FlexAlign.Center)
      .alignItems(HorizontalAlign.Center)

      // 类型选择 + 拍摄按钮
      Column() {
        Row() {
          ForEach(this.cardTypes, (item: CardTypeItem) => {
            Column() {
              Image(item.icon)
                .width(48)
                .height(48)
                .objectFit(ImageFit.Contain)
                .borderRadius(8)
              Text(item.name)
                .fontSize(12)
                .fontColor(Color.White)
                .margin({ top: 4 })
            }
            .layoutWeight(1)
            .padding(8)
            .opacity(this.cardTypeIndex === item.index ? 1 : 0.6)
            .backgroundColor(this.cardTypeIndex === item.index ? '#33FFFFFF' : Color.Transparent)
            .borderRadius(12)
            .onClick(() => this.setCardType(item.index))
          }, (item: CardTypeItem) => item.index.toString())
        }
        .width('100%')

        Button('立即拍摄')
          .type(ButtonType.Normal)
          .width('100%')
          .height(50)
          .fontSize(16)
          .fontWeight(FontWeight.Bold)
          .fontColor(Color.White)
          .backgroundColor('#2B6DF8')
          .borderRadius(25)
          .margin({ top: 16 })
          .onClick(() => this.enterIdCardCaptureMode())
      }
      .width(340)
      .padding(20)
      .backgroundColor('#10FFFFFF') // 统一背景色
      .backgroundBlurStyle(BlurStyle.Thin) // 统一透明磨砂效果
      .borderRadius(16)
      .margin({ top: 32 })

      Blank().layoutWeight(1)
    }
    .width('100%')
    .layoutWeight(1)
  }

  // ===== 证件拍摄引导视图 =====
  @Builder
  IdCardCaptureGuideArea() {
    Column() {
      // 针对纵向比例的证件（如户口本），减小顶部位，防止被底部操作栏遮挡
      Blank().layoutWeight(this.cardTypeIndex === 3 ? 0.6 : 2)

      // 引导框
      Stack({ alignContent: Alignment.Center }) {
        Column()
          .width('100%')
          .height('100%')
          .border({ width: 2, color: '#80FFFFFF', style: BorderStyle.Solid, radius: 12 })

        this.CornerMarks()

        if (this.cardTypeIndex === 1 && this.idCardSide === 2) {
          Column() {
            Column()
              .width(70)
              .height(88)
              .borderRadius({ topLeft: 35, topRight: 35, bottomLeft: 12, bottomRight: 12 })
              .border({ width: 1.5, color: '#66FFFFFF', style: BorderStyle.Dashed })
          }
          .position({ right: 24 })
        }
      }
      .width(this.getGuideFrameWidth())
      .aspectRatio(this.getGuideFrameAspectRatio())

      Blank().layoutWeight(1) // 控制中心部分占据剩余空间，将提示语推到底部

      // 提示区域 - 贴合底部
      Column() {
        Row() {
          Text('✓')
            .fontSize(14)
            .fontColor('#4FC3F7')
            .margin({ right: 6 })
          Text(this.getIdCardCaptureTitle())
            .fontSize(14)
            .fontColor(Color.White)
        }
        Text(this.getIdCardCaptureHint())
          .fontSize(14)
          .fontColor('#CCFFFFFF')
          .margin({ top: 8 })
      }
      .width('100%')
      .padding({ left: 16, right: 16, top: 12, bottom: 12 })
      .backgroundColor('#CC000000')
    }
    .width('100%')
    .height('100%')
    .justifyContent(FlexAlign.End)
  }

  // ===== 四角高亮标记 =====
  @Builder
  CornerMarks() {
    Column() {
      Row().width(24).height(3).backgroundColor(Color.White).borderRadius(1.5)
      Row().width(3).height(24).backgroundColor(Color.White).borderRadius(1.5)
    }
    .position({ left: -1, top: -1 })
    .alignItems(HorizontalAlign.Start)

    Column() {
      Row().width(24).height(3).backgroundColor(Color.White).borderRadius(1.5)
      Row().width(3).height(24).backgroundColor(Color.White).borderRadius(1.5)
    }
    .position({ right: -1, top: -1 })
    .alignItems(HorizontalAlign.End)

    Column() {
      Row().width(3).height(24).backgroundColor(Color.White).borderRadius(1.5)
      Row().width(24).height(3).backgroundColor(Color.White).borderRadius(1.5)
    }
    .position({ left: -1, bottom: -1 })
    .alignItems(HorizontalAlign.Start)
    .justifyContent(FlexAlign.End)

    Column() {
      Row().width(3).height(24).backgroundColor(Color.White).borderRadius(1.5)
      Row().width(24).height(3).backgroundColor(Color.White).borderRadius(1.5)
    }
    .position({ right: -1, bottom: -1 })
    .alignItems(HorizontalAlign.End)
    .justifyContent(FlexAlign.End)
  }

  private onIdPhotoTaken(filePath: string): void {
    router.pushUrl({
      url: RouterPath.ID_PHOTO_CLOTHES_SELECT,
      params: {
        imagePath: filePath,
        specJson: this.currentIdPhotoSpecJson
      }
    })
  }

  /**
   * 跳转到规格模板页面选择规格（对齐安卓端流程）
   */
  private navigateToSpecSelector(): void {
    router.pushUrl({
      url: RouterPath.ID_PHOTO_HOME,
      params: {
        openSpecsTab: true,
        selectForCamera: true
      }
    })
  }

  /**
   * 页面重新显示时恢复窗口状态 + 检查是否有从规格列表页返回的选中规格
   */
  onPageShow(): void {
    const selectedSpecJson = AppStorage.get<string>('idPhotoSelectedSpec')
    if (selectedSpecJson) {
      AppStorage.delete('idPhotoSelectedSpec')
      this.currentIdPhotoSpecJson = selectedSpecJson
      try {
        const parsed = JSON.parse(selectedSpecJson) as Record<string, Object>
        this.selectedSpecName = (parsed['name'] || '一寸照') as string
        const wMm = (parsed['widthMm'] || 25) as number
        const hMm = (parsed['heightMm'] || 35) as number
        this.selectedSpecSize = `${wMm}x${hMm}mm`
      } catch (_e) {
        console.warn('[ScanCamera] Failed to parse selected spec from AppStorage')
      }
    }
  }

  private async toggleCamera(): Promise<void> {
    this.cameraPosition = this.cameraPosition === camera.CameraPosition.CAMERA_POSITION_FRONT 
      ? camera.CameraPosition.CAMERA_POSITION_BACK 
      : camera.CameraPosition.CAMERA_POSITION_FRONT;
    await this.releaseCamera();
    await this.initCamera();
  }

  @Builder
  IdPhotoCaptureGuideArea() {
    Stack({ alignContent: Alignment.Top }) {
      // Floating Spec Selector
      Row() {
        Text(`${this.selectedSpecName} (${this.selectedSpecSize})`)
          .fontSize(12)
          .fontColor(Color.White)

        Row().width(1).height(12).backgroundColor(Color.White).margin({ left: 8, right: 8 })

        Text('其他规格 ▼')
          .fontSize(12)
          .fontColor(Color.White)
      }
      .height(32)
      .backgroundColor('#80000000')
      .padding({ left: 12, right: 12 })
      .borderRadius(16)
      .margin({ top: 16 })
      .zIndex(1)
      .onClick(() => this.navigateToSpecSelector())
      
      // Face Guide Overlay
      Column() {
        Blank().layoutWeight(1)
        Image($r('app.media.guide1'))
          .width(326)
          .height(290)
          .objectFit(ImageFit.Fill)
        Blank().layoutWeight(1)
      }
      .width('100%')
      .height('100%')
      .alignItems(HorizontalAlign.Center)
    }
    .width('100%')
    .height('100%')
    .alignContent(Alignment.Top)
  }

  @Builder
  IdPhotoCaptureControlArea() {
    Row() {
      Column() {
        Image($r('app.media.ic_album_dark'))
          .width(36)
          .height(36)
        Text('相册导入')
          .fontSize(12)
          .fontColor(Color.White)
          .margin({ top: 4 })
      }
      .onClick(() => this.handleAlbumImport())
      .width(60)

      Stack() {
        Circle().width(72).height(72).fill(Color.Transparent).strokeWidth(4).stroke('#FFFFFF')
        Circle().width(56).height(56).fill('#FFFFFF')
      }
      .onClick(() => this.onCaptureButtonClick())

      Column() {
        Image($r('app.media.lens_flip'))
          .width(48)
          .height(48)
          .padding(8)
          .objectFit(ImageFit.Contain)
        Text('镜头翻转')
          .fontSize(12)
          .fontColor(Color.White)
          .margin({ top: 4 })
      }
      .onClick(() => this.toggleCamera())
      .width(60)
    }
    .width('100%')
    .height(80)
    .padding({ left: 32, right: 32 })
    .justifyContent(FlexAlign.SpaceBetween)
    .alignItems(VerticalAlign.Center)
  }
}

