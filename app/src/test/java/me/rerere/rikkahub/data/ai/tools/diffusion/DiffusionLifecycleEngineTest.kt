package me.rerere.rikkahub.data.ai.tools.diffusion

import me.rerere.rikkahub.data.ai.tools.DiffusionEntry
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.ConversationConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

class DiffusionLifecycleEngineTest {
    private val modelA = Uuid.random()
    private val modelB = Uuid.random()
    private val a = entry("tool_a")
    private val b = entry("tool_b")
    private val entries = listOf(a, b, entry("tool_c"))

    @Test
    fun `legacy conversation without preset keeps mounts and gets one grace period`() {
        val first = DiffusionLifecycleEngine.evaluate(
            preset = null,
            mountedNames = setOf(a.name, b.name),
            mountStates = emptyList(),
            entries = entries,
            now = 1_000,
            currentModelId = modelA,
        )
        assertEquals(setOf(a.name, b.name), first.snapshot.mountedNames)
        assertEquals(2, first.snapshot.mountStates.size)
        assertEquals(1_000, first.snapshot.mountStates.first().mountedAt)

        val second = DiffusionLifecycleEngine.evaluate(
            preset = null,
            mountedNames = first.snapshot.mountedNames,
            mountStates = first.snapshot.mountStates,
            entries = entries,
            now = 50_000,
            currentModelId = modelA,
        )
        assertEquals(1_000, second.snapshot.mountStates.first().mountedAt)
    }

    @Test
    fun `selected empty scope governs none`() {
        val preset = preset(scope = DiffusionScope.Selected(emptyList()), sharedIdle = 100)
        val result = DiffusionLifecycleEngine.evaluate(
            preset = preset,
            mountedNames = setOf(a.name, b.name),
            mountStates = listOf(state(a, 0), state(b, 0)),
            entries = entries,
            now = 1_000,
            currentModelId = modelA,
        )
        assertEquals(setOf(a.name, b.name), result.snapshot.mountedNames)
        assertTrue(result.removed.isEmpty())
    }

    @Test
    fun `disabled preset behaves like manual mode`() {
        val preset = preset(sharedIdle = 1).copy(enabled = false)
        val result = DiffusionLifecycleEngine.evaluate(
            preset = preset,
            mountedNames = setOf(a.name),
            mountStates = listOf(state(a, 0)),
            entries = entries,
            now = 10_000,
            currentModelId = modelA,
        )
        assertEquals(setOf(a.name), result.snapshot.mountedNames)
        assertTrue(result.removed.isEmpty())
    }

    @Test
    fun `shared idle timeout applies independently to in-scope tools`() {
        val preset = preset(scope = DiffusionScope.Selected(listOf(a.ref)), sharedIdle = 1_000)
        val result = DiffusionLifecycleEngine.evaluate(
            preset = preset,
            mountedNames = setOf(a.name, b.name),
            mountStates = listOf(state(a, 0), state(b, 0)),
            entries = entries,
            now = 1_500,
            currentModelId = modelA,
        )
        assertEquals(setOf(b.name), result.snapshot.mountedNames)
        assertEquals(listOf(a.name), result.removed.map { it.name })
        assertEquals("idle_timeout", result.removed.single().reason)
    }

    @Test
    fun `model change only expires matching tool rule`() {
        val preset = preset(toolRules = listOf(DiffusionToolRule(target = a.ref, unmountOnModelChange = true)))
        val changed = DiffusionLifecycleEngine.evaluate(
            preset = preset,
            mountedNames = setOf(a.name, b.name),
            mountStates = listOf(state(a, 0, modelA), state(b, 0, modelA)),
            entries = entries,
            now = 10,
            currentModelId = modelB,
        )
        assertEquals(setOf(b.name), changed.snapshot.mountedNames)
        assertEquals("model_change", changed.removed.single().reason)

        val sameModel = DiffusionLifecycleEngine.evaluate(
            preset = preset,
            mountedNames = setOf(a.name, b.name),
            mountStates = listOf(state(a, 0, modelA), state(b, 0, modelA)),
            entries = entries,
            now = 10,
            currentModelId = modelA,
        )
        assertEquals(setOf(a.name, b.name), sameModel.snapshot.mountedNames)
    }

