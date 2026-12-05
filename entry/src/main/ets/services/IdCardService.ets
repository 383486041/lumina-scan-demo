/**
 * 证件扫描业务逻辑层
 * 对应 Android IdCardRepository + IdCardScanHelper
 * 处理：保存、缩略图生成、身份证拼接、云端上传
 */
import { image } from '@kit.ImageKit'
import { FileHelper } from '../common/storage/FileHelper'
import { IdCardModel, SyncStatus, generateId, DocType } from '../models/index'
import { idCardStore } from './IdCardStore'
import { cloudScanService } from './cloud/CloudScanService'
import type { ScanEnhanceResult } from './cloud/CloudScanModels'
import { ImageUtil } from '../utils/ImageUtil'
import { sessionManager } from './SessionManager'
import { uploadService, LocalUploadFile } from './UploadService'
import { cloudDocumentService, CloudFilePayload } from './CloudDocumentService'

/** 证件类型常量（与后端 API 对齐） */
export class CertificateType {
  static readonly CERTIFICATE_GENERAL = 'certificate_general'
  static readonly CERTIFICATE_ID = 'certificate_id'
  static readonly CERTIFICATE_BANK = 'certificate_bank'
  static readonly CERTIFICATE_HOUSEHOLD = 'certificate_household'
}

/** 证件类型索引到类型常量的映射 */
const CARD_TYPE_MAP: string[] = [
  CertificateType.CERTIFICATE_GENERAL,
  CertificateType.CERTIFICATE_ID,
  CertificateType.CERTIFICATE_BANK,
  CertificateType.CERTIFICATE_HOUSEHOLD
]

/** 证件类型索引到标题前缀的映射 */
const CARD_TITLE_PREFIX: string[] = ['证件扫描', '身份证', '银行卡', '户口本']

/** 缩略图尺寸 */
const THUMB_SIZE = 200
/** 缩略图质量 */
const THUMB_QUALITY = 80
/** 身份证拼接间距（px） */
const MERGE_GAP = 20
/** A4 纸宽高比 210:297 */
const A4_RATIO = 297.0 / 210.0
/** 证件在白纸上的宽度占比（与安卓保持一致：50%） */
const CARD_WIDTH_RATIO = 0.5
/** 双页证件间距占证件宽度的比例（与安卓保持一致：25%） */
const DUAL_GAP_RATIO = 0.25
/** 白纸画布最大宽度（A4 300DPI ≈ 2480px），超出时按比例缩小整套版式 */
const MAX_CANVAS_WIDTH = 2480
/** 证件圆角半径占短边比例 */
const CARD_CORNER_RADIUS_RATIO = 0.04
/** 证件圆角半径最小值 */
const CARD_CORNER_RADIUS_MIN = 10
/** 证件圆角半径最大值 */
const CARD_CORNER_RADIUS_MAX = 36
/** 保存结果 */
export interface IdCardSaveResult {
  id: string
  title: string
  success: boolean
}

class IdCardService {
  private static instance: IdCardService | null = null

  private buildDerivedImagePath(sourcePath: string, suffix: string): string {
    const normalizedPath = sourcePath.split('?')[0]
    const extensionMatch = /\.[^./\\]+$/.exec(normalizedPath)
    if (extensionMatch) {
      return `${normalizedPath.substring(0, extensionMatch.index)}${suffix}.jpg`
    }
    return `${normalizedPath}${suffix}.jpg`
  }

