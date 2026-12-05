/**
 * HTTP 客户端封装
 * 基于 @ohos.net.http 封装统一的网络请求
 */
import { http } from '@kit.NetworkKit'
import { API_BASE_URL, HTTP_TIMEOUT, STORAGE_KEYS } from '../Constants'
import { KVStore } from '../storage/KVStore'
import { AuthEvent, authEventBus } from '../auth/AuthEventBus'

/**
 * Token 刷新请求
 */
interface RefreshTokenRequest {
  refreshToken: string
}

type RefreshTokenOutcome = 'success' | 'invalid' | 'transient'

/**
 * HTTP 请求方法
 */
export type HttpMethod = 'GET' | 'POST' | 'PUT' | 'DELETE'

/**
 * 请求配置
 */
export interface RequestConfig {
  /** 请求路径 */
  url: string
  /** 请求方法 */
  method?: HttpMethod
  /** 请求参数 (GET 参数或 POST body) */
  data?: Object | string
  /** 请求头 */
  headers?: Record<string, string>
  /** 超时时间 (毫秒) */
  timeout?: number
  /** 是否需要 Token */
  needToken?: boolean
  /** 基础URL (默认使用 API_BASE_URL) */
  baseUrl?: string
  /** 内部标记：已尝试过 token 刷新 */
  _retried?: boolean
}

/**
 * API 响应结构
 */
export interface ApiResponse<T = Object> {
  /** 状态码 */
  code: number
  /** 消息 */
  message: string
  /** 数据 */
  data: T
}

/**
 * HTTP 错误
 */
export class HttpError extends Error {
  code: number
  constructor(code: number, message: string) {
    super(message)
    this.code = code
    this.name = 'HttpError'
  }
}

/**
 * HTTP 客户端
 */
export class HttpClient {
  private static instance: HttpClient
  private baseUrl: string = API_BASE_URL
  private defaultTimeout: number = HTTP_TIMEOUT
  private defaultHeaders: Record<string, string> = {
    'Content-Type': 'application/json',
    'Accept': 'application/json'
  }
  private isRefreshing: boolean = false
  private refreshPromise: Promise<RefreshTokenOutcome> | null = null
  private prewarmPromise: Promise<boolean> | null = null

  private constructor() {}

  /**
   * 获取单例实例
   */
  static getInstance(): HttpClient {
    if (!HttpClient.instance) {
      HttpClient.instance = new HttpClient()
    }
    return HttpClient.instance
  }

  /**
   * 设置基础 URL
   */
  setBaseUrl(url: string): void {
    this.baseUrl = url
  }

  /**
   * 设置默认请求头
   */
  setDefaultHeaders(headers: Record<string, string>): void {
    const merged: Record<string, string> = {}
    this.copyHeaders(this.defaultHeaders, merged)
    this.copyHeaders(headers, merged)
    this.defaultHeaders = merged
  }

  /**
   * 构建完整 URL
   */
  private buildUrl(url: string, baseUrl?: string): string {
    const base = baseUrl || this.baseUrl
    if (url.startsWith('http://') || url.startsWith('https://')) {
      return url
    }
    const normalizedBase = base.endsWith('/') ? base : `${base}/`
    const normalizedUrl = url.startsWith('/') ? url.slice(1) : url
    return `${normalizedBase}${normalizedUrl}`
  }

  /**
   * 构建请求头
   */
  private async buildHeaders(config: RequestConfig): Promise<Record<string, string>> {
    const headers: Record<string, string> = {}
    this.copyHeaders(this.defaultHeaders, headers)
    if (config.headers) {
      this.copyHeaders(config.headers, headers)
    }

    // 添加 Token
    if (config.needToken !== false) {
      const token = await KVStore.getString(STORAGE_KEYS.TOKEN, '')
      if (token) {
        headers['Authorization'] = `Bearer ${token}`
      } else {
        console.warn('[HTTP] Token is empty, request will be sent without auth')
      }
    }

    return headers
  }

