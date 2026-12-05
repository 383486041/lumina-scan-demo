/**
 * 文件夹服务
 * 云端优先、本地缓存兜底
 */
import { relationalStore } from '@kit.ArkData'
import { AppBootstrap } from '../common/AppBootstrap'
import { RDBHelper } from '../common/storage/RDBHelper'
import { httpClient } from '../common/http/HttpClient'
import { sessionManager } from './SessionManager'
import { DocumentService } from './DocumentService'
import { FolderModel } from '../models/index'

// ===== API 数据模型 =====

interface FolderDto {
  id: number
  name: string
  parent_id: number | null
  doc_count: number
  type: string
  color: string
  created_at: string
  updated_at: string
}

interface FolderListData {
  items: FolderDto[]
}

interface CreateFolderData {
  id: number
  name: string
  parentId: number | null
  color: string
  createdAt: string
}

interface CreateFolderBody {
  name: string
  parentId?: number
  color: string
}

interface RenameFolderBody {
  name: string
}

interface MoveDocumentBody {
  targetFolderId?: number
}

// ===== 扩展文件夹模型（包含文档数量） =====

export interface Folder {
  id: string
  name: string
  parentId?: string
  createdAt: number
  updatedAt: number
  cloudUpdatedAt?: number
  documentCount: number
  isSystemFolder: boolean
  color: string
  isSynced: boolean
}

// ===== 服务实现 =====

export class FolderService {
  private static instance: FolderService | null = null

  private constructor() {}

  static getInstance(): FolderService {
    if (!FolderService.instance) {
      FolderService.instance = new FolderService()
    }
    return FolderService.instance
  }

  private async ensureReady(): Promise<void> {
    await AppBootstrap.ensureReady()
  }

  // ===== 核心方法 =====

  /**
   * 获取文件夹列表（云端优先，缓存兜底）
   */
  async getFolders(forceRefresh: boolean = false): Promise<Folder[]> {
    await this.ensureReady()
    const localFolders = await this.getLocalFolders()

    const loggedIn = await sessionManager.isLoggedIn()
    if (!loggedIn) {
      return localFolders
    }

    if (!forceRefresh && localFolders.length > 0) {
      return localFolders
    }

    try {
      const response = await httpClient.get<FolderListData>('folders')
      const items = response.data?.items || []
      const remoteFolders = items.map((dto: FolderDto) => this.dtoToFolder(dto))
      const folders = this.mergeFolders(localFolders, remoteFolders)

      // 使用合并后的结果覆盖本地缓存，避免刚改名的数据被旧云端列表冲掉
      await this.replaceLocalFolders(folders)
      return this.sortFolders(folders)
    } catch (err) {
      console.error(`[FolderService] Cloud fetch failed, fallback to cache: ${JSON.stringify(err)}`)
      return localFolders
    }
  }

  /**
   * 创建文件夹
   */
  async createFolder(name: string, parentId?: string, color: string = '#666666'): Promise<Folder> {
    await this.ensureReady()

    const loggedIn = await sessionManager.isLoggedIn()
    if (loggedIn) {
      const body: CreateFolderBody = { name: name, color: color }
      if (parentId) {
        const parentIdNum = Number(parentId)
        if (!isNaN(parentIdNum)) {
          body.parentId = parentIdNum
        }
      }

      const response = await httpClient.post<CreateFolderData>('folders', body)
      const data = response.data
      const folder: Folder = {
        id: data.id.toString(),
        name: data.name,
        parentId: data.parentId ? data.parentId.toString() : undefined,
        createdAt: this.parseISODate(data.createdAt),
        updatedAt: Date.now(),
        cloudUpdatedAt: 0,
        documentCount: 0,
        isSystemFolder: false,
        color: data.color || color,
        isSynced: false
      }

      await this.insertLocalFolder(folder)
      return folder
    }

    // 未登录时本地创建
    const now = Date.now()
    const folder: Folder = {
      id: now.toString(),
      name: name,
      parentId: parentId,
      createdAt: now,
      updatedAt: now,
      cloudUpdatedAt: 0,
      documentCount: 0,
      isSystemFolder: false,
      color: color,
      isSynced: false
    }
    await this.insertLocalFolder(folder)
    return folder
  }

