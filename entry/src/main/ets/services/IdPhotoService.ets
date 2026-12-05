/**
 * 证件照服务
 * 对接后端 /id-photo/* API，提供完整的证件照处理链路
 */
import { httpClient } from '../common/http/HttpClient'
import { RemoteDataHelper } from './RemoteDataHelper'
import { OssService, ossService } from './OssService'
import {
  IdPhotoSpec,
  IdPhoto,
  IdPhotoClothes,
  BeautyParams,
  BeautyPreset,
  IdPhotoExportUrls,
  IdPhotoExportResult,
  IdPhotoExportSize,
  IdPhotoExportAllResult,
  IdPhotoLayoutResult,
  IdPhotoListItem,
  ClothesPositionConfig,
  MakeupParams,
  createDefaultBeautyParams,
  createDefaultExportUrls
} from '../models'

// ===== 请求体接口声明（ArkTS 要求对象字面量对应声明的接口） =====

interface CreateIdPhotoRequest {
  originalUrl: string
  specId: number
  title?: string
}


interface ApplyBeautyRequest {
  smoothing: number
  whitening: number
  acneRemoval: number
  darkCircle: number
  sharpening: number
  makeup: MakeupRequestBody
}

interface MakeupRequestBody {
  type: string
  lipstick: number
  blush: number
}

interface ClothesRequest {
  clothesId: number
}

interface GenerateAiRequest {
  imageUrl: string
  specId?: number
  removeGlasses?: boolean
  clothesTemplate?: string
  backgroundColor?: string
  size?: string
  photoId?: number
  retouchLevel?: string
}

interface GenerateAiResponse {
  ossUrl: string
}

interface ResizeRequest {
  specId: number
}

interface RenameRequest {
  title: string
}

interface SyncMattingRequest {
  mattingUrl: string
}

interface SyncBackgroundColorRequest {
  backgroundColor: string
}

interface UpdateProcessedUrlRequest {
  processedUrl: string
  backgroundColor?: string
}

interface UpdateProcessedUrlResponse {
  processedUrl: string
}

interface ExportRequest {
  quality: string
  kbMin?: number
  kbMax?: number
}

interface PublicApiConfig {
  needToken: boolean
}

interface LongTimeoutConfig {
  timeout: number
}

// 证件照AI处理超时时间（120秒），与Android端一致
const ID_PHOTO_AI_TIMEOUT: number = 120000

interface LayoutRequest {
  copies: number
}


interface MattingByUrlRequest {
  imageUrl: string
}

interface SpecsQueryParams {
  category?: string
}

interface ClothesQueryParams {
  category?: string
}

interface ListQueryParams {
  page: number
  pageSize: number
  category?: string
}

// ===== 辅助解析函数 =====

function parseIdPhotoSpec(data: Record<string, Object>): IdPhotoSpec {
  const thumbnailUrl = RemoteDataHelper.readString(data, ['thumbnailUrl', 'thumbnail_url'])
  const spec: IdPhotoSpec = {
    id: RemoteDataHelper.readNumber(data, ['id']),
    name: RemoteDataHelper.readString(data, ['name']),
    category: RemoteDataHelper.readString(data, ['category'], 'common'),
    widthMm: RemoteDataHelper.readNumber(data, ['widthMm', 'width_mm']),
    heightMm: RemoteDataHelper.readNumber(data, ['heightMm', 'height_mm']),
    widthPx: RemoteDataHelper.readNumber(data, ['widthPx', 'width_px']),
    heightPx: RemoteDataHelper.readNumber(data, ['heightPx', 'height_px']),
    dpi: RemoteDataHelper.readNumber(data, ['dpi'], 300),
    backgroundColor: RemoteDataHelper.readString(data, ['backgroundColor', 'background_color'], '#FFFFFF'),
    requirements: RemoteDataHelper.readString(data, ['requirements']),
    isHot: RemoteDataHelper.readBoolean(data, ['isHot', 'is_hot']),
    sortOrder: RemoteDataHelper.readNumber(data, ['sortOrder', 'sort_order']),
    thumbnailUrl: thumbnailUrl.length > 0 ? thumbnailUrl : undefined
  }
  return spec
}

