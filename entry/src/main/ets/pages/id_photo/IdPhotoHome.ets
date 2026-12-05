import router from '@ohos.router';
import { common } from '@kit.AbilityKit'
import { ToastUtil } from '../../common/components/ToastUtil'
import { IdPhotoSpec } from '../../models'
import { idPhotoService } from '../../services/IdPhotoService'
import { RouterPath } from '../../common/router/RouterPath'
import { ImagePicker } from '../../utils/ImagePicker'

interface CategoryItem {
  key: string;
  name: string;
  icon: string;
}

@Entry
@Component
struct IdPhotoHome {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @StorageProp('bottomSafeHeight') bottomSafeHeight: number = 0
  @State currentTabIndex: number = 0;
  @State currentCategory: string = 'hot';
  @State expandedSpecId: number = -1;
  @State allSpecs: IdPhotoSpec[] = [];
  @State isLoading: boolean = false;

  // 是否是从拍摄页进入选择规格（选中后返回相机）
  private selectForCamera: boolean = false;

  private categories: CategoryItem[] = [
    { key: 'hot', name: '热门', icon: '🔥' },
    { key: 'common', name: '寸照', icon: '' },
    { key: 'exam', name: '考试', icon: '' },
    { key: 'visa', name: '签证', icon: '' },
    { key: 'student', name: '学生', icon: '' }
  ];

  // 本地降级数据，API失败时使用
  private fallbackSpecs: IdPhotoSpec[] = [
    { id: 1, name: '一寸照', category: 'common', widthMm: 25, heightMm: 35, widthPx: 295, heightPx: 413, dpi: 300, backgroundColor: '#FFFFFF', requirements: '', isHot: true, sortOrder: 1 },
    { id: 2, name: '二寸照', category: 'common', widthMm: 35, heightMm: 49, widthPx: 413, heightPx: 579, dpi: 300, backgroundColor: '#FFFFFF', requirements: '', isHot: true, sortOrder: 2 },
    { id: 3, name: '国家公务员考试', category: 'exam', widthMm: 25, heightMm: 35, widthPx: 295, heightPx: 413, dpi: 300, backgroundColor: '#FFFFFF', requirements: '', isHot: true, sortOrder: 3 },
    { id: 4, name: '研究生入学考试', category: 'exam', widthMm: 39, heightMm: 52, widthPx: 480, heightPx: 640, dpi: 300, backgroundColor: '#FFFFFF', requirements: '', isHot: false, sortOrder: 4 },
    { id: 5, name: '英语四六级考试', category: 'exam', widthMm: 33, heightMm: 48, widthPx: 390, heightPx: 567, dpi: 300, backgroundColor: '#FFFFFF', requirements: '', isHot: false, sortOrder: 5 },
    { id: 6, name: '教师资格证考试', category: 'exam', widthMm: 33, heightMm: 48, widthPx: 390, heightPx: 567, dpi: 300, backgroundColor: '#FFFFFF', requirements: '', isHot: true, sortOrder: 6 },
    { id: 7, name: '护照', category: 'visa', widthMm: 33, heightMm: 48, widthPx: 390, heightPx: 567, dpi: 300, backgroundColor: '#FFFFFF', requirements: '', isHot: false, sortOrder: 7 },
    { id: 8, name: '美国签证', category: 'visa', widthMm: 51, heightMm: 51, widthPx: 600, heightPx: 600, dpi: 300, backgroundColor: '#FFFFFF', requirements: '', isHot: false, sortOrder: 8 },
    { id: 9, name: '日本签证', category: 'visa', widthMm: 45, heightMm: 45, widthPx: 531, heightPx: 531, dpi: 300, backgroundColor: '#FFFFFF', requirements: '', isHot: false, sortOrder: 9 },
    { id: 10, name: '学生证', category: 'student', widthMm: 25, heightMm: 35, widthPx: 295, heightPx: 413, dpi: 300, backgroundColor: '#FFFFFF', requirements: '', isHot: false, sortOrder: 10 },
    { id: 11, name: '毕业证', category: 'student', widthMm: 33, heightMm: 48, widthPx: 390, heightPx: 567, dpi: 300, backgroundColor: '#FFFFFF', requirements: '', isHot: false, sortOrder: 11 }
  ];

