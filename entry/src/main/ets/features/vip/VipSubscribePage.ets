/**
 * VIP订阅页面
 * 高度同步 ktt-android VipSubscribeActivity
 * 支持支付宝 SDK 和微信支付
 */
import { router } from '@kit.ArkUI'
import { promptAction } from '@kit.ArkUI'
import { common } from '@kit.AbilityKit'
import { vipSubscribeService, Product, PayMethod, CreateOrderResult, OrderUserVipInfo } from './VipSubscribeService'
import { alipayCashierService } from '../../services/AlipayCashierService'
import { wechatPayService } from '../../services/WechatPayService'
import { sessionManager, UserInfo } from '../../services/SessionManager'
import { userService } from '../../services/UserService'
import { APP_LINKS } from '../../common/Constants'
import { RouterPath } from '../../common/router/RouterPath'
import { LoginSheetController, LoginBottomSheet } from '../auth/LoginBottomSheet'

/**
 * 权益对比项
 */
interface BenefitComparison {
  name: string
  vipSupport: boolean
  commonSupport: boolean
}

enum VipBadgeDisplayMode {
  SHOW_ALL = 'show_all',
  HIDE_ALL = 'hide_all'
}

class VipBadgeDisplayConfig {
  static currentMode: VipBadgeDisplayMode = VipBadgeDisplayMode.HIDE_ALL

  static shouldShow(displayBadge: string | undefined): boolean {
    if (!displayBadge || displayBadge.length === 0) {
      return false
    }
    return VipBadgeDisplayConfig.currentMode === VipBadgeDisplayMode.SHOW_ALL
  }
}

