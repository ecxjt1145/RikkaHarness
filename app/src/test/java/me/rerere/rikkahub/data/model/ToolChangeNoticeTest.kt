package me.rerere.rikkahub.data.model

import me.rerere.ai.core.MessageRole
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.datastore.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class ToolChangeNoticeTest {
    private fun message(text: String = "hi", role: MessageRole = MessageRole.USER) =
        UIMessage(role = role, parts = listOf(UIMessagePart.Text(text)))

    private fun conversation(
        nodes: List<MessageNode> = emptyList(),
        config: ConversationConfig? = ConversationConfig(),
    ) = Conversation(
        assistantId = Uuid.random(),
        messageNodes = nodes,
        config = config,
    )

    /** 模拟一次发送：追加用户消息，然后写入这一轮的工具上下文。 */
    private fun Conversation.send(text: String, tools: List<String>): Conversation {
        val user = message(text)
        val appended = copy(messageNodes = messageNodes + user.toMessageNode())
        return appended.withToolChangeContext(user.id, tools)
    }

    private fun Conversation.lastUser() = messageNodes.last().currentMessage

    // ---- 工具上下文是唯一标准 ----

    @Test
    fun `the first turn records a snapshot but emits no notice`() {
        val conversation = conversation().send("first", listOf("a"))

        assertEquals(listOf("a"), conversation.lastUser().toolSnapshot)
        assertEquals("", conversation.lastUser().toolChangeNotice)
    }

    @Test
    fun `a tool added between turns is reported on the next turn`() {
        val conversation = conversation()
            .send("first", listOf("a"))
            .send("second", listOf("a", "b"))

        val notice = conversation.lastUser().toolChangeNotice
        assertTrue(notice.contains("Added: `b`"))
        assertFalse(notice.contains("Removed:"))
        assertEquals(listOf("a", "b"), conversation.lastUser().toolSnapshot)
    }

    @Test
    fun `a tool removed between turns is reported on the next turn`() {
        val conversation = conversation()
            .send("first", listOf("a", "b"))
            .send("second", listOf("a"))

        assertTrue(conversation.lastUser().toolChangeNotice.contains("Removed: `b`"))
    }

    @Test
    fun `an unchanged tool list emits no notice`() {
        val conversation = conversation()
            .send("first", listOf("a", "b"))
            .send("second", listOf("b", "a"))

        assertEquals("", conversation.lastUser().toolChangeNotice)
    }

    // ---- 基线只认上一条用户消息，不认通知 ----

    @Test
    fun `the baseline is the previous user message snapshot`() {
        val conversation = conversation()
            .send("first", listOf("a"))
            .send("second", listOf("a", "b"))
        val second = conversation.lastUser()

        assertEquals(listOf("a"), conversation.baselineToolNamesBefore(second.id))
    }

    @Test
    fun `the baseline never comes from the notice text of the same turn`() {
        // A(a,b,c) -> B(a,b, 提示已移除 c)，此时把工具改成 b,c 再重新生成 B
        val conversation = conversation()
            .send("A", listOf("a", "b", "c"))
            .send("B", listOf("a", "b"))
        val b = conversation.lastUser()
        assertTrue(b.toolChangeNotice.contains("Removed: `c`"))

        // 重新生成 B：基线必须是 A 的 a,b,c，而不是 B 自己的 a,b
        assertEquals(listOf("a", "b", "c"), conversation.baselineToolNamesBefore(b.id))

        val regenerated = conversation.withToolChangeContext(b.id, listOf("b", "c"))
        val notice = regenerated.lastUser().toolChangeNotice

        // A -> 新B 的真实差异：a 没了，c 一直都在（本来就在 A 里）
        assertTrue(notice.contains("Removed: `a`"))
        assertFalse(notice.contains("Added: `c`"))
        assertFalse(notice.contains("Removed: `c`"))
        assertEquals(listOf("b", "c"), regenerated.lastUser().toolSnapshot)
    }

    @Test
    fun `regenerating with unchanged tools keeps the same notice`() {
        val conversation = conversation()
            .send("A", listOf("a", "b"))
            .send("B", listOf("a"))

        val again = conversation.withToolChangeContext(conversation.lastUser().id, listOf("a"))

        assertSame(conversation, again)
    }

    @Test
    fun `the snapshot always follows the latest request, not the original send`() {
        val conversation = conversation()
            .send("A", listOf("a"))
            .send("B", listOf("a"))
        val b = conversation.lastUser()

        // 重新生成时工具又变了，这一轮真正看到的是新清单
        val regenerated = conversation.withToolChangeContext(b.id, listOf("a", "z"))

        assertEquals(listOf("a", "z"), regenerated.lastUser().toolSnapshot)
        assertTrue(regenerated.lastUser().toolChangeNotice.contains("Added: `z`"))
    }

    @Test
    fun `a later turn builds on the regenerated snapshot`() {
        val conversation = conversation()
            .send("A", listOf("a"))
            .send("B", listOf("a"))
        val b = conversation.lastUser()
        val regenerated = conversation.withToolChangeContext(b.id, listOf("a", "z"))

        // 接着 C：基线是 B 更新后的快照，所以不该再报 z
        val next = regenerated.send("C", listOf("a", "z"))

        assertEquals("", next.lastUser().toolChangeNotice)
    }

    @Test
    fun `baseline falls back to the config snapshot for conversations without one`() {
        val user = message("hello")
        val conversation = conversation(
            nodes = listOf(user.toMessageNode()),
            config = ConversationConfig(initialToolSnapshot = listOf("legacy")),
        )

        assertEquals(listOf("legacy"), conversation.baselineToolNamesBefore(user.id))
    }

    @Test
    fun `an empty history means no baseline at all`() {
        assertTrue(conversation().baselineToolNamesBefore(null).isEmpty())
    }

    // ---- 通知跟着消息走 ----

    @Test
    fun `the notice survives a config rebuild because it lives on the message`() {
        val conversation = conversation()
            .send("A", listOf("a"))
            .send("B", listOf("a", "b"))
            .copy(config = ConversationConfig(initialToolSnapshot = emptyList()))

        assertTrue(conversation.lastUser().toolChangeNotice.contains("Added: `b`"))
        assertEquals(listOf("a"), conversation.baselineToolNamesBefore(conversation.lastUser().id))
    }

    @Test
    fun `deleting the message deletes the notice with it`() {
        val conversation = conversation()
            .send("A", listOf("a"))
            .send("B", listOf("a", "b"))
        val withoutLast = conversation.copy(messageNodes = conversation.messageNodes.dropLast(1))

        // 通知不在任何独立节点上，删掉消息就一起没了
        assertTrue(withoutLast.messageNodes.none { it.currentMessage.toolChangeNotice.isNotEmpty() })
        // 剩下的 A 仍然保留自己那一轮的快照
        assertEquals(1, withoutLast.messageNodes.size)
        assertEquals(listOf("a"), withoutLast.messageNodes.single().currentMessage.toolSnapshot)
    }

    @Test
    fun `an assistant update keeps the config snapshot and the diffusion log`() {
        val event = me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionChangeEvent(
            name = "foo",
            mounted = true,
            actor = me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionChangeActor.MODEL,
        )
        val conversation = conversation(
            nodes = listOf(message("hello").toMessageNode()),
            config = ConversationConfig(
                initialToolSnapshot = listOf("a", "b"),
                diffusionChangeLog = listOf(event),
            ),
        )

        val updated = conversation.withAssistantUpdate(Assistant(), Settings())

        assertEquals(listOf("a", "b"), updated.config?.initialToolSnapshot)
        assertEquals(listOf(event), updated.config?.diffusionChangeLog)
    }

    // ---- 发给模型 ----

    @Test
    fun `the notice is merged into the user message parts, not a separate message`() {
        val conversation = conversation()
            .send("A", listOf("a"))
            .send("B", listOf("a", "b"))

        val sent = conversation.currentMessages.withToolChangeNotices()

        // 消息条数不变：没有额外的 user 消息插进来
        assertEquals(conversation.currentMessages.size, sent.size)
        val last = sent.last()
        assertEquals(2, last.parts.size)
        assertTrue((last.parts[0] as UIMessagePart.Text).text.startsWith(TOOL_CHANGE_NOTICE_HEADER))
        assertTrue((last.parts[1] as UIMessagePart.Text).text == "B")
    }

    @Test
    fun `a message without a notice is passed through untouched`() {
        val conversation = conversation().send("A", listOf("a"))

        val sent = conversation.currentMessages.withToolChangeNotices()

        assertSame(conversation.currentMessages.single(), sent.single())
    }

    // ---- 文案与持久化 ----

    @Test
    fun `the notice body omits an empty side and keeps the guidance`() {
        val onlyAdded = buildToolChangeNoticeText(added = setOf("x"), removed = emptySet())
        assertTrue(onlyAdded.contains("Added: `x`"))
        assertFalse(onlyAdded.contains("Removed:"))

        val onlyRemoved = buildToolChangeNoticeText(added = emptySet(), removed = setOf("y"))
        assertTrue(onlyRemoved.contains("Removed: `y`"))
        assertFalse(onlyRemoved.contains("Added:"))

        assertTrue(onlyRemoved.startsWith(TOOL_CHANGE_NOTICE_HEADER))
        assertTrue(onlyRemoved.contains("Tool Management"))
    }

    @Test
    fun `the snapshot and the notice survive serialization`() {
        val original = message("hi").copy(
            toolSnapshot = listOf("a", "b"),
            toolChangeNotice = buildToolChangeNoticeText(setOf("b"), setOf("a")),
        )

        val roundTripped = me.rerere.rikkahub.utils.JsonInstant
            .decodeFromString<UIMessage>(me.rerere.rikkahub.utils.JsonInstant.encodeToString(original))

        assertEquals(listOf("a", "b"), roundTripped.toolSnapshot)
        assertEquals(original.toolChangeNotice, roundTripped.toolChangeNotice)
    }

    @Test
    fun `a reloaded conversation still has a usable baseline`() {
        val conversation = conversation()
            .send("A", listOf("a"))
            .send("B", listOf("a", "b"))
        val b = conversation.lastUser()

        val reloaded = me.rerere.rikkahub.utils.JsonInstant
            .decodeFromString<Conversation>(me.rerere.rikkahub.utils.JsonInstant.encodeToString(conversation))

        assertEquals(listOf("a"), reloaded.baselineToolNamesBefore(b.id))
        assertTrue(reloaded.lastUser().toolChangeNotice.isNotEmpty())
    }

    @Test
    fun `a different tool set produces a different notice`() {
        val first = conversation().send("A", listOf("a")).send("B", listOf("a", "b"))
        val second = conversation().send("A", listOf("a")).send("B", listOf("a", "c"))

        assertNotEquals(first.lastUser().toolChangeNotice, second.lastUser().toolChangeNotice)
    }
}
