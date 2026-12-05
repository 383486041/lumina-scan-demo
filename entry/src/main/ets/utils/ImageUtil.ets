/**
 * 图片工具类
 * 提供图片加载、保存、旋转、缩略图等功能
 * 参考: ktt-android BitmapUtil.kt
 */
import { image } from '@kit.ImageKit'
import { fileIo, fileUri } from '@kit.CoreFileKit'
import { buffer, util } from '@kit.ArkTS'

/**
 * 图片信息
 */
export interface ImageInfo {
  width: number
  height: number
  pixelFormat: image.PixelMapFormat
  size: number
}

/**
 * 裁剪区域
 */
export interface CropRegion {
  x: number
  y: number
  width: number
  height: number
}

/**
 * 图片保存选项
 */
export interface SaveOptions {
  quality?: number          // 质量 (1-100)，默认90
  format?: 'jpeg' | 'png'   // 格式，默认jpeg
}

/**
 * 图片加载选项
 */
export interface LoadOptions {
  maxWidth?: number   // 最大宽度，默认2048
  maxHeight?: number  // 最大高度，默认2048
}

export interface MergeVerticalOptions {
  maxWidth?: number
  maxHeight?: number
  quality?: number
}

export class ImageUtil {
  // 默认最大尺寸
  private static readonly DEFAULT_MAX_SIZE = 2048
  // 默认质量
  private static readonly DEFAULT_QUALITY = 90

  /**
   * 从文件路径加载 PixelMap
   * @param filePath 文件路径
   * @param options 加载选项
   */
  static async loadFromFile(filePath: string, options?: LoadOptions): Promise<image.PixelMap | null> {
    try {
      const maxWidth = options?.maxWidth || ImageUtil.DEFAULT_MAX_SIZE
      const maxHeight = options?.maxHeight || ImageUtil.DEFAULT_MAX_SIZE

      // 将 file:// URI 转为原始路径，避免 OpenFileByUri 报 invalid uri
      let rawPath = filePath
      if (filePath.startsWith('file://')) {
        rawPath = new fileUri.FileUri(filePath).path
      }

      // 打开文件
      const file = fileIo.openSync(rawPath, fileIo.OpenMode.READ_ONLY)
      const stat = fileIo.statSync(file.fd)
      const arrayBuffer = new ArrayBuffer(stat.size)
      fileIo.readSync(file.fd, arrayBuffer)
      fileIo.closeSync(file)

      // 创建 ImageSource
      const imageSource = image.createImageSource(arrayBuffer)

      // 获取图片信息
      const imageInfo = await imageSource.getImageInfo()
      const originalWidth = imageInfo.size.width
      const originalHeight = imageInfo.size.height

      // 计算缩放
      const sampleSize = ImageUtil.calculateSampleSize(
        originalWidth, originalHeight,
        maxWidth, maxHeight
      )

      // 解码选项
      const decodingOptions: image.DecodingOptions = {
        sampleSize: sampleSize,
        editable: true,
        desiredPixelFormat: image.PixelMapFormat.RGBA_8888
      }

      // 创建 PixelMap
      const pixelMap = await imageSource.createPixelMap(decodingOptions)
      imageSource.release()

      return pixelMap
    } catch (err) {
      console.error(`[ImageUtil] loadFromFile failed: ${JSON.stringify(err)}`)
      return null
    }
  }

  /**
   * 从 ArrayBuffer 加载 PixelMap
   * @param data 图片数据
   * @param options 加载选项
   */
  static async loadFromBuffer(data: ArrayBuffer, options?: LoadOptions): Promise<image.PixelMap | null> {
    try {
      const maxWidth = options?.maxWidth || ImageUtil.DEFAULT_MAX_SIZE
      const maxHeight = options?.maxHeight || ImageUtil.DEFAULT_MAX_SIZE

      // 创建 ImageSource
      const imageSource = image.createImageSource(data)

      // 获取图片信息
      const imageInfo = await imageSource.getImageInfo()
      const originalWidth = imageInfo.size.width
      const originalHeight = imageInfo.size.height

      // 计算缩放
      const sampleSize = ImageUtil.calculateSampleSize(
        originalWidth, originalHeight,
        maxWidth, maxHeight
      )

      // 解码选项
      const decodingOptions: image.DecodingOptions = {
        sampleSize: sampleSize,
        editable: true,
        desiredPixelFormat: image.PixelMapFormat.RGBA_8888
      }

      // 创建 PixelMap
      const pixelMap = await imageSource.createPixelMap(decodingOptions)
      imageSource.release()

      return pixelMap
    } catch (err) {
      console.error(`[ImageUtil] loadFromBuffer failed: ${JSON.stringify(err)}`)
      return null
    }
  }

