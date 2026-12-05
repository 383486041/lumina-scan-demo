import { router } from '@kit.ArkUI';
import { feedbackService } from '../../services/FeedbackService';
import { ossService } from '../../services/OssService';
import { FeedbackDetail } from '../../models';
import { ToastUtil } from '../../common/components/ToastUtil';

@Entry
@Component
struct FeedbackDetailPage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @State feedbackId: number = 0;
  @State feedbackDetail: FeedbackDetail | null = null;
  @State displayPictureUrls: string[] = [];
  @State isLoading: boolean = false;

  aboutToAppear() {
    const params = router.getParams() as Record<string, Object>;
    if (params && params.id) {
      this.feedbackId = params.id as number;
      console.info(`[FeedbackDetailPage] aboutToAppear: feedbackId=${this.feedbackId}`);
      this.loadDetail();
    } else {
      console.warn('[FeedbackDetailPage] invalid route params');
      ToastUtil.show('参数错误');
      router.back();
    }
  }

  async loadDetail() {
    this.isLoading = true;
    try {
      console.info(`[FeedbackDetailPage] loadDetail start: feedbackId=${this.feedbackId}`);
      const detail = await feedbackService.getFeedbackDetail(this.feedbackId);
      const displayUrls = await this.resolvePictureUrls(detail.pictureUrls);
      this.feedbackDetail = detail;
      this.displayPictureUrls = displayUrls;
      const firstPicture = displayUrls.length > 0 ? displayUrls[0].substring(0, 120) : 'EMPTY';
      console.info(
        `[FeedbackDetailPage] loadDetail success: feedbackId=${this.feedbackId}, rawPictureCount=${detail.pictureUrls.length}, displayPictureCount=${displayUrls.length}, firstPicture=${firstPicture}`
      );
      if (detail.pictureUrls.length === 0) {
        console.warn(`[FeedbackDetailPage] no pictures returned from detail api: feedbackId=${this.feedbackId}`);
      }
    } catch (e) {
      console.error(`[FeedbackDetailPage] loadDetail failed: ${JSON.stringify(e)}`);
      ToastUtil.show('详情加载失败');
    } finally {
      this.isLoading = false;
    }
  }

  private async resolvePictureUrls(urls: string[]): Promise<string[]> {
    const resolved: string[] = []
    for (let i = 0; i < urls.length; i++) {
      const url = urls[i]
      if (!url) {
        continue
      }
      try {
        const accessibleUrl = ossService.isPrivateOssUrl(url) ? await ossService.getAccessibleUrl(url) : url
        resolved.push(accessibleUrl)
        console.info(
          `[FeedbackDetailPage] resolvePictureUrl[${i}]: private=${ossService.isPrivateOssUrl(url) ? 'Y' : 'N'}, resolved=${accessibleUrl ? 'Y' : 'N'}`
        )
      } catch (err) {
        console.warn(`[FeedbackDetailPage] resolvePictureUrl failed[${i}]: ${JSON.stringify(err)}`)
        resolved.push(url)
      }
    }
    return resolved
  }

  getStatusColor(status: string): string {
    switch (status) {
      case 'pending':
        return '#FF9500';
      case 'replied':
      case 'resolved':
        return '#34C759';
      default:
        return '#8E8E93';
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
        
        Text('反馈详情')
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
      } else if (this.feedbackDetail) {
        Scroll() {
          Column() {
            // 状态卡片
            Row() {
              Column() {
                Text('反馈状态')
                  .fontSize(14)
                  .fontColor('#999999')
                Text(this.getStatusText(this.feedbackDetail.status))
                  .fontSize(20)
                  .fontWeight(FontWeight.Bold)
                  .fontColor(this.getStatusColor(this.feedbackDetail.status))
                  .margin({ top: 4 })
              }
              .alignItems(HorizontalAlign.Start)
              
              Blank()
              
              Text(this.formatDate(this.feedbackDetail.createdAt))
                .fontSize(12)
                .fontColor('#999999')
            }
            .width('100%')
            .padding(20)
            .backgroundColor(Color.White)
            .borderRadius(16)
            .margin({ bottom: 16 })

            // 内容卡片
            Column() {
              Text('反馈内容')
                .fontSize(16)
                .fontWeight(FontWeight.Bold)
                .fontColor('#333333')
                .margin({ bottom: 12 })
              
              Text(`类型：${this.feedbackDetail.feedbackType === 'bug' ? 'Bug 反馈' : this.feedbackDetail.feedbackType === 'feature' ? '功能建议' : '其他'}`)
                .fontSize(14)
                .fontColor('#666666')
                .margin({ bottom: 8 })

              Text(this.feedbackDetail.feedbackContent)
                .fontSize(14)
                .fontColor('#333333')
                .lineHeight(22)

              if (this.displayPictureUrls.length > 0) {
                Flex({ wrap: FlexWrap.Wrap }) {
                  ForEach(this.displayPictureUrls, (url: string) => {
                    Image(url)
                      .width('30%')
                      .aspectRatio(1)
                      .borderRadius(8)
                      .margin({ right: '3%', bottom: 10 })
                      .onClick(() => {
                        // 预览图片逻辑（可选）
                      })
                  })
                }
                .margin({ top: 16 })
              }
            }
            .width('100%')
            .padding(20)
            .backgroundColor(Color.White)
            .borderRadius(16)
            .alignItems(HorizontalAlign.Start)
            .margin({ bottom: 16 })

            // 官方回复卡片
            if (this.feedbackDetail.reply) {
              Column() {
                Row() {
                  Image($r('app.media.startIcon')) // 使用应用图标作为客服头像
                    .width(24)
                    .height(24)
                    .borderRadius(12)
                  Text('客服回复')
                    .fontSize(16)
                    .fontWeight(FontWeight.Bold)
                    .fontColor('#333333')
                    .margin({ left: 8 })
                }
                .margin({ bottom: 12 })

                Text(this.feedbackDetail.reply)
                  .fontSize(14)
                  .fontColor('#5B7CE6')
                  .lineHeight(22)
                  .backgroundColor('#F0F4FF')
                  .padding(12)
                  .borderRadius(8)
                  .width('100%')
              }
              .width('100%')
              .padding(20)
              .backgroundColor(Color.White)
              .borderRadius(16)
              .alignItems(HorizontalAlign.Start)
            }
          }
          .padding(16)
        }
        .layoutWeight(1)
        .width('100%')
        .align(Alignment.TopStart)
      }
    }
    .width('100%')
    .height('100%')
    .backgroundColor('#F7F8FA')
  }
}
