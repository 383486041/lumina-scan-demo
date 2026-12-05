/**
 * OSS 签名服务
 * 用于生成私有 bucket 资源的签名访问 URL
 * 对照安卓端 OSSManager.kt 实现
 */
import { cryptoFramework } from '@kit.CryptoArchitectureKit'
import { util } from '@kit.ArkTS'
import { http } from '@kit.NetworkKit'
import { fileIo } from '@kit.CoreFileKit'
import { STORAGE_KEYS } from '../common/Constants'
import { httpClient } from '../common/http/HttpClient'
import { KVStore } from '../common/storage/KVStore'
import { RemoteDataHelper } from './RemoteDataHelper'
import { AuthEvent, authEventBus } from '../common/auth/AuthEventBus'

/**
 * STS Token 响应
 */
interface OssStsToken {
  accessKeyId: string
  accessKeySecret: string
  stsToken: string
  bucket: string
  region: string
  expiration: string
  uploadPath: string
  ossBaseUrl: string
  cdnDomain: string
}

/**
 * 签名 URL 缓存项
 */
interface SignedUrlCacheItem {
  signedUrl: string
  expireAt: number
}

/**
 * 文件格式修正结果
 */
interface FormatCorrectionResult {
  ext: string
  mimeType: string
}

/**
 * OSS 认证/签名相关错误（用于内部重试判断）
 */
class OssAuthError extends Error {
  constructor(message: string) {
    super(message)
    this.name = 'OssAuthError'
  }
}

export class OssService {
  private static instance: OssService | null = null
  private cachedToken: OssStsToken | null = null
  private tokenExpireAt: number = 0
  private tokenPromise: Promise<OssStsToken | null> | null = null
  /** 签名 URL 缓存（originalUrl → signedUrl） */
  private signedUrlCache: Map<string, SignedUrlCacheItem> = new Map()
  private static readonly CACHE_MAX_SIZE: number = 80
  /** 提前5分钟刷新 */
  private static readonly TOKEN_REFRESH_AHEAD_MS: number = 5 * 60 * 1000
  /** Token 最大使用时间 50 分钟（保底机制，对齐安卓端 TOKEN_MAX_AGE_MS） */
  private static readonly TOKEN_MAX_AGE_MS: number = 50 * 60 * 1000
  private static readonly TOKEN_EXPIRATION_ESTIMATED_REMAIN_MS: number = 55 * 60 * 1000
  private static readonly TOKEN_EXPIRATION_SKEW_THRESHOLD_MS: number = 15 * 60 * 1000
  /** Token 获取时间戳 */
  private tokenFetchTime: number = 0
  private ossServerTimeOffsetMs: number = 0

  private constructor() {
    this.registerAuthListener()
  }

  static getInstance(): OssService {
    if (!OssService.instance) {
      OssService.instance = new OssService()
    }
    return OssService.instance
  }

  async prewarmCredentials(): Promise<boolean> {
    const isLoggedIn = await KVStore.getBoolean(STORAGE_KEYS.LOGGED_IN, false)
    const token = await KVStore.getString(STORAGE_KEYS.TOKEN, '')
    if (!isLoggedIn || !token) {
      console.info('[OssService] Startup OSS prewarm skipped: session incomplete')
      return false
    }

    try {
      const stsToken = await this.getValidToken()
      console.info(`[OssService] Startup OSS prewarm ${stsToken ? 'succeeded' : 'skipped'}`)
      return !!stsToken
    } catch (err) {
      console.warn(`[OssService] Startup OSS prewarm failed: ${JSON.stringify(err)}`)
      return false
    }
  }

  /**
   * 监听认证事件，登出或 Token 过期时清理 OSS 缓存（对齐安卓端 cleanup）
   */
  private registerAuthListener(): void {
    authEventBus.on((event: AuthEvent) => {
      if (event === AuthEvent.TOKEN_EXPIRED || event === AuthEvent.LOGOUT) {
        console.info(`[OssService] Auth event: ${event}, cleaning up cached credentials`)
        this.cleanup()
      }
    })
  }

