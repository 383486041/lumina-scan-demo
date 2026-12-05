import { router } from '@kit.ArkUI'
import { RouterPath } from '../../common/router/RouterPath'
import { APP_LINKS } from '../../common/Constants'

@Entry
@Component
struct PrivacySettingsPage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0

  private openWebPage(title: string, url: string) {
    router.pushUrl({
      url: RouterPath.WEB_BROWSER,
      params: {
        title: title,
        url: url
      }
    })
  }

  build() {
    Column() {
      // 标题栏
      Row() {
        Image($r('app.media.ic_back'))
          .width(24)
          .height(24)
          .onClick(() => {
            router.back()
          })
        
        Text('用户条款与隐私协议')
          .fontSize(18)
          .fontWeight(FontWeight.Bold)
          .fontColor('#333333')
          .layoutWeight(1)
          .textAlign(TextAlign.Center)
        
        Blank().width(24) // 占位保持居中
      }
      .width('100%')
      .height(this.topSafeHeight + 56)
      .padding({ left: 16, right: 16, top: this.topSafeHeight })
      .backgroundColor(Color.White)
      
      Divider().color('#F0F0F0')

      Scroll() {
        Column() {
          // 基础协议
          Text('基础协议')
            .fontSize(13)
            .fontColor('#999999')
            .width('100%')
            .margin({ left: 4, bottom: 8 })

          Column() {
            this.SettingItem('用户协议', '#333333', () => {
              this.openWebPage('用户协议', APP_LINKS.USER_TERMS_URL)
            })
            Divider().color('#F0F0F0').margin({ left: 16 })
            this.SettingItem('隐私政策', '#333333', () => {
              this.openWebPage('隐私政策', APP_LINKS.PRIVACY_POLICY_URL)
            })
            Divider().color('#F0F0F0').margin({ left: 16 })
            this.SettingItem('付款服务协议', '#333333', () => {
              this.openWebPage('付款服务协议', APP_LINKS.PAYMENT_AGREEMENT_URL)
            })
          }
          .width('100%')
          .backgroundColor(Color.White)
          .borderRadius(12)

          // 详细清单与声明
          Text('详细清单与声明')
            .fontSize(13)
            .fontColor('#999999')
            .width('100%')
            .margin({ left: 4, top: 20, bottom: 8 })

          Column() {
            this.SettingItem('已收集个人信息清单', '#2196F3', () => {
              this.openWebPage('已收集个人信息清单', APP_LINKS.COLLECTED_INFO_LIST_URL)
            })
            Divider().color('#F0F0F0').margin({ left: 16 })
            this.SettingItem('第三方共享个人信息清单', '#2196F3', () => {
              this.openWebPage('第三方共享个人信息清单', APP_LINKS.SHARED_INFO_LIST_URL)
            })
            Divider().color('#F0F0F0').margin({ left: 16 })
            this.SettingItem('儿童隐私声明', '#333333', () => {
              this.openWebPage('儿童隐私声明', APP_LINKS.CHILDREN_PRIVACY_URL)
            })
          }
          .width('100%')
          .backgroundColor(Color.White)
          .borderRadius(12)

          Blank().height(40)
        }
        .width('100%')
        .padding(16)
        .justifyContent(FlexAlign.Start)
      }
      .layoutWeight(1)
      .align(Alignment.Top)
    }
    .width('100%')
    .height('100%')
    .backgroundColor('#F5F6FA')
    .justifyContent(FlexAlign.Start)
  }

  @Builder
  SettingItem(title: string, color: string, onClickAction: () => void) {
    Row() {
      Text(title)
        .fontSize(15)
        .fontColor(color)
        .layoutWeight(1)

      Image($r('app.media.ic_arrow_right'))
        .width(20)
        .height(20)
        .opacity(0.4)
        .fillColor('#A0A0A0')
    }
    .width('100%')
    .height(56)
    .padding({ left: 16, right: 16 })
    .onClick(onClickAction)
  }
}