  private drawCardOutline(
    pixels: Uint8Array,
    canvasWidth: number,
    canvasHeight: number,
    left: number,
    top: number,
    rectWidth: number,
    rectHeight: number,
    borderWidth: number = 3
  ): void {
    const radius = this.resolveCornerRadius(rectWidth, rectHeight)
    const outlineLeft = Math.max(0, left - borderWidth)
    const outlineTop = Math.max(0, top - borderWidth)
    const outlineRight = Math.min(canvasWidth - 1, left + rectWidth + borderWidth - 1)
    const outlineBottom = Math.min(canvasHeight - 1, top + rectHeight + borderWidth - 1)

    const r = 226
    const g = 226
    const b = 226
    const a = 255

    const paintPixel = (x: number, y: number, red: number, green: number, blue: number, alpha: number): void => {
      const idx = (y * canvasWidth + x) * 4
      pixels[idx] = red
      pixels[idx + 1] = green
      pixels[idx + 2] = blue
      pixels[idx + 3] = alpha
    }

    for (let y = outlineTop; y <= outlineBottom; y++) {
      for (let x = outlineLeft; x <= outlineRight; x++) {
        const inOuterRoundedRect = this.isInsideRoundedRect(
          x,
          y,
          left - borderWidth,
          top - borderWidth,
          rectWidth + borderWidth * 2,
          rectHeight + borderWidth * 2,
          radius + borderWidth
        )
        const inInnerRoundedRect = this.isInsideRoundedRect(x, y, left, top, rectWidth, rectHeight, radius)

        if (inOuterRoundedRect && !inInnerRoundedRect) {
          paintPixel(x, y, r, g, b, a)
        } else if (!inInnerRoundedRect && x >= left && x < left + rectWidth && y >= top && y < top + rectHeight) {
          paintPixel(x, y, 255, 255, 255, 255)
        }
      }
    }
  }

  private resolveCornerRadius(rectWidth: number, rectHeight: number): number {
    const shortEdge = Math.min(rectWidth, rectHeight)
    const calculated = Math.round(shortEdge * CARD_CORNER_RADIUS_RATIO)
    return Math.max(CARD_CORNER_RADIUS_MIN, Math.min(CARD_CORNER_RADIUS_MAX, calculated))
  }

  private isInsideRoundedRect(
    x: number,
    y: number,
    left: number,
    top: number,
    rectWidth: number,
    rectHeight: number,
    radius: number
  ): boolean {
    if (rectWidth <= 0 || rectHeight <= 0) {
      return false
    }

    const right = left + rectWidth
    const bottom = top + rectHeight
    const px = x + 0.5
    const py = y + 0.5
    const effectiveRadius = Math.max(0, Math.min(radius, Math.floor(Math.min(rectWidth, rectHeight) / 2)))

    if (effectiveRadius <= 0) {
      return px >= left && px < right && py >= top && py < bottom
    }

    if (px >= left + effectiveRadius && px < right - effectiveRadius && py >= top && py < bottom) {
      return true
    }
    if (py >= top + effectiveRadius && py < bottom - effectiveRadius && px >= left && px < right) {
      return true
    }

    const centerX = px < left + effectiveRadius ? left + effectiveRadius : right - effectiveRadius
    const centerY = py < top + effectiveRadius ? top + effectiveRadius : bottom - effectiveRadius
    const dx = px - centerX
    const dy = py - centerY
    return dx * dx + dy * dy <= effectiveRadius * effectiveRadius
  }

  static getInstance(): IdCardService {
    if (!IdCardService.instance) {
      IdCardService.instance = new IdCardService()
    }
    return IdCardService.instance
  }

  /**
   * 获取证件存储目录
   */
  private getIdCardsDir(): string {
    return `${FileHelper.getFilesDir()}/id_cards`
  }

  /**
   * 生成证件标题
   */
  generateTitle(cardTypeIndex: number): string {
    const prefix = CARD_TITLE_PREFIX[cardTypeIndex] || '证件扫描'
    const now = new Date()
    const pad = (n: number): string => n.toString().padStart(2, '0')
    const timestamp = `${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}_${pad(now.getHours())}${pad(now.getMinutes())}${pad(now.getSeconds())}`
    return `${prefix}_${timestamp}`
  }

  /**
   * 获取证件类型常量
   */
  getCardTypeString(cardTypeIndex: number): string {
    return CARD_TYPE_MAP[cardTypeIndex] || CertificateType.CERTIFICATE_GENERAL
  }

