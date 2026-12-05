import { image } from '@kit.ImageKit'
import documentDetect, { NativeDetectPoint, NativeDetectQuad } from 'libdocument_detect.so'
import { FileHelper } from '../../common/storage/FileHelper'
import { CropRegion, ImageUtil } from '../../utils/ImageUtil'

export enum DocumentDetectScene {
  PPT = 'ppt',
  DOCUMENT = 'document',
  WHITEBOARD = 'whiteboard',
  HANDWRITING = 'handwriting'
}

export enum DocumentDetectState {
  IDLE = 'idle',
  SEARCHING = 'searching',
  TRACKING = 'tracking',
  STABLE = 'stable',
  LOST = 'lost',
  DEGRADED = 'degraded'
}

export class DetectPoint {
  x: number = 0
  y: number = 0

  constructor(x: number, y: number) {
    this.x = x
    this.y = y
  }
}

export class DetectQuad {
  leftTop: DetectPoint = new DetectPoint(0, 0)
  rightTop: DetectPoint = new DetectPoint(0, 0)
  rightBottom: DetectPoint = new DetectPoint(0, 0)
  leftBottom: DetectPoint = new DetectPoint(0, 0)
  confidence: number = 0
  sourceWidth: number = 0
  sourceHeight: number = 0
  timestamp: number = 0

  constructor(
    leftTop: DetectPoint,
    rightTop: DetectPoint,
    rightBottom: DetectPoint,
    leftBottom: DetectPoint,
    confidence: number,
    sourceWidth: number,
    sourceHeight: number,
    timestamp: number
  ) {
    this.leftTop = leftTop
    this.rightTop = rightTop
    this.rightBottom = rightBottom
    this.leftBottom = leftBottom
    this.confidence = confidence
    this.sourceWidth = sourceWidth
    this.sourceHeight = sourceHeight
    this.timestamp = timestamp
  }
}

export class DocumentDetectConfig {
  scene: DocumentDetectScene
  minAreaRatio: number
  maxAreaRatio: number
  minConfidence: number
  stableFrameCount: number
  maxLostFrameCount: number

  constructor(
    scene: DocumentDetectScene,
    minAreaRatio: number,
    maxAreaRatio: number,
    minConfidence: number,
    stableFrameCount: number,
    maxLostFrameCount: number
  ) {
    this.scene = scene
    this.minAreaRatio = minAreaRatio
    this.maxAreaRatio = maxAreaRatio
    this.minConfidence = minConfidence
    this.stableFrameCount = stableFrameCount
    this.maxLostFrameCount = maxLostFrameCount
  }
}

class DocumentDetectService {
  private static instance: DocumentDetectService | null = null
  private static readonly MIN_DETECT_INTERVAL_MS: number = 60
  private static readonly STABLE_CENTER_THRESHOLD: number = 0.045
  private static readonly STABLE_AREA_THRESHOLD: number = 0.16
  private static readonly STABLE_CORNER_THRESHOLD: number = 0.055
  private static readonly BLANK_MEAN_THRESHOLD: number = 232
  private static readonly BLANK_VARIANCE_THRESHOLD: number = 120
  private static readonly BLANK_BRIGHT_RATIO: number = 0.94
  private static readonly PHOTO_REDETECT_MAX_SIZE: number = 1600
  private static readonly CROP_MARGIN_RATIO: number = 0.025

  private running: boolean = false
  private config: DocumentDetectConfig = new DocumentDetectConfig(DocumentDetectScene.PPT, 0.08, 0.92, 0.48, 3, 2)
  private latestQuad: DetectQuad | null = null
  private latestStableQuad: DetectQuad | null = null
  private latestQuadStable: boolean = false
  private stableCount: number = 0
  private lostFrameCount: number = 0
  private lastDetectAt: number = 0
  private state: DocumentDetectState = DocumentDetectState.IDLE

  static getInstance(): DocumentDetectService {
    if (!DocumentDetectService.instance) {
      DocumentDetectService.instance = new DocumentDetectService()
    }
    return DocumentDetectService.instance
  }

