import { router } from '@kit.ArkUI';
import { sessionManager, UserInfo } from '../../services/SessionManager';
import { userService } from '../../services/UserService';
import { FileHelper } from '../../common/storage/FileHelper';
import { ToastUtil } from '../../common/components/ToastUtil';
import { RouterPath } from '../../common/router/RouterPath';
import { ossService } from '../../services/OssService';

@Entry
@Component
struct AccountSecurityPage {
  @StorageProp('topSafeHeight') topSafeHeight: number = 0
  @State userInfo: UserInfo | null = null;
  @State cacheSize: string = '0KB';
  @State avatarUrl: string = '';
  @State nickname: string = '未设置';
  @State phone: string = '去绑定';

  aboutToAppear() {
    this.loadUserInfo();
    this.updateCacheSize();
  }

  onPageShow() {
    this.loadUserInfo();
    this.updateCacheSize();
  }

  async loadUserInfo() {
    // 1. 从本地缓存加载
    try {
      const info = await sessionManager.getUserInfo();
      console.info(`[AccountSecurityPage] cached info: ${info ? `id=${info.id}, nickname='${info.nickname}', phone='${info.phone}', avatar=${info.avatar ? 'HAS' : 'EMPTY'}` : 'NULL'}`);
      if (info) {
        this.applyUserInfo(info);
      }
    } catch (err) {
      console.error(`[AccountSecurityPage] Load cached info failed: ${JSON.stringify(err)}`);
    }

    // 2. 兜底：直接读独立KV字段
    try {
      const kvNickname = await sessionManager.getUserNickname();
      const kvPhone = await sessionManager.getUserPhone();
      console.info(`[AccountSecurityPage] KV fields: nickname='${kvNickname}', phone='${kvPhone}'`);
      if (kvNickname && this.nickname === '未设置') {
        this.nickname = kvNickname;
      }
      if (kvPhone && this.phone === '去绑定') {
        this.phone = sessionManager.maskPhone(kvPhone);
      }
    } catch (err) {
      console.error(`[AccountSecurityPage] KV fields read failed: ${JSON.stringify(err)}`);
    }

    // 3. 从服务器拉取最新数据
    try {
      const latest = await userService.getUserDetail();
      console.info(`[AccountSecurityPage] server: nickname='${latest.nickname}', phone='${latest.phone}', avatar=${latest.avatar ? 'HAS' : 'EMPTY'}`);
      await sessionManager.saveUserInfo(latest);
      this.applyUserInfo(latest);
    } catch (err) {
      console.error(`[AccountSecurityPage] Server update failed: ${JSON.stringify(err)}`);
    }
  }

  private applyUserInfo(info: UserInfo) {
    this.userInfo = info;
    this.nickname = info.nickname || '未设置';
    this.phone = info.phone ? sessionManager.maskPhone(info.phone) : '去绑定';
    this.refreshAvatar();
  }

  async refreshAvatar() {
    if (this.userInfo?.avatar) {
      this.avatarUrl = await ossService.getAccessibleUrl(this.userInfo.avatar);
    } else {
      this.avatarUrl = '';
    }
  }

  updateCacheSize() {
    const size = FileHelper.getCacheSize();
    this.cacheSize = FileHelper.formatSize(size);
  }

  async performClearCache() {
    await FileHelper.clearCache();
    this.updateCacheSize();
    ToastUtil.show('缓存清理成功');
  }

  showClearCacheDialog() {
    AlertDialog.show({
      title: '清理缓存',
      message: `确定要清理缓存吗？当前占用：${this.cacheSize}`,
      primaryButton: {
        value: '取消',
        action: () => {}
      },
      secondaryButton: {
        value: '确定',
        action: () => {
          this.performClearCache();
        }
      }
    })
  }

  showLogoutDialog() {
    AlertDialog.show({
      title: '退出登录',
      message: '确定要退出当前账号吗？',
      primaryButton: {
        value: '取消',
        action: () => {}
      },
      secondaryButton: {
        value: '确定',
        action: () => {
          this.performLogout();
        }
      }
    })
  }

