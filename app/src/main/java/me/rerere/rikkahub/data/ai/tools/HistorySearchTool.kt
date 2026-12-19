package me.rerere.rikkahub.data.ai.tools

import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.MessageRole
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.utils.JsonInstantPretty

/**
 * 「渗透」历史检索：压缩检查点会把之前的历史截断，模型看不到它们，但用户可能仍然
 * 在说那些内容。这个工具只搜当前会话被压缩截断的那部分消息，不碰其它会话。
 */
const val HISTORY_SEARCH_TOOL_NAME = "history_search"

/** 扩散目录里描述这个工具用的文字（对模型说）。 */
const val HISTORY_SEARCH_TOOL_DESCRIPTION =
    "Search the earlier messages of this conversation that are no longer visible to you. " +
        "Context compression replaced them with a summary and cut them out of the context on purpose; " +
        "this tool searches only those compressed-away messages of the current conversation " +
        "(never other conversations). Returns position, role, date and a snippet with matches in [brackets]."

private const val HISTORY_SEARCH_DEFAULT_LIMIT = 10
private const val HISTORY_SEARCH_MAX_LIMIT = 30
private const val HISTORY_SEARCH_SNIPPET_RADIUS = 80
private const val HISTORY_SEARCH_SNIPPET_MAX = 240

/** 被压缩截断的一条消息，[position] 是它在 currentMessages 里的下标。 */
internal data class CompressedHistoryEntry(
    val position: Int,
    val message: UIMessage,
)

/**
 * 当前会话中被压缩截断的消息：最后一个启用的压缩检查点之前的非检查点消息。
 *
 * 和 `limitContext` 的取法一致：最后一个启用的检查点是上下文的分界，它之前的原始消息
 * 不会发给模型；全部启用但没有检查点时整段历史都还在上下文里，不算被截断。
 */
internal fun compressedHistoryEntries(messages: List<UIMessage>): List<CompressedHistoryEntry> {
    val lastEnabled = messages.indexOfLast { it.isContextCheckpoint && it.checkpointEnabled }
    if (lastEnabled <= 0) return emptyList()
    return buildList {
        for (index in 0 until lastEnabled) {
            val message = messages[index]
            if (!message.isContextCheckpoint) add(CompressedHistoryEntry(index, message))
        }
    }
}

internal data class HistorySearchHit(
    val position: Int,
    val role: MessageRole,
    val date: String,
    val snippet: String,
)

internal data class HistorySearchResult(
    val scopeMessages: Int,
    val totalMatches: Int,
    val hits: List<HistorySearchHit>,
)

/**
 * 在 [messages] 被压缩截断的部分里按关键词检索。
 *
 * 关键词按空白拆开，全部出现（不区分大小写）才算命中；结果按时间顺序返回最近的 [limit] 条。
 */
internal fun searchCompressedHistory(
    messages: List<UIMessage>,
    query: String,
    limit: Int,
): HistorySearchResult {
    val entries = compressedHistoryEntries(messages)
    val tokens = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return HistorySearchResult(entries.size, 0, emptyList())
    val lowerTokens = tokens.map { it.lowercase() }
    val hits = entries.mapNotNull { entry ->
        val text = entry.message.toText()
        if (text.isBlank()) return@mapNotNull null
        val lower = text.lowercase()
        if (!lowerTokens.all { lower.contains(it) }) return@mapNotNull null
        HistorySearchHit(
            position = entry.position,
            role = entry.message.role,
            date = entry.message.createdAt.date.toString(),
            snippet = historySnippet(text, tokens),
        )
    }
    val kept = if (hits.size > limit) hits.takeLast(limit) else hits
    return HistorySearchResult(entries.size, hits.size, kept)
}

/**
 * 命中词两侧各留一小段，窗口内所有命中词都用 `[ ]` 括起来，
 * 和 `conversation_search` 的 snippet 风格一致。
 */