    @Test
    fun `real invocation refreshes idle but duplicate mount does not`() {
        val preset = preset(sharedIdle = 1_000)
        val finished = DiffusionLifecycleEngine.markInvocationFinished(
            mountStates = listOf(state(a, 0)),
            ref = a.ref,
            now = 700,
        )
        val afterInvocation = DiffusionLifecycleEngine.evaluate(
            preset = preset,
            mountedNames = setOf(a.name),
            mountStates = finished,
            entries = entries,
            now = 1_200,
            currentModelId = modelA,
        )
        assertEquals(setOf(a.name), afterInvocation.snapshot.mountedNames)

        val duplicate = DiffusionLifecycleEngine.mount(
            preset = preset,
            mountedNames = setOf(a.name),
            mountStates = finished,
            entries = entries,
            targetName = a.name,
            now = 1_500,
            currentModelId = modelA,
        )
        assertEquals(0, duplicate.snapshot.mountStates.single().mountedAt)
    }

    @Test
    fun `in-flight invocation is not expired`() {
        val preset = preset(sharedIdle = 100)
        val states = DiffusionLifecycleEngine.markInvocationStarted(
            mountStates = listOf(state(a, 0)),
            ref = a.ref,
            now = 50,
        )
        val result = DiffusionLifecycleEngine.evaluate(
            preset = preset,
            mountedNames = setOf(a.name),
            mountStates = states,
            entries = entries,
            now = 10_000,
            currentModelId = modelA,
        )
        assertEquals(setOf(a.name), result.snapshot.mountedNames)
    }

    @Test
    fun `mounting B expires A by rule and duplicate mount does not`() {
        val preset = preset(
            toolRules = listOf(DiffusionToolRule(target = a.ref, unmountWhenMounted = listOf(b.ref)))
        )
        val first = DiffusionLifecycleEngine.mount(
            preset = preset,
            mountedNames = setOf(a.name),
            mountStates = listOf(state(a, 0)),
            entries = entries,
            targetName = b.name,
            now = 100,
            currentModelId = modelA,
        )
        assertTrue(first.mounted)
        assertEquals(setOf(b.name), first.snapshot.mountedNames)
        assertEquals(listOf(a.name), first.autoUnmounted.map { it.name })

        val duplicate = DiffusionLifecycleEngine.mount(
            preset = preset,
            mountedNames = first.snapshot.mountedNames,
            mountStates = first.snapshot.mountStates,
            entries = entries,
            targetName = b.name,
            now = 200,
            currentModelId = modelA,
        )
        assertTrue(duplicate.autoUnmounted.isEmpty())
    }

    @Test
    fun `failed mount does not trigger other-tool rule`() {
        val preset = preset(
            toolRules = listOf(DiffusionToolRule(target = a.ref, unmountWhenMounted = listOf(b.ref)))
        )
        val result = DiffusionLifecycleEngine.mount(
            preset = preset,
            mountedNames = setOf(a.name),
            mountStates = listOf(state(a, 0)),
            entries = entries,
            targetName = "missing",
            now = 100,
            currentModelId = modelA,
        )
        assertFalse(result.mounted)
        assertTrue(result.autoUnmounted.isEmpty())
    }

    @Test
    fun `shared and per-tool idle choose shorter timeout without duplicate removal`() {
        val preset = preset(
            sharedIdle = 5_000,
            toolRules = listOf(DiffusionToolRule(target = a.ref, idleTimeoutMillis = 1_000)),
        )
        val early = DiffusionLifecycleEngine.evaluate(
            preset = preset,
            mountedNames = setOf(a.name, b.name),
            mountStates = listOf(state(a, 0), state(b, 0)),
            entries = entries,
            now = 1_500,
            currentModelId = modelA,
        )
        assertEquals(setOf(b.name), early.snapshot.mountedNames)
        assertEquals(1, early.removed.size)

        val later = DiffusionLifecycleEngine.evaluate(
            preset = preset,
            mountedNames = early.snapshot.mountedNames,
            mountStates = early.snapshot.mountStates,
            entries = entries,
            now = 6_000,
            currentModelId = modelA,
        )
        assertEquals(emptySet<String>(), later.snapshot.mountedNames)
        assertEquals(1, later.removed.size)
    }