function parseMakeupParams(data: Record<string, Object> | undefined): MakeupParams {
  if (!data) {
    const defaultMakeup: MakeupParams = { type: '', lipstick: 0, blush: 0 }
    return defaultMakeup
  }
  const makeup: MakeupParams = {
    type: RemoteDataHelper.readString(data, ['type']),
    lipstick: RemoteDataHelper.readNumber(data, ['lipstick']),
    blush: RemoteDataHelper.readNumber(data, ['blush'])
  }
  return makeup
}

function parseBeautyParams(data: Record<string, Object> | undefined): BeautyParams {
  if (!data) {
    return createDefaultBeautyParams()
  }
  const makeupRecord = RemoteDataHelper.readRecord(data, ['makeup'])
  const params: BeautyParams = {
    smoothing: RemoteDataHelper.readNumber(data, ['smoothing']),
    whitening: RemoteDataHelper.readNumber(data, ['whitening']),
    acneRemoval: RemoteDataHelper.readNumber(data, ['acneRemoval', 'acne_removal']),
    darkCircle: RemoteDataHelper.readNumber(data, ['darkCircle', 'dark_circle']),
    sharpening: RemoteDataHelper.readNumber(data, ['sharpening']),
    makeup: parseMakeupParams(makeupRecord)
  }
  return params
}

function parseExportUrls(data: Record<string, Object> | undefined): IdPhotoExportUrls {
  if (!data) {
    return createDefaultExportUrls()
  }
  const urls: IdPhotoExportUrls = {
    standard: RemoteDataHelper.readString(data, ['standard']),
    hd: RemoteDataHelper.readString(data, ['hd']),
    fourK: RemoteDataHelper.readString(data, ['fourK', 'four_k', '4k']),
    layout: RemoteDataHelper.readString(data, ['layout'])
  }
  return urls
}

function parseExportSize(data: Record<string, Object> | undefined): IdPhotoExportSize | null {
  if (!data) {
    return null
  }
  const width = RemoteDataHelper.readNumber(data, ['width'])
  const height = RemoteDataHelper.readNumber(data, ['height'])
  if (width <= 0 || height <= 0) {
    return null
  }
  return {
    width: width,
    height: height,
    kb: RemoteDataHelper.readNumber(data, ['kb'])
  }
}

function parseClothesPositionConfig(data: Record<string, Object> | undefined): ClothesPositionConfig {
  if (!data) {
    const defaultConfig: ClothesPositionConfig = { clothesWidthRatio: 1, clothesOffsetY: 0 }
    return defaultConfig
  }
  const config: ClothesPositionConfig = {
    clothesWidthRatio: RemoteDataHelper.readNumber(data, ['clothesWidthRatio', 'clothes_width_ratio'], 1),
    clothesOffsetY: RemoteDataHelper.readNumber(data, ['clothesOffsetY', 'clothes_offset_y'])
  }
  return config
}

function parseIdPhoto(data: Record<string, Object>): IdPhoto {
  const beautyRecord = RemoteDataHelper.readRecord(data, ['beautyParams', 'beauty_params'])
  const exportRecord = RemoteDataHelper.readRecord(data, ['exportUrls', 'export_urls'])
  const photo: IdPhoto = {
    id: RemoteDataHelper.readNumber(data, ['id']),
    userId: RemoteDataHelper.readNumber(data, ['userId', 'user_id']),
    specId: RemoteDataHelper.readNumber(data, ['specId', 'spec_id']),
    title: RemoteDataHelper.readString(data, ['title']),
    originalUrl: RemoteDataHelper.readString(data, ['originalUrl', 'original_url']),
    processedUrl: RemoteDataHelper.readString(data, ['processedUrl', 'processed_url']),
    mattingUrl: RemoteDataHelper.readString(data, ['mattingUrl', 'matting_url']),
    backgroundColor: RemoteDataHelper.readString(data, ['backgroundColor', 'background_color'], '#FFFFFF'),
    beautyParams: parseBeautyParams(beautyRecord),
    clothesId: RemoteDataHelper.readNumber(data, ['clothesId', 'clothes_id']),
    clothesUrl: RemoteDataHelper.readString(data, ['clothesUrl', 'clothes_url']),
    exportUrls: parseExportUrls(exportRecord),
    currentStep: RemoteDataHelper.readString(data, ['currentStep', 'current_step'], 'uploaded'),
    status: RemoteDataHelper.readNumber(data, ['status']),
    createdAt: RemoteDataHelper.readString(data, ['createdAt', 'created_at']),
    updatedAt: RemoteDataHelper.readString(data, ['updatedAt', 'updated_at'])
  }
  return photo
}