  /**
   * 发送请求
   */
  async request<T = Object>(config: RequestConfig): Promise<ApiResponse<T>> {
    const httpRequest = http.createHttp()

    try {
      let url = this.buildUrl(config.url, config.baseUrl)
      const headers = await this.buildHeaders(config)
      const method = config.method || 'GET'

      // 构建请求选项
      const options: http.HttpRequestOptions = {
        method: this.convertMethod(method),
        header: headers,
        readTimeout: config.timeout || this.defaultTimeout,
        connectTimeout: config.timeout || this.defaultTimeout,
      }

      // 处理请求数据
      if (config.data) {
        if (method === 'GET') {
          // GET 请求，参数拼接到 URL
          const params = this.buildQueryString(config.data as Record<string, Object>)
          if (params) {
            const separator = url.includes('?') ? '&' : '?'
            url = `${url}${separator}${params}`
          }
          options.extraData = undefined
        } else {
          // POST/PUT/DELETE 请求，数据放入 body
          options.extraData = typeof config.data === 'string'
            ? config.data
            : JSON.stringify(config.data)
        }
      }

      console.info(`[HTTP] ${method} ${url}`)
      if (method !== 'GET' && options.extraData) {
        const bodyStr = typeof options.extraData === 'string' ? options.extraData : JSON.stringify(options.extraData)
        console.info(`[HTTP] Body: ${bodyStr}`)
      }
      if (headers['Authorization']) {
        console.info(`[HTTP] Authorization: Bearer ${headers['Authorization'].substring(7, 20)}...`)
      }

      const response = await httpRequest.request(url, options)
      console.info(`[HTTP] Response ${method} ${url} => ${response.responseCode}`)
      if (this.shouldLogVerboseBody(url)) {
        console.info(`[HTTP] Body ${method} ${url} => ${this.toLogText(response.result)}`)
      }

      // 401 Token 过期，尝试刷新（仅一次）
      if (response.responseCode === 401 && config.needToken !== false && !config._retried) {
        if (await this.shouldRetryWithLatestToken(headers['Authorization'])) {
          console.info('[HTTP] Token already refreshed by another request, retrying with latest token')
          return await this.request<T>(this.cloneConfigWithRetry(config))
        }
        const refreshOutcome = await this.tryRefreshToken()
        if (refreshOutcome === 'success') {
          const retryConfig = this.cloneConfigWithRetry(config)
          return await this.request<T>(retryConfig)
        }
        throw this.createRefreshFailureError(refreshOutcome)
      }

      // 检查 HTTP 状态码
      if (response.responseCode < 200 || response.responseCode >= 300) {
        let serverMsg = `HTTP ${response.responseCode}`
        let serverCode = response.responseCode
        try {
          if (typeof response.result === 'string' && response.result) {
            const errBody = JSON.parse(response.result) as Record<string, Object>
            serverCode = this.readNumber(errBody, ['code', 'status'], response.responseCode)
            const rawMessage = (errBody['message'] || errBody['msg'] || '') as string
            const rawError = (errBody['error'] || errBody['detail'] || '') as string
            // 服务端有时将业务错误包装在 "认证失败" message 中（如 error="文档没有页面"），
            // 此时应使用真正的 error detail，避免误触发 token 刷新
            if (rawMessage === '认证失败' && rawError && rawError !== '认证失败') {
              serverMsg = rawError
            } else {
              serverMsg = rawMessage || rawError || serverMsg
            }
          }
        } catch (_e) {
          // ignore parse error
        }
        console.error(`[HTTP] ${method} ${url} => ${response.responseCode}: ${serverMsg}`)

        if (config.needToken !== false && this.isDeviceKicked(serverCode, serverMsg)) {
          await this.clearAuthState(AuthEvent.DEVICE_KICKED)
          throw this.createDeviceKickedError()
        }

        // 服务端返回非 401 但包含认证错误消息时（如 500 + "认证失败"），尝试刷新 token
        const lowerMsg = serverMsg.toLowerCase()
        const isAuthError = serverMsg.includes('认证失败') || lowerMsg.includes('unauthorized') ||
          lowerMsg.includes('token expired') || lowerMsg.includes('token invalid') ||
          lowerMsg.includes('invalid token') || lowerMsg.includes('jwt expired')
        if (isAuthError && config.needToken !== false && !config._retried) {
          if (await this.shouldRetryWithLatestToken(headers['Authorization'])) {
            console.info('[HTTP] Token already refreshed by another request, retrying after auth-like error')
            return await this.request<T>(this.cloneConfigWithRetry(config))
          }
          console.warn(`[HTTP] Auth error in ${response.responseCode} response: "${serverMsg}", trying token refresh`)
          const refreshOutcome = await this.tryRefreshToken()
          if (refreshOutcome === 'success') {
            return await this.request<T>(this.cloneConfigWithRetry(config))
          }
          throw this.createRefreshFailureError(refreshOutcome)
        }

        throw new HttpError(response.responseCode, serverMsg)
      }

      // 解析响应
      const result = typeof response.result === 'string'
        ? (response.result ? JSON.parse(response.result) : this.createEmptyResponse<T>()) as ApiResponse<T>
        : response.result as ApiResponse<T>

      // 检查业务状态码
      if (result.code !== 0 && result.code !== 200) {
        if (config.needToken !== false && this.isDeviceKicked(result.code, result.message || '')) {
          await this.clearAuthState(AuthEvent.DEVICE_KICKED)
          throw this.createDeviceKickedError()
        }
        // 业务层认证失败，尝试刷新 token 后重试（仅一次）
        // 注：403 是权限不足，刷新 token 无法解决，不在此处理
        if (result.code === 401 && config.needToken !== false && !config._retried) {
          if (await this.shouldRetryWithLatestToken(headers['Authorization'])) {
            console.info('[HTTP] Token already refreshed by another request, retrying after business 401')
            return await this.request<T>(this.cloneConfigWithRetry(config))
          }
          console.warn(`[HTTP] Business auth error: code=${result.code}, msg=${result.message}, trying token refresh`)
          const refreshOutcome = await this.tryRefreshToken()
          if (refreshOutcome === 'success') {
            const retryConfig = this.cloneConfigWithRetry(config)
            return await this.request<T>(retryConfig)
          }
          throw this.createRefreshFailureError(refreshOutcome)
        }
        throw new HttpError(result.code, result.message || 'Request failed')
      }

      return result
    } catch (err) {
      console.error(`[HTTP] Request failed: ${JSON.stringify(err)}`)
      if (err instanceof HttpError) {
        throw err
      }
      throw new HttpError(-1, (err as Error).message || 'Network error')
    } finally {
      httpRequest.destroy()
    }
  }

