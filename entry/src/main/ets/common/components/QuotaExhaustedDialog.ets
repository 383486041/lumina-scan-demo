/**
 * 配额不足弹窗
 * 自定义 UI 弹窗，对齐安卓端 QuotaAlertDialog
 * 提示用户功能配额已用完，引导升级 VIP
 */
import { promptAction, router, ComponentContent, UIContext } from '@kit.ArkUI'
import { RouterPath } from '../router/RouterPath'
import { VipUpgradeDialog } from './VipUpgradeDialog'

/**
 * 弹窗参数
 */
class QuotaAlertParams {
  featureName: string = ''
  usedCount: number = 0
  maxCount: number = 0
  closeAction: () => void = () => {}
}

/**
 * 功能图标项
 */
interface QuotaFeatureItem {
  icon: Resource
  label: string
}

/**
 * 配额不足弹窗内容 Builder
 */
@Builder
function QuotaAlertContentBuilder(params: QuotaAlertParams) {
  Column() {
    Stack({ alignContent: Alignment.TopStart }) {
      // 主卡片
      Column() {
        // 顶部渐变装饰区
        Row()
          .width('100%')
          .height(60)
          .linearGradient({
            angle: 135,
            colors: [['#FFDDB8', 0], ['#FFE8CC', 0.5], ['#FFF0DD', 1]]
          })
          .borderRadius({ topLeft: 20, topRight: 20 })

        // 标题
        Text('本月免费次数已用完')
          .fontSize(20)
          .fontWeight(FontWeight.Bold)
          .fontColor('#8B4513')
          .margin({ top: -20 })

        // 使用信息
        Text(`${params.featureName}本月已使用 ${params.usedCount} 次`)
          .fontSize(14)
          .fontColor('#996633')
          .margin({ top: 16 })

        // 配额限制
        Text(`免费用户本月可使用 ${params.maxCount} 次`)
          .fontSize(14)
          .fontColor('#996633')
          .margin({ top: 4 })

        // VIP 提示
        Text('升级VIP以下服务无限使用')
          .fontSize(16)
          .fontWeight(FontWeight.Bold)
          .fontColor('#CC6600')
          .margin({ top: 24 })

        // 功能图标区域（对齐安卓端 dialog_quota_alert.xml）
        Row() {
          // 智能扫描
          Column() {
            Row() {
              Image($r('app.media.intelligent_scanning'))
                .width(28)
                .height(28)
            }
            .width(48)
            .height(48)
            .borderRadius(24)
            .backgroundColor('#FFF0DD')
            .justifyContent(FlexAlign.Center)

            Text('智能扫描')
              .fontSize(12)
              .fontColor('#996633')
              .margin({ top: 8 })
          }
          .alignItems(HorizontalAlign.Center)

          Blank().width(12)

          // 扫描证件
          Column() {
            Row() {
              Image($r('app.media.cert_scan_icon'))
                .width(28)
                .height(28)
            }
            .width(48)
            .height(48)
            .borderRadius(24)
            .backgroundColor('#FFF0DD')
            .justifyContent(FlexAlign.Center)

            Text('扫描证件')
              .fontSize(12)
              .fontColor('#996633')
              .margin({ top: 8 })
          }
          .alignItems(HorizontalAlign.Center)

          Blank().width(12)

          // 转Office
          Column() {
            Row() {
              Image($r('app.media.to_word_icon'))
                .width(28)
                .height(28)
            }
            .width(48)
            .height(48)
            .borderRadius(24)
            .backgroundColor('#FFF0DD')
            .justifyContent(FlexAlign.Center)

            Text('转Office')
              .fontSize(12)
              .fontColor('#996633')
              .margin({ top: 8 })
          }
          .alignItems(HorizontalAlign.Center)

          Blank().width(12)

          // 提取文字
          Column() {
            Row() {
              Image($r('app.media.extract_words_icon'))
                .width(28)
                .height(28)
            }
            .width(48)
            .height(48)
            .borderRadius(24)
            .backgroundColor('#FFF0DD')
            .justifyContent(FlexAlign.Center)

            Text('提取文字')
              .fontSize(12)
              .fontColor('#996633')
              .margin({ top: 8 })
          }
          .alignItems(HorizontalAlign.Center)
        }
        .margin({ top: 20 })
        .alignItems(VerticalAlign.Center)
        .justifyContent(FlexAlign.Center)

        // 按钮区域
        Row() {
          // 下月再用
          Text('下月再用')
            .fontSize(15)
            .fontColor('#666666')
            .textAlign(TextAlign.Center)
            .height(48)
            .layoutWeight(1)
            .backgroundColor('#F5F5F5')
            .borderRadius(24)
            .border({ width: 1, color: '#E0E0E0' })
            .onClick(() => {
              params.closeAction()
            })

          Blank().width(12)

          // 升级VIP
          Text('升级VIP')
            .fontSize(15)
            .fontWeight(FontWeight.Bold)
            .fontColor('#8B4513')
            .textAlign(TextAlign.Center)
            .height(48)
            .layoutWeight(1)
            .linearGradient({
              angle: 90,
              colors: [['#FFB347', 0], ['#FFCC80', 1]]
            })
            .borderRadius(24)
            .border({ width: 1, color: '#F5A623' })
            .onClick(() => {
              params.closeAction()
              // 对齐安卓端：QuotaAlertDialog dismiss → 打开 VipUpgradeDialog
              VipUpgradeDialog.show()
            })
        }
        .width('100%')
        .padding({ left: 20, right: 20 })
        .margin({ top: 24, bottom: 24 })
      }
      .width('100%')
      .linearGradient({
        angle: 135,
        colors: [['#FFF5E6', 0], ['#FFFAF5', 0.5], ['#FFF8EE', 1]]
      })
      .borderRadius(20)
      .clip(true)
      .alignItems(HorizontalAlign.Center)

      // 左上角钻石装饰
      Image($r('app.media.diamond'))
        .width(120)
        .height(100)
        .objectFit(ImageFit.Contain)
        .offset({ x: -30, y: -30 })
    }
    .width('100%')
    .clip(false)
  }
  .width('85%')
  .padding({ top: 30 })
}

