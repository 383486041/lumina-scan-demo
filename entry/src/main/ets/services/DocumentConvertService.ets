import { API_BASE_URL } from '../common/Constants'
import { httpClient } from '../common/http/HttpClient'
import { DocumentService } from './DocumentService'
import { DocumentFormatType, FormatInfo } from './DocumentFormatsService'
import { RemoteDataHelper } from './RemoteDataHelper'

export interface ConvertFormatInfo extends FormatInfo {
  taskId?: string
  progress?: number
  errorMessage?: string
  fileName?: string
  pageCount?: number
}

interface PdfOcrExportRequest {
  useCloudEnhance: boolean
  concurrency: number
  language: string
  optimize: number
}

interface PdfToWordRequest {
  fileUrl: string
  documentId?: number
  mode?: string
  ocrLanguage?: string
}

interface WordToPdfRequest {
  fileUrl: string
  documentId?: number
}

interface FileMergeRequest {
  fileUrls: string[]
  documentId?: number
  outputName?: string
}

interface ConvertApiResponseRecord {
  code: number
  message: string
  data: Object
}

const READY_STATUSES: string[] = ['success', 'ready', 'completed', 'complete', 'finished', 'done', 'succeeded']
const FAILED_STATUSES: string[] = ['failed', 'error', 'cancelled', 'canceled']
const PROCESSING_STATUSES: string[] = ['pending', 'processing', 'converting', 'generating', 'queued', 'running']

class DocumentConvertService {
  private static instance: DocumentConvertService | null = null

  static getInstance(): DocumentConvertService {
    if (!DocumentConvertService.instance) {
      DocumentConvertService.instance = new DocumentConvertService()
    }
    return DocumentConvertService.instance
  }

  async exportPdfWithOcr(documentId: string): Promise<ConvertFormatInfo | null> {
    const remoteId = this.resolveRemoteId(documentId)
    if (!remoteId) {
      throw new Error('当前文档不支持服务端 PDF 转换')
    }

    const payload: PdfOcrExportRequest = {
      useCloudEnhance: true,
      concurrency: 3,
      language: 'chi_sim+eng',
      optimize: 3
    }

    console.info(`[DocumentConvertService] pdf-ocr export request remoteId=${remoteId}`)
    const record = await this.requestJson('POST', `/documents/${remoteId}/export/pdf-ocr`, payload)
    const result = this.readConvertInfo('pdf', record)
    console.info(
      `[DocumentConvertService] pdf-ocr export response remoteId=${remoteId}, status=${result?.status || '-'}, ` +
      `hasUrl=${result?.url ? 'Y' : 'N'}, taskId=${result?.taskId || '-'}`
    )
    return result
  }

  /**
   * 合并多个 Word 文件（服务端合并）
   * 对照安卓端 ConvertApi.mergeWordDocuments
   * API: POST /convert/word-merge
   */
  async mergeWordFiles(fileUrls: string[], documentId?: number, outputName?: string): Promise<string> {
    const payload: FileMergeRequest = { fileUrls: fileUrls }
    if (documentId !== undefined && documentId > 0) {
      payload.documentId = documentId
    }
    if (outputName) {
      payload.outputName = outputName
    }

    console.info(`[DocumentConvertService] word-merge request, fileCount=${fileUrls.length}`)
    const record = await this.requestJson('POST', '/convert/word-merge', payload)
    const result = this.readConvertInfo('word', record)
    if (!result || !result.url) {
      throw new Error('Word 合并失败：未返回下载地址')
    }
    console.info(`[DocumentConvertService] word-merge done, url=${result.url.substring(0, 80)}`)
    return result.url
  }

