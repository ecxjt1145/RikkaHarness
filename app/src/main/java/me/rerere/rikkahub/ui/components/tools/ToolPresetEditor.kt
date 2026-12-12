package me.rerere.rikkahub.ui.components.tools

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.data.ai.mcp.McpServerConfig
import me.rerere.rikkahub.data.anonymous.AnonymousToolPreset
import me.rerere.rikkahub.data.skills.SkillMetadata
import me.rerere.rikkahub.ui.components.ui.LocalToolChipGrid
import me.rerere.rikkahub.ui.components.ui.ToolChipGrid
import me.rerere.rikkahub.ui.components.ui.ToolChipItem

/**
 * 工具预设的编辑草稿。
 *
 * 普通类，可以 new。以前这些字段是散在 Composable 里的 `var xxx by remember(initial.id)`，
 * 结果只有弹窗能用，想做个独立页面、想写测试、想复用都得重抄一遍。
 */
class ToolPresetDraft(initial: AnonymousToolPreset) {
    private val base = initial

    var name by mutableStateOf(initial.name)
    var description by mutableStateOf(initial.description)
    var enabled by mutableStateOf(initial.enabled)

    val selection = ToolSelectionState(
        ToolSelection(
            localTools = initial.localTools,
            mcpServers = initial.mcpServers,
            skills = initial.skills,
        )
    )

    val isNew: Boolean get() = base.name.isBlank()

    /** 写出最终预设；[base] 里的 id 等不可编辑字段保持不变。 */
    fun toPreset(): AnonymousToolPreset {
        val picked = selection.current
        return base.copy(
            name = name.trim(),
            description = description.trim(),
            enabled = enabled,
            localTools = picked.localTools,
            mcpServers = picked.mcpServers,
            skills = picked.skills,
        )
    }
}

@Composable
fun rememberToolPresetDraft(initial: AnonymousToolPreset): ToolPresetDraft =
    remember(initial.id) { ToolPresetDraft(initial) }

/**
 * 工具预设编辑器。
 *
 * 只负责渲染，状态全在 [draft] 里。弹窗、整页、侧栏都能用同一个实例渲染，
 * 不用为每种容器再写一遍。
 */
@Composable
fun ToolPresetEditor(
    draft: ToolPresetDraft,
    servers: List<McpServerConfig>,
    skills: List<SkillMetadata>,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = draft.name,
            onValueChange = { draft.name = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("名称") },
            singleLine = true,
        )
        OutlinedTextField(
            value = draft.description,
            onValueChange = { draft.description = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("用途说明（宿主 AI 会据此判断）") },
            minLines = 2,
            maxLines = 4,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("启用")
            Switch(checked = draft.enabled, onCheckedChange = { draft.enabled = it })
        }

        Text("本地工具", style = MaterialTheme.typography.titleSmall)
        LocalToolChipGrid(
            selected = draft.selection.localTools,
            onToggle = { option, checked -> draft.selection.toggleLocal(option, checked) },
        )

        Text("MCP 服务器", style = MaterialTheme.typography.titleSmall)
        ToolChipGrid(
            items = servers.map {
                ToolChipItem(it.id.toString(), it.displayName())
            },
            selected = draft.selection.mcpServers.mapTo(HashSet()) { it.toString() },
            emptyText = "未配置 MCP 服务器",
            onToggle = { key, checked ->
                servers.firstOrNull { it.id.toString() == key }
                    ?.let { draft.selection.toggleServer(it.id, checked) }
            },
        )

        Text("Skills", style = MaterialTheme.typography.titleSmall)
        ToolChipGrid(
            items = skills.map {
                ToolChipItem(it.name, it.name)
            },
            selected = draft.selection.skills,
            emptyText = "没有可用 Skill",
            onToggle = { name, checked -> draft.selection.toggleSkill(name, checked) },
        )
    }
}

/** 服务器的显示名；空名回退到 id，避免出现一整排空白胶囊。 */
private fun McpServerConfig.displayName(): String =
    commonOptions.name.ifBlank { id.toString() }
