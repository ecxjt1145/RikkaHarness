# RikkaHarness Gemini 中转站兼容性修复方案

> 对应问题分析：`README_GEMINI_FIX.md`
> 适用版本：RikkaHarness 3.3.0-beta.2（RikkaHub 3.3.0 合并源码）
> 记录时间：2026-11-21

## 1. 问题概述

第三方 Gemini 中转站（如 APIYI）的输入/输出 JSON 与 Google 官方存在出入，
客户端按"官方字段必然存在"解析时会崩溃或静默失败，主要表现为：

| # | 现象 | 根因 |
|---|---|---|
| 1 | 模型列表崩溃（NPE / JsonNull 异常） | 中转站模型条目缺少 `supportedGenerationMethods`、`displayName` 等字段，代码使用 `!!` |
| 2 | 模型列表静默为空 | 中转站用 `HTTP 200 + {"error":...}` 表示业务错误，代码只检查 HTTP 状态码并只找 `models` 字段 |
| 3 | 流式回复中途中断 | 最后一帧 `"content": {"parts": null}`，`?.jsonArray` 无法处理 JSON null（`JsonNull` 不是 `JsonArray`） |
| 4 | 模型列表为空/返回 HTML | Base URL 带尾斜杠或误带 `/models`，字符串拼接产生 `//models`、`/models/models` |

## 2. 解决原则

**不是硬编码，而是结构容错 + 规则归一：**

1. 所有网络响应字段一律使用安全类型转换（`as? JsonArray` / `as? JsonObject` / `as? JsonPrimitive`），
   字段不存在、JSON null、类型不匹配统一返回 null，绝不抛异常
2. 可选字段缺失时使用合理默认值（不是写死数据）
3. HTTP 200 也要检查业务 `error` 字段
4. 列表类接口单条解析失败只跳过该条，不中断整次响应
5. URL 按通用规则规范化，不针对任何特定域名

**兼容性边界：** 请求端仍发送官方 Gemini 协议格式；本方案只放宽响应解析。
若中转站只实现 OpenAI 协议，请将供应商类型选择为 OpenAI 兼容。

## 3. 具体修复

### 3.1 安全 JSON 取值

使用项目已有的 `me.rerere.common.http` 扩展（`common/src/main/java/me/rerere/common/http/Json.kt`）：

```kotlin
val JsonElement.jsonObjectOrNull: JsonObject?   // this as? JsonObject
val JsonElement.jsonArrayOrNull: JsonArray?     // this as? JsonArray
val JsonElement.jsonPrimitiveOrNull: JsonPrimitive?
fun JsonObject.stringOrNull(key: String): String?
```

关键区别：

```kotlin
// 旧：?. 只能挡 Kotlin null，挡不住 JsonNull 实例
content["parts"]?.jsonArray          // "parts": null → 抛 JsonNull is not a JsonArray

// 新：安全转换，所有异常情况都返回 null
content["parts"]?.jsonArrayOrNull    // "parts": null → null
```

### 3.2 模型列表（`GoogleProvider.listModels`）

```kotlin
val body = response.body?.string().orEmpty()
if (!response.isSuccessful) {
    // 401 / 404 / HTML 等直接透传给设置页显示
    error("Failed to fetch models: ${response.code} ${body.take(200)}")
}
if (body.isBlank()) return@withContext emptyList()
// HTML / 非 JSON → 空列表
val bodyObject = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
    ?: return@withContext emptyList()
// HTTP 200 + error 对象 → 抛出业务错误
if (bodyObject.containsKey("error")) {
    val message = bodyObject["error"].let { error ->
        (error as? JsonObject)?.stringOrNull("message") ?: error?.jsonPrimitiveOrNull?.contentOrNull
    }
    error("Failed to fetch models: ${message ?: body.take(200)}")
}
val models = bodyObject["models"]?.jsonArrayOrNull ?: return@withContext emptyList()

models.mapNotNull { element ->
    val modelObject = element.jsonObjectOrNull ?: return@mapNotNull null

    // 缺失时按聊天模型处理（中转站的"能用清单"通常都是聊天模型）
    val methods = modelObject["supportedGenerationMethods"]
        ?.jsonArrayOrNull
        ?.mapNotNull { it.jsonPrimitiveOrNull?.contentOrNull }
        ?: listOf("generateContent")
    if ("generateContent" !in methods && "embedContent" !in methods) return@mapNotNull null

    val rawName = modelObject.stringOrNull("name") ?: return@mapNotNull null
    val modelId = rawName.substringAfter("/")
    if (modelId.isBlank()) return@mapNotNull null

    Model(
        modelId = modelId,
        displayName = modelObject.stringOrNull("displayName") ?: modelId,
        type = if ("generateContent" in methods) ModelType.CHAT else ModelType.EMBEDDING,
    )
}
```

容错规则：
- `models` 缺失或为 null → 空列表
- 数组元素不是对象 → 跳过
- `supportedGenerationMethods` 缺失 → 默认 `["generateContent"]`
- `displayName` 缺失 → 用 `modelId`
- `name` 缺失 → 跳过该条

### 3.3 非流式响应（`GoogleProvider.generateText` / `parseMessage`）

