import { image } from '@kit.ImageKit'
import { fileIo } from '@kit.CoreFileKit'
import { FileHelper } from '../../common/storage/FileHelper'
import {
  createDocument,
  createPage,
  DocType,
  DocumentModel,
  DocumentSource,
  FilterMode,
  SyncStatus
} from '../../models/index'
import { cloudDocumentService, CloudFilePayload } from '../../services/CloudDocumentService'
import { documentService, DocumentService } from '../../services/DocumentService'
import { sessionManager } from '../../services/SessionManager'
import { cloudScanService } from '../../services/cloud/CloudScanService'
import type { ScanEnhanceResult } from '../../services/cloud/CloudScanModels'
import { uploadService } from '../../services/UploadService'
import { ImageUtil } from '../../utils/ImageUtil'
import { FilterProcessor } from './FilterProcessor'

export interface ScanSavePageInput {
  sourcePath: string
  filterMode?: FilterMode
  rotation?: number
  cloudFunctionOption?: string
  originalPath?: string
  skipEnhance?: boolean
}

export interface ScanSaveOptions {
  pages: ScanSavePageInput[]
  documentId?: string
  folderId?: string
  addToExisting?: boolean
  title?: string
  cloudFunctionOption?: string
  docType?: DocType
}

export interface ScanSaveResult {
  documentId: string
  source: DocumentSource
}

interface ProcessedPageResult {
  localPath: string
  originalPath?: string
  width?: number
  height?: number
  fileSize: number
  mimeType: string
  filterMode: FilterMode
}

class ScanDocumentService {
  private static instance: ScanDocumentService | null = null

  static getInstance(): ScanDocumentService {
    if (!ScanDocumentService.instance) {
      ScanDocumentService.instance = new ScanDocumentService()
    }
    return ScanDocumentService.instance
  }

  async save(options: ScanSaveOptions): Promise<ScanSaveResult> {
    console.info(`[ScanDocService] save called, pages=${options.pages.length}, docId=${options.documentId}, addToExisting=${options.addToExisting}`)
    if (options.pages.length === 0) {
      throw new Error('缺少待保存页面')
    }

    const targetDocument = await this.resolveTargetDocument(options.documentId)
    if (options.addToExisting === true && targetDocument === null) {
      throw new Error('目标文档不存在')
    }
    const isAppendMode = options.addToExisting === true && targetDocument !== null

    if (isAppendMode) {
      console.info(`[ScanDocService] APPEND mode, target source=${targetDocument.source}`)
      if (targetDocument.docType === DocType.PDF) {
        throw new Error('PDF 文档不支持追加页面')
      }
      if (targetDocument.source === DocumentSource.CLOUD) {
        if (!(await sessionManager.isLoggedIn())) {
          throw new Error('登录已失效，请重新登录后继续')
        }
        await this.appendToCloudDocument(targetDocument, options.pages)
      } else {
        await this.appendToLocalDocument(targetDocument, options.pages)
      }
      return {
        documentId: targetDocument.id,
        source: targetDocument.source
      }
    }

    const isLoggedIn = await sessionManager.isLoggedIn()
    console.info(`[ScanDocService] CREATE mode, isLoggedIn=${isLoggedIn}`)

    if (isLoggedIn) {
      console.info('[ScanDocService] → Cloud document creation')
      const detail = await this.createCloudDocument(options.pages, options.folderId, options.title, options.docType)
      console.info(`[ScanDocService] Cloud document created, id=${detail.document.id}`)
      return {
        documentId: detail.document.id,
        source: DocumentSource.CLOUD
      }
    }

    console.info('[ScanDocService] → Local document creation')
    const document = await this.createLocalDocument(options.pages, options.folderId, options.title, options.docType)
    return {
      documentId: document.id,
      source: DocumentSource.LOCAL
    }
  }

  private async resolveTargetDocument(documentId?: string): Promise<DocumentModel | null> {
    if (!documentId) {
      return null
    }
    const targetDocument = await documentService.getDocumentById(documentId)
    if (!targetDocument) {
      throw new Error('目标文档不存在')
    }
    return targetDocument
  }

  private async appendToLocalDocument(targetDocument: DocumentModel, pages: ScanSavePageInput[]): Promise<void> {
    const existingPages = await documentService.getPagesByDocumentId(targetDocument.id)
    const workDir = `${FileHelper.getDocumentsDir()}/${targetDocument.id}`
    await FileHelper.ensureDir(workDir)
    const processed = await this.processPages(pages, workDir)

    const appendedPages = processed.map((page: ProcessedPageResult, index: number) => {
      const model = createPage(targetDocument.id, page.localPath, existingPages.length + index)
      model.thumbPath = page.localPath
      model.originalUrl = page.originalPath
      model.filterMode = page.filterMode
      model.syncStatus = SyncStatus.PENDING
      return model
    })

    await documentService.saveDocument(targetDocument, [...existingPages, ...appendedPages])
  }

