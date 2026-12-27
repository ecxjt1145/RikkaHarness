package me.rerere.rikkahub.ui.components.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import me.rerere.rikkahub.data.ai.mcp.McpExposure
import me.rerere.rikkahub.data.ai.tools.ToolCatalogEntry
import me.rerere.rikkahub.data.ai.tools.ToolCatalogGroup
import me.rerere.rikkahub.data.anonymous.AnonymousToolPreset
import me.rerere.rikkahub.data.model.mcpToolExposureKey
import me.rerere.rikkahub.data.skills.SkillMetadata

/**
 * 工具预设的编辑状态。
 *
 * 一个普通类，可以 new、可以脱离 Composable 存在。编辑的是「这次预设要给哪些工具」，
 * 直接复用了工具目录的三态语义：暴露 = 给，禁用 = 不给，MCP 工具多一个隐藏。
 */
class ToolPresetDraft(
    private val base: AnonymousToolPreset,
    entries: List<ToolCatalogEntry>,
) {
    var name by mutableStateOf(base.name)
    var description by mutableStateOf(base.description)
    var enabled by mutableStateOf(base.enabled)

    val catalog = ToolSelectionCatalogState(entries, base.toExposureMap(entries))

    val isNew: Boolean get() = base.name.isBlank()

    val canSave: Boolean get() = name.isNotBlank() && description.isNotBlank()

    fun toPreset(): AnonymousToolPreset {
        val snapshot = catalog.snapshot()
        fun exposureOf(entry: ToolCatalogEntry) = snapshot[entry.id] ?: McpExposure.DISABLED
        val catalogEntries = catalog.allEntries()

        return base.copy(
            name = name.trim(),
            description = description.trim(),
            enabled = enabled,
            localTools = catalogEntries
                .filter { it.group == ToolCatalogGroup.LOCAL && exposureOf(it) == McpExposure.EXPOSED }
                .mapNotNull { it.localOption },
            skills = catalogEntries
                .filter { it.group == ToolCatalogGroup.SKILL && exposureOf(it) == McpExposure.EXPOSED }
                .mapNotNull { it.skillName }
                .toSet(),
            // 服务器只剩开/关：工具里还有没关的（开放或扩散）就把服务器打开
            mcpServers = catalogEntries
                .filter { it.group == ToolCatalogGroup.MCP && exposureOf(it) != McpExposure.DISABLED }
                .mapNotNull { it.serverId }
                .toSet(),
            // 显式写下每个 MCP 工具的状态：预设里没有「跟随」这一层，
            // 留空会让解析器回退到宿主默认值，那不是用户在这里选的东西。
            mcpToolExposure = catalogEntries
                .filter { it.group == ToolCatalogGroup.MCP }
                .mapNotNull { entry ->
                    val serverId = entry.serverId ?: return@mapNotNull null
                    val toolName = entry.toolName ?: return@mapNotNull null
                    mcpToolExposureKey(serverId, toolName) to exposureOf(entry)
                }
                .toMap(),
        )
    }
}

/** 预设里每个条目当前是什么状态。 */
private fun AnonymousToolPreset.toExposureMap(
    entries: List<ToolCatalogEntry>,
): Map<String, McpExposure> = entries.associate { entry ->
    val value = when (entry.group) {
        ToolCatalogGroup.MCP -> {
            val serverId = entry.serverId
            val toolName = entry.toolName
            val key = if (serverId != null && toolName != null) mcpToolExposureKey(serverId, toolName) else ""
            mcpToolExposure[key]
                ?: if (serverId != null && serverId in mcpServers) McpExposure.EXPOSED else McpExposure.DISABLED
        }

        ToolCatalogGroup.LOCAL ->
            if (entry.localOption != null && entry.localOption in localTools) McpExposure.EXPOSED
            else McpExposure.DISABLED

        ToolCatalogGroup.SKILL ->
            if (entry.skillName != null && entry.skillName in skills) McpExposure.EXPOSED
            else McpExposure.DISABLED
    }
    entry.id to value
}

@Composable
fun rememberToolPresetDraft(
    initial: AnonymousToolPreset,
    entries: List<ToolCatalogEntry>,
): ToolPresetDraft = remember(initial.id, entries) { ToolPresetDraft(initial, entries) }

/**
 * 工具预设编辑器。
 *
 * 工具选择部分和扩散模式页用的是同一个 [toolCatalogItems]——同一棵分类树、
 * 同一套搜索、同一套三态卡片。这里只额外放了名称、说明、启用三个字段和底部按钮。
 */
@Composable
fun ToolPresetEditorDialog(
    draft: ToolPresetDraft,
    onDismiss: () -> Unit,
    onSave: (AnonymousToolPreset) -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        // 展开的分组会撑高内容，限制高度会截断，所以用可滚动列表而不是 AlertDialog
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .padding(horizontal = 16.dp),
        ) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    text = if (draft.isNew) "新建工具预设" else "编辑工具预设",
                    style = MaterialTheme.typography.headlineSmall,
                )
                Spacer(Modifier.width(8.dp))

                OutlinedTextField(
                    value = draft.name,
                    onValueChange = { draft.name = it },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    label = { Text("名称") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = draft.description,
                    onValueChange = { draft.description = it },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    label = { Text("用途说明（宿主 AI 会据此判断）") },
                    minLines = 2,
                    maxLines = 3,
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("启用")
                    Switch(checked = draft.enabled, onCheckedChange = { draft.enabled = it })
                }

                LazyColumn(
                    modifier = Modifier.weight(1f).padding(top = 4.dp),
                ) {
                    toolCatalogItems(
                        entries = draft.catalog.allEntries(),
                        query = draft.catalog.query,
                        expandedServers = draft.catalog.expandedServers,
                        expandedEntries = draft.catalog.expandedEntries,
                        onQueryChange = draft.catalog::updateQuery,
                        onToggleServer = draft.catalog::toggleServer,
                        onToggleEntry = draft.catalog::toggleEntry,
                        exposureOf = draft.catalog::exposureOf,
                        onSetExposure = draft.catalog::setExposure,
                        footer = "这个预设只影响选了它的子代理会话。",
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Spacer(Modifier.width(4.dp))
                    Button(
                        onClick = { onSave(draft.toPreset()) },
                        enabled = draft.canSave,
                    ) { Text("保存") }
                }
            }
        }
    }
}
