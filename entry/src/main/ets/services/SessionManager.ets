/**
 * 会话管理器
 * 管理用户登录状态、Token、用户信息等
 * 基于 KVStore (Preferences) 实现持久化
 */
import { STORAGE_KEYS } from '../common/Constants'
import { KVStore } from '../common/storage/KVStore'
import { httpClient } from '../common/http/HttpClient'
import { AuthEvent, authEventBus } from '../common/auth/AuthEventBus'

/**
 * 用户信息接口
 */
export interface UserInfo {
  id: number
  phone: string
  nickname: string
  avatar: string
  vipLevel: number
  vipExpireAt: string
  storageUsed: number
  storageTotal: number
  totalScanCount: number
  favoriteCount: number
  inviteCode?: string
  createdAt?: string
}

class VipExpireDateParts {
  year: number
  month: number
  day: number

  constructor(year: number, month: number, day: number) {
    this.year = year
    this.month = month
    this.day = day
  }
}

/**
 * 会话管理器
 */
export class SessionManager {
  private static instance: SessionManager | null = null

  private constructor() {}

  static getInstance(): SessionManager {
    if (!SessionManager.instance) {
      SessionManager.instance = new SessionManager()
    }
    return SessionManager.instance
  }

  /**
   * 检查是否已登录
   */
  async isLoggedIn(): Promise<boolean> {
    return await KVStore.getBoolean(STORAGE_KEYS.LOGGED_IN, false)
  }

  /**
   * 设置登录状态
   */
  async setLoggedIn(value: boolean): Promise<void> {
    await KVStore.put(STORAGE_KEYS.LOGGED_IN, value)
  }

  /**
   * 检查隐私政策是否已同意
   */
  async isPrivacyAccepted(): Promise<boolean> {
    return await KVStore.getBoolean(STORAGE_KEYS.PRIVACY_ACCEPTED, false)
  }

  /**
   * 设置隐私政策同意状态
   */
  async acceptPrivacy(): Promise<void> {
    await KVStore.put(STORAGE_KEYS.PRIVACY_ACCEPTED, true)
    await KVStore.put(STORAGE_KEYS.PRIVACY_AGREED, true)
  }

  /**
   * 保存 Token
   */
  async saveToken(token: string): Promise<void> {
    await KVStore.put(STORAGE_KEYS.TOKEN, token)
  }

  /**
   * 获取 Token
   */
  async getToken(): Promise<string> {
    return await KVStore.getString(STORAGE_KEYS.TOKEN, '')
  }

  /**
   * 保存刷新 Token
   */
  async saveRefreshToken(refreshToken: string): Promise<void> {
    await KVStore.put(STORAGE_KEYS.REFRESH_TOKEN, refreshToken)
  }

  /**
   * 获取刷新 Token
   */
  async getRefreshToken(): Promise<string> {
    return await KVStore.getString(STORAGE_KEYS.REFRESH_TOKEN, '')
  }

  /**
   * 保存用户 ID
   */
  async saveUserId(userId: number): Promise<void> {
    await KVStore.put(STORAGE_KEYS.USER_ID, userId)
  }

  /**
   * 获取用户 ID
   */
  async getUserId(): Promise<number> {
    return await KVStore.getNumber(STORAGE_KEYS.USER_ID, 0)
  }

  /**
   * 保存用户手机号
   */
  async saveUserPhone(phone: string): Promise<void> {
    const normalizedPhone = this.normalizePhone(phone)
    await KVStore.put(STORAGE_KEYS.USER_PHONE, normalizedPhone)
    // 同步更新缓存对象
    const cached = await KVStore.getObject<UserInfo>(STORAGE_KEYS.USER_INFO)
    if (cached) {
      cached.phone = normalizedPhone
      await KVStore.putObject(STORAGE_KEYS.USER_INFO, cached)
    }
  }

  /**
   * 获取用户手机号
   */
  async getUserPhone(): Promise<string> {
    return await KVStore.getString(STORAGE_KEYS.USER_PHONE, '')
  }

  /**
   * 获取脱敏手机号
   */
  async getMaskedPhone(): Promise<string> {
    return this.maskPhone(await this.getUserPhone())
  }

