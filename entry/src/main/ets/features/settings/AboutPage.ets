import { router } from '@kit.ArkUI'
import { RouterPath } from '../../common/router/RouterPath'
import { ToastUtil } from '../../common/components/ToastUtil'
import { AppUpdateInfo, LocalAppInfo, appUpdateService } from '../../services/AppUpdateService'

@Entry
@Component
struct AboutPage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @State versionText: string = '获取中...'
  @State updateStatusText: string = '正在检测更新...'
  @State isCheckingUpdate: boolean = false

  private localVersionName: string = ''
  private localVersionCode: number = 0

  aboutToAppear(): void {
    this.loadLocalVersionAndCheckUpdate()
  }

  private async loadLocalVersionAndCheckUpdate(): Promise<void> {
    try {
      const localInfo = await appUpdateService.getLocalAppInfo()
      this.localVersionName = localInfo.versionName
      this.localVersionCode = localInfo.versionCode
      this.versionText = `V${localInfo.versionName}`
      this.updateStatusText = '正在检测更新...'
      console.info(`[AboutPage] 当前应用版本: name=${localInfo.versionName}, code=${localInfo.versionCode}`)
      this.checkUpdate()
    } catch (err) {
      this.versionText = '版本获取失败'
      this.updateStatusText = '无法读取当前版本'
      console.error(`[AboutPage] 获取应用版本失败: ${JSON.stringify(err)}`)
    }
  }

  private async checkUpdate(): Promise<void> {
    if (this.isCheckingUpdate) {
      return
    }

    this.isCheckingUpdate = true
    this.updateStatusText = '正在检测更新...'
    try {
      const localInfo = await this.ensureLocalAppInfo()
      const updateInfo = await appUpdateService.checkUpdate(localInfo)
      console.info(`[AboutPage] 检测更新完成: hasUpdate=${updateInfo.hasUpdate}, latest=${updateInfo.latestVersionName}, code=${updateInfo.latestVersionCode}`)
      if (updateInfo.hasUpdate) {
        this.updateStatusText = `发现新版本 V${updateInfo.latestVersionName}`
        this.showUpdateDialog(updateInfo)
      } else {
        this.updateStatusText = '当前已是最新版本'
      }
    } catch (err) {
      this.updateStatusText = '检测失败，请稍后重试'
      ToastUtil.showShort('检测更新失败，请稍后重试')
      console.error(`[AboutPage] 检测更新失败: ${JSON.stringify(err)}`)
    } finally {
      this.isCheckingUpdate = false
    }
  }

  private async ensureLocalAppInfo(): Promise<LocalAppInfo> {
    if (this.localVersionName.length > 0 && this.localVersionCode > 0) {
      const cachedInfo: LocalAppInfo = {
        versionName: this.localVersionName,
        versionCode: this.localVersionCode
      }
      return cachedInfo
    }
    const localInfo = await appUpdateService.getLocalAppInfo()
    this.localVersionName = localInfo.versionName
    this.localVersionCode = localInfo.versionCode
    this.versionText = `V${localInfo.versionName}`
    return localInfo
  }

  private showUpdateDialog(updateInfo: AppUpdateInfo): void {
    let message = `发现新版本 V${updateInfo.latestVersionName}`
    if (updateInfo.releaseNotes.length > 0) {
      message = `${message}\n\n${updateInfo.releaseNotes}`
    }
    if (updateInfo.forceUpdate) {
      message = `${message}\n\n本次更新为重要更新，建议尽快升级。`
    }

    AlertDialog.show({
      title: '版本更新',
      message: message,
      primaryButton: {
        value: updateInfo.forceUpdate ? '稍后处理' : '稍后再说',
        action: () => {}
      },
      secondaryButton: {
        value: '立即更新',
        fontColor: '#2F7DFF',
        action: () => this.openUpdateUrl(updateInfo)
      }
    })
  }

  private openUpdateUrl(updateInfo: AppUpdateInfo): void {
    if (updateInfo.downloadUrl.length === 0) {
      ToastUtil.showShort('暂未获取到更新地址')
      return
    }
    router.pushUrl({
      url: RouterPath.WEB_BROWSER,
      params: {
        title: '版本更新',
        url: updateInfo.downloadUrl
      }
    })
  }

  build() {
    Column() {
      Row() {
        Image($r('app.media.ic_back'))
          .width(24)
          .height(24)
          .onClick(() => {
            router.back()
          })

        Text('关于我们')
          .fontSize(18)
          .fontWeight(FontWeight.Bold)
          .fontColor('#222222')
          .layoutWeight(1)
          .textAlign(TextAlign.Center)
          .margin({ right: 24 })
      }
      .width('100%')
      .height(56)
      .padding({ left: 16, right: 16 })
      .backgroundColor(Color.Transparent)

      Scroll() {
        Column() {
          Column() {
            Image($r('app.media.startIcon'))
              .width(100)
              .height(100)
              .borderRadius(24)
              .shadow({ radius: 12, color: '#3366B3FF', offsetY: 6 })
              .margin({ top: 48 })

            Text('扫描兔')
              .fontSize(20)
              .fontWeight(FontWeight.Bold)
              .fontColor('#222222')
              .margin({ top: 20 })

            Text(this.versionText)
              .fontSize(14)
              .fontColor('#666666')
              .margin({ top: 8 })

            Text(this.updateStatusText)
              .fontSize(12)
              .fontColor('#999999')
              .margin({ top: 4 })
          }
          .width('100%')
          .alignItems(HorizontalAlign.Center)

          Column() {
            Row() {
              Image($r('app.media.ic_company_info'))
                .width(24)
                .height(24)

              Text('公司信息')
                .fontSize(15)
                .fontColor('#333333')
                .margin({ left: 12 })

              Text('郑州好不好网络科技有限公司')
                .fontSize(14)
                .fontColor('#666666')
                .layoutWeight(1)
                .textAlign(TextAlign.End)
                .margin({ left: 16 })
            }
            .width('100%')
            .height(56)
            .padding({ left: 16, right: 16 })

            Divider().color('#F0F0F0').margin({ left: 52 })

            Row() {
              Image($r('app.media.ic_contact_info'))
                .width(24)
                .height(24)

              Text('联系方式')
                .fontSize(15)
                .fontColor('#333333')
                .margin({ left: 12 })

              Text('0371-55986083')
                .fontSize(14)
                .fontColor('#666666')
                .layoutWeight(1)
                .textAlign(TextAlign.End)
                .margin({ left: 16 })
            }
            .width('100%')
            .height(56)
            .padding({ left: 16, right: 16 })
          }
          .width('100%')
          .backgroundColor(Color.White)
          .borderRadius(12)
          .margin({ top: 40 })

          Blank().height(40)
        }
        .width('100%')
        .padding(16)
        .constraintSize({ minHeight: '90%' })
      }
      .layoutWeight(1)

      Column() {
        Text('郑州好不好网络科技有限公司版权所有')
          .fontSize(12)
          .fontColor('#999999')

        Text('豫ICP备2023002840号-7A')
          .fontSize(12)
          .fontColor('#999999')
          .margin({ top: 4 })

        Row() {
          Text('用户协议')
            .fontSize(12)
            .fontColor('#666666')
          Divider().vertical(true).height(10).color('#CCCCCC').margin({ left: 12, right: 12 })
          Text('隐私政策')
            .fontSize(12)
            .fontColor('#666666')
        }
        .margin({ top: 8 })
      }
      .width('100%')
      .alignItems(HorizontalAlign.Center)
      .margin({ bottom: 24 })
      .expandSafeArea([SafeAreaType.SYSTEM], [SafeAreaEdge.BOTTOM])
    }
    .width('100%')
    .height('100%')
    .padding({ top: this.topSafeHeight })
    .backgroundColor('#F5F6FA')
  }
}