  /**
   * GET 请求
   */
  async get<T = Object>(url: string, params?: Object, config?: Partial<RequestConfig>): Promise<ApiResponse<T>> {
    return this.request<T>(this.createRequestConfig(url, 'GET', params, config))
  }

  /**
   * POST 请求
   */
  async post<T = Object>(url: string, data?: Object, config?: Partial<RequestConfig>): Promise<ApiResponse<T>> {
    return this.request<T>(this.createRequestConfig(url, 'POST', data, config))
  }

  /**
   * PUT 请求
   */
  async put<T = Object>(url: string, data?: Object, config?: Partial<RequestConfig>): Promise<ApiResponse<T>> {
    return this.request<T>(this.createRequestConfig(url, 'PUT', data, config))
  }

  /**
   * DELETE 请求
   */
  async delete<T = Object>(url: string, data?: Object, config?: Partial<RequestConfig>): Promise<ApiResponse<T>> {
    return this.request<T>(this.createRequestConfig(url, 'DELETE', data, config))
  }

  async refreshAccessToken(): Promise<boolean> {
    return (await this.tryRefreshToken()) === 'success'
  }

  async prewarmAccessToken(): Promise<boolean> {
    const isLoggedIn = await KVStore.getBoolean(STORAGE_KEYS.LOGGED_IN, false)
    const currentToken = await KVStore.getString(STORAGE_KEYS.TOKEN, '')
    const refreshToken = await KVStore.getString(STORAGE_KEYS.REFRESH_TOKEN, '')

    if (!isLoggedIn || !currentToken || !refreshToken) {
      console.info('[HTTP] Startup auth prewarm skipped: session incomplete')
      return false
    }
    if (this.isRefreshing && this.refreshPromise) {
      console.info('[HTTP] Startup auth prewarm joined existing refresh flow')
      return (await this.refreshPromise) === 'success'
    }
    if (this.prewarmPromise) {
      console.info('[HTTP] Startup auth prewarm joined existing prewarm flow')
      return await this.prewarmPromise
    }

    this.prewarmPromise = this.doPrewarmAccessToken(refreshToken)
    try {
      return await this.prewarmPromise
    } finally {
      this.prewarmPromise = null
    }
  }

