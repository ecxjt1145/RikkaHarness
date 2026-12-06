package me.rerere.rikkahub.data.ai.tools.local

import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.anonymous.AnonymousHostConfig
import me.rerere.rikkahub.data.anonymous.AnonymousPresetSelection
import me.rerere.rikkahub.data.anonymous.AnonymousTask
import me.rerere.rikkahub.data.anonymous.AnonymousTaskStore
import me.rerere.rikkahub.data.anonymous.TaskStatus
import me.rerere.rikkahub.data.anonymous.anonymousHostConfigOrFallback
import me.rerere.rikkahub.data.anonymous.capabilitySummary
import me.rerere.rikkahub.data.anonymous.resolveAnonymousConfig
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.service.ChatService
import org.koin.core.context.GlobalContext
import kotlin.uuid.Uuid

/** 宿主侧匿名子代理工具；子会话不注册这些工具。 */
fun buildAnonymousTools(conversationId: Uuid): List<Tool> = listOf(
    buildAnonymousStartTool(conversationId),
    buildAnonymousPresetsTool(conversationId),
    buildAnonymousListTool(conversationId),
    buildAnonymousResultTool(conversationId),
    buildAnonymousArchiveTool(conversationId),
)

private fun buildAnonymousStartTool(conversationId: Uuid): Tool = Tool(
    name = "anonymous_start",
    description = "Start an async anonymous subagent task for the current conversation. Returns immediately with a task id.",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("prompt", buildJsonObject {
                    put("type", "string")
                    put("description", "Task instruction for the subagent")
                })
                put("title", buildJsonObject {
                    put("type", "string")
                    put("description", "Short display title")
                })
                put("model_preset_id", buildJsonObject {
                    put("type", "string")
                    put("description", "Optional model preset id from anonymous_presets")
                })
                put("tool_preset_id", buildJsonObject {
                    put("type", "string")
                    put("description", "Optional tool preset id from anonymous_presets")
                })
                put("prompt_preset_id", buildJsonObject {
                    put("type", "string")
                    put("description", "Optional prompt preset id from anonymous_presets")
                })
            },
            required = listOf("prompt"),
        )
    },
    execute = { input ->
        val prompt = input.jsonPrimitiveOrNull("prompt")?.contentOrNull
            ?: return@Tool listOf(UIMessagePart.Text(errorJson("prompt is required")))
        val title = input.jsonPrimitiveOrNull("title")?.contentOrNull
            ?.takeIf { it.isNotBlank() } ?: prompt.take(24)
        val repo = GlobalContext.get().get<ConversationRepository>()
        val store = GlobalContext.get().get<AnonymousTaskStore>()
        val chat = GlobalContext.get().get<ChatService>()
        val settings = GlobalContext.get().get<SettingsStore>().awaitLoaded()
        val host = repo.getConversationById(conversationId)
            ?: return@Tool listOf(UIMessagePart.Text(errorJson("conversation not found")))
        if (host.isAnonymous) return@Tool listOf(UIMessagePart.Text(errorJson("anonymous child cannot start subagents")))
        val selection = runCatching {
            AnonymousPresetSelection(
                modelPresetId = input.optionalUuid("model_preset_id"),
                toolPresetId = input.optionalUuid("tool_preset_id"),
                promptPresetId = input.optionalUuid("prompt_preset_id"),
            )
        }.getOrElse { return@Tool listOf(UIMessagePart.Text(errorJson(it.message ?: "invalid preset id"))) }
        val resolved = runCatching { resolveAnonymousConfig(settings, host, selection) }
            .getOrElse { return@Tool listOf(UIMessagePart.Text(errorJson(it.message ?: "configuration error"))) }
        val child = runCatching { chat.newAnonymousConversation(host, title, resolved) }
            .getOrElse { return@Tool listOf(UIMessagePart.Text(errorJson(it.message ?: "create failed"))) }
        val task = AnonymousTask(
            hostConversationId = host.id,
            childConversationId = child.id,
            title = title,
            prompt = prompt,
            status = TaskStatus.RUNNING,
            modelPresetId = resolved.modelPresetId,
            toolPresetId = resolved.toolPresetId,
            promptPresetId = resolved.promptPresetId,
            resolvedSummary = resolved.summary,
            startedAt = System.currentTimeMillis(),
        )
        store.add(task)
        val promptNodeId = chat.sendMessageAndAwaitUserNode(
            conversationId = child.id,
            content = listOf(UIMessagePart.Text(prompt)),
            answer = true,
        )
        if (promptNodeId != null) {
            store.update(task.id) { it.copy(startNodeId = promptNodeId) }
        }
        listOf(UIMessagePart.Text(buildJsonObject {
            put("status", "queued")
            put("task_id", task.id.toString())
            put("child_id", child.id.toString())
            put("resolved", resolved.summary)
        }.toString()))
    }
)