  /**
   * 保存 PixelMap 到文件
   * @param pixelMap 图片对象
   * @param filePath 目标文件路径
   * @param options 保存选项
   */
  static async saveToFile(pixelMap: image.PixelMap, filePath: string, options?: SaveOptions): Promise<boolean> {
    try {
      const quality = options?.quality || ImageUtil.DEFAULT_QUALITY
      const format = options?.format || 'jpeg'

      // 创建文件
      const file = fileIo.openSync(filePath, fileIo.OpenMode.CREATE | fileIo.OpenMode.WRITE_ONLY | fileIo.OpenMode.TRUNC)

      // 创建 ImagePacker
      const imagePacker = image.createImagePacker()

      // 打包选项
      const packOptions: image.PackingOption = {
        format: format === 'png' ? 'image/png' : 'image/jpeg',
        quality: quality
      }

      // 打包并写入
      const packedData = await imagePacker.packing(pixelMap, packOptions)
      fileIo.writeSync(file.fd, packedData)
      fileIo.closeSync(file)
      imagePacker.release()

      return true
    } catch (err) {
      console.error(`[ImageUtil] saveToFile failed: ${JSON.stringify(err)}`)
      return false
    }
  }

  /**
   * 将 PixelMap 转换为 ArrayBuffer (JPEG格式)
   * @param pixelMap 图片对象
   * @param quality 质量 (1-100)
   */
  static async toArrayBuffer(pixelMap: image.PixelMap, quality: number = 90): Promise<ArrayBuffer | null> {
    try {
      const imagePacker = image.createImagePacker()
      const packOptions: image.PackingOption = {
        format: 'image/jpeg',
        quality: quality
      }
      const packedData = await imagePacker.packing(pixelMap, packOptions)
      imagePacker.release()
      return packedData
    } catch (err) {
      console.error(`[ImageUtil] toArrayBuffer failed: ${JSON.stringify(err)}`)
      return null
    }
  }

  /**
   * 将 PixelMap 转换为 Base64 字符串
   * @param pixelMap 图片对象
   * @param quality 质量 (1-100)
   */
  static async toBase64(pixelMap: image.PixelMap, quality: number = 90): Promise<string | null> {
    try {
      const arrayBuffer = await ImageUtil.toArrayBuffer(pixelMap, quality)
      if (!arrayBuffer) return null

      const base64Helper = new util.Base64Helper()
      const uint8Array = new Uint8Array(arrayBuffer)
      return base64Helper.encodeToStringSync(uint8Array)
    } catch (err) {
      console.error(`[ImageUtil] toBase64 failed: ${JSON.stringify(err)}`)
      return null
    }
  }

  /**
   * 旋转图片
   * @param pixelMap 原始图片
   * @param degrees 旋转角度 (90, 180, 270)
   */
  static async rotate(pixelMap: image.PixelMap, degrees: number): Promise<image.PixelMap | null> {
    try {
      // 归一化角度
      const normalizedDegrees = ((degrees % 360) + 360) % 360

      if (normalizedDegrees === 0) {
        return pixelMap
      }

      // 使用 pixelMap 的 rotate 方法
      await pixelMap.rotate(normalizedDegrees)
      return pixelMap
    } catch (err) {
      console.error(`[ImageUtil] rotate failed: ${JSON.stringify(err)}`)
      return null
    }
  }

  /**
   * 裁剪图片
   * @param pixelMap 原始图片
   * @param region 裁剪区域 {x, y, width, height}
   */
  static async crop(
    pixelMap: image.PixelMap,
    region: CropRegion
  ): Promise<image.PixelMap | null> {
    try {
      await pixelMap.crop({
        x: region.x,
        y: region.y,
        size: {
          width: region.width,
          height: region.height
        }
      })
      return pixelMap
    } catch (err) {
      console.error(`[ImageUtil] crop failed: ${JSON.stringify(err)}`)
      return null
    }
  }

  /**
   * 调整亮度
   * @param pixelMap 原始图片
   * @param brightness 亮度偏移 (-100 ~ 100)
   */
  static async applyBrightness(pixelMap: image.PixelMap, brightness: number): Promise<image.PixelMap | null> {
    try {
      if (brightness === 0) {
        return pixelMap
      }
      const info = await pixelMap.getImageInfo()
      const width = info.size.width
      const height = info.size.height
      const pixels = new ArrayBuffer(width * height * 4)
      await pixelMap.readPixelsToBuffer(pixels)
      const bufferView = new Uint8Array(pixels)
      const brightnessOffset = brightness * 2.55

      for (let index = 0; index < bufferView.length; index += 4) {
        for (let channel = 0; channel < 3; channel++) {
          const nextValue = bufferView[index + channel] + brightnessOffset
          bufferView[index + channel] = Math.max(0, Math.min(255, Math.round(nextValue)))
        }
      }

      await pixelMap.writeBufferToPixels(pixels)
      return pixelMap
    } catch (err) {
      console.error(`[ImageUtil] applyBrightness failed: ${JSON.stringify(err)}`)
      return null
    }
  }

