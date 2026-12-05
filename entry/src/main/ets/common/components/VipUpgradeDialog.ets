/**
 * VIP 升级底部弹窗
 * 对齐安卓端 VipUpgradeDialog (BottomSheetDialogFragment)
 * 从底部弹出，展示套餐选择、权益对比、支付方式和订阅按钮
 */
import { promptAction, ComponentContent, UIContext, router } from '@kit.ArkUI'
import { webview } from '@kit.ArkWeb'
import { common } from '@kit.AbilityKit'
import {
  vipSubscribeService,
  Product,
  PayMethod,
  CreateOrderResult,
  OrderUserVipInfo
} from '../../features/vip/VipSubscribeService'
import { alipayCashierService } from '../../services/AlipayCashierService'
import { wechatPayService } from '../../services/WechatPayService'
import { sessionManager, UserInfo } from '../../services/SessionManager'
import { userService } from '../../services/UserService'
import { APP_LINKS } from '../Constants'
import { RouterPath } from '../router/RouterPath'

/**
 * 弹窗参数
 */
class VipUpgradeParams {
  closeAction: () => void = () => {}
  onSuccess?: () => void
}

/**
 * 权益对比项
 */
interface BenefitRow {
  name: string
  vip: boolean
  normal: boolean
}

/**
 * VIP 升级弹窗内容组件
 */
@Component
struct VipUpgradeContent {
  params: VipUpgradeParams = new VipUpgradeParams()
  @State products: Product[] = []
  @State selectedId: number = -1
  @State payMethod: PayMethod = PayMethod.ALIPAY
  @State isLoading: boolean = true
  @State isProcessing: boolean = false
  @State agreedToTerms: boolean = true
  @State buttonText: string = '开通会员'
  @State showMoreFeatures: boolean = false

  private currentOrderId: number = 0

  // 初始显示的对比行（对齐安卓端 dialog_vip_upgrade.xml）
  private defaultRows: BenefitRow[] = [
    { name: '证件扫描', vip: true, normal: false },
    { name: '证件照', vip: true, normal: false }
  ]
  // 展开后显示的更多对比行
  private moreRows: BenefitRow[] = [
    { name: '拍图转Excel', vip: true, normal: false },
    { name: 'PDF转Word', vip: true, normal: false },
    { name: '提取文字', vip: true, normal: false },
    { name: '图片编辑', vip: true, normal: false },
    { name: '扫描文件', vip: true, normal: false }
  ]

  aboutToAppear(): void {
    this.loadProducts()
  }

  build() {
    Column() {
      // 1. 顶部标题栏
      this.TitleBar()

      // 2. 可滚动内容区域
      Scroll() {
        Column() {
          this.ProductsList()
          this.ComparisonTable()
          this.PaymentMethods()
        }
        .width('100%')
        .padding({ bottom: 8 })
      }
      .layoutWeight(1)
      .scrollBar(BarState.Off)
      .edgeEffect(EdgeEffect.Spring)

      // 3. 底部固定按钮区
      this.BottomActionArea()
    }
    .width('100%')
    .height('80%')
    // 对齐安卓端 popup_background_layer.xml: 顶部金色渐变到底部浅色
    .linearGradient({
      angle: 180,
      colors: [['#FFE4B5', 0], ['#FFF5E6', 0.2], ['#FFF5E6', 1]]
    })
    .borderRadius({ topLeft: 16, topRight: 16 })
    .clip(true)
  }

  // ===== UI Builders =====

  @Builder
  TitleBar() {
    Stack({ alignContent: Alignment.End }) {
      Row() {
        // VIP 标题图片（安卓端 vip_text1.webp，24dp 高度）
        Image($r('app.media.vip_text1'))
          .height(24)
          .objectFit(ImageFit.Contain)

        Blank()

        // 关闭按钮（安卓端 ic_close, 24dp）
        Image($r('app.media.ic_close'))
          .width(24)
          .height(24)
          .onClick(() => this.params.closeAction())
      }
      .width('100%')
      .height(56)
      .padding({ left: 16, right: 16 })
      .alignItems(VerticalAlign.Center)

      // 右侧盾牌装饰图标（安卓端 vip_logo1, 64dp, 偏右32dp）
      Image($r('app.media.vip_logo1'))
        .width(64)
        .height(64)
        .objectFit(ImageFit.Contain)
        .margin({ right: 56, top: -4 })
    }
    .width('100%')
    .height(56)
    .clip(false)
  }