  /**
   * 保存用户昵称
   */
  async saveUserNickname(nickname: string): Promise<void> {
    await KVStore.put(STORAGE_KEYS.USER_NICKNAME, nickname)
    // 同步更新缓存对象
    const cached = await KVStore.getObject<UserInfo>(STORAGE_KEYS.USER_INFO)
    if (cached) {
      cached.nickname = nickname
      await KVStore.putObject(STORAGE_KEYS.USER_INFO, cached)
    }
  }

  /**
   * 获取用户昵称
   */
  async getUserNickname(): Promise<string> {
    return await KVStore.getString(STORAGE_KEYS.USER_NICKNAME, '')
  }

  /**
   * 保存用户头像
   */
  async saveUserAvatar(avatar: string): Promise<void> {
    await KVStore.put(STORAGE_KEYS.USER_AVATAR, avatar)
  }

  /**
   * 获取用户头像
   */
  async getUserAvatar(): Promise<string> {
    return await KVStore.getString(STORAGE_KEYS.USER_AVATAR, '')
  }

  /**
   * 保存 VIP 等级
   */
  async saveUserVipLevel(vipLevel: number): Promise<void> {
    await KVStore.put(STORAGE_KEYS.USER_VIP_LEVEL, vipLevel)
  }

  /**
   * 获取 VIP 等级
   */
  async getUserVipLevel(): Promise<number> {
    return await KVStore.getNumber(STORAGE_KEYS.USER_VIP_LEVEL, 0)
  }

  /**
   * 判断是否是 VIP
   */
  async isVip(): Promise<boolean> {
    return (await this.getUserVipLevel()) > 0
  }

  /**
   * 获取 VIP 名称
   */
  async getVipName(): Promise<string> {
    const vipLevel = await this.getUserVipLevel()
    switch (vipLevel) {
      case 1:
        return '月度VIP'
      case 2:
        return '年度VIP'
      case 3:
        return '永久VIP'
      default:
        return '普通用户'
    }
  }

  /**
   * 保存 VIP 到期时间
   */
  async saveUserVipExpire(vipExpire: string): Promise<void> {
    await KVStore.put(STORAGE_KEYS.USER_VIP_EXPIRE, vipExpire)
  }

  /**
   * 获取 VIP 到期时间
   */
  async getUserVipExpire(): Promise<string> {
    return await KVStore.getString(STORAGE_KEYS.USER_VIP_EXPIRE, '')
  }

  /**
   * 保存存储空间信息
   */
  async saveStorageInfo(used: number, total: number): Promise<void> {
    await KVStore.put(STORAGE_KEYS.STORAGE_USED, used)
    await KVStore.put(STORAGE_KEYS.STORAGE_TOTAL, total)
  }

  /**
   * 获取已使用存储空间
   */
  async getStorageUsed(): Promise<number> {
    return await KVStore.getNumber(STORAGE_KEYS.STORAGE_USED, 0)
  }

  /**
   * 获取总存储空间
   */
  async getStorageTotal(): Promise<number> {
    return await KVStore.getNumber(STORAGE_KEYS.STORAGE_TOTAL, 0)
  }

  /**
   * 保存完整用户信息
   */
  async saveUserInfo(userInfo: UserInfo): Promise<void> {
    const normalized = this.normalizeUserInfo(userInfo)
    console.info(
      `[SessionManager] saveUserInfo normalized: id=${normalized.id}, vipLevel=${normalized.vipLevel}, ` +
      `vipExpireAt=${normalized.vipExpireAt}`
    )

    await this.saveUserId(normalized.id)
    await this.saveUserPhone(normalized.phone)
    await this.saveUserNickname(normalized.nickname)
    await this.saveUserAvatar(normalized.avatar)
    await this.saveUserVipLevel(normalized.vipLevel)
    await this.saveUserVipExpire(normalized.vipExpireAt)
    await this.saveStorageInfo(normalized.storageUsed, normalized.storageTotal)
    if (normalized.inviteCode) {
      await KVStore.put(STORAGE_KEYS.INVITE_CODE, normalized.inviteCode)
    }
    await KVStore.putObject(STORAGE_KEYS.USER_INFO, normalized)
  }

