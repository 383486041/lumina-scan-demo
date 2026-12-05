/**
 * 启动页 / 品牌页（对齐设计稿 01 · 品牌页）
 * 深空底 + 品牌图 + 正式 App 图标，2 秒后进入主页面
 */
import { router } from '@kit.ArkUI'
import { Brand, LumiColor } from '../common/theme/LumiTheme'

@Entry
@Component
struct BrandPage {
  private timeoutId: number = -1

  aboutToAppear(): void {
    this.timeoutId = setTimeout(() => {
      this.navigateToMain()
    }, 2000)
  }

  aboutToDisappear(): void {
    if (this.timeoutId !== -1) {
      clearTimeout(this.timeoutId)
    }
  }

  private navigateToMain(): void {
    router.replaceUrl({ url: 'pages/MainPage' })
  }

  build() {
    Stack() {
      // 背景图
      Image($r('app.media.first_bg'))
        .width('100%')
        .height('100%')
        .objectFit(ImageFit.Cover)

      // 压暗蒙层
      Column()
        .width('100%')
        .height('100%')
        .linearGradient({
          angle: 180,
          colors: [['rgba(9,13,30,0.28)', 0], ['rgba(9,13,30,0.72)', 0.55], ['rgba(9,13,30,0.96)', 1]]
        })

      Column() {
        // 品牌区
        Column() {
          Image($r('app.media.startIcon'))
            .width(104)
            .height(104)
            .borderRadius(26)
            .border({ width: 1.5, color: 'rgba(255,255,255,0.28)' })
            .shadow({ radius: 54, color: '#8C4F46E5', offsetX: 0, offsetY: 22 })

          Text(Brand.NAME)
            .fontSize(28)
            .fontWeight(FontWeight.Bold)
            .fontColor('#FFFFFF')
            .letterSpacing(3.5)
            .margin({ top: 18 })

          Text(Brand.SLOGAN)
            .fontSize(12.5)
            .fontColor('rgba(255,255,255,0.88)')
            .letterSpacing(1.4)
            .margin({ top: 8 })

          Row() {
            Text('AI 光学增强 · 4K 无影还原')
              .fontSize(10.5)
              .fontWeight(FontWeight.Medium)
              .fontColor('#E0E7FF')
          }
          .padding({ left: 14, right: 14, top: 5, bottom: 5 })
          .borderRadius(999)
          .backgroundColor('rgba(255,255,255,0.12)')
          .border({ width: 1, color: 'rgba(255,255,255,0.22)' })
          .margin({ top: 20 })
        }
        .layoutWeight(1)
        .width('100%')
        .justifyContent(FlexAlign.Center)
        .alignItems(HorizontalAlign.Center)

        Text(`${Brand.VERSION} · 鸿蒙原生智能扫描引擎`)
          .fontSize(11)
          .fontColor('rgba(255,255,255,0.72)')
          .margin({ bottom: 42 })
      }
      .width('100%')
      .height('100%')
      .alignItems(HorizontalAlign.Center)
    }
    .width('100%')
    .height('100%')
    .backgroundColor(LumiColor.DARK_BG)
    .expandSafeArea([SafeAreaType.SYSTEM], [SafeAreaEdge.TOP, SafeAreaEdge.BOTTOM])
  }
}
