/**
 * 文档管理列表页面
 */
import { router } from '@kit.ArkUI'
import { RouterPath } from '../../common/router/RouterPath'
import { DocumentModel, DocType, DocumentSource, PageModel, isCertificateDocType } from '../../models/index'
import { EmptyView, EmptyType } from '../../common/components/EmptyView'
import { ToastUtil } from '../../common/components/ToastUtil'
import { documentService } from '../../services/DocumentService'
import { idPhotoService } from '../../services/IdPhotoService'
import { ThumbnailResolver } from '../../services/ThumbnailResolver'
import { folderService, Folder } from '../../services/FolderService'
import { DateUtil } from '../../utils/index'
import { sessionManager } from '../../services/SessionManager'
import { LoginSheetController, LoginBottomSheet } from '../../features/auth/LoginBottomSheet'

interface DocumentDetailRouteParams {
  documentId: string
}

interface IdCardPreviewRouteParams {
  docId: string
  title: string
}

@Entry
@Component
struct DocumentManagementPage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @State documents: DocumentModel[] = []
  @State isLoading: boolean = true
  @State isSelectionMode: boolean = false
  @State selectedIds: Set<string> = new Set()
  @State searchQuery: string = ''
  @State filterMode: string = ''
  // 移动/复制到文件夹弹窗
  @State showMovePanel: boolean = false
  @State allFolders: Folder[] = []
  private isCopyMode: boolean = false
  // 重命名弹窗
  @State showRenamePanel: boolean = false
  @State renameDocName: string = ''
  @State renameDocId: string = ''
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

  private getPageTitle(): string {
    switch (this.filterMode) {
      case 'favorites': return '收藏'
      case 'recent': return '最近文件'
      case 'pdf': return 'PDF 文件'
      case 'word': return 'Word 文件'
      case 'excel': return 'Excel 文件'
      case 'id_card': return '证件照'
      case 'contract': return '合同文件'
      case 'invoice': return '发票文件'
      case 'homework': return '作业文件'
      default: return '文档管理'
    }
  }

  aboutToAppear(): void {
    this.loginSheet.bindDialogOpener(() => { this.loginDialog.open() })
    const params = router.getParams() as Record<string, string> | undefined
    if (params?.filterMode) {
      this.filterMode = params.filterMode
    }
    this.loadDocuments()
  }

  onPageShow(): void {
    this.loadDocuments()
  }

  /**
   * 加载文档列表
   */
  private async loadDocuments(): Promise<void> {
    this.isLoading = true
    try {
      let docs = await documentService.getAllDocuments()
      if (this.filterMode === 'favorites') {
        docs = docs.filter(doc => doc.isFavorite)
      } else if (this.filterMode === 'recent') {
        docs = docs.filter(doc =>
          doc.docType !== DocType.PDF && doc.docType !== DocType.WORD && doc.docType !== DocType.EXCEL
        )
      } else if (this.filterMode === 'pdf') {
        docs = docs.filter(doc =>
          doc.docType === DocType.PDF || (doc.title && doc.title.toLowerCase().endsWith('.pdf'))
        )
      } else if (this.filterMode === 'word') {
        docs = docs.filter(doc =>
          doc.docType === DocType.WORD || (doc.title && (doc.title.toLowerCase().endsWith('.doc') || doc.title.toLowerCase().endsWith('.docx')))
        )
      } else if (this.filterMode === 'excel') {
        docs = docs.filter(doc =>
          doc.docType === DocType.EXCEL || (doc.title && (doc.title.toLowerCase().endsWith('.xls') || doc.title.toLowerCase().endsWith('.xlsx')))
        )
      } else if (this.filterMode === 'id_card') {
        docs = docs.filter(doc =>
          isCertificateDocType(doc.docType) || doc.docType === DocType.ID_PHOTO
        )
      } else if (this.filterMode === 'contract') {
        docs = docs.filter(doc =>
          doc.title && (doc.title.includes('合同') || doc.title.includes('协议'))
        )
      } else if (this.filterMode === 'invoice') {
        docs = docs.filter(doc =>
          doc.title && (doc.title.includes('发票') || doc.title.includes('报销') || doc.title.includes('票据'))
        )
      } else if (this.filterMode === 'homework') {
        docs = docs.filter(doc =>
          doc.title && (doc.title.includes('作业') || doc.title.includes('试卷') || doc.title.includes('练习'))
        )
      }
      // 先转换路径再赋值给 @State，否则 ArkUI 不触发重渲染
      ThumbnailResolver.resolveLocalPaths(docs)
      this.documents = docs
      this.resolveCloudThumbnails()
    } catch (err) {
      console.error(`[DocumentManagement] Load failed: ${JSON.stringify(err)}`)
      ToastUtil.error('加载文档失败')
    } finally {
      this.isLoading = false
    }
  }

  private async resolveCloudThumbnails(): Promise<void> {
    const context = getContext(this)
    const updated = await ThumbnailResolver.resolveCloudThumbnails(this.documents, context.cacheDir)
    if (updated) {
      this.documents = [...this.documents]
    }
  }

  /**
   * 跳转到文档详情
   */
  private navigateToDetail(doc: DocumentModel): void {
    if (this.isSelectionMode) {
      this.toggleSelect(doc.id)
      return
    }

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

    if (doc.docType === DocType.TEXT) {
      router.pushUrl({
        url: RouterPath.TEXT_EXTRACT,
        params: {
          documentId: doc.id,
          text: doc.ocrContent || '',
          imagePath: doc.coverUrl || doc.previewUrl || doc.thumbnailPath || '',
          title: doc.title
        }
      })
      return
    }

    if (doc.docType === DocType.WATERMARK) {
      router.pushUrl({
        url: RouterPath.WATERMARK_RESULT,
        params: {
          documentId: doc.id,
          imagePath: doc.coverUrl || doc.previewUrl || doc.thumbnailPath || '',
          title: doc.title
        }
      })
      return
    }

    if (doc.docType === DocType.ID_PHOTO) {
      const idPhotoId = doc.idPhotoId || 0
      if (idPhotoId > 0) {
        router.pushUrl({
          url: RouterPath.ID_PHOTO_EDIT,
          params: { idPhotoId: idPhotoId, mode: 'edit' }
        })
      } else {
        router.pushUrl({ url: RouterPath.ID_PHOTO_GALLERY })
      }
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

  /**
   * 切换选择
   */
  private toggleSelect(id: string): void {
    if (this.selectedIds.has(id)) {
      this.selectedIds.delete(id)
    } else {
      this.selectedIds.add(id)
    }
    this.selectedIds = new Set(this.selectedIds)
  }

  /**
   * 全选 / 取消全选
   */
  private toggleSelectAll(): void {
    if (this.selectedIds.size === this.filteredDocuments().length && this.filteredDocuments().length > 0) {
      this.selectedIds.clear()
    } else {
      this.filteredDocuments().forEach(doc => this.selectedIds.add(doc.id))
    }
    this.selectedIds = new Set(this.selectedIds)
  }

  /**
   * 获取过滤后的文档列表
   */
  private filteredDocuments(): DocumentModel[] {
    if (!this.searchQuery.trim()) {
      return this.documents
    }
    const query = this.searchQuery.toLowerCase()
    return this.documents.filter(doc => doc.title.toLowerCase().includes(query))
  }

  private removeDocumentsFromState(documentIds: string[]): void {
    if (documentIds.length === 0) {
      return
    }
    const idSet: Set<string> = new Set<string>(documentIds)
    const remainDocs: DocumentModel[] = this.documents.filter((doc: DocumentModel) => !idSet.has(doc.id))
    this.documents = remainDocs
  }

  /**
   * 删除选中文档
   */
  private async deleteSelected(): Promise<void> {
    const selectedIds = Array.from(this.selectedIds)
    if (selectedIds.length === 0) {
      return
    }

    try {
      for (const id of selectedIds) {
        await documentService.deleteDocument(id)
      }
      ToastUtil.success(`已删除 ${selectedIds.length} 个文档`)
      this.selectedIds.clear()
      this.selectedIds = new Set<string>()
      this.isSelectionMode = false
      this.removeDocumentsFromState(selectedIds)
    } catch (err) {
      console.error(`[DocumentManagement] Delete failed: ${JSON.stringify(err)}`)
      ToastUtil.error('删除失败')
    }
  }

  /**
   * 返回或取消选择
   */
  private goBack(): void {
    if (this.isSelectionMode) {
      this.isSelectionMode = false
      this.selectedIds.clear()
    } else {
      router.back()
    }
  }

  build() {
    Stack() {
      Column() {
        this.TopBar()
        this.SearchBar()

        this.ContentArea()

        this.BottomBar()
      }
      .width('100%')
      .height('100%')
      .backgroundColor('#F5F6F7')

      if (this.showMovePanel) {
        this.MoveToFolderOverlay()
      }
      if (this.showRenamePanel) {
        this.RenameDocOverlay()
      }
    }
    .width('100%')
    .height('100%')
    .padding({ top: this.topSafeHeight })
  }

  @Builder
  TopBar() {
    Row() {
      Text('取消')
        .fontSize(16)
        .fontColor('#666666')
        .padding({ right: 16, top: 12, bottom: 12 })
        .onClick(() => this.goBack())

      Blank()

      Text(this.isSelectionMode ? `已选择 ${this.selectedIds.size} 项` :
        this.getPageTitle())
        .fontSize(18)
        .fontWeight(FontWeight.Bold)
        .fontColor('#333333')

      Blank()

      Text(this.selectedIds.size === this.filteredDocuments().length && this.filteredDocuments().length > 0 ? '取消全选' : '全选')
        .fontSize(16)
        .fontColor('#2979FF')
        .padding({ left: 16, top: 12, bottom: 12 })
        .onClick(() => {
          this.isSelectionMode = true
          this.toggleSelectAll()
        })
    }
    .width('100%')
    .height(56)
    .padding({ left: 16, right: 16 })
    .backgroundColor(Color.White)
  }

  @Builder
  SearchBar() {
    Row() {
      Row() {
        Image($r('app.media.ic_search'))
          .width(16)
          .height(16)
          .margin({ right: 8 })

        TextInput({ text: this.searchQuery, placeholder: '请输入文档名称' })
          .layoutWeight(1)
          .height('100%')
          .fontSize(14)
          .fontColor('#333333')
          .placeholderColor('#999999')
          .backgroundColor(Color.Transparent)
          .padding({ left: 0, right: 0 })
          .onChange((value: string) => {
            this.searchQuery = value
          })
      }
      .width('100%')
      .height(36)
      .backgroundColor('#F5F6F7')
      .borderRadius(18)
      .padding({ left: 12, right: 12 })
    }
    .width('100%')
    .padding({ left: 16, right: 16, bottom: 8 })
    .backgroundColor(Color.White)
  }

  @Builder
  ContentArea() {
    if (this.isLoading) {
      Column() {
        LoadingProgress()
          .width(40)
          .height(40)
      }
      .width('100%')
      .layoutWeight(1)
      .justifyContent(FlexAlign.Center)
    } else if (this.filteredDocuments().length === 0) {
      Column() {
        Image($r('app.media.no_documents_available'))
          .width(100)
          .height(100)
          .opacity(0.6)
          .objectFit(ImageFit.Contain)

        if (this.filterMode === 'favorites') {
          Text('暂无收藏文件')
            .fontSize(14)
            .fontColor('#999999')
            .margin({ top: 12 })
        } else {
          Row() {
            Text('还没有文件，')
              .fontSize(14)
              .fontColor('#999999')
            Text('立即扫描')
              .fontSize(14)
              .fontColor('#1E90FF')
              .fontWeight(FontWeight.Bold)
          }
          .margin({ top: 12 })
          .onClick(() => {
            this.loginSheet.show({
              onSuccess: () => {
                router.pushUrl({
                  url: RouterPath.SCAN_CAMERA,
                  params: { mode: 'document', source: 'camera' }
                })
              }
            })
          })
        }
      }
      .width('100%')
      .layoutWeight(1)
      .justifyContent(FlexAlign.Center)
    } else {
      List() {
        ForEach(this.filteredDocuments(), (doc: DocumentModel) => {
          ListItem() {
            this.DocumentItem(doc)
          }
        }, (doc: DocumentModel) => doc.id)
      }
      .width('100%')
      .layoutWeight(1)
      .padding({ left: 16, right: 16, top: 8, bottom: 16 })
      .scrollBar(BarState.Off)
    }
  }

  @Builder
  DocumentItem(doc: DocumentModel) {
    Row() {
      // 缩略图 - 对齐安卓：Word/Excel/PDF/Text 显示专用图标
      Image(this.getDocThumbnail(doc))
        .width(48)
        .height(48)
        .objectFit(this.hasSpecialDocIcon(doc.docType) ? ImageFit.Contain : ImageFit.Cover)
        .borderRadius(6)
        .backgroundColor('#EEF1F4')
        .border({ width: 0.5, color: '#F2F2F2' })

      // 文档信息
      Column() {
        Text(doc.title)
          .fontSize(12)
          .fontWeight(FontWeight.Bold)
          .fontColor(Color.Black)
          .maxLines(1)
          .textOverflow({ overflow: TextOverflow.Ellipsis })

        Text(this.formatDocInfo(doc))
          .fontSize(9)
          .fontColor('#999999')
          .margin({ top: 4 })
          .maxLines(1)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
      }
      .alignItems(HorizontalAlign.Start)
      .layoutWeight(1)
      .height(48)
      .justifyContent(FlexAlign.Center)
      .margin({ left: 12 })

      // 右侧选中指示器
      Checkbox()
        .select(this.selectedIds.has(doc.id))
        .margin({ left: 8 })
        .selectedColor('#2979FF')
        .onChange((value: boolean) => {
          if (value) {
            this.selectedIds.add(doc.id)
          } else {
            this.selectedIds.delete(doc.id)
          }
          this.selectedIds = new Set(this.selectedIds)
        })
    }
    .width('100%')
    .padding({ left: 8, right: 8, top: 10, bottom: 10 })
    .backgroundColor(this.selectedIds.has(doc.id) ? '#F0F6FF' : Color.White)
    .borderRadius(12)
    .border({ width: this.selectedIds.has(doc.id) ? 1 : 0, color: '#2979FF' })
    .margin({ bottom: 8 })
    .onClick(() => {
      this.toggleSelect(doc.id)
    })
  }

  @Builder
  BottomBar() {
    Row() {
      this.BottomActionBtn($r('app.media.ic_manage_move1'), '移动', () => this.moveSelected())
      this.BottomActionBtn($r('app.media.z_ic_copy_outline'), '复制', () => this.copySelected())
      this.BottomActionBtn($r('app.media.ic_edit1'), '重命名', () => this.renameSelected())
      this.BottomActionBtn($r('app.media.ic_manage_delete1'), '删除', () => this.deleteSelected())

      Image($r('app.media.detail_bottom'))
        .width(100)
        .height(40)
        .objectFit(ImageFit.Contain)
        .margin({ left: 8, right: 8 })
        .onClick(() => this.exportSelected())
    }
    .width('100%')
    .height(80)
    .backgroundColor(Color.White)
    .padding({ left: 8, right: 8, bottom: 16 })
    .borderRadius({ topLeft: 24, topRight: 24 })
    .shadow({ radius: 8, color: '#1A000000', offsetY: -2 })
  }

  @Builder
  BottomActionBtn(icon: Resource, title: string, onClick: () => void) {
    Column() {
      Image(icon)
        .width(24)
        .height(24)
        .fillColor('#333333')
      Text(title)
        .fontSize(12)
        .fontColor('#333333')
        .margin({ top: 4 })
    }
    .layoutWeight(1)
    .height('100%')
    .justifyContent(FlexAlign.Center)
    .onClick(onClick)
  }

  private getDocThumbnail(doc: DocumentModel): string | Resource {
    switch (doc.docType) {
      case DocType.WORD:
        return $r('app.media.word_list_icon')
      case DocType.EXCEL:
        return $r('app.media.excel_list_icon')
      case DocType.PDF:
        return $r('app.media.pdf_list_icon')
      case DocType.TEXT:
        return $r('app.media.text_list_icon')
      default:
        return doc.thumbnailPath ? doc.thumbnailPath : $r('app.media.document_iron')
    }
  }

  private hasSpecialDocIcon(docType: DocType): boolean {
    return docType === DocType.WORD || docType === DocType.EXCEL ||
      docType === DocType.PDF || docType === DocType.TEXT
  }

  private formatDocInfo(doc: DocumentModel): string {
    const dateStr = DateUtil.format(doc.updatedAt, 'YYYY/MM/DD')
    const timeStr = DateUtil.format(doc.updatedAt, 'HH:mm')
    const dateTime = `${dateStr}  ${timeStr}`
    if (doc.fileSize > 0) {
      const sizeStr = this.formatFileSize(doc.fileSize)
      return `${dateTime}  •  ${sizeStr}`
    }
    return dateTime
  }

  private formatFileSize(bytes: number): string {
    if (bytes <= 0) {
      return '0B'
    }
    if (bytes < 1024) {
      return `${bytes}B`
    }
    if (bytes < 1024 * 1024) {
      return `${(bytes / 1024).toFixed(1)}KB`
    }
    if (bytes < 1024 * 1024 * 1024) {
      return `${(bytes / (1024 * 1024)).toFixed(2)}MB`
    }
    return `${(bytes / (1024 * 1024 * 1024)).toFixed(2)}GB`
  }

  // ===== 移动操作 =====

  private async moveSelected(): Promise<void> {
    const selectedIds = Array.from(this.selectedIds)
    if (selectedIds.length === 0) {
      ToastUtil.warning('请至少选择一个文档')
      return
    }

    // 检查是否包含证件文档
    const selectedDocs = this.filteredDocuments().filter(doc => this.selectedIds.has(doc.id))
    if (selectedDocs.some(doc => isCertificateDocType(doc.docType))) {
      ToastUtil.warning('证件文档不支持移动到文件夹')
      return
    }

    try {
      const folders = await folderService.getFolders()
      this.allFolders = folders
      this.isCopyMode = false
      this.showMovePanel = true
    } catch (err) {
      console.error(`[DocumentManagement] Load folders failed: ${JSON.stringify(err)}`)
      ToastUtil.error('加载文件夹失败')
    }
  }

  private closeMovePanel(): void {
    this.showMovePanel = false
  }

  private async doMoveDocuments(targetFolderId: string): Promise<void> {
    this.closeMovePanel()
    const docIds = Array.from(this.selectedIds)
    const targetFolder = this.allFolders.find((f: Folder) => f.id === targetFolderId)
    const folderName = targetFolder?.name || '文件夹'

    try {
      if (this.isCopyMode) {
        await folderService.copyDocumentsToFolder(docIds, targetFolderId)
        ToastUtil.success(`已复制 ${docIds.length} 个文档到「${folderName}」`)
      } else {
        await folderService.moveDocumentsToFolder(docIds, targetFolderId)
        ToastUtil.success(`已移动 ${docIds.length} 个文档到「${folderName}」`)
      }
      this.selectedIds.clear()
      this.isSelectionMode = false
      await this.loadDocuments()
    } catch (err) {
      console.error(`[DocumentManagement] ${this.isCopyMode ? 'Copy' : 'Move'} documents failed: ${JSON.stringify(err)}`)
      ToastUtil.error(this.isCopyMode ? '复制失败' : '移动失败')
    }
  }

  private async copySelected(): Promise<void> {
    const selectedIds = Array.from(this.selectedIds)
    if (selectedIds.length === 0) {
      ToastUtil.warning('请至少选择一个文档')
      return
    }
    try {
      const folders = await folderService.getFolders()
      this.allFolders = folders
      this.isCopyMode = true
      this.showMovePanel = true
    } catch (err) {
      console.error(`[DocumentManagement] Load folders failed: ${JSON.stringify(err)}`)
      ToastUtil.error('加载文件夹失败')
    }
  }

  // ===== 重命名操作 =====

  private renameSelected(): void {
    if (this.selectedIds.size !== 1) {
      ToastUtil.warning('请选择一个文档进行重命名')
      return
    }

    const selectedId = Array.from(this.selectedIds)[0]
    const doc = this.filteredDocuments().find(d => d.id === selectedId)
    if (doc) {
      this.renameDocId = doc.id
      this.renameDocName = doc.title
      this.showRenamePanel = true
    }
  }

  private closeRenamePanel(): void {
    this.showRenamePanel = false
  }

  private async doRename(): Promise<void> {
    const newName = this.renameDocName.trim()
    if (!newName) {
      ToastUtil.warning('文档名称不能为空')
      return
    }

    this.closeRenamePanel()

    try {
      await documentService.renameDocument(this.renameDocId, newName)
      ToastUtil.success('重命名成功')
      this.selectedIds.clear()
      this.isSelectionMode = false
      await this.loadDocuments()
    } catch (err) {
      console.error(`[DocumentManagement] Rename failed: ${JSON.stringify(err)}`)
      ToastUtil.error('重命名失败')
    }
  }

  // ===== 导出操作 =====

  private async exportSelected(): Promise<void> {
    if (this.selectedIds.size !== 1) {
      ToastUtil.warning('请选择一个文档进行导出')
      return
    }

    // 对齐安卓端：导出需要登录
    if (!(await sessionManager.isLoggedIn())) {
      this.loginSheet.show({
        onSuccess: () => {
          this.exportSelected()
        }
      })
      return
    }

    const selectedId = Array.from(this.selectedIds)[0]
    const doc = this.filteredDocuments().find(d => d.id === selectedId)
    if (!doc) {
      return
    }

    try {
      // 证件照类型走专用导出页
      if (doc.docType === DocType.ID_PHOTO && doc.idPhotoId) {
        const idPhoto = await idPhotoService.getIdPhotoDetail(doc.idPhotoId)
        const spec = idPhoto.specId ? await idPhotoService.getSpecDetail(idPhoto.specId) : null
        router.pushUrl({
          url: RouterPath.ID_PHOTO_EXPORT,
          params: {
            idPhotoId: idPhoto.id,
            specName: spec?.name || '证件照',
            backgroundColor: idPhoto.backgroundColor,
            previewUrl: idPhoto.processedUrl || idPhoto.originalUrl,
            mattingUrl: idPhoto.mattingUrl,
            processedUrl: idPhoto.processedUrl,
            clothesUrl: idPhoto.clothesUrl,
            originalUrl: idPhoto.originalUrl,
            idPhotoJson: JSON.stringify(idPhoto),
            spec: spec ? JSON.stringify(spec) : ''
          }
        })
        return
      }

      const isNonImage = doc.docType === 'pdf' || doc.docType === 'word' || doc.docType === 'excel'
      const pages = await documentService.getPagesByDocumentId(doc.id)
      if (pages.length === 0 && !isNonImage) {
        ToastUtil.warning('当前文档没有可导出的页面')
        return
      }

      router.pushUrl({
        url: RouterPath.DOCUMENT_EXPORT,
        params: {
          documentId: doc.id,
          documentTitle: doc.title,
          documentType: doc.docType,
          pageCount: pages.length || 1,
          previewImages: pages.map((page: PageModel) =>
            page.thumbPath || page.ossThumbnailUrl || page.processedUrl || page.imagePath || page.ossUrl || ''),
          sourceImages: pages.map((page: PageModel) =>
            page.processedUrl || page.imagePath || page.ossUrl || page.originalUrl || ''),
          fileUrl: doc.fileUrl || doc.previewUrl || ''
        }
      })
    } catch (err) {
      console.error(`[DocumentManagement] Export failed: ${JSON.stringify(err)}`)
      ToastUtil.error('导出失败')
    }
  }

  // ===== 移动到文件夹弹窗 =====

  @Builder
  MoveToFolderOverlay() {
    Column() {
      Column()
        .width('100%')
        .layoutWeight(1)
        .backgroundColor('#00000060')
        .onClick(() => this.closeMovePanel())

      Column() {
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

        if (this.allFolders.length === 0) {
          Column() {
            Text('暂无文件夹')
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
      Image($r('app.media.ic_folder'))
        .width(26)
        .height(26)
        .fillColor(folder.color)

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
              .backgroundColor('#F5F5F5')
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

  // ===== 重命名弹窗 =====

  @Builder
  RenameDocOverlay() {
    Column() {
      Column()
        .width('100%')
        .layoutWeight(1)
        .backgroundColor('#00000060')
        .onClick(() => this.closeRenamePanel())

      Column() {
        Row() {
          Text('取消')
            .fontSize(15)
            .fontColor('#999999')
            .onClick(() => this.closeRenamePanel())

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
                this.doRename()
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
}