  /**
   * 获取完整用户信息
   */
  async getUserInfo(): Promise<UserInfo | null> {
    if (!(await this.isLoggedIn())) {
      return null
    }

    const cached = await KVStore.getObject<UserInfo>(STORAGE_KEYS.USER_INFO)
    if (cached) {
      const normalizedCached = this.normalizeUserInfo(cached)
      console.info(
        `[SessionManager] getUserInfo cache hit: id=${normalizedCached.id}, vipLevel=${normalizedCached.vipLevel}, ` +
        `vipExpireAt=${normalizedCached.vipExpireAt}`
      )
      return normalizedCached
    }

    const fallbackUserInfo = this.createUserInfo(
      await this.getUserId(),
      await this.getUserPhone(),
      await this.getUserNickname(),
      await this.getUserAvatar(),
      await this.getUserVipLevel(),
      await this.getUserVipExpire(),
      await this.getStorageUsed(),
      await this.getStorageTotal(),
      0,
      0
    )
    console.info(
      `[SessionManager] getUserInfo fallback: id=${fallbackUserInfo.id}, vipLevel=${fallbackUserInfo.vipLevel}, ` +
      `vipExpireAt=${fallbackUserInfo.vipExpireAt}`
    )
    return fallbackUserInfo
  }

  /**
   * 登录成功处理
   */
  async onLoginSuccess(token: string, userId: number, refreshToken?: string): Promise<void> {
    await this.saveToken(token)
    await this.saveUserId(userId)
    if (refreshToken) {
      await this.saveRefreshToken(refreshToken)
    } else {
      console.warn('[SessionManager] onLoginSuccess without refreshToken, auto refresh will be unavailable')
    }
    await this.setLoggedIn(true)
  }

  /**
   * 保存完整登录会话
   */
  async saveAuthSession(token: string, refreshToken: string, userInfo: UserInfo): Promise<void> {
    await this.saveToken(token)
    await this.saveRefreshToken(refreshToken)
    await this.saveUserInfo(userInfo)
    await this.setLoggedIn(true)
  }

  /**
   * 更新 VIP 状态
   */
  async updateVipStatus(vipLevel: number, vipExpireTime: string): Promise<void> {
    await this.saveUserVipLevel(vipLevel)
    await this.saveUserVipExpire(vipExpireTime)
    const userInfo = await this.getUserInfo()
    if (userInfo) {
      const updatedUser = this.createUserInfo(
        userInfo.id,
        userInfo.phone,
        userInfo.nickname,
        userInfo.avatar,
        vipLevel,
        vipExpireTime,
        userInfo.storageUsed,
        userInfo.storageTotal,
        userInfo.totalScanCount,
        userInfo.favoriteCount,
        userInfo.inviteCode,
        userInfo.createdAt
      )
      await this.saveUserInfo(updatedUser)
    }
  }

  /**
   * 退出登录
   */
  async logout(): Promise<void> {
    // 通知服务端登出（失败不阻塞）
    try {
      await httpClient.post('/auth/logout')
    } catch (_e) {
      console.warn('[SessionManager] logout API call failed, proceeding with local cleanup')
    }

    await KVStore.delete(STORAGE_KEYS.LOGGED_IN)
    await KVStore.delete(STORAGE_KEYS.TOKEN)
    await KVStore.delete(STORAGE_KEYS.REFRESH_TOKEN)
    await KVStore.delete(STORAGE_KEYS.USER_INFO)
    await KVStore.delete(STORAGE_KEYS.USER_ID)
    await KVStore.delete(STORAGE_KEYS.USER_PHONE)
    await KVStore.delete(STORAGE_KEYS.USER_NICKNAME)
    await KVStore.delete(STORAGE_KEYS.USER_AVATAR)
    await KVStore.delete(STORAGE_KEYS.USER_VIP_LEVEL)
    await KVStore.delete(STORAGE_KEYS.USER_VIP_EXPIRE)
    await KVStore.delete(STORAGE_KEYS.STORAGE_USED)
    await KVStore.delete(STORAGE_KEYS.STORAGE_TOTAL)
    await KVStore.delete(STORAGE_KEYS.INVITE_CODE)
    authEventBus.emit(AuthEvent.LOGOUT)
  }

  /**
   * 规范化手机号，去掉国家码和空白字符
   */
  private normalizePhone(phone: string): string {
    let trimmed = (phone || '').replace(/\s+/g, '')
    if (trimmed.startsWith('+86')) {
      trimmed = trimmed.substring(3)
    } else if (trimmed.startsWith('86') && trimmed.length > 11) {
      trimmed = trimmed.substring(2)
    }
    return trimmed
  }

