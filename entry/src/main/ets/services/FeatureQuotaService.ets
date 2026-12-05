/**
 * 鍔熻兘閰嶉鏈嶅姟
 * 瀵规帴鍚庣 /user/feature-quotas API锛岀鐞嗗姛鑳戒娇鐢ㄩ厤棰?
 */
import { httpClient } from '../common/http/HttpClient'
import { RemoteDataHelper } from './RemoteDataHelper'

interface ConsumeQuotaRequest {
  count: number
}

/**
 * 鍔熻兘 Key 鏋氫妇
 */
export class FeatureKey {
  readonly key: string
  readonly displayName: string

  private constructor(key: string, displayName: string) {
    this.key = key
    this.displayName = displayName
  }

  static readonly DOCUMENT_SCAN = new FeatureKey('document_scan', '鏂囨。鎵弿')
  static readonly FORMAT_CONVERT = new FeatureKey('format_convert', '鏍煎紡杞崲')
  static readonly TEXT_EXTRACT = new FeatureKey('text_extract', '鏂囧瓧鎻愬彇')
  static readonly WATERMARK_REMOVE = new FeatureKey('watermark_remove', '去水印')
  static readonly ID_PHOTO_HD = new FeatureKey('id_photo_hd', '证件照高清导出')
  static readonly HANDWRITING_ERASE = new FeatureKey('handwriting_erase', '去手写')
}

/**
 * 鍔熻兘閰嶉淇℃伅
 */
export interface FeatureQuota {
  allowed: boolean
  used: number
  limit: number
  remaining: number
  unlimited: boolean
}

interface QuotaCacheEntry {
  quota: FeatureQuota
  fetchTime: number
}

/**
 * 鍔熻兘閰嶉鏈嶅姟
 */
class FeatureQuotaServiceImpl {
  private cache: Map<string, QuotaCacheEntry> = new Map()
  private static readonly CACHE_TTL: number = 5 * 60 * 1000 // 5 鍒嗛挓

  /**
   * 妫€鏌ュ崟涓姛鑳介厤棰?
   */
  async checkQuota(featureKey: FeatureKey, forceRefresh: boolean = false): Promise<FeatureQuota> {
    if (!forceRefresh) {
      const cached = this.getCached(featureKey.key)
      if (cached) {
        return cached
      }
    }

    try {
      const response = await httpClient.get<Object>(`/user/feature-quotas/${featureKey.key}`)
      const data = RemoteDataHelper.asRecord(response.data)
      const quota = this.parseQuota(data)
      this.setCache(featureKey.key, quota)
      return quota
    } catch (err) {
      console.error(`[FeatureQuotaService] checkQuota failed for ${featureKey.key}: ${JSON.stringify(err)}`)
      return this.createDefaultQuota()
    }
  }

  /**
   * 娑堣€楅厤棰濓紝杩斿洖鏇存柊鍚庣殑閰嶉淇℃伅
   */
  async consumeQuota(featureKey: FeatureKey, count: number = 1): Promise<FeatureQuota | null> {
    try {
      const body: ConsumeQuotaRequest = { count: count }
      const response = await httpClient.post<Object>(`/user/feature-quotas/${featureKey.key}/consume`, body)
      // 娑堣€楀悗浣跨紦瀛樺け鏁?
      this.cache.delete(featureKey.key)
      // 瑙ｆ瀽杩斿洖鐨勯厤棰濅俊鎭紙灏濊瘯瑙ｅ祵濂楋紝鍏煎 { data: { ... } } 鏍煎紡锛?
      const rawData = response.data
      if (rawData) {
        const unwrapped = RemoteDataHelper.unwrapData(rawData)
        const data = RemoteDataHelper.asRecord(unwrapped)
        console.info(`[FeatureQuotaService] consumeQuota response: ${JSON.stringify(data)}`)
        const quota = this.parseQuota(data)
        this.setCache(featureKey.key, quota)
        return quota
      }
      console.warn(`[FeatureQuotaService] consumeQuota no data in response for ${featureKey.key}`)
      return null
    } catch (err) {
      console.error(`[FeatureQuotaService] consumeQuota failed for ${featureKey.key}: ${JSON.stringify(err)}`)
      return null
    }
  }

  /**
   * 鍒锋柊鎵€鏈夐厤棰濓紙鐧诲綍鎴愬姛鍚庤皟鐢級
   */
  async refreshAllQuotas(): Promise<void> {
    try {
      const response = await httpClient.get<Object>('/user/feature-quotas')
      const dataArray = RemoteDataHelper.asArray(response.data)
      for (let i = 0; i < dataArray.length; i++) {
        const item = dataArray[i]
        const key = (item['featureKey'] || item['feature_key'] || item['key'] || '') as string
        if (key) {
          const quota = this.parseQuota(item)
          this.setCache(key, quota)
        }
      }
    } catch (err) {
      console.error(`[FeatureQuotaService] refreshAllQuotas failed: ${JSON.stringify(err)}`)
    }
  }

  /**
   * 鑾峰彇缂撳瓨鐨勯厤棰濓紙鐢ㄤ簬 UI 灞曠ず锛屼笉瑙﹀彂缃戠粶璇锋眰锛?
   */
  getCachedQuota(featureKey: FeatureKey): FeatureQuota | null {
    return this.getCached(featureKey.key)
  }

  /**
   * 娓呴櫎缂撳瓨锛堢櫥鍑烘椂璋冪敤锛?
   */
  clearCache(): void {
    this.cache.clear()
  }

  private getCached(key: string): FeatureQuota | null {
    const entry = this.cache.get(key)
    if (!entry) {
      return null
    }
    if (Date.now() - entry.fetchTime > FeatureQuotaServiceImpl.CACHE_TTL) {
      this.cache.delete(key)
      return null
    }
    return entry.quota
  }

  private setCache(key: string, quota: FeatureQuota): void {
    const entry: QuotaCacheEntry = { quota: quota, fetchTime: Date.now() }
    this.cache.set(key, entry)
  }

  private parseQuota(data: Record<string, Object>): FeatureQuota {
    const allowed = (data['allowed'] !== undefined ? data['allowed'] : true) as boolean
    const used = (data['used'] || data['usedCount'] || data['used_count'] || 0) as number
    const limit = (data['limit'] || data['maxCount'] || data['max_count'] || 0) as number
    const remaining = (data['remaining'] !== undefined ? data['remaining'] : Math.max(0, limit - used)) as number
    const unlimited = (data['unlimited'] || false) as boolean
    const quota: FeatureQuota = {
      allowed: allowed,
      used: used,
      limit: limit,
      remaining: remaining,
      unlimited: unlimited
    }
    return quota
  }

  private createDefaultQuota(): FeatureQuota {
    const quota: FeatureQuota = {
      allowed: true,
      used: 0,
      limit: 0,
      remaining: 0,
      unlimited: false
    }
    return quota
  }
}

export const featureQuotaService = new FeatureQuotaServiceImpl()
