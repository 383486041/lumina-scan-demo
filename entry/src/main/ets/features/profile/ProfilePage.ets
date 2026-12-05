/**
 * 个人中心详情页面
 * 用户点击个人中心Tab后，再点击用户信息跳转到此页面
 * 展示详细的用户资料，可编辑头像、昵称等
 */
import { router } from '@kit.ArkUI'
import { http } from '@kit.NetworkKit'
import { fileIo, fileUri } from '@kit.CoreFileKit'
import { RouterPath } from '../../common/router/RouterPath'
import { sessionManager, UserInfo } from '../../services/SessionManager'
import { userService } from '../../services/UserService'
import { ossService } from '../../services/OssService'

@Entry
@Component
struct ProfilePage {
  @State userInfo: UserInfo | null = null
  @State isLoading: boolean = true
  @State avatarUrl: string = ''

  aboutToAppear(): void {
    this.loadUserInfo()
  }

  onPageShow(): void {
    this.loadUserInfo()
  }

  async loadUserInfo(): Promise<void> {
    this.isLoading = true
    try {
      const cachedUserInfo = await sessionManager.getUserInfo()
      this.userInfo = cachedUserInfo
      if (cachedUserInfo) {
        let avatarToResolve = cachedUserInfo.avatar
        try {
          const latestUserInfo = await userService.getUserDetail()
          await sessionManager.saveUserInfo(latestUserInfo)
          this.userInfo = latestUserInfo
          avatarToResolve = latestUserInfo.avatar
        } catch (refreshErr) {
          console.error('[ProfilePage] Refresh user info failed:', JSON.stringify(refreshErr))
        }
        await this.resolveAvatarUrl(avatarToResolve)
      }
    } catch (err) {
      console.error('[ProfilePage] Load user info failed:', JSON.stringify(err))
    }
    this.isLoading = false
  }

  private async resolveAvatarUrl(avatar: string): Promise<void> {
    if (!avatar) {
      this.avatarUrl = ''
      return
    }
    try {
      const signedUrl = await ossService.getAccessibleUrl(avatar)
      if (signedUrl.includes('?')) {
        const localPath = await this.downloadImageToLocal(signedUrl)
        if (localPath) {
          this.avatarUrl = localPath
        }
      } else {
        this.avatarUrl = signedUrl
      }
    } catch (err) {
      this.avatarUrl = avatar
    }
  }

  private async downloadImageToLocal(url: string): Promise<string> {
    const httpRequest = http.createHttp()
    try {
      const response = await httpRequest.request(url, {
        method: http.RequestMethod.GET,
        expectDataType: http.HttpDataType.ARRAY_BUFFER,
        connectTimeout: 10000,
        readTimeout: 15000
      })
      if (response.responseCode === 200 && response.result) {
        const context = getContext(this)
        const filePath = `${context.cacheDir}/avatar_profile_${Date.now()}.jpg`
        const file = fileIo.openSync(filePath,
          fileIo.OpenMode.CREATE | fileIo.OpenMode.WRITE_ONLY | fileIo.OpenMode.TRUNC)
        fileIo.writeSync(file.fd, response.result as ArrayBuffer)
        fileIo.closeSync(file)
        return fileUri.getUriFromPath(filePath)
      }
    } catch (err) {
      console.error(`[ProfilePage] Download avatar failed: ${JSON.stringify(err)}`)
    } finally {
      httpRequest.destroy()
    }
    return ''
  }

