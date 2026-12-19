package me.rerere.rikkahub.data.ai.tools

import me.rerere.rikkahub.data.ai.mcp.McpExposure
import me.rerere.rikkahub.data.ai.tools.local.LocalToolOption
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.SkillExposure
import me.rerere.rikkahub.data.model.withLocalToolExposure
import me.rerere.rikkahub.data.model.withSkillExposure
import me.rerere.rikkahub.data.model.localToolExposure
import me.rerere.rikkahub.data.model.mcpToolExposureKey
import me.rerere.rikkahub.data.model.mcpToolExposureOf
import me.rerere.rikkahub.data.model.skillExposure
import me.rerere.rikkahub.data.skills.SkillMetadata
import kotlin.uuid.Uuid

/**
 * 条目 id 的生成规则。**这是摘要 key 的唯一契约**，工具目录、扩散目录、设置存储三处共用。
 *
 * - MCP：`mcp:<serverId>:<toolName>`（工具原始名，不是加了前缀的暴露名）
 * - 本地：`local:<SerialName>`，见 [localToolKey]
 * - 技能：`skill:<name>`
 */
fun catalogEntryId(kind: String, key: String): String = "$kind:$key"

/** 本地工具的 key。[LocalToolOption] 是 sealed class，没有 SerialName 访问器，只能按类名。 */
fun localToolKey(option: LocalToolOption): String = option.javaClass.simpleName

/**
 * 工具管理页的三大类。
 *
 * 这三类在数据模型里是三套完全不同的字段（本地工具用两个 List、MCP 用服务器集合加一张
 * 覆盖表、技能用两个 Set），但用户眼里它们都只是「一个可以被关掉的东西」。
 * 把它们收敛成同一组条目，界面才不需要知道背后的差异。
 */
enum class ToolCatalogGroup {
    MCP,
    LOCAL,
    SKILL,
}

/**
 * 工具管理页的一行。
 *
 * [exposure] 是**当前生效**的值；[inherited] 只有 MCP 工具才有——服务器级的三态是它的默认值，
 * 用户在工具这一级改写后 [overridden] 为 true。本地工具和技能没有继承概念，两者都是 null/false。
 */
data class ToolCatalogEntry(
    val group: ToolCatalogGroup,
    /** 稳定标识，同时用作 UI 的 key：MCP 是 "serverId/toolName"，其余是原名。 */
    val id: String,
    val title: String,
    /** 工具自带的描述，只读，作为写摘要时的参考。 */
    val description: String,
    /** 用户写的一行摘要；空表示还没写，检索时回退到 [description]。 */
    val summary: String = "",
    val exposure: McpExposure,
    /** MCP 才有：不覆盖时跟随的服务器级状态。 */
    val inherited: McpExposure? = null,
    val overridden: Boolean = false,
    /** MCP 所属服务器显示名；其余为 null。 */
    val subgroup: String? = null,
    val serverId: Uuid? = null,
    val toolName: String? = null,
    val localOption: LocalToolOption? = null,
    val skillName: String? = null,
) {
    val canInherit: Boolean get() = group == ToolCatalogGroup.MCP
}

/** 本地工具的中文名与一句话说明。全仓库唯一一份，界面不要再各写各的。 */
data class LocalToolInfo(
    val option: LocalToolOption,
    val title: String,
    val description: String,
)

/**
 * 本地工具的展示信息。
 *
 * 顺序就是界面里的顺序：先日常会用到的，再是重型的（Phone Use 需要无障碍、扩散模式是
 * 元工具）。[LocalToolOption] 是 sealed class 而不是 enum，没有 entries 可遍历，所以这份
 * 列表必须手写；以前这个手抄在三个地方出现过三份，改一处漏两处。
 */
val LOCAL_TOOL_INFOS: List<LocalToolInfo> = listOf(
    LocalToolInfo(LocalToolOption.TimeInfo, "时间信息", "读取当前日期、星期、时间和时区"),
    LocalToolInfo(LocalToolOption.Clipboard, "剪贴板", "读取或写入设备剪贴板的纯文本"),
    LocalToolInfo(LocalToolOption.AskUser, "询问用户", "向用户提问并等待回答"),
    LocalToolInfo(LocalToolOption.JavascriptEngine, "JavaScript 引擎", "用 QuickJS 执行 JavaScript 代码"),
    LocalToolInfo(LocalToolOption.Calendar, "日历", "查询或创建日历事件"),
    LocalToolInfo(LocalToolOption.ScreenTime, "屏幕时间", "读取应用使用时长统计"),
    LocalToolInfo(LocalToolOption.ChartDisplay, "图表", "生成并展示图表"),
    LocalToolInfo(LocalToolOption.Tts, "文字转语音", "让 AI 朗读文本"),
    LocalToolInfo(LocalToolOption.PhoneUse, "Phone Use", "通过无障碍服务操作手机界面"),
    LocalToolInfo(LocalToolOption.SessionPool, "会话池", "跨会话发消息、自动回传与静默提醒"),
    LocalToolInfo(LocalToolOption.HistorySearch, "历史渗透", "在当前会话被压缩截断的历史消息里检索内容"),
    LocalToolInfo(LocalToolOption.DiffusionMode, "扩散模式", "按需挂载隐藏的工具与技能"),
)

