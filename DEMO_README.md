# 光影扫描 · HarmonyOS 示例

HarmonyOS（ArkTS / Stage 模型）端示例工程。

## 跑起来

1. 用 **DevEco Studio 5.x+** 打开本目录（`File > Open`）。
2. `File > Project Structure > Signing Configs` → 勾选 **Automatically generate signature**（需登录华为账号）。
3. 首次打开会自动执行 `ohpm install`；如果没有，手动执行：

   ```bash
   ohpm install --all
   ```

4. 选中 `entry` 模块，Run 到真机（API 21 / HarmonyOS 6.0.1）。

## 编译校验

```bash
hvigorw --mode module -p product=default -p module=entry@default -p buildMode=debug default@CompileArkTS
```

## 需要改的地方

| 位置 | 内容 |
| --- | --- |
| `entry/src/main/ets/common/Constants.ets` | 后端地址、H5 地址、隐私政策链接 |
| `entry/src/main/ets/services/cloud/LocalScanProvider.ets` | 接自己的图像增强服务 |
| `entry/src/main/ets/services/ocr/CloudOcrService.ets` | 接自己的 OCR（默认走端侧 CoreVisionKit） |

设计令牌在 `entry/src/main/ets/common/theme/LumiTheme.ets`，改品牌色/圆角/字体只需要动这一个文件。

## 说明

- 未附带签名证书与第三方密钥，首次运行必须自己生成调试签名。
- 云端增强 / 去水印 / 去手写 / 排版转换默认不启用，接口已留，详见仓库 `main` 分支的 `docs/接入自己的能力.md`。
