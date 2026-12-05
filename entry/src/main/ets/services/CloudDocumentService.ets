/**
 * 云端文档服务
 */
import { http } from '@kit.NetworkKit'
import { httpClient } from '../common/http/HttpClient'
import { DocType, DocumentModel, DocumentSource, FilterMode, PageModel, SyncStatus, normalizeDocumentTitle } from '../models/index'
import { RemoteDataHelper } from './RemoteDataHelper'
import { ossService } from './OssService'

export interface CloudFilePayload {
  url: string
  originalUrl?: string
  processedUrl?: string
  thumbnailUrl?: string
  width?: number
  height?: number
  fileSize?: number
  enhanceMode?: string
  pageNumber?: number
  mimeType?: string
  metadata?: Record<string, Object>
  type?: string
}

export interface CloudDocumentDetail {
  document: DocumentModel
  pages: PageModel[]
}

interface CloudDocumentListQuery {
  page: number
  pageSize: number
  folder_id?: number
}

interface CloudRecentDocumentsQuery {
  limit: number
}

interface CloudCreateDocumentFileRequest {
  url: string
  original_url: string
  processed_url: string
  thumbnail_url: string
  width?: number
  height?: number
  file_size?: number
  enhance_mode?: string
  page_number: number
  mime_type?: string
  metadata?: Record<string, Object>
  type?: string
}

interface CloudCreateDocumentRequest {
  doc_name: string
  doc_type: string
  folder_id?: number
  process_pdf: boolean
  merge_display?: boolean
  files: CloudCreateDocumentFileRequest[]
}

interface CloudAddPageRequest {
  url: string
  originalUrl: string
  processedUrl: string
  thumbnailUrl: string
  width?: number
  height?: number
  fileSize?: number
  enhanceMode: string
  mimeType?: string
  position: number
}

interface CloudUpdateDocumentRequest {
  title: string
  doc_name?: string
}

interface FinalizeOcrRequest {
  text: string
}

interface ReorderPagesRequest {
  pageIds: number[]
}

export class CloudDocumentService {
  private static instance: CloudDocumentService | null = null

  static getInstance(): CloudDocumentService {
    if (!CloudDocumentService.instance) {
      CloudDocumentService.instance = new CloudDocumentService()
    }
    return CloudDocumentService.instance
  }

  async getDocuments(pageSize: number = 50, folderId?: number): Promise<DocumentModel[]> {
    const query: CloudDocumentListQuery = {
      page: 1,
      pageSize: pageSize,
      folder_id: folderId
    }
    const response = await httpClient.get<Object>('/documents', query)
    const data = RemoteDataHelper.unwrapData(response.data)
    const list = RemoteDataHelper.readArray(data, ['list', 'documents'])
    return list.map((item: Record<string, Object>) => this.mapDocument(item))
  }

  /**
   * 获取指定文件夹下的文档列表
   * 先尝试服务端 folder_id 过滤，再客户端二次过滤兜底
   */
  async getDocumentsByFolder(folderId: string | number, pageSize: number = 50): Promise<DocumentModel[]> {
    const numericId = typeof folderId === 'string' ? Number(folderId) : folderId
    const strId = String(numericId)
    const docs = await this.getDocuments(pageSize, numericId)
    console.info(`[CloudDocService] getDocumentsByFolder(${folderId}): total=${docs.length}, folderIds=${docs.map((d: DocumentModel) => d.folderId).join(',')}`)
    // 客户端二次过滤，确保只返回该文件夹的文档
    const filtered = docs.filter((doc: DocumentModel) => doc.folderId === strId || doc.folderId === String(folderId))
    console.info(`[CloudDocService] after filter: ${filtered.length} docs`)
    return filtered
  }

  async getRecentDocuments(limit: number): Promise<DocumentModel[]> {
    try {
      const query: CloudRecentDocumentsQuery = {
        limit: limit
      }
      const response = await httpClient.get<Object>('/documents/recent', query)
      const data = RemoteDataHelper.unwrapData(response.data)
      const list = RemoteDataHelper.readArray(data, ['list', 'documents'])
      return list.map((item: Record<string, Object>) => this.mapDocument(item))
    } catch (err) {
      const documents = await this.getDocuments(limit)
      return documents.slice(0, limit)
    }
  }

