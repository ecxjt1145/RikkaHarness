package me.rerere.rikkahub.data.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import me.rerere.rikkahub.utils.JsonInstant
import org.junit.Test
import kotlin.uuid.Uuid

class CompressionCheckpointTest {
    private fun checkpoint(summary: String = "summary", enabled: Boolean = true) = UIMessage
        .user(summary)
        .copy(isContextCheckpoint = true, checkpointEnabled = enabled)

    private fun message(text: String = "hi") = UIMessage.user(text)

    private fun userOf(text: String) = UIMessage(
        role = MessageRole.USER,
        parts = listOf(UIMessagePart.Text(text)),
    )

    private fun nodesOf(vararg messages: UIMessage) = messages.map { it.toMessageNode() }

    @Test
    fun `no checkpoint has no entries and no assembly index`() {
        val messages = listOf(message(), message(), message())

        assertTrue(messages.checkpointEntries().isEmpty())
        assertEquals(-1, messages.lastEnabledCheckpointIndex())
    }

    @Test
    fun `single enabled checkpoint is active and covers the nodes up to and including it`() {
        val messages = listOf(message(), message(), checkpoint(), message())

        val entries = messages.checkpointEntries()

        assertEquals(1, entries.size)
        assertEquals(CheckpointStatus.ACTIVE, entries.single().status)
        assertEquals(3, entries.single().coveredNodeCount)
        assertEquals("summary".length, entries.single().summaryCharCount)
        assertEquals(2, messages.lastEnabledCheckpointIndex())
    }

    @Test
    fun `middle checkpoint disabled keeps the first and third active`() {
        val messages = listOf(
            message(),
            checkpoint("a", enabled = true),
            message(),
            checkpoint("b", enabled = false),
            message(),
            checkpoint("c", enabled = true),
        )

        val entries = messages.checkpointEntries()

        // 状态表：启用的检查点只要后面还有启用的就是「已注入」而不是「生效 · 截断」
        assertEquals(
            listOf(CheckpointStatus.INJECTED, CheckpointStatus.DISABLED, CheckpointStatus.ACTIVE),
            entries.map { it.status },
        )
        assertEquals(1, entries.count { it.status == CheckpointStatus.ACTIVE })
        // 组装只从最后一个启用的检查点开始
        assertEquals(5, messages.lastEnabledCheckpointIndex())
    }

    @Test
    fun `all enabled leaves exactly one active entry and it is the last`() {
        val messages = listOf(
            checkpoint("a"),
            message(),
            checkpoint("b"),
            message(),
            checkpoint("c"),
        )

        val entries = messages.checkpointEntries()

        assertEquals(1, entries.count { it.status == CheckpointStatus.ACTIVE })
        assertEquals(CheckpointStatus.ACTIVE, entries.last().status)
        assertEquals(
            listOf(CheckpointStatus.INJECTED, CheckpointStatus.INJECTED),
            entries.dropLast(1).map { it.status },
        )
        assertEquals(4, messages.lastEnabledCheckpointIndex())
    }

    @Test
    fun `only the first checkpoint enabled means assembly starts at the first`() {
        val messages = listOf(
            checkpoint("a"),
            message(),
            checkpoint("b", enabled = false),
            message(),
            checkpoint("c", enabled = false),
        )

        val entries = messages.checkpointEntries()

        assertEquals(
            listOf(CheckpointStatus.ACTIVE, CheckpointStatus.DISABLED, CheckpointStatus.DISABLED),
            entries.map { it.status },
        )
        assertEquals(0, messages.lastEnabledCheckpointIndex())
    }

    @Test
    fun `all disabled has no assembly index`() {
        val messages = listOf(
            checkpoint("a", enabled = false),
            message(),
            checkpoint("b", enabled = false),
        )

        assertEquals(-1, messages.lastEnabledCheckpointIndex())
        assertTrue(messages.checkpointEntries().all { it.status == CheckpointStatus.DISABLED })
    }

    @Test
    fun `covered node counts sum to the nodes up to the last checkpoint`() {
        val mixes = listOf(
            listOf(true, true, true),
            listOf(true, false, true),
            listOf(false, false, false),
            listOf(true, false, false),
        )
        mixes.forEach { flags ->
            val messages = buildList {
                add(message())
                flags.forEachIndexed { index, enabled ->
                    add(checkpoint("s$index", enabled))
                    add(message())
                }
                add(message())
            }

            val total = messages.checkpointEntries().sumOf { it.coveredNodeCount }
            val lastCheckpointIndex = messages.indexOfLast { it.isContextCheckpoint }
            val nodesAfterLastCheckpoint = messages.size - 1 - lastCheckpointIndex

            assertEquals(messages.size - nodesAfterLastCheckpoint, total)
        }
    }

