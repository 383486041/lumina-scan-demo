# 更新日志

版本按分支独立演进：鸿蒙 `v*`、安卓 `v*` 各打各的 tag，正文里注明端。

## v0.1.0 — 2026-12-05（首个公开版本）

**两端**

- 相机取景、端侧文档边缘识别、四角微调、旋转校正
- 锁定框裁剪 + 暂存区回弹动效
- 多页拍摄、页面排序、文档合并
- 本地文档增强滤镜（增强 / 黑白 / 灰度 / 省墨）
- PDF 导入与端侧渲染
- 导出 Word / Excel / 图片 / PDF
- 证件照拍摄与排版

**架构**

- 新增 `CloudScanService` 门面 + `CloudScanProvider` 接口，云端能力改为可插拔
- 新增 `CloudOcrService`：鸿蒙走端侧 CoreVisionKit，安卓留接口
- 统一品牌与包名：光影扫描 / `com.example.lumiscan`

**清理**

- 移除第三方私有接口调用与签名代签链路
- 移除真实第三方平台密钥、签名证书与加密口令
- 替换自有服务域名为 `example.com` 占位
- 补齐 `.gitignore`、`.gitattributes`、`LICENSE`、合规自查清单
