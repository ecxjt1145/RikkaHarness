# 会话池 · 自动回传（Auto Return）实现规格

> 项目：RikkaHarness
> 模块：会话池（Session Pool）
> 版本：基于 3.3.0-beta.2 的增量设计
> 记录时间：2026-11-22
> 状态：已按拍板方案实现（2026-11-22，见 §16）

---

## 1. 一句话定义

**接收方的 turn 正常结束后，系统自动把它的最终答复投回发起方，不需要模型再调用一次 `session_pool_send`。**

---

## 2. 设计约束（拍板结论）

| # | 结论 | 说明 |
|---|---|---|
| 1 | 池级提供「自动回传（默认）」开关 | 一次配置，池内消息默认遵守 |
| 2 | 单条消息可覆盖 | `return_to_sender: "default" / "on" / "off"` |
| 3 | 系统级强制关兜底 | 自动回传产生的消息，**永不再触发回传** |
| 4 | 默认关闭 | 新池的「自动回传（默认）」默认 OFF |
| 5 | 只回传最终文本 | 不传 Reasoning、不传工具调用中间过程 |
| 6 | 只在正常结束回传 | `finishReason != STOP` 一律不回传 |

---

## 3. 三层决策模型

```
第一层：池级开关       autoReturnEnabled: Boolean      （默认 false）
          ↓ 决定消息未显式指定时的默认行为
第二层：消息级参数     returnToSender: DEFAULT / ON / OFF
          ↓ 决定这一条消息是否要求回传
第三层：系统兜底       isAutoReply == true → 永不回传
          ↓ 无论如何，自动回传的消息不再触发新的回传
```

### 3.1 完整决策矩阵

| 池开关 | 消息参数 | 消息来源 | 是否回传 |
|---|---|---|---|
| OFF | `default` / 省略 | 用户/模型发送 | ❌ |
| OFF | `on` | 用户/模型发送 | ✅ |
| OFF | `off` | 用户/模型发送 | ❌ |
| ON | `default` / 省略 | 用户/模型发送 | ✅ |
| ON | `on` | 用户/模型发送 | ✅ |
| ON | `off` | 用户/模型发送 | ❌ |
| 任意 | 任意 | **自动回传生成**（`isAutoReply=true`） | ❌ **强制** |

### 3.2 判定函数

```kotlin
fun shouldReturnToSender(
    poolEnabled: Boolean,
    message: SessionMessage,
): Boolean {
    // 第三层：系统兜底，最高优先级
    if (message.isAutoReply) return false

    // 第二层：消息级覆盖
    return when (message.returnToSender) {
        ReturnToSender.ON -> true
        ReturnToSender.OFF -> false
        ReturnToSender.DEFAULT -> poolEnabled
    }
}
```

---

## 4. 数据模型变更

```kotlin
enum class ReturnToSender { DEFAULT, ON, OFF }

@Serializable
data class SessionMessage(
    val id: String,
    val poolId: String,
    val fromConversationId: String,
    val fromTag: String,
    val toConversationId: String,
    val toTag: String,
    val content: String,
    val mode: String,                       // passive / active
    val createdAt: Long,
    val readBy: List<String> = emptyList(),

    // ===== 新增字段 =====
    val returnToSender: ReturnToSender = ReturnToSender.DEFAULT,
    val isAutoReply: Boolean = false,       // 本消息是否为自动回传生成
    val hopCount: Int = 0,                  // 已经过几跳
    val replyToMessageId: String? = null,   // 本条回传回应的是哪条消息
)
```

**向后兼容：** 老消息缺少新字段时，按 `DEFAULT / false / 0 / null` 处理，无需迁移。

---

## 5. 池配置变更

```kotlin
@Serializable
data class SessionPoolConfig(
    val id: String,
    val name: String,
    val description: String = "",
    val members: List<SessionPoolMember> = emptyList(),

    // ===== 新增 =====
    val autoReturnEnabled: Boolean = false,   // 「自动回传（默认）」开关
)
```

---

## 6. 工具 schema 变更

### 6.1 `session_pool_send` 新增参数

```jsonc
{
  "name": "session_pool_send",
  "parameters": {
    "target_tag": "string, required",
    "content": "string, required",
    "mode": "passive | active, default passive",
    "return_to_sender": "default | on | off, default default"
  }
}
```

### 6.2 工具描述动态注入当前池状态（推荐）

工具在每次 turn 构建时动态生成 description，把池当前默认值写进去：

