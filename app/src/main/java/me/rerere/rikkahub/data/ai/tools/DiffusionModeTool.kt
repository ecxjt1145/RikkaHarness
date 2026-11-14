package me.rerere.rikkahub.data.ai.tools

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.mcp.McpBoundTool
import me.rerere.rikkahub.data.ai.mcp.McpManager
import me.rerere.rikkahub.data.ai.tools.local.LocalToolOption
import me.rerere.rikkahub.data.ai.tools.local.LocalTools
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.skills.SkillFrontmatterParser
import me.rerere.rikkahub.data.skills.SkillManager
import me.rerere.rikkahub.data.skills.SkillMetadata
import me.rerere.rikkahub.data.skills.SkillPaths
import me.rerere.rikkahub.utils.JsonInstant
import me.rerere.rikkahub.utils.JsonInstantPretty

const val DIFFUSION_MODE_TOOL_NAME = "diffusion_mode"

private const val MAX_LOOKUP_RESULTS = 50

private sealed interface HiddenEntry {
    val name: String
    val description: String

    data class Mcp(
        val binding: McpBoundTool,
    ) : HiddenEntry {
        override val name: String get() = binding.exposedName
        override val description: String get() = binding.tool.description.orEmpty()
    }

    data class Skill(
        val metadata: SkillMetadata,
    ) : HiddenEntry {
        override val name: String get() = "skill:${metadata.name}"
        override val description: String get() = metadata.description
    }

    data class LocalTool(val tool: Tool) : HiddenEntry {
        override val name: String get() = tool.name
        override val description: String get() = tool.description
    }
}

/**
 * 扩散模式：把 MCP 的隐藏工具和隐藏 Skill 放进一个按需查询目录。
 *
 * 隐藏条目不会进入普通工具列表，只有开启此本地工具后模型才能看到并调用它们。
 * 参考 dsh-diffusion-preset 的 call_directory 思路，但 RikkaHub 的工具执行层只接受
 * 固定的 Tool 列表，因此这里用单个入口完成 lookup/detail/call。
 */
