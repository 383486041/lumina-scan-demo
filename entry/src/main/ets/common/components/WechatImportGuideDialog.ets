/**
 * 微信导入引导弹窗
 * 对齐安卓端 WechatImportGuideDialog（BottomSheet）
 * 引导用户从微信分享文件到本应用
 */
import { promptAction, ComponentContent, UIContext } from '@kit.ArkUI'
import { bundleManager, common, Want } from '@kit.AbilityKit'
import { ToastUtil } from './ToastUtil'
import { AppBootstrap } from '../AppBootstrap'

/**
 * 弹窗参数
 */
class WechatGuideParams {
  closeAction: () => void = () => {}
}

/**
 * 微信导入引导弹窗内容组件
 */
@Component
struct WechatGuideContent {
  params: WechatGuideParams = new WechatGuideParams()

  build() {
    Column() {
      // 顶部拖动条
      Row()
        .width(40)
        .height(4)
        .backgroundColor('#DDDDDD')
        .borderRadius(2)
        .margin({ top: 12 })

      // 标题
      Text('从微信导入文件')
        .fontSize(18)
        .fontWeight(FontWeight.Bold)
        .fontColor('#1A1A1A')
        .margin({ top: 20 })

      // 副标题
      Text('请按以下步骤操作')
        .fontSize(14)
        .fontColor('#888888')
        .margin({ top: 8 })

      // 步骤卡片
      Column() {
        this.StepRow('1', '打开微信，找到要导入的文件或图片')
        this.StepRow('2', '打开文件，点击「更多」，选择「其他应用打开」')
        this.StepRow('3', '在应用列表中选择「扫描兔」')
      }
      .width('calc(100% - 48vp)')
      .padding(20)
      .margin({ top: 20, left: 24, right: 24 })
      .backgroundColor('#F8F9FC')
      .borderRadius(16)
      .border({ width: 1, color: '#E8EBF0' })

      // 提示文字
      Text('文件将自动导入并进行转换')
        .fontSize(12)
        .fontColor('#888888')
        .margin({ top: 16 })

      // 底部按钮区域
      Row() {
        // 知道了
        Text('知道了')
          .fontSize(15)
          .fontColor('#666666')
          .textAlign(TextAlign.Center)
          .height(48)
          .layoutWeight(1)
          .backgroundColor('#F5F5F5')
          .borderRadius(8)
          .onClick(() => {
            this.params.closeAction()
          })

        Blank().width(16)

        // 打开微信
        Row() {
          Image($r('app.media.ic_wechat_white'))
            .width(20)
            .height(20)
            .margin({ right: 8 })

          Text('打开微信')
            .fontSize(15)
            .fontWeight(FontWeight.Bold)
            .fontColor(Color.White)
        }
        .height(48)
        .layoutWeight(1.5)
        .justifyContent(FlexAlign.Center)
        .backgroundColor('#07C160')
        .borderRadius(12)
        .onClick(() => {
          this.params.closeAction()
          WechatImportGuideDialog.launchWechat()
        })
      }
      .width('100%')
      .padding({ left: 24, right: 24 })
      .margin({ top: 20, bottom: 24 })
    }
    .width('100%')
    .backgroundColor(Color.White)
    .borderRadius({ topLeft: 24, topRight: 24 })
    .alignItems(HorizontalAlign.Center)
  }

  @Builder
  StepRow(number: string, text: string) {
    Row() {
      // 步骤编号圆形
      Text(number)
        .fontSize(12)
        .fontWeight(FontWeight.Bold)
        .fontColor(Color.White)
        .textAlign(TextAlign.Center)
        .width(24)
        .height(24)
        .borderRadius(12)
        .backgroundColor('#0951EB')

      // 步骤描述
      Text(text)
        .fontSize(14)
        .fontColor('#333333')
        .layoutWeight(1)
        .margin({ left: 12 })
        .lineHeight(20)
    }
    .width('100%')
    .alignItems(VerticalAlign.Center)
    .margin({ top: number === '1' ? 0 : 16 })
  }
}