internal fun historySnippet(text: String, tokens: List<String>): String {
    val collapsed = text.replace(Regex("\\s+"), " ").trim()
    if (collapsed.isEmpty()) return ""
    val lower = collapsed.lowercase()
    val firstHit = tokens.asSequence()
        .mapNotNull { token ->
            val index = lower.indexOf(token.lowercase())
            if (index >= 0) index to token.length else null
        }
        .minByOrNull { it.first } ?: return collapsed.take(HISTORY_SEARCH_SNIPPET_MAX)
    val start = (firstHit.first - HISTORY_SEARCH_SNIPPET_RADIUS).coerceAtLeast(0)
    val end = (firstHit.first + firstHit.second + HISTORY_SEARCH_SNIPPET_RADIUS).coerceAtMost(collapsed.length)

    // 窗口内每个关键词的每个出现位置，按位置合并重叠区间
    val ranges = mutableListOf<IntRange>()
    tokens.forEach { token ->
        if (token.isEmpty()) return@forEach
        var from = start
        while (from < end) {
            val index = lower.indexOf(token.lowercase(), from)
            if (index < 0 || index + token.length > end) break
            ranges += index until index + token.length
            from = index + token.length
        }
    }
    val merged = mutableListOf<IntRange>()
    ranges.sortedBy { it.first }.forEach { range ->
        val last = merged.lastOrNull()
        if (last != null && range.first <= last.last) {
            merged[merged.lastIndex] = last.first..maxOf(last.last, range.last)
        } else {
            merged += range
        }
    }

    return buildString {
        if (start > 0) append('…')
        var cursor = start
        merged.forEach { range ->
            if (range.first > cursor) append(collapsed, cursor, range.first)
            append('[')
            append(collapsed, range.first, range.last + 1)
            append(']')
            cursor = range.last + 1
        }
        if (cursor < end) append(collapsed, cursor, end)
        if (end < collapsed.length) append('…')
    }
}

/**
 * 创建「渗透」工具。[messages] 每次调用时读取当前会话的完整消息列表（含被压缩截断的部分），
 * 从会话的实时状态取，压缩发生后也能立刻搜到刚刚被截断的消息。
 */
fun createHistorySearchTool(messages: () -> List<UIMessage>): Tool = Tool(
    name = HISTORY_SEARCH_TOOL_NAME,
    description = HISTORY_SEARCH_TOOL_DESCRIPTION,
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("query", buildJsonObject {
                    put("type", "string")
                    put(
                        "description",
                        "Keywords to search for in the compressed-away earlier messages. " +
                            "All whitespace-separated keywords must appear."
                    )
                })
                put("limit", buildJsonObject {
                    put("type", "integer")
                    put(
                        "description",
                        "Maximum number of matching messages to return " +
                            "(default: $HISTORY_SEARCH_DEFAULT_LIMIT, max: $HISTORY_SEARCH_MAX_LIMIT)"
                    )
                })
            },
            required = listOf("query")
        )
    },
    execute = { input ->
        val args = input.jsonObject
        val query = args["query"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        check(query.isNotEmpty()) { "query is required" }
        val limit = (args["limit"]?.jsonPrimitive?.intOrNull ?: HISTORY_SEARCH_DEFAULT_LIMIT)
            .coerceIn(1, HISTORY_SEARCH_MAX_LIMIT)
        val result = searchCompressedHistory(messages(), query, limit)
        val payload = buildJsonObject {
            put("scope_messages", result.scopeMessages)
            put("total_matches", result.totalMatches)
            if (result.scopeMessages == 0) {
                put("note", "No messages have been compressed away in this conversation yet.")
            }
            put("matches", buildJsonArray {
                result.hits.forEach { hit ->
                    add(buildJsonObject {
                        put("position", hit.position)
                        put("role", hit.role.name)
                        put("date", hit.date)
                        put("snippet", hit.snippet)
                    })
                }
            })
        }
        listOf(UIMessagePart.Text(JsonInstantPretty.encodeToString(payload)))
    }
)
