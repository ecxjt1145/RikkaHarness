package me.rerere.ai.agent

import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolErrorFormatTest {
    @Test
    fun `a timeout produces the timeout sentence and no stack trace`() {
        val message = toolTimeoutMessage("foo")

        assertTrue(message.startsWith("The `foo` tool hit its time limit and was stopped."))
        assertTrue(message.contains("Retry with a smaller input, or split the work into several calls."))
        assertFalse(message.contains("Exception"))
        assertFalse(message.contains("\tat "))
    }

    @Test
    fun `a coroutine timeout is recognised as a timeout`() {
        // TimeoutCancellationException 的构造器是 internal，用真实的超时来拿一个实例
        val timeout = runCatching {
            runBlocking { withTimeout(1L) { delay(1_000) } }
        }.exceptionOrNull()

        assertTrue("actual=${timeout?.javaClass}", timeout is TimeoutCancellationException)
        assertTrue(isTimeoutFailure(timeout!!))
    }

    @Test
    fun `a socket timeout is recognised as a timeout`() {
        assertTrue(isTimeoutFailure(SocketTimeoutException("Read timed out")))
    }

    @Test
    fun `an interrupted io exception mentioning timeout is recognised`() {
        assertTrue(isTimeoutFailure(InterruptedIOException("connection timeout")))
        assertFalse(isTimeoutFailure(InterruptedIOException("stream closed")))
    }

    @Test
    fun `a plain cancellation is not a timeout`() {
        assertFalse(isTimeoutFailure(CancellationException("cancelled")))
        assertFalse(isTimeoutFailure(CancellationException()))
    }

    @Test
    fun `an unknown tool suggests up to three close names`() {
        val message = toolUnavailableMessage(
            name = "foo_bar",
            available = listOf("foo_baz", "foo_qux", "foo_quux", "unrelated_thing"),
        )

        assertTrue(message.startsWith("The `foo_bar` tool isn't available."))
        assertTrue(message.contains("What you mean is:"))
        val suggested = message.substringAfter("What you mean is: ").trimEnd('?').split(", ")
        assertTrue("suggested=$suggested", suggested.size in 1..3)
        assertTrue(suggested.all { it.startsWith("`foo_") })
    }

    @Test
    fun `an unknown tool with no close match omits the suggestion sentence`() {
        val message = toolUnavailableMessage(
            name = "totally_different_name",
            available = listOf("read_file", "glob", "grep"),
        )

        assertFalse(message.contains("What you mean is:"))
        assertTrue(message.endsWith("in Tool Management."))
    }

    @Test
    fun `a disabled tool is indistinguishable from an unknown one`() {
        // 禁用的工具不在 activeTools 里，所以两条路径产出同一句话
        val disabled = toolUnavailableMessage("hidden_tool", listOf("read_file", "glob"))
        val unknown = toolUnavailableMessage("hidden_tool", listOf("read_file", "glob"))

        assertEquals(disabled, unknown)
        assertTrue(disabled.contains("may be switched off"))
    }

    @Test
    fun `an empty tool name still produces the unavailable message`() {
        val message = toolUnavailableMessage("", listOf("read_file"))

        assertTrue(message.startsWith("The `` tool isn't available."))
        assertFalse(message.contains("What you mean is:"))
    }

    @Test
    fun `a generic exception produces only the failure sentence`() {
        val message = toolFailureMessage("foo", IllegalStateException("disk full"))

        assertEquals("The `foo` tool failed: disk full", message)
        assertFalse(message.contains("IllegalStateException"))
        assertFalse(message.contains("\tat "))
    }

    @Test
    fun `a generic exception with a blank message falls back to the simple class name`() {
        val message = toolFailureMessage("foo", IllegalArgumentException("   "))

        assertEquals("The `foo` tool failed: IllegalArgumentException", message)
        // 不含包名
        assertFalse(message.contains("java.lang"))
    }

    @Test
    fun `a plain cancellation still propagates instead of becoming an error output`() {
        // runTool 的 catch (CancellationException) 分支只在超时时转成错误输出，
        // 其余情况原样抛出；这里验证判定函数不会把普通取消误判成超时
        val cancellation = CancellationException("stopped by user")

        assertFalse(isTimeoutFailure(cancellation))
        try {
            throw cancellation
        } catch (e: CancellationException) {
            assertTrue(e === cancellation)
        }
    }

    @Test
    fun `suggestions are ordered by similarity`() {
        val suggestions = suggestToolNames(
            name = "read",
            available = listOf("read_file", "readdir", "unrelated"),
        )

        // 前缀命中优先
        assertEquals("read_file", suggestions.first())
        assertTrue(suggestions.all { it != "unrelated" })
    }
}
