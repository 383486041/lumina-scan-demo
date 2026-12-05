/**
 * 文档服务
 * 统一聚合本地文档与云端文档能力
 */
import { relationalStore } from '@kit.ArkData'
import { AppBootstrap } from '../common/AppBootstrap'
import { HttpError } from '../common/http/HttpClient'
import { FileHelper } from '../common/storage/FileHelper'
import { RDBHelper } from '../common/storage/RDBHelper'
import { CloudDocumentDetail, cloudDocumentService } from './CloudDocumentService'
import { idPhotoService } from './IdPhotoService'
import { sessionManager } from './SessionManager'
import { DocType, DocumentModel, DocumentSource, FilterMode, PageModel, SyncStatus, normalizeDocumentTitle } from '../models/index'

export interface DocumentStats {
  documentCount: number
  pageCount: number
  totalSize: number
}

interface IdPhotoAccessCache {
  timestamp: number
  ids: number[]
}

export class DocumentService {
  private static instance: DocumentService | null = null
  private static readonly ID_PHOTO_ACCESS_CACHE_TTL_MS: number = 30000
  private readonly cloudDetailCache: Map<string, CloudDocumentDetail> = new Map()
  private idPhotoAccessCache: IdPhotoAccessCache | null = null

  private constructor() {}

  static getInstance(): DocumentService {
    if (!DocumentService.instance) {
      DocumentService.instance = new DocumentService()
    }
    return DocumentService.instance
  }

  static isCloudDocumentId(documentId: string): boolean {
    return documentId.startsWith('cloud_')
  }

  static buildCloudDocumentId(remoteId: number): string {
    return `cloud_${remoteId}`
  }

  static getRemoteId(documentId: string): number | undefined {
    if (!DocumentService.isCloudDocumentId(documentId)) {
      return undefined
    }
    const value = Number(documentId.substring('cloud_'.length))
    return isNaN(value) ? undefined : value
  }

  private async ensureReady(): Promise<void> {
    await AppBootstrap.ensureReady()
  }

  async getRecentDocuments(limit: number = 10): Promise<DocumentModel[]> {
    await this.ensureReady()
    const localDocuments = await this.queryLocalDocuments(
      'SELECT * FROM documents WHERE is_deleted = 0 ORDER BY updated_at DESC LIMIT ?',
      [limit]
    )

    if (!(await sessionManager.isLoggedIn())) {
      return this.filterSignedOutDocuments(localDocuments)
    }

    try {
      const cloudDocuments = await cloudDocumentService.getRecentDocuments(limit)
      const mergedDocuments = this.mergeDocuments(localDocuments, cloudDocuments)
      const visibleDocuments = await this.filterInaccessibleIdPhotoDocuments(mergedDocuments)
      return visibleDocuments.slice(0, limit)
    } catch (err) {
      console.error(`[DocumentService] Load cloud recent failed: ${JSON.stringify(err)}`)
      return await this.filterInaccessibleIdPhotoDocuments(localDocuments)
    }
  }

  async getAllDocuments(): Promise<DocumentModel[]> {
    await this.ensureReady()
    const localDocuments = await this.queryLocalDocuments(
      'SELECT * FROM documents WHERE is_deleted = 0 ORDER BY updated_at DESC'
    )

    if (!(await sessionManager.isLoggedIn())) {
      return this.filterSignedOutDocuments(localDocuments)
    }

    try {
      const cloudDocuments = await cloudDocumentService.getDocuments()
      return await this.filterInaccessibleIdPhotoDocuments(this.mergeDocuments(localDocuments, cloudDocuments))
    } catch (err) {
      console.error(`[DocumentService] Load cloud documents failed: ${JSON.stringify(err)}`)
      return await this.filterInaccessibleIdPhotoDocuments(localDocuments)
    }
  }

  async searchDocuments(keyword: string): Promise<DocumentModel[]> {
    await this.ensureReady()
    const query = keyword.trim()
    if (!query) {
      return []
    }

    const likeValue = `%${query}%`
    const localDocuments = await this.queryLocalDocuments(
      "SELECT * FROM documents WHERE is_deleted = 0 AND (title LIKE ? OR IFNULL(ocr_content, '') LIKE ?) ORDER BY updated_at DESC",
      [likeValue, likeValue]
    )

    if (!(await sessionManager.isLoggedIn())) {
      return this.filterSignedOutDocuments(localDocuments)
    }

    try {
      const cloudDocuments = await cloudDocumentService.getDocuments(100)
      const filtered = cloudDocuments.filter((doc: DocumentModel) => {
        return doc.title.includes(query) || (doc.ocrContent || '').includes(query)
      })
      return await this.filterInaccessibleIdPhotoDocuments(this.mergeDocuments(localDocuments, filtered))
    } catch (err) {
      console.error(`[DocumentService] Search cloud documents failed: ${JSON.stringify(err)}`)
      return await this.filterInaccessibleIdPhotoDocuments(localDocuments)
    }
  }

