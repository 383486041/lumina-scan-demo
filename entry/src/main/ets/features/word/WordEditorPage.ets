/**
 * Word 编辑器页面
 * 全屏独立页面，支持段落和表格单元格的文本编辑
 * 对应 Android WordEditorActivity + WordPaginatedEditorScreen
 */
import { router } from '@kit.ArkUI'
import { display } from '@kit.ArkUI'
import { ToastUtil } from '../../common/components/ToastUtil'
import { LoginSheetController, LoginBottomSheet } from '../../features/auth/LoginBottomSheet'
import { requireLoginThen } from '../../common/auth/LoginGuard'
import {
  WordPaginatedDocument,
  WordPaginatedParagraph,
  WordPaginatedTable,
  WordPaginatedPage,
  ptToVp,
  paragraphWithNewText,
  tableWithCellText
} from './WordPaginatedModels'
import { wordPaginatedService } from './WordPaginatedService'
import { WordPageView } from './WordPageView'
import { featureQuotaManager } from '../../services/FeatureQuotaManager'

interface WordEditorParams {
  documentId?: string
  documentTitle?: string
}

@Entry
@Component
struct WordEditorPage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @State document: WordPaginatedDocument | null = null
  @State isLoading: boolean = true
  @State isSaving: boolean = false
  @State hasUnsavedChanges: boolean = false
  @State currentPageIndex: number = 0
  @State activeBlockId: string = ''
  @State activeCellId: string = ''
  @State screenWidth: number = 360
  @State renderVersion: number = 0

  private documentId: string = ''
  private documentTitle: string = ''
  private swiperController: SwiperController = new SwiperController()
  private hasPendingRenderRefresh: boolean = false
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

  aboutToAppear(): void {
    this.loginSheet.bindDialogOpener(() => { this.loginDialog.open() })
    featureQuotaManager.showVipInterceptPopup('word_editor', false).catch((err: Error) => {
      console.error(`[WordEditorPage] showVipInterceptPopup failed: ${err.message}`)
    })
    const params = router.getParams() as WordEditorParams
    if (params?.documentId) {
      this.documentId = params.documentId
    }
    if (params?.documentTitle) {
      this.documentTitle = params.documentTitle
    }
    try {
      const d = display.getDefaultDisplaySync()
      this.screenWidth = px2vp(d.width)
    } catch (_e) {
      this.screenWidth = 360
    }
    void this.loadDocument()
  }

  build() {
    Column() {
      // 顶栏
      this.TopBar()

      if (this.isLoading) {
        this.LoadingView()
      } else if (!this.document) {
        this.ErrorView()
      } else {
        // 文档编辑区
        Stack({ alignContent: Alignment.Bottom }) {
          Column() {
            Swiper(this.swiperController) {
              ForEach(this.document!.pages, (page: WordPaginatedPage, index: number) => {
                this.EditablePageContainer(index)
              }, (_page: WordPaginatedPage, index: number) => `ep_v${this.renderVersion}_${index}`)
            }
            .width('100%')
            .layoutWeight(1)
            .indicator(false)
            .index(this.currentPageIndex)
            .onChange((index: number) => {
              this.currentPageIndex = index
              this.endAllEditing()
            })

            // 页码栏
            Row() {
              Text(`${this.currentPageIndex + 1} / ${this.document!.pages.length}`)
                .fontSize(13)
                .fontColor('#666666')
            }
            .width('100%')
            .height(32)
            .justifyContent(FlexAlign.Center)
            .backgroundColor('#F5F5F5')
          }
          .width('100%')
          .height('100%')

          // 浮动编辑工具栏
          if (this.activeBlockId || this.activeCellId) {
            this.FloatingToolbar()
          }
        }
        .layoutWeight(1)
        .backgroundColor('#E8E8E8')
      }

      // 保存遮罩
      if (this.isSaving) {
        this.SavingOverlay()
      }
    }
    .width('100%')
    .height('100%')
    .padding({ top: this.topSafeHeight })
    .backgroundColor('#FFFFFF')
  }

  // ==================== 顶栏 ====================

  @Builder
  TopBar() {
    Row() {
      Image($r('app.media.ic_back'))
        .width(24)
        .height(24)
        .margin({ left: 16 })
        .onClick(() => this.handleBack())

      Text(this.documentTitle || 'Word 编辑')
        .fontSize(17)
        .fontWeight(FontWeight.Medium)
        .fontColor('#1F1F1F')
        .maxLines(1)
        .textOverflow({ overflow: TextOverflow.Ellipsis })
        .layoutWeight(1)
        .margin({ left: 12, right: 12 })

      Button('保存')
        .fontSize(14)
        .fontWeight(FontWeight.Medium)
        .fontColor(this.hasUnsavedChanges ? '#FFFFFF' : '#999999')
        .backgroundColor(this.hasUnsavedChanges ? '#2979FF' : '#F0F0F0')
        .borderRadius(16)
        .height(32)
        .padding({ left: 16, right: 16 })
        .margin({ right: 16 })
        .enabled(this.hasUnsavedChanges && !this.isSaving)
        .onClick(() => {
          void this.saveDocument()
        })
    }
    .width('100%')
    .height(56)
    .backgroundColor('#FFFFFF')
    .shadow({ radius: 2, color: '#1A000000', offsetY: 1 })
  }

  // ==================== 文档页面 ====================

  @Builder
  EditablePageContainer(pageIndex: number) {
    Scroll() {
      Column() {
        WordPageView({
          document: this.document!,
          page: this.document!.pages[pageIndex],
          scaleFactor: this.calcScaleFactor(),
          editable: true,
          activeBlockId: this.activeBlockId,
          activeCellId: this.activeCellId,
          onParagraphClick: (blockId: string) => {
            this.startParagraphEdit(blockId)
          },
          onCellClick: (blockId: string, rowIndex: number, cellIndex: number) => {
            this.startCellEdit(blockId, rowIndex, cellIndex)
          },
          onParagraphTextChange: (blockId: string, text: string) => {
            this.updateParagraphText(blockId, text)
          },
          onCellTextChange: (blockId: string, rowIndex: number, cellIndex: number, text: string) => {
            this.updateCellText(blockId, rowIndex, cellIndex, text)
          }
        })
          .shadow({ radius: 4, color: '#26000000', offsetY: 1 })
      }
      .padding(8)
      .alignItems(HorizontalAlign.Center)
    }
    .width('100%')
    .height('100%')
    .scrollable(ScrollDirection.Vertical)
    .scrollBar(BarState.Auto)
    .edgeEffect(EdgeEffect.Spring)
    .onClick(() => {
      // 点击页面空白区域结束编辑
      this.endAllEditing()
    })
  }

  // ==================== 浮动工具栏 ====================

  @Builder
  FloatingToolbar() {
    Row() {
      this.ToolbarIconButton($r('app.media.ic_edit1'), '完成', () => {
        this.endAllEditing()
      })
    }
    .width('100%')
    .height(48)
    .justifyContent(FlexAlign.End)
    .padding({ left: 16, right: 16 })
    .backgroundColor('#FFFFFF')
    .shadow({ radius: 4, color: '#1A000000', offsetY: -2 })
  }

  @Builder
  ToolbarIconButton(icon: Resource, label: string, onClick: () => void) {
    Row() {
      Image(icon)
        .width(20)
        .height(20)
      Text(label)
        .fontSize(13)
        .fontColor('#2979FF')
        .fontWeight(FontWeight.Medium)
        .margin({ left: 4 })
    }
    .height(36)
    .padding({ left: 12, right: 12 })
    .borderRadius(18)
    .backgroundColor('#EAF1FF')
    .onClick(onClick)
  }

  // ==================== 状态视图 ====================

  @Builder
  LoadingView() {
    Column() {
      LoadingProgress().width(40).height(40)
      Text('正在加载文档...').fontSize(14).fontColor('#666666').margin({ top: 12 })
    }
    .layoutWeight(1)
    .width('100%')
    .justifyContent(FlexAlign.Center)
    .alignItems(HorizontalAlign.Center)
  }

  @Builder
  ErrorView() {
    Column() {
      Text('文档加载失败').fontSize(16).fontColor('#999999')
      Button('重试')
        .fontSize(14).fontColor('#2979FF').backgroundColor('#EAF1FF').borderRadius(20)
        .margin({ top: 16 })
        .onClick(() => { void this.loadDocument() })
    }
    .layoutWeight(1)
    .width('100%')
    .justifyContent(FlexAlign.Center)
    .alignItems(HorizontalAlign.Center)
  }

  @Builder
  SavingOverlay() {
    Stack() {
      Column().width('100%').height('100%').backgroundColor('#66000000')
      Column() {
        LoadingProgress().width(40).height(40).color(Color.White)
        Text('正在保存...').fontSize(14).fontColor(Color.White).margin({ top: 8 })
      }
    }
    .width('100%')
    .height('100%')
    .position({ x: 0, y: 0 })
  }

  // ==================== 业务逻辑 ====================

  private async loadDocument(): Promise<void> {
    this.isLoading = true
    try {
      const doc = await wordPaginatedService.fetchDocument(this.documentId)
      this.applyDocumentSnapshot(doc)
      console.info(`[WordEditorPage] loaded, pages=${doc.pages.length}`)
    } catch (err) {
      console.error(`[WordEditorPage] load failed: ${(err as Error).message}`)
      ToastUtil.show('文档加载失败')
    } finally {
      this.isLoading = false
    }
  }

  private async saveDocument(): Promise<void> {
    if (!this.document || this.isSaving) {
      return
    }
    await requireLoginThen(async () => {
      this.endAllEditing()
      this.isSaving = true
      try {
        await wordPaginatedService.saveDocument(this.documentId, this.document!)
        await this.refreshDocumentAfterSave()
        this.hasUnsavedChanges = false
        ToastUtil.show('保存成功')
        // 后台触发导出刷新 DOCX 文件
        wordPaginatedService.exportDocument(this.documentId).catch((err: Error) => {
          console.warn(`[WordEditorPage] export failed: ${err.message}`)
        })
      } catch (err) {
        console.error(`[WordEditorPage] save failed: ${(err as Error).message}`)
        ToastUtil.show('保存失败，请重试')
      } finally {
        this.isSaving = false
      }
    }, this.loginSheet)
  }

  private startParagraphEdit(blockId: string): void {
    if (this.activeBlockId === blockId) {
      return
    }
    this.endAllEditing()
    this.activeBlockId = blockId
    this.activeCellId = ''
  }

  private startCellEdit(blockId: string, rowIndex: number, cellIndex: number): void {
    const cellId = `${blockId}:${rowIndex}:${cellIndex}`
    if (this.activeCellId === cellId) {
      return
    }
    this.endAllEditing()
    this.activeCellId = cellId
    this.activeBlockId = ''
  }

  private endAllEditing(): void {
    this.activeBlockId = ''
    this.activeCellId = ''
    this.flushRenderRefreshIfNeeded()
  }

  private updateParagraphText(blockId: string, text: string): void {
    if (!this.document) {
      return
    }
    const block = this.document!.getBlock(blockId)
    if (!block || block.type === 'table') {
      return
    }
    const para = block as WordPaginatedParagraph
    const newPara = paragraphWithNewText(para, text)
    this.document = this.document!.updateParagraph(blockId, newPara)
    this.hasUnsavedChanges = true
    this.hasPendingRenderRefresh = true
  }

  private updateCellText(blockId: string, rowIndex: number, cellIndex: number, text: string): void {
    if (!this.document) {
      return
    }
    const block = this.document!.getBlock(blockId)
    if (!block || block.type !== 'table') {
      return
    }
    const table = block as WordPaginatedTable
    const newTable = tableWithCellText(table, rowIndex, cellIndex, text)
    this.document = this.document!.updateTable(blockId, newTable)
    this.hasUnsavedChanges = true
    this.hasPendingRenderRefresh = true
  }

  private handleBack(): void {
    if (this.hasUnsavedChanges) {
      AlertDialog.show({
        title: '未保存的修改',
        message: '当前有未保存的修改，是否保存？',
        primaryButton: {
          value: '不保存',
          fontColor: '#999999',
          action: () => {
            router.back({ url: '', params: { wordEdited: false } })
          }
        },
        secondaryButton: {
          value: '保存',
          fontColor: '#2979FF',
          action: () => {
            void this.saveAndBack()
          }
        }
      })
    } else {
      router.back()
    }
  }

  private async saveAndBack(): Promise<void> {
    await this.saveDocument()
    if (!this.hasUnsavedChanges) {
      router.back({ url: '', params: { wordEdited: true } })
    }
  }

  private calcScaleFactor(): number {
    const pageWidthVp = ptToVp(this.document!.meta.pageWidth)
    const availableWidth = this.screenWidth - 16
    if (pageWidthVp <= 0) {
      return 1
    }
    return Math.min(availableWidth / pageWidthVp, 1)
  }

  private applyDocumentSnapshot(doc: WordPaginatedDocument): void {
    this.document = doc
    if (doc.pages.length === 0) {
      this.currentPageIndex = 0
    } else if (this.currentPageIndex >= doc.pages.length) {
      this.currentPageIndex = doc.pages.length - 1
    }
    this.renderVersion++
    this.hasPendingRenderRefresh = false
  }

  private flushRenderRefreshIfNeeded(): void {
    if (!this.hasPendingRenderRefresh) {
      return
    }
    this.renderVersion++
    this.hasPendingRenderRefresh = false
  }

  private async refreshDocumentAfterSave(): Promise<void> {
    try {
      const latestDoc = await wordPaginatedService.fetchDocument(this.documentId)
      this.applyDocumentSnapshot(latestDoc)
      console.info(`[WordEditorPage] refreshed after save, pages=${latestDoc.pages.length}`)
    } catch (err) {
      console.warn(`[WordEditorPage] refresh after save failed: ${(err as Error).message}`)
      this.flushRenderRefreshIfNeeded()
    }
  }
}
