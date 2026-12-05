package me.rerere.rikkahub.data.ai.tools.diffusion

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import me.rerere.rikkahub.data.ai.mcp.McpTool
import me.rerere.rikkahub.data.ai.tools.DiffusionEntry
import kotlin.uuid.Uuid

/** 扩散条目的稳定身份。MCP 使用 server UUID + 原始工具名，避免显示名变化后规则漂移。 */
@Serializable
data class DiffusionEntryRef(
    val kind: String,
    val key: String,
    val displayName: String = "",
) {
    fun matches(other: DiffusionEntryRef): Boolean = kind == other.kind && key == other.key
}

@Serializable
sealed class DiffusionScope {
    @Serializable
    @SerialName("all")
    data object All : DiffusionScope()

    @Serializable
    @SerialName("selected")
    data class Selected(val entries: List<DiffusionEntryRef> = emptyList()) : DiffusionScope()

    fun includes(ref: DiffusionEntryRef): Boolean = when (this) {
        All -> true
        is Selected -> entries.any { it.matches(ref) }
    }
}

@Serializable
sealed class DiffusionTrigger

@Serializable
@SerialName("idle")
data class IdleTimeoutTrigger(
    val timeoutMillis: Long,
) : DiffusionTrigger()

@Serializable
@SerialName("model_change")
data class ModelChangeTrigger(
    val fromModelIds: List<Uuid> = emptyList(),
    val toModelIds: List<Uuid> = emptyList(),
    val allowedModelIds: List<Uuid> = emptyList(),
) : DiffusionTrigger()

@Serializable
@SerialName("tool_mounted")
data class ToolMountedTrigger(
    val entries: List<DiffusionEntryRef>,
) : DiffusionTrigger()

@Serializable
@SerialName("turn_count")
data class TurnCountTrigger(
    val turns: Int,
    val basis: TurnBasis = TurnBasis.USER_TURNS,
) : DiffusionTrigger()

@Serializable
enum class TurnBasis {
    @SerialName("user_turns")
    USER_TURNS,

    @SerialName("tool_invocations")
    TOOL_INVOCATIONS,
}

@Serializable
data class DiffusionSharedRules(
    val triggers: List<DiffusionTrigger> = emptyList(),
    // 旧字段，只读迁移；保存新预设时清空
    val idleTimeoutMillis: Long? = null,
)

@Serializable
data class DiffusionToolRule(
    val target: DiffusionEntryRef,
    val triggers: List<DiffusionTrigger> = emptyList(),
    // 旧字段，只读迁移；保存新预设时清空
    val idleTimeoutMillis: Long? = null,
    val unmountOnModelChange: Boolean = false,
    val unmountWhenMounted: List<DiffusionEntryRef> = emptyList(),
)

/** 迁移与运行时共用：旧字段转换为 trigger，不修改已存储 JSON。 */
fun DiffusionSharedRules.effectiveTriggers(): List<DiffusionTrigger> = buildList {
    addAll(triggers)
    val old = idleTimeoutMillis
    if (old != null && old > 0 && none { it is IdleTimeoutTrigger }) {
        add(IdleTimeoutTrigger(old))
    }
}

fun DiffusionToolRule.effectiveTriggers(): List<DiffusionTrigger> = buildList {
    addAll(triggers)
    val old = idleTimeoutMillis
    if (old != null && old > 0 && none { it is IdleTimeoutTrigger }) {
        add(IdleTimeoutTrigger(old))
    }
    if (unmountOnModelChange && none { it is ModelChangeTrigger }) {
        add(ModelChangeTrigger())
    }
    if (unmountWhenMounted.isNotEmpty()) {
        val covered = any {
            it is ToolMountedTrigger && it.entries.any { entry ->
                unmountWhenMounted.any { oldEntry -> oldEntry.matches(entry) }
            }
        }
        if (!covered) add(ToolMountedTrigger(unmountWhenMounted))
    }
}

