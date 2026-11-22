# RikkaHub 多模态输入支持性分析（只读）

> 基于 RikkaHub 3.3.0 / RikkaHarness 合并源码
> 分析时间：2026-11-21
> 范围：用户输入（图片/视频/音频/文档）到 Provider 请求的完整链路，重点为 Gemini Provider

## 1. 总体结论

框架层定义了 5 种可上传的 `UIMessagePart`：

```kotlin
Text / Image / Video / Audio / Document
```

（`ai/src/main/java/me/rerere/ai/ui/UIMessagePart.kt:73-112`）

但各 Provider 的实际支持差异很大：

| Provider | Text | Image | Video | Audio | Document |
|---|---|---|---|---|---|
| Gemini generateContent | ✅ | ✅ | ⚠️ 仅 file://，MIME 固定 video/mp4 | ⚠️ 仅 file://，MIME 固定 audio/mp3 | ❌ 转为文本提示 |
| Gemini Interactions API | ✅ | ✅（http 走 uri，base64 走 data） | ⚠️ 同上 | ⚠️ 同上 | ❌ 转为文本提示 |
| OpenAI Chat Completions | ✅ | ✅ | ❌ 静默丢弃 | ❌ 静默丢弃 | ❌ 转为文本提示 |
| OpenAI Responses API | ✅ | ✅ | ❌ 静默丢弃 | ❌ 静默丢弃 | ❌ 转为文本提示 |
| Claude | ✅ | ✅ | ❌ 静默丢弃 | ❌ 静默丢弃 | ❌ 转为文本提示 |

**因此：Gemini 是唯一在请求端支持视频/音频多模态输入的 Provider。**

## 2. 输入链路

### 2.1 附件选择（UI）

`app/src/main/java/me/rerere/rikkahub/ui/components/ai/ChatAttachmentPicker.kt`

- 图片：`GetMultipleContents("image/*")`，可选裁剪（`skipCropImage` 控制）
- 视频：`GetMultipleContents("video/*")`
- 音频：`GetMultipleContents("audio/*")`
- 文件：`OpenMultipleDocuments(arrayOf("*/*"))`，按 MIME / 扩展名白名单过滤

允许的文件类型（`app/src/main/java/me/rerere/rikkahub/utils/ChatUtil.kt:32-63`）：

