import { router, promptAction } from '@kit.ArkUI'
import { RouterPath } from '../../common/router/RouterPath'
import { fileIo } from '@kit.CoreFileKit'
import { LoginSheetController, LoginBottomSheet } from '../../features/auth/LoginBottomSheet'
import { requireLoginOrBack } from '../../common/auth/LoginGuard'
import { sessionManager } from '../../services/SessionManager'
import { userService } from '../../services/UserService'
import { documentService } from '../../services/DocumentService'
import { FileHelper } from '../../common/storage/FileHelper'

/**
 * 存储管理页面
 * 非会员：最大存储上限10GB
 * 会员：最大存储上限100GB
 */
@Entry
@Component
struct CloudStoragePage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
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
  private dataLoaded: boolean = false

  @State totalStorage: number = 10 * 1024 * 1024 * 1024
  @State documentSize: number = 0
  @State documentCount: number = 0
  @State imageSize: number = 0
  @State imageCount: number = 0
  @State cacheSize: number = 0

  // 预计算的显示字符串（解决 @Builder 不响应 @State 变化的问题）
  @State usedPercentText: string = '0%'
  @State usedPercentValue: number = 0
  @State usedStorageText: string = '0 B'
  @State totalStorageText: string = '10.00 GB'
  @State availableStorageText: string = '10.00 GB'
  @State documentSizeText: string = '0 B'
  @State documentCountText: string = '0 个文档'
  @State imageSizeText: string = '0 B'
  @State imageCountText: string = '0 张图片'
  @State cacheSizeText: string = '0 B'
  @State clearButtonText: string = '暂无可清理的缓存'
  @State clearButtonEnabled: boolean = false

  aboutToAppear(): void {
    this.loginSheet.bindDialogOpener(() => { this.loginDialog.open() })
    requireLoginOrBack(this.loginSheet, async () => {
      await this.loadStorageData()
      this.dataLoaded = true
    })
  }

  onPageShow(): void {
    if (this.dataLoaded) {
      this.loadStorageData()
    }
  }

  /**
   * 刷新所有显示文本
   */
  private refreshDisplay(): void {
    const usedStorage = this.documentSize + this.imageSize + this.cacheSize
    const availableStorage = Math.max(0, this.totalStorage - usedStorage)
    const usedPercent = this.totalStorage > 0
      ? Math.min(100, Math.round((usedStorage / this.totalStorage) * 100))
      : 0

    this.usedPercentValue = usedPercent
    this.usedPercentText = `${usedPercent}%`
    this.usedStorageText = FileHelper.formatSize(usedStorage)
    this.totalStorageText = FileHelper.formatSize(this.totalStorage)
    this.availableStorageText = FileHelper.formatSize(availableStorage)
    this.documentSizeText = FileHelper.formatSize(this.documentSize)
    this.documentCountText = `${this.documentCount} 个文档`
    this.imageSizeText = FileHelper.formatSize(this.imageSize)
    this.imageCountText = `${this.imageCount} 张图片`
    this.cacheSizeText = FileHelper.formatSize(this.cacheSize)
    this.clearButtonEnabled = this.cacheSize > 0
    this.clearButtonText = this.cacheSize > 0
      ? `清理缓存 (${FileHelper.formatSize(this.cacheSize)})`
      : '暂无可清理的缓存'
  }

  /**
   * 加载存储数据
   */
  async loadStorageData(): Promise<void> {
    try {
      // 从后端获取最新用户信息（包含云端存储用量和总容量）
      let cloudUsed = 0
      let cloudTotal = 0
      try {
        const userInfo = await userService.getUserDetail()
        await sessionManager.saveUserInfo(userInfo)
        cloudUsed = userInfo.storageUsed
        cloudTotal = userInfo.storageTotal
      } catch (_e) {
        cloudUsed = await sessionManager.getStorageUsed()
        cloudTotal = await sessionManager.getStorageTotal()
      }

      // 总容量：优先使用后端返回值（已包含VIP额度），否则根据VIP状态计算
      if (cloudTotal > 0) {
        this.totalStorage = cloudTotal
      } else {
        const isVip = await sessionManager.isVip()
        const normalLimit = 10 * 1024 * 1024 * 1024
        const vipLimit = 100 * 1024 * 1024 * 1024
        this.totalStorage = isVip ? vipLimit : normalLimit
      }

      // 文档统计：本地文档大小 + 云端已用存储
      let localDocSize = 0
      try {
        const stats = await documentService.getDocumentStats()
        localDocSize = stats.totalSize
        this.documentCount = stats.documentCount
      } catch (_e) {
        this.documentCount = 0
      }
      this.documentSize = localDocSize + cloudUsed

      // 图片缓存（缩略图目录）
      let imgSize = 0
      let imgCount = 0
      try {
        const thumbsDir = FileHelper.getThumbnailsDir()
        const result = this.calcDirStats(thumbsDir)
        imgSize = result[0]
        imgCount = result[1]
      } catch (_e) {
      }
      this.imageSize = imgSize
      this.imageCount = imgCount

      // 临时缓存（缓存目录 + 临时目录）
      let tempCache = 0
      try {
        tempCache += this.calcDirSize(FileHelper.getCacheDir())
        tempCache += this.calcDirSize(FileHelper.getTempDir())
      } catch (_e) {
      }
      this.cacheSize = tempCache
    } catch (err) {
      console.error(`[CloudStoragePage] Load storage data failed: ${JSON.stringify(err)}`)
    }

    // 统一刷新显示
    this.refreshDisplay()
  }

  /**
   * 递归计算目录大小
   */
  private calcDirSize(dirPath: string): number {
    let size = 0
    try {
      if (!FileHelper.exists(dirPath)) {
        return 0
      }
      const files = fileIo.listFileSync(dirPath)
      for (const file of files) {
        const fullPath = `${dirPath}/${file}`
        try {
          const stat = fileIo.statSync(fullPath)
          if (stat.isDirectory()) {
            size += this.calcDirSize(fullPath)
          } else {
            size += stat.size
          }
        } catch (_e) {
        }
      }
    } catch (_err) {
    }
    return size
  }

  /**
   * 计算目录的文件大小和数量
   * @returns [size, count]
   */
  private calcDirStats(dirPath: string): number[] {
    let size = 0
    let count = 0
    try {
      if (!FileHelper.exists(dirPath)) {
        return [0, 0]
      }
      const files = fileIo.listFileSync(dirPath)
      for (const file of files) {
        const fullPath = `${dirPath}/${file}`
        try {
          const stat = fileIo.statSync(fullPath)
          if (stat.isDirectory()) {
            const sub = this.calcDirStats(fullPath)
            size += sub[0]
            count += sub[1]
          } else {
            size += stat.size
            count++
          }
        } catch (_e) {
        }
      }
    } catch (_err) {
    }
    return [size, count]
  }

  /**
   * 显示清理缓存确认弹窗
   */
  private showClearCacheDialog(): void {
    if (this.cacheSize <= 0) {
      promptAction.showToast({ message: '暂无可清理的缓存' })
      return
    }
    AlertDialog.show({
      title: '清理缓存',
      message: `确定要清理 ${this.cacheSizeText} 的临时缓存吗？`,
      primaryButton: {
        value: '取消',
        action: () => {
        }
      },
      secondaryButton: {
        value: '清理',
        fontColor: '#FF3B30',
        action: () => {
          this.clearCache()
        }
      }
    })
  }

  /**
   * 清理临时缓存
   */
  private async clearImageCache(): Promise<void> {
    try {
      await this.clearDirContents(FileHelper.getThumbnailsDir())
      promptAction.showToast({ message: '图片缓存清理完成' })
      await this.loadStorageData()
    } catch (_err) {
      promptAction.showToast({ message: '清理失败' })
    }
  }

  private async clearCache(): Promise<void> {
    try {
      await this.clearDirContents(FileHelper.getCacheDir())
      await this.clearDirContents(FileHelper.getTempDir())
      promptAction.showToast({ message: '缓存清理完成' })
      await this.loadStorageData()
    } catch (_err) {
      promptAction.showToast({ message: '清理缓存失败' })
    }
  }

  /**
   * 清空目录内容（保留根目录）
   */
  private async clearDirContents(dirPath: string): Promise<void> {
    try {
      if (!FileHelper.exists(dirPath)) {
        return
      }
      const files = fileIo.listFileSync(dirPath)
      for (const file of files) {
        const fullPath = `${dirPath}/${file}`
        try {
          const stat = fileIo.statSync(fullPath)
          if (stat.isDirectory()) {
            fileIo.rmdirSync(fullPath)
          } else {
            fileIo.unlinkSync(fullPath)
          }
        } catch (_e) {
        }
      }
    } catch (_err) {
    }
  }

  build() {
    Column() {
      // 顶部导航栏
      Row() {
        Image($r('app.media.ic_back'))
          .width(24)
          .height(24)
          .onClick(() => {
            router.back()
          })

        Text('存储管理')
          .fontSize(18)
          .fontWeight(FontWeight.Bold)
          .fontColor('#1A1A1A')
          .layoutWeight(1)
          .textAlign(TextAlign.Center)

        Blank().width(24)
      }
      .width('100%')
      .height(this.topSafeHeight + 56)
      .padding({ left: 16, right: 16, top: this.topSafeHeight })
      .backgroundColor(Color.White)

      Divider().color('#F0F0F0')

      Scroll() {
        Column() {
          // 存储空间使用情况卡片
          Column() {
            // 圆环进度区域
            Stack() {
              Progress({ value: 100, type: ProgressType.Ring })
                .width(160)
                .height(160)
                .color('#F0F0F0')
                .style({ strokeWidth: 10 })

              Progress({ value: this.usedPercentValue, type: ProgressType.Ring })
                .width(160)
                .height(160)
                .color('#4A90E2')
                .style({ strokeWidth: 10 })

              Column() {
                Text(this.usedPercentText)
                  .fontSize(32)
                  .fontWeight(FontWeight.Bold)
                  .fontColor('#1A1A1A')
                Text('已使用')
                  .fontSize(12)
                  .fontColor('#999999')
                  .margin({ top: 4 })
              }
            }
            .width(160)
            .height(160)

            // 存储容量详情
            Row() {
              // 已用空间
              Column() {
                Text(this.usedStorageText)
                  .fontSize(18)
                  .fontWeight(FontWeight.Bold)
                  .fontColor('#1A1A1A')
                Text('已用空间')
                  .fontSize(12)
                  .fontColor('#999999')
                  .margin({ top: 4 })
              }
              .layoutWeight(1)
              .alignItems(HorizontalAlign.Center)

              Divider().vertical(true).height(40).color('#E8E8E8')

              // 总容量
              Column() {
                Text(this.totalStorageText)
                  .fontSize(18)
                  .fontWeight(FontWeight.Bold)
                  .fontColor('#1A1A1A')
                Text('总容量')
                  .fontSize(12)
                  .fontColor('#999999')
                  .margin({ top: 4 })
              }
              .layoutWeight(1)
              .alignItems(HorizontalAlign.Center)

              Divider().vertical(true).height(40).color('#E8E8E8')

              // 可用空间
              Column() {
                Text(this.availableStorageText)
                  .fontSize(18)
                  .fontWeight(FontWeight.Bold)
                  .fontColor('#4CAF50')
                Text('可用空间')
                  .fontSize(12)
                  .fontColor('#999999')
                  .margin({ top: 4 })
              }
              .layoutWeight(1)
              .alignItems(HorizontalAlign.Center)
            }
            .width('100%')
            .margin({ top: 20 })
            .justifyContent(FlexAlign.SpaceEvenly)
          }
          .width('100%')
          .padding(24)
          .backgroundColor(Color.White)
          .borderRadius(12)

          // 存储分类标题
          Text('存储分类')
            .fontSize(14)
            .fontColor('#666666')
            .width('100%')
            .margin({ top: 24, bottom: 12 })

          // 存储分类卡片
          Column() {
            // 文档文件
            Row() {
              Stack() {
                Image($r('app.media.ic_document_file'))
                  .width(24)
                  .height(24)
                  .fillColor('#4A90E2')
              }
              .width(44)
              .height(44)
              .backgroundColor('#EAF2FB')
              .borderRadius(22)

              Column() {
                Text('文档文件')
                  .fontSize(15)
                  .fontColor('#1A1A1A')
                Text(this.documentCountText)
                  .fontSize(12)
                  .fontColor('#999999')
                  .margin({ top: 2 })
              }
              .layoutWeight(1)
              .margin({ left: 14 })
              .alignItems(HorizontalAlign.Start)

              Text(this.documentSizeText)
                .fontSize(14)
                .fontWeight(FontWeight.Bold)
                .fontColor('#1A1A1A')

              Image($r('app.media.ic_arrow_right'))
                .width(20)
                .height(20)
                .opacity(0.4)
                .fillColor('#A0A0A0')
                .margin({ left: 8 })
            }
            .width('100%')
            .height(64)
            .padding({ left: 16, right: 16 })
            .onClick(() => {
              router.pushUrl({ url: RouterPath.DOCUMENT_MANAGEMENT })
            })

            Divider().color('#F0F0F0').margin({ left: 74 })

            // 图片缓存
            Row() {
              Stack() {
                Image($r('app.media.ic_image_file'))
                  .width(24)
                  .height(24)
                  .fillColor('#66BB6A')
              }
              .width(44)
              .height(44)
              .backgroundColor('#EAF7EB')
              .borderRadius(22)

              Column() {
                Text('图片缓存')
                  .fontSize(15)
                  .fontColor('#1A1A1A')
                Text(this.imageCountText)
                  .fontSize(12)
                  .fontColor('#999999')
                  .margin({ top: 2 })
              }
              .layoutWeight(1)
              .margin({ left: 14 })
              .alignItems(HorizontalAlign.Start)

              Text(this.imageSizeText)
                .fontSize(14)
                .fontWeight(FontWeight.Bold)
                .fontColor('#1A1A1A')

              Image($r('app.media.ic_arrow_right'))
                .width(20)
                .height(20)
                .opacity(0.4)
                .fillColor('#A0A0A0')
                .margin({ left: 8 })
            }
            .width('100%')
            .height(64)
            .padding({ left: 16, right: 16 })
            .onClick(() => {
              if (this.imageSize > 0) {
                AlertDialog.show({
                  title: '清理图片缓存',
                  message: `图片缓存共 ${this.imageCountText}，占用 ${this.imageSizeText}，是否清理？`,
                  primaryButton: { value: '取消', action: () => {} },
                  secondaryButton: {
                    value: '清理',
                    fontColor: '#FF3B30',
                    action: () => { this.clearImageCache() }
                  }
                })
              } else {
                promptAction.showToast({ message: '暂无图片缓存' })
              }
            })

            Divider().color('#F0F0F0').margin({ left: 74 })

            // 临时缓存
            Row() {
              Stack() {
                Image($r('app.media.ic_other_file'))
                  .width(24)
                  .height(24)
                  .fillColor('#FF9800')
              }
              .width(44)
              .height(44)
              .backgroundColor('#FFF3E0')
              .borderRadius(22)

              Column() {
                Text('临时缓存')
                  .fontSize(15)
                  .fontColor('#1A1A1A')
                Text('可清理释放空间')
                  .fontSize(12)
                  .fontColor('#999999')
                  .margin({ top: 2 })
              }
              .layoutWeight(1)
              .margin({ left: 14 })
              .alignItems(HorizontalAlign.Start)

              Text(this.cacheSizeText)
                .fontSize(14)
                .fontWeight(FontWeight.Bold)
                .fontColor('#1A1A1A')

              Image($r('app.media.ic_arrow_right'))
                .width(20)
                .height(20)
                .opacity(0.4)
                .fillColor('#A0A0A0')
                .margin({ left: 8 })
            }
            .width('100%')
            .height(64)
            .padding({ left: 16, right: 16 })
          }
          .width('100%')
          .backgroundColor(Color.White)
          .borderRadius(12)

          Blank().height(100)
        }
        .width('100%')
        .padding(16)
        .justifyContent(FlexAlign.Start)
      }
      .layoutWeight(1)
      .align(Alignment.Top)

      // 底部清理按钮
      Column() {
        Button(this.clearButtonText)
          .width('100%')
          .height(48)
          .backgroundColor('#0951EB')
          .fontColor(Color.White)
          .fontSize(16)
          .fontWeight(FontWeight.Bold)
          .borderRadius(12)
          .opacity(this.clearButtonEnabled ? 1 : 0.5)
          .enabled(this.clearButtonEnabled)
          .onClick(() => {
            this.showClearCacheDialog()
          })
      }
      .width('100%')
      .padding(16)
      .backgroundColor(Color.White)
      .borderRadius({ topLeft: 16, topRight: 16 })
      .shadow({ radius: 8, color: '#1A000000', offsetY: -4 })
      .expandSafeArea([SafeAreaType.SYSTEM], [SafeAreaEdge.BOTTOM])
    }
    .width('100%')
    .height('100%')
    .backgroundColor('#F5F6F8')
    .justifyContent(FlexAlign.Start)
  }
}
