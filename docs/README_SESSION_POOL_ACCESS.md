# 会话池访问控制总结（只读分析）

> 版本：RikkaHarness 3.3.0-beta.2
> 日期：2026-11-22
> 性质：只读代码核对，未修改任何代码

## 1. 结论

**已经实现，而且是两层校验：**

1. **工具注入层**：会话不在任何池中时，`session_pool_*` 工具根本不会出现在该会话的工具列表里
2. **工具执行层**：每次调用都重新读取 `Settings.sessionPools`，不是池成员直接返回错误 JSON
3. **发送目标校验**：`target_tag` 必须是当前池的成员，无法跨池发送
4. **接收范围校验**：只能读取 `poolId == 当前池` 且 `toConversationId == 当前会话` 的消息

因此"只有会话池内的会话才能通过会话池工具访问其他会话"在功能上成立。

## 2. 代码证据

### 2.1 注入层（非池会话看不到工具）

`app/src/main/java/me/rerere/rikkahub/data/ai/tools/local/LocalTools.kt:105-108`

```kotlin
// 只有已经加入某个会话池的会话才暴露会话池工具；
// 工具内部还会再按 poolId / 成员标签做一次强制校验。
if (options.contains(LocalToolOption.SessionPool) && conversationId != null &&
    settingsStore.settingsFlow.value.sessionPoolOf(conversationId) != null
) {
    tools.addAll(buildSessionPoolTools(settingsStore, sessionPoolStore, conversationId))
}
```

`sessionPoolOf`（`data/sessionpool/SessionPoolStore.kt:85`）只会在 `settings.sessionPools`
中存在包含该 conversationId 的成员配置时返回非 null。

### 2.2 执行层（三个工具都强制校验）

`app/src/main/java/me/rerere/rikkahub/data/ai/tools/local/SessionPoolTool.kt`

| 工具 | 行 | 校验 |
|---|---|---|
| `session_pool_query` | 62-63 | `settings.sessionPoolOf(conversationId) ?: return error(...)` |
| `session_pool_send` | 141-142 | 同上；另外 `pool.members.firstOrNull { it.tag == targetTag }`（150 行） |
| `session_pool_receive` | 214-215 | 同上；消息过滤 `poolId == pool.id && toConversationId == conversationId`（218 行） |

错误返回统一为：

```json
{"error":"This conversation is not in any session pool"}
```

### 2.3 数据范围

- `session_pool_query`：`store.messages.value.filter { it.poolId == pool.id }`（66 行）——返回**当前池**的消息
- `session_pool_receive`：只返回**发给当前会话且未读**的消息（218 行）
- `session_pool_send`：目标必须 `pool.members` 中的 tag（150 行），不能发给池外会话
- `active` 模式注入 Notice 的目标也来自同一 `pool.members` 校验结果

## 3. 访问矩阵

| 场景 | 工具是否注入 | query | send | receive |
|---|---|---|---|---|
| 会话不在任何池 | ❌ | 模型看不到工具 | - | - |
| 会话在池中 | ✅ | 返回池成员与本池消息 | 只能发同池 tag | 只能读发给自己的未读 |
| 会话在池 A，尝试访问池 B | ✅（在 A 中） | 只看到 A | 只能发 A 成员 | 只读 A 中发给自己的 |
| 会话被移出池 | ❌（下次构建工具时） | 已注入的旧调用会报错 | 报错 | 报错 |

## 4. 其他相关约束

1. **一个会话只能加入一个池**：`sessionPoolOf` 返回第一个匹配池；UI 添加成员时过滤已在其他池的会话
2. **工具开关是助手级**：同一助手的所有会话共享「会话池」开关，但只有池内会话真正获得工具
3. **池内消息可见性**：`query` 返回整个池的消息（包括其他成员之间的消息），这是"池"的共享语义；
   若需要点对点私密，需要额外按 from/to 过滤（当前未做）
4. **移除池后的旧消息**：仍保留在 `filesDir/session_pool/messages.json`，但不再能通过工具访问
5. **启动早期**：`settingsStore.settingsFlow.value` 在设置加载完成前可能为 dummy；正常聊天场景已加载

## 5. 与需求对照

| 需求 | 状态 |
|---|---|
| 只有池内会话能访问其他会话 | ✅ 工具注入 + 执行双重校验 |
| 发送只能指定池内会话 | ✅ 按标签匹配池成员 |
| 接收只能看发给自己的消息 | ✅ `toConversationId` 过滤 |
| 不能跨池访问 | ✅ `poolId` 过滤 + 成员校验 |
| 一个会话一个池 | ✅ UI 限制 + 数据查找 |

## 6. 源码索引

| 内容 | 文件:行 |
|---|---|
| 工具注入门槛 | `data/ai/tools/local/LocalTools.kt:105-108` |
| 池成员查找 | `data/sessionpool/SessionPoolStore.kt:85-86` |
| query 校验与范围 | `data/ai/tools/local/SessionPoolTool.kt:62-66` |
| send 校验与目标匹配 | `SessionPoolTool.kt:141-150` |
| receive 校验与过滤 | `SessionPoolTool.kt:214-218` |