    @Test
    fun `unknown mounted entries stay untouched and do not crash`() {
        val preset = preset(sharedIdle = 1)
        val result = DiffusionLifecycleEngine.evaluate(
            preset = preset,
            mountedNames = setOf("missing"),
            mountStates = emptyList(),
            entries = entries,
            now = 100,
            currentModelId = modelA,
        )
        assertEquals(setOf("missing"), result.snapshot.mountedNames)
        assertTrue(result.removed.isEmpty())
        assertNull(result.snapshot.mountStates.firstOrNull())
    }

    @Test
    fun `unmount removes metadata and remount starts a new lifetime`() {
        val unmounted = DiffusionLifecycleEngine.unmount(
            mountedNames = setOf(a.name),
            mountStates = listOf(state(a, 10)),
            entries = entries,
            targetName = a.name,
        )
        assertTrue(unmounted.mountedNames.isEmpty())
        assertTrue(unmounted.mountStates.isEmpty())

        val remounted = DiffusionLifecycleEngine.mount(
            preset = null,
            mountedNames = unmounted.mountedNames,
            mountStates = unmounted.mountStates,
            entries = entries,
            targetName = a.name,
            now = 999,
            currentModelId = modelA,
        )
        assertEquals(999, remounted.snapshot.mountStates.single().mountedAt)
    }

    @Test
    fun `to model trigger fires only for target models`() {
        val rule = DiffusionToolRule(
            target = a.ref,
            triggers = listOf(ModelChangeTrigger(toModelIds = listOf(modelB))),
        )
        val fired = DiffusionLifecycleEngine.evaluate(
            preset = preset(toolRules = listOf(rule)),
            mountedNames = setOf(a.name),
            mountStates = listOf(state(a, 0, modelA)),
            entries = entries,
            now = 10,
            currentModelId = modelB,
        )
        assertEquals(emptySet<String>(), fired.snapshot.mountedNames)
        val notFired = DiffusionLifecycleEngine.evaluate(
            preset = preset(toolRules = listOf(rule)),
            mountedNames = setOf(a.name),
            mountStates = listOf(state(a, 0, modelA)),
            entries = entries,
            now = 10,
            currentModelId = Uuid.random(),
        )
        assertEquals(setOf(a.name), notFired.snapshot.mountedNames)
    }

    @Test
    fun `from model trigger fires only when leaving listed model`() {
        val rule = DiffusionToolRule(
            target = a.ref,
            triggers = listOf(ModelChangeTrigger(fromModelIds = listOf(modelA))),
        )
        val leaving = DiffusionLifecycleEngine.evaluate(
            preset = preset(toolRules = listOf(rule)),
            mountedNames = setOf(a.name),
            mountStates = listOf(state(a, 0, modelA)),
            entries = entries,
            now = 10,
            currentModelId = modelB,
        )
        assertEquals(emptySet<String>(), leaving.snapshot.mountedNames)
        val otherOrigin = DiffusionLifecycleEngine.evaluate(
            preset = preset(toolRules = listOf(rule)),
            mountedNames = setOf(a.name),
            mountStates = listOf(state(a, 0, Uuid.random())),
            entries = entries,
            now = 10,
            currentModelId = modelB,
        )
        assertEquals(setOf(a.name), otherOrigin.snapshot.mountedNames)
    }

    @Test
    fun `allowed model list fires outside allow-list`() {
        val rule = DiffusionToolRule(
            target = a.ref,
            triggers = listOf(ModelChangeTrigger(allowedModelIds = listOf(modelA))),
        )
        val outside = DiffusionLifecycleEngine.evaluate(
            preset = preset(toolRules = listOf(rule)),
            mountedNames = setOf(a.name),
            mountStates = listOf(state(a, 0, Uuid.random())),
            entries = entries,
            now = 10,
            currentModelId = modelB,
        )
        assertEquals(emptySet<String>(), outside.snapshot.mountedNames)
        val inside = DiffusionLifecycleEngine.evaluate(
            preset = preset(toolRules = listOf(rule)),
            mountedNames = setOf(a.name),
            mountStates = listOf(state(a, 0, Uuid.random())),
            entries = entries,
            now = 10,
            currentModelId = modelA,
        )
        assertEquals(setOf(a.name), inside.snapshot.mountedNames)
    }

