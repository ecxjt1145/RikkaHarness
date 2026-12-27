package me.rerere.rikkahub.data.anonymous

import me.rerere.ai.core.ReasoningLevel
import me.rerere.ai.provider.Model
import me.rerere.rikkahub.data.ai.mcp.McpExposure
import me.rerere.rikkahub.data.ai.tools.local.LocalToolOption
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.findModelById
import me.rerere.rikkahub.data.model.Conversation
import kotlin.uuid.Uuid

class AnonymousConfigException(message: String) : IllegalArgumentException(message)

/** AI 创建子代理时可以提交的预设选择；空 = 使用用户默认值。 */
data class AnonymousPresetSelection(
    val modelPresetId: Uuid? = null,
    val toolPresetId: Uuid? = null,
    val promptPresetId: Uuid? = null,
) {
    val hasAny: Boolean
        get() = modelPresetId != null || toolPresetId != null || promptPresetId != null
}

/** 解析后、创建子会话前固定的执行配置。 */
data class AnonymousResolvedConfig(
    val modelId: Uuid,
    val modelDisplayName: String,
    val localTools: List<LocalToolOption>,
    val mcpServers: Set<Uuid>,
    val mcpToolExposure: Map<String, McpExposure>,
    val skills: Set<String>,
    val systemPrompt: String,
    val temperature: Float?,
    val topP: Float?,
    val streamOutput: Boolean?,
    val contextMessageLimit: Int?,
    val reasoningLevel: ReasoningLevel,
    val enableWebSearch: Boolean,
    val modelPresetId: Uuid?,
    val toolPresetId: Uuid?,
    val promptPresetId: Uuid?,
    val summary: String,
)

/**
 * 唯一配置解析入口：AI 创建和 UI 创建都从这里生成子会话快照。
 *
 * 先解析用户默认值，再验证并叠加本次选中的预设；配置缺失或引用失效时直接抛错，
 * 不做静默回退。AI 未指定某个类别时使用该类别的用户默认值。
 */
