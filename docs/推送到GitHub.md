# 仓库与分支

- 地址：https://github.com/383486041/lumina-scan-demo
- 公开仓库，默认分支 `main`（只有说明文档）
- `harmony-demo`：鸿蒙工程（约 78 MB，主要是 OpenCV / PDFium 预编译 `.so`）
- `android-demo`：安卓工程（约 61 MB，主要是字体与 so 依赖）

## 日常更新

```powershell
cd D:\AKaitutu\lumina-scan-oss
git checkout harmony-demo     # 或 android-demo
# 改完后
git add -A
git commit -m "fix: xxx"
git push
```

## 如果 push 被拒

1. **密钥扫描拦截**（`Push cannot contain secrets`）：说明提交里带了 token / key。
   按提示看清楚是哪个文件、哪个 commit，替换成占位符后 `git commit --amend` 再推。
   已经推送过的历史需要 `git rebase` 或 `git filter-repo` 清理，不能只改最新提交。
2. **凭据失效**：本机凭据在 Windows 凭据管理器（`git:https://github.com`）。
   更新方法：`cmdkey /delete:LegacyGeneric:target=git:https://github.com`，下次 push 会重新要求登录。
3. **历史被改过**：`git push -f origin <分支>`（仓库只有你一个人时安全）。

## 体积优化（可选）

鸿蒙侧的 OpenCV / PDFium 占了大部分体积。想瘦身：

- 只保留实际用到的 ABI；
- `opencv/include`（约 5.7 MB）可删，改用系统头文件；
- 需要放更大的二进制时启用 Git LFS，且要在首次提交前决定，或用 `git lfs migrate import --include="*.so"` 迁移历史。
