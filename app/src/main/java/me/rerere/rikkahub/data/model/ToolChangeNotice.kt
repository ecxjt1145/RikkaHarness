package me.rerere.rikkahub.data.model

import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import kotlin.uuid.Uuid

/**
 * 工具上下文与工具变化通知。
 *
 * 设计要点：**工具上下文（[UIMessage.toolSnapshot]）是唯一标准**，通知只是它的展示形态。
 *
 * - 快照挂在用户消息上，不在会话配置里，所以改助手设置、切模型、重建配置都不会把它冲掉。
 * - 基线永远是「上一条用户消息的快照」，不是「这条消息上一次的快照」。
 *   这样重新生成 B 时算的是 A → 新B 的差异，而不是 旧B → 新B。
 * - 通知正文也挂在同一条用户消息上，天然跟着这一轮走：重生成会重算，
 *   删除消息会一起删掉，不存在悬空的独立节点。
 */

/** 通知正文的固定开头，模型据此认出这是一条工具清单变更说明。 */
internal const val TOOL_CHANGE_NOTICE_HEADER = "[Tool list changed]"

/**
 * 生成通知正文。只列出差异，[added] / [removed] 为空的那一行直接省略。
 * 正文是英文，和其他注入文本保持一致。
 */
internal fun buildToolChangeNoticeText(
    added: Collection<String>,
    removed: Collection<String>,
): String = buildString {
    appendLine(TOOL_CHANGE_NOTICE_HEADER)
    if (added.isNotEmpty()) {
        appendLine("Added: " + added.sorted().joinToString(", ") { "`$it`" })
    }
    if (removed.isNotEmpty()) {
        appendLine("Removed: " + removed.sorted().joinToString(", ") { "`$it`" })
    }
    appendLine()
    appendLine("Only the tools in your current tool list can be called. A tool that")
    appendLine("disappeared was not necessarily broken — it may have been switched off")
    append("in Tool Management, or unpinned by a diffusion lifecycle rule.")
}

/**
 * 截至 [beforeMessageId]（不含）时，模型看到的工具清单 —— 也就是上一条用户消息的快照。
 *
 * 只看用户消息，不看通知：通知是从快照算出来的，拿它当基线会让重新生成
 * 变成「旧B → 新B」，丢掉 A 这一轮的真实上下文。
 *
 * 一条快照都没有时退回 [ConversationConfig.initialToolSnapshot]（老会话兼容）。
 */
internal fun Conversation.baselineToolNamesBefore(beforeMessageId: Uuid?): List<String> {
    val limit = beforeMessageId
        ?.let { id -> messageNodes.indexOfFirst { it.currentMessage.id == id } }
        ?.takeIf { it >= 0 }
        ?: messageNodes.size
    for (index in (limit - 1) downTo 0) {
        val message = messageNodes[index].currentMessage
        if (message.role == MessageRole.USER && message.toolSnapshot.isNotEmpty()) {
            return message.toolSnapshot
        }
    }
    return config?.initialToolSnapshot.orEmpty()
}

/**
 * 把这条消息这一轮的工具上下文写上去，并据此重算通知。
 *
 * 快照每次都覆盖成当前清单：重新生成时工具可能又变了，这一轮真正看到的就是新清单。
 * 基线取上一条用户消息的快照，所以算出来的是「上一轮 → 这一轮」的真实差异。
 */
internal fun Conversation.withToolChangeContext(
    messageId: Uuid,
    currentToolNames: Collection<String>,
): Conversation {
    val index = messageNodes.indexOfFirst { it.currentMessage.id == messageId }
    if (index == -1) return this
    val node = messageNodes[index]
    val message = node.currentMessage
    val sorted = currentToolNames.distinct().sorted()
    val baseline = baselineToolNamesBefore(messageId).toSet()
    val notice = if (baseline.isEmpty() || baseline == sorted.toSet()) {
        ""
    } else {
        buildToolChangeNoticeText(sorted - baseline, baseline - sorted.toSet())
    }
    if (message.toolSnapshot == sorted && message.toolChangeNotice == notice) return this
    return upsertMessage(node.id, message.copy(toolSnapshot = sorted, toolChangeNotice = notice))
}

/**
 * 把通知正文并进用户消息的正文里发给模型。
 *
 * 放进同一条消息而不是单独一条：多数服务端要求角色交替，
 * 两条连续的 user 会被拒绝或被合并，行为不可控。
 */
internal fun List<UIMessage>.withToolChangeNotices(): List<UIMessage> = map { message ->
    if (message.toolChangeNotice.isEmpty()) {
        message
    } else {
        message.copy(
            parts = listOf<UIMessagePart>(UIMessagePart.Text(message.toolChangeNotice)) + message.parts
        )
    }
}

/** 会话里最后一条用户消息的 id（不是节点 id）；没有时返回 null。 */
internal fun Conversation.lastUserMessageId(): Uuid? =
    messageNodes.lastOrNull { it.currentMessage.role == MessageRole.USER }?.currentMessage?.id

/**
 * 截至 [beforeNodeId]（不含）的最后一条用户消息 id（不是节点 id）；没有时返回 null。
 * 重新生成较早的消息时，快照要写在**被重新生成的那一轮**上，而不是会话末尾。
 */
internal fun Conversation.lastUserMessageIdBefore(beforeNodeId: Uuid?): Uuid? {
    val limit = beforeNodeId
        ?.let { id -> messageNodes.indexOfFirst { it.id == id } }
        ?.takeIf { it >= 0 }
        ?: messageNodes.size
    return messageNodes.subList(0, limit)
        .lastOrNull { it.currentMessage.role == MessageRole.USER }
        ?.currentMessage?.id
}