  @Builder
  ProductsList() {
    if (this.isLoading) {
      Row() {
        LoadingProgress().width(40).height(40).color('#D60000')
      }.width('100%').height(150).justifyContent(FlexAlign.Center)
    } else {
      List({ space: 10 }) {
        ForEach(this.products, (item: Product, index: number) => {
          ListItem() {
            this.ProductCard(item)
          }
        })
      }
      .listDirection(Axis.Horizontal)
      .width('100%')
      .height(164)
      .padding({ left: 16, right: 16, top: 16, bottom: 10 })
      .edgeEffect(EdgeEffect.Spring)
      .scrollBar(BarState.Off)
    }
  }

  @Builder
  ProductCard(item: Product) {
    Stack({ alignContent: Alignment.TopStart }) {
      Column() {
        // 产品名称 14sp #5D4037
        Text(item.name)
          .fontSize(14)
          .fontColor('#5D4037')
          .margin({ top: 32 })

        // 价格区域
        Row() {
          Text('¥')
            .fontSize(14)
            .fontWeight(FontWeight.Bold)
            .fontColor('#D60000')
            .margin({ bottom: 4 })
          Text((item.displayPrice || '').replace('¥', '').replace('￥', ''))
            .fontSize(32)
            .fontWeight(FontWeight.Bold)
            .fontColor('#D60000')
        }
        .alignItems(VerticalAlign.Bottom)
        .margin({ top: 4 })

        // 原价（划线价）
        if (item.displayOriginalPrice && item.displayOriginalPrice !== item.displayPrice) {
          Text(item.displayOriginalPrice)
            .fontSize(11)
            .fontColor('#D60000')
            .decoration({ type: TextDecorationType.LineThrough })
            .margin({ top: 2 })
        }
      }
      .width(109)
      .height(138)
      // 对齐安卓端：选中用 first_bg 背景，未选中用渐变
      .linearGradient(this.selectedId === item.id ? { angle: 0, colors: [['#00000000', 0], ['#00000000', 1]] } : {
        angle: 155,
        colors: [['#FFEFD6', 0], ['#FFF6E8', 0.5], ['#FFFBF5', 1]]
      })
      .backgroundImage(this.selectedId === item.id ? $r('app.media.first_bg') : '')
      .backgroundImageSize(ImageSize.FILL)
      .borderRadius(16)
      .border({
        width: this.selectedId === item.id ? 2 : 1,
        color: this.selectedId === item.id ? '#D60000' : '#D4A574'
      })
      .clip(true)

      // 促销标签（对齐安卓端 bg_promo_tag.xml: 渐变 + 左上右下圆角）
    }
    .onClick(() => {
      this.selectedId = item.id
      this.updateButtonText()
    })
  }

