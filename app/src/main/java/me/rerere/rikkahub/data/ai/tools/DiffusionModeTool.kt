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
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionEntryRef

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
    fun takeLastAutoUnmounts(): List<DiffusionEntryRef> = emptyList()
    fun lastAutoUnmountSummary(): String? = null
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
            "mount" -> {
                val name = params.string("name") ?: error("name is required for action=mount")
                val mounted = controller.mount(name)
                if (!mounted) error("Hidden entry not found: $name")
                val autoUnmounted = controller.takeLastAutoUnmounts()
                listOf(
                    UIMessagePart.Text(
                        buildJsonObject {
                            put("ok", true)
                            put("mounted", true)
                            put("name", name)
                            put("auto_unmounted", buildJsonArray {
                                autoUnmounted.forEach { add(it.displayName.ifBlank { it.key }) }
                            })
                            put("message", "The tool is now in your normal tool list and can be called directly from the next step.")
                        }.toString()
                    )
                )
            }
            "unmount" -> {
                val name = params.string("name") ?: error("name is required for action=unmount")
                controller.unmount(name)
                listOf(
                    UIMessagePart.Text(
                        buildJsonObject {
                            put("ok", true)
                            put("mounted", false)
                            put("name", name)
                        }.toString()
                    )
                )
            }
            else -> error("Unsupported diffusion mode action: $action")
        }
    },
)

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
    }
    return listOf(UIMessagePart.Text(JsonInstantPretty.encodeToString(payload)))
}

private fun JsonObject.string(name: String): String? =
    this[name]?.jsonPrimitive?.contentOrNull