    @Test
    fun `compression range starts after the last checkpoint regardless of enabled state`() {
        // 0..1 消息，2 = A（启用），3..4 消息，5 = B（停用），6..7 消息
        val nodes = nodesOf(
            message(), message(),
            checkpoint("a", enabled = true),
            message(), message(),
            checkpoint("b", enabled = false),
            message(), message(),
        )

        val range = nodes.compressionRange(keepRecentMessages = 0)

        // 起点固定是最后一个检查点 B，即使它已停用：压缩请求会读 0..endIndex 的整段历史，
        // 新摘要天然包含 A 的摘要，不存在内容丢失
        assertEquals(5, range.checkpointIndex)
        assertEquals(8, range.endIndex)
        assertFalse(range.isEmpty)
        assertEquals(6..7, (range.checkpointIndex + 1) until range.endIndex)
    }

    @Test
    fun `compression range starts after the last checkpoint even when all are disabled`() {
        val nodes = nodesOf(
            message(),
            checkpoint("a", enabled = false),
            message(),
            checkpoint("b", enabled = false),
            message(),
        )

        val range = nodes.compressionRange(keepRecentMessages = 0)

        // 全部停用也锚定最后一个检查点：只有它之后的一条消息算新内容
        assertEquals(3, range.checkpointIndex)
        assertEquals(5, range.endIndex)
        assertFalse(range.isEmpty)
    }

    @Test
    fun `compression range is empty when nothing new follows the last checkpoint`() {
        val nodes = nodesOf(
            message(),
            checkpoint("a", enabled = true),
            message(),
            checkpoint("b", enabled = false),
        )

        // 保留最后一条消息后，最后一个检查点 B 之后没有可压缩的内容
        val range = nodes.compressionRange(keepRecentMessages = 1)

        assertEquals(3, range.checkpointIndex)
        assertEquals(3, range.endIndex)
        assertTrue(range.isEmpty)
    }

    @Test
    fun `disabling the last checkpoint and adding nothing leaves nothing to compress`() {
        // 会话以停用的检查点结尾，后面没有任何消息
        val nodes = nodesOf(
            message(),
            checkpoint("a", enabled = true),
            message(),
            checkpoint("b", enabled = false),
        )

        val range = nodes.compressionRange(keepRecentMessages = 0)

        assertEquals(3, range.checkpointIndex)
        assertEquals(4, range.endIndex)
        // 4 <= 3 + 1：直接再压缩一次会被判定为没有新内容，而不是把整段历史重新压一遍
        assertTrue(range.isEmpty)
    }

    @Test
    fun `covered excerpts are the first and last non-checkpoint messages of the range`() {
        val messages = listOf(
            message("before"),
            checkpoint("a"),
            message("first covered"),
            message("middle"),
            message("last covered"),
            checkpoint("b"),
            message("after"),
        )

        val entries = messages.checkpointEntries()

        // A 覆盖它前面的 before
        assertEquals("before", entries[0].coveredFirstExcerpt)
        assertEquals("before", entries[0].coveredLastExcerpt)
        // B 覆盖 A 之后到 B 之前的普通消息
        assertEquals("first covered", entries[1].coveredFirstExcerpt)
        assertEquals("last covered", entries[1].coveredLastExcerpt)
        assertEquals(MessageRole.USER, entries[1].coveredFirstRole)
    }

    @Test
    fun `a range containing only checkpoints yields null excerpts`() {
        // 两个相邻检查点：B 的覆盖区间里没有普通消息
        val messages = listOf(
            message("head"),
            checkpoint("a"),
            checkpoint("b"),
        )

        val entries = messages.checkpointEntries()

        assertNull(entries[1].coveredFirstExcerpt)
        assertNull(entries[1].coveredLastExcerpt)
    }

    @Test
    fun `excerpts are truncated to 60 chars plus an ellipsis`() {
        val long = "x".repeat(200)
        val messages = listOf(message(long), checkpoint("a"))

        val excerpt = messages.checkpointEntries().single().coveredFirstExcerpt!!

        assertEquals(COVERED_EXCERPT_MAX_LENGTH + 1, excerpt.length)
        assertEquals("x".repeat(60) + "…", excerpt)
    }

