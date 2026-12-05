/**
 * 页面管理页面
 * 支持拖拽排序、多页文档删除和单页提取文字
 * 严格对标 ktt-android PageManagementActivity.kt
 */
import { router } from '@kit.ArkUI'
import { ToastUtil } from '../../common/components/ToastUtil'
import { RouterPath } from '../../common/router/RouterPath'
import { documentService } from '../../services/DocumentService'

interface PageRouteItem {
  id: string
  rawImagePath: string
  displayImagePath: string
  rawThumbPath?: string
  displayThumbPath?: string
  order: number
  cloudId?: number
}

interface RouterParams {
  documentId?: string
  pages?: PageRouteItem[]
}

interface PageItem extends PageRouteItem {
  selected: boolean
}

@Entry
@Component
struct PageManagementPage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @State documentId: string = ''
  @State pages: PageItem[] = []
  @State selectedCount: number = 0
  @State isDeleting: boolean = false
  @State orderChanged: boolean = false

  aboutToAppear(): void {
    const params = router.getParams() as RouterParams
    if (params?.documentId) {
      this.documentId = params.documentId
    }
    if (params?.pages) {
      this.pages = params.pages.map((page: PageRouteItem): PageItem => {
        return {
          id: page.id,
          rawImagePath: page.rawImagePath,
          displayImagePath: page.displayImagePath,
          rawThumbPath: page.rawThumbPath,
          displayThumbPath: page.displayThumbPath,
          order: page.order,
          cloudId: page.cloudId,
          selected: false
        }
      })
    }
  }

  build() {
    Column() {
      this.TitleBar()

      if (this.pages.length > 0) {
        Grid() {
          ForEach(this.pages, (page: PageItem, index: number) => {
            GridItem() {
              this.PageCard(page, index)
            }
          }, (page: PageItem) => `${page.id}_${page.selected}`)
        }
        .columnsTemplate('1fr 1fr 1fr')
        .columnsGap(8)
        .rowsGap(8)
        .padding(16)
        .layoutWeight(1)
        .editMode(true)
        .onItemDragStart((event: ItemDragInfo, itemIndex: number) => {
          console.info(`[PageMgmt] Drag start: index=${itemIndex}`)
          return this.DragPreview
        })
        .onItemDrop((event: ItemDragInfo, itemIndex: number, insertIndex: number, isSuccess: boolean) => {
          console.info(`[PageMgmt] Drop: from=${itemIndex}, to=${insertIndex}, success=${isSuccess}`)
          if (isSuccess && insertIndex >= 0 && itemIndex !== insertIndex) {
            const dragItem = this.pages.splice(itemIndex, 1)[0]
            this.pages.splice(insertIndex, 0, dragItem)
            for (let i = 0; i < this.pages.length; i++) {
              this.pages[i].order = i
            }
            this.pages = [...this.pages]
            this.orderChanged = true
          }
        })
      } else {
        this.EmptyView()
      }

      this.BottomBar()
    }
    .width('100%')
    .height('100%')
    .backgroundColor('#F5F5F5')
  }

  @Builder
  DragPreview() {
    Column() {
      Column()
        .width(72)
        .height(96)
        .backgroundColor('#E0E0E0')
        .borderRadius(8)
    }
    .shadow({ radius: 8, color: '#40000000', offsetX: 0, offsetY: 2 })
  }

  @Builder
  TitleBar() {
    Row() {
      Image($r('app.media.ic_back'))
        .width(24)
        .height(24)
        .opacity(0.6)
        .onClick(() => router.back())

      Text('页面管理')
        .fontSize(18)
        .fontWeight(FontWeight.Medium)
        .fontColor('#333333')
        .margin({ left: 16 })

      Blank()

      Text(this.isAllSelected() ? '取消全选' : '全选')
        .fontSize(14)
        .fontColor('#007AFF')
        .opacity(this.pages.length > 0 ? 1 : 0.4)
        .onClick(() => this.toggleSelectAll())
    }
    .width('100%')
    .height(this.topSafeHeight + 56)
    .padding({ left: 16, right: 16, top: this.topSafeHeight })
    .backgroundColor(Color.White)
  }

  @Builder
  PageCard(page: PageItem, index: number) {
    Stack({ alignContent: Alignment.TopEnd }) {
      Column() {
        Image(page.displayThumbPath || page.displayImagePath)
          .width('100%')
          .aspectRatio(0.75)
          .objectFit(ImageFit.Cover)
          .borderRadius(8)
          .backgroundColor('#F0F0F0')
          .draggable(false)

        Text(`${index + 1}`)
          .fontSize(12)
          .fontColor('#666666')
          .margin({ top: 4 })
      }
      .width('100%')

      // 选中状态指示器
      if (page.selected) {
        Stack({ alignContent: Alignment.Center }) {
          Circle()
            .width(24)
            .height(24)
            .fill('#007AFF')

          Image($r('app.media.ic_add'))
            .width(14)
            .height(14)
            .fillColor(Color.White)
            .rotate({ angle: 45 })
            .draggable(false)
        }
        .margin(4)
      } else {
        Circle()
          .width(24)
          .height(24)
          .stroke('#CCCCCC')
          .strokeWidth(2)
          .fill(Color.White)
          .margin(4)
      }
    }
    .width('100%')
    .onClick(() => {
      console.info(`[PageMgmt] PageCard clicked index=${index}, selected=${page.selected}`)
      this.toggleSelect(index)
    })
  }

  @Builder
  BottomBar() {
    // 不使用子 @Builder（参数非响应式），直接内联以确保 @State 变更触发 UI 刷新
    Row() {
      Column() {
        Image($r('app.media.ic_delete')).width(24).height(24)
          .opacity(this.selectedCount > 0 && !this.isDeleting ? 0.8 : 0.3)
        Text('删除').fontSize(11).margin({ top: 4 })
          .fontColor(this.selectedCount > 0 && !this.isDeleting ? '#333333' : '#CCCCCC')
      }
      .layoutWeight(1)
      .onClick(() => this.deleteSelected())

      Column() {
        Image($r('app.media.ic_edit')).width(24).height(24)
          .opacity(this.selectedCount === 1 ? 0.8 : 0.3)
        Text('提取文字').fontSize(11).margin({ top: 4 })
          .fontColor(this.selectedCount === 1 ? '#333333' : '#CCCCCC')
      }
      .layoutWeight(1)
      .onClick(() => this.extractText())

      Column() {
        Image($r('app.media.ic_add')).width(24).height(24).opacity(0.8)
        Text('完成').fontSize(11).margin({ top: 4 }).fontColor('#333333')
      }
      .layoutWeight(1)
      .onClick(() => this.finishAndGoBack())
    }
    .width('100%')
    .height(64)
    .padding({ left: 16, right: 16 })
    .backgroundColor(Color.White)
  }

  @Builder
  EmptyView() {
    Column() {
      Image($r('app.media.ic_empty_default'))
        .width(80)
        .height(80)
        .opacity(0.3)

      Text('暂无页面')
        .fontSize(14)
        .fontColor('#999999')
        .margin({ top: 16 })
    }
    .width('100%')
    .layoutWeight(1)
    .justifyContent(FlexAlign.Center)
    .alignItems(HorizontalAlign.Center)
  }

  // ========== 选择逻辑 ==========

  private toggleSelect(index: number): void {
    console.info(`[PageMgmt] toggleSelect index=${index}, pagesLen=${this.pages.length}`)
    if (index < 0 || index >= this.pages.length) {
      console.warn(`[PageMgmt] toggleSelect index out of range!`)
      return
    }
    const oldSelected = this.pages[index].selected
    console.info(`[PageMgmt] toggleSelect id=${this.pages[index].id}, old=${oldSelected}, new=${!oldSelected}`)
    this.pages[index] = {
      id: this.pages[index].id,
      rawImagePath: this.pages[index].rawImagePath,
      displayImagePath: this.pages[index].displayImagePath,
      rawThumbPath: this.pages[index].rawThumbPath,
      displayThumbPath: this.pages[index].displayThumbPath,
      order: this.pages[index].order,
      cloudId: this.pages[index].cloudId,
      selected: !this.pages[index].selected
    }
    this.pages = [...this.pages]
    this.updateSelectedCount()
    console.info(`[PageMgmt] after toggleSelect: selectedCount=${this.selectedCount}, canDel=${this.selectedCount > 0 && !this.isDeleting}`)
  }

  private toggleSelectAll(): void {
    if (this.pages.length === 0) {
      return
    }
    const nextSelected = !this.isAllSelected()
    for (let index = 0; index < this.pages.length; index++) {
      this.pages[index].selected = nextSelected
    }
    this.pages = [...this.pages]
    this.updateSelectedCount()
  }

  private isAllSelected(): boolean {
    return this.pages.length > 0 && this.pages.every((page: PageItem) => page.selected)
  }

  private updateSelectedCount(): void {
    const newCount = this.pages.filter((page: PageItem) => page.selected).length
    console.info(`[PageMgmt] updateSelectedCount: old=${this.selectedCount}, new=${newCount}`)
    this.selectedCount = newCount
  }

  private canDelete(): boolean {
    return this.selectedCount > 0 && !this.isDeleting
  }

  private canExtractText(): boolean {
    return this.selectedCount === 1
  }

  // ========== 删除 ==========

  private deleteSelected(): void {
    console.info(`[PageMgmt] deleteSelected called: selectedCount=${this.selectedCount}, docId=${this.documentId}, isDeleting=${this.isDeleting}`)
    if (!this.documentId) {
      ToastUtil.error('缺少文档信息')
      return
    }
    if (!this.canDelete()) {
      return
    }
    if (this.selectedCount >= this.pages.length) {
      ToastUtil.warning('至少保留一页')
      return
    }

    AlertDialog.show({
      title: '确认删除',
      message: `确定删除选中的 ${this.selectedCount} 页吗？`,
      primaryButton: {
        value: '取消',
        action: () => {
        }
      },
      secondaryButton: {
        value: '删除',
        fontColor: '#FF3B30',
        action: () => {
          this.performDelete()
        }
      }
    })
  }

  private async performDelete(): Promise<void> {
    this.isDeleting = true
    try {
      const selectedIds = this.pages
        .filter((page: PageItem) => page.selected)
        .map((page: PageItem) => page.id)
      await documentService.deletePages(this.documentId, selectedIds)
      this.pages = this.pages.filter((page: PageItem) => !page.selected)
      for (let index = 0; index < this.pages.length; index++) {
        this.pages[index].order = index
        this.pages[index].selected = false
      }
      this.pages = [...this.pages]
      this.updateSelectedCount()
      ToastUtil.success('已删除')
    } catch (err) {
      console.error(`[PageManagementPage] delete pages failed: ${JSON.stringify(err)}`)
      ToastUtil.error('删除失败')
    } finally {
      this.isDeleting = false
    }
  }

  // ========== 完成 & 排序持久化 ==========

  private async finishAndGoBack(): Promise<void> {
    if (this.orderChanged && this.documentId) {
      try {
        const orderedPageIds = this.pages.map((page: PageItem) => page.id)
        const orderedCloudIds = this.pages
          .filter((page: PageItem) => page.cloudId !== undefined && page.cloudId !== null)
          .map((page: PageItem) => page.cloudId as number)
        console.info(`[PageMgmt] Saving reorder: pageIds=${orderedPageIds.length}, cloudIds=${orderedCloudIds.length}`)
        await documentService.reorderPages(this.documentId, orderedPageIds, orderedCloudIds)
        ToastUtil.success('排序已保存')
      } catch (err) {
        console.error(`[PageManagementPage] reorder pages failed: ${JSON.stringify(err)}`)
        ToastUtil.error('保存排序失败')
      }
    }
    router.back()
  }

  // ========== 提取文字 ==========

  private extractText(): void {
    if (!this.canExtractText()) {
      ToastUtil.warning('请选择一页后再提取文字')
      return
    }

    const targetPage = this.pages.find((page: PageItem) => page.selected)
    if (!targetPage) {
      return
    }

    router.pushUrl({
      url: RouterPath.TEXT_EXTRACT,
      params: {
        imagePath: targetPage.rawImagePath
      }
    })
  }
}
