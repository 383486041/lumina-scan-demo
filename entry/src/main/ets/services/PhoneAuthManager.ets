/**
 * 手机号一键登录管理类
 * 封装阿里云号码认证SDK (HarmonyOS版 v2.0.21)
 *
 * 对照安卓 PhoneAuthManager.kt 移植
 *
 * 使用前需要：
 * 1. 在阿里云控制台创建 HarmonyOS 认证方案，获取 AUTH_SECRET
 * 2. 将 AUTH_SECRET 填入下方常量
 * 3. 将 SDK_ENABLED 改为 true
 */
import PhoneNumberAuthHelper from 'numberauth_standard'
import { TokenResultListener } from 'numberauth_standard'
import { PreLoginResultListener } from 'numberauth_standard'
import { AuthUiConfig } from 'numberauth_standard'
import { AuthUIControlClickListener } from 'numberauth_standard'

import { sim } from '@kit.TelephonyKit'
import { window } from '@kit.ArkUI'
import { APP_LINKS } from '../common/Constants'

const TAG = 'PhoneAuthManager'
const CODE_SUCCESS = '600000'

export class PhoneAuthManager {
  private static instance: PhoneAuthManager | null = null

  /**
   * 是否启用一键登录功能
   * 获取到 AUTH_SECRET 后改为 true
   */
  private SDK_ENABLED: boolean = true

  /**
   * HarmonyOS 方案密钥（从阿里云控制台获取）
   * 在阿里云号码认证控制台 → 新建 HarmonyOS 方案 → 获取密钥
   */
  private AUTH_SECRET: string = '7uvpA56Ozs5gk5JSwF4rkGPWTvQwtCshRE51J3nsHKw8Xh1hGDyDCh5sQvCtP/SlUfJCjFkUeoxI74iKGXOO3nA3hyCVmWnF9uTC41L/sk6VpB1QGbdRWs5ZV0mnnMn0E/sGP4amcA2U5+JUw3rTuwtcOWrnEecF6aBvZZ/iUz9/qP+VLqG0zV9Fckxl6LR+YoHf0eN0JeOf8xerRHevEz3ApmHyZt2nxQmTGoZxG9J9jZMUyIYnuEeNhz1GGHIiHuGckYuqCUp05rbVdJFlmLbP7aYHRwd3lPOO3vG+ZCH9d/RucriNsZn0C3Uh6kmY4F7ZXFrXgaygqKn1m0RilLOxEyQ2BFsTq051DkmN8d51hXD4kRkmh5FzCy+6LnX9'

  private helper: PhoneNumberAuthHelper | null = null
  private _isInitialized: boolean = false
  private _carrierName: string = ''
  private _context: Context | null = null

  /** 会话级一键登录拒绝标记（不持久化，每次启动重置） */
  private _oneClickDenied: boolean = false

  /** 授权页是否处于活跃状态，防止 quitLoginPage 重复调用导致多弹页面 */
  private _authPageActive: boolean = false

  /** Token 回调 */
  private tokenSuccessCallback: ((token: string) => void) | null = null
  private tokenFailedCallback: ((code: string, msg: string) => void) | null = null

  static getInstance(): PhoneAuthManager {
    if (!PhoneAuthManager.instance) {
      PhoneAuthManager.instance = new PhoneAuthManager()
    }
    return PhoneAuthManager.instance
  }

  get isInitialized(): boolean {
    return this._isInitialized
  }

  get carrierName(): string {
    return this._carrierName
  }

  /**
   * 初始化 SDK
   * @param context UIAbility 上下文
   */
  init(context?: Context): void {
    if (!this.SDK_ENABLED) {
      console.warn(`[${TAG}] SDK未启用，请配置 AUTH_SECRET 并将 SDK_ENABLED 改为 true`)
      return
    }

    if (!context) {
      console.error(`[${TAG}] context 不能为空`)
      return
    }

    try {
      const listener: TokenResultListener = {
        onSuccess: (msg: string): void => {
          this.handleTokenSuccess(msg)
        },
        onFailure: (ret: string): void => {
          this.handleTokenFailure(ret)
        }
      }
      this._context = context
      this.helper = PhoneNumberAuthHelper.getInstance(context, listener)
      this.helper.setAuthSDKInfo(this.AUTH_SECRET)
      this._isInitialized = true
      console.info(`[${TAG}] SDK initialized successfully`)
    } catch (e) {
      console.error(`[${TAG}] SDK init failed: ${JSON.stringify(e)}`)
    }
  }

