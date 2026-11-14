# RikkaHarness 3.2.0-beta.1

RikkaHarness 的首个公开 Beta 版本，基于 RikkaHub **3.1.1** 代码库修改。

> 本项目与 RikkaHub 上游项目无隶属关系。请在本仓库反馈 RikkaHarness 的问题。

## 重点更新

- MCP 服务器和工具三态管理：关闭 / 隐藏 / 开放
- MCP 工具列表可展开，并按会话保存快照
- 上滑栏新增“工具管理”，支持扩散模式
- 本地工具可以按会话设置为开放、隐藏或关闭
- 支持 PRoot 和 chroot 工作区
- 支持工作区绑定挂载，以及 chroot 下访问 Android 实际路径
- MCP 服务器/工具卡片紧凑排版，点击服务器头部整行即可展开

## Beta 注意事项

- 这是 Beta 版本，测试前请先备份数据。
- Root 和 chroot 功能属于实验性功能，兼容性取决于设备和 Root 管理器。
- 当前 APK 使用开发签名，后续稳定版会使用正式 release keystore。
- README、用户指南和本发布说明由 AI 协助生成，维护者已整理。

## 下载资产

- `app-github-arm64-v8a-release.apk`：推荐大多数 Android 手机使用
- `app-github-universal-release.apk`：通用备用包

---

# RikkaHarness 3.2.0-beta.1 (English)

First public beta of RikkaHarness, an experimental fork of RikkaHub.

Based on the upstream **RikkaHub 3.1.1** codebase.

## Highlights

- MCP server and tool tri-state management: Off / Hidden / Exposed
- Expandable MCP tool list with per-conversation snapshots
- Tool management tab with Diffusion mode support
- Local tools can be exposed, hidden or disabled per conversation
- PRoot and chroot workspaces
- Per-workspace bind mounts and Android path access in chroot mode
- Compact MCP server/tool layout with whole-header expansion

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
