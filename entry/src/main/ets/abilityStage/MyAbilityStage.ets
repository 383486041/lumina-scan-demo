import AbilityStage from '@ohos.app.ability.AbilityStage'
import { preInit, InternalPlugin, init, setLogEnabled } from '@umeng/analytics'

setLogEnabled(true)

let analyticsInitialized: boolean = false

export default class MyAbilityStage extends AbilityStage {
  onCreate(): void {
    try {
      preInit({
        context: this.context.getApplicationContext(),
        plugins: [new InternalPlugin()]
      })
      console.info('[UM_DEBUG] preInit完成，等待隐私同意后init')
    } catch (err) {
      console.error(`[UM_DEBUG] preInit失败: ${JSON.stringify(err)}`)
    }
  }
}

export function initAnalyticsAfterPrivacyConsent(): void {
  if (analyticsInitialized) {
    console.info('[UM_DEBUG] init已执行，跳过重复初始化')
    return
  }
  try {
    // 用户同意隐私政策后再调用 init()，否则不采集与上报日志。
    init()
    analyticsInitialized = true
    console.info('[UM_DEBUG] init完成，友盟统计已启用')
  } catch (err) {
    console.error(`[UM_DEBUG] init失败: ${JSON.stringify(err)}`)
  }
}