  aboutToAppear(): void {
    const params = router.getParams() as Record<string, Object>
    if (params) {
      if (params['openSpecsTab']) {
        this.currentTabIndex = 1
      }
      if (params['selectForCamera']) {
        this.selectForCamera = true
      }
    }
    this.loadSpecs()
  }

  private async loadSpecs(): Promise<void> {
    try {
      this.isLoading = true
      const specs = await idPhotoService.getSpecs()
      if (specs.length > 0) {
        this.allSpecs = specs
      } else {
        this.allSpecs = this.fallbackSpecs
      }
    } catch (err) {
      console.error(`[IdPhotoHome] loadSpecs failed: ${JSON.stringify(err)}`)
      this.allSpecs = this.fallbackSpecs
    } finally {
      this.isLoading = false
    }
  }

  private getFilteredSpecs(): IdPhotoSpec[] {
    if (this.currentCategory === 'hot') {
      return this.allSpecs.filter((s: IdPhotoSpec) => s.isHot)
    }
    return this.allSpecs.filter((s: IdPhotoSpec) => s.category === this.currentCategory)
  }

  private getHotSpecsLeftColumn(): IdPhotoSpec[] {
    const hotSpecs = this.allSpecs.filter((s: IdPhotoSpec) => s.isHot)
    const result: IdPhotoSpec[] = []
    for (let i = 0; i < hotSpecs.length; i++) {
      if (i % 2 === 0) {
        result.push(hotSpecs[i])
      }
    }
    return result
  }

  private getHotSpecsRightColumn(): IdPhotoSpec[] {
    const hotSpecs = this.allSpecs.filter((s: IdPhotoSpec) => s.isHot)
    const result: IdPhotoSpec[] = []
    for (let i = 0; i < hotSpecs.length; i++) {
      if (i % 2 === 1) {
        result.push(hotSpecs[i])
      }
    }
    return result
  }

  private navigateToCamera(spec?: IdPhotoSpec) {
    let defaultSpec = this.allSpecs.length > 0 ? this.allSpecs[0] : this.fallbackSpecs[0];
    if (spec) {
      defaultSpec = spec;
    }

    // 如果是从相机页选择规格，通过 AppStorage 传回选中的规格并返回
    if (this.selectForCamera) {
      AppStorage.setOrCreate('idPhotoSelectedSpec', JSON.stringify(defaultSpec))
      router.back()
      return
    }

    router.pushUrl({
      url: RouterPath.SCAN_CAMERA,
      params: {
        mode: 'id_photo',
        spec: JSON.stringify(defaultSpec)
      }
    });
  }

  private navigateToEdit(spec: IdPhotoSpec) {
    router.pushUrl({
      url: RouterPath.ID_PHOTO_EDIT,
      params: {
        specId: spec.id,
        spec: JSON.stringify(spec),
        mode: 'gallery'
      }
    });
  }

  private async pickAndNavigate(): Promise<void> {
    try {
      const context = getContext(this) as common.UIAbilityContext
      const imagePicker = new ImagePicker(context)
      const result = await imagePicker.pickFromGallery({ maxSelectNumber: 1, imageOnly: true })
      if (!result.success || result.uris.length === 0) {
        return
      }
      const defaultSpec = this.allSpecs.length > 0 ? this.allSpecs[0] : this.fallbackSpecs[0]
      router.pushUrl({
        url: RouterPath.ID_PHOTO_CLOTHES_SELECT,
        params: {
          imagePath: result.uris[0],
          specJson: JSON.stringify(defaultSpec)
        }
      })
    } catch (err) {
      console.error(`[IdPhotoHome] pickAndNavigate failed: ${JSON.stringify(err)}`)
      ToastUtil.error('选择图片失败')
    }
  }

