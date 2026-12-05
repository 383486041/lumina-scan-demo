/**
 * VIP 订阅与支付服务
 * 对接后端 API: 订阅与支付模块
 */
import { httpClient } from '../../common/http/HttpClient'
import { RemoteDataHelper } from '../../services/RemoteDataHelper'

/**
 * 支付方式
 */
export enum PayMethod {
  WECHAT = 'wechat',
  ALIPAY = 'alipay'
}

/**
 * 优惠信息（对应安卓端 Offer）
 */
export interface ProductOffer {
  promoPriceCents?: number
  promoPriceDisplay?: string
  promoOriginalPriceCents?: number
  promoOriginalPriceDisplay?: string
  promoBadge?: string
  params?: OfferParams
}

export interface OfferParams {
  badge?: string
  priceCents?: number
  displayPrice?: string
  originalPriceCents?: number
  originalPriceDisplay?: string
  description?: string
}

/**
 * API 返回的原始产品信息
 */
export interface RawProduct {
  id: number
  productId?: string
  storekitProductId?: string
  name?: string
  marketingTitle?: string
  period: string
  level?: string
  sortOrder?: number
  basePriceCents?: number
  basePriceDisplay?: string
  originalPriceCents?: number
  originalPriceDisplay?: string
  marketingBadge?: string
  marketingSubtitle?: string
  metadata?: RawProductMetadata
  offers?: ProductOffer[]
}

export interface RawProductMetadata {
  title?: string
  displayName?: string
  displayPrice?: string
  marketingTitle?: string
  description?: string
}

/**
 * 订阅产品信息（UI 展示用）
 */
export interface Product {
  id: number
  productId: string
  name: string
  period: string
  priceCents: number
  priceDisplay: string
  originalPriceCents?: number
  originalPriceDisplay?: string
  displayBadge?: string
  periodUnitText: string
  sortOrder: number
  displayPrice: string
  displayOriginalPrice?: string
}

/**
 * 付费墙响应
 */
export interface PaywallResponse {
  products: RawProduct[]
}

/**
 * 订阅状态
 */
export interface SubscriptionState {
  isSubscribed: boolean
  productId?: string
  expireAt?: string
  autoRenew?: boolean
  vipLevel?: number
}

/**
 * 支付订单创建请求（对齐安卓端 CreateOrderRequest）
 */
export interface CreateOrderRequest {
  productId: number
  payChannel: string
  appType: string
  description?: string
  platform?: string
}

/**
 * 创建订单通用响应（同时兼容微信和支付宝，对齐安卓端 WechatPayData）
 */
export interface CreateOrderResult {
  orderId: number
  // 微信支付参数
  appid?: string
  partnerid?: string
  prepayid?: string
  packageValue?: string
  noncestr?: string
  timestamp?: string
  sign?: string
  signType?: string
  extData?: string
  // 支付宝支付参数
  orderString?: string
  // H5支付
  h5Url?: string
}

/**
 * 订单状态响应（对齐安卓端 OrderStatusResponse）
 */
export interface OrderStatusResponse {
  orderId: number
  orderState: string  // initiated/in_progress/succeeded/cancelled/failed/refunded
  payChannel?: string
  priceAmountCents?: number
  payTime?: string
  productId?: number
  user?: OrderUserVipInfo
}

/**
 * 支付成功后返回的用户 VIP 信息
 */
export interface OrderUserVipInfo {
  isVip: boolean
  vipLevel: number
  vipExpireTime?: string
  vipName?: string
}

/**
 * 订单列表响应
 */
export interface OrderListResponse {
  list: OrderInfo[]
  total: number
  page: number
  pageSize: number
}

/**
 * 订单详情
 */
export interface OrderInfo {
  id: number
  orderState: string
  payChannel?: string
  priceAmountCents?: number
  payTime?: string
  periodStartAt?: string
  periodEndAt?: string
  createdAt: string
  transactionId?: string
  originalTransactionId?: string
  product?: OrderProductInfo
}

export interface OrderProductInfo {
  id?: number
  period?: string
  metadata?: OrderProductMetadata
}

export interface OrderProductMetadata {
  title?: string
  displayName?: string
  marketingTitle?: string
}

/**
 * 付费墙请求参数
 */
