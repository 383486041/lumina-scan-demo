/**
 * 应用全局常量定义
 */
import BuildProfile from 'BuildProfile'

// 构建模式（用中间变量避免 release 构建时字面量类型比较报错）
const buildModeName: string = BuildProfile.BUILD_MODE_NAME
export const IS_DEBUG: boolean = buildModeName === 'debug'

// API 基础地址（根据构建模式自动切换）打正式包时别忘了更换环境
// https://api.example.com/dev-api/v1/为测试，
// https://api.example.com/api/v1/为正式环境
export const API_BASE_URL: string = 'https://api.example.com/api/v1/'

// H5 页面地址
export const H5_BASE_URL: string = 'https://example.com/prod-scanner/'
export const H5_BASE_URL_TEST: string = 'https://example.com/pre-scanner/'

// 应用配置
export const APP_NAME: string = '光影扫描'
export const APP_VERSION: string = '1.0.0'

// 存储 Key 接口
interface StorageKeysType {
  TOKEN: string
  REFRESH_TOKEN: string
  LOGGED_IN: string
  USER_INFO: string
  USER_ID: string
  USER_PHONE: string
  USER_NICKNAME: string
  USER_AVATAR: string
  USER_VIP_LEVEL: string
  USER_VIP_EXPIRE: string
  STORAGE_USED: string
  STORAGE_TOTAL: string
  INVITE_CODE: string
  PRIVACY_AGREED: string
  PRIVACY_ACCEPTED: string
  FIRST_LAUNCH: string
  THEME_MODE: string
  DEVICE_ID: string
  SEARCH_HISTORY: string
}

// 存储 Key
export const STORAGE_KEYS: StorageKeysType = {
  TOKEN: 'user_token',
  REFRESH_TOKEN: 'refresh_token',
  LOGGED_IN: 'logged_in',
  USER_INFO: 'user_info',
  USER_ID: 'user_id',
  USER_PHONE: 'user_phone',
  USER_NICKNAME: 'user_nickname',
  USER_AVATAR: 'user_avatar',
  USER_VIP_LEVEL: 'user_vip_level',
  USER_VIP_EXPIRE: 'user_vip_expire',
  STORAGE_USED: 'storage_used',
  STORAGE_TOTAL: 'storage_total',
  INVITE_CODE: 'invite_code',
  PRIVACY_AGREED: 'privacy_agreed',
  PRIVACY_ACCEPTED: 'privacy_accepted',
  FIRST_LAUNCH: 'first_launch',
  THEME_MODE: 'theme_mode',
  DEVICE_ID: 'device_id',
  SEARCH_HISTORY: 'document_search_history',
}

// 数据库配置接口
interface DbConfigType {
  DB_NAME: string
  DB_VERSION: number
}

// 数据库配置
export const DB_CONFIG: DbConfigType = {
  DB_NAME: 'scanner_database',
  DB_VERSION: 2,
}

// 请求超时时间 (毫秒)
export const HTTP_TIMEOUT: number = 30000

// 图片质量配置接口
interface ImageConfigType {
  JPEG_QUALITY: number
  THUMBNAIL_SIZE: number
  OCR_QUALITY: number
}

// 图片质量配置
export const IMAGE_CONFIG: ImageConfigType = {
  JPEG_QUALITY: 90,
  THUMBNAIL_SIZE: 200,
  OCR_QUALITY: 95,
}

// 分页配置接口
interface PageConfigType {
  DEFAULT_PAGE_SIZE: number
  MAX_PAGE_SIZE: number
}

// 分页配置
export const PAGE_CONFIG: PageConfigType = {
  DEFAULT_PAGE_SIZE: 20,
  MAX_PAGE_SIZE: 100,
}

interface AppLinksType {
  PRIVACY_POLICY_URL: string
  USER_TERMS_URL: string
  COLLECTED_INFO_LIST_URL: string
  SHARED_INFO_LIST_URL: string
  CHILDREN_PRIVACY_URL: string
  PAYMENT_AGREEMENT_URL: string
}

// 应用内外链常量
export const APP_LINKS: AppLinksType = {
  PRIVACY_POLICY_URL: 'https://example.com/terms/privacy/index.html',
  USER_TERMS_URL: 'https://example.com/terms/userterms/index.html',
  COLLECTED_INFO_LIST_URL: 'https://example.com/terms/privacy-list/index.html',
  SHARED_INFO_LIST_URL: 'https://example.com/terms/third-privacy-list/index.html',
  CHILDREN_PRIVACY_URL: 'https://example.com/terms/children/index.html',
  PAYMENT_AGREEMENT_URL: 'https://example.com/terms/payment/agreement/index.html'
}