@Serializable
data class DiffusionLifecyclePreset(
    val id: Uuid = Uuid.random(),
    val name: String = "",
    val description: String = "",
    val enabled: Boolean = true,
    val scope: DiffusionScope = DiffusionScope.All,
    val sharedRules: DiffusionSharedRules = DiffusionSharedRules(),
    val toolRules: List<DiffusionToolRule> = emptyList(),
)

@Serializable
data class DiffusionMountState(
    val ref: DiffusionEntryRef,
    val name: String,
    val mountedAt: Long,
    val lastInvocationStartedAt: Long? = null,
    val lastInvocationFinishedAt: Long? = null,
    val mountedModelId: Uuid? = null,
    val lastTurnCount: Long? = null,
    val invocationCount: Long = 0,
)

@Serializable
data class DiffusionAutoUnmount(
    val ref: DiffusionEntryRef,
    val name: String,
    val reason: String,
    val at: Long,
)

/**
 * Model-facing explanation for an automatic unmount.
 * Returns one sentence that says what happened and why, without any code identifiers.
 */
fun diffusionUnmountExplanation(unmount: DiffusionAutoUnmount): String {
    val reason = unmount.reason
    return when {
        reason == "idle_timeout" -> "removed because it was not used within the preset's idle window"
        reason == "turn_count" -> "removed because it was not used for the number of turns the preset allows"
        reason == "model_change" -> "removed because the model changed and the preset unmounts it on model switch"
        reason.startsWith("mounted:") && reason.length > "mounted:".length -> {
            // 只按第一个冒号切开，名字本身可能带下划线和双下划线（mcp__server__tool）
            val other = reason.substringAfter(':')
            "removed because you mounted `$other`, and the preset declares these two tools mutually exclusive"
        }
        else -> "removed by the preset's lifecycle rule"
    }
}

fun diffusionUnmountReportLine(unmount: DiffusionAutoUnmount): String =
    "`${unmount.name}` ${diffusionUnmountExplanation(unmount)}"

data class DiffusionRuntimeSnapshot(
    val mountedNames: Set<String>,
    val mountStates: List<DiffusionMountState>,
    val lastAutoUnmount: DiffusionAutoUnmount? = null,
)

data class DiffusionEvaluation(
    val snapshot: DiffusionRuntimeSnapshot,
    val removed: List<DiffusionAutoUnmount>,
)

data class DiffusionMountResult(
    val mounted: Boolean,
    val snapshot: DiffusionRuntimeSnapshot,
    val autoUnmounted: List<DiffusionAutoUnmount> = emptyList(),
)

/**
 * 纯函数生命周期引擎。测试和运行时共用，时钟由调用方注入。
 */
object DiffusionLifecycleEngine {
    /**
     * 把多个会话预设合并成一个有效预设。列表顺序就是优先级：
     * - scope：任一 All 则 All；否则按首次出现顺序合并 Selected entries。
     * - shared triggers：按预设顺序拼接并按结构去重。引擎的 minOrNull/any 自然让最严格规则生效；
     *   这里不挑选“获胜”触发器，这是有意设计。
     * - tool rules：按预设顺序拼接；引擎的 firstOrNull 让先选的预设优先。
     */
    fun mergePresets(presets: List<DiffusionLifecyclePreset>): DiffusionLifecyclePreset? {
        val active = presets.filter { it.enabled }
        if (active.isEmpty()) return null
        if (active.size == 1) return active.single()

        val scope = if (active.any { it.scope is DiffusionScope.All }) {
            DiffusionScope.All
        } else {
            val entries = mutableListOf<DiffusionEntryRef>()
            active.forEach { preset ->
                (preset.scope as? DiffusionScope.Selected)?.entries?.forEach { ref ->
                    if (entries.none { it.matches(ref) }) entries += ref
                }
            }
            DiffusionScope.Selected(entries)
        }
        val sharedTriggers = active
            .flatMap { it.sharedRules.effectiveTriggers() }
            .distinct()
        val toolRules = active.flatMap { it.toolRules }

        return DiffusionLifecyclePreset(
            id = active.first().id,
            name = active.joinToString(" + ") { it.name },
            description = "",
            enabled = true,
            scope = scope,
            sharedRules = DiffusionSharedRules(triggers = sharedTriggers),
            toolRules = toolRules,
        )
    }

