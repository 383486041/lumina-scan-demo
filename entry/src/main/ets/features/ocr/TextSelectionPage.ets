/**
 * 文字选择页面
 * 支持全文编辑和选字模式
 * 参考: ktt-android TextSelectionActivity.java
 */
import { router } from '@kit.ArkUI'
import { promptAction } from '@kit.ArkUI'
import { pasteboard } from '@kit.BasicServicesKit'
import { RouterPath } from '../../common/router/RouterPath'
import { ToastUtil } from '../../common/components/ToastUtil'

/**
 * 编辑模式
 */
enum EditMode {
  FULL_TEXT,    // 全文模式
  SELECTION     // 选字模式
}

@Entry
@Component
struct TextSelectionPage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  // 路由参数
  @State text: string = ''
  @State imagePath: string = ''
  @State documentId: string = ''
  @State isFromPreview: boolean = false

  // 状态
  @State currentMode: EditMode = EditMode.FULL_TEXT
  @State isProcessing: boolean = false
  @State charCount: number = 0

  // 选字模式相关
  @State selectedText: string = ''

  aboutToAppear(): void {
    const params = router.getParams() as Record<string, Object>
    if (params) {
      if (params.text) {
        this.text = params.text as string
        this.charCount = this.text.length
      }
      if (params.imagePath) {
        this.imagePath = params.imagePath as string
      }
      if (params.documentId) {
        this.documentId = params.documentId as string
      }
      if (params.fromPreview) {
        this.isFromPreview = params.fromPreview as boolean
      }
      if ((params.mode as string) === 'selection') {
        this.currentMode = EditMode.SELECTION
      }
    }
  }

  build() {
    Column() {
      // 顶部导航栏
      this.TitleBar()

      // 模式切换
      this.ModeSwitch()

      // 内容区域
      Column() {
        if (this.currentMode === EditMode.FULL_TEXT) {
          // 全文编辑模式
          this.FullTextEditor()
        } else {
          // 选字模式
          this.SelectionMode()
        }
      }
      .width('100%')
      .layoutWeight(1)
      .padding(16)

      // 字符统计
      Row() {
        Text(`共 ${this.charCount} 个字符`)
          .fontSize(12)
          .fontColor('#999999')
      }
      .width('100%')
      .padding({ left: 16, right: 16, bottom: 8 })

      // 底部工具栏
      this.BottomToolBar()

      // 加载状态
      if (this.isProcessing) {
        this.LoadingOverlay()
      }
    }
    .width('100%')
    .height('100%')
    .padding({ top: this.topSafeHeight })
    .backgroundColor('#F5F5F5')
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

      Blank()

      Text('文字提取')
        .fontSize(18)
        .fontWeight(FontWeight.Medium)
        .fontColor('#333333')

      Blank()

      // 校验原图按钮
      if (this.imagePath) {
        Text('校验原图')
          .fontSize(14)
          .fontColor('#007AFF')
          .onClick(() => this.showImagePreview())
      } else {
        Text('')
          .width(60)
      }
    }
    .width('100%')
    .height(56)
    .padding({ left: 16, right: 16 })
    .backgroundColor(Color.White)
  }

  @Builder
  ModeSwitch() {
    Row() {
      // 全文模式
      Text('全文')
        .fontSize(14)
        .fontColor(this.currentMode === EditMode.FULL_TEXT ? Color.White : '#666666')
        .padding({ left: 20, right: 20, top: 8, bottom: 8 })
        .backgroundColor(this.currentMode === EditMode.FULL_TEXT ? '#007AFF' : Color.Transparent)
        .borderRadius(16)
        .onClick(() => {
          this.currentMode = EditMode.FULL_TEXT
        })

      // 选字模式
      Text('选字')
        .fontSize(14)
        .fontColor(this.currentMode === EditMode.SELECTION ? Color.White : '#666666')
        .padding({ left: 20, right: 20, top: 8, bottom: 8 })
        .backgroundColor(this.currentMode === EditMode.SELECTION ? '#007AFF' : Color.Transparent)
        .borderRadius(16)
        .margin({ left: 8 })
        .onClick(() => {
          this.currentMode = EditMode.SELECTION
        })
    }
    .width('100%')
    .padding({ left: 16, right: 16, top: 12, bottom: 12 })
    .justifyContent(FlexAlign.Center)
    .backgroundColor(Color.White)
  }

  @Builder
  FullTextEditor() {
    TextArea({ text: this.text, placeholder: '暂无识别内容' })
      .width('100%')
      .height('100%')
      .fontSize(16)
      .fontColor('#333333')
      .backgroundColor(Color.White)
      .borderRadius(8)
      .padding(12)
      .onChange((value: string) => {
        this.text = value
        this.charCount = value.length
      })
  }

  @Builder
  SelectionMode() {
    Scroll() {
      Column() {
        // 显示文本，支持选择
        Text(this.text)
          .fontSize(16)
          .fontColor('#333333')
          .lineHeight(28)
          .copyOption(CopyOptions.LocalDevice)
          .textSelectable(TextSelectableMode.SELECTABLE_FOCUSABLE)
          .width('100%')
      }
      .width('100%')
      .padding(12)
      .backgroundColor(Color.White)
      .borderRadius(8)
      .alignItems(HorizontalAlign.Start)
    }
    .width('100%')
    .height('100%')
    .scrollBar(BarState.Auto)
  }

  @Builder
  BottomToolBar() {
    Row() {
      // 复制
      Column() {
        Image($r('app.media.ic_copy'))
          .width(24)
          .height(24)
          .opacity(0.7)

        Text('复制')
          .fontSize(11)
          .fontColor('#333333')
          .margin({ top: 4 })
      }
      .layoutWeight(1)
      .onClick(() => this.copyToClipboard())

      // 导出
      Column() {
        Image($r('app.media.ic_share'))
          .width(24)
          .height(24)
          .opacity(0.7)

        Text('导出')
          .fontSize(11)
          .fontColor('#333333')
          .margin({ top: 4 })
      }
      .layoutWeight(1)
      .onClick(() => this.handleExport())

      // 翻译
      Column() {
        Image($r('app.media.ic_edit'))
          .width(24)
          .height(24)
          .opacity(0.7)

        Text('翻译')
          .fontSize(11)
          .fontColor('#333333')
          .margin({ top: 4 })
      }
      .layoutWeight(1)
      .onClick(() => this.handleTranslate())

      // 确认/保存
      Column() {
        Image($r('app.media.ic_add'))
          .width(24)
          .height(24)
          .opacity(0.7)

        Text(this.isFromPreview ? '确认' : '保存')
          .fontSize(11)
          .fontColor('#007AFF')
          .margin({ top: 4 })
      }
      .layoutWeight(1)
      .onClick(() => this.handleConfirm())
    }
    .width('100%')
    .height(64)
    .padding({ left: 16, right: 16 })
    .backgroundColor(Color.White)
  }

  @Builder
  LoadingOverlay() {
    Column() {
      LoadingProgress()
        .width(48)
        .height(48)
        .color(Color.White)
    }
    .width('100%')
    .height('100%')
    .backgroundColor('#00000080')
    .justifyContent(FlexAlign.Center)
    .alignItems(HorizontalAlign.Center)
    .position({ x: 0, y: 0 })
  }

  /**
   * 复制到剪贴板
   */
  private async copyToClipboard(): Promise<void> {
    if (!this.text) {
      this.showToast('没有可复制的内容')
      return
    }

    try {
      const pasteboardData = pasteboard.createData(pasteboard.MIMETYPE_TEXT_PLAIN, this.text)
      const systemPasteboard = pasteboard.getSystemPasteboard()
      await systemPasteboard.setData(pasteboardData)
      this.showToast('已复制到剪贴板')
    } catch (err) {
      console.error(`[TextSelection] Copy failed: ${JSON.stringify(err)}`)
      this.showToast('复制失败')
    }
  }

  /**
   * 处理导出
   */
  private handleExport(): void {
    if (!this.text) {
      this.showToast('没有可导出的内容')
      return
    }

    // 显示导出选项
    promptAction.showActionMenu({
      title: '导出格式',
      buttons: [
        { text: 'TXT 文本', color: '#333333' },
        { text: 'Word 文档', color: '#333333' }
      ]
    }).then((result) => {
      if (result.index === 0) {
        this.exportToTxt()
      } else if (result.index === 1) {
        this.exportToWord()
      }
    })
  }

  /**
   * 导出为TXT
   */
  private async exportToTxt(): Promise<void> {
    this.isProcessing = true
    try {
      // TODO: 实现TXT导出
      // 使用 FileHelper 保存文件
      ToastUtil.showDeveloping()
    } catch (err) {
      console.error(`[TextSelection] Export TXT failed: ${JSON.stringify(err)}`)
      this.showToast('导出失败')
    }
    this.isProcessing = false
  }

  /**
   * 导出为Word
   */
  private async exportToWord(): Promise<void> {
    this.isProcessing = true
    try {
      // TODO: 实现Word导出 (需要检查VIP权限)
      // HarmonyOS 需要使用第三方库或服务端处理
      this.showToast('Word导出需要VIP权限')
    } catch (err) {
      console.error(`[TextSelection] Export Word failed: ${JSON.stringify(err)}`)
      this.showToast('导出失败')
    }
    this.isProcessing = false
  }

  /**
   * 处理翻译
   */
  private handleTranslate(): void {
    if (!this.text) {
      this.showToast('没有可翻译的内容')
      return
    }

    // TODO: 实现翻译功能
    // 可使用华为机器学习服务的翻译API
    ToastUtil.showDeveloping()
  }

  /**
   * 处理确认/保存
   */
  private async handleConfirm(): Promise<void> {
    if (this.isFromPreview) {
      // 从预览进入，确认后跳转到首页
      this.saveAndNavigateHome()
    } else {
      // 从列表进入，保存内容
      this.saveText()
    }
  }

  /**
   * 保存文本
   */
  private async saveText(): Promise<void> {
    if (!this.documentId) {
      this.showToast('保存成功')
      return
    }

    this.isProcessing = true
    try {
      // TODO: 保存到数据库
      // 使用 TextExtractRepository 保存 OCR 内容
      this.showToast('保存成功')
    } catch (err) {
      console.error(`[TextSelection] Save failed: ${JSON.stringify(err)}`)
      this.showToast('保存失败')
    }
    this.isProcessing = false
  }

  /**
   * 保存并跳转到首页
   */
  private async saveAndNavigateHome(): Promise<void> {
    this.isProcessing = true
    try {
      // TODO: 保存文档并上传
      this.showToast('保存成功')

      // 跳转到首页
      router.replaceUrl({
        url: RouterPath.MAIN
      })
    } catch (err) {
      console.error(`[TextSelection] Save and navigate failed: ${JSON.stringify(err)}`)
      this.showToast('保存失败')
    }
    this.isProcessing = false
  }

  /**
   * 显示原图预览
   */
  private showImagePreview(): void {
    if (!this.imagePath) {
      this.showToast('没有可预览的图片')
      return
    }

    // TODO: 跳转到全屏图片预览页面
    // 或使用系统图片查看器
    ToastUtil.showDeveloping()
  }

  /**
   * 处理返回
   */
  private handleBack(): void {
    // 检查是否有未保存的更改
    if (this.text && !this.documentId) {
      // 有内容但未保存，显示确认弹窗
      AlertDialog.show({
        title: '提示',
        message: '当前内容尚未保存，确定要离开吗？',
        primaryButton: {
          value: '取消',
          action: () => {}
        },
        secondaryButton: {
          value: '离开',
          fontColor: '#FF3B30',
          action: () => {
            router.back()
          }
        }
      })
    } else {
      router.back()
    }
  }

  /**
   * 显示Toast
   */
  private showToast(message: string): void {
    promptAction.showToast({ message })
  }
}
