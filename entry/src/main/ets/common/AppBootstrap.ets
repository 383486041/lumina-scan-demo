/**
 * 应用初始化器
 * 统一初始化 KV、RDB 和文件目录，供页面和服务复用
 */
import { common } from '@kit.AbilityKit'
import { FileHelper } from './storage/FileHelper'
import { KVStore } from './storage/KVStore'
import { RDBHelper } from './storage/RDBHelper'
import { httpClient } from './http/HttpClient'
import { ossService } from '../services/OssService'
import { phoneAuthManager } from '../services/PhoneAuthManager'
import { initAnalyticsAfterPrivacyConsent } from '../abilityStage/MyAbilityStage'

export class AppBootstrap {
  private static context: common.UIAbilityContext | null = null
  private static initPromise: Promise<void> | null = null
  private static credentialWarmupStarted: boolean = false

  static init(context: common.UIAbilityContext): Promise<void> {
    if (AppBootstrap.initPromise) {
      return AppBootstrap.initPromise
    }

    AppBootstrap.context = context
    FileHelper.init(context)

    AppBootstrap.initPromise = Promise.all([
      KVStore.init(context),
      RDBHelper.init(context),
      FileHelper.initAppDirectories()
    ]).then(async () => {
      // 隐私协议同意后初始化一键登录 SDK（与安卓 SyncApplication 一致）
      try {
        const accepted = await KVStore.getBoolean('privacy_accepted', false)
        if (accepted && AppBootstrap.context) {
          initAnalyticsAfterPrivacyConsent()
          phoneAuthManager.init(AppBootstrap.context)
        }
      } catch (_e) {
        // ignore
      }

      AppBootstrap.startCredentialWarmup()
    })

    return AppBootstrap.initPromise
  }

  static async ensureReady(): Promise<void> {
    if (!AppBootstrap.initPromise) {
      if (!AppBootstrap.context) {
        throw new Error('[AppBootstrap] App context is not initialized.')
      }
      await AppBootstrap.init(AppBootstrap.context)
      return
    }
    await AppBootstrap.initPromise
  }

  static getContext(): common.UIAbilityContext {
    if (!AppBootstrap.context) {
      throw new Error('[AppBootstrap] App context is not initialized.')
    }
    return AppBootstrap.context
  }

  private static startCredentialWarmup(): void {
    if (AppBootstrap.credentialWarmupStarted) {
      return
    }
    AppBootstrap.credentialWarmupStarted = true

    Promise.resolve().then(async () => {
      await httpClient.prewarmAccessToken()
      await ossService.prewarmCredentials()
    }).catch((err: Object) => {
      const errorMessage = err instanceof Error ? err.message : JSON.stringify(err)
      console.warn(`[AppBootstrap] credential warmup failed: ${errorMessage}`)
    })
  }
}