  /**
   * 检查当前环境是否支持一键登录
   */
  checkEnvironment(): void {
    if (!this._isInitialized) {
      return
    }
    try {
      this.helper?.checkEnvAvailable(1)
    } catch (e) {
      console.error(`[${TAG}] checkEnvironment failed: ${JSON.stringify(e)}`)
    }
  }

  /**
   * 检测设备是否有 SIM 卡
   */
  async hasSimCard(): Promise<boolean> {
    try {
      const hasCard = sim.hasSimCardSync(0)
      console.info(`[${TAG}] SIM card slot 0: ${hasCard}`)
      return hasCard
    } catch (e) {
      console.error(`[${TAG}] SIM card check failed: ${JSON.stringify(e)}`)
      return true
    }
  }

  /**
   * 预取号（加速授权页展示）
   * 建议在 getLoginToken 前 2-3 秒调用
   */
  accelerateLogin(
    timeout: number = 5000,
    onSuccess: () => void,
    onFailed: (msg: string) => void
  ): void {
    if (!this._isInitialized || !this.helper) {
      onFailed('SDK未初始化')
      return
    }

    try {
      const preListener: PreLoginResultListener = {
        onTokenSuccess: (vendor: string): void => {
          this._carrierName = this.getCarrierName(vendor)
          console.info(`[${TAG}] 预取号成功, 运营商: ${this._carrierName}`)
          onSuccess()
        },
        onTokenFailed: (vendor: string, ret: string): void => {
          this._carrierName = this.getCarrierName(vendor)
          console.error(`[${TAG}] 预取号失败: vendor=${vendor}, ret=${ret}`)
          onFailed(ret || '预取号失败')
        }
      }
      this.helper.accelerateLoginPage(timeout, preListener)
    } catch (e) {
      console.error(`[${TAG}] accelerateLogin failed: ${JSON.stringify(e)}`)
      onFailed('预取号异常')
    }
  }

  /** 切换账号回调 */
  private onSwitchAccountCallback: (() => void) | null = null

  /**
   * 设置切换账号回调
   */
  setOnSwitchAccountCallback(callback: () => void): void {
    this.onSwitchAccountCallback = callback
  }

  /**
   * 触发切换账号回调
   */
  triggerSwitchAccount(): void {
    this.onSwitchAccountCallback?.()
  }

  /**
   * 确保窗口处于全屏沉浸式模式
   * SDK 授权页可能重置窗口设置，在唤起前强制设置
   */
  private async ensureImmersiveMode(): Promise<void> {
    try {
      if (!this._context) {
        return
      }
      const win = await window.getLastWindow(this._context)
      // setWindowLayoutFullScreen 已由 EntryAbility 全局设定，不再切换
      await win.setWindowSystemBarProperties({
        statusBarColor: '#00000000',
        navigationBarColor: '#00000000',
        statusBarContentColor: '#000000',
        navigationBarContentColor: '#000000'
      })
    } catch (e) {
      console.error(`[${TAG}] ensureImmersiveMode failed: ${JSON.stringify(e)}`)
    }
  }

