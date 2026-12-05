# 光影扫描 · LuminaScan

![License](https://img.shields.io/badge/license-MIT-22C55E)
![HarmonyOS](https://img.shields.io/badge/HarmonyOS-6.0.1%20(API21)-4F46E5)
![Android](https://img.shields.io/badge/Android-compileSdk%2034-3DDC84)
![Build](https://img.shields.io/badge/build-passing-brightgreen)
![Language](https://img.shields.io/badge/ArkTS%20%2B%20Kotlin-blue)

一套完整的手机文档扫描方案，**HarmonyOS 与 Android 双端同一套产品逻辑**：相机取景 → 边缘识别 → 四角微调 → 锁定框裁剪 → 多页成册 → 增强 / 识别 → 导出 Word、Excel、PDF。

仓库保留完整可运行的交互与本地能力实现；云端增强、去手写这类需要模型和算力的部分收敛成可插拔接口，接自己的服务即可。

## 界面预览

全部 59 个页面按业务分组的设计总览（启动与主框架 / 扫描 / 页面与编辑 / 文档 / 导出与处理 / OCR / 证件照 / 文件夹 / 账户 / 设置 / 会员与云）：

![设计总览](docs/images/design-overview.png)

相机线：文档多页、PPT 全图校正、扫码、证件扫描，同一套取景器按场景切换模式：

![扫描流程](docs/images/design-scan.png)

## 核心能力

| 能力 | HarmonyOS | Android | 说明 |
| --- | --- | --- | --- |
| 相机取景 / 文档边缘识别 | ✅ | ✅ | 端侧识别，无网络也能出框 |
| 四角微调 / 旋转校正 | ✅ | ✅ | 整框与单角分开拖拽，实时重算透视 |
| 锁定框裁剪 | ✅ | ✅ | 按锁定框裁切，而不是整幅画面 |
| 拍照动效与暂存区回弹 | ✅ | ✅ | 缩略图飞行入库，拍完可立即续拍 |
| 多页拍摄 / 排序 / 合并 | ✅ | ✅ | 页面级拖拽排序 |
| 文档增强滤镜 | ✅ 本地 | ✅ 本地 | 增强 / 黑白 / 灰度 / 省墨，纯像素处理 |
| PDF 导入与渲染 | ✅ | ✅ | 端侧渲染，无云端依赖 |
| 文字识别 | ✅ 端侧 | 🔌 接口 | 鸿蒙走 CoreVisionKit，安卓留接口 |
| 导出 Word / Excel | 🔌 接口 | ✅ 本地 | 安卓用 POI 本地生成文档 |
| 证件照 / 去水印 / 去手写 | 🔌 接口 | 🔌 接口 | 需视觉模型，示例未启用 |

图例：✅ 已实现　🔌 接口已留、需接自己的服务

## 技术要点

- **取景器不是"能扫就行"**：识别结果驱动一个可拖拽的锁定框，四角与整框分开操作，松手立刻重算透视；拍照时按锁定框范围裁切，避免"拍了整幅、裁出来和框里不一样"。
- **暂存区动效与业务解耦**：缩略图从锁定框位置飞行入库，动画结束才触发组卷，拍完立刻可以继续拍下一张。
- **滤镜管线在端侧**：`FilterProcessor` 直接对 PixelMap 做处理，参数按文档类型预设，不依赖上传下载，弱网可用。
- **云端能力做成门面 + Provider**：`CloudScanService` 对页面暴露固定签名，内部委托给 `CloudScanProvider`。换实现只改一个文件，页面层零改动，失败自动降级到本地。
- **双端同构**：目录、命名、状态机在两端保持一致（scan / document / folder / services），一侧的交互改动可以低成本同步到另一侧。

## 仓库结构

本仓库用分支承载两端工程，`main` 只放文档：

| 分支 | 内容 |
| --- | --- |
| `main` | 说明文档、设计图、合规清单 |
| `harmony-demo` | HarmonyOS 工程（Stage 模型 / ArkTS / API 21，HarmonyOS 6.0.1） |
| `android-demo` | Android 工程（Kotlin / AGP 7.4.2 / compileSdk 34 / minSdk 26） |

```bash
git clone -b harmony-demo https://github.com/383486041/lumina-scan-demo.git lumina-harmony
git clone -b android-demo  https://github.com/383486041/lumina-scan-demo.git lumina-android
```

## 快速开始

**HarmonyOS**：DevEco Studio 打开 → `File > Project Structure > Signing Configs` 勾选自动生成签名 → Run 到真机（HarmonyOS 6.0.1 / API 21）。

```bash
hvigorw --mode module -p product=default -p module=entry@default -p buildMode=debug default@CompileArkTS
```

**Android**：Android Studio 打开 → 同步 → Run `debug`。需要 **JDK 17**（AGP 7.4.2 不支持 JDK 8 / 21）。

```bash
./gradlew :app:assembleDebug
```

两端跑起来前需要替换占位配置：`common/Constants.ets`（鸿蒙）与 `configs.gradle`（安卓）里的 `api.example.com`、OSS/CDN、隐私政策链接，以及各平台 AppId（默认留空，留空时对应通道自动跳过）。

## 验证状态

| 项 | 环境 | 结果 |
| --- | --- | --- |
| 鸿蒙 `default@CompileArkTS` | DevEco Studio / hvigor | ✅ BUILD SUCCESSFUL |
| 鸿蒙 `assembleHap` | — | 需自备签名证书（仓库未附带） |
| 安卓 `:app:assembleDebug` | JDK 17 + Gradle 7.6.1 + AGP 7.4.2 | ✅ BUILD SUCCESSFUL（13 分 04 秒，202 个任务） |

安卓实测产物：`Pro_LuminaScan_CN_Pro_v1.5.3_debug.apk` 等 4 个 debug 变体（CN/EN × Pro/Test），单包约 130 MB，内含 OpenCV、PDFium、ML Kit、各家推送 SDK 等原生库。

## 路线图

- [ ] 版面还原级导出（标题 / 段落 / 表格层级）
- [ ] 端侧 OCR 双端统一（安卓接 ML Kit 或自训模型）
- [ ] 去手写、去水印接入轻量视觉模型
- [ ] 多页透视后处理（折角、弯曲页面的曲面展平）

## 合规说明

仓库内的第三方私有接口调用、真实密钥、签名材料、自有服务域名均已移除或替换为占位，详见 [docs/开源合规说明.md](docs/开源合规说明.md)。提交前请自查：`git grep -n -i "quark|夸克|kuaitutu"`。

## License

[MIT](LICENSE)