  /**
   * 清理所有缓存（STS Token + 签名 URL），对齐安卓端 OSSManager.cleanup()
   */
  cleanup(): void {
    this.cachedToken = null
    this.tokenExpireAt = 0
    this.tokenFetchTime = 0
    this.tokenPromise = null
    this.signedUrlCache.clear()
    console.info('[OssService] All cached credentials and signed URLs cleared')
  }

  /**
   * 作废当前 STS Token 及签名缓存，下次操作时强制重新获取
   */
  private invalidateToken(): void {
    this.cachedToken = null
    this.tokenExpireAt = 0
    this.tokenFetchTime = 0
    this.tokenPromise = null
    this.signedUrlCache.clear()
  }

  private getAdjustedNowMs(): number {
    return Date.now() + this.ossServerTimeOffsetMs
  }

  private getOssDateString(): string {
    return new Date(this.getAdjustedNowMs()).toUTCString()
  }

  private updateOssServerTimeOffset(nextOffsetMs: number, reason: string): void {
    if (Math.abs(nextOffsetMs - this.ossServerTimeOffsetMs) < 1000) {
      return
    }
    this.ossServerTimeOffsetMs = nextOffsetMs
    this.signedUrlCache.clear()
    console.warn(`[OssService] OSS 服务端时间偏移已更新: ${Math.floor(nextOffsetMs / 1000)}s, reason=${reason}`)
  }

  private updateServerTimeOffsetFromError(responseBody: string): void {
    if (!responseBody || responseBody.indexOf('RequestTimeTooSkewed') < 0) {
      return
    }
    const serverTime = this.extractXmlTag(responseBody, 'ServerTime')
    if (serverTime.length === 0) {
      return
    }
    const serverTimeMs = Date.parse(serverTime)
    if (isNaN(serverTimeMs)) {
      return
    }
    this.updateOssServerTimeOffset(serverTimeMs - Date.now(), `ossErrorServerTime=${serverTime}`)
  }

  private updateServerTimeOffsetFromTokenExpiration(expireTimeMs: number): void {
    if (isNaN(expireTimeMs) || expireTimeMs <= 0) {
      return
    }
    const timeUntilExpiry = expireTimeMs - this.getAdjustedNowMs()
    if (timeUntilExpiry >= -OssService.TOKEN_EXPIRATION_SKEW_THRESHOLD_MS) {
      return
    }
    const inferredServerNow = expireTimeMs - OssService.TOKEN_EXPIRATION_ESTIMATED_REMAIN_MS
    this.updateOssServerTimeOffset(inferredServerNow - Date.now(), `stsExpiration=${new Date(expireTimeMs).toISOString()}`)
  }

  private responseResultToText(result: Object | string | ArrayBuffer, maxLength: number): string {
    if (typeof result === 'string') {
      return result.substring(0, maxLength)
    }
    if (result instanceof ArrayBuffer) {
      return this.arrayBufferToAsciiText(result, maxLength)
    }
    return ''
  }

  private arrayBufferToAsciiText(buffer: ArrayBuffer, maxLength: number): string {
    const bytes = new Uint8Array(buffer)
    const limit = Math.min(bytes.length, maxLength)
    let text = ''
    for (let index = 0; index < limit; index++) {
      const code = bytes[index]
      if (code > 0) {
        text += String.fromCharCode(code)
      }
    }
    return text
  }

  private extractXmlTag(xml: string, tagName: string): string {
    const startTag = `<${tagName}>`
    const endTag = `</${tagName}>`
    const start = xml.indexOf(startTag)
    const end = xml.indexOf(endTag)
    if (start < 0 || end <= start) {
      return ''
    }
    return xml.substring(start + startTag.length, end).trim()
  }

  /**
   * 判断是否为 OSS 认证/签名相关错误（对齐安卓端 convertToOSSException 错误码列表）
   */
  private isOssAuthError(responseCode: number, responseBody: string): boolean {
    if (responseCode === 403) {
      return true
    }
    const upper = (responseBody || '').toUpperCase()
    return upper.includes('INVALIDACCESSKEYID') ||
      upper.includes('SECURITYTOKENEXPIRED') ||
      upper.includes('ACCESSDENIED') ||
      upper.includes('SIGNATUREDOESNOTMATCH') ||
      upper.includes('REQUESTTIMETOOSKEWED') ||
      upper.includes('INVALIDTOKEN')
  }

