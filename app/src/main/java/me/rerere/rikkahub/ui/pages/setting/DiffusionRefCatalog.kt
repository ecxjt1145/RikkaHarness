package me.rerere.rikkahub.ui.pages.setting

import me.rerere.ai.provider.ModelType
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionEntryRef
import me.rerere.rikkahub.data.ai.tools.diffusion.effectiveTriggers
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.skills.SkillMetadata
import kotlin.uuid.Uuid

data class DiffusionModelOption(
    val id: Uuid,
    val displayName: String,
    val providerName: String,
)

internal fun buildDiffusionModelOptions(settings: Settings): List<DiffusionModelOption> =
    settings.providers.flatMap { provider ->
        provider.models
            .filter { it.type == ModelType.CHAT }
            .map { model ->
                DiffusionModelOption(
                    id = model.id,
                    displayName = model.displayName.ifBlank { model.modelId },
                    providerName = provider.name,
                )
            }
    }.distinctBy { it.id }

internal fun buildDiffusionRefCatalog(
    settings: Settings,
    skills: List<SkillMetadata>,
): List<DiffusionEntryRef> = buildList {
    addAll(LOCAL_DIFFUSION_REFS)
    settings.mcpServers.forEach { server ->
        server.commonOptions.tools.forEach { tool ->
            add(
                DiffusionEntryRef(
                    kind = "mcp",
                    key = "${server.id}/${tool.name}",
                    displayName = "mcp__${server.commonOptions.name.ifBlank { server.id.toString() }}__${tool.name}",
                )
            )
        }
    }
    skills.forEach { skill ->
        add(DiffusionEntryRef("skill", skill.name, "skill:${skill.name}"))
    }
}.distinctBy { it.kind to it.key }

/**
 * 条目选择页（[DiffusionEntryPickerPage]）的一个可折叠分组。
 *
 * 顶层一行一个分组：每个 MCP 服务器单独一组（用服务器名当标题），然后是本地工具和
 * skills。展开后才是 [refs] 里的具体工具。
 */
data class DiffusionRefGroup(
    val id: String,
    val title: String,
    val subtitle: String,
    val kind: String,
    val refs: List<DiffusionEntryRef>,
)

/**
 * 按「MCP 服务器 / 本地工具 / skills」分组。
 *
 * 顺序：settings.mcpServers 里的服务器顺序（没有工具的服务器跳过），然后是本地工具，
 * 最后是 skills。refs 的 kind/key 与 [buildDiffusionRefCatalog] 完全一致，选择结果仍然
 * 是同一套 [DiffusionEntryRef]。
 */
internal fun buildDiffusionRefGroups(
    settings: Settings,
    skills: List<SkillMetadata>,
): List<DiffusionRefGroup> = buildList {
    settings.mcpServers.forEach { server ->
        val serverName = server.commonOptions.name.ifBlank { server.id.toString() }
        val refs = server.commonOptions.tools
            .map { tool ->
                DiffusionEntryRef(
                    kind = "mcp",
                    key = "${server.id}/${tool.name}",
                    displayName = "mcp__${serverName}__${tool.name}",
                )
            }
            .distinctBy { it.kind to it.key }
        if (refs.isNotEmpty()) {
            add(
                DiffusionRefGroup(
                    id = "mcp:${server.id}",
                    title = serverName,
                    subtitle = "MCP 服务器",
                    kind = "mcp",
                    refs = refs,
                )
            )
        }
    }
    add(
        DiffusionRefGroup(
            id = "local",
            title = "本地工具",
            subtitle = "内置工具",
            kind = "local",
            refs = LOCAL_DIFFUSION_REFS,
        )
    )
    if (skills.isNotEmpty()) {
        add(
            DiffusionRefGroup(
                id = "skill",
                title = "skills",
                subtitle = "技能",
                kind = "skill",
                refs = skills.map { DiffusionEntryRef("skill", it.name, "skill:${it.name}") }
                    .distinctBy { it.kind to it.key },
            )
        )
    }
}

private val LOCAL_DIFFUSION_REFS = listOf(
    DiffusionEntryRef("local", "eval_javascript", "eval_javascript"),
    DiffusionEntryRef("local", "get_time_info", "get_time_info"),
    DiffusionEntryRef("local", "clipboard_tool", "clipboard_tool"),
    DiffusionEntryRef("local", "text_to_speech", "text_to_speech"),
    DiffusionEntryRef("local", "ask_user", "ask_user"),
    DiffusionEntryRef("local", "get_screen_time", "get_screen_time"),
    DiffusionEntryRef("local", "calendar_query", "calendar_query"),
    DiffusionEntryRef("local", "calendar_create", "calendar_create"),
    DiffusionEntryRef("local", "chart_display", "chart_display"),
    DiffusionEntryRef("local", "phone_use", "phone_use"),
)

internal fun presetIdleSummary(preset: me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionLifecyclePreset): String {
    val triggers = buildList {
        addAll(preset.sharedRules.effectiveTriggers())
        preset.toolRules.forEach { addAll(it.effectiveTriggers()) }
    }
    val idle = triggers.filterIsInstance<me.rerere.rikkahub.data.ai.tools.diffusion.IdleTimeoutTrigger>()
        .minOfOrNull { it.timeoutMillis }
    val turns = triggers.filterIsInstance<me.rerere.rikkahub.data.ai.tools.diffusion.TurnCountTrigger>()
        .minWithOrNull(
            compareBy<me.rerere.rikkahub.data.ai.tools.diffusion.TurnCountTrigger> { it.basis.ordinal }
                .thenBy { it.turns }
        )
    return when {
        turns != null && turns.basis == me.rerere.rikkahub.data.ai.tools.diffusion.TurnBasis.USER_TURNS ->
            "回合：${turns.turns} 个用户回合"
        turns != null -> "调用：${turns.turns} 次工具调用"
        idle != null -> "空闲：${idle / 60_000} 分钟"
        else -> "无自动卸载"
    }
}

/**
 * 预设的一行摘要，扩散页和附件面板共用。
 *
 * 只列「有几个触发器」，不解释规则内容——完整规则要点进编辑器才看得到，
 * 这里回答的是「这套预设大概管多严」。
 */
internal fun presetSummary(
    preset: me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionLifecyclePreset,
): String {
    val scope = when (val value = preset.scope) {
        me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionScope.All -> "全部扩散条目"
        is me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionScope.Selected ->
            "指定 ${value.entries.size} 个条目"
    }
    val shared = preset.sharedRules.effectiveTriggers().size
    val tool = preset.toolRules.sumOf { it.effectiveTriggers().size }
    return "$scope · 共享触发 $shared · 单工具触发 $tool"
}