  /**
   * 手机号脱敏
   */
  public maskPhone(phone: string): string {
    if (phone.length >= 11) {
      return phone.substring(0, 3) + '****' + phone.substring(7)
    }
    return phone
  }

  private normalizeUserInfo(userInfo: UserInfo): UserInfo {
    return this.createUserInfo(
      userInfo.id,
      userInfo.phone || '',
      userInfo.nickname || '',
      userInfo.avatar || '',
      userInfo.vipLevel || 0,
      userInfo.vipExpireAt || '',
      userInfo.storageUsed || 0,
      userInfo.storageTotal || 0,
      userInfo.totalScanCount || 0,
      userInfo.favoriteCount || 0,
      userInfo.inviteCode,
      userInfo.createdAt
    )
  }

  private createUserInfo(id: number, phone: string, nickname: string, avatar: string, vipLevel: number,
    vipExpireAt: string, storageUsed: number, storageTotal: number, totalScanCount: number,
    favoriteCount: number, inviteCode?: string, createdAt?: string): UserInfo {
    const userInfo: UserInfo = {
      id: id,
      phone: this.normalizePhone(phone),
      nickname: nickname,
      avatar: avatar,
      vipLevel: vipLevel,
      vipExpireAt: vipExpireAt,
      storageUsed: storageUsed,
      storageTotal: storageTotal,
      totalScanCount: totalScanCount,
      favoriteCount: favoriteCount
    }
    if (inviteCode) {
      userInfo.inviteCode = inviteCode
    }
    if (createdAt) {
      userInfo.createdAt = createdAt
    }
    return userInfo
  }

  /**
   * 格式化 VIP 到期日期
   */
  formatVipExpireDate(isoDate: string): string {
    const parts = this.parseVipExpireDateParts(isoDate)
    if (!parts) {
      console.info(`[SessionManager] formatVipExpireDate raw=${isoDate}, result=永久有效`)
      return '永久有效'
    }
    const formatted = `有效期至${parts.year}年${parts.month}月${parts.day}日`
    console.info(`[SessionManager] formatVipExpireDate raw=${isoDate}, result=${formatted}`)
    return formatted
  }

  private parseVipExpireDateParts(rawDate: string): VipExpireDateParts | null {
    if (!rawDate) {
      return null
    }

    const normalized = rawDate.trim()
    if (!normalized || normalized === '0' || normalized.toLowerCase() === 'null') {
      return null
    }

    const explicitDateMatch = normalized.match(/(\d{4})[-/.年](\d{1,2})[-/.月](\d{1,2})/)
    if (explicitDateMatch) {
      const year = Number(explicitDateMatch[1])
      const month = Number(explicitDateMatch[2])
      const day = Number(explicitDateMatch[3])
      if (this.isValidDateParts(year, month, day)) {
        return new VipExpireDateParts(year, month, day)
      }
    }

    const compactDateMatch = normalized.match(/^(\d{4})(\d{2})(\d{2})$/)
    if (compactDateMatch) {
      const year = Number(compactDateMatch[1])
      const month = Number(compactDateMatch[2])
      const day = Number(compactDateMatch[3])
      if (this.isValidDateParts(year, month, day)) {
        return new VipExpireDateParts(year, month, day)
      }
    }

    const numericValue = Number(normalized)
    if (!isNaN(numericValue) && numericValue > 0) {
      const timestamp = Math.abs(numericValue) < 100000000000 ? numericValue * 1000 : numericValue
      const date = new Date(timestamp)
      if (!isNaN(date.getTime())) {
        return this.createVipExpireDatePartsFromDate(date)
      }
    }

    try {
      const date = new Date(normalized.includes(' ') ? normalized.replace(' ', 'T') : normalized)
      if (!isNaN(date.getTime())) {
        return this.createVipExpireDatePartsFromDate(date)
      }
    } catch (_e) {
      return null
    }

    return null
  }

  private isValidDateParts(year: number, month: number, day: number): boolean {
    if (year < 1900 || month < 1 || month > 12 || day < 1 || day > 31) {
      return false
    }

    const date = new Date(year, month - 1, day)
    return date.getFullYear() === year && date.getMonth() === month - 1 && date.getDate() === day
  }

  private createVipExpireDatePartsFromDate(date: Date): VipExpireDateParts {
    return new VipExpireDateParts(
      date.getFullYear(),
      date.getMonth() + 1,
      date.getDate()
    )
  }
}

export const sessionManager = SessionManager.getInstance()