  /**
   * 配置授权页 UI 样式
   * 对照安卓 PhoneAuthManager.configAuthUI 移植
   */
  configAuthUI(): void {
    if (!this.helper) {
      return
    }

    const uiConfig: AuthUiConfig = new AuthUiConfig()

    // 状态栏属性 - 沉浸式透明状态栏
    uiConfig.windowBarProperties = {
      statusBarColor: '#00000000',
      statusBarContentColor: '#000000',
      isStatusBarLightIcon: true // 防止由于黑底导致黑色字看不见或者强制留白
    }

    // 手机号 — 对应安卓 numberTopDp（logo下方）
    uiConfig.numberMargin = { top: 290 }
    uiConfig.numberFontSize = 26
    uiConfig.numberFontColor = '#000000'
    uiConfig.numberFontIsBold = true

    // 登录按钮 — 对应安卓 loginBtnTopDp
    uiConfig.loginBtnText = '本机号码一键登录'
    uiConfig.loginBtnMargin = { left: 32, top: 395, right: 32 }
    uiConfig.loginBtnHeight = 50
    uiConfig.loginBtnFontSize = 16
    uiConfig.loginBtnFontColor = Color.White
    uiConfig.loginBtnBackGroundColor = '#5599FF'
    uiConfig.loginBtnBorder = '12vp' // 12vp 圆角
    uiConfig.loginBtnBorderWidth = '0vp' // 移除描边
    uiConfig.loginBtnBorderColor = '#00000000' // 透明描边颜色

    // 自定义页面组件（背景、Logo、返回按钮、切换账号等）
    // 通过自定义背景扩展到状态栏来实现真正的沉浸式效果
    uiConfig.loginPageComponent = wrapBuilder(customLoginComponentBuilder)

    // 隐私协议 — 对应安卓隐私协议配置
    uiConfig.privacySpanBeforeText = '登录即代表同意'
    uiConfig.privacySpanBeforeFontColor = '#999999'
    uiConfig.privacySpanOneText = '用户条款'
    uiConfig.privacySpanOneUrl = APP_LINKS.USER_TERMS_URL
    uiConfig.privacySpanOneFontColor = '#5599FF'
    uiConfig.privacySpanTwoText = '隐私协议'
    uiConfig.privacySpanTwoUrl = APP_LINKS.PRIVACY_POLICY_URL
    uiConfig.privacySpanTwoFontColor = '#5599FF'
    uiConfig.vendorPrivacyPrefix = '《'
    uiConfig.vendorPrivacySuffix = '》'
    // 统一设置所有字体大小一致，不区分大小，确保运营商协议与自定义协议大小相同
    uiConfig.privacyFontSize = 12 
    uiConfig.privacyFontColor = '#5599FF' // 控制运营商协议颜色
    uiConfig.privacySpanBeforeFontSize = 12
    uiConfig.privacySpanOneFontSize = 12
    uiConfig.privacySpanTwoFontSize = 12
    uiConfig.privacyMargin = { left: 40, right: 40, bottom: 50 }
    uiConfig.privacyAlignRuleOption = {
      bottom: { anchor: '__container__', align: VerticalAlign.Bottom }
    }

    // 复选框 — 默认不勾选
    uiConfig.privacyCbIsOn = false
    uiConfig.privacyCbWidth = 14
    uiConfig.privacyCbHeight = 14
    uiConfig.privacyCbMargin = { left: 24, right: 5, bottom: 50 }
    uiConfig.privacyCbAlignRuleOption = {
      top: { anchor: 'clause_text', align: VerticalAlign.Top },
      left: { anchor: '__container__', align: HorizontalAlign.Start }
    }

    // 导航栏 — 对应安卓 navColor/navText
    uiConfig.navMarginTop = 0
    uiConfig.navFontColor = '#333333'
    uiConfig.navFontSize = 18
    uiConfig.navColor = Color.Transparent

    // 协议二次确认弹窗（未勾选协议时点击登录弹出）
    uiConfig.needShowPrivacyAlert = true
    uiConfig.privacyAlertTitleText = '请阅读并同意以下条款'
    uiConfig.privacyAlertTitleFontColor = '#333333'
    uiConfig.privacyAlertTitleFontSize = 16
    uiConfig.privacyAlertConfirmBtnText = '同意并继续'
    uiConfig.privacyAlertConfirmBtnFontColor = Color.White
    uiConfig.privacyAlertConfirmBtnBackGroundColor = '#5599FF'
    uiConfig.privacyAlertConfirmBtnBorder = '8vp'
    uiConfig.privacyAlertConfirmBtnHeight = 40
    uiConfig.privacyAlertCancelBtnText = '不同意'
    uiConfig.privacyAlertCancelBtnFontColor = '#999999'
    uiConfig.privacyAlertBorderRadius = '12vp'

    this.helper.setAuthConfig(uiConfig)

    // UI 点击事件监听 — 对应安卓 setUIClickListener
    const clickListener: AuthUIControlClickListener = {
      onClick: (code: string, jsonString: string): void => {
        console.info(`[${TAG}] UI点击事件: code=${code}, json=${jsonString}`)
        if (code === '700000') {
          // 点击返回按钮 — 通过 cancelLogin 通知调用方
          this.cancelLogin()
        } else if (code === '700001') {
          // 点击切换账号 — 先清回调防止双重导航
          this.clearTokenCallbacks()
          this.quitLoginPage()
          this.onSwitchAccountCallback?.()
        }
      }
    }
    this.helper.setUIClickListener(clickListener)
  }

