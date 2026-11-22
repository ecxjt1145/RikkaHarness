# RikkaHub Gemini 响应处理说明

> 只读代码分析，基于 RikkaHub 3.3.0（RikkaHarness 合并源码）。
> 分析时间：2026-11-21。

## 1. 总览

Gemini 响应处理分两条 API 链路 × 两种模式：

| 链路 | 非流式 | 流式 |
|---|---|---|
| generateContent | `GoogleProvider.generateText` → `parseMessage()` | `streamGenerateContent`（SSE）→ `GoogleStreamDecoder` |
| Interactions API（Beta） | `InteractionsAPI.generateText` → `parseInteraction()` | `InteractionsStreamDecoder` |

非流式统一产出 `TextGenerationResult`（`Provider.kt:58`：id / model / message /
finishReason / usage）；流式统一产出 `StreamChunk` 序列。

## 2. 非流式 generateContent 响应

入口：`GoogleProvider.generateText`（`GoogleProvider.kt:178-231`）

- HTTP 非成功 → `throw Exception("Failed to get response: {code} {body}")`
- 解析 body：`candidates[0]` 必须存在，否则 `error("No candidates in response")`
- `parseMessage(candidate)`：
  - role：`user`→USER / `system`→SYSTEM / `model`→ASSISTANT（未知 role 抛错）
  - `content.parts` → `UIMessagePart` 列表
  - `groundingMetadata.groundingChunks[].web {uri, title}` → `UIMessageAnnotation.UrlCitation`
- `finishReason` 原样透传（如 STOP / MAX_TOKENS）
- `usageMetadata` → `parseUsageMeta()`（见第 5 节）

### 2.1 part 类型映射

| Gemini part | UIMessagePart | 说明 |
|---|---|---|
| `{text}` | Text | `thought=true` → Reasoning |
| `{functionCall}` | Tool | toolCallId = functionCall.id ?: 随机 UUID；input = json(args) |
| `{toolCall}` | ServerTool(IN_PROGRESS) | 服务端工具调用（如 Google Search） |
| `{toolResponse}` | ServerTool(COMPLETED) | 服务端工具结果 |
| `{inlineData}` | Image | `data:{mime};base64,{data}`；仅允许 `image/*`；`thought=true` → `Reasoning("[Draft Image]")` |
| 仅 `{thoughtSignature}` | Text("") 带 metadata | 由合并逻辑挂到相邻 part |
| 未知类型 | null（跳过） | 不中断整次响应 |

### 2.2 part 合并规则（`parseMessageParts`）

- 空文本但带 metadata 的 part：优先挂到前一个还没有 metadata 的 Text/Reasoning；
  否则单独保留（保证 thoughtSignature 能原样回传）
- ServerTool：同 `toolCallId` 合并——toolName/input/output 增量补全，
  status 以 finished 的 part 为准，metadata 合并

## 3. 流式 generateContent（SSE）

入口：`streamGenerateContent`（`GoogleProvider.kt:241-338`）

- URL 追加 `?alt=sse`
- 收到 `data: [DONE]` → `finish()`
- 事件带 `promptFeedback.blockReason` → 直接 `error("Prompt feedback: ...")`
- 每个事件：
  - `usageMetadata` → `StreamChunk.Usage`
  - `candidates[0].finishReason` → 记录，最终放入 Finish chunk
  - `candidates[0].content.parts` → 解析后交给 `GoogleStreamState.append()`
- `onFailure`：优先解析响应体 `error.message`；否则 `Unknown error: {code}`
- `onClosed` → `decoder.onClosed()` → `finish()`
- 缓冲 `Channel.UNLIMITED`（注释说明：缓冲满会静默丢 delta 导致缺字，#1295）

### 3.1 GoogleStreamDecoder 状态机

同一时刻只允许一个「块」打开，切换类型时强制关闭前一块：

| 新 part 类型 | 先关闭 |
|---|---|
| Text | Reasoning / Image / Tools |
| Reasoning | Text / Image / Tools |
| Tool | Text / Reasoning / Image |
| Image | Text / Reasoning / Tools |
| ServerTool | Text / Reasoning / Image / Tools |

- ID 规则：`{responseId}:text-N` / `reasoning-N` / `tool-N` / `image-N`
- 文本：TextStart（首次，带 metadata）→ TextDelta → TextEnd
- 思考：ReasoningStart → ReasoningDelta → ReasoningEnd
- 工具：ToolCallStart → ToolCallDelta(inputDelta) → ToolCallEnd
- 图片：ImageStart（mimeType 从 data URL 提取）→ ImageDelta(base64) → ImageEnd；
  一条消息多图时逐张独立开关
- ServerTool：IN_PROGRESS → ServerToolStart；COMPLETED → ServerToolEnd
- 签名-only part：`appendStandaloneMetadata()`——挂到当前无 metadata 的
  Text/Reasoning（发空 delta 携带 metadata），否则新开一个空文本块保存签名
- `finish()`：关闭所有未关闭块 + `StreamChunk.Finish(finishReason, responseId, model)`

## 4. Interactions API 响应

### 4.1 非流式：`parseInteraction`（`InteractionsAPI.kt:449-540`）

按 `steps[]` 顺序解析：

| step.type | 映射 |
|---|---|
| `thought` | Reasoning：summary[].text 拼接；signature → metadata；createdAt/finishedAt = now |
| `model_output` | content[]：`text` → Text（annotations 收集）；`image` → Image(data URL) |
| `function_call` | Tool：id / name / arguments(JSON) |
| 服务端工具 `*_call` | ServerTool(IN_PROGRESS)，toolName = type 去掉 `_call` |
| 服务端工具 `*_result` | ServerTool(COMPLETED/FAILED…)；按 `call_id` 与已有调用合并 output/status/metadata |