  async getDocumentById(documentId: string): Promise<DocumentModel | null> {
    await this.ensureReady()

    if (DocumentService.isCloudDocumentId(documentId)) {
      const detail = await this.getCloudDetail(documentId)
      return detail?.document || null
    }

    const documents = await this.queryLocalDocuments(
      'SELECT * FROM documents WHERE id = ? AND is_deleted = 0 LIMIT 1',
      [documentId]
    )
    return documents.length > 0 ? documents[0] : null
  }

  async getPagesByDocumentId(documentId: string): Promise<PageModel[]> {
    await this.ensureReady()

    if (DocumentService.isCloudDocumentId(documentId)) {
      const detail = await this.getCloudDetail(documentId)
      return detail?.pages || []
    }

    const resultSet = await RDBHelper.querySql(
      'SELECT * FROM pages WHERE document_id = ? ORDER BY page_order ASC',
      [documentId]
    )
    return this.readPages(resultSet)
  }

  async getDocumentStats(): Promise<DocumentStats> {
    const documents = await this.getAllDocuments()
    let totalSize = 0
    let totalPages = 0
    for (const document of documents) {
      totalSize += document.fileSize
      totalPages += document.pageCount
    }
    return {
      documentCount: documents.length,
      pageCount: totalPages,
      totalSize: totalSize
    }
  }

  async saveDocument(document: DocumentModel, pages: PageModel[]): Promise<void> {
    await this.ensureReady()

    const now = Date.now()
    const normalizedDocument = this.normalizeDocument(document, pages, now)

    await RDBHelper.beginTransaction()
    try {
      await RDBHelper.executeSql(
        `INSERT OR REPLACE INTO documents (
          id, title, folder_id, created_at, updated_at, page_count, file_size,
          thumbnail_path, doc_type, ocr_content, is_favorite, is_deleted,
          deleted_at, sync_status, cloud_id, cloud_updated_at, is_synced,
          is_dirty, sync_error, sync_retry_count, source, file_url, cover_url,
          preview_url, file_format, id_photo_id
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
        [
          normalizedDocument.id,
          normalizedDocument.title,
          normalizedDocument.folderId || null,
          normalizedDocument.createdAt,
          normalizedDocument.updatedAt,
          normalizedDocument.pageCount,
          normalizedDocument.fileSize,
          normalizedDocument.thumbnailPath || null,
          normalizedDocument.docType,
          normalizedDocument.ocrContent || null,
          normalizedDocument.isFavorite ? 1 : 0,
          normalizedDocument.isDeleted ? 1 : 0,
          normalizedDocument.deletedAt || null,
          normalizedDocument.syncStatus,
          normalizedDocument.cloudId || null,
          normalizedDocument.cloudUpdatedAt || null,
          normalizedDocument.isSynced ? 1 : 0,
          normalizedDocument.isDirty ? 1 : 0,
          normalizedDocument.syncError || null,
          normalizedDocument.syncRetryCount,
          normalizedDocument.source,
          normalizedDocument.fileUrl || null,
          normalizedDocument.coverUrl || null,
          normalizedDocument.previewUrl || null,
          normalizedDocument.fileFormat || null,
          normalizedDocument.idPhotoId || null
        ]
      )

      await RDBHelper.executeSql('DELETE FROM pages WHERE document_id = ?', [normalizedDocument.id])

      for (let index = 0; index < pages.length; index++) {
        const page = pages[index]
        await RDBHelper.executeSql(
          `INSERT INTO pages (
            id, document_id, image_path, thumb_path, page_order, filter_mode,
            polygon, cloud_id, oss_url, oss_thumbnail_url, is_downloaded,
            sync_status, is_dirty, cloud_updated_at, original_url, processed_url
          ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
          [
            page.id,
            normalizedDocument.id,
            page.imagePath,
            page.thumbPath || page.imagePath,
            index,
            page.filterMode,
            page.polygon || null,
            page.cloudId || null,
            page.ossUrl || null,
            page.ossThumbnailUrl || null,
            page.isDownloaded ? 1 : 0,
            page.syncStatus,
            page.isDirty ? 1 : 0,
            page.cloudUpdatedAt || null,
            page.originalUrl || null,
            page.processedUrl || null
          ]
        )
      }

      await RDBHelper.commit()
    } catch (err) {
      await RDBHelper.rollback()
      throw new Error(`[DocumentService] Save document failed: ${JSON.stringify(err)}`)
    }
  }

