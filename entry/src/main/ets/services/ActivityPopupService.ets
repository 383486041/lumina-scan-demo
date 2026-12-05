import { httpClient } from '../common/http/HttpClient'
import { KVStore } from '../common/storage/KVStore'
import { ossService } from './OssService'

export class ActivityPopupItem {
  id: number = 0
  title: string = ''
  imageUrl: string = ''
  imageWidth: number = 0
  imageHeight: number = 0
  linkType: string = 'none'
  linkValue: string = ''
  position: string = 'home'
  showFrequency: string = 'once_per_day'
  targetUser: string = 'all'
  actionConfig: ActivityPopupActionConfig = new ActivityPopupActionConfig()
}

export class ActivityPopupActionConfig {
  confirmAction: ActivityPopupLinkAction | null = null
  amount: number = 0
  productId: string = ''
}

export class ActivityPopupLinkAction {
  linkType: string = 'none'
  linkValue: string = ''
}

interface ActivityPopupListResponse {
  list: ActivityPopupItem[]
}

class ActivityPopupQuery {
  position: string = 'home'
  osType: string = 'android'
}

/** 缓存有效期 5 分钟 */
const ACTIVITY_POPUP_CACHE_DURATION: number = 5 * 60 * 1000
const POPUP_SHOWN_PREFIX: string = 'activity_popup_shown_'
const POPUP_DAY_PREFIX: string = 'activity_popup_day_'

class ActivityPopupService {
  private cache: Map<string, ActivityPopupItem[]> = new Map<string, ActivityPopupItem[]>()
  private lastFetchMap: Map<string, number> = new Map<string, number>()

  async getDisplayPopup(position: string = 'home', forceRefresh: boolean = false): Promise<ActivityPopupItem | null> {
    console.info(`[ActivityPopupService] getDisplayPopup position=${position}, forceRefresh=${forceRefresh}`)
    const list = await this.getPopups(position, forceRefresh)
    for (let index = 0; index < list.length; index++) {
      const item = list[index]
      if (await this.shouldShow(item)) {
        console.info(`[ActivityPopupService] selected popup id=${item.id}, title=${item.title}, showFrequency=${item.showFrequency}`)
        return item
      }
    }
    console.info(`[ActivityPopupService] no eligible popup for position=${position}`)
    return null
  }

  async markShown(item: ActivityPopupItem): Promise<void> {
    try {
      if (item.showFrequency === 'once') {
        await KVStore.put(this.buildOnceKey(item.id), true)
        return
      }
      if (item.showFrequency === 'once_per_day') {
        await KVStore.put(this.buildDayKey(item.id), this.buildDayValue(Date.now()))
      }
    } catch (err) {
      console.error(`[ActivityPopupService] markShown failed: ${JSON.stringify(err)}`)
    }
  }

  clearCache(): void {
    this.cache.clear()
    this.lastFetchMap.clear()
  }

  private async getPopups(position: string, forceRefresh: boolean): Promise<ActivityPopupItem[]> {
    const now = Date.now()
    const cached = this.cache.get(position)
    const lastFetch = this.lastFetchMap.get(position)
    if (!forceRefresh && cached && lastFetch && (now - lastFetch) < ACTIVITY_POPUP_CACHE_DURATION) {
      console.info(`[ActivityPopupService] use cache position=${position}, size=${cached.length}`)
      return cached
    }

    try {
      const query = new ActivityPopupQuery()
      query.position = position
      console.info(`[ActivityPopupService] request /activity-popups, query=${JSON.stringify(query)}, needToken=false`)
      const response = await httpClient.get<ActivityPopupListResponse>('/activity-popups', query, { needToken: false })
      const list = response.data?.list || []
      console.info(`[ActivityPopupService] /activity-popups response listSize=${list.length}`)

      for (let index = 0; index < list.length; index++) {
        const item = list[index]
        if (item.imageUrl) {
          try {
            item.imageUrl = await ossService.getAccessibleUrl(item.imageUrl)
          } catch (_err) {
            // 保留原始地址
          }
        }
      }

      this.cache.set(position, list)
      this.lastFetchMap.set(position, now)
      return list
    } catch (err) {
      console.error(`[ActivityPopupService] getPopups failed: ${JSON.stringify(err)}`)
      if (cached) {
        console.info(`[ActivityPopupService] fallback to cache position=${position}, size=${cached.length}`)
      } else {
        console.info(`[ActivityPopupService] no cache for position=${position}, return empty list`)
      }
      return cached ? cached : []
    }
  }

  private async shouldShow(item: ActivityPopupItem): Promise<boolean> {
    if (item.showFrequency === 'every_time') {
      return true
    }
    if (item.showFrequency === 'once') {
      const shown = await KVStore.getBoolean(this.buildOnceKey(item.id), false)
      return !shown
    }
    if (item.showFrequency === 'once_per_day') {
      const storedDay = await KVStore.getString(this.buildDayKey(item.id), '')
      return storedDay !== this.buildDayValue(Date.now())
    }
    return true
  }

  private buildOnceKey(id: number): string {
    return `${POPUP_SHOWN_PREFIX}${id}`
  }

  private buildDayKey(id: number): string {
    return `${POPUP_DAY_PREFIX}${id}`
  }

  private buildDayValue(timestamp: number): string {
    const date = new Date(timestamp)
    const year = `${date.getFullYear()}`
    const month = `${date.getMonth() + 1}`.padStart(2, '0')
    const day = `${date.getDate()}`.padStart(2, '0')
    return `${year}-${month}-${day}`
  }
}

export const activityPopupService = new ActivityPopupService()
