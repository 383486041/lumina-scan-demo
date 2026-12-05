/**
 * 文档导出服务
 * 处理分享链接创建、格式导出等后端API调用
 * 对照安卓端 ExportApi + ExportRepository 实现
 */
import { httpClient } from '../common/http/HttpClient'
import { RemoteDataHelper } from './RemoteDataHelper'
import { sessionManager } from './SessionManager'
import { DocumentService } from './DocumentService'
import { http } from '@kit.NetworkKit'
import { fileIo as fs } from '@kit.CoreFileKit'
import { common } from '@kit.AbilityKit'

// ===================== DTO 定义 =====================

interface PublicExportRequest {
  formatType: string
  docType: string | null
  options: PublicExportOptions
}

interface PublicExportOptions {
  autoGenerate: boolean
  generateTimeout: number
}

interface PublicExportResponse {
  exportId: number
  fileUrl: string | null
  filePath: string | null
  fileSize: number | null
  exportFormat: string | null
  status: string | null
}

interface EnhancedShareRequest {
  exportId: number
  fileType: string
  expireType: string
  password: string | null
  downloadLimit: number
  viewLimit: number
}

interface EnhancedShareResponse {
  id: number | null
  shareCode: string
  shareUrl: string
  shareFileUrl: string | null
  shareFileType: string | null
  shareFileSize: number | null
  thumbnailUrl: string | null
  expireAt: string | null
  downloadLimit: number | null
  viewLimit: number | null
  viewCount: number | null
  downloadCount: number | null
}

interface OldShareRequest {
  docType: string | null
  password: string | null
  expireAt: string | null
  maxViewCount: number | null
}

interface OldShareResponse {
  shareId: string
  shareUrl: string
  thumbnailUrl: string | null
  password: string | null
}

interface ExportEnhancedRequest {
  format: string
  options: ExportEnhancedOptions
}

interface ExportEnhancedOptions {
  quality: string
  pageSize: string
  margin: number
}

interface ExportTaskResponse {
  exportId: string
  status: string
}

interface ExportStatusResponse {
  exportId: string
  status: string
  downloadUrl: string | null
  expiresAt: string | null
  progress: number | null
}

// ===================== 公开类型 =====================

export interface ShareInfo {
  shareUrl: string
  thumbnailUrl: string | null
}

// ===================== 常量 =====================

const SHARE_BASE_URL = 'https://example.com/share/index.html'
const RETRY_COUNT = 3
const RETRY_DELAY_MS = 1200
const POLL_MAX_ATTEMPTS = 30
const POLL_INTERVAL_MS = 1000

// ===================== 服务实现 =====================

