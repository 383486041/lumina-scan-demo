/**
 * 确认弹窗组件
 */
import { promptAction } from '@kit.ArkUI'

/**
 * 确认弹窗按钮
 */
export interface DialogButton {
  text: string
  color?: ResourceColor
  action?: () => void
}

/**
 * 确认弹窗配置
 */
export interface ConfirmDialogConfig {
  title?: string
  message: string
  confirmText?: string
  cancelText?: string
  confirmColor?: ResourceColor
  cancelColor?: ResourceColor
  onConfirm?: () => void
  onCancel?: () => void
}

/**
 * 确认弹窗工具类
 */
export class ConfirmDialogUtil {
  /**
   * 显示确认弹窗
   * @param config 弹窗配置
   */
  static show(config: ConfirmDialogConfig): void {
    promptAction.showDialog({
      title: config.title || '提示',
      message: config.message,
      buttons: [
        {
          text: config.cancelText || '取消',
          color: config.cancelColor as string || '#999999'
        },
        {
          text: config.confirmText || '确定',
          color: config.confirmColor as string || '#007AFF'
        }
      ]
    }).then((result) => {
      if (result.index === 1) {
        config.onConfirm?.()
      } else {
        config.onCancel?.()
      }
    }).catch((err: Error) => {
      console.error(`[ConfirmDialog] Show failed: ${err.message}`)
    })
  }

  /**
   * 显示警告弹窗
   * @param message 警告消息
   * @param onConfirm 确认回调
   */
  static showWarning(message: string, onConfirm?: () => void): void {
    ConfirmDialogUtil.show({
      title: '警告',
      message: message,
      confirmText: '确定',
      confirmColor: '#FF6B6B',
      onConfirm: onConfirm
    })
  }

  /**
   * 显示删除确认弹窗
   * @param message 删除提示消息
   * @param onConfirm 确认回调
   */
  static showDeleteConfirm(message: string = '确定要删除吗？', onConfirm?: () => void): void {
    ConfirmDialogUtil.show({
      title: '删除确认',
      message: message,
      confirmText: '删除',
      confirmColor: '#FF3B30',
      onConfirm: onConfirm
    })
  }

  /**
   * 显示简单提示弹窗（只有确定按钮）
   * @param title 标题
   * @param message 消息
   * @param onConfirm 确认回调
   */
  static showAlert(title: string, message: string, onConfirm?: () => void): void {
    promptAction.showDialog({
      title: title,
      message: message,
      buttons: [
        {
          text: '确定',
          color: '#007AFF'
        }
      ]
    }).then(() => {
      onConfirm?.()
    }).catch((err: Error) => {
      console.error(`[ConfirmDialog] ShowAlert failed: ${err.message}`)
    })
  }
}

/**
 * 自定义确认弹窗组件
 */
@CustomDialog
export struct ConfirmDialog {
  controller?: CustomDialogController
  @Prop title: string = '提示'
  @Prop message: string = ''
  @Prop confirmText: string = '确定'
  @Prop cancelText: string = '取消'
  onConfirm?: () => void
  onCancel?: () => void

  build() {
    Column() {
      // 标题
      Text(this.title)
        .fontSize(18)
        .fontWeight(FontWeight.Bold)
        .fontColor('#333333')
        .margin({ bottom: 16 })

      // 消息内容
      Text(this.message)
        .fontSize(15)
        .fontColor('#666666')
        .textAlign(TextAlign.Center)
        .margin({ bottom: 24 })

      // 按钮区域
      Row() {
        // 取消按钮
        Button(this.cancelText)
          .type(ButtonType.Normal)
          .backgroundColor('#F5F5F5')
          .fontColor('#666666')
          .fontSize(16)
          .height(44)
          .layoutWeight(1)
          .borderRadius(8)
          .onClick(() => {
            this.controller?.close()
            this.onCancel?.()
          })

        Blank().width(12)

        // 确认按钮
        Button(this.confirmText)
          .type(ButtonType.Normal)
          .backgroundColor('#007AFF')
          .fontColor(Color.White)
          .fontSize(16)
          .height(44)
          .layoutWeight(1)
          .borderRadius(8)
          .onClick(() => {
            this.controller?.close()
            this.onConfirm?.()
          })
      }
      .width('100%')
    }
    .width('80%')
    .padding(24)
    .backgroundColor(Color.White)
    .borderRadius(16)
  }
}
