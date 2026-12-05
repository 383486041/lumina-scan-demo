/**
 * 分享工具类
 * 使用 HarmonyOS Share Kit 系统分享面板
 */
import { common } from '@kit.AbilityKit'
import { fileUri } from '@kit.CoreFileKit'
import { uniformTypeDescriptor as utd } from '@kit.ArkData'
import { systemShare } from '@kit.ShareKit'
import { BusinessError } from '@kit.BasicServicesKit'

/**
 * 分享类型
 */
export enum ShareType {
  IMAGE = 'image',       // 图片
  PDF = 'pdf',           // PDF文档
  FILE = 'file',         // 通用文件
  TEXT = 'text'          // 文本
}

/**
 * 分享选项
 */
export interface ShareOptions {
  type: ShareType
  title?: string         // 分享标题
  description?: string   // 分享描述
}

/**
 * 分享结果
 */
export interface ShareResult {
  success: boolean
  message?: string
}

export class ShareHelper {
  private static instance: ShareHelper
  private context: common.UIAbilityContext | null = null

  private constructor() {}

  static getInstance(): ShareHelper {
    if (!ShareHelper.instance) {
      ShareHelper.instance = new ShareHelper()
    }
    return ShareHelper.instance
  }

  /**
   * 初始化 (在 UIAbility 中调用)
   */
  init(context: common.UIAbilityContext): void {
    this.context = context
  }

  /**
   * 分享单个文件
   */
  async shareFile(filePath: string, options: ShareOptions): Promise<ShareResult> {
    if (!this.context) {
      return { success: false, message: '上下文未初始化' }
    }

    try {
      const uri = fileUri.getUriFromPath(filePath)
      const utdType = this.resolveUtdType(options.type, filePath)

      const shareData = new systemShare.SharedData({
        utd: utdType,
        uri: uri,
      })

      const controller = new systemShare.ShareController(shareData)
      const controllerOptions: systemShare.ShareControllerOptions = {
        previewMode: systemShare.SharePreviewMode.DEFAULT
      }
      await controller.show(this.context, controllerOptions)

      return { success: true }
    } catch (err) {
      const error = err as BusinessError
      console.error(`[ShareHelper] shareFile failed: ${error.code} - ${error.message}`)
      return { success: false, message: error.message }
    }
  }

  /**
   * 分享多个文件
   */
  async shareFiles(filePaths: string[], options: ShareOptions): Promise<ShareResult> {
    if (!this.context) {
      return { success: false, message: '上下文未初始化' }
    }

    if (filePaths.length === 0) {
      return { success: false, message: '没有要分享的文件' }
    }

    try {
      const firstUri = fileUri.getUriFromPath(filePaths[0])
      const firstUtdType = this.resolveUtdType(options.type, filePaths[0])
      const shareData = new systemShare.SharedData({
        utd: firstUtdType,
        uri: firstUri,
      })

      for (let i = 1; i < filePaths.length; i++) {
        shareData.addRecord({
          utd: this.resolveUtdType(options.type, filePaths[i]),
          uri: fileUri.getUriFromPath(filePaths[i]),
        })
      }

      const controller = new systemShare.ShareController(shareData)
      const controllerOptions: systemShare.ShareControllerOptions = {
        selectionMode: systemShare.SelectionMode.BATCH,
        previewMode: systemShare.SharePreviewMode.DEFAULT
      }
      await controller.show(this.context, controllerOptions)

      return { success: true }
    } catch (err) {
      const error = err as BusinessError
      console.error(`[ShareHelper] shareFiles failed: ${error.code} - ${error.message}`)
      return { success: false, message: error.message }
    }
  }

  /**
   * 分享文本
   */
  async shareText(text: string, title?: string): Promise<ShareResult> {
    if (!this.context) {
      return { success: false, message: '上下文未初始化' }
    }

    try {
      const shareData = new systemShare.SharedData({
        utd: utd.UniformDataType.PLAIN_TEXT,
        content: text,
      })

      const controller = new systemShare.ShareController(shareData)
      const controllerOptions: systemShare.ShareControllerOptions = {
        previewMode: systemShare.SharePreviewMode.DEFAULT
      }
      await controller.show(this.context, controllerOptions)

      return { success: true }
    } catch (err) {
      const error = err as BusinessError
      console.error(`[ShareHelper] shareText failed: ${error.code} - ${error.message}`)
      return { success: false, message: error.message }
    }
  }

  /**
   * 分享图片
   */
  async shareImage(imagePath: string, title?: string): Promise<ShareResult> {
    return this.shareFile(imagePath, {
      type: ShareType.IMAGE,
      title: title
    })
  }

  /**
   * 分享PDF
   */
  async sharePdf(pdfPath: string, title?: string): Promise<ShareResult> {
    return this.shareFile(pdfPath, {
      type: ShareType.PDF,
      title: title
    })
  }

  /**
   * 检查是否可以分享
   */
  canShare(): boolean {
    return this.context !== null
  }

  /**
   * 根据 ShareType 和文件扩展名解析 UTD 类型
   */
  private resolveUtdType(type: ShareType, filePath: string): string {
    // FILE 类型根据文件扩展名自动检测
    if (type === ShareType.FILE && filePath) {
      const dotIndex = filePath.lastIndexOf('.')
      if (dotIndex >= 0) {
        const ext = filePath.substring(dotIndex).toLowerCase()
        try {
          const detected = utd.getUniformDataTypeByFilenameExtension(ext)
          if (detected) {
            return detected
          }
        } catch {
          // Fall through to type-based mapping
        }
      }
    }

    switch (type) {
      case ShareType.IMAGE:
        return utd.UniformDataType.IMAGE
      case ShareType.PDF:
        return utd.UniformDataType.PDF
      case ShareType.TEXT:
        return utd.UniformDataType.PLAIN_TEXT
      case ShareType.FILE:
      default:
        return utd.UniformDataType.FILE
    }
  }
}

// 导出单例
export const shareHelper = ShareHelper.getInstance()