  /**
   * 合并多个 Excel 文件（服务端合并）
   * API: POST /convert/excel-merge
   */
  async mergeExcelFiles(fileUrls: string[], documentId?: number, outputName?: string): Promise<string> {
    const payload: FileMergeRequest = { fileUrls: fileUrls }
    if (documentId !== undefined && documentId > 0) {
      payload.documentId = documentId
    }
    if (outputName) {
      payload.outputName = outputName
    }

    console.info(`[DocumentConvertService] excel-merge request, fileCount=${fileUrls.length}`)
    const record = await this.requestJson('POST', '/convert/excel-merge', payload)
    const result = this.readConvertInfo('excel', record)
    if (!result || !result.url) {
      throw new Error('Excel 合并失败：未返回下载地址')
    }
    console.info(`[DocumentConvertService] excel-merge done, url=${result.url.substring(0, 80)}`)
    return result.url
  }

  /**
   * PDF → Word（对齐安卓端 ConvertApi.convertPdfToWordV2）
   * API: POST /convert/pdf-to-word
   */
  async convertPdfToWord(fileUrl: string, documentId?: number): Promise<ConvertFormatInfo | null> {
    const payload: PdfToWordRequest = { fileUrl, mode: 'auto', ocrLanguage: 'chi_sim+eng' }
    if (documentId !== undefined && documentId > 0) {
      payload.documentId = documentId
    }
    console.info(`[DocumentConvertService] pdf-to-word request fileUrl=${fileUrl.substring(0, 80)}`)
    const record = await this.requestJson('POST', '/convert/pdf-to-word', payload)
    const result = this.readConvertInfo('word', record)
    console.info(
      `[DocumentConvertService] pdf-to-word response status=${result?.status || '-'}, ` +
      `hasUrl=${result?.url ? 'Y' : 'N'}, taskId=${result?.taskId || '-'}`
    )
    return result
  }

  /**
   * PDF → Excel（对齐安卓端 ConvertApi.convertPdfToExcel）
   * API: POST /convert/pdf-to-excel
   */
  async convertPdfToExcel(fileUrl: string, documentId?: number): Promise<ConvertFormatInfo | null> {
    const payload: PdfToWordRequest = { fileUrl, mode: 'auto', ocrLanguage: 'chi_sim+eng' }
    if (documentId !== undefined && documentId > 0) {
      payload.documentId = documentId
    }
    console.info(`[DocumentConvertService] pdf-to-excel request fileUrl=${fileUrl.substring(0, 80)}`)
    const record = await this.requestJson('POST', '/convert/pdf-to-excel', payload)
    const result = this.readConvertInfo('excel', record)
    console.info(
      `[DocumentConvertService] pdf-to-excel response status=${result?.status || '-'}, ` +
      `hasUrl=${result?.url ? 'Y' : 'N'}, taskId=${result?.taskId || '-'}`
    )
    return result
  }

  /**
   * Word → Excel（对齐安卓端 ConvertApi.convertWordToExcel）
   * API: POST /convert/word-to-excel
   */
  async convertWordToExcel(fileUrl: string, documentId?: number): Promise<ConvertFormatInfo | null> {
    const payload: WordToPdfRequest = { fileUrl }
    if (documentId !== undefined && documentId > 0) {
      payload.documentId = documentId
    }
    console.info(`[DocumentConvertService] word-to-excel request fileUrl=${fileUrl.substring(0, 80)}`)
    const record = await this.requestJson('POST', '/convert/word-to-excel', payload)
    const result = this.readConvertInfo('excel', record)
    console.info(
      `[DocumentConvertService] word-to-excel response status=${result?.status || '-'}, ` +
      `hasUrl=${result?.url ? 'Y' : 'N'}, taskId=${result?.taskId || '-'}`
    )
    return result
  }

  async convertWordToPdf(fileUrl: string, documentId?: number): Promise<ConvertFormatInfo | null> {
    const payload: WordToPdfRequest = { fileUrl: fileUrl }
    if (documentId !== undefined && documentId > 0) {
      payload.documentId = documentId
    }

    console.info(`[DocumentConvertService] word-to-pdf request fileUrl=${fileUrl.substring(0, 80)}`)
    const record = await this.requestJson('POST', '/convert/word-to-pdf', payload)
    const result = this.readConvertInfo('pdf', record)
    console.info(
      `[DocumentConvertService] word-to-pdf response status=${result?.status || '-'}, ` +
      `hasUrl=${result?.url ? 'Y' : 'N'}, taskId=${result?.taskId || '-'}`
    )
    return result
  }