    fun normalizeMountStates(
        mountedNames: Set<String>,
        mountStates: List<DiffusionMountState>,
        entries: List<DiffusionEntry>,
        now: Long,
        currentModelId: Uuid?,
        currentTurn: Long = 0,
    ): List<DiffusionMountState> {
        val entryByName = entries.associateBy { it.name }
        return mountedNames.mapNotNull { name ->
            val entry = entryByName[name] ?: return@mapNotNull null
            val existing = mountStates.firstOrNull { it.ref.matches(entry.ref) }
                ?: mountStates.firstOrNull { it.name == name && it.ref.kind == "legacy" }
            existing?.copy(
                name = name,
                lastTurnCount = existing.lastTurnCount ?: currentTurn,
            ) ?: DiffusionMountState(
                ref = entry.ref,
                name = name,
                mountedAt = now,
                mountedModelId = currentModelId,
                lastTurnCount = currentTurn,
                invocationCount = 0,
            )
        }
    }

    fun evaluate(
        presets: List<DiffusionLifecyclePreset>,
        mountedNames: Set<String>,
        mountStates: List<DiffusionMountState>,
        entries: List<DiffusionEntry>,
        now: Long,
        currentModelId: Uuid?,
        inFlight: Set<DiffusionEntryRef> = emptySet(),
        currentTurn: Long = 0,
    ): DiffusionEvaluation = evaluate(
        preset = mergePresets(presets),
        mountedNames = mountedNames,
        mountStates = mountStates,
        entries = entries,
        now = now,
        currentModelId = currentModelId,
        inFlight = inFlight,
        currentTurn = currentTurn,
    )

    fun evaluate(
        preset: DiffusionLifecyclePreset?,
        mountedNames: Set<String>,
        mountStates: List<DiffusionMountState>,
        entries: List<DiffusionEntry>,
        now: Long,
        currentModelId: Uuid?,
        inFlight: Set<DiffusionEntryRef> = emptySet(),
        currentTurn: Long = 0,
    ): DiffusionEvaluation {
        val normalized = normalizeMountStates(
            mountedNames, mountStates, entries, now, currentModelId, currentTurn
        )
        if (preset == null || !preset.enabled) {
            return DiffusionEvaluation(
                snapshot = DiffusionRuntimeSnapshot(mountedNames, normalized),
                removed = emptyList(),
            )
        }
        val entryByName = entries.associateBy { it.name }
        val stateByRef = normalized.associateBy { it.ref }
        val keptNames = linkedSetOf<String>()
        val keptStates = mutableListOf<DiffusionMountState>()
        val removed = mutableListOf<DiffusionAutoUnmount>()

        mountedNames.forEach { name ->
            val entry = entryByName[name]
            if (entry == null || !preset.scope.includes(entry.ref)) {
                keptNames += name
                stateByRef[entry?.ref]?.let { keptStates += it }
                return@forEach
            }
            val state = stateByRef[entry.ref]
            val rule = preset.toolRules.firstOrNull { it.target.matches(entry.ref) }
            val reason = removalReason(
                preset = preset,
                rule = rule,
                state = state,
                now = now,
                currentModelId = currentModelId,
                inFlight = inFlight,
                currentTurn = currentTurn,
            )
            if (reason == null) {
                keptNames += name
                state?.let { keptStates += it }
            } else {
                removed += DiffusionAutoUnmount(
                    ref = entry.ref,
                    name = name,
                    reason = reason,
                    at = now,
                )
            }
        }

        // 保持返回状态的顺序与 mounted 一致，避免 JSON 每次因 map 顺序变化而抖动。
        val orderedStates = keptNames.mapNotNull { name ->
            keptStates.firstOrNull { it.name == name }
        }
        return DiffusionEvaluation(
            snapshot = DiffusionRuntimeSnapshot(
                mountedNames = keptNames,
                mountStates = orderedStates,
                lastAutoUnmount = removed.lastOrNull(),
            ),
            removed = removed,
        )
    }

