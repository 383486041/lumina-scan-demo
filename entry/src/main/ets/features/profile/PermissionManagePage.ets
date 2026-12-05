import { router } from '@kit.ArkUI';
import { common, Want } from '@kit.AbilityKit';
import { PermissionManager, PermissionConst } from '../../common/permission/PermissionManager';
import { notificationManager } from '@kit.NotificationKit';

@Entry
@Component
struct PermissionManagePage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @State cameraGranted: boolean = false;
  @State photoGranted: boolean = false;
  @State notificationGranted: boolean = false;

  aboutToAppear() {
    this.updatePermissionStatus();
  }

  onPageShow() {
    this.updatePermissionStatus();
  }

  async updatePermissionStatus() {
    this.cameraGranted = await PermissionManager.checkPermission(PermissionConst.CAMERA);
    this.photoGranted = await PermissionManager.checkPermission(PermissionConst.READ_MEDIA_IMAGE);
    try {
      this.notificationGranted = await notificationManager.isNotificationEnabled();
    } catch (_e) {
      this.notificationGranted = false;
    }
  }

  private openAppSettings() {
    try {
      const context = getContext(this) as common.UIAbilityContext;
      const want: Want = {
        bundleName: 'com.huawei.hmos.settings',
        abilityName: 'com.huawei.hmos.settings.MainAbility',
        uri: 'application_info_entry',
        parameters: {
          pushParams: context.abilityInfo.bundleName
        }
      };
      context.startAbility(want);
    } catch (err) {
      console.error(`[PermissionManagePage] Open settings failed: ${JSON.stringify(err)}`);
    }
  }

  build() {
    Column() {
      // 顶部工具栏
      Row() {
        Image($r('app.media.ic_back'))
          .width(24)
          .height(24)
          .onClick(() => {
            router.back();
          })

        Text('权限管理')
          .fontSize(18)
          .fontWeight(FontWeight.Bold)
          .fontColor('#222222')
          .layoutWeight(1)
          .textAlign(TextAlign.Center)
          .margin({ right: 24 })
      }
      .width('100%')
      .height(56)
      .padding({ left: 16, right: 16 })

      Scroll() {
        Column() {
          // 标题
          Text('应用权限管理')
            .fontSize(14)
            .fontColor('#999999')
            .margin({ left: 4, bottom: 12 })
            .width('100%')

          // 权限列表卡片
          Column() {
            // 相机权限
            this.PermissionRow(
              $r('app.media.ic_camera'),
              '#2256FF',
              '相机',
              '用于拍摄和扫描文档',
              this.cameraGranted
            )

            Divider().color('#F0F0F0').margin({ left: 56 })

            // 相册权限
            this.PermissionRow(
              $r('app.media.ic_photo'),
              '#10C770',
              '相册',
              '用于导入图片和保存文档',
              this.photoGranted
            )

            Divider().color('#F0F0F0').margin({ left: 56 })

            // 通知权限
            this.PermissionRow(
              $r('app.media.ic_notification'),
              '#FF6B1A',
              '通知',
              '接收重要提醒和更新',
              this.notificationGranted
            )
          }
          .width('100%')
          .backgroundColor(Color.White)
          .borderRadius(12)
          .padding({ top: 4, bottom: 4 })

          // 系统设置提示
          Column() {
            Row() {
              Image($r('app.media.ic_settings'))
                .width(20)
                .height(20)
                .fillColor('#999999')
                .margin({ right: 8 })
              Text('如需修改权限，请前往系统设置中进行调整。')
                .fontSize(13)
                .fontColor('#999999')
                .layoutWeight(1)
            }
            .width('100%')
            .margin({ bottom: 12 })

            Button('前往系统设置')
              .fontSize(14)
              .fontColor('#2256FF')
              .backgroundColor('#EEF2FF')
              .borderRadius(20)
              .width('100%')
              .height(40)
              .onClick(() => {
                this.openAppSettings();
              })
          }
          .width('100%')
          .backgroundColor(Color.White)
          .borderRadius(12)
          .padding(16)
          .margin({ top: 16 })
        }
        .width('100%')
        .padding(16)
      }
      .layoutWeight(1)
      .align(Alignment.Top)
    }
    .width('100%')
    .height('100%')
    .padding({ top: this.topSafeHeight })
    .backgroundColor('#F5F6FA')
  }

  @Builder
  PermissionRow(icon: Resource, iconColor: string, title: string, desc: string, granted: boolean) {
    Row() {
      Image(icon)
        .width(28)
        .height(28)
        .fillColor(iconColor)
        .margin({ right: 12 })

      Column() {
        Text(title)
          .fontSize(15)
          .fontColor('#222222')
        Text(desc)
          .fontSize(12)
          .fontColor('#999999')
          .margin({ top: 2 })
      }
      .alignItems(HorizontalAlign.Start)
      .layoutWeight(1)

      Toggle({ type: ToggleType.Switch, isOn: granted })
        .selectedColor('#2256FF')
        .switchPointColor(Color.White)
        .enabled(false)
    }
    .width('100%')
    .padding({ left: 16, right: 16, top: 14, bottom: 14 })
    .onClick(() => {
      this.openAppSettings();
    })
  }
}
