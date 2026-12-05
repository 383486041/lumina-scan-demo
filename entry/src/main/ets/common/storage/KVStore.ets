/**
 * KV 存储封装
 * 基于 @ohos.data.preferences 封装键值存储
 * 替代 Android DataStore / SharedPreferences
 */
import { preferences } from '@kit.ArkData'
import { common } from '@kit.AbilityKit'

/**
 * KV 存储管理器
 */
export class KVStore {
  private static store: preferences.Preferences | null = null
  private static readonly STORE_NAME: string = 'ktt_preferences'

  /**
   * 初始化存储
   * @param context 上下文
   */
  static async init(context: common.UIAbilityContext): Promise<void> {
    if (KVStore.store) {
      return
    }

    try {
      KVStore.store = await preferences.getPreferences(context, KVStore.STORE_NAME)
      console.info('[KVStore] Initialized successfully')
    } catch (err) {
      console.error(`[KVStore] Init failed: ${JSON.stringify(err)}`)
      throw new Error(`[KVStore] Init failed: ${JSON.stringify(err)}`)
    }
  }

  /**
   * 检查是否已初始化
   */
  private static checkInit(): void {
    if (!KVStore.store) {
      throw new Error('[KVStore] Not initialized. Call init() first.')
    }
  }

  /**
   * 存储字符串值
   * @param key 键
   * @param value 值
   */
  static async put(key: string, value: preferences.ValueType): Promise<void> {
    KVStore.checkInit()
    try {
      await KVStore.store!.put(key, value)
      await KVStore.store!.flush()
    } catch (err) {
      console.error(`[KVStore] Put failed: ${JSON.stringify(err)}`)
      throw new Error(`[KVStore] Put failed: ${JSON.stringify(err)}`)
    }
  }

  /**
   * 获取值
   * @param key 键
   * @param defaultValue 默认值
   * @returns 值
   */
  static async get<T extends preferences.ValueType>(key: string, defaultValue?: T): Promise<T | undefined> {
    KVStore.checkInit()
    try {
      const value = await KVStore.store!.get(key, defaultValue as preferences.ValueType)
      return value as T
    } catch (err) {
      console.error(`[KVStore] Get failed: ${JSON.stringify(err)}`)
      return defaultValue
    }
  }

  /**
   * 获取字符串
   */
  static async getString(key: string, defaultValue: string = ''): Promise<string> {
    const value = await KVStore.get<string>(key, defaultValue)
    return value ?? defaultValue
  }

  /**
   * 获取数字
   */
  static async getNumber(key: string, defaultValue: number = 0): Promise<number> {
    const value = await KVStore.get<number>(key, defaultValue)
    return value ?? defaultValue
  }

  /**
   * 获取布尔值
   */
  static async getBoolean(key: string, defaultValue: boolean = false): Promise<boolean> {
    const value = await KVStore.get<boolean>(key, defaultValue)
    return value ?? defaultValue
  }

  /**
   * 存储对象 (JSON序列化)
   * @param key 键
   * @param value 对象值
   */
  static async putObject<T>(key: string, value: T): Promise<void> {
    const jsonStr = JSON.stringify(value)
    await KVStore.put(key, jsonStr)
  }

  /**
   * 获取对象 (JSON反序列化)
   * @param key 键
   * @returns 对象值
   */
  static async getObject<T>(key: string): Promise<T | null> {
    const jsonStr = await KVStore.getString(key)
    if (!jsonStr) {
      return null
    }
    try {
      return JSON.parse(jsonStr) as T
    } catch (err) {
      console.error(`[KVStore] Parse object failed: ${JSON.stringify(err)}`)
      return null
    }
  }

  /**
   * 检查键是否存在
   * @param key 键
   * @returns 是否存在
   */
  static async has(key: string): Promise<boolean> {
    KVStore.checkInit()
    try {
      return await KVStore.store!.has(key)
    } catch (err) {
      console.error(`[KVStore] Has failed: ${JSON.stringify(err)}`)
      return false
    }
  }

  /**
   * 删除键
   * @param key 键
   */
  static async delete(key: string): Promise<void> {
    KVStore.checkInit()
    try {
      await KVStore.store!.delete(key)
      await KVStore.store!.flush()
    } catch (err) {
      console.error(`[KVStore] Delete failed: ${JSON.stringify(err)}`)
      throw new Error(`[KVStore] Delete failed: ${JSON.stringify(err)}`)
    }
  }

  /**
   * 清空所有数据
   */
  static async clear(): Promise<void> {
    KVStore.checkInit()
    try {
      await KVStore.store!.clear()
      await KVStore.store!.flush()
    } catch (err) {
      console.error(`[KVStore] Clear failed: ${JSON.stringify(err)}`)
      throw new Error(`[KVStore] Clear failed: ${JSON.stringify(err)}`)
    }
  }
}
