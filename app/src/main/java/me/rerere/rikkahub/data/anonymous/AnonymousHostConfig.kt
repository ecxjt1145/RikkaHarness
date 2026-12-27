package me.rerere.rikkahub.data.anonymous

import kotlinx.serialization.Serializable
import me.rerere.ai.core.ReasoningLevel
import me.rerere.rikkahub.data.ai.mcp.McpExposure
import me.rerere.rikkahub.data.ai.tools.local.LocalToolOption
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.skills.SkillCategory
import me.rerere.rikkahub.data.skills.effectiveExposedSkillNames
import kotlin.uuid.Uuid

/**
 * 宿主会话级匿名子代理初始化配置。
 *
 * 这份配置只在用户保存后生效，不从宿主会话快照或聊天页临时调整里取值；
 * 默认值首次从宿主所属助手复制，之后由用户独立维护。
 */
@Serializable
data class AnonymousHostConfig(
    val hostConversationId: Uuid,
    val aiCustomizationEnabled: Boolean = false,
    val defaultModelId: Uuid? = null,
    val defaultLocalTools: List<LocalToolOption> = emptyList(),
    val defaultMcpServers: Set<Uuid> = emptySet(),
    val defaultMcpToolExposure: Map<String, McpExposure> = emptyMap(),
    val defaultSkills: Set<String> = emptySet(),
    val defaultSystemPrompt: String = "",
    val defaultTemperature: Float? = null,
    val defaultTopP: Float? = null,
    val defaultStreamOutput: Boolean? = null,
    val defaultContextLimit: Int? = null,
    val defaultReasoningLevel: ReasoningLevel = ReasoningLevel.AUTO,
    val defaultEnableWebSearch: Boolean = false,
    val modelPresets: List<AnonymousModelPreset> = emptyList(),
    val toolPresets: List<AnonymousToolPreset> = emptyList(),
    val promptPresets: List<AnonymousPromptPreset> = emptyList(),
    val updatedAt: Long = System.currentTimeMillis(),
)

@Serializable
data class AnonymousModelPreset(
    val id: Uuid = Uuid.random(),
    val name: String = "",
    val description: String = "",
    val enabled: Boolean = true,
    val modelId: Uuid? = null,
    val temperature: Float? = null,
    val topP: Float? = null,
    val streamOutput: Boolean? = null,
    val contextMessageLimit: Int? = null,
    val reasoningLevel: ReasoningLevel = ReasoningLevel.AUTO,
    val enableWebSearch: Boolean? = null,
)

@Serializable
data class AnonymousToolPreset(
    val id: Uuid = Uuid.random(),
    val name: String = "",
    val description: String = "",
    val enabled: Boolean = true,
    val localTools: List<LocalToolOption> = emptyList(),
    val mcpServers: Set<Uuid> = emptySet(),
    val mcpToolExposure: Map<String, McpExposure> = emptyMap(),
    val skills: Set<String> = emptySet(),
)

@Serializable
data class AnonymousPromptPreset(
    val id: Uuid = Uuid.random(),
    val name: String = "",
    val description: String = "",
    val enabled: Boolean = true,
    val systemPrompt: String = "",
)

/** 从宿主所属助手初始化默认值；只使用助手自身设置，不读取宿主会话快照。 */
fun AnonymousHostConfig.Companion.fromAssistant(
    hostConversationId: Uuid,
    assistant: Assistant,
    fallbackModelId: Uuid? = null,
    skillCategories: List<SkillCategory> = emptyList(),
): AnonymousHostConfig = AnonymousHostConfig(
    hostConversationId = hostConversationId,
    defaultModelId = assistant.chatModelId ?: fallbackModelId,
    defaultLocalTools = assistant.localTools,
    defaultMcpServers = assistant.mcpServers,
    defaultMcpToolExposure = assistant.mcpToolExposure,
    defaultSkills = assistant.effectiveExposedSkillNames(skillCategories),
    defaultSystemPrompt = assistant.systemPrompt,
    defaultTemperature = assistant.temperature,
    defaultTopP = assistant.topP,
    defaultStreamOutput = assistant.streamOutput,
    defaultContextLimit = assistant.contextMessageLimit,
    defaultReasoningLevel = assistant.reasoningLevel,
    defaultEnableWebSearch = assistant.enableWebSearch,
)

/** 只刷新默认值，保留用户已有的 AI 授权开关和预设目录。 */
fun AnonymousHostConfig.withDefaultsFromAssistant(
    assistant: Assistant,
    fallbackModelId: Uuid? = null,
    skillCategories: List<SkillCategory> = emptyList(),
): AnonymousHostConfig = copy(
    defaultModelId = assistant.chatModelId ?: fallbackModelId,
    defaultLocalTools = assistant.localTools,
    defaultMcpServers = assistant.mcpServers,
    defaultMcpToolExposure = assistant.mcpToolExposure,
    defaultSkills = assistant.effectiveExposedSkillNames(skillCategories),
    defaultSystemPrompt = assistant.systemPrompt,
    defaultTemperature = assistant.temperature,
    defaultTopP = assistant.topP,
    defaultStreamOutput = assistant.streamOutput,
    defaultContextLimit = assistant.contextMessageLimit,
    defaultReasoningLevel = assistant.reasoningLevel,
    defaultEnableWebSearch = assistant.enableWebSearch,
    updatedAt = System.currentTimeMillis(),
)

fun Settings.anonymousHostConfigFor(hostConversationId: Uuid): AnonymousHostConfig? =
    anonymousHostConfigs.firstOrNull { it.hostConversationId == hostConversationId }

/** 明确回退：没有宿主配置时从宿主所属助手生成，而不是使用全局当前助手。 */
fun Settings.anonymousHostConfigOrFallback(host: Conversation): AnonymousHostConfig? {
    anonymousHostConfigFor(host.id)?.let { return it }
    val hostAssistant = assistants.firstOrNull { it.id == host.assistantId } ?: return null
    return AnonymousHostConfig.fromAssistant(
        hostConversationId = host.id,
        assistant = hostAssistant,
        fallbackModelId = chatModelId,
        skillCategories = skillCategories,
    )
}