  async refreshTokenForRetry(): Promise<RefreshTokenOutcome> {
    return await this.tryRefreshToken()
  }

  /**
   * 尝试用 refreshToken 获取新 token
   */
  private async tryRefreshToken(): Promise<RefreshTokenOutcome> {
    await this.waitForPendingPrewarm()
    if (this.isRefreshing && this.refreshPromise) {
      return await this.refreshPromise
    }
    this.isRefreshing = true
    this.refreshPromise = this.doRefreshToken()
    try {
      return await this.refreshPromise
    } finally {
      this.isRefreshing = false
      this.refreshPromise = null
    }
  }

  private async doRefreshToken(): Promise<RefreshTokenOutcome> {
    try {
      const refreshToken = await KVStore.getString(STORAGE_KEYS.REFRESH_TOKEN)
      if (!refreshToken) {
        console.warn('[HTTP] Missing refresh token, cannot refresh access token')
        await this.clearAuthState()
        return 'invalid'
      }

      const refreshed = await this.fetchAndStoreRefreshedTokens(refreshToken, 'token refresh')
      if (!refreshed) {
        await this.clearAuthState()
        return 'invalid'
      }
      return 'success'
    } catch (err) {
      console.error(`[HTTP] Token refresh failed: ${JSON.stringify(err)}`)
      if (this.shouldKeepAuthStateOnRefreshFailure(err)) {
        console.warn('[HTTP] Refresh failed due to transient error, keeping auth state')
        return 'transient'
      }
      await this.clearAuthState()
      return 'invalid'
    }
  }

  private async doPrewarmAccessToken(refreshToken: string): Promise<boolean> {
    try {
      const refreshed = await this.fetchAndStoreRefreshedTokens(refreshToken, 'startup auth prewarm')
      if (!refreshed) {
        console.warn('[HTTP] Startup auth prewarm failed: refresh response missing token')
      }
      return refreshed
    } catch (err) {
      console.warn(`[HTTP] Startup auth prewarm skipped after failure: ${this.toLogText(err instanceof Error ? err.message : err)}`)
      return false
    }
  }

  private async fetchAndStoreRefreshedTokens(refreshToken: string, scene: string): Promise<boolean> {
    const body: RefreshTokenRequest = { refreshToken: refreshToken }
    const response = await this.post<Object>('/auth/refresh', body, { needToken: false })
    const data = this.unwrapData(response.data)
    const newToken = this.readString(data, ['token', 'jwtToken', 'accessToken', 'access_token'])
    const newRefreshToken = this.readString(data, ['refreshToken', 'refresh_token'])

    if (!newToken) {
      console.error(`[HTTP] ${scene} response missing token, data keys: ${this.joinKeys(data)}`)
      return false
    }

    await KVStore.put(STORAGE_KEYS.TOKEN, newToken)
    if (newRefreshToken) {
      await KVStore.put(STORAGE_KEYS.REFRESH_TOKEN, newRefreshToken)
    }
    console.info(
      `[HTTP] ${scene} succeeded, hasRotatedRefreshToken=${newRefreshToken ? 'true' : 'false'}`
    )
    return true
  }

