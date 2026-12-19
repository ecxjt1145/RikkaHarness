package me.rerere.rikkahub.data.ai.tools

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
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
import me.rerere.rikkahub.data.ai.tools.diffusion.CatalogPlacement
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionGuideStyle
import me.rerere.rikkahub.data.ai.tools.diffusion.buildCatalogBlock
import me.rerere.rikkahub.data.ai.tools.diffusion.CategoryMembers
import me.rerere.rikkahub.data.ai.tools.diffusion.categoryMemberText
import me.rerere.rikkahub.data.ai.tools.diffusion.diffusionCategoryCount
import me.rerere.rikkahub.data.ai.tools.diffusion.diffusionGuideText
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionSearchFallback
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionSearchOutcome
import me.rerere.rikkahub.data.ai.tools.diffusion.planSearch
import me.rerere.rikkahub.data.ai.tools.diffusion.serialName
import me.rerere.rikkahub.data.ai.tools.diffusion.diffusionUnmountReportLine
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionToolCategory
import me.rerere.rikkahub.data.ai.tools.diffusion.findByName

const val DIFFUSION_MODE_TOOL_NAME = "diffusion_mode"

private const val MAX_LIST_RESULTS = 50
private const val DEFAULT_LIST_RESULTS = 20

/** 结果里每条摘要截到这个长度，schema 体积和输出体积都是成本。 */
private const val SUMMARY_CHARS = 160

/** 扩散目录中的一个隐藏条目。工具本身在挂载后由正常工具列表提供。 */
data class DiffusionEntry(
    val name: String,
    /** 摘要 key，见 [catalogEntryId]；和工具目录页共用同一套 id。 */
    val id: String,
    val description: String,
    /** 用户写的一行摘要。catalog 的全部内容就是它；空则回退到 [description]。 */
    val summary: String = "",
    val kind: String,
    val server: String? = null,
    val ref: DiffusionEntryRef = DiffusionEntryRef(kind = kind, key = name, displayName = name),
) {
    /** 模型看到的那一行。 */
    val line: String get() = summary.ifBlank { description }
}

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

    /** 最近的挂载/解挂记录，最旧的在前；报告里告诉模型错过什么。 */
    fun recentDiffusionChanges(): List<DiffusionChangeEvent> = emptyList()

    /** 检索查不到时的回退档位，来自设置页。 */
    fun searchFallback(): DiffusionSearchFallback = DiffusionSearchFallback.GUIDED

    /** 目录引导的详细程度，来自设置页。 */
    fun guideStyle(): DiffusionGuideStyle = DiffusionGuideStyle.STANDARD

    /** 目录写到哪：会话开头 / 扩散模式 / 系统提示词。 */
    fun catalogPlacement(): CatalogPlacement = CatalogPlacement.SYSTEM_PROMPT

    /**
     * 直接开放（不走扩散）的条目 ref：常规工具列表里就能看到的 MCP 工具、本地工具、技能。
     *
     * 自定义分类只要有一个成员在扩散目录（[entries]）或这里，这个分类对这个助手就还有
     * 意义，才会写进给模型看的目录文字；一个都不在的分类不出现。
     */
    fun exposedRefs(): List<DiffusionEntryRef> = emptyList()

    /**
     * 用户自定义的工具分类（大分类）。默认没有。
     *
     * catalog 结果里会带上每个启用分类的名字和它的 catalog 文字；search / mount /
     * unmount 的 `category` 参数也能按分类名走。
     */
    fun toolCategories(): List<DiffusionToolCategory> = emptyList()
}

/**
 * 目录工具。
 *
 * 引导写在 [description] 里而不是系统提示词里：工具定义本来就在请求前缀最前，
 * 挂载状态一变它就在变，加这段不额外增加缓存失效面；而系统提示词参与 persona 锚定，
 * 往里塞功能说明会和用户自己的人格设定打架。
 */
