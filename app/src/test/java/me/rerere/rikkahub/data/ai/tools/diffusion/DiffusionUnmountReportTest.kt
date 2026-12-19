package me.rerere.rikkahub.data.ai.tools.diffusion

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.tools.DiffusionEntry
import me.rerere.rikkahub.data.ai.tools.DiffusionToolController
import me.rerere.rikkahub.data.ai.tools.createDiffusionModeTool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

/**
 * 自动卸载的原因要能翻译成模型看得懂的一句话，且不能把内部 code 泄给模型。
 */
class DiffusionUnmountReportTest {
    private val modelA = Uuid.random()
    private val a = entry("tool_a")
    private val b = entry("tool_b")

    @Test
    fun `idle timeout reads as the idle window`() {
        val text = diffusionUnmountExplanation(unmount("tool_a", "idle_timeout"))

        assertTrue(text.contains("idle"))
        assertFalse(text.contains("idle_timeout"))
        assertFalse(text.contains("_"))
    }

    @Test
    fun `turn count reads as turns without inventing a number`() {
        val text = diffusionUnmountExplanation(unmount("tool_a", "turn_count"))

        assertTrue(text.contains("turns"))
        assertFalse(text.contains("turn_count"))
        assertFalse(text.contains("_"))
        // 引擎知道具体轮数，工具层不知道；不能编一个数字出来
        assertFalse(text.any { it.isDigit() })
    }

    @Test
    fun `model change reads as model switch`() {
        val text = diffusionUnmountExplanation(unmount("tool_a", "model_change"))

        assertTrue(text.contains("model"))
        assertFalse(text.contains("model_change"))
        assertFalse(text.contains("_"))
    }

    @Test
    fun `mutual exclusion names the other tool and the preset`() {
        val text = diffusionUnmountExplanation(unmount("tool_a", "mounted:edit_file"))

        assertTrue(text.contains("mutually exclusive"))
        assertTrue(text.contains("`edit_file`"))
        assertTrue(text.contains("preset"))
        assertFalse(text.contains("mounted:"))
    }

    @Test
    fun `mcp style names survive the split intact`() {
        val text = diffusionUnmountExplanation(unmount("tool_a", "mounted:mcp__server__tool"))

        assertTrue(text.contains("`mcp__server__tool`"))
        assertFalse(text.contains("mounted:"))
        // 名字里的下划线不能被当成 code 前缀裁掉
        assertFalse(text.contains("`server__tool`"))
    }

    @Test
    fun `unknown reason falls back to the generic sentence`() {
        val text = diffusionUnmountExplanation(unmount("tool_a", "something_new"))

        assertEquals("removed by the preset's lifecycle rule", text)
        assertFalse(text.contains("something_new"))
        assertFalse(text.contains("_"))
    }

    @Test
    fun `report line prefixes the display name in backticks`() {
        val line = diffusionUnmountReportLine(unmount("apply_patch", "mounted:edit_file"))

        assertTrue(line.startsWith("`apply_patch` "))
        assertEquals("`apply_patch` " + diffusionUnmountExplanation(unmount("apply_patch", "mounted:edit_file")), line)
    }

    @Test
    fun `mount payload reports a mutual exclusion removal with the reason`() = runTest {
        // tool_a 在预设 scope 内，tool_b 在 scope 外；挂载 b 会按规则卸掉 a
        val preset = DiffusionLifecyclePreset(
            name = "exclusive",
            scope = DiffusionScope.Selected(listOf(a.ref)),
            toolRules = listOf(
                DiffusionToolRule(
                    target = a.ref,
                    triggers = listOf(ToolMountedTrigger(listOf(b.ref))),
                )
            ),
        )
        val controller = EngineBackedController(listOf(preset), listOf(a, b))
        controller.mount("tool_a")

        val payload = execute(controller, """{"action":"mount","name":"tool_b"}""")

        assertEquals("true", payload.text("ok"))
        assertEquals("mount", payload.text("stage"))
        assertEquals("[\"tool_b\"]", payload["loaded"].toString())
        assertEquals("[\"tool_a\"]", payload["auto_unloaded"].toString())
        val report = payload.text("report")!!
        assertTrue(
            report.startsWith(
                "Loaded `tool_b`. It is in your tool list from the next step with its own schema;"
            )
        )
        assertTrue(report.contains("Unloaded to respect the preset:"))
        assertTrue(report.contains("`tool_a` removed because you mounted `tool_b`"))
        assertTrue(report.contains("mutually exclusive"))
        assertTrue(report.contains("Currently loaded: `tool_b`"))
        // tool_b 在 scope 外，规则仍能触发；报告要点明 scope 检查放行了这条规则
        assertTrue(report.contains("the scope check is what allowed it to fire"))
        // 原始 reason code 不能泄漏；"Currently mounted:" 是正常措辞，只查 code 形式
        assertFalse(report.contains("mounted:tool_b"))
        println("MOUNT_REPORT>>>$report")
    }