  async deleteDocument(documentId: string): Promise<void> {
    await this.ensureReady()

    if (DocumentService.isCloudDocumentId(documentId)) {
      const remoteId = DocumentService.getRemoteId(documentId)
      if (!remoteId) {
        throw new Error('无效的云端文档 ID')
      }
      await cloudDocumentService.deleteDocument(remoteId)
      this.cloudDetailCache.delete(documentId)
      return
    }

    const document = await this.getDocumentById(documentId)
    const pages = await this.getPagesByDocumentId(documentId)

    for (const page of pages) {
      if (page.imagePath) {
        await FileHelper.deleteFile(page.imagePath)
      }
      if (page.thumbPath && page.thumbPath !== page.imagePath) {
        await FileHelper.deleteFile(page.thumbPath)
      }
    }

    if (document?.thumbnailPath) {
      await FileHelper.deleteFile(document.thumbnailPath)
    }
    await FileHelper.deleteDir(`${FileHelper.getDocumentsDir()}/${documentId}`)

    await RDBHelper.beginTransaction()
    try {
      await RDBHelper.executeSql('DELETE FROM pages WHERE document_id = ?', [documentId])
      await RDBHelper.executeSql('DELETE FROM documents WHERE id = ?', [documentId])
      await RDBHelper.commit()
    } catch (err) {
      await RDBHelper.rollback()
      throw new Error(`[DocumentService] Delete document failed: ${JSON.stringify(err)}`)
    }
  }

  async toggleFavorite(documentId: string): Promise<boolean> {
    await this.ensureReady()

    if (DocumentService.isCloudDocumentId(documentId)) {
      const remoteId = DocumentService.getRemoteId(documentId)
      if (!remoteId) {
        throw new Error('无效的云端文档 ID')
      }
      const isFavorite = await cloudDocumentService.toggleFavorite(remoteId)
      const detail = this.cloudDetailCache.get(documentId)
      if (detail) {
        detail.document.isFavorite = isFavorite
      }
      return isFavorite
    }

    const doc = await this.getDocumentById(documentId)
    if (!doc) {
      return false
    }
    const newState = !doc.isFavorite
    await RDBHelper.executeSql(
      'UPDATE documents SET is_favorite = ?, updated_at = ? WHERE id = ?',
      [newState ? 1 : 0, Date.now(), documentId]
    )
    return newState
  }

  async renameDocument(documentId: string, newTitle: string): Promise<void> {
    await this.ensureReady()

    const safeTitle = newTitle.trim()
    if (!safeTitle) {
      throw new Error('文档标题不能为空')
    }

    if (DocumentService.isCloudDocumentId(documentId)) {
      const remoteId = DocumentService.getRemoteId(documentId)
      if (!remoteId) {
        throw new Error('无效的云端文档 ID')
      }
      await cloudDocumentService.updateDocument(remoteId, safeTitle)
      const detail = this.cloudDetailCache.get(documentId)
      if (detail) {
        detail.document.title = safeTitle
      }
      return
    }

    await RDBHelper.executeSql(
      'UPDATE documents SET title = ?, updated_at = ? WHERE id = ?',
      [safeTitle, Date.now(), documentId]
    )
  }

  async deletePages(documentId: string, pageIds: string[]): Promise<void> {
    await this.ensureReady()

    if (pageIds.length === 0) {
      return
    }

    const pages = await this.getPagesByDocumentId(documentId)
    const remainPages = pages.filter((page: PageModel) => !pageIds.includes(page.id))
    if (remainPages.length === 0) {
      throw new Error('至少保留一页')
    }

    if (DocumentService.isCloudDocumentId(documentId)) {
      const remoteId = DocumentService.getRemoteId(documentId)
      if (!remoteId) {
        throw new Error('无效的云端文档 ID')
      }

      for (const page of pages) {
        if (!pageIds.includes(page.id)) {
          continue
        }
        if (!page.cloudId) {
          throw new Error('缺少云端页面 ID')
        }
        await cloudDocumentService.deletePage(remoteId, String(page.cloudId))
      }

      this.cloudDetailCache.delete(documentId)
      return
    }

    const pageIdSet = new Set<string>(pageIds)
    for (const page of pages) {
      if (!pageIdSet.has(page.id)) {
        continue
      }
      if (page.imagePath) {
        await FileHelper.deleteFile(page.imagePath)
      }
      if (page.thumbPath && page.thumbPath !== page.imagePath) {
        await FileHelper.deleteFile(page.thumbPath)
      }
    }

    const document = await this.getDocumentById(documentId)
    if (!document) {
      throw new Error('目标文档不存在')
    }

    const normalizedPages: PageModel[] = []
    for (let index = 0; index < remainPages.length; index++) {
      const page = remainPages[index]
      page.order = index
      normalizedPages.push(page)
    }

    document.thumbnailPath = normalizedPages[0]?.thumbPath || normalizedPages[0]?.imagePath

    await this.saveDocument(document, normalizedPages)
  }