    fun mount(
        presets: List<DiffusionLifecyclePreset>,
        mountedNames: Set<String>,
        mountStates: List<DiffusionMountState>,
        entries: List<DiffusionEntry>,
        targetName: String,
        now: Long,
        currentModelId: Uuid?,
        currentTurn: Long = 0,
    ): DiffusionMountResult = mount(
        preset = mergePresets(presets),
        mountedNames = mountedNames,
        mountStates = mountStates,
        entries = entries,
        targetName = targetName,
        now = now,
        currentModelId = currentModelId,
        currentTurn = currentTurn,
    )

    fun mount(
        preset: DiffusionLifecyclePreset?,
        mountedNames: Set<String>,
        mountStates: List<DiffusionMountState>,
        entries: List<DiffusionEntry>,
        targetName: String,
        now: Long,
        currentModelId: Uuid?,
        currentTurn: Long = 0,
    ): DiffusionMountResult {
        val target = entries.firstOrNull { it.name == targetName }
            ?: return DiffusionMountResult(
                mounted = false,
                snapshot = DiffusionRuntimeSnapshot(mountedNames, mountStates),
            )
        val normalized = normalizeMountStates(
            mountedNames, mountStates, entries, now, currentModelId, currentTurn
        )
        if (targetName in mountedNames) {
            // 重复 mount 是幂等的，不刷新生命周期。
            return DiffusionMountResult(
                mounted = true,
                snapshot = DiffusionRuntimeSnapshot(mountedNames, normalized),
            )
        }

        val nextNames = mountedNames.toMutableSet().apply { add(targetName) }
        val nextStates = normalized.toMutableList().apply {
            removeAll { it.ref.matches(target.ref) }
            add(
                DiffusionMountState(
                    ref = target.ref,
                    name = targetName,
                    mountedAt = now,
                    mountedModelId = currentModelId,
                    lastTurnCount = currentTurn,
                    invocationCount = 0,
                )
            )
        }
        val autoUnmounted = mutableListOf<DiffusionAutoUnmount>()
        val activePreset = preset?.takeIf { it.enabled }
        if (activePreset != null) {
            activePreset.toolRules
                .filter { it.target.matches(target.ref).not() }
                .filter { rule ->
                    rule.effectiveTriggers().any { trigger ->
                        trigger is ToolMountedTrigger &&
                            trigger.entries.any { it.matches(target.ref) }
                    } && activePreset.scope.includes(rule.target)
                }
                .forEach { rule ->
                    val victim = entries.firstOrNull { it.ref.matches(rule.target) } ?: return@forEach
                    if (victim.name !in nextNames) return@forEach
                    nextNames -= victim.name
                    nextStates.removeAll { it.ref.matches(victim.ref) }
                    autoUnmounted += DiffusionAutoUnmount(
                        ref = victim.ref,
                        name = victim.name,
                        reason = "mounted:${targetName}",
                        at = now,
                    )
                }
        }
        val ordered = nextNames.mapNotNull { name -> nextStates.firstOrNull { it.name == name } }
        return DiffusionMountResult(
            mounted = true,
            snapshot = DiffusionRuntimeSnapshot(
                mountedNames = nextNames,
                mountStates = ordered,
                lastAutoUnmount = autoUnmounted.lastOrNull(),
            ),
            autoUnmounted = autoUnmounted,
        )
    }

    fun unmount(
        mountedNames: Set<String>,
        mountStates: List<DiffusionMountState>,
        entries: List<DiffusionEntry>,
        targetName: String,
    ): DiffusionRuntimeSnapshot {
        val target = entries.firstOrNull { it.name == targetName }
        val nextNames = mountedNames - targetName
        val nextStates = mountStates.filterNot { state ->
            state.name == targetName || (target != null && state.ref.matches(target.ref))
        }
        return DiffusionRuntimeSnapshot(nextNames, nextStates)
    }

