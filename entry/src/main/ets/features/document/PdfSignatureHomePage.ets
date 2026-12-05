import { common } from '@kit.AbilityKit'
import { router } from '@kit.ArkUI'
import { ToastUtil } from '../../common/components/ToastUtil'
import { WechatImportGuideDialog } from '../../common/components/WechatImportGuideDialog'
import { RouterPath } from '../../common/router/RouterPath'
import { DocType, DocumentModel } from '../../models/index'
import { cloudDocumentService, CloudFilePayload } from '../../services/CloudDocumentService'
import { documentService } from '../../services/DocumentService'
import { uploadService } from '../../services/UploadService'
import { ImagePicker } from '../../utils/ImagePicker'

@Entry
@Component
struct PdfSignatureHomePage {
  @State private documents: DocumentModel[] = []
  @State private isLoading: boolean = false
  @State private isImporting: boolean = false
  @State private isGridMode: boolean = false
  @State private isSortAscending: boolean = false
  @State private selectedDocumentId: string = ''
  @State private processType: string = 'signature'

  aboutToAppear(): void {
    this.readRouteParams()
    void this.loadDocuments()
  }

  onPageShow(): void {
    void this.loadDocuments()
  }

  private async loadDocuments(): Promise<void> {
    this.isLoading = true
    try {
      const allDocuments = await documentService.getAllDocuments()
      const pdfDocuments: DocumentModel[] = []
      for (let index = 0; index < allDocuments.length; index++) {
        const doc = allDocuments[index]
        if (doc.docType === DocType.PDF) {
          pdfDocuments.push(doc)
        }
      }
      if (this.isSortAscending) {
        pdfDocuments.sort((a: DocumentModel, b: DocumentModel): number => a.updatedAt - b.updatedAt)
      } else {
        pdfDocuments.sort((a: DocumentModel, b: DocumentModel): number => b.updatedAt - a.updatedAt)
      }
      this.documents = pdfDocuments
    } catch (err) {
      console.error(`[PdfSignatureHomePage] 加载最近PDF失败: ${JSON.stringify(err)}`)
      this.documents = []
    } finally {
      this.isLoading = false
    }
  }

  private handleBack(): void {
    router.back()
  }

  private toggleSort(): void {
    this.isSortAscending = !this.isSortAscending
    void this.loadDocuments()
  }

  private toggleViewMode(): void {
    this.isGridMode = !this.isGridMode
  }

  private readRouteParams(): void {
    const params = router.getParams() as Record<string, Object>
    if (params && params['processType']) {
      this.processType = params['processType'] as string
    }
  }

  private selectDocument(doc: DocumentModel): void {
    if (this.selectedDocumentId === doc.id) {
      this.selectedDocumentId = ''
    } else {
      this.selectedDocumentId = doc.id
    }
  }

  private async importLocalPdf(): Promise<void> {
    if (this.isImporting) {
      return
    }
    try {
      const context = getContext(this) as common.UIAbilityContext
      const picker = new ImagePicker(context)
      const result = await picker.pickPdf()
      if (!result.success || result.uris.length === 0) {
        return
      }

      const uri = result.uris[0]
      if (!this.isPdfUri(uri)) {
        ToastUtil.show('只支持PDF文件导入')
        return
      }

      this.isImporting = true
      ToastUtil.showShort('正在导入PDF...')
      const uploaded = await uploadService.uploadFile({
        uri: uri,
        mimeType: 'application/pdf'
      })
      const filePayload: CloudFilePayload = {
        url: uploaded.url,
        fileSize: uploaded.fileSize,
        mimeType: uploaded.mimeType,
        type: 'page'
      }
      const detail = await cloudDocumentService.createDocumentFromFiles(
        this.formatImportTitle(uri),
        DocType.PDF,
        [filePayload],
        undefined,
        true
      )
      ToastUtil.success('PDF导入成功')
      this.openPdfSignatureEditor(detail.document.id)
    } catch (err) {
      console.error(`[PdfSignatureHomePage] 导入PDF失败: ${JSON.stringify(err)}`)
      ToastUtil.error('PDF导入失败')
    } finally {
      this.isImporting = false
    }
  }

  private openWechatImport(): void {
    WechatImportGuideDialog.show()
  }

  private startImport(): void {
    if (!this.selectedDocumentId) {
      ToastUtil.show(`请选择需要${this.getActionName()}的PDF文件`)
      return
    }
    this.openPdfSignatureEditor(this.selectedDocumentId)
  }