  /**
   * 上传文件到 OSS（STS 直传）
   * @param filePath 本地文件路径
   * @param mimeType 文件 MIME 类型
   * @returns 上传后的 OSS / CDN URL
   */
  async uploadFile(filePath: string, mimeType: string, _retried?: boolean): Promise<string> {
    console.info(`[OssService] uploadFile: path=${filePath}, mime=${mimeType}`)

    const token = await this.getValidToken()
    if (!token) {
      throw new Error('获取 OSS 上传凭证失败')
    }

    // 生成唯一 object key（对齐安卓端 {timestamp}_{randomUUID}.{ext}）
    let ext = filePath.substring(filePath.lastIndexOf('.') + 1) || 'jpg'
    const timestamp = this.getAdjustedNowMs()
    const randomStr = Math.random().toString(36).substring(2, 10)
    let uniqueFileName = `${timestamp}_${randomStr}.${ext}`
    const uploadPath = token.uploadPath
      ? (token.uploadPath.endsWith('/') ? token.uploadPath : `${token.uploadPath}/`)
      : ''
    let objectKey = `${uploadPath}${uniqueFileName}`
    console.info(`[OssService] objectKey=${objectKey}, bucket=${token.bucket}`)

    // 读取文件内容
    const file = fileIo.openSync(filePath, fileIo.OpenMode.READ_ONLY)
    const stat = fileIo.statSync(file.fd)
    const fileData = new ArrayBuffer(stat.size)
    fileIo.readSync(file.fd, fileData)
    fileIo.closeSync(file)
    console.info(`[OssService] file read, size=${stat.size}`)

    // 通过文件头魔术字节检测真实格式，修正扩展名与 MIME 不匹配的问题
    // （如 .xlsx 文件被命名为 .xls，会导致服务端按错误格式解析）
    const corrected = this.correctFormatByMagicBytes(fileData, ext, mimeType)
    if (corrected.ext !== ext || corrected.mimeType !== mimeType) {
      console.info(`[OssService] format corrected: ext=${ext}→${corrected.ext}, mime=${mimeType}→${corrected.mimeType}`)
      ext = corrected.ext
      mimeType = corrected.mimeType
      uniqueFileName = `${timestamp}_${randomStr}.${ext}`
      objectKey = `${uploadPath}${uniqueFileName}`
    }

    // 构建 OSS V1 签名（PUT）
    const date = this.getOssDateString()
    const canonicalizedOSSHeaders = `x-oss-security-token:${token.stsToken}\n`
    const canonicalizedResource = `/${token.bucket}/${objectKey}`
    const stringToSign = `PUT\n\n${mimeType}\n${date}\n${canonicalizedOSSHeaders}${canonicalizedResource}`

    const signature = await this.hmacSha1(token.accessKeySecret, stringToSign)
    if (!signature) {
      throw new Error('OSS 签名计算失败')
    }
    console.info('[OssService] signature generated')

    // 构建 OSS 上传地址
    const regionPart = token.region.startsWith('oss-') ? token.region : `oss-${token.region}`
    const ossEndpoint = `https://${token.bucket}.${regionPart}.aliyuncs.com/${objectKey}`

    // HTTP PUT 上传
    const httpRequest = http.createHttp()
    try {
      const response = await httpRequest.request(ossEndpoint, {
        method: http.RequestMethod.PUT,
        header: {
          'Content-Type': mimeType,
          'Date': date,
          'Authorization': `OSS ${token.accessKeyId}:${signature}`,
          'x-oss-security-token': token.stsToken
        },
        extraData: fileData,
        readTimeout: 60000,
        connectTimeout: 30000
      })

      console.info(`[OssService] PUT response: ${response.responseCode}`)

      if (response.responseCode < 200 || response.responseCode >= 300) {
        const body = this.responseResultToText(response.result, 1200)
        console.error(`[OssService] upload failed: ${response.responseCode}, body=${body}`)
        // 403/签名错误时作废 STS Token 并重试一次（对齐安卓端）
        if (!_retried && this.isOssAuthError(response.responseCode, body)) {
          this.updateServerTimeOffsetFromError(body)
          console.warn('[OssService] Upload auth/signature error, invalidating token and retrying...')
          this.invalidateToken()
          return await this.uploadFile(filePath, mimeType, true)
        }
        throw new Error(`OSS 上传失败: ${response.responseCode}`)
      }

      // 优先返回 CDN URL
      const cdnDomain = token.cdnDomain ? token.cdnDomain.replace(/\/+$/, '') : ''
      const resultUrl = cdnDomain ? `${cdnDomain}/${objectKey}` : ossEndpoint
      console.info(`[OssService] upload success, url=${resultUrl}`)
      return resultUrl
    } finally {
      httpRequest.destroy()
    }
  }