  async getDocumentDetail(remoteId: number): Promise<CloudDocumentDetail> {
    const response = await this.requestDocumentDetail(remoteId)
    const data = RemoteDataHelper.unwrapData(response.data)
    console.info(`[CloudDocService] detail keys=${Object.keys(data).join(',')}`)

    const document = this.mapDocument(data)
    let pages = this.mapPages(document.id, document.remoteId || remoteId, data)
    console.info(`[CloudDocService] mapPages count=${pages.length}, pageCount=${document.pageCount}`)

    // 安卓端逻辑：如果详情接口没有 pages 但 pageCount > 0，额外请求 pages 接口
    if (pages.length === 0 && document.pageCount > 0) {
      console.info(`[CloudDocService] pages empty, fetching /documents/${remoteId}/pages`)
      try {
        const pagesResponse = await httpClient.get<Object>(`/documents/${remoteId}/pages`)
        const pagesData = RemoteDataHelper.unwrapData(pagesResponse.data)
        const rawList = RemoteDataHelper.readArray(pagesData, ['data', 'list', 'pages'])
        console.info(`[CloudDocService] /pages returned ${rawList.length} items`)
        if (rawList.length > 0) {
          // 将 rawList 包装到 record 中让 mapPages 解析
          const wrapper: Record<string, Object> = { 'pages': rawList }
          pages = this.mapPages(document.id, document.remoteId || remoteId, wrapper)
        }
      } catch (err) {
        console.warn(`[CloudDocService] fetch pages fallback failed: ${JSON.stringify(err)}`)
      }
    }

    if (pages.length > 0) {
      console.info(`[CloudDocService] page[0].imagePath=${pages[0].imagePath}`)
    }
    document.pageCount = pages.length > 0 ? pages.length : document.pageCount
    const detail: CloudDocumentDetail = {
      document: document,
      pages: pages
    }
    return detail
  }

  async createDocumentFromFiles(title: string, docType: DocType, files: CloudFilePayload[],
    folderId?: string, processPdf: boolean = false, mergeDisplay?: boolean): Promise<CloudDocumentDetail> {
    const payload: CloudCreateDocumentRequest = {
      doc_name: title,
      doc_type: this.docTypeToString(docType),
      folder_id: folderId ? Number(folderId) : undefined,
      process_pdf: processPdf,
      merge_display: mergeDisplay,
      files: files.map((file: CloudFilePayload, index: number): CloudCreateDocumentFileRequest => {
        const request: CloudCreateDocumentFileRequest = {
          url: file.url,
          original_url: file.originalUrl || file.url,
          processed_url: file.processedUrl || file.url,
          thumbnail_url: file.thumbnailUrl || file.processedUrl || file.url,
          width: file.width,
          height: file.height,
          file_size: file.fileSize,
          enhance_mode: file.enhanceMode,
          page_number: file.pageNumber || index + 1,
          mime_type: file.mimeType,
          metadata: file.metadata,
          type: file.type || 'page'
        }
        return request
      })
    }

    const response = await httpClient.post<Object>('/documents/create-from-files', payload)
    const data = RemoteDataHelper.unwrapData(response.data)
    const remoteId = RemoteDataHelper.readNumber(data, ['documentId', 'id'])
    if (remoteId <= 0) {
      throw new Error('创建云端文档失败')
    }

    return await this.getDocumentDetail(remoteId)
  }

  async addPage(remoteId: number, file: CloudFilePayload, position: number = -1): Promise<void> {
    const payload: CloudAddPageRequest = {
      url: file.url,
      originalUrl: file.originalUrl || file.url,
      processedUrl: file.processedUrl || file.url,
      thumbnailUrl: file.thumbnailUrl || file.processedUrl || file.url,
      width: file.width,
      height: file.height,
      fileSize: file.fileSize,
      enhanceMode: file.enhanceMode || 'none',
      mimeType: file.mimeType,
      position: position
    }
    await httpClient.post(`/documents/${remoteId}/pages`, payload)
  }

  /**
   * 完成 OCR 识别，将文字内容持久化到云端
   * 对齐安卓端 POST /documents/{id}/ocr/finalize
   */
  async finalizeOcr(remoteId: number, text: string): Promise<void> {
    const payload: FinalizeOcrRequest = { text: text }
    await httpClient.post(`/documents/${remoteId}/ocr/finalize`, payload)
  }

