# 会话池（Session Pool）功能摘要

> 版本：RikkaHarness 3.3.0-beta.2（debug）
> 日期：2026-11-22
> 状态：MVP 已实现并打包安装

## 1. 功能定位

会话池是一条**受控的跨会话消息通道**：多个会话加入同一个池后，池内会话之间可以通过工具互相发送消息，不再需要用户手动复制粘贴。

- 一个会话**只能加入一个池**（当前限制）
- 一个池可以包含多个会话
- 每个成员在池内有自己的**标签（tag）**与**简介（description）**
- 助手级设置只负责开/关工具；实际池配置在 **会话上滑栏 → 扩展管理 → 工具管理**

## 2. 使用方式

### 2.1 创建会话池

1. 在聊天页拉出 **扩展管理**（会话上滑栏）
2. 切到 **工具管理** 标签
3. 找到「会话池」区块，点击「新建会话池」
4. 填写池名称、简介
5. 点击「添加会话」：
   - 会从左侧滑出**会话侧边栏**
   - 侧边栏只加载**当前助手**的会话列表，顶部保留「助手」选择器，切换助手后加载对应会话
   - 点选会话即可加入成员，不再一次性弹窗加载全部会话
6. 为每个成员填写标签（用于工具指定目标）和简介
7. 保存

### 2.2 开启工具

进入 **助手详情 → 本地工具**，打开「会话池」开关。
需要通信的两个会话所使用的助手都要开启该工具。

### 2.3 模型侧工具

| 工具 | 参数 | 作用 |
|---|---|---|
| `session_pool_query` | `limit?` | 查询当前池信息、成员标签/简介、未读数、最近消息预览 |
| `session_pool_send` | `target_tag`, `content`, `mode?` | 向指定标签的会话发送消息 |
| `session_pool_receive` | `limit?` | 展开当前会话收到的未读消息全文，并标记已读 |

`session_pool_send` 的 `mode`：

- `passive`（默认）：只写入存储，接收方需主动调用 `session_pool_receive` 才能读到
- `active`：在写入存储的同时，把消息作为 `Notice` 注入目标会话；目标会话空闲时会**主动拉起一轮回复**（表现为系统通知式消息，不是真正的 USER 消息）

> 工具名称、描述、参数说明全部为英文。

## 3. 数据与存储

- 池配置：`Settings.sessionPools`（随设置持久化）
- 消息：`filesDir/session_pool/messages.json`（每次写入立即落盘，App 重启后保留）
- 消息字段：id / poolId / fromConversationId / fromTag / toConversationId / toTag / content / mode / createdAt / readBy

## 4. 已实现文件

| 文件 | 内容 |
|---|---|
| `data/datastore/Settings.kt` | `SessionPoolConfig` / `SessionPoolMember` / `settings.sessionPools` |
| `data/sessionpool/SessionPoolStore.kt` | 消息内存流 + JSON 落盘 + 查询辅助 |
| `data/ai/tools/local/SessionPoolTool.kt` | 查询 / 发起 / 接收 三个工具 |
| `data/ai/tools/local/LocalToolOption.kt` | 新增 `SessionPool` 选项 |
| `data/ai/tools/local/LocalTools.kt` | 按会话注入会话池工具 |
| `data/ai/tools/ChatToolFactory.kt` | 传递当前 conversationId |
| `di/AppModule.kt` / `di/ViewModelModule.kt` | 注册 Store 与 SessionPoolVM |
| `ui/pages/setting/SettingSessionPoolPage.kt` | `SessionPoolVM` + 工具管理内嵌区块 + 编辑 Sheet + 侧边栏会话选择器 |
| `ui/components/ai/LocalToolsContent.kt` | **工具管理页底部嵌入「会话池」管理区块** |
| `ui/pages/assistant/detail/AssistantLocalToolPage.kt` | 助手本地工具页「会话池」开关 |
| `data/repository/ConversationRepository.kt` | `getAllConversations()`（历史实现，现主要用按助手查询） |

## 5. 本次 UI 调整

- **从设置页移除**：不再有「设置 → 会话池」入口（`SettingPage` / `Screen.SettingSessionPool` 已删除）
- **移入扩展管理 → 工具管理**：`LocalToolsContent` 底部新增「会话池」区块，支持列表、新建、编辑、删除
- **会话选择改为侧边栏**：
  - 不再用 AlertDialog 一次性加载全部会话
  - 左侧滑出全高侧边栏，仅显示当前助手的会话
  - 顶部复用现有 `AssistantPicker`，可切换助手并加载该助手的会话
  - 避免大会话量下的卡顿

## 6. 当前限制

1. 一个会话只能加入一个池
2. `passive` 消息没有通知栏/未读角标，只有模型调用接收工具时可见
3. `active` 模式使用 `Notice` 注入；目标会话正在生成时会在下一步前插入
4. 发送方不会自动收到目标会话的助手回复（避免自动循环与费用）
5. 消息为明文 JSON，未加密；仅存于本机
6. 双方助手都必须开启「会话池」工具

## 7. 调试包信息

- 包名：`com.rikka.harness.debug`
- 版本：`3.3.0-beta.2 (200)`
- 安装时间：2026-11-22 00:18:00
- arm64 APK SHA256：`f785f34fa0ddccc03ffb8a75b5d51eb588150bf7b34b00f1eaf1ce7b09bd0388`
- 下载路径：
  - `/sdcard/Download/RikkaHarness-3.3.0-beta.2-debug-arm64-v8a.apk`
  - `/sdcard/Download/RikkaHarness-3.3.0-beta.2-debug-universal.apk`

## 8. 最小验证步骤

1. 聊天页上滑打开扩展管理 → 工具管理 → 会话池 → 新建「测试池」
2. 添加会话 A、B（侧边栏中切换助手选择），标签分别为 `a`、`b`
3. 助手 A、B 都开启「会话池」工具
4. A 中让模型调用 `session_pool_query`，应看到成员 `a`、`b`
5. A 调 `session_pool_send(target_tag="b", content="hello", mode="passive")`
6. B 调 `session_pool_receive`，应看到 hello 全文
7. A 用 `mode="active"` 发送，B 会话应自动出现 Notice 并开始回复