  private async clearAuthState(event: AuthEvent = AuthEvent.TOKEN_EXPIRED): Promise<void> {
    await KVStore.put(STORAGE_KEYS.LOGGED_IN, false)
    await KVStore.delete(STORAGE_KEYS.TOKEN)
    await KVStore.delete(STORAGE_KEYS.REFRESH_TOKEN)
    authEventBus.emit(event)
  }

  /**
   * 转换请求方法
   */
  private convertMethod(method: HttpMethod): http.RequestMethod {
    switch (method) {
      case 'POST':
        return http.RequestMethod.POST
      case 'PUT':
        return http.RequestMethod.PUT
      case 'DELETE':
        return http.RequestMethod.DELETE
      case 'GET':
      default:
        return http.RequestMethod.GET
    }
  }

  /**
   * 构建查询字符串
   */
  private buildQueryString(params: Object): string {
    const record = params as Record<string, Object>
    const parts: string[] = []
    const keys = Object.keys(record)
    for (let index = 0; index < keys.length; index++) {
      const key = keys[index]
      const value = record[key]
      if (value !== undefined && value !== null) {
        parts.push(`${encodeURIComponent(key)}=${encodeURIComponent(String(value))}`)
      }
    }
    return parts.join('&')
  }

  private copyHeaders(source: Record<string, string>, target: Record<string, string>): void {
    const keys = Object.keys(source)
    for (let index = 0; index < keys.length; index++) {
      const key = keys[index]
      target[key] = source[key]
    }
  }

  private createEmptyResponse<T>(): ApiResponse<T> {
    const emptyRecord: Record<string, Object> = {}
    const response: ApiResponse<T> = {
      code: 0,
      message: 'success',
      data: emptyRecord as T
    }
    return response
  }

  private cloneConfigWithRetry(config: RequestConfig): RequestConfig {
    const c: RequestConfig = {
      url: config.url,
      method: config.method,
      data: config.data,
      headers: config.headers,
      timeout: config.timeout,
      needToken: config.needToken,
      baseUrl: config.baseUrl,
      _retried: true
    }
    return c
  }

  private createRequestConfig(url: string, method: HttpMethod, data?: Object | string,
    config?: Partial<RequestConfig>): RequestConfig {
    const requestConfig: RequestConfig = {
      url: url,
      method: method
    }
    if (data !== undefined) {
      requestConfig.data = data
    }
    if (!config) {
      return requestConfig
    }
    if (config.url !== undefined) {
      requestConfig.url = config.url
    }
    if (config.method !== undefined) {
      requestConfig.method = config.method
    }
    if (config.data !== undefined) {
      requestConfig.data = config.data
    }
    if (config.headers !== undefined) {
      requestConfig.headers = config.headers
    }
    if (config.timeout !== undefined) {
      requestConfig.timeout = config.timeout
    }
    if (config.needToken !== undefined) {
      requestConfig.needToken = config.needToken
    }
    if (config.baseUrl !== undefined) {
      requestConfig.baseUrl = config.baseUrl
    }
    return requestConfig
  }

  private createRefreshFailureError(outcome: RefreshTokenOutcome): HttpError {
    if (outcome === 'transient') {
      return new HttpError(-1, '网络异常，登录状态刷新失败，请稍后重试')
    }
    return new HttpError(401, '登录已失效，请重新登录')
  }

  private createDeviceKickedError(): HttpError {
    return new HttpError(401, '您的账号已在其他设备登录，请重新登录')
  }