  /**
   * 从云端 formats.text 加载 OCR 文字内容
   * 对齐安卓端 DocumentService.getTextExtractResult()
   */
  async getOcrTextFromFormats(remoteId: number): Promise<string> {
    try {
      const response = await httpClient.get<Object>(`/documents/${remoteId}/formats`)
      const data = RemoteDataHelper.unwrapData(response.data)

      const formats = RemoteDataHelper.readRecord(data, ['formats'])
      if (!formats) {
        return ''
      }

      const textFormat = RemoteDataHelper.readRecord(formats, ['text'])
      if (!textFormat) {
        return ''
      }

      const status = RemoteDataHelper.readString(textFormat, ['convertStatus', 'convert_status', 'status'])
      if (status !== 'success') {
        return ''
      }

      let fileUrl = RemoteDataHelper.readString(textFormat, ['fileUrl', 'file_url', 'filePath', 'file_path'])
      if (!fileUrl) {
        return ''
      }

      // 处理相对路径（对齐安卓端逻辑）
      if (!fileUrl.startsWith('http')) {
        fileUrl = `https://kttscanner.oss-cn-hangzhou.aliyuncs.com/${fileUrl}`
      }

      // 签名 URL
      const signedUrl = await ossService.getAccessibleUrl(fileUrl)

      // 下载文本内容
      return await this.downloadTextContent(signedUrl)
    } catch (err) {
      console.error(`[CloudDocService] getOcrTextFromFormats failed: ${JSON.stringify(err)}`)
      return ''
    }
  }

  private async downloadTextContent(url: string): Promise<string> {
    const httpRequest = http.createHttp()
    try {
      const response = await httpRequest.request(url, {
        method: http.RequestMethod.GET,
        readTimeout: 15000,
        connectTimeout: 10000
      })
      if (response.responseCode >= 200 && response.responseCode < 300) {
        return typeof response.result === 'string' ? response.result : ''
      }
      return ''
    } finally {
      httpRequest.destroy()
    }
  }

  async deleteDocument(remoteId: number): Promise<void> {
    await httpClient.delete(`/documents/${remoteId}`)
  }

  async updateDocument(remoteId: number, title: string): Promise<void> {
    const payload: CloudUpdateDocumentRequest = {
      title: title,
      doc_name: title
    }
    await httpClient.put(`/documents/${remoteId}`, payload)
  }

  async deletePage(remoteId: number, pageId: string): Promise<void> {
    await httpClient.delete(`/documents/${remoteId}/pages/${pageId}`)
  }

  /**
   * 页面排序（对标安卓端 PUT /documents/{documentId}/pages/reorder）
   * @param remoteId 云端文档 ID
   * @param pageIds 排序后的云端页面 ID 数组
   */
  async reorderPages(remoteId: number, pageIds: number[]): Promise<void> {
    const body: ReorderPagesRequest = { pageIds: pageIds }
    await httpClient.put(`/documents/${remoteId}/pages/reorder`, body)
  }

  async toggleFavorite(remoteId: number): Promise<boolean> {
    const response = await httpClient.post<Object>(`/documents/${remoteId}/favorite/toggle`)
    const data = RemoteDataHelper.unwrapData(response.data)
    return RemoteDataHelper.readBoolean(data, ['isFavorite', 'is_favorite'])
  }

  private async requestDocumentDetail(remoteId: number) {
    try {
      return await httpClient.get<Object>(`/documents/${remoteId}/detail`)
    } catch (err) {
      return await httpClient.get<Object>(`/documents/${remoteId}`)
    }
  }

