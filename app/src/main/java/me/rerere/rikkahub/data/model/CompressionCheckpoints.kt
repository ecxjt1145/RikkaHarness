package me.rerere.rikkahub.data.model

import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart

/** 压缩检查点在会话里的角色。状态是推导出来的，不落库。 */
enum class CheckpointStatus {
    /** 启用的最后一个检查点：既注入，又决定历史从哪里开始截断 */
    ACTIVE,

    /** 启用但不是最后一个：会注入到请求里，但不截断历史 */
    INJECTED,

    /** 用户手动停用：不注入也不截断，它覆盖的原始消息照常发送 */
    DISABLED,
}

/** 覆盖区间摘要的截断长度（字符） */
internal const val COVERED_EXCERPT_MAX_LENGTH = 60

/** 压缩历史页展示一项检查点所需的全部信息。 */
data class CheckpointEntry(
    val message: UIMessage,
    val status: CheckpointStatus,
    /** 从上一个检查点之后（含本条检查点）到这里的节点数；第一条检查点算上它前面的全部节点 */
    val coveredNodeCount: Int,
    /** 摘要正文的字符数 */
    val summaryCharCount: Int,
    /** 本检查点覆盖区间内的第一条消息摘要（一行，截断） */
    val coveredFirstExcerpt: String? = null,
    /** 本检查点覆盖区间内的最后一条消息摘要（一行，截断） */
    val coveredLastExcerpt: String? = null,
    /** 与 [coveredFirstExcerpt] 对应的消息角色；UI 据此加「你：/助手：」前缀 */
    val coveredFirstRole: MessageRole? = null,
    /** 与 [coveredLastExcerpt] 对应的消息角色 */
    val coveredLastRole: MessageRole? = null,
)

/**
 * 覆盖区间里一条消息的一行摘要：优先正文，没有正文时退回部件类型标记。
 * 多个文本部件用一个空格连接，超长按 [maxLength] 截断并补省略号。
 */
internal fun UIMessage.toCoveredExcerpt(maxLength: Int = COVERED_EXCERPT_MAX_LENGTH): String? {
    val text = parts.filterIsInstance<UIMessagePart.Text>()
        .map { it.text.trim() }
        .filter { it.isNotEmpty() }
        .joinToString(" ")
    val raw = text.ifEmpty { parts.firstNotNullOfOrNull { it.coveredPartMarker() } ?: return null }
    return if (raw.length <= maxLength) raw else raw.take(maxLength) + "…"
}

/** 没有正文时的占位标记；按部件出现顺序取第一个能识别的。 */
private fun UIMessagePart.coveredPartMarker(): String? = when (this) {
    is UIMessagePart.Image -> "[图片]"
    is UIMessagePart.Video -> "[视频]"
    is UIMessagePart.Audio -> "[音频]"
    is UIMessagePart.Document -> "[文件]"
    is UIMessagePart.Tool,
    is UIMessagePart.ToolCall,
    is UIMessagePart.ToolResult,
    is UIMessagePart.ServerTool -> "[工具调用]"
    is UIMessagePart.Search -> "[联网搜索]"
    is UIMessagePart.Notice -> "[提示]"
    is UIMessagePart.Reasoning -> "[思考]"
    is UIMessagePart.Text -> null
}

/** 最后一个启用的检查点的下标；没有时返回 -1。 */
fun List<UIMessage>.lastEnabledCheckpointIndex(): Int =
    indexOfLast { it.isContextCheckpoint && it.checkpointEnabled }

/**
 * 按时间顺序列出所有压缩检查点及其状态。
 *
 * [CheckpointEntry.coveredNodeCount] 统计“上一个检查点之后、本条检查点为止”的节点数，
 * 因此所有条目的和等于最后一个检查点之前的节点总数。
 */