interface PaywallParams {
  osType: string
  os_type: string
}

/**
 * VIP 订阅服务
 */
export class VipSubscribeService {
  private static instance: VipSubscribeService

  private constructor() {}

  static getInstance(): VipSubscribeService {
    if (!VipSubscribeService.instance) {
      VipSubscribeService.instance = new VipSubscribeService()
    }
    return VipSubscribeService.instance
  }

  private normalizeBadgeText(badge: string | undefined): string | undefined {
    if (!badge) {
      return undefined
    }

    const trimmedBadge: string = badge.trim()
    if (trimmedBadge.length === 0) {
      return undefined
    }

    let startIndex: number = 0
    while (startIndex < trimmedBadge.length) {
      const code: number = trimmedBadge.charCodeAt(startIndex)
      const isUpperCaseLetter: boolean = code >= 65 && code <= 90
      const isLowerCaseLetter: boolean = code >= 97 && code <= 122
      const currentChar: string = trimmedBadge.charAt(startIndex)
      const isSeparator: boolean = currentChar === ' ' || currentChar === '-' || currentChar === '_' ||
        currentChar === ':' || currentChar === '：'

      if (isUpperCaseLetter || isLowerCaseLetter || isSeparator) {
        startIndex += 1
        continue
      }
      break
    }

    const normalizedBadge: string = trimmedBadge.substring(startIndex).trim()
    if (normalizedBadge.length > 0) {
      return normalizedBadge
    }
    return trimmedBadge
  }

  /**
   * 获取付费墙配置（产品列表）
   * GET /catalog/paywall
   */
  async getPaywallConfig(): Promise<Product[]> {
    try {
      const params: PaywallParams = { 
        osType: 'harmony',
        os_type: 'harmony' 
      }
      const response = await httpClient.get<PaywallResponse>('catalog/paywall', params, { needToken: false })
      
      if (!response.data || !response.data.products) {
        return []
      }

      console.info(`[VipService] raw paywall products=${JSON.stringify(response.data.products)}`)

      const products = response.data.products.map((p: RawProduct): Product => {
        // 获取第一个有效 offer
        const activeOffer: ProductOffer | undefined =
          (p.offers && p.offers.length > 0) ? p.offers[0] : undefined

        // 产品名称：优先 marketingTitle > metadata.marketingTitle > name
        const name: string = p.marketingTitle || p.metadata?.marketingTitle || p.name || ''

        // 基础价格（分）和显示
        const basePriceCents: number = p.basePriceCents || 0
        const basePriceDisplay: string = p.basePriceDisplay || this.formatPrice(basePriceCents)

        // 显示价格：优先 offer promoPriceDisplay > offer params.displayPrice > basePriceDisplay
        const displayPrice: string = activeOffer?.promoPriceDisplay
          || activeOffer?.params?.displayPrice
          || basePriceDisplay

        // 原价显示：优先 offer promoOriginalPriceDisplay > offer params.originalPriceDisplay > originalPriceDisplay
        const displayOriginalPrice: string | undefined = activeOffer?.promoOriginalPriceDisplay
          || activeOffer?.params?.originalPriceDisplay
          || p.originalPriceDisplay

        // 促销标签：优先 params.badge（非空） > promoBadge
        const paramsBadge: string | undefined = activeOffer?.params?.badge
        const rawBadge: string | undefined = (paramsBadge && paramsBadge.length > 0)
          ? paramsBadge
          : (activeOffer?.promoBadge || undefined)
        const displayBadge: string | undefined = this.normalizeBadgeText(rawBadge)

        // 排序优先级
        const sortOrder: number = p.sortOrder ?? this.defaultSortOrder(p.period)

        console.info(
          `[VipService] raw product: id=${p.id}, name=${p.name}, marketingTitle=${p.marketingTitle}, ` +
          `period=${p.period}, sortOrder=${sortOrder}, offerCount=${p.offers ? p.offers.length : 0}, ` +
          `paramsBadge=${activeOffer?.params?.badge}, promoBadge=${activeOffer?.promoBadge}, ` +
          `displayPrice=${activeOffer?.promoPriceDisplay || activeOffer?.params?.displayPrice || p.basePriceDisplay}, ` +
          `originalPrice=${activeOffer?.promoOriginalPriceDisplay || activeOffer?.params?.originalPriceDisplay || p.originalPriceDisplay}`
        )

        const product: Product = {
          id: p.id,
          productId: p.productId || p.storekitProductId || '',
          name: name,
          period: this.normalizePeriod(p.period),
          priceCents: basePriceCents,
          priceDisplay: basePriceDisplay,
          originalPriceCents: p.originalPriceCents,
          originalPriceDisplay: p.originalPriceDisplay,
          displayBadge: displayBadge,
          periodUnitText: this.normalizePeriodUnit(p.period),
          sortOrder: sortOrder,
          displayPrice: displayPrice,
          displayOriginalPrice: displayOriginalPrice
        }
        console.info(
          `[VipService] product: name=${product.name}, displayPrice=${product.displayPrice}, ` +
          `originalPrice=${product.displayOriginalPrice}, rawBadge=${rawBadge}, badge=${product.displayBadge}`
        )
        return product
      })

      // 按 sortOrder 排序（对齐安卓端）
      products.sort((a: Product, b: Product): number => a.sortOrder - b.sortOrder)
      for (let index = 0; index < products.length; index++) {
        const product = products[index]
        console.info(
          `[VipService] sorted product: index=${index}, id=${product.id}, name=${product.name}, ` +
          `sortOrder=${product.sortOrder}, displayBadge=${product.displayBadge}`
        )
      }
      return products
    } catch (err) {
      const errorMsg = err instanceof Error ? err.message : 'Unknown error'
      console.error(`[VipService] getPaywallConfig failed: ${errorMsg}`)
      throw new Error(errorMsg)
    }
  }

