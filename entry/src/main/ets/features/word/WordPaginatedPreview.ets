/**
 * Word 分页预览组件
 * 使用 Swiper 实现水平翻页，每页由 WordPageView 渲染
 * 轻量化方案：纯 ArkUI 原生渲染，无 WebView
 */
import { display } from '@kit.ArkUI'
import { WordPaginatedDocument, ptToVp } from './WordPaginatedModels'
import { WordPageView } from './WordPageView'

@Component
export struct WordPaginatedPreview {
  @Prop document: WordPaginatedDocument
  /** 文档版本号，父组件每次更新 document 时递增，用于强制 ForEach 重建 */
  @Prop docVersion: number = 0
  @State currentPage: number = 0
  @State screenWidth: number = 360
  /** 外部翻页回调 */
  onPageChanged?: (currentPage: number, totalPages: number) => void
  /** 外部控制跳转页码（1-based），父组件修改此值触发翻页 */
  @Prop @Watch('onTargetPageChanged') targetPage: number = 0

  private swiperController: SwiperController = new SwiperController()

  onTargetPageChanged(): void {
    if (this.targetPage > 0 && this.targetPage <= this.document.pages.length) {
      const index = this.targetPage - 1
      if (index !== this.currentPage) {
        this.currentPage = index
        this.swiperController.changeIndex(index)
      }
    }
  }

  aboutToAppear(): void {
    console.info(`[WORD_DEBUG] WordPaginatedPreview aboutToAppear: totalPages=${this.document.pages.length}, blocks=${this.document.blockOrder.length}`)
    this.document.pages.forEach((page, i) => {
      console.info(`[WORD_DEBUG] WordPaginatedPreview page[${i}]: blockIds=${JSON.stringify(page.blockIds)}`)
    })
    try {
      const d = display.getDefaultDisplaySync()
      this.screenWidth = px2vp(d.width)
    } catch (_e) {
      this.screenWidth = 360
    }
  }

  build() {
    Column() {
      if (this.document.pages.length === 0) {
        this.EmptyContent()
      } else {
        Stack({ alignContent: Alignment.Bottom }) {
          Swiper(this.swiperController) {
            ForEach(this.document.pages, (page: object, index: number) => {
              this.PageContainer(index)
            }, (_page: object, index: number) => `wp_v${this.docVersion}_${index}`)
          }
          .width('100%')
          .height('100%')
          .indicator(false)
          .index(this.currentPage)
          .onChange((index: number) => {
            this.currentPage = index
            this.onPageChanged?.(index + 1, this.document.pages.length)
          })

          // 底部页码指示器（已移到外部 DocPaginationBar，此处不再显示）
        }
        .width('100%')
        .height('100%')
      }
    }
    .width('100%')
    .height('100%')
    .backgroundColor('#E8E8E8')
  }

  @Builder
  PageContainer(pageIndex: number) {
    Scroll() {
      Column() {
        WordPageView({
          document: this.document,
          page: this.document.pages[pageIndex],
          scaleFactor: this.calcScaleFactor()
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
  }

  @Builder
  EmptyContent() {
    Column() {
      Text('文档无内容')
        .fontSize(14)
        .fontColor('#999999')
    }
    .width('100%')
    .height('100%')
    .justifyContent(FlexAlign.Center)
    .alignItems(HorizontalAlign.Center)
  }

  /** 根据屏幕宽度计算页面缩放系数，让页面宽度铺满屏幕 */
  private calcScaleFactor(): number {
    const pageWidthVp = ptToVp(this.document.meta.pageWidth)
    const availableWidth = this.screenWidth - 16 // 两侧 padding 8
    if (pageWidthVp <= 0) {
      return 1
    }
    return availableWidth / pageWidthVp
  }

  /** 供外部调用翻到指定页 */
  goToPage(page: number): void {
    if (page >= 0 && page < this.document.pages.length) {
      this.currentPage = page
      this.swiperController.changeIndex(page)
    }
  }
}
