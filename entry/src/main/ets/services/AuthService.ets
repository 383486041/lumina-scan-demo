/**
 * 认证服务
 */
import { deviceInfo } from '@kit.BasicServicesKit'
import { util } from '@kit.ArkTS'
import { APP_VERSION, STORAGE_KEYS } from '../common/Constants'
import { httpClient } from '../common/http/HttpClient'
import { KVStore } from '../common/storage/KVStore'
import { RemoteDataHelper } from './RemoteDataHelper'

export interface AuthLoginResult {
  token: string
  refreshToken: string
  userId: number
  /** 登录响应中携带的用户信息（可选，不是所有后端都会返回） */
  nickname?: string
  avatar?: string
  phone?: string
}

interface SendSmsCodeRequest {
  phone: string
  type: string
}

interface LoginDeviceInfo {
  platform: string
  deviceName: string
  deviceModel: string
  osVersion: string
  appVersion: string
  deviceId: string
}

interface SmsLoginRequest {
  phone: string
  code: string
  deviceId: string
  deviceName: string
  deviceType: string
  deviceModel: string
  platform: string
  deviceInfo: LoginDeviceInfo
}

interface OneClickLoginRequest {
  accessToken: string
  uuid: string
  deviceInfo: LoginDeviceInfo
}

export class AuthService {
  private static instance: AuthService | null = null

  static getInstance(): AuthService {
    if (!AuthService.instance) {
      AuthService.instance = new AuthService()
    }
    return AuthService.instance
  }

  async sendSmsCode(phone: string): Promise<void> {
    const request: SendSmsCodeRequest = {
      phone: phone,
      type: 'login'
    }
    await httpClient.post('/auth/sms/send', request, {
      needToken: false
    })
  }

  async loginBySms(phone: string, code: string): Promise<AuthLoginResult> {
    const devId = await this.getOrCreateDeviceId()
    const devName = deviceInfo.brand || 'HarmonyOS'
    const devModel = deviceInfo.productModel || 'Harmony Device'
    const osVersion = deviceInfo.osFullName || 'HarmonyOS'

    const devInfo: LoginDeviceInfo = {
      platform: 'harmony',
      deviceName: devName,
      deviceModel: devModel,
      osVersion: osVersion,
      appVersion: APP_VERSION,
      deviceId: devId
    }
    const request: SmsLoginRequest = {
      phone: phone,
      code: code,
      deviceId: devId,
      deviceName: devName,
      deviceType: 'HarmonyOS',
      deviceModel: devModel,
      platform: 'harmony',
      deviceInfo: devInfo
    }
    const response = await httpClient.post<Object>('/auth/login/sms', request, {
      needToken: false
    })

    console.info(`[AuthService] login response code: ${response.code}, message: ${response.message}`)
    console.info(`[AuthService] login response data keys: ${response.data ? Object.keys(response.data as Record<string, Object>).join(',') : 'null'}`)

    const data = RemoteDataHelper.unwrapData(response.data)
    console.info(`[AuthService] unwrapped data keys: ${Object.keys(data).join(',')}`)

    const user = RemoteDataHelper.readRecord(data, ['user'])
    const token = this.readAccessToken(data)
    const refreshToken = this.readRefreshToken(data)
    const userId = RemoteDataHelper.readNumber(data, ['userId', 'id'], user ? RemoteDataHelper.readNumber(user, ['id']) : 0)

    console.info(
      `[AuthService] parsed: token=${token ? token.substring(0, 15) + '...' : 'EMPTY'}, ` +
      `userId=${userId}, hasRefreshToken=${refreshToken ? 'true' : 'false'}, hasUser=${!!user}`
    )
    if (!refreshToken) {
      console.warn(`[AuthService] login response missing refreshToken, data keys: ${Object.keys(data).join(',')}`)
    }

    if (!token || userId <= 0) {
      throw new Error('登录结果缺少 token 或 userId')
    }

    // 从登录响应或嵌套 user 对象中提取用户信息
    const source = user || data
    const nickname = RemoteDataHelper.readString(source, ['nickname', 'userName', 'user_name'])
    const avatar = RemoteDataHelper.readString(source, ['avatar', 'avatarUrl', 'avatar_url'])
    const userPhone = RemoteDataHelper.readString(source, ['phone'], phone)

    console.info(`[AuthService] user info from login: nickname=${nickname}, avatar=${avatar ? 'HAS' : 'EMPTY'}, phone=${userPhone}`)

    return {
      token: token,
      refreshToken: refreshToken,
      userId: userId,
      nickname: nickname || undefined,
      avatar: avatar || undefined,
      phone: userPhone || phone
    }
  }