```kotlin
val defaultState = if (pool.autoReturnEnabled) "ON" else "OFF"
val description = """
Send a message to another conversation in the current session pool.

return_to_sender:
  - "default" (or omitted): follow the pool setting. Current pool default: $defaultState
  - "on":  after the receiver finishes its turn, automatically send its final answer back to you
  - "off": do not auto-return; the receiver must send the result manually

Use "on" only when you actually need the result back in this turn.
"""
```

**目的：** 让模型在调用前就知道池的默认行为，避免瞎猜喵。

---

## 7. 回传内容的选取规则

### 7.1 选取算法

```kotlin
fun pickReturnContent(turn: List<UIMessage>): String? {
    // 1. 从后往前找最后一条 assistant 消息
    val assistants = turn.filter { it.role == MessageRole.ASSISTANT }

    // 2. 优先取最后一条的 Text parts（丢弃 Reasoning / Tool / Image / ServerTool）
    assistants.lastOrNull()?.let { msg ->
        val text = msg.parts
            .filterIsInstance<UIMessagePart.Text>()
            .joinToString("\n") { it.text }
            .trim()
        if (text.isNotBlank()) return text
    }

    // 3. 兜底：往前找最近一条带非空文本的 assistant
    return assistants.asReversed()
        .mapNotNull { msg ->
            msg.parts.filterIsInstance<UIMessagePart.Text>()
                .joinToString("\n") { it.text }
                .trim()
                .ifBlank { null }
        }
        .firstOrNull()
}
```

### 7.2 必须的前置过滤

| 条件 | 处理 |
|---|---|
| `finishReason != Completed`（实现：`ConversationSession.lastFinishReason`，B1-lite） | ❌ 不回传 |
| 选取结果为空 | ❌ 不回传 |
| 仅含图片、无文本 | ❌ 不回传（或回传 `[图片]` 占位，二选一，推荐不回传） |
| turn 被用户手动中止 | ❌ 不回传 |
| 发生异常 | ❌ 不回传 |

**原则：宁可少回传，也不传半成品。**

### 7.3 内容是否加前缀

**不加。** `content` 保持模型原话，来源信息由 `isAutoReply` 与 `replyToMessageId` 字段承载，UI 层渲染角标。

---

## 8. 触发时机与实现位置

### 8.1 触发点

`ConversationSession.onGenerationFinished` 回调中处理。

```kotlin
onGenerationFinished = { conversationId, cause ->
    if (cause != null) return@onGenerationFinished   // 异常结束不处理
    scope.launch { tryAutoReturn(conversationId) }
}
```

### 8.2 处理流程

```kotlin
suspend fun tryAutoReturn(conversationId: String) {
    val session = sessionManager.get(conversationId) ?: return
    val conversation = session.state.value

    // 1. 找出本 turn 触发的、等待回传的消息
    val pending = sessionPoolStore
        .pendingReplyFor(conversationId)      // toConversationId == 本会话 且 returnToSender 解析为 true 且 未回传
        .firstOrNull() ?: return

    // 2. 检查池是否仍启用
    val pool = settings.sessionPools.find { it.id == pending.poolId } ?: return
    if (!shouldReturnToSender(pool.autoReturnEnabled, pending)) return

    // 3. 取内容
    val content = pickReturnContent(conversation.currentMessages) ?: return

    // 4. 构造回传消息（强制关兜底）
    val reply = SessionMessage(
        poolId = pending.poolId,
        fromConversationId = conversationId,
        fromTag = memberTagOf(conversationId, pool),
        toConversationId = pending.fromConversationId,
        toTag = pending.fromTag,
        content = content,
        mode = pending.mode,                    // A1：与发起消息保持一致
        returnToSender = ReturnToSender.OFF,   // 硬编码
        isAutoReply = true,                    // 硬编码
        hopCount = pending.hopCount + 1,       // 递增
        replyToMessageId = pending.id,
    )

    // 5. 防循环硬校验
    if (reply.hopCount > 1) {
        Log.w(TAG, "auto-return hop limit reached, dropping")
        return
    }

    // 6. 投递
    sessionPoolStore.send(reply)
    markReplied(pending.id)                    // 标记已回传，防重复
}
```

### 8.3 如何知道「本 turn 是被池消息触发的」

两种实现方式，任选其一：

| 方式 | 做法 | 评价 |
|---|---|---|
| A. 会话级标记 | notice 注入时在 `Conversation` 里记 `pendingSessionMessageId`，turn 结束时读取并清除 | 简单，但并发多消息时只能记一条 |
| B. 消息级状态 | `SessionMessage` 增加 `awaitingReply: Boolean`，notice 注入时置 true，回传后置 false | 更准确，支持多条 |

