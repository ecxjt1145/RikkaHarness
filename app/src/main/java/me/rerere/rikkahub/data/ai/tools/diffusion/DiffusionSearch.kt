package me.rerere.rikkahub.data.ai.tools.diffusion

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import me.rerere.rikkahub.data.ai.tools.DiffusionEntry

/**
 * 目录检索「查不到」时回退到哪一层。
 *
 * 对应《扩散模式改进建议》2.5 的分级回退，三档区别只在**放行到第几级**：
 *
 * - [STRICT] 严格档：查不到就明说查不到，一个近似结果都不给。
 *   最不容易让模型基于假前提规划，但需要它自己改写查询。
 * - [GUIDED] 引导档，默认。词根本没出现时仍然不回退（第一级）；词都在、
 *   只是没落在同一条目时给出覆盖最多的候选并注明覆盖比例；连候选都算不上
 *   合适时退回分类大纲——只给分类名和数量，不给条目名。
 * - [FALLBACK] 兜底档。在引导档之上再加一层：已经指定了分类、分类内仍然
 *   没有合适结果时，出示该分类下少量条目的摘要。
 *
 * 第三档会制造「假阳性循环」：模型可能反复改写查询，直到撞上兜底结果就停手，
 * 于是永远学不会正确的检索词。所以默认关闭，必须由用户显式开启。
 */
@Serializable
enum class DiffusionSearchFallback {
    @SerialName("strict")
    STRICT,

    @SerialName("guided")
    GUIDED,

    @SerialName("fallback")
    FALLBACK,
}

/**
 * 存盘用的名字，和 [SerialName] 保持一致。
 *
 * 单独写一份而不是反射 SerialName，是因为 DataStore 里存的就是这个字符串：
 * 改名等于改存档格式，必须显式改这里，不能顺手重命名枚举常量时一起漂移。
 */
internal fun DiffusionSearchFallback.serialName(): String = when (this) {
    DiffusionSearchFallback.STRICT -> "strict"
    DiffusionSearchFallback.GUIDED -> "guided"
    DiffusionSearchFallback.FALLBACK -> "fallback"
}

/** 认不出的值退回默认档：以后加档位时，旧版本读到新值不会崩。 */
internal fun diffusionSearchFallbackOf(value: String): DiffusionSearchFallback =
    DiffusionSearchFallback.entries.firstOrNull {
        it.serialName().equals(value, ignoreCase = true)
    } ?: DiffusionSearchFallback.GUIDED

/**
 * 检索结果的形态，由 [planSearch] 决定，报告层只负责把它写成字。
 */
internal sealed interface DiffusionSearchOutcome {
    /** 正常结果。 [note] 非空时是段首那句覆盖度说明。 */
    data class Entries(
        val entries: List<DiffusionEntry>,
        val note: String? = null,
    ) : DiffusionSearchOutcome

    /** 一个词都没有命中：点名缺哪些词，回退到此为止。 */
    data class Unmatched(
        val terms: List<String>,
        val category: String?,
        val poolEmpty: Boolean,
    ) : DiffusionSearchOutcome

    /** 有词命中，但没有一条候选算得上合适，退回分类大纲（只给名字和数量）。 */
    data class Outline(
        val reason: String,
        val groups: List<Pair<String, Int>>,
    ) : DiffusionSearchOutcome

    /** 兜底档专属：已指定分类，出示该分类下少量条目的摘要。 */
    data class CategorySample(
        val category: String,
        val entries: List<DiffusionEntry>,
    ) : DiffusionSearchOutcome
}

/**
 * 决定检索结果走到哪一级。
 *
 * 抽成纯函数是因为这条规则最容易在实现里走样：「换个说法」被悄悄当成
 * 「能力存在」，模型于是基于假前提做规划，比查不到更贵。
 */
internal fun planSearch(
    policy: DiffusionSearchFallback,
    terms: List<String>,
    pool: List<DiffusionEntry>,
    category: String?,
    haystack: (DiffusionEntry) -> String,
    strongHaystack: (DiffusionEntry) -> String,
    matches: (String, Set<String>) -> Boolean,
    expand: (String) -> Set<String>,
    groupOf: (DiffusionEntry) -> String,
): DiffusionSearchOutcome {
    // 第一级：某个词在任何条目里都不出现，三档都不回退
    val missing = terms.filter { term ->
        pool.none { matches(haystack(it), expand(term)) }
    }
    if (missing.isNotEmpty()) {
        return DiffusionSearchOutcome.Unmatched(
            terms = missing,
            category = category,
            poolEmpty = pool.isEmpty(),
        )
    }

    if (terms.isEmpty()) {
        return DiffusionSearchOutcome.Entries(pool)
    }

    val scored = pool.map { entry ->
        entry to terms.count { matches(haystack(entry), expand(it)) }
    }
    val perfect = scored.filter { (_, hits) -> hits == terms.size }.map { it.first }
    if (perfect.isNotEmpty()) {
        return DiffusionSearchOutcome.Entries(perfect)
    }

    // 所有词都真实存在，但没有一条覆盖全部。严格档到这儿就停。
    if (policy == DiffusionSearchFallback.STRICT) {
        return DiffusionSearchOutcome.Outline(
            reason = "No single entry covers all ${terms.size} words. " +
                "Nothing is shown here rather than showing near matches; " +
                "try fewer or narrower words.",
            groups = outlineOf(pool, groupOf),
        )
    }

    // 引导层：取覆盖最多的，并剔掉只在 description 里凑巧命中的
    val best = scored.maxOf { (_, hits) -> hits }
    val partial = scored.filter { (_, hits) -> hits == best }.map { it.first }
    val grounded = partial.filter { entry ->
        terms.any { matches(strongHaystack(entry), expand(it)) }
    }
    val candidates = grounded.ifEmpty { partial }
    // 「合适」的门槛：至少覆盖一半的词，且至少两个词真的落在了同一条目上。
    // 否则一屏都是各中一个词的条目，比分类大纲更费上下文。
    val suitable = candidates.isNotEmpty() &&
        best >= 2 &&
        best * 2 >= terms.size
    if (suitable) {
        return DiffusionSearchOutcome.Entries(
            entries = candidates,
            note = "No single entry covers all ${terms.size} words. " +
                "Showing entries that cover $best of ${terms.size}.",
        )
    }

    // 分类概览层：引导层也没结果，退回分类大纲
    val outline = outlineOf(pool, groupOf)
    if (policy == DiffusionSearchFallback.FALLBACK && category != null && pool.isNotEmpty()) {
        return DiffusionSearchOutcome.CategorySample(
            category = category,
            entries = pool.sortedBy { it.name }.take(CATEGORY_SAMPLE_SIZE),
        )
    }
    return DiffusionSearchOutcome.Outline(
        reason = "Nothing covers enough of `${terms.joinToString(" ")}` to be worth listing.",
        groups = outline,
    )
}

/** 兜底档在一个分类里最多出示几条。 */
private const val CATEGORY_SAMPLE_SIZE = 5

private fun outlineOf(
    pool: List<DiffusionEntry>,
    groupOf: (DiffusionEntry) -> String,
): List<Pair<String, Int>> = pool
    .groupingBy(groupOf)
    .eachCount()
    .toSortedMap()
    .map { (category, count) -> category to count }