  /**
   * 重命名文件夹
   */
  async renameFolder(folderId: string, newName: string): Promise<void> {
    await this.ensureReady()

    const loggedIn = await sessionManager.isLoggedIn()
    if (loggedIn) {
      const idNum = Number(folderId)
      if (!isNaN(idNum)) {
        const body: RenameFolderBody = { name: newName }
        await httpClient.put(`folders/${folderId}/rename`, body)
      }
    }

    // 更新本地
    const predicates = new relationalStore.RdbPredicates('folders')
    predicates.equalTo('id', folderId)
    const values: relationalStore.ValuesBucket = {
      name: newName,
      updated_at: Date.now(),
      is_synced: 0
    }
    await RDBHelper.update(values, predicates)
  }

  /**
   * 删除文件夹（系统文件夹不可删除）
   */
  async deleteFolder(folderId: string): Promise<void> {
    await this.ensureReady()

    // 检查是否系统文件夹
    const folder = await this.getFolderById(folderId)
    if (folder?.isSystemFolder) {
      throw new Error('系统文件夹不能删除')
    }

    const loggedIn = await sessionManager.isLoggedIn()
    if (loggedIn) {
      const idNum = Number(folderId)
      if (!isNaN(idNum)) {
        await httpClient.delete(`folders/${folderId}`)
      }
    }

    // 删除本地
    await RDBHelper.executeSql('DELETE FROM folders WHERE id = ?', [folderId])
  }

  /**
   * 批量移动文档到目标文件夹
   */
  async moveDocumentsToFolder(documentIds: string[], targetFolderId: string | null): Promise<void> {
    await this.ensureReady()

    const loggedIn = await sessionManager.isLoggedIn()

    for (const docId of documentIds) {
      if (loggedIn) {
        try {
          // cloud_XXXX → 提取数字 remoteId 作为 API 路径参数
          const remoteId = DocumentService.getRemoteId(docId)
          if (remoteId !== undefined) {
            const body: MoveDocumentBody = {}
            if (targetFolderId) {
              const targetNum = Number(targetFolderId)
              if (!isNaN(targetNum)) {
                body.targetFolderId = targetNum
              }
            }
            await httpClient.post(`/documents/${remoteId}/move`, body)
          }
        } catch (err) {
          console.error(`[FolderService] Move document ${docId} failed: ${JSON.stringify(err)}`)
        }
      }

      // 更新本地文档的 folder_id
      await RDBHelper.executeSql(
        'UPDATE documents SET folder_id = ?, updated_at = ? WHERE id = ?',
        [targetFolderId || null, Date.now(), docId]
      )
    }
  }

  /**
   * 复制文档到目标文件夹
   */
  async copyDocumentsToFolder(documentIds: string[], targetFolderId: string): Promise<void> {
    await this.ensureReady()

    for (const docId of documentIds) {
      try {
        const remoteId = DocumentService.getRemoteId(docId)
        if (remoteId !== undefined) {
          const body: Record<string, Object> = {}
          body['targetFolderId'] = Number(targetFolderId)
          await httpClient.post(`/documents/${remoteId}/copy?includeFormats=true`, body)
        }
      } catch (err) {
        console.error(`[FolderService] Copy document ${docId} failed: ${JSON.stringify(err)}`)
        throw new Error(`Copy document ${docId} failed`)
      }
    }
  }

  /**
   * 获取文件夹内的文档列表
   */
  async getDocumentsByFolder(folderId: string): Promise<FolderDocument[]> {
    await this.ensureReady()

    const resultSet = await RDBHelper.querySql(
      'SELECT * FROM documents WHERE folder_id = ? AND is_deleted = 0 ORDER BY updated_at DESC',
      [folderId]
    )

    return this.readFolderDocuments(resultSet)
  }

  /**
   * 获取单个文件夹
   */
  async getFolderById(folderId: string): Promise<Folder | null> {
    await this.ensureReady()

    const resultSet = await RDBHelper.querySql(
      'SELECT * FROM folders WHERE id = ? LIMIT 1',
      [folderId]
    )

    try {
      if (resultSet.rowCount === 0 || !resultSet.goToFirstRow()) {
        return null
      }
      return this.readFolder(resultSet)
    } finally {
      resultSet.close()
    }
  }

