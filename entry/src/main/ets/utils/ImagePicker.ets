/**
 * 图片选择工具
 * 用于从相册或文件系统导入图片
 */
import { photoAccessHelper } from '@kit.MediaLibraryKit'
import { picker } from '@kit.CoreFileKit'
import { common } from '@kit.AbilityKit'
import { BusinessError } from '@kit.BasicServicesKit'

/**
 * 选择结果
 */
export interface PickResult {
  success: boolean
  uris: string[]
  error?: string
}

/**
 * 图片选择配置
 */
export interface PickConfig {
  /** 最大选择数量 */
  maxSelectNumber: number
  /** 是否只选择图片 */
  imageOnly: boolean
}

/**
 * 默认选择配置
 */
export const DEFAULT_PICK_CONFIG: PickConfig = {
  maxSelectNumber: 20,
  imageOnly: true
}

/**
 * 图片选择器
 */
export class ImagePicker {
  private context: common.UIAbilityContext

  constructor(context: common.UIAbilityContext) {
    this.context = context
  }

  /**
   * 从相册选择图片
   * @param config 选择配置
   * @returns 选择结果
   */
  async pickFromGallery(config: PickConfig = DEFAULT_PICK_CONFIG): Promise<PickResult> {
    try {
      // 创建图片选择选项
      const photoSelectOptions = new photoAccessHelper.PhotoSelectOptions()
      photoSelectOptions.MIMEType = photoAccessHelper.PhotoViewMIMETypes.IMAGE_TYPE
      photoSelectOptions.maxSelectNumber = config.maxSelectNumber

      // 创建图片选择器
      const photoPicker = new photoAccessHelper.PhotoViewPicker()

      // 执行选择
      const result = await photoPicker.select(photoSelectOptions)

      if (result && result.photoUris && result.photoUris.length > 0) {
        return {
          success: true,
          uris: result.photoUris
        }
      } else {
        return {
          success: false,
          uris: [],
          error: '未选择任何图片'
        }
      }
    } catch (error) {
      const err = error as BusinessError
      console.error('ImagePicker', `pickFromGallery error: ${err.code} - ${err.message}`)
      return {
        success: false,
        uris: [],
        error: err.message || '选择图片失败'
      }
    }
  }

  /**
   * 从文件选择器选择图片
   * @param config 选择配置
   * @returns 选择结果
   */
  async pickFromFiles(config: PickConfig = DEFAULT_PICK_CONFIG): Promise<PickResult> {
    return this.pickDocumentsBySuffix(config.imageOnly ? ['.jpg', '.jpeg', '.png', '.gif', '.bmp', '.webp'] : [])
  }

  /**
   * 按后缀选择文件
   */
  async pickDocumentsBySuffix(fileSuffixFilters: string[], maxSelectNumber: number = 20): Promise<PickResult> {
    try {
      // 创建文档选择选项
      const documentSelectOptions = new picker.DocumentSelectOptions()
      documentSelectOptions.maxSelectNumber = maxSelectNumber

      // 设置文件类型过滤
      if (fileSuffixFilters.length > 0) {
        documentSelectOptions.fileSuffixFilters = fileSuffixFilters
      }

      // 创建文档选择器
      const documentPicker = new picker.DocumentViewPicker(this.context)

      // 执行选择
      const result = await documentPicker.select(documentSelectOptions)

      if (result && result.length > 0) {
        return {
          success: true,
          uris: result
        }
      } else {
        return {
          success: false,
          uris: [],
          error: '未选择任何文件'
        }
      }
    } catch (error) {
      const err = error as BusinessError
      console.error('ImagePicker', `pickFromFiles error: ${err.code} - ${err.message}`)
      return {
        success: false,
        uris: [],
        error: err.message || '选择文件失败'
      }
    }
  }

  /**
   * 选择 PDF 文件
   */
  async pickPdf(): Promise<PickResult> {
    return this.pickDocumentsBySuffix(['.pdf'], 1)
  }

  /**
   * 拍照获取图片
   * 注意: 需要配合相机页面使用
   */
  async takePhoto(): Promise<PickResult> {
    // TODO: 可以通过startAbilityForResult启动相机Ability
    // 当前返回空实现,实际使用时应跳转到ScanCameraPage
    return {
      success: false,
      uris: [],
      error: '请使用扫描功能拍照'
    }
  }
}

/**
 * 导入来源
 */
export enum ImportSource {
  /** 相册 */
  GALLERY = 'gallery',
  /** 文件 */
  FILE = 'file',
  /** 相机 */
  CAMERA = 'camera'
}

/**
 * 导入管理器
 */
export class ImportManager {
  private context: common.UIAbilityContext
  private imagePicker: ImagePicker

  constructor(context: common.UIAbilityContext) {
    this.context = context
    this.imagePicker = new ImagePicker(context)
  }

  /**
   * 导入图片
   * @param source 导入来源
   * @param maxCount 最大数量
   * @returns 选择结果
   */
  async importImages(source: ImportSource, maxCount: number = 20): Promise<PickResult> {
    const config: PickConfig = {
      maxSelectNumber: maxCount,
      imageOnly: true
    }

    switch (source) {
      case ImportSource.GALLERY:
        return this.imagePicker.pickFromGallery(config)
      case ImportSource.FILE:
        return this.imagePicker.pickFromFiles(config)
      case ImportSource.CAMERA:
        return this.imagePicker.takePhoto()
      default:
        return {
          success: false,
          uris: [],
          error: '未知的导入来源'
        }
    }
  }

  /**
   * 显示导入选择对话框
   * 返回用户选择的导入来源
   */
  async showImportDialog(): Promise<ImportSource | null> {
    // TODO: 使用AlertDialog显示选择对话框
    // 当前返回相册作为默认选项
    return ImportSource.GALLERY
  }
}