  start(scene: DocumentDetectScene): void {
    this.running = true
    this.config = this.createConfig(scene)
    this.latestQuad = null
    this.latestStableQuad = null
    this.latestQuadStable = false
    this.stableCount = 0
    this.lostFrameCount = 0
    this.lastDetectAt = 0
    this.state = DocumentDetectState.SEARCHING
    console.info(`[DocumentDetect] 检测启动: ${scene}`)
  }

  stop(): void {
    this.running = false
    this.latestQuad = null
    this.latestStableQuad = null
    this.latestQuadStable = false
    this.stableCount = 0
    this.lostFrameCount = 0
    this.lastDetectAt = 0
    this.state = DocumentDetectState.IDLE
    console.info('[DocumentDetect] 检测停止')
  }

  isRunning(): boolean {
    return this.running
  }

  getLatestStableQuad(): DetectQuad | null {
    return this.latestStableQuad
  }

  getLatestPreviewQuad(): DetectQuad | null {
    return this.latestQuad
  }

  isLatestQuadStable(): boolean {
    return this.latestQuadStable
  }

  getState(): DocumentDetectState {
    return this.state
  }

  isOpenCvEnabled(): boolean {
    try {
      return documentDetect.isOpenCvEnabled()
    } catch (err) {
      console.warn(`[DocumentDetect] OpenCV 状态探测失败: ${JSON.stringify(err)}`)
      return false
    }
  }

  probeEdgeCount(buffer: ArrayBuffer, width: number, height: number): number {
    if (width <= 0 || height <= 0) {
      return -1
    }
    try {
      return documentDetect.probeOpenCv(buffer, width, height)
    } catch (err) {
      console.warn(`[DocumentDetect] OpenCV 边缘数探测失败: ${JSON.stringify(err)}`)
      return -1
    }
  }

  getLastNativeDebug(): string {
    try {
      return documentDetect.getLastDetectDebug()
    } catch (err) {
      return `读取Native诊断失败: ${JSON.stringify(err)}`
    }
  }

  async detectPreviewFrame(buffer: ArrayBuffer, width: number, height: number): Promise<DetectQuad | null> {
    if (!this.running || width <= 0 || height <= 0) {
      return this.latestQuad
    }

    const now = Date.now()
    if (now - this.lastDetectAt < DocumentDetectService.MIN_DETECT_INTERVAL_MS) {
      return this.latestQuad
    }
    this.lastDetectAt = now

    try {
      const nativeQuad = documentDetect.detectDocument(buffer, width, height, 0, this.config.scene)
      if (!nativeQuad) {
        console.info(`[DocumentDetect] Native未命中: ${this.getLastNativeDebug()}`)
        return this.onDetectMiss()
      }

      const quad = this.fromNativeQuad(nativeQuad, now)
      if (!this.isValidQuad(quad)) {
        return this.onDetectMiss()
      }

      this.lostFrameCount = 0
      if (this.latestQuad && this.isCloseEnough(this.latestQuad, quad)) {
        this.stableCount += 1
      } else {
        this.stableCount = 1
      }
      this.latestQuad = quad

      if (this.stableCount >= this.config.stableFrameCount) {
        const wasStable = this.latestQuadStable
        this.latestStableQuad = quad
        this.latestQuadStable = true
        this.state = DocumentDetectState.STABLE
        if (!wasStable) {
          console.info('[DocumentDetect] 已获得稳定检测框')
        }
      } else {
        this.latestQuadStable = false
        this.state = DocumentDetectState.TRACKING
      }
      return this.latestQuad
    } catch (err) {
      this.latestQuad = null
      this.latestStableQuad = null
      this.latestQuadStable = false
      this.stableCount = 0
      this.lostFrameCount = 0
      this.state = DocumentDetectState.DEGRADED
      console.warn(`[DocumentDetect] native 检测失败: ${JSON.stringify(err)}`)
      return null
    }
  }