@Builder
function WechatGuideContentBuilder(params: WechatGuideParams) {
  WechatGuideContent({ params: params })
}

/**
 * 微信导入引导弹窗工具类
 */
export class WechatImportGuideDialog {
  private static currentContent: ComponentContent<WechatGuideParams> | null = null
  private static currentUIContext: UIContext | null = null

  /**
   * 显示微信导入引导弹窗
   */
  static show(): void {
    try {
      const uiContext = WechatImportGuideDialog.getUIContext()
      if (!uiContext) {
        console.error('[WechatImportGuideDialog] UIContext not found')
        return
      }

      const params = new WechatGuideParams()
      params.closeAction = () => {
        WechatImportGuideDialog.close()
      }

      const contentNode = new ComponentContent(uiContext, wrapBuilder(WechatGuideContentBuilder), params)
      WechatImportGuideDialog.currentContent = contentNode
      WechatImportGuideDialog.currentUIContext = uiContext

      const dialogOptions: promptAction.BaseDialogOptions = {
        alignment: DialogAlignment.Bottom,
        autoCancel: true,
        maskColor: '#66000000'
      }

      uiContext.getPromptAction().openCustomDialog(contentNode, dialogOptions)
        .catch((err: Error) => {
          console.error(`[WechatImportGuideDialog] openCustomDialog failed: ${err.message}`)
        })
    } catch (err) {
      console.error(`[WechatImportGuideDialog] show error: ${JSON.stringify(err)}`)
    }
  }

  private static close(): void {
    try {
      if (WechatImportGuideDialog.currentContent && WechatImportGuideDialog.currentUIContext) {
        WechatImportGuideDialog.currentUIContext.getPromptAction()
          .closeCustomDialog(WechatImportGuideDialog.currentContent)
        WechatImportGuideDialog.currentContent = null
        WechatImportGuideDialog.currentUIContext = null
      }
    } catch (err) {
      console.error(`[WechatImportGuideDialog] close error: ${JSON.stringify(err)}`)
    }
  }

  private static getUIContext(): UIContext | null {
    try {
      const ctx = AppStorage.get<UIContext>('uiContext')
      return ctx || null
    } catch (err) {
      return null
    }
  }

  /**
   * 启动微信应用
   * HarmonyOS NEXT 需要在 module.json5 声明 querySchemes: ["weixin"]
   * 然后通过 canOpenLink 检查 + startAbility 启动
   */
  static async launchWechat(): Promise<void> {
    let context: common.UIAbilityContext | null = null
    try {
      context = AppBootstrap.getContext()
    } catch (_e) {
      context = null
    }
    if (!context) {
      ToastUtil.showShort('请手动切换到微信')
      return
    }

    // 先检查系统是否能处理 weixin:// scheme
    try {
      const canOpen = bundleManager.canOpenLink('weixin://')
      console.info(`[WechatImportGuideDialog] canOpenLink weixin: ${canOpen}`)
      if (!canOpen) {
        ToastUtil.showShort('未检测到微信，请确认已安装')
        return
      }
    } catch (checkErr) {
      console.warn(`[WechatImportGuideDialog] canOpenLink check failed: ${JSON.stringify(checkErr)}`)
      // canOpenLink 失败不阻断，继续尝试启动
    }

    // startAbility 通过隐式 Want 匹配 weixin:// scheme
    try {
      const want: Want = {
        uri: 'weixin://',
        action: 'ohos.want.action.viewData',
      }
      await context.startAbility(want)
      console.info('[WechatImportGuideDialog] startAbility weixin:// success')
      return
    } catch (err1) {
      console.warn(`[WechatImportGuideDialog] startAbility weixin:// failed: ${JSON.stringify(err1)}`)
    }

    // 兜底：提示用户手动切换
    ToastUtil.showShort('请手动切换到微信，选择文件分享到本应用')
  }
}