  /**
   * 图片增强（调用云端增强）
   * @param filePath 原始图片路径
   * @returns 增强后图片路径，失败则中断证件扫描流程
   */
  async enhanceImage(filePath: string): Promise<string> {
    let result: ScanEnhanceResult | null = null
    const pixelMap = await ImageUtil.loadFromFile(filePath)
    if (!pixelMap) {
      throw new Error('证件图片加载失败')
    }

    try {
      result = await cloudScanService.scanImageWithRetryOrThrow(pixelMap)
      const enhancedPath = filePath.replace('.jpg', '_enhanced.jpg')
      const saved = await ImageUtil.saveToFile(result.pixelMap, enhancedPath, { quality: 95 })
      if (!saved) {
        throw new Error('证件增强结果保存失败')
      }
      return enhancedPath
    } catch (err) {
      const errMsg = err instanceof Error ? err.message : JSON.stringify(err)
      console.error(`[IdCardService] enhanceImage failed: ${errMsg}`)
      throw new Error(errMsg || '证件增强失败')
    } finally {
      pixelMap.release()
      if (result) {
        result.pixelMap.release()
      }
    }
  }

  /**
   * 身份证正反面上下拼接
   * @param frontPath 正面图片路径
   * @param backPath 反面图片路径
   * @returns 合成图片路径
   */
  async mergeIdCardImages(frontPath: string, backPath: string): Promise<string> {
    const frontPixelMap = await ImageUtil.loadFromFile(frontPath)
    const backPixelMap = await ImageUtil.loadFromFile(backPath)

    if (!frontPixelMap || !backPixelMap) {
      frontPixelMap?.release()
      backPixelMap?.release()
      throw new Error('无法加载证件图片')
    }

    try {
      const frontInfo = await frontPixelMap.getImageInfo()
      const backInfo = await backPixelMap.getImageInfo()

      const width = Math.max(frontInfo.size.width, backInfo.size.width)
      const height = frontInfo.size.height + backInfo.size.height + MERGE_GAP

      // 创建合成画布（白色背景）
      const mergedBuffer = new ArrayBuffer(width * height * 4)
      const pixels = new Uint8Array(mergedBuffer)
      // 填充白色背景
      for (let i = 0; i < pixels.length; i += 4) {
        pixels[i] = 255     // R
        pixels[i + 1] = 255 // G
        pixels[i + 2] = 255 // B
        pixels[i + 3] = 255 // A
      }

      const mergedPixelMap = await image.createPixelMap(mergedBuffer, {
        size: { width: width, height: height },
        pixelFormat: image.PixelMapFormat.RGBA_8888,
        editable: true
      })

      // 读取正面图片像素
      const frontBuffer = new ArrayBuffer(frontInfo.size.width * frontInfo.size.height * 4)
      await frontPixelMap.readPixelsToBuffer(frontBuffer)
      const frontPixels = new Uint8Array(frontBuffer)

      // 读取合成图的像素
      const mergedReadBuffer = new ArrayBuffer(width * height * 4)
      await mergedPixelMap.readPixelsToBuffer(mergedReadBuffer)
      const mergedPixels = new Uint8Array(mergedReadBuffer)

      // 绘制正面（居中）
      const frontOffsetX = Math.floor((width - frontInfo.size.width) / 2)
      for (let y = 0; y < frontInfo.size.height; y++) {
        for (let x = 0; x < frontInfo.size.width; x++) {
          const srcIdx = (y * frontInfo.size.width + x) * 4
          const dstIdx = (y * width + (x + frontOffsetX)) * 4
          mergedPixels[dstIdx] = frontPixels[srcIdx]
          mergedPixels[dstIdx + 1] = frontPixels[srcIdx + 1]
          mergedPixels[dstIdx + 2] = frontPixels[srcIdx + 2]
          mergedPixels[dstIdx + 3] = frontPixels[srcIdx + 3]
        }
      }

      // 读取反面图片像素
      const backBuffer = new ArrayBuffer(backInfo.size.width * backInfo.size.height * 4)
      await backPixelMap.readPixelsToBuffer(backBuffer)
      const backPixels = new Uint8Array(backBuffer)

      // 绘制反面（居中，偏移 = 正面高度 + 间距）
      const backOffsetX = Math.floor((width - backInfo.size.width) / 2)
      const backOffsetY = frontInfo.size.height + MERGE_GAP
      for (let y = 0; y < backInfo.size.height; y++) {
        for (let x = 0; x < backInfo.size.width; x++) {
          const srcIdx = (y * backInfo.size.width + x) * 4
          const dstIdx = ((y + backOffsetY) * width + (x + backOffsetX)) * 4
          mergedPixels[dstIdx] = backPixels[srcIdx]
          mergedPixels[dstIdx + 1] = backPixels[srcIdx + 1]
          mergedPixels[dstIdx + 2] = backPixels[srcIdx + 2]
          mergedPixels[dstIdx + 3] = backPixels[srcIdx + 3]
        }
      }

      // 写回合成图
      await mergedPixelMap.writeBufferToPixels(mergedReadBuffer)

      // 保存合成图
      const mergedPath = frontPath.replace('.jpg', '_merged.jpg')
      await ImageUtil.saveToFile(mergedPixelMap, mergedPath, { quality: 90 })
      mergedPixelMap.release()

      return mergedPath
    } finally {
      frontPixelMap.release()
      backPixelMap.release()
    }
  }

