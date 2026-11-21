# RikkaHarness 3.3.0-beta.1

基于 RikkaHub 3.3.0 的 RikkaHarness 测试版。

## 更新内容

- 合并 RikkaHub 3.3.0
- 加入上游自动上下文压缩（同时保留手动压缩）
- 加入 DeepSeek 聊天记录导入、DeepSeek TTS/ASR
- 加入按段落拆分助手回复、新版 Markdown/Richtext 组件
- 加入后台任务/通知相关的 `ConversationInbox` 基础设施
- 加入 Phone Use（仅 GitHub flavor，Android 11+，需要无障碍服务）
- Phone Use 禁用应用列表支持自定义
- 保留 RikkaHarness 的工作区绑定挂载、PROOT/CHROOT、Rootfs 安装
- 保留扩散模式及动态工具挂载
- 保留 stdio MCP、Root MCP、自定义 UID / mount namespace
- 加入 Root / Shizuku / Dhizuku 权限通道基础
  - 只使用已有授权，不在应用内主动请求权限
  - MCP stdio 可选择权限通道
- 数据库升级到 v35，包含 34 → 35 迁移，保留旧会话数据
- 移除版本更新提示 UI（聊天抽屉更新卡片、通知设置更新提醒入口）

## 安装

- 正式包名：`com.rikka.harness`
- 版本：`3.3.0-beta.1 (199)`
- debug 包名：`com.rikka.harness.debug`
- 当前 beta APK 使用 debug keystore 签名，仅用于测试

## 已知限制

- 工作区后台 shell 任务在当前合并版本中暂未启用
- Phone Use 只在 GitHub flavor 的 Android 11+ 可用，需要手动开启无障碍服务与悬浮窗
- Shizuku / Dhizuku 通道需要设备上已有对应服务并已授权；应用内不会主动弹出权限请求
- 建议先用 debug 包回归聊天、MCP、工作区和扩散模式，再覆盖正式包

## 说明

这是 beta 测试版本，不建议直接作为日常稳定版使用。
