import { AbilityConstant, ConfigurationConstant, UIAbility, Want } from '@kit.AbilityKit';
import { hilog } from '@kit.PerformanceAnalysisKit';
import { display, window } from '@kit.ArkUI';
import { AppBootstrap } from '../common/AppBootstrap';
import { wechatPayService } from '../services/WechatPayService';

const DOMAIN = 0x0000;

export default class EntryAbility extends UIAbility {
  onCreate(want: Want, launchParam: AbilityConstant.LaunchParam): void {
    try {
      this.context.getApplicationContext().setColorMode(ConfigurationConstant.ColorMode.COLOR_MODE_NOT_SET);
    } catch (err) {
      hilog.error(DOMAIN, 'testTag', 'Failed to set colorMode. Cause: %{public}s', JSON.stringify(err));
    }
    AppBootstrap.init(this.context).catch((err: Error) => {
      hilog.error(DOMAIN, 'testTag', 'Failed to initialize app services. Cause: %{public}s', err.message);
    });
    if (wechatPayService.handleEntryAbilityWant(want)) {
      hilog.info(DOMAIN, 'testTag', '%{public}s', 'Handled WeChat callback in onCreate');
    }
    hilog.info(DOMAIN, 'testTag', '%{public}s', 'Ability onCreate');
  }

  onDestroy(): void {
    hilog.info(DOMAIN, 'testTag', '%{public}s', 'Ability onDestroy');
  }

  onWindowStageCreate(windowStage: window.WindowStage): void {
    // Main window is created, set main page for this ability
    hilog.info(DOMAIN, 'testTag', '%{public}s', 'Ability onWindowStageCreate');
    let windowClass = windowStage.getMainWindowSync();
    windowClass.setWindowLayoutFullScreen(true);
    let sysBarProps: window.SystemBarProperties = {
      statusBarColor: '#00000000',
      navigationBarColor: '#00000000',
      statusBarContentColor: '#000000',
      navigationBarContentColor: '#000000'
    };
    windowClass.setWindowSystemBarProperties(sysBarProps);

    // 存储安全区域高度到 AppStorage，供子页面添加顶部/底部 padding
    try {
      const sysAvoidArea = windowClass.getWindowAvoidArea(window.AvoidAreaType.TYPE_SYSTEM);
      const navAvoidArea = windowClass.getWindowAvoidArea(window.AvoidAreaType.TYPE_NAVIGATION_INDICATOR);
      const densityPixels = display.getDefaultDisplaySync().densityPixels;
      AppStorage.setOrCreate('topSafeHeight', sysAvoidArea.topRect.height / densityPixels);
      AppStorage.setOrCreate('bottomSafeHeight', navAvoidArea.bottomRect.height / densityPixels);
    } catch (e) {
      hilog.error(DOMAIN, 'testTag', 'Failed to get avoid area: %{public}s', JSON.stringify(e));
    }

    windowStage.loadContent('pages/BrandPage', (err) => {
      if (err.code) {
        hilog.error(DOMAIN, 'testTag', 'Failed to load the content. Cause: %{public}s', JSON.stringify(err));
        return;
      }
      hilog.info(DOMAIN, 'testTag', 'Succeeded in loading the content.');
      // 保存 UIContext 到 AppStorage，供全局弹窗使用（必须在 loadContent 成功后获取）
      const uiContext = windowClass.getUIContext();
      AppStorage.setOrCreate('uiContext', uiContext);
    });
  }

  onWindowStageDestroy(): void {
    // Main window is destroyed, release UI related resources
    hilog.info(DOMAIN, 'testTag', '%{public}s', 'Ability onWindowStageDestroy');
  }

  onForeground(): void {
    // Ability has brought to foreground
    hilog.info(DOMAIN, 'testTag', '%{public}s', 'Ability onForeground');
  }

  onNewWant(want: Want, launchParam: AbilityConstant.LaunchParam): void {
    if (wechatPayService.handleEntryAbilityWant(want)) {
      hilog.info(DOMAIN, 'testTag', '%{public}s', 'Handled WeChat callback in onNewWant');
      return
    }
    hilog.info(DOMAIN, 'testTag', '%{public}s', 'Ability onNewWant');
  }

  onBackground(): void {
    // Ability has back to background
    hilog.info(DOMAIN, 'testTag', '%{public}s', 'Ability onBackground');
  }
}