  async warpCapturedPhoto(inputPath: string, outputDir: string): Promise<string> {
    let quad = await this.detectCapturedPhotoQuad(inputPath)
    if (!quad) {
      quad = this.latestStableQuad
    }
    if (!quad) {
      return inputPath
    }

    const outputPath = `${outputDir}/detect_${FileHelper.generateFileName('jpg')}`
    try {
      const nativeOk = documentDetect.warpPerspective(inputPath, outputPath, this.toNativeQuad(quad), this.config.scene)
      if (nativeOk && FileHelper.getFileSize(outputPath) > 0) {
        return outputPath
      }
    } catch (err) {
      console.warn(`[DocumentDetect] native 透视变换不可用，改用安全裁切: ${JSON.stringify(err)}`)
    }

    return await this.safeCropByQuad(inputPath, outputPath, quad)
  }

  private async detectCapturedPhotoQuad(inputPath: string): Promise<DetectQuad | null> {
    const pixelMap = await ImageUtil.loadFromFile(inputPath, {
      maxWidth: DocumentDetectService.PHOTO_REDETECT_MAX_SIZE,
      maxHeight: DocumentDetectService.PHOTO_REDETECT_MAX_SIZE
    })
    if (!pixelMap) {
      return null
    }

    try {
      const info = await pixelMap.getImageInfo()
      const width = info.size.width
      const height = info.size.height
      if (width <= 0 || height <= 0) {
        return null
      }

      const rgbaBuffer = new ArrayBuffer(width * height * 4)
      await pixelMap.readPixelsToBuffer(rgbaBuffer)
      const rgbaPixels = new Uint8Array(rgbaBuffer)
      const grayBuffer = new ArrayBuffer(width * height)
      const grayPixels = new Uint8Array(grayBuffer)
      for (let index = 0; index < width * height; index++) {
        const rgbaIndex = index * 4
        const luminance = rgbaPixels[rgbaIndex] * 0.299 + rgbaPixels[rgbaIndex + 1] * 0.587 + rgbaPixels[rgbaIndex + 2] * 0.114
        grayPixels[index] = Math.max(0, Math.min(255, Math.round(luminance)))
      }

      const nativeQuad = documentDetect.detectDocument(grayBuffer, width, height, 0, this.config.scene)
      if (!nativeQuad) {
        return null
      }

      const quad = this.fromNativeQuad(nativeQuad, Date.now())
      return this.isValidQuad(quad) ? quad : null
    } catch (err) {
      console.warn(`[DocumentDetect] 照片级重检失败: ${JSON.stringify(err)}`)
      return null
    }
  }

  private createConfig(scene: DocumentDetectScene): DocumentDetectConfig {
    switch (scene) {
      case DocumentDetectScene.PPT:
        return new DocumentDetectConfig(scene, 0.05, 0.94, 0.34, 2, 2)
      case DocumentDetectScene.WHITEBOARD:
        return new DocumentDetectConfig(scene, 0.08, 0.95, 0.45, 3, 2)
      case DocumentDetectScene.HANDWRITING:
        return new DocumentDetectConfig(scene, 0.06, 0.95, 0.45, 3, 2)
      case DocumentDetectScene.DOCUMENT:
        return new DocumentDetectConfig(scene, 0.06, 0.95, 0.45, 3, 2)
      default:
        return new DocumentDetectConfig(DocumentDetectScene.PPT, 0.08, 0.92, 0.48, 3, 2)
    }
  }

  private fromNativeQuad(nativeQuad: NativeDetectQuad, timestamp: number): DetectQuad {
    return new DetectQuad(
      new DetectPoint(nativeQuad.leftTop.x, nativeQuad.leftTop.y),
      new DetectPoint(nativeQuad.rightTop.x, nativeQuad.rightTop.y),
      new DetectPoint(nativeQuad.rightBottom.x, nativeQuad.rightBottom.y),
      new DetectPoint(nativeQuad.leftBottom.x, nativeQuad.leftBottom.y),
      nativeQuad.confidence,
      nativeQuad.sourceWidth,
      nativeQuad.sourceHeight,
      timestamp
    )
  }

  private toNativeQuad(quad: DetectQuad): NativeDetectQuad {
    const nativeQuad = new NativeQuadPayload()
    nativeQuad.leftTop = new NativePointPayload(quad.leftTop.x, quad.leftTop.y)
    nativeQuad.rightTop = new NativePointPayload(quad.rightTop.x, quad.rightTop.y)
    nativeQuad.rightBottom = new NativePointPayload(quad.rightBottom.x, quad.rightBottom.y)
    nativeQuad.leftBottom = new NativePointPayload(quad.leftBottom.x, quad.leftBottom.y)
    nativeQuad.confidence = quad.confidence
    nativeQuad.sourceWidth = quad.sourceWidth
    nativeQuad.sourceHeight = quad.sourceHeight
    return nativeQuad
  }

