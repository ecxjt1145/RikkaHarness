package me.rerere.rikkahub.data.ai.tools.diffusion

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import me.rerere.rikkahub.data.ai.tools.DiffusionEntry

/**
 * 未挂载工具的目录要不要写进 diffusion_mode 自己的描述里。
 *
 * 写进去的好处是模型一开始就知道有什么，省掉一次「先查目录」的往返；
 * 代价是这段文本在请求前缀里，每轮都要付 token，且改摘要会让前缀变化。
 */
@Serializable
enum class CatalogContent {
    /** 不注入。模型只能靠主动调用看到条目。 */
    @SerialName("off")
    OFF,

    /** 名字 + 一句简短提示。信息全，但摘要进了前缀，改它会让缓存失效。 */
    @SerialName("name_hint")
    NAME_HINT,

    /** 只有名字。体积小、改摘要不影响前缀。 */
    @SerialName("name_only")
    NAME_ONLY,
}

/** 目录写进 diffusion_mode 的哪一部分。 */
@Serializable
enum class CatalogPlacement {
    /** 写进 description，散文形式。 */
    @SerialName("description")
    DESCRIPTION,

    /** 写进 parameters 里 catalog 参数的 enum，结构化。 */
    @SerialName("schema_enum")
    SCHEMA_ENUM,

    /** 两处都写。会重复付费，一般只在调试时用。 */
    @SerialName("both")
    BOTH,
}

/** 注入覆盖多少条目。 */
@Serializable
enum class CatalogScope {
    /** 全部未挂载条目。 */
    @SerialName("all")
    ALL,

    /** 每个分类只取前 N 条，N 见 Settings.diffusionCatalogTopN。 */
    @SerialName("top_n")
    TOP_N,

    /** 只写分类名和数量，不写条目名。 */
    @SerialName("categories")
    CATEGORIES,
}

internal fun CatalogContent.serialName(): String = when (this) {
    CatalogContent.OFF -> "off"
    CatalogContent.NAME_HINT -> "name_hint"
    CatalogContent.NAME_ONLY -> "name_only"
}

internal fun catalogContentOf(value: String): CatalogContent =
    CatalogContent.entries.firstOrNull { it.serialName().equals(value, ignoreCase = true) }
        ?: CatalogContent.OFF

internal fun CatalogPlacement.serialName(): String = when (this) {
    CatalogPlacement.DESCRIPTION -> "description"
    CatalogPlacement.SCHEMA_ENUM -> "schema_enum"
    CatalogPlacement.BOTH -> "both"
}

internal fun catalogPlacementOf(value: String): CatalogPlacement =
    CatalogPlacement.entries.firstOrNull { it.serialName().equals(value, ignoreCase = true) }
        ?: CatalogPlacement.DESCRIPTION

internal fun CatalogScope.serialName(): String = when (this) {
    CatalogScope.ALL -> "all"
    CatalogScope.TOP_N -> "top_n"
    CatalogScope.CATEGORIES -> "categories"
}

internal fun catalogScopeOf(value: String): CatalogScope =
    CatalogScope.entries.firstOrNull { it.serialName().equals(value, ignoreCase = true) }
        ?: CatalogScope.ALL

/** 一条要被注入的条目。名字必有，提示可能为空。 */
data class CatalogInjectedEntry(
    val name: String,
    val hint: String,
    val category: String,
)

/**
 * 按范围挑出要注入的条目。
 *
 * [TOP_N] 是「每个分类取前 N 条」，按名字排序取，保证同一配置下输出稳定——
 * 顺序一变前缀就变，缓存就废。
 */
fun selectCatalogEntries(
    entries: List<DiffusionEntry>,
    scope: CatalogScope,
    topN: Int,
    categoryOf: (DiffusionEntry) -> String,
): List<CatalogInjectedEntry> {
    if (scope == CatalogScope.CATEGORIES) return emptyList()
    val grouped = entries
        .groupBy(categoryOf)
        .toSortedMap()
    val picked = when (scope) {
        CatalogScope.CATEGORIES -> emptyList()
        CatalogScope.ALL -> grouped.values.flatten()
        CatalogScope.TOP_N -> grouped.values.flatMap { list ->
            list.sortedBy { it.name }.take(topN.coerceAtLeast(1))
        }
    }
    return picked.map { entry ->
        CatalogInjectedEntry(
            name = entry.name,
            hint = entry.summary.ifBlank { entry.description },
            category = categoryOf(entry),
        )
    }
}

/**
 * 生成写进 description 的那段。
 *
 * 没有条目时返回空串——不注入就不要留一句「什么也没有」，那只是噪音。
 */
fun buildCatalogBlock(
    allEntries: List<DiffusionEntry>,
    content: CatalogContent,
    scope: CatalogScope,
    topN: Int,
    categoryOf: (DiffusionEntry) -> String,
): String {
    if (content == CatalogContent.OFF || allEntries.isEmpty()) return ""

    val groups = allEntries.groupBy(categoryOf).toSortedMap()
    if (scope == CatalogScope.CATEGORIES) {
        return buildString {
            append("Available but not loaded: ")
            append(allEntries.size)
            append(if (allEntries.size == 1) " entry" else " entries")
            append(" in ")
            append(groups.size)
            append(if (groups.size == 1) " category (" else " categories (")
            append(groups.entries.joinToString(", ") { "${it.key}: ${it.value.size}" })
            append("). Search with `{\"query\": \"...\"}` to see names.")
        }
    }

    val picked = selectCatalogEntries(allEntries, scope, topN, categoryOf)
    val truncated = picked.size < allEntries.size
    return buildString {
        append("Available but not loaded")
        append(if (truncated) " (showing ${picked.size} of ${allEntries.size})" else " (${allEntries.size})")
        append(":\n")
        picked.groupBy { it.category }.toSortedMap().forEach { (category, items) ->
            append(category)
            append('\n')
            items.forEach { entry ->
                append("- ")
                append(entry.name)
                if (content == CatalogContent.NAME_HINT) {
                    // 只取第一行，摘要里换行会把列表结构打散
                    val hint = entry.hint.lineSequence().firstOrNull()?.trim().orEmpty()
                    if (hint.isNotBlank()) {
                        append(" — ")
                        append(hint.take(SUMMARY_CHARS))
                    }
                }
                append('\n')
            }
        }
        // 写全参数名和示例：带 [...] 的省略语法模型会照抄，反而调错
        append("\nLoad any of them with `{\"action\": \"mount\", \"names\": [\"<name>\"]}`.")
    }.trimEnd()
}

/** schema enum 里放的名字，顺序固定，只放能被加载的。 */
fun buildCatalogEnum(
    allEntries: List<DiffusionEntry>,
    scope: CatalogScope,
    topN: Int,
    categoryOf: (DiffusionEntry) -> String,
): List<String> = when (scope) {
    CatalogScope.CATEGORIES -> allEntries.map { it.name }.sorted()
    CatalogScope.ALL -> allEntries.map { it.name }.sorted()
    CatalogScope.TOP_N -> selectCatalogEntries(allEntries, scope, topN, categoryOf)
        .map { it.name }
        .sorted()
}

/** 条目提示的软上限，和检索结果里显示的长度一致。 */
private const val SUMMARY_CHARS = 48

/** 粗略估算注入体积，给设置页显示。按中英混排约 3.2 字符/token。 */
fun estimateCatalogTokens(chars: Int): Int = (chars / 3.2).toInt().coerceAtLeast(0)
