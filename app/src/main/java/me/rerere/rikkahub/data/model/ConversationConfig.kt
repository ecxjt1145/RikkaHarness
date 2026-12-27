package me.rerere.rikkahub.data.model

import kotlinx.serialization.Serializable
import me.rerere.ai.core.ReasoningLevel
import me.rerere.ai.provider.BuiltInTools
import me.rerere.ai.provider.Model
import me.rerere.rikkahub.data.ai.mcp.McpExposure
import me.rerere.rikkahub.data.ai.tools.local.LocalToolOption
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionAutoUnmount
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionChangeEvent
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionMountState
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.findModelById
import me.rerere.rikkahub.data.datastore.getAssistantById
import me.rerere.rikkahub.data.datastore.getCurrentAssistant
import kotlin.uuid.Uuid

/**
 * 会话开始后固定在会话上的配置。
 *
 * 新会话没有这份配置，聊天页里的切换直接改助手；会话落库时从助手拍一份快照，
 * 之后的切换只影响当前会话，别处的改动不会打乱它的上下文和缓存。
 * 模式注入和 Lorebook 同样随会话固定，沿用 [Conversation.modeInjectionIds] 与 [Conversation.lorebookIds]。
 */
@Serializable
data class ConversationConfig(
    val chatModelId: Uuid? = null,
    val reasoningLevel: ReasoningLevel = ReasoningLevel.AUTO,
    val enableWebSearch: Boolean = false,
    val builtInSearch: Boolean = false, // 模型内置搜索，覆盖模型自身的开关
    val mcpServers: Set<Uuid> = emptySet(),
    val hiddenMcpServers: Set<Uuid> = emptySet(),
    val mcpToolExposure: Map<String, McpExposure> = emptyMap(),
    val workspaceId: Uuid? = null,
    val enabledSkills: Set<String> = emptySet(),
    val hiddenSkills: Set<String> = emptySet(),
    val disabledSkills: Set<String> = emptySet(),
    /** 技能大类（分类）的总闸：被关掉的分类 id（字符串）；跟着技能三态一起随会话快照。 */
    val disabledSkillCategories: Set<String> = emptySet(),
    /** use_skill 工具的三态；跟着本地工具一起随会话快照。 */
    val skillToolExposure: McpExposure = McpExposure.EXPOSED,
    val localTools: List<LocalToolOption> = listOf(LocalToolOption.TimeInfo),
    val hiddenLocalTools: List<LocalToolOption> = emptyList(),
    // 扩散模式中已挂载的隐藏工具/技能名。只属于当前会话，不改变助手的暴露状态。
    val mountedDiffusionTools: Set<String> = emptySet(),
    // 当前会话选择的扩散生命周期预设；null = 手动模式
    @Deprecated("Use diffusionPresetIds; retained for deserializing older data.")
    val diffusionPresetId: Uuid? = null,
    // 多预设选择；列表顺序即优先级
    val diffusionPresetIds: List<Uuid> = emptyList(),
    // 会话级扩散挂载元数据；按稳定 ref 记录，不按显示名猜测
    val diffusionMountStates: List<DiffusionMountState> = emptyList(),
    val diffusionLastAutoUnmount: DiffusionAutoUnmount? = null,
    /** 最近 20 条扩散挂载/解挂事件，供 diffusion_mode 的报告展示 */
    val diffusionChangeLog: List<DiffusionChangeEvent> = emptyList(),
    // 用户发起的真实轮数；notice/subagent/压缩步骤不增加
    val diffusionUserTurnCount: Long = 0,
    /** 会话第一次请求时的工具清单快照；之后的变化都由工具变化通知记录 */
    val initialToolSnapshot: List<String> = emptyList(),
    /**
     * 会话级匿名子代理开关。默认关闭：只有用户从会话池成员卡片的菜单
     * 手动打开后，宿主 AI 才会看到 anonymous_* 工具。
     *
     * 已由 [anonymousSubagentExposure] 取代，仅用于读旧数据。
     */
    val anonymousSubagentEnabled: Boolean = false,
    /**
     * 会话级子代理的三态。和本地工具同一套语义：
     *
     * - DISABLED 不注册任何 anonymous_* 工具
     * - HIDDEN   不直接注册，但作为扩散目录里的一条「subagent」可被挂载
     * - EXPOSED  五个 anonymous_* 工具直接进工具列表
     *
     * 五个工具始终作为一个整体出现：它们互相依赖（start 拿 task_id，result 读结果），
     * 拆开单独挂载没有意义。
     */
    val anonymousSubagentExposure: McpExposure = McpExposure.DISABLED,
    // 匿名子会话本地覆盖；null = 继承宿主所属助手
    val systemPromptOverride: String? = null,
    val temperatureOverride: Float? = null,
    val topPOverride: Float? = null,
    val streamOutputOverride: Boolean? = null,
    val contextMessageLimitOverride: Int? = null,
    val customModeEnabled: Boolean = false,
)

