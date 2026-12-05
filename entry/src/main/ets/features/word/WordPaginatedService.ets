/**
 * Word 分页文档 API 服务
 * 负责从服务端获取/解析/保存/导出分页文档数据
 */
import { httpClient } from '../../common/http/HttpClient'
import { DocumentService } from '../../services/DocumentService'
import { WordPaginatedDocument, WordSaveRequestBody, parseWordPaginatedDocument } from './WordPaginatedModels'

class WordPaginatedService {
  /**
   * 获取分页文档数据
   * 流程：GET 已解析数据 → 未命中则 POST 触发解析 → 重试 GET
   */
  async fetchDocument(documentId: string, forceParse: boolean = false): Promise<WordPaginatedDocument> {
    const remoteId = this.getRemoteId(documentId)
    if (!remoteId) {
      throw new Error('非云端文档，无法获取 Word 分页数据')
    }

    // 1. 尝试获取已解析的数据（forceParse 时跳过，避免拿到旧缓存）
    if (!forceParse) {
      try {
        const resp = await httpClient.get<Object>(`/documents/${remoteId}/word/paginated`)
        const data = resp.data as Record<string, Object>
        const doc = data['document'] as Record<string, Object> | undefined
        if (doc && doc['pages']) {
          console.info(`[WordPaginatedService] GET ok`)
          return parseWordPaginatedDocument(JSON.stringify(doc))
        }
      } catch (err) {
        console.warn(`[WordPaginatedService] GET failed: ${(err as Error).message}`)
      }
    }

    // 2. 触发解析（forceParse 时直接走这里）
    try {
      console.info(`[WordPaginatedService] triggering PARSE (forceParse=${forceParse})`)
      const resp = await httpClient.post<Object>(`/documents/${remoteId}/word/paginated/parse`)
      const data = resp.data as Record<string, Object>
      const doc = data['document'] as Record<string, Object> | undefined
      if (doc && doc['pages']) {
        console.info(`[WordPaginatedService] PARSE ok`)
        return parseWordPaginatedDocument(JSON.stringify(doc))
      }
    } catch (err) {
      console.warn(`[WordPaginatedService] PARSE failed: ${(err as Error).message}`)
    }

    // 3. 等待后重试 GET
    await new Promise<void>((resolve: () => void) => setTimeout(resolve, 800))
    const resp = await httpClient.get<Object>(`/documents/${remoteId}/word/paginated`)
    const data = resp.data as Record<string, Object>
    const doc = data['document'] as Record<string, Object> | undefined
    if (doc && doc['pages']) {
      console.info(`[WordPaginatedService] retry GET ok`)
      return parseWordPaginatedDocument(JSON.stringify(doc))
    }

    throw new Error('Word 分页数据获取失败')
  }

  /**
   * 保存编辑后的文档
   */
  async saveDocument(documentId: string, document: WordPaginatedDocument): Promise<void> {
    const remoteId = this.getRemoteId(documentId)
    if (!remoteId) {
      throw new Error('非云端文档，无法保存')
    }
    const body: WordSaveRequestBody = { document: document.toJsonObject() }
    await httpClient.put<Object>(`/documents/${remoteId}/word/paginated`, body as Object)
    console.info(`[WordPaginatedService] save ok`)
  }

  /**
   * 导出为 DOCX（保存后调用，让服务端重新生成文件）
   */
  async exportDocument(documentId: string): Promise<void> {
    const remoteId = this.getRemoteId(documentId)
    if (!remoteId) {
      throw new Error('非云端文档，无法导出')
    }
    await httpClient.post<Object>(`/documents/${remoteId}/word/paginated/export`)
    console.info(`[WordPaginatedService] export ok`)
  }

  private getRemoteId(documentId: string): string {
    if (!DocumentService.isCloudDocumentId(documentId)) {
      return ''
    }
    const remoteId = DocumentService.getRemoteId(documentId)
    return remoteId ? String(remoteId) : ''
  }
}

export const wordPaginatedService = new WordPaginatedService()
