package me.rerere.rikkahub.data.ai.tools

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 「历史渗透」：只搜当前会话被压缩截断的消息。 */
class HistorySearchToolTest {
    private fun message(text: String, role: MessageRole = MessageRole.USER) = UIMessage(
        role = role,
        parts = listOf(UIMessagePart.Text(text)),
    )

    private fun checkpoint(text: String = "summary", enabled: Boolean = true) = UIMessage(
        role = MessageRole.USER,
        parts = listOf(UIMessagePart.Text(text)),
    ).copy(isContextCheckpoint = true, checkpointEnabled = enabled)

    @Test
    fun `scope is the messages before the last enabled checkpoint`() {
        val messages = listOf(
            message("one"),
            checkpoint("cp1"),
            message("two"),
            checkpoint("cp2", enabled = false),
            message("three"),
            checkpoint("cp3"),
            message("four"),
        )

        val entries = compressedHistoryEntries(messages)

        assertEquals(listOf(0, 2, 4), entries.map { it.position })
        assertEquals(listOf("one", "two", "three"), entries.map { it.message.toText() })
    }

    @Test
    fun `no enabled checkpoint means nothing is compressed`() {
        val messages = listOf(
            message("one"),
            checkpoint("cp", enabled = false),
            message("two"),
        )

        assertTrue(compressedHistoryEntries(messages).isEmpty())
    }

    @Test
    fun `disabled checkpoint at the end reopens the history before it`() {
        val messages = listOf(
            message("one"),
            checkpoint("cp1"),
            message("two"),
            checkpoint("cp2", enabled = false),
            message("three"),
        )

        // 只有 cp1 启用：cp1 之前算被截断，cp1 之后（含停用的 cp2 之后的）都在上下文里
        val entries = compressedHistoryEntries(messages)

        assertEquals(listOf(0), entries.map { it.position })
    }

    @Test
    fun `search only looks at compressed messages and requires all keywords`() {
        val messages = listOf(
            message("我最喜欢的颜色是蓝色，住在杭州", role = MessageRole.USER),
            message("记下了：蓝色和杭州", role = MessageRole.ASSISTANT),
            checkpoint("summary"),
            message("蓝色杭州 visible"),
            message("unrelated", role = MessageRole.ASSISTANT),
        )

        val result = searchCompressedHistory(messages, "蓝色 杭州", limit = 10)

        assertEquals(2, result.scopeMessages)
        assertEquals(2, result.totalMatches)
        assertEquals(listOf(0, 1), result.hits.map { it.position })
        assertTrue(result.hits.first().snippet.contains("[蓝色]"))
        assertTrue(result.hits.first().snippet.contains("[杭州]"))
        assertEquals(MessageRole.USER, result.hits.first().role)
    }

    @Test
    fun `search matches case-insensitively and keeps the latest hits when over limit`() {
        val messages = listOf(
            message("Favorite color is Blue", role = MessageRole.USER),
            checkpoint("summary"),
            message("BLUE again"),
            message("blue third"),
        )

        val result = searchCompressedHistory(messages, "blue", limit = 10)
        assertEquals(1, result.totalMatches)
        assertEquals(0, result.hits.single().position)

        val many = listOf(
            message("apple 1"),
            message("apple 2"),
            message("apple 3"),
            checkpoint("summary"),
            message("apple 4 visible"),
        )
        val limited = searchCompressedHistory(many, "apple", limit = 2)
        assertEquals(3, limited.totalMatches)
        assertEquals(3, limited.scopeMessages)
        assertEquals(listOf(1, 2), limited.hits.map { it.position })
    }

    @Test
    fun `tool returns scope count and matches as json`() = runTest {
        val messages = listOf(
            message("我的生日是三月五号"),
            checkpoint("summary"),
            message("当前对话"),
        )
        val tool = createHistorySearchTool { messages }

        val output = tool.execute(Json.parseToJsonElement("""{"query":"生日"}"""))
        val text = (output.single() as UIMessagePart.Text).text
        val json = Json.parseToJsonElement(text).jsonObject

        assertEquals("1", json["scope_messages"]!!.jsonPrimitive.content)
        assertEquals("1", json["total_matches"]!!.jsonPrimitive.content)
        val match = json["matches"]!!.jsonArray.single().jsonObject
        assertEquals("0", match["position"]!!.jsonPrimitive.content)
        assertTrue(match["snippet"]!!.jsonPrimitive.content.contains("[生日]"))
    }

    @Test
    fun `tool reports empty scope when nothing has been compressed yet`() = runTest {
        val tool = createHistorySearchTool { listOf(message("hello"), message("world")) }

        val output = tool.execute(Json.parseToJsonElement("""{"query":"hello"}"""))
        val json = Json.parseToJsonElement((output.single() as UIMessagePart.Text).text).jsonObject

        assertEquals("0", json["scope_messages"]!!.jsonPrimitive.content)
        assertEquals("0", json["total_matches"]!!.jsonPrimitive.content)
        assertFalse(json["note"]!!.jsonPrimitive.content.isBlank())
    }
}
