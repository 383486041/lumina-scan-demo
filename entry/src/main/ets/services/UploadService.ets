/**
 * 上传服务
 * 使用 OSS STS 直传（对齐安卓端 OSSManager 逻辑）
 */
import { FileHelper } from '../common/storage/FileHelper'
import { ImageUtil } from '../utils/ImageUtil'
import { ossService } from './OssService'
import { fileIo } from '@kit.CoreFileKit'

export interface LocalUploadFile {
  uri: string
  fileName?: string
  mimeType?: string
  fileSize?: number
}

export interface UploadedFileResult {
  url: string
  fileSize: number
  mimeType: string
  originalUri: string
  width?: number
  height?: number
}

export class UploadService {
  private static instance: UploadService | null = null

  static getInstance(): UploadService {
    if (!UploadService.instance) {
      UploadService.instance = new UploadService()
    }
    return UploadService.instance
  }

  async uploadFile(file: LocalUploadFile): Promise<UploadedFileResult> {
    const mimeType = file.mimeType || this.detectMimeType(file.uri)
    const fileSize = file.fileSize || this.resolveFileSize(file.uri)

    console.info(`[UploadService] uploadFile via OSS: size=${fileSize}, mime=${mimeType}, uri=${file.uri}`)

    if (fileSize <= 0) {
      throw new Error('无法识别文件大小，上传终止')
    }

    const ossUrl = await ossService.uploadFile(file.uri, mimeType)

    const result: UploadedFileResult = {
      url: ossUrl,
      fileSize: fileSize,
      mimeType: mimeType,
      originalUri: file.uri
    }

    if (mimeType.startsWith('image/')) {
      const info = await ImageUtil.getImageInfo(file.uri)
      if (info) {
        result.width = info.width
        result.height = info.height
      }
    }

    return result
  }

  async uploadFiles(files: LocalUploadFile[]): Promise<UploadedFileResult[]> {
    const results: UploadedFileResult[] = []
    for (const file of files) {
      results.push(await this.uploadFile(file))
    }
    return results
  }

  private resolveFileSize(uri: string): number {
    // 优先通过 fd 方式获取大小（兼容模拟器上 file://docs/ 等 picker URI）
    try {
      const file = fileIo.openSync(uri, fileIo.OpenMode.READ_ONLY)
      try {
        const stat = fileIo.statSync(file.fd)
        if (stat.size > 0) {
          return stat.size
        }
      } finally {
        fileIo.closeSync(file)
      }
    } catch (_e) {
      // fd 方式失败，降级尝试路径方式
    }

    const candidates: string[] = [uri]
    if (uri.startsWith('file://')) {
      candidates.push(uri.substring('file://'.length))
    }

    for (const candidate of candidates) {
      const size = FileHelper.getFileSize(candidate)
      if (size > 0) {
        return size
      }
    }
    return 0
  }

  private detectMimeType(uri: string): string {
    const clean = uri.split('?')[0]
    const lastDot = clean.lastIndexOf('.')
    const ext = lastDot >= 0 ? clean.substring(lastDot + 1).toLowerCase() : 'jpg'
    switch (ext) {
      case 'png':
        return 'image/png'
      case 'webp':
        return 'image/webp'
      case 'pdf':
        return 'application/pdf'
      case 'doc':
        return 'application/msword'
      case 'docx':
        return 'application/vnd.openxmlformats-officedocument.wordprocessingml.document'
      case 'xls':
        return 'application/vnd.ms-excel'
      case 'xlsx':
        return 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'
      case 'txt':
        return 'text/plain'
      case 'jpeg':
      case 'jpg':
      default:
        return 'image/jpeg'
    }
  }
}

export const uploadService = UploadService.getInstance()
