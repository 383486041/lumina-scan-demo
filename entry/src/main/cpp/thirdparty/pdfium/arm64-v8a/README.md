# PDFium 接入占位说明

当前目录用于放置 OpenHarmony arm64-v8a 版本的 PDFium 预编译产物。`PdfEditPage` 的 `文字`、`删文字` 直接编辑功能依赖 PDFium，缺失时运行时会明确提示 `PDFium 未集成，无法直接编辑 PDF`，不会回退为遮罩或截图伪编辑。

Native 模块现在支持两种启用方式：

1. 构建期集成：放入本目录的 headers 与 `lib/libpdfium.so`，CMake 会直接链接。
2. 运行期探测：构建期未放入产物时，`libpdf_edit.so` 会按 `libpdfium.so`、`/system/lib64/libpdfium.so`、`/vendor/lib64/libpdfium.so` 顺序尝试 `dlopen`。如果设备系统没有开放 PDFium，仍会保持阻断，并在 hilog 输出具体加载失败原因。

## 必需目录结构

```text
entry/src/main/cpp/thirdparty/pdfium/arm64-v8a/include/fpdfview.h
entry/src/main/cpp/thirdparty/pdfium/arm64-v8a/include/fpdf_edit.h
entry/src/main/cpp/thirdparty/pdfium/arm64-v8a/include/fpdf_text.h
entry/src/main/cpp/thirdparty/pdfium/arm64-v8a/include/fpdf_save.h
entry/src/main/cpp/thirdparty/pdfium/arm64-v8a/lib/libpdfium.so
```

## 构建校验

默认构建允许 PDFium 缺失，便于其它功能继续打包。需要强制校验直接文字编辑链路时，打开 CMake 选项：

```text
KTT_REQUIRE_PDFIUM=ON
```

缺少上述头文件或 `libpdfium.so` 时，Native 构建会直接失败，避免误发不可直接编辑文字的包。

## 来源建议

优先使用按 OpenHarmony NDK/musl 编译的 PDFium。不要直接拿 Android `libpdfium.so` 当作 OpenHarmony 产物使用，运行时 ABI 和系统库依赖可能不兼容。

## 当前放入的产物

当前目录已放入 `bblanchon/pdfium-binaries` 的 `pdfium-linux-musl-arm64` 包：

```text
VERSION: MAJOR=149, MINOR=0, BUILD=7811, PATCH=0
args.gn: is_musl=true, target_cpu="arm64", target_os="linux", pdf_enable_v8=false, pdf_enable_xfa=false
```

该产物导出了 `FPDFText_SetText`、`FPDFPage_RemoveObject`、`FPDF_SaveAsCopy`、`FPDFImageObj_LoadJpegFileInline` 等直接编辑所需 API。它是 Linux/musl AArch64 产物，不是 Android 产物；仍需要以真机日志验证 HarmonyOS 动态加载是否通过。