  /**
   * 缩放图片
   * @param pixelMap 原始图片
   * @param targetWidth 目标宽度
   * @param targetHeight 目标高度
   */
  static async scale(pixelMap: image.PixelMap, targetWidth: number, targetHeight: number): Promise<image.PixelMap | null> {
    try {
      const info = await pixelMap.getImageInfo()
      const scaleX = targetWidth / info.size.width
      const scaleY = targetHeight / info.size.height
      await pixelMap.scale(scaleX, scaleY)
      return pixelMap
    } catch (err) {
      console.error(`[ImageUtil] scale failed: ${JSON.stringify(err)}`)
      return null
    }
  }

  /**
   * 生成缩略图
   * @param pixelMap 原始图片
   * @param targetWidth 目标宽度
   */
  static async createThumbnail(pixelMap: image.PixelMap, targetWidth: number): Promise<image.PixelMap | null> {
    try {
      const info = await pixelMap.getImageInfo()
      const ratio = targetWidth / info.size.width
      const targetHeight = Math.round(info.size.height * ratio)
      return await ImageUtil.scale(pixelMap, targetWidth, targetHeight)
    } catch (err) {
      console.error(`[ImageUtil] createThumbnail failed: ${JSON.stringify(err)}`)
      return null
    }
  }

  /**
   * 获取图片信息
   * @param filePath 文件路径
   */
  static async getImageInfo(filePath: string): Promise<ImageInfo | null> {
    try {
      const file = fileIo.openSync(filePath, fileIo.OpenMode.READ_ONLY)
      const stat = fileIo.statSync(file.fd)
      const arrayBuffer = new ArrayBuffer(stat.size)
      fileIo.readSync(file.fd, arrayBuffer)
      fileIo.closeSync(file)

      const imageSource = image.createImageSource(arrayBuffer)
      const imageInfo = await imageSource.getImageInfo()
      imageSource.release()

      return {
        width: imageInfo.size.width,
        height: imageInfo.size.height,
        pixelFormat: imageInfo.pixelFormat,
        size: stat.size
      }
    } catch (err) {
      console.error(`[ImageUtil] getImageInfo failed: ${JSON.stringify(err)}`)
      return null
    }
  }

  /**
   * 翻转图片
   * @param pixelMap 原始图片
   * @param horizontal 是否水平翻转
   * @param vertical 是否垂直翻转
   */
  static async flip(pixelMap: image.PixelMap, horizontal: boolean, vertical: boolean): Promise<image.PixelMap | null> {
    try {
      await pixelMap.flip(horizontal, vertical)
      return pixelMap
    } catch (err) {
      console.error(`[ImageUtil] flip failed: ${JSON.stringify(err)}`)
      return null
    }
  }

  /**
   * 调整透明度
   * @param pixelMap 原始图片
   * @param alpha 透明度 (0-1)
   */
  static async setAlpha(pixelMap: image.PixelMap, alpha: number): Promise<image.PixelMap | null> {
    try {
      await pixelMap.opacity(alpha)
      return pixelMap
    } catch (err) {
      console.error(`[ImageUtil] setAlpha failed: ${JSON.stringify(err)}`)
      return null
    }
  }

  /**
   * 计算采样率
   */
  private static calculateSampleSize(
    originalWidth: number,
    originalHeight: number,
    maxWidth: number,
    maxHeight: number
  ): number {
    let sampleSize = 1

    if (originalWidth > maxWidth || originalHeight > maxHeight) {
      const halfWidth = originalWidth / 2
      const halfHeight = originalHeight / 2

      while (halfWidth / sampleSize >= maxWidth && halfHeight / sampleSize >= maxHeight) {
        sampleSize *= 2
      }
    }

    return sampleSize
  }

  /**
   * 复制 PixelMap
   * @param source 源图片
   */
  static async copy(source: image.PixelMap): Promise<image.PixelMap | null> {
    try {
      // 获取源图片信息
      const info = await source.getImageInfo()

      // 创建新的 PixelMap
      const initializationOptions: image.InitializationOptions = {
        size: {
          width: info.size.width,
          height: info.size.height
        },
        pixelFormat: info.pixelFormat,
        editable: true
      }

      const newPixelMap = await image.createPixelMap(new ArrayBuffer(0), initializationOptions)

      // 读取源图片像素数据
      const pixelBytesNumber = info.size.width * info.size.height * 4 // RGBA
      const pixelBuffer = new ArrayBuffer(pixelBytesNumber)
      await source.readPixelsToBuffer(pixelBuffer)

      // 写入新图片
      await newPixelMap.writeBufferToPixels(pixelBuffer)

      return newPixelMap
    } catch (err) {
      console.error(`[ImageUtil] copy failed: ${JSON.stringify(err)}`)
      return null
    }
  }

