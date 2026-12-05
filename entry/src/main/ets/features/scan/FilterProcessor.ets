import { image } from '@kit.ImageKit'
import { DocType, FilterMode } from '../../models/index'

enum SceneEnhanceMode {
  PPT = 'ppt',
  WHITEBOARD = 'whiteboard',
  HANDWRITING = 'handwriting'
}

class SceneEnhanceConfig {
  lowPercentile: number
  highPercentile: number
  whiteBalanceStrength: number
  lightingStrength: number
  highlightThreshold: number
  highlightCompression: number
  backgroundThreshold: number
  backgroundLift: number
  backgroundSaturationLimit: number
  textBoost: number
  saturationBoost: number
  sharpenAmount: number

  constructor(
    lowPercentile: number,
    highPercentile: number,
    whiteBalanceStrength: number,
    lightingStrength: number,
    highlightThreshold: number,
    highlightCompression: number,
    backgroundThreshold: number,
    backgroundLift: number,
    backgroundSaturationLimit: number,
    textBoost: number,
    saturationBoost: number,
    sharpenAmount: number
  ) {
    this.lowPercentile = lowPercentile
    this.highPercentile = highPercentile
    this.whiteBalanceStrength = whiteBalanceStrength
    this.lightingStrength = lightingStrength
    this.highlightThreshold = highlightThreshold
    this.highlightCompression = highlightCompression
    this.backgroundThreshold = backgroundThreshold
    this.backgroundLift = backgroundLift
    this.backgroundSaturationLimit = backgroundSaturationLimit
    this.textBoost = textBoost
    this.saturationBoost = saturationBoost
    this.sharpenAmount = sharpenAmount
  }
}

class PixelBufferState {
  width: number
  height: number
  buffer: ArrayBuffer
  pixels: Uint8Array

  constructor(width: number, height: number, buffer: ArrayBuffer, pixels: Uint8Array) {
    this.width = width
    this.height = height
    this.buffer = buffer
    this.pixels = pixels
  }
}

export class FilterProcessor {
  private static readonly RED_INDEX: number = 0
  private static readonly GREEN_INDEX: number = 1
  private static readonly BLUE_INDEX: number = 2
  private static readonly ALPHA_INDEX: number = 3
  private static readonly LIGHTING_BLOCK_SIZE: number = 48
  private static readonly LIGHTING_SAMPLE_STEP: number = 2

  static async applyFilter(pixelMap: image.PixelMap, mode: FilterMode): Promise<image.PixelMap> {
    switch (mode) {
      case FilterMode.AUTO:
        return FilterProcessor.applyAutoEnhance(pixelMap)
      case FilterMode.BW:
        return FilterProcessor.applyBlackWhite(pixelMap)
      case FilterMode.COLOR:
        return FilterProcessor.applyColorEnhance(pixelMap)
      case FilterMode.PHOTO:
        return FilterProcessor.applyPhotoMode(pixelMap)
      case FilterMode.SHARPEN:
        return FilterProcessor.applySharpen(pixelMap)
      case FilterMode.NONE:
      default:
        return pixelMap
    }
  }

  static async applySceneEnhance(pixelMap: image.PixelMap, docType: DocType): Promise<image.PixelMap> {
    const sceneMode = FilterProcessor.mapDocTypeToScene(docType)
    if (!sceneMode) {
      return pixelMap
    }

    try {
      const state = await FilterProcessor.loadPixels(pixelMap)
      const config = FilterProcessor.getSceneConfig(sceneMode)

      FilterProcessor.applyGrayWorldWhiteBalance(state.pixels, config.whiteBalanceStrength)
      FilterProcessor.applyLightingNormalization(state.pixels, state.width, state.height, config.lightingStrength)
      FilterProcessor.applyHighlightCompression(state.pixels, config.highlightThreshold, config.highlightCompression)
      FilterProcessor.applyPercentileStretch(state.pixels, config.lowPercentile, config.highPercentile)
      FilterProcessor.applyBackgroundAndTextTuning(state.pixels, config)
      if (config.saturationBoost !== 1) {
        FilterProcessor.applySaturationBoost(state.pixels, config.saturationBoost)
      }
      if (config.sharpenAmount > 0) {
        FilterProcessor.applyUnsharpMask(state.pixels, state.width, state.height, config.sharpenAmount)
      }

      await pixelMap.writeBufferToPixels(state.buffer)
      console.info(`[FilterProcessor] 本地场景增强完成: ${docType}`)
      return pixelMap
    } catch (err) {
      console.error(`[FilterProcessor] Scene enhance failed: ${JSON.stringify(err)}`)
      return pixelMap
    }
  }