/**
 * 解析服务端返回的部分 IdPhoto 数据，确保 id 不丢失
 * 服务端操作类接口（resize/matting/background等）可能返回不完整数据
 */
function parseIdPhotoWithFallbackId(data: Record<string, Object>, fallbackId: number): IdPhoto {
  const photo = parseIdPhoto(data)
  if (photo.id === 0 && fallbackId > 0) {
    photo.id = fallbackId
  }
  return photo
}

function parseIdPhotoClothes(data: Record<string, Object>): IdPhotoClothes {
  const positionRecord = RemoteDataHelper.readRecord(data, ['positionConfig', 'position_config'])
  const clothes: IdPhotoClothes = {
    id: RemoteDataHelper.readNumber(data, ['id']),
    name: RemoteDataHelper.readString(data, ['name']),
    category: RemoteDataHelper.readString(data, ['category'], 'male'),
    templateUrl: RemoteDataHelper.readString(data, ['templateUrl', 'template_url']),
    thumbnailUrl: RemoteDataHelper.readString(data, ['thumbnailUrl', 'thumbnail_url']),
    maskUrl: RemoteDataHelper.readString(data, ['maskUrl', 'mask_url']),
    positionConfig: parseClothesPositionConfig(positionRecord),
    isVip: RemoteDataHelper.readBoolean(data, ['isVip', 'is_vip']),
    sortOrder: RemoteDataHelper.readNumber(data, ['sortOrder', 'sort_order']),
    useCount: RemoteDataHelper.readNumber(data, ['useCount', 'use_count'])
  }
  return clothes
}

function parseBeautyPreset(data: Record<string, Object>): BeautyPreset {
  const paramsRecord = RemoteDataHelper.readRecord(data, ['params'])
  const preset: BeautyPreset = {
    id: RemoteDataHelper.readNumber(data, ['id']),
    name: RemoteDataHelper.readString(data, ['name']),
    thumbnailUrl: RemoteDataHelper.readString(data, ['thumbnailUrl', 'thumbnail_url']),
    params: parseBeautyParams(paramsRecord)
  }
  return preset
}

function parseIdPhotoListItem(data: Record<string, Object>): IdPhotoListItem {
  const item: IdPhotoListItem = {
    id: RemoteDataHelper.readNumber(data, ['id']),
    title: RemoteDataHelper.readString(data, ['title']),
    specId: RemoteDataHelper.readNumber(data, ['specId', 'spec_id']),
    specName: RemoteDataHelper.readString(data, ['specName', 'spec_name']),
    category: RemoteDataHelper.readString(data, ['category']),
    processedUrl: RemoteDataHelper.readString(data, ['processedUrl', 'processed_url']),
    backgroundColor: RemoteDataHelper.readString(data, ['backgroundColor', 'background_color'], '#FFFFFF'),
    widthPx: RemoteDataHelper.readNumber(data, ['widthPx', 'width_px']),
    heightPx: RemoteDataHelper.readNumber(data, ['heightPx', 'height_px']),
    currentStep: RemoteDataHelper.readString(data, ['currentStep', 'current_step']),
    status: RemoteDataHelper.readNumber(data, ['status']),
    createdAt: RemoteDataHelper.readString(data, ['createdAt', 'created_at'])
  }
  return item
}


// ===== 服务类 =====

export class IdPhotoService {
  private static instance: IdPhotoService | null = null
  private specsCache: IdPhotoSpec[] | null = null
  private clothesCache: Map<string, IdPhotoClothes[]> = new Map()
  private beautyPresetsCache: BeautyPreset[] | null = null