- MIME：text/*、application/json、application/pdf、msword/docx、ms-excel/xlsx、ms-powerpoint/pptx、epub+zip
- 扩展名：txt/md/csv/json/js/ts/html/css/xml/py/rb/lua/sql/java/kt/go/rs/cs/…（代码与配置文件为主）

### 2.2 文件落盘

`app/src/main/java/me/rerere/rikkahub/data/files/FilesManager.kt:105-145`

- 所有附件先复制到 `filesDir/upload/`，使用 UUID 文件名
- 消息里只保存 `file://` URI（`UIMessagePart.Image/Video/Audio/Document.url`）
- `Document` 额外保存 `fileName` 与 `mime`

### 2.3 发送前的输入转换器

`ChatRequestFactory.inputTransformers` 顺序：

```
TimeReminder → PromptInjection → Placeholder → DocumentAsPrompt → OCR → Template → WorkspaceReminder
```

#### DocumentAsPromptTransformer（文档 → 文本）

`app/src/main/java/me/rerere/rikkahub/data/ai/transformers/DocumentAsPromptTransformer.kt`

- 在请求前把 `UIMessagePart.Document` 解析为文本，并插入一条 `UIMessagePart.Text`：
  ```
  <UploadFile name="xxx" path="/upload/xxx">
  ```
  ```
  ...文件内容...
  ```
  ```
  </UploadFile>
  ```
- 解析方式：
  - `application/pdf` → `PdfParser.parserPdf`
  - `docx` → `DocxParser`
  - `pptx` → `PptxParser`
  - `epub+zip` → `EpubParser`
  - 其他 → `file.readText()`（按纯文本读取）
- `path="/upload/..."` 是给 workspace 工具直接读取原文件用的
- **原来的 Document part 仍然留在消息里，但所有 Provider 都不再处理它（被丢弃）**

> 结论：Document 不是原生多模态输入，而是"文本提取 + prompt 注入"。PDF 的排版、图片、表格结构会丢失；xls/xlsx 虽然允许上传，但没有对应解析器，会走 `readText()` 读出二进制乱码。

#### OcrTransformer（图片 → 文本）

`app/src/main/java/me/rerere/rikkahub/data/ai/transformers/OcrTransformer.kt:52-83`

- 仅当 `ctx.model.inputModalities` **不包含 IMAGE** 时触发
- 把消息中的 `file://` 图片逐张 OCR 成文本（缓存 3 天）
- OCR 模型取 `settings.ocrModelId`；失败时用 `"[Image]"` 占位
- 若模型声明支持 IMAGE，则图片原样发送

## 3. Gemini Provider 的多模态实现

文件：`ai/src/main/java/me/rerere/ai/provider/providers/google/GoogleProvider.kt`

### 3.1 请求侧 `toGooglePart()`（779-843 行）

| UIMessagePart | 生成内容 |
|---|---|
| Text | `{"text": ...}`（带 thoughtSignature） |
| Reasoning | `{"text": reasoning, "thought": true}` |
| Image | `{"inlineData": {"mimeType": encoded.mimeType, "data": base64}}` |
| Video | `{"inlineData": {"mimeType": "video/mp4", "data": base64}}` |
| Audio | `{"inlineData": {"mimeType": "audio/mp3", "data": base64}}` |
| Document | `null`（丢弃） |
| Tool / ServerTool | functionCall / functionResponse / 服务端工具 |

### 3.2 图片编码（`ai/src/main/java/me/rerere/ai/util/FileEncoder.kt`）

`UIMessagePart.Image.encodeBase64()`：

| URL 类型 | 行为 |
|---|---|
| `file://` | 解码 → 按 EXIF 旋转 → 压缩为 JPEG（最长边 10000px、最大 16MP、quality 85）；GIF 保持原样 |
| `data:` | 直接使用 data URL（`withPrefix=false` 时返回整个 data URL） |
| `http...` | **原样返回 URL 字符串，mimeType 固定 image/png** |

第三个分支是已知风险：`GoogleProvider.generateContent` 会把 `http(s)` 图片 URL 当作 base64 `data` 发给 Gemini，属于无效 inlineData；Interactions API 有单独判断（`startsWith("http")` → `uri` 字段），generateContent 没有。

### 3.3 视频/音频编码

`UIMessagePart.Video.encodeBase64()` / `Audio.encodeBase64()`：

- **只支持 `file://`**，data:/http 一律失败
- 原始文件直接 Base64（无压缩、无大小检查）
- MIME **硬编码**：视频固定 `video/mp4`、音频固定 `audio/mp3`
  - 用户选 `.mov`/`.webm` 或 `.wav`/`.m4a` 时，MIME 与实际内容不符，可能被 Gemini 拒绝
- 失败时 `toGooglePart()` 返回 null → 该 part 静默消失，可能造成空 parts 请求

### 3.4 工具结果中的多模态

`UIMessagePart.Tool.toFunctionResponsePart()`（843-930 行）支持工具输出里的图片/视频/音频：

- 文本结果放 `response.result`
- 媒体结果生成 `media_ref_N` 的 `$ref` 占位
- 实际 `inlineData` 放在 `functionResponse.parts[]` 中，并注入 `displayName=media_ref_N` 建立绑定
- 这是 RikkaHub 自定义的扩展格式，非 Gemini 官方标准

### 3.5 Interactions API 的差异

`InteractionsAPI.toInteractionsContent()`（397-443 行）：

| 类型 | 行为 |
|---|---|
| Text | `{"type":"text","text":...}` |
| Image | http URL → `{"type":"image","uri":...}`；否则 `mime_type` + `data`（去 data URL 前缀） |
| Video | `{"type":"video","mime_type":"video/mp4","data":...}` |
| Audio | `{"type":"audio","mime_type":"audio/mp3","data":...}` |
| Document | 无分支（null） |

## 4. 响应侧的多模态能力

`GoogleProvider.parseMessagePart` / `GoogleStreamDecoder.parsePart`：

```kotlin
require(mime.startsWith("image/")) { "Only image mime type is supported" }
```

- 只支持解析 `image/*` 的 inlineData → `UIMessagePart.Image`（data URL）
- `thought=true` 的草稿图 → `Reasoning("[Draft Image]")`
- **音频/视频响应会直接抛异常**，不支持
- `outputModalities` 枚举同样只有 TEXT/IMAGE，无音频输出建模

## 5. 能力元数据与实际支持的差距

`ai/src/main/java/me/rerere/ai/provider/Model.kt:47-50`：

```kotlin
enum class Modality { TEXT, IMAGE }
```

- 模型能力只能标注"文本/图片"，**没有 AUDIO/VIDEO**
- 设置页的输入/输出模态选择器也只有 TEXT/IMAGE（`SettingProviderDetailPage.kt:1141-1175`）
- 但聊天输入栏允许给任何模型附加视频/音频，UI 不做能力校验
- 结果：Gemini 会发送；OpenAI/Claude 会静默丢弃，用户无感知

## 6. 限制与风险清单

| # | 问题 | 影响 |
|---|---|---|
| 1 | 视频/音频 MIME 硬编码（mp4/mp3） | 非 mp4/mp3 文件可能被 API 拒绝 |
| 2 | 视频/音频只支持 file:// | 导入的 http/data 媒体被静默丢弃 |
| 3 | 无请求体大小检查 | Gemini inlineData 官方上限约 20MB，大视频 Base64 后极易超限 |
| 4 | generateContent 的 http 图片当作 base64 | 远程图片请求必然失败（Interactions 已单独处理） |
| 5 | Document 无原生输入 | PDF 仅文本提取，丢排版/图片；xls/xlsx 读出乱码 |
| 6 | Document/媒体 part 被丢弃后可能产生空 parts | 边界情况下请求可能被 API 拒绝 |
| 7 | Modality 只有 TEXT/IMAGE | 无法声明/校验音频、视频能力 |
| 8 | 响应仅接受 image/* | 音频/视频输出模型不可用 |
| 9 | 图片无总大小上限（仅分辨率/质量压缩） | 多图场景可能超过 inline 限制 |

## 7. 改进建议（仅分析，未实施）

1. `Modality` 增加 `AUDIO`、`VIDEO`，模型设置页与附件选择联动
2. 视频/音频按文件真实 MIME 发送（读取文件头或扩展名映射），不要固定 mp4/mp3
3. `Video/Audio.encodeBase64` 支持 `data:` 与 `http`（或先下载到本地）
4. `GoogleProvider.toGooglePart` 增加 `http(s)` 图片 → 先下载/转 base64，或改用 `fileUri`（Files API）
5. Document 对 Gemini 走原生 `inlineData(application/pdf)`（官方支持 PDF 直接输入）
6. 请求前统计 inlineData 总大小，超 20MB 提示或压缩
7. XLS/XLSX 增加解析器，或从允许类型里移除
8. 空 parts 的 message 直接跳过，避免 API 报错

## 8. 源码索引

| 内容 | 文件:行 |
|---|---|
| 多模态 part 定义 | `ai/src/main/java/me/rerere/ai/ui/UIMessagePart.kt:73-112` |
| 附件选择器 | `app/src/main/java/me/rerere/rikkahub/ui/components/ai/ChatAttachmentPicker.kt` |
| 文件落盘 | `app/src/main/java/me/rerere/rikkahub/data/files/FilesManager.kt:105-145` |
| 文件类型白名单 | `app/src/main/java/me/rerere/rikkahub/utils/ChatUtil.kt:32-63` |
| 文档转文本 | `app/src/main/java/me/rerere/rikkahub/data/ai/transformers/DocumentAsPromptTransformer.kt` |
| 图片 OCR 回退 | `app/src/main/java/me/rerere/rikkahub/data/ai/transformers/OcrTransformer.kt:52-83` |
| Gemini 请求侧多模态 | `ai/src/main/java/me/rerere/ai/provider/providers/google/GoogleProvider.kt:779-930` |
| 图片编码/压缩 | `ai/src/main/java/me/rerere/ai/util/FileEncoder.kt` |
| Interactions 多模态 | `ai/src/main/java/me/rerere/ai/provider/providers/google/InteractionsAPI.kt:397-443` |
| 响应侧 inlineData | `GoogleProvider.kt:688-710` / `GoogleStreamDecoder.kt:134-145` |
| 模型模态枚举 | `ai/src/main/java/me/rerere/ai/provider/Model.kt:47-50` |