  static async mergeVerticalToFile(
    imagePaths: string[],
    outputPath: string,
    options?: MergeVerticalOptions
  ): Promise<boolean> {
    if (imagePaths.length === 0) {
      return false
    }

    const maxWidth = options?.maxWidth || 1440
    const maxHeight = options?.maxHeight || 32000
    const quality = options?.quality || ImageUtil.DEFAULT_QUALITY

    try {
      let targetWidth = 0
      const sourceWidths: number[] = []
      const sourceHeights: number[] = []

      for (let i = 0; i < imagePaths.length; i++) {
        const info = await ImageUtil.getImageInfo(imagePaths[i])
        if (!info || info.width <= 0 || info.height <= 0) {
          continue
        }
        sourceWidths.push(info.width)
        sourceHeights.push(info.height)
        targetWidth = Math.max(targetWidth, info.width)
      }

      if (sourceWidths.length === 0 || targetWidth <= 0) {
        return false
      }

      targetWidth = Math.min(targetWidth, maxWidth)
      let totalHeight = ImageUtil.calculateMergedHeight(sourceWidths, sourceHeights, targetWidth)
      if (totalHeight > maxHeight) {
        const shrinkRatio = maxHeight / totalHeight
        targetWidth = Math.max(360, Math.floor(targetWidth * shrinkRatio))
        totalHeight = ImageUtil.calculateMergedHeight(sourceWidths, sourceHeights, targetWidth)
      }

      if (targetWidth <= 0 || totalHeight <= 0) {
        return false
      }

      const outputBuffer = new ArrayBuffer(targetWidth * totalHeight * 4)
      const outputBytes = new Uint8Array(outputBuffer)
      outputBytes.fill(255)

      let offsetY = 0
      for (let j = 0; j < imagePaths.length; j++) {
        const pagePixelMap = await ImageUtil.loadFromFile(imagePaths[j], {
          maxWidth: targetWidth,
          maxHeight: maxHeight
        })
        if (!pagePixelMap) {
          continue
        }

        try {
          const pageInfoBefore = await pagePixelMap.getImageInfo()
          if (pageInfoBefore.size.width !== targetWidth) {
            const nextHeight = Math.max(1, Math.round(pageInfoBefore.size.height * targetWidth / pageInfoBefore.size.width))
            await ImageUtil.scale(pagePixelMap, targetWidth, nextHeight)
          }

          const pageInfo = await pagePixelMap.getImageInfo()
          const pageWidth = pageInfo.size.width
          const pageHeight = pageInfo.size.height
          const pageBuffer = new ArrayBuffer(pageWidth * pageHeight * 4)
          await pagePixelMap.readPixelsToBuffer(pageBuffer)
          const pageBytes = new Uint8Array(pageBuffer)
          const copyWidth = Math.min(pageWidth, targetWidth)
          const copyHeight = Math.min(pageHeight, totalHeight - offsetY)

          for (let row = 0; row < copyHeight; row++) {
            const sourceStart = row * pageWidth * 4
            const targetStart = (offsetY + row) * targetWidth * 4
            const rowBytes = copyWidth * 4
            outputBytes.set(pageBytes.subarray(sourceStart, sourceStart + rowBytes), targetStart)
          }
          offsetY += copyHeight
          if (offsetY >= totalHeight) {
            break
          }
        } finally {
          try {
            pagePixelMap.release()
          } catch (_e) {
          }
        }
      }

      const mergedPixelMap = await image.createPixelMap(outputBuffer, {
        size: {
          width: targetWidth,
          height: totalHeight
        },
        pixelFormat: image.PixelMapFormat.RGBA_8888,
        editable: true
      })

      try {
        return await ImageUtil.saveToFile(mergedPixelMap, outputPath, {
          quality: quality,
          format: 'jpeg'
        })
      } finally {
        try {
          mergedPixelMap.release()
        } catch (_e) {
        }
      }
    } catch (err) {
      console.error(`[ImageUtil] mergeVerticalToFile failed: ${JSON.stringify(err)}`)
      return false
    }
  }

  private static calculateMergedHeight(widths: number[], heights: number[], targetWidth: number): number {
    let totalHeight = 0
    const count = Math.min(widths.length, heights.length)
    for (let i = 0; i < count; i++) {
      const width = widths[i]
      const height = heights[i]
      if (width > 0 && height > 0) {
        totalHeight += Math.max(1, Math.round(height * targetWidth / width))
      }
    }
    return totalHeight
  }
}