  @Builder
  ComparisonTable() {
    Column() {
      // 表头
      Row() {
        Text('特权')
          .fontSize(15)
          .fontWeight(FontWeight.Bold)
          .fontColor('#8B4513')
          .layoutWeight(1)

        Column() {
          Text('扫描会员')
            .fontSize(15)
            .fontWeight(FontWeight.Bold)
            .fontColor('#8B4513')
        }
        .layoutWeight(1)
        .height('100%')
        .justifyContent(FlexAlign.Center)
        // 对齐安卓端: 使用 vip_possess 背景图
        .backgroundImage($r('app.media.vip_possess'))
        .backgroundImageSize(ImageSize.Cover)
        .borderRadius({ topLeft: 8, topRight: 8 })

        Text('普通会员')
          .fontSize(15)
          .fontColor('#666666')
          .layoutWeight(1)
          .textAlign(TextAlign.Center)
      }
      .width('100%')
      .height(48)
      .padding({ left: 16, right: 16 })

      // 默认显示行
      ForEach(this.defaultRows, (item: BenefitRow) => {
        this.ComparisonRow(item)
      })

      // 可展开的更多行
      if (this.showMoreFeatures) {
        ForEach(this.moreRows, (item: BenefitRow) => {
          this.ComparisonRow(item)
        })
      }

      // 展开/收起按钮
      Row() {
        Text(this.showMoreFeatures ? '收起' : '点击查看更多')
          .fontSize(12)
          .fontColor('#999999')
      }
      .width('100%')
      .height(40)
      .justifyContent(FlexAlign.Center)
      .onClick(() => {
        this.showMoreFeatures = !this.showMoreFeatures
      })
    }
    .width('92%')
    .margin({ left: '4%', right: '4%', top: 12 })
    .backgroundColor(Color.White)
    .borderRadius(12)
    .border({ width: 1, color: '#FEEED6' })
    .clip(true)
  }

  @Builder
  ComparisonRow(item: BenefitRow) {
    Row() {
      Text(item.name)
        .fontSize(14)
        .fontColor('#333333')
        .layoutWeight(1)

      Column() {
        Image(item.vip ? $r('app.media.ic_check') : $r('app.media.ic_close'))
          .width(20)
          .height(20)
      }
      .layoutWeight(1)
      .height('100%')
      .justifyContent(FlexAlign.Center)
      .backgroundColor('#FFF3E0')

      Column() {
        Image(item.normal ? $r('app.media.ic_check') : $r('app.media.ic_close'))
          .width(20)
          .height(20)
      }
      .layoutWeight(1)
      .height('100%')
      .justifyContent(FlexAlign.Center)
    }
    .width('100%')
    .height(48)
    .padding({ left: 16, right: 16 })
  }

  @Builder
  PaymentMethods() {
    Column() {
      Text('选择支付方式')
        .fontSize(14)
        .fontWeight(FontWeight.Bold)
        .fontColor('#8B4513')
        .margin({ top: 20, bottom: 8 })
        .alignSelf(ItemAlign.Start)

      Column() {
        this.PayMethodItem('支付宝支付', $r('app.media.ic_alipay'), PayMethod.ALIPAY)
        Divider().margin({ left: 56 }).color('#EEEEEE')
        this.PayMethodItem('微信支付', $r('app.media.ic_wechat'), PayMethod.WECHAT)
      }
      .backgroundColor(Color.White)
      .borderRadius(12)
    }
    .width('92%')
    .margin({ left: '4%', right: '4%' })
  }

  @Builder
  PayMethodItem(title: string, icon: Resource, method: PayMethod) {
    Row() {
      Image(icon).width(28).height(28)

      Text(title)
        .fontSize(16)
        .fontColor('#333333')
        .margin({ left: 12 })
        .layoutWeight(1)

      Radio({ value: method.toString(), group: 'vipPayGroup' })
        .checked(this.payMethod === method)
        .radioStyle({ checkedBackgroundColor: '#D60000' })
        .width(20)
        .height(20)
        .onChange((isChecked: boolean) => {
          if (isChecked) this.payMethod = method
        })
    }
    .width('100%')
    .height(56)
    .padding({ left: 16, right: 16 })
    .onClick(() => {
      this.payMethod = method
    })
  }