class ExportServiceImpl {
  /**
   * 准备公开分享 (新架构两步流程)
   * Step 1: POST /documents/:docId/export/public → 创建公开导出
   * Step 2: POST /documents/:documentId/share/enhanced → 创建增强分享
   */
  async preparePublicShare(documentId: string, documentType?: string): Promise<ShareInfo | null> {
    const loggedIn = await sessionManager.isLoggedIn()
    if (!loggedIn) {
      console.warn('[ExportService] preparePublicShare: user not logged in')
      return null
    }

    const remoteId = this.resolveRemoteId(documentId)
    if (!remoteId) {
      console.warn('[ExportService] preparePublicShare: cannot resolve remote id')
      return null
    }

    const formatType = this.resolveShareFormatType(documentType)
    console.info(`[ExportService] preparePublicShare: remoteId=${remoteId}, formatType=${formatType}`)

    for (let attempt = 0; attempt < RETRY_COUNT; attempt++) {
      try {
        // Step 1: 创建公开导出
        const requestDocType: string | null = documentType === 'handwriting_removal' ? 'image' : null
        const exportRequest: PublicExportRequest = {
          formatType: formatType,
          docType: requestDocType,
          options: { autoGenerate: true, generateTimeout: 120000 }
        }

        console.info(`[ExportService] Step 1: creating public export, attempt ${attempt + 1}`)
        const exportResponse = await httpClient.post<PublicExportResponse>(
          `documents/${remoteId}/export/public`, exportRequest
        )

        const exportData = RemoteDataHelper.unwrapData(exportResponse.data)
        const exportId = exportData?.['exportId'] as number | undefined
        if (!exportId) {
          console.error('[ExportService] Step 1 failed: no exportId')
          return await this.fallbackToOldShare(remoteId, documentType)
        }
        console.info(`[ExportService] Step 1 success: exportId=${exportId}`)

        // Step 2: 创建增强分享
        const shareRequest: EnhancedShareRequest = {
          exportId: exportId,
          fileType: formatType,
          expireType: '永久',
          password: null,
          downloadLimit: 0,
          viewLimit: 0
        }

        console.info('[ExportService] Step 2: creating enhanced share')
        const shareResponse = await httpClient.post<EnhancedShareResponse>(
          `documents/${remoteId}/share/enhanced`, shareRequest
        )

        const shareData = RemoteDataHelper.unwrapData(shareResponse.data)
        let shareUrl = ''
        const shareUrlVal = shareData?.['shareUrl'] as string | undefined
        const shareCodeVal = shareData?.['shareCode'] as string | undefined
        if (shareUrlVal) {
          shareUrl = shareUrlVal
        } else if (shareCodeVal) {
          shareUrl = `${SHARE_BASE_URL}?id=${shareCodeVal}`
        }

        if (shareUrl) {
          console.info(`[ExportService] Share created: ${shareUrl}`)
          const thumbnailUrl = (shareData?.['thumbnailUrl'] as string | undefined) || null
          const info: ShareInfo = {
            shareUrl: shareUrl,
            thumbnailUrl: thumbnailUrl
          }
          return info
        }

        return await this.fallbackToOldShare(remoteId, documentType)
      } catch (err) {
        console.error(`[ExportService] preparePublicShare attempt ${attempt + 1} failed: ${JSON.stringify(err)}`)
        if (attempt < RETRY_COUNT - 1) {
          await this.sleep(RETRY_DELAY_MS * (attempt + 1))
          continue
        }
        try {
          return await this.fallbackToOldShare(remoteId, documentType)
        } catch (fallbackErr) {
          console.error(`[ExportService] fallback also failed: ${JSON.stringify(fallbackErr)}`)
        }
      }
    }
    return null
  }

  /**
   * 降级到旧架构分享
   */
  private async fallbackToOldShare(remoteId: string, documentType?: string): Promise<ShareInfo | null> {
    try {
      const requestDocType: string | null = documentType === 'handwriting_removal' ? 'image' : null
      const request: OldShareRequest = {
        docType: requestDocType,
        password: null,
        expireAt: null,
        maxViewCount: null
      }
      console.info('[ExportService] fallback to old share API')
      const response = await httpClient.post<OldShareResponse>(
        `documents/${remoteId}/share/public`, request
      )
      const fallbackData = RemoteDataHelper.unwrapData(response.data)
      const fallbackShareUrl = fallbackData?.['shareUrl'] as string | undefined
      if (fallbackShareUrl) {
        const info: ShareInfo = {
          shareUrl: fallbackShareUrl,
          thumbnailUrl: (fallbackData?.['thumbnailUrl'] as string | undefined) || null
        }
        return info
      }
    } catch (err) {
      console.error(`[ExportService] fallbackToOldShare failed: ${JSON.stringify(err)}`)
    }
    return null
  }

