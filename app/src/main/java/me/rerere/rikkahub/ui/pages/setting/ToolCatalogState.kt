package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlin.uuid.Uuid

/**
 * 工具管理页的界面状态。
 *
 * 展开状态、搜索词、当前编辑的助手都是独立的可变量，以前散在 Composable 里，
 * 页面一重组就丢（尤其是 assistantId 曾被 `remember(settings.assistants)` 拴住，
 * 改一次三态就弹回第一个助手）。收进一个类之后，这些状态有名字、能整体重置、
 * 也能在 Compose 之外构造。
 */
class ToolCatalogState(initialAssistantId: Uuid?) {
    var query by mutableStateOf("")

    /** 正在编辑的助手。工具三态是助手级的，不是全局的。 */
    var assistantId by mutableStateOf(initialAssistantId)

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

    /** 换助手时把展开状态清掉：两台服务器的同名工具不应该互相影响。 */
    fun selectAssistant(id: Uuid) {
        if (id == assistantId) return
        assistantId = id
        expandedServers = emptySet()
        expandedEntries = emptySet()
    }

    fun collapseAll() {
        expandedServers = emptySet()
        expandedEntries = emptySet()
    }
}

@Composable
fun rememberToolCatalogState(initialAssistantId: Uuid?): ToolCatalogState =
    remember { ToolCatalogState(initialAssistantId) }