  private openPdfSignatureEditor(documentId: string): void {
    if (this.processType === 'removeHandwriting') {
      ToastUtil.showDeveloping()
      return
    }
    router.pushUrl({
      url: RouterPath.DOCUMENT_DETAIL,
      params: {
        documentId: documentId,
        autoPdfSign: 'true',
        pdfEditMode: this.processType
      }
    })
  }

  private getActionName(): string {
    switch (this.processType) {
      case 'edit':
        return '编辑'
      case 'modify':
        return '改内容'
      case 'removeWatermark':
        return '去水印'
      case 'removeHandwriting':
        return '去手写'
      default:
        return '签名'
    }
  }

  private getPageTitle(): string {
    switch (this.processType) {
      case 'edit':
        return 'PDF编辑'
      case 'modify':
        return 'PDF改内容'
      case 'removeWatermark':
        return 'PDF去水印'
      case 'removeHandwriting':
        return 'PDF去手写'
      default:
        return 'PDF签名'
    }
  }

  private getPageSubtitle(): string {
    switch (this.processType) {
      case 'edit':
        return '文字、图章一站式编辑'
      case 'modify':
        return '无需重做，像Word一样直接修改PDF内容'
      case 'removeWatermark':
        return '去除干扰水印 阅读更清晰'
      case 'removeHandwriting':
        return '一键清理手写痕迹 还原整洁文档'
      default:
        return '随时随地添加个人签名'
    }
  }

  private getBackgroundImage(): Resource {
    switch (this.processType) {
      case 'edit':
        return $r('app.media.bg_pdf_process_edit')
      case 'modify':
        return $r('app.media.bg_pdf_process_modify')
      case 'removeWatermark':
        return $r('app.media.bg_pdf_process_remove_watermark')
      case 'removeHandwriting':
        return $r('app.media.bg_pdf_process_remove_handwriting')
      default:
        return $r('app.media.bg_pdf_process_signature')
    }
  }

  private getRecentTitle(doc: DocumentModel): string {
    if (doc.title && doc.title.length > 0) {
      return doc.title
    }
    return `${this.getPageTitle()}-${this.formatNowText()}`
  }

  private formatNowText(): string {
    const now = new Date()
    return `${now.getFullYear()}${this.padTime(now.getMonth() + 1)}${this.padTime(now.getDate())}-${this.padTime(now.getHours())}${this.padTime(now.getMinutes())}${this.padTime(now.getSeconds())}`
  }

  private isPdfUri(uri: string): boolean {
    const lower = uri.toLowerCase()
    return lower.endsWith('.pdf') || lower.includes('.pdf?') || lower.includes('.pdf#')
  }

  private formatImportTitle(uri: string): string {
    const cleanUri = uri.split('?')[0].split('#')[0]
    const slashIndex = cleanUri.lastIndexOf('/')
    let fileName = slashIndex >= 0 ? cleanUri.substring(slashIndex + 1) : cleanUri
    if (fileName.toLowerCase().endsWith('.pdf')) {
      fileName = fileName.substring(0, fileName.length - 4)
    }
    if (fileName.length > 0) {
      return fileName
    }
    const now = new Date()
    const dateStr =
      `${now.getFullYear()}${this.padTime(now.getMonth() + 1)}${this.padTime(now.getDate())}-${this.padTime(now.getHours())}${this.padTime(now.getMinutes())}${this.padTime(now.getSeconds())}`
    return `PDF签名-${dateStr}`
  }

  private padTime(value: number): string {
    return value < 10 ? `0${value}` : `${value}`
  }

  private formatDocInfo(doc: DocumentModel): string {
    const time = doc.updatedAt || doc.createdAt
    if (!time) {
      return ''
    }
    return `${DateUtilLike.formatDateText(time)}更新`
  }

  @Builder
  ImportOptionItem(icon: Resource, text: string, onClick: () => void) {
    Column() {
      Image(icon)
        .width(34)
        .height(34)
        .objectFit(ImageFit.Contain)

      Text(text)
        .fontSize(12)
        .fontColor('#333333')
        .margin({ top: 8 })
    }
    .layoutWeight(1)
    .height(72)
    .backgroundColor(Color.White)
    .borderRadius(8)
    .justifyContent(FlexAlign.Center)
    .alignItems(HorizontalAlign.Center)
    .onClick(() => {
      onClick()
    })
  }