fun createDiffusionModeTool(controller: DiffusionToolController): Tool = Tool(
    name = DIFFUSION_MODE_TOOL_NAME,
    description = buildString {
        val guide = diffusionGuideText(controller.guideStyle(), diffusionCategoryCount(controller.entries()))
        if (guide.isNotBlank()) {
            append(guide)
            append("\n\nLoading an entry only makes it available as a normal tool from the next step; ")
            append("it does not call it.")
        }
        // 写入位置「扩散模式」：目录文字写进工具描述（工具定义的一部分）
        if (controller.catalogPlacement() == CatalogPlacement.DIFFUSION_MODE) {
            val block = buildDiffusionCatalogBlock(controller)
            if (block.isNotBlank()) {
                if (isNotEmpty()) append("\n\n")
                append(block)
            }
        }
    },
    // 写入位置「系统提示词」：由 ChatRequestFactory 追加在助手提示词和记忆之后；其余位置这里返回空
    systemPrompt = { _, _ ->
        if (controller.catalogPlacement() == CatalogPlacement.SYSTEM_PROMPT) {
            buildDiffusionCatalogBlock(controller)
        } else {
            ""
        }
    },
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("action", buildJsonObject {
                    put("type", "string")
                    put("enum", buildJsonArray {
                        add("catalog")
                        add("search")
                        add("mount")
                        add("unmount")
                        add("reset")
                    })
                    put(
                        "description",
                        "What to do. catalog: category outline without entry names. " +
                            "search: find entries by `query` or `category`. " +
                            "mount / unmount: load or unload entries by `names` or a whole `category`. " +
                            "reset: unload everything. Optional — when omitted: `names` → mount, " +
                            "`query` or `category` → search, nothing → catalog.",
                    )
                })
                put("names", buildJsonObject {
                    put("type", "array")
                    put("items", buildJsonObject { put("type", "string") })
                    put(
                        "description",
                        "Exact entry names to load or unload. Case-sensitive. " +
                            "\"*\" matches every entry, \"prefix*\" matches a prefix group.",
                    )
                })
                put("query", buildJsonObject {
                    put("type", "string")
                    put(
                        "description",
                        "Words to look for in entry names, summaries and descriptions. " +
                            "All words must match; Chinese and English synonyms are expanded.",
                    )
                })
                put("category", buildJsonObject {
                    put("type", "string")
                    put(
                        "description",
                        "A category: a server name, local, skills, mcp, or a custom category name. " +
                            "With search: lists entries in it. " +
                            "With mount / unmount: loads or unloads the whole category.",
                    )
                })
                put("offset", buildJsonObject {
                    put("type", "integer")
                    put("description", "Search results to skip. Default 0.")
                })
                put("limit", buildJsonObject {
                    put("type", "integer")
                    put("description", "Maximum search results. Default $DEFAULT_LIST_RESULTS, max $MAX_LIST_RESULTS.")
                })
            },
        )
    },
    needsApproval = { false },
    execute = { args ->
        val params = args.jsonObject
        when (val action = resolveAction(params)) {
            "catalog" -> catalogEntries(controller)
            "search" -> searchEntries(controller, params)
            "mount" -> mountEntries(controller, params)
            "unmount" -> unmountEntries(controller, params)
            "reset" -> resetEntries(controller)
            else -> error("Unsupported diffusion mode action: $action")
        }
    },
)

/** `list` 是旧名字，保留为 search 的别名，避免旧会话里的调用直接失败。 */
private fun resolveAction(params: JsonObject): String {
    val explicit = params.string("action")?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
    when (explicit) {
        null, "" -> Unit
        "list" -> return "search"
        else -> return explicit
    }
    return when {
        namesOf(params).isNotEmpty() -> "mount"
        params.string("query")?.isNotBlank() == true -> "search"
        params.string("category")?.isNotBlank() == true -> "search"
        else -> "catalog"
    }
}

private fun namesOf(params: JsonObject): List<String> {
    // `name` 是单名旧字段，老会话里可能还在用
    // `entries` 是 schema 注入时给模型看的名字清单，语义和 names 相同
    val raw = params["names"] ?: params["entries"] ?: params["name"] ?: return emptyList()
    val values = when (raw) {
        is JsonArray -> raw.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        is JsonPrimitive -> listOfNotNull(raw.contentOrNull)
        else -> emptyList()
    }
    return values.map { it.trim() }.filter { it.isNotBlank() }
}

/** 目录里给模型看的分组。MCP 按 server 粗分，其余按 kind。 */
private fun categoryOf(entry: DiffusionEntry): String = when (entry.kind) {
    "skill" -> "skills"
    "local" -> "local"
    "mcp" -> entry.server?.takeIf { it.isNotBlank() } ?: "mcp"
    else -> entry.kind
}

/**
 * 未挂载目录的文本块：描述型写入位置（对话开头 / 系统提示词）用。
 *
 * 三个写入位置共用同一份文本（都走 [buildCatalogBlock]）。
 */
fun buildDiffusionCatalogBlock(controller: DiffusionToolController): String = buildCatalogBlock(
    allEntries = controller.entries(),
    categoryOf = ::categoryOf,
    categories = controller.toolCategories(),
    exposedRefs = controller.exposedRefs(),
)

// ---------------------------------------------------------------- catalog