    @Test
    fun `a message without text falls back to a part marker`() {
        val imageOnly = UIMessage(
            role = MessageRole.USER,
            parts = listOf(
                UIMessagePart.Image(url = "file:///tmp/a.png"),
            ),
        )
        val messages = listOf(imageOnly, checkpoint("a"))

        assertEquals("[图片]", messages.checkpointEntries().single().coveredFirstExcerpt)
    }

    @Test
    fun `multiple text parts are joined with a single space`() {
        val multi = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(
                UIMessagePart.Text("first"),
                UIMessagePart.Text("second"),
            ),
        )
        val messages = listOf(multi, checkpoint("a"))

        assertEquals("first second", messages.checkpointEntries().single().coveredFirstExcerpt)
    }

    // ---- 未纳管的旧摘要识别 ----

    @Test
    fun `a user message starting with the marker is detected`() {
        assertTrue(userOf("$LEGACY_SUMMARY_MARKER\n\n## User Goals\nstuff").looksLikeLegacySummary())
    }

    @Test
    fun `a markdown heading before the marker is detected`() {
        // node #2 的真实形状：### 前缀
        assertTrue(userOf("### $LEGACY_SUMMARY_MARKER\n\n## User Goals").looksLikeLegacySummary())
    }

    @Test
    fun `nested quotes and leading newlines before the marker are detected`() {
        assertTrue(userOf("\n\n> > $LEGACY_SUMMARY_MARKER\n## Goals").looksLikeLegacySummary())
    }

    @Test
    fun `a marker at offset 25 after stripping is not detected`() {
        // 前缀 25 个字符，超出 20 的窗口
        val text = "x".repeat(25) + LEGACY_SUMMARY_MARKER

        assertFalse(userOf(text).looksLikeLegacySummary())
    }

    @Test
    fun `a normal message mentioning the marker mid sentence is not detected`() {
        // 本会话自己的那条消息：标记出现在 35 个字符之后
        val text = "先说明一下背景，然后再说：$LEGACY_SUMMARY_MARKER 这个东西"

        assertFalse(userOf(text).looksLikeLegacySummary())
    }

    @Test
    fun `an assistant message with the marker is not detected`() {
        val message = UIMessage(
            role = MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Text("$LEGACY_SUMMARY_MARKER\n## Goals")),
        )

        assertFalse(message.looksLikeLegacySummary())
    }

    @Test
    fun `an existing checkpoint is not a legacy candidate`() {
        val message = checkpoint("$LEGACY_SUMMARY_MARKER\nbody")

        assertFalse(message.looksLikeLegacySummary())
    }

    @Test
    fun `the marker matches case insensitively`() {
        assertTrue(userOf("[summary of PREVIOUS conversation]\nbody").looksLikeLegacySummary())
        assertTrue(userOf("[SuMmArY oF pReViOuS cOnVeRsAtIoN]\nbody").looksLikeLegacySummary())
    }

    @Test
    fun `legacy candidates are ordered by node index and exclude checkpoints`() {
        val conversation = Conversation(
            assistantId = Uuid.random(),
            messageNodes = nodesOf(
                userOf("$LEGACY_SUMMARY_MARKER\nfirst"),
                message("ordinary"),
                checkpoint("$LEGACY_SUMMARY_MARKER\nalready tagged"),
                userOf("### $LEGACY_SUMMARY_MARKER\nsecond"),
            ),
        )

        val candidates = conversation.legacySummaryCandidates()

        assertEquals(listOf(0, 3), candidates.map { it.nodeIndex })
        assertEquals(
            listOf("$LEGACY_SUMMARY_MARKER\nfirst", "### $LEGACY_SUMMARY_MARKER\nsecond"),
            candidates.map { it.message.toText() },
        )
        assertTrue(candidates.all { it.charCount > 0 })
    }

    @Test
    fun `adoption marks the message as a disabled checkpoint`() {
        // 服务层默认 enabled=false；这里在模型层验证同样的变换
        val original = userOf("$LEGACY_SUMMARY_MARKER\nbody")

        val adopted = original.copy(isContextCheckpoint = true, checkpointEnabled = false)

        assertTrue(adopted.isContextCheckpoint)
        assertFalse(adopted.checkpointEnabled)
        // 位置不变：仍是同一个 id，同一个节点
        assertEquals(original.id, adopted.id)
        assertEquals(original.parts, adopted.parts)
    }

    // ---- 新压缩自动停用旧检查点 ----

    @Test
    fun `inserting a new checkpoint disables every previously enabled checkpoint`() {
        val a = checkpoint("a")
        val b = checkpoint("b")
        val conversation = Conversation(
            assistantId = Uuid.random(),
            messageNodes = nodesOf(message("m0"), a, message("m1"), b, message("m2")),
        )

        val updated = conversation.insertContextCheckpoint(
            afterNodeId = conversation.messageNodes.last().id,
            summary = "c",
        )!!

        val checkpoints = updated.currentMessages.filter { it.isContextCheckpoint }
        assertEquals(3, checkpoints.size)
        // 旧的都被停用，只有新插入的启用
        assertEquals(listOf(false, false, true), checkpoints.map { it.checkpointEnabled })
        assertEquals("c", checkpoints.last().toText())
    }

    @Test
    fun `already disabled checkpoints stay disabled after inserting`() {
        val disabled = checkpoint("a", enabled = false)
        val conversation = Conversation(
            assistantId = Uuid.random(),
            messageNodes = nodesOf(message("m0"), disabled, message("m1")),
        )

        val updated = conversation.insertContextCheckpoint(
            afterNodeId = conversation.messageNodes.last().id,
            summary = "b",
        )!!

        val checkpoints = updated.currentMessages.filter { it.isContextCheckpoint }
        assertEquals(listOf(false, true), checkpoints.map { it.checkpointEnabled })
    }

    @Test
    fun `inserting a checkpoint leaves non-checkpoint nodes untouched`() {
        val a = checkpoint("a")
        val plain = message("plain")
        val conversation = Conversation(
            assistantId = Uuid.random(),
            messageNodes = nodesOf(message("m0"), a, plain, message("m2")),
        )

        val updated = conversation.insertContextCheckpoint(
            afterNodeId = conversation.messageNodes.last().id,
            summary = "b",
        )!!

        // 普通消息逐字不变
        val plainBefore = conversation.currentMessages.filterNot { it.isContextCheckpoint }
        val plainAfter = updated.currentMessages.filterNot { it.isContextCheckpoint }
        assertEquals(plainBefore, plainAfter)
        assertTrue(plainAfter.contains(plain))
    }

    @Test
    fun `the new checkpoint lands right after the target node and ids are preserved`() {
        val a = checkpoint("a")
        val conversation = Conversation(
            assistantId = Uuid.random(),
            messageNodes = nodesOf(message("m0"), a, message("m1")),
        )
        val targetId = conversation.messageNodes[1].id
        val idsBefore = conversation.messageNodes.map { it.id }

        val updated = conversation.insertContextCheckpoint(afterNodeId = targetId, summary = "b")!!

        // 原来的节点 id 一个不少，顺序不变
        assertEquals(idsBefore, updated.messageNodes.take(2).map { it.id } + updated.messageNodes.drop(3).map { it.id })
        // 新检查点紧跟在目标节点之后
        assertEquals("b", updated.messageNodes[2].currentMessage.toText())
        assertTrue(updated.messageNodes[2].currentMessage.isContextCheckpoint)
        assertTrue(updated.messageNodes[2].currentMessage.checkpointEnabled)
    }

    @Test
    fun `a sibling branch of a checkpoint node is not rewritten`() {
        val original = checkpoint("a")
        val sibling = UIMessage.user("other branch")
        val node = MessageNode(messages = listOf(original, sibling), selectIndex = 0)
        val conversation = Conversation(
            assistantId = Uuid.random(),
            messageNodes = listOf(node, MessageNode.of(message("m1"))),
        )

        val updated = conversation.insertContextCheckpoint(
            afterNodeId = conversation.messageNodes.last().id,
            summary = "b",
        )!!

        val rewritten = updated.messageNodes.first()
        // 选中的那条被停用
        assertFalse(rewritten.messages[0].checkpointEnabled)
        // 未选中的分支原样
        assertEquals(sibling, rewritten.messages[1])
        assertEquals(0, rewritten.selectIndex)
    }

    @Test
    fun `missing checkpointEnabled deserializes to true`() {
        // 用真实序列化结果去掉新字段，模拟升级前存下的会话
        val encoded = JsonInstant.encodeToString(checkpoint("old summary"))
        val legacy = Json.parseToJsonElement(encoded).jsonObject
            .filterKeys { it != "checkpointEnabled" }
        val json = JsonObject(legacy).toString()
        assertFalse(json.contains("checkpointEnabled"))

        val message = JsonInstant.decodeFromString<UIMessage>(json)

        assertTrue(message.isContextCheckpoint)
        assertTrue(message.checkpointEnabled)
        assertEquals(MessageRole.USER, message.role)
    }
}
