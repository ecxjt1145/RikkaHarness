package me.rerere.rikkahub.ui.components.tools

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import me.rerere.rikkahub.data.ai.tools.ToolCatalogEntry

/**
 * 目录摘要的编辑状态。
 *
 * 摘要写进 DataStore，但输入过程不能每敲一个字就写一次盘。所以这里保存的是
 * **未提交的草稿**，点保存才写出去；[draftOf] 在没有草稿时回落到已保存的值。
 */
class CatalogSummaryState(entries: List<ToolCatalogEntry>) {
    var query by mutableStateOf("")
        private set

    var expanded by mutableStateOf(emptySet<String>())
        private set

    /** MCP 的服务器分组也折叠，否则 71 个工具一次性铺开就是一团粥。 */
    var expandedServers by mutableStateOf(emptySet<String>())
        private set

    private val drafts = mutableStateMapOf<String, String>()

    private val saved = entries.associate { it.id to it.summary }

    fun updateQuery(value: String) {
        query = value
    }

    fun toggleServer(name: String) {
        expandedServers = if (name in expandedServers) expandedServers - name else expandedServers + name
    }

    /** 全折叠 / 全展开，方便一次看清单。 */
    fun collapseAllServers() {
        expandedServers = emptySet()
    }

    fun expandAllServers(names: Collection<String>) {
        expandedServers = names.toSet()
    }

    fun collapseAllEntries() {
        expanded = emptySet()
    }

    fun toggleEntry(id: String) {
        expanded = if (id in expanded) expanded - id else expanded + id
    }

    /** 当前该显示的文本：有草稿用草稿，否则用已保存的值。 */
    fun draftOf(entry: ToolCatalogEntry): String = drafts[entry.id] ?: saved[entry.id].orEmpty()

    fun setDraft(id: String, text: String) {
        drafts[id] = text
    }

    /** 保存成功后清掉草稿，之后回落到已保存的值。 */
    fun commit(id: String) {
        drafts.remove(id)
    }

    val dirtyCount: Int
        get() = drafts.count { (id, text) -> text != saved[id].orEmpty() }
}

@Composable
fun rememberCatalogSummaryState(entries: List<ToolCatalogEntry>): CatalogSummaryState =
    remember(entries) { CatalogSummaryState(entries) }
