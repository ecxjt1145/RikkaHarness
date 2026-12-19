package me.rerere.rikkahub.data.ai.tools.diffusion

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import me.rerere.rikkahub.data.ai.tools.DiffusionEntry

/** 未挂载目录写到哪。 */
@Serializable
enum class CatalogPlacement {
    /** 会话开头：一条内部消息，放在第一条用户消息之前。 */
    @SerialName("chat_start")
    CHAT_START,

    /** 扩散模式：写进 diffusion_mode 工具的描述（工具定义的一部分）。 */
    @SerialName("diffusion_mode")
    DIFFUSION_MODE,

    /** 系统提示词：追加在助手提示词、记忆之后。 */
    @SerialName("system_prompt")
    SYSTEM_PROMPT,
}

internal fun CatalogPlacement.serialName(): String = when (this) {
    CatalogPlacement.CHAT_START -> "chat_start"
    CatalogPlacement.DIFFUSION_MODE -> "diffusion_mode"
    CatalogPlacement.SYSTEM_PROMPT -> "system_prompt"
}

/**
 * 认不出的值退回默认档。
 *
 * 旧存档的值映射到新档位：tool_schema / schema_enum / both → 扩散模式，
 * description → 系统提示词。
 */
internal fun catalogPlacementOf(value: String): CatalogPlacement =
    when (value.trim().lowercase()) {
        "chat_start" -> CatalogPlacement.CHAT_START
        "diffusion_mode", "tool_schema", "schema_enum", "both" -> CatalogPlacement.DIFFUSION_MODE
        "system_prompt", "description" -> CatalogPlacement.SYSTEM_PROMPT
        else -> CatalogPlacement.SYSTEM_PROMPT
    }

/**
 * 生成未挂载目录的那段文本。
 *
 * 三个写入位置（会话开头 / 扩散模式 / 系统提示词）共用这一份，措辞只改这一处。
 * **只列写了 catalog（目录 Tab 里那一行摘要）的条目**——没写的等于用户还没决定要不要把它
 * 摆到模型面前，注入时跳过。没有可列条目时返回空串；只有「直接开放」的自定义分类仍可
 * 单独输出分类说明。
 */
fun buildCatalogBlock(
    allEntries: List<DiffusionEntry>,
    categoryOf: (DiffusionEntry) -> String,
    categories: List<DiffusionToolCategory> = emptyList(),
    exposedRefs: List<DiffusionEntryRef> = emptyList(),
): String {
    // 自定义分类那一段：和条目名册用同一套措辞
    val customHint = buildCustomCategoriesHint(allEntries, categories, exposedRefs)
    // 只列写了 catalog 摘要的条目：没写摘要的回退描述只用于检索，不进注入块
    val listed = allEntries.filter { it.summary.isNotBlank() }
    if (listed.isEmpty()) return customHint

    return buildString {
        append("Available but not loaded (${listed.size}):\n")
        if (customHint.isNotBlank()) {
            append('\n')
            append(customHint)
            append('\n')
        }
        listed.groupBy(categoryOf).toSortedMap().forEach { (category, items) ->
            append(category)
            append('\n')
            items.forEach { entry ->
                append("- ")
                append(entry.name)
                // 只取第一行，摘要里换行会把列表结构打散
                val hint = entry.line.lineSequence().firstOrNull()?.trim().orEmpty()
                if (hint.isNotBlank()) {
                    append(" — ")
                    append(hint.take(SUMMARY_CHARS))
                }
                append('\n')
            }
        }
        // 写全参数名和示例：带 [...] 的省略语法模型会照抄，反而调错
        append("\nLoad any of them with `{\"action\": \"mount\", \"names\": [\"<name>\"]}`.")
    }.trimEnd()
}

/**
 * 自定义分类那一段的文本：分类名 + 成员计数 + 一行 catalog 说明。
 *
 * 只有启用、有名字、而且**至少有一个成员还在扩散范围内**的分类才会出现——
 * 成员要么在扩散目录 [entries] 里（可以挂载），要么直接开放 [exposedRefs]（已经在常规
 * 工具列表里）。全部被关掉的分类一条都不出现：把它写给模型看只会误导。
 */
fun buildCustomCategoriesHint(
    entries: List<DiffusionEntry>,
    categories: List<DiffusionToolCategory>,
    exposedRefs: List<DiffusionEntryRef> = emptyList(),
): String {
    val custom = categories
        .filter { it.enabled && it.name.isNotBlank() }
        .map { category ->
            category to CategoryMembers(
                hidden = entries.count { category.contains(it) },
                exposed = exposedRefs.count { category.contains(it) },
            )
        }
        .filter { (_, members) -> members.hidden > 0 || members.exposed > 0 }
    if (custom.isEmpty()) return ""
    return buildString {
        append("Custom categories (load a whole one with ")
        append("`{\"action\": \"mount\", \"category\": \"<name>\"}`):\n")
        custom.forEach { (category, members) ->
            append("- ")
            append(category.name)
            append(": ")
            append(categoryMemberText(members))
            val hint = category.catalog.trim()
                .lineSequence()
                .firstOrNull { it.isNotBlank() }
                ?.trim()
                .orEmpty()
            if (hint.isNotBlank()) {
                append(" — ")
                append(hint.take(SUMMARY_CHARS))
            }
            append('\n')
        }
    }.trimEnd()
}

/** 一个自定义分类当前有多少成员在扩散目录（可挂载）、多少直接开放（已在工具列表里）。 */
data class CategoryMembers(val hidden: Int, val exposed: Int)

/**
 * 分类成员计数的文案。
 *
 * 只有扩散目录里的成员才需要「加载」；直接开放的已经在工具列表里，单独写清楚，
 * 免得模型以为还有那么多可以挂。
 */
fun categoryMemberText(members: CategoryMembers): String = buildString {
    if (members.hidden > 0) {
        append(members.hidden)
        append(if (members.hidden == 1) " entry" else " entries")
        if (members.exposed > 0) {
            append(", ")
            append(members.exposed)
            append(" in your tool list")
        }
    } else {
        append(members.exposed)
        append(if (members.exposed == 1) " entry" else " entries")
        append(" in your tool list")
    }
}

/** 条目提示的软上限，和检索结果里显示的长度一致。 */
private const val SUMMARY_CHARS = 48

/** 粗略估算注入体积，给设置页显示。按中英混排约 3.2 字符/token。 */
fun estimateCatalogTokens(chars: Int): Int = (chars / 3.2).toInt().coerceAtLeast(0)
