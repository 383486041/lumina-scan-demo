import router from '@ohos.router'
import { http } from '@kit.NetworkKit'
import { fileIo, fileUri } from '@kit.CoreFileKit'
import { sessionManager, UserInfo } from '../../services/SessionManager'
import { ossService } from '../../services/OssService'
import { userService } from '../../services/UserService'
import { vipSubscribeService, OrderInfo } from './VipSubscribeService'
import { httpClient } from '../../common/http/HttpClient'
import { ToastUtil } from '../../common/components/ToastUtil'
import { VipUpgradeDialog } from '../../common/components/VipUpgradeDialog'
import { RouterPath } from '../../common/router/RouterPath'

interface RightItemData {
  icon: Resource
  title: string
  quota: string
}

@Entry
@Component
export struct MemberCenterPage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @State nickname: string = '用户'
  @State avatarUrl: string = ''
  @State expireText: string = '开通会员尊享更多权益'
  @State isVip: boolean = false
  @State isAgreementChecked: boolean = true
  @State rightItems: RightItemData[] = [
    { icon: $r('app.media.ic_vip_right_format'), title: '文档扫描', quota: '会员专享' },
    { icon: $r('app.media.ic_vip_right_idcard'), title: '高清证件照', quota: '会员专享' },
    { icon: $r('app.media.ic_vip_right_scan'), title: '文档导出', quota: '会员专享' },
    { icon: $r('app.media.ic_vip_right_cloud'), title: '高清导出', quota: '支持' },
    { icon: $r('app.media.ic_vip_right_export'), title: '去水印导出', quota: '支持' },
    { icon: $r('app.media.ic_vip_right_hd'), title: 'OCR文字识别', quota: '会员专享' },
    { icon: $r('app.media.ic_vip_right_watermark'), title: '格式转换', quota: '会员专享' },
    { icon: $r('app.media.ic_vip_right_ocr'), title: '云储存空间', quota: '100GB' },
    { icon: $r('app.media.ic_vip_right_sync'), title: '多设备同步', quota: '支持' },
  ]

  private isRefreshingPage: boolean = false

  aboutToAppear(): void {
    this.refreshPageState()
  }

  onPageShow(): void {
    this.refreshPageState()
  }

  private async refreshPageState(): Promise<void> {
    if (this.isRefreshingPage) {
      return
    }

    this.isRefreshingPage = true
    try {
      await this.loadUserInfo()
      await this.loadRights()
    } finally {
      this.isRefreshingPage = false
    }
  }

  private async loadUserInfo(): Promise<void> {
    let userInfo = await sessionManager.getUserInfo()
    if (userInfo) {
      this.applyUserInfo(userInfo)
    }

    try {
      const latestUserInfo = await userService.getUserDetail()
      const orderExpireAt = await this.resolveLatestOrderExpireAt()
      const preferredExpireAt = this.pickLaterVipExpireAt(
        latestUserInfo.vipExpireAt,
        this.pickLaterVipExpireAt(orderExpireAt, userInfo?.vipExpireAt || '')
      )
      if (preferredExpireAt) {
        latestUserInfo.vipExpireAt = preferredExpireAt
      }
      if (this.shouldKeepCachedVipLevel(userInfo, latestUserInfo)) {
        latestUserInfo.vipLevel = userInfo ? userInfo.vipLevel : latestUserInfo.vipLevel
      }
      await sessionManager.saveUserInfo(latestUserInfo)
      userInfo = latestUserInfo
    } catch (err) {
      console.error(`[MemberCenter] loadUserInfo failed: ${JSON.stringify(err)}`)
    }

    if (userInfo) {
      this.applyUserInfo(userInfo)
      return
    }

    this.nickname = '用户'
    this.avatarUrl = ''
    this.isVip = false
    this.expireText = '开通会员尊享更多权益'
  }

  private applyUserInfo(userInfo: UserInfo): void {
    this.nickname = userInfo.nickname || '用户'
    this.isVip = userInfo.vipLevel > 0
    this.expireText = this.isVip
      ? sessionManager.formatVipExpireDate(userInfo.vipExpireAt)
      : '开通会员尊享更多权益'

    if (userInfo.avatar) {
      this.resolveAvatar(userInfo.avatar)
    } else {
      this.avatarUrl = ''
    }
  }

  private async resolveLatestOrderExpireAt(): Promise<string> {
    try {
      const orderResponse = await vipSubscribeService.getOrderList(1, 20)
      let latestExpireAt = ''
      let latestTimestamp = 0

      for (let i = 0; i < orderResponse.list.length; i++) {
        const order = orderResponse.list[i]
        if (!this.isEffectiveVipOrder(order) || !order.periodEndAt) {
          continue
        }

        const timestamp = this.parseComparableTime(order.periodEndAt)
        if (timestamp > latestTimestamp) {
          latestTimestamp = timestamp
          latestExpireAt = order.periodEndAt
        }
      }

      return latestExpireAt
    } catch (err) {
      console.error(`[MemberCenter] resolveLatestOrderExpireAt failed: ${JSON.stringify(err)}`)
      return ''
    }
  }

  private isEffectiveVipOrder(order: OrderInfo): boolean {
    return (order.orderState === 'succeeded' || order.orderState === 'renewed') && !!order.periodEndAt
  }

  private shouldKeepCachedVipLevel(cachedUserInfo?: UserInfo | null, latestUserInfo?: UserInfo | null): boolean {
    if (!cachedUserInfo || !latestUserInfo) {
      return false
    }

    if (cachedUserInfo.vipLevel <= latestUserInfo.vipLevel) {
      return false
    }

    return this.isFutureVipExpireAt(cachedUserInfo.vipExpireAt)
  }

  private pickLaterVipExpireAt(firstExpireAt: string, secondExpireAt: string): string {
    const firstTimestamp = this.parseComparableTime(firstExpireAt)
    const secondTimestamp = this.parseComparableTime(secondExpireAt)
    return secondTimestamp > firstTimestamp ? secondExpireAt : firstExpireAt
  }

  private isFutureVipExpireAt(rawDate: string): boolean {
    const timestamp = this.parseComparableTime(rawDate)
    return timestamp > Date.now()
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

  private async resolveAvatar(avatar: string): Promise<void> {
    try {
      const signedUrl = await ossService.getAccessibleUrl(avatar)
      if (signedUrl.includes('?')) {
        const httpRequest = http.createHttp()
        try {
          const response = await httpRequest.request(signedUrl, {
            method: http.RequestMethod.GET,
            expectDataType: http.HttpDataType.ARRAY_BUFFER,
            connectTimeout: 10000,
            readTimeout: 15000
          })
          if (response.responseCode === 200 && response.result) {
            const context = getContext(this)
            const filePath = `${context.cacheDir}/member_avatar_cache.jpg`
            const file = fileIo.openSync(
              filePath,
              fileIo.OpenMode.CREATE | fileIo.OpenMode.WRITE_ONLY | fileIo.OpenMode.TRUNC
            )
            fileIo.writeSync(file.fd, response.result as ArrayBuffer)
            fileIo.closeSync(file)
            this.avatarUrl = fileUri.getUriFromPath(filePath)
          }
        } finally {
          httpRequest.destroy()
        }
      } else {
        this.avatarUrl = signedUrl
      }
    } catch (err) {
      console.error(`[MemberCenter] resolveAvatar failed: ${JSON.stringify(err)}`)
    }
  }

  private showVipUpgradeDialog(): void {
    VipUpgradeDialog.show(() => {
      this.refreshPageState()
    })
  }

  private goToSubscribe(): void {
    if (!this.isAgreementChecked) {
      ToastUtil.showShort('请先阅读并同意《服务协议》')
      return
    }
    this.showVipUpgradeDialog()
  }

  private async loadRights(): Promise<void> {
    if (!this.isVip) {
      this.loadNormalRights()
      return
    }

    try {
      const response = await httpClient.get<Object>('/user/feature-quotas')
      const data = response.data as Record<string, Object>
      if (!data) {
        this.loadNormalRights()
        return
      }
      await this.loadVipQuotas(data)
    } catch (err) {
      console.error(`[MemberCenter] loadRights failed: ${JSON.stringify(err)}`)
      this.loadNormalRights()
    }
  }

  private loadNormalRights(): void {
    this.rightItems = [
      { icon: $r('app.media.ic_vip_right_format'), title: '文档扫描', quota: '会员专享' },
      { icon: $r('app.media.ic_vip_right_idcard'), title: '高清证件照', quota: '会员专享' },
      { icon: $r('app.media.ic_vip_right_scan'), title: '文档导出', quota: '会员专享' },
      { icon: $r('app.media.ic_vip_right_cloud'), title: '高清导出', quota: '支持' },
      { icon: $r('app.media.ic_vip_right_export'), title: '去水印导出', quota: '支持' },
      { icon: $r('app.media.ic_vip_right_hd'), title: 'OCR文字识别', quota: '会员专享' },
      { icon: $r('app.media.ic_vip_right_watermark'), title: '格式转换', quota: '会员专享' },
      { icon: $r('app.media.ic_vip_right_ocr'), title: '云储存空间', quota: '100GB' },
      { icon: $r('app.media.ic_vip_right_sync'), title: '多设备同步', quota: '支持' },
    ]
  }

  private async loadVipQuotas(data: Record<string, Object>): Promise<void> {
    const docScan = this.displayRemaining(data['document_scan'] as Record<string, Object>)
    const idPhotoHd = this.displayRemaining(data['id_photo_hd'] as Record<string, Object>)
    const exportQuota = this.displayRemaining(data['document_scan'] as Record<string, Object>)
    const ocr = this.displayRemaining(data['text_extract'] as Record<string, Object>)
    const format = this.displayRemaining(data['format_convert'] as Record<string, Object>)

    const watermarkQuota = data['watermark_remove'] as Record<string, Object>
    const watermarkSupport = watermarkQuota &&
      (watermarkQuota['unlimited'] === true || watermarkQuota['allowed'] === true)
      ? '支持'
      : '不支持'

    let cloud = '100GB'
    const userInfo = await sessionManager.getUserInfo()
    if (userInfo && userInfo.storageTotal > 0) {
      const gb = userInfo.storageTotal / (1024 * 1024 * 1024)
      cloud = gb >= 1 ? `${Math.floor(gb)}GB` : `${Math.floor(gb * 1024)}MB`
    }

    this.rightItems = [
      { icon: $r('app.media.ic_vip_right_format'), title: '文档扫描', quota: docScan },
      { icon: $r('app.media.ic_vip_right_idcard'), title: '高清证件照', quota: idPhotoHd },
      { icon: $r('app.media.ic_vip_right_scan'), title: '文档导出', quota: exportQuota },
      { icon: $r('app.media.ic_vip_right_cloud'), title: '高清导出', quota: '支持' },
      { icon: $r('app.media.ic_vip_right_export'), title: '去水印导出', quota: watermarkSupport },
      { icon: $r('app.media.ic_vip_right_hd'), title: 'OCR文字识别', quota: ocr },
      { icon: $r('app.media.ic_vip_right_watermark'), title: '格式转换', quota: format },
      { icon: $r('app.media.ic_vip_right_ocr'), title: '云储存空间', quota: cloud },
      { icon: $r('app.media.ic_vip_right_sync'), title: '多设备同步', quota: '支持' },
    ]
  }

  private displayRemaining(quota: Record<string, Object> | undefined): string {
    if (!quota) {
      return '--'
    }

    const unlimitedRaw = quota['unlimited']
    if (unlimitedRaw === true || unlimitedRaw === 'true') {
      return '无限'
    }

    const remaining = (quota['remaining'] || 0) as number
    const limit = (quota['limit'] || 0) as number
    if (limit <= 0) {
      return '--'
    }

    return `${remaining}/${limit}`
  }

  build() {
    Stack({ alignContent: Alignment.Top }) {
      Column()
        .width('100%')
        .height(320)
        .linearGradient({
          direction: GradientDirection.Bottom,
          colors: [['#FFF0E0', 0.0], ['#FFFFFF', 1.0]]
        })

      Column() {
        Row() {
          Image($r('app.media.ic_back'))
            .width(24)
            .height(24)
            .onClick(() => {
              router.back()
            })

          Text(this.isVip ? '扫描兔' : '会员中心')
            .fontSize(18)
            .fontWeight(FontWeight.Bold)
            .fontColor('#333333')
            .layoutWeight(1)
            .textAlign(TextAlign.Center)

        Text('购买记录')
          .fontSize(14)
          .fontColor('#666666')
          .onClick(() => {
              router.pushUrl({ url: RouterPath.ORDER_HISTORY })
            })
        }
        .width('100%')
        .height(this.topSafeHeight + 56)
        .padding({ left: 16, right: 16, top: this.topSafeHeight })

        Scroll() {
          Column() {
            Stack({ alignContent: Alignment.Center }) {
              Row() {
                Image(this.avatarUrl || $r('app.media.ic_default_avatar'))
                  .width(56)
                  .height(56)
                  .borderRadius(28)
                  .backgroundColor('#FFFFFF')
                  .objectFit(ImageFit.Cover)

                Column() {
                  Row() {
                    Text(this.nickname)
                      .fontSize(18)
                      .fontWeight(FontWeight.Bold)
                      .fontColor('#333333')

                    if (this.isVip) {
                      Image($r('app.media.ic_vip_crown'))
                        .width(16)
                        .height(16)
                        .margin({ left: 6 })
                    }
                  }

                  Text(this.expireText)
                    .fontSize(11)
                    .fontColor('#885A36')
                    .margin({ top: 4 })
                }
                .alignItems(HorizontalAlign.Start)
                .margin({ left: 12 })
                .layoutWeight(1)

                Text(this.isVip ? '续费' : '去开通')
                  .fontSize(13)
                  .fontWeight(FontWeight.Bold)
                  .fontColor('#D27C2B')
                  .backgroundColor('#FFFFFF')
                  .padding({ left: 16, right: 16, top: 6, bottom: 6 })
                  .borderRadius(16)
                  .onClick(() => {
                    this.goToSubscribe()
                  })
              }
              .width('100%')
              .height('100%')
              .padding({ left: 20, right: 20 })
            }
            .width('100%')
            .height(135)
            .margin({ top: 8 })
            .backgroundImage($r('app.media.bg_vip_card_texture'))
            .backgroundImageSize(ImageSize.Cover)
            .borderRadius(16)

            Column() {
              Text(this.isVip ? '我的权益' : '会员权益')
                .width(110)
                .height(32)
                .textAlign(TextAlign.Center)
                .backgroundColor('#FFF0E0')
                .fontColor('#8B4513')
                .fontSize(15)
                .fontWeight(FontWeight.Bold)
                .borderRadius({ bottomLeft: 16, bottomRight: 16 })
                .margin({ bottom: 24 })

              Grid() {
                ForEach(this.rightItems, (item: RightItemData) => {
                  GridItem() {
                    Column() {
                      Stack({ alignContent: Alignment.Center }) {
                        Image(item.icon)
                          .width(24)
                          .height(24)
                          .objectFit(ImageFit.Contain)
                      }
                      .width(46)
                      .height(46)
                      .backgroundColor('#FFF4E6')
                      .borderRadius(23)

                      Text(item.title)
                        .fontSize(12)
                        .fontColor('#333333')
                        .margin({ top: 6 })

                      Text(item.quota)
                        .fontSize(10)
                        .fontColor('#999999')
                        .margin({ top: 2 })
                    }
                    .alignItems(HorizontalAlign.Center)
                  }
                }, (item: RightItemData) => `${item.title}_${item.quota}`)
              }
              .columnsTemplate('1fr 1fr 1fr')
              .rowsGap(16)
              .padding({ bottom: 20 })
              .width('100%')
            }
            .width('100%')
            .backgroundColor('#FFFFFF')
            .borderRadius(16)
            .margin({ top: 24, bottom: 24 })
          }
          .padding({ left: 16, right: 16 })
        }
        .layoutWeight(1)
        .scrollBar(BarState.Off)
        .align(Alignment.Top)

        Column() {
          Text(this.isVip ? '续费会员权限' : '升级会员解锁全部权益')
            .width(320)
            .height(48)
            .backgroundColor('#E60000')
            .fontColor('#FFFFFF')
            .fontSize(16)
            .fontWeight(FontWeight.Bold)
            .textAlign(TextAlign.Center)
            .borderRadius(12)
            .onClick(() => {
              this.goToSubscribe()
            })

          Row() {
            Checkbox({ name: 'agreement' })
              .select(this.isAgreementChecked)
              .onChange((value: boolean) => {
                this.isAgreementChecked = value
              })
              .width(16)
              .height(16)
              .selectedColor('#E60000')

            Text('请阅读并同意')
              .fontSize(11)
              .fontColor('#999999')
              .margin({ left: 6 })

            Text('《服务协议》')
              .fontSize(11)
              .fontColor('#4A90E2')
          }
          .margin({ top: 12, bottom: 8 })
          .alignItems(VerticalAlign.Center)
        }
        .width('100%')
        .padding(16)
        .backgroundColor('#FFFFFF')
      }
      .width('100%')
      .height('100%')
    }
    .width('100%')
    .height('100%')
    .backgroundColor('#FFFFFF')
  }
}