  /**
   * 创建白纸上铺单张证件的合成图（对齐 Android createSingleCardBitmap）
   * 证件宽度占白纸宽度 50%，整体垂直水平居中
   * @param cardPath 证件图片路径
   * @returns 合成图片路径
   */
  async createSingleCardOnWhitePaper(cardPath: string): Promise<string> {
    console.info(`[IdCardService] createSingleCardOnWhitePaper start, path: ${cardPath}`)
    let t0 = Date.now()

    const cardPixelMap = await ImageUtil.loadFromFile(cardPath)
    console.info(`[IdCardService] loadFromFile done, cost: ${Date.now() - t0}ms`)
    if (!cardPixelMap) {
      throw new Error('无法加载证件图片')
    }

    try {
      let cardInfo = await cardPixelMap.getImageInfo()
      const targetCardWidth = Math.min(
        cardInfo.size.width,
        Math.floor(MAX_CANVAS_WIDTH * CARD_WIDTH_RATIO)
      )
      const scale = targetCardWidth / cardInfo.size.width

      if (Math.abs(scale - 1) > 0.001) {
        await cardPixelMap.scale(scale, scale)
        cardInfo = await cardPixelMap.getImageInfo()
      }

      const cardWidth = cardInfo.size.width
      const cardHeight = cardInfo.size.height
      const canvasWidth = Math.floor(cardWidth / CARD_WIDTH_RATIO)
      const canvasHeight = Math.floor(canvasWidth * A4_RATIO)
      console.info(
        `[IdCardService] card: ${cardWidth}x${cardHeight}, canvas: ${canvasWidth}x${canvasHeight}, ` +
        `ratio=${(cardWidth / canvasWidth).toFixed(3)}`
      )

      // 创建白色背景画布（使用 Uint32Array.fill 代替逐字节循环）
      let t1 = Date.now()
      const canvasBuffer = new ArrayBuffer(canvasWidth * canvasHeight * 4)
      new Uint32Array(canvasBuffer).fill(0xFFFFFFFF)
      console.info(`[IdCardService] fill white canvas done, cost: ${Date.now() - t1}ms`)

      let t2 = Date.now()
      const canvasPixelMap = await image.createPixelMap(canvasBuffer, {
        size: { width: canvasWidth, height: canvasHeight },
        pixelFormat: image.PixelMapFormat.RGBA_8888,
        editable: true
      })
      console.info(`[IdCardService] createPixelMap done, cost: ${Date.now() - t2}ms`)

      // 读取证件像素
      let t3 = Date.now()
      const drawBuffer = new ArrayBuffer(canvasWidth * canvasHeight * 4)
      await canvasPixelMap.readPixelsToBuffer(drawBuffer)
      const drawPixels = new Uint8Array(drawBuffer)

      const cardBuffer = new ArrayBuffer(cardWidth * cardHeight * 4)
      await cardPixelMap.readPixelsToBuffer(cardBuffer)
      const cardPixels = new Uint8Array(cardBuffer)
      console.info(`[IdCardService] readPixels done, cost: ${Date.now() - t3}ms`)

      // 与安卓保持一致：证件在白纸中心，宽度占比固定为 50%
      let t4 = Date.now()
      const offsetX = Math.floor((canvasWidth - cardWidth) / 2)
      const offsetY = Math.floor((canvasHeight - cardHeight) / 2)
      const rowBytes = cardWidth * 4

      for (let y = 0; y < cardHeight; y++) {
        const srcStart = y * cardWidth * 4
        const dstStart = ((y + offsetY) * canvasWidth + offsetX) * 4
        drawPixels.set(cardPixels.subarray(srcStart, srcStart + rowBytes), dstStart)
      }
      this.drawCardOutline(drawPixels, canvasWidth, canvasHeight, offsetX, offsetY, cardWidth, cardHeight)
      console.info(`[IdCardService] pixel copy done, cost: ${Date.now() - t4}ms`)

      let t5 = Date.now()
      await canvasPixelMap.writeBufferToPixels(drawBuffer)
      console.info(`[IdCardService] writeBufferToPixels done, cost: ${Date.now() - t5}ms`)

      // 保存
      let t6 = Date.now()
      const outputPath = this.buildDerivedImagePath(cardPath, '_paper')
      await ImageUtil.saveToFile(canvasPixelMap, outputPath, { quality: 95 })
      canvasPixelMap.release()
      console.info(`[IdCardService] saveToFile done, cost: ${Date.now() - t6}ms, total: ${Date.now() - t0}ms`)

      return outputPath
    } finally {
      cardPixelMap.release()
    }
  }

