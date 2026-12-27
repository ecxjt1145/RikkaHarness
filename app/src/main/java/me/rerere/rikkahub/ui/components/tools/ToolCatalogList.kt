package me.rerere.rikkahub.ui.components.tools

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Search01
import me.rerere.rikkahub.data.ai.mcp.McpExposure
import me.rerere.rikkahub.data.ai.tools.ToolCatalogEntry
import me.rerere.rikkahub.data.ai.tools.ToolCatalogGroup
import me.rerere.rikkahub.ui.components.ui.cardGroupItemShape

/**
 * 工具目录的唯一渲染实现。
 *
 * 工具预设编辑对话框（ToolPresetEditor）用这个渲染三态选择。区别只有两点，
 * 都由参数表达：[exposureOf] 决定某一条当前是什么状态，[onSetExposure] 决定改到哪去。
 *
 * 之所以是 [LazyListScope] 扩展而不是自带滚动的 Composable：
 * 同方向嵌套滚动容器在 Compose 里会互相抢测量，调用方必须提供列表。
 */
fun LazyListScope.toolCatalogItems(
    entries: List<ToolCatalogEntry>,
    query: String,
    expandedServers: Set<String>,
    expandedEntries: Set<String>,
    onQueryChange: (String) -> Unit,
    onToggleServer: (String) -> Unit,
    onToggleEntry: (String) -> Unit,
    exposureOf: (ToolCatalogEntry) -> McpExposure,
    onSetExposure: (ToolCatalogEntry, McpExposure) -> Unit,
    /** 只有 MCP 工具能三态；本地工具和技能在预设里只表达「给不给」。 */
    allowHidden: Boolean = true,
    footer: String? = null,
) {
    val rows = buildCatalogRows(entries, query, expandedServers)

    item(key = "catalog-search") {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("按名称或说明搜索") },
            leadingIcon = { Icon(HugeIcons.Search01, contentDescription = null) },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
        )
    }

    // animateItem() 是展开不闪现的关键：服务器展开时下面的行是新插入的，
    // 没有它 LazyColumn 会直接重排，看起来就是整块内容瞬移。
    items(rows, key = { it.key }) { row ->
        Box(Modifier.animateItem()) {
            when (row) {
                is CatalogRow.GroupHeader -> GroupHeaderRow(row)
                is CatalogRow.ServerHeader -> ServerHeaderRow(
                    row = row,
                    onToggle = { onToggleServer(row.name) },
                )

                is CatalogRow.Entry -> {
                    val entry = row.entry
                    EntryCard(
                        entry = entry,
                        depth = row.depth,
                        shape = cardGroupItemShape(row.groupIndex, row.groupCount),
                        tightenTop = row.tightenTop,
                        expanded = entry.id in expandedEntries,
                        current = exposureOf(entry),
                        options = if (allowHidden && entry.supportsHidden) {
                            McpExposure.entries.toList()
                        } else {
                            listOf(McpExposure.EXPOSED, McpExposure.DISABLED)
                        },
                        onToggle = { onToggleEntry(entry.id) },
                        onPick = { onSetExposure(entry, it) },
                    )
                }
            }
        }
    }

    if (rows.isEmpty()) {
        item(key = "catalog-empty") {
            Text(
                text = "没有匹配的条目。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
    }

    if (footer != null) {
        item(key = "catalog-footer") {
            Text(
                text = footer,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp, bottom = 8.dp),
            )
        }
    }
}

/** 把条目摊成一组稳定可 diff 的行。 */
private sealed interface CatalogRow {
    val key: String

    data class GroupHeader(
        val group: ToolCatalogGroup,
        val count: Int,
    ) : CatalogRow {
        override val key: String get() = "group-${group.name}"
    }

    data class ServerHeader(
        val name: String,
        val total: Int,
        val expanded: Boolean,
    ) : CatalogRow {
        override val key: String get() = "server-$name"
    }

    data class Entry(
        val entry: ToolCatalogEntry,
        val depth: Int,
        /** 同一服务器内第几个；用于首/中/末三档圆角。 */
        val groupIndex: Int = 0,
        val groupCount: Int = 1,
        /** 组内相邻的行要把列表间距吃掉，让它们真正连成一片。 */
        val tightenTop: Boolean = false,
    ) : CatalogRow {
        override val key: String get() = "entry-${entry.group.name}-${entry.id}"
    }
}

