/**
 * 云端扫描服务门面（可插拔）
 *
 * 业务层只认 cloudScanService 这组方法，具体实现可随时替换：
 *   cloudScanService.setProvider(new MyOwnProvider())
 */
import { image } from '@kit.ImageKit'
import { CloudFunction, ScanEnhanceResult, TypesetDataType, TypesetFormat } from './CloudScanModels'
import { CloudScanProvider, LocalScanProvider } from './LocalScanProvider'

const TAG = 'CloudScanService'
const MAX_RETRY = 2

export class CloudScanService {
  private provider: CloudScanProvider = new LocalScanProvider()
  private static instance: CloudScanService | null = null

  static getInstance(): CloudScanService {
    if (!CloudScanService.instance) {
      CloudScanService.instance = new CloudScanService()
    }
    return CloudScanService.instance
  }

  setProvider(provider: CloudScanProvider): void {
    this.provider = provider
    console.info(`${TAG} provider switched to ${provider.name}`)
  }

  getProviderName(): string {
    return this.provider.name
  }

  /** 文档增强（失败或 Provider 不支持时返回 null，调用方降级到本地滤镜） */
  async scanImageWithRetry(pixelMap: image.PixelMap): Promise<ScanEnhanceResult | null> {
    return this.tryEnhance(pixelMap, 'auto_select')
  }

  /** 试卷擦除 / 去手写 */
  async removeHandwritingWithRetry(pixelMap: image.PixelMap): Promise<ScanEnhanceResult | null> {
    return this.tryEnhance(pixelMap, 'handwriting_remover')
  }

  /** 去水印 */
  async removeWatermarkWithRetry(pixelMap: image.PixelMap): Promise<ScanEnhanceResult | null> {
    return this.tryEnhance(pixelMap, 'watermark_remover')
  }

  /** 文档增强（必须成功的场景，例如证件扫描；失败抛错） */
  async scanImageWithRetryOrThrow(pixelMap: image.PixelMap): Promise<ScanEnhanceResult> {
    for (let attempt = 1; attempt <= MAX_RETRY; attempt++) {
      try {
        const result = await this.provider.enhance(pixelMap, 'auto_select')
        if (result) {
          return result
        }
      } catch (e) {
        const msg: string = e instanceof Error ? e.message : JSON.stringify(e)
        console.warn(`${TAG} auto_select attempt ${attempt}/${MAX_RETRY} failed: ${msg}`)
        if (attempt === MAX_RETRY) {
          throw new Error(msg)
        }
      }
    }
    throw new Error('文档增强失败：当前 Provider 未返回结果')
  }

  /** 图片转 Excel */
  async convertImageToExcel(base64Data: string): Promise<ArrayBuffer> {
    return this.provider.typeset(base64Data, 'excel', 'image')
  }

  /** 图片转 Word */
  async convertImageToWord(base64Data: string): Promise<ArrayBuffer> {
    return this.provider.typeset(base64Data, 'word', 'image')
  }

  /** PDF 转 Excel */
  async convertPdfToExcel(base64Data: string): Promise<ArrayBuffer> {
    return this.provider.typeset(base64Data, 'excel', 'pdf')
  }

  /** PDF 转 Word */
  async convertPdfToWord(base64Data: string): Promise<ArrayBuffer> {
    return this.provider.typeset(base64Data, 'word', 'pdf')
  }

  private async tryEnhance(
    pixelMap: image.PixelMap,
    fn: CloudFunction
  ): Promise<ScanEnhanceResult | null> {
    for (let attempt = 1; attempt <= MAX_RETRY; attempt++) {
      try {
        const result = await this.provider.enhance(pixelMap, fn)
        if (result) {
          return result
        }
        return null
      } catch (e) {
        const msg: string = e instanceof Error ? e.message : JSON.stringify(e)
        console.warn(`${TAG} ${fn} attempt ${attempt}/${MAX_RETRY} failed: ${msg}`)
      }
    }
    return null
  }
}

export const cloudScanService: CloudScanService = CloudScanService.getInstance()