  private static mapDocTypeToScene(docType: DocType): SceneEnhanceMode | null {
    switch (docType) {
      case DocType.SCAN_PPT:
        return SceneEnhanceMode.PPT
      case DocType.SCAN_WHITEBOARD:
        return SceneEnhanceMode.WHITEBOARD
      case DocType.SCAN_HANDWRITING:
        return SceneEnhanceMode.HANDWRITING
      default:
        return null
    }
  }

  private static getSceneConfig(mode: SceneEnhanceMode): SceneEnhanceConfig {
    switch (mode) {
      case SceneEnhanceMode.PPT:
        return new SceneEnhanceConfig(0.02, 0.99, 0.78, 0.42, 210, 0.52, 168, 0.26, 48, 0.58, 1.06, 0.72)
      case SceneEnhanceMode.WHITEBOARD:
        return new SceneEnhanceConfig(0.01, 0.985, 0.55, 0.68, 218, 0.36, 142, 0.56, 42, 0.94, 1, 0.88)
      case SceneEnhanceMode.HANDWRITING:
        return new SceneEnhanceConfig(0.015, 0.99, 0.48, 0.38, 222, 0.3, 156, 0.34, 40, 0.8, 1, 0.96)
      default:
        return new SceneEnhanceConfig(0.02, 0.99, 0.6, 0.4, 216, 0.4, 160, 0.3, 48, 0.6, 1, 0.7)
    }
  }

  private static async loadPixels(pixelMap: image.PixelMap): Promise<PixelBufferState> {
    const imageInfo = await pixelMap.getImageInfo()
    const width = imageInfo.size.width
    const height = imageInfo.size.height
    const buffer = new ArrayBuffer(width * height * 4)
    await pixelMap.readPixelsToBuffer(buffer)
    return new PixelBufferState(width, height, buffer, new Uint8Array(buffer))
  }

  private static async applyAutoEnhance(pixelMap: image.PixelMap): Promise<image.PixelMap> {
    try {
      const state = await FilterProcessor.loadPixels(pixelMap)
      FilterProcessor.applyLinearContrast(state.pixels, 1.2, 10)
      await pixelMap.writeBufferToPixels(state.buffer)
      return pixelMap
    } catch (err) {
      console.error(`[FilterProcessor] Auto enhance failed: ${JSON.stringify(err)}`)
      return pixelMap
    }
  }

  private static async applyBlackWhite(pixelMap: image.PixelMap): Promise<image.PixelMap> {
    try {
      const state = await FilterProcessor.loadPixels(pixelMap)
      const pixels = state.pixels
      const contrast = 1.5
      const threshold = 128

      for (let i = 0; i < pixels.length; i += 4) {
        const red = pixels[i + FilterProcessor.RED_INDEX]
        const green = pixels[i + FilterProcessor.GREEN_INDEX]
        const blue = pixels[i + FilterProcessor.BLUE_INDEX]
        let gray = 0.299 * red + 0.587 * green + 0.114 * blue
        gray = contrast * (gray - threshold) + threshold
        const value = FilterProcessor.clamp(gray)
        pixels[i + FilterProcessor.RED_INDEX] = value
        pixels[i + FilterProcessor.GREEN_INDEX] = value
        pixels[i + FilterProcessor.BLUE_INDEX] = value
      }

      await pixelMap.writeBufferToPixels(state.buffer)
      return pixelMap
    } catch (err) {
      console.error(`[FilterProcessor] Black white failed: ${JSON.stringify(err)}`)
      return pixelMap
    }
  }