@Entry
@Component
struct VipSubscribePage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  // 产品列表
  @State products: Product[] = []
  @State selectedId: number = -1

  // 支付方式
  @State payMethod: PayMethod = PayMethod.ALIPAY

  // 状态
  @State isLoading: boolean = true
  @State isProcessing: boolean = false
  @State agreedToTerms: boolean = true // 对齐安卓端：默认勾选
  @State buttonText: string = '开通会员'

  // 支付流程跟踪
  private currentOrderId: number = 0
  private waitingForPayResult: boolean = false
  private loginSheet: LoginSheetController = new LoginSheetController()
  private loginDialog: CustomDialogController = new CustomDialogController({
    builder: LoginBottomSheet({
      closeSheet: () => { this.loginDialog.close() },
      onSuccess: (userInfo) => {
        this.loginSheet.currentOptions.onSuccess?.(userInfo)
        this.loginDialog.close()
      },
      onDismiss: () => {
        this.loginSheet.currentOptions.onCancel?.()
      }
    }),
    alignment: DialogAlignment.Bottom,
    customStyle: true,
    autoCancel: true,
    maskColor: '#66000000'
  })

  // 权益对比列表 (对应安卓 activity_vip_subscribe.xml)
  private comparisons: BenefitComparison[] = [
    { name: '证件扫描', vipSupport: true, commonSupport: false },
    { name: '证件照', vipSupport: true, commonSupport: false },
    { name: '拍图转Excel', vipSupport: true, commonSupport: false },
    { name: 'PDF转Word', vipSupport: true, commonSupport: false },
    { name: '提取文字', vipSupport: true, commonSupport: false },
    { name: '图片编辑', vipSupport: true, commonSupport: false },
    { name: '扫描文件', vipSupport: true, commonSupport: false }
  ]

  aboutToAppear(): void {
    this.loginSheet.bindDialogOpener(() => { this.loginDialog.open() })
    this.loadProducts()
  }

  /**
   * 页面显示时触发（从支付应用返回后）
   * 对齐安卓端 onResume -> 检查支付结果
   */
  onPageShow(): void {
    if (this.waitingForPayResult && this.currentOrderId > 0) {
      console.info(`[VipSubscribe] Returned from payment, polling order ${this.currentOrderId}`)
      this.waitingForPayResult = false
      this.queryOrderAndFinish()
    }
  }

  build() {
    Column() {
      // 1. 顶部标题栏 (56dp)
      this.TitleBar()

      // 2. 可滚动内容区域
      Scroll() {
        Column() {
          // 套餐选择 (横向滚动)
          this.ProductsList()

          // 权益对比表格
          this.ComparisonTable()

          // 支付方式选择
          this.PaymentMethods()
        }
        .width('100%')
        .padding({ bottom: 20 })
      }
      .layoutWeight(1)
      .scrollBar(BarState.Off)
      .edgeEffect(EdgeEffect.Spring)

      // 3. 底部固定按钮区
      this.BottomActionArea()
    }
    .width('100%')
    .height('100%')
    .padding({ top: this.topSafeHeight })
    .backgroundColor('#FFF5E6')
  }

  // --- UI 组件 ---

  @Builder
  TitleBar() {
    Row() {
      Image($r('app.media.ic_back'))
        .width(24)
        .height(24)
        .onClick(() => router.back())

      Text('扫描兔')
        .fontSize(18)
        .fontWeight(FontWeight.Bold)
        .fontColor('#000000')
        .layoutWeight(1)
        .textAlign(TextAlign.Center)
        .margin({ right: 24 })

      Text('购买记录')
        .fontSize(14)
        .fontColor('#666666')
        .onClick(() => {
          router.pushUrl({ url: RouterPath.ORDER_HISTORY })
        })
    }
    .width('100%')
    .height(56)
    .padding({ left: 16, right: 16 })
    .backgroundColor(Color.Transparent)
  }

  @Builder
  ProductsList() {
    if (this.isLoading) {
      Row() {
        LoadingProgress().width(40).height(40).color('#D60000')
      }.width('100%').height(150).justifyContent(FlexAlign.Center)
    } else {
      Column() {
        List({ space: 10 }) {
          ForEach(this.products, (item: Product, index: number) => {
            ListItem() {
              this.ProductCard(item)
            }
          })
        }
        .listDirection(Axis.Horizontal)
        .width('100%')
        .height(146)
        .padding({ left: 16, right: 16 })
        .edgeEffect(EdgeEffect.Spring)
        .scrollBar(BarState.Off)
      }
      .width('100%')
      .margin({ top: 16, bottom: 8 })
    }
  }

  @Builder
  ProductCard(item: Product) {
    Stack({ alignContent: Alignment.TopStart }) {
      Column() {
        Text(item.name)
          .fontSize(14)
          .fontColor('#5D4037')
          .margin({ top: 32 })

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
      .backgroundColor(this.selectedId === item.id ? Color.Transparent : Color.White)
      .backgroundImage(this.selectedId === item.id ? $r('app.media.first_bg') : '')
      .backgroundImageSize(ImageSize.FILL)
      .borderRadius(16)
      .border({
        width: this.selectedId === item.id ? 2 : 1,
        color: this.selectedId === item.id ? '#D60000' : '#D4A574'
      })
      .clip(true)

      if (VipBadgeDisplayConfig.shouldShow(item.displayBadge)) {
        Text(item.displayBadge ? item.displayBadge : '')
          .height(26)
          .padding({ left: 8, right: 8 })
          .fontSize(11)
          .fontWeight(FontWeight.Bold)
          .fontColor(Color.White)
          .textAlign(TextAlign.Center)
          .backgroundColor('#FF4D4F')
          .borderRadius({ topLeft: 16, bottomRight: 16 })
      }
    }
    .onClick(() => {
      this.selectedId = item.id
      this.updateButtonText()
    })
  }

  @Builder
  ComparisonTable() {
    Column() {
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
        .backgroundColor('#FFF3E0')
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

      ForEach(this.comparisons, (item: BenefitComparison) => {
        Row() {
          Text(item.name)
            .fontSize(14)
            .fontColor('#333333')
            .layoutWeight(1)

          Column() {
            Image(item.vipSupport ? $r('app.media.ic_check') : $r('app.media.ic_close'))
              .width(20)
              .height(20)
          }
          .layoutWeight(1)
          .height('100%')
          .justifyContent(FlexAlign.Center)
          .backgroundColor('#FFF3E0')

          Column() {
            Image(item.commonSupport ? $r('app.media.ic_check') : $r('app.media.ic_close'))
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
      Image(icon)
        .width(28)
        .height(28)

      Text(title)
        .fontSize(16)
        .fontColor('#333333')
        .margin({ left: 12 })
        .layoutWeight(1)

      Radio({ value: method.toString(), group: 'payGroup' })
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
      Button({ type: ButtonType.Normal }) {
        Text(this.buttonText)
          .fontSize(18)
          .fontWeight(FontWeight.Bold)
          .fontColor(Color.White)
      }
      .width(287)
      .height(46)
      .backgroundColor('#D60000')
      .borderRadius(23)
      .opacity(this.canSubscribe() ? 1 : 0.5)
      .enabled(this.canSubscribe())
      .onClick(() => this.handleSubscribe())
      .shadow({ radius: 8, color: '#40D60000', offsetY: 4 })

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
              router.pushUrl({
                url: RouterPath.WEB_BROWSER,
                params: { url: APP_LINKS.PAYMENT_AGREEMENT_URL, title: '付款服务协议' }
              })
            })
        }
        .fontSize(12)
        .margin({ left: 4 })
      }
      .margin({ top: 12 })
    }
    .width('100%')
    .padding({ top: 12, bottom: 24 })
    .backgroundColor('#FFF5E6')
    .expandSafeArea([SafeAreaType.SYSTEM], [SafeAreaEdge.BOTTOM])
  }

  // --- 逻辑处理 ---

  private async loadProducts() {
    this.isLoading = true
    try {
      this.products = await vipSubscribeService.getPaywallConfig()
      for (let index = 0; index < this.products.length; index++) {
        const product = this.products[index]
        console.info(
          `[VipSubscribePage] card index=${index}, id=${product.id}, name=${product.name}, ` +
          `displayBadge=${product.displayBadge}, badgeVisible=${VipBadgeDisplayConfig.shouldShow(product.displayBadge)}`
        )
      }
      if (this.products.length > 0) {
        this.selectedId = this.products[0].id
        this.updateButtonText()
      }
    } catch (err) {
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

  /**
   * 重置按钮状态（对齐安卓端 resetButtonState）
   */
  private resetButtonState(): void {
    this.isProcessing = false
    this.updateButtonText()
  }

  /**
   * 开始订阅支付流程（对齐安卓端 startSubscription）
   */
  private async handleSubscribe() {
    if (!this.agreedToTerms) {
      promptAction.showToast({ message: '请先阅读并同意服务协议' })
      return
    }

    const product = this.getSelectedProduct()
    if (!product) {
      promptAction.showToast({ message: '请选择订阅套餐' })
      return
    }

    // 检查登录状态：未登录弹出登录弹窗，登录成功后自动继续购买
    const isLoggedIn = await sessionManager.isLoggedIn()
    if (!isLoggedIn) {
      this.loginSheet.show({
        onSuccess: () => {
          this.handleSubscribe()
        }
      })
      return
    }

    this.isProcessing = true
    this.buttonText = '正在创建订单...'

    try {
      // 1. 创建订单
      const orderResult = await vipSubscribeService.createPaymentOrder(
        product.id, product.name, this.payMethod
      )

      if (!orderResult.orderId) {
        promptAction.showToast({ message: '创建订单失败' })
        this.resetButtonState()
        return
      }

      this.currentOrderId = orderResult.orderId
      console.info(`[VipSubscribe] Order created: id=${orderResult.orderId}`)

      // 2. 根据支付方式调起支付
      if (this.payMethod === PayMethod.ALIPAY) {
        await this.invokeAlipay(orderResult)
      } else {
        await this.invokeWechatPay(orderResult)
      }
    } catch (err) {
      const errorMsg = err instanceof Error ? err.message : '创建订单失败'
      console.error(`[VipSubscribe] handleSubscribe error: ${errorMsg}`)
      promptAction.showToast({ message: errorMsg })
      this.resetButtonState()
    }
  }

  /**
   * 调起支付宝支付（优先官方 SDK）
   */
  private async invokeAlipay(orderResult: CreateOrderResult): Promise<void> {
    const orderString = orderResult.orderString
    const h5Url = orderResult.h5Url

    if (!orderString && !h5Url) {
      console.error('[VipSubscribe] Alipay orderString and h5Url are both null')
      promptAction.showToast({ message: '支付参数错误' })
      this.resetButtonState()
      return
    }

    this.buttonText = '正在调起支付宝...'
    console.info(`[VipSubscribe] invokeAlipay: hasOrderString=${!!orderString}, hasH5Url=${!!h5Url}`)

    // 优先走官方 SDK，SDK 会自行处理已安装支付宝唤端和未安装时的 H5 降级
    if (orderString) {
      console.info(`[VipSubscribe] Invoking Alipay SDK, orderString length: ${orderString.length}`)
      const sdkResult = await alipayCashierService.pay(orderString, true)
      console.info(`[VipSubscribe] Alipay SDK result: resultStatus=${sdkResult.resultStatus}, status=${sdkResult.status}`)

      if (sdkResult.status === 'succeeded' || sdkResult.status === 'pending') {
        await this.queryOrderAndFinish()
        return
      }

      if (sdkResult.status === 'cancelled') {
        promptAction.showToast({ message: '已取消支付' })
        this.resetButtonState()
        return
      }

      console.warn(`[VipSubscribe] Alipay SDK pay failed: resultStatus=${sdkResult.resultStatus}, memo=${sdkResult.memo}`)
    }

    if (h5Url) {
      try {
        const context = getContext(this) as common.UIAbilityContext
        this.waitingForPayResult = true
        await context.openLink(h5Url)
        console.info('[VipSubscribe] Alipay H5 opened')
        return
      } catch (err) {
        console.error(`[VipSubscribe] openLink alipay h5 failed: ${JSON.stringify(err)}`)
        this.waitingForPayResult = false
      }
    }

    promptAction.showToast({ message: '支付宝支付拉起失败，请稍后重试' })
    this.resetButtonState()
  }

  /**
   * 调起微信支付（通过官方微信 OpenSDK）
   */
  private async invokeWechatPay(orderResult: CreateOrderResult): Promise<void> {
    const hasWechatPayParams = !!(orderResult.appid && orderResult.partnerid && orderResult.prepayid && orderResult.noncestr &&
      orderResult.timestamp && orderResult.packageValue && orderResult.sign)
    console.info(`[VipSubscribe] invokeWechatPay: hasWechatPayParams=${hasWechatPayParams}, hasH5Url=${!!orderResult.h5Url}`)

    if (hasWechatPayParams) {
      this.buttonText = '正在调起微信...'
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

        console.info(`[VipSubscribe] WeChat SDK result: errCode=${payResult.errCode}, status=${payResult.status}, errStr=${payResult.errStr}`)

        if (payResult.status === 'succeeded') {
          await this.queryOrderAndFinish()
          return
        }

        if (payResult.status === 'cancelled') {
          promptAction.showToast({ message: '已取消支付' })
          this.resetButtonState()
          return
        }

        if (orderResult.h5Url) {
          this.waitingForPayResult = true
          router.pushUrl({
            url: RouterPath.WEB_BROWSER,
            params: { url: orderResult.h5Url, title: '微信支付' }
          })
          console.warn('[VipSubscribe] WeChat SDK failed, fallback to H5 page')
          return
        }

        promptAction.showToast({ message: payResult.errStr || '微信支付未完成，请重试' })
        this.resetButtonState()
        return
      } catch (err) {
        console.error(`[VipSubscribe] invoke wechat sdk failed: ${JSON.stringify(err)}`)
      }
    }

    if (orderResult.h5Url) {
      this.buttonText = '正在调起微信...'
      try {
        this.waitingForPayResult = true
        router.pushUrl({
          url: RouterPath.WEB_BROWSER,
          params: { url: orderResult.h5Url, title: '微信支付' }
        })
        console.info('[VipSubscribe] WeChat H5 opened in WebView')
        return
      } catch (err) {
        console.error(`[VipSubscribe] open wechat h5 failed: ${JSON.stringify(err)}`)
        this.waitingForPayResult = false
      }
    }

    console.error('[VipSubscribe] No valid wechat pay params')
    promptAction.showToast({ message: '微信支付参数缺失，请尝试支付宝支付' })
    this.resetButtonState()
  }

  /**
   * 查询订单状态并完成（对齐安卓端 queryOrderAndFinish）
   * 从支付应用返回后调用
   */
  private async queryOrderAndFinish(): Promise<void> {
    this.isProcessing = true
    this.buttonText = '正在确认支付结果...'

    try {
      const status = await vipSubscribeService.pollOrderUntilDone(this.currentOrderId)
      console.info(`[VipSubscribe] Final order state: ${status.orderState}`)

      if (status.orderState === 'succeeded') {
        // 如果订单响应包含 VIP 信息，立即更新
        if (status.user) {
          console.info(`[VipSubscribe] Updating VIP: level=${status.user.vipLevel}, expire=${status.user.vipExpireTime}`)
          await sessionManager.updateVipStatus(
            status.user.vipLevel,
            status.user.vipExpireTime || ''
          )
        }
        await this.onPaymentSuccess(status.user)
      } else if (status.orderState === 'failed' || status.orderState === 'cancelled') {
        promptAction.showToast({ message: '支付未完成，请重试' })
        this.resetButtonState()
      } else {
        // in_progress 或超时：提示用户稍后确认，不直接认为成功
        promptAction.showToast({ message: '支付结果确认中，请稍后查看会员状态' })
        this.resetButtonState()
      }
    } catch (err) {
      console.error(`[VipSubscribe] queryOrderAndFinish error: ${JSON.stringify(err)}`)
      promptAction.showToast({ message: '支付结果查询失败，如已支付请稍后刷新' })
      this.resetButtonState()
    }
  }

  /**
   * 支付成功处理（对齐安卓端 onPaymentSuccess）
   */
  private async onPaymentSuccess(paidVipInfo?: OrderUserVipInfo): Promise<void> {
    promptAction.showToast({ message: 'VIP开通成功' })
    // 刷新用户 VIP 状态
    await this.refreshUserVipStatus(paidVipInfo)
    // 返回上一页
    router.back()
  }

  /**
   * 刷新用户 VIP 状态（对齐安卓端 refreshUserVipStatus）
   */
  private async refreshUserVipStatus(paidVipInfo?: OrderUserVipInfo): Promise<void> {
    try {
      const userDetail = await userService.getUserDetail()
      const mergedUserDetail = await this.mergeUserDetailWithPaidVipInfo(userDetail, paidVipInfo)
      console.info(
        `[VipSubscribe] User refreshed: vipLevel=${mergedUserDetail.vipLevel}, ` +
        `expire=${mergedUserDetail.vipExpireAt}`
      )
      await sessionManager.saveUserInfo(mergedUserDetail)
    } catch (err) {
      console.error(`[VipSubscribe] refreshUserVipStatus failed: ${JSON.stringify(err)}`)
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
        `[VipSubscribe] keep latest paid vip info: apiLevel=${userDetail.vipLevel}, apiExpire=${userDetail.vipExpireAt}, ` +
        `cachedLevel=${cachedVipLevel}, cachedExpire=${cachedVipExpireAt}, ` +
        `paidLevel=${paidVipLevel}, paidExpire=${paidVipExpireAt}, ` +
        `mergedLevel=${mergedVipLevel}, mergedExpire=${mergedVipExpireAt}`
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