  /**
   * 获取当前用户的订阅状态
   * GET /subscription/state
   */
  async getSubscriptionState(): Promise<SubscriptionState> {
    const response = await httpClient.get<SubscriptionState>('subscription/state')
    return response.data
  }

  /**
   * 创建支付订单（对齐安卓端 createPaymentOrder / createAlipayOrder）
   * POST /payment/create
   * 返回结构兼容嵌套格式 data.data
   */
  async createPaymentOrder(productId: number, productName: string,
    channel: PayMethod): Promise<CreateOrderResult> {
    const req: CreateOrderRequest = {
      productId: productId,
      payChannel: channel.toString(),
      appType: 'app',
      description: productName,
      platform: 'harmony'
    }
    const response = await httpClient.post<Object>('payment/create', req)

    // 用 RemoteDataHelper 解析可能嵌套的 data
    const raw = RemoteDataHelper.unwrapData(response.data)
    console.info(`[VipService] createPaymentOrder raw keys: ${Object.keys(raw).join(',')}`)

    const result: CreateOrderResult = {
      orderId: RemoteDataHelper.readNumber(raw, ['orderId', 'order_id']),
      // 微信参数
      appid: RemoteDataHelper.readString(raw, ['appid', 'appId']) || undefined,
      partnerid: RemoteDataHelper.readString(raw, ['partnerid', 'partnerId']) || undefined,
      prepayid: RemoteDataHelper.readString(raw, ['prepayid', 'prepayId']) || undefined,
      packageValue: RemoteDataHelper.readString(raw, ['package', 'packageValue', 'package_value']) || undefined,
      noncestr: RemoteDataHelper.readString(raw, ['noncestr', 'nonceStr']) || undefined,
      timestamp: RemoteDataHelper.readString(raw, ['timestamp', 'timeStamp']) || undefined,
      sign: RemoteDataHelper.readString(raw, ['sign']) || undefined,
      signType: RemoteDataHelper.readString(raw, ['signType', 'sign_type']) || undefined,
      extData: RemoteDataHelper.readString(raw, ['extData', 'ext_data']) || undefined,
      // 支付宝参数
      orderString: RemoteDataHelper.readString(raw, ['orderString', 'order_string']) || undefined,
      // H5
      h5Url: RemoteDataHelper.readString(raw, ['h5_url', 'h5Url']) || undefined
    }

    const hasWechatPayParams = !!(result.appid && result.partnerid && result.prepayid && result.noncestr && result.timestamp && result.sign)
    console.info(`[VipService] parsed order: orderId=${result.orderId}, hasOrderString=${!!result.orderString}, hasH5Url=${!!result.h5Url}, hasAppid=${!!result.appid}, hasWechatPayParams=${hasWechatPayParams}`)
    return result
  }