  /**
   * 获取登录 Token（唤起授权页）
   * SDK 会显示内置授权页，用户点击登录后通过回调返回 token
   */
  async getLoginToken(
    timeout: number = 5000,
    onSuccess: (token: string) => void,
    onFailed: (code: string, msg: string) => void
  ): Promise<void> {
    if (!this._isInitialized || !this.helper) {
      onFailed('SDK_NOT_INIT', 'SDK未初始化')
      return
    }

    this.tokenSuccessCallback = onSuccess
    this.tokenFailedCallback = onFailed

    try {
      // 重新设置 Token 回调监听器（quitLoginPage 会清除监听器，再次登录时需要重新设置）
      const listener: TokenResultListener = {
        onSuccess: (msg: string): void => {
          this.handleTokenSuccess(msg)
        },
        onFailure: (ret: string): void => {
          this.handleTokenFailure(ret)
        }
      }
      this.helper.setAuthListener(listener)

      // 确保窗口全屏沉浸式（防止 SDK 授权页重置全屏设置导致顶部白条）
      await this.ensureImmersiveMode()
      // 配置授权页 UI
      this.configAuthUI()
      // 唤起授权页
      this._authPageActive = true
      this.helper.getLoginToken(timeout)
    } catch (e) {
      this.tokenSuccessCallback = null
      this.tokenFailedCallback = null
      console.error(`[${TAG}] getLoginToken failed: ${JSON.stringify(e)}`)
      onFailed('EXCEPTION', '获取Token异常')
    }
  }

  /**
   * SDK Token 成功回调
   */
  private handleTokenSuccess(msg: string): void {
    console.info(`[${TAG}] onTokenSuccess: ${msg}`)
    try {
      const result: Record<string, Object> = JSON.parse(msg) as Record<string, Object>
      const code = String(result['_code'])
      const token = String(result['_token'])

      if (code === CODE_SUCCESS && token) {
        console.info(`[${TAG}] 获取token成功`)
        this.tokenSuccessCallback?.(token)
        this.tokenSuccessCallback = null
        this.tokenFailedCallback = null
        this.quitLoginPage()
      }
      // 其他 code（如授权页唤起成功）不处理，等待用户操作
    } catch (e) {
      console.error(`[${TAG}] 解析token结果失败: ${JSON.stringify(e)}`)
      this.tokenFailedCallback?.('PARSE_ERROR', '解析Token失败')
      this.tokenSuccessCallback = null
      this.tokenFailedCallback = null
    }
  }

  /**
   * SDK Token 失败回调
   */
  private handleTokenFailure(ret: string): void {
    console.error(`[${TAG}] onTokenFailure: ${ret}`)
    // SDK 回调说明授权页已结束，标记为不活跃，防止后续 quitLoginPage 重复弹页面
    this._authPageActive = false
    let failCode = 'SDK_FAILED'
    try {
      const result: Record<string, Object> = JSON.parse(ret) as Record<string, Object>
      const sdkCode = String(result['_code'])
      if (sdkCode === '700000') {
        failCode = 'USER_CANCEL'
      }
    } catch (_e) {
      // JSON 解析失败，保持 SDK_FAILED
    }
    this.tokenFailedCallback?.(failCode, ret || '获取Token失败')
    this.tokenSuccessCallback = null
    this.tokenFailedCallback = null
  }

  /**
   * 清除 Token 回调（切换账号时防止 SDK 失败回调导致双重导航）
   */
  clearTokenCallbacks(): void {
    this.tokenSuccessCallback = null
    this.tokenFailedCallback = null
  }

  /**
   * 用户主动取消登录（返回按钮点击）
   * 先保存回调引用、清理 SDK 状态，再通知调用方
   */
  cancelLogin(): void {
    const failCallback = this.tokenFailedCallback
    this.tokenSuccessCallback = null
    this.tokenFailedCallback = null
    this.quitLoginPage()
    failCallback?.('USER_CANCEL', '用户取消登录')
  }

