/**
 * 会员中心页面 - 订单记录
 * 对齐: ktt-android MemberCenterActivity.kt
 * 已接入真实 API
 */
import { router } from '@kit.ArkUI'
import { promptAction } from '@kit.ArkUI'
import { pasteboard } from '@kit.BasicServicesKit'
import { vipSubscribeService, OrderInfo } from './VipSubscribeService'

/**
 * UI 展示用的订单数据
 */
interface OrderDisplay {
  id: string
  orderNo: string
  productName: string
  price: string
  orderState: string
  orderStateRaw: string
  purchaseDate: string
  payTime: string
  expireDate?: string
}

@Entry
@Component
struct OrderHistoryPage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @State orders: OrderDisplay[] = []
  @State isLoading: boolean = true
  @State hasError: boolean = false
  @State errorMessage: string = ''

  // 分页
  @State currentPage: number = 1
  @State hasMore: boolean = true
  private pageSize: number = 20

  aboutToAppear(): void {
    this.loadOrders()
  }

  build() {
    Column() {
      // 顶部导航栏
      this.TitleBar()

      // 内容区域
      if (this.isLoading && this.orders.length === 0) {
        this.LoadingView()
      } else if (this.hasError && this.orders.length === 0) {
        this.ErrorView()
      } else if (this.orders.length === 0) {
        this.EmptyView()
      } else {
        this.OrderList()
      }
    }
    .width('100%')
    .height('100%')
    .backgroundColor('#F5F5F5')
  }

  @Builder
  TitleBar() {
    Row() {
      Image($r('app.media.ic_back'))
        .width(24)
        .height(24)
        .opacity(0.6)
        .onClick(() => router.back())

      Text('订单记录')
        .fontSize(18)
        .fontWeight(FontWeight.Medium)
        .fontColor('#333333')
        .margin({ left: 16 })

      Blank()
    }
    .width('100%')
    .height(this.topSafeHeight + 56)
    .padding({ left: 16, right: 16, top: this.topSafeHeight })
    .backgroundColor(Color.White)
  }

  @Builder
  LoadingView() {
    Column() {
      LoadingProgress()
        .width(48)
        .height(48)
        .color('#007AFF')

      Text('加载中...')
        .fontSize(14)
        .fontColor('#999999')
        .margin({ top: 16 })
    }
    .width('100%')
    .layoutWeight(1)
    .justifyContent(FlexAlign.Center)
    .alignItems(HorizontalAlign.Center)
  }

  @Builder
  ErrorView() {
    Column() {
      Image($r('app.media.ic_empty_default'))
        .width(64)
        .height(64)
        .opacity(0.3)

      Text(this.errorMessage || '加载失败')
        .fontSize(14)
        .fontColor('#999999')
        .margin({ top: 16 })

      Button('重试')
        .height(36)
        .fontSize(14)
        .fontColor(Color.White)
        .backgroundColor('#007AFF')
        .borderRadius(18)
        .margin({ top: 24 })
        .onClick(() => this.loadOrders())
    }
    .width('100%')
    .layoutWeight(1)
    .justifyContent(FlexAlign.Center)
    .alignItems(HorizontalAlign.Center)
  }

  @Builder
  EmptyView() {
    Column() {
      Image($r('app.media.ic_vip'))
        .width(80)
        .height(80)
        .opacity(0.3)

      Text('暂无订单记录')
        .fontSize(14)
        .fontColor('#999999')
        .margin({ top: 16 })

      Text('开通会员即可享受全部功能')
        .fontSize(12)
        .fontColor('#CCCCCC')
        .margin({ top: 8 })

      Button('立即开通')
        .height(40)
        .fontSize(14)
        .fontColor(Color.White)
        .backgroundColor('#FF6B35')
        .borderRadius(20)
        .margin({ top: 24 })
        .onClick(() => {
          router.pushUrl({ url: 'features/vip/VipSubscribePage' })
        })
    }
    .width('100%')
    .layoutWeight(1)
    .justifyContent(FlexAlign.Center)
    .alignItems(HorizontalAlign.Center)
  }

  @Builder
  OrderList() {
    List() {
      ForEach(this.orders, (order: OrderDisplay) => {
        ListItem() {
          this.OrderCard(order)
        }
        .padding({ left: 16, right: 16, top: 8 })
      })

      // 加载更多
      if (this.hasMore) {
        ListItem() {
          Row() {
            if (this.isLoading) {
              LoadingProgress()
                .width(20)
                .height(20)
                .color('#999999')

              Text('加载中...')
                .fontSize(12)
                .fontColor('#999999')
                .margin({ left: 8 })
            } else {
              Text('加载更多')
                .fontSize(12)
                .fontColor('#999999')
            }
          }
          .width('100%')
          .height(48)
          .justifyContent(FlexAlign.Center)
        }
      }
    }
    .width('100%')
    .layoutWeight(1)
    .divider({ strokeWidth: 0 })
    .onReachEnd(() => {
      if (this.hasMore && !this.isLoading) {
        this.loadMoreOrders()
      }
    })
  }

  @Builder
  OrderCard(order: OrderDisplay) {
    Column() {
      // 顶部：日期和状态
      Row() {
        Text(order.purchaseDate)
          .fontSize(12)
          .fontColor('#999999')

        Blank()

        Text(order.orderState)
          .fontSize(12)
          .fontColor(order.orderStateRaw === 'succeeded' || order.orderStateRaw === 'renewed'
            ? '#FF6B35' : '#999999')
      }
      .width('100%')

      // 产品名称
      Text(order.productName)
        .fontSize(16)
        .fontWeight(FontWeight.Medium)
        .fontColor('#333333')
        .margin({ top: 12 })

      // 价格
      Text(order.price)
        .fontSize(20)
        .fontWeight(FontWeight.Bold)
        .fontColor('#FF6B35')
        .margin({ top: 4 })

      Divider()
        .color('#EEEEEE')
        .margin({ top: 12, bottom: 12 })

      // 支付时间
      Row() {
        Text('支付时间')
          .fontSize(12)
          .fontColor('#999999')

        Blank()

        Text(order.payTime)
          .fontSize(12)
          .fontColor('#333333')
      }
      .width('100%')

      // 到期时间
      if (order.expireDate) {
        Row() {
          Text('到期时间')
            .fontSize(12)
            .fontColor('#999999')

          Blank()

          Text(order.expireDate)
            .fontSize(12)
            .fontColor('#333333')
        }
        .width('100%')
        .margin({ top: 8 })
      }

      // 订单号
      Row() {
        Text('订单号')
          .fontSize(12)
          .fontColor('#999999')

        Blank()

        Text(order.orderNo)
          .fontSize(12)
          .fontColor('#333333')
          .maxLines(1)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
          .constraintSize({ maxWidth: 200 })

        Text('复制')
          .fontSize(12)
          .fontColor('#007AFF')
          .margin({ left: 8 })
          .onClick(() => this.copyOrderNo(order.orderNo))
      }
      .width('100%')
      .margin({ top: 8 })
    }
    .width('100%')
    .padding(16)
    .backgroundColor(Color.White)
    .borderRadius(12)
  }

  /**
   * 复制订单号
   */
  private async copyOrderNo(orderNo: string): Promise<void> {
    try {
      const pasteboardData = pasteboard.createData(pasteboard.MIMETYPE_TEXT_PLAIN, orderNo)
      const systemPasteboard = pasteboard.getSystemPasteboard()
      await systemPasteboard.setData(pasteboardData)
      promptAction.showToast({ message: '已复制订单号' })
    } catch (err) {
      console.error(`[MemberCenter] Copy failed: ${JSON.stringify(err)}`)
    }
  }

  /**
   * 加载订单列表（接入真实 API）
   */
  private static readonly USE_MOCK: boolean = false

  private async loadOrders(): Promise<void> {
    this.isLoading = true
    this.hasError = false
    this.currentPage = 1

    try {
      if (OrderHistoryPage.USE_MOCK) {
        // 临时 mock 数据，验证 UI 渲染
        this.orders = [
          {
            id: '1001', orderNo: 'MOCK20260324001',
            productName: '连续包年VIP', price: '¥168',
            orderState: '交易成功', orderStateRaw: 'succeeded',
            purchaseDate: '2026-01-15', payTime: '2026-01-15 10:30:00',
            expireDate: '2027-01-15'
          },
          {
            id: '1002', orderNo: 'MOCK20260324002',
            productName: '连续包月VIP', price: '¥28',
            orderState: '已取消', orderStateRaw: 'cancelled',
            purchaseDate: '2025-12-01', payTime: '2025-12-01 08:15:22',
            expireDate: undefined
          }
        ]
        this.hasMore = false
        this.isLoading = false
        return
      }

      const response = await vipSubscribeService.getOrderList(this.currentPage, this.pageSize)
      this.orders = response.list.map((order: OrderInfo): OrderDisplay =>
        this.convertOrderToDisplay(order)
      )
      this.hasMore = response.list.length >= this.pageSize && response.total > this.orders.length
    } catch (err) {
      console.error(`[OrderHistory] Load orders FAILED: ${JSON.stringify(err)}`)
      this.hasError = true
      this.errorMessage = '加载失败，请重试'
    }

    this.isLoading = false
  }

  /**
   * 加载更多订单
   */
  private async loadMoreOrders(): Promise<void> {
    if (this.isLoading || !this.hasMore) {
      return
    }

    this.isLoading = true
    this.currentPage++

    try {
      const response = await vipSubscribeService.getOrderList(this.currentPage, this.pageSize)
      const newOrders = response.list.map((order: OrderInfo): OrderDisplay =>
        this.convertOrderToDisplay(order)
      )
      this.orders = this.orders.concat(newOrders)
      this.hasMore = response.list.length >= this.pageSize && response.total > this.orders.length
    } catch (err) {
      console.error(`[MemberCenter] Load more failed: ${JSON.stringify(err)}`)
      this.currentPage--
    }

    this.isLoading = false
  }

  /**
   * 将 API 订单数据转换为 UI 展示数据（对齐安卓端 Order 属性）
   */
  private convertOrderToDisplay(order: OrderInfo): OrderDisplay {
    return {
      id: order.id.toString(),
      orderNo: order.transactionId || order.originalTransactionId || order.id.toString(),
      productName: this.getProductName(order),
      price: this.formatPrice(order.priceAmountCents || 0),
      orderState: this.getOrderStateText(order.orderState),
      orderStateRaw: order.orderState,
      purchaseDate: this.formatDateOnly(order.createdAt),
      payTime: this.formatDateTime(order.payTime || order.periodStartAt || ''),
      expireDate: order.periodEndAt ? this.formatDateOnly(order.periodEndAt) : undefined
    }
  }

  /**
   * 获取产品名称（对齐安卓端 Order.productName）
   */
  private getProductName(order: OrderInfo): string {
    if (order.product?.metadata?.marketingTitle) {
      return order.product.metadata.marketingTitle
    }
    if (order.product?.metadata?.displayName) {
      return order.product.metadata.displayName
    }
    if (order.product?.metadata?.title) {
      return order.product.metadata.title
    }
    if (order.product?.period) {
      return this.getPeriodDisplayName(order.product.period)
    }
    return '会员订阅'
  }

  private getPeriodDisplayName(period: string): string {
    if (period === 'week') return '连续包周'
    if (period === 'month') return '连续包月'
    if (period === 'quarter') return '连续包季'
    if (period === 'year') return '连续包年'
    if (period === 'lifetime') return '终身会员'
    return '会员订阅'
  }

  /**
   * 订单状态文本（对齐安卓端 Order.orderStateText）
   */
  private getOrderStateText(state: string): string {
    if (state === 'succeeded' || state === 'renewed') return '交易成功'
    if (state === 'initiated' || state === 'in_progress') return '待支付'
    if (state === 'cancelled') return '已取消'
    if (state === 'failed') return '支付失败'
    if (state === 'refunded') return '已退款'
    if (state === 'expired') return '已过期'
    return '未知状态'
  }

  /**
   * 格式化价格（分 -> 元）
   */
  private formatPrice(cents: number): string {
    const amount = cents / 100.0
    if (amount % 1 === 0) {
      return `¥${amount.toFixed(0)}`
    }
    return `¥${amount.toFixed(2)}`
  }

  /**
   * 解析订单时间，保留后端原始时区信息，避免把 UTC 时间误当成本地时间
   */
  private parseOrderDate(dateString: string): Date | null {
    if (!dateString) {
      return null
    }

    const directDate = new Date(dateString)
    if (!isNaN(directDate.getTime())) {
      return directDate
    }

    const normalizedDate = dateString.includes(' ')
      ? dateString.replace(' ', 'T')
      : dateString
    const fallbackDate = new Date(normalizedDate)
    if (!isNaN(fallbackDate.getTime())) {
      return fallbackDate
    }

    return null
  }

  /**
   * 格式化日期时间
   */
  private formatDateTime(isoString: string): string {
    if (!isoString) return '-'
    try {
      const date = this.parseOrderDate(isoString)
      if (!date) return isoString
      const y = date.getFullYear()
      const m = (date.getMonth() + 1).toString().padStart(2, '0')
      const d = date.getDate().toString().padStart(2, '0')
      const h = date.getHours().toString().padStart(2, '0')
      const min = date.getMinutes().toString().padStart(2, '0')
      const s = date.getSeconds().toString().padStart(2, '0')
      return `${y}-${m}-${d} ${h}:${min}:${s}`
    } catch (e) {
      return isoString.substring(0, Math.min(19, isoString.length))
    }
  }

  /**
   * 格式化仅日期
   */
  private formatDateOnly(isoString: string): string {
    if (!isoString) return '-'
    try {
      const date = this.parseOrderDate(isoString)
      if (!date) return isoString.substring(0, 10)
      const y = date.getFullYear()
      const m = (date.getMonth() + 1).toString().padStart(2, '0')
      const d = date.getDate().toString().padStart(2, '0')
      return `${y}-${m}-${d}`
    } catch (e) {
      return isoString.substring(0, Math.min(10, isoString.length))
    }
  }
}
