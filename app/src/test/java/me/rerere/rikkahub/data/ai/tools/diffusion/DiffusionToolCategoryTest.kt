package me.rerere.rikkahub.data.ai.tools.diffusion

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.rerere.ai.core.InputSchema
import me.rerere.ai.provider.Model
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.tools.DiffusionEntry
import me.rerere.rikkahub.data.ai.tools.DiffusionToolController
import me.rerere.rikkahub.data.ai.tools.buildDiffusionCatalogBlock
import me.rerere.rikkahub.data.ai.tools.createDiffusionModeTool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.uuid.Uuid

/**
 * 自定义分类（大分类）：catalog 里带上分类自己的文字，能按分类搜索，也能整类挂载 / 卸载。
 */
class DiffusionToolCategoryTest {
    private val timeEntry = DiffusionEntry(
        name = "get_time_info",
        id = "local:get_time_info",
        description = "get current time",
        summary = "get current time",
        kind = "local",
        ref = DiffusionEntryRef("local", "get_time_info", "get_time_info"),
    )
    private val clipboardEntry = DiffusionEntry(
        name = "clipboard_tool",
        id = "local:clipboard_tool",
        description = "read or write the clipboard",
        summary = "read or write the clipboard",
        kind = "local",
        ref = DiffusionEntryRef("local", "clipboard_tool", "clipboard_tool"),
    )
    private val webSearch = DiffusionEntry(
        name = "mcp__srv__search",
        id = "mcp:srv/search",
        description = "web search",
        summary = "web search",
        kind = "mcp",
        server = "srv",
        ref = DiffusionEntryRef("mcp", "server-1/search", "mcp__srv__search"),
    )
    private val skillEntry = DiffusionEntry(
        name = "skill:pdf",
        id = "skill:pdf",
        description = "pdf skill",
        summary = "pdf skill",
        kind = "skill",
        ref = DiffusionEntryRef("skill", "pdf", "skill:pdf"),
    )

    private val research = DiffusionToolCategory(
        id = Uuid.parse("00000000-0000-0000-0000-000000000101"),
        name = "research",
        catalog = "查资料用的工具：网页搜索和打开链接",
        entries = listOf(webSearch.ref, skillEntry.ref),
    )

    @Test
    fun `catalog lists custom categories with their catalog text`() = runTest {
        val controller = CategoryController(listOf(timeEntry, webSearch, skillEntry), listOf(research))

        val payload = execute(controller, """{"action":"catalog"}""")

        val report = payload.text("report")!!
        assertTrue(report.contains("Custom categories"))
        assertTrue(report.contains("- research: 2 entries"))
        assertTrue(report.contains("查资料用的工具：网页搜索和打开链接"))
        val custom = payload["custom_categories"]!!.jsonArray.single().jsonObject
        assertEquals("research", custom["name"]!!.jsonPrimitive.contentOrNull)
        assertEquals("2", custom["count"]!!.jsonPrimitive.contentOrNull)
        assertEquals("查资料用的工具：网页搜索和打开链接", custom["catalog"]!!.jsonPrimitive.contentOrNull)
    }

    @Test
    fun `disabled custom category is not listed in catalog`() = runTest {
        val controller = CategoryController(
            listOf(timeEntry, webSearch, skillEntry),
            listOf(research.copy(enabled = false)),
        )

        val report = execute(controller, """{"action":"catalog"}""").text("report")!!

        assertFalse(report.contains("Custom categories"))
        assertFalse(report.contains("research"))
    }

    @Test
    fun `search with a custom category name filters to its members and shows the catalog`() = runTest {
        val controller = CategoryController(listOf(timeEntry, webSearch, skillEntry), listOf(research))

        val payload = execute(controller, """{"action":"search","category":"research"}""")

        val report = payload.text("report")!!
        assertTrue(report.startsWith("Category `research`: 查资料用的工具：网页搜索和打开链接"))
        assertTrue(report.contains("Showing 2 of 2 matching entries in `research`."))
        assertTrue(report.contains("mcp__srv__search"))
        assertTrue(report.contains("skill:pdf"))
        assertFalse(report.contains("get_time_info"))
        assertEquals("2", payload["total"]!!.jsonPrimitive.contentOrNull)
    }

