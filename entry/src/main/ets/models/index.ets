/**
 * 数据模型模块
 * 定义应用的核心数据结构
 */

// ===== 文档相关 =====

/**
 * 文档类型枚举
 */
export enum DocType {
  /** 图片文档 */
  IMAGE = 'image',
  /** PDF 文档 */
  PDF = 'pdf',
  /** Word 文档 */
  WORD = 'word',
  /** Excel 文档 */
  EXCEL = 'excel',
  /** 文本文档 */
  TEXT = 'text',
  /** 身份证 */
  CERTIFICATE_ID = 'certificate_id',
  /** 银行卡 */
  CERTIFICATE_BANK = 'certificate_bank',
  /** 户口本 */
  CERTIFICATE_HOUSEHOLD = 'certificate_household',
  /** 通用证件 */
  CERTIFICATE_GENERAL = 'certificate_general',
  /** 去水印结果 */
  WATERMARK = 'watermark',
  /** 试卷擦除 */
  EXAM_ERASE = 'exam_erase',
  /** 拍PPT */
  SCAN_PPT = 'scan_ppt',
  /** 拍白板 */
  SCAN_WHITEBOARD = 'scan_whiteboard',
  /** 拍手写板 */
  SCAN_HANDWRITING = 'scan_handwriting',
  /** 证件照 */
  ID_PHOTO = 'id_photo'
}

/**
 * 是否为证件文档类型
 */
export function isCertificateDocType(docType: DocType | string | undefined | null): boolean {
  switch (docType) {
    case DocType.CERTIFICATE_ID:
    case DocType.CERTIFICATE_BANK:
    case DocType.CERTIFICATE_HOUSEHOLD:
    case DocType.CERTIFICATE_GENERAL:
      return true
    default:
      return false
  }
}

/**
 * 获取文档类型对应的默认标题，用于修复历史乱码标题和兜底展示。
 */
export function getDefaultDocumentTitle(docType: DocType | string | undefined | null): string {
  switch (docType) {
    case DocType.WATERMARK:
    case 'watermark_removal':
      return '去水印'
    case DocType.EXAM_ERASE:
    case 'handwriting_removal':
      return '试卷擦除'
    case DocType.SCAN_PPT:
      return 'PPT'
    case DocType.SCAN_WHITEBOARD:
      return '白板'
    case DocType.SCAN_HANDWRITING:
      return '手写板'
    case DocType.ID_PHOTO:
      return '证件照'
    default:
      return '未命名文档'
  }
}

/**
 * 修复历史数据中已经落库的连续问号标题。
 */
export function normalizeDocumentTitle(title: string, docType: DocType | string | undefined | null): string {
  const trimmed = title.trim()
  if (trimmed.length === 0) {
    return getDefaultDocumentTitle(docType)
  }
  if (!isQuestionMarkTitle(trimmed)) {
    return trimmed
  }

  const suffix = extractNumericSuffix(trimmed)
  const baseTitle = getDefaultDocumentTitle(docType)
  return suffix.length > 0 ? `${baseTitle}_${suffix}` : baseTitle
}

function isQuestionMarkTitle(title: string): boolean {
  let hasQuestionMark = false
  for (let index = 0; index < title.length; index++) {
    const char = title.charAt(index)
    if (char === '?') {
      hasQuestionMark = true
      continue
    }
    if (char === '_' || char === '-' || char === ' ') {
      continue
    }
    if (char >= '0' && char <= '9') {
      continue
    }
    return false
  }
  return hasQuestionMark
}

function extractNumericSuffix(title: string): string {
  const splitIndex = title.lastIndexOf('_')
  if (splitIndex < 0 || splitIndex >= title.length - 1) {
    return ''
  }

  const suffix = title.substring(splitIndex + 1)
  for (let index = 0; index < suffix.length; index++) {
    const char = suffix.charAt(index)
    if (char < '0' || char > '9') {
      return ''
    }
  }
  return suffix
}

/**
 * 同步状态枚举
 */
export enum SyncStatus {
  /** 待同步 */
  PENDING = 'pending',
  /** 同步中 */
  SYNCING = 'syncing',
  /** 已同步 */
  SYNCED = 'synced',
  /** 同步失败 */
  FAILED = 'failed'
}

/**
 * 文档来源枚举
 */
export enum DocumentSource {
  /** 本地文档 */
  LOCAL = 'local',
  /** 云端文档 */
  CLOUD = 'cloud'
}

/**
 * 滤镜模式枚举
 */