/**
 * 配额不足弹窗工具类
 */
export class QuotaExhaustedDialog {
  private static currentContent: ComponentContent<QuotaAlertParams> | null = null
  private static currentUIContext: UIContext | null = null

  /**
   * 显示配额不足弹窗
   * @param featureName 功能名称（如"格式转换"）
   * @param usedCount 本月已使用次数
   * @param maxCount 免费配额上限
   */
  static show(featureName: string, usedCount: number, maxCount: number): void {
    try {
      const uiContext = QuotaExhaustedDialog.getUIContext()
      if (!uiContext) {
        QuotaExhaustedDialog.showFallback(featureName, usedCount, maxCount)
        return
      }

      const params = new QuotaAlertParams()
      params.featureName = featureName
      params.usedCount = usedCount
      params.maxCount = maxCount
      params.closeAction = () => {
        QuotaExhaustedDialog.close()
      }

      const contentNode = new ComponentContent(uiContext, wrapBuilder(QuotaAlertContentBuilder), params)
      QuotaExhaustedDialog.currentContent = contentNode
      QuotaExhaustedDialog.currentUIContext = uiContext

      const overlayOptions: promptAction.BaseDialogOptions = {
        alignment: DialogAlignment.Center,
        autoCancel: true,
        maskColor: '#66000000'
      }

      uiContext.getPromptAction().openCustomDialog(contentNode, overlayOptions)
        .catch((err: Error) => {
          console.error(`[QuotaExhaustedDialog] openCustomDialog failed: ${err.message}`)
          QuotaExhaustedDialog.showFallback(featureName, usedCount, maxCount)
        })
    } catch (err) {
      console.error(`[QuotaExhaustedDialog] show error: ${JSON.stringify(err)}`)
      QuotaExhaustedDialog.showFallback(featureName, usedCount, maxCount)
    }
  }

  private static close(): void {
    try {
      if (QuotaExhaustedDialog.currentContent && QuotaExhaustedDialog.currentUIContext) {
        QuotaExhaustedDialog.currentUIContext.getPromptAction()
          .closeCustomDialog(QuotaExhaustedDialog.currentContent)
        QuotaExhaustedDialog.currentContent = null
        QuotaExhaustedDialog.currentUIContext = null
      }
    } catch (err) {
      console.error(`[QuotaExhaustedDialog] close error: ${JSON.stringify(err)}`)
    }
  }

  private static getUIContext(): UIContext | null {
    try {
      const windowStage = AppStorage.get<UIContext>('uiContext')
      if (windowStage) {
        return windowStage
      }
      return null
    } catch (err) {
      return null
    }
  }

  /**
   * 降级方案：系统弹窗
   */
  private static showFallback(featureName: string, usedCount: number, maxCount: number): void {
    const message = maxCount > 0
      ? `${featureName}功能本月已使用 ${usedCount} 次，免费用户每月可使用 ${maxCount} 次。\n\n升级 VIP 可享受无限次使用。`
      : `${featureName}功能免费次数已用完。\n\n升级 VIP 可享受无限次使用。`

    promptAction.showDialog({
      title: '本月免费次数已用完',
      message: message,
      buttons: [
        { text: '下月再用', color: '#666666' },
        { text: '升级VIP', color: '#FF8C00' }
      ]
    }).then((result) => {
      if (result.index === 1) {
        VipUpgradeDialog.show()
      }
    }).catch((err: Error) => {
      console.error(`[QuotaExhaustedDialog] fallback show failed: ${err.message}`)
    })
  }
}