  @Builder
  BottomActionArea() {
    Column() {
      // 开通会员按钮（对齐安卓端 bg_button_subscribe.xml: 渐变 #FF7043 → #D84315, 28dp 圆角）
      Row() {
        Text(this.buttonText)
          .fontSize(18)
          .fontWeight(FontWeight.Bold)
          .fontColor(Color.White)
      }
      .width(287)
      .height(46)
      .justifyContent(FlexAlign.Center)
      .linearGradient({
        angle: 90,
        colors: [['#D84315', 0], ['#FF7043', 1]]
      })
      .borderRadius(28)
      .opacity(this.canSubscribe() ? 1 : 0.5)
      .enabled(this.canSubscribe())
      .onClick(() => this.handleSubscribe())
      .shadow({ radius: 8, color: '#40D84315', offsetY: 4 })

      // 协议区域
      Row() {
        Checkbox()
          .width(18)
          .height(18)
          .select(this.agreedToTerms)
          .selectedColor('#D60000')
          .onChange((val: boolean) => {
            this.agreedToTerms = val
          })

        Text() {
          Span('请阅读并同意')
            .fontColor('#999999')
          Span('《服务协议》')
            .fontColor('#4A90E2')
            .onClick(() => {
              VipAgreementDialog.show()
            })
        }
        .fontSize(12)
        .margin({ left: 4 })
      }
      .margin({ top: 12 })
    }
    .width('100%')
    .padding({ top: 8, bottom: 24, left: 16, right: 16 })
  }

  // ===== 业务逻辑 =====

  private async loadProducts(): Promise<void> {
    this.isLoading = true
    try {
      this.products = await vipSubscribeService.getPaywallConfig()
      if (this.products.length > 0) {
        this.selectedId = this.products[0].id
        this.updateButtonText()
      }
    } catch (err) {
      console.error(`[VipUpgradeDialog] loadProducts failed: ${JSON.stringify(err)}`)
      promptAction.showToast({ message: '加载失败，请重试' })
    } finally {
      this.isLoading = false
    }
  }

  private getSelectedProduct(): Product | undefined {
    return this.products.find(p => p.id === this.selectedId)
  }

  private canSubscribe(): boolean {
    return this.selectedId !== -1 && this.agreedToTerms && !this.isProcessing
  }

  private updateButtonText(): void {
    const product = this.getSelectedProduct()
    this.buttonText = product ? `${product.displayPrice} 开通会员` : '开通会员'
  }

  private resetButtonState(): void {
    this.isProcessing = false
    this.updateButtonText()
  }

  /**
   * 开始订阅流程（对齐安卓端 startSubscription）
   */
  private async handleSubscribe(): Promise<void> {
    if (!this.agreedToTerms) {
      promptAction.showToast({ message: '请先阅读并同意服务协议' })
      return
    }

    const product = this.getSelectedProduct()
    if (!product) {
      promptAction.showToast({ message: '请选择订阅套餐' })
      return
    }

    // 检查登录
    const isLoggedIn = await sessionManager.isLoggedIn()
    if (!isLoggedIn) {
      promptAction.showToast({ message: '请先登录' })
      return
    }

    this.isProcessing = true
    this.buttonText = '正在创建订单...'

    try {
      const orderResult = await vipSubscribeService.createPaymentOrder(
        product.id, product.name, this.payMethod
      )

      if (!orderResult.orderId) {
        promptAction.showToast({ message: '创建订单失败' })
        this.resetButtonState()
        return
      }

      this.currentOrderId = orderResult.orderId
      console.info(`[VipUpgradeDialog] Order created: id=${orderResult.orderId}`)

      if (this.payMethod === PayMethod.ALIPAY) {
        await this.invokeAlipay(orderResult)
      } else {
        await this.invokeWechatPay(orderResult)
      }
    } catch (err) {
      const msg = err instanceof Error ? err.message : '创建订单失败'
      console.error(`[VipUpgradeDialog] handleSubscribe error: ${msg}`)
      promptAction.showToast({ message: msg })
      this.resetButtonState()
    }
  }

