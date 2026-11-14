# RikkaHarness（Beta）

RikkaHarness 是一个基于 [RikkaHub](https://github.com/rikkahub/rikkahub) 3.1.1 代码库修改的实验性
Android LLM 聊天客户端。

> **Beta 状态：** 当前版本用于测试和早期反馈。MCP、工作区、数据格式和 UI 在后续
> Beta 版本中仍可能变化。
>
> **本项目与 RikkaHub 上游项目无隶属关系。** 请在本仓库反馈 RikkaHarness 的问题，
> 不要打扰上游维护者。

## 功能

- 多 LLM 供应商、按会话选择模型
- Streamable HTTP / SSE / stdio MCP Server
- MCP 三态管理：关闭 / 隐藏 / 开放
- 扩散模式：按需发现和调用隐藏的 MCP 工具与 Skill
- Skill、提示词注入、Lorebook、快捷消息
- 本地工作区：
  - PRoot Rootfs，无需 root
  - chroot Rootfs，需要 root，可绑定挂载安卓路径
- 共享安卓存储文件访问
- 会话备份与恢复
- 本地终端、文件浏览器和工作区文件编辑器

## 环境要求

- Android 8.0 及以上
- PRoot 工作区不需要 root
- chroot 工作区需要 root（KernelSU / Magisk 等）
- 共享存储工作区需要 `MANAGE_EXTERNAL_STORAGE` 权限

## Beta 注意事项

- 不要在主力设备上随意使用 chroot/root 功能。
- MCP Server、脚本和工作区命令都可能修改文件或执行代码。
- 启用工具前请检查工具审批和权限设置。
- 升级前请备份重要会话和工作区数据。

## 下载

版本发布在本仓库的 GitHub Releases 页面。只安装本仓库 Release 页面提供的 APK。

## 构建

```bash
./gradlew :app:assembleGithubDebug
# 或
./gradlew :app:assembleGithubRelease
```

复制 `local.properties.example` 为 `local.properties`，填入 Android SDK 路径。
正式发布前请配置自己的 release keystore，且不要提交到仓库。

当前 `app/google-services.json` 是构建占位配置，公开版本发布前请替换成自己的
Firebase 配置，或移除 Firebase 服务。

## 隐私

RikkaHarness 没有自建账号服务。会话和 API Key 默认保存在本机；只有你主动配置
远程供应商、MCP Server、备份目标或 Web Server 时才会联网。请自行审查第三方服务
的隐私政策。

## 许可证与归属

本项目使用 **GNU Affero General Public License v3.0**。它基于 RikkaHub 修改而来，
包含 RikkaHarness 贡献者的修改。详见 [LICENSE](LICENSE) 和 [NOTICE.md](NOTICE.md)。

本项目与 RikkaHub 上游项目无隶属关系。

## 文档声明

README、用户指南和发布说明由 AI 协助生成，维护者已整理。详见 [AI_DISCLOSURE.md](AI_DISCLOSURE.md)。
