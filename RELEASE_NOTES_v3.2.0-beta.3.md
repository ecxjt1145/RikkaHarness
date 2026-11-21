# RikkaHarness 3.2.0-beta.3

RikkaHarness Beta 3，基于 RikkaHub **3.1.1** 代码库修改。

## 主要更新

- 重构扩散模式：改为 list / mount / unmount 控制器
- 挂载状态保存到会话，并在同一轮 Agent Loop 中即时生效
- 挂载后的工具会以一级工具暴露，包含完整 schema 和 system prompt
- 修复 MCP 工具级“关闭”状态无法生效的问题
- MCP 管理与工具状态改为 Material You Monet 配色
- MCP 服务器展开、三态切换和工具列表增加 MotionScheme 动画
- System API stdio MCP 支持 Root 启动
- 支持自定义 UID / GID / 附加组
- 支持自定义 mount namespace PID
- 自定义 UID 使用 setpriv + DAC capability，访问 Termux 私有目录
- 修复 `.sh` 脚本在自定义 UID 下直接 exec 被拒绝的问题
- 修复长时间后台或文件选择器返回后输入框文字和附件丢失：按会话持久化输入草稿
- 全局聊天/推理/JSON/检查点动画统一使用 Material You 弹簧曲线

## Beta 注意事项

- 这是 Beta 版本，测试前请先备份数据。
- Root、chroot、自定义 UID 和 mount namespace 属于高级功能，兼容性取决于设备与 Root 管理器。
- 当前 APK 使用开发签名，后续稳定版会使用正式 release keystore。
- README、用户指南和本发布说明由 AI 协助生成，维护者已整理。

## 下载资产

- `app-github-arm64-v8a-release.apk`：推荐大多数 Android 手机使用
- `app-github-universal-release.apk`：通用备用包

---

# RikkaHarness 3.2.0-beta.3 (English)

RikkaHarness Beta 3, based on the upstream **RikkaHub 3.1.1** codebase.

## Highlights

- Refactored Diffusion mode into list / mount / unmount controls
- Mounted tool state is stored per conversation and takes effect in the same Agent Loop
- Mounted tools are exposed as first-class tools with schema and system prompt
- Fixed MCP tool-level "off" state not taking effect
- Material You Monet colors for MCP management and tool states
- MotionScheme animations for MCP expansion, tri-state switching and tool lists
- Root launch for System API stdio MCP servers
- Custom UID / GID / supplementary groups
- Custom mount namespace PID
- Custom UID via setpriv with DAC capability for Termux private directories
- Fixed direct execution of `.sh` scripts under a custom UID
- Fixed input text and attachments being lost after long backgrounding or returning from the file picker; drafts are now persisted per conversation
- Material You spring motion across chat, reasoning, JSON and checkpoint UI

## Beta notes

- This is a beta build; back up your data before testing.
- Root, chroot, custom UID and mount namespace are advanced features and depend on the device/root manager.
- The APK is signed with a development key; future stable releases will use a production key.
- README, user guide and this release text were drafted with AI assistance and reviewed by the maintainer.

## Assets

- `app-github-arm64-v8a-release.apk` — recommended for most Android phones
- `app-github-universal-release.apk` — universal fallback