  /**
   * Excel → Word（对齐文档 /convert/excel-to-word 接口）
   */
  async convertExcelToWord(fileUrl: string, documentId?: number): Promise<ConvertFormatInfo | null> {
    const payload: WordToPdfRequest = { fileUrl: fileUrl }
    if (documentId !== undefined && documentId > 0) {
      payload.documentId = documentId
    }

    console.info(`[DocumentConvertService] excel-to-word request fileUrl=${fileUrl.substring(0, 80)}`)
    const record = await this.requestJson('POST', '/convert/excel-to-word', payload)
    const result = this.readConvertInfo('word', record)
    console.info(
      `[DocumentConvertService] excel-to-word response status=${result?.status || '-'}, ` +
      `hasUrl=${result?.url ? 'Y' : 'N'}, taskId=${result?.taskId || '-'}`
    )
    return result
  }

  /**
   * Excel → PDF（两步链路：Excel→Word→PDF，参照文档说明）
   */
  async convertExcelToPdf(fileUrl: string, documentId?: number): Promise<ConvertFormatInfo | null> {
    // Step 1: Excel → Word
    console.info(`[DocumentConvertService] excel-to-pdf: step1 excel→word`)
    const wordResult = await this.convertExcelToWord(fileUrl, documentId)
    const wordUrl = wordResult?.url || ''
    if (!wordUrl) {
      // 等待异步任务
      if (wordResult?.taskId) {
        const ready = await this.waitForTaskReady(wordResult.taskId, 'word', 15, 2000)
        if (ready?.url) {
          return this.convertWordToPdf(ready.url, documentId)
        }
      }
      console.warn('[DocumentConvertService] excel-to-pdf: step1 failed, no word url')
      return null
    }

    // Step 2: Word → PDF
    console.info(`[DocumentConvertService] excel-to-pdf: step2 word→pdf`)
    return this.convertWordToPdf(wordUrl, documentId)
  }

  async waitForTaskReady(taskId: string, format: DocumentFormatType, maxAttempts: number = 12,
    intervalMs: number = 2000): Promise<ConvertFormatInfo | null> {
    if (!taskId) {
      return null
    }

    for (let attempt = 0; attempt < maxAttempts; attempt++) {
      const record = await this.requestJson('GET', `/convert/status/${taskId}`)
      const result = this.readConvertInfo(format, record)
      console.info(
        `[DocumentConvertService] wait taskId=${taskId}, attempt=${attempt + 1}/${maxAttempts}, ` +
        `status=${result?.status || '-'}, hasUrl=${result?.url ? 'Y' : 'N'}`
      )
      if (result && this.isReady(result)) {
        return result
      }
      if (result && this.isFailed(result)) {
        throw new Error(result.errorMessage || `${format.toUpperCase()} 转换失败`)
      }
      if (attempt < maxAttempts - 1) {
        await this.sleep(intervalMs)
      }
    }

    console.warn(`[DocumentConvertService] wait timeout taskId=${taskId}, format=${format}`)
    return null
  }

  isReady(info: ConvertFormatInfo): boolean {
    const status = (info.status || '').toLowerCase()
    if (READY_STATUSES.includes(status)) {
      return !!info.url
    }
    return !!info.url && !FAILED_STATUSES.includes(status) && !PROCESSING_STATUSES.includes(status)
  }

  isFailed(info: ConvertFormatInfo): boolean {
    return FAILED_STATUSES.includes((info.status || '').toLowerCase())
  }

  private async requestJson(method: 'GET' | 'POST', path: string, payload?: Object): Promise<Record<string, Object>> {
    const url = this.buildUrl(path)
    console.info(`[DocumentConvertService] requestJson ${method} ${url}`)

    const response = method === 'POST'
      ? await httpClient.post<Object>(path, payload)
      : await httpClient.get<Object>(path)

    const result: ConvertApiResponseRecord = {
      code: response.code,
      message: response.message,
      data: response.data as Object
    }
    const resultRecord = RemoteDataHelper.asRecord(result as Object)
    console.info(`[DocumentConvertService] requestJson response => ${this.safeStringify(resultRecord)}`)
    return resultRecord
  }

