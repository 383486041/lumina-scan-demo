/**
 * 网页浏览器页面
 * 用于展示用户协议、隐私政策等网页内容
 * 参考: ktt-android WebBrowserActivity.kt
 */
import { router } from '@kit.ArkUI'
import { webview } from '@kit.ArkWeb'

@Entry
@Component
struct WebBrowserPage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  // 路由参数
  @State url: string = ''
  @State title: string = ''

  // 状态
  @State progress: number = 0
  @State isLoading: boolean = true
  @State currentTitle: string = ''
  @State canGoBack: boolean = false

  // Web控制器
  private webController: webview.WebviewController = new webview.WebviewController()
  private webConfigured: boolean = false

  aboutToAppear(): void {
    const params = router.getParams() as Record<string, Object>
    if (params) {
      if (params.url) {
        this.url = params.url as string
      }
      if (params.title) {
        this.title = params.title as string
        this.currentTitle = this.title
      }
    }
  }

  build() {
    Column() {
      // 顶部导航栏
      this.TitleBar()

      // 加载进度条
      if (this.isLoading && this.progress < 100) {
        Progress({ value: this.progress, total: 100 })
          .width('100%')
          .height(2)
          .color('#007AFF')
          .backgroundColor('#E0E0E0')
      }

      // 网页内容
      if (this.url) {
        Web({ src: this.url, controller: this.webController })
          .width('100%')
          .layoutWeight(1)
          .javaScriptAccess(true)
          .domStorageAccess(true)
          .fileAccess(true)
          .zoomAccess(true)
          .onControllerAttached(() => {
            this.configureWebController()
          })
          .onProgressChange((event) => {
            if (event) {
              this.progress = event.newProgress
              this.isLoading = event.newProgress < 100
            }
          })
          .onTitleReceive((event) => {
            if (event && !this.title) {
              // 如果没有预设标题，使用网页标题
              this.currentTitle = event.title || ''
            }
          })
          .onPageEnd(() => {
            this.isLoading = false
            // 检查是否可以后退
            this.canGoBack = this.webController.accessBackward()
          })
          .onErrorReceive((event) => {
            if (event) {
              console.error(`[WebBrowser] Error: ${event.error.getErrorInfo()}`)
            }
          })
      } else {
        // 无URL时显示空状态
        Column() {
          Text('无法加载页面')
            .fontSize(16)
            .fontColor('#999999')
        }
        .width('100%')
        .layoutWeight(1)
        .justifyContent(FlexAlign.Center)
        .alignItems(HorizontalAlign.Center)
      }
    }
    .width('100%')
    .height('100%')
    .padding({ top: this.topSafeHeight })
    .backgroundColor(Color.White)
  }

  @Builder
  TitleBar() {
    Row() {
      // 返回按钮
      Image($r('app.media.ic_back'))
        .width(24)
        .height(24)
        .opacity(0.6)
        .onClick(() => this.handleBack())

      // 标题
      Text(this.currentTitle || '网页浏览')
        .fontSize(18)
        .fontWeight(FontWeight.Medium)
        .fontColor('#333333')
        .maxLines(1)
        .textOverflow({ overflow: TextOverflow.Ellipsis })
        .layoutWeight(1)
        .margin({ left: 16, right: 16 })
        .textAlign(TextAlign.Center)

      // 关闭按钮
      Image($r('app.media.ic_close'))
        .width(24)
        .height(24)
        .opacity(0.6)
        .onClick(() => router.back())
    }
    .width('100%')
    .height(56)
    .padding({ left: 16, right: 16 })
    .backgroundColor(Color.White)
    .border({ width: { bottom: 0.5 }, color: '#E0E0E0' })
  }

  /**
   * 处理返回
   */
  private handleBack(): void {
    if (this.canGoBack) {
      this.webController.backward()
      // 更新后退状态
      setTimeout(() => {
        this.canGoBack = this.webController.accessBackward()
      }, 100)
    } else {
      router.back()
    }
  }

  /**
   * 刷新页面
   */
  private refresh(): void {
    this.webController.refresh()
  }

  /**
   * 停止加载
   */
  private stopLoading(): void {
    this.webController.stop()
    this.isLoading = false
  }

  private configureWebController(): void {
    if (this.webConfigured) {
      return
    }
    this.webConfigured = true
    console.info('[WebBrowser] controller ready')
  }
}
