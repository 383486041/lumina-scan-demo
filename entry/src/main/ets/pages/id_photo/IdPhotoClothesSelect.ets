import { router, promptAction } from '@kit.ArkUI'
import { sessionManager } from '../../services/SessionManager'
import { fileUri } from '@kit.CoreFileKit'
import { idPhotoService } from '../../services/IdPhotoService'
import { IdPhotoClothes } from '../../models'
import { RouterPath } from '../../common/router/RouterPath'
import { ToastUtil } from '../../common/components/ToastUtil'
import { VipUpgradeDialog } from '../../common/components/VipUpgradeDialog'

interface BgColorItem {
  key: string
  color: string
  name: string
}

interface ClothesSelectNavParams {
  imagePath: string
  mode: string
  backgroundColor: string
  removeGlasses: boolean
  retouchLevel: string
  spec: string
  specId: number
  selectedClothesId: number
}

@Entry
@Component
struct IdPhotoClothesSelect {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @State selectedBgKey: string = 'white'
  @State selectedBgColor: string = '#FFFFFF'
  @State removeGlasses: boolean = false
  @State retouchLevel: string = 'medium'
  @State clothesList: IdPhotoClothes[] = []
  @State selectedClothesId: number = -1
  @State isLoadingClothes: boolean = false

  @State imageUri: string = ''  // file:// URI，用于 Image 组件显示
  private imagePath: string = ''  // 原始沙箱路径，用于传递给下一页
  private specJson: string = ''

  private bgColors: BgColorItem[] = [
    { key: 'white', color: '#FFFFFF', name: '白色' },
    { key: 'blue', color: '#438EDB', name: '蓝色' },
    { key: 'red', color: '#E74C3C', name: '红色' },
    { key: 'gray', color: '#9AA0A6', name: '灰色' },
    { key: 'cyan', color: '#96BCCB', name: '浅蓝' }
  ]

  aboutToAppear(): void {
    const params = router.getParams() as Record<string, Object>
    if (params) {
      this.imagePath = (params['imagePath'] || '') as string
      this.specJson = (params['specJson'] || '') as string
    }
    if (this.imagePath) {
      // Image 组件需要 file:// URI，不能用原始沙箱路径
      if (this.imagePath.startsWith('file://') || this.imagePath.startsWith('http')) {
        this.imageUri = this.imagePath
      } else {
        this.imageUri = fileUri.getUriFromPath(this.imagePath)
      }
    }
    if (!this.imagePath) {
      ToastUtil.showShort('图片路径无效')
      router.back()
      return
    }
    this.loadClothes()
  }

  private async loadClothes(): Promise<void> {
    this.isLoadingClothes = true
    try {
      const list = await idPhotoService.getClothesList()
      this.clothesList = list
    } catch (_e) {
      console.warn('[ClothesSelect] loadClothes failed')
    } finally {
      this.isLoadingClothes = false
    }
  }

  private selectBgColor(item: BgColorItem): void {
    this.selectedBgKey = item.key
    this.selectedBgColor = item.color
  }

  private async navigateToEdit(): Promise<void> {
    // 不在本地拦截VIP，由服务端接口返回402来判断配额（对齐安卓端）
    let specId: number = 0
    if (this.specJson) {
      try {
        const parsed = JSON.parse(this.specJson) as Record<string, Object>
        specId = (parsed['id'] || 0) as number
      } catch (_e) { /* ignore */ }
    }
    const params: ClothesSelectNavParams = {
      imagePath: this.imagePath,
      mode: 'camera',
      backgroundColor: this.selectedBgColor,
      removeGlasses: this.removeGlasses,
      retouchLevel: this.retouchLevel,
      spec: this.specJson,
      specId: specId,
      selectedClothesId: this.selectedClothesId
    }
    router.pushUrl({
      url: RouterPath.ID_PHOTO_EDIT,
      params: params as Object
    })
  }

