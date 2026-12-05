/**
 * 反馈服务
 */
import { httpClient } from '../common/http/HttpClient'
import { RemoteDataHelper } from './RemoteDataHelper'
import { FeedbackType, FeedbackSubmitRequest, FeedbackListItem, FeedbackDetail } from '../models'

interface FeedbackSubmitPayload {
  type: string
  title: string
  content: string
  images: string[]
  contact?: string
}

interface FeedbackPictureParseResult {
  sourceKey: string
  urls: string[]
}

export class FeedbackService {
  private static instance: FeedbackService | null = null

  static getInstance(): FeedbackService {
    if (!FeedbackService.instance) {
      FeedbackService.instance = new FeedbackService()
    }
    return FeedbackService.instance
  }

  /**
   * 获取反馈类型列表
   * @returns 
   */
  async getFeedbackTypes(): Promise<FeedbackType[]> {
    const response = await httpClient.get<Object>('/feedback/types', undefined, {
      needToken: false
    })
    const data = RemoteDataHelper.unwrapData(response.data)
    let list = RemoteDataHelper.readArray(data, ['types', 'list', 'items'])
    if (list.length === 0) {
      list = RemoteDataHelper.asArray(data)
    }
    return list.map((item: Record<string, Object>): FeedbackType => {
      const type: FeedbackType = {
        value: RemoteDataHelper.readString(item, ['value']),
        label: RemoteDataHelper.readString(item, ['label']),
        description: RemoteDataHelper.readString(item, ['description'])
      }
      return type
    })
  }

  /**
   * 提交反馈
   * @param request 
   */
  async submitFeedback(request: FeedbackSubmitRequest): Promise<void> {
    const payload: FeedbackSubmitPayload = {
      type: request.feedbackType,
      title: request.title,
      content: request.feedbackContent,
      images: request.pictureUrls ? [...request.pictureUrls] : []
    }
    if (request.contactInfo) {
      payload.contact = request.contactInfo
    }
    console.info(
      `[FeedbackService] submitFeedback: type=${request.feedbackType}, pictureCount=${request.pictureUrls ? request.pictureUrls.length : 0}, contact=${request.contactInfo ? 'Y' : 'N'}`
    )
    const response = await httpClient.post<Object>('/feedback', payload)
    console.info(`[FeedbackService] submitFeedback success: code=${response.code}, message=${response.message || 'EMPTY'}`)
    if (response.code !== 0 && response.code !== 200) {
      throw new Error(response.message || '提交反馈失败')
    }
  }

  /**
   * 获取反馈列表
   */
  async getFeedbackList(): Promise<FeedbackListItem[]> {
    const response = await httpClient.get<Object>('/feedback/list')
    const data = RemoteDataHelper.unwrapData(response.data)
    // 尝试多种数据结构：data.list / data.items / data.records / 直接数组
    let list = RemoteDataHelper.readArray(data, ['list', 'items', 'records'])
    if (list.length === 0) {
      // 响应数据本身可能就是数组
      list = RemoteDataHelper.asArray(data as Object)
    }
    return list.map((item: Record<string, Object>): FeedbackListItem => {
      const listItem: FeedbackListItem = {
        id: RemoteDataHelper.readNumber(item, ['id', 'feedbackId', 'feedback_id']),
        feedbackType: RemoteDataHelper.readString(item, ['feedbackType', 'feedback_type', 'type']),
        title: RemoteDataHelper.readString(item, ['title', 'subject']),
        status: RemoteDataHelper.readString(item, ['status', 'state']),
        createdAt: RemoteDataHelper.readString(item, ['createdAt', 'created_at', 'createTime', 'createdTime'])
      }
      return listItem
    })
  }

  /**
   * 获取反馈详情
   * @param id 
   */
  async getFeedbackDetail(id: number): Promise<FeedbackDetail> {
    console.info(`[FeedbackService] getFeedbackDetail start: id=${id}`)
    const response = await httpClient.get<Object>(`/feedback/${id}`)
    const rawData = RemoteDataHelper.unwrapData(response.data)
    const data = this.unwrapFeedbackRecord(rawData)
    const pictureResult = this.parsePictureUrls(data)

    const detail: FeedbackDetail = {
      id: RemoteDataHelper.readNumber(data, ['id', 'feedbackId', 'feedback_id']),
      feedbackType: RemoteDataHelper.readString(data, ['feedbackType', 'feedback_type', 'type']),
      title: RemoteDataHelper.readString(data, ['title', 'subject']),
      feedbackContent: RemoteDataHelper.readString(data, ['feedbackContent', 'feedback_content', 'content', 'description']),
      pictureUrls: pictureResult.urls,
      status: RemoteDataHelper.readString(data, ['status', 'state']),
      reply: RemoteDataHelper.readString(data, ['reply', 'replyContent', 'reply_content', 'adminReply', 'admin_reply']),
      createdAt: RemoteDataHelper.readString(data, ['createdAt', 'created_at', 'createTime', 'createdTime'])
    }

    console.info(
      `[FeedbackService] getFeedbackDetail parsed: id=${id}, source=${pictureResult.sourceKey || 'NONE'}, pictureCount=${detail.pictureUrls.length}, candidateSummary=${this.describePictureCandidates(data)}`
    )
    if (detail.pictureUrls.length === 0) {
      console.warn(
        `[FeedbackService] getFeedbackDetail empty pictures: id=${id}, keys=${this.describeKeys(data)}`
      )
    }
    return detail
  }