private fun catalogEntries(controller: DiffusionToolController): List<UIMessagePart> {
    val entries = controller.entries()
    val mounted = controller.mountedNames()
    val exposedRefs = controller.exposedRefs()
    val groups = entries
        .groupBy { categoryOf(it) }
        .toSortedMap()
    // 用户自定义分类（大分类）：成员按 ref 与当前扩散目录 / 直接开放的工具求交集。
    // 一个成员都不在（既不在扩散目录、也没直接开放）的分类不列——只剩名字和 catalog
    // 文字会让模型以为那些工具现在还能挂。
    val customViews = controller.toolCategories()
        .filter { it.enabled && it.name.isNotBlank() }
        .mapNotNull { category ->
            val hidden = entries.filter { category.contains(it) }
            val exposed = exposedRefs.count { category.contains(it) }
            if (hidden.isEmpty() && exposed == 0) null else Triple(category, hidden, exposed)
        }

    val report = buildString {
        if (entries.isEmpty()) {
            append("The catalogue is empty: every tool is either in your tool list or switched off. ")
            append("Nothing needs loading.")
            if (customViews.isEmpty()) return@buildString
        } else {
            append("Catalogue: ${entries.size} entries in ${groups.size} ")
            append(if (groups.size == 1) "category" else "categories")
            append(", ${mounted.size} loaded.")
        }
        if (customViews.isNotEmpty()) {
            append("\n\nCustom categories (load a whole one with ")
            append("`{\"action\": \"mount\", \"category\": \"<name>\"}`):")
            customViews.forEach { (category, hidden, exposed) ->
                val loaded = hidden.count { it.name in mounted }
                append("\n- ")
                append(category.name)
                append(": ")
                append(categoryMemberText(CategoryMembers(hidden.size, exposed)))
                if (loaded > 0) {
                    append(", ")
                    append(loaded)
                    append(" loaded")
                }
                // 分类自己的 catalog 原样给模型看——这句就是用户写给模型的大类说明
                val catalog = category.catalog.trim()
                if (catalog.isNotEmpty()) {
                    append("\n  ")
                    append(catalog.replace("\n", "\n  "))
                }
            }
            if (groups.isNotEmpty()) append("\n\nCatalogue groups:")
        }
        // 分类大纲只给数量，不给条目名；要条目名必须走 search
        groups.forEach { (category, items) ->
            val loaded = items.count { it.name in mounted }
            append("\n- ")
            append(category)
            append(": ")
            append(items.size)
            append(if (items.size == 1) " entry" else " entries")
            if (loaded > 0) {
                append(", ")
                append(loaded)
                append(" loaded")
            }
        }
        if (groups.isNotEmpty()) {
            append("\n\nBrowse one category with ")
            append("`{\"category\": \"<name>\"}`, or look for something specific with ")
            append("`{\"query\": \"<words>\"}`.")
        }
    }

    val payload = buildJsonObject {
        put("stage", "catalog")
        put("total", entries.size)
        put("loaded_count", mounted.size)
        put("categories", buildJsonArray {
            groups.forEach { (category, items) ->
                add(buildJsonObject {
                    put("category", category)
                    put("count", items.size)
                    put("loaded", items.count { it.name in mounted })
                })
            }
        })
        put("custom_categories", buildJsonArray {
            customViews.forEach { (category, hidden, exposed) ->
                add(buildJsonObject {
                    put("name", category.name)
                    put("catalog", category.catalog)
                    put("count", hidden.size)
                    put("loaded", hidden.count { it.name in mounted })
                    put("exposed", exposed)
                })
            }
        })
        put("report", report)
    }
    return listOf(UIMessagePart.Text(JsonInstantPretty.encodeToString(payload)))
}

// ---------------------------------------------------------------- search

/**
 * 词扩表。
 *
 * 用户和模型会用中文描述能力，而目录里的名字和描述都是英文，直接按原词匹配
 * 命中率接近零。同一组里的词互相等价，双向展开，所以中英都能查。
 */
private val ALIAS_GROUPS: List<List<String>> = listOf(
    listOf("文档", "文件", "doc", "docs", "docx", "office", "document", "file", "files"),
    listOf("表格", "excel", "xlsx", "sheet", "spreadsheet", "csv"),
    listOf("爬虫", "抓取", "crawl", "crawler", "scrape", "scraper", "extract"),
    listOf("逆向", "反编译", "脱壳", "reverse", "decompile", "disassemble", "apk"),
    listOf("搜索", "查找", "检索", "search", "find", "grep", "query", "locate"),
    listOf("读取", "查看", "read", "cat", "open", "view", "show"),
    listOf("写入", "编辑", "修改", "write", "edit", "save", "patch", "modify"),
    listOf("执行", "运行", "命令", "exec", "run", "shell", "bash", "command", "terminal"),
    listOf("图片", "图像", "照片", "image", "picture", "photo", "img", "graphic"),
    listOf("语音", "朗读", "speech", "tts", "audio", "voice", "speak"),
    listOf("时间", "日期", "time", "date", "clock", "now", "calendar"),
    listOf("日历", "日程", "calendar", "event", "schedule", "reminder"),
    listOf("剪贴板", "剪切板", "clipboard", "paste", "copy"),
    listOf("图表", "绘图", "chart", "graph", "plot", "diagram"),
    listOf("屏幕", "使用时间", "screen", "usage", "app", "foreground"),
    listOf("技能", "skill", "skills"),
    listOf("网络", "网页", "web", "http", "fetch", "url", "network", "browse"),
    listOf("下载", "download", "fetch", "save", "mirror"),
    listOf("数据库", "database", "sql", "db", "query"),
    listOf("压缩", "打包", "zip", "archive", "compress", "tar"),
    listOf("解压", "解包", "unzip", "extract", "decompress"),
    listOf("签名", "sign", "signature", "keystore", "cert"),
    listOf("权限", "提权", "permission", "root", "su", "sudo", "privilege"),
    listOf("日志", "log", "logs", "debug", "trace"),
    listOf("相机", "拍照", "camera", "photo", "capture", "shot"),
    listOf("地图", "定位", "map", "location", "geo", "gps"),
    listOf("清单", "manifest", "package", "info", "metadata"),
)

