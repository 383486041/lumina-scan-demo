/**
 * 空状态组件
 */

/**
 * 空状态类型
 */
export enum EmptyType {
  /** 默认空状态 */
  DEFAULT,
  /** 无数据 */
  NO_DATA,
  /** 无搜索结果 */
  NO_SEARCH_RESULT,
  /** 无网络 */
  NO_NETWORK,
  /** 无文档 */
  NO_DOCUMENT,
  /** 无文件夹 */
  NO_FOLDER
}

/**
 * 空状态配置
 */
interface EmptyConfig {
  icon: Resource
  title: string
  description?: string
}

/**
 * 获取空状态配置
 */
function getEmptyConfig(type: EmptyType): EmptyConfig {
  switch (type) {
    case EmptyType.NO_DATA:
      return {
        icon: $r('app.media.ic_empty_data'),
        title: '暂无数据',
        description: '当前没有任何数据'
      }
    case EmptyType.NO_SEARCH_RESULT:
      return {
        icon: $r('app.media.ic_empty_search'),
        title: '无搜索结果',
        description: '换个关键词试试'
      }
    case EmptyType.NO_NETWORK:
      return {
        icon: $r('app.media.ic_empty_network'),
        title: '网络连接失败',
        description: '请检查网络设置后重试'
      }
    case EmptyType.NO_DOCUMENT:
      return {
        icon: $r('app.media.ic_empty_document'),
        title: '暂无文档',
        description: '点击右下角按钮开始扫描'
      }
    case EmptyType.NO_FOLDER:
      return {
        icon: $r('app.media.ic_empty_folder'),
        title: '暂无文件夹',
        description: '点击创建文件夹整理文档'
      }
    default:
      return {
        icon: $r('app.media.ic_empty_default'),
        title: '暂无内容',
        description: ''
      }
  }
}

/**
 * 空状态组件
 */
@Component
export struct EmptyView {
  /** 空状态类型 */
  @Prop type: EmptyType = EmptyType.DEFAULT
  /** 自定义标题 */
  @Prop customTitle: string = ''
  /** 自定义描述 */
  @Prop customDescription: string = ''
  /** 按钮文字（可选） */
  @Prop buttonText: string = ''
  /** 按钮点击回调 */
  onButtonClick?: () => void

  build() {
    Column() {
      // 图标
      Image(getEmptyConfig(this.type).icon)
        .width(120)
        .height(120)
        .objectFit(ImageFit.Contain)
        .opacity(0.5)

      // 标题
      Text(this.customTitle || getEmptyConfig(this.type).title)
        .fontSize(16)
        .fontColor('#333333')
        .fontWeight(FontWeight.Medium)
        .margin({ top: 24 })

      // 描述
      if (this.customDescription || getEmptyConfig(this.type).description) {
        Text(this.customDescription || getEmptyConfig(this.type).description)
          .fontSize(14)
          .fontColor('#999999')
          .margin({ top: 8 })
          .textAlign(TextAlign.Center)
      }

      // 可选按钮
      if (this.buttonText) {
        Button(this.buttonText)
          .type(ButtonType.Normal)
          .backgroundColor('#007AFF')
          .fontColor(Color.White)
          .fontSize(15)
          .height(40)
          .padding({ left: 24, right: 24 })
          .borderRadius(20)
          .margin({ top: 24 })
          .onClick(() => {
            this.onButtonClick?.()
          })
      }
    }
    .width('100%')
    .padding({ top: 80, bottom: 80 })
    .justifyContent(FlexAlign.Center)
    .alignItems(HorizontalAlign.Center)
  }
}