  static getInstance(): IdPhotoService {
    if (!IdPhotoService.instance) {
      IdPhotoService.instance = new IdPhotoService()
    }
    return IdPhotoService.instance
  }

  // ===== 规格相关（无需认证） =====

  async getSpecs(category?: string, forceRefresh: boolean = false): Promise<IdPhotoSpec[]> {
    if (!forceRefresh && this.specsCache) {
      if (category) {
        return this.specsCache.filter((s: IdPhotoSpec) => s.category === category)
      }
      return this.specsCache
    }

    const queryParams: SpecsQueryParams = { category: category }
    const publicConfig: PublicApiConfig = { needToken: false }
    const response = await httpClient.get<Object>('/id-photo/specs',
      category ? queryParams as Object : undefined,
      publicConfig)
    const data = RemoteDataHelper.unwrapData(response.data)
    const list = RemoteDataHelper.readArray(data, ['list', 'specs', 'items'])
    const rawItems = list.length > 0 ? list : RemoteDataHelper.asArray(response.data)

    const specs = rawItems.map((item: Record<string, Object>): IdPhotoSpec => parseIdPhotoSpec(item))

    if (!category) {
      this.specsCache = specs
    }
    return specs
  }

  async getSpecDetail(specId: number): Promise<IdPhotoSpec> {
    const publicConfig: PublicApiConfig = { needToken: false }
    const response = await httpClient.get<Object>(`/id-photo/specs/${specId}`,
      undefined, publicConfig)
    const data = RemoteDataHelper.unwrapData(response.data)
    return parseIdPhotoSpec(data)
  }

  // ===== 换装模板（无需认证） =====

  async getClothesList(category?: string): Promise<IdPhotoClothes[]> {
    const cacheKey = category || 'all'
    const cached = this.clothesCache.get(cacheKey)
    if (cached) {
      return cached
    }

    const queryParams: ClothesQueryParams = { category: category }
    const publicConfig: PublicApiConfig = { needToken: false }
    const response = await httpClient.get<Object>('/id-photo/clothes',
      category ? queryParams as Object : undefined,
      publicConfig)
    const data = RemoteDataHelper.unwrapData(response.data)
    const list = RemoteDataHelper.readArray(data, ['list', 'clothes', 'items'])
    const rawItems = list.length > 0 ? list : RemoteDataHelper.asArray(response.data)

    const clothes = rawItems.map((item: Record<string, Object>): IdPhotoClothes => parseIdPhotoClothes(item))
    this.clothesCache.set(cacheKey, clothes)
    return clothes
  }

  // ===== 美颜预设（无需认证） =====

  async getBeautyPresets(): Promise<BeautyPreset[]> {
    if (this.beautyPresetsCache) {
      return this.beautyPresetsCache
    }

    try {
      const publicConfig: PublicApiConfig = { needToken: false }
      const response = await httpClient.get<Object>('/id-photo/beauty-presets', undefined, publicConfig)
      const data = RemoteDataHelper.unwrapData(response.data)
      const list = RemoteDataHelper.readArray(data, ['list', 'presets', 'items'])
      if (list && list.length > 0) {
        const presets = list.map((item: Record<string, Object>): BeautyPreset => parseBeautyPreset(item))
        this.beautyPresetsCache = presets
        return presets
      }
    } catch (err) {
      console.warn('[IdPhotoService] getBeautyPresets from API failed, using local fallback')
    }

    // Local fallback matching Android static presets
    const localPresets: BeautyPreset[] = [
      {
        id: 1,
        name: '自然',
        thumbnailUrl: $r('app.media.nature'),
        params: { smoothing: 30, whitening: 20, acneRemoval: 1, darkCircle: 1, sharpening: 20, makeup: { type: 'light', lipstick: 10, blush: 10 } }
      },
      {
        id: 2,
        name: '精致',
        thumbnailUrl: $r('app.media.exquisite'),
        params: { smoothing: 60, whitening: 40, acneRemoval: 1, darkCircle: 1, sharpening: 30, makeup: { type: 'light', lipstick: 30, blush: 20 } }
      },
      {
        id: 3,
        name: '元气',
        thumbnailUrl: $r('app.media.vitality'),
        params: { smoothing: 50, whitening: 50, acneRemoval: 1, darkCircle: 1, sharpening: 20, makeup: { type: 'light', lipstick: 40, blush: 40 } }
      },
      {
        id: 4,
        name: '童真',
        thumbnailUrl: $r('app.media.childlike'),
        params: { smoothing: 40, whitening: 30, acneRemoval: 1, darkCircle: 1, sharpening: 10, makeup: { type: 'light', lipstick: 0, blush: 30 } }
      }
    ]
    this.beautyPresetsCache = localPresets
    return localPresets
  }

