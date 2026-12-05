/**
 * Toast 工具类
 * 封装轻量级提示
 */
import { promptAction } from '@kit.ArkUI'

/**
 * Toast 显示位置
 */
export enum ToastPosition {
  TOP = 0,
  CENTER = 1,
  BOTTOM = 2
}

/**
 * Toast 工具类
 */
export class ToastUtil {
  /**
   * 显示 Toast
   * @param message 消息内容
   * @param duration 显示时长 (毫秒)
   * @param position 显示位置
   */
  static show(message: string, duration: number = 2000, position: ToastPosition = ToastPosition.BOTTOM): void {
    promptAction.showToast({
      message: message,
      duration: duration,
      bottom: position === ToastPosition.BOTTOM ? 100 : undefined,
    })
  }

  /**
   * 显示短时 Toast (1.5秒)
   * @param message 消息内容
   */
  static showShort(message: string): void {
    ToastUtil.show(message, 1500)
  }

  /**
   * 显示长时 Toast (3秒)
   * @param message 消息内容
   */
  static showLong(message: string): void {
    ToastUtil.show(message, 3000)
  }

  /**
   * 显示成功提示
   * @param message 消息内容
   */
  static success(message: string): void {
    ToastUtil.show(message, 2000)
  }

  /**
   * 显示错误提示
   * @param message 消息内容
   */
  static error(message: string): void {
    ToastUtil.show(message, 3000)
  }

  /**
   * 显示警告提示
   * @param message 消息内容
   */
  static warning(message: string): void {
    ToastUtil.show(message, 2500)
  }

  /**
   * 显示"该功能开发中"弹窗
   */
  static showDeveloping(): void {
    promptAction.showDialog({
      title: '提示',
      message: '该功能开发中',
      buttons: [{ text: '知道了', color: '#5599FF' }]
    })
  }
}