  /**
   * 使用 header-based V1 签名下载 OSS 文件（与 uploadFile 同一签名方式）
   */
  async downloadFile(url: string, _retried?: boolean): Promise<ArrayBuffer> {
    const token = await this.getValidToken()
    if (!token) {
      throw new Error('获取 OSS 访问凭证失败')
    }

    const cleanUrl = url.split('?')[0]
    const objectKey = this.extractObjectKey(cleanUrl, token)
    if (!objectKey) {
      throw new Error('无法解析 OSS 文件路径')
    }
    const decodedKey = decodeURIComponent(objectKey)

    const date = this.getOssDateString()
    const canonicalizedOSSHeaders = `x-oss-security-token:${token.stsToken}\n`
    const canonicalizedResource = `/${token.bucket}/${decodedKey}`
    const stringToSign = `GET\n\n\n${date}\n${canonicalizedOSSHeaders}${canonicalizedResource}`

    const signature = await this.hmacSha1(token.accessKeySecret, stringToSign)
    if (!signature) {
      throw new Error('OSS 签名计算失败')
    }

    const regionPart = token.region.startsWith('oss-') ? token.region : `oss-${token.region}`
    const downloadUrl = `https://${token.bucket}.${regionPart}.aliyuncs.com/${objectKey}`
    console.info(`[OssService] downloadFile: ${downloadUrl.substring(0, 80)}...`)

    const httpRequest = http.createHttp()
    try {
      const response = await httpRequest.request(downloadUrl, {
        method: http.RequestMethod.GET,
        header: {
          'Date': date,
          'Authorization': `OSS ${token.accessKeyId}:${signature}`,
          'x-oss-security-token': token.stsToken
        },
        expectDataType: http.HttpDataType.ARRAY_BUFFER,
        connectTimeout: 15000,
        readTimeout: 60000,
        maxLimit: 50 * 1024 * 1024
      })

      if (response.responseCode < 200 || response.responseCode >= 300 || !(response.result instanceof ArrayBuffer)) {
        const body = this.responseResultToText(response.result, 1200)
        console.error(`[OssService] download failed: ${response.responseCode}, body=${body}`)
        // 403/签名错误时作废 STS Token 并重试一次（对齐安卓端）
        if (!_retried && this.isOssAuthError(response.responseCode, body)) {
          this.updateServerTimeOffsetFromError(body)
          console.warn('[OssService] Download auth/signature error, invalidating token and retrying...')
          this.invalidateToken()
          return await this.downloadFile(url, true)
        }
        throw new Error(`OSS 下载失败: HTTP ${response.responseCode}`)
      }
      console.info(`[OssService] downloadFile success: ${(response.result as ArrayBuffer).byteLength} bytes`)
      return response.result as ArrayBuffer
    } finally {
      httpRequest.destroy()
    }
  }

  /**
   * 判断 URL 是否为私有 OSS 资源（需要签名）
   */
  isPrivateOssUrl(url: string): boolean {
    if (!url) return false
    return url.includes('kttscanner.oss-cn-hangzhou.aliyuncs.com') ||
      url.includes('cdn.example.com')
  }

