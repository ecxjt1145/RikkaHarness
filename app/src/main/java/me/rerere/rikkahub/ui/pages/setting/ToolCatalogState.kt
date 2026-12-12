package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/**
 * 工具目录区的界面状态。
 *
 * 只有纯界面状态：搜索词和展开项。选中的助手、三态本身都在设置里，不在这里——
 * 这个页面没有「当前助手」的概念，工具配置对全部助手生效。
 */
class ToolCatalogState {
    var query by mutableStateOf("")

    var expandedServers by mutableStateOf(emptySet<String>())
        private set

    var expandedEntries by mutableStateOf(emptySet<String>())
        private set

    fun toggleServer(name: String) {
        expandedServers = if (name in expandedServers) expandedServers - name else expandedServers + name
    }

    fun toggleEntry(id: String) {
        expandedEntries = if (id in expandedEntries) expandedEntries - id else expandedEntries + id
    }

    fun collapseAll() {
        expandedServers = emptySet()
        expandedEntries = emptySet()
    }
}

@Composable
fun rememberToolCatalogState(): ToolCatalogState = remember { ToolCatalogState() }
