package me.rerere.rikkahub.data.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import me.rerere.rikkahub.utils.JsonInstant
import org.junit.Test
import kotlin.uuid.Uuid

class CompressionCheckpointTest {
    private fun checkpoint(summary: String = "summary", enabled: Boolean = true) = UIMessage
        .user(summary)
        .copy(isContextCheckpoint = true, checkpointEnabled = enabled)

    private fun message(text: String = "hi") = UIMessage.user(text)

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

        // 状态表：启用的检查点只要后面还有启用的就被覆盖，所以第一个是 OVERRIDDEN 而不是 ACTIVE
        assertEquals(
            listOf(CheckpointStatus.OVERRIDDEN, CheckpointStatus.DISABLED, CheckpointStatus.ACTIVE),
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
            listOf(CheckpointStatus.OVERRIDDEN, CheckpointStatus.OVERRIDDEN),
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