  /**
   * 获取可访问的图片 URL
   * 如果是私有 OSS URL，自动生成签名 URL
   * 如果不是，直接返回原 URL
   */
  async getAccessibleUrl(url: string): Promise<string> {
    console.info(`[OssService] getAccessibleUrl called, url length=${url?.length || 0}`)
    if (!url || !this.isPrivateOssUrl(url)) {
      console.info('[OssService] Not private OSS URL, returning original')
      return url
    }

    // 检查缓存
    const cached = this.signedUrlCache.get(url)
    if (cached && cached.expireAt > this.getAdjustedNowMs() + OssService.TOKEN_REFRESH_AHEAD_MS) {
      console.info('[OssService] Cache hit, returning cached signed URL')
      return cached.signedUrl
    }
    if (cached) {
      this.signedUrlCache.delete(url)
    }

    try {
      console.info('[OssService] Cache miss, fetching token...')
      const token = await this.getValidToken()
      if (!token) {
        console.warn('[OssService] No valid token, returning original URL')
        return url
      }

      const objectKey = this.extractObjectKey(url, token)
      console.info(`[OssService] objectKey=${objectKey}`)
      if (!objectKey) {
        console.warn('[OssService] Cannot extract object key from URL:', url)
        return url
      }

      console.info('[OssService] Generating signed URL...')
      const signedUrl = await this.generateSignedUrl(token, objectKey, 3600)
      console.info(`[OssService] signedUrl generated: ${signedUrl ? 'YES, length=' + signedUrl.length : 'NULL'}`)
      if (signedUrl) {
        const signedUrlExpireAt = this.parseSignedUrlExpireAt(signedUrl)
        const cacheExpireAt = signedUrlExpireAt > 0
          ? Math.min(signedUrlExpireAt, this.tokenExpireAt || signedUrlExpireAt)
          : this.getAdjustedNowMs() + 55 * 60 * 1000
        // 缓存签名 URL（提前5分钟过期）
        this.signedUrlCache.set(url, {
          signedUrl: signedUrl,
          expireAt: cacheExpireAt
        })
        // 限制缓存大小
        if (this.signedUrlCache.size > OssService.CACHE_MAX_SIZE) {
          const firstKey: string = this.signedUrlCache.keys().next().value as string
          if (firstKey) {
            this.signedUrlCache.delete(firstKey)
          }
        }
        return signedUrl
      }
      console.warn('[OssService] signedUrl is null, returning original')
    } catch (err) {
      console.error(`[OssService] getAccessibleUrl failed: ${JSON.stringify(err)}`)
    }

    return url
  }

  /**
   * 获取有效的 STS Token（带缓存和自动刷新）
   */
  private async getValidToken(): Promise<OssStsToken | null> {
    if (this.tokenPromise) {
      return await this.tokenPromise
    }

    this.tokenPromise = this.fetchValidToken()
    try {
      return await this.tokenPromise
    } finally {
      this.tokenPromise = null
    }
  }