private fun expandTerm(term: String): Set<String> {
    val group = ALIAS_GROUPS.firstOrNull { term in it } ?: return setOf(term)
    return group.toSet()
}

private fun strongHaystack(entry: DiffusionEntry): String = buildString {
    append(entry.name)
    append(' ')
    append(entry.kind)
    entry.server?.let {
        append(' ')
        append(it)
    }
}.lowercase()

private fun haystack(entry: DiffusionEntry): String = buildString {
    append(strongHaystack(entry))
    append(' ')
    // 用户写的摘要也算检索语料：他照着摘要的词去搜，必须搜得到
    append(entry.summary)
    append(' ')
    append(entry.description)
}.lowercase()

/**
 * 英文词按边界匹配，中文按子串。
 *
 * 纯 contains 会让 `app` 命中 `apply_patch`、`run` 命中 `truncate`、`date` 命中
 * `update`——短词的假阳性比查不到更费上下文。下划线算边界，所以 `dex` 仍然
 * 能命中 `apk_dex_list`。
 */
private fun matchesTerm(text: String, variants: Set<String>): Boolean = variants.any { variant ->
    if (variant.all { it.code < 0x80 }) {
        Regex("(?<![a-z0-9])${Regex.escape(variant)}(?![a-z0-9])").containsMatchIn(text)
    } else {
        text.contains(variant)
    }
}