fun List<UIMessage>.checkpointEntries(): List<CheckpointEntry> {
    val lastEnabledIndex = lastEnabledCheckpointIndex()
    var previousCheckpointIndex = -1
    return mapIndexedNotNull { index, message ->
        if (!message.isContextCheckpoint) return@mapIndexedNotNull null
        val covered = index - previousCheckpointIndex
        // 覆盖区间是 (上一个检查点, 本条检查点]，两端都是检查点，去掉后就是中间的普通消息
        val coveredMessages = subList(previousCheckpointIndex + 1, index)
            .filterNot { it.isContextCheckpoint }
        previousCheckpointIndex = index
        val status = when {
            !message.checkpointEnabled -> CheckpointStatus.DISABLED
            index == lastEnabledIndex -> CheckpointStatus.ACTIVE
            else -> CheckpointStatus.INJECTED
        }
        val first = coveredMessages.firstOrNull()
        val last = coveredMessages.lastOrNull()
        CheckpointEntry(
            message = message,
            status = status,
            coveredNodeCount = covered,
            summaryCharCount = message.toText().length,
            coveredFirstExcerpt = first?.toCoveredExcerpt(),
            coveredLastExcerpt = last?.toCoveredExcerpt(),
            coveredFirstRole = first?.role,
            coveredLastRole = last?.role,
        )
    }
}

// ===== 未纳管的压缩摘要（旧数据） =====

/** 压缩指令要求模型输出的固定开头，见 CompressPrompt.kt。改那边的结构必须同步改这里。 */
internal const val LEGACY_SUMMARY_MARKER = "[Summary of previous conversation]"

/** 标记出现位置的最大前置偏移（字符），容纳 `### ` / `> ` 之类的 Markdown 装饰。 */
internal const val LEGACY_SUMMARY_MARKER_WINDOW = 20

/** 摘要标记前面可能出现的 Markdown 装饰字符 */
private const val LEGACY_SUMMARY_DECORATION = "#*- >`\t\n\r"

/**
 * 判断一条消息是否是「未纳管的压缩摘要」：内容看起来是摘要，但没有打 isContextCheckpoint。
 * 只做识别，不做任何修改。
 *
 * 规则：user 角色、不是检查点、去掉开头的空白与 Markdown 装饰后，
 * 标记出现在**前 [LEGACY_SUMMARY_MARKER_WINDOW] 个字符之内**（不是「以标记开头」）。
 * 这样 `### [Summary of ...]` 能命中，而正文中间顺带提到标记的普通消息不会。
 */
fun UIMessage.looksLikeLegacySummary(): Boolean {
    if (role != MessageRole.USER) return false
    if (isContextCheckpoint) return false
    val text = parts.filterIsInstance<UIMessagePart.Text>().joinToString(" ")
    val stripped = text.trimStart { it in LEGACY_SUMMARY_DECORATION }
    // 窗口约束的是标记的**起始位置**，不是「标记整段落在前 20 个字符里」
    val markerStart = stripped.indexOf(LEGACY_SUMMARY_MARKER, ignoreCase = true)
    return markerStart in 0 until LEGACY_SUMMARY_MARKER_WINDOW
}

/** 按节点顺序列出疑似未纳管摘要的消息，附带其节点下标。 */
data class LegacySummaryCandidate(
    val nodeIndex: Int,
    val message: UIMessage,
    val charCount: Int,
)

/** 按节点顺序列出疑似未纳管摘要的消息；已标记为检查点的不算。 */
fun Conversation.legacySummaryCandidates(): List<LegacySummaryCandidate> =
    messageNodes.mapIndexedNotNull { index, node ->
        val message = node.currentMessage
        if (!message.looksLikeLegacySummary()) return@mapIndexedNotNull null
        LegacySummaryCandidate(
            nodeIndex = index,
            message = message,
            charCount = message.toText().length,
        )
    }

/**
 * 一次压缩要覆盖的节点范围：`(checkpointIndex, endIndex)`，两端的节点都保留。
 *
 * 压缩请求读取的是从第一条到 [endIndex] 的整段历史，上一份摘要本来就在这段输入里，
 * 所以新摘要天然包含它。起点因此只用来判断“还有没有新内容可压缩”，
 * 并决定扫描待处理工具调用的区间——固定取最后一个检查点，与它是否启用无关。
 */
internal data class CompressionRange(
    /** 最后一个检查点的下标（不论是否启用）；-1 表示还没有压缩过 */
    val checkpointIndex: Int,
    /** 压缩到该下标（不含）为止；其后的节点原样保留 */
    val endIndex: Int,
) {
    /** 起点之后没有可压缩的消息 */
    val isEmpty: Boolean get() = endIndex <= checkpointIndex + 1
}

internal fun List<MessageNode>.compressionRange(keepRecentMessages: Int): CompressionRange =
    CompressionRange(
        checkpointIndex = indexOfLast { it.currentMessage.isContextCheckpoint },
        endIndex = size - keepRecentMessages.coerceAtLeast(0),
    )
