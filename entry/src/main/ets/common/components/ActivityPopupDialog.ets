import { promptAction, ComponentContent, UIContext } from '@kit.ArkUI'
import { ActivityPopupItem } from '../../services/ActivityPopupService'

class ActivityPopupDialogButton {
  text: string = ''
  color: string = ''

  constructor(text: string, color: string) {
    this.text = text
    this.color = color
  }
}

class ActivityPopupDialogParams {
  popup: ActivityPopupItem = new ActivityPopupItem()
  scene: string = 'home'
  closeAction: () => void = () => {}
  tapAction: () => void = () => {}
  dismissAction: () => void = () => {}
}

@Component
struct ActivityPopupDialogContent {
  params: ActivityPopupDialogParams = new ActivityPopupDialogParams()
  private static readonly WIDTH_SCALE: number = 1.2

  private getImageWidth(): number {
    const sourceWidth = this.params.popup.imageWidth > 0 ? this.params.popup.imageWidth : 300
    const scaledWidth = Math.round(sourceWidth * ActivityPopupDialogContent.WIDTH_SCALE)
    if (scaledWidth < 150) {
      return 150
    }
    if (scaledWidth > 290) {
      return 290
    }
    return scaledWidth
  }

  private getImageAspectRatio(): number {
    const sourceWidth = this.params.popup.imageWidth > 0 ? this.params.popup.imageWidth : 300
    const sourceHeight = this.params.popup.imageHeight > 0 ? this.params.popup.imageHeight : 400
    if (sourceWidth <= 0 || sourceHeight <= 0) {
      return 0.75
    }
    return sourceWidth / sourceHeight
  }

  private getImageHeight(): number {
    const aspectRatio = this.getImageAspectRatio()
    if (aspectRatio <= 0) {
      return this.getImageWidth()
    }
    return Math.round(this.getImageWidth() / aspectRatio)
  }

  private handleImageTap(): void {
    this.params.tapAction()
    this.params.closeAction()
  }

  private handleDismiss(): void {
    this.params.closeAction()
    this.params.dismissAction()
  }

  @Builder
  private PopupImageArea() {
    Row() {
      Image(this.params.popup.imageUrl)
        .width(this.getImageWidth())
        .height(this.getImageHeight())
        .objectFit(ImageFit.Contain)
        .borderRadius(20)
        .clip(true)
        .onClick(() => {
          this.handleImageTap()
        })
    }
    .width(this.getImageWidth())
    .height(this.getImageHeight())
    .justifyContent(FlexAlign.Center)
  }

  @Builder
  private PopupCloseArea() {
    Row() {
      Image($r('app.media.ic_close'))
        .width(28)
        .height(28)
        .padding(4)
        .backgroundColor('rgba(0,0,0,0.5)')
        .borderRadius(14)
        .fillColor('#FFFFFF')
        .onClick(() => {
          this.handleDismiss()
        })
    }
    .margin({ top: 8})
    .width('100%')
    .justifyContent(FlexAlign.Center)
  }

  build() {
    Column() {
      this.PopupImageArea()
      this.PopupCloseArea()
    }
    .width(this.getImageWidth())
    .alignItems(HorizontalAlign.Center)
    .backgroundColor(Color.Transparent)
  }
}

@Builder
function ActivityPopupDialogBuilder(params: ActivityPopupDialogParams) {
  ActivityPopupDialogContent({ params: params })
}

export class ActivityPopupDialog {
  private static currentContent: ComponentContent<ActivityPopupDialogParams> | null = null
  private static currentUIContext: UIContext | null = null

  static show(
    popup: ActivityPopupItem,
    tapAction: () => void,
    dismissAction: () => void = () => {},
    scene: string = 'home'
  ): void {
    try {
      const uiContext = ActivityPopupDialog.getUIContext()
      if (!uiContext) {
        ActivityPopupDialog.showFallback(popup, tapAction, dismissAction)
        return
      }

      const params = new ActivityPopupDialogParams()
      params.popup = popup
      params.tapAction = tapAction
      params.dismissAction = dismissAction
      params.scene = scene
      params.closeAction = () => {
        ActivityPopupDialog.close()
      }

      const contentNode = new ComponentContent(uiContext, wrapBuilder(ActivityPopupDialogBuilder), params)
      ActivityPopupDialog.currentContent = contentNode
      ActivityPopupDialog.currentUIContext = uiContext

      uiContext.getPromptAction().openCustomDialog(contentNode, {
        alignment: DialogAlignment.Center,
        autoCancel: false,
        maskColor: '#7F000000'
      }).catch((err: Error) => {
        console.error(`[ActivityPopupDialog] openCustomDialog failed: ${err.message}`)
        ActivityPopupDialog.close()
        ActivityPopupDialog.showFallback(popup, tapAction, dismissAction)
      })
    } catch (err) {
      console.error(`[ActivityPopupDialog] show failed: ${JSON.stringify(err)}`)
      ActivityPopupDialog.showFallback(popup, tapAction, dismissAction)
    }
  }

  static close(): void {
    try {
      if (ActivityPopupDialog.currentContent && ActivityPopupDialog.currentUIContext) {
        ActivityPopupDialog.currentUIContext.getPromptAction()
          .closeCustomDialog(ActivityPopupDialog.currentContent)
      }
    } catch (err) {
      console.error(`[ActivityPopupDialog] close failed: ${JSON.stringify(err)}`)
    }
    ActivityPopupDialog.currentContent = null
    ActivityPopupDialog.currentUIContext = null
  }

  private static getUIContext(): UIContext | null {
    try {
      return AppStorage.get<UIContext>('uiContext') || null
    } catch (_err) {
      return null
    }
  }

  private static showFallback(
    popup: ActivityPopupItem,
    tapAction: () => void,
    dismissAction: () => void
  ): void {
    try {
      const buttons: ActivityPopupDialogButton[] = [
        new ActivityPopupDialogButton('关闭', '#666666'),
        new ActivityPopupDialogButton('进入会员中心', '#FF8C00')
      ]

      promptAction.showDialog({
        title: popup.title || '活动弹窗',
        message: '点击进入会员中心，或关闭当前弹窗。',
        buttons: buttons
      }).then((result: promptAction.ShowDialogSuccessResponse) => {
        if (result.index === 1) {
          tapAction()
          return
        }
        dismissAction()
      }).catch((err: Error) => {
        console.error(`[ActivityPopupDialog] fallback show failed: ${err.message}`)
      })
    } catch (_err) {
      dismissAction()
    }
  }
}
