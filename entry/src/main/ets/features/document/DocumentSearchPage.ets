/**
 * 文档搜索页面
 * 参考安卓版 DocumentSearchActivity 实现
 * 支持实时搜索、搜索历史（最多10条）、结果计数
 */
import { router } from '@kit.ArkUI'
import { RouterPath } from '../../common/router/RouterPath'
import { DocumentModel, DocType, isCertificateDocType } from '../../models/index'
import { EmptyView, EmptyType } from '../../common/components/EmptyView'
import { ToastUtil } from '../../common/components/ToastUtil'
import { documentService } from '../../services/DocumentService'
import { ThumbnailResolver } from '../../services/ThumbnailResolver'
import { KVStore } from '../../common/storage/KVStore'
import { STORAGE_KEYS } from '../../common/Constants'
import { DateUtil, createDebounce } from '../../utils/index'

interface DocumentDetailRouteParams {
  documentId: string
}

interface IdCardPreviewRouteParams {
  docId: string
  title: string
}

const MAX_HISTORY_SIZE = 10

@Entry
@Component
struct DocumentSearchPage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @State searchText: string = ''
  @State searchResults: DocumentModel[] = []
  @State isSearching: boolean = false
  @State hasSearched: boolean = false
  @State searchHistory: string[] = []
  @State totalDocCount: number = 0

  private debouncedSearch: () => void = createDebounce(() => {
    this.performSearch(this.searchText)
  }, 300)

  aboutToAppear(): void {
    this.loadHistory()
    this.loadTotalCount()
  }

  private async loadTotalCount(): Promise<void> {
    try {
      const stats = await documentService.getDocumentStats()
      this.totalDocCount = stats.documentCount
    } catch (_e) {
      // ignore
    }
  }

  // ===== 搜索历史管理 =====

  private async loadHistory(): Promise<void> {
    try {
      const saved = await KVStore.getObject<string[]>(STORAGE_KEYS.SEARCH_HISTORY)
      if (saved && Array.isArray(saved)) {
        this.searchHistory = saved.filter((s: string) => s.trim().length > 0)
      }
    } catch (_e) {
      // ignore
    }
  }

  private async saveKeyword(keyword: string): Promise<void> {
    const trimmed = keyword.trim()
    if (!trimmed) {
      return
    }
    // 去重：移除已有的相同关键词
    let history = this.searchHistory.filter((s: string) => s !== trimmed)
    // 新关键词插入头部
    history.unshift(trimmed)
    // 限制最大条数
    if (history.length > MAX_HISTORY_SIZE) {
      history = history.slice(0, MAX_HISTORY_SIZE)
    }
    this.searchHistory = history
    try {
      await KVStore.putObject(STORAGE_KEYS.SEARCH_HISTORY, history)
    } catch (_e) {
      // ignore
    }
  }

  private async clearHistory(): Promise<void> {
    this.searchHistory = []
    try {
      await KVStore.delete(STORAGE_KEYS.SEARCH_HISTORY)
    } catch (_e) {
      // ignore
    }
  }

  // ===== 搜索逻辑 =====

  private async performSearch(query: string): Promise<void> {
    if (!query.trim()) {
      this.searchResults = []
      this.hasSearched = false
      return
    }

    this.isSearching = true
    this.hasSearched = true

    try {
      const results = await documentService.searchDocuments(query)
      ThumbnailResolver.resolveLocalPaths(results)
      this.searchResults = results
      this.resolveCloudThumbnails()
    } catch (err) {
      console.error(`[DocumentSearch] Search failed: ${JSON.stringify(err)}`)
      ToastUtil.error('搜索失败')
    } finally {
      this.isSearching = false
    }
  }

  /**
   * 提交搜索（键盘确认或点击历史标签）：执行搜索 + 保存历史
   */
  private submitSearch(keyword: string): void {
    const trimmed = keyword.trim()
    if (!trimmed) {
      return
    }
    this.searchText = trimmed
    this.saveKeyword(trimmed)
    this.performSearch(trimmed)
  }

  private onSearchChange(value: string): void {
    this.searchText = value
    this.debouncedSearch()
  }

  private navigateToDetail(doc: DocumentModel): void {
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

  private goBack(): void {
    router.back()
  }

  private async resolveCloudThumbnails(): Promise<void> {
    const context = getContext(this)
    const updated = await ThumbnailResolver.resolveCloudThumbnails(this.searchResults, context.cacheDir)
    if (updated) {
      this.searchResults = [...this.searchResults]
    }
  }

  private getResultTitle(): string {
    if (this.isSearching) {
      return '正在搜索...'
    }
    const trimmed = this.searchText.trim()
    if (trimmed) {
      return `找到 ${this.searchResults.length} 个结果`
    }
    return `本地文档（${this.totalDocCount}）`
  }

  build() {
    Column() {
      // 搜索栏
      Row() {
        // 返回按钮
        Image($r('app.media.ic_back'))
          .width(24)
          .height(24)
          .margin({ right: 12 })
          .onClick(() => this.goBack())

        // 搜索框
        Row() {
          Image($r('app.media.ic_search'))
            .width(16)
            .height(16)
            .opacity(0.5)
            .margin({ left: 12 })

          TextInput({ placeholder: '请输入文档名称', text: this.searchText })
            .layoutWeight(1)
            .height(36)
            .backgroundColor(Color.Transparent)
            .placeholderColor('#999999')
            .fontSize(14)
            .defaultFocus(true)
            .onChange((value: string) => this.onSearchChange(value))
            .onSubmit(() => this.submitSearch(this.searchText))

          // 清除按钮
          if (this.searchText) {
            Image($r('app.media.ic_close'))
              .width(16)
              .height(16)
              .opacity(0.5)
              .margin({ right: 12 })
              .onClick(() => {
                this.searchText = ''
                this.searchResults = []
                this.hasSearched = false
              })
          }
        }
        .layoutWeight(1)
        .height(40)
        .backgroundColor('#F6F7FB')
        .borderRadius(12)
      }
      .width('100%')
      .height(this.topSafeHeight + 56)
      .padding({ left: 16, right: 16, top: this.topSafeHeight })
      .backgroundColor(Color.White)

      // 主内容区
      Scroll() {
        Column() {
          // 搜索历史（仅在未输入时显示）
          if (!this.searchText && !this.hasSearched && this.searchHistory.length > 0) {
            Column() {
              // 历史标题栏
              Row() {
                Text('搜索历史')
                  .fontSize(16)
                  .fontWeight(FontWeight.Bold)
                  .fontColor('#1F2329')
                  .layoutWeight(1)

                Image($r('app.media.ic_delete'))
                  .width(20)
                  .height(20)
                  .opacity(0.4)
                  .onClick(() => this.clearHistory())
              }
              .width('100%')
              .padding({ left: 16, right: 16, top: 16, bottom: 12 })

              // 历史标签
              Flex({ wrap: FlexWrap.Wrap }) {
                ForEach(this.searchHistory, (keyword: string) => {
                  Text(keyword)
                    .fontSize(13)
                    .fontColor('#6F717C')
                    .backgroundColor('#F4F5F9')
                    .borderRadius(16)
                    .padding({ left: 14, right: 14, top: 7, bottom: 7 })
                    .margin({ right: 10, bottom: 10 })
                    .maxLines(1)
                    .textOverflow({ overflow: TextOverflow.Ellipsis })
                    .constraintSize({ maxWidth: '60%' })
                    .onClick(() => this.submitSearch(keyword))
                })
              }
              .width('100%')
              .padding({ left: 16, right: 16, bottom: 8 })
            }
            .width('100%')
            .backgroundColor(Color.White)
            .borderRadius(12)
            .margin({ top: 8, left: 12, right: 12 })
          }

          // 搜索结果区
          if (this.isSearching) {
            Column() {
              LoadingProgress()
                .width(40)
                .height(40)
            }
            .width('100%')
            .height(300)
            .justifyContent(FlexAlign.Center)
          } else if (this.hasSearched && this.searchResults.length === 0) {
            EmptyView({
              type: EmptyType.NO_SEARCH_RESULT
            })
              .margin({ top: 80 })
          } else if (this.searchResults.length > 0) {
            // 结果标题
            Text(this.getResultTitle())
              .fontSize(14)
              .fontColor('#999999')
              .padding({ left: 16, right: 16, top: 12, bottom: 8 })
              .width('100%')

            // 结果列表
            ForEach(this.searchResults, (doc: DocumentModel) => {
              this.SearchResultItem(doc)
            })
          }
        }
        .width('100%')
        .constraintSize({ minHeight: '100%' })
      }
      .layoutWeight(1)
      .scrollBar(BarState.Off)
    }
    .width('100%')
    .height('100%')
    .backgroundColor('#F5F5F5')
  }

  @Builder
  SearchResultItem(doc: DocumentModel) {
    Row() {
      // 缩略图
      Image(doc.thumbnailPath || $r('app.media.document_iron'))
        .width(48)
        .height(48)
        .objectFit(ImageFit.Cover)
        .borderRadius(8)
        .backgroundColor('#F0F0F0')

      // 文档信息
      Column() {
        Text(doc.title)
          .fontSize(12)
          .fontColor('#333333')
          .fontWeight(FontWeight.Medium)
          .maxLines(1)
          .textOverflow({ overflow: TextOverflow.Ellipsis })

        Row() {
          Text(`${doc.pageCount}页`)
            .fontSize(9)
            .fontColor('#999999')

          Text(' · ')
            .fontSize(9)
            .fontColor('#CCCCCC')

          Text(DateUtil.formatRelative(doc.updatedAt))
            .fontSize(9)
            .fontColor('#999999')
        }
        .margin({ top: 4 })
      }
      .alignItems(HorizontalAlign.Start)
      .layoutWeight(1)
      .height(48)
      .justifyContent(FlexAlign.Center)
      .margin({ left: 12 })

      // 箭头
      Image($r('app.media.ic_arrow_right'))
        .width(16)
        .height(16)
        .opacity(0.3)
    }
    .width('100%')
    .padding({ left: 8, right: 8, top: 10, bottom: 10 })
    .backgroundColor(Color.White)
    .borderRadius(12)
    .margin({ bottom: 8, left: 12, right: 12 })
    .onClick(() => this.navigateToDetail(doc))
  }
}
