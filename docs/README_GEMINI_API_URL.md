# RikkaHub Gemini API URL 处理说明

> 只读代码分析，基于 RikkaHub 3.3.0（RikkaHarness 合并源码）。
> 分析时间：2026-11-21。

## 1. 概述

Gemini 相关请求集中在 `ai` 模块的 `GoogleProvider`，分三条路径：

1. **普通 Gemini API**（generativelanguage.googleapis.com）
2. **Vertex AI**（API Key 或服务账号）
3. **Interactions API（Beta）**

## 2. 数据模型与默认值

文件：`ai/src/main/java/me/rerere/ai/provider/ProviderSetting.kt:146`

```kotlin
@SerialName("google")
data class Google(
    override var apiKey: String = "",
    override var baseUrl: String = "https://generativelanguage.googleapis.com/v1beta",
    var vertexAI: Boolean = false,
    var useServiceAccount: Boolean = false,
    var privateKey: String = "",          // Vertex 服务账号
    var serviceAccountEmail: String = "", // Vertex 服务账号
    var location: String = "us-central1", // Vertex 服务账号
    var projectId: String = "",           // Vertex 服务账号
    var useInteractionsApi: Boolean = false,
) : ApiKey()
```

内置「Gemini」provider：`app/src/main/java/me/rerere/rikkahub/data/datastore/DefaultProviders.kt:27`
（类型 `Google`，使用默认 baseUrl）。

额度查询默认 Header：`x-goog-api-key: {{apiKey}}`（`ProviderSetting.kt:139`）。

## 3. URL 拼接规则

文件：`ai/src/main/java/me/rerere/ai/provider/providers/google/GoogleProvider.kt:103`

```kotlin
private fun buildUrl(providerSetting: ProviderSetting.Google, path: String): HttpUrl {
    return if (!providerSetting.vertexAI) {
        "${providerSetting.baseUrl}/$path".toHttpUrl()
    } else if (providerSetting.useServiceAccount) {
        "https://aiplatform.googleapis.com/v1/projects/${providerSetting.projectId}/locations/${providerSetting.location}/$path".toHttpUrl()
    } else {
        "https://aiplatform.googleapis.com/v1/$path".toHttpUrl()
    }
}
```

| 模式 | URL 模板 |
|---|---|
| 普通 Gemini（非 Vertex） | `{baseUrl}/{path}` |
| Vertex + 服务账号 | `https://aiplatform.googleapis.com/v1/projects/{projectId}/locations/{location}/{path}` |
| Vertex + API Key | `https://aiplatform.googleapis.com/v1/{path}` |

各接口 path：

| 接口 | 非 Vertex | Vertex |
|---|---|---|
| 生成 | `models/{modelId}:generateContent` | `publishers/google/models/{modelId}:generateContent` |
| 流式 | `models/{modelId}:streamGenerateContent?alt=sse` | `publishers/google/models/{modelId}:streamGenerateContent?alt=sse` |
| 模型列表 | `models?pageSize=100` | 同 path（拼成 `.../v1/models?pageSize=100`） |

注意：Vertex 模式下 `baseUrl` 输入框在 UI 中隐藏，用户填的 baseUrl 完全被忽略，域名硬编码。

## 4. 鉴权方式

文件：`GoogleProvider.kt:113`（`transformRequest`）

| 模式 | 方式 |
|---|---|
| 普通 Gemini | Header `x-goog-api-key: <key>` |
| Vertex + API Key | Query `?key=<key>` |
| Vertex + 服务账号 | `Authorization: Bearer <access_token>` |

服务账号 token：`ServiceAccountTokenProvider` 自签 JWT（RS256，scope
`https://www.googleapis.com/auth/cloud-platform`），POST
`https://oauth2.googleapis.com/token` 换取 access token，带缓存。

API Key 支持多 key：`KeyRoulette` 按空格 / 换行 / 逗号拆分，LRU 轮询，
24 小时过期（`ai/src/main/java/me/rerere/ai/util/KeyRoulette.kt`）。

## 5. Interactions API（Beta）

文件：`ai/src/main/java/me/rerere/ai/provider/providers/google/InteractionsAPI.kt:81`

```kotlin
internal fun ProviderSetting.Google.interactionsUrl(): String {
    if (!vertexAI) return "$baseUrl/interactions"
    val host = if (location == "global") "aiplatform.googleapis.com"
               else "aiplatform.$location.rep.googleapis.com"
    return "https://$host/v1/projects/$projectId/locations/$location/interactions"
}
```

