package me.rerere.rikkahub.ui.components.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.data.ai.tools.LOCAL_TOOL_INFOS
import me.rerere.rikkahub.data.ai.tools.local.LocalToolOption

/**
 * 多选网格里的一个条目。
 *
 * [key] 是稳定的字符串标识，不是下标——重建列表时下标会漂，勾选状态会串行。
 */
data class ToolChipItem(
    val key: String,
    val label: String,
)

/**
 * 紧凑多选网格。
 *
 * 这里原来每个地方各写一份「一整张卡片 + 被 maxLines 截断的描述 + 开关」，
 * 十来个选项就滚三屏，描述还读不全。FilterChip 一屏能看全，而且选中态一眼可辨。
 *
 * 描述没有丢：完整说明在工具管理页里，这里只回答「开还是关」。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ToolChipGrid(
    items: List<ToolChipItem>,
    selected: Set<String>,
    onToggle: (key: String, checked: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    emptyText: String? = null,
) {
    if (items.isEmpty()) {
        if (emptyText != null) {
            Text(
                text = emptyText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        items.forEach { item ->
            val checked = item.key in selected
            FilterChip(
                selected = checked,
                onClick = { onToggle(item.key, !checked) },
                label = { Text(item.label, style = MaterialTheme.typography.labelLarge) },
            )
        }
    }
}

/**
 * 本地工具那层。
 *
 * key 用 `toString()` 而不是序号，因为 [LocalToolOption] 是 sealed class 没有 entries，
 * 只能手写字面量；用 toString 后新增一个工具不会让已有勾选错位。
 */
@Composable
fun LocalToolChipGrid(
    selected: List<LocalToolOption>,
    onToggle: (LocalToolOption, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val selectedKeys = selected.mapTo(HashSet()) { it.toString() }
    ToolChipGrid(
        items = LOCAL_TOOL_INFOS.map { ToolChipItem(it.option.toString(), it.title) },
        selected = selectedKeys,
        onToggle = { key, checked ->
            LOCAL_TOOL_INFOS
                .firstOrNull { it.option.toString() == key }
                ?.let { onToggle(it.option, checked) }
        },
        modifier = modifier,
    )
}