export enum FilterMode {
  /** 原始 */
  NONE = 'NONE',
  /** 自动增强 */
  AUTO = 'AUTO',
  /** 黑白 */
  BW = 'BW',
  /** 彩色增强 */
  COLOR = 'COLOR',
  /** 照片模式 */
  PHOTO = 'PHOTO',
  /** 锐化 */
  SHARPEN = 'SHARPEN'
}

/**
 * 图片编辑页撤销/重做快照
 */
export interface EditorSnapshot {
  previewLocalPath: string
  rotation: number
  brightness: number
  filterMode: FilterMode
}

/**
 * 图片编辑页保存回传结果
 */
export interface ImageEditorResult {
  documentId: string
  pageId: string
  pageIndex: number
  editedLocalPath: string
  editedDisplayPath: string
  cloudPageId?: number
  savedAt: number
}

/**
 * 文档模型
 */
export interface DocumentModel {
  id: string
  title: string
  folderId?: string
  createdAt: number
  updatedAt: number
  pageCount: number
  fileSize: number
  thumbnailPath?: string
  docType: DocType
  ocrContent?: string
  isFavorite: boolean
  isDeleted: boolean
  deletedAt?: number
  syncStatus: SyncStatus
  cloudId?: number
  cloudUpdatedAt?: number
  isSynced: boolean
  isDirty: boolean
  syncError?: string
  syncRetryCount: number
  source: DocumentSource
  remoteId?: number
  fileUrl?: string
  coverUrl?: string
  previewUrl?: string
  fileFormat?: string
  idPhotoId?: number
}

/**
 * 页面模型
 */
export interface PageModel {
  id: string
  documentId: string
  imagePath: string
  thumbPath?: string
  order: number
  filterMode: FilterMode
  polygon?: string
  cloudId?: number
  ossUrl?: string
  ossThumbnailUrl?: string
  isDownloaded: boolean
  syncStatus: SyncStatus
  isDirty: boolean
  cloudUpdatedAt?: number
  width?: number
  height?: number
  fileSize?: number
  mimeType?: string
  originalUrl?: string
  processedUrl?: string
}

/**
 * 文件夹模型
 */
export interface FolderModel {
  id: string
  name: string
  parentId?: string
  createdAt: number
  updatedAt: number
  color?: string
  isSystemFolder: boolean
  isSynced: boolean
  cloudUpdatedAt?: number
}

/**
 * 文字提取模型
 */
export interface TextExtractModel {
  id: string
  title: string
  imagePath: string
  thumbPath?: string
  ocrContent: string
  createdAt: number
  updatedAt: number
}

/**
 * 证件模型
 */
export interface IdCardModel {
  id: string
  title: string
  imagePaths: string
  thumbPaths?: string
  pageCount: number
  fileSize: number
  createdAt: number
  updatedAt: number
  cardType: string
  remoteId?: number
  syncStatus: SyncStatus
}

/**
 * 用户模型
 */
export interface UserModel {
  id: string
  phone?: string
  nickname?: string
  avatarUrl?: string
  isVip: boolean
  vipExpireTime?: number
  createdAt: number
  updatedAt: number
}

/**
 * 同步队列模型
 */
export interface SyncQueueModel {
  id: string
  entityType: string
  entityId: string
  action: string
  priority: number
  retryCount: number
  maxRetries: number
  createdAt: number
  scheduledAt?: number
  lastError?: string
  status: SyncStatus
}

// ===== 反馈相关 =====

/**
 * 反馈类型
 */
export interface FeedbackType {
  value: string
  label: string
  description?: string
}

/**
 * 提交反馈请求
 */
export interface FeedbackSubmitRequest {
  feedbackType: string
  title: string
  feedbackContent: string
  pictureUrls?: string[]
  contactInfo?: string
}

/**
 * 反馈简略项 (用于列表)
 */
export interface FeedbackListItem {
  id: number
  feedbackType: string
  title: string
  status: string
  createdAt?: string
}

/**
 * 反馈详情
 */
export interface FeedbackDetail {
  id: number
  feedbackType: string
  title: string
  feedbackContent: string
  pictureUrls: string[]
  status: string
  reply?: string
  createdAt?: string
}

// ===== 证件照相关 =====

/**
 * 证件照规格
 */
export interface IdPhotoSpec {
  id: number
  name: string
  category: string
  widthMm: number
  heightMm: number
  widthPx: number
  heightPx: number
  dpi: number
  backgroundColor: string
  requirements: string
  isHot: boolean
  sortOrder: number
  thumbnailUrl?: string
}

/**
 * 化妆参数
 */
export interface MakeupParams {
  type: string
  lipstick: number
  blush: number
  eyeshadow?: number
  eyebrow?: number
  contour?: number
  lipstickType?: string
  blushType?: string
  eyeshadowType?: string
  eyebrowType?: string
  contourType?: string
}

