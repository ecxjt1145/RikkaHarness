package me.rerere.rikkahub.data.ai.tools

import android.content.Context
import android.util.Log
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.core.Tool
import me.rerere.ai.provider.BuiltInTools
import me.rerere.ai.provider.Model
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.mcp.McpBoundTool
import me.rerere.rikkahub.data.ai.mcp.McpExposure
import me.rerere.rikkahub.data.ai.mcp.McpManager
import me.rerere.rikkahub.data.ai.tools.local.buildAnonymousTools
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionEntryRef
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionLifecycleEngine
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionLifecyclePreset
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionMountState
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionRuntimeSnapshot
import me.rerere.rikkahub.data.ai.tools.diffusion.CatalogPlacement
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionGuideStyle
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionSearchFallback
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionToolCategory
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionAutoUnmount
import me.rerere.rikkahub.data.ai.tools.diffusion.DIFFUSION_CHANGE_LOG_LIMIT
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionChangeActor
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionChangeEvent
import me.rerere.rikkahub.data.ai.tools.diffusion.catalogDropEvents
import me.rerere.rikkahub.data.ai.tools.diffusion.mountEvents
import me.rerere.rikkahub.data.ai.tools.diffusion.unmountEvents
import me.rerere.rikkahub.data.ai.tools.diffusion.stableRef
import me.rerere.rikkahub.data.ai.tools.local.LocalToolOption
import me.rerere.rikkahub.data.ai.tools.local.LocalTools
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.files.FileFolders
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.SkillExposure
import me.rerere.rikkahub.data.model.localToolExposure
import me.rerere.rikkahub.data.model.mcpToolExposureKey
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.data.repository.MemoryRepository
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.rikkahub.data.repository.memoryId
import me.rerere.rikkahub.data.skills.SkillManager
import me.rerere.rikkahub.data.skills.effectiveSkillExposure
import me.rerere.rikkahub.service.BackgroundShellManager
import me.rerere.workspace.WorkspaceShellStatus
import java.io.File
import kotlin.uuid.Uuid

private const val TAG = "ChatToolFactory"

/** 扩散目录里代表「子代理」的条目名。五个 anonymous_* 工具作为一个整体挂载。 */
const val SUBAGENT_ENTRY_NAME = "subagent"
private const val MAX_TOOL_OUTPUT_CHARS = 32 * 1024
private const val TOOL_OUTPUT_PREVIEW_CHARS = 4 * 1024

// 搜索结果的体积由用户设置的结果数决定，且结果列表 UI 与引用跳转都依赖完整的 JSON 结构，不参与截断
private val TOOLS_WITHOUT_OUTPUT_TRUNCATION = setOf("search_web")

internal fun shouldUseExternalWebSearch(assistant: Assistant, model: Model): Boolean {
    return assistant.enableWebSearch && BuiltInTools.Search !in model.tools
}

class InvalidMcpServerNamesException(val names: List<String>) :
    IllegalStateException("Invalid MCP server names: ${names.joinToString(", ")}")

/**
 * 一次生成的工具会话。
 *
 * [tools] 不是固定列表：挂载/解挂隐藏工具会清掉缓存，下一次 AgentLoop 请求模型前重新构建，
 * 因此同一轮助手消息的后续步骤就能看到新工具，不需要等用户发下一条消息。
 */
