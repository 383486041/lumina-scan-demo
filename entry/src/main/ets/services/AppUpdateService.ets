import { bundleManager } from '@kit.AbilityKit'
import { httpClient } from '../common/http/HttpClient'
import { RemoteDataHelper } from './RemoteDataHelper'

export interface LocalAppInfo {
  versionName: string
  versionCode: number
}

export interface AppUpdateInfo {
  hasUpdate: boolean
  latestVersionName: string
  latestVersionCode: number
  downloadUrl: string
  releaseNotes: string
  forceUpdate: boolean
}

class UpdateCheckQuery {
  // 后端当前只开放 android 平台枚举，Harmony 端暂时复用同一版本通道。
  platform: string = 'android'
  version: string = ''

  constructor(localInfo: LocalAppInfo) {
    this.version = localInfo.versionName
  }
}

class AppUpdateService {
  private readonly updateCheckPath: string = '/app/check-update'

  async getLocalAppInfo(): Promise<LocalAppInfo> {
    const bundleInfo = await bundleManager.getBundleInfoForSelf(bundleManager.BundleFlag.GET_BUNDLE_INFO_DEFAULT)
    const localInfo: LocalAppInfo = {
      versionName: bundleInfo.versionName || '',
      versionCode: bundleInfo.versionCode || 0
    }
    return localInfo
  }

  async checkUpdate(localInfo: LocalAppInfo): Promise<AppUpdateInfo> {
    const query = new UpdateCheckQuery(localInfo)
    const response = await httpClient.get<Object>(this.updateCheckPath, query, { needToken: false })
    const record = RemoteDataHelper.unwrapData(response.data)
    return this.parseUpdateInfo(record, localInfo)
  }

  private parseUpdateInfo(record: Record<string, Object>, localInfo: LocalAppInfo): AppUpdateInfo {
    const latestVersionName = RemoteDataHelper.readString(record,
      ['latestVersion', 'latestVersionName', 'versionName', 'latest_version_name', 'version', 'appVersion'],
      localInfo.versionName)
    const latestVersionCode = RemoteDataHelper.readNumber(record,
      ['latestVersionCode', 'versionCode', 'latest_version_code', 'build', 'buildNumber'], localInfo.versionCode)
    const downloadUrl = RemoteDataHelper.readString(record,
      ['downloadUrl', 'download_url', 'url', 'updateUrl', 'update_url', 'installUrl'], '')
    const releaseNotes = RemoteDataHelper.readString(record,
      ['releaseNotes', 'release_notes', 'description', 'content', 'desc', 'changelog'], '')
    const forceUpdate = RemoteDataHelper.readBoolean(record,
      ['forceUpdate', 'force_update', 'force', 'mandatory'], false)
    const explicitHasUpdate = RemoteDataHelper.readBoolean(record,
      ['hasUpdate', 'has_update', 'needUpdate', 'need_update', 'updateAvailable'], false)

    const hasNewerCode = latestVersionCode > localInfo.versionCode
    const hasNewerName = this.compareVersionName(latestVersionName, localInfo.versionName) > 0
    const updateInfo: AppUpdateInfo = {
      hasUpdate: explicitHasUpdate || hasNewerCode || hasNewerName,
      latestVersionName: latestVersionName,
      latestVersionCode: latestVersionCode,
      downloadUrl: downloadUrl,
      releaseNotes: releaseNotes,
      forceUpdate: forceUpdate
    }
    return updateInfo
  }

  private compareVersionName(left: string, right: string): number {
    const leftParts = left.split('.')
    const rightParts = right.split('.')
    let maxLength = leftParts.length
    if (rightParts.length > maxLength) {
      maxLength = rightParts.length
    }

    for (let index = 0; index < maxLength; index++) {
      const leftValue = this.readVersionPart(leftParts, index)
      const rightValue = this.readVersionPart(rightParts, index)
      if (leftValue > rightValue) {
        return 1
      }
      if (leftValue < rightValue) {
        return -1
      }
    }
    return 0
  }

  private readVersionPart(parts: string[], index: number): number {
    if (index >= parts.length) {
      return 0
    }
    const parsed = Number(parts[index])
    if (isNaN(parsed)) {
      return 0
    }
    return parsed
  }
}

export const appUpdateService = new AppUpdateService()