    @Test
    fun `combined model conditions require all conditions`() {
        val rule = DiffusionToolRule(
            target = a.ref,
            triggers = listOf(
                ModelChangeTrigger(fromModelIds = listOf(modelA), toModelIds = listOf(modelB))
            ),
        )
        val both = DiffusionLifecycleEngine.evaluate(
            preset = preset(toolRules = listOf(rule)),
            mountedNames = setOf(a.name),
            mountStates = listOf(state(a, 0, modelA)),
            entries = entries,
            now = 10,
            currentModelId = modelB,
        )
        assertEquals(emptySet<String>(), both.snapshot.mountedNames)
        val mismatch = DiffusionLifecycleEngine.evaluate(
            preset = preset(toolRules = listOf(rule)),
            mountedNames = setOf(a.name),
            mountStates = listOf(state(a, 0, modelA)),
            entries = entries,
            now = 10,
            currentModelId = Uuid.random(),
        )
        assertEquals(setOf(a.name), mismatch.snapshot.mountedNames)
    }

    @Test
    fun `multiple triggers on a rule combine with or`() {
        val rule = DiffusionToolRule(
            target = a.ref,
            triggers = listOf(
                IdleTimeoutTrigger(10_000),
                ModelChangeTrigger(toModelIds = listOf(modelB)),
            ),
        )
        val byModel = DiffusionLifecycleEngine.evaluate(
            preset = preset(toolRules = listOf(rule)),
            mountedNames = setOf(a.name),
            mountStates = listOf(state(a, 0, modelA)),
            entries = entries,
            now = 10,
            currentModelId = modelB,
        )
        assertEquals(emptySet<String>(), byModel.snapshot.mountedNames)
        val byIdle = DiffusionLifecycleEngine.evaluate(
            preset = preset(toolRules = listOf(rule)),
            mountedNames = setOf(a.name),
            mountStates = listOf(state(a, 0, modelA)),
            entries = entries,
            now = 20_000,
            currentModelId = modelA,
        )
        assertEquals(emptySet<String>(), byIdle.snapshot.mountedNames)
    }

    @Test
    fun `in-flight protection wins over model trigger`() {
        val rule = DiffusionToolRule(
            target = a.ref,
            triggers = listOf(ModelChangeTrigger()),
        )
        val result = DiffusionLifecycleEngine.evaluate(
            preset = preset(toolRules = listOf(rule)),
            mountedNames = setOf(a.name),
            mountStates = listOf(state(a, 0, modelA)),
            entries = entries,
            now = 10,
            currentModelId = modelB,
            inFlight = setOf(a.ref),
        )
        assertEquals(setOf(a.name), result.snapshot.mountedNames)
    }

    @Test
    fun `saved trigger list without legacy fields behaves identically`() {
        val legacy = DiffusionToolRule(
            target = a.ref,
            idleTimeoutMillis = 1_000,
            unmountOnModelChange = true,
            unmountWhenMounted = listOf(b.ref),
        )
        val migrated = legacy.copy(
            triggers = legacy.effectiveTriggers(),
            idleTimeoutMillis = null,
            unmountOnModelChange = false,
            unmountWhenMounted = emptyList(),
        )
        val legacyResult = DiffusionLifecycleEngine.evaluate(
            preset = preset(toolRules = listOf(legacy)),
            mountedNames = setOf(a.name),
            mountStates = listOf(state(a, 0, modelA)),
            entries = entries,
            now = 2_000,
            currentModelId = modelA,
        )
        val migratedResult = DiffusionLifecycleEngine.evaluate(
            preset = preset(toolRules = listOf(migrated)),
            mountedNames = setOf(a.name),
            mountStates = listOf(state(a, 0, modelA)),
            entries = entries,
            now = 2_000,
            currentModelId = modelA,
        )
        assertEquals(legacyResult.snapshot.mountedNames, migratedResult.snapshot.mountedNames)
        assertEquals(legacyResult.removed.map { it.reason }, migratedResult.removed.map { it.reason })
    }

    @Test
    fun `anonymous conversation does not advance user turn counter`() {
        val settings = Settings()
        val normal = Conversation.ofId(Uuid.random())
        val advanced = normal.incrementDiffusionUserTurn(settings)
        assertEquals(1L, advanced.config?.diffusionUserTurnCount)

        val anonymous = normal.copy(
            isAnonymous = true,
            config = ConversationConfig(),
        )
        val unchanged = anonymous.incrementDiffusionUserTurn(settings)
        assertEquals(0L, unchanged.config?.diffusionUserTurnCount)
    }