  /**
   * 调起支付宝（优先官方 SDK）
   */
  private async invokeAlipay(orderResult: CreateOrderResult): Promise<void> {
    const orderString = orderResult.orderString
    const h5Url = orderResult.h5Url

    if (!orderString && !h5Url) {
      promptAction.showToast({ message: '支付参数错误' })
      this.resetButtonState()
      return
    }

    this.buttonText = '正在调起支付宝...'
    const context = getContext(this) as common.UIAbilityContext
    console.info(`[VipUpgradeDialog] invokeAlipay: hasOrderString=${!!orderString}, hasH5Url=${!!h5Url}`)

    // 优先走官方 SDK，SDK 内部会处理唤端及未安装时的 H5 降级
    if (orderString) {
      console.info(`[VipUpgradeDialog] Invoking Alipay SDK, orderString length: ${orderString.length}`)
      const sdkResult = await alipayCashierService.pay(orderString, true)
      console.info(`[VipUpgradeDialog] Alipay SDK result: resultStatus=${sdkResult.resultStatus}, status=${sdkResult.status}`)

      if (sdkResult.status === 'succeeded' || sdkResult.status === 'pending') {
        this.startOrderPolling()
        return
      }

      if (sdkResult.status === 'cancelled') {
        promptAction.showToast({ message: '已取消支付' })
        this.resetButtonState()
        return
      }

      console.warn(`[VipUpgradeDialog] Alipay SDK pay failed: resultStatus=${sdkResult.resultStatus}, memo=${sdkResult.memo}`)
    }

    if (h5Url) {
      try {
        await context.openLink(h5Url)
        console.info('[VipUpgradeDialog] Alipay H5 opened')
        this.startOrderPolling()
        return
      } catch (err) {
        console.error(`[VipUpgradeDialog] alipay h5 failed: ${JSON.stringify(err)}`)
      }
    }

    promptAction.showToast({ message: '支付宝支付拉起失败，请稍后重试' })
    this.resetButtonState()
  }

  /**
   * 调起微信支付（通过官方微信 OpenSDK）
   */
  private async invokeWechatPay(orderResult: CreateOrderResult): Promise<void> {
    this.buttonText = '正在调起微信...'
    const hasWechatPayParams = !!(orderResult.appid && orderResult.partnerid && orderResult.prepayid && orderResult.noncestr &&
      orderResult.timestamp && orderResult.packageValue && orderResult.sign)
    console.info(`[VipUpgradeDialog] invokeWechatPay: hasWechatPayParams=${hasWechatPayParams}, hasH5Url=${!!orderResult.h5Url}`)

    if (hasWechatPayParams) {
      try {
        const context = getContext(this) as common.UIAbilityContext
        const payResult = await wechatPayService.pay(context, {
          appId: orderResult.appid || '',
          partnerId: orderResult.partnerid || '',
          prepayId: orderResult.prepayid || '',
          nonceStr: orderResult.noncestr || '',
          timeStamp: orderResult.timestamp || '',
          packageValue: orderResult.packageValue || '',
          sign: orderResult.sign || '',
          signType: orderResult.signType,
          extData: orderResult.extData
        })

        console.info(`[VipUpgradeDialog] WeChat SDK result: errCode=${payResult.errCode}, status=${payResult.status}, errStr=${payResult.errStr}`)

        if (payResult.status === 'succeeded') {
          this.startOrderPolling()
          return
        }

        if (payResult.status === 'cancelled') {
          promptAction.showToast({ message: '已取消支付' })
          this.resetButtonState()
          return
        }

        if (orderResult.h5Url) {
          this.params.closeAction()
          router.pushUrl({
            url: RouterPath.WEB_BROWSER,
            params: { url: orderResult.h5Url, title: '微信支付' }
          })
          console.warn('[VipUpgradeDialog] WeChat SDK failed, fallback to H5 page')
          return
        }

        promptAction.showToast({ message: payResult.errStr || '微信支付未完成，请重试' })
        this.resetButtonState()
        return
      } catch (err) {
        console.error(`[VipUpgradeDialog] invoke wechat sdk failed: ${JSON.stringify(err)}`)
      }
    }

    if (orderResult.h5Url) {
      try {
        this.params.closeAction()
        router.pushUrl({
          url: RouterPath.WEB_BROWSER,
          params: { url: orderResult.h5Url, title: '微信支付' }
        })
        return
      } catch (err) {
        console.warn(`[VipUpgradeDialog] wechat h5 failed: ${JSON.stringify(err)}`)
      }
    }

    promptAction.showToast({ message: '微信支付参数缺失，请尝试支付宝支付' })
    this.resetButtonState()
  }