  private shouldKeepAuthStateOnRefreshFailure(err: Object | string | null | undefined): boolean {
    if (err instanceof HttpError) {
      return err.code <= 0 || err.code === 408 || err.code === 429 || err.code >= 500
    }

    const errorText = (err instanceof Error ? err.message : this.toLogText(err || '')).toLowerCase()
    return errorText.includes('timeout') || errorText.includes('network') ||
      errorText.includes('connect') || errorText.includes('timed out') ||
      errorText.includes('socket') || errorText.includes('dns')
  }

  private unwrapData(value: Object | null | undefined): Record<string, Object> {
    let current = value
    for (let depth = 0; depth < 4; depth++) {
      if (!this.isRecord(current)) {
        break
      }
      const record = current as Record<string, Object>
      const nested = record['data']
      if (!nested || !this.isRecord(nested)) {
        return record
      }
      current = nested
    }
    return this.asRecord(current)
  }

  private readString(record: Record<string, Object>, keys: string[], defaultValue: string = ''): string {
    for (let index = 0; index < keys.length; index++) {
      const value = record[keys[index]]
      if (typeof value === 'string' && value.length > 0) {
        return value
      }
      if (typeof value === 'number' || typeof value === 'boolean') {
        return String(value)
      }
    }
    return defaultValue
  }

  private readNumber(record: Record<string, Object>, keys: string[], defaultValue: number = 0): number {
    for (let index = 0; index < keys.length; index++) {
      const value = record[keys[index]]
      if (typeof value === 'number') {
        return value
      }
      if (typeof value === 'string' && value.length > 0) {
        const parsed = Number(value)
        if (!isNaN(parsed)) {
          return parsed
        }
      }
    }
    return defaultValue
  }

  private async shouldRetryWithLatestToken(authorizationHeader?: string): Promise<boolean> {
    await this.waitForPendingPrewarm()
    if (!authorizationHeader || !authorizationHeader.startsWith('Bearer ')) {
      return false
    }
    const requestToken = authorizationHeader.substring(7)
    const latestToken = await KVStore.getString(STORAGE_KEYS.TOKEN, '')
    return !!requestToken && !!latestToken && requestToken !== latestToken
  }

  private async waitForPendingPrewarm(): Promise<void> {
    if (!this.prewarmPromise) {
      return
    }
    try {
      await this.prewarmPromise
    } catch (_err) {
      // ignore
    }
  }

  private isDeviceKicked(code: number, message: string): boolean {
    if (code === 4001) {
      return true
    }
    const normalized = (message || '').toLowerCase()
    const keywords = ['其他设备', '另一台设备', '被踢出', 'kicked', 'logged in elsewhere', 'logged in on another device']
    for (let index = 0; index < keywords.length; index++) {
      if (normalized.includes(keywords[index].toLowerCase())) {
        return true
      }
    }
    return false
  }

  private isRecord(value: Object | null | undefined): boolean {
    return typeof value === 'object' && value !== null && !Array.isArray(value)
  }

  private asRecord(value: Object | null | undefined): Record<string, Object> {
    if (this.isRecord(value)) {
      return value as Record<string, Object>
    }
    return {}
  }

  private joinKeys(record: Record<string, Object>): string {
    const keys = Object.keys(record)
    return keys.length > 0 ? keys.join(',') : '<empty>'
  }

  private shouldLogVerboseBody(url: string): boolean {
    if (url.includes('/activity-popups')) {
      return true
    }
    if (url.includes('/feedback')) {
      return true
    }
    return url.includes('/documents/') && (url.includes('/formats') || url.includes('/export?format=') || url.includes('/copy') || url.includes('/detail'))
  }

  private toLogText(value: Object | string): string {
    try {
      const text = typeof value === 'string' ? value : JSON.stringify(value)
      if (!text) {
        return '<empty>'
      }
      return text.length > 1600 ? `${text.substring(0, 1600)}...(truncated)` : text
    } catch (err) {
      return `<unserializable:${JSON.stringify(err)}>`
    }
  }
}

// 导出默认实例
export const httpClient = HttpClient.getInstance()