  private isValidQuad(quad: DetectQuad): boolean {
    if (quad.confidence < this.config.minConfidence) {
      return false
    }
    const area = this.resolveAreaRatio(quad)
    return area >= this.config.minAreaRatio && area <= this.config.maxAreaRatio
  }

  private isCloseEnough(previous: DetectQuad, current: DetectQuad): boolean {
    const previousCenterX = this.resolveCenterX(previous)
    const previousCenterY = this.resolveCenterY(previous)
    const currentCenterX = this.resolveCenterX(current)
    const currentCenterY = this.resolveCenterY(current)
    const centerDiff = Math.abs(previousCenterX - currentCenterX) + Math.abs(previousCenterY - currentCenterY)
    const previousArea = this.resolveAreaRatio(previous)
    const currentArea = this.resolveAreaRatio(current)
    const areaDiff = Math.abs(previousArea - currentArea) / Math.max(0.01, previousArea)
    const cornerDiff = this.resolveAverageCornerDistance(previous, current)
    return centerDiff <= DocumentDetectService.STABLE_CENTER_THRESHOLD &&
      areaDiff <= DocumentDetectService.STABLE_AREA_THRESHOLD &&
      cornerDiff <= DocumentDetectService.STABLE_CORNER_THRESHOLD
  }

  private resolveCenterX(quad: DetectQuad): number {
    return (quad.leftTop.x + quad.rightTop.x + quad.rightBottom.x + quad.leftBottom.x) / 4
  }

  private resolveCenterY(quad: DetectQuad): number {
    return (quad.leftTop.y + quad.rightTop.y + quad.rightBottom.y + quad.leftBottom.y) / 4
  }

  private resolveAreaRatio(quad: DetectQuad): number {
    const first = quad.leftTop.x * quad.rightTop.y - quad.rightTop.x * quad.leftTop.y
    const second = quad.rightTop.x * quad.rightBottom.y - quad.rightBottom.x * quad.rightTop.y
    const third = quad.rightBottom.x * quad.leftBottom.y - quad.leftBottom.x * quad.rightBottom.y
    const fourth = quad.leftBottom.x * quad.leftTop.y - quad.leftTop.x * quad.leftBottom.y
    return Math.abs(first + second + third + fourth) * 0.5
  }

  private resolveAverageCornerDistance(previous: DetectQuad, current: DetectQuad): number {
    const leftTop = this.resolvePointDistance(previous.leftTop, current.leftTop)
    const rightTop = this.resolvePointDistance(previous.rightTop, current.rightTop)
    const rightBottom = this.resolvePointDistance(previous.rightBottom, current.rightBottom)
    const leftBottom = this.resolvePointDistance(previous.leftBottom, current.leftBottom)
    return (leftTop + rightTop + rightBottom + leftBottom) / 4
  }

  private resolvePointDistance(previous: DetectPoint, current: DetectPoint): number {
    const dx = previous.x - current.x
    const dy = previous.y - current.y
    return Math.sqrt(dx * dx + dy * dy)
  }

  private onDetectMiss(): DetectQuad | null {
    this.lostFrameCount += 1
    this.latestQuadStable = false
    this.stableCount = 0
    this.latestQuad = null
    this.latestStableQuad = null
    this.state = DocumentDetectState.SEARCHING
    return null
  }

