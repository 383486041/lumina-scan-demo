/**
 * 换绑手机页面
 * 用户可以更换绑定的手机号
 */
import { router } from '@kit.ArkUI'
import { promptAction } from '@kit.ArkUI'
import { sessionManager } from '../../services/SessionManager'

@Entry
@Component
struct ChangePhonePage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @State currentPhone: string = ''
  @State newPhone: string = ''
  @State verifyCode: string = ''
  @State isLoading: boolean = false
  @State isSendingCode: boolean = false
  @State countdown: number = 0

  private countdownTimer: number = -1

  aboutToAppear(): void {
    this.loadCurrentPhone()
  }

  aboutToDisappear(): void {
    if (this.countdownTimer !== -1) {
      clearInterval(this.countdownTimer)
    }
  }

  async loadCurrentPhone(): Promise<void> {
    const phone = await sessionManager.getUserPhone()
    this.currentPhone = this.maskPhone(phone)
  }

  /**
   * 手机号脱敏
   */
  maskPhone(phone: string): string {
    if (phone.length >= 11) {
      return phone.substring(0, 3) + '****' + phone.substring(7)
    }
    return phone || '未绑定'
  }

  /**
   * 验证手机号格式
   */
  isValidPhone(phone: string): boolean {
    return /^1[3-9]\d{9}$/.test(phone)
  }

  build() {
    Column() {
      // 顶部导航栏
      this.TitleBar()

      Scroll() {
        Column() {
          // 当前手机号
          Column() {
            Text('当前手机号')
              .fontSize(14)
              .fontColor('#999999')
              .width('100%')

            Text(this.currentPhone)
              .fontSize(18)
              .fontWeight(FontWeight.Medium)
              .fontColor('#333333')
              .margin({ top: 8 })
              .width('100%')
          }
          .width('100%')
          .padding(16)
          .backgroundColor(Color.White)
          .borderRadius(12)
          .margin({ left: 16, right: 16, top: 16 })

          // 新手机号输入
          Column() {
            Text('新手机号')
              .fontSize(14)
              .fontColor('#999999')
              .width('100%')
              .padding({ left: 16, bottom: 8 })

            TextInput({ text: this.newPhone, placeholder: '请输入新手机号' })
              .width('100%')
              .height(48)
              .fontSize(16)
              .fontColor('#333333')
              .placeholderColor('#999999')
              .backgroundColor(Color.White)
              .padding({ left: 16, right: 16 })
              .margin({ left: 16, right: 16 })
              .borderRadius(12)
              .type(InputType.PhoneNumber)
              .maxLength(11)
              .onChange((value: string) => {
                this.newPhone = value.replace(/\D/g, '')
              })
          }
          .width('100%')
          .margin({ top: 24 })

          // 验证码输入
          Column() {
            Text('验证码')
              .fontSize(14)
              .fontColor('#999999')
              .width('100%')
              .padding({ left: 16, bottom: 8 })

            Row() {
              TextInput({ text: this.verifyCode, placeholder: '请输入验证码' })
                .layoutWeight(1)
                .height(48)
                .fontSize(16)
                .fontColor('#333333')
                .placeholderColor('#999999')
                .backgroundColor(Color.White)
                .padding({ left: 16, right: 16 })
                .borderRadius(12)
                .type(InputType.Number)
                .maxLength(6)
                .onChange((value: string) => {
                  this.verifyCode = value.replace(/\D/g, '')
                })

              Button(this.getCodeButtonText())
                .width(120)
                .height(48)
                .margin({ left: 12 })
                .fontSize(14)
                .fontColor(this.canSendCode() ? Color.White : '#999999')
                .backgroundColor(this.canSendCode() ? '#007AFF' : '#F5F5F5')
                .borderRadius(12)
                .enabled(this.canSendCode())
                .onClick(() => this.sendVerifyCode())
            }
            .width('100%')
            .padding({ left: 16, right: 16 })
          }
          .width('100%')
          .margin({ top: 16 })

          // 提示信息
          Text('验证码将发送到新手机号')
            .fontSize(12)
            .fontColor('#999999')
            .width('100%')
            .padding({ left: 16, top: 8 })
        }
        .width('100%')
        .padding({ bottom: 100 })
      }
      .layoutWeight(1)
      .scrollBar(BarState.Off)
      .align(Alignment.Top)

      // 确认按钮
      Button(this.isLoading ? '换绑中...' : '确认换绑')
        .width('100%')
        .height(48)
        .margin({ left: 16, right: 16, bottom: 32 })
        .fontSize(16)
        .fontColor(Color.White)
        .backgroundColor(this.canSubmit() ? '#007AFF' : '#CCCCCC')
        .borderRadius(12)
        .enabled(this.canSubmit() && !this.isLoading)
        .onClick(() => this.changePhone())
    }
    .width('100%')
    .height('100%')
    .backgroundColor('#F5F5F5')
    .justifyContent(FlexAlign.Start)
  }

  @Builder
  TitleBar() {
    Row() {
      Image($r('app.media.ic_back'))
        .width(24)
        .height(24)
        .opacity(0.6)
        .onClick(() => router.back())

      Text('换绑手机')
        .fontSize(18)
        .fontWeight(FontWeight.Medium)
        .fontColor('#333333')
        .margin({ left: 16 })

      Blank()
    }
    .width('100%')
    .height(56 + this.topSafeHeight)
    .padding({ left: 16, right: 16, top: this.topSafeHeight })
    .backgroundColor(Color.White)
  }

  /**
   * 获取发送验证码按钮文本
   */
  getCodeButtonText(): string {
    if (this.isSendingCode) {
      return '发送中...'
    }
    if (this.countdown > 0) {
      return `${this.countdown}s后重发`
    }
    return '获取验证码'
  }

  /**
   * 是否可以发送验证码
   */
  canSendCode(): boolean {
    return !this.isSendingCode && this.countdown === 0 && this.isValidPhone(this.newPhone)
  }

  /**
   * 是否可以提交
   */
  canSubmit(): boolean {
    return this.isValidPhone(this.newPhone) && this.verifyCode.length === 6
  }

  /**
   * 发送验证码
   */
  async sendVerifyCode(): Promise<void> {
    if (!this.canSendCode()) {
      return
    }

    if (!this.isValidPhone(this.newPhone)) {
      this.showToast('请输入正确的手机号')
      return
    }

    this.isSendingCode = true
    try {
      // TODO: 调用服务器接口发送验证码
      // 模拟发送延迟
      await new Promise<void>(resolve => setTimeout(resolve, 1000))

      this.showToast('验证码已发送')
      this.startCountdown()
    } catch (err) {
      console.error('[ChangePhonePage] Send code failed:', JSON.stringify(err))
      this.showToast('发送失败，请稍后重试')
    }
    this.isSendingCode = false
  }

  /**
   * 开始倒计时
   */
  startCountdown(): void {
    this.countdown = 60
    this.countdownTimer = setInterval(() => {
      this.countdown--
      if (this.countdown <= 0) {
        clearInterval(this.countdownTimer)
        this.countdownTimer = -1
      }
    }, 1000)
  }

  /**
   * 换绑手机
   */
  async changePhone(): Promise<void> {
    if (!this.canSubmit()) {
      return
    }

    this.isLoading = true
    try {
      // TODO: 调用服务器接口换绑手机
      // 模拟请求延迟
      await new Promise<void>(resolve => setTimeout(resolve, 1500))

      // 更新本地存储
      await sessionManager.saveUserPhone(this.newPhone)

      this.showToast('手机号换绑成功')
      router.back()
    } catch (err) {
      console.error('[ChangePhonePage] Change phone failed:', JSON.stringify(err))
      this.showToast('换绑失败，请稍后重试')
    }
    this.isLoading = false
  }

  /**
   * 显示提示
   */
  showToast(message: string): void {
    promptAction.showToast({ message })
  }
}