/** Id order is priority order. Falls back to the legacy single-id field. */
fun ConversationConfig.effectiveDiffusionPresetIds(): List<Uuid> =
    diffusionPresetIds.ifEmpty { listOfNotNull(diffusionPresetId) }

// 内置搜索是模型的开关，不在助手上，由调用方另行填入
fun Assistant.toConversationConfig() = ConversationConfig(
    chatModelId = chatModelId,
    reasoningLevel = reasoningLevel,
    enableWebSearch = enableWebSearch,
    mcpServers = mcpServers,
    hiddenMcpServers = hiddenMcpServers,
    mcpToolExposure = mcpToolExposure,
    workspaceId = workspaceId,
    enabledSkills = enabledSkills,
    hiddenSkills = hiddenSkills,
    disabledSkills = disabledSkills,
    disabledSkillCategories = disabledSkillCategories,
    skillToolExposure = skillToolExposure,
    localTools = localTools,
    hiddenLocalTools = hiddenLocalTools,
)

private fun Assistant.withConversationConfig(config: ConversationConfig) = copy(
    chatModelId = config.chatModelId,
    reasoningLevel = config.reasoningLevel,
    enableWebSearch = config.enableWebSearch,
    // 旧快照里的服务器级「隐藏」(hiddenMcpServers) 按打开处理：服务器只剩开关，三态都在工具上
    mcpServers = config.mcpServers + config.hiddenMcpServers,
    hiddenMcpServers = emptySet(),
    mcpToolExposure = config.mcpToolExposure,
    workspaceId = config.workspaceId,
    enabledSkills = config.enabledSkills,
    hiddenSkills = config.hiddenSkills,
    disabledSkills = config.disabledSkills,
    disabledSkillCategories = config.disabledSkillCategories,
    skillToolExposure = config.skillToolExposure,
    localTools = config.localTools.withoutLegacyLocalTools(),
    hiddenLocalTools = config.hiddenLocalTools.withoutLegacyLocalTools(),
)

/** 会话视角下的助手：会话开始后，会话持有的字段覆盖助手自身的值。 */
fun Assistant.withConversation(conversation: Conversation): Assistant {
    val config = conversation.config ?: return this
    return withConversationConfig(config).copy(
        modeInjectionIds = conversation.modeInjectionIds,
        lorebookIds = conversation.lorebookIds,
    )
}

/** 聊天页改动助手后留在会话上的部分，[updated] 是会话视角下改动后的助手。 */
fun Conversation.withAssistantUpdate(updated: Assistant, settings: Settings): Conversation {
    val previous = settings.getAssistantOf(this)
    val config = config
    val conversation = if (config == null) {
        this
    } else {
        copy(
            config = updated.toConversationConfig().copy(
                builtInSearch = if (updated.chatModelId == config.chatModelId) {
                    config.builtInSearch
                } else {
                    // 内置搜索是模型自身的能力，换模型后跟随新模型的开关
                    settings.findModelById(updated.chatModelId)?.tools?.contains(BuiltInTools.Search) == true
                },
                mountedDiffusionTools = config.mountedDiffusionTools,
                diffusionPresetId = config.diffusionPresetId,
                diffusionPresetIds = config.diffusionPresetIds,
                diffusionMountStates = config.diffusionMountStates,
                diffusionLastAutoUnmount = config.diffusionLastAutoUnmount,
                diffusionUserTurnCount = config.diffusionUserTurnCount,
                anonymousSubagentEnabled = config.anonymousSubagentEnabled,
                // 这两个是会话本地的历史记录，重建配置时必须原样带回来，
                // 否则改一次助手设置（比如 MCP 暴露）就把工具基线冲成空，通知再也发不出来
                initialToolSnapshot = config.initialToolSnapshot,
                diffusionChangeLog = config.diffusionChangeLog,
                systemPromptOverride = config.systemPromptOverride,
                temperatureOverride = config.temperatureOverride,
                topPOverride = config.topPOverride,
                streamOutputOverride = config.streamOutputOverride,
                contextMessageLimitOverride = config.contextMessageLimitOverride,
                customModeEnabled = config.customModeEnabled,
            ),
            modeInjectionIds = updated.modeInjectionIds,
            lorebookIds = updated.lorebookIds,
        )
    }
    // 工作目录属于原来的工作区，换工作区后失效
    return if (updated.workspaceId != previous.workspaceId) conversation.copy(workspaceCwd = null) else conversation
}

/** 聊天页改动助手后写回助手设置的部分：会话持有的字段保持 [stored] 的原值。 */
fun Assistant.withoutConversationFields(conversation: Conversation, stored: Assistant): Assistant =
    if (conversation.config == null) {
        this
    } else {
        withConversationConfig(stored.toConversationConfig()).copy(
            modeInjectionIds = stored.modeInjectionIds,
            lorebookIds = stored.lorebookIds,
        )
    }