  // ===== 核心处理流程（需认证） =====

  async createIdPhoto(imagePath: string, specId: number, title?: string): Promise<IdPhoto> {
    const imageUrl = await ossService.uploadFile(imagePath, 'image/jpeg')
    console.info(`[IdPhotoService] Image uploaded: ${imageUrl}`)

    const body: CreateIdPhotoRequest = {
      originalUrl: imageUrl,
      specId: specId,
      title: title
    }
    const response = await httpClient.post<Object>('/id-photo/create', body as Object)
    const data = RemoteDataHelper.unwrapData(response.data)
    const idPhoto = parseIdPhoto(data)
    console.info(`[IdPhotoService] IdPhoto created: id=${idPhoto.id}`)
    return idPhoto
  }

  /**
   * AI生成证件照（对齐安卓端 generateAiPhoto）
   * 一次性传入换装、背景色等参数，服务端统一处理
   * @returns 生成后的 processedUrl
   */
  async generateAiPhoto(photoId: number, imageUrl: string, specId?: number,
    clothesTemplateId?: string, backgroundColor?: string, retouchLevel?: string): Promise<string> {
    const body: GenerateAiRequest = {
      imageUrl: imageUrl,
      photoId: photoId,
      specId: specId,
      backgroundColor: backgroundColor || '#FFFFFF',
      size: '2K'
    }
    if (clothesTemplateId) {
      body.clothesTemplate = clothesTemplateId
    }
    if (retouchLevel) {
      body.retouchLevel = retouchLevel
    }
    console.info(`[IdPhotoService] generateAiPhoto: photoId=${photoId}, clothes=${clothesTemplateId || 'none'}, bg=${backgroundColor}, retouch=${retouchLevel || 'none'}`)
    const timeoutConfig: LongTimeoutConfig = { timeout: ID_PHOTO_AI_TIMEOUT }
    const response = await httpClient.post<Object>('/id-photo/generate-ai', body as Object, timeoutConfig)
    const data = RemoteDataHelper.unwrapData(response.data)
    const ossUrl = RemoteDataHelper.readString(data, ['ossUrl', 'oss_url'])
    console.info(`[IdPhotoService] generateAiPhoto result: ossUrl=${ossUrl ? 'YES' : 'NULL'}`)
    return ossUrl
  }

  async matting(idPhotoId: number): Promise<IdPhoto> {
    const timeoutConfig: LongTimeoutConfig = { timeout: ID_PHOTO_AI_TIMEOUT }
    const response = await httpClient.post<Object>(`/id-photo/${idPhotoId}/matting`, undefined, timeoutConfig)
    const data = RemoteDataHelper.unwrapData(response.data)
    const idPhoto = parseIdPhotoWithFallbackId(data, idPhotoId)
    if (!idPhoto.currentStep) {
      idPhoto.currentStep = 'matting'
    }
    return idPhoto
  }


  async applyBeauty(idPhotoId: number, params: BeautyParams): Promise<IdPhoto> {
    const makeupBody: MakeupRequestBody = {
      type: params.makeup.type,
      lipstick: params.makeup.lipstick,
      blush: params.makeup.blush
    }
    const body: ApplyBeautyRequest = {
      smoothing: params.smoothing,
      whitening: params.whitening,
      acneRemoval: params.acneRemoval,
      darkCircle: params.darkCircle,
      sharpening: params.sharpening,
      makeup: makeupBody
    }
    const timeoutConfig: LongTimeoutConfig = { timeout: ID_PHOTO_AI_TIMEOUT }
    const response = await httpClient.post<Object>(`/id-photo/${idPhotoId}/beauty`, body as Object, timeoutConfig)
    const data = RemoteDataHelper.unwrapData(response.data)
    return parseIdPhotoWithFallbackId(data, idPhotoId)
  }