  /**
   * 重新排序页面（对齐安卓端 PageManagementActivity 的排序结果回传）
   */
  async reorderPages(documentId: string, orderedPageIds: string[], orderedCloudIds?: number[]): Promise<void> {
    await this.ensureReady()

    if (orderedPageIds.length === 0) {
      return
    }

    if (DocumentService.isCloudDocumentId(documentId)) {
      // 云端文档：调用 API 排序（对标安卓 PUT /documents/{id}/pages/reorder）
      const remoteId = DocumentService.getRemoteId(documentId)
      if (remoteId && orderedCloudIds && orderedCloudIds.length > 0) {
        await cloudDocumentService.reorderPages(remoteId, orderedCloudIds)
        console.info(`[DocumentService] Cloud reorder OK: docId=${remoteId}, pageIds=${JSON.stringify(orderedCloudIds)}`)
      }
      this.cloudDetailCache.delete(documentId)
      return
    }

    const pages = await this.getPagesByDocumentId(documentId)
    const pageMap = new Map<string, PageModel>()
    for (const page of pages) {
      pageMap.set(page.id, page)
    }

    const reorderedPages: PageModel[] = []
    for (let index = 0; index < orderedPageIds.length; index++) {
      const page = pageMap.get(orderedPageIds[index])
      if (page) {
        page.order = index
        reorderedPages.push(page)
      }
    }

    if (reorderedPages.length === 0) {
      return
    }

    const document = await this.getDocumentById(documentId)
    if (!document) {
      throw new Error('文档不存在')
    }

    document.thumbnailPath = reorderedPages[0]?.thumbPath || reorderedPages[0]?.imagePath
    await this.saveDocument(document, reorderedPages)
  }

  /**
   * 创建证件照后自动插入文档列表（对齐安卓端 upsertIdPhotoRecentDocument）
   */
  async upsertIdPhotoDocument(idPhotoId: number, title: string, thumbnailUrl?: string): Promise<void> {
    await this.ensureReady()

    const docId = `id_photo_${idPhotoId}`
    const now = Date.now()

    const document: DocumentModel = {
      id: docId,
      title: title || '证件照',
      createdAt: now,
      updatedAt: now,
      pageCount: 1,
      fileSize: 0,
      thumbnailPath: thumbnailUrl,
      docType: DocType.ID_PHOTO,
      isFavorite: false,
      isDeleted: false,
      syncStatus: SyncStatus.SYNCED,
      isSynced: true,
      isDirty: false,
      syncRetryCount: 0,
      source: DocumentSource.LOCAL,
      idPhotoId: idPhotoId
    }

    const page: PageModel = {
      id: `${docId}_page_1`,
      documentId: docId,
      imagePath: thumbnailUrl || '',
      order: 0,
      filterMode: FilterMode.NONE,
      isDownloaded: true,
      syncStatus: SyncStatus.SYNCED,
      isDirty: false
    }

    await this.saveDocument(document, [page])
    this.addIdPhotoAccessCache(idPhotoId)
    console.info(`[DocumentService] ID photo document inserted: docId=${docId}, idPhotoId=${idPhotoId}`)
  }

  /**
   * 根据证件照 ID 列表删除关联的本地 + 云端文档
   */
  async deleteDocumentsByIdPhotoIds(idPhotoIds: number[]): Promise<void> {
    await this.ensureReady()
    // 删除本地文档
    for (const id of idPhotoIds) {
      try {
        await this.deleteDocument(`id_photo_${id}`)
      } catch (_e) {
        // 本地文档可能不存在
      }
    }
    // 删除云端文档
    try {
      const cloudDocuments = await cloudDocumentService.getDocuments()
      const idsSet = new Set(idPhotoIds)
      for (const doc of cloudDocuments) {
        if (doc.docType === DocType.ID_PHOTO && doc.idPhotoId && idsSet.has(doc.idPhotoId)) {
          try {
            const remoteId = doc.remoteId || DocumentService.getRemoteId(doc.id)
            if (remoteId) {
              await cloudDocumentService.deleteDocument(remoteId)
              this.cloudDetailCache.delete(doc.id)
            }
          } catch (_e) {
            // 单条云端删除失败不阻断
          }
        }
      }
    } catch (_e) {
      console.warn(`[DocumentService] deleteDocumentsByIdPhotoIds cloud cleanup failed`)
    }
    this.removeIdPhotoAccessCache(idPhotoIds)
  }

