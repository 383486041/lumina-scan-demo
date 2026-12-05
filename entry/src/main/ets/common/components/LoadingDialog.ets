/**
 * 加载弹窗组件
 */

/**
 * 加载弹窗控制器
 */
export class LoadingDialogController {
  private static customDialogController: CustomDialogController | null = null

  /**
   * 显示加载弹窗
   * @param message 提示消息
   */
  static show(message: string = '加载中...'): void {
    // 由于 CustomDialogController 需要在组件中创建
    // 这里提供一个占位实现，实际使用时需要在页面组件中创建
    console.info(`[LoadingDialog] Show: ${message}`)
  }

  /**
   * 隐藏加载弹窗
   */
  static hide(): void {
    if (LoadingDialogController.customDialogController) {
      LoadingDialogController.customDialogController.close()
      LoadingDialogController.customDialogController = null
    }
  }
}

/**
 * 加载弹窗内容组件
 */
@CustomDialog
export struct LoadingDialog {
  controller?: CustomDialogController
  @Prop message: string = '加载中...'

  build() {
    Column() {
      LoadingProgress()
        .width(60)
        .height(60)
        .color('#FF8C00')

      Text(this.message)
        .fontSize(14)
        .fontColor('#666666')
        .margin({ top: 16 })
    }
    .width(140)
    .height(140)
    .padding(20)
    .backgroundColor(Color.White)
    .borderRadius(12)
    .justifyContent(FlexAlign.Center)
    .alignItems(HorizontalAlign.Center)
  }
}