  async changeClothes(idPhotoId: number, clothesId: number): Promise<IdPhoto> {
    const body: ClothesRequest = { clothesId: clothesId }
    console.info(`[IdPhotoService] changeClothes: idPhotoId=${idPhotoId}, clothesId=${clothesId}, body=${JSON.stringify(body)}`)
    const timeoutConfig: LongTimeoutConfig = { timeout: ID_PHOTO_AI_TIMEOUT }
    const response = await httpClient.post<Object>(`/id-photo/${idPhotoId}/clothes`, body as Object, timeoutConfig)
    const data = RemoteDataHelper.unwrapData(response.data)
    return parseIdPhotoWithFallbackId(data, idPhotoId)
  }

  /**
   * 重命名证件照
   * API: PUT /id-photo/{id}/rename
   */
  async rename(idPhotoId: number, title: string): Promise<void> {
    const body: RenameRequest = { title }
    await httpClient.put<Object>(`/id-photo/${idPhotoId}/rename`, body as Object)
  }

  async resize(idPhotoId: number, specId: number): Promise<IdPhoto> {
    const body: ResizeRequest = { specId: specId }
    const response = await httpClient.post<Object>(`/id-photo/${idPhotoId}/resize`, body as Object)
    const data = RemoteDataHelper.unwrapData(response.data)
    return parseIdPhotoWithFallbackId(data, idPhotoId)
  }

  async syncMatting(idPhotoId: number, mattingUrl: string): Promise<void> {
    const body: SyncMattingRequest = { mattingUrl: mattingUrl }
    await httpClient.post<Object>(`/id-photo/${idPhotoId}/sync-matting`, body as Object)
  }

  /**
   * 更新处理后的图片URL + 背景色（客户端上传模式）
   * 客户端本地合成图片后上传OSS，再通过此接口将URL和背景色同步到服务端
   */
  async updateProcessedUrl(idPhotoId: number, processedUrl: string, backgroundColor?: string): Promise<string> {
    const body: UpdateProcessedUrlRequest = { processedUrl, backgroundColor }
    const resp = await httpClient.put<UpdateProcessedUrlResponse>(`/id-photo/${idPhotoId}/processed-url`, body as Object)
    const data = resp?.data as UpdateProcessedUrlResponse | undefined
    return data?.processedUrl ?? processedUrl
  }

  // ===== 导出相关 =====

  async exportPhoto(idPhotoId: number, quality: string = 'standard',
    kbMin?: number, kbMax?: number): Promise<IdPhotoExportResult> {
    const body: ExportRequest = {
      quality: quality,
      kbMin: kbMin,
      kbMax: kbMax
    }
    const timeoutConfig: LongTimeoutConfig = { timeout: ID_PHOTO_AI_TIMEOUT }
    const response = await httpClient.post<Object>(`/id-photo/${idPhotoId}/export`, body as Object, timeoutConfig)
    const data = RemoteDataHelper.unwrapData(response.data)
    const sizeRecord = RemoteDataHelper.readRecord(data, ['size'])
    return {
      exportUrl: RemoteDataHelper.readString(data, ['exportUrl', 'export_url', 'url']),
      quality: RemoteDataHelper.readString(data, ['quality'], quality),
      size: parseExportSize(sizeRecord)
    }
  }