返回 `TextGenerationResult`：
- id = interaction.id
- model = interaction.model ?: fallbackModel
- finishReason = interaction.status
- usage = `parseInteractionsUsage()`
- annotations 去重（distinct）

### 4.2 流式：`InteractionsStreamDecoder`

流按 step 组织：`step.start` → `step.delta`* → `step.stop`，最后由
`interaction.completed` 给出状态与用量。

| 事件 | 处理 |
|---|---|
| `interaction.created` | 记录 interaction id / model / status |
| `step.start` | 按 step.type 初始化：model_output 立即处理 content；thought → ReasoningStart + summary delta；function_call → ToolCallStart；服务端工具 → ServerToolStart |
| `step.delta` | `text`/`image` → content delta；`text_annotation_delta` → Annotations；`thought_summary` → ReasoningDelta；`thought_signature` → 保存签名；`arguments_delta` → ToolCallDelta；其他（服务端工具）→ 合并 raw 并更新 ServerToolStart |
| `step.stop` | 关闭该 step：model_output→TextEnd；thought→ReasoningEnd(+签名 metadata)；function_call→补初始 arguments + ToolCallEnd；服务端 result→ServerToolEnd |
| `interaction.completed` | Usage + finish() |
| `error` | 抛 `parseErrorDetail()` |
| 未知事件 | 跳过（可能更新 status） |

断流（`finish()`）时：未完成的服务端工具结果不物化（避免回传不完整内容），
其他未关闭 step 正常收尾，最后发 `Finish(status, interactionId, model ?: fallbackModel)`。

## 5. TokenUsage 映射

| 来源 | 字段映射 |
|---|---|
| generateContent | promptTokens = promptTokenCount；completionTokens = candidatesTokenCount + thoughtsTokenCount；totalTokens = totalTokenCount；cachedTokens = cachedContentTokenCount |
| Interactions | promptTokens = total_input_tokens；completionTokens = total_output_tokens + total_thought_tokens；totalTokens = total_tokens；cachedTokens = total_cached_tokens |

注意：两套都把「思考 token」计入 completionTokens（`total_output_tokens` 不含思考，
需额外加 `total_thought_tokens`）。

## 6. 错误处理

| 场景 | 行为 |
|---|---|
| 非流式 generateContent HTTP 错误 | `Exception("Failed to get response: {code} {body}")` |
| 非流式无 candidates | `IllegalStateException("No candidates in response")` |
| 流式 generateContent 失败 | onFailure 解析 `error.message`，失败则 `Unknown error: {code}` |
| 流式 prompt 被拦截 | `promptFeedback.blockReason` → error("Prompt feedback: ...") |
| Interactions 错误 | `JsonElement.parseErrorDetail()`（`ai/src/main/java/me/rerere/ai/util/ErrorParser.kt:14`）递归取 `error`/`detail`/`message`/`description` 字段 |
| 流式统一 | `close(exception)` 终止 flow，异常抛给上层 ChatService |

## 7. Gemini TTS 响应

`speech/src/main/java/me/rerere/tts/provider/providers/GeminiTTSProvider.kt`

- 解析 `candidates[0].content.parts[0].inlineData.data` → Base64 解码为音频字节
- candidates/parts 为空 → `"No audio data returned from Gemini TTS"`
- HTTP 非成功 → `TTSProviderException(statusCode)`
- 无流式、无 Vertex 支持

## 8. 已知注意点

1. **只取 `candidates[0]`**：多候选（candidateCount > 1）时其余被忽略
2. **inlineData 仅支持 `image/*`**：其他 mime 会 `require` 抛异常
3. **思考草稿图**：`thought=true` 的 inlineData 被替换为 `[Draft Image]` 文本占位
4. **未知 part 静默跳过**：不会中断整次响应/流
5. **思考 token 计入 completionTokens**（两套 API 一致）
6. **流式 part 切换强制关闭前一块**：同一时刻只有一个文本块，服务端交错下发会被切成多块
7. **Interactions 断流时服务端工具结果不物化**
8. **`StreamChunk` 缓冲无界**：为修复 #1295（缓冲满静默丢 delta），内存随响应长度增长

## 9. 源码索引

| 内容 | 文件:行 |
|---|---|
| 非流式 generateContent 响应 | `ai/src/main/java/me/rerere/ai/provider/providers/google/GoogleProvider.kt:178-231` |
| parseMessage / parseMessageParts | `GoogleProvider.kt:529-604` |
| parseMessagePart（part 映射） | `GoogleProvider.kt:605-700` |
| parseUsageMeta | `GoogleProvider.kt:929-947` |
| 流式 generateContent | `GoogleProvider.kt:241-338` |
| GoogleStreamDecoder 状态机 | `ai/src/main/java/me/rerere/ai/provider/providers/google/GoogleStreamDecoder.kt` |
| Interactions 非流式解析 | `ai/src/main/java/me/rerere/ai/provider/providers/google/InteractionsAPI.kt:449-578` |
| Interactions 用量解析 | `InteractionsAPI.kt:581-591` |
| Interactions 流式解码 | `ai/src/main/java/me/rerere/ai/provider/providers/google/InteractionsStreamDecoder.kt` |
| 错误解析 | `ai/src/main/java/me/rerere/ai/util/ErrorParser.kt:14` |
| StreamChunk 定义 | `ai/src/main/java/me/rerere/ai/ui/StreamChunk.kt:16` |
| Gemini TTS 响应 | `speech/src/main/java/me/rerere/tts/provider/providers/GeminiTTSProvider.kt` |
