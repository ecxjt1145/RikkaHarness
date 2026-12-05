package me.rerere.rikkahub.data.ai

import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class ContinuationHintTest {
    private val checkpoint = UIMessage.user("summary").copy(isContextCheckpoint = true)
    private val reply = UIMessage(role = MessageRole.ASSISTANT, parts = listOf(UIMessagePart.Text("working")))

    private fun UIMessage.texts() = parts.filterIsInstance<UIMessagePart.Text>().map { it.text }

    @Test
    fun `a trailing checkpoint tells the model to continue`() {
        val result = listOf(checkpoint).withContinuationHint()

        assertEquals(2, result.single().texts().size)
        assertEquals("summary", result.single().texts().first())
    }

    @Test
    fun `the hint stays once the continued reply follows the checkpoint`() {
        val result = listOf(checkpoint, reply, UIMessage.user("next")).withContinuationHint()

        assertEquals(2, result.first().texts().size)
        assertEquals(listOf(reply, result.last()), result.drop(1))
    }

    @Test
    fun `a checkpoint followed by a user message is left alone`() {
        val messages = listOf(checkpoint, UIMessage.user("next"))

        assertSame(messages, messages.withContinuationHint())
    }

    /**
     * 多条检查点同时注入时（limitContext 的输出），提示只加在最后一条后面，
     * 更早的检查点保持原样
     */
    @Test
    fun `only the last of several injected checkpoints gets the hint`() {
        val first = UIMessage.user("older summary").copy(isContextCheckpoint = true)
        val second = UIMessage.user("newest summary").copy(isContextCheckpoint = true)
        // limitContext 之后紧跟的是助手回复（一轮中途压缩的典型形状）
        val messages = listOf(first, second, reply, UIMessage.user("next"))

        val result = messages.withContinuationHint()

        assertEquals(1, result[0].texts().size)
        assertEquals("older summary", result[0].texts().single())
        assertEquals(2, result[1].texts().size)
        assertEquals("newest summary", result[1].texts().first())
        // 尾巴原样
        assertEquals(messages.drop(2), result.drop(2))
    }

    /**
     * 最后一条注入的检查点后面本来就是用户消息：不加提示
     */
    @Test
    fun `several injected checkpoints followed by a user message are left alone`() {
        val first = UIMessage.user("older summary").copy(isContextCheckpoint = true)
        val second = UIMessage.user("newest summary").copy(isContextCheckpoint = true)
        val messages = listOf(first, second, UIMessage.user("next"))

        assertSame(messages, messages.withContinuationHint())
    }

    @Test
    fun `messages without a checkpoint are left alone`() {
        val messages = listOf(UIMessage.user("hi"), reply)

        assertSame(messages, messages.withContinuationHint())
    }
}