  private async appendToCloudDocument(targetDocument: DocumentModel, pages: ScanSavePageInput[]): Promise<void> {
    const remoteId = targetDocument.remoteId || targetDocument.cloudId || DocumentService.getRemoteId(targetDocument.id)
    if (!remoteId) {
      throw new Error('缺少云端文档 ID')
    }

    const processed = await this.processPages(pages, `${FileHelper.getCacheDir()}/scan_cloud_append`)
    const uploaded = await this.uploadProcessedPages(processed)
    for (const file of uploaded) {
      await cloudDocumentService.addPage(remoteId, file, -1)
    }

    documentService.clearCloudCache(targetDocument.id)
  }

  private async createLocalDocument(pages: ScanSavePageInput[], folderId?: string, title?: string, docType?: DocType): Promise<DocumentModel> {
    const document = createDocument(title || `扫描文档_${Date.now()}`, docType || DocType.IMAGE)
    document.folderId = folderId || undefined
    const workDir = `${FileHelper.getDocumentsDir()}/${document.id}`
    await FileHelper.ensureDir(workDir)
    const processed = await this.processPages(pages, workDir)

    const pageModels = processed.map((page: ProcessedPageResult, index: number) => {
      const model = createPage(document.id, page.localPath, index)
      model.thumbPath = page.localPath
      model.originalUrl = page.originalPath
      model.filterMode = page.filterMode
      console.info(`[ScanDocService] createLocal page[${index}] imagePath=${page.localPath.substring(0, 60)}, originalUrl=${page.originalPath || 'NULL'}`)
      return model
    })

    await documentService.saveDocument(document, pageModels)
    console.info(`[ScanDocService] createLocal saved docId=${document.id}, docType=${document.docType}, pages=${pageModels.length}`)
    return document
  }

  private async createCloudDocument(pages: ScanSavePageInput[], folderId?: string, title?: string, docType?: DocType) {
    console.info(`[ScanDocService] createCloudDocument: ${pages.length} pages`)
    const processed = await this.processPages(pages, `${FileHelper.getCacheDir()}/scan_cloud_create`)
    console.info(`[ScanDocService] processPages done, ${processed.length} results`)
    const uploaded = await this.uploadProcessedPages(processed)
    console.info(`[ScanDocService] uploadProcessedPages done, ${uploaded.length} files`)
    const docTitle = title || `扫描文档_${Date.now()}`
    console.info(`[ScanDocService] creating cloud document: title=${docTitle}`)
    return await cloudDocumentService.createDocumentFromFiles(
      docTitle,
      docType || DocType.IMAGE,
      uploaded,
      folderId
    )
  }