  private static async applyColorEnhance(pixelMap: image.PixelMap): Promise<image.PixelMap> {
    try {
      const state = await FilterProcessor.loadPixels(pixelMap)
      FilterProcessor.applySaturationBoost(state.pixels, 1.3)
      FilterProcessor.applyLinearContrast(state.pixels, 1.3, 0)
      await pixelMap.writeBufferToPixels(state.buffer)
      return pixelMap
    } catch (err) {
      console.error(`[FilterProcessor] Color enhance failed: ${JSON.stringify(err)}`)
      return pixelMap
    }
  }

  private static async applyPhotoMode(pixelMap: image.PixelMap): Promise<image.PixelMap> {
    try {
      const state = await FilterProcessor.loadPixels(pixelMap)
      FilterProcessor.applySaturationBoost(state.pixels, 1.1)
      FilterProcessor.applyLinearContrast(state.pixels, 1.05, 5)
      await pixelMap.writeBufferToPixels(state.buffer)
      return pixelMap
    } catch (err) {
      console.error(`[FilterProcessor] Photo mode failed: ${JSON.stringify(err)}`)
      return pixelMap
    }
  }

  private static async applySharpen(pixelMap: image.PixelMap): Promise<image.PixelMap> {
    try {
      const state = await FilterProcessor.loadPixels(pixelMap)
      FilterProcessor.applyUnsharpMask(state.pixels, state.width, state.height, 1)
      await pixelMap.writeBufferToPixels(state.buffer)
      return pixelMap
    } catch (err) {
      console.error(`[FilterProcessor] Sharpen failed: ${JSON.stringify(err)}`)
      return pixelMap
    }
  }

  private static applyLinearContrast(pixels: Uint8Array, contrast: number, brightness: number): void {
    for (let i = 0; i < pixels.length; i += 4) {
      pixels[i + FilterProcessor.RED_INDEX] = FilterProcessor.clamp(
        contrast * (pixels[i + FilterProcessor.RED_INDEX] - 128) + 128 + brightness
      )
      pixels[i + FilterProcessor.GREEN_INDEX] = FilterProcessor.clamp(
        contrast * (pixels[i + FilterProcessor.GREEN_INDEX] - 128) + 128 + brightness
      )
      pixels[i + FilterProcessor.BLUE_INDEX] = FilterProcessor.clamp(
        contrast * (pixels[i + FilterProcessor.BLUE_INDEX] - 128) + 128 + brightness
      )
    }
  }

  private static applyGrayWorldWhiteBalance(pixels: Uint8Array, strength: number): void {
    if (strength <= 0) {
      return
    }

    let redSum = 0
    let greenSum = 0
    let blueSum = 0
    let count = 0

    for (let i = 0; i < pixels.length; i += 4) {
      redSum += pixels[i + FilterProcessor.RED_INDEX]
      greenSum += pixels[i + FilterProcessor.GREEN_INDEX]
      blueSum += pixels[i + FilterProcessor.BLUE_INDEX]
      count += 1
    }

    if (count <= 0 || redSum <= 0 || greenSum <= 0 || blueSum <= 0) {
      return
    }

    const avgRed = redSum / count
    const avgGreen = greenSum / count
    const avgBlue = blueSum / count
    const gray = (avgRed + avgGreen + avgBlue) / 3
    const redScale = 1 + ((gray / avgRed) - 1) * strength
    const greenScale = 1 + ((gray / avgGreen) - 1) * strength
    const blueScale = 1 + ((gray / avgBlue) - 1) * strength

    for (let i = 0; i < pixels.length; i += 4) {
      pixels[i + FilterProcessor.RED_INDEX] = FilterProcessor.clamp(pixels[i + FilterProcessor.RED_INDEX] * redScale)
      pixels[i + FilterProcessor.GREEN_INDEX] = FilterProcessor.clamp(pixels[i + FilterProcessor.GREEN_INDEX] * greenScale)
      pixels[i + FilterProcessor.BLUE_INDEX] = FilterProcessor.clamp(pixels[i + FilterProcessor.BLUE_INDEX] * blueScale)
    }
  }