  async performLogout() {
    try {
      await sessionManager.logout();
      router.replaceUrl({ url: RouterPath.MAIN });
    } catch (err) {
      ToastUtil.show('退出失败，请重试');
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
        
        Text('账号信息')
          .fontSize(18)
          .fontWeight(FontWeight.Bold)
          .fontColor('#222222')
          .layoutWeight(1)
          .textAlign(TextAlign.Center)
          .margin({ right: 24 }) // 对齐调整
      }
      .width('100%')
      .height(56)
      .padding({ left: 16, right: 16 })
      .backgroundColor(Color.Transparent)

      Scroll() {
        Column() {
          // 用户信息卡片
          Column() {
            // 头像
            this.InfoRow('头像', $r('app.media.ic_avataricon'), true, '', () => {
              router.pushUrl({ url: RouterPath.EDIT_AVATAR })
            })
            Divider().color('#F0F0F0').margin({ left: 60 })

            // 昵称 - 内联以确保 @State 响应式更新
            Row() {
              Image($r('app.media.ic_nickname'))
                .width(32)
                .height(32)
                .fillColor('#2256FF')
              Text('昵称')
                .fontSize(15)
                .fontColor('#222222')
                .margin({ left: 12 })
                .layoutWeight(1)
              Text(this.nickname)
                .fontSize(15)
                .fontColor('#666666')
                .margin({ right: 8 })
              Image($r('app.media.ic_arrow_right'))
                .width(20)
                .height(20)
                .opacity(0.4)
                .fillColor('#A0A0A0')
            }
            .width('100%')
            .padding(16)
            .onClick(() => {
              router.pushUrl({ url: RouterPath.EDIT_NICKNAME, params: { nickname: this.nickname } })
            })
            Divider().color('#F0F0F0').margin({ left: 60 })

            // 手机号码 - 内联以确保 @State 响应式更新
            Row() {
              Image($r('app.media.ic_phonenumber'))
                .width(32)
                .height(32)
                .fillColor('#2256FF')
              Text('手机号码')
                .fontSize(15)
                .fontColor('#222222')
                .margin({ left: 12 })
                .layoutWeight(1)
              Text(this.phone)
                .fontSize(15)
                .fontColor('#666666')
                .margin({ right: 8 })
              Image($r('app.media.ic_arrow_right'))
                .width(20)
                .height(20)
                .opacity(0.4)
                .fillColor('#A0A0A0')
            }
            .width('100%')
            .padding(16)
            .onClick(() => {
              router.pushUrl({ url: RouterPath.CHANGE_PHONE })
            })
          }
          .width('100%')
          .backgroundColor(Color.White)
          .borderRadius(12)
          .margin({ bottom: 16 })

          // 操作项卡片
          Column() {
            this.ActionRow('设备管理', $r('app.media.ic_equipment'), () => {
              router.pushUrl({ url: RouterPath.DEVICE_MANAGE })
            })
            Divider().color('#F0F0F0').margin({ left: 40 })
            this.ActionRow('权限管理', $r('app.media.ic_permissions'), () => {
              router.pushUrl({ url: RouterPath.PERMISSION_MANAGE })
            })
            Divider().color('#F0F0F0').margin({ left: 40 })
            
            // 清理缓存
            Row() {
              Image($r('app.media.ic_cache_clean'))
                .width(28)
                .height(28)
                .fillColor('#2256FF')
              Text('清理缓存')
                .fontSize(15)
                .fontColor('#222222')
                .margin({ left: 12 })
                .layoutWeight(1)
              
              Text(this.cacheSize)
                .fontSize(13)
                .fontColor('#9FA5B4')
                .margin({ right: 8 })
              Image($r('app.media.ic_arrow_right'))
                .width(20)
                .height(20)
                .opacity(0.4)
            }
            .width('100%')
            .height(52)
            .padding({ left: 16, right: 16 })
            .onClick(() => {
              this.showClearCacheDialog();
            })
            
            Divider().color('#F0F0F0').margin({ left: 40 })
            this.ActionRow('注销账号', $r('app.media.ic_account_deletion'), () => {
              router.pushUrl({ url: RouterPath.DELETE_ACCOUNT })
            })
          }
          .width('100%')
          .backgroundColor(Color.White)
          .borderRadius(12)
          .padding({ top: 8, bottom: 8 })

        }
        .width('100%')
        .padding(16)
        .justifyContent(FlexAlign.Start)
      }
      .layoutWeight(1)
      .align(Alignment.Top)

      Button('退出登录')
        .width(287)
        .height(46)
        .backgroundColor('#0951EB') // 与 Android 端 bg_logout_button 一致
        .fontColor(Color.White)
        .fontSize(16)
        .fontWeight(FontWeight.Bold)
        .borderRadius(12)
        .margin({ bottom: 32, top: 8 })
        .onClick(() => {
          this.showLogoutDialog();
        })
    }
    .width('100%')
    .height('100%')
    .padding({ top: this.topSafeHeight })
    .backgroundColor('#F5F6FA')
    .justifyContent(FlexAlign.Start)
  }

  @Builder
  InfoRow(title: string, icon: Resource, isAvatar: boolean = false, trailingText: string = '', onClick: () => void) {
    Row() {
      Image(icon)
        .width(32)
        .height(32)
        .fillColor('#2256FF')
      Text(title)
        .fontSize(15)
        .fontColor('#222222')
        .margin({ left: 12 })
        .layoutWeight(1)
      
      if (isAvatar) {
        Image(this.avatarUrl || $r('app.media.ic_default_avatar'))
          .width(52)
          .height(52)
          .borderRadius(26)
          .margin({ right: 4 })
      } else {
        Text(trailingText)
          .fontSize(15)
          .fontColor('#666666')
          .margin({ right: 8 })
      }

      Image($r('app.media.ic_arrow_right'))
        .width(20)
        .height(20)
        .opacity(0.4)
        .fillColor('#A0A0A0')
    }
    .width('100%')
    .padding(16)
    .onClick(onClick)
  }

  @Builder
  ActionRow(title: string, icon: Resource, onClick: () => void) {
    Row() {
      Image(icon)
        .width(28)
        .height(28)
        .fillColor('#2256FF')
      Text(title)
        .fontSize(15)
        .fontColor('#222222')
        .margin({ left: 12 })
        .layoutWeight(1)
      
      Image($r('app.media.ic_arrow_right'))
        .width(20)
        .height(20)
        .opacity(0.4)
        .fillColor('#A0A0A0')
    }
    .width('100%')
    .height(52)
    .padding({ left: 16, right: 16 })
    .onClick(onClick)
  }
}