  private mapDocument(record: Record<string, Object>): DocumentModel {
    const remoteId = RemoteDataHelper.readNumber(record, ['documentId', 'id'])
    const thumb = RemoteDataHelper.readString(record, [
      'thumbnailUrl',
      'thumbnail_url',
      'thumbnail',
      'coverUrl',
      'cover_image',
      'coverImage'
    ])
    const fileUrl = this.resolveFileUrl(record)
    const docType = this.parseDocType(RemoteDataHelper.readString(record, ['docType', 'doc_type', 'fileFormat', 'file_format']))
    const title = normalizeDocumentTitle(RemoteDataHelper.readString(record, ['title', 'doc_name'], '云端文档'), docType)

    return {
      id: this.buildCloudDocumentId(remoteId),
      title: title,
      folderId: this.readOptionalString(record, ['folderId', 'folder_id']),
      createdAt: RemoteDataHelper.parseTimestamp(record['createdAt'] || record['created_at']),
      updatedAt: RemoteDataHelper.parseTimestamp(record['updatedAt'] || record['updated_at']),
      pageCount: RemoteDataHelper.readNumber(record, ['pageCount', 'page_count']),
      fileSize: RemoteDataHelper.readNumber(record, ['fileSize', 'file_size']),
      thumbnailPath: thumb || fileUrl,
      docType: docType,
      ocrContent: RemoteDataHelper.readString(record, ['ocrContent', 'ocr_content']) || undefined,
      isFavorite: RemoteDataHelper.readBoolean(record, ['isFavorite', 'is_favorite']),
      isDeleted: false,
      syncStatus: SyncStatus.SYNCED,
      cloudId: remoteId,
      cloudUpdatedAt: RemoteDataHelper.parseTimestamp(record['updatedAt'] || record['updated_at']),
      isSynced: true,
      isDirty: false,
      syncRetryCount: 0,
      source: DocumentSource.CLOUD,
      remoteId: remoteId,
      fileUrl: fileUrl || undefined,
      coverUrl: RemoteDataHelper.readString(record, ['coverUrl', 'cover_image', 'thumbnailUrl', 'thumbnail'], thumb || fileUrl),
      previewUrl: RemoteDataHelper.readString(record, ['previewUrl', 'url', 'originalUrl', 'original_url'], fileUrl),
      fileFormat: RemoteDataHelper.readString(record, ['fileFormat', 'file_format'], this.docTypeToString(docType)),
      idPhotoId: docType === DocType.ID_PHOTO
        ? RemoteDataHelper.readNumber(record, ['idPhotoId', 'id_photo_id']) || undefined
        : undefined
    }
  }

  private mapPages(documentId: string, remoteId: number, record: Record<string, Object>): PageModel[] {
    const rawPages = RemoteDataHelper.readArray(record, ['pages'])
    const pages: PageModel[] = []
    for (let index = 0; index < rawPages.length; index++) {
      const page = rawPages[index]
      const imageUrl = RemoteDataHelper.readString(page, [
        'imageUrl',
        'image_url',
        'processedImageUrl',
        'processed_image',
        'url'
      ])
      const thumbUrl = RemoteDataHelper.readString(page, ['thumbnailUrl', 'thumbnail_url'], imageUrl)
      pages.push({
        id: `cloud_page_${remoteId}_${RemoteDataHelper.readNumber(page, ['id', 'pageId'], index + 1)}`,
        documentId: documentId,
        imagePath: imageUrl,
        thumbPath: thumbUrl,
        order: RemoteDataHelper.readNumber(page, ['pageNumber', 'page_number', 'order', 'sortOrder', 'sort_order'], index + 1) - 1,
        filterMode: this.parseFilterMode(RemoteDataHelper.readString(page, ['enhanceMode', 'enhance_mode'], 'none')),
        cloudId: RemoteDataHelper.readNumber(page, ['id', 'pageId']),
        ossUrl: imageUrl,
        ossThumbnailUrl: thumbUrl,
        isDownloaded: true,
        syncStatus: SyncStatus.SYNCED,
        isDirty: false,
        width: this.readOptionalNumber(page, ['width']),
        height: this.readOptionalNumber(page, ['height']),
        fileSize: this.readOptionalNumber(page, ['fileSize', 'file_size']),
        mimeType: RemoteDataHelper.readString(page, ['mimeType', 'mime_type']) || undefined,
        originalUrl: RemoteDataHelper.readString(page, ['originalImageUrl', 'original_image', 'originalUrl', 'original_url']) || undefined,
        processedUrl: RemoteDataHelper.readString(page, ['processedImageUrl', 'processed_image', 'processedUrl', 'processed_url']) || undefined
      })
    }
    return pages
  }

