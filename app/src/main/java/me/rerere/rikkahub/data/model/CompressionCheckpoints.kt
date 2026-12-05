package me.rerere.rikkahub.data.model

import me.rerere.ai.ui.UIMessage

/** 压缩检查点在会话里的角色。状态是推导出来的，不落库。 */
enum class CheckpointStatus {
    /** 启用的最后一个检查点：真正决定发给模型的历史从哪里开始 */
    ACTIVE,

    /** 启用，但后面还有别的启用的检查点，已被覆盖 */
    OVERRIDDEN,

    /** 用户手动停用：不再截断历史 */
    DISABLED,
}

/** 压缩历史页展示一项检查点所需的全部信息。 */
data class CheckpointEntry(
    val message: UIMessage,
    val status: CheckpointStatus,
    /** 从上一个检查点之后（含本条检查点）到这里的节点数；第一条检查点算上它前面的全部节点 */
    val coveredNodeCount: Int,
    /** 摘要正文的字符数 */
    val summaryCharCount: Int,
)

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
        previousCheckpointIndex = index
        val status = when {
            !message.checkpointEnabled -> CheckpointStatus.DISABLED
            index == lastEnabledIndex -> CheckpointStatus.ACTIVE
            else -> CheckpointStatus.OVERRIDDEN
        }
        CheckpointEntry(
            message = message,
            status = status,
            coveredNodeCount = covered,
            summaryCharCount = message.toText().length,
        )
    }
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
