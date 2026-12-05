/**
 * 登录底部弹窗
 */
import { router } from '@kit.ArkUI'
import { ToastUtil } from '../../common/components/ToastUtil'
import { authService, AuthLoginResult } from '../../services/AuthService'
import { sessionManager, UserInfo } from '../../services/SessionManager'
import { userService } from '../../services/UserService'
import { RouterPath } from '../../common/router/RouterPath'
import { APP_LINKS } from '../../common/Constants'


export interface LoginSheetOptions {
  defaultPhone?: string
  onSuccess?: (userInfo: UserInfo) => void
  onCancel?: () => void
}

export class LoginSheetController {
  /**
   * 由宿主组件设置的弹窗打开回调。
   * 组件须在 struct 成员属性中声明 CustomDialogController，然后通过此回调桥接。
   */
  private dialogOpener: (() => void) | null = null

  /** 当前 show() 传入的选项，组件的 dialog 回调通过此属性获取最新的 onSuccess/onCancel */
  currentOptions: LoginSheetOptions = {}

  /**
   * 绑定弹窗打开函数（必须由宿主 @Component 调用，将 dialog.open() 桥接进来）
   */
  bindDialogOpener(opener: () => void): void {
    this.dialogOpener = opener
  }

  /**
   * 弹出短信验证码登录弹窗（一键登录仅在用户主动点击"立即登录"时通过独立页面触发）
   */
  show(options: LoginSheetOptions = {}): void {
    this.currentOptions = options
    console.info('[LoginSheetController] show SMS login sheet directly')
    this.dialogOpener?.()
  }

  close(): void {
    // 由组件自行管理 dialog 关闭
  }
}


@CustomDialog
export struct LoginBottomSheet {
  controller?: CustomDialogController
  defaultPhone: string = ''
  closeSheet?: () => void
  onSuccess?: (userInfo: UserInfo) => void
  onDismiss?: () => void

  @State phone: string = ''
  @State code: string = ''
  @State agreePrivacy: boolean = false
  @State countdown: number = 0
  @State isLoading: boolean = false
  @State step: number = 0

  private timer: number = -1

  aboutToAppear(): void {
    this.phone = this.defaultPhone
  }

  aboutToDisappear(): void {
    if (this.timer !== -1) {
      clearInterval(this.timer)
      this.timer = -1
    }
    this.onDismiss?.()
  }

  private async sendCode(): Promise<void> {
    const normalizedPhone = this.phone.replace(/\s+/g, '')
    if (normalizedPhone.length !== 11) {
      ToastUtil.warning('请输入正确的手机号')
      return
    }
    if (!this.agreePrivacy) {
      ToastUtil.warning('请先勾选隐私协议')
      return
    }

    try {
      await authService.sendSmsCode(normalizedPhone)
      this.phone = normalizedPhone
      this.step = 1
      this.startCountdown()
      ToastUtil.success('验证码已发送')
    } catch (err) {
      console.error(`[LoginBottomSheet] send code failed: ${JSON.stringify(err)}`)
      ToastUtil.error('验证码发送失败')
    }
  }

  private async submitLogin(): Promise<void> {
    const normalizedPhone = this.phone.replace(/\s+/g, '')
    if (normalizedPhone.length !== 11) {
      ToastUtil.warning('请输入正确的手机号')
      return
    }
    if (this.code.length < 4 || this.code.length > 6) {
      ToastUtil.warning('请输入4-6位验证码')
      return
    }
    if (!this.agreePrivacy) {
      ToastUtil.warning('请先勾选隐私协议')
      return
    }

    this.isLoading = true
    try {
      console.info(`[LoginBottomSheet] calling loginBySms for ${normalizedPhone}`)
      const authResult = await authService.loginBySms(normalizedPhone, this.code)
      console.info(`[LoginBottomSheet] login succeeded, userId=${authResult.userId}, hasNickname=${!!authResult.nickname}, hasAvatar=${!!authResult.avatar}`)

      await sessionManager.acceptPrivacy()
      await sessionManager.onLoginSuccess(authResult.token, authResult.userId, authResult.refreshToken)
      console.info('[LoginBottomSheet] session saved, now fetching user detail...')

      let userInfo: UserInfo
      try {
        userInfo = await userService.getUserDetail()
        console.info(`[LoginBottomSheet] getUserDetail succeeded: nickname=${userInfo.nickname}, avatar=${userInfo.avatar ? 'HAS' : 'EMPTY'}`)
      } catch (userErr) {
        console.error(`[LoginBottomSheet] getUserDetail failed: ${JSON.stringify(userErr)}`)
        // 使用登录响应中的用户信息作为 fallback（优于硬编码值）
        userInfo = this.buildFallbackUserInfo(normalizedPhone, authResult)
        console.info(`[LoginBottomSheet] using fallback: nickname=${userInfo.nickname}, avatar=${userInfo.avatar ? 'HAS' : 'EMPTY'}`)
      }
      await sessionManager.saveUserInfo(userInfo)
      console.info('[LoginBottomSheet] userInfo saved to session')
      ToastUtil.success('登录成功')
      this.closeSheet?.()
      this.onSuccess?.(userInfo)
    } catch (err) {
      console.error(`[LoginBottomSheet] login failed: ${JSON.stringify(err)}`)
      ToastUtil.error('登录失败，请重试')
    } finally {
      this.isLoading = false
    }
  }