  /**
   * 查询订单状态（对齐安卓端 getOrderStatus）
   * GET /payment/order/:orderId
   */
  async getOrderStatus(orderId: number): Promise<OrderStatusResponse> {
    const response = await httpClient.get<Object>(`payment/order/${orderId}`)
    const raw = RemoteDataHelper.unwrapData(response.data)

    const userRecord = RemoteDataHelper.readRecord(raw, ['user'])
    let userVipInfo: OrderUserVipInfo | undefined = undefined
    if (userRecord) {
      userVipInfo = {
        isVip: RemoteDataHelper.readBoolean(userRecord, ['isVip', 'is_vip']),
        vipLevel: RemoteDataHelper.readNumber(userRecord, ['vipLevel', 'vip_level']),
        vipExpireTime: RemoteDataHelper.readString(userRecord, ['vipExpireTime', 'vip_expire_time']) || undefined,
        vipName: RemoteDataHelper.readString(userRecord, ['vipName', 'vip_name']) || undefined
      }
    }

    const result: OrderStatusResponse = {
      orderId: RemoteDataHelper.readNumber(raw, ['orderId', 'order_id']),
      orderState: RemoteDataHelper.readString(raw, ['orderState', 'order_state', 'status']),
      payChannel: RemoteDataHelper.readString(raw, ['payChannel', 'pay_channel']) || undefined,
      priceAmountCents: RemoteDataHelper.readNumber(raw, ['priceAmountCents', 'price_amount_cents']) || undefined,
      payTime: RemoteDataHelper.readString(raw, ['payTime', 'pay_time']) || undefined,
      productId: RemoteDataHelper.readNumber(raw, ['productId', 'product_id']) || undefined,
      user: userVipInfo
    }
    return result
  }

  /**
   * 轮询订单状态直到最终状态（对齐安卓端 pollOrderStatus 逻辑）
   * @returns 最终的订单状态
   */
  async pollOrderUntilDone(orderId: number, maxAttempts: number = 10,
    intervalMs: number = 2000): Promise<OrderStatusResponse> {
    for (let attempt = 1; attempt <= maxAttempts; attempt++) {
      console.info(`[VipService] pollOrderStatus attempt ${attempt}/${maxAttempts}`)
      try {
        const status = await this.getOrderStatus(orderId)
        if (status.orderState === 'succeeded' || status.orderState === 'failed' ||
          status.orderState === 'cancelled') {
          return status
        }
      } catch (err) {
        console.error(`[VipService] pollOrderStatus error: ${JSON.stringify(err)}`)
      }
      if (attempt < maxAttempts) {
        await new Promise<void>(resolve => setTimeout(resolve, intervalMs))
      }
    }
    // 超过最大次数，返回最后一次查询或构造一个 pending 状态
    const lastStatus: OrderStatusResponse = {
      orderId: orderId,
      orderState: 'in_progress'
    }
    return lastStatus
  }

