/**
 * 云端扫描能力接口 + 本地默认实现
 *
 * 默认实现 LocalScanProvider 只做本机能做的事：
 *  - 增强：走 FilterProcessor 本地滤镜（对比度 / 去阴影 / 二值化）
 *  - 去手写 / 去水印 / 排版转换：需要视觉模型，本机不实现，返回 null 或抛错，由调用方降级
 *
 * 想接自己的服务，实现 CloudScanProvider 后调用
 * cloudScanService.setProvider(...) 即可，业务代码不需要改动。
 */
import { image } from '@kit.ImageKit'
import { FilterProcessor } from '../../features/scan/FilterProcessor'
import { FilterMode } from '../../models/index'
import { CloudFunction, ScanEnhanceResult, TypesetDataType, TypesetFormat } from './CloudScanModels'

export interface CloudScanProvider {
  /** 提供方名称，仅用于日志 */
  readonly name: string

  /** 文档增强 / 去手写 / 去水印；不支持时返回 null（调用方降级到本地滤镜） */
  enhance(pixelMap: image.PixelMap, fn: CloudFunction): Promise<ScanEnhanceResult | null>

  /** 排版转换：图片或 PDF 转 Word / Excel，入参 base64，返回文件二进制 */
  typeset(base64Data: string, format: TypesetFormat, dataType: TypesetDataType): Promise<ArrayBuffer>
}

async function wrap(pixelMap: image.PixelMap): Promise<ScanEnhanceResult> {
  let width: number = 0
  let height: number = 0
  try {
    const info: image.ImageInfo = await pixelMap.getImageInfo()
    width = info.size.width
    height = info.size.height
  } catch (e) {
    width = 0
    height = 0
  }
  return { pixelMap: pixelMap, width: width, height: height }
}

/**
 * 纯本地实现：不联网、不依赖任何第三方接口。
 */
export class LocalScanProvider implements CloudScanProvider {
  readonly name: string = 'local'

  async enhance(pixelMap: image.PixelMap, fn: CloudFunction): Promise<ScanEnhanceResult | null> {
    if (fn === 'handwriting_remover' || fn === 'watermark_remover') {
      return null
    }
    try {
      const filtered: image.PixelMap = await FilterProcessor.applyFilter(pixelMap, FilterMode.AUTO)
      return await wrap(filtered)
    } catch (e) {
      console.warn(`[LocalScanProvider] enhance failed: ${e instanceof Error ? e.message : JSON.stringify(e)}`)
      return null
    }
  }

  async typeset(base64Data: string, format: TypesetFormat, dataType: TypesetDataType): Promise<ArrayBuffer> {
    throw new Error(`本示例未接入「${dataType} 转 ${format}」，请实现 CloudScanProvider.typeset`)
  }
}