  build() {
    Stack({ alignContent: Alignment.TopStart }) {
      if (this.currentTabIndex === 0) {
        this.HomeContent()
      } else {
        this.SpecsContent()
      }

      // Bottom Navigation and FAB
      Stack({ alignContent: Alignment.Bottom }) {
        Row() {
          Column() {
            Image(this.currentTabIndex === 0 ? $r('app.media.home_selected') : $r('app.media.home_unselected'))
              .width(24).height(24).objectFit(ImageFit.Contain)
            Text('首页').fontSize(10).fontColor(this.currentTabIndex === 0 ? '#1E90FF' : '#999999').margin({ top: 2 })
          }
          .layoutWeight(1)
          .onClick(() => this.currentTabIndex = 0)

          Blank().layoutWeight(1)

          Column() {
            Image($r('app.media.ic_tab_specs'))
              .width(24).height(24).objectFit(ImageFit.Contain)
              .fillColor(this.currentTabIndex === 1 ? '#1E90FF' : '#999999')
            Text('规格模版').fontSize(10).fontColor(this.currentTabIndex === 1 ? '#1E90FF' : '#999999').margin({ top: 2 })
          }
          .layoutWeight(1)
          .onClick(() => this.currentTabIndex = 1)
        }
        .width('100%')
        .height(60 + this.bottomSafeHeight)
        .padding({ bottom: this.bottomSafeHeight })
        .backgroundColor('#FFFFFF')
        .borderRadius({ topLeft: 20, topRight: 20, bottomLeft: 0, bottomRight: 0 })
        .shadow({ radius: 12, color: 'rgba(0,0,0,0.06)', offsetY: -4 })

        Image($r('app.media.id_photo_camera'))
          .width(84)
          .height(84)
          .margin({ bottom: 12 + this.bottomSafeHeight })
          .onClick(() => {
            this.navigateToCamera();
          })
      }
      .width('100%')
      .height('100%')
      .hitTestBehavior(HitTestMode.Transparent)
      .expandSafeArea([SafeAreaType.SYSTEM], [SafeAreaEdge.BOTTOM])
    }
    .width('100%')
    .height('100%')
    .backgroundColor(this.currentTabIndex === 1 ? '#FFFFFF' : '#F5F6F8')
  }

