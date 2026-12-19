package me.rerere.rikkahub.data.ai.tools.diffusion

import me.rerere.rikkahub.data.ai.tools.DiffusionEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class DiffusionMultiPresetTest {
    private val modelA = Uuid.random()
    private val modelB = Uuid.random()
    private val a = entry("tool_a")
    private val b = entry("tool_b")
    private val entries = listOf(a, b)

    @Test
    fun `empty list merges to null and single element is returned unchanged`() {
        assertNull(DiffusionLifecycleEngine.mergePresets(emptyList()))
        val preset = preset("one", scope = DiffusionScope.All)
        assertSame(preset, DiffusionLifecycleEngine.mergePresets(listOf(preset)))
    }

    @Test
    fun `all scope wins over selected scope`() {
        val all = preset("all", scope = DiffusionScope.All)
        val selected = preset(
            "selected",
            scope = DiffusionScope.Selected(listOf(a.ref)),
        )
        val merged = DiffusionLifecycleEngine.mergePresets(listOf(all, selected))!!
        assertEquals(DiffusionScope.All, merged.scope)
        assertEquals("all + selected", merged.name)
    }

    @Test
    fun `selected scopes union entries in first-seen order without duplicates`() {
        val first = preset("first", scope = DiffusionScope.Selected(listOf(a.ref, b.ref)))
        val second = preset("second", scope = DiffusionScope.Selected(listOf(b.ref, a.ref)))
        val merged = DiffusionLifecycleEngine.mergePresets(listOf(first, second))!!
        val scope = merged.scope as DiffusionScope.Selected
        assertEquals(listOf(a.ref, b.ref), scope.entries)
    }

    @Test
    fun `first preset rule wins for same target`() {
        val firstRule = DiffusionToolRule(target = a.ref, triggers = listOf(IdleTimeoutTrigger(1_000)))
        val secondRule = DiffusionToolRule(target = a.ref, triggers = listOf(ModelChangeTrigger()))
        val merged = DiffusionLifecycleEngine.mergePresets(
            listOf(
                preset("first", toolRules = listOf(firstRule)),
                preset("second", toolRules = listOf(secondRule)),
            )
        )!!
        assertEquals(firstRule, merged.toolRules.first { it.target.matches(a.ref) })
    }

    @Test
    fun `shortest shared idle timeout drives removal`() {
        val merged = DiffusionLifecycleEngine.mergePresets(
            listOf(
                preset("long", sharedTriggers = listOf(IdleTimeoutTrigger(5_000))),
                preset("short", sharedTriggers = listOf(IdleTimeoutTrigger(1_000))),
            )
        )!!
        val result = DiffusionLifecycleEngine.evaluate(
            preset = merged,
            mountedNames = setOf(a.name),
            mountStates = listOf(state(a, 0)),
            entries = entries,
            now = 1_500,
            currentModelId = modelA,
        )
        assertEquals(emptySet<String>(), result.snapshot.mountedNames)
        assertEquals("idle_timeout", result.removed.single().reason)
    }

    @Test
    fun `turn and idle triggers from different presets both remain effective`() {
        val merged = DiffusionLifecycleEngine.mergePresets(
            listOf(
                preset("idle", sharedTriggers = listOf(IdleTimeoutTrigger(1_000))),
                preset("turn", toolRules = listOf(
                    DiffusionToolRule(target = a.ref, triggers = listOf(TurnCountTrigger(2)))
                )),
            )
        )!!
        val byIdle = DiffusionLifecycleEngine.evaluate(
            preset = merged,
            mountedNames = setOf(a.name),
            mountStates = listOf(state(a, 0).copy(lastTurnCount = 1)),
            entries = entries,
            now = 2_000,
            currentModelId = modelA,
            currentTurn = 2,
        )
        assertEquals(emptySet<String>(), byIdle.snapshot.mountedNames)
        val byTurn = DiffusionLifecycleEngine.evaluate(
            preset = merged,
            mountedNames = setOf(a.name),
            mountStates = listOf(state(a, 0).copy(lastTurnCount = 1)),
            entries = entries,
            now = 10,
            currentModelId = modelA,
            currentTurn = 3,
        )
        assertEquals(emptySet<String>(), byTurn.snapshot.mountedNames)
    }

    @Test
    fun `tool outside every preset scope is never removed`() {
        val merged = DiffusionLifecycleEngine.mergePresets(
            listOf(
                preset("a", scope = DiffusionScope.Selected(listOf(a.ref))),
                preset("b", scope = DiffusionScope.Selected(listOf(b.ref))),
            )
        )!!
        val result = DiffusionLifecycleEngine.evaluate(
            preset = merged,
            mountedNames = setOf("tool_c"),
            mountStates = listOf(
                DiffusionMountState(
                    ref = DiffusionEntryRef("local", "tool_c", "tool_c"),
                    name = "tool_c",
                    mountedAt = 0,
                )
            ),
            entries = entries + entry("tool_c"),
            now = 99_999,
            currentModelId = modelA,
        )
        assertEquals(setOf("tool_c"), result.snapshot.mountedNames)
        assertTrue(result.removed.isEmpty())
    }

    @Test
    fun `mount trigger from second preset can unmount target kept by first`() {
        val keepAll = preset("keep", scope = DiffusionScope.All)
        val override = preset(
            "override",
            scope = DiffusionScope.Selected(listOf(a.ref, b.ref)),
            toolRules = listOf(
                DiffusionToolRule(
                    target = a.ref,
                    triggers = listOf(ToolMountedTrigger(listOf(b.ref))),
                )
            ),
        )
        val merged = DiffusionLifecycleEngine.mergePresets(listOf(keepAll, override))!!
        val result = DiffusionLifecycleEngine.mount(
            preset = merged,
            mountedNames = setOf(a.name),
            mountStates = listOf(state(a, 0)),
            entries = entries,
            targetName = b.name,
            now = 100,
            currentModelId = modelA,
        )
        assertEquals(setOf(b.name), result.snapshot.mountedNames)
        assertEquals(listOf(a.name), result.autoUnmounted.map { it.name })
    }

    @Test
    fun `disabled presets are filtered before merging`() {
        val enabled = preset("enabled")
        val disabled = preset("disabled").copy(enabled = false)
        assertSame(enabled, DiffusionLifecycleEngine.mergePresets(listOf(enabled, disabled)))
        assertNull(DiffusionLifecycleEngine.mergePresets(listOf(disabled)))
    }

    private fun entry(name: String): DiffusionEntry = DiffusionEntry(
        name = name,
        id = "local:$name",
        description = "",
        kind = "local",
        ref = DiffusionEntryRef("local", name, name),
    )

    private fun state(entry: DiffusionEntry, mountedAt: Long): DiffusionMountState =
        DiffusionMountState(
            ref = entry.ref,
            name = entry.name,
            mountedAt = mountedAt,
            mountedModelId = modelA,
        )

    private fun preset(
        name: String,
        scope: DiffusionScope = DiffusionScope.All,
        sharedTriggers: List<DiffusionTrigger> = emptyList(),
        toolRules: List<DiffusionToolRule> = emptyList(),
    ): DiffusionLifecyclePreset = DiffusionLifecyclePreset(
        name = name,
        scope = scope,
        sharedRules = DiffusionSharedRules(triggers = sharedTriggers),
        toolRules = toolRules,
    )
}
