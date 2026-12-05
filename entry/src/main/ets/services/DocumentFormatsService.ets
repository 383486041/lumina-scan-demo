import { DocumentService } from './DocumentService'
import { httpClient } from '../common/http/HttpClient'
import { RemoteDataHelper } from './RemoteDataHelper'

export type DocumentFormatType = 'pdf' | 'word' | 'excel'

export interface FormatInfo {
  format: DocumentFormatType
  status: string
  url?: string
  fileSize?: number
  mimeType?: string
  serverFormat?: string
}

export interface DocumentFormatsPageInfo {
  id: string
  pageNumber: number
  imageUrl: string
  thumbnailUrl?: string
  order: number
  width?: number
  height?: number
  fileSize?: number
  originalImageUrl?: string
}

export interface DocumentFormatsData {
  documentId: string
  title?: string
  docType?: string
  pageCount: number
  originalFileUrl?: string
  pdfFormat?: FormatInfo
  wordFormat?: FormatInfo
  excelFormat?: FormatInfo
  pages: DocumentFormatsPageInfo[]
}

interface DocumentFormatsQuery {
  includePages: boolean
  forceRefresh: number
}

interface UploadDocumentFormatRequest {
  formatType: DocumentFormatType
  format_type?: DocumentFormatType
  fileUrl: string
  file_url?: string
  fileSize: number
  file_size?: number
  mimeType?: string
  mime_type?: string
  generatedBy?: string
  generated_by?: string
}

const READY_STATUSES: string[] = ['success', 'ready', 'completed', 'complete', 'finished', 'done', 'succeeded']
const FAILED_STATUSES: string[] = ['failed', 'error', 'cancelled', 'canceled']
const PROCESSING_STATUSES: string[] = ['pending', 'processing', 'converting', 'generating', 'queued', 'running']

class DocumentFormatsService {
  private static instance: DocumentFormatsService | null = null

  static getInstance(): DocumentFormatsService {
    if (!DocumentFormatsService.instance) {
      DocumentFormatsService.instance = new DocumentFormatsService()
    }
    return DocumentFormatsService.instance
  }

  async getDocumentFormats(documentId: string, forceRefresh: boolean = false): Promise<DocumentFormatsData | null> {
    const remoteId = this.resolveRemoteId(documentId)
    if (!remoteId) {
      return null
    }

    const query: DocumentFormatsQuery = {
      includePages: true,
      forceRefresh: forceRefresh ? 1 : 0
    }
    const response = await httpClient.get<Object>(`/documents/${remoteId}/formats`, query)
    const data = RemoteDataHelper.unwrapData(response.data)
    this.logRawFormatSnapshot(remoteId, data)
    const mapped = this.mapFormats(remoteId, data)
    console.info(
      `[DocumentFormatsService] remoteId=${remoteId}, pdf=${mapped.pdfFormat?.status || '-'}|${mapped.pdfFormat?.url ? 'Y' : 'N'}, ` +
      `word=${mapped.wordFormat?.status || '-'}|${mapped.wordFormat?.url ? 'Y' : 'N'}, ` +
      `excel=${mapped.excelFormat?.status || '-'}|${mapped.excelFormat?.url ? 'Y' : 'N'}`
    )
    return mapped
  }

  async exportDocument(documentId: string, format: DocumentFormatType): Promise<FormatInfo | null> {
    const remoteId = this.resolveRemoteId(documentId)
    if (!remoteId) {
      throw new Error('当前文档不支持云端格式生成')
    }
    console.info(`[DocumentFormatsService] export request remoteId=${remoteId}, format=${format}`)
    const response = await httpClient.post<Object>(`/documents/${remoteId}/export?format=${format}`)
    const data = RemoteDataHelper.unwrapData(response.data)
    const exportInfo = this.readExportFormatInfo(format, data)
    console.info(
      `[DocumentFormatsService] export response remoteId=${remoteId}, format=${format}, ` +
      `serverFormat=${exportInfo?.serverFormat || '-'}, status=${exportInfo?.status || '-'}, ` +
      `hasUrl=${exportInfo?.url ? 'Y' : 'N'}`
    )
    return exportInfo
  }

