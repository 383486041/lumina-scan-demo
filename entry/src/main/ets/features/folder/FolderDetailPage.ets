/**
 * 文件夹详情页面
 * 显示文件夹内的文档列表，支持移动、删除、重命名
 */
import { router } from '@kit.ArkUI'
import { promptAction } from '@kit.ArkUI'
import { fileIo, fileUri } from '@kit.CoreFileKit'
import { common } from '@kit.AbilityKit'
import { RouterPath } from '../../common/router/RouterPath'
import { ToastUtil } from '../../common/components/ToastUtil'
import { folderService, Folder, FolderDocument } from '../../services/FolderService'
import { documentService } from '../../services/DocumentService'
import { ThumbnailResolver } from '../../services/ThumbnailResolver'
import { RDBHelper } from '../../common/storage/RDBHelper'
import { relationalStore } from '@kit.ArkData'
import { isCertificateDocType, DocType } from '../../models/index'
import { ImagePicker } from '../../utils/ImagePicker'
import { uploadService } from '../../services/UploadService'
import { cloudDocumentService, CloudFilePayload } from '../../services/CloudDocumentService'
import { ossService } from '../../services/OssService'
import { requireLoginThen } from '../../common/auth/LoginGuard'
import { LoginSheetController, LoginBottomSheet } from '../../features/auth/LoginBottomSheet'
import { WechatImportGuideDialog } from '../../common/components/WechatImportGuideDialog'
import { scanDocumentService, ScanSavePageInput } from '../scan/ScanDocumentService'
import { documentFormatsService, DocumentFormatType } from '../../services/DocumentFormatsService'
import { FilterMode } from '../../models/index'

interface FolderDetailRouterParams {
  folderId?: string
  folderName?: string
  folderColor?: string
}

interface DocumentDetailRouteParams {
  documentId: string
}

interface IdCardPreviewRouteParams {
  docId: string
  title: string
}