  /**
   * 创建白纸上铺正反面证件的合成图（对齐 Android createCompositeIdCardBitmap）
   * 正反面等宽后上下排列，证件宽度占白纸宽度 50%，中间间距为证件宽度 25%
   * @param frontPath 正面图片路径
   * @param backPath 反面图片路径
   * @returns 合成图片路径
   */
  async createDualCardOnWhitePaper(frontPath: string, backPath: string): Promise<string> {
    console.info(`[IdCardService] createDualCardOnWhitePaper start`)
    let t0 = Date.now()

    const frontPixelMap = await ImageUtil.loadFromFile(frontPath)
    console.info(`[IdCardService] dual: loadFront done, cost: ${Date.now() - t0}ms`)
    const backPixelMap = await ImageUtil.loadFromFile(backPath)
    console.info(`[IdCardService] dual: loadBack done, cost: ${Date.now() - t0}ms`)

    if (!frontPixelMap || !backPixelMap) {
      frontPixelMap?.release()
      backPixelMap?.release()
      throw new Error('无法加载证件图片')
    }

    try {
      let frontInfo = await frontPixelMap.getImageInfo()
      let backInfo = await backPixelMap.getImageInfo()
      const sourceCardWidth = Math.max(frontInfo.size.width, backInfo.size.width)
      const targetCardWidth = Math.min(
        sourceCardWidth,
        Math.floor(MAX_CANVAS_WIDTH * CARD_WIDTH_RATIO)
      )

      const frontScale = targetCardWidth / frontInfo.size.width
      if (Math.abs(frontScale - 1) > 0.001) {
        await frontPixelMap.scale(frontScale, frontScale)
        frontInfo = await frontPixelMap.getImageInfo()
      }

      const backScale = targetCardWidth / backInfo.size.width
      if (Math.abs(backScale - 1) > 0.001) {
        await backPixelMap.scale(backScale, backScale)
        backInfo = await backPixelMap.getImageInfo()
      }

      const cardWidth = targetCardWidth
      const canvasWidth = Math.floor(cardWidth / CARD_WIDTH_RATIO)
      const canvasHeight = Math.floor(canvasWidth * A4_RATIO)
      const gap = Math.floor(cardWidth * DUAL_GAP_RATIO)
      const totalCardsHeight = frontInfo.size.height + backInfo.size.height + gap
      console.info(
        `[IdCardService] dual: front=${frontInfo.size.width}x${frontInfo.size.height}, ` +
        `back=${backInfo.size.width}x${backInfo.size.height}, canvas=${canvasWidth}x${canvasHeight}, ` +
        `cardWidth=${cardWidth}, gap=${gap}, ratio=${(cardWidth / canvasWidth).toFixed(3)}`
      )

      // 创建白色背景画布（使用 Uint32Array.fill 代替逐字节循环）
      let t1 = Date.now()
      const canvasBuffer = new ArrayBuffer(canvasWidth * canvasHeight * 4)
      new Uint32Array(canvasBuffer).fill(0xFFFFFFFF)
      console.info(`[IdCardService] dual: fill white canvas done, cost: ${Date.now() - t1}ms`)

      let t2 = Date.now()
      const canvasPixelMap = await image.createPixelMap(canvasBuffer, {
        size: { width: canvasWidth, height: canvasHeight },
        pixelFormat: image.PixelMapFormat.RGBA_8888,
        editable: true
      })
      console.info(`[IdCardService] dual: createPixelMap done, cost: ${Date.now() - t2}ms`)

      let t3 = Date.now()
      const drawBuffer = new ArrayBuffer(canvasWidth * canvasHeight * 4)
      await canvasPixelMap.readPixelsToBuffer(drawBuffer)
      const drawPixels = new Uint8Array(drawBuffer)
      console.info(`[IdCardService] dual: readCanvasPixels done, cost: ${Date.now() - t3}ms`)

      // 与安卓保持一致：正反面整体在白纸中心，单张宽度固定占比 50%
      const startY = Math.floor((canvasHeight - totalCardsHeight) / 2)

      // 绘制正面（按行批量拷贝）
      let t4 = Date.now()
      const frontBuffer = new ArrayBuffer(frontInfo.size.width * frontInfo.size.height * 4)
      await frontPixelMap.readPixelsToBuffer(frontBuffer)
      const frontPixels = new Uint8Array(frontBuffer)
      const frontOffsetX = Math.floor((canvasWidth - frontInfo.size.width) / 2)
      const frontRowBytes = frontInfo.size.width * 4

      for (let y = 0; y < frontInfo.size.height; y++) {
        const srcStart = y * frontInfo.size.width * 4
        const dstStart = ((y + startY) * canvasWidth + frontOffsetX) * 4
        drawPixels.set(frontPixels.subarray(srcStart, srcStart + frontRowBytes), dstStart)
      }
      this.drawCardOutline(
        drawPixels,
        canvasWidth,
        canvasHeight,
        frontOffsetX,
        startY,
        frontInfo.size.width,
        frontInfo.size.height
      )
      console.info(`[IdCardService] dual: draw front done, cost: ${Date.now() - t4}ms`)

      // 绘制反面（按行批量拷贝）
      let t5 = Date.now()
      const backBuffer = new ArrayBuffer(backInfo.size.width * backInfo.size.height * 4)
      await backPixelMap.readPixelsToBuffer(backBuffer)
      const backPixels = new Uint8Array(backBuffer)
      const backOffsetX = Math.floor((canvasWidth - backInfo.size.width) / 2)
      const backOffsetY = startY + frontInfo.size.height + gap
      const backRowBytes = backInfo.size.width * 4

      for (let y = 0; y < backInfo.size.height; y++) {
        const srcStart = y * backInfo.size.width * 4
        const dstStart = ((y + backOffsetY) * canvasWidth + backOffsetX) * 4
        drawPixels.set(backPixels.subarray(srcStart, srcStart + backRowBytes), dstStart)
      }
      this.drawCardOutline(
        drawPixels,
        canvasWidth,
        canvasHeight,
        backOffsetX,
        backOffsetY,
        backInfo.size.width,
        backInfo.size.height
      )
      console.info(`[IdCardService] dual: draw back done, cost: ${Date.now() - t5}ms`)

      let t6 = Date.now()
      await canvasPixelMap.writeBufferToPixels(drawBuffer)
      console.info(`[IdCardService] dual: writeBufferToPixels done, cost: ${Date.now() - t6}ms`)

      // 保存
      let t7 = Date.now()
      const outputPath = this.buildDerivedImagePath(frontPath, '_dual_paper')
      await ImageUtil.saveToFile(canvasPixelMap, outputPath, { quality: 95 })
      canvasPixelMap.release()
      console.info(`[IdCardService] dual: saveToFile done, cost: ${Date.now() - t7}ms, total: ${Date.now() - t0}ms`)

      return outputPath
    } finally {
      frontPixelMap.release()
      backPixelMap.release()
    }
  }