  /**
   * 一键登录（阿里云号码认证）
   * 对照安卓 PhoneLoginActivityNew.requestOneClickLogin 移植
   * @param accessToken SDK 获取的 token
   */
  async loginByOneClick(accessToken: string): Promise<AuthLoginResult> {
    const devId = await this.getOrCreateDeviceId()
    const devName = deviceInfo.brand || 'HarmonyOS'
    const devModel = deviceInfo.productModel || 'Harmony Device'
    const osVersion = deviceInfo.osFullName || 'HarmonyOS'

    const devInfo: LoginDeviceInfo = {
      platform: 'harmony',
      deviceName: devName,
      deviceModel: devModel,
      osVersion: osVersion,
      appVersion: APP_VERSION,
      deviceId: devId
    }
    const request: OneClickLoginRequest = {
      accessToken: accessToken,
      uuid: devId,
      deviceInfo: devInfo
    }

    const response = await httpClient.post<Object>('/auth/login/oneclick', request, {
      needToken: false
    })

    console.info(`[AuthService] oneclick login response code: ${response.code}, message: ${response.message}`)

    const data = RemoteDataHelper.unwrapData(response.data)
    const user = RemoteDataHelper.readRecord(data, ['user'])
    const token = this.readAccessToken(data)
    const refreshToken = this.readRefreshToken(data)
    const userId = RemoteDataHelper.readNumber(data, ['userId', 'id'], user ? RemoteDataHelper.readNumber(user, ['id']) : 0)

    console.info(
      `[AuthService] oneclick parsed: token=${token ? token.substring(0, 15) + '...' : 'EMPTY'}, ` +
      `userId=${userId}, hasRefreshToken=${refreshToken ? 'true' : 'false'}`
    )
    if (!refreshToken) {
      console.warn(`[AuthService] oneclick login response missing refreshToken, data keys: ${Object.keys(data).join(',')}`)
    }

    if (!token || userId <= 0) {
      throw new Error('一键登录结果缺少 token 或 userId')
    }

    const source = user || data
    const nickname = RemoteDataHelper.readString(source, ['nickname', 'userName', 'user_name'])
    const avatar = RemoteDataHelper.readString(source, ['avatar', 'avatarUrl', 'avatar_url'])
    const userPhone = RemoteDataHelper.readString(source, ['phone'])

    return {
      token: token,
      refreshToken: refreshToken,
      userId: userId,
      nickname: nickname || undefined,
      avatar: avatar || undefined,
      phone: userPhone || undefined
    }
  }

  private async getOrCreateDeviceId(): Promise<string> {
    const existing = await KVStore.getString(STORAGE_KEYS.DEVICE_ID)
    if (existing) {
      return existing
    }
    const newId = util.generateRandomUUID(true)
    await KVStore.put(STORAGE_KEYS.DEVICE_ID, newId)
    return newId
  }

  private readAccessToken(data: Record<string, Object>): string {
    return RemoteDataHelper.readString(data, ['token', 'jwtToken', 'accessToken', 'access_token'])
  }

  private readRefreshToken(data: Record<string, Object>): string {
    return RemoteDataHelper.readString(data, ['refreshToken', 'refresh_token'])
  }
}

export const authService = AuthService.getInstance()
