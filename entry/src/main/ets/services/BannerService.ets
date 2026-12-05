/**
 * Banner 服务
 * 从服务端获取首页 banner 列表，支持客户端缓存
 */
import { httpClient } from '../common/http/HttpClient'
import { ossService } from './OssService'
import { BannerItem } from '../models/index'

interface BannerListResponse {
  list: BannerItem[]
}

interface BannerQuery {
  position: string
}

interface PublicApiConfig {
  needToken: boolean
}

/** 缓存有效期 5 分钟 */
const CACHE_DURATION: number = 5 * 60 * 1000

class BannerService {
  private cachedBanners: BannerItem[] = []
  private lastFetchTime: number = 0

  /**
   * 获取首页 banner 列表
   * @param force 是否强制刷新（忽略缓存）
   */
  async getBanners(force: boolean = false): Promise<BannerItem[]> {
    const now = Date.now()
    if (!force && this.cachedBanners.length > 0 && (now - this.lastFetchTime) < CACHE_DURATION) {
      return this.cachedBanners
    }

    try {
      const query: BannerQuery = { position: 'home' }
      const publicConfig: PublicApiConfig = { needToken: false }
      const response = await httpClient.get<BannerListResponse>('/banners', query, publicConfig)
      const list = response.data?.list || []

      // 对 imageUrl 进行签名处理
      for (let i = 0; i < list.length; i++) {
        if (list[i].imageUrl) {
          try {
            list[i].imageUrl = await ossService.getAccessibleUrl(list[i].imageUrl)
          } catch (_e) {
            // 签名失败保留原始 URL
          }
        }
      }

      this.cachedBanners = list
      this.lastFetchTime = Date.now()
      return list
    } catch (err) {
      console.error(`[BannerService] getBanners failed: ${JSON.stringify(err)}`)
      return this.cachedBanners
    }
  }

  /**
   * 清除缓存
   */
  clearCache(): void {
    this.cachedBanners = []
    this.lastFetchTime = 0
  }
}

export const bannerService = new BannerService()
