/**
 * 路由路径常量定义
 * 所有页面路径在此统一管理
 */
export class RouterPath {
  // ===== 主框架页面 =====
  /** 启动页 */
  static readonly BRAND: string = 'pages/BrandPage'
  /** 主页面 */
  static readonly MAIN: string = 'pages/MainPage'
  /** 首页 */
  static readonly INDEX: string = 'pages/Index'

  // ===== 扫描相关 =====
  /** 扫描相机页面 */
  static readonly SCAN_CAMERA: string = 'features/scan/ScanCameraPage'
  /** 相机边缘检测测试页 */
  static readonly EDGE_CAMERA_TEST: string = 'features/scan/EdgeCameraTestPage'
  /** 扫描编辑页面 */
  static readonly SCAN_EDITOR: string = 'features/scan/ScanEditorPage'
  /** 去水印结果页面 */
  static readonly WATERMARK_RESULT: string = 'features/scan/WatermarkResultPage'
  // ===== 文档相关 =====
  /** 文档列表 */
  static readonly DOCUMENT_MANAGEMENT: string = 'features/document/DocumentManagementPage'
  /** 文档详情 */
  static readonly DOCUMENT_DETAIL: string = 'features/document/DocumentDetailPage'
  /** 文档搜索 */
  static readonly DOCUMENT_SEARCH: string = 'features/document/DocumentSearchPage'
  /** 页面管理 */
  static readonly PAGE_MANAGEMENT: string = 'features/document/PageManagementPage'
  /** 文档导出 */
  static readonly DOCUMENT_EXPORT: string = 'features/export/DocumentExportPage'
  /** 文档转换 */
  static readonly DOCUMENT_CONVERT: string = 'features/document/DocumentConvertPage'
  /** PDF 编辑 */
  static readonly PDF_EDITOR: string = 'features/document/PdfEditPage'
  /** PDF 签名首页 */
  static readonly PDF_SIGNATURE_HOME: string = 'features/document/PdfSignatureHomePage'
  static readonly PDF_SIGNATURE_SCAN: string = 'features/document/PdfSignatureScanPage'
  static readonly PDF_SIGNATURE_CROP: string = 'features/document/PdfSignatureCropPage'
  /** 合并长图预览 */
  static readonly LONG_IMAGE_PREVIEW: string = 'features/document/LongImagePreviewPage'
  /** Word 编辑器 */
  static readonly WORD_EDITOR: string = 'features/word/WordEditorPage'

  // ===== 文件夹相关 =====
  /** 文件夹列表 */
  static readonly FOLDER_LIST: string = 'features/folder/FolderListPage'
  /** 文件夹详情 */
  static readonly FOLDER_DETAIL: string = 'features/folder/FolderDetailPage'

  // ===== 编辑相关 =====
  /** 图片编辑 */
  static readonly IMAGE_EDITOR: string = 'features/editor/ImageEditorPage'
  /** 全屏预览 */
  static readonly FULL_PREVIEW: string = 'features/editor/FullPreviewPage'

  // ===== OCR相关 =====
  /** 文字提取 */
  static readonly TEXT_EXTRACT: string = 'features/ocr/TextExtractPage'
  /** 文字选择 */
  static readonly TEXT_SELECTION: string = 'features/ocr/TextSelectionPage'

  // ===== 证件相关 =====
  /** 证件预览 */
  static readonly ID_CARD_PREVIEW: string = 'features/idcard/IdCardPreviewPage'

  // ===== 证件照相关 =====
  /** 证件照首页 */
  static readonly ID_PHOTO_HOME: string = 'pages/id_photo/IdPhotoHome'
  /** 证件照编辑 */
  static readonly ID_PHOTO_EDIT: string = 'pages/id_photo/IdPhotoEdit'
  /** 证件照导出 */
  static readonly ID_PHOTO_EXPORT: string = 'pages/id_photo/IdPhotoExport'
  /** 证件照效果选择 */
  static readonly ID_PHOTO_CLOTHES_SELECT: string = 'pages/id_photo/IdPhotoClothesSelect'
  /** 证件夹 */
  static readonly ID_PHOTO_GALLERY: string = 'pages/id_photo/IdPhotoGallery'
  /** 证件照压缩（改文件大小） */
  static readonly ID_PHOTO_COMPRESS: string = 'pages/id_photo/IdPhotoCompress'
  /** 证件照压缩结果 */
  static readonly ID_PHOTO_COMPRESS_RESULT: string = 'pages/id_photo/IdPhotoCompressResult'

  // ===== 用户相关 =====
  /** 登录入口（优先一键登录，自动降级到短信登录） */
  static readonly LOGIN: string = 'features/auth/OneClickLoginPage'
  /** 短信验证码登录页面 */
  static readonly SMS_LOGIN: string = 'features/auth/LoginPage'
  /** 编辑头像 */
  static readonly EDIT_AVATAR: string = 'features/profile/EditAvatarPage'
  /** 编辑昵称 */
  static readonly EDIT_NICKNAME: string = 'features/profile/EditNicknamePage'
  /** 账户安全 */
  static readonly ACCOUNT_SECURITY: string = 'features/profile/AccountSecurityPage'
  /** 换绑手机 */
  static readonly CHANGE_PHONE: string = 'features/profile/ChangePhonePage'
  /** 设备管理 */
  static readonly DEVICE_MANAGE: string = 'features/profile/DeviceManagePage'
  /** 权限管理 */
  static readonly PERMISSION_MANAGE: string = 'features/profile/PermissionManagePage'

  // ===== 设置相关 =====
  /** 关于页面 */
  static readonly ABOUT: string = 'features/settings/AboutPage'
  /** 意见反馈 */
  static readonly FEEDBACK: string = 'features/settings/FeedbackPage'
  /** 反馈历史 */
  static readonly FEEDBACK_HISTORY: string = 'features/settings/FeedbackHistoryPage'
  /** 反馈详情 */
  static readonly FEEDBACK_DETAIL: string = 'features/settings/FeedbackDetailPage'
  /** 隐私设置 */
  static readonly PRIVACY_SETTINGS: string = 'features/settings/PrivacySettingsPage'
  /** 账户注销 */
  static readonly DELETE_ACCOUNT: string = 'features/settings/DeleteAccountPage'

  // ===== 会员相关 =====
  /** 会员中心 */
  static readonly MEMBER_CENTER: string = 'features/vip/MemberCenterPage'
  /** VIP订阅 */
  static readonly VIP_SUBSCRIBE: string = 'features/vip/VipSubscribePage'
  /** 购买记录 */
  static readonly ORDER_HISTORY: string = 'features/vip/OrderHistoryPage'

  // ===== 云存储相关 =====
  /** 云存储 */
  static readonly CLOUD_STORAGE: string = 'features/cloud/CloudStoragePage'

  // ===== Web相关 =====
  /** 网页浏览器 */
  static readonly WEB_BROWSER: string = 'features/web/WebBrowserPage'
  /** 文档导出页面 */
  static readonly EXPORT: string = 'features/export/DocumentExportPage'
}
