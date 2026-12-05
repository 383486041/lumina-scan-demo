/**
 * 文件存储帮助类
 * 封装文件读写、路径管理等操作
 */
import { fileIo } from '@kit.CoreFileKit'
import { common } from '@kit.AbilityKit'
import { util } from '@kit.ArkTS'
import { BusinessError } from '@kit.BasicServicesKit'
import { image } from '@kit.ImageKit'
import { photoAccessHelper } from '@kit.MediaLibraryKit'

/**
 * 文件帮助类
 */
export class FileHelper {
  private static context: common.UIAbilityContext | null = null

  /**
   * 初始化
   * @param context 上下文
   */
  static init(context: common.UIAbilityContext): void {
    FileHelper.context = context
  }

  /**
   * 获取应用文件目录
   */
  static getFilesDir(): string {
    if (!FileHelper.context) {
      throw new Error('[FileHelper] Not initialized. Call init() first.')
    }
    return FileHelper.context.filesDir
  }

  /**
   * 获取应用缓存目录
   */
  static getCacheDir(): string {
    if (!FileHelper.context) {
      throw new Error('[FileHelper] Not initialized. Call init() first.')
    }
    return FileHelper.context.cacheDir
  }

  /**
   * 获取临时目录
   */
  static getTempDir(): string {
    if (!FileHelper.context) {
      throw new Error('[FileHelper] Not initialized. Call init() first.')
    }
    return FileHelper.context.tempDir
  }

  /**
   * 获取文档存储目录
   */
  static getDocumentsDir(): string {
    return `${FileHelper.getFilesDir()}/documents`
  }

  /**
   * 获取缩略图存储目录
   */
  static getThumbnailsDir(): string {
    return `${FileHelper.getFilesDir()}/thumbnails`
  }

  /**
   * 获取导出目录
   */
  static getExportDir(): string {
    return `${FileHelper.getFilesDir()}/export`
  }

  /**
   * 确保目录存在
   * @param dirPath 目录路径
   */
  static async ensureDir(dirPath: string): Promise<void> {
    try {
      const isExist = fileIo.accessSync(dirPath)
      if (!isExist) {
        fileIo.mkdirSync(dirPath, true)
      }
    } catch (err) {
      // 目录不存在，创建它
      fileIo.mkdirSync(dirPath, true)
    }
  }

  /**
   * 初始化应用目录结构
   */
  static async initAppDirectories(): Promise<void> {
    await FileHelper.ensureDir(FileHelper.getDocumentsDir())
    await FileHelper.ensureDir(FileHelper.getThumbnailsDir())
    await FileHelper.ensureDir(FileHelper.getExportDir())
    console.info('[FileHelper] App directories initialized')
  }

  /**
   * 生成唯一文件名
   * @param extension 文件扩展名
   */
  static generateFileName(extension: string = 'jpg'): string {
    const timestamp = Date.now()
    const random = Math.random().toString(36).substring(2, 8)
    return `${timestamp}_${random}.${extension}`
  }

  /**
   * 读取文件为 ArrayBuffer
   * @param filePath 文件路径
   */
  static async readFile(filePath: string): Promise<ArrayBuffer> {
    const file = fileIo.openSync(filePath, fileIo.OpenMode.READ_ONLY)
    try {
      const stat = fileIo.statSync(filePath)
      const buffer = new ArrayBuffer(stat.size)
      fileIo.readSync(file.fd, buffer)
      return buffer
    } finally {
      fileIo.closeSync(file)
    }
  }

  /**
   * 写入文件
   * @param filePath 文件路径
   * @param data 数据
   */
  static async writeFile(filePath: string, data: ArrayBuffer | string): Promise<void> {
    const file = fileIo.openSync(filePath, fileIo.OpenMode.CREATE | fileIo.OpenMode.WRITE_ONLY | fileIo.OpenMode.TRUNC)
    try {
      if (typeof data === 'string') {
        const encoder = new util.TextEncoder()
        const buffer = encoder.encodeInto(data)
        fileIo.writeSync(file.fd, buffer.buffer)
      } else {
        fileIo.writeSync(file.fd, data)
      }
    } finally {
      fileIo.closeSync(file)
    }
  }