  /**
   * 生成缩略图
   * @param imagePath 原图路径
   * @param thumbPath 缩略图路径
   */
  async generateThumbnail(imagePath: string, thumbPath: string): Promise<boolean> {
    try {
      const pixelMap = await ImageUtil.loadFromFile(imagePath, {
        maxWidth: THUMB_SIZE * 2,
        maxHeight: THUMB_SIZE * 2
      })
      if (!pixelMap) return false

      const info = await pixelMap.getImageInfo()
      const ratio = THUMB_SIZE / Math.max(info.size.width, info.size.height)
      const targetWidth = Math.round(info.size.width * ratio)
      const targetHeight = Math.round(info.size.height * ratio)
      await pixelMap.scale(targetWidth / info.size.width, targetHeight / info.size.height)

      const saved = await ImageUtil.saveToFile(pixelMap, thumbPath, {
        quality: THUMB_QUALITY,
        format: 'jpeg'
      })
      pixelMap.release()
      return saved
    } catch (err) {
      console.error(`[IdCardService] generateThumbnail failed: ${JSON.stringify(err)}`)
      return false
    }
  }

  /**
   * 保存证件到本地
   * @param imagePaths 图片路径列表
   * @param cardTypeIndex 证件类型索引 (0-3)
   * @param title 可选标题
   */
  async save(imagePaths: string[], cardTypeIndex: number, title?: string): Promise<IdCardSaveResult> {
    const docId = generateId()
    const docTitle = title || this.generateTitle(cardTypeIndex)
    const cardType = this.getCardTypeString(cardTypeIndex)

    // 创建存储目录
    const docDir = `${this.getIdCardsDir()}/${docId}`
    await FileHelper.ensureDir(docDir)

    const savedImagePaths: string[] = []
    const savedThumbPaths: string[] = []
    let totalSize = 0

    try {
      // 逐张复制图片并生成缩略图
      for (let i = 0; i < imagePaths.length; i++) {
        const destPath = `${docDir}/image_${i + 1}.jpg`
        const thumbPath = `${docDir}/thumb_${i + 1}.jpg`

        await FileHelper.copyFile(imagePaths[i], destPath)
        await this.generateThumbnail(destPath, thumbPath)

        savedImagePaths.push(destPath)
        savedThumbPaths.push(thumbPath)
        totalSize += FileHelper.getFileSize(destPath)
      }

      // 插入数据库
      const now = Date.now()
      const entity: IdCardModel = {
        id: docId,
        title: docTitle,
        imagePaths: savedImagePaths.join(','),
        thumbPaths: savedThumbPaths.join(','),
        pageCount: savedImagePaths.length,
        fileSize: totalSize,
        createdAt: now,
        updatedAt: now,
        cardType: cardType,
        syncStatus: SyncStatus.PENDING
      }
      await idCardStore.insert(entity)

      console.info(`[IdCardService] Saved: id=${docId}, title=${docTitle}, pages=${savedImagePaths.length}`)
      return { id: docId, title: docTitle, success: true }
    } catch (err) {
      console.error(`[IdCardService] save failed: ${JSON.stringify(err)}`)
      // 清理已创建的文件
      await FileHelper.deleteDir(docDir)
      return { id: docId, title: docTitle, success: false }
    }
  }

