/**
 * 路由管理器
 * 统一封装页面跳转、参数传递、返回结果处理
 */
import { router } from '@kit.ArkUI'
import { RouterPath } from './RouterPath'

/**
 * 路由参数接口
 */
export interface RouterParams {
  [key: string]: string | number | boolean | object | undefined
}

/**
 * 路由管理器
 */
export class RouterManager {
  /**
   * 跳转到指定页面
   * @param path 页面路径
   * @param params 页面参数
   */
  static push(path: string, params?: RouterParams): void {
    router.pushUrl({
      url: path,
      params: params
    }).catch((err: Error) => {
      console.error(`[Router] Push failed: ${err.message}`)
    })
  }

  /**
   * 跳转到指定页面（替换当前页面）
   * @param path 页面路径
   * @param params 页面参数
   */
  static replace(path: string, params?: RouterParams): void {
    router.replaceUrl({
      url: path,
      params: params
    }).catch((err: Error) => {
      console.error(`[Router] Replace failed: ${err.message}`)
    })
  }

  /**
   * 返回上一页
   */
  static back(): void {
    router.back()
  }

  /**
   * 返回到指定页面
   * @param path 目标页面路径
   */
  static backTo(path: string): void {
    router.back({
      url: path
    })
  }

  /**
   * 清空页面栈并跳转
   * @param path 页面路径
   * @param params 页面参数
   */
  static clear(path: string, params?: RouterParams): void {
    router.clear()
    RouterManager.replace(path, params)
  }

  /**
   * 获取当前页面参数
   * @returns 页面参数对象
   */
  static getParams(): RouterParams {
    return router.getParams() as RouterParams || {}
  }

  /**
   * 获取页面栈长度
   * @returns 页面栈长度
   */
  static getLength(): number {
    return router.getLength()
  }

  /**
   * 获取当前页面状态
   */
  static getState(): router.RouterState {
    return router.getState()
  }
}

// 导出默认实例方法，方便使用
export const push = RouterManager.push
export const replace = RouterManager.replace
export const back = RouterManager.back
export const backTo = RouterManager.backTo
export const clear = RouterManager.clear
export const getParams = RouterManager.getParams