    @Test
    fun `user turn trigger fires after N turns and not before`() {
        val rule = DiffusionToolRule(
            target = a.ref,
            triggers = listOf(TurnCountTrigger(3, TurnBasis.USER_TURNS)),
        )
        val early = DiffusionLifecycleEngine.evaluate(
            preset = preset(toolRules = listOf(rule)),
            mountedNames = setOf(a.name),
            mountStates = listOf(state(a, 0).copy(lastTurnCount = 10)),
            entries = entries,
            now = 10,
            currentModelId = modelA,
            currentTurn = 12,
        )
        assertEquals(setOf(a.name), early.snapshot.mountedNames)
        val atLimit = DiffusionLifecycleEngine.evaluate(
            preset = preset(toolRules = listOf(rule)),
            mountedNames = setOf(a.name),
            mountStates = listOf(state(a, 0).copy(lastTurnCount = 10)),
            entries = entries,
            now = 10,
            currentModelId = modelA,
            currentTurn = 13,
        )
        assertEquals(emptySet<String>(), atLimit.snapshot.mountedNames)
    }

    @Test
    fun `shared turn trigger applies to every in-scope tool`() {
        val preset = preset(
            sharedTriggers = listOf(TurnCountTrigger(2, TurnBasis.USER_TURNS)),
        )
        val result = DiffusionLifecycleEngine.evaluate(
            preset = preset,
            mountedNames = setOf(a.name, b.name),
            mountStates = listOf(
                state(a, 0).copy(lastTurnCount = 5),
                state(b, 0).copy(lastTurnCount = 6),
            ),
            entries = entries,
            now = 10,
            currentModelId = modelA,
            currentTurn = 7,
        )
        assertEquals(setOf(b.name), result.snapshot.mountedNames)
        assertEquals(listOf(a.name), result.removed.map { it.name })
    }

    @Test
    fun `tool invocation trigger fires after N invocations`() {
        val rule = DiffusionToolRule(
            target = a.ref,
            triggers = listOf(TurnCountTrigger(2, TurnBasis.TOOL_INVOCATIONS)),
        )
        val state = state(a, 0).copy(invocationCount = 1)
        val early = DiffusionLifecycleEngine.evaluate(
            preset = preset(toolRules = listOf(rule)),
            mountedNames = setOf(a.name),
            mountStates = listOf(state),
            entries = entries,
            now = 10,
            currentModelId = modelA,
            currentTurn = 10,
        )
        assertEquals(setOf(a.name), early.snapshot.mountedNames)
        val atLimit = DiffusionLifecycleEngine.evaluate(
            preset = preset(toolRules = listOf(rule)),
            mountedNames = setOf(a.name),
            mountStates = listOf(state.copy(invocationCount = 2)),
            entries = entries,
            now = 10,
            currentModelId = modelA,
            currentTurn = 10,
        )
        assertEquals(emptySet<String>(), atLimit.snapshot.mountedNames)
    }

    @Test
    fun `missing turn metadata gets epoch and no instant expiry`() {
        val rule = DiffusionToolRule(
            target = a.ref,
            triggers = listOf(TurnCountTrigger(3, TurnBasis.USER_TURNS)),
        )
        val first = DiffusionLifecycleEngine.evaluate(
            preset = preset(toolRules = listOf(rule)),
            mountedNames = setOf(a.name),
            mountStates = listOf(state(a, 0)),
            entries = entries,
            now = 10,
            currentModelId = modelA,
            currentTurn = 100,
        )
        assertEquals(setOf(a.name), first.snapshot.mountedNames)
        assertEquals(100L, first.snapshot.mountStates.single().lastTurnCount)
        val later = DiffusionLifecycleEngine.evaluate(
            preset = preset(toolRules = listOf(rule)),
            mountedNames = first.snapshot.mountedNames,
            mountStates = first.snapshot.mountStates,
            entries = entries,
            now = 10,
            currentModelId = modelA,
            currentTurn = 103,
        )
        assertEquals(emptySet<String>(), later.snapshot.mountedNames)
    }