  private static applyLightingNormalization(
    pixels: Uint8Array,
    width: number,
    height: number,
    strength: number
  ): void {
    if (strength <= 0 || width <= 0 || height <= 0) {
      return
    }

    const blockSize = FilterProcessor.LIGHTING_BLOCK_SIZE
    const columns = Math.max(1, Math.ceil(width / blockSize))
    const rows = Math.max(1, Math.ceil(height / blockSize))
    const blockSum: number[] = new Array<number>(columns * rows).fill(0)
    const blockCount: number[] = new Array<number>(columns * rows).fill(0)

    for (let y = 0; y < height; y += FilterProcessor.LIGHTING_SAMPLE_STEP) {
      for (let x = 0; x < width; x += FilterProcessor.LIGHTING_SAMPLE_STEP) {
        const pixelIndex = (y * width + x) * 4
        const luminance = FilterProcessor.getLuminance(
          pixels[pixelIndex + FilterProcessor.RED_INDEX],
          pixels[pixelIndex + FilterProcessor.GREEN_INDEX],
          pixels[pixelIndex + FilterProcessor.BLUE_INDEX]
        )
        const column = Math.min(columns - 1, Math.floor(x / blockSize))
        const row = Math.min(rows - 1, Math.floor(y / blockSize))
        const blockIndex = row * columns + column
        blockSum[blockIndex] += luminance
        blockCount[blockIndex] += 1
      }
    }

    const blockAverage: number[] = new Array<number>(columns * rows).fill(0)
    let globalSum = 0
    let globalCount = 0
    for (let index = 0; index < blockAverage.length; index++) {
      const average = blockCount[index] > 0 ? blockSum[index] / blockCount[index] : 128
      blockAverage[index] = average
      globalSum += average
      globalCount += 1
    }
    const globalAverage = globalCount > 0 ? globalSum / globalCount : 128

    for (let y = 0; y < height; y++) {
      const row = Math.min(rows - 1, Math.floor(y / blockSize))
      for (let x = 0; x < width; x++) {
        const column = Math.min(columns - 1, Math.floor(x / blockSize))
        const localAverage = blockAverage[row * columns + column]
        const rawGain = globalAverage / Math.max(1, localAverage)
        const gain = FilterProcessor.clampRange(1 + (rawGain - 1) * strength, 0.82, 1.22)
        const pixelIndex = (y * width + x) * 4
        pixels[pixelIndex + FilterProcessor.RED_INDEX] = FilterProcessor.clamp(
          pixels[pixelIndex + FilterProcessor.RED_INDEX] * gain
        )
        pixels[pixelIndex + FilterProcessor.GREEN_INDEX] = FilterProcessor.clamp(
          pixels[pixelIndex + FilterProcessor.GREEN_INDEX] * gain
        )
        pixels[pixelIndex + FilterProcessor.BLUE_INDEX] = FilterProcessor.clamp(
          pixels[pixelIndex + FilterProcessor.BLUE_INDEX] * gain
        )
      }
    }
  }

  private static applyHighlightCompression(pixels: Uint8Array, threshold: number, compression: number): void {
    if (compression <= 0) {
      return
    }

    for (let i = 0; i < pixels.length; i += 4) {
      const red = pixels[i + FilterProcessor.RED_INDEX]
      const green = pixels[i + FilterProcessor.GREEN_INDEX]
      const blue = pixels[i + FilterProcessor.BLUE_INDEX]
      const luminance = FilterProcessor.getLuminance(red, green, blue)
      if (luminance <= threshold) {
        continue
      }

      const compressed = threshold + (luminance - threshold) * (1 - compression)
      const ratio = compressed / Math.max(1, luminance)
      pixels[i + FilterProcessor.RED_INDEX] = FilterProcessor.clamp(red * ratio)
      pixels[i + FilterProcessor.GREEN_INDEX] = FilterProcessor.clamp(green * ratio)
      pixels[i + FilterProcessor.BLUE_INDEX] = FilterProcessor.clamp(blue * ratio)
    }
  }