  private readConvertInfo(format: DocumentFormatType, record: Record<string, Object>): ConvertFormatInfo | null {
    const dataRecord = RemoteDataHelper.readRecord(record, ['data']) || {}
    const source = Object.keys(dataRecord).length > 0 ? dataRecord : record
    const url = RemoteDataHelper.readString(
      source,
      ['downloadUrl', 'download_url', 'resultUrl', 'result_url', 'fileUrl', 'file_url', 'url', 'filePath', 'file_path']
    )
    const taskId = RemoteDataHelper.readString(source, ['taskId', 'task_id'])
    const errorMessage = RemoteDataHelper.readString(source, ['error', 'errorMessage', 'error_message']) ||
      RemoteDataHelper.readString(record, ['error', 'errorMessage', 'error_message'])
    const success = RemoteDataHelper.readBoolean(source, ['success'], false) ||
      RemoteDataHelper.readBoolean(record, ['success'], false)
    const status = this.resolveStatus(source, success, !!url, !!taskId, !!errorMessage)
    if (!url && !taskId && !status && !errorMessage) {
      return null
    }

    const result: ConvertFormatInfo = {
      format: format,
      status: status || 'pending',
      serverFormat: RemoteDataHelper.readString(source, ['format', 'formatType', 'format_type'], format) || format
    }
    if (url) {
      result.url = url
    }
    if (taskId) {
      result.taskId = taskId
    }
    const fileSize = RemoteDataHelper.readNumber(source, ['fileSize', 'file_size', 'size'], 0)
    if (fileSize > 0) {
      result.fileSize = fileSize
    }
    const progress = RemoteDataHelper.readNumber(source, ['progress'], -1)
    if (progress >= 0) {
      result.progress = progress
    }
    const fileName = RemoteDataHelper.readString(source, ['fileName', 'file_name'])
    if (fileName) {
      result.fileName = fileName
    }
    const pageCount = RemoteDataHelper.readNumber(source, ['pageCount', 'page_count'], -1)
    if (pageCount >= 0) {
      result.pageCount = pageCount
    }
    if (errorMessage) {
      result.errorMessage = errorMessage
    }
    if (format === 'pdf') {
      result.mimeType = 'application/pdf'
    }
    return result
  }

  private resolveStatus(record: Record<string, Object>, success: boolean, hasUrl: boolean,
    hasTaskId: boolean, hasError: boolean): string {
    const rawStatus = RemoteDataHelper.readString(record, ['status', 'state', 'taskStatus', 'task_status'])
    if (rawStatus) {
      return rawStatus
    }
    if (hasError) {
      return 'failed'
    }
    if (success || hasUrl) {
      return 'success'
    }
    if (hasTaskId) {
      return 'processing'
    }
    return 'pending'
  }

  private buildUrl(path: string): string {
    if (path.startsWith('http://') || path.startsWith('https://')) {
      return path
    }
    const normalizedBase = API_BASE_URL.endsWith('/') ? API_BASE_URL : `${API_BASE_URL}/`
    const normalizedPath = path.startsWith('/') ? path.substring(1) : path
    return `${normalizedBase}${normalizedPath}`
  }

  private resolveRemoteId(documentId: string): string {
    if (!DocumentService.isCloudDocumentId(documentId)) {
      return ''
    }
    const remoteId = DocumentService.getRemoteId(documentId)
    return remoteId ? String(remoteId) : ''
  }

  private sleep(ms: number): Promise<void> {
    return new Promise<void>((resolve: () => void) => {
      setTimeout(() => resolve(), ms)
    })
  }

  private safeStringify(value: Object | null | undefined): string {
    try {
      const text = JSON.stringify(value || {})
      return text.length > 1200 ? `${text.substring(0, 1200)}...(truncated)` : text
    } catch (err) {
      return `<unserializable:${JSON.stringify(err)}>`
    }
  }
}

export const documentConvertService = DocumentConvertService.getInstance()
export { DocumentConvertService }