/** 只读发现工具：告诉宿主 AI 用户授权了哪些预设，不允许修改任何配置。 */
private fun buildAnonymousPresetsTool(conversationId: Uuid): Tool = Tool(
    name = "anonymous_presets",
    description = "Read the host-scoped anonymous subagent configuration. Use this before anonymous_start when selecting presets. Selecting a preset is only allowed when ai_customization_enabled is true; never invent preset ids.",
    parameters = { InputSchema.Obj(properties = buildJsonObject {}) },
    execute = {
        val settings = GlobalContext.get().get<SettingsStore>().awaitLoaded()
        val repo = GlobalContext.get().get<ConversationRepository>()
        val host = repo.getConversationById(conversationId)
            ?: return@Tool listOf(UIMessagePart.Text(errorJson("conversation not found")))
        val config = settings.anonymousHostConfigOrFallback(host)
            ?: return@Tool listOf(UIMessagePart.Text(errorJson("host owning assistant not found")))
        val resolved = runCatching { resolveAnonymousConfig(settings, host) }
            .getOrElse { return@Tool listOf(UIMessagePart.Text(errorJson(it.message ?: "configuration error"))) }
        listOf(UIMessagePart.Text(buildJsonObject {
            put("ai_customization_enabled", config.aiCustomizationEnabled)
            putJsonObject("defaults") {
                put("model_id", resolved.modelId.toString())
                put("model", resolved.modelDisplayName)
                putJsonArray("local_tools") {
                    resolved.localTools.forEach { add(JsonPrimitive(it::class.simpleName ?: it.toString())) }
                }
                putJsonArray("mcp_servers") {
                    settings.mcpServers.filter { it.id in resolved.mcpServers }.forEach {
                        add(JsonPrimitive(it.commonOptions.name.ifBlank { it.id.toString() }))
                    }
                }
                putJsonArray("skills") { resolved.skills.forEach { add(JsonPrimitive(it)) } }
                put("system_prompt", resolved.systemPrompt)
                put("temperature", resolved.temperature?.toString() ?: "inherit")
                put("top_p", resolved.topP?.toString() ?: "inherit")
                put("stream_output", resolved.streamOutput?.toString() ?: "inherit")
                put("context_message_limit", resolved.contextMessageLimit?.toString() ?: "inherit")
            }
            putJsonArray("model_presets") {
                config.modelPresets.filter { it.enabled }.forEach { preset ->
                    add(buildJsonObject {
                        put("id", preset.id.toString())
                        put("name", preset.name)
                        put("description", preset.description)
                        put("capability", preset.capabilitySummary(settings))
                    })
                }
            }
            putJsonArray("tool_presets") {
                config.toolPresets.filter { it.enabled }.forEach { preset ->
                    add(buildJsonObject {
                        put("id", preset.id.toString())
                        put("name", preset.name)
                        put("description", preset.description)
                        put("capability", preset.capabilitySummary(settings))
                    })
                }
            }
            putJsonArray("prompt_presets") {
                config.promptPresets.filter { it.enabled }.forEach { preset ->
                    add(buildJsonObject {
                        put("id", preset.id.toString())
                        put("name", preset.name)
                        put("description", preset.description)
                        put("capability", preset.capabilitySummary())
                    })
                }
            }
        }.toString()))
    }
)

