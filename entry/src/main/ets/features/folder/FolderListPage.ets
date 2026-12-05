/**
 * 文件夹列表页面
 * 显示所有文件夹，支持创建、重命名、删除
 * 3列网格 + 搜索 + 底部操作栏
 */
import { router } from '@kit.ArkUI'
import { promptAction } from '@kit.ArkUI'
import { RouterPath } from '../../common/router/RouterPath'
import { ToastUtil } from '../../common/components/ToastUtil'
import { folderService, Folder } from '../../services/FolderService'

// 预设颜色
const FOLDER_COLORS: string[] = ['#666666', '#2196F3', '#FF6B35', '#34C759', '#AF52DE']
const FOLDER_COLOR_NAMES: string[] = ['灰色', '蓝色', '橙色', '绿色', '紫色']

@Entry
@Component
struct FolderListPage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @State folders: Folder[] = []
  @State isLoading: boolean = true
  @State isRefreshing: boolean = false
  @State searchText: string = ''
  @State isSelectMode: boolean = false
  @State selectedFolders: Set<string> = new Set()
  // 创建文件夹弹窗状态
  @State showCreatePanel: boolean = false
  @State createFolderName: string = ''
  @State createFolderColor: string = FOLDER_COLORS[0]
  // 重命名弹窗状态
  @State showRenamePanel: boolean = false
  @State renameFolderName: string = ''
  @State renameFolderId: string = ''
  @State isSortAscending: boolean = false
  @State isGridMode: boolean = true

  aboutToAppear(): void {
    this.loadFolders(true)
  }

  onPageShow(): void {
    this.loadFolders(true)
  }

  async loadFolders(forceRefresh: boolean = false): Promise<void> {
    this.isLoading = true
    try {
      this.folders = await folderService.getFolders(forceRefresh)
    } catch (err) {
      console.error(`[FolderListPage] Load folders failed: ${JSON.stringify(err)}`)
      ToastUtil.error('加载失败')
    }
    this.isLoading = false
    this.isRefreshing = false
  }

  getFilteredFolders(): Folder[] {
    const list = this.folders || []
    if (!this.searchText) {
      return list
    }
    return list.filter((folder: Folder) =>
      folder.name.toLowerCase().includes(this.searchText.toLowerCase())
    )
  }

  build() {
    Stack() {
      Column() {
        // 顶部导航栏
        this.TitleBar()

        // 可刷新可滚动区域
        Refresh({ refreshing: $$this.isRefreshing }) {
          Scroll() {
            Column() {
              // 搜索框
              this.SearchBar()

              // Section Header
              this.SectionHeader()

              // Grid or Empty State
              Stack() {
                if (this.isLoading && this.folders.length === 0) {
                  this.LoadingView()
                } else if (this.getFilteredFolders().length === 0) {
                  this.EmptyView()
                } else if (this.isGridMode) {
                  this.FolderGrid()
                } else {
                  this.FolderListView()
                }
              }
              .width('100%')
              .layoutWeight(1)
            }
            .width('100%')
            .constraintSize({ minHeight: '100%' })
          }
          .width('100%')
          .layoutWeight(1)
          .scrollBar(BarState.Off)
          .edgeEffect(EdgeEffect.Spring)
        }
        .onRefreshing(() => {
          this.loadFolders(true)
        })
        .layoutWeight(1)
        .width('100%')

        // 底部操作栏
        this.BottomBar()
      }
      .width('100%')
      .height('100%')
      .backgroundColor(Color.White)

      // 创建文件夹弹窗
      if (this.showCreatePanel) {
        this.CreateFolderOverlay()
      }

      // 重命名弹窗
      if (this.showRenamePanel) {
        this.RenameFolderOverlay()
      }
    }
    .width('100%')
    .height('100%')
    .padding({ top: this.topSafeHeight })
  }

  @Builder
  TitleBar() {
    Stack({ alignContent: Alignment.Start }) {
      Row() {
        Text('文件夹管理')
          .fontSize(18)
          .fontWeight(FontWeight.Bold)
          .fontColor('#333333')
      }
      .width('100%')
      .height('100%')
      .justifyContent(FlexAlign.Center)

      Row() {
        Text('返回')
          .fontSize(16)
          .fontColor('#666666')
          .padding({ left: 16, right: 16, top: 12, bottom: 12 })
          .onClick(() => {
            if (this.isSelectMode) {
              this.exitSelectMode()
            } else {
              router.back()
            }
          })
      }
      .height('100%')
      .alignItems(VerticalAlign.Center)
    }
    .width('100%')
    .height(56)
    .backgroundColor(Color.White)
    .shadow({ radius: 2, color: '#1A000000', offsetY: 2 })
    .zIndex(1)
  }

  @Builder
  SearchBar() {
    Row() {
      Row() {
        Image($r('app.media.ic_search'))
          .width(16)
          .height(16)

        TextInput({ text: this.searchText, placeholder: '请输入文件夹名称' })
          .layoutWeight(1)
          .height(40)
          .fontSize(14)
          .fontColor('#333333')
          .placeholderColor('#CCCCCC')
          .backgroundColor(Color.Transparent)
          .margin({ left: 8 })
          .padding(0)
          .onChange((value: string) => {
            this.searchText = value
          })
      }
      .width('100%')
      .height(44)
      .padding({ left: 10, right: 10 })
      .backgroundColor('#F5F5F5')
      .borderRadius(8)
    }
    .width('100%')
    .padding({ left: 16, right: 16 })
    .margin({ top: 8, bottom: 8 })
  }

  @Builder
  SectionHeader() {
    Row() {
      Text('文件夹')
        .layoutWeight(1)
        .fontSize(18)
        .fontWeight(FontWeight.Bold)
        .fontColor('#333333')

      Image($r('app.media.descending_order_sort'))
        .width(28)
        .height(28)
        .padding(4)
        .rotate({ angle: this.isSortAscending ? 180 : 0 })
        .onClick(() => {
          this.isSortAscending = !this.isSortAscending
          this.sortFolders()
        })

      Image(this.isGridMode ? $r('app.media.ic_view_list') : $r('app.media.ic_view_grid'))
        .width(28)
        .height(28)
        .padding(4)
        .margin({ left: 4 })
        .onClick(() => {
          this.isGridMode = !this.isGridMode
        })
    }
    .width('100%')
    .padding({ left: 16, right: 16 })
    .margin({ top: 8, bottom: 8 })
    .alignItems(VerticalAlign.Center)
  }

  @Builder
  LoadingView() {
    Column() {
      LoadingProgress()
        .width(48)
        .height(48)
        .color('#007AFF')
    }
    .width('100%')
    .layoutWeight(1)
    .justifyContent(FlexAlign.Center)
  }

  @Builder
  EmptyView() {
    Column() {
      Image($r('app.media.ic_folder'))
        .width(120)
        .height(120)
        .opacity(0.3)

      Text('暂无文件夹')
        .fontSize(16)
        .fontColor('#999999')
        .margin({ top: 16 })
    }
    .width('100%')
    .layoutWeight(1)
    .justifyContent(FlexAlign.Center)
    .alignItems(HorizontalAlign.Center)
  }

  @Builder
  FolderGrid() {
    Grid() {
      ForEach(this.getFilteredFolders(), (folder: Folder) => {
        GridItem() {
          this.FolderCard(folder)
        }
      }, (folder: Folder) => `${folder.id}_${folder.updatedAt}_${folder.name}`)
    }
    .columnsTemplate('1fr 1fr 1fr')
    .padding({ left: 10, right: 10, bottom: 16 })
    .columnsGap(10)
    .rowsGap(10)
    .width('100%')
  }

  @Builder
  FolderListView() {
    Column() {
      ForEach(this.getFilteredFolders(), (folder: Folder) => {
        Row() {
          Image($r('app.media.ic_folder'))
            .width(40)
            .height(40)
            .margin({ right: 12 })

          Circle()
            .width(8)
            .height(8)
            .fill(folder.color)
            .margin({ right: 8 })

          Column() {
            Text(folder.name)
              .fontSize(15)
              .fontWeight(FontWeight.Medium)
              .fontColor('#333333')
              .maxLines(1)
              .textOverflow({ overflow: TextOverflow.Ellipsis })
            Text(`${folder.documentCount}个文档`)
              .fontSize(12)
              .fontColor('#999999')
              .margin({ top: 2 })
          }
          .layoutWeight(1)
          .alignItems(HorizontalAlign.Start)

          Image($r('app.media.ic_arrow_right'))
            .width(16)
            .height(16)
            .opacity(0.4)
        }
        .width('100%')
        .height(64)
        .padding({ left: 16, right: 16 })
        .backgroundColor(Color.White)
        .borderRadius(8)
        .margin({ bottom: 8 })
        .onClick(() => {
          if (this.isSelectMode) {
            this.toggleFolderSelect(folder.id)
          } else {
            this.openFolder(folder)
          }
        })
        .gesture(
          LongPressGesture()
            .onAction(() => {
              if (!this.isSelectMode) {
                this.enterSelectMode(folder.id)
              }
            })
        )
      }, (folder: Folder) => `${folder.id}_${folder.updatedAt}_${folder.name}`)
    }
    .padding({ left: 10, right: 10, bottom: 16 })
    .width('100%')
  }

  @Builder
  FolderCard(folder: Folder) {
    Column() {
      // 文件夹图标 + 叠加元素（RelativeContainer 精确定位四角）
      RelativeContainer() {
        // 文件夹图标（撑满容器）
        Image($r('app.media.ic_folder'))
          .width('100%')
          .height('100%')
          .id('folderIcon')

        // 左上角：颜色标记点
        Circle()
          .width(10)
          .height(10)
          .fill(folder.color)
          .id('colorDot')
          .alignRules({
            top: { anchor: '__container__', align: VerticalAlign.Top },
            left: { anchor: '__container__', align: HorizontalAlign.Start }
          })
          .margin({ top: 10, left: 10 })

        // 左下角：文档数量
        Text(`${folder.documentCount}个文档`)
          .fontSize(10)
          .fontColor('#666666')
          .id('docCount')
          .alignRules({
            bottom: { anchor: '__container__', align: VerticalAlign.Bottom },
            left: { anchor: '__container__', align: HorizontalAlign.Start }
          })
          .margin({ bottom: 8, left: 14 })

        // 右下角：选择圈（32x32 点击热区）
        Stack() {
          if (this.selectedFolders.has(folder.id)) {
            Circle().width(16).height(16).fill('#2196F3')
            Text('✓').fontSize(10).fontColor(Color.White).fontWeight(FontWeight.Bold)
          } else {
            Circle().width(16).height(16).fill(Color.Transparent).stroke('#CCCCCC').strokeWidth(1.5)
          }
        }
        .width(32)
        .height(32)
        .id('selectCircle')
        .alignRules({
          bottom: { anchor: '__container__', align: VerticalAlign.Bottom },
          right: { anchor: '__container__', align: HorizontalAlign.End }
        })
        .margin({ bottom: 0, right: 0 })
        .onClick(() => { this.toggleFolderSelect(folder.id) })
      }
      .width('100%')
      .aspectRatio(1)
      .padding({ left: 6, right: 6, top: 6 })

      // 文件夹名称
      Text(folder.name)
        .fontSize(14)
        .fontWeight(FontWeight.Bold)
        .fontColor('#333333')
        .maxLines(1)
        .textOverflow({ overflow: TextOverflow.Ellipsis })
        .margin({ top: 8 })
        .textAlign(TextAlign.Center)
        .width('100%')
    }
    .width('100%')
    .onClick(() => {
      if (this.isSelectMode) {
        this.toggleFolderSelect(folder.id)
      } else {
        this.openFolder(folder)
      }
    })
    .gesture(
      LongPressGesture()
        .onAction(() => {
          if (!this.isSelectMode) {
            this.enterSelectMode(folder.id)
          }
        })
    )
  }

  @Builder
  BottomBar() {
    Row() {
      // 删除
      Column() {
        Image($r('app.media.ic_manage_delete1'))
          .width(24)
          .height(24)

        Text('删除')
          .fontSize(10)
          .fontColor('#333333')
          .margin({ top: 4 })
      }
      .layoutWeight(1)
      .justifyContent(FlexAlign.Center)
      .alignItems(HorizontalAlign.Center)
      .opacity(this.selectedFolders.size > 0 ? 1.0 : 0.3)
      .onClick(() => {
        if (this.selectedFolders.size > 0) {
          this.deleteSelectedFolders()
        }
      })

      // 重命名
      Column() {
        Image($r('app.media.ic_edit1'))
          .width(24)
          .height(24)

        Text('重命名')
          .fontSize(10)
          .fontColor('#333333')
          .margin({ top: 4 })
      }
      .layoutWeight(1)
      .justifyContent(FlexAlign.Center)
      .alignItems(HorizontalAlign.Center)
      .opacity(this.canRenameSelectedFolder() ? 1.0 : 0.3)
      .onClick(() => {
        if (this.canRenameSelectedFolder()) {
          const folder = this.getSelectedFolder()
          if (folder) {
            this.openRenamePanel(folder)
          }
        } else if (this.selectedFolders.size === 1) {
          ToastUtil.warning('系统文件夹不能重命名')
        }
      })

      // 新建文件夹
      Column() {
        Image($r('app.media.ic_add'))
          .width(24)
          .height(24)
          .fillColor('#333333')

        Text('新建文件夹')
          .fontSize(10)
          .fontColor('#333333')
          .margin({ top: 4 })
      }
      .layoutWeight(1)
      .justifyContent(FlexAlign.Center)
      .alignItems(HorizontalAlign.Center)
      .onClick(() => this.openCreatePanel())
    }
    .width('100%')
    .padding({ top: 12, bottom: 12 })
    .backgroundColor(Color.White)
    .shadow({ radius: 8, color: '#1A000000', offsetY: -4 })
  }

  // ===== 创建文件夹弹窗 =====

  @Builder
  CreateFolderOverlay() {
    Column() {
      // 半透明遮罩
      Column()
        .width('100%')
        .layoutWeight(1)
        .backgroundColor('#00000060')
        .onClick(() => this.closeCreatePanel())

      // 弹窗内容
      Column() {
        // 标题栏
        Row() {
          Text('取消')
            .fontSize(15)
            .fontColor('#999999')
            .onClick(() => this.closeCreatePanel())

          Text('新建文件夹')
            .fontSize(17)
            .fontWeight(FontWeight.Medium)
            .fontColor('#333333')
            .layoutWeight(1)
            .textAlign(TextAlign.Center)

          Text('创建')
            .fontSize(15)
            .fontColor(this.createFolderName.trim() ? '#007AFF' : '#CCCCCC')
            .onClick(() => {
              if (this.createFolderName.trim()) {
                this.doCreateFolder()
              }
            })
        }
        .width('100%')
        .padding({ left: 16, right: 16, top: 16, bottom: 12 })

        // 分割线
        Divider().color('#F0F0F0')

        // 名称输入框
        Row() {
          TextInput({ text: this.createFolderName, placeholder: '请输入文件夹名称' })
            .layoutWeight(1)
            .height(44)
            .fontSize(15)
            .backgroundColor(Color.Transparent)
            .maxLength(20)
            .onChange((value: string) => {
              this.createFolderName = value
            })

          if (this.createFolderName) {
            Image($r('app.media.ic_close'))
              .width(18)
              .height(18)
              .opacity(0.3)
              .onClick(() => {
                this.createFolderName = ''
              })
          }
        }
        .width('100%')
        .padding({ left: 16, right: 16 })
        .margin({ top: 8 })

        // 字数提示
        Text(`${this.createFolderName.length}/20`)
          .fontSize(12)
          .fontColor('#CCCCCC')
          .width('100%')
          .textAlign(TextAlign.End)
          .padding({ right: 16 })

        Divider().color('#F0F0F0').margin({ top: 4 })

        // 颜色选择
        Column() {
          Text('选择颜色')
            .fontSize(14)
            .fontColor('#666666')
            .margin({ bottom: 12 })
            .width('100%')

          Row() {
            ForEach(FOLDER_COLORS, (color: string, index: number) => {
              Column() {
                Stack() {
                  Circle()
                    .width(40)
                    .height(40)
                    .fill(color)

                  if (this.createFolderColor === color) {
                    Image($r('app.media.ic_add'))
                      .width(16)
                      .height(16)
                      .fillColor(Color.White)
                  }
                }

                Text(FOLDER_COLOR_NAMES[index])
                  .fontSize(11)
                  .fontColor('#999999')
                  .margin({ top: 6 })
              }
              .layoutWeight(1)
              .alignItems(HorizontalAlign.Center)
              .onClick(() => {
                this.createFolderColor = color
              })
            })
          }
          .width('100%')
        }
        .padding({ left: 16, right: 16, top: 16, bottom: 24 })
      }
      .width('100%')
      .backgroundColor(Color.White)
      .borderRadius({ topLeft: 16, topRight: 16 })
    }
    .width('100%')
    .height('100%')
  }

  // ===== 重命名弹窗 =====

  @Builder
  RenameFolderOverlay() {
    Column() {
      Column()
        .width('100%')
        .layoutWeight(1)
        .backgroundColor('#00000060')
        .onClick(() => this.closeRenamePanel())

      Column() {
        // 标题栏
        Row() {
          Text('取消')
            .fontSize(15)
            .fontColor('#999999')
            .onClick(() => this.closeRenamePanel())

          Text('重命名文件夹')
            .fontSize(17)
            .fontWeight(FontWeight.Medium)
            .fontColor('#333333')
            .layoutWeight(1)
            .textAlign(TextAlign.Center)

          Text('确定')
            .fontSize(15)
            .fontColor(this.renameFolderName.trim() ? '#007AFF' : '#CCCCCC')
            .onClick(() => {
              if (this.renameFolderName.trim()) {
                this.doRenameFolder()
              }
            })
        }
        .width('100%')
        .padding({ left: 16, right: 16, top: 16, bottom: 12 })

        Divider().color('#F0F0F0')

        // 名称输入框
        Row() {
          TextInput({ text: this.renameFolderName, placeholder: '请输入新名称' })
            .layoutWeight(1)
            .height(44)
            .fontSize(15)
            .backgroundColor(Color.Transparent)
            .maxLength(20)
            .onChange((value: string) => {
              this.renameFolderName = value
            })

          if (this.renameFolderName) {
            Image($r('app.media.ic_close'))
              .width(18)
              .height(18)
              .opacity(0.3)
              .onClick(() => {
                this.renameFolderName = ''
              })
          }
        }
        .width('100%')
        .padding({ left: 16, right: 16, bottom: 24 })
        .margin({ top: 8 })
      }
      .width('100%')
      .backgroundColor(Color.White)
      .borderRadius({ topLeft: 16, topRight: 16 })
    }
    .width('100%')
    .height('100%')
  }

  // ===== 操作方法 =====

  sortFolders(): void {
    if (this.isSortAscending) {
      this.folders.sort((a: Folder, b: Folder) => a.createdAt - b.createdAt)
    } else {
      this.folders.sort((a: Folder, b: Folder) => b.createdAt - a.createdAt)
    }
    this.folders = [...this.folders]
  }

  enterSelectMode(folderId: string): void {
    this.isSelectMode = true
    const newSet = new Set<string>()
    newSet.add(folderId)
    this.selectedFolders = newSet
  }

  exitSelectMode(): void {
    this.isSelectMode = false
    this.selectedFolders = new Set<string>()
  }

  toggleFolderSelect(folderId: string): void {
    const newSet = new Set<string>(this.selectedFolders)
    if (newSet.has(folderId)) {
      newSet.delete(folderId)
    } else {
      newSet.add(folderId)
    }
    this.selectedFolders = newSet
    // 如果没有选中的，退出选择模式
    if (newSet.size === 0) {
      this.isSelectMode = false
    }
  }

  openFolder(folder: Folder): void {
    router.pushUrl({
      url: RouterPath.FOLDER_DETAIL,
      params: {
        folderId: folder.id,
        folderName: folder.name,
        folderColor: folder.color
      }
    })
  }

  openCreatePanel(): void {
    this.createFolderName = ''
    this.createFolderColor = FOLDER_COLORS[0]
    this.showCreatePanel = true
  }

  closeCreatePanel(): void {
    this.showCreatePanel = false
  }

  async doCreateFolder(): Promise<void> {
    const name = this.createFolderName.trim()
    if (!name) {
      return
    }

    this.closeCreatePanel()

    try {
      await folderService.createFolder(name, undefined, this.createFolderColor)
      ToastUtil.success('文件夹创建成功')
      await this.loadFolders(false)
    } catch (err) {
      console.error(`[FolderListPage] Create folder failed: ${JSON.stringify(err)}`)
      ToastUtil.error('创建失败')
    }
  }

  openRenamePanel(folder: Folder): void {
    if (folder.isSystemFolder) {
      ToastUtil.warning('系统文件夹不能重命名')
      return
    }
    this.renameFolderId = folder.id
    this.renameFolderName = folder.name
    this.showRenamePanel = true
  }

  closeRenamePanel(): void {
    this.showRenamePanel = false
  }

  async doRenameFolder(): Promise<void> {
    const newName = this.renameFolderName.trim()
    if (!newName) {
      return
    }

    this.closeRenamePanel()

    try {
      await folderService.renameFolder(this.renameFolderId, newName)
      ToastUtil.success('重命名成功')
      this.exitSelectMode()
      await this.loadFolders(false)
    } catch (err) {
      console.error(`[FolderListPage] Rename folder failed: ${JSON.stringify(err)}`)
      ToastUtil.error(this.getErrorMessage(err, '重命名失败'))
    }
  }

  deleteSelectedFolders(): void {
    // 检查是否包含系统文件夹
    const hasSystemFolder = Array.from(this.selectedFolders).some((id: string) => {
      const folder = this.folders.find((f: Folder) => f.id === id)
      return folder?.isSystemFolder === true
    })

    if (hasSystemFolder) {
      ToastUtil.warning('系统文件夹不能删除')
      return
    }

    const count = this.selectedFolders.size
    AlertDialog.show({
      title: '确认删除',
      message: `确定要删除选中的 ${count} 个文件夹吗？\n文件夹内的文档将移至未分类。`,
      primaryButton: {
        value: '取消',
        action: () => {}
      },
      secondaryButton: {
        value: '删除',
        fontColor: '#FF3B30',
        action: async () => {
          await this.doDeleteFolders()
        }
      }
    })
  }

  async doDeleteFolders(): Promise<void> {
    try {
      const ids = Array.from(this.selectedFolders)
      for (const id of ids) {
        await folderService.deleteFolder(id)
      }
      ToastUtil.success('删除成功')
      this.exitSelectMode()
      await this.loadFolders(false)
    } catch (err) {
      console.error(`[FolderListPage] Delete folders failed: ${JSON.stringify(err)}`)
      ToastUtil.error('删除失败')
    }
  }

  private getSelectedFolder(): Folder | undefined {
    if (this.selectedFolders.size !== 1) {
      return undefined
    }
    const folderId = Array.from(this.selectedFolders)[0]
    return this.folders.find((folder: Folder) => folder.id === folderId)
  }

  private canRenameSelectedFolder(): boolean {
    const folder = this.getSelectedFolder()
    return folder !== undefined && !folder.isSystemFolder
  }

  private getErrorMessage(err: Object, fallback: string): string {
    if (err instanceof Error) {
      return err.message ? err.message : fallback
    }
    const record = err as Record<string, Object>
    const message = record['message']
    if (message !== undefined && message !== null && String(message)) {
      return String(message)
    }
    return fallback
  }
}
