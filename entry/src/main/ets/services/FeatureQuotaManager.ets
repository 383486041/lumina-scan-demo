/**
 * 功能限额管理：VIP 拦截提示
 */
import { sessionManager } from './SessionManager'
import { featureQuotaService, FeatureKey, FeatureQuota } from './FeatureQuotaService'
import { ActivityPopupDialog } from '../common/components/ActivityPopupDialog'
import { ActivityPopupItem, ActivityPopupLinkAction } from './ActivityPopupService'
import { activityPopupService } from './ActivityPopupService'
import { ToastUtil } from '../common/components/ToastUtil'
import { RouterPath } from '../common/router/RouterPath'
import { VipUpgradeDialog } from '../common/components/VipUpgradeDialog'
import { router } from '@kit.ArkUI'

export interface QuotaCheckOptions {
  onDenied?: () => void
  source?: string
  fallbackToVipSheet?: boolean
}

class InterceptConfig {
  scene: string = 'home'
  fallbackToVipSheet: boolean = false
}

class FeatureQuotaManagerImpl {
  private getVipCenterDestination(): boolean {
    // 目前默认进入会员中心页面；预留可扩展为订阅页
    return false
  }

  private resolveConfig(source: string): InterceptConfig {
    const config = new InterceptConfig()
    if (source === 'home') {
      config.scene = 'home'
      config.fallbackToVipSheet = false
      return config
    }
    if (source === 'scan_editor' ||
      source === 'image_editor' ||
      source === 'word_editor' ||
      source === 'id_photo_edit') {
      config.scene = 'home'
      config.fallbackToVipSheet = false
      return config
    }
    config.scene = source === 'subscription' ? 'subscription' : 'share'
    config.fallbackToVipSheet = true
    return config
  }

  /**
   * 根据场景展示拦截弹窗
   * @param source 调用来源，用于日志
   * @param fallbackToVipSheet 未命中弹窗时是否直接打开会员半屏
   */
  async showVipInterceptPopup(source: string = 'unknown', fallbackToVipSheet: boolean = true): Promise<void> {
    const config = this.resolveConfig(source)
    try {
      console.info(
        `[FeatureQuotaManager] showInterceptPopup start, source=${source}, position=${config.scene}, fallbackToVipSheet=${config.fallbackToVipSheet}`
      )
      const popup = await activityPopupService.getDisplayPopup(config.scene, true)
      if (!popup) {
        console.info(`[FeatureQuotaManager] no activity popup matched, source=${source}, position=${config.scene}`)
        if (fallbackToVipSheet && config.fallbackToVipSheet) {
          this.showVipUpgradeSheet(source)
        }
        return
      }
      console.info(
        `[FeatureQuotaManager] show activity popup id=${popup.id}, showFrequency=${popup.showFrequency}, linkType=${popup.linkType}, source=${source}`
      )
      await activityPopupService.markShown(popup)
      ActivityPopupDialog.show(
        popup,
        () => {
          this.handlePopupTap(popup, source)
        },
        () => {
          console.info(`[FeatureQuotaManager] popup dismissed, source=${source}, no fallback`)
        },
        config.scene
      )
    } catch (err) {
      console.error(`[FeatureQuotaManager] showInterceptPopup failed: ${JSON.stringify(err)}, source=${source}`)
      if (fallbackToVipSheet && config.fallbackToVipSheet) {
        this.showVipUpgradeSheet(source)
      }
    }
  }

  private showVipUpgradeSheet(_source?: string): void {
    if (this.getVipCenterDestination()) {
      router.pushUrl({ url: RouterPath.VIP_SUBSCRIBE })
      return
    }
    VipUpgradeDialog.show()
  }

  private handlePopupTap(popup: ActivityPopupItem, source: string): void {
    if (source === 'home') {
      this.handleHomePopupTap(popup)
      return
    }

    const linkType = popup.linkType || 'none'
    const linkValue = popup.linkValue || ''
    const action = popup.actionConfig?.confirmAction

    const confirmMessagePrefix = `[FeatureQuotaManager] popupTap source=${source}, popupId=${popup.id}, linkType=${linkType}`
    if (linkType === 'url') {
      if (linkValue) {
        console.info(`${confirmMessagePrefix}, open web: ${linkValue}`)
        router.pushUrl({
          url: RouterPath.WEB_BROWSER,
          params: {
            url: linkValue,
            title: popup.title || '活动说明'
          }
        })
        return
      }
    }

    if (linkType === 'internal') {
      if (action) {
        this.navigatePopupLinkAction(action, source)
        return
      }
      if (this.navigateInternalLinkValue(linkValue)) {
        console.info(`${confirmMessagePrefix}, open internal=${linkValue}`)
        return
      }
      console.warn(`${confirmMessagePrefix}, internal type but unsupported linkValue=${linkValue} fallback member center`)
      this.jumpToMemberCenter()
      return
    }

    if (linkType === 'pay_with_agreement' || linkType === 'pay_without_agreement') {
      console.info(`${confirmMessagePrefix}, fallback open vip upgrade sheet`)
      if (action) {
        this.navigatePopupLinkAction(action, source)
        return
      }
      this.showVipUpgradeSheet(source)
      return
    }

    if (action) {
      this.navigatePopupLinkAction(action, source)
      return
    }
    this.jumpToMemberCenter()
  }