  private buildFallbackUserInfo(phone: string, authResult: AuthLoginResult): UserInfo {
    return {
      id: authResult.userId,
      phone: authResult.phone || phone,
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

  private startCountdown(): void {
    if (this.timer !== -1) {
      clearInterval(this.timer)
    }
    this.countdown = 60
    this.timer = setInterval(() => {
      this.countdown -= 1
      if (this.countdown <= 0) {
        clearInterval(this.timer)
        this.timer = -1
      }
    }, 1000)
  }

  build() {
    Stack({ alignContent: Alignment.Bottom }) {
      Column() {
        Row()
          .width(42)
          .height(4)
          .backgroundColor('#E6E8EC')
          .borderRadius(2)
          .margin({ top: 12, bottom: 18 })

        Row() {
          Column() {
            Text(this.step === 0 ? '手机号登录' : '验证码登录')
              .fontSize(22)
              .fontWeight(FontWeight.Bold)
              .fontColor('#1A1D1F')
            Text('未注册的手机号会自动创建账号')
              .fontSize(12)
              .fontColor('#6F767E')
              .margin({ top: 6 })
          }
          .alignItems(HorizontalAlign.Start)
          .layoutWeight(1)

          Image($r('app.media.ic_close'))
            .width(20)
            .height(20)
            .opacity(0.7)
            .onClick(() => this.closeSheet?.())
        }
        .width('100%')
        .alignItems(VerticalAlign.Top)

        Column() {
          Text('手机号')
            .fontSize(13)
            .fontColor('#6F767E')
            .alignSelf(ItemAlign.Start)

          Row() {
            Text('+86')
              .fontSize(15)
              .fontColor('#1A1D1F')
              .margin({ right: 12 })
            Divider()
              .vertical(true)
              .strokeWidth(1)
              .color('#E7EAEE')
              .height(20)
            TextInput({ placeholder: '请输入手机号', text: this.phone })
              .type(InputType.PhoneNumber)
              .layoutWeight(1)
              .height(48)
              .backgroundColor(Color.Transparent)
              .fontSize(15)
              .fontColor('#1A1D1F')
              .placeholderColor('#A0A5AD')
              .maxLength(11)
              .enabled(this.step === 0)
              .margin({ left: 12 })
              .onChange((value: string) => {
                this.phone = value
              })
          }
          .width('100%')
          .padding({ left: 16, right: 16 })
          .backgroundColor('#F4F6F8')
          .borderRadius(16)
          .margin({ top: 8 })

          if (this.step > 0) {
            Text('验证码')
              .fontSize(13)
              .fontColor('#6F767E')
              .alignSelf(ItemAlign.Start)
              .margin({ top: 18 })

            Row() {
              TextInput({ placeholder: '请输入验证码', text: this.code })
                .type(InputType.Number)
                .layoutWeight(1)
                .height(48)
                .backgroundColor(Color.Transparent)
                .fontSize(15)
                .fontColor('#1A1D1F')
                .placeholderColor('#A0A5AD')
                .maxLength(6)
                .onChange((value: string) => {
                  this.code = value
                })

              Text(this.countdown > 0 ? `${this.countdown}s` : '重新发送')
                .fontSize(13)
                .fontWeight(FontWeight.Medium)
                .fontColor(this.countdown > 0 ? '#A0A5AD' : '#2B6DF8')
                .padding({ left: 12, right: 4 })
                .onClick(() => {
                  if (this.countdown <= 0) {
                    this.sendCode()
                  }
                })
            }
            .width('100%')
            .padding({ left: 16, right: 12 })
            .backgroundColor('#F4F6F8')
            .borderRadius(16)
            .margin({ top: 8 })
          }

          Row() {
            Checkbox()
              .select(this.agreePrivacy)
              .width(16)
              .height(16)
              .selectedColor('#2B6DF8')
              .onChange((value: boolean) => {
                this.agreePrivacy = value
              })

            Text() {
              Span('已阅读并同意 ')
                .fontColor('#6F767E')
              Span('《用户协议》')
                .fontColor('#2B6DF8')
                .onClick(() => {
                  router.pushUrl({
                    url: RouterPath.WEB_BROWSER,
                    params: { url: APP_LINKS.USER_TERMS_URL, title: '用户协议' }
                  })
                })
              Span(' 和 ')
                .fontColor('#6F767E')
              Span('《隐私政策》')
                .fontColor('#2B6DF8')
                .onClick(() => {
                  router.pushUrl({
                    url: RouterPath.WEB_BROWSER,
                    params: { url: APP_LINKS.PRIVACY_POLICY_URL, title: '隐私政策' }
                  })
                })
            }
            .fontSize(12)
            .margin({ left: 8 })
          }
          .width('100%')
          .margin({ top: 18 })
        }
        .width('100%')
        .margin({ top: 24 })
        .alignItems(HorizontalAlign.Start)

        Button(this.step === 0 ? '获取验证码' : '登录并继续')
          .width('100%')
          .height(52)
          .fontSize(16)
          .fontWeight(FontWeight.Bold)
          .fontColor(Color.White)
          .backgroundColor('#2B6DF8')
          .borderRadius(18)
          .margin({ top: 26, bottom: 16 })
          .enabled(!this.isLoading)
          .opacity(this.isLoading ? 0.7 : 1)
          .onClick(() => {
            if (this.step === 0) {
              this.sendCode()
            } else {
              this.submitLogin()
            }
          })
      }
      .width('100%')
      .padding({ left: 20, right: 20, bottom: 20 })
      .backgroundColor(Color.White)
      .borderRadius({ topLeft: 28, topRight: 28 })
    }
    .width('100%')
    .backgroundColor(Color.Transparent)
  }
}
