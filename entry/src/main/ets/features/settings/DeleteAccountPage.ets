/**
 * 账户注销页面
 * 用户输入"删除"确认后注销账户
 */
import { router } from '@kit.ArkUI'
import { promptAction } from '@kit.ArkUI'
import { RouterPath } from '../../common/router/RouterPath'
import { sessionManager } from '../../services/SessionManager'

@Entry
@Component
struct DeleteAccountPage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @State confirmText: string = ''
  @State isDeleting: boolean = false

  // 确认文本
  private readonly CONFIRM_TEXT: string = '删除'

  build() {
    Column() {
      // 顶部导航栏
      Row() {
        Image($r('app.media.ic_back'))
          .width(24)
          .height(24)
          .onClick(() => router.back())
        
        Text('删除账号')
          .fontSize(18)
          .fontWeight(FontWeight.Bold)
          .fontColor('#1F2329')
          .layoutWeight(1)
          .textAlign(TextAlign.Center)
        
        Blank().width(24)
      }
      .width('100%')
      .height(56)
      .padding({ left: 16, right: 16 })
      .backgroundColor(Color.White)
      
      Divider().color('#F0F0F0')

      Scroll() {
        Column() {
          // 警告图标
          Image($r('app.media.ic_warning'))
            .width(80)
            .height(80)
            .margin({ top: 32 })

          // 标题
          Text('删除账号须知')
            .fontSize(20)
            .fontWeight(FontWeight.Bold)
            .fontColor('#1F2329')
            .margin({ top: 24 })

          // 提示文字
          Text('删除账号后将无法恢复，请谨慎操作')
            .fontSize(14)
            .fontColor('#646A73')
            .textAlign(TextAlign.Center)
            .lineHeight(22)
            .margin({ top: 12, left: 24, right: 24 })

          // 删除后的影响列表
          Column() {
            Text('删除账号后，您将：')
              .fontSize(15)
              .fontWeight(FontWeight.Bold)
              .fontColor('#1F2329')
              .width('100%')
              .margin({ bottom: 8 })

            this.WarningItem('无法使用该账号登录')
            this.WarningItem('所有文档数据将被清除')
            this.WarningItem('会员权益将立即失效')
            this.WarningItem('无法找回账号和数据')
          }
          .width('100%')
          .padding(20)
          .margin({ top: 24 })
          .backgroundColor('#F5F7FA')
          .borderRadius(12)

          // 确认输入提示
          Text('请输入“删除”二字以确认')
            .fontSize(14)
            .fontColor('#1F2329')
            .width('100%')
            .margin({ top: 32, bottom: 12 })

          // 输入确认框
          TextInput({ text: this.confirmText, placeholder: '请输入“删除”' })
            .width('100%')
            .height(52)
            .fontSize(15)
            .backgroundColor('#F5F7FA')
            .borderRadius(8)
            .padding({ left: 16, right: 16 })
            .onChange((value: string) => {
              this.confirmText = value
            })
        }
        .width('100%')
        .padding({ left: 24, right: 24, bottom: 40 })
        .alignItems(HorizontalAlign.Center)
      }
      .layoutWeight(1)
      .align(Alignment.Top)
      .scrollBar(BarState.Off)

      // 底部操作按钮
      Button(this.isDeleting ? '正在注销账号…' : '确认删除')
        .width('100%')
        .height(48)
        .margin(24)
        .fontSize(16)
        .fontWeight(FontWeight.Bold)
        .fontColor(Color.White)
        .backgroundColor(this.canDelete() ? '#0951EB' : '#E5E6EB')
        .borderRadius(12)
        .enabled(this.canDelete() && !this.isDeleting)
        .onClick(() => this.showDeleteConfirm())
    }
    .width('100%')
    .height('100%')
    .padding({ top: this.topSafeHeight })
    .backgroundColor(Color.White)
    .justifyContent(FlexAlign.Start)
  }

  @Builder
  WarningItem(text: string) {
    Row() {
      Image($r('app.media.ic_close_circle'))
        .width(16)
        .height(16)
        .fillColor('#F53F3F')

      Text(text)
        .fontSize(14)
        .fontColor('#F53F3F')
        .margin({ left: 8 })
        .layoutWeight(1)
    }
    .width('100%')
    .margin({ top: 8 })
    .alignItems(VerticalAlign.Top)
  }

  /**
   * 是否可以删除
   */
  canDelete(): boolean {
    return this.confirmText === this.CONFIRM_TEXT
  }

  /**
   * 显示删除确认弹窗
   */
  showDeleteConfirm(): void {
    AlertDialog.show({
      title: '最后确认',
      message: '您确定要永久注销账户吗？此操作无法撤销。',
      primaryButton: {
        value: '取消',
        action: () => {}
      },
      secondaryButton: {
        value: '确认注销',
        fontColor: '#FF3B30',
        action: () => this.performDeleteAccount()
      }
    })
  }

  /**
   * 执行注销账户
   */
  async performDeleteAccount(): Promise<void> {
    this.isDeleting = true
    try {
      // TODO: 调用服务器接口注销账户
      // 模拟请求延迟
      await new Promise<void>(resolve => setTimeout(resolve, 2000))

      // 清除本地数据
      await sessionManager.logout()

      this.showToast('账户已注销')

      // 跳转到主页
      router.replaceUrl({ url: RouterPath.MAIN })
    } catch (err) {
      console.error('[DeleteAccountPage] Delete account failed:', JSON.stringify(err))
      this.showToast('注销失败，请稍后重试')
    }
    this.isDeleting = false
  }

  /**
   * 显示提示
   */
  showToast(message: string): void {
    promptAction.showToast({ message })
  }
}