  async syncUploadedFormat(documentId: string, format: DocumentFormatType, fileUrl: string,
    fileSize: number, mimeType?: string): Promise<void> {
    const remoteId = this.resolveRemoteId(documentId)
    if (!remoteId) {
      throw new Error('当前文档不支持云端格式回传')
    }

    const payload: UploadDocumentFormatRequest = {
      formatType: format,
      format_type: format,
      fileUrl: fileUrl,
      file_url: fileUrl,
      fileSize: fileSize,
      file_size: fileSize,
      generatedBy: 'client',
      generated_by: 'client'
    }
    if (mimeType) {
      payload.mimeType = mimeType
      payload.mime_type = mimeType
    }

    try {
      await httpClient.put(`/documents/${remoteId}/formats/${format}/upload`, payload)
      console.info(`[DocumentFormatsService] sync upload success remoteId=${remoteId}, format=${format}`)
    } catch (err) {
      console.warn(`[DocumentFormatsService] sync upload fallback remoteId=${remoteId}, format=${format}, err=${JSON.stringify(err)}`)
      await httpClient.post(`/documents/${remoteId}/formats`, payload)
      console.info(`[DocumentFormatsService] sync upload fallback success remoteId=${remoteId}, format=${format}`)
    }
  }

  async waitForFormatReady(documentId: string, format: DocumentFormatType,
    maxAttempts: number = 12, intervalMs: number = 2000): Promise<FormatInfo | null> {
    for (let attempt = 0; attempt < maxAttempts; attempt++) {
      const data = await this.getDocumentFormats(documentId, true)
      const target = this.getFormatInfo(data, format)
      console.info(
        `[DocumentFormatsService] wait format=${format}, attempt=${attempt + 1}/${maxAttempts}, ` +
        `status=${target?.status || '-'}, hasUrl=${target?.url ? 'Y' : 'N'}`
      )
      if (target && this.isReady(target)) {
        return target
      }
      if (target && this.isFailed(target)) {
        throw new Error(`${format.toUpperCase()} 生成失败`)
      }
      if (attempt < maxAttempts - 1) {
        await this.sleep(intervalMs)
      }
    }
    console.warn(`[DocumentFormatsService] wait timeout format=${format}, documentId=${documentId}`)
    return null
  }

  /**
   * 删除服务端指定格式的缓存（对照安卓端 DocumentFormatsRepository.clearCache）
   * 使服务端旧的 Word/Excel/PDF 格式失效，下次访问时强制重新生成
   */
  async deleteServerFormat(documentId: string, format: DocumentFormatType): Promise<void> {
    const remoteId = this.resolveRemoteId(documentId)
    if (!remoteId) {
      return
    }
    try {
      await httpClient.delete(`/documents/${remoteId}/formats/${format}`)
      console.info(`[DocumentFormatsService] deleteServerFormat success remoteId=${remoteId}, format=${format}`)
    } catch (err) {
      console.warn(`[DocumentFormatsService] deleteServerFormat failed remoteId=${remoteId}, format=${format}: ${JSON.stringify(err)}`)
    }
  }

  /**
   * 删除服务端所有格式的缓存
   */
  async deleteAllServerFormats(documentId: string): Promise<void> {
    const formats: DocumentFormatType[] = ['pdf', 'word', 'excel']
    for (const format of formats) {
      await this.deleteServerFormat(documentId, format)
    }
  }

  getFormatInfo(data: DocumentFormatsData | null, format: DocumentFormatType): FormatInfo | undefined {
    if (!data) {
      return undefined
    }
    switch (format) {
      case 'pdf':
        return data.pdfFormat
      case 'word':
        return data.wordFormat
      case 'excel':
        return data.excelFormat
      default:
        return undefined
    }
  }

  isReady(format: FormatInfo): boolean {
    const status = format.status.toLowerCase()
    if (READY_STATUSES.includes(status)) {
      return !!format.url
    }
    return !!format.url && !FAILED_STATUSES.includes(status) && !PROCESSING_STATUSES.includes(status)
  }

  isFailed(format: FormatInfo): boolean {
    const status = format.status.toLowerCase()
    return FAILED_STATUSES.includes(status)
  }