  private async safeCropByQuad(inputPath: string, outputPath: string, quad: DetectQuad): Promise<string> {
    const pixelMap = await ImageUtil.loadFromFile(inputPath, { maxWidth: 4096, maxHeight: 4096 })
    if (!pixelMap) {
      return inputPath
    }

    try {
      const info = await pixelMap.getImageInfo()
      const width = info.size.width
      const height = info.size.height
      const minX = Math.min(Math.min(quad.leftTop.x, quad.rightTop.x), Math.min(quad.rightBottom.x, quad.leftBottom.x))
      const maxX = Math.max(Math.max(quad.leftTop.x, quad.rightTop.x), Math.max(quad.rightBottom.x, quad.leftBottom.x))
      const minY = Math.min(Math.min(quad.leftTop.y, quad.rightTop.y), Math.min(quad.rightBottom.y, quad.leftBottom.y))
      const maxY = Math.max(Math.max(quad.leftTop.y, quad.rightTop.y), Math.max(quad.rightBottom.y, quad.leftBottom.y))
      const marginX = (maxX - minX) * DocumentDetectService.CROP_MARGIN_RATIO
      const marginY = (maxY - minY) * DocumentDetectService.CROP_MARGIN_RATIO
      const minXRatio = Math.max(0, minX - marginX)
      const maxXRatio = Math.min(1, maxX + marginX)
      const minYRatio = Math.max(0, minY - marginY)
      const maxYRatio = Math.min(1, maxY + marginY)

      const cropX = Math.max(0, Math.floor(minXRatio * width))
      const cropY = Math.max(0, Math.floor(minYRatio * height))
      const cropWidth = Math.min(width - cropX, Math.floor((maxXRatio - minXRatio) * width))
      const cropHeight = Math.min(height - cropY, Math.floor((maxYRatio - minYRatio) * height))
      if (cropWidth <= 40 || cropHeight <= 40) {
        return inputPath
      }

      const region: CropRegion = {
        x: cropX,
        y: cropY,
        width: cropWidth,
        height: cropHeight
      }
      const cropped = await ImageUtil.crop(pixelMap, region)
      if (!cropped || await this.isLikelyBlank(cropped)) {
        console.warn('[DocumentDetect] 检测裁切结果疑似空白，回退原图')
        return inputPath
      }

      const saved = await ImageUtil.saveToFile(cropped, outputPath, { format: 'jpeg', quality: 92 })
      return saved ? outputPath : inputPath
    } catch (err) {
      console.warn(`[DocumentDetect] 安全裁切失败: ${JSON.stringify(err)}`)
      return inputPath
    }
  }

  private async isLikelyBlank(pixelMap: image.PixelMap): Promise<boolean> {
    const info = await pixelMap.getImageInfo()
    const width = info.size.width
    const height = info.size.height
    if (width <= 0 || height <= 0) {
      return true
    }
    const buffer = new ArrayBuffer(width * height * 4)
    await pixelMap.readPixelsToBuffer(buffer)
    const pixels = new Uint8Array(buffer)
    const step = Math.max(1, Math.floor(Math.min(width, height) / 160))
    let count = 0
    let sum = 0
    let squareSum = 0
    let bright = 0
    for (let y = 0; y < height; y += step) {
      for (let x = 0; x < width; x += step) {
        const index = (y * width + x) * 4
        const luminance = pixels[index] * 0.299 + pixels[index + 1] * 0.587 + pixels[index + 2] * 0.114
        sum += luminance
        squareSum += luminance * luminance
        if (luminance >= 245) {
          bright += 1
        }
        count += 1
      }
    }
    if (count <= 0) {
      return true
    }
    const mean = sum / count
    const variance = squareSum / count - mean * mean
    const brightRatio = bright / count
    return mean >= DocumentDetectService.BLANK_MEAN_THRESHOLD &&
      variance <= DocumentDetectService.BLANK_VARIANCE_THRESHOLD &&
      brightRatio >= DocumentDetectService.BLANK_BRIGHT_RATIO
  }
}

export const documentDetectService = DocumentDetectService.getInstance()

class NativePointPayload implements NativeDetectPoint {
  x: number = 0
  y: number = 0

  constructor(x: number, y: number) {
    this.x = x
    this.y = y
  }
}

class NativeQuadPayload implements NativeDetectQuad {
  leftTop: NativePointPayload = new NativePointPayload(0, 0)
  rightTop: NativePointPayload = new NativePointPayload(0, 0)
  rightBottom: NativePointPayload = new NativePointPayload(0, 0)
  leftBottom: NativePointPayload = new NativePointPayload(0, 0)
  confidence: number = 0
  sourceWidth: number = 0
  sourceHeight: number = 0
}
