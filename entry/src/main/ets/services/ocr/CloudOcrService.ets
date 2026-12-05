/**
 * OCR 服务门面
 *
 * 默认使用鸿蒙自带的 CoreVisionKit 文字识别（textRecognition），
 * 完全在本机运行、不需要任何第三方接口。
 * 如果你的场景需要更高精度或版面还原，实现 CloudOcrProvider 后替换即可。
 */
import { image } from '@kit.ImageKit'
import { textRecognition } from '@kit.CoreVisionKit'
import { OCRResult } from './CloudOcrModels'

const TAG = 'CloudOcrService'

export interface CloudOcrProvider {
  readonly name: string
  recognize(pixelMap: image.PixelMap): Promise<OCRResult>
}

/** 基于 HarmonyOS CoreVisionKit 的本地 OCR */
export class NativeOcrProvider implements CloudOcrProvider {
  readonly name: string = 'core-vision-kit'

  async recognize(pixelMap: image.PixelMap): Promise<OCRResult> {
    const visionInfo: textRecognition.VisionInfo = { pixelMap: pixelMap }
    const config: textRecognition.TextRecognitionConfiguration = { isDirectionDetectionSupported: false }
    const result: textRecognition.TextRecognitionResult = await textRecognition.recognizeText(visionInfo, config)

    const fullText: string = result.value ? result.value : ''
    const lines: string[] = []
    if (result.blocks) {
      for (const block of result.blocks) {
        const blockText: string = block.value ? block.value : ''
        if (blockText.length > 0) {
          lines.push(blockText)
        }
      }
    }
    const paragraphs: string[] = lines.length > 0 ? lines : fullText.split('\n').filter((s: string) => s.length > 0)
    return {
      success: fullText.length > 0,
      text: fullText,
      paragraphs: paragraphs
    }
  }
}

export class CloudOcrService {
  private provider: CloudOcrProvider = new NativeOcrProvider()
  private static instance: CloudOcrService | null = null
  private cancelled: boolean = false

  static getInstance(): CloudOcrService {
    if (!CloudOcrService.instance) {
      CloudOcrService.instance = new CloudOcrService()
    }
    return CloudOcrService.instance
  }

  setProvider(provider: CloudOcrProvider): void {
    this.provider = provider
    console.info(`${TAG} provider switched to ${provider.name}`)
  }

  getProviderName(): string {
    return this.provider.name
  }

  /** 识别本地图片 */
  async recognize(imagePath: string): Promise<OCRResult> {
    const file: image.ImageSource = image.createImageSource(imagePath)
    try {
      const pm: image.PixelMap = await file.createPixelMap()
      return await this.recognizeFromPixelMap(pm)
    } catch (e) {
      const msg: string = e instanceof Error ? e.message : JSON.stringify(e)
      console.error(`${TAG} recognize(${imagePath}) failed: ${msg}`)
      return { success: false, text: '', paragraphs: [], error: msg }
    } finally {
      try {
        file.release()
      } catch (ignore) {
        // 忽略释放异常
      }
    }
  }

  /** 识别内存中的 PixelMap */
  async recognizeFromPixelMap(pixelMap: image.PixelMap): Promise<OCRResult> {
    if (this.cancelled) {
      this.cancelled = false
      return { success: false, text: '', paragraphs: [], error: 'cancelled' }
    }
    try {
      const result: OCRResult = await this.provider.recognize(pixelMap)
      console.info(`${TAG} recognized ${result.text.length} chars via ${this.provider.name}`)
      return result
    } catch (e) {
      const msg: string = e instanceof Error ? e.message : JSON.stringify(e)
      console.error(`${TAG} recognize pixelMap failed: ${msg}`)
      return { success: false, text: '', paragraphs: [], error: msg }
    }
  }

  cancel(): void {
    this.cancelled = true
  }
}

export const cloudOcrService: CloudOcrService = CloudOcrService.getInstance()