  async deleteIdPhotoDocuments(): Promise<void> {
    try {
      await this.ensureReady()
      await RDBHelper.executeSql("DELETE FROM pages WHERE document_id LIKE 'id_photo_%'")
      await RDBHelper.executeSql("DELETE FROM documents WHERE id LIKE 'id_photo_%'")
      this.idPhotoAccessCache = null
      console.info('[DocumentService] ID photo documents deleted on logout')
    } catch (err) {
      console.warn(`[DocumentService] deleteIdPhotoDocuments failed: ${JSON.stringify(err)}`)
    }
  }

  clearCloudCache(documentId?: string): void {
    if (documentId) {
      this.cloudDetailCache.delete(documentId)
      return
    }
    this.cloudDetailCache.clear()
  }

  private async getCloudDetail(documentId: string): Promise<CloudDocumentDetail | null> {
    const remoteId = DocumentService.getRemoteId(documentId)
    if (!remoteId) {
      return null
    }
    const cached = this.cloudDetailCache.get(documentId)
    if (cached) {
      return cached
    }

    const detail = await cloudDocumentService.getDocumentDetail(remoteId)
    this.cloudDetailCache.set(documentId, detail)
    return detail
  }

  private normalizeDocument(document: DocumentModel, pages: PageModel[], now: number): DocumentModel {
    let totalSize = 0
    for (const page of pages) {
      totalSize += FileHelper.getFileSize(page.imagePath)
    }

    return {
      id: document.id,
      title: normalizeDocumentTitle(document.title, document.docType),
      folderId: document.folderId,
      createdAt: document.createdAt || now,
      updatedAt: now,
      pageCount: pages.length,
      fileSize: totalSize,
      thumbnailPath: document.thumbnailPath || pages[0]?.thumbPath || pages[0]?.imagePath,
      docType: document.docType,
      ocrContent: document.ocrContent,
      isFavorite: document.isFavorite,
      isDeleted: false,
      deletedAt: document.deletedAt,
      syncStatus: document.syncStatus,
      cloudId: document.cloudId || document.remoteId,
      cloudUpdatedAt: document.cloudUpdatedAt,
      isSynced: document.isSynced,
      isDirty: document.isDirty,
      syncError: document.syncError,
      syncRetryCount: document.syncRetryCount,
      source: document.source || DocumentSource.LOCAL,
      remoteId: document.remoteId || document.cloudId,
      fileUrl: document.fileUrl,
      coverUrl: document.coverUrl,
      previewUrl: document.previewUrl,
      fileFormat: document.fileFormat,
      idPhotoId: document.idPhotoId
    }
  }

  private async queryLocalDocuments(sql: string, bindArgs?: relationalStore.ValueType[]): Promise<DocumentModel[]> {
    const resultSet = await RDBHelper.querySql(sql, bindArgs)
    return this.readDocuments(resultSet)
  }

  private readDocuments(resultSet: relationalStore.ResultSet): DocumentModel[] {
    const documents: DocumentModel[] = []

    try {
      if (resultSet.rowCount === 0 || !resultSet.goToFirstRow()) {
        return documents
      }

      do {
        documents.push(this.readDocument(resultSet))
      } while (resultSet.goToNextRow())

      return documents
    } finally {
      try { resultSet.close() } catch (_e) { /* ignore close error */ }
    }
  }

  private readPages(resultSet: relationalStore.ResultSet): PageModel[] {
    const pages: PageModel[] = []

    try {
      if (resultSet.rowCount === 0 || !resultSet.goToFirstRow()) {
        return pages
      }

      do {
        pages.push(this.readPage(resultSet))
      } while (resultSet.goToNextRow())

      return pages
    } finally {
      try { resultSet.close() } catch (_e) { /* ignore close error */ }
    }
  }

