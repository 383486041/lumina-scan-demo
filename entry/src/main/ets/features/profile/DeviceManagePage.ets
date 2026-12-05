import { router } from '@kit.ArkUI';
import { httpClient } from '../../common/http/HttpClient';
import { RemoteDataHelper } from '../../services/RemoteDataHelper';
import { ToastUtil } from '../../common/components/ToastUtil';
import { deviceInfo } from '@kit.BasicServicesKit';

interface DeviceInfoModel {
  id: number
  deviceId: string
  deviceName: string
  deviceType: string
  deviceModel: string
  platform: string
  ipAddress: string
  location: string
  loginTime: string
  lastActiveTime: string
  isCurrent: boolean
}

enum PageState {
  LOADING,
  LIST,
  EMPTY,
  ERROR
}

@Entry
@Component
struct DeviceManagePage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @State devices: DeviceInfoModel[] = [];
  @State pageState: PageState = PageState.LOADING;

  aboutToAppear() {
    this.loadDeviceList();
  }

  async loadDeviceList() {
    this.pageState = PageState.LOADING;
    try {
      const response = await httpClient.get<Object>('/user/devices');
      const data = RemoteDataHelper.unwrapData(response.data);
      const list = RemoteDataHelper.readArray(data, ['devices']);

      if (list.length === 0) {
        this.pageState = PageState.EMPTY;
        return;
      }

      this.devices = list.map((item: Record<string, Object>): DeviceInfoModel => {
        const isCurrent = RemoteDataHelper.readBoolean(item, ['isCurrent', 'is_current']);
        let dName = RemoteDataHelper.readString(item, ['deviceName', 'device_name']);
        let dModel = RemoteDataHelper.readString(item, ['deviceModel', 'device_model']);
        let dPlatform = RemoteDataHelper.readString(item, ['platform']);

        // 当前设备用本地信息补充
        if (isCurrent) {
          if (!dName) {
            dName = deviceInfo.marketName || deviceInfo.productModel || '当前设备';
          }
          if (!dModel) {
            dModel = deviceInfo.productModel || '';
          }
          if (!dPlatform) {
            dPlatform = `HarmonyOS ${deviceInfo.osFullName || ''}`;
          }
        }

        return {
          id: RemoteDataHelper.readNumber(item, ['id']),
          deviceId: RemoteDataHelper.readString(item, ['deviceId', 'device_id']),
          deviceName: dName,
          deviceType: RemoteDataHelper.readString(item, ['deviceType', 'device_type']),
          deviceModel: dModel,
          platform: dPlatform,
          ipAddress: RemoteDataHelper.readString(item, ['ipAddress', 'ip_address']),
          location: RemoteDataHelper.readString(item, ['location']),
          loginTime: RemoteDataHelper.readString(item, ['loginTime', 'login_time']),
          lastActiveTime: RemoteDataHelper.readString(item, ['lastActiveTime', 'last_active_time']),
          isCurrent: isCurrent
        }
      });

      this.pageState = PageState.LIST;
    } catch (err) {
      console.error(`[DeviceManagePage] Load failed: ${JSON.stringify(err)}`);
      this.pageState = PageState.ERROR;
      ToastUtil.show('加载设备列表失败');
    }
  }

  showLogoutConfirmDialog(device: DeviceInfoModel) {
    AlertDialog.show({
      title: '下线设备',
      message: `确定要将「${device.deviceName || device.deviceModel || '该设备'}」下线吗？`,
      primaryButton: {
        value: '取消',
        action: () => {
        }
      },
      secondaryButton: {
        value: '确定',
        action: () => {
          this.logoutDevice(device);
        }
      }
    })
  }

  async logoutDevice(device: DeviceInfoModel) {
    try {
      await httpClient.delete(`/user/devices/${device.id}`);
      ToastUtil.show('设备已下线');
      this.devices = this.devices.filter((d: DeviceInfoModel) => d.id !== device.id);
      if (this.devices.length === 0) {
        this.pageState = PageState.EMPTY;
      }
    } catch (err) {
      console.error(`[DeviceManagePage] Logout device failed: ${JSON.stringify(err)}`);
      ToastUtil.show('操作失败，请重试');
    }
  }

  private getDeviceIcon(device: DeviceInfoModel): Resource {
    const platform = (device.platform || '').toLowerCase();
    const type = (device.deviceType || '').toLowerCase();
    if (platform.includes('harmony') || type.includes('harmony')) {
      return $r('app.media.ic_device_harmonyos');
    }
    if (platform.includes('android') || type.includes('android')) {
      return $r('app.media.ic_device_android');
    }
    if (platform.includes('ios') || type.includes('iphone') || type.includes('ipad')) {
      return $r('app.media.ic_device_ios');
    }
    return $r('app.media.ic_device_unknown');
  }

  private getDeviceDisplayName(device: DeviceInfoModel): string {
    if (device.deviceModel) {
      return device.deviceModel;
    }
    if (device.deviceName) {
      return device.deviceName;
    }
    return this.getDeviceTypeLabel(device.deviceType);
  }

  private getDeviceTypeLabel(type: string): string {
    const t = (type || '').toLowerCase();
    if (t.includes('android')) {
      return 'Android 设备';
    }
    if (t.includes('iphone') || t.includes('ipad') || t.includes('ios')) {
      return 'iOS 设备';
    }
    if (t.includes('harmony')) {
      return 'HarmonyOS 设备';
    }
    return '未知设备';
  }

  private getDeviceSubtitle(device: DeviceInfoModel): string {
    const parts: string[] = [];
    if (device.deviceModel && device.deviceModel !== this.getDeviceDisplayName(device)) {
      parts.push(device.deviceModel);
    }
    if (device.platform) {
      parts.push(device.platform);
    }
    if (parts.length > 0) {
      return parts.join(' · ');
    }
    return this.getDeviceTypeLabel(device.deviceType);
  }

  private formatTime(timeString: string): string {
    if (!timeString) {
      return '';
    }
    try {
      const date = new Date(timeString);
      if (isNaN(date.getTime())) {
        return timeString;
      }
      const now = Date.now();
      const diff = now - date.getTime();
      if (diff < 0) {
        return `${date.getFullYear()}-${this.pad(date.getMonth() + 1)}-${this.pad(date.getDate())} ${this.pad(date.getHours())}:${this.pad(date.getMinutes())}`;
      }
      const seconds = Math.floor(diff / 1000);
      const minutes = Math.floor(seconds / 60);
      const hours = Math.floor(minutes / 60);
      const days = Math.floor(hours / 24);
      if (days >= 1) {
        return `${date.getFullYear()}-${this.pad(date.getMonth() + 1)}-${this.pad(date.getDate())} ${this.pad(date.getHours())}:${this.pad(date.getMinutes())}`;
      }
      if (hours >= 1) {
        return `${hours}小时前`;
      }
      if (minutes >= 1) {
        return `${minutes}分钟前`;
      }
      if (seconds >= 10) {
        return `${seconds}秒前`;
      }
      return '刚刚';
    } catch (_e) {
      return timeString;
    }
  }

  private pad(n: number): string {
    return n < 10 ? `0${n}` : `${n}`;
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

        Text('设备管理')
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

      if (this.pageState === PageState.LOADING) {
        Column() {
          LoadingProgress()
            .width(40)
            .height(40)
            .color('#2256FF')
          Text('加载中...')
            .fontSize(14)
            .fontColor('#999999')
            .margin({ top: 12 })
        }
        .width('100%')
        .layoutWeight(1)
        .justifyContent(FlexAlign.Center)
      } else if (this.pageState === PageState.ERROR) {
        Column() {
          Text('加载失败')
            .fontSize(16)
            .fontColor('#999999')
            .margin({ bottom: 16 })
          Button('重试')
            .fontSize(14)
            .fontColor(Color.White)
            .backgroundColor('#2256FF')
            .borderRadius(20)
            .width(100)
            .height(36)
            .onClick(() => {
              this.loadDeviceList();
            })
        }
        .width('100%')
        .layoutWeight(1)
        .justifyContent(FlexAlign.Center)
      } else if (this.pageState === PageState.EMPTY) {
        Column() {
          Text('暂无登录设备')
            .fontSize(16)
            .fontColor('#999999')
        }
        .width('100%')
        .layoutWeight(1)
        .justifyContent(FlexAlign.Center)
      } else {
        List() {
          ForEach(this.devices, (device: DeviceInfoModel) => {
            ListItem() {
              this.DeviceCard(device)
            }
          }, (device: DeviceInfoModel) => `${device.id}`)
        }
        .width('100%')
        .layoutWeight(1)
        .padding({ left: 16, right: 16, top: 8 })
        .divider({ strokeWidth: 0 })
      }
    }
    .width('100%')
    .height('100%')
    .padding({ top: this.topSafeHeight })
    .backgroundColor('#F5F6FA')
  }

  @Builder
  DeviceCard(device: DeviceInfoModel) {
    Column() {
      Row() {
        Image(this.getDeviceIcon(device))
          .width(36)
          .height(36)
          .margin({ right: 12 })

        Column() {
          Row() {
            Text(this.getDeviceDisplayName(device))
              .fontSize(16)
              .fontWeight(FontWeight.Medium)
              .fontColor('#222222')
              .maxLines(1)
              .textOverflow({ overflow: TextOverflow.Ellipsis })

            if (device.isCurrent) {
              Text('当前设备')
                .fontSize(11)
                .fontColor(Color.White)
                .backgroundColor('#2256FF')
                .borderRadius(8)
                .padding({ left: 6, right: 6, top: 2, bottom: 2 })
                .margin({ left: 8 })
            }
          }
          .alignItems(VerticalAlign.Center)

          Text(this.getDeviceSubtitle(device))
            .fontSize(13)
            .fontColor('#999999')
            .margin({ top: 4 })
            .maxLines(1)
            .textOverflow({ overflow: TextOverflow.Ellipsis })
        }
        .layoutWeight(1)
        .alignItems(HorizontalAlign.Start)
      }
      .width('100%')

      // 详细信息
      Column() {
        if (device.lastActiveTime || device.loginTime) {
          Row() {
            Text(device.lastActiveTime ? '最后活跃: ' : '登录时间: ')
              .fontSize(12)
              .fontColor('#BBBBBB')
            Text(this.formatTime(device.lastActiveTime || device.loginTime))
              .fontSize(12)
              .fontColor('#999999')
          }
          .margin({ top: 8 })
        }

        if (device.location) {
          Row() {
            Text('地点: ')
              .fontSize(12)
              .fontColor('#BBBBBB')
            Text(device.location)
              .fontSize(12)
              .fontColor('#999999')
          }
          .margin({ top: 4 })
        }

        if (device.ipAddress) {
          Row() {
            Text('IP: ')
              .fontSize(12)
              .fontColor('#BBBBBB')
            Text(device.ipAddress)
              .fontSize(12)
              .fontColor('#999999')
          }
          .margin({ top: 4 })
        }
      }
      .width('100%')
      .alignItems(HorizontalAlign.Start)

      // 非当前设备显示下线按钮
      if (!device.isCurrent) {
        Button('下线该设备')
          .fontSize(13)
          .fontColor('#FF4D4F')
          .backgroundColor('#FFF1F0')
          .borderRadius(18)
          .height(32)
          .width('100%')
          .margin({ top: 12 })
          .onClick(() => {
            this.showLogoutConfirmDialog(device);
          })
      }
    }
    .width('100%')
    .backgroundColor(Color.White)
    .borderRadius(12)
    .padding(16)
    .margin({ bottom: 12 })
  }
}
