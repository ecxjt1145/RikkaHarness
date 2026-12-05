package me.rerere.ai.agent

import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.max
import kotlinx.coroutines.TimeoutCancellationException

/**
 * 工具失败时发给模型的说明。
 *
 * 以前这里直接抛出异常的类名和堆栈，模型既读不懂又浪费 token。现在按三类收敛：
 * 超时、工具不存在/被关掉、其它失败。所有文案都是英文，和其它工具文本一致。
 */

/** 建议名的最小相似度，低于它的候选不列出来，免得给出毫无关联的名字。 */
private const val SUGGESTION_THRESHOLD = 0.5

/** 最多列几个候选。 */
private const val SUGGESTION_LIMIT = 3

/** 这次失败是不是超时。普通的取消不是超时，必须继续向上传播。 */
internal fun isTimeoutFailure(error: Throwable): Boolean = when (error) {
    is TimeoutCancellationException -> true
    is SocketTimeoutException -> true
    is InterruptedIOException -> error.message?.contains("timeout", ignoreCase = true) == true
    is CancellationException -> error.message?.contains("timeout", ignoreCase = true) == true
    else -> false
}

/** 超时：没有结果，提示缩小输入或拆开做。 */
internal fun toolTimeoutMessage(name: String): String =
    "The `$name` tool hit its time limit and was stopped. It produced no result.\n" +
        "Retry with a smaller input, or split the work into several calls."

/**
 * 工具不可用。
 *
 * 这一层分不清「不存在」和「被关掉」：禁用的工具根本不在 activeTools 里，
 * 所以两种情况用同一句话，只在有相近名字时补一句猜测。
 */
internal fun toolUnavailableMessage(name: String, available: List<String>): String {
    val base = "The `$name` tool isn't available. It may not exist, or it may be switched off\n" +
        "in Tool Management."
    val suggestions = suggestToolNames(name, available)
    if (suggestions.isEmpty()) return base
    return base + " What you mean is: " + suggestions.joinToString(", ") { "`$it`" } + "?"
}

/** 其它失败：只说人话，不带类名和堆栈。 */
internal fun toolFailureMessage(name: String, error: Throwable): String {
    val detail = error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
    return "The `$name` tool failed: $detail"
}

/**
 * 按相似度挑几个候选名：前缀命中优先，其次按编辑距离归一化。
 * 只返回超过阈值的前 [limit] 个，按分数从高到低。
 */
internal fun suggestToolNames(
    name: String,
    available: List<String>,
    limit: Int = SUGGESTION_LIMIT,
): List<String> {
    if (name.isBlank()) return emptyList()
    return available
        .map { it to nameSimilarity(name, it) }
        .filter { (_, score) -> score >= SUGGESTION_THRESHOLD }
        .sortedByDescending { (_, score) -> score }
        .take(limit)
        .map { (candidate, _) -> candidate }
}

/** 0..1 的相似度：前缀命中给满分，否则用编辑距离按长度归一化。 */
private fun nameSimilarity(query: String, candidate: String): Double {
    val q = query.lowercase()
    val c = candidate.lowercase()
    if (q.isEmpty() || c.isEmpty()) return 0.0
    if (c.startsWith(q) || q.startsWith(c)) return 1.0
    val distance = levenshtein(q, c)
    return 1.0 - distance.toDouble() / max(q.length, c.length)
}

/** 标准 Levenshtein 距离，滚动一维数组。 */
private fun levenshtein(a: String, b: String): Int {
    if (a == b) return 0
    if (a.isEmpty()) return b.length
    if (b.isEmpty()) return a.length
    var previous = IntArray(b.length + 1) { it }
    var current = IntArray(b.length + 1)
    for (i in 1..a.length) {
        current[0] = i
        for (j in 1..b.length) {
            val substitution = previous[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1
            current[j] = minOf(substitution, previous[j] + 1, current[j - 1] + 1)
        }
        val swap = previous
        previous = current
        current = swap
    }
    return previous[b.length]
}