  private static applyPercentileStretch(pixels: Uint8Array, lowPercentile: number, highPercentile: number): void {
    const histogram = FilterProcessor.buildLuminanceHistogram(pixels)
    const lowValue = FilterProcessor.resolvePercentile(histogram, lowPercentile)
    const highValue = FilterProcessor.resolvePercentile(histogram, highPercentile)
    const range = Math.max(1, highValue - lowValue)

    for (let i = 0; i < pixels.length; i += 4) {
      pixels[i + FilterProcessor.RED_INDEX] = FilterProcessor.clamp(
        (pixels[i + FilterProcessor.RED_INDEX] - lowValue) * 255 / range
      )
      pixels[i + FilterProcessor.GREEN_INDEX] = FilterProcessor.clamp(
        (pixels[i + FilterProcessor.GREEN_INDEX] - lowValue) * 255 / range
      )
      pixels[i + FilterProcessor.BLUE_INDEX] = FilterProcessor.clamp(
        (pixels[i + FilterProcessor.BLUE_INDEX] - lowValue) * 255 / range
      )
    }
  }

  private static applyBackgroundAndTextTuning(pixels: Uint8Array, config: SceneEnhanceConfig): void {
    for (let i = 0; i < pixels.length; i += 4) {
      let red = pixels[i + FilterProcessor.RED_INDEX]
      let green = pixels[i + FilterProcessor.GREEN_INDEX]
      let blue = pixels[i + FilterProcessor.BLUE_INDEX]

      const luminance = FilterProcessor.getLuminance(red, green, blue)
      const saturation = FilterProcessor.getSaturationSpan(red, green, blue)

      if (luminance >= config.backgroundThreshold && saturation <= config.backgroundSaturationLimit) {
        const lightWeight = (luminance - config.backgroundThreshold) / Math.max(1, 255 - config.backgroundThreshold)
        const saturationWeight = 1 - saturation / Math.max(1, config.backgroundSaturationLimit)
        const whitenMix = FilterProcessor.clampRange(config.backgroundLift * lightWeight * saturationWeight, 0, 0.75)
        red = FilterProcessor.clamp(red + (255 - red) * whitenMix)
        green = FilterProcessor.clamp(green + (255 - green) * whitenMix)
        blue = FilterProcessor.clamp(blue + (255 - blue) * whitenMix)
      } else {
        const textWeight = (config.backgroundThreshold - luminance) / Math.max(1, config.backgroundThreshold)
        const darkenRatio = FilterProcessor.clampRange(config.textBoost * textWeight * 0.24, 0, 0.26)
        red = FilterProcessor.clamp(red * (1 - darkenRatio))
        green = FilterProcessor.clamp(green * (1 - darkenRatio))
        blue = FilterProcessor.clamp(blue * (1 - darkenRatio))
      }

      pixels[i + FilterProcessor.RED_INDEX] = red
      pixels[i + FilterProcessor.GREEN_INDEX] = green
      pixels[i + FilterProcessor.BLUE_INDEX] = blue
    }
  }

