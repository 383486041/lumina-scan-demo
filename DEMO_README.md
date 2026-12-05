# 光影扫描 · Android 示例

Android（Kotlin）端示例工程。

## 跑起来

1. 用 **Android Studio**（Gradle 7.6.1 / AGP 7.4.2 时代版本，或直接用自带 wrapper）打开本目录。
2. 直接 Run `app` 的 `debug` 变体即可，默认使用本机调试签名。
3. 首次同步会自动下载依赖；国内网络慢可保留工程里已配好的阿里云 / 腾讯云镜像。

要求：`compileSdk 34`、`minSdk 26`、JDK 11 或 17（JDK 8 编译不了 AGP 7.4.2）。

## 构建

```bash
./gradlew :app:assembleDebug
```

> 说明：本示例**未附带签名证书**，`app/build.gradle` 里的 `signingConfigs` 已注释掉，走默认调试签名。
> 打 release 包时请自行补上 `storeFile / storePassword / keyAlias / keyPassword`。

## 需要改的地方

| 位置 | 内容 |
| --- | --- |
| `configs.gradle` | 主服务地址、H5 地址、友盟与各厂商推送/登录/支付 AppId（默认留空） |
| `app/src/main/java/com/example/lumiscan/data/remote/CloudScanService.kt` | 接自己的图像增强 / 格式转换服务 |
| `.../data/remote/CloudOcrService.kt` | 接自己的 OCR |
| `UrlHelper.kt` / `OSSManager.kt` | OSS、CDN 域名 |

## 已经内置的能力

- 相机取景、文档边缘识别、四角微调、旋转校正
- 本地滤镜增强（不依赖云端）
- 多页管理、排序、合并
- PDF 导入与渲染
- 导出 Word / Excel：本地用 Apache POI 把扫描页嵌入，不依赖云端
- 证件照、水印/手写去除入口（后者需自备视觉模型）

## 说明

- 包名已改为 `com.example.lumiscan`，与原品牌无关。
- 云端增强 / 去水印 / 去手写 / 排版还原默认不启用，接口已留，见 `main` 分支 `docs/接入自己的能力.md`。