private fun searchEntries(
    controller: DiffusionToolController,
    params: JsonObject,
): List<UIMessagePart> {
    val mounted = controller.mountedNames()
    val terms = params.string("query")
        ?.lowercase()
        ?.split(Regex("\\s+"))
        ?.filter { it.isNotBlank() }
        .orEmpty()
    val category = params.string("category")?.lowercase()?.takeIf { it.isNotBlank() }
    val offset = (params["offset"]?.jsonPrimitive?.intOrNull ?: 0).coerceAtLeast(0)
    val limit = (params["limit"]?.jsonPrimitive?.intOrNull ?: DEFAULT_LIST_RESULTS)
        .coerceIn(1, MAX_LIST_RESULTS)
    val policy = controller.searchFallback()
    val customCategories = controller.toolCategories()
    // 按自定义分类搜索时，把用户写的 catalog 放在结果最前面
    val categoryPrelude = customCategoryPrelude(customCategories, category)

    val outcome = planSearch(
        policy = policy,
        terms = terms,
        pool = controller.entries().filter { matchesCategory(it, category, customCategories) },
        category = category,
        haystack = ::haystack,
        strongHaystack = ::strongHaystack,
        matches = ::matchesTerm,
        expand = ::expandTerm,
        groupOf = ::categoryOf,
    )

    val tier = policy.serialName()
    return when (outcome) {
        is DiffusionSearchOutcome.Entries -> {
            val page = outcome.entries.drop(offset).take(limit)
            val report = buildString {
                if (categoryPrelude.isNotEmpty()) {
                    append(categoryPrelude)
                    append("\n\n")
                }
                outcome.note?.let {
                    append(it)
                    append("\n\n")
                }
                if (page.isEmpty()) {
                    append("No entries to show")
                    if (category != null) append(" in `$category`")
                    append('.')
                } else {
                    append("Showing ${page.size} of ${outcome.entries.size} matching entries")
                    if (terms.isNotEmpty()) append(" for `${terms.joinToString(" ")}`")
                    if (category != null) append(" in `$category`")
                    append('.')
                    page.forEach { entry -> append(entryLine(entry, mounted)) }
                }
                controller.lastAutoUnmountEntry()?.let { unmount ->
                    append("\n\nLast automatic unload: ")
                    append(diffusionUnmountReportLine(unmount))
                    append('.')
                }
                if (outcome.entries.size > offset + page.size) {
                    append("\n\nMore results exist; pass `offset` to continue.")
                }
                append("\n\n")
                append(mountedLine(mounted))
                if (terms.isEmpty()) {
                    append("\nAsk for one category at a time with `{\"category\": \"<name>\"}` to page through it.")
                }
            }
            textPayload(
                buildJsonObject {
                    put("stage", "search")
                    put("tier", tier)
                    put("mounted", buildJsonArray { mounted.sorted().forEach { add(it) } })
                    put("total", outcome.entries.size)
                    put("entries", buildJsonArray {
                        page.forEach { entry ->
                            add(buildJsonObject {
                                put("name", entry.name)
                                put("kind", entry.kind)
                                entry.server?.let { put("server", it) }
                                put("description", entry.line)
                                put("mounted", entry.name in mounted)
                            })
                        }
                    })
                    put("report", report)
                }
            )
        }

        is DiffusionSearchOutcome.Unmatched -> {
            val report = buildString {
                if (categoryPrelude.isNotEmpty()) {
                    append(categoryPrelude)
                    append("\n\n")
                }
                append("No entry contains ")
                append(outcome.terms.joinToString(", ") { "`$it`" })
                append(". Nothing was matched rather than guessed")
                if (category != null) append(" inside category `$category`")
                append('.')
                append("\n\n")
                if (outcome.poolEmpty && category != null) {
                    append("That category has nothing in it; ask for the catalogue to see the categories.")
                } else {
                    append("Try fewer or broader words, or ask for the catalogue to see what is there ")
                    append("(`{\"action\": \"catalog\"}`).")
                }
                if (policy == DiffusionSearchFallback.STRICT) {
                    append("\n\nMatching is set to strict, so no near matches were offered.")
                }
                append("\n\n")
                append(mountedLine(mounted))
            }
            textPayload(
                buildJsonObject {
                    put("stage", "search")
                    put("tier", tier)
                    put("unmatched", buildJsonArray { outcome.terms.forEach { add(it) } })
                    put("entries", buildJsonArray {})
                    put("report", report)
                }
            )
        }

        is DiffusionSearchOutcome.Outline -> {
            val report = buildString {
                if (categoryPrelude.isNotEmpty()) {
                    append(categoryPrelude)
                    append("\n\n")
                }
                append(outcome.reason)
                append("\n\nCatalogue outline (counts only, no entry names):")
                outcome.groups.forEach { (group, count) ->
                    append("\n- ")
                    append(group)
                    append(": ")
                    append(count)
                    append(if (count == 1) " entry" else " entries")
                }
                append("\n\nNarrow it down with a category, or search with different words.")
                append("\n\n")
                append(mountedLine(mounted))
            }
            textPayload(
                buildJsonObject {
                    put("stage", "search")
                    put("tier", tier)
                    put("categories", buildJsonArray {
                        outcome.groups.forEach { (group, count) ->
                            add(buildJsonObject {
                                put("category", group)
                                put("count", count)
                            })
                        }
                    })
                    put("entries", buildJsonArray {})
                    put("report", report)
                }
            )
        }

        is DiffusionSearchOutcome.CategorySample -> {
            val report = buildString {
                if (categoryPrelude.isNotEmpty()) {
                    append(categoryPrelude)
                    append("\n\n")
                }
                append("Nothing in `")
                append(outcome.category)
                append("` covers `")
                append(terms.joinToString(" "))
                append("` well enough to list as a match. Here is what that category holds instead:")
                outcome.entries.forEach { entry -> append(entryLine(entry, mounted)) }
                append("\n\nThis is the last fallback tier; if none of these fit, the capability is probably absent.")
                append("\n\n")
                append(mountedLine(mounted))
            }
            textPayload(
                buildJsonObject {
                    put("stage", "search")
                    put("tier", tier)
                    put("category", outcome.category)
                    put("entries", buildJsonArray {
                        outcome.entries.forEach { entry ->
                            add(buildJsonObject {
                                put("name", entry.name)
                                put("description", entry.line)
                                put("mounted", entry.name in mounted)
                            })
                        }
                    })
                    put("report", report)
                }
            )
        }
    }
}

private fun entryLine(entry: DiffusionEntry, mounted: Set<String>): String = buildString {
    append("\n- `")
    append(entry.name)
    append("` — ")
    append(entry.line.take(SUMMARY_CHARS).ifBlank { "(no summary)" })
    append(" [")
    append(categoryOf(entry))
    if (entry.name in mounted) append(", loaded")
    append(']')
}

