/**
 * 工具类模块
 */

// 导出图片选择工具
export { ImagePicker, ImportManager, ImportSource } from './ImagePicker'
export type { PickResult, PickConfig } from './ImagePicker'

// 导出图片处理工具
export { ImageUtil } from './ImageUtil'
export type { ImageInfo, SaveOptions, LoadOptions } from './ImageUtil'

/**
 * 日期格式化工具
 */
export class DateUtil {
  /**
   * 格式化日期
   * @param timestamp 时间戳
   * @param format 格式字符串
   */
  static format(timestamp: number, format: string = 'YYYY-MM-DD HH:mm:ss'): string {
    const date = new Date(timestamp)
    const year = date.getFullYear()
    const month = String(date.getMonth() + 1).padStart(2, '0')
    const day = String(date.getDate()).padStart(2, '0')
    const hours = String(date.getHours()).padStart(2, '0')
    const minutes = String(date.getMinutes()).padStart(2, '0')
    const seconds = String(date.getSeconds()).padStart(2, '0')

    return format
      .replace('YYYY', String(year))
      .replace('MM', month)
      .replace('DD', day)
      .replace('HH', hours)
      .replace('mm', minutes)
      .replace('ss', seconds)
  }

  /**
   * 格式化为相对时间
   * @param timestamp 时间戳
   */
  static formatRelative(timestamp: number): string {
    const now = Date.now()
    const diff = now - timestamp

    const minute = 60 * 1000
    const hour = 60 * minute
    const day = 24 * hour
    const week = 7 * day
    const month = 30 * day

    if (diff < minute) {
      return '刚刚'
    } else if (diff < hour) {
      return `${Math.floor(diff / minute)}分钟前`
    } else if (diff < day) {
      return `${Math.floor(diff / hour)}小时前`
    } else if (diff < week) {
      return `${Math.floor(diff / day)}天前`
    } else if (diff < month) {
      return `${Math.floor(diff / week)}周前`
    } else {
      return DateUtil.format(timestamp, 'YYYY-MM-DD')
    }
  }

  /**
   * 判断是否是今天
   */
  static isToday(timestamp: number): boolean {
    const date = new Date(timestamp)
    const today = new Date()
    return date.getFullYear() === today.getFullYear() &&
      date.getMonth() === today.getMonth() &&
      date.getDate() === today.getDate()
  }
}

/**
 * 字符串工具
 */
export class StringUtil {
  /**
   * 判断字符串是否为空
   */
  static isEmpty(str: string | undefined | null): boolean {
    return str === undefined || str === null || str.trim().length === 0
  }

  /**
   * 判断字符串是否不为空
   */
  static isNotEmpty(str: string | undefined | null): boolean {
    return !StringUtil.isEmpty(str)
  }

  /**
   * 截取字符串
   * @param str 原字符串
   * @param maxLength 最大长度
   * @param suffix 超出后的后缀
   */
  static truncate(str: string, maxLength: number, suffix: string = '...'): string {
    if (str.length <= maxLength) {
      return str
    }
    return str.substring(0, maxLength - suffix.length) + suffix
  }

  /**
   * 生成随机字符串
   * @param length 长度
   */
  static random(length: number = 8): string {
    const chars = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789'
    let result = ''
    for (let i = 0; i < length; i++) {
      result += chars.charAt(Math.floor(Math.random() * chars.length))
    }
    return result
  }
}

/**
 * 数组工具
 */
export class ArrayUtil {
  /**
   * 判断数组是否为空
   */
  static isEmpty<T>(arr: T[] | undefined | null): boolean {
    return arr === undefined || arr === null || arr.length === 0
  }

  /**
   * 判断数组是否不为空
   */
  static isNotEmpty<T>(arr: T[] | undefined | null): boolean {
    return !ArrayUtil.isEmpty(arr)
  }

  /**
   * 数组去重 (仅支持基本类型)
   */
  static unique<T>(arr: T[]): T[] {
    const result: T[] = []
    for (const item of arr) {
      if (result.indexOf(item) === -1) {
        result.push(item)
      }
    }
    return result
  }

  /**
   * 字符串数组去重
   */
  static uniqueStrings(arr: string[]): string[] {
    const set = new Set<string>()
    const result: string[] = []
    for (const item of arr) {
      if (!set.has(item)) {
        set.add(item)
        result.push(item)
      }
    }
    return result
  }
}

/**
 * 防抖回调类型
 */
type DebouncedCallback = () => void

/**
 * 创建防抖函数
 * @param fn 需要防抖的函数
 * @param delay 延迟时间 (毫秒)
 */
export function createDebounce(fn: DebouncedCallback, delay: number): DebouncedCallback {
  let timeoutId: number = -1

  return (): void => {
    if (timeoutId !== -1) {
      clearTimeout(timeoutId)
    }
    timeoutId = setTimeout(() => {
      fn()
      timeoutId = -1
    }, delay)
  }
}

/**
 * 创建节流函数
 * @param fn 需要节流的函数
 * @param interval 间隔时间 (毫秒)
 */
export function createThrottle(fn: DebouncedCallback, interval: number): DebouncedCallback {
  let lastTime = 0

  return (): void => {
    const now = Date.now()
    if (now - lastTime >= interval) {
      fn()
      lastTime = now
    }
  }
}

/**
 * 延迟执行
 * @param ms 延迟时间 (毫秒)
 */
export function delay(ms: number): Promise<void> {
  return new Promise<void>(resolve => setTimeout(resolve, ms))
}