  /**
   * 支付后开始轮询订单状态
   * 与安卓端 pollOrderStatus 逻辑一致，最多轮询10次、间隔2秒
   * 由于弹窗无 onPageShow 生命周期，在调起支付后延迟3秒开始轮询
   */
  private startOrderPolling(): void {
    this.buttonText = '正在确认支付结果...'

    const poll = async (attempt: number): Promise<void> => {
      if (attempt > 10) {
        // 超时：不乐观处理，提示用户稍后确认
        promptAction.showToast({ message: '支付结果确认中，请稍后查看会员状态' })
        this.resetButtonState()
        return
      }
      try {
        const status = await vipSubscribeService.getOrderStatus(this.currentOrderId)
        console.info(`[VipUpgradeDialog] poll #${attempt} state: ${status.orderState}`)

        if (status.orderState === 'succeeded') {
          if (status.user) {
            await sessionManager.updateVipStatus(status.user.vipLevel, status.user.vipExpireTime || '')
          }
          await this.onPaymentSuccess(status.user)
          return
        } else if (status.orderState === 'failed' || status.orderState === 'cancelled') {
          promptAction.showToast({ message: '支付未完成，请重试' })
          this.resetButtonState()
          return
        }
      } catch (err) {
        console.error(`[VipUpgradeDialog] poll error: ${JSON.stringify(err)}`)
      }
      // 继续轮询
      setTimeout(() => poll(attempt + 1), 2000)
    }

    // 延迟3秒开始（给用户完成支付的时间）
    setTimeout(() => poll(1), 3000)
  }

  /**
   * 支付成功处理（对齐安卓端 onPaymentSuccess）
   */
  private async onPaymentSuccess(paidVipInfo?: OrderUserVipInfo): Promise<void> {
    promptAction.showToast({ message: 'VIP开通成功' })
    await this.refreshUserVipStatus(paidVipInfo)
    this.params.onSuccess?.()
    this.params.closeAction()
  }

  /**
   * 刷新用户VIP状态（对齐安卓端 refreshUserVipStatus）
   */
  private async refreshUserVipStatus(paidVipInfo?: OrderUserVipInfo): Promise<void> {
    try {
      const userDetail = await userService.getUserDetail()
      const mergedUserDetail = await this.mergeUserDetailWithPaidVipInfo(userDetail, paidVipInfo)
      console.info(
        `[VipUpgradeDialog] User refreshed: vipLevel=${mergedUserDetail.vipLevel}, ` +
        `expire=${mergedUserDetail.vipExpireAt}`
      )
      await sessionManager.saveUserInfo(mergedUserDetail)
    } catch (err) {
      console.error(`[VipUpgradeDialog] refreshUserVipStatus failed: ${JSON.stringify(err)}`)
    }
  }

  private async mergeUserDetailWithPaidVipInfo(userDetail: UserInfo, paidVipInfo?: OrderUserVipInfo): Promise<UserInfo> {
    const cachedUserInfo = await sessionManager.getUserInfo()
    const cachedVipLevel = cachedUserInfo?.vipLevel || 0
    const cachedVipExpireAt = cachedUserInfo?.vipExpireAt || ''
    const paidVipLevel = paidVipInfo?.vipLevel || 0
    const paidVipExpireAt = paidVipInfo?.vipExpireTime || ''
    const mergedVipExpireAt = this.pickLaterVipExpireAt(
      userDetail.vipExpireAt,
      this.pickLaterVipExpireAt(cachedVipExpireAt, paidVipExpireAt)
    )
    const mergedVipLevel = Math.max(userDetail.vipLevel, cachedVipLevel, paidVipLevel)

    if (mergedVipLevel !== userDetail.vipLevel || mergedVipExpireAt !== userDetail.vipExpireAt) {
      console.info(
        `[VipUpgradeDialog] keep latest paid vip info: apiLevel=${userDetail.vipLevel}, ` +
        `apiExpire=${userDetail.vipExpireAt}, cachedLevel=${cachedVipLevel}, ` +
        `cachedExpire=${cachedVipExpireAt}, paidLevel=${paidVipLevel}, ` +
        `paidExpire=${paidVipExpireAt}, mergedLevel=${mergedVipLevel}, mergedExpire=${mergedVipExpireAt}`
      )
    }

    return {
      id: userDetail.id,
      phone: userDetail.phone,
      nickname: userDetail.nickname,
      avatar: userDetail.avatar,
      vipLevel: mergedVipLevel,
      vipExpireAt: mergedVipExpireAt,
      storageUsed: userDetail.storageUsed,
      storageTotal: userDetail.storageTotal,
      totalScanCount: userDetail.totalScanCount,
      favoriteCount: userDetail.favoriteCount,
      inviteCode: userDetail.inviteCode,
      createdAt: userDetail.createdAt
    }
  }

