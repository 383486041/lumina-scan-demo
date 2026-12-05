import { router } from '@kit.ArkUI';
import { feedbackService } from '../../services/FeedbackService';
import { FeedbackListItem } from '../../models';
import { ToastUtil } from '../../common/components/ToastUtil';

@Entry
@Component
struct FeedbackHistoryPage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @State feedbackList: FeedbackListItem[] = [];
  @State isLoading: boolean = false;
  @State totalCount: number = 0;
  @State pendingCount: number = 0;
  @State repliedCount: number = 0;

  aboutToAppear() {
    this.loadFeedbackList();
  }

  async loadFeedbackList() {
    this.isLoading = true;
    try {
      const list = await feedbackService.getFeedbackList();
      this.feedbackList = list;
      this.totalCount = list.length;
      this.pendingCount = list.filter(item =>
        item.status === 'pending' || item.status === 'processing' || item.status === '0' || item.status === 'open'
      ).length;
      this.repliedCount = list.filter(item =>
        item.status === 'replied' || item.status === 'resolved' || item.status === 'closed' || item.status === '1' || item.status === '2'
      ).length;
    } catch (e) {
      console.error('Failed to load feedback list', e);
      ToastUtil.show('加载失败，请重试');
    } finally {
      this.isLoading = false;
    }
  }

  getStatusColor(status: string): string {
    switch (status) {
      case 'pending':
        return '#FF9500'; // 橙色
      case 'replied':
      case 'resolved':
        return '#34C759'; // 绿色
      default:
        return '#8E8E93'; // 灰色
    }
  }

  formatDate(dateStr?: string): string {
    if (!dateStr) return ''
    try {
      const directDate = new Date(dateStr)
      const date = !isNaN(directDate.getTime())
        ? directDate
        : new Date(dateStr.includes(' ') ? dateStr.replace(' ', 'T') : dateStr)
      if (isNaN(date.getTime())) return dateStr.substring(0, 10)
      const y = date.getFullYear()
      const m = (date.getMonth() + 1).toString().padStart(2, '0')
      const d = date.getDate().toString().padStart(2, '0')
      return `${y}-${m}-${d}`
    } catch (e) {
      return dateStr.substring(0, 10)
    }
  }

  getStatusText(status: string): string {
    switch (status) {
      case 'pending':
        return '处理中';
      case 'replied':
        return '已回复';
      case 'resolved':
        return '已解决';
      default:
        return '未知';
    }
  }

  build() {
    Column() {
      // 顶部导航栏
      Row() {
        Image($r('app.media.ic_back'))
          .width(24)
          .height(24)
          .onClick(() => {
            router.back();
          })
        
        Text('反馈历史')
          .fontSize(18)
          .fontWeight(FontWeight.Bold)
          .fontColor('#333333')
          .layoutWeight(1)
          .textAlign(TextAlign.Center)
          .margin({ right: 24 })
      }
      .width('100%')
      .height(56 + this.topSafeHeight)
      .padding({ top: this.topSafeHeight, left: 16, right: 16 })
      .backgroundColor(Color.White)

      // 统计数据
      Row() {
        Column() {
          Text(`${this.totalCount}`)
            .fontSize(20)
            .fontWeight(FontWeight.Bold)
            .fontColor('#333333')
          Text('全部反馈')
            .fontSize(12)
            .fontColor('#999999')
            .margin({ top: 4 })
        }

        Column() {
          Text(`${this.pendingCount}`)
            .fontSize(20)
            .fontWeight(FontWeight.Bold)
            .fontColor('#333333')
          Text('处理中')
            .fontSize(12)
            .fontColor('#999999')
            .margin({ top: 4 })
        }

        Column() {
          Text(`${this.repliedCount}`)
            .fontSize(20)
            .fontWeight(FontWeight.Bold)
            .fontColor('#333333')
          Text('已回复')
            .fontSize(12)
            .fontColor('#999999')
            .margin({ top: 4 })
        }
      }
      .width('100%')
      .padding(16)
      .backgroundColor(Color.White)
      .justifyContent(FlexAlign.SpaceAround)

      if (this.isLoading) {
        Column() {
          LoadingProgress()
            .width(40)
            .height(40)
          Text('加载中...')
            .fontSize(14)
            .fontColor('#999999')
            .margin({ top: 8 })
        }
        .layoutWeight(1)
        .width('100%')
        .justifyContent(FlexAlign.Center)
      } else if (this.feedbackList.length === 0) {
        Column() {
          Image($r('app.media.ic_empty_data'))
            .width(120)
            .height(120)
          Text('暂无反馈记录')
            .fontSize(14)
            .fontColor('#999999')
            .margin({ top: 16 })
        }
        .layoutWeight(1)
        .width('100%')
        .justifyContent(FlexAlign.Center)
      } else {
        List() {
          ForEach(this.feedbackList, (item: FeedbackListItem) => {
            ListItem() {
              Column() {
                Row() {
                  Text(item.title)
                    .fontSize(16)
                    .fontWeight(FontWeight.Medium)
                    .fontColor('#333333')
                    .layoutWeight(1)
                    .maxLines(1)
                    .textOverflow({ overflow: TextOverflow.Ellipsis })
                  
                  Text(this.getStatusText(item.status))
                    .fontSize(12)
                    .fontColor(this.getStatusColor(item.status))
                    .padding({ left: 8, right: 8, top: 4, bottom: 4 })
                    .backgroundColor(this.getStatusColor(item.status) + '1A') // 10% 透明度背景
                    .borderRadius(4)
                }
                .width('100%')

                Row() {
                  Text(item.feedbackType === 'bug' ? 'Bug 反馈' : item.feedbackType === 'feature' ? '功能建议' : '其他')
                    .fontSize(13)
                    .fontColor('#999999')
                  
                  Blank()

                  Text(this.formatDate(item.createdAt))
                    .fontSize(13)
                    .fontColor('#999999')
                }
                .width('100%')
                .margin({ top: 12 })
              }
              .width('100%')
              .padding(16)
              .backgroundColor(Color.White)
              .borderRadius(12)
              .margin({ bottom: 12 })
              .onClick(() => {
                router.pushUrl({
                  url: 'features/settings/FeedbackDetailPage',
                  params: { id: item.id }
                })
              })
            }
            .padding({ left: 16, right: 16 })
          })
        }
        .layoutWeight(1)
        .width('100%')
        .padding({ top: 12 })
        .backgroundColor('#F7F8FA')
      }
    }
    .width('100%')
    .height('100%')
    .backgroundColor('#F7F8FA')
  }

}
