/**
 * OCR 结果模型（与具体服务提供方无关）
 */
export interface OCRResult {
  success: boolean
  text: string
  paragraphs: string[]
  error?: string
}
