/**
 * 标题栏组件
 */
import { router } from '@kit.ArkUI'

/**
 * 标题栏右侧按钮配置
 */
export interface TitleBarAction {
  icon?: Resource
  text?: string
  onClick: () => void
}

/**
 * 标题栏组件
 */
@Component
export struct TitleBar {
  /** 标题 */
  @Prop title: string = ''
  /** 是否显示返回按钮 */
  @Prop showBack: boolean = true
  /** 返回按钮图标 */
  @Prop backIcon: Resource = $r('app.media.ic_back')
  /** 背景颜色 */
  @Prop barBackgroundColor: ResourceColor = Color.White
  /** 标题颜色 */
  @Prop titleColor: ResourceColor = '#333333'
  /** 是否显示底部分割线 */
  @Prop showDivider: boolean = true
  /** 右侧操作按钮 */
  @Prop actions: TitleBarAction[] = []
  /** 返回按钮点击回调 */
  onBackClick?: () => void

  build() {
    Column() {
      Row() {
        // 左侧区域（返回按钮）
        Row() {
          if (this.showBack) {
            Image(this.backIcon)
              .width(24)
              .height(24)
              .objectFit(ImageFit.Contain)
              .onClick(() => {
                if (this.onBackClick) {
                  this.onBackClick()
                } else {
                  router.back()
                }
              })
          }
        }
        .width(56)
        .height('100%')
        .justifyContent(FlexAlign.Center)

        // 中间标题
        Text(this.title)
          .fontSize(18)
          .fontWeight(FontWeight.Bold)
          .fontColor(this.titleColor)
          .maxLines(1)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
          .layoutWeight(1)
          .textAlign(TextAlign.Center)

        // 右侧操作按钮区域
        Row() {
          ForEach(this.actions, (action: TitleBarAction, index: number) => {
            if (action.icon) {
              Image(action.icon)
                .width(24)
                .height(24)
                .margin({ left: index > 0 ? 16 : 0 })
                .onClick(() => action.onClick())
            } else if (action.text) {
              Text(action.text)
                .fontSize(15)
                .fontColor('#007AFF')
                .margin({ left: index > 0 ? 16 : 0 })
                .onClick(() => action.onClick())
            }
          })
        }
        .width(56)
        .height('100%')
        .justifyContent(FlexAlign.Center)
      }
      .width('100%')
      .height(56)
      .backgroundColor(this.barBackgroundColor)

      // 底部分割线
      if (this.showDivider) {
        Divider()
          .color('#EEEEEE')
          .strokeWidth(0.5)
      }
    }
  }
}

/**
 * 搜索标题栏组件
 */
@Component
export struct SearchTitleBar {
  /** 搜索框占位文字 */
  @Prop placeholder: string = '搜索'
  /** 搜索内容 */
  @Link searchText: string
  /** 是否显示返回按钮 */
  @Prop showBack: boolean = true
  /** 搜索回调 */
  onSearch?: (text: string) => void
  /** 取消回调 */
  onCancel?: () => void

  build() {
    Row() {
      // 返回按钮
      if (this.showBack) {
        Image($r('app.media.ic_back'))
          .width(24)
          .height(24)
          .margin({ left: 16 })
          .onClick(() => {
            router.back()
          })
      }

      // 搜索框
      Row() {
        Image($r('app.media.ic_search'))
          .width(16)
          .height(16)
          .margin({ left: 12 })
          .opacity(0.5)

        TextInput({ placeholder: this.placeholder, text: this.searchText })
          .layoutWeight(1)
          .height(36)
          .backgroundColor(Color.Transparent)
          .placeholderColor('#999999')
          .fontSize(14)
          .onChange((value: string) => {
            this.searchText = value
          })
          .onSubmit(() => {
            this.onSearch?.(this.searchText)
          })
      }
      .layoutWeight(1)
      .height(36)
      .backgroundColor('#F5F5F5')
      .borderRadius(18)
      .margin({ left: 12, right: 12 })

      // 取消按钮
      Text('取消')
        .fontSize(15)
        .fontColor('#007AFF')
        .margin({ right: 16 })
        .onClick(() => {
          this.onCancel?.()
        })
    }
    .width('100%')
    .height(56)
    .backgroundColor(Color.White)
  }
}