  /**
   * 获取订单列表（对齐安卓端 getOrders）
   * GET /payment/orders
   */
  async getOrderList(page: number = 1, pageSize: number = 20): Promise<OrderListResponse> {
    interface OrderListParams {
      page: number
      pageSize: number
    }
    const params: OrderListParams = { page, pageSize }
    const response = await httpClient.get<Object>('payment/orders', params)
    console.info(`[OrderHistory] API raw response.data: ${JSON.stringify(response.data)}`)
    const raw = RemoteDataHelper.asRecord(response.data)
    console.info(`[OrderHistory] parsed raw keys: ${raw ? Object.keys(raw) : 'null'}`)

    const listArr = RemoteDataHelper.readArray(raw, ['list'])
    console.info(`[OrderHistory] listArr.length: ${listArr.length}`)
    const orders: OrderInfo[] = listArr.map((item: Record<string, Object>): OrderInfo => {
      const productRecord = RemoteDataHelper.readRecord(item, ['product'])
      let productInfo: OrderProductInfo | undefined = undefined
      if (productRecord) {
        const metaRecord = RemoteDataHelper.readRecord(productRecord, ['metadata'])
        let metadata: OrderProductMetadata | undefined = undefined
        if (metaRecord) {
          metadata = {
            title: RemoteDataHelper.readString(metaRecord, ['title']) || undefined,
            displayName: RemoteDataHelper.readString(metaRecord, ['displayName']) || undefined,
            marketingTitle: RemoteDataHelper.readString(metaRecord, ['marketingTitle']) || undefined
          }
        }
        productInfo = {
          id: RemoteDataHelper.readNumber(productRecord, ['id']) || undefined,
          period: RemoteDataHelper.readString(productRecord, ['period']) || undefined,
          metadata: metadata
        }
      }

      return {
        id: RemoteDataHelper.readNumber(item, ['id']),
        orderState: RemoteDataHelper.readString(item, ['order_state', 'orderState']),
        payChannel: RemoteDataHelper.readString(item, ['pay_channel', 'payChannel']) || undefined,
        priceAmountCents: RemoteDataHelper.readNumber(item, ['price_amount_cents', 'priceAmountCents']) ||
          undefined,
        payTime: RemoteDataHelper.readString(item, ['pay_time', 'payTime']) || undefined,
        periodStartAt: RemoteDataHelper.readString(item, ['period_start_at', 'periodStartAt']) || undefined,
        periodEndAt: RemoteDataHelper.readString(item, ['period_end_at', 'periodEndAt']) || undefined,
        createdAt: RemoteDataHelper.readString(item, ['created_at', 'createdAt']),
        transactionId: RemoteDataHelper.readString(item, ['transaction_id', 'transactionId']) || undefined,
        originalTransactionId: RemoteDataHelper.readString(item,
          ['original_transaction_id', 'originalTransactionId']) || undefined,
        product: productInfo
      }
    })

    return {
      list: orders,
      total: RemoteDataHelper.readNumber(raw, ['total']),
      page: RemoteDataHelper.readNumber(raw, ['page'], page),
      pageSize: RemoteDataHelper.readNumber(raw, ['pageSize'], pageSize)
    }
  }

  /**
   * 从分为单位的价格生成显示文本
   */
  async hasSuccessfulVipPurchaseHistory(): Promise<boolean> {
    try {
      const response = await this.getOrderList(1, 50)
      for (let index = 0; index < response.list.length; index++) {
        if (this.isPaidVipOrder(response.list[index])) {
          return true
        }
      }
    } catch (err) {
      console.error(`[VipService] hasSuccessfulVipPurchaseHistory failed: ${JSON.stringify(err)}`)
    }
    return false
  }

  private formatPrice(cents: number): string {
    const amount = cents / 100.0
    if (amount % 1 === 0) {
      return `¥${amount.toFixed(0)}`
    }
    return `¥${amount.toFixed(2)}`
  }

  /**
   * 规范化周期字符串（对齐安卓端 normalizePeriod）
   */
  private normalizePeriod(raw: string): string {
    const p = raw.trim().toLowerCase()
    if (p === 'monthly' || p === 'month' || p === '1m' || p === 'p1m') return 'month'
    if (p === 'quarterly' || p === 'quarter' || p === '3m' || p === 'p3m') return 'quarter'
    if (p === 'yearly' || p === 'year' || p === '12m' || p === '1y' || p === 'p1y' || p === 'p12m') return 'year'
    return p
  }

  /**
   * 默认排序优先级
   */
  private defaultSortOrder(period: string): number {
    const p = this.normalizePeriod(period)
    if (p === 'month') return 100
    if (p === 'quarter') return 200
    if (p === 'year') return 300
    return 400
  }

  private normalizePeriodUnit(period: string): string {
    const p = period.toLowerCase()
    if (p.indexOf('month') !== -1) return '/月'
    if (p.indexOf('quarter') !== -1) return '/季'
    if (p.indexOf('year') !== -1) return '/年'
    if (p.indexOf('week') !== -1) return '/周'
    return ''
  }

  private isPaidVipOrder(order: OrderInfo): boolean {
    const state = (order.orderState || '').toLowerCase()
    if (state === 'succeeded' || state === 'renewed' || state === 'refunded') {
      return true
    }

    if (order.payTime || order.transactionId || order.originalTransactionId) {
      return true
    }

    return false
  }
}
export const vipSubscribeService = VipSubscribeService.getInstance()
