package me.rerere.rikkahub.ui.components.tools

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.Search01
import me.rerere.rikkahub.data.ai.tools.ToolCatalogEntry
import me.rerere.rikkahub.data.ai.tools.ToolCatalogGroup
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.itemsIndexed
import me.rerere.rikkahub.ui.components.ui.cardGroupItemShape

/** 摘要的软上限。超过不拦，但提示——模型看的是一行，写长了就退化成描述。 */
const val CATALOG_SUMMARY_SOFT_LIMIT = 60

/**
 * 目录（catalog）自定义列表。
 *
 * catalog 的定义是「工具的轻量摘要层」——模型检索时看到的就是每个工具的那一行字。
 * 这一页让用户自己写这一行，因为工具自带的描述通常是给人类看的说明书，太长、
 * 术语太多，直接塞给模型既费 token 又不好搜。
 *
 * 写了的摘要会覆盖描述；没写的回退到描述的前 60 字。
 */
fun LazyListScope.catalogSummaryItems(
    entries: List<ToolCatalogEntry>,
    state: CatalogSummaryState,
    onCommit: (entry: ToolCatalogEntry, text: String) -> Unit,
    footer: String? = null,
) {
    item(key = "summary-search") {
        OutlinedTextField(
            value = state.query,
            onValueChange = state::updateQuery,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("按名称或说明搜索") },
            leadingIcon = { Icon(HugeIcons.Search01, contentDescription = null) },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
        )
    }

    item(key = "summary-hint") {
        Text(
            text = "这一行就是模型检索时看到的内容。写它在什么场景下该用、做什么，别抄工具自己的说明书。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
        )
    }

    val needle = state.query.trim().lowercase()
    val visible = if (needle.isEmpty()) {
        entries
    } else {
        entries.filter { entry ->
            entry.title.lowercase().contains(needle) ||
                entry.description.lowercase().contains(needle) ||
                entry.summary.lowercase().contains(needle) ||
                entry.subgroup?.lowercase()?.contains(needle) == true
        }
    }

    // 每条折叠时也要能一眼看出「写了多少」，所以先算好
    val serverNames = visible
        .filter { it.group == ToolCatalogGroup.MCP }
        .mapNotNull { it.subgroup }
        .distinct()
        .sorted()

    item(key = "summary-bulk") {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "全部折叠",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable { state.collapseAllServers(); state.collapseAllEntries() }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            )
            Text(
                text = "展开全部服务器",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable { state.expandAllServers(serverNames) }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
    }

    ToolCatalogGroup.entries.forEach { group ->
        val inGroup = visible.filter { it.group == group }
        if (inGroup.isEmpty()) return@forEach

        item(key = "summary-group-${group.name}") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 4.dp, top = 12.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = when (group) {
                        ToolCatalogGroup.MCP -> "MCP"
                        ToolCatalogGroup.LOCAL -> "助手工具"
                        ToolCatalogGroup.SKILL -> "技能"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = inGroup.count { it.summary.isNotBlank() }.toString() + "/" + inGroup.size,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (group != ToolCatalogGroup.MCP) {
            // 本地工具和技能没有子分组，直接列
            itemsIndexed(inGroup, key = { _, it -> "summary-${it.id}" }) { i, entry ->
                Box(Modifier.animateItem()) { SummaryRow(entry, i, inGroup.size, state, onCommit) }
            }
            return@forEach
        }

        // MCP 和「工具」Tab 一样是 server → tool 两级，否则 71 条一次铺开没法用
        inGroup.groupBy { it.subgroup.orEmpty() }.toSortedMap().forEach { (server, tools) ->
            val serverOpen = server in state.expandedServers
            item(key = "summary-server-$server") {
                ServerSummaryHeader(
                    name = server,
                    written = tools.count { it.summary.isNotBlank() },
                    total = tools.size,
                    expanded = serverOpen,
                    onToggle = { state.toggleServer(server) },
                )
            }
            if (serverOpen) {
                itemsIndexed(tools, key = { _, it -> "summary-${it.id}" }) { i, entry ->
                    Box(Modifier.animateItem()) { SummaryRow(entry, i, tools.size, state, onCommit) }
                }
            }
        }
    }

    if (visible.isEmpty()) {
        item(key = "summary-empty") {
            Text(
                text = "没有匹配的条目。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
    }

    if (footer != null) {
        item(key = "summary-footer") {
            Text(
                text = footer,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp, bottom = 8.dp),
            )
        }
    }
}

@Composable
private fun SummaryRow(
    entry: ToolCatalogEntry,
    index: Int,
    total: Int,
    state: CatalogSummaryState,
    onCommit: (entry: ToolCatalogEntry, text: String) -> Unit,
) {
    val expanded = entry.id in state.expanded
    SummaryCard(
        entry = entry,
        draft = state.draftOf(entry),
        shape = cardGroupItemShape(index, total),
        tightenTop = index > 0,
        expanded = expanded,
        onToggle = { state.toggleEntry(entry.id) },
        onDraftChange = { state.setDraft(entry.id, it) },
        onSave = { onCommit(entry, state.draftOf(entry)) },
        onClear = {
            state.setDraft(entry.id, "")
            onCommit(entry, "")
        },
    )
}

/** MCP 服务器那一行：折叠时也能看出写了多少条摘要。 */
@Composable
private fun ServerSummaryHeader(
    name: String,
    written: Int,
    total: Int,
    expanded: Boolean,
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
                    text = name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "已写 $written/$total",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (written == 0) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                )
            }
            Chevron(expanded)
        }
    }
}

@Composable
private fun SummaryCard(
    entry: ToolCatalogEntry,
    draft: String,
    shape: androidx.compose.ui.graphics.Shape,
    tightenTop: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    onDraftChange: (String) -> Unit,
    onSave: () -> Unit,
    onClear: () -> Unit,
) {
    Column(
        modifier = Modifier.offset(y = if (tightenTop) (-8).dp else 0.dp),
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
                    Text(
                        text = if (entry.summary.isBlank()) {
                            "未写 · 回退到原始描述"
                        } else {
                            entry.summary
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (entry.summary.isBlank()) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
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
                Column(Modifier.padding(12.dp)) {
                    Text(
                        text = "工具自带的描述（只读）",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = entry.description.ifBlank { "（没有描述）" },
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 2.dp),
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )

                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = draft,
                        onValueChange = onDraftChange,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("模型看到的那一行") },
                        placeholder = { Text(entry.description.take(40)) },
                        minLines = 2,
                        maxLines = 4,
                        supportingText = {
                            val over = draft.length - CATALOG_SUMMARY_SOFT_LIMIT
                            if (over > 0) {
                                Text(
                                    text = "已经超出 $over 字，检索结果里会被截断",
                                    color = MaterialTheme.colorScheme.error,
                                )
                            } else {
                                Text("${draft.length}/$CATALOG_SUMMARY_SOFT_LIMIT")
                            }
                        },
                        trailingIcon = {
                            if (draft.isNotEmpty()) {
                                IconButton(onClick = onClear) {
                                    Icon(HugeIcons.Cancel01, contentDescription = "清空")
                                }
                            }
                        },
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        Text(
                            text = if (draft == entry.summary) "已保存" else "有未保存的修改",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (draft == entry.summary) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            modifier = Modifier.weight(1f),
                        )
                        Surface(
                            onClick = onSave,
                            enabled = draft != entry.summary,
                            shape = RoundedCornerShape(50),
                            color = if (draft != entry.summary) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = if (draft != entry.summary) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        ) {
                            Text(
                                text = "保存",
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
                            )
                        }
                    }
                }
            }
        }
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