/**
 * 美颜参数
 */
export interface BeautyParams {
  smoothing: number
  whitening: number
  acneRemoval: number
  darkCircle: number
  sharpening: number
  makeup: MakeupParams
}

/**
 * 导出URLs
 */
export interface IdPhotoExportUrls {
  standard: string
  hd: string
  fourK: string
  layout: string
}

/**
 * 导出尺寸
 */
export interface IdPhotoExportSize {
  width: number
  height: number
  kb: number
}

/**
 * 单次导出结果
 */
export interface IdPhotoExportResult {
  exportUrl: string
  quality: string
  size: IdPhotoExportSize | null
}

/**
 * 证件照主体
 */
export interface IdPhoto {
  id: number
  userId: number
  specId: number
  title: string
  originalUrl: string
  processedUrl: string
  mattingUrl: string
  backgroundColor: string
  beautyParams: BeautyParams
  clothesId: number
  clothesUrl: string
  exportUrls: IdPhotoExportUrls
  currentStep: string
  status: number
  createdAt: string
  updatedAt: string
}

/**
 * 换装模板位置配置
 */
export interface ClothesPositionConfig {
  clothesWidthRatio: number
  clothesOffsetY: number
}

/**
 * 换装模板
 */
export interface IdPhotoClothes {
  id: number
  name: string
  category: string
  templateUrl: string
  thumbnailUrl: string
  maskUrl: string
  positionConfig: ClothesPositionConfig
  isVip: boolean
  sortOrder: number
  useCount: number
}

/**
 * 美颜预设
 */
export interface BeautyPreset {
  id: number
  name: string
  thumbnailUrl: string | Resource
  params: BeautyParams
}

/**
 * 导出全部结果
 */
export interface IdPhotoExportAllResult {
  standardExport: string
  hdExport: string
  layout: string
  spec: IdPhotoSpec | null
}

/**
 * 排版结果
 */
export interface IdPhotoLayoutResult {
  layoutUrl: string
  copies: number
}

/**
 * 证件照列表项（用于证件夹）
 */
export interface IdPhotoListItem {
  id: number
  title: string
  specId: number
  specName: string
  category: string
  processedUrl: string
  backgroundColor: string
  widthPx: number
  heightPx: number
  currentStep: string
  status: number
  createdAt: string
}

/**
 * 创建默认美颜参数
 */
export function createDefaultBeautyParams(): BeautyParams {
  return {
    smoothing: 0,
    whitening: 0,
    acneRemoval: 0,
    darkCircle: 0,
    sharpening: 0,
    makeup: { type: '', lipstick: 0, blush: 0 }
  }
}

/**
 * 创建默认导出URLs
 */
export function createDefaultExportUrls(): IdPhotoExportUrls {
  return { standard: '', hd: '', fourK: '', layout: '' }
}

// ===== Banner 相关 =====

/**
 * Banner 项目
 */
export interface BannerItem {
  id: number
  title: string
  imageUrl: string
  linkType: string
  linkValue: string
  position: string
}

// ===== 工具函数 =====

/**
 * 生成唯一ID
 */
export function generateId(): string {
  const timestamp = Date.now().toString(36)
  const random = Math.random().toString(36).substring(2, 10)
  return `${timestamp}${random}`
}

/**
 * 创建新文档
 */
export function createDocument(title: string, docType: DocType = DocType.IMAGE): DocumentModel {
  const now = Date.now()
  return {
    id: generateId(),
    title: normalizeDocumentTitle(title, docType),
    createdAt: now,
    updatedAt: now,
    pageCount: 0,
    fileSize: 0,
    docType: docType,
    isFavorite: false,
    isDeleted: false,
    syncStatus: SyncStatus.PENDING,
    isSynced: false,
    isDirty: true,
    syncRetryCount: 0,
    source: DocumentSource.LOCAL
  }
}

/**
 * 创建新页面
 */
export function createPage(documentId: string, imagePath: string, order: number): PageModel {
  return {
    id: generateId(),
    documentId: documentId,
    imagePath: imagePath,
    order: order,
    filterMode: FilterMode.NONE,
    isDownloaded: true,
    syncStatus: SyncStatus.PENDING,
    isDirty: true
  }
}

/**
 * 创建新文件夹
 */
export function createFolder(name: string, parentId?: string): FolderModel {
  const now = Date.now()
  return {
    id: generateId(),
    name: name,
    parentId: parentId,
    createdAt: now,
    updatedAt: now,
    isSystemFolder: false,
    isSynced: false
  }
}