    @Test
    fun `mount payload omits the scope hint when the mounted tool is in scope`() = runTest {
        val preset = DiffusionLifecyclePreset(
            name = "exclusive",
            scope = DiffusionScope.All,
            toolRules = listOf(
                DiffusionToolRule(
                    target = a.ref,
                    triggers = listOf(ToolMountedTrigger(listOf(b.ref))),
                )
            ),
        )
        val controller = EngineBackedController(listOf(preset), listOf(a, b))
        controller.mount("tool_a")

        val report = execute(controller, """{"action":"mount","name":"tool_b"}""").text("report")!!

        assertTrue(report.contains("`tool_a` removed because you mounted `tool_b`"))
        assertFalse(report.contains("the scope check is what allowed it to fire"))
    }

    @Test
    fun `mount payload keeps the structured key order and appends report last`() = runTest {
        val controller = EngineBackedController(emptyList(), listOf(a, b))

        val raw = executeRaw(controller, """{"action":"mount","name":"tool_a"}""")
        val order = listOf(
            "ok", "stage", "loaded", "already_loaded", "unknown", "auto_unloaded", "mounted", "report",
        ).map { raw.indexOf("\"$it\"") }

        assertTrue(order.all { it >= 0 })
        assertEquals(order.sorted(), order)
        assertTrue(raw.contains("\"report\""))
    }

    @Test
    fun `unknown mount name is a normal result with ok false`() = runTest {
        val controller = EngineBackedController(emptyList(), listOf(a))

        val payload = execute(controller, """{"action":"mount","name":"nope"}""")

        assertEquals("false", payload.text("ok"))
        assertEquals("[\"nope\"]", payload["unknown"].toString())
        val report = payload.text("report")!!
        // 名字打错是可自纠的普通结果，不该把整轮对话推进异常分支
        assertTrue(report.contains("No entry named `nope`"))
        assertTrue(report.contains("case-sensitive"))
        assertNull(payload["failed"])
    }

    @Test
    fun `unmount of a mounted tool says it left the tool list`() = runTest {
        val controller = EngineBackedController(emptyList(), listOf(a, b))
        controller.mount("tool_a")

        val payload = execute(controller, """{"action":"unmount","name":"tool_a"}""")

        assertEquals("true", payload.text("ok"))
        assertEquals("unmount", payload.text("stage"))
        assertEquals(
            "Unloaded `tool_a`. It is no longer in your tool list.\n\nNothing is loaded right now.",
            payload.text("report"),
        )
    }

    @Test
    fun `unmount of a tool that was never mounted says nothing changed`() = runTest {
        val controller = EngineBackedController(emptyList(), listOf(a, b))

        val payload = execute(controller, """{"action":"unmount","name":"tool_a"}""")

        // 没挂载是 no-op，不是错误：请求被理解了
        assertEquals("true", payload.text("ok"))
        assertTrue(payload.text("report")!!.startsWith("Nothing was unloaded."))
        assertTrue(payload.text("report")!!.contains("`tool_a` was not loaded"))
    }

    @Test
    fun `unmount of an unknown name is a normal result with ok false`() = runTest {
        val controller = EngineBackedController(emptyList(), listOf(a))

        val payload = execute(controller, """{"action":"unmount","name":"nope"}""")

        assertEquals("false", payload.text("ok"))
        assertTrue(
            payload.text("report")!!.contains("`nope` is not an entry name in the catalogue at all.")
        )
    }

    @Test
    fun `list report summarises mounts, filter and the last auto unmount`() = runTest {
        val preset = DiffusionLifecyclePreset(
            name = "exclusive",
            scope = DiffusionScope.All,
            toolRules = listOf(
                DiffusionToolRule(
                    target = a.ref,
                    triggers = listOf(ToolMountedTrigger(listOf(b.ref))),
                )
            ),
        )
        val controller = EngineBackedController(listOf(preset), listOf(a, b, entry("tool_c")))
        controller.mount("tool_a")
        controller.mount("tool_b")

        val report = execute(controller, """{"action":"list","query":"tool_c"}""").text("report")!!

        assertTrue(report.startsWith("Showing 1 of 1 matching entries for `tool_c`."))
        assertTrue(report.contains("Currently loaded: `tool_b`"))
        assertTrue(report.contains("Last automatic unload: `tool_a` removed because you mounted `tool_b`"))
        assertFalse(report.contains("mounted:"))
    }