private fun matchesCategory(
    entry: DiffusionEntry,
    category: String?,
    categories: List<DiffusionToolCategory> = emptyList(),
): Boolean {
    if (category == null) return true
    // 用户自定义分类优先：同名时把它当大分类，内置分组退到后面
    val custom = categories.findByName(category)
    if (custom != null) return custom.contains(entry)
    return when (category) {
        "skill", "skills" -> entry.kind == "skill"
        "local", "tool", "tools" -> entry.kind == "local"
        "mcp" -> entry.kind == "mcp"
        else -> categoryOf(entry).equals(category, ignoreCase = true) ||
            entry.server?.equals(category, ignoreCase = true) == true
    }
}

/**
 * 模型按自定义分类名搜索时，先把用户写给这个分类的 catalog 原样返回给它。
 *
 * 不是自定义分类（server 名、local / skills / mcp）或者没写 catalog 时返回空串，
 * 这时报告和改之前完全一样。
 */
private fun customCategoryPrelude(
    categories: List<DiffusionToolCategory>,
    category: String?,
): String {
    if (category == null) return ""
    val custom = categories.findByName(category) ?: return ""
    val text = custom.catalog.trim()
    return if (text.isEmpty()) "" else "Category `${custom.name}`: $text"
}

// ---------------------------------------------------------------- mount

private suspend fun mountEntries(
    controller: DiffusionToolController,
    params: JsonObject,
): List<UIMessagePart> {
    val requested = namesOf(params)
    val categoryName = params.string("category")
        ?.trim()
        ?.takeIf { it.isNotBlank() }
        ?.lowercase()
    if (requested.isEmpty() && categoryName == null) {
        return textPayload(
            buildJsonObject {
                put("ok", false)
                put("report", "`names` is required to load entries. Pass one name or an array of names, " +
                    "a whole category with `{\"action\": \"mount\", \"category\": \"<name>\"}`, " +
                    "or use `{\"query\": ...}` to find them first.")
            }
        )
    }
    val entries = controller.entries()
    val categories = controller.toolCategories()
    val known = entries.mapTo(LinkedHashSet()) { it.name }
    val unknown = mutableListOf<String>()
    val resolutions = mutableListOf<String>()
    val targets = LinkedHashSet<String>()

    requested.forEach { spec ->
        val matched = resolveSpec(spec, known)
        if (matched.isEmpty()) {
            unknown += spec
        } else {
            targets += matched
            if (spec != matched.singleOrNull()) {
                val unit = if (matched.size == 1) "entry" else "entries"
                resolutions += "`$spec` resolved to ${matched.size} $unit"
            }
        }
    }

    // 按分类挂载：category 可以是大分类名，也可以是内置分组（server 名 / local / skills / mcp）
    if (requested.isEmpty() && categoryName != null) {
        val matched = entries.filter { matchesCategory(it, categoryName, categories) }
        if (matched.isEmpty()) {
            return textPayload(
                buildJsonObject {
                    put("ok", false)
                    put("stage", "mount")
                    put("report", "No catalogue entry belongs to category `$categoryName`. " +
                        "Ask for `{\"action\": \"catalog\"}` to see the categories that exist.")
                }
            )
        }
        matched.forEach { targets += it.name }
        val unit = if (matched.size == 1) "entry" else "entries"
        resolutions += "`$categoryName` matched ${matched.size} $unit"
    }

    val loaded = mutableListOf<String>()
    val already = mutableListOf<String>()
    val failed = mutableListOf<String>()
    val autoUnmounted = mutableListOf<DiffusionAutoUnmount>()
    targets.forEach { name ->
        if (name in controller.mountedNames()) {
            already += name
            return@forEach
        }
        if (controller.mount(name)) {
            loaded += name
            // 每次挂载单独取走，否则后一次会覆盖前一次自动卸载的记录
            autoUnmounted += controller.takeLastAutoUnmounts()
        } else {
            failed += name
        }
    }

    val report = buildString {
        when {
            loaded.isNotEmpty() -> {
                append("Loaded ")
                append(loaded.joinToString(", ") { "`$it`" })
                if (loaded.size == 1) {
                    append(". It is in your tool list from the next step with its own schema; ")
                    append("call it directly, not through this tool.")
                } else {
                    append(". Each one is in your tool list from the next step with its own schema; ")
                    append("call them directly, not through this tool.")
                }
            }
            already.isNotEmpty() && failed.isEmpty() && unknown.isEmpty() ->
                append("Nothing changed: ")
            else -> append("Nothing was loaded.")
        }
        if (already.isNotEmpty()) {
            if (loaded.isNotEmpty()) append(' ')
            append(already.joinToString(", ") { "`$it`" })
            append(if (already.size == 1) " was already loaded." else " were already loaded.")
        }
        if (failed.isNotEmpty()) {
            append("\n\nCould not load: ")
            append(failed.joinToString(", ") { "`$it`" })
            append(". The name matched the catalogue but the load was refused.")
        }
        if (unknown.isNotEmpty()) {
            append("\n\nNo entry named ")
            append(unknown.joinToString(", ") { "`$it`" })
            append(". Names are case-sensitive and must match exactly; ")
            append("use `{\"query\": \"...\"}` to find the right one.")
        }
        if (resolutions.isNotEmpty()) {
            append("\n\n")
            append(resolutions.joinToString("; "))
            append(". Pass exact names if you wanted a smaller set.")
        }
        if (autoUnmounted.isNotEmpty()) {
            append("\n\nUnloaded to respect the preset:")
            autoUnmounted.forEach { unmount ->
                append("\n- ")
                append(diffusionUnmountReportLine(unmount))
                val trigger = unmount.reason.substringAfter("mounted:", "")
                if (trigger.isNotBlank() && !controller.scopeIncludes(trigger)) {
                    append(". This rule comes from the preset's tool rule for `$trigger`; ")
                    append("the scope check is what allowed it to fire.")
                }
            }
        }
        append("\n\n")
        append(mountedLine(controller.mountedNames()))
        buildRecentChangesSection(controller.recentDiffusionChanges())?.let {
            append("\n\n")
            append(it)
        }
    }

    val payload = buildJsonObject {
        // ok 表示「这次请求被理解并处理了」，no-op 也是成功；名字打错才是 false
        put("ok", unknown.isEmpty() && failed.isEmpty())
        put("stage", "mount")
        put("loaded", buildJsonArray { loaded.forEach { add(it) } })
        put("already_loaded", buildJsonArray { already.forEach { add(it) } })
        put("unknown", buildJsonArray { unknown.forEach { add(it) } })
        put("auto_unloaded", buildJsonArray {
            autoUnmounted.forEach { add(it.ref.displayName.ifBlank { it.ref.key }) }
        })
        put("mounted", buildJsonArray { controller.mountedNames().sorted().forEach { add(it) } })
        put("report", report)
    }
    return listOf(UIMessagePart.Text(JsonInstantPretty.encodeToString(payload)))
}