  /**
   * 复制文件
   * @param srcPath 源路径
   * @param destPath 目标路径
   */
  static async copyFile(srcPath: string, destPath: string): Promise<void> {
    try {
      const srcFile = fileIo.openSync(srcPath, fileIo.OpenMode.READ_ONLY)
      try {
        const destFile = fileIo.openSync(destPath, fileIo.OpenMode.CREATE | fileIo.OpenMode.WRITE_ONLY | fileIo.OpenMode.TRUNC)
        try {
          const stat = fileIo.statSync(srcFile.fd)
          const buffer = new ArrayBuffer(stat.size)
          fileIo.readSync(srcFile.fd, buffer)
          fileIo.writeSync(destFile.fd, buffer)
        } finally {
          fileIo.closeSync(destFile)
        }
      } finally {
        fileIo.closeSync(srcFile)
      }
    } catch (err) {
      const error = err as BusinessError
      console.error(`[FileHelper] copyFile failed: src=${srcPath}, dest=${destPath}, code=${error.code}, message=${error.message}`)
      throw new Error(`复制文件失败: ${error.code} ${error.message || ''}`.trim())
    }
  }

  /**
   * 移动文件
   * @param srcPath 源路径
   * @param destPath 目标路径
   */
  static async moveFile(srcPath: string, destPath: string): Promise<void> {
    fileIo.moveFileSync(srcPath, destPath)
  }

  /**
   * 删除文件
   * @param filePath 文件路径
   */
  static async deleteFile(filePath: string): Promise<void> {
    try {
      fileIo.unlinkSync(filePath)
    } catch (err) {
      console.warn(`[FileHelper] Delete file failed: ${filePath}`)
    }
  }

  /**
   * 删除目录（递归）
   * @param dirPath 目录路径
   */
  static async deleteDir(dirPath: string): Promise<void> {
    try {
      fileIo.rmdirSync(dirPath)
    } catch (err) {
      console.warn(`[FileHelper] Delete directory failed: ${dirPath}`)
    }
  }

  /**
   * 检查文件是否存在
   * @param filePath 文件路径
   */
  static exists(filePath: string): boolean {
    try {
      fileIo.accessSync(filePath)
      return true
    } catch (err) {
      return false
    }
  }

  /**
   * 获取文件大小
   * @param filePath 文件路径
   */
  static getFileSize(filePath: string): number {
    try {
      const stat = fileIo.statSync(filePath)
      return stat.size
    } catch (err) {
      return 0
    }
  }

  /**
   * 获取文件扩展名
   * @param filePath 文件路径
   */
  static getExtension(filePath: string): string {
    const lastDot = filePath.lastIndexOf('.')
    if (lastDot === -1) {
      return ''
    }
    return filePath.substring(lastDot + 1).toLowerCase()
  }

  /**
   * 获取文件名（不含扩展名）
   * @param filePath 文件路径
   */
  static getFileName(filePath: string): string {
    const lastSlash = filePath.lastIndexOf('/')
    const name = lastSlash === -1 ? filePath : filePath.substring(lastSlash + 1)
    const lastDot = name.lastIndexOf('.')
    return lastDot === -1 ? name : name.substring(0, lastDot)
  }

  /**
   * 列出目录中的文件
   * @param dirPath 目录路径
   */
  static listFiles(dirPath: string): string[] {
    try {
      return fileIo.listFileSync(dirPath)
    } catch (err) {
      return []
    }
  }

  /**
   * 获取总缓存大小（包括缓存、临时、文档和缩略图目录）
   */
  static getCacheSize(): number {
    let totalSize = 0
    try {
      totalSize += FileHelper.getDirSize(FileHelper.getCacheDir())
      totalSize += FileHelper.getDirSize(FileHelper.getTempDir())
      // 注意：这里是否包含 documents 取决于业务定义，通常“清理缓存”不应删除用户文档副本，但安卓端逻辑包含了它。
      // 我们遵循安卓逻辑
      totalSize += FileHelper.getDirSize(FileHelper.getDocumentsDir())
      totalSize += FileHelper.getDirSize(FileHelper.getThumbnailsDir())
    } catch (err) {
      console.error(`[FileHelper] Get cache size failed: ${JSON.stringify(err)}`)
    }
    return totalSize
  }