  private async fetchValidToken(): Promise<OssStsToken | null> {
    // 双重过期检查（对齐安卓端 getValidOssToken）
    if (this.cachedToken) {
      const adjustedNow = this.getAdjustedNowMs()
      const tokenAge = adjustedNow - this.tokenFetchTime
      const timeUntilExpiry = this.tokenExpireAt - adjustedNow
      const notExpiringSoon = timeUntilExpiry > OssService.TOKEN_REFRESH_AHEAD_MS
      const notTooOld = tokenAge < OssService.TOKEN_MAX_AGE_MS

      if (notExpiringSoon && notTooOld) {
        return this.cachedToken
      }

      const reason = !notExpiringSoon
        ? `approaching expiration (${Math.floor(timeUntilExpiry / 1000)}s left)`
        : `max age exceeded (${Math.floor(tokenAge / 1000)}s > ${OssService.TOKEN_MAX_AGE_MS / 1000}s)`
      console.info(`[OssService] Token refresh needed: ${reason}`)
    }

    try {
      console.info('[OssService] Fetching STS token from /oss/stsToken')
      const response = await httpClient.get<Object>('/oss/stsToken')
      const data = RemoteDataHelper.unwrapData(response.data)

      const token: OssStsToken = {
        accessKeyId: RemoteDataHelper.readString(data, ['accessKeyId', 'access_key_id']),
        accessKeySecret: RemoteDataHelper.readString(data, ['accessKeySecret', 'access_key_secret']),
        stsToken: RemoteDataHelper.readString(data, ['stsToken', 'sts_token', 'securityToken', 'security_token']),
        bucket: RemoteDataHelper.readString(data, ['bucket']),
        region: RemoteDataHelper.readString(data, ['region']),
        expiration: RemoteDataHelper.readString(data, ['expiration', 'expireAt', 'expire_at']),
        uploadPath: RemoteDataHelper.readString(data, ['uploadPath', 'upload_path']),
        ossBaseUrl: RemoteDataHelper.readString(data, ['ossBaseUrl', 'oss_base_url']),
        cdnDomain: RemoteDataHelper.readString(data, ['cdnDomain', 'cdn_domain'])
      }

      if (!token.accessKeyId || !token.accessKeySecret || !token.stsToken || !token.bucket || !token.region) {
        console.error(`[OssService] Invalid STS token response, keys=${Object.keys(data).join(',')}`)
        return null
      }

      // 解析过期时间
      if (token.expiration) {
        const expireTime = Date.parse(token.expiration)
        if (!isNaN(expireTime)) {
          this.updateServerTimeOffsetFromTokenExpiration(expireTime)
          this.tokenExpireAt = expireTime
        } else {
          // 默认50分钟后过期
          this.tokenExpireAt = this.getAdjustedNowMs() + 50 * 60 * 1000
        }
      } else {
        this.tokenExpireAt = this.getAdjustedNowMs() + 50 * 60 * 1000
      }

      this.cachedToken = token
      this.tokenFetchTime = this.getAdjustedNowMs()

      console.info(`[OssService] STS token obtained, bucket=${token.bucket}, expires in ${Math.floor((this.tokenExpireAt - this.getAdjustedNowMs()) / 60000)} min`)
      return token
    } catch (err) {
      console.error(`[OssService] Fetch STS token failed: ${JSON.stringify(err)}`)
      return null
    }
  }

  /**
   * 从 URL 中提取 OSS object key
   */
  private extractObjectKey(url: string, token: OssStsToken): string | null {
    // 移除查询参数
    const urlWithoutQuery = url.split('?')[0]

    const cdnDomain = token.cdnDomain ? token.cdnDomain.replace(/\/+$/, '') : ''
    const ossBaseUrl = token.ossBaseUrl ? token.ossBaseUrl.replace(/\/+$/, '') : ''

    if (cdnDomain && urlWithoutQuery.startsWith(cdnDomain)) {
      return urlWithoutQuery.substring(cdnDomain.length + 1)
    }
    if (ossBaseUrl && urlWithoutQuery.startsWith(ossBaseUrl)) {
      return urlWithoutQuery.substring(ossBaseUrl.length + 1)
    }

    // 尝试从标准 OSS URL 格式提取：https://{bucket}.oss-{region}.aliyuncs.com/{key}
    const bucketPrefix = `https://${token.bucket}.`
    if (urlWithoutQuery.startsWith(bucketPrefix) && urlWithoutQuery.includes('.aliyuncs.com/')) {
      const pathStart = urlWithoutQuery.indexOf('.aliyuncs.com/') + '.aliyuncs.com/'.length
      return urlWithoutQuery.substring(pathStart)
    }

    return null
  }