private val LOCAL_TOOL_INFO_BY_OPTION: Map<LocalToolOption, LocalToolInfo> =
    LOCAL_TOOL_INFOS.associateBy { it.option }

fun LocalToolOption.catalogTitle(): String =
    LOCAL_TOOL_INFO_BY_OPTION[this]?.title ?: this.toString()

fun LocalToolOption.catalogDescription(): String =
    LOCAL_TOOL_INFO_BY_OPTION[this]?.description.orEmpty()

/** [SkillExposure] 和 [McpExposure] 取值一一对应，界面只需要一套三态。 */
/** 把三态写进这个助手。工具管理页对每个助手都调一次。 */
fun Assistant.applying(entry: ToolCatalogEntry, exposure: McpExposure): Assistant =
    when (entry.group) {
        ToolCatalogGroup.MCP -> {
            val serverId = entry.serverId
            val toolName = entry.toolName
            if (serverId == null || toolName == null) {
                this
            } else {
                copy(
                    mcpToolExposure = mcpToolExposure +
                        (mcpToolExposureKey(serverId, toolName) to exposure)
                )
            }
        }

        ToolCatalogGroup.LOCAL ->
            entry.localOption?.let { withLocalToolExposure(it, exposure) } ?: this

        ToolCatalogGroup.SKILL ->
            entry.skillName?.let {
                withSkillExposure(
                    it,
                    when (exposure) {
                        McpExposure.EXPOSED -> SkillExposure.EXPOSED
                        McpExposure.HIDDEN -> SkillExposure.HIDDEN
                        McpExposure.DISABLED -> SkillExposure.DISABLED
                    },
                )
            } ?: this
    }

private fun SkillExposure.asMcpExposure(): McpExposure = when (this) {
    SkillExposure.DISABLED -> McpExposure.DISABLED
    SkillExposure.HIDDEN -> McpExposure.HIDDEN
    SkillExposure.EXPOSED -> McpExposure.EXPOSED
}

/**
 * 组装工具管理页的全部条目。
 *
 * 读的是 `settings` 里的服务器/工具定义和 `assistant` 里的三态选择，不做任何过滤——
 * **被禁用的条目也要出现**，否则用户没有地方把它重新打开。
 */
fun buildToolCatalog(
    settings: Settings,
    assistant: Assistant,
    skills: List<SkillMetadata>,
): List<ToolCatalogEntry> = buildList {
    // MCP：服务器级三态是工具级的默认值
    settings.mcpServers.forEach { server ->
        val serverName = server.commonOptions.name.ifBlank { server.id.toString() }
        server.commonOptions.tools.forEach { tool ->
            val key = mcpToolExposureKey(server.id, tool.name)
            val override = assistant.mcpToolExposure[key]
            val entryId = catalogEntryId("mcp", key)
            add(
                ToolCatalogEntry(
                    group = ToolCatalogGroup.MCP,
                    id = entryId,
                    title = tool.name,
                    description = tool.description.orEmpty(),
                    summary = settings.diffusionCatalogSummaries[entryId].orEmpty(),
                    exposure = assistant.mcpToolExposureOf(server.id, tool.name, tool.exposure),
                    inherited = tool.exposure,
                    overridden = override != null,
                    subgroup = serverName,
                    serverId = server.id,
                    toolName = tool.name,
                )
            )
        }
    }

    LOCAL_TOOL_INFOS.forEach { info ->
        val entryId = catalogEntryId("local", localToolKey(info.option))
        add(
            ToolCatalogEntry(
                group = ToolCatalogGroup.LOCAL,
                id = entryId,
                title = info.title,
                description = info.description,
                summary = settings.diffusionCatalogSummaries[entryId].orEmpty(),
                exposure = assistant.localToolExposure(info.option),
                localOption = info.option,
            )
        )
    }

    skills.forEach { skill ->
        val entryId = catalogEntryId("skill", skill.name)
        add(
            ToolCatalogEntry(
                group = ToolCatalogGroup.SKILL,
                id = entryId,
                title = skill.name,
                description = skill.description,
                summary = settings.diffusionCatalogSummaries[entryId].orEmpty(),
                exposure = assistant.skillExposure(skill.name).asMcpExposure(),
                skillName = skill.name,
            )
        )
    }
}