  private unwrapFeedbackRecord(data: Record<string, Object>): Record<string, Object> {
    const nestedRecord = RemoteDataHelper.readRecord(data, ['feedback', 'item', 'record'])
    if (!nestedRecord) {
      return data
    }
    console.info(`[FeedbackService] nested feedback record hit: keys=${this.describeKeys(nestedRecord)}`)
    return nestedRecord
  }

  private parsePictureUrls(data: Record<string, Object>): FeedbackPictureParseResult {
    const picKeys: string[] = [
      'pictureUrls', 'picture_urls', 'pictureList', 'picture_list',
      'imageUrls', 'image_urls', 'images', 'pics', 'attachments', 'files'
    ]
    for (let i = 0; i < picKeys.length; i++) {
      const key = picKeys[i]
      const urls = this.extractPictureUrls(data[key] as Object | string | null | undefined)
      if (urls.length > 0) {
        const result: FeedbackPictureParseResult = {
          sourceKey: key,
          urls: urls
        }
        return result
      }
    }
    const emptyResult: FeedbackPictureParseResult = {
      sourceKey: '',
      urls: []
    }
    return emptyResult
  }

  private extractPictureUrls(rawValue: Object | string | null | undefined): string[] {
    if (rawValue === undefined || rawValue === null) {
      return []
    }

    if (Array.isArray(rawValue)) {
      const urls: string[] = []
      const items = rawValue as Array<Object | string>
      for (let i = 0; i < items.length; i++) {
        const nestedUrls = this.extractPictureUrls(items[i] as Object | string | null | undefined)
        for (let j = 0; j < nestedUrls.length; j++) {
          urls.push(nestedUrls[j])
        }
      }
      return this.dedupeUrls(urls)
    }

    if (typeof rawValue === 'string') {
      return this.extractPictureUrlsFromString(rawValue)
    }

    if (!RemoteDataHelper.isRecord(rawValue)) {
      return []
    }

    const record = rawValue as Record<string, Object>
    const directUrl = RemoteDataHelper.readString(record, [
      'url', 'src', 'path', 'pictureUrl', 'picture_url',
      'imageUrl', 'image_url', 'fileUrl', 'file_url',
      'originUrl', 'origin_url', 'originalUrl', 'original_url',
      'thumbnailUrl', 'thumbnail_url'
    ])
    if (directUrl) {
      return [directUrl]
    }

    const nestedKeys: string[] = [
      'pictureUrls', 'picture_urls', 'pictureList', 'picture_list',
      'imageUrls', 'image_urls', 'images', 'pics', 'attachments', 'files', 'list', 'items'
    ]
    for (let i = 0; i < nestedKeys.length; i++) {
      const urls = this.extractPictureUrls(record[nestedKeys[i]] as Object | string | null | undefined)
      if (urls.length > 0) {
        return urls
      }
    }

    return []
  }

  private extractPictureUrlsFromString(rawValue: string): string[] {
    const text = rawValue.trim()
    if (!text) {
      return []
    }

    if ((text.startsWith('[') && text.endsWith(']')) || (text.startsWith('{') && text.endsWith('}'))) {
      try {
        const parsed = JSON.parse(text) as Object | string
        const parsedUrls = this.extractPictureUrls(parsed)
        if (parsedUrls.length > 0) {
          return parsedUrls
        }
      } catch (err) {
        console.warn(`[FeedbackService] parse picture string failed: ${(err as Error).message}`)
      }
    }

    if (text.startsWith('http://') || text.startsWith('https://') || text.startsWith('file://')) {
      return [text]
    }

    const parts = text.split(/[,，;\n]/)
    const urls: string[] = []
    for (let i = 0; i < parts.length; i++) {
      const part = parts[i].trim()
      if (part.startsWith('http://') || part.startsWith('https://') || part.startsWith('file://')) {
        urls.push(part)
      }
    }
    return this.dedupeUrls(urls)
  }

  private dedupeUrls(urls: string[]): string[] {
    const unique: string[] = []
    for (let i = 0; i < urls.length; i++) {
      const url = urls[i].trim()
      if (url && unique.indexOf(url) < 0) {
        unique.push(url)
      }
    }
    return unique
  }

  private describeKeys(record: Record<string, Object>): string {
    const keys = Object.keys(record)
    if (keys.length === 0) {
      return 'EMPTY'
    }
    const preview = keys.slice(0, 20)
    return preview.join(',')
  }

  private describePictureCandidates(data: Record<string, Object>): string {
    const keys: string[] = [
      'pictureUrls', 'picture_urls', 'pictureList', 'picture_list',
      'imageUrls', 'image_urls', 'images', 'pics', 'attachments', 'files'
    ]
    const parts: string[] = []
    for (let i = 0; i < keys.length; i++) {
      const key = keys[i]
      const value = data[key]
      if (value === undefined || value === null) {
        continue
      }
      if (Array.isArray(value)) {
        parts.push(`${key}=array(${(value as Array<Object>).length})`)
      } else {
        parts.push(`${key}=${typeof value}`)
      }
    }
    return parts.length > 0 ? parts.join(',') : 'none'
  }
}

export const feedbackService = FeedbackService.getInstance()