    @Test
    fun `list report says nothing is mounted and how to mount`() = runTest {
        val controller = EngineBackedController(emptyList(), listOf(a, b))

        val report = execute(controller, """{"action":"list"}""").text("report")!!

        assertTrue(report.startsWith("Showing 2 of 2 matching entries."))
        assertTrue(report.contains("Nothing is loaded right now."))
    }

    @Test
    fun `list report explains an empty filter result`() = runTest {
        val controller = EngineBackedController(emptyList(), listOf(a, b))
        controller.mount("tool_a")

        val report = execute(
            controller,
            """{"action":"list","query":"zzz","category":"mcp"}""",
        ).text("report")!!

        // 第一级：某个词在任何条目里都不出现，绝不回退，直接点名
        assertTrue(report.contains("No entry contains `zzz`"))
        assertTrue(report.contains("Nothing was matched rather than guessed"))
    }

    // --- helpers ---

    private suspend fun executeRaw(controller: DiffusionToolController, args: String): String {
        val parts = createDiffusionModeTool(controller).execute(Json.parseToJsonElement(args))
        return (parts.single() as UIMessagePart.Text).text
    }

    private suspend fun execute(controller: DiffusionToolController, args: String): JsonObject =
        Json.parseToJsonElement(executeRaw(controller, args)).jsonObject

    private fun JsonObject.text(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull

    private fun unmount(name: String, reason: String) = DiffusionAutoUnmount(
        ref = DiffusionEntryRef("local", name, name),
        name = name,
        reason = reason,
        at = 0,
    )

    private fun entry(name: String): DiffusionEntry = DiffusionEntry(
        name = name,
        id = "local:$name",
        description = "",
        kind = "local",
        ref = DiffusionEntryRef("local", name, name),
    )

    /** 用真实引擎驱动的最小控制器：只补上工具层需要的状态，不伪造生命周期行为。 */
    private class EngineBackedController(
        private val presets: List<DiffusionLifecyclePreset>,
        private val entries: List<DiffusionEntry>,
        private val now: Long = 1_000,
    ) : DiffusionToolController {
        private var mounted: MutableSet<String> = linkedSetOf()
        private var states = mutableListOf<DiffusionMountState>()
        private var pending = mutableListOf<DiffusionAutoUnmount>()
        private var last: DiffusionAutoUnmount? = null

        override fun entries(): List<DiffusionEntry> = entries

        override fun mountedNames(): Set<String> = mounted.toSet()

        override suspend fun mount(name: String): Boolean {
            val result = DiffusionLifecycleEngine.mount(
                presets = presets,
                mountedNames = mounted.toSet(),
                mountStates = states,
                entries = entries,
                targetName = name,
                now = now,
                currentModelId = modelA,
            )
            if (!result.mounted) return false
            mounted = result.snapshot.mountedNames.toMutableSet()
            states = result.snapshot.mountStates.toMutableList()
            pending = result.autoUnmounted.toMutableList()
            last = result.snapshot.lastAutoUnmount
            return true
        }

        override suspend fun unmount(name: String): Boolean {
            val next = DiffusionLifecycleEngine.unmount(
                mountedNames = mounted.toSet(),
                mountStates = states,
                entries = entries,
                targetName = name,
            )
            val changed = next.mountedNames != mounted
            mounted = next.mountedNames.toMutableSet()
            states = next.mountStates.toMutableList()
            return changed
        }

        override fun takeLastAutoUnmounts(): List<DiffusionAutoUnmount> {
            val result = pending
            pending = mutableListOf()
            return result
        }

        override fun lastAutoUnmountSummary(): String? = last?.let { "${it.name} · ${it.reason} · ${it.at}" }

        override fun lastAutoUnmountEntry(): DiffusionAutoUnmount? = last

        override fun scopeIncludes(name: String): Boolean {
            val entry = entries.firstOrNull { it.name == name } ?: return true
            val preset = DiffusionLifecycleEngine.mergePresets(presets) ?: return true
            return preset.scope.includes(entry.ref)
        }

        private val modelA: Uuid = Uuid.random()
    }
}