fun resolveAnonymousConfig(
    settings: Settings,
    host: Conversation,
    selection: AnonymousPresetSelection = AnonymousPresetSelection(),
): AnonymousResolvedConfig {
    val assistant = settings.assistants.firstOrNull { it.id == host.assistantId }
        ?: throw AnonymousConfigException("host owning assistant not found")
    val config = settings.anonymousHostConfigFor(host.id)
        ?: AnonymousHostConfig.fromAssistant(
            hostConversationId = host.id,
            assistant = assistant,
            fallbackModelId = settings.chatModelId,
            skillCategories = settings.skillCategories,
        )

    if (selection.hasAny && !config.aiCustomizationEnabled) {
        throw AnonymousConfigException(
            "AI custom configuration is disabled for this host; remove preset selections or enable it first"
        )
    }

    val modelPreset = selection.modelPresetId?.let { id ->
        config.modelPresets.firstOrNull { it.id == id }
            ?: throw AnonymousConfigException("model preset not found: $id")
    }?.also { preset ->
        if (!preset.enabled) throw AnonymousConfigException("model preset is disabled: ${preset.name}")
        if (preset.modelId == null) throw AnonymousConfigException("model preset has no model: ${preset.name}")
    }
    val toolPreset = selection.toolPresetId?.let { id ->
        config.toolPresets.firstOrNull { it.id == id }
            ?: throw AnonymousConfigException("tool preset not found: $id")
    }?.also { preset ->
        if (!preset.enabled) throw AnonymousConfigException("tool preset is disabled: ${preset.name}")
    }
    val promptPreset = selection.promptPresetId?.let { id ->
        config.promptPresets.firstOrNull { it.id == id }
            ?: throw AnonymousConfigException("prompt preset not found: $id")
    }?.also { preset ->
        if (!preset.enabled) throw AnonymousConfigException("prompt preset is disabled: ${preset.name}")
    }

    val modelId = modelPreset?.modelId ?: config.defaultModelId
        ?: assistant.chatModelId
        ?: settings.chatModelId
        ?: throw AnonymousConfigException("no model configured for anonymous subagent")
    val model = settings.findModelById(modelId)
        ?: throw AnonymousConfigException("resolved model is unavailable: $modelId")

    val availableMcpServerIds = settings.mcpServers.mapTo(HashSet()) { it.id }
    val localTools = toolPreset?.localTools ?: config.defaultLocalTools
    val mcpServers = toolPreset?.mcpServers
        ?: config.defaultMcpServers.filterTo(LinkedHashSet()) { it in availableMcpServerIds }
    if (toolPreset != null) {
        val missingMcpServers = toolPreset.mcpServers.filterNot { it in availableMcpServerIds }
        if (missingMcpServers.isNotEmpty()) {
            throw AnonymousConfigException("MCP server unavailable: ${missingMcpServers.joinToString()}")
        }
    }
    val mcpToolExposure = toolPreset?.mcpToolExposure ?: config.defaultMcpToolExposure
    val skills = toolPreset?.skills ?: config.defaultSkills

    val systemPrompt = promptPreset?.systemPrompt ?: config.defaultSystemPrompt
    val temperature = modelPreset?.temperature ?: config.defaultTemperature
    val topP = modelPreset?.topP ?: config.defaultTopP
    val streamOutput = modelPreset?.streamOutput ?: config.defaultStreamOutput
    val contextLimit = modelPreset?.contextMessageLimit ?: config.defaultContextLimit
    val reasoningLevel = modelPreset?.reasoningLevel ?: config.defaultReasoningLevel
    val enableWebSearch = modelPreset?.enableWebSearch ?: config.defaultEnableWebSearch

    val summary = buildString {
        append("model=")
        append(model.displayName)
        if (modelPreset != null) append(" [preset ${modelPreset.name}]")
        append("; tools=")
        append(localTools.joinToString(",") { it::class.simpleName ?: it.toString() }.ifBlank { "none" })
        append("; mcp=")
        append(settings.mcpServers.filter { it.id in mcpServers }
            .joinToString(",") { it.commonOptions.name.ifBlank { it.id.toString() } }
            .ifBlank { "none" })
        append("; skills=")
        append(skills.joinToString(",").ifBlank { "none" })
        append("; prompt=")
        append(systemPrompt.take(120).ifBlank { "empty" })
    }

    return AnonymousResolvedConfig(
        modelId = modelId,
        modelDisplayName = model.displayName,
        localTools = localTools,
        mcpServers = mcpServers,
        mcpToolExposure = mcpToolExposure.filterKeys { key ->
            key.substringBefore('/') in mcpServers.map { it.toString() }
        },
        skills = skills,
        systemPrompt = systemPrompt,
        temperature = temperature,
        topP = topP,
        streamOutput = streamOutput,
        contextMessageLimit = contextLimit,
        reasoningLevel = reasoningLevel,
        enableWebSearch = enableWebSearch,
        modelPresetId = modelPreset?.id,
        toolPresetId = toolPreset?.id,
        promptPresetId = promptPreset?.id,
        summary = summary,
    )
}

fun AnonymousModelPreset.capabilitySummary(settings: Settings): String = buildString {
    append(settings.findModelById(modelId)?.displayName ?: "model unavailable")
    if (temperature != null) append(" · temp=$temperature")
    if (topP != null) append(" · topP=$topP")
    if (contextMessageLimit != null) append(" · ctx=$contextMessageLimit")
}

fun AnonymousToolPreset.capabilitySummary(settings: Settings): String = buildString {
    append("local=")
    append(localTools.joinToString(",") { it::class.simpleName ?: it.toString() }.ifBlank { "none" })
    append("; mcp=")
    append(settings.mcpServers.filter { it.id in mcpServers }
        .joinToString(",") { it.commonOptions.name.ifBlank { it.id.toString() } }
        .ifBlank { "none" })
    append("; skills=")
    append(skills.joinToString(",").ifBlank { "none" })
}

fun AnonymousPromptPreset.capabilitySummary(): String =
    systemPrompt.replace('\n', ' ').trim().take(100).ifBlank { "empty prompt" }

fun AnonymousResolvedConfig.summaryForTool(): String = summary
