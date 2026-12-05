/**
 * 编辑头像页面
 * 支持从相册选择图片或拍照
 */
import { router, promptAction } from '@kit.ArkUI'
import { photoAccessHelper } from '@kit.MediaLibraryKit'
import { camera, cameraPicker } from '@kit.CameraKit'
import { common } from '@kit.AbilityKit'
import { sessionManager } from '../../services/SessionManager'
import { userService } from '../../services/UserService'
import { ossService } from '../../services/OssService'

@Entry
@Component
struct EditAvatarPage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @State currentAvatar: string = ''
  @State selectedImage: string = ''
  @State isLoading: boolean = false

  aboutToAppear(): void {
    this.loadCurrentAvatar()
  }

  async loadCurrentAvatar(): Promise<void> {
    this.currentAvatar = await sessionManager.getUserAvatar()
  }

  build() {
    Column() {
      // 顶部导航栏
      this.TitleBar()

      // 头像预览区域
      Column() {
        // 当前头像
        Image(this.selectedImage || this.currentAvatar || $r('app.media.ic_empty_default'))
          .width(120)
          .height(120)
          .borderRadius(60)
          .backgroundColor('#F0F0F0')
          .objectFit(ImageFit.Cover)

        Text('点击下方按钮更换头像')
          .fontSize(14)
          .fontColor('#999999')
          .margin({ top: 16 })
      }
      .width('100%')
      .padding({ top: 48, bottom: 48 })
      .justifyContent(FlexAlign.Center)
      .alignItems(HorizontalAlign.Center)

      // 操作按钮
      Column() {
        // 从相册选择
        Button('从相册选择')
          .width('100%')
          .height(48)
          .fontSize(16)
          .fontColor('#007AFF')
          .backgroundColor(Color.White)
          .borderRadius(12)
          .onClick(() => this.selectFromGallery())

        // 拍照
        Button('拍照')
          .width('100%')
          .height(48)
          .fontSize(16)
          .fontColor('#007AFF')
          .backgroundColor(Color.White)
          .borderRadius(12)
          .margin({ top: 12 })
          .onClick(() => this.takePhoto())
      }
      .width('100%')
      .padding({ left: 16, right: 16 })

      Blank()

      // 保存按钮
      if (this.selectedImage) {
        Button(this.isLoading ? '保存中...' : '保存')
          .width('100%')
          .height(48)
          .margin({ left: 16, right: 16, bottom: 32 })
          .fontSize(16)
          .fontColor(Color.White)
          .backgroundColor('#007AFF')
          .borderRadius(12)
          .enabled(!this.isLoading)
          .onClick(() => this.saveAvatar())
      }
    }
    .width('100%')
    .height('100%')
    .padding({ top: this.topSafeHeight })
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

      Text('编辑头像')
        .fontSize(18)
        .fontWeight(FontWeight.Medium)
        .fontColor('#333333')
        .margin({ left: 16 })

      Blank()
    }
    .width('100%')
    .height(56)
    .padding({ left: 16, right: 16 })
    .backgroundColor(Color.White)
  }

  /**
   * 从相册选择图片
   */
  async selectFromGallery(): Promise<void> {
    try {
      const photoSelectOptions = new photoAccessHelper.PhotoSelectOptions()
      photoSelectOptions.MIMEType = photoAccessHelper.PhotoViewMIMETypes.IMAGE_TYPE
      photoSelectOptions.maxSelectNumber = 1

      const photoPicker = new photoAccessHelper.PhotoViewPicker()
      const result = await photoPicker.select(photoSelectOptions)

      if (result.photoUris && result.photoUris.length > 0) {
        this.selectedImage = result.photoUris[0]
      }
    } catch (err) {
      console.error('[EditAvatarPage] Select from gallery failed:', JSON.stringify(err))
      this.showToast('选择图片失败')
    }
  }

  /**
   * 拍照
   */
  async takePhoto(): Promise<void> {
    try {
      const context = getContext(this) as common.UIAbilityContext
      const profile: cameraPicker.PickerProfile = {
        cameraPosition: camera.CameraPosition.CAMERA_POSITION_BACK
      }
      const result = await cameraPicker.pick(context,
        [cameraPicker.PickerMediaType.PHOTO], profile)
      if (result.resultUri) {
        this.selectedImage = result.resultUri
      }
    } catch (err) {
      console.error('[EditAvatarPage] Take photo failed:', JSON.stringify(err))
      this.showToast('拍照失败')
    }
  }

  /**
   * 保存头像
   */
  async saveAvatar(): Promise<void> {
    if (!this.selectedImage) {
      return
    }

    this.isLoading = true
    try {
      // 上传头像到OSS
      const avatarUrl = await ossService.uploadFile(this.selectedImage, 'image/jpeg')
      // 更新服务器用户资料（对齐安卓端 PUT /user/detail）
      await userService.updateAvatar(avatarUrl)
      // 保存到本地缓存
      await sessionManager.saveUserAvatar(avatarUrl)
      this.showToast('头像保存成功')
      router.back()
    } catch (err) {
      console.error('[EditAvatarPage] Save avatar failed:', JSON.stringify(err))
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