  private mapFormats(documentId: string, record: Record<string, Object>): DocumentFormatsData {
    const formatsRecord = RemoteDataHelper.readRecord(record, ['formats']) || {}
    const metadata = RemoteDataHelper.readRecord(record, ['metadata']) || {}
    const imageFormat = RemoteDataHelper.readRecord(formatsRecord, ['image']) || {}
    const pdfUrl = RemoteDataHelper.readString(metadata, ['pdf_url', 'pdfUrl', 'preview_url', 'previewUrl'])
    const wordUrl = RemoteDataHelper.readString(metadata, ['word_url', 'wordUrl'])
    const excelUrl = RemoteDataHelper.readString(metadata, ['excel_url', 'excelUrl'])

    return {
      documentId: documentId,
      title: RemoteDataHelper.readString(record, ['title', 'doc_name']) || undefined,
      docType: RemoteDataHelper.readString(record, ['docType', 'doc_type', 'fileFormat', 'file_format']) || undefined,
      pageCount: RemoteDataHelper.readNumber(record, ['pageCount', 'page_count', 'total_pages']),
      originalFileUrl: RemoteDataHelper.readString(
        record,
        ['originalFileUrl', 'original_file_url', 'fileUrl', 'file_url', 'preview_url', 'previewUrl', 'url']
      ) || undefined,
      pdfFormat: this.readFormatInfo('pdf', formatsRecord, pdfUrl),
      wordFormat: this.readFormatInfo('word', formatsRecord, wordUrl),
      excelFormat: this.readFormatInfo('excel', formatsRecord, excelUrl),
      pages: this.readPages(imageFormat)
    }
  }

  private readFormatInfo(format: DocumentFormatType, formatsRecord: Record<string, Object>,
    fallbackUrl: string = ''): FormatInfo | undefined {
    const formatRecord = RemoteDataHelper.readRecord(formatsRecord, [format])
    if (!formatRecord && !fallbackUrl) {
      return undefined
    }

    const status = formatRecord
      ? RemoteDataHelper.readString(
        formatRecord,
        ['convert_status', 'convertStatus', 'status', 'state', 'task_status', 'taskStatus'],
        fallbackUrl ? 'success' : 'pending'
      )
      : 'success'
    const url = formatRecord
      ? RemoteDataHelper.readString(
        formatRecord,
        [
          'file_url',
          'fileUrl',
          'downloadPath',
          'download_path',
          'downloadUrl',
          'download_url',
          'preview_url',
          'previewUrl',
          'signed_url',
          'signedUrl',
          'oss_url',
          'ossUrl',
          'url',
          'file_path',
          'filePath'
        ],
        fallbackUrl
      )
      : fallbackUrl
    const fileSize = formatRecord
      ? RemoteDataHelper.readNumber(formatRecord, ['file_size', 'fileSize', 'size'], 0)
      : 0
    const mimeType = formatRecord
      ? RemoteDataHelper.readString(formatRecord, ['mime_type', 'mimeType', 'content_type', 'contentType'])
      : ''

    const info: FormatInfo = {
      format: format,
      status: status || 'pending'
    }
    if (url) {
      info.url = url
    }
    if (fileSize > 0) {
      info.fileSize = fileSize
    }
    if (mimeType) {
      info.mimeType = mimeType
    }
    return info
  }

  private readExportFormatInfo(format: DocumentFormatType, record: Record<string, Object>): FormatInfo | null {
    const nestedRecord = RemoteDataHelper.readRecord(record, [format, 'result', 'file'])
    const source = nestedRecord || record
    const url = RemoteDataHelper.readString(
      source,
      [
        'file_url',
        'fileUrl',
        'downloadPath',
        'download_path',
        'downloadUrl',
        'download_url',
        'preview_url',
        'previewUrl',
        'signed_url',
        'signedUrl',
        'oss_url',
        'ossUrl',
        'url',
        'file_path',
        'filePath'
      ]
    )
    const success = RemoteDataHelper.readBoolean(source, ['success'], false) ||
      RemoteDataHelper.readBoolean(record, ['success'], false)
    const status = RemoteDataHelper.readString(
      source,
      ['convert_status', 'convertStatus', 'status', 'state', 'task_status', 'taskStatus'],
      success || !!url ? 'success' : 'pending'
    )
    const fileSize = RemoteDataHelper.readNumber(source, ['file_size', 'fileSize', 'size'], 0)
    const mimeType = RemoteDataHelper.readString(source, ['mime_type', 'mimeType', 'content_type', 'contentType'])
    const serverFormat = RemoteDataHelper.readString(source, ['format', 'format_type', 'file_format', 'fileFormat'])

    if (!url && !success && !status) {
      return null
    }

    const info: FormatInfo = {
      format: format,
      status: status || 'pending'
    }
    if (url) {
      info.url = url
    }
    if (fileSize > 0) {
      info.fileSize = fileSize
    }
    if (mimeType) {
      info.mimeType = mimeType
    }
    if (serverFormat) {
      info.serverFormat = serverFormat
    }
    return info
  }

