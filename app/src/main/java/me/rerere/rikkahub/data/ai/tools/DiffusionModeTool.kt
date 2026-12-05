package me.rerere.rikkahub.data.ai.tools

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.utils.JsonInstantPretty
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionAutoUnmount
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionChangeEvent
import me.rerere.rikkahub.data.ai.tools.diffusion.buildRecentChangesSection
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionEntryRef
import me.rerere.rikkahub.data.ai.tools.diffusion.diffusionUnmountReportLine

const val DIFFUSION_MODE_TOOL_NAME = "diffusion_mode"

private const val MAX_LIST_RESULTS = 50

/** 扩散目录中的一个隐藏条目。工具本身在挂载后由正常工具列表提供。 */
data class DiffusionEntry(
    val name: String,
    val description: String,
    val kind: String,
    val server: String? = null,
    val ref: DiffusionEntryRef = DiffusionEntryRef(kind = kind, key = name, displayName = name),
)

/**
 * 扩散模式只负责暴露/收回隐藏工具，不执行任何被隐藏的工具。
 *
 * 具体工具由 [ChatToolSession] 根据当前挂载状态加入普通工具列表；因此挂载后
 * 模型下一步就能直接看到工具 schema、system prompt，并像普通工具一样调用。
 */
interface DiffusionToolController {
    fun entries(): List<DiffusionEntry>
    fun mountedNames(): Set<String>
    suspend fun mount(name: String): Boolean
    suspend fun unmount(name: String): Boolean

    /** 取走自上次调用以来被预设自动卸载的条目，带完整原因。 */
    fun takeLastAutoUnmounts(): List<DiffusionAutoUnmount> = emptyList()

    fun lastAutoUnmountSummary(): String? = null

    /** 最近一次自动卸载的原始记录；摘要字符串已经丢掉了原因语义，解释要用它。 */
    fun lastAutoUnmountEntry(): DiffusionAutoUnmount? = null

    /** 当前生效预设的 scope 是否包含该条目；只用于解释规则为什么能在 scope 外触发。 */
    fun scopeIncludes(name: String): Boolean = true

    /** 最近的挂载/解挂记录，最旧的在前；报告里用来告诉模型错过什么。 */
    fun recentDiffusionChanges(): List<DiffusionChangeEvent> = emptyList()
}