- 默认地址：`https://generativelanguage.googleapis.com/v1beta/interactions`
- 启用条件：
  `useInteractionsApi && (!vertexAI || (useServiceAccount && location in {global, us, eu}))`
- Vertex 单区域（如 `us-central1`）不支持 Interactions，自动回退 generateContent
- 流式：请求体 `stream=true`，不加 `alt=sse`，使用自己的 SSE decoder

## 6. 设置页的处理

文件：`app/src/main/java/me/rerere/rikkahub/ui/pages/setting/components/ProviderConfigure.kt`

### 6.1 校验（594-604 行）

- Google 的 baseUrl 必须合法且 **以 `/v1beta` 结尾**
- 不满足时标红并提示：`The base URL usually ends with /v1beta`
- 只做 `trim()`（去空白），**不 trim 尾部斜杠**

### 6.2 恢复默认

- 当 baseUrl 不等于该 provider 的默认值时，输入框右侧显示刷新按钮
- 默认值来源：`DEFAULT_PROVIDERS`（内置）或 `ProviderSetting.Google().baseUrl`

### 6.3 Provider 类型转换时的 URL 转换（206-244 行）

`convertToTargetBaseUrl()`：

- 源 host 是官方域名（`api.openai.com` / `generativelanguage.googleapis.com` /
  `api.anthropic.com`）→ 直接重置为目标类型默认 URL
- 自定义代理 → 保留 host，仅转换版本段：
  - 源路径以 `/v1beta` 结尾 → 去掉后拼目标 path
  - 源路径以 `/v1` 结尾 → 去掉后拼目标 path
  - 其他 → 直接拼目标 path
- 例：`https://proxy.com/v1` 转 Google → `https://proxy.com/v1beta`

## 7. 导入器的 URL 规范化

文件：
- `app/src/main/java/me/rerere/rikkahub/data/sync/importer/ChatboxImporter.kt:634`
- `app/src/main/java/me/rerere/rikkahub/data/sync/importer/CherryStudioProviderImporter.kt:118`

```kotlin
host = apiHost.trim().trimEnd('/')
return if (host.endsWith("/v1beta")) host else "$host/v1beta"
```

导入的 Gemini provider 地址会自动补 `/v1beta`，缺省时回退官方默认。

## 8. Gemini TTS

文件：
- `speech/src/main/java/me/rerere/tts/provider/TTSProviderSetting.kt:44`
- `speech/src/main/java/me/rerere/tts/provider/providers/GeminiTTSProvider.kt:91`

- 默认 baseUrl：`https://generativelanguage.googleapis.com/v1beta`
- 请求：`{baseUrl}/models/{model}:generateContent`
- 鉴权：`x-goog-api-key` header
- 无 Vertex 支持

## 9. 已知坑 / 注意事项

1. **纯字符串拼接**：`"${baseUrl}/$path"`。若用户填 `https://host/v1beta/`（带尾斜杠），
   会生成 `//models/...` 双斜杠；UI 不拦截尾部斜杠。
2. **版本段写死**：非 Vertex 路径假定 baseUrl 已包含 `/v1beta`（UI 也强制提示），
   填 `/v1` 的第三方代理会 404。
3. **Vertex generateContent 用全局域名** `aiplatform.googleapis.com`（location 放在 path），
   而 Interactions 的 us/eu 用 `aiplatform.us.rep.googleapis.com` 的 rep 域名，两套规则不一致。
4. **modelId 不做 URL 编码**：直接拼进 path，自定义模型名含特殊字符时会出问题。
5. **listModels 在 Vertex 下拼的是 `.../v1/models`**，不是
   `publishers/google/models` 形式，Vertex 下该接口并非正规用法。

## 10. 源码索引

| 内容 | 文件:行 |
|---|---|
| Google Provider 数据模型 | `ai/src/main/java/me/rerere/ai/provider/ProviderSetting.kt:146` |
| URL 拼接 | `ai/src/main/java/me/rerere/ai/provider/providers/google/GoogleProvider.kt:103` |
| 鉴权 | `GoogleProvider.kt:113` |
| generateContent URL | `GoogleProvider.kt:193-195` |
| streamGenerateContent URL | `GoogleProvider.kt:251-255` |
| Interactions URL | `InteractionsAPI.kt:81-85` |
| 设置页校验 | `ProviderConfigure.kt:594-604` |
| Provider 类型转换 | `ProviderConfigure.kt:206-244` |
| 导入器规范化 | `ChatboxImporter.kt:634` / `CherryStudioProviderImporter.kt:118` |
| Gemini TTS | `TTSProviderSetting.kt:44` / `GeminiTTSProvider.kt:91` |
