package me.rerere.rikkahub.data.ai.tools.diffusion

import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.utils.JsonInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiffusionChangeLogTest {
    private fun unmount(name: String, reason: String) = DiffusionAutoUnmount(
        ref = DiffusionEntryRef("local", name, name),
        name = name,
        reason = reason,
        at = 0,
    )

    @Test
    fun `a model mount records one MODEL event`() {
        val events = mountEvents(name = "foo", wasMounted = false, autoUnmounted = emptyList())

        assertEquals(1, events.size)
        assertEquals("foo", events.single().name)
        assertTrue(events.single().mounted)
        assertEquals(DiffusionChangeActor.MODEL, events.single().actor)
        assertNull(events.single().reason)
    }

    @Test
    fun `mounting an already mounted tool records nothing`() {
        assertTrue(mountEvents(name = "foo", wasMounted = true, autoUnmounted = emptyList()).isEmpty())
    }

    @Test
    fun `a model unmount records MODEL only when it actually changed`() {
        assertEquals(
            DiffusionChangeActor.MODEL,
            unmountEvents(name = "foo", changed = true).single().actor,
        )
        assertTrue(unmountEvents(name = "foo", changed = false).isEmpty())
    }

    @Test
    fun `a preset auto-unmount is recorded as PRESET and keeps the raw reason`() {
        val events = mountEvents(
            name = "target",
            wasMounted = false,
            autoUnmounted = listOf(unmount("bar", "idle_timeout"), unmount("baz", "mounted:target")),
        )

        // 第一条是模型挂载，后面两条是预设连带卸载
        assertEquals(3, events.size)
        assertEquals(DiffusionChangeActor.MODEL, events[0].actor)
        assertEquals(DiffusionChangeActor.PRESET, events[1].actor)
        assertEquals("idle_timeout", events[1].reason)
        assertEquals("mounted:target", events[2].reason)
        assertFalse(events[1].mounted)
    }

    @Test
    fun `a catalogue drop is recorded as CATALOG`() {
        val events = catalogDropEvents(listOf("gone"))

        assertEquals(1, events.size)
        assertEquals(DiffusionChangeActor.CATALOG, events.single().actor)
        assertFalse(events.single().mounted)
    }

    @Test
    fun `a user toggle survives serialization and merges into a new session`() {
        val userEvent = DiffusionChangeEvent(
            name = "manual",
            mounted = true,
            actor = DiffusionChangeActor.USER,
            at = 1_000,
        )
        val encoded = JsonInstant.encodeToString(listOf(userEvent))
        val decoded = JsonInstant.decodeFromString<List<DiffusionChangeEvent>>(encoded)

        // 合并进新会话的初始日志：内容一致
        assertEquals(listOf(userEvent), decoded)
        assertEquals(DiffusionChangeActor.USER, decoded.single().actor)

        // 之后再追加模型事件，用户事件仍在最前
        val merged = decoded.appended(
            DiffusionChangeEvent(name = "later", mounted = false, actor = DiffusionChangeActor.MODEL, at = 2_000)
        )
        assertEquals(listOf("manual", "later"), merged.map { it.name })
    }

    @Test
    fun `the log caps at twenty and drops the oldest first`() {
        var log = emptyList<DiffusionChangeEvent>()
        repeat(25) { index ->
            log = log.appended(
                DiffusionChangeEvent(name = "t$index", mounted = true, actor = DiffusionChangeActor.MODEL)
            )
        }

        assertEquals(DIFFUSION_CHANGE_LOG_LIMIT, log.size)
        assertEquals("t5", log.first().name)
        assertEquals("t24", log.last().name)
    }

    @Test
    fun `the report section uses human wording and never leaks raw reason codes`() {
        val events = listOf(
            DiffusionChangeEvent("foo", mounted = true, actor = DiffusionChangeActor.MODEL),
            DiffusionChangeEvent("bar", mounted = false, actor = DiffusionChangeActor.PRESET, reason = "idle_timeout"),
            DiffusionChangeEvent("baz", mounted = true, actor = DiffusionChangeActor.USER),
            DiffusionChangeEvent(
                "qux",
                mounted = false,
                actor = DiffusionChangeActor.PRESET,
                reason = "mounted:foo",
            ),
            DiffusionChangeEvent("gone", mounted = false, actor = DiffusionChangeActor.CATALOG),
        )

        val section = buildRecentChangesSection(events)!!

        assertTrue(section.startsWith("Recent changes:"))
        assertTrue(section.contains("+ `foo` (you)"))
        assertTrue(section.contains("- `bar` (preset: idle window elapsed)"))
        assertTrue(section.contains("+ `baz` (user)"))
        assertTrue(section.contains("- `qux` (preset: another tool was mounted)"))
        assertTrue(section.contains("- `gone` (no longer in the catalogue)"))

        // 原始 code 绝不出现
        assertFalse(section.contains("idle_timeout"))
        assertFalse(section.contains("mounted:foo"))
        assertFalse(section.contains("model_change"))
    }

    @Test
    fun `an empty log produces no section`() {
        assertNull(buildRecentChangesSection(emptyList()))
    }

    @Test
    fun `a turn count preset reason is worded without the raw code`() {
        val event = DiffusionChangeEvent(
            "t",
            mounted = false,
            actor = DiffusionChangeActor.PRESET,
            reason = "turn_count",
        )

        assertEquals("- `t` (preset: turn limit reached)", event.reportLine())
    }

    @Test
    fun `a model change preset reason is worded without the raw code`() {
        val event = DiffusionChangeEvent(
            "t",
            mounted = false,
            actor = DiffusionChangeActor.PRESET,
            reason = "model_change",
        )

        assertEquals("- `t` (preset: model switched)", event.reportLine())
    }

    @Test
    fun `an unknown preset reason falls back to the generic phrase`() {
        val event = DiffusionChangeEvent(
            "t",
            mounted = false,
            actor = DiffusionChangeActor.PRESET,
            reason = "something_new",
        )

        assertEquals("- `t` (preset: lifecycle rule)", event.reportLine())
    }

    @Test
    fun `the change log is not cleared by reading it`() {
        // recentDiffusionChanges() 返回副本，报告展示不应消耗日志
        val events = listOf(DiffusionChangeEvent("a", mounted = true, actor = DiffusionChangeActor.MODEL))
        val first = buildRecentChangesSection(events)
        val second = buildRecentChangesSection(events)

        assertEquals(first, second)
        assertEquals(1, events.size)
    }

    @Test
    fun `a message that carries no tool context is untouched by the log`() {
        val message = UIMessage.user("hi")

        assertTrue(message.toolSnapshot.isEmpty())
        assertTrue(message.toolChangeNotice.isEmpty())
    }
}