  private async processPages(pages: ScanSavePageInput[], workDir: string): Promise<ProcessedPageResult[]> {
    await FileHelper.ensureDir(workDir)
    const results: ProcessedPageResult[] = []

    for (let index = 0; index < pages.length; index++) {
      const page = pages[index]
      console.info(`[ScanDocService] processPage ${index + 1}/${pages.length}, source=${page.sourcePath}`)

      // file://media/ URI 需要通过 fd 打开，普通路径直接使用
      let imageSource: image.ImageSource
      let fd: number = -1
      if (page.sourcePath.startsWith('file://media/')) {
        const file = fileIo.openSync(page.sourcePath, fileIo.OpenMode.READ_ONLY)
        fd = file.fd
        imageSource = image.createImageSource(fd)
      } else {
        imageSource = image.createImageSource(page.sourcePath)
      }
      let pixelMap = await imageSource.createPixelMap({
        editable: true,
        desiredPixelFormat: image.PixelMapFormat.RGBA_8888
      })
      imageSource.release()
      if (fd >= 0) {
        fileIo.closeSync(fd)
      }
      console.info(`[ScanDocService] pixelMap created for page ${index + 1}`)

      const rotation = page.rotation || 0
      if (rotation !== 0) {
        const rotated = await ImageUtil.rotate(pixelMap, rotation)
        if (rotated) {
          pixelMap = rotated
        }
      }

      const filterMode = page.filterMode || FilterMode.AUTO
      const cloudFunction = page.cloudFunctionOption || 'auto_select'

      // 优先调用云端接口 增强，失败降级到本地滤镜
      let enhanced = page.skipEnhance === true
      if (!enhanced && (filterMode === FilterMode.AUTO || filterMode === FilterMode.NONE || cloudFunction !== 'auto_select')) {
        try {
          console.info(`[ScanDocService] trying ${cloudFunction} for page ${index + 1}`)
          let result: ScanEnhanceResult | null = null
          if (cloudFunction === 'handwriting_remover') {
            result = await cloudScanService.removeHandwritingWithRetry(pixelMap)
          } else if (cloudFunction === 'watermark_remover') {
            result = await cloudScanService.removeWatermarkWithRetry(pixelMap)
          } else {
            result = await cloudScanService.scanImageWithRetry(pixelMap)
          }

          if (result) {
            pixelMap = result.pixelMap
            enhanced = true
            console.info(`[ScanDocService] ${cloudFunction} OK: ${result.width}x${result.height}`)
          }
        } catch (err) {
          console.warn(`[ScanDocService] ${cloudFunction} failed, fallback to local filter`)
        }
      }

      if (!enhanced) {
        pixelMap = await FilterProcessor.applyFilter(pixelMap, filterMode)
        console.info(`[ScanDocService] local filter applied: ${filterMode}`)
      }

      const outputPath = `${workDir}/${FileHelper.generateFileName('jpg')}`
      const saved = await ImageUtil.saveToFile(pixelMap, outputPath, {
        format: 'jpeg',
        quality: 90
      })
      if (!saved) {
        throw new Error('页面渲染失败')
      }

      const fileSize = FileHelper.getFileSize(outputPath)
      const info = await ImageUtil.getImageInfo(outputPath)
      console.info(`[ScanDocService] page ${index + 1} saved: ${outputPath}, size=${fileSize}`)

      // 如果有原图路径且与处理后路径不同，将原图复制到持久化目录
      let persistedOriginalPath: string | undefined = undefined
      const rawOriginalPath = page.originalPath
      if (rawOriginalPath && rawOriginalPath !== outputPath) {
        try {
          const originalFileName = `original_${FileHelper.generateFileName('jpg')}`
          persistedOriginalPath = `${workDir}/${originalFileName}`
          await FileHelper.copyFile(rawOriginalPath, persistedOriginalPath)
          console.info(`[ScanDocService] original image copied to: ${persistedOriginalPath}`)
        } catch (copyErr) {
          console.warn(`[ScanDocService] copy original failed: ${JSON.stringify(copyErr)}`)
          persistedOriginalPath = rawOriginalPath // 回退到原路径
        }
      }

      results.push({
        localPath: outputPath,
        originalPath: persistedOriginalPath || rawOriginalPath || page.sourcePath,
        width: info?.width,
        height: info?.height,
        fileSize: fileSize,
        mimeType: 'image/jpeg',
        filterMode: filterMode
      })
    }

    return results
  }

  private async uploadProcessedPages(processed: ProcessedPageResult[]): Promise<CloudFilePayload[]> {
    const payloads: CloudFilePayload[] = []
    for (let index = 0; index < processed.length; index++) {
      const page = processed[index]
      console.info(`[ScanDocService] uploading page ${index + 1}/${processed.length}, path=${page.localPath}, size=${page.fileSize}`)
      const uploaded = await uploadService.uploadFile({
        uri: page.localPath,
        mimeType: page.mimeType,
        fileSize: page.fileSize
      })
      
      let originalUrl = uploaded.url
      if (page.originalPath && page.originalPath !== page.localPath) {
        try {
          const originalUploaded = await uploadService.uploadFile({
            uri: page.originalPath,
            mimeType: page.mimeType
          })
          originalUrl = originalUploaded.url
        } catch (err) {
          console.warn(`[ScanDocService] original image upload failed: ${JSON.stringify(err)}`)
        }
      }

      console.info(`[ScanDocService] page ${index + 1} uploaded, url=${uploaded.url}`)
      payloads.push({
        url: uploaded.url,
        originalUrl: originalUrl, // 云端也记录原图 URL
        processedUrl: uploaded.url,
        thumbnailUrl: uploaded.url,
        width: page.width || uploaded.width,
        height: page.height || uploaded.height,
        fileSize: page.fileSize,
        enhanceMode: this.toEnhanceMode(page.filterMode),
        pageNumber: index + 1,
        mimeType: page.mimeType
      })
    }
    return payloads
  }

  private toEnhanceMode(filterMode: FilterMode): string {
    switch (filterMode) {
      case FilterMode.AUTO:
        return 'auto'
      case FilterMode.BW:
        return 'bw'
      case FilterMode.COLOR:
        return 'color'
      case FilterMode.PHOTO:
        return 'photo'
      default:
        return 'none'
    }
  }
}

export const scanDocumentService = ScanDocumentService.getInstance()