class ChatToolFactory(
    private val context: Context,
    private val memoryRepository: MemoryRepository,
    private val conversationRepository: ConversationRepository,
    private val localTools: LocalTools,
    private val mcpManager: McpManager,
    private val skillManager: SkillManager,
    private val workspaceRepository: WorkspaceRepository,
    private val backgroundShellManager: BackgroundShellManager,
) {
    suspend fun createSession(
        settings: Settings,
        assistant: Assistant,
        model: Model,
        conversationId: Uuid,
        workspaceCwd: String? = null,
        initialMountedTools: Set<String> = emptySet(),
        diffusionPresets: List<DiffusionLifecyclePreset> = emptyList(),
        initialDiffusionMountStates: List<DiffusionMountState> = emptyList(),
        initialDiffusionLastAutoUnmount: DiffusionAutoUnmount? = null,
        initialDiffusionChangeLog: List<DiffusionChangeEvent> = emptyList(),
        allowIdleExpiry: Boolean = true,
        diffusionUserTurnCount: Long = 0,
        isAnonymous: Boolean = false,
        subagentExposure: McpExposure = McpExposure.DISABLED,
        /** 当前会话的完整消息（含被压缩截断的部分），历史渗透工具每次调用时实时读取 */
        conversationMessages: () -> List<UIMessage> = { emptyList() },
        onMountedToolsChanged: suspend (Set<String>) -> Unit = {},
        onDiffusionStateChanged: suspend (DiffusionRuntimeSnapshot) -> Unit = {},
        onDiffusionChangeLogChanged: suspend (List<DiffusionChangeEvent>) -> Unit = {},
    ): ChatToolSession {
        val session = ChatToolSession(
            settings = settings,
            assistant = assistant,
            model = model,
            conversationId = conversationId,
            workspaceCwd = workspaceCwd,
            initialMounted = initialMountedTools,
            diffusionPresets = diffusionPresets,
            initialMountStates = initialDiffusionMountStates,
            initialLastAutoUnmount = initialDiffusionLastAutoUnmount,
            initialDiffusionChangeLog = initialDiffusionChangeLog,
            allowIdleExpiry = allowIdleExpiry,
            diffusionUserTurnCount = diffusionUserTurnCount,
            isAnonymous = isAnonymous,
            subagentExposure = subagentExposure,
            conversationMessages = conversationMessages,
            onMountedToolsChanged = onMountedToolsChanged,
            onDiffusionStateChanged = onDiffusionStateChanged,
            onDiffusionChangeLogChanged = onDiffusionChangeLogChanged,
        )
        session.initialize()
        return session
    }

    /**
     * 构建扩散目录的稳定条目。设置页/会话选择器和 ChatToolSession 共用，
     * 避免 UI 用显示名猜测 MCP 身份。
     */
    fun diffusionEntries(
        settings: Settings,
        assistant: Assistant,
        conversationId: Uuid,
        isAnonymous: Boolean,
        subagentExposure: McpExposure = McpExposure.DISABLED,
    ): List<DiffusionEntry> {
        val hiddenMcpTools = mcpManager.getHiddenTools(assistant)
        val hiddenLocalTools = assistant.hiddenLocalTools
            .filter { it != LocalToolOption.DiffusionMode }
            .flatMap { option ->
                localTools.getTools(
                    options = listOf(option),
                    includeDiffusion = false,
                    conversationId = conversationId,
                    isAnonymous = isAnonymous,
                    includeAnonymousTools = false,
                )
            }
            .associateBy { it.name }
        val allSkills = skillManager.listSkills()
        // 生效三态：技能显式设置优先，否则继承分类默认值（同 mcpToolExposureOf）
        val hiddenSkills = allSkills.filter {
            assistant.effectiveSkillExposure(it.name, settings.skillCategories) == SkillExposure.HIDDEN
        }
        return buildList {
            val summaries = settings.diffusionCatalogSummaries
            // 子代理处于「扩散」态时，作为一条整体条目出现
            if (subagentExposure == McpExposure.HIDDEN && !isAnonymous) {
                add(
                    DiffusionEntry(
                        name = SUBAGENT_ENTRY_NAME,
                        id = catalogEntryId("local", SUBAGENT_ENTRY_NAME),
                        description = "Start, list, read and archive anonymous subagent tasks " +
                            "that run in their own child sessions.",
                        summary = summaries[catalogEntryId("local", SUBAGENT_ENTRY_NAME)].orEmpty(),
                        kind = "local",
                        ref = DiffusionEntryRef("local", SUBAGENT_ENTRY_NAME, SUBAGENT_ENTRY_NAME),
                    )
                )
            }
            hiddenMcpTools.forEach { binding ->
                // 摘要 key 与工具目录页同源，用户在那一页写的一行就是模型看到的这一行
                val entryId = catalogEntryId(
                    "mcp",
                    mcpToolExposureKey(binding.serverId, binding.tool.name),
                )
                add(
                    DiffusionEntry(
                        name = binding.exposedName,
                        id = entryId,
                        description = binding.tool.description.orEmpty(),
                        summary = summaries[entryId].orEmpty(),
                        kind = "mcp",
                        server = binding.serverName,
                        ref = binding.tool.stableRef(binding.serverId, binding.exposedName),
                    )
                )
            }
            assistant.hiddenLocalTools
                .filter { it != LocalToolOption.DiffusionMode }
                .forEach { option ->
                    val key = localToolKey(option)
                    val entryId = catalogEntryId("local", key)
                    hiddenLocalTools.values
                        .filter { it.name == key || it.name == option.toString() }
                        .forEach { tool ->
                            add(
                                DiffusionEntry(
                                    name = tool.name,
                                    id = entryId,
                                    description = tool.description,
                                    summary = summaries[entryId].orEmpty(),
                                    kind = "local",
                                    ref = DiffusionEntryRef("local", tool.name, tool.name),
                                )
                            )
                        }
                }
            // 历史渗透处于「扩散」态：目录里一条本地工具条目，摘要是工具管理里写的那条
            if (assistant.localToolExposure(LocalToolOption.HistorySearch) == McpExposure.HIDDEN) {
                val entryId = catalogEntryId("local", localToolKey(LocalToolOption.HistorySearch))
                add(
                    DiffusionEntry(
                        name = HISTORY_SEARCH_TOOL_NAME,
                        id = entryId,
                        description = HISTORY_SEARCH_TOOL_DESCRIPTION,
                        summary = summaries[entryId].orEmpty(),
                        kind = "local",
                        ref = DiffusionEntryRef("local", HISTORY_SEARCH_TOOL_NAME, HISTORY_SEARCH_TOOL_NAME),
                    )
                )
            }
            // use_skill 处于「扩散」态：作为目录里的一条本地工具条目，挂载后才注册
            if (assistant.skillToolExposure == McpExposure.HIDDEN &&
                allSkills.any { assistant.effectiveSkillExposure(it.name, settings.skillCategories) != SkillExposure.DISABLED }
            ) {
                val entryId = catalogEntryId("local", USE_SKILL_TOOL_NAME)
                add(
                    DiffusionEntry(
                        name = USE_SKILL_TOOL_NAME,
                        id = entryId,
                        description = "Load and apply a skill to get specialized instructions or " +
                            "capabilities. Call this tool when the user's request matches one " +
                            "of the available skills.",
                        summary = summaries[entryId].orEmpty(),
                        kind = "local",
                        ref = DiffusionEntryRef("local", USE_SKILL_TOOL_NAME, USE_SKILL_TOOL_NAME),
                    )
                )
            }
            hiddenSkills.forEach { skill ->
                val entryId = catalogEntryId("skill", skill.name)
                add(
                    DiffusionEntry(
                        name = "skill:${skill.name}",
                        id = entryId,
                        description = skill.description,
                        summary = summaries[entryId].orEmpty(),
                        kind = "skill",
                        ref = DiffusionEntryRef("skill", skill.name, "skill:${skill.name}"),
                    )
                )
            }
        }
    }

    /**
     * 直接开放（EXPOSED）给 AI 的条目 ref：常规工具列表里就能看到的 MCP 工具、本地工具、技能。
     *
     * ref 的 kind/key 规则和 [diffusionEntries] 完全一致，供自定义分类判断「这个分类对这个
     * 助手还有没有意义」：成员只要在扩散目录（隐藏）或这里（直接开放），这个分类就算在扩散
     * 范围内；全部关闭的分类不应该再出现在给模型看的目录文字里。
     */
    fun exposedRefs(
        settings: Settings,
        assistant: Assistant,
        conversationId: Uuid,
        isAnonymous: Boolean,
    ): List<DiffusionEntryRef> = buildList {
        mcpManager.getBoundTools(assistant)
            .filter { !it.hiddenFromAi }
            .forEach { binding -> add(binding.tool.stableRef(binding.serverId, binding.exposedName)) }
        assistant.localTools
            .filter { it != LocalToolOption.DiffusionMode }
            .flatMap { option ->
                localTools.getTools(
                    options = listOf(option),
                    includeDiffusion = false,
                    conversationId = conversationId,
                    isAnonymous = isAnonymous,
                    includeAnonymousTools = false,
                )
            }
            .forEach { tool -> add(DiffusionEntryRef("local", tool.name, tool.name)) }
        if (assistant.localToolExposure(LocalToolOption.HistorySearch) == McpExposure.EXPOSED) {
            add(DiffusionEntryRef("local", HISTORY_SEARCH_TOOL_NAME, HISTORY_SEARCH_TOOL_NAME))
        }
        if (assistant.skillToolExposure == McpExposure.EXPOSED) {
            // 含被分类默认值带成开放的技能
            skillManager.listSkills()
                .filter { assistant.effectiveSkillExposure(it.name, settings.skillCategories) == SkillExposure.EXPOSED }
                .forEach { skill -> add(DiffusionEntryRef("skill", skill.name, "skill:${skill.name}")) }
        }
    }

    inner class ChatToolSession internal constructor(
        private val settings: Settings,
        private val assistant: Assistant,
        private val model: Model,
        private val conversationId: Uuid,
        private val workspaceCwd: String?,
        initialMounted: Set<String>,
        private val diffusionPresets: List<DiffusionLifecyclePreset>,
        initialMountStates: List<DiffusionMountState>,
        initialLastAutoUnmount: DiffusionAutoUnmount?,
        initialDiffusionChangeLog: List<DiffusionChangeEvent>,
        private val allowIdleExpiry: Boolean,
        private val diffusionUserTurnCount: Long,
        private val isAnonymous: Boolean,
        private val subagentExposure: McpExposure,
        private val conversationMessages: () -> List<UIMessage>,
        private val onMountedToolsChanged: suspend (Set<String>) -> Unit,
        private val onDiffusionStateChanged: suspend (DiffusionRuntimeSnapshot) -> Unit,
        private val onDiffusionChangeLogChanged: suspend (List<DiffusionChangeEvent>) -> Unit,
    ) : DiffusionToolController {
        private val mounted = initialMounted.toMutableSet()
        private var mountStates = initialMountStates
        private var lastAutoUnmount: DiffusionAutoUnmount? = initialLastAutoUnmount
        private var lastAutoUnmounts: List<DiffusionAutoUnmount> = emptyList()
        // 挂载/解挂记录：构造时并入已落库的 USER 事件，之后每次变化都写回
        private val changeLog = initialDiffusionChangeLog.toMutableList()
        private val inFlightRefs = mutableSetOf<DiffusionEntryRef>()
        private var cachedTools: List<Tool>? = null
        private var lastLifecycleSnapshot: DiffusionRuntimeSnapshot? = null

        lateinit var initialTools: List<Tool>
            private set

        // 目录是本次会话的稳定快照，挂载只改变它是否进入正常工具列表。
        private val hiddenMcpTools: List<McpBoundTool> = mcpManager.getHiddenTools(assistant)
        private val hiddenLocalTools: Map<String, Tool> = assistant.hiddenLocalTools
            .filter { it != LocalToolOption.DiffusionMode }
            .flatMap { option ->
                localTools.getTools(
                    listOf(option),
                    includeDiffusion = false,
                    conversationId = conversationId,
                    isAnonymous = isAnonymous,
                    includeAnonymousTools = false,
                )
            }
            .associateBy { it.name }
        private val allSkills = skillManager.listSkills()
        private val hiddenSkills = allSkills.filter {
            assistant.effectiveSkillExposure(it.name, settings.skillCategories) == SkillExposure.HIDDEN
        }
        // 开放态的技能名（含被分类默认值带成开放的），直接进 use_skill 的可用列表
        private val exposedSkillSet: Set<String> = allSkills
            .filter { assistant.effectiveSkillExposure(it.name, settings.skillCategories) == SkillExposure.EXPOSED }
            .mapTo(LinkedHashSet()) { it.name }
        // 历史渗透：读当前会话被压缩截断的消息；会话状态实时取，压缩刚发生后就能搜到
        private val historySearch: Tool by lazy { createHistorySearchTool(conversationMessages) }

        suspend fun initialize() {
            // 会话恢复时清掉已经不在扩散目录里的旧挂载项，避免工具被关闭后
            // 仍然继续出现在一级工具列表里。这里只裁剪内存状态，不在创建
            // ChatTurnContext 的过程中反向写会话配置，避免发送首条消息时产生
            // 重入/持久化失败导致加载 UI 一闪而过。
            val available = entries().mapTo(LinkedHashSet()) { it.name }
            // 条目离开扩散目录后被动掉落：记一条 CATALOG 事件，模型才知道工具为什么没了
            val dropped = mounted.filterNot { it in available }
            mounted.retainAll(available)
            recordChanges(catalogDropEvents(dropped))
            reconcileLifecycle()
            initialTools = tools()
        }

        suspend fun tools(): List<Tool> {
            reconcileLifecycle()
            cachedTools?.let { return it }
            return buildTools(this).also { cachedTools = it }
        }

        // 目录在本次会话内是稳定快照，只算一次：listSkills() 会读磁盘，
        // 而系统提示里的常驻引导每一步都要问一次条目数。
        private val entriesSnapshot: List<DiffusionEntry> by lazy {
            this@ChatToolFactory.diffusionEntries(
                settings = settings,
                assistant = assistant,
                conversationId = conversationId,
                isAnonymous = isAnonymous,
                subagentExposure = subagentExposure,
            )
        }

        override fun entries(): List<DiffusionEntry> = entriesSnapshot

        private val exposedRefsSnapshot: List<DiffusionEntryRef> by lazy {
            this@ChatToolFactory.exposedRefs(
                settings = settings,
                assistant = assistant,
                conversationId = conversationId,
                isAnonymous = isAnonymous,
            )
        }

        override fun exposedRefs(): List<DiffusionEntryRef> = exposedRefsSnapshot

        override fun mountedNames(): Set<String> {
            val available = entries().mapTo(HashSet()) { it.name }
            return mounted.filterTo(LinkedHashSet()) { it in available }
        }

        override suspend fun mount(name: String): Boolean {
            val wasMounted = name in mounted
            val result = DiffusionLifecycleEngine.mount(
                presets = if (allowIdleExpiry) diffusionPresets else emptyList(),
                mountedNames = mounted.toSet(),
                mountStates = mountStates,
                entries = entries(),
                targetName = name,
                now = System.currentTimeMillis(),
                currentModelId = model.id,
                currentTurn = diffusionUserTurnCount,
            )
            if (!result.mounted) return false
            val changed = result.snapshot.mountedNames != mounted || result.snapshot.mountStates != mountStates
            mounted.clear()
            mounted.addAll(result.snapshot.mountedNames)
            mountStates = result.snapshot.mountStates
            if (result.autoUnmounted.isNotEmpty()) {
                lastAutoUnmount = result.autoUnmounted.last()
                lastAutoUnmounts = result.autoUnmounted
            }
            recordChanges(mountEvents(name = name, wasMounted = wasMounted, autoUnmounted = result.autoUnmounted))
            if (changed) {
                cachedTools = null
                onMountedToolsChanged(mounted.toSet())
                onDiffusionStateChanged(snapshot())
            }
            return true
        }

        override suspend fun unmount(name: String): Boolean {
            val next = DiffusionLifecycleEngine.unmount(
                mountedNames = mounted.toSet(),
                mountStates = mountStates,
                entries = entries(),
                targetName = name,
            )
            val changed = next.mountedNames != mounted
            if (changed) {
                mounted.clear()
                mounted.addAll(next.mountedNames)
                mountStates = next.mountStates
                cachedTools = null
                onMountedToolsChanged(mounted.toSet())
                onDiffusionStateChanged(snapshot())
                recordChanges(unmountEvents(name = name, changed = true))
            }
            return changed
        }

        override fun takeLastAutoUnmounts(): List<DiffusionAutoUnmount> {
            val result = lastAutoUnmounts
            lastAutoUnmounts = emptyList()
            return result
        }

        override fun lastAutoUnmountSummary(): String? = lastAutoUnmount?.let {
            "${it.name} · ${it.reason} · ${it.at}"
        }

        override fun lastAutoUnmountEntry(): DiffusionAutoUnmount? = lastAutoUnmount

        override fun recentDiffusionChanges(): List<DiffusionChangeEvent> = changeLog.toList()

        override fun searchFallback(): DiffusionSearchFallback = settings.diffusionSearchFallback

        override fun guideStyle(): DiffusionGuideStyle = settings.diffusionGuideStyle

        override fun catalogPlacement(): CatalogPlacement = settings.diffusionCatalogPlacement

        override fun toolCategories(): List<DiffusionToolCategory> =
            settings.diffusionToolCategories.filter { it.enabled && it.name.isNotBlank() }

        /** 追加事件、按上限裁剪，并写回会话配置。 */
        private suspend fun recordChanges(events: List<DiffusionChangeEvent>) {
            if (events.isEmpty()) return
            events.forEach { changeLog += it }
            while (changeLog.size > DIFFUSION_CHANGE_LOG_LIMIT) changeLog.removeAt(0)
            onDiffusionChangeLogChanged(changeLog.toList())
        }

        override fun scopeIncludes(name: String): Boolean {
            val entry = entries().firstOrNull { it.name == name } ?: return true
            val preset = DiffusionLifecycleEngine.mergePresets(
                if (allowIdleExpiry) diffusionPresets else emptyList()
            ) ?: return true
            return preset.scope.includes(entry.ref)
        }

        private fun snapshot(): DiffusionRuntimeSnapshot =
            DiffusionRuntimeSnapshot(mounted.toSet(), mountStates, lastAutoUnmount)

        private suspend fun reconcileLifecycle() {
            val entriesNow = entries()
            val protectedRefs = if (allowIdleExpiry) {
                inFlightRefs
            } else {
                entriesNow.filter { it.name in mounted }.mapTo(HashSet()) { it.ref }
            }
            val evaluation = DiffusionLifecycleEngine.evaluate(
                presets = if (allowIdleExpiry) diffusionPresets else emptyList(),
                mountedNames = mounted.toSet(),
                mountStates = mountStates,
                entries = entriesNow,
                now = System.currentTimeMillis(),
                currentModelId = model.id,
                inFlight = protectedRefs,
                currentTurn = diffusionUserTurnCount,
            )
            val changed = evaluation.snapshot.mountedNames != mounted ||
                evaluation.snapshot.mountStates != mountStates
            if (evaluation.removed.isNotEmpty()) {
                lastAutoUnmount = evaluation.removed.last()
                lastAutoUnmounts = evaluation.removed
                recordChanges(mountEvents(name = "", wasMounted = true, autoUnmounted = evaluation.removed))
            }
            if (!changed) return
            mounted.clear()
            mounted.addAll(evaluation.snapshot.mountedNames)
            mountStates = evaluation.snapshot.mountStates
            cachedTools = null
            onMountedToolsChanged(mounted.toSet())
            onDiffusionStateChanged(snapshot())
        }

        internal suspend fun markToolInvocationStarted(ref: DiffusionEntryRef) {
            inFlightRefs += ref
            mountStates = DiffusionLifecycleEngine.markInvocationStarted(
                mountStates = mountStates,
                ref = ref,
                now = System.currentTimeMillis(),
                currentTurn = diffusionUserTurnCount,
            )
            onDiffusionStateChanged(snapshot())
        }

        internal suspend fun markToolInvocationFinished(ref: DiffusionEntryRef) {
            inFlightRefs -= ref
            mountStates = DiffusionLifecycleEngine.markInvocationFinished(
                mountStates = mountStates,
                ref = ref,
                now = System.currentTimeMillis(),
            )
            onDiffusionStateChanged(snapshot())
        }

        internal fun mountedEntryRef(name: String): DiffusionEntryRef? =
            entries().firstOrNull { it.name == name }?.ref

        internal fun mountedSkillRef(name: String): DiffusionEntryRef? {
            val ref = DiffusionEntryRef("skill", name, "skill:$name")
            return if (mounted.any { it == "skill:$name" }) ref else null
        }

        internal fun mountedHiddenLocalTools(): List<Tool> = buildList {
            addAll(mounted.mapNotNull { hiddenLocalTools[it] })
            if (HISTORY_SEARCH_TOOL_NAME in mounted) add(historySearch)
            // 子代理是整体挂载的：挂上 subagent 就带来五个 anonymous_* 工具
            if (SUBAGENT_ENTRY_NAME in mounted) {
                addAll(buildAnonymousTools(conversationId))
            }
        }

        internal fun historySearchTool(): Tool = historySearch

        internal fun mountedSkillNames(): Set<String> =
            mounted.asSequence()
                .filter { it.startsWith("skill:") }
                .map { it.removePrefix("skill:") }
                .filter { name -> hiddenSkills.any { it.name == name } }
                .toSet()

        internal fun exposedSkillNames(): Set<String> = exposedSkillSet
        internal fun assistant(): Assistant = assistant
        internal fun isAnonymous(): Boolean = isAnonymous
        internal fun conversationId(): Uuid = conversationId
        internal fun model(): Model = model
        internal fun settings(): Settings = settings
        internal fun subagentExposureNow(): McpExposure = subagentExposure
        internal fun workspaceCwd(): String? = workspaceCwd
    }

    private suspend fun buildTools(session: ChatToolSession): List<Tool> {
        val assistant = session.assistant()
        val model = session.model()
        val settings = session.settings()
        val workspaceCwd = session.workspaceCwd()
        val mountedNames = session.mountedNames()
        val workspaceTools = createWorkspaceToolsIfReady(
            workspaceId = assistant.workspaceId?.toString(),
            cwd = workspaceCwd,
            conversationId = session.conversationId(),
        )

        val tools = buildList {
            if (assistant.enableMemory) {
                addAll(buildMemoryTools(memoryRepository, assistant.memoryId))
            }
            if (shouldUseExternalWebSearch(assistant, model)) {
                addAll(createSearchTools(settings))
            }
            // 扩散工具由 LocalTools 创建；它只控制挂载，不执行隐藏工具。
            addAll(
                localTools.getTools(
                    options = assistant.localTools,
                    diffusionController = session,
                    conversationId = session.conversationId(),
                    isAnonymous = session.isAnonymous(),
                    subagentExposure = session.subagentExposureNow(),
                )
            )
            addAll(session.mountedHiddenLocalTools())
            // 历史渗透（history_search）：开放时直接注册；扩散时挂载后由 mountedHiddenLocalTools 加入
            if (assistant.localToolExposure(LocalToolOption.HistorySearch) == McpExposure.EXPOSED) {
                add(session.historySearchTool())
            }
            if (assistant.enableRecentChatsReference) {
                addAll(createConversationTools(conversationRepository, assistant.id))
            }
            addAll(workspaceTools)

            val skillNames = session.exposedSkillNames() + session.mountedSkillNames()
            val skillToolActive = when (assistant.skillToolExposure) {
                McpExposure.EXPOSED -> true
                McpExposure.HIDDEN -> USE_SKILL_TOOL_NAME in mountedNames
                McpExposure.DISABLED -> false
            }
            if (skillToolActive && skillNames.isNotEmpty()) {
                addAll(
                    createSkillTools(
                        enabledSkills = skillNames,
                        allSkills = skillManager.listSkills(),
                    )
                )
            }

            val mcpTools = mcpManager.getBoundTools(assistant)
                .filter { binding -> !binding.hiddenFromAi || binding.exposedName in mountedNames }
            val invalidNames = mcpTools
                .map { it.serverName }
                .distinct()
                .filter { name -> name.isEmpty() || !name.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' } }
            if (invalidNames.isNotEmpty()) {
                throw InvalidMcpServerNamesException(invalidNames)
            }
            mcpTools.forEach { binding -> add(binding.asTool()) }
        }

        // 过长的输出存成文件让模型用 shell 按需读取；没有 shell 时模型读不到文件，只能原样返回。
        // 文件放在本机, 只有本地 Rootfs 挂载了 /tool_outputs, 远程工作区同样读不到
        val canReadToolOutputs = workspaceTools.isNotEmpty() &&
            assistant.workspaceId?.let { workspaceRepository.getById(it.toString()) }?.capabilities()?.rootfs == true
        val refsByTool = session.entries().associateBy { it.name }
        val wrappedTools = tools.map { tool ->
            val ref = refsByTool[tool.name]?.ref?.takeIf { tool.name in mountedNames }
            when {
                ref != null -> tool.copy(execute = { input ->
                    session.markToolInvocationStarted(ref)
                    try {
                        tool.execute(input)
                    } finally {
                        session.markToolInvocationFinished(ref)
                    }
                })
                tool.name == USE_SKILL_TOOL_NAME -> tool.copy(execute = { input ->
                    val skillName = runCatching {
                        input.jsonObject["name"]?.jsonPrimitive?.contentOrNull
                    }.getOrNull()
                    val skillRef = skillName?.let(session::mountedSkillRef)
                    if (skillRef == null) {
                        tool.execute(input)
                    } else {
                        session.markToolInvocationStarted(skillRef)
                        try {
                            tool.execute(input)
                        } finally {
                            session.markToolInvocationFinished(skillRef)
                        }
                    }
                })
                else -> tool
            }
        }
        return if (canReadToolOutputs) wrappedTools.map(::withOutputTruncation) else wrappedTools
    }

    private fun McpBoundTool.asTool(): Tool = Tool(
        name = exposedName,
        description = tool.description ?: "",
        parameters = { tool.inputSchema },
        needsApproval = { tool.needsApproval },
        execute = { mcpManager.callTool(serverId, tool.name, it.jsonObject) },
    )

    private fun withOutputTruncation(tool: Tool): Tool {
        if (tool.name in TOOLS_WITHOUT_OUTPUT_TRUNCATION) return tool
        val execute = tool.execute
        return tool.copy(execute = { truncateOutput(execute(it)) })
    }

    private fun truncateOutput(output: List<UIMessagePart>): List<UIMessagePart> {
        val textParts = output.filterIsInstance<UIMessagePart.Text>()
        val totalChars = textParts.sumOf { it.text.length }
        if (totalChars <= MAX_TOOL_OUTPUT_CHARS) return output

        val fileName = "${Uuid.random()}.txt"
        Log.i(TAG, "truncateOutput: saving $totalChars chars to $fileName")
        val fullText = textParts.joinToString("\n") { it.text }
        val outputDir = File(context.filesDir, FileFolders.TOOL_OUTPUTS).apply { mkdirs() }
        File(outputDir, fileName).writeText(fullText)

        return listOf(
            UIMessagePart.Text(
                buildString {
                    appendLine("[Tool output truncated: $totalChars characters total]")
                    appendLine("Full output saved to: /tool_outputs/$fileName")
                    appendLine("Use shell to read: `cat /tool_outputs/$fileName`")
                    appendLine("Use shell to search: `grep \"pattern\" /tool_outputs/$fileName`")
                    appendLine()
                    append(fullText.take(TOOL_OUTPUT_PREVIEW_CHARS))
                }
            )
        ) + output.filter { it !is UIMessagePart.Text }
    }

    private suspend fun createWorkspaceToolsIfReady(
        workspaceId: String?,
        cwd: String?,
        conversationId: Uuid,
    ): List<Tool> {
        if (workspaceId.isNullOrBlank()) return emptyList()
        val workspace = workspaceRepository.getById(workspaceId) ?: return emptyList()
        if (workspace.shellStatus != WorkspaceShellStatus.READY.name) {
            Log.d(
                TAG,
                "createWorkspaceToolsIfReady: skip workspace tools, workspace=$workspaceId, status=${workspace.shellStatus}"
            )
            return emptyList()
        }
        return createWorkspaceTools(
            workspaceId = workspaceId,
            workspaceRepository = workspaceRepository,
            cwd = cwd,
            conversationId = conversationId,
            backgroundShellManager = backgroundShellManager,
        )
    }
}