  @Builder
  HomeContent() {
    Stack({ alignContent: Alignment.TopStart }) {
      Image($r('app.media.idphotobackground'))
        .width('100%')
        .height('100%')
        .objectFit(ImageFit.Cover)
        .expandSafeArea([SafeAreaType.SYSTEM], [SafeAreaEdge.TOP, SafeAreaEdge.BOTTOM])

      Column() {
        Row() {
          Text('高清证件照')
            .fontSize(19)
            .fontWeight(FontWeight.Bold)
            .fontColor('#1F2533')
            .flexGrow(1)
            .textAlign(TextAlign.Center)
            .margin({ left: 68, right: 0 })

          Row() {
            Text('证件夹')
              .fontSize(12)
              .fontColor('#5E677A')
              .backgroundColor('rgba(255,255,255,0.6)')
              .borderRadius(15)
              .padding({ left: 12, right: 12, top: 6, bottom: 6 })
              .margin({ right: 12 })
              .onClick(() => {
                router.pushUrl({ url: RouterPath.ID_PHOTO_GALLERY })
              })

            Image($r('app.media.ic_close'))
              .width(32)
              .height(32)
              .padding(8)
              .backgroundColor('rgba(255,255,255,0.6)')
              .borderRadius(16)
              .onClick(() => {
                router.back()
              })
          }
        }
        .width('100%')
        .height(this.topSafeHeight + 56)
        .padding({ left: 16, right: 16, top: this.topSafeHeight })
        .alignItems(VerticalAlign.Center)

        Scroll() {
          Column() {
            Stack({ alignContent: Alignment.Bottom }) {
              Stack({ alignContent: Alignment.Bottom }) {
                Column() {
                  Text('扫描兔证件照')
                    .fontSize(26)
                    .fontWeight(FontWeight.Bold)
                    .fontColor('#333333')
                    .margin({ top: 20, left: 20 })

                  Text('高清合规，一次通过')
                    .fontSize(14)
                    .fontColor('#666666')
                    .margin({ top: 4, left: 20 })

                  Blank()

                  Text('10s超快出图')
                    .fontSize(11)
                    .fontWeight(FontWeight.Bold)
                    .fontColor('#FFFFFF')
                    .linearGradient({ angle: 90, colors: [['#4AC3FF', 0], ['#5E71FF', 1]] })
                    .borderRadius({ topLeft: 6, topRight: 6, bottomRight: 0, bottomLeft: 0 })
                    .padding({ left: 12, right: 12, top: 4, bottom: 4 })
                    .margin({ left: 16, bottom: 56 })
                }
                .width('100%')
                .height(164)
                .alignItems(HorizontalAlign.Start)
                .linearGradient({ angle: 90, colors: [['#CCECF5FF', 0], ['#CCF2E1F9', 1]] })
                .borderRadius(16)
                .borderWidth(1)
                .borderColor('#FFFFFF')

                Image($r('app.media.iv_sample_photo'))
                  .width(140)
                  .height(175)
                  .objectFit(ImageFit.Contain)
                  .position({ right: 0, bottom: 28 })
              }
              .width('100%')
              .height(164)
              .margin({ bottom: 0 })

              Flex({ wrap: FlexWrap.Wrap, alignContent: FlexAlign.Center, alignItems: ItemAlign.Center }) {
                Row() {
                  Image($r('app.media.ic_id_photo_feature_prefix')).width(12).height(12).margin({ right: 4 })
                  Text('AI智能矫正体态和神情').fontSize(10).fontColor('#5A6981')
                }.margin({ right: 12, bottom: 4 })
                Row() {
                  Image($r('app.media.ic_id_photo_feature_prefix')).width(12).height(12).margin({ right: 4 })
                  Text('一键换装').fontSize(10).fontColor('#5A6981')
                }.margin({ right: 12, bottom: 4 })
                Row() {
                  Image($r('app.media.ic_id_photo_feature_prefix')).width(12).height(12).margin({ right: 4 })
                  Text('换底色').fontSize(10).fontColor('#5A6981')
                }.margin({ right: 12, bottom: 4 })
                Row() {
                  Image($r('app.media.ic_id_photo_feature_prefix')).width(12).height(12).margin({ right: 4 })
                  Text('支持美颜效果').fontSize(10).fontColor('#5A6981')
                }.margin({ right: 12, bottom: 0 })
              }
              .width('100%')
              .height(63)
              .padding({ left: 16 })
              .backgroundColor('rgba(255,255,255,0.85)')
              .borderRadius(16)
              .backdropBlur(10)
            }
            .margin({ top: 16, left: 16, right: 16 })
            .height(164)

            Row() {
              Stack({ alignContent: Alignment.BottomStart }) {
                Row() {
                  Image($r('app.media.passport_photo'))
                    .width(86)
                    .height(96)
                    .margin({ left: 4 })
                    .objectFit(ImageFit.Contain)

                  Column() {
                    Text('一寸照')
                      .fontSize(18)
                      .fontWeight(FontWeight.Bold)
                      .fontColor('#1E2D42')
                    Text('25 x 35mm')
                      .fontSize(12)
                      .fontColor('#6E7E96')
                      .margin({ top: 2 })
                    Blank()
                    Row() {
                      Text('去生成')
                        .fontSize(12)
                        .fontWeight(FontWeight.Bold)
                        .fontColor('#1F2A3D')
                      Image($r('app.media.ic_arrow_right_circle_dark'))
                        .width(16)
                        .height(16)
                        .margin({ left: 4 })
                    }
                    .margin({ bottom: 16 })
                  }
                  .alignItems(HorizontalAlign.Start)
                  .margin({ left: 8, top: 20 })
                  .height('100%')
                }
                .width('100%')
                .height('100%')
              }
              .width('61.5%')
              .height(132)
              .backgroundColor('#EBF5FF')
              .borderRadius(14)
              .margin({ right: 10 })
              .onClick(() => this.navigateToCamera(this.allSpecs.find((s: IdPhotoSpec) => s.name === '一寸照')))

              Column() {
                Row() {
                  Column() {
                    Text('二寸照').fontSize(16).fontWeight(FontWeight.Bold).fontColor('#1E2D42')
                    Text('35 x 49mm').fontSize(11).fontColor('#6E7E96').margin({ top: 2 })
                  }.alignItems(HorizontalAlign.Start)
                  Blank()
                  Image($r('app.media.ic_arrow_right_circle_dark'))
                    .width(16).height(16)
                }
                .width('100%')
                .layoutWeight(1)
                .linearGradient({ angle: 90, colors: [['#BFECFF', 0], ['#D9E9FF', 1]] })
                .borderRadius(14)
                .padding({ left: 12, right: 12 })
                .margin({ bottom: 8 })
                .onClick(() => this.navigateToCamera(this.allSpecs.find((s: IdPhotoSpec) => s.name === '二寸照')))

                Row() {
                  Column() {
                    Text('更多尺寸').fontSize(16).fontWeight(FontWeight.Bold).fontColor('#1E2D42')
                    Text('多种尺寸可选').fontSize(11).fontColor('#6E7E96').margin({ top: 2 })
                  }.alignItems(HorizontalAlign.Start)
                  Blank()
                  Image($r('app.media.ic_arrow_right_circle_dark'))
                    .width(16).height(16)
                }
                .width('100%')
                .layoutWeight(1)
                .linearGradient({ angle: 90, colors: [['#CDE1FF', 0], ['#E6F0FF', 1]] })
                .borderRadius(14)
                .padding({ left: 12, right: 12 })
                .onClick(() => this.currentTabIndex = 1)
              }
              .width('38.5%')
              .height(132)
            }
            .margin({ top: 14, left: 16, right: 16 })

            Row() {
              this.ActionItem($r('app.media.iv_action_bg'), '换背景')
              this.ActionItem($r('app.media.iv_action_spec'), '改规格')
              this.CompressActionItem()
              this.ActionItem($r('app.media.iv_action_beauty'), '去美颜')
              this.ActionItem($r('app.media.iv_action_clothes'), '换服装')
            }
            .width('100%')
            .margin({ top: 14 })
            .padding({ left: 12, right: 12 })

            Text('热门规格')
              .fontSize(18)
              .fontWeight(FontWeight.Bold)
              .fontColor('#333333')
              .margin({ top: 28, left: 16 })
              .width('100%')
              .textAlign(TextAlign.Start)

            Row() {
              Column() {
                ForEach(this.getHotSpecsLeftColumn(), (spec: IdPhotoSpec) => {
                  this.HotSpecCard(spec)
                }, (spec: IdPhotoSpec) => `left_${spec.id}`)
              }
              .layoutWeight(1)
              .margin({ right: 6 })

              Column() {
                ForEach(this.getHotSpecsRightColumn(), (spec: IdPhotoSpec) => {
                  this.HotSpecCard(spec)
                }, (spec: IdPhotoSpec) => `right_${spec.id}`)
              }
              .layoutWeight(1)
              .margin({ left: 6 })
            }
            .margin({ top: 16, left: 16, right: 16 })
            .alignItems(VerticalAlign.Top)
          }
          .padding({ bottom: 120 })
        }
        .width('100%')
        .layoutWeight(1)
        .scrollBar(BarState.Off)
      }
      .width('100%')
      .height('100%')
      .expandSafeArea([SafeAreaType.SYSTEM], [SafeAreaEdge.TOP])
    }
  }