  private pickLaterVipExpireAt(firstExpireAt: string, secondExpireAt: string): string {
    const firstTimestamp = this.parseComparableTime(firstExpireAt)
    const secondTimestamp = this.parseComparableTime(secondExpireAt)
    return secondTimestamp > firstTimestamp ? secondExpireAt : firstExpireAt
  }

  private parseComparableTime(rawDate: string): number {
    if (!rawDate) {
      return 0
    }

    const directTimestamp = Date.parse(rawDate)
    if (!isNaN(directTimestamp)) {
      return directTimestamp
    }

    const normalized = rawDate.includes(' ') ? rawDate.replace(' ', 'T') : rawDate
    const fallbackTimestamp = Date.parse(normalized)
    if (!isNaN(fallbackTimestamp)) {
      return fallbackTimestamp
    }

    return 0
  }
}

/**
 * Builder wrapper
 */
@Builder
function VipUpgradeDialogBuilder(params: VipUpgradeParams) {
  VipUpgradeContent({ params: params })
}

/**
 * VIP 升级弹窗工具类
 * 使用方式：VipUpgradeDialog.show()
 */
export class VipUpgradeDialog {
  private static currentContent: ComponentContent<VipUpgradeParams> | null = null
  private static currentUIContext: UIContext | null = null

  /**
   * 显示 VIP 升级底部弹窗
   * @param onSuccess 支付成功回调
   */
  static show(onSuccess?: () => void): void {
    try {
      const uiContext = VipUpgradeDialog.getUIContext()
      if (!uiContext) {
        console.error('[VipUpgradeDialog] No UIContext, fallback to navigation')
        router.pushUrl({ url: RouterPath.MEMBER_CENTER })
        return
      }

      const params = new VipUpgradeParams()
      params.closeAction = () => VipUpgradeDialog.close()
      params.onSuccess = onSuccess

      const contentNode = new ComponentContent(uiContext, wrapBuilder(VipUpgradeDialogBuilder), params)
      VipUpgradeDialog.currentContent = contentNode
      VipUpgradeDialog.currentUIContext = uiContext

      uiContext.getPromptAction().openCustomDialog(contentNode, {
        alignment: DialogAlignment.Bottom,
        autoCancel: true,
        maskColor: '#66000000'
      }).catch((err: Error) => {
        console.error(`[VipUpgradeDialog] openCustomDialog failed: ${err.message}`)
        router.pushUrl({ url: RouterPath.MEMBER_CENTER })
      })
    } catch (err) {
      console.error(`[VipUpgradeDialog] show error: ${JSON.stringify(err)}`)
      router.pushUrl({ url: RouterPath.MEMBER_CENTER })
    }
  }

  static close(): void {
    try {
      if (VipUpgradeDialog.currentContent && VipUpgradeDialog.currentUIContext) {
        VipUpgradeDialog.currentUIContext.getPromptAction()
          .closeCustomDialog(VipUpgradeDialog.currentContent)
        VipUpgradeDialog.currentContent = null
        VipUpgradeDialog.currentUIContext = null
      }
    } catch (err) {
      console.error(`[VipUpgradeDialog] close error: ${JSON.stringify(err)}`)
    }
  }

  private static getUIContext(): UIContext | null {
    try {
      return AppStorage.get<UIContext>('uiContext') || null
    } catch (err) {
      return null
    }
  }
}