  @Builder
  DocumentListItem(doc: DocumentModel) {
    Row() {
      Stack() {
        Image($r('app.media.pdf_sign_local_icon'))
          .width(26)
          .height(26)
          .objectFit(ImageFit.Contain)
      }
        .width(48)
        .height(48)
        .borderRadius(8)
        .backgroundColor('#FFF2F2')
        .border({ width: 0.5, color: '#F2F2F2' })

      Column() {
        Text(this.getRecentTitle(doc))
          .fontSize(12)
          .fontWeight(FontWeight.Bold)
          .fontColor(Color.Black)
          .width('100%')
          .maxLines(2)
          .textOverflow({ overflow: TextOverflow.Ellipsis })

        Text(this.formatDocInfo(doc))
          .fontSize(9)
          .fontColor('#999999')
          .width('100%')
          .margin({ top: 4 })
          .maxLines(1)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
      }
      .alignItems(HorizontalAlign.Start)
      .layoutWeight(1)
      .height(48)
      .justifyContent(FlexAlign.Center)
      .margin({ left: 12 })

      if (this.selectedDocumentId === doc.id) {
        Stack() {
          Circle()
            .width(18)
            .height(18)
            .fill('#1E90FF')
          Text('✓')
            .fontSize(10)
            .fontColor(Color.White)
            .fontWeight(FontWeight.Bold)
        }
        .margin({ left: 8 })
      } else {
        Circle()
          .width(18)
          .height(18)
          .fill(Color.Transparent)
          .stroke('#CCCCCC')
          .strokeWidth(1.5)
          .margin({ left: 8 })
      }
    }
    .width('100%')
    .padding({ left: 8, right: 8, top: 10, bottom: 10 })
    .onClick(() => this.selectDocument(doc))
  }

  @Builder
  DocumentGridItem(doc: DocumentModel) {
    Column() {
      Stack({ alignContent: Alignment.TopStart }) {
        Stack() {
          Image($r('app.media.pdf_sign_local_icon'))
            .width(34)
            .height(34)
            .objectFit(ImageFit.Contain)
        }
          .width('100%')
          .aspectRatio(1)
          .backgroundColor('#FFF2F2')
          .borderRadius(8)

        if (this.selectedDocumentId === doc.id) {
          Stack() {
            Circle()
              .width(18)
              .height(18)
              .fill('#1E90FF')
            Text('✓')
              .fontSize(10)
              .fontColor(Color.White)
              .fontWeight(FontWeight.Bold)
          }
          .position({ x: '100%', y: '100%' })
          .translate({ x: -24, y: -24 })
        } else {
          Circle()
            .width(18)
            .height(18)
            .fill(Color.Transparent)
            .stroke('#CCCCCC')
            .strokeWidth(1.5)
            .position({ x: '100%', y: '100%' })
            .translate({ x: -24, y: -24 })
        }
      }
      .width('100%')
      .padding({ left: 6, right: 6, top: 6, bottom: 0 })

      Text(this.getRecentTitle(doc))
        .fontSize(9)
        .fontWeight(FontWeight.Bold)
        .fontColor('#333333')
        .maxLines(1)
        .textOverflow({ overflow: TextOverflow.Ellipsis })
        .margin({ top: 3 })
        .textAlign(TextAlign.Center)
        .width('100%')
    }
    .width('100%')
    .padding(8)
    .backgroundColor(Color.White)
    .borderRadius(12)
    .onClick(() => this.selectDocument(doc))
  }

