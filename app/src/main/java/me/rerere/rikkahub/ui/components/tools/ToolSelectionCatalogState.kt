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
 * 目前用在工具预设编辑对话框（ToolPresetEditor）里：持有未提交的选择，
 * 取消时整份丢弃。扩散模式页不再管工具三态（归助手设置），所以那边不需要它。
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