private fun buildCatalogRows(
    entries: List<ToolCatalogEntry>,
    query: String,
    expandedServers: Set<String>,
): List<CatalogRow> {
    val needle = query.trim().lowercase()
    if (needle.isNotEmpty()) {
        // 搜索时压平：层级在搜索场景里只会碍事
        return entries
            .filter { entry ->
                entry.title.lowercase().contains(needle) ||
                    entry.description.lowercase().contains(needle) ||
                    entry.subgroup?.lowercase()?.contains(needle) == true
            }
            .mapIndexed { i, entry ->
                CatalogRow.Entry(entry, depth = 0, groupIndex = i, groupCount = entries.size)
            }
    }

    return buildList {
        ToolCatalogGroup.entries.forEach { group ->
            val inGroup = entries.filter { it.group == group }
            if (inGroup.isEmpty()) return@forEach
            add(CatalogRow.GroupHeader(group, inGroup.size))

            if (group == ToolCatalogGroup.MCP) {
                inGroup.groupBy { it.subgroup.orEmpty() }.toSortedMap().forEach { (server, tools) ->
                    add(
                        CatalogRow.ServerHeader(
                            name = server,
                            total = tools.size,
                            expanded = server in expandedServers,
                        )
                    )
                    if (server in expandedServers) {
                        tools.forEachIndexed { i, entry ->
                            add(
                                CatalogRow.Entry(
                                    entry = entry,
                                    depth = 1,
                                    groupIndex = i,
                                    groupCount = tools.size,
                                    tightenTop = i > 0,
                                )
                            )
                        }
                    }
                }
            } else {
                inGroup.forEachIndexed { i, entry ->
                    add(
                        CatalogRow.Entry(
                            entry = entry,
                            depth = 0,
                            groupIndex = i,
                            groupCount = inGroup.size,
                            tightenTop = i > 0,
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun GroupHeaderRow(row: CatalogRow.GroupHeader) {
    val label = when (row.group) {
        ToolCatalogGroup.MCP -> "MCP"
        ToolCatalogGroup.LOCAL -> "助手工具"
        ToolCatalogGroup.SKILL -> "技能"
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 4.dp, top = 12.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = row.count.toString(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ServerHeaderRow(
    row: CatalogRow.ServerHeader,
    onToggle: () -> Unit,
) {
    Surface(
        onClick = onToggle,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceBright,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = row.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${row.total} 个工具",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Chevron(row.expanded)
        }
    }
}

@Composable
private fun EntryCard(
    entry: ToolCatalogEntry,
    depth: Int,
    shape: androidx.compose.ui.graphics.Shape,
    tightenTop: Boolean,
    expanded: Boolean,
    current: McpExposure,
    options: List<McpExposure>,
    onToggle: () -> Unit,
    onPick: (McpExposure) -> Unit,
) {
    Column(
        modifier = Modifier
            .padding(start = if (depth > 0) 20.dp else 0.dp)
            // 组内相邻行吃掉 8dp 的列表间距，让上下两片圆角贴合成一个整体
            .offset(y = if (tightenTop) (-8).dp else 0.dp),
    ) {
        Surface(
            onClick = onToggle,
            shape = shape,
            color = if (expanded) MaterialTheme.colorScheme.secondaryContainer
            else MaterialTheme.colorScheme.surfaceBright,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = entry.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (entry.description.isNotBlank()) {
                        Text(
                            text = entry.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                ExposureBadge(current)
                Spacer(Modifier.width(6.dp))
                Chevron(expanded)
            }
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(
                animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                expandFrom = Alignment.Top,
            ) + fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
            exit = shrinkVertically(
                animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                shrinkTowards = Alignment.Top,
            ) + fadeOut(MaterialTheme.motionScheme.defaultEffectsSpec()),
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, start = 12.dp, end = 12.dp),
            ) {
                Column(Modifier.padding(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        options.forEach { value ->
                            val selected = current == value
                            Surface(
                                onClick = { onPick(value) },
                                shape = RoundedCornerShape(50),
                                color = if (selected) MaterialTheme.colorScheme.secondary
                                else MaterialTheme.colorScheme.surface,
                                contentColor = if (selected) MaterialTheme.colorScheme.onSecondary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            ) {
                                Text(
                                    text = value.label(),
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExposureBadge(exposure: McpExposure) {
    val (text, container) = when (exposure) {
        McpExposure.EXPOSED -> "暴露" to MaterialTheme.colorScheme.primaryContainer
        McpExposure.HIDDEN -> "隐藏" to MaterialTheme.colorScheme.secondaryContainer
        McpExposure.DISABLED -> "禁用" to MaterialTheme.colorScheme.surfaceContainerHighest
    }
    Surface(
        shape = RoundedCornerShape(50),
        color = container,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            maxLines = 1,
        )
    }
}

@Composable
private fun Chevron(expanded: Boolean) {
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "chevron",
    )
    Icon(
        imageVector = HugeIcons.ArrowRight01,
        contentDescription = null,
        modifier = Modifier.size(16.dp).rotate(rotation),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

internal fun McpExposure.label(): String = when (this) {
    McpExposure.EXPOSED -> "暴露"
    McpExposure.HIDDEN -> "隐藏"
    McpExposure.DISABLED -> "禁用"
}
