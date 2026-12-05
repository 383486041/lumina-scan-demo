@echo off
REM Gradle 完全清理脚本 - 解决编译问题时使用

echo ========================================
echo Gradle 完全清理脚本
echo ========================================
echo.

echo [1/4] 停止 Gradle Daemon...
call gradlew.bat --stop
echo.

echo [2/4] 清理构建产物...
call gradlew.bat clean
echo.

echo [3/4] 删除本地缓存...
if exist ".gradle" (
    echo 删除 .gradle 目录...
    rmdir /s /q .gradle
)
if exist "build" (
    echo 删除 build 目录...
    rmdir /s /q build
)
if exist "app\build" (
    echo 删除 app\build 目录...
    rmdir /s /q app\build
)
echo.

echo [4/4] 清理完成！
echo.
echo ========================================
echo 建议：在 Android Studio 中执行以下操作
echo 1. File -> Invalidate Caches / Restart
echo 2. 重新同步项目 (Sync Now)
echo ========================================
echo.
pause

