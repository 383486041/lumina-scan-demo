/**
 * 缩略图路径解析器
 * 将文档缩略图路径转换为 Image 组件可显示的 URI
 *
 * HarmonyOS Image 组件需要 file:// URI 格式，不能用原始文件系统路径
 * 私有 OSS URL 需要签名后下载到本地缓存
 *
 * 对照安卓端 DocumentImageProvider / FolderDocumentAdapter 签名缓存逻辑
 */
import { fileIo, fileUri } from '@kit.CoreFileKit'
import { http } from '@kit.NetworkKit'
import { ossService } from './OssService'
import { DocumentModel } from '../models/index'

export class ThumbnailResolver {
  private static buildCachePath(docId: string, cacheDir: string): string {
    return `${cacheDir}/thumb_${docId}.jpg`
  }

  private static resolveCachedThumbUri(docId: string, cacheDir: string): string {
    const cachePath = ThumbnailResolver.buildCachePath(docId, cacheDir)
    try {
      const stat = fileIo.statSync(cachePath)
      if (stat.size > 100) {
        return fileUri.getUriFromPath(cachePath)
      }
    } catch {
    }
    return ''
  }

  /**
   * 将本地文件路径转换为 Image 组件可显示的 URI（同步）
   * - file:// / http(s):// 路径直接返回
   * - 原始沙箱路径转换为 file:// URI
   */
  static toFileUri(path?: string): string {
    if (!path) return ''
    if (path.startsWith('file://') || path.startsWith('http://') || path.startsWith('https://')) {
      return path
    }
    try {
      return fileUri.getUriFromPath(path)
    } catch {
      return path
    }
  }

  /**
   * 批量解析本地文档缩略图路径（同步快速操作）
   * 将原始文件系统路径转换为 file:// URI
   * 如果文件不存在则清空路径，让 Image 组件使用默认占位图
   */
  static resolveLocalPaths(documents: DocumentModel[]): void {
    console.info(`[ThumbnailResolver] resolveLocalPaths called, count=${documents.length}`)
    for (const doc of documents) {
      const originalPath = doc.thumbnailPath
      if (!doc.thumbnailPath) {
        console.info(`[ThumbnailResolver] [${doc.id}] "${doc.title}" thumbnailPath is empty/null, will use fallback`)
        continue
      }
      const path = doc.thumbnailPath
      // 云端 URL 跳过，交给 resolveCloudThumbnails 处理
      if (path.startsWith('http://') || path.startsWith('https://')) {
        console.info(`[ThumbnailResolver] [${doc.id}] "${doc.title}" is URL, skip: ${path.substring(0, 80)}`)
        continue
      }

      // file:// URI 也需要验证文件是否存在
      let rawPath = path
      if (path.startsWith('file://')) {
        try {
          rawPath = new fileUri.FileUri(path).path
        } catch {
          console.warn(`[ThumbnailResolver] [${doc.id}] "${doc.title}" invalid file URI: ${path}`)
          doc.thumbnailPath = ''
          continue
        }
      }

      // 验证文件是否存在
      try {
        fileIo.accessSync(rawPath)
        console.info(`[ThumbnailResolver] [${doc.id}] "${doc.title}" file EXISTS: ${rawPath}`)
      } catch (e) {
        console.warn(`[ThumbnailResolver] [${doc.id}] "${doc.title}" file NOT FOUND: ${rawPath}, error: ${JSON.stringify(e)}`)
        doc.thumbnailPath = ''
        continue
      }

      // 转换为 file:// URI
      if (!path.startsWith('file://')) {
        try {
          const uri = fileUri.getUriFromPath(rawPath)
          doc.thumbnailPath = uri
          console.info(`[ThumbnailResolver] [${doc.id}] "${doc.title}" converted: ${rawPath} -> ${uri}`)
        } catch (e) {
          console.warn(`[ThumbnailResolver] [${doc.id}] "${doc.title}" getUriFromPath failed: ${rawPath}, error: ${JSON.stringify(e)}`)
          doc.thumbnailPath = ''
        }
      } else {
        console.info(`[ThumbnailResolver] [${doc.id}] "${doc.title}" already file URI, kept: ${path}`)
      }
    }
  }

  /**
   * 在首次渲染前同步命中云端缩略图本地缓存，避免列表先显示占位再切换封面。
   */
  static hydrateCachedCloudThumbnails(documents: DocumentModel[], cacheDir: string): boolean {
    let updated = false
    for (const doc of documents) {
      if (!doc.thumbnailPath) {
        continue
      }
      if (!ossService.isPrivateOssUrl(doc.thumbnailPath)) {
        continue
      }
      const cacheUri = ThumbnailResolver.resolveCachedThumbUri(doc.id, cacheDir)
      if (!cacheUri) {
        continue
      }
      doc.thumbnailPath = cacheUri
      updated = true
    }
    return updated
  }