  private static applySaturationBoost(pixels: Uint8Array, saturationBoost: number): void {
    if (saturationBoost === 1) {
      return
    }

    for (let i = 0; i < pixels.length; i += 4) {
      const red = pixels[i + FilterProcessor.RED_INDEX]
      const green = pixels[i + FilterProcessor.GREEN_INDEX]
      const blue = pixels[i + FilterProcessor.BLUE_INDEX]
      const gray = FilterProcessor.getLuminance(red, green, blue)
      pixels[i + FilterProcessor.RED_INDEX] = FilterProcessor.clamp(gray + (red - gray) * saturationBoost)
      pixels[i + FilterProcessor.GREEN_INDEX] = FilterProcessor.clamp(gray + (green - gray) * saturationBoost)
      pixels[i + FilterProcessor.BLUE_INDEX] = FilterProcessor.clamp(gray + (blue - gray) * saturationBoost)
    }
  }

  private static applyUnsharpMask(pixels: Uint8Array, width: number, height: number, amount: number): void {
    if (amount <= 0 || width < 3 || height < 3) {
      return
    }

    const original = new Uint8Array(pixels.length)
    original.set(pixels)

    for (let y = 1; y < height - 1; y++) {
      for (let x = 1; x < width - 1; x++) {
        const currentIndex = (y * width + x) * 4
        for (let channel = 0; channel < 3; channel++) {
          const center = original[currentIndex + channel]
          const top = original[((y - 1) * width + x) * 4 + channel]
          const bottom = original[((y + 1) * width + x) * 4 + channel]
          const left = original[(y * width + (x - 1)) * 4 + channel]
          const right = original[(y * width + (x + 1)) * 4 + channel]
          const blur = (center * 4 + top + bottom + left + right) / 8
          const sharpened = center + (center - blur) * amount
          pixels[currentIndex + channel] = FilterProcessor.clamp(sharpened)
        }
        pixels[currentIndex + FilterProcessor.ALPHA_INDEX] = original[currentIndex + FilterProcessor.ALPHA_INDEX]
      }
    }
  }

  private static buildLuminanceHistogram(pixels: Uint8Array): number[] {
    const histogram: number[] = new Array<number>(256).fill(0)
    for (let i = 0; i < pixels.length; i += 4) {
      const luminance = Math.round(FilterProcessor.getLuminance(
        pixels[i + FilterProcessor.RED_INDEX],
        pixels[i + FilterProcessor.GREEN_INDEX],
        pixels[i + FilterProcessor.BLUE_INDEX]
      ))
      histogram[FilterProcessor.clamp(luminance)] += 1
    }
    return histogram
  }

  private static resolvePercentile(histogram: number[], percentile: number): number {
    const normalized = FilterProcessor.clampRange(percentile, 0, 1)
    let total = 0
    for (let i = 0; i < histogram.length; i++) {
      total += histogram[i]
    }
    if (total <= 0) {
      return 0
    }

    const target = total * normalized
    let cumulative = 0
    for (let i = 0; i < histogram.length; i++) {
      cumulative += histogram[i]
      if (cumulative >= target) {
        return i
      }
    }
    return histogram.length - 1
  }

  private static getLuminance(red: number, green: number, blue: number): number {
    return red * 0.299 + green * 0.587 + blue * 0.114
  }

  private static getSaturationSpan(red: number, green: number, blue: number): number {
    return Math.max(red, green, blue) - Math.min(red, green, blue)
  }

  private static clamp(value: number): number {
    return Math.max(0, Math.min(255, Math.round(value)))
  }

  private static clampRange(value: number, min: number, max: number): number {
    return Math.max(min, Math.min(max, value))
  }

  static getFilterName(mode: FilterMode): string {
    switch (mode) {
      case FilterMode.NONE:
        return '原图'
      case FilterMode.AUTO:
        return '自动'
      case FilterMode.BW:
        return '黑白'
      case FilterMode.COLOR:
        return '彩色'
      case FilterMode.PHOTO:
        return '照片'
      case FilterMode.SHARPEN:
        return '锐化'
      default:
        return '未知'
    }
  }

  static getAllModes(): FilterMode[] {
    return [
      FilterMode.NONE,
      FilterMode.AUTO,
      FilterMode.BW,
      FilterMode.COLOR,
      FilterMode.PHOTO,
      FilterMode.SHARPEN
    ]
  }
}