    @Test
    fun `mount by category loads every member`() = runTest {
        val controller = CategoryController(listOf(timeEntry, webSearch, skillEntry), listOf(research))

        val payload = execute(controller, """{"action":"mount","category":"research"}""")

        assertEquals("true", payload.text("ok"))
        assertEquals("mount", payload.text("stage"))
        assertEquals(listOf("mcp__srv__search", "skill:pdf"), payload["loaded"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(setOf("mcp__srv__search", "skill:pdf"), controller.mountedNames())
        assertTrue(payload.text("report")!!.contains("Loaded `mcp__srv__search`, `skill:pdf`"))
    }

    @Test
    fun `unmount by category unloads the whole group`() = runTest {
        val controller = CategoryController(listOf(timeEntry, webSearch, skillEntry), listOf(research))
        execute(controller, """{"action":"mount","category":"research"}""")

        val payload = execute(controller, """{"action":"unmount","category":"research"}""")

        assertEquals("true", payload.text("ok"))
        assertEquals("unmount", payload.text("stage"))
        assertEquals(emptySet<String>(), controller.mountedNames())
        assertEquals(
            listOf("mcp__srv__search", "skill:pdf"),
            payload["unloaded"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
    }

    @Test
    fun `mount by an unknown category is a normal result with ok false`() = runTest {
        val controller = CategoryController(listOf(timeEntry, webSearch, skillEntry), listOf(research))

        val payload = execute(controller, """{"action":"mount","category":"nope"}""")

        assertEquals("false", payload.text("ok"))
        assertEquals("mount", payload.text("stage"))
        assertTrue(
            payload.text("report")!!.contains("No catalogue entry belongs to category `nope`")
        )
        assertEquals(emptySet<String>(), controller.mountedNames())
    }

    @Test
    fun `built-in category names still mount as a group`() = runTest {
        val controller = CategoryController(listOf(timeEntry, clipboardEntry, webSearch), listOf(research))

        val payload = execute(controller, """{"action":"mount","category":"local"}""")

        assertEquals("true", payload.text("ok"))
        assertEquals(setOf("get_time_info", "clipboard_tool"), controller.mountedNames())
    }

    @Test
    fun `system prompt placement appends the catalog block to the system prompt`() {
        val controller = CategoryController(
            listOf(timeEntry, webSearch, skillEntry),
            listOf(research),
            placement = CatalogPlacement.SYSTEM_PROMPT,
        )

        val tool = createDiffusionModeTool(controller)
        val prompt = tool.systemPrompt(Model(), emptyList())

        assertTrue(prompt.contains("Available but not loaded (3):"))
        assertTrue(prompt.contains("- mcp__srv__search — web search"))
        assertTrue(prompt.contains("Custom categories"))
        assertTrue(prompt.contains("- research: 2 entries — 查资料用的工具：网页搜索和打开链接"))
        // 写系统提示词时，工具描述里不再重复这段
        assertFalse(tool.description.contains("Custom categories"))
        assertFalse(tool.description.contains("Available but not loaded"))
    }

    @Test
    fun `diffusion mode placement writes the catalog block into the tool description`() {
        val controller = CategoryController(
            listOf(timeEntry, webSearch, skillEntry),
            listOf(research),
            placement = CatalogPlacement.DIFFUSION_MODE,
        )

        val tool = createDiffusionModeTool(controller)

        assertTrue(tool.description.contains("Available but not loaded (3):"))
        assertTrue(tool.description.contains("mcp__srv__search — web search"))
        assertTrue(tool.description.contains("- research: 2 entries — 查资料用的工具：网页搜索和打开链接"))
        assertTrue(tool.systemPrompt(Model(), emptyList()).isBlank())
    }

    @Test
    fun `chat start placement keeps the catalog out of the tool definition`() {
        val controller = CategoryController(
            listOf(timeEntry, webSearch, skillEntry),
            listOf(research),
            placement = CatalogPlacement.CHAT_START,
        )

        val tool = createDiffusionModeTool(controller)

        assertFalse(tool.description.contains("Custom categories"))
        assertFalse(tool.description.contains("Available but not loaded"))
        assertTrue(tool.systemPrompt(Model(), emptyList()).isBlank())
        // 文本仍由「会话开头」注入单独取，和另外两处同一份 buildDiffusionCatalogBlock
        val block = buildDiffusionCatalogBlock(controller)
        assertTrue(block.contains("Custom categories"))
        assertTrue(block.contains("- research: 2 entries — 查资料用的工具：网页搜索和打开链接"))
    }

    @Test
    fun `catalog block groups entries by category with name and hint`() {
        val block = buildDiffusionCatalogBlock(
            CategoryController(listOf(timeEntry, webSearch, skillEntry), emptyList())
        )

        assertEquals(
            listOf("Available but not loaded (3):", "local", "- get_time_info — get current time",
                "skills", "- skill:pdf — pdf skill",
                "srv", "- mcp__srv__search — web search").joinToString("\n") +
                "\n\nLoad any of them with `{\"action\": \"mount\", \"names\": [\"<name>\"]}`.",
            block,
        )
    }

    @Test
    fun `catalog block only lists entries that have a written catalog summary`() {
        val noSummary = timeEntry.copy(
            name = "hidden_without_catalog",
            id = "local:hidden_without_catalog",
            summary = "",
            ref = DiffusionEntryRef("local", "hidden_without_catalog", "hidden_without_catalog"),
        )
        val block = buildDiffusionCatalogBlock(
            CategoryController(listOf(timeEntry, noSummary, webSearch), emptyList())
        )

        assertTrue(block.contains("Available but not loaded (2):"))
        assertTrue(block.contains("- get_time_info — get current time"))
        assertFalse(block.contains("hidden_without_catalog"))
    }

    @Test
    fun `catalog block is empty when no entry has a written catalog summary`() {
        val controller = CategoryController(listOf(clipboardEntry.copy(summary = "")), emptyList())

        assertEquals("", buildDiffusionCatalogBlock(controller))
    }

    @Test
    fun `catalog block is empty when there is nothing to load`() {
        val controller = CategoryController(emptyList(), emptyList())

        assertEquals("", buildDiffusionCatalogBlock(controller))
    }

    @Test
    fun `diffusion_mode parameters stay clean without enum duplicates`() {
        val controller = CategoryController(
            listOf(timeEntry, webSearch, skillEntry),
            listOf(research),
            placement = CatalogPlacement.DIFFUSION_MODE,
        )

        val schema = createDiffusionModeTool(controller).parameters() as InputSchema.Obj

        assertEquals(
            setOf("action", "names", "query", "category", "offset", "limit"),
            schema.properties.keys,
        )
        val names = schema.properties["names"]!!.jsonObject
        assertEquals("array", names["type"]!!.jsonPrimitive.content)
        assertEquals("string", names["items"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        // category 不带 enum：enum 会把可选项限死在自定义分类上，server / local 都传不了
        val category = schema.properties["category"]!!.jsonObject
        assertFalse(category.containsKey("enum"))
        assertFalse(category["description"]!!.jsonPrimitive.content.contains("Custom categories"))
    }

    @Test
    fun `old placement values migrate to the new ones`() {
        assertEquals(CatalogPlacement.DIFFUSION_MODE, catalogPlacementOf("schema_enum"))
        assertEquals(CatalogPlacement.DIFFUSION_MODE, catalogPlacementOf("both"))
        assertEquals(CatalogPlacement.DIFFUSION_MODE, catalogPlacementOf("tool_schema"))
        assertEquals(CatalogPlacement.DIFFUSION_MODE, catalogPlacementOf("diffusion_mode"))
        assertEquals(CatalogPlacement.SYSTEM_PROMPT, catalogPlacementOf("description"))
        assertEquals(CatalogPlacement.SYSTEM_PROMPT, catalogPlacementOf("system_prompt"))
        assertEquals(CatalogPlacement.CHAT_START, catalogPlacementOf("chat_start"))
        assertEquals(CatalogPlacement.SYSTEM_PROMPT, catalogPlacementOf("nonsense"))
    }

    @Test
    fun `catalog skips a custom category whose members are all switched off`() = runTest {
        // 分类还在设置里，但成员既不在扩散目录、也没直接开放（APKMCP 被关掉的情形）
        val controller = CategoryController(listOf(timeEntry), listOf(research))

        val payload = execute(controller, """{"action":"catalog"}""")

        val report = payload.text("report")!!
        assertFalse(report.contains("Custom categories"))
        assertFalse(report.contains("research"))
        assertEquals(0, payload["custom_categories"]!!.jsonArray.size)
    }

    @Test
    fun `catalog lists a custom category whose members are directly exposed`() = runTest {
        val controller = CategoryController(
            entries = listOf(timeEntry),
            categories = listOf(research),
            exposed = listOf(skillEntry.ref),
        )

        val payload = execute(controller, """{"action":"catalog"}""")

        val report = payload.text("report")!!
        assertTrue(report.contains("- research: 1 entry in your tool list"))
        assertTrue(report.contains("查资料用的工具：网页搜索和打开链接"))
        val custom = payload["custom_categories"]!!.jsonArray.single().jsonObject
        assertEquals("0", custom["count"]!!.jsonPrimitive.contentOrNull)
        assertEquals("1", custom["exposed"]!!.jsonPrimitive.contentOrNull)
    }

    @Test
    fun `category hint counts hidden and exposed members separately`() {
        val hint = buildCustomCategoriesHint(
            entries = listOf(timeEntry, webSearch),
            categories = listOf(research),
            exposedRefs = listOf(skillEntry.ref),
        )

        assertTrue(hint.contains("- research: 1 entry, 1 in your tool list — 查资料用的工具：网页搜索和打开链接"))
    }

    @Test
    fun `category hint is empty when no member is in scope`() {
        assertEquals("", buildCustomCategoriesHint(listOf(timeEntry), listOf(research)))
    }

    @Test
    fun `catalog block keeps exposed-only categories when nothing is loadable`() {
        val controller = CategoryController(
            entries = emptyList(),
            categories = listOf(research),
            exposed = listOf(webSearch.ref, skillEntry.ref),
        )

        assertEquals(
            "Custom categories (load a whole one with `{\"action\": \"mount\", \"category\": \"<name>\"}`):\n" +
                "- research: 2 entries in your tool list — 查资料用的工具：网页搜索和打开链接",
            buildDiffusionCatalogBlock(controller),
        )
    }

    @Test
    fun `custom categories hint uses the catalog first line`() {
        val hint = buildCustomCategoriesHint(listOf(timeEntry, webSearch, skillEntry), listOf(research))

        assertTrue(hint.contains("- research: 2 entries — 查资料用的工具：网页搜索和打开链接"))
    }

    // --- helpers ---

    private suspend fun execute(controller: DiffusionToolController, args: String): JsonObject {
        val parts = createDiffusionModeTool(controller).execute(Json.parseToJsonElement(args))
        return Json.parseToJsonElement((parts.single() as UIMessagePart.Text).text).jsonObject
    }

    private fun JsonObject.text(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull

    private class CategoryController(
        private val entries: List<DiffusionEntry>,
        private val categories: List<DiffusionToolCategory>,
        private val placement: CatalogPlacement = CatalogPlacement.SYSTEM_PROMPT,
        private val exposed: List<DiffusionEntryRef> = emptyList(),
    ) : DiffusionToolController {
        private val mounted = linkedSetOf<String>()

        override fun entries(): List<DiffusionEntry> = entries

        override fun exposedRefs(): List<DiffusionEntryRef> = exposed

        override fun mountedNames(): Set<String> = mounted.toSet()

        override suspend fun mount(name: String): Boolean {
            if (entries.none { it.name == name }) return false
            mounted += name
            return true
        }

        override suspend fun unmount(name: String): Boolean = mounted.remove(name)

        override fun toolCategories(): List<DiffusionToolCategory> =
            categories.filter { it.enabled && it.name.isNotBlank() }

        override fun catalogPlacement(): CatalogPlacement = placement
    }
}
