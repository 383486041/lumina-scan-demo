/**
 * 云端能力抽象层 —— 数据模型
 *
 * 本仓库不内置任何第三方云服务实现。云端增强 / 排版转换 / OCR
 * 全部通过 CloudScanProvider、CloudOcrProvider 两个接口接入，
 * 使用者可以自行实现（自建服务、华为 Cloud Foundation Kit 或其它 OCR 服务）。
 */
import { image } from '@kit.ImageKit'

/** 扫描增强结果 */
export interface ScanEnhanceResult {
  pixelMap: image.PixelMap
  width: number
  height: number
}

/** 处理类型 */
export type CloudFunction =
  'auto_select' |        // 通用文档增强
  'handwriting_remover' | // 试卷擦除 / 去手写
  'watermark_remover'    // 去水印

/** 排版转换目标格式 */
export type TypesetFormat = 'word' | 'excel'

/** 排版转换源类型 */
export type TypesetDataType = 'image' | 'pdf'