  private handleHomePopupTap(popup: ActivityPopupItem): void {
    sessionManager.isLoggedIn()
      .then((loggedIn: boolean) => {
        console.info(`[FeatureQuotaManager] 首页弹窗点击 popupId=${popup.id}, loggedIn=${loggedIn}`)
        if (loggedIn) {
          this.jumpToMemberCenter()
          return
        }
        router.pushUrl({ url: RouterPath.LOGIN })
      })
      .catch((err: Error) => {
        console.error(`[FeatureQuotaManager] 首页弹窗登录状态检查失败: ${err.message}`)
        router.pushUrl({ url: RouterPath.LOGIN })
      })
  }

  private navigatePopupLinkAction(action: ActivityPopupLinkAction, source: string): void {
    console.info(`[FeatureQuotaManager] navigatePopupLinkAction source=${source}, linkType=${action.linkType}, linkValue=${action.linkValue}`)
    if (action.linkType === 'internal') {
      if (this.navigateInternalLinkValue(action.linkValue || '')) {
        return
      }
      this.jumpToMemberCenter()
      return
    }
    if (action.linkType === 'url' && action.linkValue) {
      router.pushUrl({
        url: RouterPath.WEB_BROWSER,
        params: { url: action.linkValue, title: '活动说明' }
      })
      return
    }
    this.jumpToMemberCenter()
  }

  private navigateInternalLinkValue(linkValue: string): boolean {
    if (!linkValue) {
      return false
    }
    switch (linkValue) {
      case 'subscription':
      case 'vip_subscribe':
        router.pushUrl({ url: RouterPath.VIP_SUBSCRIBE })
        return true
      case 'member':
      case 'memberCenter':
      case 'vip':
      case 'vipCenter':
        this.jumpToMemberCenter()
        return true
      case 'scan':
        router.pushUrl({
          url: RouterPath.SCAN_CAMERA,
          params: { mode: 'document', source: 'harmony_popup' }
        })
        return true
      case 'certificate':
      case 'idcard':
        router.pushUrl({
          url: RouterPath.SCAN_CAMERA,
          params: { mode: 'idcard', source: 'harmony_popup' }
        })
        return true
      case 'ocr':
        router.pushUrl({
          url: RouterPath.DOCUMENT_CONVERT,
          params: { format: 'ocr' }
        })
        return true
      case 'idPhotoHome':
        router.pushUrl({ url: RouterPath.ID_PHOTO_HOME })
        return true
      default:
        return false
    }
  }

  async checkAndExecute(
    featureKey: FeatureKey,
    onAllowed: () => Promise<void> | void,
    options?: QuotaCheckOptions
  ): Promise<void> {
    try {
      const vip = await sessionManager.isVip()
      if (vip) {
        await onAllowed()
        return
      }

      const quota = await featureQuotaService.checkQuota(featureKey)
      const allowed = this.isQuotaAllowed(quota)
      if (!allowed) {
        console.info(`[FeatureQuotaManager] quota blocked, feature=${featureKey.key}, quota=${JSON.stringify(quota)}`)
        const source = options?.source ? options.source : 'default'
        const fallbackToVipSheet = options?.fallbackToVipSheet !== undefined ? options.fallbackToVipSheet : true
        await this.showVipInterceptPopup(source, fallbackToVipSheet)
        options?.onDenied?.()
        return
      }

      await onAllowed()
    } catch (err) {
      console.error(`[FeatureQuotaManager] checkAndExecute error: ${JSON.stringify(err)}`)
      const source = options?.source ? options.source : 'default'
      const fallbackToVipSheet = options?.fallbackToVipSheet !== undefined ? options.fallbackToVipSheet : true
      await this.showVipInterceptPopup(source, fallbackToVipSheet)
      options?.onDenied?.()
    }
  }

  private isQuotaAllowed(quota: FeatureQuota): boolean {
    if (quota.unlimited) {
      return true
    }
    if (quota.limit <= 0) {
      return quota.allowed
    }
    return quota.allowed && quota.remaining > 0
  }

  private jumpToMemberCenter(): void {
    router.pushUrl({ url: RouterPath.MEMBER_CENTER })
  }

  consumeAsync(featureKey: FeatureKey, count: number = 1, showToast: boolean = true): void {
    this.consumeAndWait(featureKey, count, showToast).catch((err: Error) => {
      console.error(`[FeatureQuotaManager] consumeAsync error: ${err.message}`)
    })
  }

  async consumeAndWait(featureKey: FeatureKey, count: number = 1, showToast: boolean = true): Promise<void> {
    const vip = await sessionManager.isVip()
    if (vip) {
      console.info(`[FeatureQuotaManager] VIP用户可直接访问功能: ${featureKey.key}`)
      return
    }

    const loggedIn = await sessionManager.isLoggedIn()
    if (!loggedIn) {
      console.info(`[FeatureQuotaManager] 未登录，默认不显示弹窗，仅记录状态: ${featureKey.key}`)
      return
    }

    const quota = await featureQuotaService.consumeQuota(featureKey, count)
    console.info(`[FeatureQuotaManager] 扣点结果: ${featureKey.key}, quota=${JSON.stringify(quota)}`)
    if (quota && showToast) {
      const remaining = quota.unlimited ? '无上限' : `${quota.remaining}/${quota.limit}`
      ToastUtil.showShort(`${featureKey.displayName}剩余${remaining}次`)
    }
  }

  refreshAllQuotasAsync(): void {
    featureQuotaService.refreshAllQuotas()
  }

  clearCache(): void {
    featureQuotaService.clearCache()
  }
}

export const featureQuotaManager = new FeatureQuotaManagerImpl()
