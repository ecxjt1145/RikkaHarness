# RikkaHarness 3.2.0-beta.2

RikkaHarness Beta 2，基于 RikkaHub **3.1.1** 代码库修改。

## 修复

- 修复备份恢复后用户头像、助手头像和聊天背景显示为空的问题
- 恢复时会自动把旧包名/旧应用目录的 `file://.../upload/...` URI 重写到当前应用目录
- 应用启动时也会自动修复历史遗留的旧上传文件 URI
- 文件仍会出现在“设置 → 数据设置 → 存储管理”中，并与头像/背景正确关联

## Beta 注意事项

- 这是 Beta 版本，测试前请先备份数据。
- Root 和 chroot 功能属于实验性功能，兼容性取决于设备和 Root 管理器。
- 当前 APK 使用开发签名，后续稳定版会使用正式 release keystore。
- README、用户指南和本发布说明由 AI 协助生成，维护者已整理。

## 下载资产

- `app-github-arm64-v8a-release.apk`：推荐大多数 Android 手机使用
- `app-github-universal-release.apk`：通用备用包

---

# RikkaHarness 3.2.0-beta.2 (English)

RikkaHarness Beta 2, based on the upstream **RikkaHub 3.1.1** codebase.

## Fixes

- Fixed restored user avatars, assistant avatars and chat backgrounds appearing empty
- During restore, legacy `file://.../upload/...` URIs are rewritten to the current
  application directory
- Existing legacy upload URIs are repaired automatically on app startup
- Restored files remain visible in Storage Management and now resolve correctly

## Beta notes

- This is a beta build; back up your data before testing.
- Root and chroot features are experimental and device-dependent.
- The APK is signed with a development key for this beta. A production signing key
  will be used for future stable releases.
- README, user guide and this release text were drafted with AI assistance and reviewed
  by the maintainer.

## Assets

- `app-github-arm64-v8a-release.apk` — recommended for most Android phones
- `app-github-universal-release.apk` — universal fallback