fun createDiffusionModeTool(
    assistant: Assistant,
    mcpManager: McpManager,
    skillManager: SkillManager,
    localTools: LocalTools,
    hiddenLocalOptions: List<LocalToolOption>,
): Tool = Tool(
    name = DIFFUSION_MODE_TOOL_NAME,
    description = """
        Diffusion mode is a directory for tools and skills that are not normally visible to you.
        Use it when the task needs a capability that is not in your current tool list.
        Supported actions:
        - lookup: search hidden MCP tools and hidden skills; does not execute anything.
        - catalog: list hidden entries grouped by source.
        - detail: get the full schema of a hidden MCP tool, or the SKILL.md instructions of a hidden skill.
        - call: invoke a hidden MCP tool with an `arguments` object, or load a hidden skill's instructions.
        Hidden MCP tools still run on their configured server; their normal approval setting is honored.
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("action", buildJsonObject {
                    put("type", "string")
                    put("enum", buildJsonArray {
                        add("lookup")
                        add("catalog")
                        add("detail")
                        add("call")
                    })
                    put("description", "Operation to perform. Defaults to lookup when query/category is supplied, detail when name is supplied, otherwise catalog.")
                })
                put("query", buildJsonObject {
                    put("type", "string")
                    put("description", "Case-insensitive search text. Multiple space-separated terms must all match.")
                })
                put("category", buildJsonObject {
                    put("type", "string")
                    put("description", "Optional source filter: mcp, skill, or a server name.")
                })
                put("name", buildJsonObject {
                    put("type", "string")
                    put("description", "Exact hidden entry name: mcp__server__tool or skill:name.")
                })
                put("path", buildJsonObject {
                    put("type", "string")
                    put("description", "Optional relative file path inside a hidden skill directory.")
                })
                put("arguments", buildJsonObject {
                    put("type", "object")
                    put("description", "Arguments passed to a hidden MCP tool for action=call.")
                    put("additionalProperties", true)
                })
                put("limit", buildJsonObject {
                    put("type", "integer")
                    put("description", "Maximum lookup results, default 20, max 50.")
                })
            }
        )
    },
    needsApproval = { args ->
        val params = args.jsonObject
        val action = params.string("action")
        if (action != "call") {
            false
        } else {
            val name = params.string("name")
            val local = hiddenLocalEntries(assistant, localTools, hiddenLocalOptions)
                .firstOrNull { it.name == name }
            if (local != null) {
                local.tool.needsApproval(args)
            } else {
                mcpManager.getHiddenTools(assistant).any {
                    it.exposedName == name && it.tool.needsApproval
                }
            }
        }
    },
    execute = { args ->
        val params = args.jsonObject
        val entries = buildEntries(assistant, mcpManager, skillManager, localTools, hiddenLocalOptions)
        val action = params.string("action")?.lowercase()
            ?: when {
                !params.string("name").isNullOrBlank() -> "detail"
                !params.string("query").isNullOrBlank() || !params.string("category").isNullOrBlank() -> "lookup"
                else -> "catalog"
            }

        when (action) {
            "lookup" -> lookup(entries, params)
            "catalog" -> catalog(entries)
            "detail" -> detail(entries, params)
            "call" -> call(entries, params, mcpManager)
            else -> error("Unsupported diffusion mode action: $action")
        }
    },
)

private fun hiddenLocalEntries(
    assistant: Assistant,
    localTools: LocalTools,
    hiddenLocalOptions: List<LocalToolOption>,
): List<HiddenEntry.LocalTool> =
    hiddenLocalOptions
        .filter { it != LocalToolOption.DiffusionMode }
        .flatMap { option ->
            localTools.getTools(
                options = listOf(option),
                assistant = assistant,
                hiddenOptions = emptyList(),
                includeDiffusion = false,
            ).map { HiddenEntry.LocalTool(it) }
        }

private fun buildEntries(
    assistant: Assistant,
    mcpManager: McpManager,
    skillManager: SkillManager,
    localTools: LocalTools,
    hiddenLocalOptions: List<LocalToolOption>,
): List<HiddenEntry> {
    val mcpEntries = mcpManager.getHiddenTools(assistant).map { HiddenEntry.Mcp(it) }
    val hiddenSkillNames = assistant.hiddenSkills - assistant.enabledSkills
    val skillEntries = skillManager.listSkills()
        .filter { it.name in hiddenSkillNames }
        .map { HiddenEntry.Skill(it) }
    return mcpEntries + skillEntries + hiddenLocalEntries(assistant, localTools, hiddenLocalOptions)
}

private fun lookup(
    entries: List<HiddenEntry>,
    params: JsonObject,
): List<UIMessagePart> {
    val queryTerms = params.string("query")
        ?.lowercase()
        ?.split(Regex("\\s+"))
        ?.filter { it.isNotBlank() }
        .orEmpty()
    val category = params.string("category")?.lowercase()?.takeIf { it.isNotBlank() }
    val limit = (params["limit"]?.jsonPrimitive?.intOrNull ?: 20).coerceIn(1, MAX_LOOKUP_RESULTS)

    val results = entries.asSequence()
        .filter { entry ->
            when {
                category == null -> true
                category == "skill" || category == "skills" -> entry is HiddenEntry.Skill
                category == "mcp" -> entry is HiddenEntry.Mcp
                category == "local" || category == "tool" || category == "tools" -> entry is HiddenEntry.LocalTool
                entry is HiddenEntry.Mcp -> entry.binding.serverName.equals(category, ignoreCase = true)
                else -> false
            }
        }
        .filter { entry ->
            val haystack = buildString {
                append(entry.name)
                append(' ')
                append(entry.description)
                if (entry is HiddenEntry.Mcp) {
                    append(' ')
                    append(entry.binding.serverName)
                }
            }.lowercase()
            queryTerms.all { haystack.contains(it) }
        }
        .take(limit)
        .toList()

    val payload = buildJsonArray {
        results.forEach { entry ->
            add(buildJsonObject {
                put("name", entry.name)
                put(
                    "kind",
                    when (entry) {
                        is HiddenEntry.Mcp -> "mcp"
                        is HiddenEntry.Skill -> "skill"
                        is HiddenEntry.LocalTool -> "local"
                    },
                )
                if (entry is HiddenEntry.Mcp) {
                    put("server", entry.binding.serverName)
                }
                put("description", entry.description)
            })
        }
    }
    return listOf(UIMessagePart.Text(JsonInstantPretty.encodeToString(payload)))
}

private fun catalog(entries: List<HiddenEntry>): List<UIMessagePart> {
    val payload = buildJsonObject {
        put("mcp", buildJsonArray {
            entries.filterIsInstance<HiddenEntry.Mcp>().forEach { entry ->
                add(buildJsonObject {
                    put("name", entry.name)
                    put("server", entry.binding.serverName)
                    put("description", entry.description)
                })
            }
        })
        put("skills", buildJsonArray {
            entries.filterIsInstance<HiddenEntry.Skill>().forEach { entry ->
                add(buildJsonObject {
                    put("name", entry.name)
                    put("description", entry.description)
                })
            }
        })
        put("local", buildJsonArray {
            entries.filterIsInstance<HiddenEntry.LocalTool>().forEach { entry ->
                add(buildJsonObject {
                    put("name", entry.name)
                    put("description", entry.description)
                })
            }
        })
    }
    return listOf(UIMessagePart.Text(JsonInstantPretty.encodeToString(payload)))
}

private fun detail(
    entries: List<HiddenEntry>,
    params: JsonObject,
): List<UIMessagePart> {
    val name = params.string("name") ?: error("name is required for action=detail")
    val entry = entries.firstOrNull { it.name == name }
        ?: error("Hidden entry not found: $name")
    return when (entry) {
        is HiddenEntry.Mcp -> listOf(
            UIMessagePart.Text(
                buildJsonObject {
                    put("name", entry.name)
                    put("server", entry.binding.serverName)
                    put("description", entry.description)
                    entry.binding.tool.inputSchema?.let { schema ->
                        put("inputSchema", JsonInstant.encodeToJsonElement(schema))
                    }
                }.toString()
            )
        )

        is HiddenEntry.Skill -> listOf(UIMessagePart.Text(readSkill(entry.metadata, params.string("path"))))

        is HiddenEntry.LocalTool -> listOf(
            UIMessagePart.Text(
                buildJsonObject {
                    put("name", entry.name)
                    put("description", entry.description)
                    entry.tool.parameters()?.let { schema ->
                        put("inputSchema", JsonInstant.encodeToJsonElement(schema))
                    }
                }.toString()
            )
        )
    }
}

private suspend fun call(
    entries: List<HiddenEntry>,
    params: JsonObject,
    mcpManager: McpManager,
): List<UIMessagePart> {
    val name = params.string("name") ?: error("name is required for action=call")
    val entry = entries.firstOrNull { it.name == name }
        ?: error("Hidden entry not found: $name")
    return when (entry) {
        is HiddenEntry.Mcp -> {
            val arguments = params["arguments"]?.jsonObject ?: JsonObject(emptyMap())
            mcpManager.callTool(entry.binding.serverId, entry.binding.tool.name, arguments)
        }

        is HiddenEntry.Skill -> listOf(UIMessagePart.Text(readSkill(entry.metadata, params.string("path"))))

        is HiddenEntry.LocalTool -> {
            val arguments = params["arguments"] ?: JsonObject(emptyMap())
            entry.tool.execute(arguments)
        }
    }
}

private fun readSkill(skill: SkillMetadata, path: String?): String =
    if (path.isNullOrBlank()) {
        require(skill.skillFile.exists()) { "Skill '${skill.name}' not found" }
        SkillFrontmatterParser.extractBody(skill.skillFile.readText())
    } else {
        val target = SkillPaths.resolveSkillFile(skill.skillDir, path)
            ?: error("Path '$path' is outside the skill directory")
        require(target.exists()) { "File '$path' not found in skill '${skill.name}'" }
        target.readText()
    }

private fun JsonObject.string(name: String): String? =
    this[name]?.jsonPrimitive?.contentOrNull