  build() {
    Column() {
      // 顶部导航栏
      this.TitleBar()

      if (this.isLoading) {
        // 加载中
        Column() {
          LoadingProgress()
            .width(48)
            .height(48)
            .color('#007AFF')
        }
        .width('100%')
        .layoutWeight(1)
        .justifyContent(FlexAlign.Center)
      } else {
        Scroll() {
          Column() {
            // 用户信息卡片
            this.UserInfoCard()

            // 账户信息
            this.AccountSection()

            // 退出登录按钮
            if (this.userInfo) {
              Button('退出登录')
                .width('100%')
                .height(48)
                .margin({ left: 16, right: 16, top: 32 })
                .fontSize(16)
                .fontColor('#FF3B30')
                .backgroundColor(Color.White)
                .borderRadius(12)
                .onClick(() => this.showLogoutDialog())
            }
          }
          .width('100%')
          .padding({ bottom: 32 })
        }
        .layoutWeight(1)
        .scrollBar(BarState.Off)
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

      Text('个人资料')
        .fontSize(18)
        .fontWeight(FontWeight.Medium)
        .fontColor('#333333')
        .margin({ left: 16 })

      Blank()
    }
    .width('100%')
    .height(56)
    .padding({ left: 16, right: 16 })
    .backgroundColor(Color.White)
  }

  @Builder
  UserInfoCard() {
    Column() {
      // 头像
      Row() {
        Text('头像')
          .fontSize(15)
          .fontColor('#333333')

        Blank()

        Image(this.avatarUrl || $r('app.media.ic_default_avatar'))
          .width(56)
          .height(56)
          .borderRadius(28)
          .backgroundColor('#F0F0F0')

        Image($r('app.media.ic_arrow_right'))
          .width(16)
          .height(16)
          .opacity(0.3)
          .margin({ left: 8 })
      }
      .width('100%')
      .height(80)
      .padding({ left: 16, right: 16 })
      .onClick(() => {
        router.pushUrl({ url: RouterPath.EDIT_AVATAR })
      })

      Divider().color('#F5F5F5').margin({ left: 16 })

      // 昵称
      Row() {
        Text('昵称')
          .fontSize(15)
          .fontColor('#333333')

        Blank()

        Text(this.userInfo?.nickname || '未设置')
          .fontSize(15)
          .fontColor('#999999')

        Image($r('app.media.ic_arrow_right'))
          .width(16)
          .height(16)
          .opacity(0.3)
          .margin({ left: 8 })
      }
      .width('100%')
      .height(56)
      .padding({ left: 16, right: 16 })
      .onClick(() => {
        router.pushUrl({
          url: RouterPath.EDIT_NICKNAME,
          params: { nickname: this.userInfo?.nickname || '' }
        })
      })

      Divider().color('#F5F5F5').margin({ left: 16 })

      // 手机号
      Row() {
        Text('手机号')
          .fontSize(15)
          .fontColor('#333333')

        Blank()

        Text(this.getMaskedPhone())
          .fontSize(15)
          .fontColor('#999999')

        Image($r('app.media.ic_arrow_right'))
          .width(16)
          .height(16)
          .opacity(0.3)
          .margin({ left: 8 })
      }
      .width('100%')
      .height(56)
      .padding({ left: 16, right: 16 })
      .onClick(() => {
        router.pushUrl({ url: RouterPath.CHANGE_PHONE })
      })
    }
    .width('100%')
    .margin({ left: 16, right: 16, top: 12 })
    .backgroundColor(Color.White)
    .borderRadius(12)
  }

  @Builder
  AccountSection() {
    Column() {
      // 账户安全
      this.MenuItem('账户安全', '密码、登录设备', () => {
        router.pushUrl({ url: RouterPath.ACCOUNT_SECURITY })
      })

      Divider().color('#F5F5F5').margin({ left: 52 })

      // 会员信息
      this.MenuItem('会员信息', this.getVipStatusText(), () => {
        router.pushUrl({ url: RouterPath.MEMBER_CENTER })
      })

      Divider().color('#F5F5F5').margin({ left: 52 })

      // 云存储
      this.MenuItem('云存储', this.getStorageText(), () => {
        router.pushUrl({ url: RouterPath.CLOUD_STORAGE })
      })
    }
    .width('100%')
    .margin({ left: 16, right: 16, top: 12 })
    .backgroundColor(Color.White)
    .borderRadius(12)
  }

  @Builder
  MenuItem(title: string, subtitle: string, onClick: () => void) {
    Row() {
      Image($r('app.media.ic_settings'))
        .width(20)
        .height(20)
        .opacity(0.6)

      Column() {
        Text(title)
          .fontSize(15)
          .fontColor('#333333')

        Text(subtitle)
          .fontSize(12)
          .fontColor('#999999')
          .margin({ top: 2 })
      }
      .alignItems(HorizontalAlign.Start)
      .margin({ left: 12 })
      .layoutWeight(1)

      Image($r('app.media.ic_arrow_right'))
        .width(16)
        .height(16)
        .opacity(0.3)
    }
    .width('100%')
    .height(64)
    .padding({ left: 16, right: 16 })
    .onClick(onClick)
  }

  /**
   * 获取脱敏手机号
   */
  getMaskedPhone(): string {
    const phone = this.userInfo?.phone || ''
    if (phone.length >= 11) {
      return phone.substring(0, 3) + '****' + phone.substring(7)
    }
    return phone || '未绑定'
  }

  /**
   * 获取 VIP 状态文本
   */
  getVipStatusText(): string {
    if (!this.userInfo || this.userInfo.vipLevel <= 0) {
      return '普通用户'
    }
    const vipNames: Record<number, string> = {
      1: '月度VIP',
      2: '年度VIP',
      3: '永久VIP'
    }
    return vipNames[this.userInfo.vipLevel] || 'VIP会员'
  }

  /**
   * 获取存储空间文本
   */
  getStorageText(): string {
    if (!this.userInfo) {
      return '未知'
    }
    const usedMB = (this.userInfo.storageUsed / 1024 / 1024).toFixed(1)
    const totalMB = (this.userInfo.storageTotal / 1024 / 1024).toFixed(0)
    return `${usedMB}MB / ${totalMB}MB`
  }

  /**
   * 显示退出登录确认弹窗
   */
  showLogoutDialog(): void {
    AlertDialog.show({
      title: '退出登录',
      message: '确定要退出当前账号吗？',
      primaryButton: {
        value: '取消',
        action: () => {}
      },
      secondaryButton: {
        value: '退出',
        fontColor: '#FF3B30',
        action: async () => {
          await sessionManager.logout()
          router.replaceUrl({ url: RouterPath.MAIN })
        }
      }
    })
  }
}