  /**
   * 递归获取目录大小
   * @param dirPath 目录路径
   */
  private static getDirSize(dirPath: string): number {
    let size = 0
    try {
      if (!FileHelper.exists(dirPath)) return 0
      const files = fileIo.listFileSync(dirPath)
      for (const file of files) {
        const fullPath = `${dirPath}/${file}`
        const stat = fileIo.statSync(fullPath)
        if (stat.isDirectory()) {
          size += FileHelper.getDirSize(fullPath)
        } else {
          size += stat.size
        }
      }
    } catch (err) {
      // 忽略单个文件访问错误
    }
    return size
  }

  /**
   * 清理多项缓存目录
   */
  static async clearCache(): Promise<void> {
    try {
      await FileHelper.clearDirContents(FileHelper.getCacheDir())
      await FileHelper.clearDirContents(FileHelper.getTempDir())
      await FileHelper.clearDirContents(FileHelper.getDocumentsDir())
      await FileHelper.clearDirContents(FileHelper.getThumbnailsDir())
      console.info('[FileHelper] All caches cleared')
    } catch (err) {
      console.error(`[FileHelper] Clear cache failed: ${JSON.stringify(err)}`)
    }
  }

  /**
   * 清空目录内容（递归删除子项但保留根目录）
   * @param dirPath 目录路径
   */
  private static async clearDirContents(dirPath: string): Promise<void> {
    try {
      if (!FileHelper.exists(dirPath)) return
      const files = fileIo.listFileSync(dirPath)
      for (const file of files) {
        const fullPath = `${dirPath}/${file}`
        const stat = fileIo.statSync(fullPath)
        if (stat.isDirectory()) {
          // 深度优先删除
          const subFiles = fileIo.listFileSync(fullPath)
          if (subFiles.length > 0) {
            await FileHelper.clearDirContents(fullPath)
          }
          fileIo.rmdirSync(fullPath)
        } else {
          fileIo.unlinkSync(fullPath)
        }
      }
    } catch (err) {
      console.warn(`[FileHelper] Clear dir failed: ${dirPath}, ${JSON.stringify(err)}`)
    }
  }

  /**
   * 格式化文件大小
   * @param bytes 字节数
   */
  static formatSize(bytes: number): string {
    if (bytes < 1024) {
      return `${bytes} B`
    } else if (bytes < 1024 * 1024) {
      return `${(bytes / 1024).toFixed(1)} KB`
    } else if (bytes < 1024 * 1024 * 1024) {
      return `${(bytes / (1024 * 1024)).toFixed(1)} MB`
    } else {
      return `${(bytes / (1024 * 1024 * 1024)).toFixed(2)} GB`
    }
  }

  /**
   * 保存到系统相册
   * @param filePath 源文件路径
   */
  static async saveToGallery(filePath: string): Promise<void> {
    if (!FileHelper.context) {
      return
    }
    try {
      const helper = photoAccessHelper.getPhotoAccessHelper(FileHelper.context)
      const uri = await helper.createAsset(photoAccessHelper.PhotoType.IMAGE, 'jpg')
      
      const srcFile = fileIo.openSync(filePath, fileIo.OpenMode.READ_ONLY)
      const destFile = fileIo.openSync(uri, fileIo.OpenMode.WRITE_ONLY)
      
      const stat = fileIo.statSync(srcFile.fd)
      const buffer = new ArrayBuffer(stat.size)
      fileIo.readSync(srcFile.fd, buffer)
      fileIo.writeSync(destFile.fd, buffer)
      
      fileIo.closeSync(srcFile)
      fileIo.closeSync(destFile)
    } catch (err) {
      const error = err as BusinessError
      console.error(`[FileHelper] saveToGallery failed: code=${error.code}, message=${error.message}`)
      throw new Error(`保存到相册失败: ${error.message}`)
    }
  }
}