  /**
   * 保存并上传到云端
   */
  async saveAndUploadToCloud(imagePaths: string[], cardTypeIndex: number, title?: string): Promise<IdCardSaveResult> {
    // 先本地保存
    const saveResult = await this.save(imagePaths, cardTypeIndex, title)
    if (!saveResult.success) return saveResult

    // 检查登录状态
    if (!(await sessionManager.isLoggedIn())) {
      return saveResult
    }

    // 后台异步上传（不阻塞预览页导航）
    const docId = saveResult.id
    idCardStore.getById(docId).then((entity: IdCardModel | null) => {
      if (entity) {
        this.uploadToCloud(entity).then(() => {
          console.info(`[IdCardService] background upload done: ${docId}`)
        }).catch((err: Error) => {
          console.error(`[IdCardService] background upload failed: ${JSON.stringify(err)}`)
        })
      }
    }).catch((err: Error) => {
      console.error(`[IdCardService] get entity for upload failed: ${JSON.stringify(err)}`)
    })

    return saveResult
  }

  /**
   * 上传证件到云端
   */
  private async uploadToCloud(entity: IdCardModel): Promise<void> {
    const paths = entity.imagePaths.split(',')
    const cardType = entity.cardType
    const isIdCard = cardType === CertificateType.CERTIFICATE_ID

    // 上传图片到 OSS 并构建 CloudFilePayload 列表
    const cloudFiles: CloudFilePayload[] = []

    for (let i = 0; i < paths.length; i++) {
      const uploadInput: LocalUploadFile = {
        uri: paths[i],
        mimeType: 'image/jpeg'
      }
      const uploaded = await uploadService.uploadFile(uploadInput)

      // 身份证需要标记 front/back/composite
      let metadata: Record<string, Object> | undefined = undefined
      if (isIdCard) {
        const imageTypes: string[] = ['front', 'back', 'composite']
        const imageType = i < imageTypes.length ? imageTypes[i] : 'composite'
        metadata = { 'image_type': imageType } as Record<string, Object>
      }

      const payload: CloudFilePayload = {
        url: uploaded.url,
        fileSize: uploaded.fileSize,
        mimeType: 'image/jpeg',
        pageNumber: i + 1,
        metadata: metadata,
        type: 'page'
      }

      cloudFiles.push(payload)
    }

    // 创建云端文档（证件类型通过 docType 传递，身份证额外传 mergeDisplay）
    await cloudDocumentService.createDocumentFromFiles(
      entity.title,
      cardType as DocType,
      cloudFiles,
      undefined,
      false,
      isIdCard ? true : undefined
    )

    // 上传成功后更新同步状态（保留本地记录供预览使用）
    const updatedEntity: IdCardModel = {
      id: entity.id,
      title: entity.title,
      imagePaths: entity.imagePaths,
      thumbPaths: entity.thumbPaths,
      pageCount: entity.pageCount,
      fileSize: entity.fileSize,
      createdAt: entity.createdAt,
      updatedAt: Date.now(),
      cardType: entity.cardType,
      syncStatus: SyncStatus.SYNCED
    }
    await idCardStore.update(updatedEntity)
    console.info(`[IdCardService] Uploaded to cloud and marked synced: ${entity.id}`)
  }