  /**
   * 关闭授权页（内部守卫：仅在授权页活跃时执行，防止重复调用弹出多余页面）
   */
  quitLoginPage(): void {
    if (!this._authPageActive) {
      console.info(`[${TAG}] quitLoginPage skipped - auth page not active`)
      return
    }
    this._authPageActive = false
    try {
      this.helper?.quitLoginPage()
      this.helper?.setAuthListener(undefined)
    } catch (e) {
      console.error(`[${TAG}] quitLoginPage failed: ${JSON.stringify(e)}`)
    }
  }

  /**
   * 获取运营商类型
   */
  async getCurrentCarrierName(): Promise<string> {
    try {
      const vendor = await this.helper?.getCurrentCarrierName()
      return this.getCarrierName(vendor)
    } catch (_e) {
      return this._carrierName || '运营商'
    }
  }

  /**
   * 综合判断是否支持一键登录
   */
  async isOneClickLoginSupported(): Promise<boolean> {
    if (!this.SDK_ENABLED) {
      console.info(`[${TAG}] SDK未启用`)
      return false
    }

    if (!this._isInitialized) {
      console.info(`[${TAG}] SDK未初始化`)
      return false
    }

    const hasSim = await this.hasSimCard()
    if (!hasSim) {
      console.info(`[${TAG}] 未检测到SIM卡`)
      return false
    }

    return true
  }

  /** 同步获取一键登录是否被拒绝（用于 UI 上下文中同步判断，避免 await 导致弹窗丢失上下文） */
  get oneClickDenied(): boolean {
    return this._oneClickDenied
  }

  async isOneClickDenied(): Promise<boolean> {
    console.info(`[${TAG}] isOneClickDenied: ${this._oneClickDenied}`)
    return this._oneClickDenied
  }

  async setOneClickDenied(denied: boolean): Promise<void> {
    console.info(`[${TAG}] setOneClickDenied: ${denied}`)
    this._oneClickDenied = denied
  }

  private getCarrierName(vendor: string | null | undefined): string {
    if (!vendor) {
      return '运营商'
    }
    switch (vendor.toUpperCase()) {
      case 'CMCC':
        return '中国移动'
      case 'CUCC':
        return '中国联通'
      case 'CTCC':
        return '中国电信'
      default:
        return '运营商'
    }
  }
}

export const phoneAuthManager = PhoneAuthManager.getInstance()

@Builder
export function customLoginComponentBuilder() {
  Stack() {
    // 背景图
    Image($r('app.media.login_bg'))
      .width('100%')
      .height('100%')
      .objectFit(ImageFit.Cover)

    // 顶部操作区（返回按钮等）
    Row() {
      Image($r('app.media.ic_back'))
        .width(40)
        .height(40)
        .padding(8)
        .onClick(() => {
          phoneAuthManager.cancelLogin()
        })
    }
    .width('100%')
    .padding({ left: 16, top: 32 }) // 模拟状态栏偏移
    .position({ x: 0, y: 0 })

    // Logo
    Image($r('app.media.login_logo'))
      .width(180)
      .height(180)
      .position({ x: '50%', y: 80 })
      .translate({ x: '-50%' })

    // Slogan (运营商品牌)
    Text(phoneAuthManager.carrierName ? `${phoneAuthManager.carrierName}提供认证服务` : '提供认证服务')
      .fontSize(13)
      .fontColor('#999999')
      .position({ x: '50%', y: 335 })
      .translate({ x: '-50%' })

    // 切换账号按钮
    Text('其他手机号码登录')
      .fontSize(14)
      .fontColor('#666666')
      .position({ x: '50%', y: 465 })
      .translate({ x: '-50%' })
      .onClick(() => {
        // 先清除回调，防止 quitLoginPage 触发 SDK failure 回调导致双重导航
        phoneAuthManager.clearTokenCallbacks()
        phoneAuthManager.quitLoginPage()
        phoneAuthManager.triggerSwitchAccount()
      })
  }
  .width('100%')
  .height('100%')
  .expandSafeArea([SafeAreaType.SYSTEM], [SafeAreaEdge.TOP, SafeAreaEdge.BOTTOM])
}