  async exportAll(idPhotoId: number): Promise<IdPhotoExportAllResult> {
    const timeoutConfig: LongTimeoutConfig = { timeout: ID_PHOTO_AI_TIMEOUT }
    const response = await httpClient.post<Object>(`/id-photo/${idPhotoId}/export-all`, undefined, timeoutConfig)
    const data = RemoteDataHelper.unwrapData(response.data)
    const specRecord = RemoteDataHelper.readRecord(data, ['spec'])
    // 对齐安卓端：standardExport/hdExport 是嵌套对象 {exportUrl: "..."}，layout 是 {layoutUrl: "..."}
    const standardRecord = RemoteDataHelper.readRecord(data, ['standardExport', 'standard_export'])
    const hdRecord = RemoteDataHelper.readRecord(data, ['hdExport', 'hd_export'])
    const layoutRecord = RemoteDataHelper.readRecord(data, ['layout'])
    const result: IdPhotoExportAllResult = {
      standardExport: standardRecord
        ? RemoteDataHelper.readString(standardRecord, ['exportUrl', 'export_url', 'url'])
        : RemoteDataHelper.readString(data, ['standard']),
      hdExport: hdRecord
        ? RemoteDataHelper.readString(hdRecord, ['exportUrl', 'export_url', 'url'])
        : RemoteDataHelper.readString(data, ['hd']),
      layout: layoutRecord
        ? RemoteDataHelper.readString(layoutRecord, ['layoutUrl', 'layout_url', 'url'])
        : RemoteDataHelper.readString(data, ['layoutUrl', 'layout_url']),
      spec: specRecord ? parseIdPhotoSpec(specRecord) : null
    }
    return result
  }

  async generateLayout(idPhotoId: number, copies: number = 8): Promise<IdPhotoLayoutResult> {
    const body: LayoutRequest = { copies: copies }
    const timeoutConfig: LongTimeoutConfig = { timeout: ID_PHOTO_AI_TIMEOUT }
    const response = await httpClient.post<Object>(`/id-photo/${idPhotoId}/layout`, body as Object, timeoutConfig)
    const data = RemoteDataHelper.unwrapData(response.data)
    const result: IdPhotoLayoutResult = {
      layoutUrl: RemoteDataHelper.readString(data, ['layoutUrl', 'layout_url', 'url']),
      copies: RemoteDataHelper.readNumber(data, ['copies'], copies)
    }
    return result
  }

  // ===== 查询与管理 =====

  async getIdPhotoDetail(idPhotoId: number): Promise<IdPhoto> {
    const response = await httpClient.get<Object>(`/id-photo/${idPhotoId}`)
    const data = RemoteDataHelper.unwrapData(response.data)
    return parseIdPhoto(data)
  }

  async getIdPhotoList(page: number = 1, pageSize: number = 20,
    category?: string): Promise<IdPhotoListItem[]> {
    const queryParams: ListQueryParams = {
      page: page,
      pageSize: pageSize,
      category: category
    }
    const response = await httpClient.get<Object>('/id-photo/list', queryParams as Object)
    const data = RemoteDataHelper.unwrapData(response.data)
    const list = RemoteDataHelper.readArray(data, ['list', 'items', 'records'])
    const rawItems = list.length > 0 ? list : RemoteDataHelper.asArray(response.data)
    return rawItems.map((item: Record<string, Object>): IdPhotoListItem => parseIdPhotoListItem(item))
  }

  async deleteIdPhoto(idPhotoId: number): Promise<void> {
    await httpClient.delete<Object>(`/id-photo/${idPhotoId}`)
  }

  async batchDeleteIdPhotos(ids: number[]): Promise<void> {
    const promises = ids.map((id: number) => this.deleteIdPhoto(id))
    await Promise.all(promises)
  }

  // ===== 通用抠图 =====

  async imageMattingByUrl(imageUrl: string): Promise<string> {
    const body: MattingByUrlRequest = { imageUrl: imageUrl }
    const timeoutConfig: LongTimeoutConfig = { timeout: ID_PHOTO_AI_TIMEOUT }
    const response = await httpClient.post<Object>('/image/matting', body as Object, timeoutConfig)
    const data = RemoteDataHelper.unwrapData(response.data)
    return RemoteDataHelper.readString(data, ['mattingUrl', 'matting_url', 'url'])
  }

  // ===== 缓存管理 =====

  clearCache(): void {
    this.specsCache = null
    this.clothesCache.clear()
    this.beautyPresetsCache = null
  }
}

export const idPhotoService = IdPhotoService.getInstance()