/**
 * 把 `names` 里的一个字符串解析成条目名。
 *
 * 精确名优先；`*` 和 `前缀*` 是模型显式要求的整组展开，报告里会说明展开了几个，
 * 免得它以为挂了一个、实际挂了一片。
 */
private fun resolveSpec(spec: String, known: Set<String>): List<String> {
    if (spec in known) return listOf(spec)
    if ('*' !in spec) return emptyList()
    // "*" 与 "前缀*" 是模型显式要求的整组展开，不是模糊匹配
    val pattern = spec.split('*').joinToString(".*") { Regex.escape(it) }
    val regex = Regex(pattern, RegexOption.IGNORE_CASE)
    return known.filter { regex.matches(it) }.sorted()
}

// ---------------------------------------------------------------- unmount / reset

private suspend fun unmountEntries(
    controller: DiffusionToolController,
    params: JsonObject,
): List<UIMessagePart> {
    val requestedNames = namesOf(params)
    val categoryName = params.string("category")
        ?.trim()
        ?.takeIf { it.isNotBlank() }
        ?.lowercase()
    if (requestedNames.isEmpty() && categoryName == null) {
        return textPayload(
            buildJsonObject {
                put("ok", false)
                put("report", "`names` is required to unload entries. Pass one name or an array of names, " +
                    "or `{\"action\": \"unmount\", \"category\": \"<name>\"}` to unload a whole category.")
            }
        )
    }
    val entries = controller.entries()
    val known = entries.mapTo(LinkedHashSet()) { it.name }
    // 按分类卸载：整类展开成名字列表，下面和逐个点名走同一条路
    val requested: List<String> = if (requestedNames.isNotEmpty()) {
        requestedNames
    } else {
        val matched = entries
            .filter { matchesCategory(it, categoryName, controller.toolCategories()) }
            .map { it.name }
        if (matched.isEmpty()) {
            return textPayload(
                buildJsonObject {
                    put("ok", false)
                    put("stage", "unmount")
                    put("report", "No catalogue entry belongs to category `$categoryName`. " +
                        "Ask for `{\"action\": \"catalog\"}` to see the categories that exist.")
                }
            )
        }
        matched
    }
    val mounted = controller.mountedNames().toMutableSet()
    val unloaded = mutableListOf<String>()
    val notMounted = mutableListOf<String>()
    val unknown = mutableListOf<String>()
    val failed = mutableListOf<String>()

    requested.forEach { spec ->
        val matched = resolveSpec(spec, known)
        if (matched.isEmpty()) {
            unknown += spec
            return@forEach
        }
        matched.forEach { name ->
            when {
                name !in mounted -> notMounted += name
                controller.unmount(name) -> {
                    unloaded += name
                    mounted -= name
                }
                else -> failed += name
            }
        }
    }

    val report = buildString {
        if (unloaded.isEmpty()) {
            append("Nothing was unloaded.")
        } else {
            append("Unloaded ")
            append(unloaded.joinToString(", ") { "`$it`" })
            append(
                if (unloaded.size == 1) ". It is no longer in your tool list."
                else ". They are no longer in your tool list."
            )
        }
        if (notMounted.isNotEmpty()) {
            append("\n\n")
            append(notMounted.joinToString(", ") { "`$it`" })
            append(if (notMounted.size == 1) " was not loaded" else " were not loaded")
            append(", so nothing changed for ")
            append(if (notMounted.size == 1) "it." else "them.")
        }
        if (failed.isNotEmpty()) {
            append("\n\n")
            append(failed.joinToString(", ") { "`$it`" })
            append(" could not be unloaded.")
        }
        if (unknown.isNotEmpty()) {
            append("\n\n")
            append(unknown.joinToString(", ") { "`$it`" })
            append(if (unknown.size == 1) " is not an entry name in the catalogue at all."
            else " are not entry names in the catalogue at all.")
            append(" Names are case-sensitive.")
        }
        append("\n\n")
        append(mountedLine(controller.mountedNames()))
    }

    return textPayload(
        buildJsonObject {
            put("ok", unknown.isEmpty() && failed.isEmpty())
            put("stage", "unmount")
            put("unloaded", buildJsonArray { unloaded.forEach { add(it) } })
            put("not_loaded", buildJsonArray { notMounted.forEach { add(it) } })
            put("unknown", buildJsonArray { unknown.forEach { add(it) } })
            put("mounted", buildJsonArray { controller.mountedNames().sorted().forEach { add(it) } })
            put("report", report)
        }
    )
}