> **推荐 B**，因为 `readBy` 已经是消息级状态，加一个 `awaitingReply` 语义一致。
>
> 拍板补充：
> - 多条 pending 时按 `createdAt` 取最早一条；
> - `awaitingSince` 超过 30 分钟自动失效；
> - `awaitingReply=true` 绑定 **notice 注入或 `session_pool_receive` 任一发生**，不能只绑 receive（active notice 已含全文，模型不一定会再调 receive）。

```kotlin
// SessionMessage 再加一个字段
val awaitingReply: Boolean = false,
```

notice 注入时：`message.copy(awaitingReply = true)`
回传完成时：`message.copy(awaitingReply = false, repliedAt = now)`

---

## 9. 界面设计

### 9.1 池编辑页新增

```
┌──────────────────────────────────────┐
│ 自动回传（默认）              [ ● ]  │
│ 开启后，池内消息在接收方完成后会自动  │
│ 把结果送回发起方。可能增加调用次数。  │
└──────────────────────────────────────┘
```

- 控件：`Switch`
- 默认：**关**
- 开启时弹出一次确认：「开启后，每次池内消息都会触发额外一次模型调用，可能产生费用」

### 9.2 消息气泡

| 类型 | 样式 |
|---|---|
| 普通池消息 | 现有 Notice 样式 |
| 自动回传消息 | v1：Notice 样式 + title 前缀「· 自动回传」；v2：扩展 `UIMessagePart.Notice` 加 `isAutoReply/replyToMessageId`，支持展开原消息 |

### 9.3 会话内提示

- router 端等待回传时：输入框上方显示 `⏳ 等待「worker」回传结果`
- 回传到达后：`✅ 已收到「worker」的自动回传`

---

## 10. 防循环与熔断

### 10.1 三道闸门

| 闸门 | 规则 | 触发后 |
|---|---|---|
| **兜底闸** | `isAutoReply == true` 的消息永不回传 | 静默丢弃 |
| **跳数闸** | `hopCount > 1` 不回传 | 静默丢弃 + 日志 |
| **去重闸** | 同一条消息只回传一次（`awaitingReply` 转 false） | 忽略重复触发 |

### 10.2 每小时熔断（已拍板：必须持久化）

计数写入 `filesDir/session_pool/auto_return_stats.json`（按 poolId 保存时间戳列表），App 重启不清零。

```kotlin
// 同一池一小时内自动回传超过 N 次（默认 20），自动关闭池开关
if (autoReturnCountInLastHour(pool.id) >= MAX_AUTO_RETURN_PER_HOUR) {
    settings.updatePool(pool.id) { it.copy(autoReturnEnabled = false) }
    notifyUser("池「${pool.name}」自动回传过于频繁，已自动关闭")
}
```

**这是真正的“强制关兜底”——出事就自己刹车喵。**

---

## 10.3 孤儿消息与成员离开（本次实测新增）

- `SessionPoolMember` 增加 `active: Boolean = true`；删除成员 = 置 `false`（软删除），历史消息仍可追溯到 tag。
- 消息增加 `failed: Boolean` / `failedReason: String?`。
- `active` 投递前按 `conversationId` 二次校验；目标已离开池 → `markFailed(messageId, "recipient_left_pool")`，UI/query 显示「目标已离开池」。
- 池删除/重建不修改历史消息，只影响后续投递。

## 11. 验收用例

| # | 池开关 | 消息参数 | 期望 | 验证点 |
|---|---|---|---|---|
| 1 | OFF | 省略 | 不回传 | router 端无新消息 |
| 2 | OFF | `on` | 回传 | router 端收到一条 `isAutoReply=true` |
| 3 | OFF | `off` | 不回传 | — |
| 4 | ON | 省略 | 回传 | — |
| 5 | ON | `off` | 不回传 | — |
| 6 | 任意 | 回传消息自身 | **绝不回传** | 消息数不增长 |
| 7 | ON | 省略 | finishReason=MAX_TOKENS | 不回传 |
| 8 | ON | 省略 | 输出为空 | 不回传 |
| 9 | ON | 省略 | worker 只调工具无文本 | 取上一条文本或放弃 |
| 10 | ON | 省略 | 同一消息被 receive 两次 | 只回传一次 |
| 11 | ON | 省略 | 回传内容中不含 Reasoning | 检查 content |
| 12 | ON | 省略 | 回传内容 = 最后一条 assistant 的 Text | 逐字比对 |