  private readDocument(resultSet: relationalStore.ResultSet): DocumentModel {
    const cloudId = this.getOptionalLongByName(resultSet, 'cloud_id')
    const source = this.parseSource(this.getStringByName(resultSet, 'source', DocumentSource.LOCAL))
    const docType = this.parseDocType(this.getStringByName(resultSet, 'doc_type', DocType.IMAGE))
    const title = normalizeDocumentTitle(this.getStringByName(resultSet, 'title', '未命名文档'), docType)
    return {
      id: this.getStringByName(resultSet, 'id'),
      title: title,
      folderId: this.getOptionalStringByName(resultSet, 'folder_id'),
      createdAt: this.getLongByName(resultSet, 'created_at', Date.now()),
      updatedAt: this.getLongByName(resultSet, 'updated_at', Date.now()),
      pageCount: this.getLongByName(resultSet, 'page_count', 0),
      fileSize: this.getLongByName(resultSet, 'file_size', 0),
      thumbnailPath: this.getOptionalStringByName(resultSet, 'thumbnail_path'),
      docType: docType,
      ocrContent: this.getOptionalStringByName(resultSet, 'ocr_content'),
      isFavorite: this.getLongByName(resultSet, 'is_favorite', 0) === 1,
      isDeleted: this.getLongByName(resultSet, 'is_deleted', 0) === 1,
      deletedAt: this.getOptionalLongByName(resultSet, 'deleted_at'),
      syncStatus: this.parseSyncStatus(this.getStringByName(resultSet, 'sync_status', SyncStatus.PENDING)),
      cloudId: cloudId,
      cloudUpdatedAt: this.getOptionalLongByName(resultSet, 'cloud_updated_at'),
      isSynced: this.getLongByName(resultSet, 'is_synced', 0) === 1,
      isDirty: this.getLongByName(resultSet, 'is_dirty', 0) === 1,
      syncError: this.getOptionalStringByName(resultSet, 'sync_error'),
      syncRetryCount: this.getLongByName(resultSet, 'sync_retry_count', 0),
      source: source,
      remoteId: cloudId,
      fileUrl: this.getOptionalStringByName(resultSet, 'file_url'),
      coverUrl: this.getOptionalStringByName(resultSet, 'cover_url'),
      previewUrl: this.getOptionalStringByName(resultSet, 'preview_url'),
      fileFormat: this.getOptionalStringByName(resultSet, 'file_format'),
      idPhotoId: this.getOptionalLongByName(resultSet, 'id_photo_id')
    }
  }

  private readPage(resultSet: relationalStore.ResultSet): PageModel {
    return {
      id: this.getStringByName(resultSet, 'id'),
      documentId: this.getStringByName(resultSet, 'document_id'),
      imagePath: this.getStringByName(resultSet, 'image_path'),
      thumbPath: this.getOptionalStringByName(resultSet, 'thumb_path'),
      order: this.getLongByName(resultSet, 'page_order', 0),
      filterMode: this.parseFilterMode(this.getStringByName(resultSet, 'filter_mode', FilterMode.NONE)),
      polygon: this.getOptionalStringByName(resultSet, 'polygon'),
      cloudId: this.getOptionalLongByName(resultSet, 'cloud_id'),
      ossUrl: this.getOptionalStringByName(resultSet, 'oss_url'),
      ossThumbnailUrl: this.getOptionalStringByName(resultSet, 'oss_thumbnail_url'),
      isDownloaded: this.getLongByName(resultSet, 'is_downloaded', 1) === 1,
      syncStatus: this.parseSyncStatus(this.getStringByName(resultSet, 'sync_status', SyncStatus.PENDING)),
      isDirty: this.getLongByName(resultSet, 'is_dirty', 0) === 1,
      cloudUpdatedAt: this.getOptionalLongByName(resultSet, 'cloud_updated_at'),
      originalUrl: this.getOptionalStringByName(resultSet, 'original_url'),
      processedUrl: this.getOptionalStringByName(resultSet, 'processed_url')
    }
  }

  private mergeDocuments(localDocuments: DocumentModel[], cloudDocuments: DocumentModel[]): DocumentModel[] {
    // 收集本地证件照的 idPhotoId，用于去重
    const localIdPhotoIds = new Set<number>()
    for (const doc of localDocuments) {
      if (doc.docType === DocType.ID_PHOTO && doc.idPhotoId && doc.idPhotoId > 0) {
        localIdPhotoIds.add(doc.idPhotoId)
      }
    }

    // 过滤掉云端中与本地重复的证件照记录（同一 idPhotoId）
    const filteredCloud = cloudDocuments.filter((doc: DocumentModel) => {
      if (doc.docType === DocType.ID_PHOTO && doc.idPhotoId && doc.idPhotoId > 0) {
        return !localIdPhotoIds.has(doc.idPhotoId)
      }
      return true
    })

    const merged = [...localDocuments, ...filteredCloud]
    merged.sort((left: DocumentModel, right: DocumentModel) => right.updatedAt - left.updatedAt)
    return merged
  }

