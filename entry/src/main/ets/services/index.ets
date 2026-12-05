/**
 * 服务层模块
 * 提供业务逻辑和数据访问服务
 */

// 会话管理
export { SessionManager, sessionManager } from './SessionManager'
export type { UserInfo } from './SessionManager'

// 认证与用户
export { AuthService, authService } from './AuthService'
export type { AuthLoginResult } from './AuthService'
export { UserService, userService } from './UserService'

// 文档服务
export { DocumentService, documentService } from './DocumentService'
export type { DocumentStats } from './DocumentService'
export { CloudDocumentService, cloudDocumentService } from './CloudDocumentService'
export type { CloudDocumentDetail, CloudFilePayload } from './CloudDocumentService'
export { DocumentFormatsService, documentFormatsService } from './DocumentFormatsService'
export type { DocumentFormatsData, DocumentFormatsPageInfo, DocumentFormatType, FormatInfo } from './DocumentFormatsService'
export { UploadService, uploadService } from './UploadService'
export type { LocalUploadFile, UploadedFileResult } from './UploadService'

// 分享工具
export { ShareHelper, shareHelper, ShareType } from './ShareHelper'
export type { ShareOptions, ShareResult } from './ShareHelper'

// 云端能力（可插拔）
export { CloudScanService, cloudScanService } from './cloud/CloudScanService'
export { LocalScanProvider } from './cloud/LocalScanProvider'
export type { CloudScanProvider } from './cloud/LocalScanProvider'
export type { ScanEnhanceResult, CloudFunction, TypesetFormat } from './cloud/CloudScanModels'

// OCR 服务
export { CloudOcrService, cloudOcrService, NativeOcrProvider } from './ocr/CloudOcrService'
export type { CloudOcrProvider } from './ocr/CloudOcrService'
export type { OCRResult } from './ocr/CloudOcrModels'

// 文件夹服务
export { FolderService, folderService } from './FolderService'
export type { Folder, FolderDocument } from './FolderService'

// 证件扫描服务
export { IdCardStore, idCardStore } from './IdCardStore'
export { IdCardService, idCardService, CertificateType } from './IdCardService'
export type { IdCardSaveResult } from './IdCardService'

// 证件照服务
export { IdPhotoService, idPhotoService } from './IdPhotoService'

// 功能配额服务
export { featureQuotaService, FeatureKey } from './FeatureQuotaService'
export type { FeatureQuota } from './FeatureQuotaService'
export { featureQuotaManager } from './FeatureQuotaManager'
export { activityPopupService, ActivityPopupItem } from './ActivityPopupService'

// 服务模块将在后续阶段实现:
// - ExportService: 导出服务
// - SyncService: 同步服务
