/**
 * 登录页面
 * 对照安卓 activity_phone_login_layout.xml 迁移
 */
import { router, window } from '@kit.ArkUI'
import { ToastUtil } from '../../common/components/ToastUtil'
import { authService, AuthLoginResult } from '../../services/AuthService'
import { sessionManager, UserInfo } from '../../services/SessionManager'
import { userService } from '../../services/UserService'
import { RouterPath } from '../../common/router/RouterPath'
import { APP_LINKS } from '../../common/Constants'

@Entry
@Component
struct LoginPage {
  @State phone: string = ''
  @State verifyCode: string = ''
  @State isCodeSent: boolean = false
  @State countdown: number = 0
  @State isLoading: boolean = false
  @State agreePrivacy: boolean = false
  @State keyboardHeight: number = 0

  private countdownTimer: number = -1
  private windowClass?: window.Window

  aboutToAppear(): void {
    window.getLastWindow(getContext(this)).then((win) => {
      this.windowClass = win
      win.on('keyboardHeightChange', (height) => {
        this.keyboardHeight = height
      })
    }).catch((err: Error) => {
      console.error('[LoginPage] Failed to get window:', err)
    })
  }

  aboutToDisappear(): void {
    if (this.countdownTimer !== -1) {
      clearInterval(this.countdownTimer)
    }
    if (this.windowClass) {
      this.windowClass.off('keyboardHeightChange')
    }
  }

  private async sendVerifyCode(): Promise<void> {
    const normalizedPhone = this.phone.replace(/\s+/g, '')
    if (!normalizedPhone || normalizedPhone.length !== 11) {
      ToastUtil.warning('请输入正确的手机号')
      return
    }

    if (!this.agreePrivacy) {
      ToastUtil.warning('请先同意隐私政策')
      return
    }

    try {
      await authService.sendSmsCode(normalizedPhone)
      this.phone = normalizedPhone
      ToastUtil.success('验证码已发送')
      this.isCodeSent = true
      this.startCountdown()
    } catch (err) {
      console.error('[LoginPage] send verify code failed:', JSON.stringify(err))
      ToastUtil.error('发送失败，请稍后重试')
    }
  }

  private startCountdown(): void {
    this.countdown = 60
    this.countdownTimer = setInterval(() => {
      this.countdown--
      if (this.countdown <= 0) {
        clearInterval(this.countdownTimer)
        this.countdownTimer = -1
      }
    }, 1000)
  }