  /**
   * 异步解析云端文档缩略图（签名 + 下载到本地缓存）
   * @param documents 文档列表
   * @param cacheDir 缓存目录（通常为 context.cacheDir）
   * @returns 是否有缩略图被更新
   */
  static async resolveCloudThumbnails(documents: DocumentModel[], cacheDir: string): Promise<boolean> {
    console.info(`[ThumbnailResolver] resolveCloudThumbnails called, count=${documents.length}, cacheDir=${cacheDir}`)
    let updated = false
    const resolved = new Set<string>()

    for (const doc of documents) {
      if (!doc.thumbnailPath || resolved.has(doc.id)) continue
      const isOss = ossService.isPrivateOssUrl(doc.thumbnailPath)
      if (!isOss) {
        console.info(`[ThumbnailResolver] [${doc.id}] "${doc.title}" not OSS URL, skip cloud resolve. current path: ${doc.thumbnailPath}`)
        continue
      }
      resolved.add(doc.id)
      console.info(`[ThumbnailResolver] [${doc.id}] "${doc.title}" is OSS URL, downloading: ${doc.thumbnailPath.substring(0, 80)}`)

      try {
        const localUri = await ThumbnailResolver.downloadToCache(doc.id, doc.thumbnailPath, cacheDir)
        if (localUri) {
          console.info(`[ThumbnailResolver] [${doc.id}] "${doc.title}" cloud thumb downloaded: ${localUri}`)
          doc.thumbnailPath = localUri
          updated = true
        } else {
          console.warn(`[ThumbnailResolver] [${doc.id}] "${doc.title}" cloud thumb download returned empty`)
          doc.thumbnailPath = ''
          updated = true
        }
      } catch (err) {
        console.warn(`[ThumbnailResolver] [${doc.id}] "${doc.title}" cloud thumb failed: ${JSON.stringify(err)}`)
        doc.thumbnailPath = ''
        updated = true
      }
    }

    console.info(`[ThumbnailResolver] resolveCloudThumbnails done, updated=${updated}`)
    return updated
  }

  /**
   * 签名并下载云端缩略图到本地缓存
   */
  private static async downloadToCache(docId: string, ossUrl: string, cacheDir: string): Promise<string> {
    const cachePath = ThumbnailResolver.buildCachePath(docId, cacheDir)

    // 检查本地缓存：文件必须存在且大小合理（> 100 字节）
    const cachedUri = ThumbnailResolver.resolveCachedThumbUri(docId, cacheDir)
    if (cachedUri) {
      console.info(`[ThumbnailResolver] Cache HIT for ${docId}`)
      return cachedUri
    }
    try {
      const stat = fileIo.statSync(cachePath)
      console.warn(`[ThumbnailResolver] Cache INVALID for ${docId}, size=${stat.size}, re-downloading`)
      fileIo.unlinkSync(cachePath)
    } catch {
    }

    // 签名 URL
    const signedUrl = await ossService.getAccessibleUrl(ossUrl)
    console.info(`[ThumbnailResolver] Downloading thumb for ${docId}: ${signedUrl.substring(0, 80)}...`)

    // 下载到本地
    const httpRequest = http.createHttp()
    try {
      const response = await httpRequest.request(signedUrl, {
        method: http.RequestMethod.GET,
        expectDataType: http.HttpDataType.ARRAY_BUFFER,
        connectTimeout: 10000,
        readTimeout: 15000
      })

      const data = response.result as ArrayBuffer
      console.info(`[ThumbnailResolver] Download response for ${docId}: status=${response.responseCode}, dataSize=${data ? data.byteLength : 0}`)

      if (response.responseCode === 200 && data && data.byteLength > 100) {
        // 验证是否为有效图片数据（JPEG: FF D8 FF, PNG: 89 50 4E 47）
        const header = new Uint8Array(data, 0, 4)
        const isJpeg = header[0] === 0xFF && header[1] === 0xD8 && header[2] === 0xFF
        const isPng = header[0] === 0x89 && header[1] === 0x50 && header[2] === 0x4E && header[3] === 0x47
        const isWebp = header[0] === 0x52 && header[1] === 0x49 && header[2] === 0x46 && header[3] === 0x46

        if (!isJpeg && !isPng && !isWebp) {
          console.warn(`[ThumbnailResolver] Download for ${docId} is NOT image data, header=[${header[0]},${header[1]},${header[2]},${header[3]}]`)
          return ''
        }

        const file = fileIo.openSync(cachePath,
          fileIo.OpenMode.CREATE | fileIo.OpenMode.WRITE_ONLY | fileIo.OpenMode.TRUNC)
        fileIo.writeSync(file.fd, data)
        fileIo.closeSync(file)
        console.info(`[ThumbnailResolver] Saved thumb for ${docId}: ${cachePath}, size=${data.byteLength}`)
        return fileUri.getUriFromPath(cachePath)
      } else {
        console.warn(`[ThumbnailResolver] Download failed for ${docId}: status=${response.responseCode}, size=${data ? data.byteLength : 0}`)
      }
    } finally {
      httpRequest.destroy()
    }

    return ''
  }
}
