@echo off
REM 快速构建脚本 - 编译 CNProDebug 版本

echo ========================================
echo 快速构建脚本
echo ========================================
echo.

echo 正在编译 CNProDebug 版本...
echo 使用优化配置：
echo   - 并行编译: 启用
echo   - 增量编译: 启用
echo   - 构建缓存: 启用
echo   - KAPT: 禁用 (使用 KSP)
echo.

REM 显示详细信息
call gradlew.bat assembleCNProDebug --console=plain

echo.
if %ERRORLEVEL% EQU 0 (
    echo ========================================
    echo 编译成功！ ✓
    echo ========================================
    echo APK 位置：
    echo app\build\outputs\apk\CNPro\debug\
    echo.
) else (
    echo ========================================
    echo 编译失败！ ✗
    echo ========================================
    echo 请检查上方的错误信息
    echo.
)

pause