/** 会话所属助手自身的设置，不含会话上固定的配置；助手被删除后退回当前助手。 */
fun Settings.getStoredAssistantOf(conversation: Conversation): Assistant =
    getAssistantById(conversation.assistantId) ?: getCurrentAssistant()

/** 子会话视角的助手：基线取宿主所属助手，再叠加本地覆盖 */
fun Settings.getAssistantOfAnonymous(child: Conversation, host: Conversation): Assistant {
    val base = getStoredAssistantOf(host)
    val cfg = child.config ?: return base
    if (!cfg.customModeEnabled) return base
    return base.copy(
        systemPrompt = cfg.systemPromptOverride ?: base.systemPrompt,
        temperature = cfg.temperatureOverride ?: base.temperature,
        topP = cfg.topPOverride ?: base.topP,
        streamOutput = cfg.streamOutputOverride ?: base.streamOutput,
        contextMessageLimit = cfg.contextMessageLimitOverride ?: base.contextMessageLimit,
    )
}

/** 会话所属的助手（会话视角）。 */
fun Settings.getAssistantOf(conversation: Conversation): Assistant {
    val assistant = getStoredAssistantOf(conversation).withConversation(conversation)
    if (conversation.config == null) return assistant
    // 助手自身的失效引用在读取设置时已清理，会话上固定的这份在这里滤掉
    val filtered = assistant.copy(
        mcpServers = assistant.mcpServers.filterTo(mutableSetOf()) { id -> mcpServers.any { it.id == id } },
        modeInjectionIds = assistant.modeInjectionIds
            .filterTo(mutableSetOf()) { id -> modeInjections.any { it.id == id } },
        lorebookIds = assistant.lorebookIds.filterTo(mutableSetOf()) { id -> lorebooks.any { it.id == id } },
    )
    val config = conversation.config
    if (!conversation.isAnonymous || !config.customModeEnabled) return filtered
    // 匿名子会话的自定义模式：仅覆盖这里列出的生成参数，其余仍继承宿主所属助手。
    return filtered.copy(
        systemPrompt = config.systemPromptOverride ?: filtered.systemPrompt,
        temperature = config.temperatureOverride ?: filtered.temperature,
        topP = config.topPOverride ?: filtered.topP,
        streamOutput = config.streamOutputOverride ?: filtered.streamOutput,
        contextMessageLimit = config.contextMessageLimitOverride ?: filtered.contextMessageLimit,
    )
}

/** 会话使用的聊天模型；会话开始后内置搜索以会话上固定的开关为准。 */
fun Settings.getChatModelOf(conversation: Conversation): Model? {
    val assistantModel = findModelById(getStoredAssistantOf(conversation).chatModelId ?: chatModelId)
    val config = conversation.config ?: return assistantModel
    // 固定的模型被删除后退回助手当前的模型，内置搜索也跟随该模型自身的开关
    val model = findModelById(config.chatModelId) ?: return assistantModel
    return model.copy(
        tools = if (config.builtInSearch) model.tools + BuiltInTools.Search else model.tools - BuiltInTools.Search
    )
}

/**
 * 把助手当前的配置固定到会话上。已经固定过的会话原样返回，
 * 只有固定的模型被删除时才改为固定助手当前的模型，之后不再跟着助手变。
 */
fun Conversation.bindConfig(settings: Settings): Conversation {
    val model = settings.getChatModelOf(this)
    val builtInSearch = model != null && BuiltInTools.Search in model.tools
    val config = config
    if (config != null) {
        if (model == null || model.id == config.chatModelId) return this
        return copy(config = config.copy(chatModelId = model.id, builtInSearch = builtInSearch))
    }
    val assistant = settings.getAssistantOf(this)
    return copy(
        config = assistant.toConversationConfig().copy(chatModelId = model?.id, builtInSearch = builtInSearch),
        // 旧版本允许会话单独绑定注入，这类会话保留自己的绑定
        modeInjectionIds = modeInjectionIds.ifEmpty { assistant.modeInjectionIds },
        lorebookIds = lorebookIds.ifEmpty { assistant.lorebookIds },
    )
}

/**
 * 子代理当前生效的三态。
 *
 * 新字段优先；新字段是 DISABLED 而旧布尔字段为 true 时按 EXPOSED 处理，
 * 这样升级前打开过子代理的会话不会突然失效。
 */
val ConversationConfig.subagentExposure: McpExposure
    get() = when {
        anonymousSubagentExposure != McpExposure.DISABLED -> anonymousSubagentExposure
        anonymousSubagentEnabled -> McpExposure.EXPOSED
        else -> McpExposure.DISABLED
    }
