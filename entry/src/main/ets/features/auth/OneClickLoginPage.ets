/**
 * 一键登录页面
 * 对照安卓 PhoneLoginActivityNew.java 移植
 *
 * SDK 会自动唤起内置授权页（显示手机号、登录按钮、隐私协议）
 * 本页面仅作为入口和流程控制：
 * 1. 检测环境 → 不支持则降级到短信登录
 * 2. 调用 SDK 唤起授权页
 * 3. 用户在 SDK 授权页点击登录 → 获取 token → 调用后端
 * 4. 登录成功 → 返回上一页
 */
import { router } from '@kit.ArkUI'
import { ToastUtil } from '../../common/components/ToastUtil'
import { authService, AuthLoginResult } from '../../services/AuthService'
import { phoneAuthManager } from '../../services/PhoneAuthManager'
import { sessionManager, UserInfo } from '../../services/SessionManager'
import { userService } from '../../services/UserService'

@Entry
@Component
struct OneClickLoginPage {
  @State isLoading: boolean = true

  /** 页面级超时计时器，防止 SDK 回调不触发导致页面卡死 */
  private fallbackTimer: number = -1
  /** 导航守卫，防止超时回调与正常回调同时触发导致重复导航 */
  private hasNavigated: boolean = false

  aboutToAppear(): void {
    this.startOneClickLogin()
  }

  aboutToDisappear(): void {
    this.clearFallbackTimer()
    // 安全网：quitLoginPage 内部有守卫，不会重复执行
    phoneAuthManager.quitLoginPage()
  }

  private clearFallbackTimer(): void {
    if (this.fallbackTimer !== -1) {
      clearTimeout(this.fallbackTimer)
      this.fallbackTimer = -1
    }
  }

  private async startOneClickLogin(): Promise<void> {
    console.info('[OneClickLoginPage] startOneClickLogin 开始')

    // 页面级超时保护：SDK 可能因网络或内部异常导致回调不触发，8秒后强制降级
    this.fallbackTimer = setTimeout(() => {
      console.warn('[OneClickLoginPage] 一键登录超时（8s），降级到短信登录')
      phoneAuthManager.setOneClickDenied(true)
      this.safeGoToSmsLogin()
    }, 8000)

    try {
      // 检查是否曾失败过
      const denied = await phoneAuthManager.isOneClickDenied()
      console.info(`[OneClickLoginPage] isOneClickDenied: ${denied}`)
      if (denied) {
        this.safeGoToSmsLogin()
        return
      }

      // 检测环境
      const supported = await phoneAuthManager.isOneClickLoginSupported()
      console.info(`[OneClickLoginPage] isOneClickLoginSupported: ${supported}`)
      if (!supported) {
        this.safeGoToSmsLogin()
        return
      }

      // 设置切换账号回调 — 对应安卓 setSwitchAccountCallback
      phoneAuthManager.setOnSwitchAccountCallback(() => {
        this.safeGoToSmsLogin()
      })

      // 预取号（加速授权页展示）— 对应安卓 accelerateLoginPage
      console.info('[OneClickLoginPage] 开始预取号')
      phoneAuthManager.accelerateLogin(5000,
        () => {
          console.info('[OneClickLoginPage] 预取号成功，唤起授权页')
          this.showAuthPage()
        },
        (msg: string) => {
          console.error(`[OneClickLoginPage] 预取号失败: ${msg}`)
          phoneAuthManager.setOneClickDenied(true)
          this.safeGoToSmsLogin()
        }
      )
    } catch (e) {
      console.error(`[OneClickLoginPage] startOneClickLogin 异常: ${JSON.stringify(e)}`)
      this.safeGoToSmsLogin()
    }
  }

  private showAuthPage(): void {
    this.clearFallbackTimer()
    if (this.hasNavigated) {
      return
    }
    this.isLoading = false
    phoneAuthManager.getLoginToken(5000,
      (accessToken: string) => {
        console.info('[OneClickLoginPage] SDK Token 获取成功')
        this.requestOneClickLogin(accessToken)
      },
      (code: string, msg: string) => {
        console.error(`[OneClickLoginPage] 一键登录失败: code=${code}, msg=${msg}`)
        if (code === 'USER_CANCEL') {
          // 用户主动取消，直接返回上一页（quitLoginPage 由 cancelLogin 或 aboutToDisappear 处理）
          if (!this.hasNavigated) {
            this.hasNavigated = true
            router.back()
          }
        } else {
          phoneAuthManager.setOneClickDenied(true)
          this.safeGoToSmsLogin()
        }
      }
    )
  }

  private async requestOneClickLogin(accessToken: string): Promise<void> {
    this.isLoading = true
    try {
      const authResult: AuthLoginResult = await authService.loginByOneClick(accessToken)
      console.info(`[OneClickLoginPage] 后端登录成功, userId=${authResult.userId}`)

      await sessionManager.acceptPrivacy()
      await sessionManager.onLoginSuccess(authResult.token, authResult.userId, authResult.refreshToken)

      let userInfo: UserInfo
      try {
        userInfo = await userService.getUserDetail()
      } catch (_e) {
        userInfo = {
          id: authResult.userId,
          phone: authResult.phone || '',
          nickname: authResult.nickname || '光影扫描用户',
          avatar: authResult.avatar || '',
          vipLevel: 0,
          vipExpireAt: '',
          storageUsed: 0,
          storageTotal: 0,
          totalScanCount: 0,
          favoriteCount: 0
        }
      }
      await sessionManager.saveUserInfo(userInfo)

      ToastUtil.success('登录成功')
      router.back()
    } catch (err) {
      console.error(`[OneClickLoginPage] 后端登录失败: ${JSON.stringify(err)}`)
      ToastUtil.error('登录失败，请重试')
      this.safeGoToSmsLogin()
    } finally {
      this.isLoading = false
    }
  }

  /**
   * 安全导航到短信登录页，内部有守卫防止重复导航
   */
  private safeGoToSmsLogin(): void {
    if (this.hasNavigated) {
      return
    }
    this.hasNavigated = true
    this.clearFallbackTimer()
    router.replaceUrl({ url: 'features/auth/LoginPage' })
  }

  build() {
    Stack() {
      // 透明背景（SDK 授权页会覆盖在上面，和安卓 activity_one_click_login_empty 一致）
      Column()
        .width('100%')
        .height('100%')
        .backgroundColor(Color.White)
        .expandSafeArea([SafeAreaType.SYSTEM], [SafeAreaEdge.TOP, SafeAreaEdge.BOTTOM])

      if (this.isLoading) {
        Column() {
          LoadingProgress()
            .width(48)
            .height(48)
            .color('#5599FF')
        }
        .width('100%')
        .height('100%')
        .justifyContent(FlexAlign.Center)
        .alignItems(HorizontalAlign.Center)
      }
    }
    .width('100%')
    .height('100%')
    .expandSafeArea([SafeAreaType.SYSTEM], [SafeAreaEdge.TOP, SafeAreaEdge.BOTTOM])
  }
}
