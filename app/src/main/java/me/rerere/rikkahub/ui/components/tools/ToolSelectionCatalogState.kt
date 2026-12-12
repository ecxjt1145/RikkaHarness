package me.rerere.rikkahub.ui.components.tools

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import me.rerere.rikkahub.data.ai.mcp.McpExposure
import me.rerere.rikkahub.data.ai.tools.ToolCatalogEntry

/**
 * 工具目录的选择状态。
 *
 * 一个实例可以喂给任意 UI：扩散模式页写进设置，工具预设写进预设对象。
 * 两边共用同一套展开/搜索逻辑，所以行为不会漂。
 *
 * 与 [ToolCatalogState] 的区别：那个只有展开和搜索（扩散页的三态直接存在设置里），
 * 这个还持有未提交的选择（预设对话框需要它才能「取消」）。
 */
class ToolSelectionCatalogState(
    private val entries: List<ToolCatalogEntry>,
    initial: Map<String, McpExposure>,
) {
    private val start = HashMap(initial)

    var query by mutableStateOf("")
        private set

    var expandedServers by mutableStateOf(emptySet<String>())
        private set

    var expandedEntries by mutableStateOf(emptySet<String>())
        private set

    private val chosen = mutableStateMapOf<String, McpExposure>().apply {
        putAll(initial)
    }

    fun allEntries(): List<ToolCatalogEntry> = entries

    fun exposureOf(entry: ToolCatalogEntry): McpExposure =
        chosen[entry.id] ?: start[entry.id] ?: McpExposure.DISABLED

    fun setExposure(entry: ToolCatalogEntry, value: McpExposure) {
        chosen[entry.id] = value
    }

    fun updateQuery(value: String) {
        query = value
    }

    fun toggleServer(name: String) {
        expandedServers = if (name in expandedServers) expandedServers - name else expandedServers + name
    }

    fun toggleEntry(id: String) {
        expandedEntries = if (id in expandedEntries) expandedEntries - id else expandedEntries + id
    }

    /** 当前选择，按 entry id 索引。 */
    fun snapshot(): Map<String, McpExposure> = entries.associate { it.id to exposureOf(it) }

    /** 只在用户真的改动过时才能保存。 */
    val isDirty: Boolean
        get() = snapshot() != start

    fun reset() {
        chosen.clear()
        chosen.putAll(start)
        query = ""
        expandedServers = emptySet()
        expandedEntries = emptySet()
    }
}

@Composable
fun rememberToolSelectionCatalogState(
    entries: List<ToolCatalogEntry>,
    initial: Map<String, McpExposure>,
): ToolSelectionCatalogState = remember(entries, initial) {
    ToolSelectionCatalogState(entries, initial)
}