  private readPages(imageFormat: Record<string, Object>): DocumentFormatsPageInfo[] {
    const rawPages = RemoteDataHelper.readArray(imageFormat, ['pages'])
    const pages: DocumentFormatsPageInfo[] = []

    for (let index = 0; index < rawPages.length; index++) {
      const item = rawPages[index]
      const imageUrl = RemoteDataHelper.readString(item, ['imageUrl', 'image_url', 'processedImage', 'processed_image', 'url', 'thumbnail'])
      if (!imageUrl) {
        continue
      }

      pages.push({
        id: RemoteDataHelper.readString(item, ['id', 'pageId'], `format_page_${index}`),
        pageNumber: RemoteDataHelper.readNumber(item, ['pageNumber', 'page_number'], index + 1),
        imageUrl: imageUrl,
        thumbnailUrl: RemoteDataHelper.readString(item, ['thumbnailUrl', 'thumbnail_url', 'thumbnail'], imageUrl) || undefined,
        order: RemoteDataHelper.readNumber(item, ['order', 'sortOrder', 'sort_order'], index),
        width: this.readOptionalNumber(item, ['width']),
        height: this.readOptionalNumber(item, ['height']),
        fileSize: this.readOptionalNumber(item, ['fileSize', 'file_size']),
        originalImageUrl: RemoteDataHelper.readString(item, ['originalImageUrl', 'originalImage', 'original_image', 'originalUrl', 'original_url']) || undefined
      })
    }

    return pages
  }

  private readOptionalNumber(record: Record<string, Object>, keys: string[]): number | undefined {
    const value = RemoteDataHelper.readNumber(record, keys, -1)
    return value >= 0 ? value : undefined
  }

  private resolveRemoteId(documentId: string): string {
    if (DocumentService.isCloudDocumentId(documentId)) {
      const remoteId = DocumentService.getRemoteId(documentId)
      return remoteId ? String(remoteId) : ''
    }
    return ''
  }

  private sleep(ms: number): Promise<void> {
    return new Promise<void>((resolve) => {
      setTimeout(() => resolve(), ms)
    })
  }

  private logRawFormatSnapshot(remoteId: string, record: Record<string, Object>): void {
    const formatsRecord = RemoteDataHelper.readRecord(record, ['formats']) || {}
    const metadata = RemoteDataHelper.readRecord(record, ['metadata']) || {}
    const keys = Object.keys(record)
    console.info(`[DocumentFormatsService] raw remoteId=${remoteId}, keys=${keys.join(',')}`)
    console.info(`[DocumentFormatsService] raw metadata=${this.safeStringify(metadata)}`)
    console.info(`[DocumentFormatsService] raw pdf=${this.safeStringify(RemoteDataHelper.readRecord(formatsRecord, ['pdf']))}`)
    console.info(`[DocumentFormatsService] raw word=${this.safeStringify(RemoteDataHelper.readRecord(formatsRecord, ['word']))}`)
    console.info(`[DocumentFormatsService] raw excel=${this.safeStringify(RemoteDataHelper.readRecord(formatsRecord, ['excel']))}`)
  }

  private safeStringify(value: Object | null | undefined): string {
    try {
      if (!value) {
        return '<empty>'
      }
      const text = JSON.stringify(value)
      return text.length > 1200 ? `${text.substring(0, 1200)}...(truncated)` : text
    } catch (err) {
      return `<unserializable:${JSON.stringify(err)}>`
    }
  }
}

export const documentFormatsService = DocumentFormatsService.getInstance()
export { DocumentFormatsService }