```kotlin
val bodyJson = runCatching { json.parseToJsonElement(bodyStr).jsonObject }.getOrNull()
    ?: throw Exception("Invalid response: ${bodyStr.take(200)}")
val candidate = bodyJson["candidates"]?.jsonArrayOrNull?.firstOrNull()?.jsonObjectOrNull
    ?: error("No candidates in response")

TextGenerationResult(
    ...
    finishReason = candidate.stringOrNull("finishReason"),
    usage = parseUsageMeta(bodyJson["usageMetadata"] as? JsonObject),
)

private fun parseMessage(message: JsonObject): UIMessage {
    val role = googleRoleToCommonRole(message.stringOrNull("role") ?: "model")
    val content = message["content"]?.jsonObjectOrNull ?: error("No content")
    val parts = parseMessageParts(content["parts"]?.jsonArrayOrNull)
    ...
}
```

`parseMessagePart` 同步去掉了所有 `!!`：
- `functionCall` / `toolCall` / `toolResponse` / `inlineData` 先 `as? JsonObject`，不存在则跳过
- `name` 缺失 → 空字符串；`args` 缺失 → 空字符串
- `inlineData` 仅接受 `image/*`，其余按原逻辑报错（官方行为）

### 3.4 流式响应（`GoogleStreamDecoder`）

```kotlin
// 非法 / 非 JSON 帧直接跳过，不中断整条流
val jsonData = runCatching { json.parseToJsonElement(event.data).jsonObjectOrNull }.getOrNull()
    ?: return DecodeResult(emptyList())

val blockedReason = jsonData["promptFeedback"]?.jsonObjectOrNull?.stringOrNull("blockReason")
if (blockedReason != null) error("Prompt feedback: $blockedReason")

val chunks = buildList {
    parseUsage(jsonData["usageMetadata"] as? JsonObject)?.let { add(StreamChunk.Usage(it)) }
    val candidate = jsonData["candidates"]?.jsonArrayOrNull?.firstOrNull()?.jsonObjectOrNull
        ?: return@buildList                       // 本帧无 candidate：不丢弃 usage
    candidate.stringOrNull("finishReason")?.let { finishReason = it }
    val content = candidate["content"]?.jsonObjectOrNull ?: return@buildList
    val message = parseMessage(content, candidate["groundingMetadata"]?.jsonObjectOrNull)
    addAll(streamState.append(message, responseId))
}
```

要点：
- `parts: null` → `parseMessage` 的 `parts` 为空 → 本帧无内容增量，正常继续
- `candidates: null` / `content: null` → 跳过该帧（同帧 `usageMetadata` 仍会处理）
- 未知 part 类型 → `parsePart` 返回 null 跳过，不中断流

### 3.5 URL 规范化

`GoogleProvider.buildUrl`：

```kotlin
// 兼容历史配置：忽略首尾空白和尾部斜杠，避免拼出 //models 这类路径
"${providerSetting.baseUrl.trim().trimEnd('/')}/$path".toHttpUrl()
```

设置页（`ProviderConfigure.kt`）在 Base URL **失焦时**自动规范化：

```kotlin
internal fun normalizeGoogleBaseUrl(input: String): String {
    var url = input.trim().trimEnd('/')
    if (url.endsWith("/models")) url = url.removeSuffix("/models").trimEnd('/')
    if (url.isNotEmpty() && !url.endsWith("/v1beta")) url = "$url/v1beta"
    return url
}
```

规则是通用的，对任何 Base URL 生效，没有按域名写死。
不在输入过程中规范化，避免用户输入 `v1beta` 时被重复追加。

### 3.6 错误透传

`SettingProviderDetailPage` 已有 `RemoteModels.error` 红色错误卡片；
`listModels` 现在会把以下情况以异常形式抛出，用户能看到真实原因：

- 非 2xx：`Failed to fetch models: 401 {"error":...}`
- HTTP 200 + `error` 对象：显示 `error.message`
- 空 body / HTML：返回空列表（不崩溃）

## 4. 与"硬编码"的对比

| 做法 | 本方案 | 硬编码 |
|---|---|---|
| 模型列表 | 按字段缺失逐项降级 | 写死模型名清单 |
| `supportedGenerationMethods` | 缺失默认 `generateContent` | 写死 `["generateContent", ...]` 每个条目 |
| 域名 | 无任何判断 | `if (host == "api.apiyi.com")` |
| JSON 结构 | 通用 `as?` 安全转换 | 为某站点单独解析分支 |
| URL | 通用规则（去斜杠/去 `/models`/补 `/v1beta`） | 写死完整 URL |

## 5. 涉及文件

| 文件 | 改动 |
|---|---|
| `ai/src/main/java/me/rerere/ai/provider/providers/google/GoogleProvider.kt` | `listModels` 容错重写；`generateText`/`parseMessage`/`parseMessagePart`/`parseSearchGroundingMetadata` 空值安全；`buildUrl` trim |
| `ai/src/main/java/me/rerere/ai/provider/providers/google/GoogleStreamDecoder.kt` | 非法帧跳过；`candidates`/`content`/`parts` null 安全；`parsePart` 去 `!!` |
| `app/src/main/java/me/rerere/rikkahub/ui/pages/setting/components/ProviderConfigure.kt` | Google Base URL 失焦规范化 |
| `common/src/main/java/me/rerere/common/http/Json.kt` | 复用已有安全扩展（未修改） |

## 6. 验证建议（APIYI 实测场景）

1. Base URL 填 `https://api.apiyi.com/v1beta` → 模型列表应正常显示（字段只有 name/displayName 也可）
2. Base URL 填 `https://api.apiyi.com/v1beta/models` → 失焦后应自动变为 `.../v1beta`，列表正常
3. Base URL 填 `https://api.apiyi.com/` → 失焦后自动补全为 `https://api.apiyi.com/v1beta`
4. 开启流式聊天 → 最后一帧 `parts: null` 不再中断，回复完整结束
5. 填错 Key → 模型列表下方显示带 401 和响应片段的错误卡片
