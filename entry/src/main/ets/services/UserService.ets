/**
 * 用户服务
 */
import { httpClient } from '../common/http/HttpClient'
import { UserInfo } from './SessionManager'
import { RemoteDataHelper } from './RemoteDataHelper'

export class UserService {
  private static instance: UserService | null = null

  static getInstance(): UserService {
    if (!UserService.instance) {
      UserService.instance = new UserService()
    }
    return UserService.instance
  }

  async getUserDetail(): Promise<UserInfo> {
    console.info('[UserService] calling GET /user/detail')
    const response = await httpClient.get<Object>('/user/detail')
    console.info(`[UserService] response code=${response.code}, message=${response.message}`)
    console.info(`[UserService] raw response.data=${JSON.stringify(response.data)}`)
    console.info(`[UserService] response data keys: ${response.data ? Object.keys(response.data as Record<string, Object>).join(',') : 'null'}`)

    const root = RemoteDataHelper.asRecord(response.data)
    const data = RemoteDataHelper.unwrapData(response.data)
    console.info(`[UserService] unwrapped data keys: ${Object.keys(data).join(',')}`)
    const nestedUser = RemoteDataHelper.readRecord(data, ['user'])
    const source = nestedUser || data
    console.info(
      `[UserService] root vip fields: vipExpireAt=${RemoteDataHelper.readString(root, ['vipExpireAt'])}, ` +
      `vipExpireTime=${RemoteDataHelper.readString(root, ['vipExpireTime'])}, ` +
      `vip_expire_at=${RemoteDataHelper.readString(root, ['vip_expire_at'])}, ` +
      `vip_expire_time=${RemoteDataHelper.readString(root, ['vip_expire_time'])}`
    )
    console.info(
      `[UserService] source vip fields: vipExpireAt=${RemoteDataHelper.readString(source, ['vipExpireAt'])}, ` +
      `vipExpireTime=${RemoteDataHelper.readString(source, ['vipExpireTime'])}, ` +
      `vip_expire_at=${RemoteDataHelper.readString(source, ['vip_expire_at'])}, ` +
      `vip_expire_time=${RemoteDataHelper.readString(source, ['vip_expire_time'])}`
    )

    const userInfo: UserInfo = {
      id: RemoteDataHelper.readNumber(source, ['id']),
      phone: RemoteDataHelper.readString(source, ['phone']),
      nickname: RemoteDataHelper.readString(source, ['nickname'], '光影扫描用户'),
      avatar: RemoteDataHelper.readString(source, ['avatar', 'avatarUrl', 'avatar_url']),
      vipLevel: RemoteDataHelper.readNumber(source, ['vipLevel', 'vip_level']),
      vipExpireAt: RemoteDataHelper.readString(source, ['vipExpireAt', 'vipExpireTime', 'vip_expire_at', 'vip_expire_time']),
      storageUsed: RemoteDataHelper.readNumber(source, ['storageUsed', 'storage_used']),
      storageTotal: RemoteDataHelper.readNumber(source, ['storageTotal', 'storage_total']),
      totalScanCount: RemoteDataHelper.readNumber(source, ['totalScanCount', 'total_scan_count']),
      favoriteCount: RemoteDataHelper.readNumber(source, ['favoriteCount', 'favorite_count']),
      inviteCode: RemoteDataHelper.readString(source, ['inviteCode', 'invite_code']),
      createdAt: RemoteDataHelper.readString(source, ['createdAt', 'created_at'])
    }

    console.info(
      `[UserService] parsed user: id=${userInfo.id}, nickname=${userInfo.nickname}, ` +
      `vipLevel=${userInfo.vipLevel}, vipExpireAt=${userInfo.vipExpireAt}, avatar=${userInfo.avatar ? 'HAS' : 'EMPTY'}`
    )
    return userInfo
  }

  /**
   * 更新用户昵称
   * 对齐安卓端 PUT /user/profile
   */
  async updateNickname(nickname: string): Promise<void> {
    console.info(`[UserService] calling PUT /user/profile, nickname=${nickname}`)
    const req: UpdateNicknameRequest = { nickname: nickname }
    await httpClient.put('/user/profile', req)
    console.info('[UserService] updateNickname success')
  }

  /**
   * 更新用户头像
   * 对齐安卓端 PUT /user/detail
   */
  async updateAvatar(avatar: string): Promise<void> {
    console.info(`[UserService] calling PUT /user/detail, avatar=${avatar ? 'HAS' : 'EMPTY'}`)
    const req: UpdateAvatarRequest = { avatar: avatar }
    await httpClient.put('/user/detail', req)
    console.info('[UserService] updateAvatar success')
  }
}

interface UpdateNicknameRequest {
  nickname: string
}

interface UpdateAvatarRequest {
  avatar: string
}

export const userService = UserService.getInstance()