  private async login(): Promise<void> {
    const normalizedPhone = this.phone.replace(/\s+/g, '')
    if (!normalizedPhone || normalizedPhone.length !== 11) {
      ToastUtil.warning('请输入正确的手机号')
      return
    }

    if (!this.verifyCode || this.verifyCode.length < 4 || this.verifyCode.length > 6) {
      ToastUtil.warning('请输入4-6位验证码')
      return
    }

    if (!this.agreePrivacy) {
      ToastUtil.warning('请先同意隐私政策')
      return
    }

    this.isLoading = true

    try {
      console.info(`[LoginPage] calling loginBySms for ${normalizedPhone}`)
      const authResult = await authService.loginBySms(normalizedPhone, this.verifyCode)
      console.info(`[LoginPage] login succeeded, userId=${authResult.userId}`)

      await sessionManager.acceptPrivacy()
      await sessionManager.onLoginSuccess(authResult.token, authResult.userId, authResult.refreshToken)
      console.info('[LoginPage] session saved, fetching user detail...')

      let userInfo: UserInfo
      try {
        userInfo = await userService.getUserDetail()
        console.info(`[LoginPage] getUserDetail succeeded: nickname=${userInfo.nickname}, avatar=${userInfo.avatar ? 'HAS' : 'EMPTY'}`)
      } catch (userErr) {
        console.error('[LoginPage] getUserDetail failed:', JSON.stringify(userErr))
        userInfo = this.buildFallbackUserInfo(normalizedPhone, authResult)
      }
      await sessionManager.saveUserInfo(userInfo)
      ToastUtil.success('登录成功')
      router.back()
    } catch (err) {
      console.error('[LoginPage] login failed:', JSON.stringify(err))
      ToastUtil.error('登录失败')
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

  private goBack(): void {
    router.back()
  }

  build() {
    Stack() {
      // 背景图
      Image($r('app.media.login_bg'))
        .width('100%')
        .height('100%')
        .objectFit(ImageFit.Cover)
        .expandSafeArea([SafeAreaType.SYSTEM, SafeAreaType.KEYBOARD])

      // 内容层
      Column() {
        // 顶部栏
        Row() {
          Image($r('app.media.ic_back'))
            .width(24)
            .height(24)
            .padding(0)
            .margin({ left: 16 })
            .onClick(() => this.goBack())

          Blank()
        }
        .width('100%')
        .height(56)
        .margin({ top: 16 })

        // 可滚动内容
        Scroll() {
          Column() {
            // 欢迎登录标题
            Text('欢迎登录')
              .fontSize(32)
              .fontWeight(FontWeight.Bold)
              .fontColor('#000000')
              .margin({ top: 24 })
              .alignSelf(ItemAlign.Start)

            // 提示文字
            Text('未注册的手机号将自动创建为账号')
              .fontSize(14)
              .fontColor('#666666')
              .margin({ top: 12 })
              .alignSelf(ItemAlign.Start)

            // 白色卡片
            Column() {
              // 卡片内标题
              Column() {
                Text('手机号登录')
                  .fontSize(18)
                  .fontWeight(FontWeight.Bold)
                  .fontColor('#000000')

                // 蓝色下划线
                Row()
                  .width(20)
                  .height(3)
                  .backgroundColor('#5599FF')
                  .margin({ top: 4 })
              }
              .alignItems(HorizontalAlign.Start)
              .alignSelf(ItemAlign.Start)

              // 手机号标签
              Text('手机号')
                .fontSize(15)
                .fontColor('#333333')
                .margin({ top: 24 })
                .alignSelf(ItemAlign.Start)

              // 手机号输入框
              Row() {
                TextInput({ placeholder: '输入手机号' })
                  .type(InputType.PhoneNumber)
                  .layoutWeight(1)
                  .height('100%')
                  .backgroundColor(Color.Transparent)
                  .fontSize(15)
                  .fontColor('#333333')
                  .placeholderColor('#AAAAAA')
                  .maxLength(11)
                  .onChange((value: string) => {
                    this.phone = value
                  })
              }
              .width('100%')
              .height(49)
              .padding({ left: 16, right: 16 })
              .backgroundColor('#F5F5F5')
              .borderRadius(6)
              .margin({ top: 8 })

              // 验证码标签
              Text('验证码')
                .fontSize(15)
                .fontColor('#333333')
                .margin({ top: 20 })
                .alignSelf(ItemAlign.Start)

              // 验证码输入框
              Row() {
                TextInput({ placeholder: '验证码' })
                  .type(InputType.Number)
                  .layoutWeight(1)
                  .height('100%')
                  .backgroundColor(Color.Transparent)
                  .fontSize(15)
                  .fontColor('#333333')
                  .placeholderColor('#AAAAAA')
                  .maxLength(6)
                  .onChange((value: string) => {
                    this.verifyCode = value
                  })

                // 发送验证码按钮
                if (this.countdown > 0) {
                  Text(`${this.countdown}s`)
                    .fontSize(14)
                    .fontColor('#999999')
                    .padding({ left: 12, right: 12 })
                } else {
                  Text('获取验证码')
                    .fontSize(14)
                    .fontColor('#5599FF')
                    .padding({ left: 12, right: 12 })
                    .onClick(() => this.sendVerifyCode())
                }
              }
              .width('100%')
              .height(49)
              .padding({ left: 16, right: 4 })
              .backgroundColor('#F5F5F5')
              .borderRadius(6)
              .margin({ top: 8 })

              // 登录按钮
              Button('登录')
                .width('100%')
                .height(55)
                .fontSize(16)
                .fontWeight(FontWeight.Bold)
                .fontColor(Color.White)
                .backgroundColor(this.phone && this.verifyCode && this.agreePrivacy ? '#5599FF' : '#A0C8FF')
                .borderRadius(12)
                .margin({ top: 32 })
                .onClick(() => this.login())

              // 隐私协议
              Row() {
                Checkbox()
                  .shape(CheckBoxShape.ROUNDED_SQUARE)
                  .select(this.agreePrivacy)
                  .width(14)
                  .height(14)
                  .margin(0)
                  .onChange((value: boolean) => {
                    this.agreePrivacy = value
                  })

                Text() {
                  Span('已阅读并同意')
                    .fontColor('#666666')
                  Span('《用户协议》')
                    .fontColor('#5599FF')
                    .onClick(() => {
                      router.pushUrl({
                        url: RouterPath.WEB_BROWSER,
                        params: { url: APP_LINKS.USER_TERMS_URL, title: '用户协议' }
                      })
                    })
                  Span(' 和 ')
                    .fontColor('#666666')
                  Span('《隐私政策》')
                    .fontColor('#5599FF')
                    .onClick(() => {
                      router.pushUrl({
                        url: RouterPath.WEB_BROWSER,
                        params: { url: APP_LINKS.PRIVACY_POLICY_URL, title: '隐私政策' }
                      })
                    })
                }
                .fontSize(12)
                .margin({ left: 6 })
              }
              .margin({ top: 16 })
              .justifyContent(FlexAlign.Center)
            }
            .width('100%')
            .padding(24)
            .margin({ top: 20 })
            .backgroundColor(Color.White)
            .borderRadius(16)
            .shadow({
              radius: 8,
              color: '#00000020',
              offsetX: 0,
              offsetY: 2
            })
          }
          .width('100%')
          .padding({ left: 24, right: 24 })
        }
        .layoutWeight(1)
        .scrollBar(BarState.Off)
      }
      .width('100%')
      .height('100%')
      .padding({ bottom: px2vp(this.keyboardHeight) })
      .expandSafeArea([SafeAreaType.SYSTEM, SafeAreaType.KEYBOARD])
      .animation({ duration: 250, curve: Curve.EaseOut })

      // 加载状态
      if (this.isLoading) {
        Column() {
          LoadingProgress()
            .width(48)
            .height(48)
            .color(Color.White)
        }
        .width('100%')
        .height('100%')
        .backgroundColor('#00000080')
        .justifyContent(FlexAlign.Center)
        .alignItems(HorizontalAlign.Center)
      }
    }
    .width('100%')
    .height('100%')
  }
}