  /**
   * 导出文档为指定格式 (服务端转换)
   * @param documentId 文档ID
   * @param format 导出格式 (word/excel/txt/pdf)
   * @param context UIAbilityContext
   * @returns 下载后的本地文件路径，失败返回 null
   */
  async exportToFormat(documentId: string, format: string,
    context: common.UIAbilityContext): Promise<string | null> {
    const remoteId = this.resolveRemoteId(documentId)
    if (!remoteId) {
      console.warn('[ExportService] exportToFormat: cannot resolve remote id')
      return null
    }

    try {
      // 发起导出请求
      const exportRequest: ExportEnhancedRequest = {
        format: format,
        options: { quality: 'high', pageSize: 'A4', margin: 20 }
      }

      console.info(`[ExportService] exportToFormat: remoteId=${remoteId}, format=${format}`)
      const response = await httpClient.post<ExportTaskResponse>(
        `documents/${remoteId}/export-enhanced`, exportRequest
      )
      const exportRespData = RemoteDataHelper.unwrapData(response.data)
      const exportId = exportRespData?.['exportId'] as string | undefined
      if (!exportId) {
        console.error('[ExportService] exportToFormat: no exportId returned')
        return null
      }

      // 轮询导出状态 (最多30秒)
      for (let i = 0; i < POLL_MAX_ATTEMPTS; i++) {
        await this.sleep(POLL_INTERVAL_MS)
        try {
          const statusResponse = await httpClient.get<ExportStatusResponse>(
            `exports/${exportId}/status`
          )
          const statusData = RemoteDataHelper.unwrapData(statusResponse.data)
          const status = statusData?.['status'] as string | undefined
          console.info(`[ExportService] export status: ${status} (${i + 1}/${POLL_MAX_ATTEMPTS})`)

          const downloadUrl = statusData?.['downloadUrl'] as string | undefined
          if (status === 'completed' && downloadUrl) {
            return await this.downloadFile(downloadUrl, format, context)
          }
          if (status === 'failed') {
            console.error('[ExportService] export task failed')
            return null
          }
        } catch (pollErr) {
          console.warn(`[ExportService] poll error at ${i}: ${JSON.stringify(pollErr)}`)
        }
      }

      console.warn('[ExportService] export task timed out')
      return null
    } catch (err) {
      console.error(`[ExportService] exportToFormat error: ${JSON.stringify(err)}`)
      return null
    }
  }

  /**
   * 下载文件到本地缓存
   */
  private async downloadFile(url: string, format: string,
    context: common.UIAbilityContext): Promise<string | null> {
    const ext = this.getFileExtension(format)
    const fileName = `export_${Date.now()}.${ext}`
    const destPath = `${context.cacheDir}/${fileName}`

    console.info(`[ExportService] downloading file → ${destPath}`)
    const httpRequest = http.createHttp()
    try {
      const response = await httpRequest.request(url, {
        method: http.RequestMethod.GET,
        expectDataType: http.HttpDataType.ARRAY_BUFFER,
        connectTimeout: 30000,
        readTimeout: 60000
      })
      if (response.responseCode < 200 || response.responseCode >= 300) {
        console.error(`[ExportService] download failed: HTTP ${response.responseCode}`)
        return null
      }
      const data = response.result as ArrayBuffer
      const file = fs.openSync(destPath, fs.OpenMode.CREATE | fs.OpenMode.WRITE_ONLY)
      fs.writeSync(file.fd, data)
      fs.closeSync(file)
      console.info(`[ExportService] download success: ${destPath}, size=${data.byteLength}`)
      return destPath
    } catch (err) {
      console.error(`[ExportService] downloadFile error: ${JSON.stringify(err)}`)
      return null
    } finally {
      httpRequest.destroy()
    }
  }

  /**
   * 检查文档是否有远程ID（可用于服务端导出）
   */
  hasRemoteId(documentId: string): boolean {
    return this.resolveRemoteId(documentId).length > 0
  }

  private getFileExtension(format: string): string {
    switch (format) {
      case 'word':
        return 'docx'
      case 'excel':
        return 'xlsx'
      case 'txt':
        return 'txt'
      case 'pdf':
        return 'pdf'
      default:
        return format
    }
  }

  private resolveShareFormatType(documentType?: string): string {
    if (documentType === 'word' || documentType === 'excel' || documentType === 'pdf') {
      return documentType
    }
    return 'image'
  }

  private resolveRemoteId(documentId: string): string {
    if (DocumentService.isCloudDocumentId(documentId)) {
      const remoteId = DocumentService.getRemoteId(documentId)
      return remoteId ? String(remoteId) : ''
    }
    // 纯数字ID直接使用
    const numId = Number(documentId)
    if (!isNaN(numId) && numId > 0) {
      return documentId
    }
    return ''
  }

  private sleep(ms: number): Promise<void> {
    return new Promise<void>((resolve: () => void) => {
      setTimeout(() => resolve(), ms)
    })
  }
}

export const exportService = new ExportServiceImpl()