private suspend fun resetEntries(controller: DiffusionToolController): List<UIMessagePart> {
    val before = controller.mountedNames().sorted()
    before.forEach { controller.unmount(it) }
    val report = buildString {
        if (before.isEmpty()) {
            append("Nothing was loaded, so nothing changed.")
        } else {
            append("Unloaded everything: ")
            append(before.joinToString(", ") { "`$it`" })
            append(". Your tool list is back to the tools that are always on.")
        }
    }
    return textPayload(
        buildJsonObject {
            put("ok", true)
            put("stage", "reset")
            put("unloaded", buildJsonArray { before.forEach { add(it) } })
            put("mounted", buildJsonArray {})
            put("report", report)
        }
    )
}

// ---------------------------------------------------------------- gate

/**
 * 模型调用了一个没挂载的目录条目时给出的说明。
 *
 * 这是整个机制里最便宜的学习信号：模型已经报出了它想要的名字，不需要猜。
 * 三态必须分开说 —— 「名字打错」「本来就关着」「注册了但没挂载」共用一个提示，
 * 模型永远学不会这个池子怎么用。
 */
suspend fun diffusionGateMessage(
    controller: DiffusionToolController,
    name: String,
    visible: List<String>,
): String? {
    val entry = controller.entries().firstOrNull { it.name == name } ?: return null
    if (entry.name in controller.mountedNames()) return null
    // 目录工具本身不可见时，让它去调一个是做不到的
    if (DIFFUSION_MODE_TOOL_NAME !in visible) return null
    return buildString {
        append("Blocked before execution: this call did not run.\n")
        append("`$name` is registered but not loaded, so it is not in your tool list yet.\n\n")
        append("Currently visible: ")
        append(visible.joinToString(", ") { "`$it`" })
        append("\n\nLoad it: ")
        append("`$DIFFUSION_MODE_TOOL_NAME({\"names\": [\"$name\"]})`\n")
        append("Then call it directly from the next step, not through the catalogue.")
        if (entry.line.isNotBlank()) {
            append("\n\nWhat it does: ")
            append(entry.line.take(SUMMARY_CHARS))
        }
        val alternatives = controller.entries()
            .filter { it.name != name && it.kind == entry.kind && it.name !in controller.mountedNames() }
            .take(3)
        if (alternatives.isNotEmpty()) {
            append("\n\nOther unloaded ")
            append(entry.kind)
            append(" entries: ")
            append(alternatives.joinToString(", ") { "`${it.name}`" })
        }
    }
}

// ---------------------------------------------------------------- shared

private fun mountedLine(mounted: Set<String>): String =
    if (mounted.isEmpty()) {
        "Nothing is loaded right now."
    } else {
        "Currently loaded: " + mounted.sorted().joinToString(", ") { "`$it`" }
    }

private fun textPayload(payload: JsonObject): List<UIMessagePart> =
    listOf(UIMessagePart.Text(JsonInstantPretty.encodeToString(payload)))

private fun JsonObject.string(name: String): String? =
    this[name]?.jsonPrimitive?.contentOrNull