  @Builder
  SpecsContent() {
    Column() {
      // 标题栏
      Row() {
        Image($r('app.media.ic_close'))
          .width(28)
          .height(28)
          .padding(4)
          .onClick(() => this.currentTabIndex = 0)
          .visibility(Visibility.Hidden)

        Text('全部尺寸')
          .fontSize(18)
          .fontWeight(FontWeight.Bold)
          .fontColor('#333333')
          .flexGrow(1)
          .textAlign(TextAlign.Center)

        Blank().width(28)
      }
      .width('100%')
      .padding({ left: 16, right: 16, top: this.topSafeHeight + 16, bottom: 12 })

      Scroll() {
        Row() {
          ForEach(this.categories, (cat: CategoryItem) => {
            Text(cat.name)
              .fontSize(14)
              .fontColor(this.currentCategory === cat.key ? '#1E90FF' : '#666666')
              .fontWeight(this.currentCategory === cat.key ? FontWeight.Bold : FontWeight.Normal)
              .padding({ left: 16, right: 16, top: 8, bottom: 8 })
              .backgroundColor(this.currentCategory === cat.key ? '#EAF2FF' : '#F3F5F9')
              .borderRadius(18)
              .borderWidth(this.currentCategory === cat.key ? 1 : 0)
              .borderColor(this.currentCategory === cat.key ? '#C7DCFF' : Color.Transparent)
              .margin({ right: 12 })
              .onClick(() => this.currentCategory = cat.key)
          })
        }
      }
      .scrollable(ScrollDirection.Horizontal)
      .scrollBar(BarState.Off)
      .width('100%')
      .padding({ left: 16, right: 16 })

      Row() {
        Text(this.categories.find((c: CategoryItem) => c.key === this.currentCategory)?.name || '热门')
          .fontSize(16)
          .fontWeight(FontWeight.Bold)
          .fontColor('#333333')
        if (this.currentCategory === 'hot') {
          Text(' 🔥').fontSize(16)
        }
      }
      .width('100%')
      .padding({ left: 24, top: 16, bottom: 8 })

      List({ space: 12 }) {
        ForEach(this.getFilteredSpecs(), (spec: IdPhotoSpec) => {
          ListItem() {
            Column() {
              // Header
              Row() {
                Text(spec.name)
                  .fontSize(15)
                  .fontWeight(FontWeight.Bold)
                  .fontColor('#333333')
                  .layoutWeight(1)
                  .maxLines(1)
                  .textOverflow({ overflow: TextOverflow.Ellipsis })

                Image(this.expandedSpecId === spec.id ? $r('app.media.ic_arrow_up') : $r('app.media.ic_arrow_down'))
                  .width(20)
                  .height(20)
                  .fillColor('#999999')
              }
              .width('100%')
              .padding({ left: 16, right: 16, top: 16, bottom: 16 })
              .onClick(() => {
                if (this.expandedSpecId === spec.id) {
                  this.expandedSpecId = -1;
                } else {
                  this.expandedSpecId = spec.id;
                }
              })

              // Expanded Content
              if (this.expandedSpecId === spec.id) {
                Column() {
                  // Size row
                  Row() {
                    Row() {
                      Text('尺寸').fontSize(12).fontColor('#999999')
                      Text(`${spec.widthMm}x${spec.heightMm}mm`).fontSize(12).fontColor('#333333').margin({ left: 8 })
                    }.layoutWeight(1)

                    Row() {
                      Text('像素').fontSize(12).fontColor('#999999')
                      Text(`${spec.widthPx}x${spec.heightPx} px`).fontSize(12).fontColor('#333333').margin({ left: 8 })
                    }.layoutWeight(1)
                  }
                  .width('100%')
                  .margin({ bottom: 8 })

                  // DPI and Size row
                  Row() {
                    Row() {
                      Text('分辨率').fontSize(12).fontColor('#999999')
                      Text(`${spec.dpi}dpi`).fontSize(12).fontColor('#333333').margin({ left: 8 })
                    }.layoutWeight(1)

                    Row() {
                      Text('大小').fontSize(12).fontColor('#999999')
                      Text('无限制').fontSize(12).fontColor('#333333').margin({ left: 8 })
                    }.layoutWeight(1)
                  }
                  .width('100%')
                  .margin({ bottom: 8 })

                  // Background colors
                  Row() {
                    Text('背景色').fontSize(12).fontColor('#999999')
                    Row() {
                      Circle().width(20).height(20).fill('#1E90FF')
                      Circle().width(20).height(20).fill('#FF4D4F').margin({ left: 8 })
                      Circle().width(20).height(20).fill('#FFFFFF').strokeWidth(1).stroke('#E5E5E5').margin({ left: 8 })
                    }.margin({ left: 8 })
                  }
                  .width('100%')
                  .margin({ bottom: 12 })

                  // Take photo button
                  Button('去拍摄')
                    .type(ButtonType.Normal)
                    .width('100%')
                    .height(44)
                    .fontSize(15)
                    .fontWeight(FontWeight.Bold)
                    .fontColor(Color.White)
                    .backgroundColor('#5B8DEF')
                    .borderRadius(22)
                    .onClick(() => this.navigateToCamera(spec))
                }
                .width('100%')
                .padding({ left: 16, right: 16, bottom: 16 })
              }
            }
            .width('100%')
            .backgroundColor('#FFFFFF')
            .borderRadius(12)
          }
        })
      }
      .width('100%')
      .layoutWeight(1)
      .padding({ left: 16, right: 16, bottom: 120 })
    }
    .width('100%')
    .height('100%')
  }