  // ===== 本地数据库操作 =====

  private async getLocalFolders(): Promise<Folder[]> {
    const resultSet = await RDBHelper.querySql(
      'SELECT * FROM folders ORDER BY is_system_folder DESC, created_at DESC'
    )
    return this.sortFolders(this.readFolders(resultSet))
  }

  private async replaceLocalFolders(folders: Folder[]): Promise<void> {
    await RDBHelper.beginTransaction()
    try {
      await RDBHelper.executeSql('DELETE FROM folders')
      for (const folder of folders) {
        await this.insertLocalFolderRaw(folder)
      }
      await RDBHelper.commit()
    } catch (err) {
      await RDBHelper.rollback()
      console.error(`[FolderService] Replace local folders failed: ${JSON.stringify(err)}`)
    }
  }

  private async insertLocalFolder(folder: Folder): Promise<void> {
    await this.insertLocalFolderRaw(folder)
  }

  private async insertLocalFolderRaw(folder: Folder): Promise<void> {
    await RDBHelper.executeSql(
      `INSERT OR REPLACE INTO folders (id, name, parent_id, created_at, updated_at, document_count, color, is_system_folder, is_synced, cloud_updated_at)
       VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
      [
        folder.id,
        folder.name,
        folder.parentId || null,
        folder.createdAt,
        folder.updatedAt,
        folder.documentCount,
        folder.color,
        folder.isSystemFolder ? 1 : 0,
        folder.isSynced ? 1 : 0,
        folder.cloudUpdatedAt ?? null
      ]
    )
  }

  // ===== 数据转换 =====

  private dtoToFolder(dto: FolderDto): Folder {
    return {
      id: dto.id.toString(),
      name: dto.name,
      parentId: dto.parent_id ? dto.parent_id.toString() : undefined,
      createdAt: this.parseISODate(dto.created_at),
      updatedAt: this.parseISODate(dto.updated_at),
      cloudUpdatedAt: this.parseISODate(dto.updated_at),
      documentCount: dto.doc_count || 0,
      isSystemFolder: dto.type === 'system',
      color: dto.color || '#666666',
      isSynced: true
    }
  }

  private readFolders(resultSet: relationalStore.ResultSet): Folder[] {
    const folders: Folder[] = []
    try {
      if (resultSet.rowCount === 0 || !resultSet.goToFirstRow()) {
        return folders
      }
      do {
        folders.push(this.readFolder(resultSet))
      } while (resultSet.goToNextRow())
      return folders
    } finally {
      resultSet.close()
    }
  }

  private readFolder(resultSet: relationalStore.ResultSet): Folder {
    const parentId = this.getOptionalString(resultSet, 'parent_id')
    return {
      id: this.getString(resultSet, 'id'),
      name: this.getString(resultSet, 'name', '未命名文件夹'),
      parentId: parentId,
      createdAt: this.getLong(resultSet, 'created_at', Date.now()),
      updatedAt: this.getLong(resultSet, 'updated_at', Date.now()),
      cloudUpdatedAt: this.getOptionalLong(resultSet, 'cloud_updated_at'),
      documentCount: this.getLong(resultSet, 'document_count', 0),
      isSystemFolder: this.getLong(resultSet, 'is_system_folder', 0) === 1,
      color: this.getString(resultSet, 'color', '#666666'),
      isSynced: this.getLong(resultSet, 'is_synced', 0) === 1
    }
  }

  private readFolderDocuments(resultSet: relationalStore.ResultSet): FolderDocument[] {
    const documents: FolderDocument[] = []
    try {
      if (resultSet.rowCount === 0 || !resultSet.goToFirstRow()) {
        return documents
      }
      do {
        documents.push({
          id: this.getString(resultSet, 'id'),
          title: this.getString(resultSet, 'title', '未命名文档'),
          thumbnailPath: this.getOptionalString(resultSet, 'thumbnail_path'),
          coverUrl: this.getOptionalString(resultSet, 'cover_url'),
          pageCount: this.getLong(resultSet, 'page_count', 0),
          fileSize: this.getLong(resultSet, 'file_size', 0),
          updatedAt: this.getLong(resultSet, 'updated_at', Date.now()),
          isFavorite: this.getLong(resultSet, 'is_favorite', 0) === 1,
          docType: this.getString(resultSet, 'doc_type', 'image'),
          folderId: this.getOptionalString(resultSet, 'folder_id')
        })
      } while (resultSet.goToNextRow())
      return documents
    } finally {
      resultSet.close()
    }
  }

  private sortFolders(folders: Folder[]): Folder[] {
    return folders.sort((a: Folder, b: Folder) => {
      // 系统文件夹优先
      if (a.isSystemFolder !== b.isSystemFolder) {
        return a.isSystemFolder ? -1 : 1
      }
      // 按创建时间倒序
      return b.createdAt - a.createdAt
    })
  }

  private mergeFolders(localFolders: Folder[], remoteFolders: Folder[]): Folder[] {
    if (localFolders.length === 0) {
      return this.sortFolders(remoteFolders)
    }

    const localMap: Map<string, Folder> = new Map<string, Folder>()
    localFolders.forEach((folder: Folder) => {
      localMap.set(folder.id, folder)
    })

    const mergedFolders: Folder[] = remoteFolders.map((remoteFolder: Folder) => {
      const localFolder = localMap.get(remoteFolder.id)
      if (localFolder) {
        localMap.delete(remoteFolder.id)
      }
      return this.mergeFolder(localFolder, remoteFolder)
    })

    localMap.forEach((localFolder: Folder) => {
      if (this.hasPendingLocalChanges(localFolder)) {
        mergedFolders.push(localFolder)
      }
    })

    return this.sortFolders(mergedFolders)
  }

  private mergeFolder(localFolder: Folder | undefined, remoteFolder: Folder): Folder {
    if (!localFolder) {
      return remoteFolder
    }

    if (!this.hasPendingLocalChanges(localFolder)) {
      return remoteFolder
    }

    const remoteMatchesLocal = remoteFolder.name === localFolder.name &&
      remoteFolder.color === localFolder.color &&
      (remoteFolder.parentId || '') === (localFolder.parentId || '')

    if (remoteMatchesLocal || remoteFolder.updatedAt >= localFolder.updatedAt) {
      return remoteFolder
    }

    return {
      id: remoteFolder.id,
      name: localFolder.name,
      parentId: localFolder.parentId,
      createdAt: remoteFolder.createdAt,
      updatedAt: localFolder.updatedAt,
      cloudUpdatedAt: remoteFolder.updatedAt,
      documentCount: remoteFolder.documentCount,
      isSystemFolder: remoteFolder.isSystemFolder,
      color: localFolder.color,
      isSynced: false
    }
  }

  private hasPendingLocalChanges(folder: Folder): boolean {
    const cloudUpdatedAt = folder.cloudUpdatedAt || 0
    return !folder.isSynced || folder.updatedAt > cloudUpdatedAt
  }

  private parseISODate(dateStr: string): number {
    if (!dateStr) {
      return Date.now()
    }
    try {
      return new Date(dateStr).getTime()
    } catch (e) {
      return Date.now()
    }
  }

  private getString(resultSet: relationalStore.ResultSet, columnName: string, defaultValue: string = ''): string {
    try {
      const columnIndex = resultSet.getColumnIndex(columnName)
      return resultSet.getString(columnIndex)
    } catch (err) {
      return defaultValue
    }
  }

  private getOptionalString(resultSet: relationalStore.ResultSet, columnName: string): string | undefined {
    const value = this.getString(resultSet, columnName, '')
    return value ? value : undefined
  }

  private getLong(resultSet: relationalStore.ResultSet, columnName: string, defaultValue: number): number {
    try {
      const columnIndex = resultSet.getColumnIndex(columnName)
      return resultSet.getLong(columnIndex)
    } catch (err) {
      return defaultValue
    }
  }

  private getOptionalLong(resultSet: relationalStore.ResultSet, columnName: string): number | undefined {
    const value = this.getLong(resultSet, columnName, 0)
    return value > 0 ? value : undefined
  }
}

/**
 * 文件夹内文档模型
 */
export interface FolderDocument {
  id: string
  title: string
  thumbnailPath?: string
  coverUrl?: string
  pageCount: number
  fileSize: number
  updatedAt: number
  isFavorite: boolean
  docType: string
  folderId?: string
}

export const folderService = FolderService.getInstance()
