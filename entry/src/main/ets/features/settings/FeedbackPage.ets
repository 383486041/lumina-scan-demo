import { router } from '@kit.ArkUI';
import { photoAccessHelper } from '@kit.MediaLibraryKit';
import { BusinessError } from '@kit.BasicServicesKit';
import { feedbackService } from '../../services/FeedbackService';
import { uploadService } from '../../services/UploadService';
import { FeedbackType } from '../../models';
import { ToastUtil } from '../../common/components/ToastUtil';
import { sessionManager } from '../../services/SessionManager';

@Entry
@Component
struct FeedbackPage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @State textContent: string = '';
  @State feedbackTypes: FeedbackType[] = [
    { value: 'bug', label: 'Bug 反馈' },
    { value: 'feature', label: '功能建议' },
    { value: 'other', label: '其他' }
  ];
  @State selectedType: FeedbackType = this.feedbackTypes[0];
  @State selectedImage: string = '';
  @State isSubmitting: boolean = false;
  @State isLoadingTypes: boolean = false;

  aboutToAppear() {
    this.loadFeedbackTypes();
  }

  async loadFeedbackTypes() {
    this.isLoadingTypes = true;
    try {
      const types = await feedbackService.getFeedbackTypes();
      if (types.length > 0) {
        this.feedbackTypes = types;
        this.selectedType = types[0];
      }
    } catch (e) {
      console.error('Failed to load feedback types', e);
    } finally {
      this.isLoadingTypes = false;
    }
  }

  async selectImage() {
    try {
      const photoSelectOptions = new photoAccessHelper.PhotoSelectOptions();
      photoSelectOptions.MIMEType = photoAccessHelper.PhotoViewMIMETypes.IMAGE_TYPE;
      photoSelectOptions.maxSelectNumber = 1;
      const photoViewPicker = new photoAccessHelper.PhotoViewPicker();
      const result = await photoViewPicker.select(photoSelectOptions);
      if (result.photoUris.length > 0) {
        this.selectedImage = result.photoUris[0];
      }
    } catch (err) {
      const error = err as BusinessError;
      console.error(`PhotoViewPicker.select failed, code is ${error.code}, message is ${error.message}`);
    }
  }

  async submitFeedback() {
    if (this.textContent.trim().length < 10) {
      ToastUtil.show('请输入至少10个字的反馈内容');
      return;
    }

    if (this.isSubmitting) return;
    this.isSubmitting = true;

    try {
      let imageUrls: string[] = [];
      if (this.selectedImage) {
        const uploadResult = await uploadService.uploadFile({
          uri: this.selectedImage
        });
        imageUrls.push(uploadResult.url);
      }

      const phone = await sessionManager.getUserPhone();
      const contact = (phone && !phone.includes('*')) ? phone : undefined;

      await feedbackService.submitFeedback({
        feedbackType: this.selectedType.value,
        title: this.textContent.substring(0, 20),
        feedbackContent: this.textContent,
        pictureUrls: imageUrls,
        contactInfo: contact
      });

      ToastUtil.show('提交成功，感谢您的反馈！');
      this.textContent = '';
      this.selectedImage = '';
      
      // 延迟关闭页面
      setTimeout(() => {
        router.back();
      }, 1500);

    } catch (e) {
      console.error('Failed to submit feedback', e);
      ToastUtil.show(e.message || '提交失败，请重试');
    } finally {
      this.isSubmitting = false;
    }
  }

  build() {
    Stack() {
      Image($r('app.media.login_bg'))
        .width('100%')
        .height('100%')
        .objectFit(ImageFit.Cover)
        .expandSafeArea([SafeAreaType.SYSTEM], [SafeAreaEdge.TOP, SafeAreaEdge.BOTTOM])

      Column() {
        // 顶部导航栏
        Row() {
          Image($r('app.media.ic_back'))
            .width(24)
            .height(24)
            .onClick(() => {
              router.back();
            })
          
          Text('建议与反馈')
            .fontSize(18)
            .fontWeight(FontWeight.Bold)
            .fontColor('#333333')
            .layoutWeight(1)
            .textAlign(TextAlign.Center)
          
          Text('反馈历史')
            .fontSize(14)
            .fontColor('#5B7CE6')
            .padding(8)
            .onClick(() => {
              router.pushUrl({ url: 'features/settings/FeedbackHistoryPage' })
            })
        }
        .width('100%')
        .height(this.topSafeHeight + 56)
        .padding({ left: 16, right: 16, top: this.topSafeHeight })

        Scroll() {
          Column() {
            // 问候语
            Text('您好，')
              .fontSize(36)
              .fontWeight(FontWeight.Bold)
              .fontColor('#2B3A67')
              .width('100%')
              .margin({ bottom: 8 })

            Text('请留下您宝贵的意见，我们将不断改进！')
              .fontSize(14)
              .fontColor('#666666')
              .width('100%')
              .margin({ bottom: 24 })

            // 反馈表单卡片
            Column() {
              // 反馈类型选择
              Row() {
                Text('反馈类型')
                  .fontSize(16)
                  .fontColor('#333333')
                  .fontWeight(FontWeight.Medium)
                
                Blank()

                Select(this.feedbackTypes.map((t: FeedbackType): SelectOption => {
                  return { value: t.label } as SelectOption
                }))
                  .selected(this.feedbackTypes.findIndex(t => t.value === this.selectedType.value))
                  .value(this.selectedType.label)
                  .font({ size: 14 })
                  .selectedOptionFont({ size: 14 })
                  .optionFont({ size: 14 })
                  .onSelect((index: number) => {
                    this.selectedType = this.feedbackTypes[index];
                  })
              }
              .width('100%')
              .height(48)
              .margin({ bottom: 16 })

              Divider().color('#F0F0F0').margin({ bottom: 16 })

              TextArea({ placeholder: '请详细描述您遇到的问题或建议...', text: this.textContent })
                .height(150)
                .backgroundColor('#F7F8FA')
                .borderRadius(8)
                .padding({ left: 12, right: 12, top: 10, bottom: 10 })
                .fontSize(14)
                .fontColor('#333333')
                .placeholderColor('#CCCCCC')
                .maxLength(150)
                .onChange((value: string) => {
                  this.textContent = value;
                })

              Text(`${this.textContent.length}/150 字`)
                .fontSize(12)
                .fontColor('#AAAAAA')
                .width('100%')
                .textAlign(TextAlign.End)
                .margin({ top: 8 })

              // 上传图片区域
              Text('图片证据 (可选)')
                .fontSize(14)
                .fontColor('#666666')
                .width('100%')
                .margin({ top: 16, bottom: 8 })

              Row() {
                if (this.selectedImage) {
                  Stack({ alignContent: Alignment.TopEnd }) {
                    Image(this.selectedImage)
                      .width(80)
                      .height(80)
                      .borderRadius(8)
                      .objectFit(ImageFit.Cover)
                    
                    Image($r('app.media.ic_close')) // 假设有这个图标，如果没有可能需要检查
                      .width(20)
                      .height(20)
                      .margin({ top: -10, right: -10 })
                      .onClick(() => {
                        this.selectedImage = '';
                      })
                  }
                } else {
                  Stack() {
                    Column() {
                      Image($r('app.media.ic_image_placeholder'))
                        .width(40)
                        .height(40)
                        .objectFit(ImageFit.Contain)
                    }
                    .width(80)
                    .height(80)
                    .backgroundColor('#F7F8FA')
                    .borderRadius(8)
                    .justifyContent(FlexAlign.Center)
                    .alignItems(HorizontalAlign.Center)
                    .onClick(() => {
                      this.selectImage();
                    })
                  }
                }
              }
              .width('100%')
              .margin({ top: 10 })

              Button(this.isSubmitting ? '提交中...' : '提交反馈')
                .width('100%')
                .height(46)
                .backgroundColor(this.isSubmitting ? '#A0BFFB' : '#0951EB')
                .fontColor(Color.White)
                .fontSize(16)
                .fontWeight(FontWeight.Bold)
                .borderRadius(12)
                .margin({ top: 32 })
                .enabled(!this.isSubmitting)
                .onClick(() => {
                  this.submitFeedback();
                })
            }
            .width('100%')
            .padding(20)
            .backgroundColor(Color.White)
            .borderRadius(20)
            .shadow({ radius: 8, color: '#1A000000', offsetY: 4 })
            .margin({ bottom: 48 })

          }
          .width('100%')
          .padding(24)
          .justifyContent(FlexAlign.Start)
        }
        .layoutWeight(1)
        .align(Alignment.Top)
      }
      .width('100%')
      .height('100%')
      .justifyContent(FlexAlign.Start)
    }
  }
}