  /**
   * 处理并保存拍摄结果（完整流程）
   * @param capturedPaths 拍摄的图片路径
   * @param cardTypeIndex 证件类型索引
   */
  async processAndSave(capturedPaths: string[], cardTypeIndex: number): Promise<IdCardSaveResult> {
    const enhancedPaths: string[] = []

    // 1. 逐张增强
    for (const path of capturedPaths) {
      const enhanced = await this.enhanceImage(path)
      enhancedPaths.push(enhanced)
    }

    // 2. 身份证模式：生成拼接图
    if (cardTypeIndex === 1 && enhancedPaths.length >= 2) {
      const mergedPath = await this.mergeIdCardImages(enhancedPaths[0], enhancedPaths[1])
      enhancedPaths.push(mergedPath)
    }

    // 3. 保存（登录用户后台异步上传，docType 标记为证件类型）
    if (await sessionManager.isLoggedIn()) {
      return await this.saveAndUploadToCloud(enhancedPaths, cardTypeIndex)
    } else {
      return await this.save(enhancedPaths, cardTypeIndex)
    }
  }

  /**
   * 获取各证件类型数量
   */
  async getCardTypeCounts(): Promise<Map<string, number>> {
    return await idCardStore.getCardTypeCounts()
  }

  /**
   * 按类型获取证件列表
   */
  async getByCardType(cardType: string): Promise<IdCardModel[]> {
    return await idCardStore.getByCardType(cardType)
  }

  /**
   * 根据 ID 获取证件
   */
  async getById(id: string): Promise<IdCardModel | null> {
    return await idCardStore.getById(id)
  }

  /**
   * 删除证件
   */
  async deleteById(id: string): Promise<void> {
    const entity = await idCardStore.getById(id)
    if (entity) {
      // 删除文件
      const docDir = `${this.getIdCardsDir()}/${id}`
      await FileHelper.deleteDir(docDir)
      // 删除数据库记录
      await idCardStore.deleteById(id)
    }
  }
}

export const idCardService = IdCardService.getInstance()
