package me.rerere.rikkahub.data.ai.tools

import android.content.Context
import android.util.Log
import kotlinx.serialization.json.jsonObject
import me.rerere.ai.core.Tool
import me.rerere.ai.provider.BuiltInTools
import me.rerere.ai.provider.Model
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.mcp.McpBoundTool
import me.rerere.rikkahub.data.ai.mcp.McpManager
import me.rerere.rikkahub.data.ai.tools.local.LocalToolOption
import me.rerere.rikkahub.data.ai.tools.local.LocalTools
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.files.FileFolders
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.data.repository.MemoryRepository
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.rikkahub.data.repository.memoryId
import me.rerere.rikkahub.data.skills.SkillManager
import me.rerere.rikkahub.service.BackgroundShellManager
import me.rerere.workspace.WorkspaceShellStatus
import java.io.File
import kotlin.uuid.Uuid

private const val TAG = "ChatToolFactory"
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
        onMountedToolsChanged: suspend (Set<String>) -> Unit = {},
    ): ChatToolSession {
        val session = ChatToolSession(
            settings = settings,
            assistant = assistant,
            model = model,
            conversationId = conversationId,
            workspaceCwd = workspaceCwd,
            initialMounted = initialMountedTools,
            onMountedToolsChanged = onMountedToolsChanged,
        )
        session.initialize()
        return session
    }

    inner class ChatToolSession internal constructor(
        private val settings: Settings,
        private val assistant: Assistant,
        private val model: Model,
        private val conversationId: Uuid,
        private val workspaceCwd: String?,
        initialMounted: Set<String>,
        private val onMountedToolsChanged: suspend (Set<String>) -> Unit,
    ) : DiffusionToolController {
        private val mounted = initialMounted.toMutableSet()
        private var cachedTools: List<Tool>? = null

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
                )
            }
            .associateBy { it.name }
        private val hiddenSkills = skillManager.listSkills()
            .filter { it.name in assistant.hiddenSkills - assistant.enabledSkills }

        suspend fun initialize() {
            // 会话恢复时清掉已经不在扩散目录里的旧挂载项，避免工具被关闭后
            // 仍然继续出现在一级工具列表里。这里只裁剪内存状态，不在创建
            // ChatTurnContext 的过程中反向写会话配置，避免发送首条消息时产生
            // 重入/持久化失败导致加载 UI 一闪而过。
            val available = entries().mapTo(LinkedHashSet()) { it.name }
            mounted.retainAll(available)
            initialTools = tools()
        }

        suspend fun tools(): List<Tool> {
            cachedTools?.let { return it }
            return buildTools(this).also { cachedTools = it }
        }

        override fun entries(): List<DiffusionEntry> = buildList {
            hiddenMcpTools.forEach { binding ->
                add(
                    DiffusionEntry(
                        name = binding.exposedName,
                        description = binding.tool.description.orEmpty(),
                        kind = "mcp",
                        server = binding.serverName,
                    )
                )
            }
            hiddenLocalTools.values.forEach { tool ->
                add(
                    DiffusionEntry(
                        name = tool.name,
                        description = tool.description,
                        kind = "local",
                    )
                )
            }
            hiddenSkills.forEach { skill ->
                add(
                    DiffusionEntry(
                        name = "skill:${skill.name}",
                        description = skill.description,
                        kind = "skill",
                    )
                )
            }
        }

        override fun mountedNames(): Set<String> {
            val available = entries().mapTo(HashSet()) { it.name }
            return mounted.filterTo(LinkedHashSet()) { it in available }
        }

        override suspend fun mount(name: String): Boolean {
            if (entries().none { it.name == name }) return false
            if (mounted.add(name)) {
                cachedTools = null
                onMountedToolsChanged(mounted.toSet())
            }
            return true
        }

        override suspend fun unmount(name: String): Boolean {
            val changed = mounted.remove(name)
            if (changed) {
                cachedTools = null
                onMountedToolsChanged(mounted.toSet())
            }
            return changed
        }

        internal fun mountedHiddenLocalTools(): List<Tool> =
            mounted.mapNotNull { hiddenLocalTools[it] }

        internal fun mountedSkillNames(): Set<String> =
            mounted.asSequence()
                .filter { it.startsWith("skill:") }
                .map { it.removePrefix("skill:") }
                .filter { name -> hiddenSkills.any { it.name == name } }
                .toSet()

        internal fun assistant(): Assistant = assistant
        internal fun conversationId(): Uuid = conversationId
        internal fun model(): Model = model
        internal fun settings(): Settings = settings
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
                )
            )
            addAll(session.mountedHiddenLocalTools())
            if (assistant.enableRecentChatsReference) {
                addAll(createConversationTools(conversationRepository, assistant.id))
            }
            addAll(workspaceTools)

            val skillNames = assistant.enabledSkills + session.mountedSkillNames()
            if (skillNames.isNotEmpty()) {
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
        return if (canReadToolOutputs) tools.map(::withOutputTruncation) else tools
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