    fun markInvocationStarted(
        mountStates: List<DiffusionMountState>,
        ref: DiffusionEntryRef,
        now: Long,
        currentTurn: Long = 0,
    ): List<DiffusionMountState> = mountStates.map {
        if (it.ref.matches(ref)) {
            it.copy(
                lastInvocationStartedAt = now,
                lastTurnCount = currentTurn,
                invocationCount = it.invocationCount + 1,
            )
        } else {
            it
        }
    }

    fun markInvocationFinished(
        mountStates: List<DiffusionMountState>,
        ref: DiffusionEntryRef,
        now: Long,
    ): List<DiffusionMountState> = mountStates.map {
        if (it.ref.matches(ref)) it.copy(lastInvocationFinishedAt = now) else it
    }

    private fun removalReason(
        preset: DiffusionLifecyclePreset,
        rule: DiffusionToolRule?,
        state: DiffusionMountState?,
        now: Long,
        currentModelId: Uuid?,
        inFlight: Set<DiffusionEntryRef>,
        currentTurn: Long,
    ): String? {
        if (state == null) return null
        // 正在执行的调用优先于任何自动移除规则，包括模型切换。
        if (state.ref in inFlight) return null
        val ruleTriggers = rule?.effectiveTriggers().orEmpty()
        val idleTimeouts = buildList {
            addAll(
                preset.sharedRules.effectiveTriggers()
                    .filterIsInstance<IdleTimeoutTrigger>()
                    .map { it.timeoutMillis }
            )
            addAll(
                ruleTriggers
                    .filterIsInstance<IdleTimeoutTrigger>()
                    .map { it.timeoutMillis }
            )
        }.filter { it > 0 }
        val timeout = idleTimeouts.minOrNull()
        if (timeout != null) {
            val lastStarted = state.lastInvocationStartedAt
            val lastFinished = state.lastInvocationFinishedAt
            // 已开始但没有结束时间：视为仍在执行，不自动移除。
            if (lastStarted == null || (lastFinished != null && lastFinished >= lastStarted)) {
                val lastActivity = maxOf(state.mountedAt, lastFinished ?: state.mountedAt)
                val age = (now - lastActivity).coerceAtLeast(0L)
                if (age >= timeout) return "idle_timeout"
            }
        }
        val turnTriggers = buildList {
            addAll(preset.sharedRules.effectiveTriggers().filterIsInstance<TurnCountTrigger>())
            addAll(ruleTriggers.filterIsInstance<TurnCountTrigger>())
        }
        if (turnTriggers.any { trigger ->
                when (trigger.basis) {
                    TurnBasis.USER_TURNS -> currentTurn - (state.lastTurnCount ?: currentTurn) >= trigger.turns
                    TurnBasis.TOOL_INVOCATIONS -> state.invocationCount >= trigger.turns
                }
            }
        ) {
            return "turn_count"
        }
        val changed = state.mountedModelId != null &&
            currentModelId != null &&
            state.mountedModelId != currentModelId
        if (changed) {
            val modelTriggers = ruleTriggers.filterIsInstance<ModelChangeTrigger>()
            if (modelTriggers.any { it.matches(state.mountedModelId, currentModelId) }) {
                return "model_change"
            }
        }
        return null
    }
}

private fun ModelChangeTrigger.matches(mountedModelId: Uuid?, currentModelId: Uuid?): Boolean {
    if (mountedModelId == null || currentModelId == null || mountedModelId == currentModelId) return false
    if (fromModelIds.isNotEmpty() && mountedModelId !in fromModelIds) return false
    if (toModelIds.isNotEmpty() && currentModelId !in toModelIds) return false
    if (allowedModelIds.isNotEmpty() && currentModelId in allowedModelIds) return false
    return true
}

/**
 * 本地工具名到稳定 ref 的辅助；UI 构候选目录和测试共用。
 */
fun mcpRef(serverId: Uuid, toolName: String, displayName: String): DiffusionEntryRef =
    DiffusionEntryRef(kind = "mcp", key = "$serverId/$toolName", displayName = displayName)

fun McpTool.stableRef(serverId: Uuid, exposedName: String): DiffusionEntryRef =
    mcpRef(serverId, name, exposedName)