  build() {
    Stack({ alignContent: Alignment.TopStart }) {
      Image(this.getBackgroundImage())
        .width('100%')
        .height('100%')
        .objectFit(ImageFit.Cover)
        .expandSafeArea([SafeAreaType.SYSTEM], [SafeAreaEdge.TOP, SafeAreaEdge.BOTTOM])

      Column() {
        Column() {
          Row() {
            Image($r('app.media.ic_back'))
              .width(40)
              .height(40)
              .padding(8)
              .onClick(() => this.handleBack())
          }
          .width('100%')
          .padding({ left: 16, top: 16 })

          Row() {
            Column() {
              Text(this.getPageTitle())
                .fontSize(28)
                .fontWeight(FontWeight.Bold)
                .fontColor('#333333')
                .margin({ bottom: 8 })

              Text(this.getPageSubtitle())
                .fontSize(13)
                .fontColor('#666666')
                .margin({ bottom: 4 })
            }
            .alignItems(HorizontalAlign.Start)
            .layoutWeight(1)
          }
          .width('100%')
          .padding({ left: 24, right: 24, top: 8, bottom: 24 })
        }
        .width('100%')

        Row() {
          this.ImportOptionItem($r('app.media.pdf_sign_local_icon'), '本地文档', () => {
            void this.importLocalPdf()
          })
          Blank()
            .width(12)
          this.ImportOptionItem($r('app.media.ic_wechat'), '微信导入', () => {
            this.openWechatImport()
          })
        }
        .width('100%')
        .padding({ left: 24, right: 24, bottom: 16 })
        .margin({ bottom: 8 })

        Column() {
          Row() {
            Text('最近使用')
              .fontSize(17)
              .fontWeight(FontWeight.Bold)
              .fontColor('#333333')
              .layoutWeight(1)

            Image(this.isSortAscending ? $r('app.media.ic_sort_time') : $r('app.media.descending_order_sort'))
              .width(32)
              .height(32)
              .padding(4)
              .onClick(() => this.toggleSort())

            Image(this.isGridMode ? $r('app.media.ic_tab_document') : $r('app.media.ic_view_grid'))
              .width(32)
              .height(32)
              .padding(4)
              .margin({ left: 8 })
              .onClick(() => this.toggleViewMode())
          }
          .width('100%')
          .padding({ left: 16, right: 16, top: 16, bottom: 8 })

          if (this.isLoading) {
            Column() {
              LoadingProgress()
                .width(40)
                .height(40)
                .color('#1E90FF')
            }
            .width('100%')
            .layoutWeight(1)
            .justifyContent(FlexAlign.Center)
          } else if (this.documents.length === 0) {
            Column() {
              Image($r('app.media.ic_empty_box'))
                .width(80)
                .height(80)

              Text('还没有可签名的PDF文件')
                .fontSize(16)
                .fontWeight(FontWeight.Bold)
                .fontColor('#333333')
                .margin({ top: 12 })

              Text('请先导入PDF后再试')
                .fontSize(13)
                .fontColor('#666666')
                .margin({ top: 4 })
            }
            .width('100%')
            .layoutWeight(1)
            .justifyContent(FlexAlign.Center)
          } else {
            if (this.isGridMode) {
              Grid() {
                ForEach(this.documents, (doc: DocumentModel) => {
                  GridItem() {
                    this.DocumentGridItem(doc)
                  }
                })
              }
              .columnsTemplate('1fr 1fr 1fr')
              .columnsGap(10)
              .rowsGap(10)
              .padding({ left: 12, right: 12, top: 4, bottom: 16 })
              .layoutWeight(1)
            } else {
              List() {
                ForEach(this.documents, (doc: DocumentModel) => {
                  ListItem() {
                    this.DocumentListItem(doc)
                  }
                })
              }
              .padding({ left: 12, right: 12, top: 4, bottom: 16 })
              .layoutWeight(1)
              .scrollBar(BarState.Off)
            }
          }
        }
        .layoutWeight(1)

        Column() {
          Button(this.isImporting ? '正在导入...' : '导入')
            .width(287)
            .height(46)
            .backgroundColor('#1E90FF')
            .fontColor(Color.White)
            .fontSize(16)
            .borderRadius(23)
            .enabled(!this.isImporting && this.selectedDocumentId !== '')
            .opacity(!this.isImporting && this.selectedDocumentId !== '' ? 1 : 0.6)
            .onClick(() => this.startImport())
        }
        .width('100%')
        .padding({ top: 24, bottom: 24 })
        .backgroundColor(Color.Transparent)
      }
      .width('100%')
      .height('100%')
      .padding({ top: 32 })

      if (this.isImporting) {
        Column() {
          Column() {
            LoadingProgress()
              .width(80)
              .height(80)
              .color(Color.White)

            Text('正在导入PDF...')
              .fontColor(Color.White)
              .fontSize(16)
              .margin({ top: 16 })
          }
          .padding(24)
          .backgroundColor('#CC000000')
          .borderRadius(16)
        }
        .width('100%')
        .height('100%')
        .backgroundColor('#80000000')
        .justifyContent(FlexAlign.Center)
        .alignItems(HorizontalAlign.Center)
      }
    }
    .width('100%')
    .height('100%')
  }
}

class DateUtilLike {
  static formatDateText(value: number): string {
    const date = new Date(value)
    const year = date.getFullYear()
    const month = DateUtilLike.pad(date.getMonth() + 1)
    const day = DateUtilLike.pad(date.getDate())
    const hour = DateUtilLike.pad(date.getHours())
    const minute = DateUtilLike.pad(date.getMinutes())
    return `${year}/${month}/${day}  ${hour}:${minute}`
  }

  private static pad(value: number): string {
    return value < 10 ? `0${value}` : `${value}`
  }
}