@Entry
@Component
struct FolderDetailPage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @State folderId: string = ''
  @State folderName: string = '文件夹'
  @State folderColor: string = '#666666'
  @State documents: FolderDocument[] = []
  @State isLoading: boolean = true
  @State isRefreshing: boolean = false
  @State searchText: string = ''
  @State isSelectMode: boolean = false
  @State selectedDocuments: Set<string> = new Set()
  // 移动到文件夹弹窗
  @State showMovePanel: boolean = false
  @State allFolders: Folder[] = []
  // 重命名弹窗
  @State showRenamePanel: boolean = false
  @State renameDocName: string = ''
  @State renameDocId: string = ''
  // 导入相关
  @State isImporting: boolean = false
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
    const params = router.getParams() as FolderDetailRouterParams
    if (params?.folderId) {
      this.folderId = params.folderId
    }
    if (params?.folderName) {
      this.folderName = params.folderName
    }
    if (params?.folderColor) {
      this.folderColor = params.folderColor
    }
    this.loadDocuments()
  }

  onPageShow(): void {
    if (this.folderId) {
      this.loadDocuments()
    }
  }

  async loadDocuments(): Promise<void> {
    this.isLoading = true
    try {
      // 直接从云端查询文件夹下的文档，不依赖本地数据库
      const cloudDocs = await cloudDocumentService.getDocumentsByFolder(this.folderId)
      const docs: FolderDocument[] = cloudDocs.map((doc): FolderDocument => {
        const fd: FolderDocument = {
          id: doc.id,
          title: doc.title,
          thumbnailPath: doc.thumbnailPath || '',
          pageCount: doc.pageCount,
          fileSize: doc.fileSize || 0,
          updatedAt: doc.updatedAt,
          isFavorite: false,
          docType: doc.docType,
          folderId: doc.folderId || this.folderId
        }
        return fd
      })

      // 对 OSS URL 缩略图进行签名
      for (const doc of docs) {
        const thumb = doc.thumbnailPath
        if (thumb && (thumb.startsWith('http://') || thumb.startsWith('https://'))) {
          try {
            doc.thumbnailPath = await ossService.getAccessibleUrl(thumb)
          } catch {
            // ignore
          }
        }
      }
      this.documents = docs
    } catch (err) {
      console.error(`[FolderDetailPage] Load documents failed: ${JSON.stringify(err)}`)
      ToastUtil.error('加载失败')
    }
    this.isLoading = false
    this.isRefreshing = false
  }

  getFilteredDocuments(): FolderDocument[] {
    const list = this.documents || []
    if (!this.searchText) {
      return list
    }
    return list.filter((doc: FolderDocument) =>
      doc.title.toLowerCase().includes(this.searchText.toLowerCase())
    )
  }

  build() {
    Stack() {
      Column() {
        // 顶部导航栏
        this.TitleBar()

        Refresh({ refreshing: $$this.isRefreshing }) {
          Scroll() {
            Column() {
              // 导入操作区
              this.ImportActionsView()

              // 搜索框
              this.SearchBar()

              if (this.isLoading && this.documents.length === 0) {
                this.LoadingView()
              } else if (this.getFilteredDocuments().length === 0) {
                this.EmptyStateView()
              } else {
                this.DocumentList()
              }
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
          this.loadDocuments()
        })
        .layoutWeight(1)
        .width('100%')

        // 底部操作栏（始终显示，按钮根据选中状态启用/禁用）
        this.BottomActionBar()
      }
      .width('100%')
      .height('100%')
      .backgroundColor(Color.White)

      // 移动到文件夹弹窗
      if (this.showMovePanel) {
        this.MoveToFolderOverlay()
      }

      // 重命名弹窗
      if (this.showRenamePanel) {
        this.RenameDocOverlay()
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
        Text(this.folderName)
          .fontSize(18)
          .fontWeight(FontWeight.Bold)
          .fontColor('#333333')
          .maxLines(1)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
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
  ImportActionsView() {
    Row() {
      // 导入本地文档
      Column() {
        Stack() {
          Circle()
            .width(56)
            .height(56)
            .fill('#F5F5F5')
          Image($r('app.media.import_document_iron'))
            .width(28)
            .height(28)
        }
        Text('导入本地文档')
          .fontSize(12)
          .fontColor('#666666')
          .margin({ top: 6 })
      }
      .layoutWeight(1)
      .justifyContent(FlexAlign.Center)
      .alignItems(HorizontalAlign.Center)
      .onClick(() => this.importFromLocal())

      // 相册导入
      Column() {
        Stack() {
          Circle()
            .width(56)
            .height(56)
            .fill('#F5F5F5')
          Image($r('app.media.import_album'))
            .width(28)
            .height(28)
        }
        Text('相册导入')
          .fontSize(12)
          .fontColor('#666666')
          .margin({ top: 6 })
      }
      .layoutWeight(1)
      .justifyContent(FlexAlign.Center)
      .alignItems(HorizontalAlign.Center)
      .onClick(() => this.importFromAlbum())

      // 微信导入
      Column() {
        Stack() {
          Circle()
            .width(56)
            .height(56)
            .fill('#F5F5F5')
          Image($r('app.media.ic_wechat'))
            .width(28)
            .height(28)
        }
        Text('微信导入')
          .fontSize(12)
          .fontColor('#666666')
          .margin({ top: 6 })
      }
      .layoutWeight(1)
      .justifyContent(FlexAlign.Center)
      .alignItems(HorizontalAlign.Center)
      .onClick(() => {
        WechatImportGuideDialog.show()
      })
    }
    .width('100%')
    .padding({ top: 12, bottom: 16, left: 8, right: 8 })
  }

  @Builder
  SearchBar() {
    Row() {
      Row() {
        Image($r('app.media.ic_search'))
          .width(16)
          .height(16)

        TextInput({ text: this.searchText, placeholder: '请输入文档名称' })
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
      .backgroundColor('#FFFFFF')
      .borderRadius(8)
    }
    .width('100%')
    .padding({ left: 16, right: 16 })
    .margin({ bottom: 8 })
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
  EmptyStateView() {
    Column() {
      Image($r('app.media.no_file'))
        .width(120)
        .height(120)

      Text('暂无文档')
        .fontSize(16)
        .fontColor('#999999')
        .margin({ top: 16 })
    }
    .width('100%')
    .height(300)
    .justifyContent(FlexAlign.Center)
    .alignItems(HorizontalAlign.Center)
  }

  @Builder
  DocumentList() {
    List() {
      ForEach(this.getFilteredDocuments(), (doc: FolderDocument) => {
        ListItem() {
          this.DocumentItem(doc)
        }
      }, (doc: FolderDocument) => doc.id)
    }
    .width('100%')
  }

  @Builder
  DocumentItem(doc: FolderDocument) {
    Row() {
      // 缩略图 - 对齐安卓：Word/Excel/PDF/Text 类型优先显示专用图标
      if (doc.docType === 'word' || doc.docType === 'excel' || doc.docType === 'pdf' || doc.docType === 'text') {
        Image(this.getDocTypeIcon(doc.docType))
          .width(48)
          .height(48)
          .objectFit(ImageFit.Contain)
          .borderRadius(4)
          .backgroundColor('#FFFFFF')
      } else if (doc.thumbnailPath) {
        Image(doc.thumbnailPath)
          .width(48)
          .height(48)
          .objectFit(ImageFit.Cover)
          .borderRadius(4)
          .backgroundColor('#FFFFFF')
      } else if (doc.coverUrl) {
        Image(doc.coverUrl)
          .width(48)
          .height(48)
          .objectFit(ImageFit.Cover)
          .borderRadius(4)
          .backgroundColor('#FFFFFF')
      } else {
        // 类型图标占位
        Column() {
          this.DocTypeIcon(doc.docType)
        }
        .width(48)
        .height(48)
        .justifyContent(FlexAlign.Center)
        .alignItems(HorizontalAlign.Center)
        .backgroundColor('#FFFFFF')
        .borderRadius(4)
      }

      // 文档信息
      Column() {
        Row() {
          Text(doc.title)
            .fontSize(12)
            .fontColor('#333333')
            .fontWeight(FontWeight.Bold)
            .maxLines(1)
            .textOverflow({ overflow: TextOverflow.Ellipsis })
            .layoutWeight(1)

          if (doc.isFavorite) {
            Image($r('app.media.ic_vip'))
              .width(16)
              .height(16)
              .fillColor('#FFD700')
              .margin({ left: 8 })
          }
        }
        .width('100%')

        Text(`${doc.pageCount} 页 · ${this.formatFileSize(doc.fileSize)}`)
          .fontSize(9)
          .fontColor('#999999')
          .margin({ top: 4 })

        Text(this.formatDate(doc.updatedAt))
          .fontSize(9)
          .fontColor('#CCCCCC')
          .margin({ top: 3 })
      }
      .alignItems(HorizontalAlign.Start)
      .height(48)
      .justifyContent(FlexAlign.Center)
      .margin({ left: 12 })
      .layoutWeight(1)

      // 右侧选择圆圈（对齐安卓端）
      if (this.selectedDocuments.has(doc.id)) {
        Stack() {
          Circle()
            .width(20)
            .height(20)
            .fill('#2196F3')
          Text('✓')
            .fontSize(12)
            .fontColor(Color.White)
            .fontWeight(FontWeight.Bold)
        }
        .margin({ left: 12 })
      } else {
        Circle()
          .width(20)
          .height(20)
          .fill(Color.Transparent)
          .stroke('#DDDDDD')
          .strokeWidth(1.5)
          .margin({ left: 12 })
      }
    }
    .width('100%')
    .padding({ left: 8, right: 8, top: 10, bottom: 10 })
    .onClick(() => {
      this.toggleDocumentSelect(doc.id)
    })
    .gesture(
      LongPressGesture()
        .onAction(() => {
          if (!this.isSelectMode) {
            this.enterSelectMode(doc.id)
          }
        })
    )
  }

  private getDocTypeIcon(docType: string): Resource {
    switch (docType) {
      case 'word':
        return $r('app.media.word_list_icon')
      case 'excel':
        return $r('app.media.excel_list_icon')
      case 'pdf':
        return $r('app.media.pdf_list_icon')
      case 'text':
        return $r('app.media.text_list_icon')
      default:
        return $r('app.media.document_iron')
    }
  }

  @Builder
  DocTypeIcon(docType: string) {
    if (docType === 'pdf') {
      Text('PDF')
        .fontSize(14)
        .fontWeight(FontWeight.Bold)
        .fontColor('#FF3B30')
    } else if (docType === 'text') {
      Text('TXT')
        .fontSize(14)
        .fontWeight(FontWeight.Bold)
        .fontColor('#007AFF')
    } else {
      Image($r('app.media.document_iron'))
        .width(32)
        .height(32)
        .opacity(0.3)
    }
  }

  @Builder
  BottomActionBar() {
    Row() {
      // 移动
      Column() {
        Image($r('app.media.ic_manage_move1'))
          .width(26)
          .height(26)
          .opacity(this.selectedDocuments.size > 0 ? 1.0 : 0.3)

        Text('移动')
          .fontSize(11)
          .fontColor(this.selectedDocuments.size > 0 ? '#333333' : '#CCCCCC')
          .margin({ top: 5 })
      }
      .layoutWeight(1)
      .justifyContent(FlexAlign.Center)
      .alignItems(HorizontalAlign.Center)
      .onClick(() => {
        if (this.selectedDocuments.size > 0) {
          this.openMovePanel()
        }
      })

      // 复制
      Column() {
        Image($r('app.media.z_ic_copy_outline'))
          .width(26)
          .height(26)
          .opacity(this.selectedDocuments.size > 0 ? 1.0 : 0.3)

        Text('复制')
          .fontSize(11)
          .fontColor(this.selectedDocuments.size > 0 ? '#333333' : '#CCCCCC')
          .margin({ top: 5 })
      }
      .layoutWeight(1)
      .justifyContent(FlexAlign.Center)
      .alignItems(HorizontalAlign.Center)
      .onClick(() => {
        if (this.selectedDocuments.size > 0) {
          this.copySelectedDocuments()
        }
      })

      // 重命名
      Column() {
        Image($r('app.media.ic_edit1'))
          .width(26)
          .height(26)
          .opacity(this.selectedDocuments.size === 1 ? 1.0 : 0.3)

        Text('重命名')
          .fontSize(11)
          .fontColor(this.selectedDocuments.size === 1 ? '#333333' : '#CCCCCC')
          .margin({ top: 5 })
      }
      .layoutWeight(1)
      .justifyContent(FlexAlign.Center)
      .alignItems(HorizontalAlign.Center)
      .onClick(() => {
        if (this.selectedDocuments.size === 1) {
          const docId = Array.from(this.selectedDocuments)[0]
          const doc = this.documents.find((d: FolderDocument) => d.id === docId)
          if (doc) {
            this.openRenameDocPanel(doc)
          }
        }
      })

      // 删除
      Column() {
        Image($r('app.media.ic_manage_delete1'))
          .width(26)
          .height(26)
          .opacity(this.selectedDocuments.size > 0 ? 1.0 : 0.3)

        Text('删除')
          .fontSize(11)
          .fontColor(this.selectedDocuments.size > 0 ? '#333333' : '#CCCCCC')
          .margin({ top: 5 })
      }
      .layoutWeight(1)
      .justifyContent(FlexAlign.Center)
      .alignItems(HorizontalAlign.Center)
      .onClick(() => {
        if (this.selectedDocuments.size > 0) {
          this.deleteSelectedDocuments()
        }
      })

      // 导出按钮
      Button('导出')
        .width(108)
        .height(44)
        .fontSize(16)
        .fontColor(Color.White)
        .backgroundColor('#2196F3') // Match Android export button color generally
        .borderRadius(8)
        .margin({ left: 16 })
        .opacity(this.selectedDocuments.size > 0 ? 1.0 : 0.5)
        .onClick(() => {
           if (this.selectedDocuments.size > 0) {
             ToastUtil.showDeveloping()
           }
        })
    }
    .width('100%')
    .padding({ left: 16, right: 16, top: 14, bottom: 14 })
    .backgroundColor('#F7F7F7')
    .borderRadius({ topLeft: 12, topRight: 12 })
  }

  // ===== 移动到文件夹弹窗 =====

  @Builder
  MoveToFolderOverlay() {
    Column() {
      // 遮罩
      Column()
        .width('100%')
        .layoutWeight(1)
        .backgroundColor('#00000060')
        .onClick(() => this.closeMovePanel())

      // 弹窗内容
      Column() {
        // 标题栏
        Row() {
          Text('取消')
            .fontSize(15)
            .fontColor('#999999')
            .onClick(() => this.closeMovePanel())

          Text('移动到')
            .fontSize(17)
            .fontWeight(FontWeight.Medium)
            .fontColor('#333333')
            .layoutWeight(1)
            .textAlign(TextAlign.Center)

          Text('')
            .fontSize(15)
            .width(40)
        }
        .width('100%')
        .padding({ left: 16, right: 16, top: 16, bottom: 12 })

        Divider().color('#F0F0F0')

        // 文件夹列表
        if (this.allFolders.length === 0) {
          Column() {
            Text('暂无其他文件夹')
              .fontSize(14)
              .fontColor('#999999')
          }
          .width('100%')
          .height(120)
          .justifyContent(FlexAlign.Center)
          .alignItems(HorizontalAlign.Center)
        } else {
          List() {
            ForEach(this.allFolders, (folder: Folder) => {
              ListItem() {
                this.MoveFolderItem(folder)
              }
            }, (folder: Folder) => folder.id)
          }
          .width('100%')
          .height(300)
          .divider({ strokeWidth: 1, color: '#F5F5F5', startMargin: 60, endMargin: 16 })
        }
      }
      .width('100%')
      .backgroundColor(Color.White)
      .borderRadius({ topLeft: 16, topRight: 16 })
    }
    .width('100%')
    .height('100%')
    .zIndex(10)
  }

  @Builder
  MoveFolderItem(folder: Folder) {
    Row() {
      // 文件夹图标
      Stack() {
        Circle()
          .width(40)
          .height(40)
          .fill(folder.color + '20')
        Image($r('app.media.ic_folder'))
          .width(22)
          .height(22)
          .fillColor(folder.color)
      }

      // 文件夹信息
      Column() {
        Row() {
          Text(folder.name)
            .fontSize(15)
            .fontColor('#333333')
            .maxLines(1)
            .textOverflow({ overflow: TextOverflow.Ellipsis })
            .layoutWeight(1)

          if (folder.isSystemFolder) {
            Text('系统')
              .fontSize(10)
              .fontColor('#999999')
              .backgroundColor('#FFFFFF')
              .borderRadius(4)
              .padding({ left: 6, right: 6, top: 2, bottom: 2 })
              .margin({ left: 8 })
          }
        }
        .width('100%')

        Text(`${folder.documentCount} 个文档`)
          .fontSize(12)
          .fontColor('#999999')
          .margin({ top: 2 })
      }
      .margin({ left: 12 })
      .layoutWeight(1)
      .alignItems(HorizontalAlign.Start)
    }
    .width('100%')
    .padding({ left: 16, right: 16, top: 12, bottom: 12 })
    .onClick(() => {
      this.doMoveDocuments(folder.id)
    })
  }

  // ===== 重命名文档弹窗 =====

  @Builder
  RenameDocOverlay() {
    Column() {
      Column()
        .width('100%')
        .layoutWeight(1)
        .backgroundColor('#00000060')
        .onClick(() => this.closeRenameDocPanel())

      Column() {
        Row() {
          Text('取消')
            .fontSize(15)
            .fontColor('#999999')
            .onClick(() => this.closeRenameDocPanel())

          Text('重命名文档')
            .fontSize(17)
            .fontWeight(FontWeight.Medium)
            .fontColor('#333333')
            .layoutWeight(1)
            .textAlign(TextAlign.Center)

          Text('确定')
            .fontSize(15)
            .fontColor(this.renameDocName.trim() ? '#007AFF' : '#CCCCCC')
            .onClick(() => {
              if (this.renameDocName.trim()) {
                this.doRenameDoc()
              }
            })
        }
        .width('100%')
        .padding({ left: 16, right: 16, top: 16, bottom: 12 })

        Divider().color('#F0F0F0')

        Row() {
          TextInput({ text: this.renameDocName, placeholder: '请输入新名称' })
            .layoutWeight(1)
            .height(44)
            .fontSize(15)
            .backgroundColor(Color.Transparent)
            .maxLength(50)
            .onChange((value: string) => {
              this.renameDocName = value
            })

          if (this.renameDocName) {
            Image($r('app.media.ic_close'))
              .width(18)
              .height(18)
              .opacity(0.3)
              .onClick(() => {
                this.renameDocName = ''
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
    .zIndex(10)
  }

  // ===== 操作方法 =====

  enterSelectMode(docId: string): void {
    this.isSelectMode = true
    const newSet = new Set<string>()
    newSet.add(docId)
    this.selectedDocuments = newSet
  }

  exitSelectMode(): void {
    this.isSelectMode = false
    this.selectedDocuments = new Set<string>()
  }

  toggleDocumentSelect(docId: string): void {
    const newSet = new Set<string>(this.selectedDocuments)
    if (newSet.has(docId)) {
      newSet.delete(docId)
    } else {
      newSet.add(docId)
    }
    this.selectedDocuments = newSet
    if (newSet.size === 0) {
      this.isSelectMode = false
    }
  }

  openDocument(doc: FolderDocument): void {
    if (isCertificateDocType(doc.docType)) {
      const params: IdCardPreviewRouteParams = {
        docId: doc.id,
        title: doc.title
      }
      router.pushUrl({
        url: RouterPath.ID_CARD_PREVIEW,
        params: params
      })
      return
    }

    const params: DocumentDetailRouteParams = {
      documentId: doc.id
    }
    router.pushUrl({
      url: RouterPath.DOCUMENT_DETAIL,
      params: params
    })
  }

  showDocumentOptions(doc: FolderDocument): void {
    promptAction.showActionMenu({
      title: doc.title,
      buttons: [
        { text: '重命名', color: '#333333' },
        { text: '移动到', color: '#333333' },
        { text: '删除', color: '#FF3B30' }
      ]
    }).then((result) => {
      switch (result.index) {
        case 0:
          this.openRenameDocPanel(doc)
          break
        case 1:
          // 单个文档移动
          const docSet = new Set<string>()
          docSet.add(doc.id)
          this.selectedDocuments = docSet
          this.openMovePanel()
          break
        case 2:
          this.confirmDeleteDoc(doc)
          break
      }
    }).catch(() => {})
  }

  // 复制文档
  async copySelectedDocuments(): Promise<void> {
    try {
      const docIds = Array.from(this.selectedDocuments)
      await folderService.copyDocumentsToFolder(docIds, this.folderId)
      ToastUtil.success(`已复制 ${docIds.length} 个文档`)
      this.exitSelectMode()
      await this.loadDocuments()
    } catch (err) {
      console.error(`[FolderDetailPage] Copy documents failed: ${JSON.stringify(err)}`)
      ToastUtil.error('复制失败')
    }
  }

  // 移动文档相关
  async openMovePanel(): Promise<void> {
    try {
      const folders = await folderService.getFolders()
      // 排除当前文件夹
      this.allFolders = folders.filter((f: Folder) => f.id !== this.folderId)
      this.showMovePanel = true
    } catch (err) {
      console.error(`[FolderDetailPage] Load folders failed: ${JSON.stringify(err)}`)
      ToastUtil.error('加载文件夹失败')
    }
  }

  closeMovePanel(): void {
    this.showMovePanel = false
  }

  async doMoveDocuments(targetFolderId: string): Promise<void> {
    this.closeMovePanel()

    try {
      const docIds = Array.from(this.selectedDocuments)
      await folderService.moveDocumentsToFolder(docIds, targetFolderId)
      ToastUtil.success(`已移动 ${docIds.length} 个文档`)
      this.exitSelectMode()
      await this.loadDocuments()
    } catch (err) {
      console.error(`[FolderDetailPage] Move documents failed: ${JSON.stringify(err)}`)
      ToastUtil.error('移动失败')
    }
  }

  // 重命名文档相关
  openRenameDocPanel(doc: FolderDocument): void {
    this.renameDocId = doc.id
    this.renameDocName = doc.title
    this.showRenamePanel = true
  }

  closeRenameDocPanel(): void {
    this.showRenamePanel = false
  }

  async doRenameDoc(): Promise<void> {
    const newName = this.renameDocName.trim()
    if (!newName) {
      return
    }

    this.closeRenameDocPanel()

    try {
      const predicates = new relationalStore.RdbPredicates('documents')
      predicates.equalTo('id', this.renameDocId)
      const values: relationalStore.ValuesBucket = {
        title: newName,
        updated_at: Date.now()
      }
      await RDBHelper.update(values, predicates)
      ToastUtil.success('重命名成功')
      this.exitSelectMode()
      await this.loadDocuments()
    } catch (err) {
      console.error(`[FolderDetailPage] Rename document failed: ${JSON.stringify(err)}`)
      ToastUtil.error('重命名失败')
    }
  }

  // 删除文档相关
  confirmDeleteDoc(doc: FolderDocument): void {
    AlertDialog.show({
      title: '确认删除',
      message: `确定要删除"${doc.title}"吗？`,
      primaryButton: {
        value: '取消',
        action: () => {}
      },
      secondaryButton: {
        value: '删除',
        fontColor: '#FF3B30',
        action: async () => {
          try {
            await documentService.deleteDocument(doc.id)
            ToastUtil.success('已删除')
            await this.loadDocuments()
          } catch (err) {
            console.error(`[FolderDetailPage] Delete document failed: ${JSON.stringify(err)}`)
            ToastUtil.error('删除失败')
          }
        }
      }
    })
  }

  deleteSelectedDocuments(): void {
    const count = this.selectedDocuments.size
    AlertDialog.show({
      title: '确认删除',
      message: `确定要删除选中的 ${count} 个文档吗？`,
      primaryButton: {
        value: '取消',
        action: () => {}
      },
      secondaryButton: {
        value: '删除',
        fontColor: '#FF3B30',
        action: async () => {
          try {
            const docIds = Array.from(this.selectedDocuments)
            for (const docId of docIds) {
              await documentService.deleteDocument(docId)
            }
            ToastUtil.success('已删除')
            this.exitSelectMode()
            await this.loadDocuments()
          } catch (err) {
            console.error(`[FolderDetailPage] Delete documents failed: ${JSON.stringify(err)}`)
            ToastUtil.error('删除失败')
          }
        }
      }
    })
  }

  // 导入相关
  importFromLocal(): void {
    requireLoginThen(async () => {
      try {
        const context = getContext(this) as common.UIAbilityContext
        const imagePicker = new ImagePicker(context)
        const result = await imagePicker.pickDocumentsBySuffix(
          ['.pdf', '.doc', '.docx', '.xls', '.xlsx', '.txt'], 1
        )
        if (!result.success || result.uris.length === 0) {
          return
        }
        this.isImporting = true
        const uri = result.uris[0]
        const ext = uri.substring(uri.lastIndexOf('.')).toLowerCase()
        const mimeType = this.getDocMimeType(ext)
        const docType = this.getDocType(ext)
        const title = this.formatImportTitle(ext)
        const uploaded = await uploadService.uploadFile({ uri, mimeType })
        const isAttachment = docType === DocType.WORD || docType === DocType.EXCEL || docType === DocType.TEXT
        const filePayload: CloudFilePayload = {
          url: uploaded.url,
          fileSize: uploaded.fileSize,
          mimeType: uploaded.mimeType,
          type: isAttachment ? 'attachment' : 'page'
        }
        const detail = await cloudDocumentService.createDocumentFromFiles(
          title,
          docType,
          [filePayload],
          this.folderId,
          docType === DocType.PDF
        )
        // 导入的 Word/Excel 需要将原始文件 URL 同步到服务端 formats，否则预览时无法获取文件地址
        if ((docType === DocType.WORD || docType === DocType.EXCEL) && detail?.document?.id) {
          const formatType: DocumentFormatType = docType === DocType.WORD ? 'word' : 'excel'
          try {
            await documentFormatsService.syncUploadedFormat(
              detail.document.id, formatType, uploaded.url, uploaded.fileSize, uploaded.mimeType
            )
          } catch (syncErr) {
            console.warn(`[FolderDetailPage] syncUploadedFormat failed: ${JSON.stringify(syncErr)}`)
          }
        }
        ToastUtil.success('文档导入成功')
        await this.loadDocuments()
      } catch (err) {
        console.error(`[FolderDetailPage] importFromLocal failed: ${JSON.stringify(err)}`)
        ToastUtil.error('导入失败')
      } finally {
        this.isImporting = false
      }
    }, this.loginSheet)
  }

  importFromAlbum(): void {
    requireLoginThen(async () => {
      try {
        const context = getContext(this) as common.UIAbilityContext
        const imagePicker = new ImagePicker(context)
        const result = await imagePicker.pickFromGallery({ maxSelectNumber: 20, imageOnly: true })
        if (!result.success || result.uris.length === 0) return

        this.isImporting = true
        ToastUtil.showShort('正在导入并增强...')
        const pages: ScanSavePageInput[] = result.uris.map((uri: string): ScanSavePageInput => {
          const page: ScanSavePageInput = { sourcePath: uri, filterMode: FilterMode.AUTO, rotation: 0 }
          return page
        })
        const saveResult = await scanDocumentService.save({
          pages,
          folderId: this.folderId
        })
        this.isImporting = false
        router.pushUrl({
          url: RouterPath.DOCUMENT_DETAIL,
          params: { documentId: saveResult.documentId }
        })
      } catch (err) {
        console.error(`[FolderDetailPage] importFromAlbum failed: ${JSON.stringify(err)}`)
        ToastUtil.error('导入失败')
      } finally {
        this.isImporting = false
      }
    }, this.loginSheet)
  }

  private getDocMimeType(ext: string): string {
    switch (ext) {
      case '.pdf': return 'application/pdf'
      case '.doc': return 'application/msword'
      case '.docx': return 'application/vnd.openxmlformats-officedocument.wordprocessingml.document'
      case '.xls': return 'application/vnd.ms-excel'
      case '.xlsx': return 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'
      case '.txt': return 'text/plain'
      default: return 'application/octet-stream'
    }
  }

  private getDocType(ext: string): DocType {
    switch (ext) {
      case '.pdf': return DocType.PDF
      case '.doc':
      case '.docx': return DocType.WORD
      case '.xls':
      case '.xlsx': return DocType.EXCEL
      case '.txt': return DocType.TEXT
      default: return DocType.IMAGE
    }
  }

  private getExtLabel(ext: string): string {
    switch (ext) {
      case '.doc':
      case '.docx': return 'Word'
      case '.xls':
      case '.xlsx': return 'Excel'
      case '.pdf': return 'PDF'
      case '.txt': return 'TXT'
      default: return ext.replace('.', '').toUpperCase()
    }
  }

  private formatImportTitle(ext: string): string {
    const now = new Date()
    const pad = (n: number): string => n.toString().padStart(2, '0')
    const dateStr = `${now.getFullYear()}${pad(now.getMonth() + 1)}${pad(now.getDate())}_${pad(now.getHours())}${pad(now.getMinutes())}${pad(now.getSeconds())}`
    const label = this.getExtLabel(ext)
    return `导入（${label}）${dateStr}`
  }

  // ===== 工具方法 =====

  formatFileSize(size: number): string {
    if (size < 1024) {
      return `${size}B`
    } else if (size < 1024 * 1024) {
      return `${(size / 1024).toFixed(0)}KB`
    } else {
      return `${(size / 1024 / 1024).toFixed(1)}MB`
    }
  }

  formatDate(timestamp: number): string {
    const date = new Date(timestamp)
    const now = new Date()
    const diff = now.getTime() - timestamp

    if (diff < 60000) {
      return '刚刚'
    } else if (diff < 3600000) {
      return `${Math.floor(diff / 60000)}分钟前`
    } else if (diff < 86400000) {
      return `${Math.floor(diff / 3600000)}小时前`
    } else if (diff < 172800000) {
      return `昨天 ${date.getHours().toString().padStart(2, '0')}:${date.getMinutes().toString().padStart(2, '0')}`
    } else if (diff < 604800000) {
      return `${Math.floor(diff / 86400000)}天前`
    } else {
      return `${date.getFullYear()}/${(date.getMonth() + 1).toString().padStart(2, '0')}/${date.getDate().toString().padStart(2, '0')}`
    }
  }
}