  private resolveFileUrl(record: Record<string, Object>): string {
    const preferredFormat = this.resolvePreferredFileFormat(record)
    if (preferredFormat) {
      const explicitOfficeUrl = RemoteDataHelper.readString(record, ['fileUrl', 'file_url', 'originalUrl', 'original_url'])
      if (explicitOfficeUrl) {
        return explicitOfficeUrl
      }
    } else {
      const direct = RemoteDataHelper.readString(record, ['fileUrl', 'file_url', 'url', 'originalUrl', 'original_url'])
      if (direct) {
        return direct
      }
    }

    const urlFields: string[] = ['fileUrl', 'file_url', 'filePath', 'file_path',
      'downloadUrl', 'download_url', 'url', 'signed_url', 'signedUrl']

    if (preferredFormat) {
      const attachmentUrl = this.findPreferredAttachmentUrl(record, preferredFormat, urlFields)
      if (attachmentUrl) {
        return attachmentUrl
      }
    }

    const formats = RemoteDataHelper.readRecord(record, ['formats'])
    if (formats) {
      if (preferredFormat) {
        const preferredRecord = RemoteDataHelper.readRecord(formats, [preferredFormat])
        if (preferredRecord) {
          const preferredUrl = RemoteDataHelper.readString(preferredRecord, urlFields)
          if (preferredUrl) {
            return preferredUrl
          }
        }
      } else {
        // 检查所有格式（pdf/word/excel）
        for (const fmt of ['pdf', 'word', 'excel']) {
          const fmtRecord = RemoteDataHelper.readRecord(formats, [fmt])
          if (fmtRecord) {
            const fmtUrl = RemoteDataHelper.readString(fmtRecord, urlFields)
            if (fmtUrl) {
              return fmtUrl
            }
          }
        }
      }
    }

    // 回退：从 files/attachments 数组中查找文件 URL（导入的 Word/Excel 附件）
    const fileArrays = RemoteDataHelper.readArray(record, ['files', 'attachments'])
    if (fileArrays.length > 0) {
      const firstFile = fileArrays[0]
      const fileUrl = RemoteDataHelper.readString(firstFile, urlFields.concat(['originalUrl', 'original_url']))
      if (fileUrl) {
        return fileUrl
      }
    }

    if (preferredFormat) {
      const genericUrl = RemoteDataHelper.readString(record, ['previewUrl', 'preview_url', 'url'])
      if (genericUrl && this.isCompatibleFormatUrl(genericUrl, preferredFormat)) {
        return genericUrl
      }
    }

    // 回退：从页面中提取文件地址
    const docType = RemoteDataHelper.readString(record, ['docType', 'doc_type', 'fileFormat', 'file_format'])
    const rawPages = RemoteDataHelper.readArray(record, ['pages'])
    if (rawPages.length > 0) {
      const firstPage = rawPages[0]
      const pageUrl = RemoteDataHelper.readString(firstPage, [
        'processedImageUrl', 'processed_image', 'processedUrl', 'processed_url',
        'originalImageUrl', 'original_image', 'originalUrl', 'original_url'
      ])
      if (pageUrl) {
        const lower = pageUrl.toLowerCase()
        if (docType === 'pdf' && lower.endsWith('.pdf')) {
          return pageUrl
        }
        if ((docType === 'word' || docType === 'excel') && (lower.endsWith('.doc') || lower.endsWith('.docx') ||
          lower.endsWith('.xls') || lower.endsWith('.xlsx'))) {
          return pageUrl
        }
      }
    }

    return ''
  }

  private resolvePreferredFileFormat(record: Record<string, Object>): string {
    const rawFormat = RemoteDataHelper.readString(record, ['fileFormat', 'file_format', 'docType', 'doc_type'])
    const normalized = rawFormat.toLowerCase()
    if (normalized.includes('pdf')) {
      return 'pdf'
    }
    if (normalized.includes('word') || normalized === 'doc' || normalized === 'docx') {
      return 'word'
    }
    if (normalized.includes('excel') || normalized.includes('spreadsheet') || normalized === 'xls' ||
      normalized === 'xlsx' || normalized === 'csv') {
      return 'excel'
    }
    return ''
  }

  private findPreferredAttachmentUrl(record: Record<string, Object>, preferredFormat: string, urlFields: string[]): string {
    const fileArrays = RemoteDataHelper.readArray(record, ['files', 'attachments'])
    let fallbackUrl = ''
    for (const item of fileArrays) {
      const fileUrl = RemoteDataHelper.readString(item, urlFields.concat(['originalUrl', 'original_url']))
      if (!fileUrl) {
        continue
      }
      if (!fallbackUrl) {
        fallbackUrl = fileUrl
      }
      const mimeType = RemoteDataHelper.readString(item, ['mimeType', 'mime_type', 'contentType', 'content_type'])
      if (this.isCompatibleFormatUrl(fileUrl, preferredFormat, mimeType)) {
        return fileUrl
      }
    }
    return fallbackUrl
  }