    @Test
    fun `duplicate mount and list do not change turn or invocation state`() {
        val state = state(a, 0).copy(lastTurnCount = 4, invocationCount = 2)
        val duplicate = DiffusionLifecycleEngine.mount(
            preset = null,
            mountedNames = setOf(a.name),
            mountStates = listOf(state),
            entries = entries,
            targetName = a.name,
            now = 100,
            currentModelId = modelA,
            currentTurn = 99,
        )
        assertEquals(4L, duplicate.snapshot.mountStates.single().lastTurnCount)
        assertEquals(2L, duplicate.snapshot.mountStates.single().invocationCount)

        val listed = DiffusionLifecycleEngine.evaluate(
            preset = null,
            mountedNames = setOf(a.name),
            mountStates = listOf(state),
            entries = entries,
            now = 100,
            currentModelId = modelA,
            currentTurn = 99,
        )
        assertEquals(4L, listed.snapshot.mountStates.single().lastTurnCount)
        assertEquals(2L, listed.snapshot.mountStates.single().invocationCount)
    }

    @Test
    fun `actual invocation increments count and records current turn`() {
        val state = state(a, 0).copy(lastTurnCount = 2, invocationCount = 0)
        val started = DiffusionLifecycleEngine.markInvocationStarted(
            mountStates = listOf(state),
            ref = a.ref,
            now = 10,
            currentTurn = 7,
        )
        assertEquals(1L, started.single().invocationCount)
        assertEquals(7L, started.single().lastTurnCount)
    }

    @Test
    fun `in-flight wins over turn trigger`() {
        val rule = DiffusionToolRule(
            target = a.ref,
            triggers = listOf(TurnCountTrigger(1, TurnBasis.USER_TURNS)),
        )
        val result = DiffusionLifecycleEngine.evaluate(
            preset = preset(toolRules = listOf(rule)),
            mountedNames = setOf(a.name),
            mountStates = listOf(state(a, 0).copy(lastTurnCount = 1)),
            entries = entries,
            now = 10,
            currentModelId = modelA,
            inFlight = setOf(a.ref),
            currentTurn = 5,
        )
        assertEquals(setOf(a.name), result.snapshot.mountedNames)
    }

    @Test
    fun `time and turn triggers combine with or`() {
        val rule = DiffusionToolRule(
            target = a.ref,
            triggers = listOf(
                IdleTimeoutTrigger(1_000),
                TurnCountTrigger(10, TurnBasis.USER_TURNS),
            ),
        )
        val byTime = DiffusionLifecycleEngine.evaluate(
            preset = preset(toolRules = listOf(rule)),
            mountedNames = setOf(a.name),
            mountStates = listOf(state(a, 0).copy(lastTurnCount = 1)),
            entries = entries,
            now = 2_000,
            currentModelId = modelA,
            currentTurn = 2,
        )
        assertEquals(emptySet<String>(), byTime.snapshot.mountedNames)
        val byTurns = DiffusionLifecycleEngine.evaluate(
            preset = preset(toolRules = listOf(rule)),
            mountedNames = setOf(a.name),
            mountStates = listOf(state(a, 0).copy(lastTurnCount = 1)),
            entries = entries,
            now = 10,
            currentModelId = modelA,
            currentTurn = 11,
        )
        assertEquals(emptySet<String>(), byTurns.snapshot.mountedNames)
    }

    private fun entry(name: String): DiffusionEntry = DiffusionEntry(
        name = name,
        id = "local:$name",
        description = "",
        kind = "local",
        ref = DiffusionEntryRef("local", name, name),
    )

    private fun state(entry: DiffusionEntry, mountedAt: Long, modelId: Uuid? = modelA): DiffusionMountState =
        DiffusionMountState(
            ref = entry.ref,
            name = entry.name,
            mountedAt = mountedAt,
            mountedModelId = modelId,
        )

    private fun preset(
        scope: DiffusionScope = DiffusionScope.All,
        sharedIdle: Long? = null,
        sharedTriggers: List<DiffusionTrigger> = emptyList(),
        toolRules: List<DiffusionToolRule> = emptyList(),
    ): DiffusionLifecyclePreset = DiffusionLifecyclePreset(
        name = "test",
        scope = scope,
        sharedRules = DiffusionSharedRules(
            triggers = sharedTriggers,
            idleTimeoutMillis = sharedIdle,
        ),
        toolRules = toolRules,
    )
}