/**
 * VIP 服务协议弹窗（对齐安卓端 VipAgreementBottomSheetDialog）
 * 在 VipUpgradeDialog 之上显示协议内容
 */
class VipAgreementParams {
  closeAction: () => void = () => {}
}

@Component
struct VipAgreementContent {
  params: VipAgreementParams = new VipAgreementParams()
  @State isLoading: boolean = true

  build() {
    Column() {
      // 标题栏
      Row() {
        Blank()

        // 对齐安卓端 bg_agreement_title_border.xml: 红色边框 #E53935, 20dp 圆角
        Text('扫描兔服务协议')
          .fontSize(16)
          .fontColor('#333333')
          .padding({ left: 20, right: 20, top: 8, bottom: 8 })
          .border({ width: 1, color: '#E53935', radius: 20 })

        Blank()

        Text('取消')
          .fontSize(16)
          .fontColor('#333333')
          .padding(8)
          .onClick(() => this.params.closeAction())
      }
      .width('100%')
      .padding({ left: 16, right: 16, top: 40, bottom: 16 })

      Divider().color('#EEEEEE')

      // 加载提示
      if (this.isLoading) {
        LoadingProgress()
          .width(40)
          .height(40)
          .margin({ top: 100 })
      }

      // WebView 加载协议
      Web({ src: APP_LINKS.PAYMENT_AGREEMENT_URL, controller: new webview.WebviewController() })
        .width('100%')
        .layoutWeight(1)
        .javaScriptAccess(true)
        .domStorageAccess(true)
        .onPageEnd(() => {
          this.isLoading = false
        })
    }
    .width('100%')
    .height('85%')
    .backgroundColor(Color.White)
    .borderRadius({ topLeft: 20, topRight: 20 })
    .clip(true)
  }
}

@Builder
function VipAgreementDialogBuilder(params: VipAgreementParams) {
  VipAgreementContent({ params: params })
}

/**
 * VIP 服务协议弹窗工具类
 */
export class VipAgreementDialog {
  private static currentContent: ComponentContent<VipAgreementParams> | null = null
  private static currentUIContext: UIContext | null = null

  static show(): void {
    try {
      const uiContext = VipAgreementDialog.getUIContext()
      if (!uiContext) {
        // 降级：跳转到 WebBrowserPage
        router.pushUrl({
          url: RouterPath.WEB_BROWSER,
          params: { url: APP_LINKS.PAYMENT_AGREEMENT_URL, title: '付款服务协议' }
        })
        return
      }

      const params = new VipAgreementParams()
      params.closeAction = () => VipAgreementDialog.close()

      const contentNode = new ComponentContent(uiContext, wrapBuilder(VipAgreementDialogBuilder), params)
      VipAgreementDialog.currentContent = contentNode
      VipAgreementDialog.currentUIContext = uiContext

      uiContext.getPromptAction().openCustomDialog(contentNode, {
        alignment: DialogAlignment.Bottom,
        autoCancel: true,
        maskColor: '#66000000'
      }).catch((err: Error) => {
        console.error(`[VipAgreementDialog] openCustomDialog failed: ${err.message}`)
        router.pushUrl({
          url: RouterPath.WEB_BROWSER,
          params: { url: APP_LINKS.PAYMENT_AGREEMENT_URL, title: '付款服务协议' }
        })
      })
    } catch (err) {
      console.error(`[VipAgreementDialog] show error: ${JSON.stringify(err)}`)
    }
  }

  static close(): void {
    try {
      if (VipAgreementDialog.currentContent && VipAgreementDialog.currentUIContext) {
        VipAgreementDialog.currentUIContext.getPromptAction()
          .closeCustomDialog(VipAgreementDialog.currentContent)
        VipAgreementDialog.currentContent = null
        VipAgreementDialog.currentUIContext = null
      }
    } catch (err) {
      console.error(`[VipAgreementDialog] close error: ${JSON.stringify(err)}`)
    }
  }

  private static getUIContext(): UIContext | null {
    try {
      return AppStorage.get<UIContext>('uiContext') || null
    } catch (err) {
      return null
    }
  }
}