private fun buildAnonymousListTool(conversationId: Uuid): Tool = Tool(
    name = "anonymous_list",
    description = "List anonymous subagent tasks belonging to this conversation (active and archived). " +
        "Subagent completion is NOT pushed into this conversation; poll this tool to see whether a task " +
        "is still running, finished or failed, then read the answer with anonymous_result.",
    parameters = { InputSchema.Obj(properties = buildJsonObject {}) },
    execute = {
        val store = GlobalContext.get().get<AnonymousTaskStore>()
        val tasks = store.listForHost(conversationId)
        listOf(UIMessagePart.Text(buildJsonObject {
            putJsonArray("tasks") {
                tasks.forEach { task ->
                    add(buildJsonObject {
                        put("task_id", task.id.toString())
                        put("child_id", task.childConversationId.toString())
                        put("title", task.title)
                        put("status", task.status.name.lowercase())
                        put("model_preset_id", task.modelPresetId?.toString().orEmpty())
                        put("tool_preset_id", task.toolPresetId?.toString().orEmpty())
                        put("prompt_preset_id", task.promptPresetId?.toString().orEmpty())
                        put("resolved_summary", task.resolvedSummary.orEmpty())
                        put("created_at", task.createdAt)
                        put("finished_at", task.finishedAt)
                    })
                }
            }
        }.toString()))
    }
)

private fun buildAnonymousResultTool(conversationId: Uuid): Tool = Tool(
    name = "anonymous_result",
    description = "Read the result of one anonymous task by task id. " +
        "The result is never delivered automatically; call this after anonymous_list shows the task finished.",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("task_id", buildJsonObject {
                    put("type", "string")
                    put("description", "Task id returned by anonymous_start")
                })
            },
            required = listOf("task_id"),
        )
    },
    execute = { input ->
        val taskId = input.jsonPrimitiveOrNull("task_id")?.contentOrNull
            ?: return@Tool listOf(UIMessagePart.Text(errorJson("task_id is required")))
        val store = GlobalContext.get().get<AnonymousTaskStore>()
        val task = runCatching { Uuid.parse(taskId) }.getOrNull()
            ?.let { store.get(it) }
            ?.takeIf { it.hostConversationId == conversationId }
            ?: return@Tool listOf(UIMessagePart.Text(errorJson("task not found")))
        listOf(UIMessagePart.Text(buildJsonObject {
            put("task_id", task.id.toString())
            put("title", task.title)
            put("status", task.status.name.lowercase())
            put("result", task.result.orEmpty())
            put("error", task.error.orEmpty())
        }.toString()))
    }
)

private fun buildAnonymousArchiveTool(conversationId: Uuid): Tool = Tool(
    name = "anonymous_archive",
    description = "Archive one anonymous task. History is kept; it just disappears from the active list.",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("task_id", buildJsonObject {
                    put("type", "string")
                    put("description", "Task id to archive")
                })
            },
            required = listOf("task_id"),
        )
    },
    execute = { input ->
        val taskId = input.jsonPrimitiveOrNull("task_id")?.contentOrNull
            ?: return@Tool listOf(UIMessagePart.Text(errorJson("task_id is required")))
        val store = GlobalContext.get().get<AnonymousTaskStore>()
        val task = runCatching { Uuid.parse(taskId) }.getOrNull()
            ?.let { store.get(it) }
            ?.takeIf { it.hostConversationId == conversationId }
            ?: return@Tool listOf(UIMessagePart.Text(errorJson("task not found")))
        store.update(task.id) { it.copy(status = TaskStatus.ARCHIVED) }
        runCatching {
            val repo = GlobalContext.get().get<ConversationRepository>()
            repo.getConversationById(task.childConversationId)?.let { child ->
                repo.updateConversation(child.copy(archived = true))
            }
        }
        listOf(UIMessagePart.Text(buildJsonObject {
            put("status", "archived")
            put("task_id", task.id.toString())
        }.toString()))
    }
)

private fun errorJson(message: String): String = buildJsonObject { put("error", message) }.toString()

private fun kotlinx.serialization.json.JsonElement.jsonPrimitiveOrNull(key: String) =
    (this as? kotlinx.serialization.json.JsonObject)?.get(key)?.let { it as? kotlinx.serialization.json.JsonPrimitive }

private fun kotlinx.serialization.json.JsonElement.optionalUuid(key: String): Uuid? {
    val value = jsonPrimitiveOrNull(key)?.contentOrNull ?: return null
    return runCatching { Uuid.parse(value) }
        .getOrElse { throw IllegalArgumentException("invalid $key") }
}