  /**
   * 生成 OSS V1 签名的预签名 URL
   *
   * 签名算法：
   * StringToSign = "GET\n\n\n{Expires}\n/{bucket}/{objectKey}"
   * Signature = Base64(HMAC-SHA1(AccessKeySecret, StringToSign))
   */
  private async generateSignedUrl(token: OssStsToken, objectKey: string, expireSeconds: number): Promise<string | null> {
    try {
      const expires = Math.floor(this.getAdjustedNowMs() / 1000) + expireSeconds
      // OSS V1 签名规范：CanonicalizedResource 中的 objectKey 必须为 URL 解码形式
      const decodedKey = decodeURIComponent(objectKey)
      const canonicalResource = `/${token.bucket}/${decodedKey}?security-token=${token.stsToken}`
      const stringToSign = `GET\n\n\n${expires}\n${canonicalResource}`
      console.info(
        `[OssService] stringToSign length=${stringToSign.length}, expires=${expires}, encodedKey=Y`
      )

      // HMAC-SHA1 签名
      const signature = await this.hmacSha1(token.accessKeySecret, stringToSign)
      if (!signature) {
        return null
      }

      // 构建签名 URL（region 可能已含 oss- 前缀）
      const regionPart = token.region.startsWith('oss-') ? token.region : `oss-${token.region}`
      const baseUrl = `https://${token.bucket}.${regionPart}.aliyuncs.com/${objectKey}`
      const params = [
        `OSSAccessKeyId=${encodeURIComponent(token.accessKeyId)}`,
        `Expires=${expires}`,
        `Signature=${encodeURIComponent(signature)}`,
        `security-token=${encodeURIComponent(token.stsToken)}`
      ]

      return `${baseUrl}?${params.join('&')}`
    } catch (err) {
      console.error(`[OssService] generateSignedUrl failed: ${JSON.stringify(err)}`)
      return null
    }
  }

  /**
   * HMAC-SHA1 签名，返回 Base64 编码结果
   */
  /**
   * 通过文件头魔术字节检测真实格式，修正扩展名与实际内容不匹配的问题。
   * 典型场景：用户的 .xlsx 文件被命名为 .xls，导致上传后 Content-Type 错误，
   * 服务端转换 API 按旧版 BIFF 格式解析 ZIP/OOXML 内容而失败。
   */
  private correctFormatByMagicBytes(data: ArrayBuffer, ext: string, mimeType: string): FormatCorrectionResult {
    const result: FormatCorrectionResult = { ext: ext, mimeType: mimeType }
    if (data.byteLength < 4) {
      return result
    }
    const header = new Uint8Array(data, 0, 4)

    // ZIP 魔术字节 (50 4B 03 04) → OOXML 格式
    const isZip = header[0] === 0x50 && header[1] === 0x4B && header[2] === 0x03 && header[3] === 0x04
    // OLE2 魔术字节 (D0 CF 11 E0) → 旧版二进制格式
    const isOle2 = header[0] === 0xD0 && header[1] === 0xCF && header[2] === 0x11 && header[3] === 0xE0

    if (ext === 'xls' && isZip) {
      result.ext = 'xlsx'
      result.mimeType = 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'
    } else if (ext === 'xlsx' && isOle2) {
      result.ext = 'xls'
      result.mimeType = 'application/vnd.ms-excel'
    } else if (ext === 'doc' && isZip) {
      result.ext = 'docx'
      result.mimeType = 'application/vnd.openxmlformats-officedocument.wordprocessingml.document'
    } else if (ext === 'docx' && isOle2) {
      result.ext = 'doc'
      result.mimeType = 'application/msword'
    }

    return result
  }

  private async hmacSha1(key: string, message: string): Promise<string | null> {
    try {
      const encoder = new util.TextEncoder()
      const keyData = encoder.encodeInto(key)
      const messageData = encoder.encodeInto(message)

      // 创建 HMAC-SHA1 实例
      const mac = cryptoFramework.createMac('SHA1')
      const symKeyBlob: cryptoFramework.DataBlob = { data: keyData }
      const keyGenerator = cryptoFramework.createSymKeyGenerator('HMAC')
      const symKey = await keyGenerator.convertKey(symKeyBlob)

      await mac.init(symKey)
      await mac.update({ data: messageData })
      const result = await mac.doFinal()

      // Base64 编码
      const base64Helper = new util.Base64Helper()
      return base64Helper.encodeToStringSync(result.data)
    } catch (err) {
      console.error(`[OssService] HMAC-SHA1 failed: ${JSON.stringify(err)}`)
      return null
    }
  }

  private parseSignedUrlExpireAt(url: string): number {
    try {
      const match = url.match(/[?&]Expires=(\d+)/i)
      if (!match || match.length < 2) {
        return 0
      }
      const expires = Number(match[1])
      if (isNaN(expires) || expires <= 0) {
        return 0
      }
      return expires * 1000
    } catch (_err) {
      return 0
    }
  }
}

export const ossService = OssService.getInstance()
