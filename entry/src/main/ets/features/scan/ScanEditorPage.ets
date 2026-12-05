/**
 * 扫描编辑页面
 * 文档扫描首期迁移版：按页滤镜、旋转、删页、排序、增页、保存
 */
import { common } from '@kit.AbilityKit'
import { router } from '@kit.ArkUI'
import { ToastUtil } from '../../common/components/ToastUtil'
import { RouterPath } from '../../common/router/RouterPath'
import { DocType, DocumentModel, DocumentSource, FilterMode, generateId } from '../../models/index'
import { documentService } from '../../services/DocumentService'
import { featureQuotaManager } from '../../services/FeatureQuotaManager'
import { sessionManager } from '../../services/SessionManager'
import { ImagePicker } from '../../utils/ImagePicker'
import { LoginSheetController, LoginBottomSheet } from '../auth/LoginBottomSheet'
import { FilterProcessor } from './FilterProcessor'
import { scanDocumentService, ScanSavePageInput } from './ScanDocumentService'

interface EditorPageItem {
  id: string
  sourcePath: string
  filterMode: FilterMode
  rotation: number
}

type ScanSource = 'camera' | 'album' | 'pdf'

@Entry
@Component
struct ScanEditorPage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @State pageItems: EditorPageItem[] = []
  @State currentIndex: number = 0
  @State isProcessing: boolean = false
  @State source: ScanSource = 'camera'

  private context: common.UIAbilityContext | null = null
  private imagePicker: ImagePicker | null = null
  private loginSheetController: LoginSheetController = new LoginSheetController()
  private loginDialog: CustomDialogController = new CustomDialogController({
    builder: LoginBottomSheet({
      closeSheet: () => { this.loginDialog.close() },
      onSuccess: (userInfo) => {
        this.loginSheetController.currentOptions.onSuccess?.(userInfo)
        this.loginDialog.close()
      },
      onDismiss: () => {
        this.loginSheetController.currentOptions.onCancel?.()
      }
    }),
    alignment: DialogAlignment.Bottom,
    customStyle: true,
    autoCancel: true,
    maskColor: '#66000000'
  })
  private documentId: string = ''
  private folderId: string = ''
  private addToExisting: boolean = false

  aboutToAppear(): void {
    this.loginSheetController.bindDialogOpener(() => { this.loginDialog.open() })
    this.context = getContext(this) as common.UIAbilityContext
    this.imagePicker = new ImagePicker(this.context)

    const params = router.getParams() as Record<string, Object>
    if (params?.images) {
      const images = params.images as string[]
      this.pageItems = images.map((path: string): EditorPageItem => this.createEditorPageItem(path))
    }
    if (params?.documentId) {
      this.documentId = params.documentId as string
      this.addToExisting = params.addToExisting as boolean
    }
    if (params?.folderId) {
      this.folderId = params.folderId as string
    }
    if (params?.source) {
      this.source = params.source as ScanSource
    }
    this.showEntryVipInterceptPopup()
  }

  private showEntryVipInterceptPopup(): void {
    featureQuotaManager.showVipInterceptPopup('scan_editor', false).catch((err: Error) => {
      console.error(`[ScanEditorPage] showVipInterceptPopup failed: ${err.message}`)
    })
  }

  private currentPage(): EditorPageItem | undefined {
    return this.pageItems[this.currentIndex]
  }

  private updateCurrentPage(update: Partial<EditorPageItem>): void {
    const current = this.currentPage()
    if (!current) {
      return
    }
    const next = this.pageItems.slice()
    const updated = this.cloneEditorPageItem(current)
    if (update.id !== undefined) {
      updated.id = update.id
    }
    if (update.sourcePath !== undefined) {
      updated.sourcePath = update.sourcePath
    }
    if (update.filterMode !== undefined) {
      updated.filterMode = update.filterMode
    }
    if (update.rotation !== undefined) {
      updated.rotation = update.rotation
    }
    next[this.currentIndex] = updated
    this.pageItems = next
  }

  private applyFilter(mode: FilterMode): void {
    this.updateCurrentPage({
      filterMode: mode
    })
  }

  private rotateCurrentPage(): void {
    const current = this.currentPage()
    if (!current) {
      return
    }
    this.updateCurrentPage({
      rotation: (current.rotation + 90) % 360
    })
    ToastUtil.showShort('已旋转 90°')
  }

  private deleteCurrentPage(): void {
    if (this.pageItems.length <= 1) {
      ToastUtil.warning('至少保留一页')
      return
    }
    const next = this.pageItems.slice()
    next.splice(this.currentIndex, 1)
    this.pageItems = next
    this.currentIndex = Math.max(0, Math.min(this.currentIndex, next.length - 1))
  }

  private async addMorePages(): Promise<void> {
    if (!this.imagePicker) {
      return
    }
    const result = await this.imagePicker.pickFromGallery({
      maxSelectNumber: 20,
      imageOnly: true
    })
    if (!result.success || result.uris.length === 0) {
      if (result.error) {
        ToastUtil.showShort(result.error)
      }
      return
    }

    const appended = result.uris.map((path: string): EditorPageItem => this.createEditorPageItem(path))
    const next = this.pageItems.slice()
    for (let index = 0; index < appended.length; index++) {
      next.push(appended[index])
    }
    this.pageItems = next
    this.currentIndex = next.length - 1
  }

  private moveCurrentPage(offset: number): void {
    const targetIndex = this.currentIndex + offset
    if (targetIndex < 0 || targetIndex >= this.pageItems.length) {
      return
    }
    const next = this.pageItems.slice()
    const current = next[this.currentIndex]
    next[this.currentIndex] = next[targetIndex]
    next[targetIndex] = current
    this.pageItems = next
    this.currentIndex = targetIndex
  }

  private async saveDocument(): Promise<void> {
    if (this.isProcessing || this.pageItems.length === 0) {
      return
    }

    let targetDocument: DocumentModel | null = null
    if (this.documentId) {
      targetDocument = await documentService.getDocumentById(this.documentId)
      if (!targetDocument) {
        ToastUtil.error('目标文档不存在')
        return
      }
      if (targetDocument.docType === DocType.PDF) {
        ToastUtil.warning('PDF 文档不支持追加页面')
        return
      }
    }

    const needCloudSave = this.addToExisting
      ? targetDocument?.source === DocumentSource.CLOUD
      : await sessionManager.isLoggedIn()

    if (needCloudSave && !(await sessionManager.isLoggedIn())) {
      this.loginSheetController.show({
        onSuccess: async () => {
          await this.commitSave(targetDocument)
        }
      })
      return
    }

    await this.commitSave(targetDocument)
  }

  private async commitSave(targetDocument: DocumentModel | null): Promise<void> {
    this.isProcessing = true
    try {
      const result = await scanDocumentService.save({
        pages: this.buildSavePages(),
        documentId: targetDocument?.id || this.documentId || undefined,
        folderId: this.folderId,
        addToExisting: this.addToExisting
      })

      if (false) {
      if (this.addToExisting) {
        ToastUtil.success(result.source === DocumentSource.CLOUD ? '已追加到云端文档' : '已追加到本地文档')
      } else {
        ToastUtil.success(result.source === DocumentSource.CLOUD ? '已保存到云端' : '已保存到本地')
      }
      }
      if (this.addToExisting) {
        // 追加到现有文档：返回原文档详情页，由 onPageShow 触发刷新
        router.back()
      } else {
        router.replaceUrl({
          url: RouterPath.DOCUMENT_DETAIL,
          params: {
            documentId: result.documentId
          }
        })
      }
    } catch (err) {
      const errMsg = err instanceof Error ? err.message : JSON.stringify(err)
      console.error(`[ScanEditor] save failed: ${errMsg}`)
      ToastUtil.error(`保存失败: ${errMsg}`)
    } finally {
      this.isProcessing = false
    }
  }

  private goBack(): void {
    router.back()
  }

  private buildSavePages(): ScanSavePageInput[] {
    return this.pageItems.map((page: EditorPageItem) => {
      const savePage: ScanSavePageInput = {
        sourcePath: page.sourcePath,
        filterMode: page.filterMode,
        rotation: page.rotation
      }
      return savePage
    })
  }

  private createEditorPageItem(path: string): EditorPageItem {
    const item: EditorPageItem = {
      id: generateId(),
      sourcePath: path,
      filterMode: FilterMode.AUTO,
      rotation: 0
    }
    return item
  }

  private cloneEditorPageItem(item: EditorPageItem): EditorPageItem {
    const cloned: EditorPageItem = {
      id: item.id,
      sourcePath: item.sourcePath,
      filterMode: item.filterMode,
      rotation: item.rotation
    }
    return cloned
  }
  build() {
    Stack() {
      Column() {
        Row() {
          Image($r('app.media.ic_back'))
            .width(24)
            .height(24)
            .onClick(() => this.goBack())

          Column() {
            Text(this.addToExisting ? '继续添加' : '编辑文档')
              .fontSize(17)
              .fontWeight(FontWeight.Bold)
              .fontColor('#111315')
            Text(`${this.currentIndex + 1}/${Math.max(1, this.pageItems.length)}`)
              .fontSize(11)
              .fontColor('#6F767E')
              .margin({ top: 4 })
          }
          .layoutWeight(1)
          .alignItems(HorizontalAlign.Center)

          Text('完成')
            .fontSize(15)
            .fontWeight(FontWeight.Medium)
            .fontColor('#2B6DF8')
            .onClick(() => this.saveDocument())
        }
        .width('100%')
        .height(56)
        .padding({ left: 16, right: 16 })
        .backgroundColor(Color.White)

        Stack() {
          if (this.pageItems.length > 0) {
            Image(this.pageItems[this.currentIndex].sourcePath)
              .width('100%')
              .height('100%')
              .objectFit(ImageFit.Contain)
              .rotate({ angle: this.pageItems[this.currentIndex].rotation })
          } else {
            Text('暂无页面')
              .fontSize(16)
              .fontColor('#999999')
          }
        }
        .width('100%')
        .layoutWeight(1)
        .backgroundColor('#F2F4F7')

        Column() {
          List({ space: 12 }) {
            ForEach(FilterProcessor.getAllModes(), (mode: FilterMode) => {
              ListItem() {
                Column() {
                  Stack() {
                    Image(this.pageItems.length > 0 ? this.pageItems[this.currentIndex].sourcePath : '')
                      .width(56)
                      .height(72)
                      .objectFit(ImageFit.Cover)
                      .borderRadius(10)
                      .rotate({ angle: this.pageItems.length > 0 ? this.pageItems[this.currentIndex].rotation : 0 })
                    if (this.pageItems.length > 0 && this.pageItems[this.currentIndex].filterMode === mode) {
                      Row()
                        .width('100%')
                        .height('100%')
                        .border({ width: 2, color: '#2B6DF8' })
                        .borderRadius(10)
                    }
                  }
                  Text(FilterProcessor.getFilterName(mode))
                    .fontSize(11)
                    .fontColor(this.pageItems.length > 0 && this.pageItems[this.currentIndex].filterMode === mode ? '#2B6DF8' : '#6F767E')
                    .margin({ top: 6 })
                }
                .onClick(() => this.applyFilter(mode))
              }
            })
          }
          .listDirection(Axis.Horizontal)
          .width('100%')
          .height(110)
          .padding({ left: 16, right: 16, top: 12 })
          .scrollBar(BarState.Off)

          Divider().color('#EEF1F4')

          List({ space: 8 }) {
            ForEach(this.pageItems, (page: EditorPageItem, index: number) => {
              ListItem() {
                Stack() {
                  Image(page.sourcePath)
                    .width(56)
                    .height(72)
                    .objectFit(ImageFit.Cover)
                    .borderRadius(10)
                    .rotate({ angle: page.rotation })
                  if (this.currentIndex === index) {
                    Row()
                      .width('100%')
                      .height('100%')
                      .border({ width: 2, color: '#2B6DF8' })
                      .borderRadius(10)
                  }
                }
                .onClick(() => {
                  this.currentIndex = index
                })
              }
            })
          }
          .listDirection(Axis.Horizontal)
          .width('100%')
          .height(88)
          .padding({ left: 16, right: 16, top: 12, bottom: 6 })
          .scrollBar(BarState.Off)

          Row() {
            this.ToolButton('增页', () => this.addMorePages())
            this.ToolButton('旋转', () => this.rotateCurrentPage())
            this.ToolButton('前移', () => this.moveCurrentPage(-1))
            this.ToolButton('后移', () => this.moveCurrentPage(1))
            this.ToolButton('删除', () => this.deleteCurrentPage())
          }
          .width('100%')
          .padding({ left: 10, right: 10, top: 12, bottom: 18 })
        }
        .width('100%')
        .backgroundColor(Color.White)
      }
      .width('100%')
      .height('100%')
      .backgroundColor('#F2F4F7')

      if (this.isProcessing) {
        Column() {
          LoadingProgress()
            .width(42)
            .height(42)
            .color(Color.White)
          Text('正在保存...')
            .fontSize(13)
            .fontColor(Color.White)
            .margin({ top: 14 })
        }
        .width('100%')
        .height('100%')
        .backgroundColor('#00000066')
        .position({ x: 0, y: 0 })
        .justifyContent(FlexAlign.Center)
        .alignItems(HorizontalAlign.Center)
      }
    }
    .width('100%')
    .height('100%')
    .padding({ top: this.topSafeHeight })
    .backgroundColor('#F2F4F7')
  }

  @Builder
  ToolButton(label: string, onClick: () => void) {
    Column() {
      Text(label)
        .fontSize(12)
        .fontColor('#1A1D1F')
        .fontWeight(FontWeight.Medium)
    }
    .layoutWeight(1)
    .height(42)
    .justifyContent(FlexAlign.Center)
    .alignItems(HorizontalAlign.Center)
    .backgroundColor('#F4F6F8')
    .borderRadius(14)
    .margin({ left: 6, right: 6 })
    .onClick(onClick)
  }
}