  build() {
    Column() {
      // Top Bar
      Row() {
        Row() {
          Image($r('sys.media.ohos_ic_public_arrow_left'))
            .width(20).height(20)
            .fillColor('#333333')
          Text('返回')
            .fontSize(15)
            .fontColor('#333333')
            .margin({ left: 4 })
        }
        .onClick(() => router.back())
        .padding({ right: 12 })
        .height('100%')
        .alignItems(VerticalAlign.Center)

        Text('选择效果')
          .fontSize(18)
          .fontWeight(FontWeight.Bold)
          .fontColor('#333333')
          .layoutWeight(1)
          .textAlign(TextAlign.Center)

        // 右侧占位，保持标题居中
        Row().width(56)
      }
      .width('100%')
      .height(56)
      .backgroundColor('#FFFFFF')
      .padding({ left: 16, right: 16 })
      .shadow({ radius: 2, color: 'rgba(0,0,0,0.1)', offsetY: 1 })

      // Scrollable Content
      Scroll() {
        Column() {
          // Preview Card
          Column() {
            Image(this.imageUri)
              .width('100%')
              .height(280)
              .objectFit(ImageFit.Contain)
              .backgroundColor('#F0F0F0')
              .margin(16)
          }
          .width('100%')
          .backgroundColor('#FFFFFF')
          .borderRadius(12)
          .clip(true)
          .margin({ bottom: 12 })

          // Remove Glasses Card
          Row() {
            Column() {
              Text('去掉眼镜')
                .fontSize(16)
                .fontWeight(FontWeight.Bold)
                .fontColor('#333333')
              Text('AI 将自动移除眼镜，适合不允许戴眼镜的证件照')
                .fontSize(12)
                .fontColor('#999999')
                .margin({ top: 4 })
            }
            .layoutWeight(1)
            .alignItems(HorizontalAlign.Start)
            .margin({ right: 12 })

            Toggle({ type: ToggleType.Switch, isOn: this.removeGlasses })
              .onChange((isOn: boolean) => {
                this.removeGlasses = isOn
              })
              .selectedColor('#1E90FF')
          }
          .width('100%')
          .backgroundColor('#FFFFFF')
          .borderRadius(12)
          .padding(16)
          .margin({ bottom: 12 })
          .alignItems(VerticalAlign.Center)

          // Retouch Level Card
          Column() {
            Text('精修程度')
              .fontSize(16)
              .fontWeight(FontWeight.Bold)
              .fontColor('#333333')
              .margin({ bottom: 4 })

            Slider({
              value: this.retouchLevel === 'none' ? 0 : this.retouchLevel === 'light' ? 1 : this.retouchLevel === 'medium' ? 2 : 3,
              min: 0,
              max: 3,
              step: 1,
              style: SliderStyle.InSet
            })
              .blockColor('#FFFFFF')
              .trackColor('#E0E0E0')
              .selectedColor('#1E90FF')
              .showSteps(true)
              .width('100%')
              .onChange((value: number) => {
                const levels: string[] = ['none', 'light', 'medium', 'heavy']
                this.retouchLevel = levels[Math.round(value)]
              })

            Row() {
              Text('无').fontSize(12).fontColor('#999999').layoutWeight(1).textAlign(TextAlign.Start)
              Text('轻度').fontSize(12).fontColor('#999999').layoutWeight(1).textAlign(TextAlign.Center)
              Text('中度').fontSize(12).fontColor('#999999').layoutWeight(1).textAlign(TextAlign.Center)
              Text('高').fontSize(12).fontColor('#999999').layoutWeight(1).textAlign(TextAlign.End)
            }
            .width('100%')
          }
          .width('100%')
          .backgroundColor('#FFFFFF')
          .borderRadius(12)
          .padding(16)
          .margin({ bottom: 12 })
          .alignItems(HorizontalAlign.Start)

          // Background Color Card
          Column() {
            Text('背景颜色')
              .fontSize(16)
              .fontWeight(FontWeight.Bold)
              .fontColor('#333333')
              .margin({ bottom: 12 })

            Row() {
              ForEach(this.bgColors, (item: BgColorItem) => {
                Column() {
                  Stack() {
                    // Color circle
                    Circle()
                      .width(36).height(36)
                      .fill(item.color)
                      .stroke(item.key === 'white' ? '#E0E0E0' : Color.Transparent)
                      .strokeWidth(item.key === 'white' ? 1 : 0)

                    // Selected ring
                    if (this.selectedBgKey === item.key) {
                      Circle()
                        .width(40).height(40)
                        .fill(Color.Transparent)
                        .stroke('#1E90FF')
                        .strokeWidth(2)
                    }

                    // Check mark
                    if (this.selectedBgKey === item.key) {
                      Image($r('app.media.ic_check'))
                        .width(16).height(16)
                        .fillColor(item.key === 'white' ? '#333333' : '#FFFFFF')
                    }
                  }
                  .width(40).height(40)

                  Text(item.name)
                    .fontSize(11)
                    .fontColor('#999999')
                    .margin({ top: 4 })
                }
                .layoutWeight(1)
                .alignItems(HorizontalAlign.Center)
                .onClick(() => this.selectBgColor(item))
              }, (item: BgColorItem) => item.key)
            }
            .width('100%')
            .justifyContent(FlexAlign.Center)
          }
          .width('100%')
          .backgroundColor('#FFFFFF')
          .borderRadius(12)
          .padding(16)
          .margin({ bottom: 12 })
          .alignItems(HorizontalAlign.Start)

          // Clothes Card
          Column() {
            Row() {
              Text('换装（可选）')
                .fontSize(16)
                .fontWeight(FontWeight.Bold)
                .fontColor('#333333')
              Text('  · 不选则保留原始服装')
                .fontSize(12)
                .fontColor('#999999')
            }
            .alignItems(VerticalAlign.Center)

            // Clothes List
            List({ space: 12 }) {
              // "不换装" item
              ListItem() {
                Column() {
                  Stack() {
                    Column() {
                      Text('不换装')
                        .fontSize(12)
                        .fontColor('#666666')
                    }
                    .width(60).height(60)
                    .backgroundColor('#F5F5F5')
                    .borderRadius(8)
                    .justifyContent(FlexAlign.Center)
                    .alignItems(HorizontalAlign.Center)

                    if (this.selectedClothesId === -1) {
                      Row()
                        .width(60).height(60)
                        .borderRadius(8)
                        .border({ width: 2, color: '#1E90FF' })
                    }
                  }
                  .width(60).height(60)

                  Text('不换装')
                    .fontSize(12)
                    .fontColor('#666666')
                    .margin({ top: 4 })
                    .maxLines(1)
                    .textOverflow({ overflow: TextOverflow.Ellipsis })
                }
                .alignItems(HorizontalAlign.Center)
                .onClick(() => { this.selectedClothesId = -1 })
              }

              ForEach(this.clothesList, (clothes: IdPhotoClothes) => {
                ListItem() {
                  Column() {
                    Stack() {
                      Image(clothes.thumbnailUrl || clothes.templateUrl)
                        .width(60).height(60)
                        .borderRadius(8)
                        .objectFit(ImageFit.Cover)
                        .backgroundColor('#F5F5F5')

                      if (this.selectedClothesId === clothes.id) {
                        Row()
                          .width(60).height(60)
                          .borderRadius(8)
                          .border({ width: 2, color: '#1E90FF' })
                      }

                      if (clothes.isVip) {
                        Image($r('app.media.ic_vip_crown'))
                          .width(16).height(16)
                          .position({ right: 2, top: 2 })
                      }
                    }
                    .width(60).height(60)

                    Text(clothes.name)
                      .fontSize(12)
                      .fontColor('#666666')
                      .margin({ top: 4 })
                      .maxLines(1)
                      .textOverflow({ overflow: TextOverflow.Ellipsis })
                  }
                  .alignItems(HorizontalAlign.Center)
                  .onClick(() => { this.selectedClothesId = clothes.id })
                }
              }, (clothes: IdPhotoClothes) => clothes.id.toString())
            }
            .listDirection(Axis.Horizontal)
            .height(90)
            .margin({ top: 12 })
            .scrollBar(BarState.Off)
          }
          .width('100%')
          .backgroundColor('#FFFFFF')
          .borderRadius(12)
          .padding(16)
          .alignItems(HorizontalAlign.Start)
        }
        .padding(16)
      }
      .layoutWeight(1)
      .scrollBar(BarState.Off)

      // Start Button
      Row() {
        Text('开始制作')
          .fontSize(16)
          .fontWeight(FontWeight.Bold)
          .fontColor('#FFFFFF')
      }
      .width('80%')
      .height(48)
      .justifyContent(FlexAlign.Center)
      .backgroundColor('#1E90FF')
      .borderRadius(24)
      .margin({ bottom: 16 })
      .shadow({ radius: 4, color: 'rgba(30,144,255,0.3)', offsetY: 2 })
      .onClick(() => this.navigateToEdit())
    }
    .width('100%')
    .height('100%')
    .padding({ top: this.topSafeHeight })
    .backgroundColor('#F5F6F8')
  }
}