fun createDiffusionModeTool(controller: DiffusionToolController): Tool = Tool(
    name = DIFFUSION_MODE_TOOL_NAME,
    description = """
        Diffusion mode controls hidden tools and skills.
        Use `list` to inspect hidden entries, `mount` to make one available, and `unmount` to hide it again.
        A mounted tool is added to your normal tool list from the next model step, including its schema and system prompt.
        Call the mounted tool directly; never try to execute it through this tool.
        Mounted state belongs to the current conversation. It stays until explicitly unmounted,
        or until the user-selected lifecycle preset automatically removes it (idle/model-change/another-tool-mounted rules).
        Every action returns a `report` that says what is mounted now and why anything was removed.
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("action", buildJsonObject {
                    put("type", "string")
                    put("enum", buildJsonArray {
                        add("list")
                        add("mount")
                        add("unmount")
                    })
                    put("description", "Operation: list hidden entries, mount one, or unmount one.")
                })
                put("name", buildJsonObject {
                    put("type", "string")
                    put("description", "Exact hidden entry name from `list`, such as mcp__server__tool, a local tool name, or skill:name.")
                })
                put("query", buildJsonObject {
                    put("type", "string")
                    put("description", "Optional case-insensitive search text for action=list.")
                })
                put("category", buildJsonObject {
                    put("type", "string")
                    put("description", "Optional list filter: mcp, local, skill, or a server name.")
                })
                put("limit", buildJsonObject {
                    put("type", "integer")
                    put("description", "Maximum list results, default 20, max 50.")
                })
            },
            required = listOf("action"),
        )
    },
    needsApproval = { false },
    execute = { args ->
        val params = args.jsonObject
        val action = params.string("action")?.lowercase()
            ?: error("action is required")
        when (action) {
            "list" -> listEntries(controller, params)
            "mount" -> mountEntry(controller, params)
            "unmount" -> unmountEntry(controller, params)
            else -> error("Unsupported diffusion mode action: $action")
        }
    },
)

private suspend fun mountEntry(
    controller: DiffusionToolController,
    params: JsonObject,
): List<UIMessagePart> {
    val name = params.string("name") ?: error("name is required for action=mount")
    // 名字写错是模型能自己纠正的错误，不该把整轮对话推进异常分支
    if (!controller.mount(name)) {
        return listOf(
            UIMessagePart.Text(
                buildJsonObject {
                    put("ok", false)
                    put("mounted", false)
                    put("name", name)
                    put(
                        "report",
                        "No hidden entry named `$name`. Use `diffusion_mode` with `action=list` " +
                            "to see the exact names; names are case-sensitive.",
                    )
                }.toString()
            )
        )
    }
    val autoUnmounted = controller.takeLastAutoUnmounts()
    val report = buildString {
        append("Mounted `$name`. It is now in your tool list with the full schema; ")
        append("call it directly from the next step, not through `diffusion_mode`.")
        if (autoUnmounted.isNotEmpty()) {
            append("\n\nAuto-unmounted by the preset:")
            autoUnmounted.forEach { unmount ->
                append("\n- ")
                append(diffusionUnmountReportLine(unmount))
                // 规则命中的是被卸载项，触发它的是刚挂载的工具；两者 scope 不一致时说明一下
                if (unmount.reason.startsWith("mounted:") && !controller.scopeIncludes(name)) {
                    append(". This rule comes from the preset's tool rule for `$name`; ")
                    append("the scope check is what allowed it to fire.")
                }
            }
        }
        append("\n\n")
        append(mountedStateLine(controller))
        buildRecentChangesSection(controller.recentDiffusionChanges())?.let {
            append("\n\n")
            append(it)
        }
    }
    return listOf(
        UIMessagePart.Text(
            buildJsonObject {
                put("ok", true)
                put("mounted", true)
                put("name", name)
                put("auto_unmounted", buildJsonArray {
                    autoUnmounted.forEach { add(it.ref.displayName.ifBlank { it.ref.key }) }
                })
                put("message", "The tool is now in your normal tool list and can be called directly from the next step.")
                put("report", report)
            }.toString()
        )
    )
}

private suspend fun unmountEntry(
    controller: DiffusionToolController,
    params: JsonObject,
): List<UIMessagePart> {
    val name = params.string("name") ?: error("name is required for action=unmount")
    if (controller.entries().none { it.name == name }) {
        return listOf(
            UIMessagePart.Text(
                buildJsonObject {
                    put("ok", false)
                    put("mounted", false)
                    put("name", name)
                    put("report", "`$name` is not in the diffusion catalogue at all.")
                }.toString()
            )
        )
    }
    // unmount 只返回 Boolean，调用前先记下真实状态，报告才能说实话
    val wasMounted = name in controller.mountedNames()
    controller.unmount(name)
    val report = buildString {
        if (wasMounted) {
            append("Unmounted `$name`. It is no longer in your tool list.")
        } else {
            append("`$name` was not mounted, so nothing changed.")
        }
        append("\n\n")
        append(mountedStateLine(controller))
        buildRecentChangesSection(controller.recentDiffusionChanges())?.let {
            append("\n\n")
            append(it)
        }
    }
    return listOf(
        UIMessagePart.Text(
            buildJsonObject {
                put("ok", true)
                put("mounted", false)
                put("name", name)
                put("report", report)
            }.toString()
        )
    )
}

/** 当前仍在扩散目录里的挂载项，排序后用于稳定输出。 */
private fun mountedNow(controller: DiffusionToolController): List<String> {
    val available = controller.entries().mapTo(HashSet()) { it.name }
    return controller.mountedNames().filter { it in available }.sorted()
}

private fun mountedStateLine(controller: DiffusionToolController): String {
    val names = mountedNow(controller)
    return if (names.isEmpty()) {
        "Nothing else is mounted right now."
    } else {
        "Currently mounted: " + names.joinToString(", ") { "`$it`" }
    }
}

private fun listEntries(
    controller: DiffusionToolController,
    params: JsonObject,
): List<UIMessagePart> {
    val queryTerms = params.string("query")
        ?.lowercase()
        ?.split(Regex("\\s+"))
        ?.filter { it.isNotBlank() }
        .orEmpty()
    val category = params.string("category")?.lowercase()?.takeIf { it.isNotBlank() }
    val limit = (params["limit"]?.jsonPrimitive?.intOrNull ?: 20).coerceIn(1, MAX_LIST_RESULTS)
    val availableEntries = controller.entries()
    val availableNames = availableEntries.mapTo(HashSet()) { it.name }
    // 只报告当前仍在扩散目录中的挂载项；工具被关闭/移除后不能继续显示“已挂载”。
    val mounted = controller.mountedNames().filterTo(LinkedHashSet()) { it in availableNames }

    val entries = availableEntries
        .asSequence()
        .filter { entry ->
            when {
                category == null -> true
                category == "skill" || category == "skills" -> entry.kind == "skill"
                category == "local" || category == "tool" || category == "tools" -> entry.kind == "local"
                category == "mcp" -> entry.kind == "mcp"
                else -> entry.server?.equals(category, ignoreCase = true) == true
            }
        }
        .filter { entry ->
            val haystack = buildString {
                append(entry.name)
                append(' ')
                append(entry.description)
                entry.server?.let { server ->
                    append(' ')
                    append(server)
                }
            }.lowercase()
            queryTerms.all { haystack.contains(it) }
        }
        .take(limit)
        .toList()

    val report = buildString {
        if (mounted.isEmpty()) {
            append("Nothing is mounted.")
        } else {
            append("Mounted (${mounted.size}): ")
            append(mounted.sorted().joinToString(", ") { "`$it`" })
            append('.')
        }
        append("\n\n")
        append("Showing ${entries.size} of ${availableEntries.size} hidden entries")
        val filters = buildList {
            if (queryTerms.isNotEmpty()) add("matching `${queryTerms.joinToString(" ")}`")
            category?.let { add("in category `$it`") }
        }
        if (filters.isNotEmpty()) {
            append(' ')
            append(filters.joinToString(" "))
        }
        append('.')
        controller.lastAutoUnmountEntry()?.let { unmount ->
            append("\n\nLast auto-unmount: ")
            append(diffusionUnmountReportLine(unmount))
            append('.')
        }
        if (entries.isEmpty() && availableEntries.isNotEmpty()) {
            append("\n\nNothing matches the current filter; drop `query` and `category` to see all ")
            append(availableEntries.size)
            append(" hidden entries.")
        }
        if (mounted.isEmpty() && availableEntries.isNotEmpty()) {
            append("\n\nNothing is mounted; mount one by its exact name with `action=mount`.")
        }
    }

    val payload = buildJsonObject {
        controller.lastAutoUnmountSummary()?.let { put("last_auto_unmount", it) }
        put("mounted", buildJsonArray {
            mounted.sorted().forEach { add(it) }
        })
        put("entries", buildJsonArray {
            entries.forEach { entry ->
                add(buildJsonObject {
                    put("name", entry.name)
                    put("kind", entry.kind)
                    entry.server?.let { put("server", it) }
                    put("description", entry.description)
                    put("mounted", entry.name in mounted)
                })
            }
        })
        put("report", report)
    }
    return listOf(UIMessagePart.Text(JsonInstantPretty.encodeToString(payload)))
}

private fun JsonObject.string(name: String): String? =
    this[name]?.jsonPrimitive?.contentOrNull