  private isCompatibleFormatUrl(url: string, preferredFormat: string, mimeType: string = ''): boolean {
    const normalizedUrl = url.split('?')[0].toLowerCase()
    const normalizedMime = mimeType.toLowerCase()
    if (preferredFormat === 'pdf') {
      return normalizedMime.includes('pdf') || normalizedUrl.endsWith('.pdf') || normalizedUrl.includes('/formats/pdf/')
    }
    if (preferredFormat === 'word') {
      return normalizedMime.includes('word') ||
        normalizedMime.includes('officedocument.wordprocessingml') ||
        normalizedMime.includes('application/msword') ||
        normalizedUrl.includes('/formats/word/') ||
        normalizedUrl.endsWith('.doc') ||
        normalizedUrl.endsWith('.docx')
    }
    if (preferredFormat === 'excel') {
      return normalizedMime.includes('excel') ||
        normalizedMime.includes('spreadsheet') ||
        normalizedMime.includes('sheet') ||
        normalizedUrl.includes('/formats/excel/') ||
        normalizedUrl.endsWith('.xls') ||
        normalizedUrl.endsWith('.xlsx') ||
        normalizedUrl.endsWith('.csv')
    }
    return false
  }

  private parseDocType(value: string): DocType {
    switch (value) {
      case DocType.PDF:
        return DocType.PDF
      case DocType.WORD:
        return DocType.WORD
      case DocType.EXCEL:
        return DocType.EXCEL
      case DocType.TEXT:
        return DocType.TEXT
      case DocType.CERTIFICATE_ID:
        return DocType.CERTIFICATE_ID
      case DocType.CERTIFICATE_BANK:
        return DocType.CERTIFICATE_BANK
      case DocType.CERTIFICATE_HOUSEHOLD:
        return DocType.CERTIFICATE_HOUSEHOLD
      case DocType.CERTIFICATE_GENERAL:
        return DocType.CERTIFICATE_GENERAL
      case DocType.WATERMARK:
      case 'watermark_removal':
        return DocType.WATERMARK
      case DocType.EXAM_ERASE:
      case 'handwriting_removal':
        return DocType.EXAM_ERASE
      case DocType.SCAN_PPT:
        return DocType.SCAN_PPT
      case DocType.SCAN_WHITEBOARD:
        return DocType.SCAN_WHITEBOARD
      case DocType.SCAN_HANDWRITING:
        return DocType.SCAN_HANDWRITING
      case DocType.ID_PHOTO:
        return DocType.ID_PHOTO
      default:
        return DocType.IMAGE
    }
  }

  private parseFilterMode(value: string): FilterMode {
    switch (value) {
      case 'auto':
      case FilterMode.AUTO:
        return FilterMode.AUTO
      case 'bw':
      case FilterMode.BW:
        return FilterMode.BW
      case 'color':
      case FilterMode.COLOR:
        return FilterMode.COLOR
      case 'photo':
      case FilterMode.PHOTO:
        return FilterMode.PHOTO
      default:
        return FilterMode.NONE
    }
  }

  private docTypeToString(docType: DocType): string {
    switch (docType) {
      case DocType.WATERMARK:
        return 'watermark_removal'
      case DocType.EXAM_ERASE:
        return 'handwriting_removal'
      default:
        return docType
    }
  }

  private buildCloudDocumentId(remoteId: number): string {
    return `cloud_${remoteId}`
  }

  private readOptionalString(record: Record<string, Object>, keys: string[]): string | undefined {
    for (const key of keys) {
      const value = record[key]
      if (typeof value === 'number') {
        return String(value)
      }
      if (typeof value === 'string' && value.length > 0) {
        return value
      }
    }
    return undefined
  }

  private readOptionalNumber(record: Record<string, Object>, keys: string[]): number | undefined {
    for (const key of keys) {
      const value = record[key]
      if (typeof value === 'number') {
        return value
      }
      if (typeof value === 'string' && value.length > 0) {
        const parsed = Number(value)
        if (!isNaN(parsed)) {
          return parsed
        }
      }
    }
    return undefined
  }
}

export const cloudDocumentService = CloudDocumentService.getInstance()