---

## 12. 兼容性

| 项 | 处理 |
|---|---|
| 旧消息 | 缺新字段时按默认值反序列化，不报错 |
| 旧池配置 | `autoReturnEnabled` 默认 false |
| 未升级的接收端 | 不识别 `isAutoReply`，按普通消息处理，不影响功能 |
| 回传时目标会话已不在池中 | 丢弃，写日志 |

---

## 13. 与 `active` 模式的关系

```
自动回传的投递模式 = 与发起消息的 mode 保持一致
  - router 用 active 发 → 回传也用 active（router 被自动叫醒，真正闭环）
  - router 用 passive 发 → 回传也用 passive（router 自己来查，省额度）
```

**这样“花多少钱”由发起方在发送时决定，接收方不会擅自升级喵。**

---

## 14. 最小实现清单

| 文件 | 改动 |
|---|---|
| `data/datastore/Settings.kt` | `SessionPoolConfig.autoReturnEnabled`；`SessionMessage.returnToSender/isAutoReply/hopCount/replyToMessageId/awaitingReply` |
| `data/sessionpool/SessionPoolStore.kt` | `pendingReplyFor()` / `markReplied()` / 回传消息构造 |
| `data/ai/tools/local/SessionPoolTool.kt` | `session_pool_send` 增加 `return_to_sender` 参数；描述动态注入池默认值 |
| `service/ConversationSession.kt` 或 `ChatService.kt` | `onGenerationFinished` 挂载 `tryAutoReturn()` |
| `ui/pages/setting/SettingSessionPoolPage.kt` | 池编辑页新增「自动回传（默认）」开关 + 确认弹窗 |
| `ui/components/ai/...` | 回传消息角标样式 |

---

## 15. 一句话总结

> **池级开关决定“默认”，单条参数决定“这一单”，系统兜底决定“永远不”喵。**
> **三层叠加，模型再抽风也烧不穿主人的额度。**



## 16. 拍板记录（2026-11-22）

主人选择 **① 全采纳 router 推荐组合**：

| 决策点 | 最终方案 |
|---|---|
| A 回传模式 | **A1**：继承发起消息 mode |
| B finishReason | **B1-lite**：`ConversationSession.lastFinishReason`，runTurn 结束前赋值；仅 `Completed` 回传 |
| C pending 状态 | **C2**：`SessionPoolMessage.awaitingReply` + `awaitingSince`；多条取最早；30 分钟超时 |
| D 内容兜底 | **D3→D1**：向前找最近非空 assistant 文本；找不到不回传 |
| E 角标 | **E1（v1）** title 加「· 自动回传」；E2 结构化 Notice 留作 v2 |
| F 熔断 | **F2**：`auto_return_stats.json` 持久化，每小时 20 次后自动关闭池开关 |
| G 孤儿消息 | **G2+G3**：成员 `active` 软删除 + 消息 `failed/failedReason` + 投递按 conversationId 二次校验 |
| H 忙碌投递 | **H1**：`ChatService.postSessionPoolNotice` 入队；队列上限 5，超出保持 passive |
| 防循环 | 三重判断：`isAutoReply || hopCount >= 1 || replyToMessageId != null` |

**README 修订项**：§8.2 mode 改为 `pending.mode`；§8.3 补三条；§9.2 标 v1→v2；§10.2 标持久化；新增 §10.3；§7.2 补 B1-lite。


## 17. 增量：auto_return_mode（2026-11-22 二次拍板）

`session_pool_send` 新增消息级参数：

| 参数 | 取值 | 默认 | 说明 |
|---|---|---|---|
| `auto_return_mode` | `inherit` / `active` / `passive` | `inherit` | `inherit` 跟随发起消息的 `mode`；`active` 回传时注入 Notice 并尝试新开一轮；`passive` 静默落库，等发起方自己读 |

- `SessionPoolMessage.autoReturnMode: AutoReturnMode = INHERIT`
- `SessionPoolConfig.autoReturnMode: AutoReturnMode = INHERIT`（池级默认；仅当消息参数为 `inherit` 时使用）
- 解析优先级：消息级 `auto_return_mode` > 池级 `autoReturnMode` > 原消息 `mode`
- `session_pool_query` 的 `pool` 与 `messages`、`session_pool_receive` 的 `messages` 都会返回 `auto_return_mode`
- UI：会话池编辑页新增「默认回传方式」三选一（跟随原消息 / 活跃 / 静默）；会话池设置页改为 M3 Expressive 主卡片 + 统计 pill + 池卡片