  private filterSignedOutDocuments(documents: DocumentModel[]): DocumentModel[] {
    // 证件照依赖登录态访问云端详情，退出登录后不应继续出现在文档列表里。
    return documents.filter((doc: DocumentModel) => doc.docType !== DocType.ID_PHOTO)
  }

  private async filterInaccessibleIdPhotoDocuments(documents: DocumentModel[]): Promise<DocumentModel[]> {
    const localIdPhotoDocuments = documents.filter((doc: DocumentModel) => {
      return doc.docType === DocType.ID_PHOTO &&
        doc.source !== DocumentSource.CLOUD &&
        !!doc.idPhotoId &&
        doc.idPhotoId > 0
    })

    if (localIdPhotoDocuments.length === 0) {
      return documents
    }

    const accessibleIdPhotoIds = await this.getAccessibleIdPhotoIds()
    if (!accessibleIdPhotoIds) {
      return documents
    }

    const suspectDocuments = localIdPhotoDocuments.filter((doc: DocumentModel) => {
      const idPhotoId = doc.idPhotoId || 0
      return idPhotoId <= 0 || !accessibleIdPhotoIds.has(idPhotoId)
    })
    if (suspectDocuments.length === 0) {
      return documents
    }

    const staleDocuments = await this.confirmInaccessibleIdPhotoDocuments(suspectDocuments, accessibleIdPhotoIds)
    if (staleDocuments.length === 0) {
      return documents
    }

    const staleDocumentIds = staleDocuments.map((doc: DocumentModel) => doc.id)
    const staleIdPhotoIds = staleDocuments
      .map((doc: DocumentModel) => doc.idPhotoId || 0)
      .filter((idPhotoId: number) => idPhotoId > 0)

    await this.deleteLocalDocumentsByIds(staleDocumentIds)
    this.removeIdPhotoAccessCache(staleIdPhotoIds)

    console.info(`[DocumentService] Hidden inaccessible ID photo documents: ${staleIdPhotoIds.join(',')}`)
    const staleIdSet = new Set<string>(staleDocumentIds)
    return documents.filter((doc: DocumentModel) => !staleIdSet.has(doc.id))
  }

  private async confirmInaccessibleIdPhotoDocuments(
    suspectDocuments: DocumentModel[],
    accessibleIdPhotoIds: Set<number>
  ): Promise<DocumentModel[]> {
    const staleDocuments: DocumentModel[] = []

    for (const doc of suspectDocuments) {
      const idPhotoId = doc.idPhotoId || 0
      if (idPhotoId <= 0) {
        staleDocuments.push(doc)
        continue
      }

      try {
        await idPhotoService.getIdPhotoDetail(idPhotoId)
        accessibleIdPhotoIds.add(idPhotoId)
        this.addIdPhotoAccessCache(idPhotoId)
      } catch (err) {
        if (err instanceof HttpError && err.code === 404) {
          staleDocuments.push(doc)
          continue
        }
        console.warn(`[DocumentService] Confirm ID photo accessibility failed: idPhotoId=${idPhotoId}, err=${JSON.stringify(err)}`)
      }
    }

    return staleDocuments
  }

  private async getAccessibleIdPhotoIds(): Promise<Set<number> | null> {
    const cachedIds = this.getCachedAccessibleIdPhotoIds()
    if (cachedIds) {
      return cachedIds
    }

    const pageSize = 100
    const maxPages = 20
    const accessibleIds = new Set<number>()

    try {
      for (let page = 1; page <= maxPages; page++) {
        const photos = await idPhotoService.getIdPhotoList(page, pageSize)
        for (const photo of photos) {
          if (photo.id > 0) {
            accessibleIds.add(photo.id)
          }
        }

        if (photos.length < pageSize) {
          const cache: IdPhotoAccessCache = {
            timestamp: Date.now(),
            ids: Array.from(accessibleIds)
          }
          this.idPhotoAccessCache = cache
          return accessibleIds
        }
      }

      console.warn('[DocumentService] ID photo access list exceeded safe pagination limit, skip hiding')
      return null
    } catch (err) {
      if (err instanceof HttpError && (err.code === 401 || err.code === 403)) {
        console.warn(`[DocumentService] Skip ID photo visibility cleanup due to auth error: ${err.code}`)
      } else {
        console.warn(`[DocumentService] Load accessible ID photo list failed: ${JSON.stringify(err)}`)
      }
      return null
    }
  }

