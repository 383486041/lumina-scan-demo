/**
 * 编辑昵称页面
 */
import { router } from '@kit.ArkUI'
import { promptAction } from '@kit.ArkUI'
import { sessionManager } from '../../services/SessionManager'
import { userService } from '../../services/UserService'

interface RouterParams {
  nickname?: string
}

@Entry
@Component
struct EditNicknamePage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @State nickname: string = ''
  @State isLoading: boolean = false
  @State originalNickname: string = ''

  aboutToAppear(): void {
    // 获取传入的昵称参数
    const params = router.getParams() as RouterParams
    if (params?.nickname) {
      this.nickname = params.nickname
      this.originalNickname = params.nickname
    }
  }

  build() {
    Column() {
      // 顶部导航栏
      this.TitleBar()

      // 输入区域
      Column() {
        TextInput({ text: this.nickname, placeholder: '请输入昵称' })
          .width('100%')
          .height(48)
          .fontSize(16)
          .fontColor('#333333')
          .placeholderColor('#999999')
          .backgroundColor(Color.White)
          .padding({ left: 16, right: 16 })
          .borderRadius(12)
          .maxLength(20)
          .onChange((value: string) => {
            this.nickname = value
          })

        Text(`${this.nickname.length}/20`)
          .fontSize(12)
          .fontColor('#999999')
          .width('100%')
          .textAlign(TextAlign.End)
          .margin({ top: 8 })
      }
      .width('100%')
      .padding({ left: 16, right: 16, top: 16 })

      // 提示信息
      Text('昵称长度为1-20个字符')
        .fontSize(12)
        .fontColor('#999999')
        .width('100%')
        .padding({ left: 16, top: 8 })

      Blank()

      // 保存按钮
      Button(this.isLoading ? '保存中...' : '保存')
        .width('100%')
        .height(48)
        .margin({ left: 16, right: 16, bottom: 32 })
        .fontSize(16)
        .fontColor(Color.White)
        .backgroundColor(this.canSave() ? '#007AFF' : '#CCCCCC')
        .borderRadius(12)
        .enabled(this.canSave() && !this.isLoading)
        .onClick(() => this.saveNickname())
    }
    .width('100%')
    .height('100%')
    .backgroundColor('#F5F5F5')
  }

  @Builder
  TitleBar() {
    Row() {
      Image($r('app.media.ic_back'))
        .width(24)
        .height(24)
        .opacity(0.6)
        .onClick(() => router.back())

      Text('编辑昵称')
        .fontSize(18)
        .fontWeight(FontWeight.Medium)
        .fontColor('#333333')
        .margin({ left: 16 })

      Blank()
    }
    .width('100%')
    .height(56 + this.topSafeHeight)
    .padding({ left: 16, right: 16, top: this.topSafeHeight })
    .backgroundColor(Color.White)
  }

  /**
   * 是否可以保存
   */
  canSave(): boolean {
    const trimmed = this.nickname.trim()
    return trimmed.length > 0 && trimmed !== this.originalNickname
  }

  /**
   * 保存昵称
   */
  async saveNickname(): Promise<void> {
    const trimmed = this.nickname.trim()
    if (trimmed.length === 0) {
      this.showToast('昵称不能为空')
      return
    }

    this.isLoading = true
    try {
      await userService.updateNickname(trimmed)
      await sessionManager.saveUserNickname(trimmed)
      this.showToast('昵称修改成功')
      router.back()
    } catch (err) {
      console.error('[EditNicknamePage] Save nickname failed:', JSON.stringify(err))
      this.showToast('保存失败')
    }
    this.isLoading = false
  }

  /**
   * 显示提示
   */
  showToast(message: string): void {
    promptAction.showToast({ message })
  }
}
