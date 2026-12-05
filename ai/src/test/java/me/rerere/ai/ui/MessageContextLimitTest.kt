package me.rerere.ai.ui

import me.rerere.ai.core.MessageRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageContextLimitTest {
    @Test
    fun `limitContext with limit 0 should return original list`() {
        val messages = createTestMessages(5)
        assertEquals(messages, messages.limitContext(0))
    }

    @Test
    fun `limitContext with negative limit should return original list`() {
        val messages = createTestMessages(5)
        assertEquals(messages, messages.limitContext(-1))
    }

    @Test
    fun `limitContext within limit should return original list`() {
        val messages = createTestMessages(10)
        assertEquals(messages, messages.limitContext(10))
    }

    @Test
    fun `limitContext with empty list should return empty list`() {
        assertEquals(emptyList<UIMessage>(), emptyList<UIMessage>().limitContext(5))
    }

    /**
     * limit 过小时无法构造滞回, 但至少不能崩溃, 也不能把上下文清空
     */
    @Test
    fun `limitContext with tiny limit should degrade gracefully`() {
        val all = createTestMessages(20)
        for (limit in 1..4) {
            for (size in (limit + 1)..20) {
                val result = all.subList(0, size).limitContext(limit)
                assertTrue(
                    "limit=$limit size=$size produced ${result.size} messages",
                    result.size in 1..limit
                )
                assertEquals(all.subList(size - result.size, size), result)
            }
        }
    }

    @Test
    fun `limitContext should drop to about half when limit is first exceeded`() {
        val messages = createTestMessages(11)
        val result = messages.limitContext(10)

        // limit=10 -> target=5, stride=5, startIndex=5
        assertEquals(6, result.size)
        assertEquals(messages.subList(5, 11), result)
    }

    /**
     * 核心性质: 同一级台阶内追加消息时截断起点必须保持不动, 否则请求前缀每轮都变, 提示词缓存必然失效
     */
    @Test
    fun `limitContext should keep the same start message while within one step`() {
        val all = createTestMessages(60)

        val startsWithinStep = (11..14).map { size ->
            all.subList(0, size).limitContext(10).first()
        }
        assertEquals(1, startsWithinStep.distinct().size)
        assertEquals(all[5], startsWithinStep.first())

        assertEquals(all[10], all.subList(0, 15).limitContext(10).first())
        assertEquals(all[10], all.subList(0, 19).limitContext(10).first())
        assertEquals(all[15], all.subList(0, 20).limitContext(10).first())
    }

    @Test
    fun `limitContext should never exceed the limit nor drop below the target`() {
        val all = createTestMessages(120)
        for (size in 11..120) {
            val result = all.subList(0, size).limitContext(10)
            assertTrue(
                "size=$size produced ${result.size} messages",
                result.size in 5..9
            )
            assertEquals(all.subList(size - result.size, size), result)
        }
    }

    @Test
    fun `limitContext should only truncate once per step`() {
        val all = createTestMessages(60)
        val distinctStarts = (11..60).map { size ->
            all.subList(0, size).limitContext(10).first()
        }.distinct()

        assertEquals(11, distinctStarts.size)
    }

    @Test
    fun `limitContext with executed tool at start should include corresponding tool call`() {
        val messages = listOf(
            UIMessage(role = MessageRole.USER, parts = listOf(UIMessagePart.Text("User message"))),
            UIMessage(
                role = MessageRole.ASSISTANT,
                parts = listOf(
                    UIMessagePart.Tool(
                        toolCallId = "call1",
                        toolName = "test_tool",
                        input = "{}",
                        output = emptyList()
                    )
                )
            ),
            UIMessage(
                role = MessageRole.ASSISTANT,
                parts = listOf(
                    UIMessagePart.Tool(
                        toolCallId = "call1",
                        toolName = "test_tool",
                        input = "{}",
                        output = listOf(UIMessagePart.Text("result"))
                    )
                )
            ),
            UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text("Final response")))
        )

        val result = messages.limitContext(3)
        assertEquals(messages, result)
    }

    @Test
    fun `limitContext with tool call at start should include corresponding user message`() {
        val messages = listOf(
            UIMessage(role = MessageRole.USER, parts = listOf(UIMessagePart.Text("Old query"))),
            UIMessage(role = MessageRole.USER, parts = listOf(UIMessagePart.Text("User query"))),
            UIMessage(
                role = MessageRole.ASSISTANT,
                parts = listOf(
                    UIMessagePart.Tool(
                        toolCallId = "call1",
                        toolName = "test_tool",
                        input = "{}",
                        output = emptyList()
                    )
                )
            ),
            UIMessage(
                role = MessageRole.ASSISTANT,
                parts = listOf(
                    UIMessagePart.Tool(
                        toolCallId = "call1",
                        toolName = "test_tool",
                        input = "{}",
                        output = listOf(UIMessagePart.Text("result"))
                    )
                )
            ),
            UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text("Final response")))
        )

        val result = messages.limitContext(4)
        assertEquals(messages.subList(1, 5), result)
    }

    @Test
    fun `limitContext injects every enabled checkpoint in order then the tail`() {
        val messages = createTestMessages(10).withCheckpointsAt(2, 6)

        // 两个都启用: 都注入, 最后一个同时作为截断点
        assertEquals(listOf(messages[2], messages[6]) + messages.subList(7, 10), messages.limitContext(0))
    }

    /**
     * 摘要是被压缩历史的唯一来源, 条数限制不能把它截掉
     */
    @Test
    fun `limitContext should keep the checkpoint when the limit truncates after it`() {
        val messages = createTestMessages(20).withCheckpointsAt(4)
        val result = messages.limitContext(10)

        // 检查点之后有 15 条: limit=10 -> startIndex=10, 即保留最后 5 条
        assertEquals(listOf(messages[4]) + messages.subList(15, 20), result)
    }

    @Test
    fun `limitContext should not count messages before the checkpoint against the limit`() {
        val messages = createTestMessages(30).withCheckpointsAt(24)

        assertEquals(messages.subList(24, 30), messages.limitContext(10))
    }

    /**
     * 停用的检查点只是摘要替身, 完全不发送; 它覆盖的原始消息照常发送
     */
    @Test
    fun `limitContext drops a disabled checkpoint but keeps the original history`() {
        val messages = createTestMessages(10).withCheckpointsAt(2).mapIndexed { index, message ->
            if (index == 2) message.copy(checkpointEnabled = false) else message
        }

        val expected = messages.filterNot { it.isContextCheckpoint }

        assertEquals(expected, messages.limitContext(0))
        assertEquals(expected, messages.limitContext(-1))
        // 停用的摘要本身绝不出现
        assertTrue(expected.none { it == messages[2] })
        assertEquals(9, expected.size)
    }

    /**
     * 早期启用、后期停用: 只注入启用的那条, 截断点也在它之后, 停用的那条不出现
     */
    @Test
    fun `limitContext injects the enabled checkpoint and skips the disabled one`() {
        val messages = createTestMessages(12)
            .withCheckpointsAt(2, 8)
            .mapIndexed { index, message ->
                if (index == 8) message.copy(checkpointEnabled = false) else message
            }

        val result = messages.limitContext(0)

        assertEquals(messages[2], result.first())
        // 下标 8 的停用检查点不在结果里
        assertTrue(result.none { it == messages[8] })
        // 头部只有一条检查点, 之后是 3..7 和 9..11
        assertEquals(listOf(messages[2]) + messages.subList(3, 8) + messages.subList(9, 12), result)
    }

    /**
     * 全部停用: 一条检查点都不发送, 原始消息全在
     */
    @Test
    fun `limitContext sends no checkpoint at all when every one is disabled`() {
        val messages = createTestMessages(12)
            .withCheckpointsAt(2, 8)
            .mapIndexed { index, message ->
                if (index == 2 || index == 8) message.copy(checkpointEnabled = false) else message
            }

        val result = messages.limitContext(0)

        assertTrue(result.none { it.isContextCheckpoint })
        assertEquals(messages.filterNot { it.isContextCheckpoint }, result)
        assertEquals(10, result.size)
    }

    /**
     * 条数限制只作用于截断点之后, 注入的检查点不占额度
     */
    @Test
    fun `limitContext never counts injected checkpoints against the limit`() {
        val messages = createTestMessages(40).withCheckpointsAt(2, 6)

        val result = messages.limitContext(10)

        // 头部固定两条检查点
        assertEquals(listOf(messages[2], messages[6]), result.take(2))
        // 尾巴仍按滞回策略截断, 不会超过 limit
        assertTrue("tail=${result.size - 2}", result.size - 2 <= 10)
        assertEquals(messages.last(), result.last())
    }

    private fun List<UIMessage>.withCheckpointsAt(vararg indices: Int): List<UIMessage> =
        mapIndexed { index, message -> message.copy(isContextCheckpoint = index in indices) }

    private fun createTestMessages(count: Int): List<UIMessage> = List(count) { index ->
        UIMessage(
            role = if (index % 2 == 0) MessageRole.USER else MessageRole.ASSISTANT,
            parts = listOf(UIMessagePart.Text("Message $index"))
        )
    }
}