  private getCachedAccessibleIdPhotoIds(): Set<number> | null {
    if (!this.idPhotoAccessCache) {
      return null
    }

    const isExpired = Date.now() - this.idPhotoAccessCache.timestamp > DocumentService.ID_PHOTO_ACCESS_CACHE_TTL_MS
    if (isExpired) {
      this.idPhotoAccessCache = null
      return null
    }

    return new Set<number>(this.idPhotoAccessCache.ids)
  }

  private addIdPhotoAccessCache(idPhotoId: number): void {
    if (!this.idPhotoAccessCache || idPhotoId <= 0) {
      return
    }

    const ids = new Set<number>(this.idPhotoAccessCache.ids)
    ids.add(idPhotoId)
    const cache: IdPhotoAccessCache = {
      timestamp: Date.now(),
      ids: Array.from(ids)
    }
    this.idPhotoAccessCache = cache
  }

  private removeIdPhotoAccessCache(idPhotoIds: number[]): void {
    if (!this.idPhotoAccessCache || idPhotoIds.length === 0) {
      return
    }

    const deletedIds = new Set<number>(idPhotoIds.filter((idPhotoId: number) => idPhotoId > 0))
    if (deletedIds.size === 0) {
      return
    }

    const nextIds = this.idPhotoAccessCache.ids.filter((idPhotoId: number) => !deletedIds.has(idPhotoId))
    const cache: IdPhotoAccessCache = {
      timestamp: Date.now(),
      ids: nextIds
    }
    this.idPhotoAccessCache = cache
  }

  private async deleteLocalDocumentsByIds(documentIds: string[]): Promise<void> {
    if (documentIds.length === 0) {
      return
    }

    await RDBHelper.beginTransaction()
    try {
      for (const documentId of documentIds) {
        await RDBHelper.executeSql('DELETE FROM pages WHERE document_id = ?', [documentId])
        await RDBHelper.executeSql('DELETE FROM documents WHERE id = ?', [documentId])
      }
      await RDBHelper.commit()
    } catch (err) {
      await RDBHelper.rollback()
      throw new Error(`[DocumentService] Delete local documents failed: ${JSON.stringify(err)}`)
    }
  }

  private getStringByName(resultSet: relationalStore.ResultSet, columnName: string, defaultValue: string = ''): string {
    try {
      const columnIndex = resultSet.getColumnIndex(columnName)
      return resultSet.getString(columnIndex)
    } catch (err) {
      return defaultValue
    }
  }

  private getOptionalStringByName(resultSet: relationalStore.ResultSet, columnName: string): string | undefined {
    const value = this.getStringByName(resultSet, columnName, '')
    return value ? value : undefined
  }

  private getLongByName(resultSet: relationalStore.ResultSet, columnName: string, defaultValue: number): number {
    try {
      const columnIndex = resultSet.getColumnIndex(columnName)
      return resultSet.getLong(columnIndex)
    } catch (err) {
      return defaultValue
    }
  }

  private getOptionalLongByName(resultSet: relationalStore.ResultSet, columnName: string): number | undefined {
    try {
      const columnIndex = resultSet.getColumnIndex(columnName)
      return resultSet.getLong(columnIndex)
    } catch (err) {
      return undefined
    }
  }

  private parseDocType(docType: string): DocType {
    switch (docType) {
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

  private parseFilterMode(filterMode: string): FilterMode {
    switch (filterMode) {
      case FilterMode.AUTO:
        return FilterMode.AUTO
      case FilterMode.BW:
        return FilterMode.BW
      case FilterMode.COLOR:
        return FilterMode.COLOR
      case FilterMode.PHOTO:
        return FilterMode.PHOTO
      default:
        return FilterMode.NONE
    }
  }

  private parseSyncStatus(syncStatus: string): SyncStatus {
    switch (syncStatus) {
      case SyncStatus.SYNCING:
        return SyncStatus.SYNCING
      case SyncStatus.SYNCED:
        return SyncStatus.SYNCED
      case SyncStatus.FAILED:
        return SyncStatus.FAILED
      default:
        return SyncStatus.PENDING
    }
  }

  private parseSource(source: string): DocumentSource {
    return source === DocumentSource.CLOUD ? DocumentSource.CLOUD : DocumentSource.LOCAL
  }
}

export const documentService = DocumentService.getInstance()