  @Builder
  ActionItem(icon: Resource, text: string) {
    Column() {
      Image(icon).width(20).height(20).objectFit(ImageFit.Contain)
      Text(text).fontSize(11).fontColor('#333333').margin({ top: 6 })
    }
    .layoutWeight(1)
    .padding({ top: 10, bottom: 10 })
    .backgroundColor('#FFFFFF')
    .borderRadius(6)
    .margin({ left: 4, right: 4 })
    .onClick(() => {
      this.pickAndNavigate()
    })
  }

  @Builder
  CompressActionItem() {
    Column() {
      Image($r('app.media.iv_action_compress')).width(20).height(20).objectFit(ImageFit.Contain)
      Text('去压缩').fontSize(11).fontColor('#333333').margin({ top: 6 })
    }
    .layoutWeight(1)
    .padding({ top: 10, bottom: 10 })
    .backgroundColor('#FFFFFF')
    .borderRadius(6)
    .margin({ left: 4, right: 4 })
    .onClick(() => {
      // 对齐安卓端：去压缩跳转到证件夹选择照片，然后进入压缩页
      router.pushUrl({
        url: RouterPath.ID_PHOTO_GALLERY,
        params: { editAction: 'compress' }
      })
    })
  }

  @Builder
  HotSpecCard(spec: IdPhotoSpec) {
    Column() {
      // 图片区域 - 动态宽高比实现瀑布流效果
      Stack({ alignContent: Alignment.Bottom }) {
        Image(spec.thumbnailUrl ? spec.thumbnailUrl : $r('app.media.iv_sample_photo'))
          .width('100%')
          .aspectRatio((spec.widthMm > 0 && spec.heightMm > 0) ? spec.widthMm / spec.heightMm : 25.0 / 35.0)
          .objectFit(ImageFit.Cover)
          .backgroundColor('#EEF2F7')
          .alt($r('app.media.iv_sample_photo'))

        // 底部渐变遮罩 + 规格名称和尺寸
        Column() {
          Text(spec.name)
            .fontSize(18)
            .fontWeight(FontWeight.Bold)
            .fontColor('#FFFFFF')
            .maxLines(1)
            .textOverflow({ overflow: TextOverflow.Ellipsis })
            .width('100%')
          Text(`${spec.widthMm} x ${spec.heightMm} mm`)
            .fontSize(13)
            .fontColor('rgba(255,255,255,0.9)')
            .margin({ top: 2 })
        }
        .width('100%')
        .padding({ left: 10, right: 10, top: 30, bottom: 10 })
        .linearGradient({ angle: 180, colors: [['#00000000', 0], ['#80000000', 1]] })
        .alignItems(HorizontalAlign.Start)
      }

      // 直接拍摄按钮
      Row() {
        Text('直接拍摄')
          .fontSize(16)
          .fontWeight(FontWeight.Bold)
          .fontColor('#1F1F1F')
        Image($r('app.media.ic_chevron_right'))
          .width(14)
          .height(14)
          .margin({ left: 6 })
      }
      .width('100%')
      .height(50)
      .justifyContent(FlexAlign.Center)
      .backgroundColor('#F1F1F1')
    }
    .borderRadius(14)
    .clip(true)
    .margin({ bottom: 12 })
    .onClick(() => this.navigateToCamera(spec))
  }
}
