package me.rerere.rikkahub.data.ai.tools.diffusion

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** 扩散挂载/解挂的发起方。 */
@Serializable
enum class DiffusionChangeActor {
    @SerialName("model")
    MODEL, // 模型自己调 diffusion_mode

    @SerialName("user")
    USER, // 用户在工具管理里手动挂/摘

    @SerialName("preset")
    PRESET, // 生命周期预设自动卸载

    @SerialName("catalog")
    CATALOG, // 条目离开扩散目录被动掉落
}

/**
 * 一条扩散挂载/解挂记录。保存在 [me.rerere.rikkahub.data.model.ConversationConfig] 里，
 * 由 diffusion_mode 的报告展示给模型，让它知道自己错过了什么。
 */
@Serializable
data class DiffusionChangeEvent(
    val name: String,
    val mounted: Boolean,
    val actor: DiffusionChangeActor,
    /** PRESET 时的原始 reason，例如 "idle_timeout" / "mounted:foo" / "model_change" */
    val reason: String? = null,
    val at: Long = System.currentTimeMillis(),
)

/** 事件日志最多保留的条数，超出时丢弃最旧的。 */
internal const val DIFFUSION_CHANGE_LOG_LIMIT = 20

/** 追加一条事件并按上限裁剪，返回新的列表。 */
internal fun List<DiffusionChangeEvent>.appended(event: DiffusionChangeEvent): List<DiffusionChangeEvent> =
    (this + event).takeLast(DIFFUSION_CHANGE_LOG_LIMIT)

/**
 * 事件在报告里的发起方说明。用人类可读的短语，绝不把 "idle_timeout" 之类的原始 code 漏出去。
 */
internal fun DiffusionChangeEvent.actorLabel(): String = when (actor) {
    DiffusionChangeActor.MODEL -> "you"
    DiffusionChangeActor.USER -> "user"
    DiffusionChangeActor.PRESET -> "preset: " + presetReasonLabel(reason)
    DiffusionChangeActor.CATALOG -> "no longer in the catalogue"
}

private fun presetReasonLabel(reason: String?): String = when {
    reason == null -> "lifecycle rule"
    reason == "idle_timeout" -> "idle window elapsed"
    reason == "turn_count" -> "turn limit reached"
    reason == "model_change" -> "model switched"
    reason.startsWith("mounted:") -> "another tool was mounted"
    else -> "lifecycle rule"
}

/** 报告里的一行，例如 `- \`bar\` (preset: idle window elapsed)`。 */
internal fun DiffusionChangeEvent.reportLine(): String {
    val sign = if (mounted) "+" else "-"
    return "$sign `${name}` (${actorLabel()})"
}

/** 报告里的整段「Recent changes」，[events] 为空时返回 null。 */
internal fun buildRecentChangesSection(events: List<DiffusionChangeEvent>): String? {
    if (events.isEmpty()) return null
    return buildString {
        append("Recent changes:")
        events.forEach { event ->
            append('\n')
            append(event.reportLine())
        }
    }
}

/** 模型自己 mount 产生的事件：真正新挂上才算一条，预设连带卸载的各自记 PRESET。 */
internal fun mountEvents(
    name: String,
    wasMounted: Boolean,
    autoUnmounted: List<DiffusionAutoUnmount>,
): List<DiffusionChangeEvent> = buildList {
    if (!wasMounted) {
        add(DiffusionChangeEvent(name = name, mounted = true, actor = DiffusionChangeActor.MODEL))
    }
    autoUnmounted.forEach { unmount ->
        add(
            DiffusionChangeEvent(
                name = unmount.name,
                mounted = false,
                actor = DiffusionChangeActor.PRESET,
                reason = unmount.reason,
            )
        )
    }
}

/** 模型自己 unmount 产生的事件；没有真正卸下来时不记。 */
internal fun unmountEvents(name: String, changed: Boolean): List<DiffusionChangeEvent> =
    if (changed) {
        listOf(DiffusionChangeEvent(name = name, mounted = false, actor = DiffusionChangeActor.MODEL))
    } else {
        emptyList()
    }

/** 条目离开扩散目录后被动掉落。 */
internal fun catalogDropEvents(dropped: Collection<String>): List<DiffusionChangeEvent> =
    dropped.map {
        DiffusionChangeEvent(name = it, mounted = false, actor = DiffusionChangeActor.CATALOG)
    }
