/**
 * 远端数据解析辅助工具
 */
export class RemoteDataHelper {
  static isRecord(value: Object | null | undefined): boolean {
    return typeof value === 'object' && value !== null && !Array.isArray(value)
  }

  static asRecord(value: Object | null | undefined): Record<string, Object> {
    if (RemoteDataHelper.isRecord(value)) {
      return value as Record<string, Object>
    }
    return {}
  }

  static asArray(value: Object | null | undefined): Array<Record<string, Object>> {
    if (!Array.isArray(value)) {
      return []
    }

    const list: Array<Record<string, Object>> = []
    const items = value as Array<Object>
    for (let index = 0; index < items.length; index++) {
      const item = items[index]
      if (RemoteDataHelper.isRecord(item)) {
        list.push(item as Record<string, Object>)
      }
    }
    return list
  }

  static unwrapData(value: Object | null | undefined): Record<string, Object> {
    let current = value
    for (let depth = 0; depth < 4; depth++) {
      if (!RemoteDataHelper.isRecord(current)) {
        break
      }
      const record = current as Record<string, Object>
      const nested = record['data']
      if (!nested || !RemoteDataHelper.isRecord(nested)) {
        return record
      }
      current = nested
    }
    return RemoteDataHelper.asRecord(current)
  }

  static readString(record: Record<string, Object>, keys: string[], defaultValue: string = ''): string {
    for (const key of keys) {
      const value = record[key]
      if (typeof value === 'string' && value.length > 0) {
        return value
      }
      if (typeof value === 'number' || typeof value === 'boolean') {
        return String(value)
      }
    }
    return defaultValue
  }

  static readNumber(record: Record<string, Object>, keys: string[], defaultValue: number = 0): number {
    for (const key of keys) {
      const value = record[key]
      if (typeof value === 'number') {
        return value
      }
      if (typeof value === 'string' && value.length > 0) {
        const parsed = Number(value)
        if (!isNaN(parsed)) {
          return parsed
        }
      }
    }
    return defaultValue
  }

  static readBoolean(record: Record<string, Object>, keys: string[], defaultValue: boolean = false): boolean {
    for (const key of keys) {
      const value = record[key]
      if (typeof value === 'boolean') {
        return value
      }
      if (typeof value === 'number') {
        return value === 1
      }
      if (typeof value === 'string') {
        if (value === 'true' || value === '1') {
          return true
        }
        if (value === 'false' || value === '0') {
          return false
        }
      }
    }
    return defaultValue
  }

  static readRecord(record: Record<string, Object>, keys: string[]): Record<string, Object> | undefined {
    for (const key of keys) {
      const value = record[key]
      if (RemoteDataHelper.isRecord(value)) {
        return value as Record<string, Object>
      }
    }
    return undefined
  }

  static readArray(record: Record<string, Object>, keys: string[]): Array<Record<string, Object>> {
    for (const key of keys) {
      const value = record[key]
      if (Array.isArray(value)) {
        return RemoteDataHelper.asArray(value as Object)
      }
    }
    return []
  }

  static parseTimestamp(value: Object | null | undefined, defaultValue: number = Date.now()): number {
    if (typeof value === 'number') {
      return value
    }
    if (typeof value === 'string' && value.length > 0) {
      const parsed = Date.parse(value)
      if (!isNaN(parsed)) {
        return parsed
      }
      const numberValue = Number(value)
      if (!isNaN(numberValue)) {
        return numberValue
      }
    }
    return defaultValue
  }
}
