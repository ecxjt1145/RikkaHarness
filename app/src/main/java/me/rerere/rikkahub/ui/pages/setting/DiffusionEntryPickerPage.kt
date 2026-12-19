package me.rerere.rikkahub.ui.pages.setting

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.McpServer
import me.rerere.hugeicons.stroke.Search01
import me.rerere.hugeicons.stroke.Sparkles
import me.rerere.hugeicons.stroke.Wrench01
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionEntryRef
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.theme.CustomColors

/**
 * 扩散条目的选择页（生命周期预设的作用范围、自定义分类的成员都用它）。
 *
 * 顶层是一个分组列表，默认全部收起：
 *
 * - 每个 MCP 服务器一行（用服务器名当标题）
 * - 本地工具
 * - skills
 *
 * 点一行展开后才是这一组里的工具，带复选框。搜索时把列表压平成匹配项。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DiffusionEntryPickerPage(
    groups: List<DiffusionRefGroup>,
    selected: List<DiffusionEntryRef>,
    onBack: () -> Unit,
    onConfirm: (List<DiffusionEntryRef>) -> Unit,
    title: String = "选择作用范围",
) {
    var query by remember { mutableStateOf("") }
    var selectedRefs by remember(selected) { mutableStateOf(selected.toSet()) }
    // 展开的分组 id。默认全收起，只有点了才展开。
    var expandedGroups by remember { mutableStateOf(emptySet<String>()) }
    BackHandler(onBack = onBack)
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    fun toggle(ref: DiffusionEntryRef) {
        selectedRefs = if (selectedRefs.any { it.matches(ref) }) {
            selectedRefs.filterNot { it.matches(ref) }.toSet()
        } else {
            selectedRefs + ref
        }
    }

    fun isChecked(ref: DiffusionEntryRef): Boolean = selectedRefs.any { it.matches(ref) }

    /** 整个分组 / 当前搜索结果一次性全选或全不选。按 kind+key 去重，displayName 变化不会产生重复项。 */
    fun setAllChecked(refs: List<DiffusionEntryRef>, select: Boolean) {
        selectedRefs = if (select) {
            val merged = selectedRefs.toMutableList()
            refs.forEach { ref ->
                if (merged.none { it.matches(ref) }) merged += ref
            }
            merged.toSet()
        } else {
            selectedRefs.filterNot { ref -> refs.any { it.matches(ref) } }.toSet()
        }
    }

    val needle = query.trim()
    // 搜索时压平成匹配项：匹配工具名、key，或分组标题（标题命中则整组都是结果）
    val matches = if (needle.isEmpty()) {
        emptyList()
    } else {
        remember(groups, needle) {
            groups.flatMap { group ->
                if (group.title.contains(needle, ignoreCase = true) ||
                    group.subtitle.contains(needle, ignoreCase = true)
                ) {
                    group.refs
                } else {
                    group.refs.filter { ref ->
                        ref.displayName.contains(needle, ignoreCase = true) ||
                            ref.key.contains(needle, ignoreCase = true)
                    }
                }
            }.distinctBy { it.kind to it.key }
        }
    }
    // 已选但已经不在候选里的条目：保留，不能因为列表里没有就把用户的旧选择弄丢
    val unavailable = selectedRefs.filterNot { ref ->
        groups.any { group -> group.refs.any { it.matches(ref) } }
    }

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(title) },
                navigationIcon = { BackButton() },
                actions = {
                    TextButton(onClick = { onConfirm(selectedRefs.toList()) }) {
                        Text(if (selectedRefs.isEmpty()) "确定" else "确定 (${selectedRefs.size})")
                    }
                },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors,
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "picker-search") {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("搜索工具或技能") },
                    leadingIcon = { Icon(HugeIcons.Search01, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(28.dp),
                )
            }

            if (needle.isNotEmpty()) {
                if (matches.isEmpty()) {
                    item(key = "picker-empty") {
                        Text(
                            text = "没有匹配的条目。换个词试试，或者清空搜索看全部分组。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 24.dp),
                        )
                    }
                } else {
                    item(key = "picker-search-head") {
                        val allSelected = matches.isNotEmpty() && matches.all { isChecked(it) }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "搜索结果 · ${matches.size} 项",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { setAllChecked(matches, !allSelected) }) {
                                Text(if (allSelected) "取消全选" else "全选")
                            }
                        }
                    }
                    items(matches, key = { "match-${it.kind}:${it.key}" }) { ref ->
                        DiffusionRefRow(
                            ref = ref,
                            checked = isChecked(ref),
                            showKind = true,
                            onToggle = { toggle(ref) },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            } else {
                items(groups, key = { "group-${it.id}" }) { group ->
                    DiffusionRefGroupCard(
                        group = group,
                        picked = group.refs.count { isChecked(it) },
                        expanded = group.id in expandedGroups,
                        onToggleExpand = {
                            expandedGroups = if (group.id in expandedGroups) {
                                expandedGroups - group.id
                            } else {
                                expandedGroups + group.id
                            }
                        },
                        onSetGroupChecked = { select -> setAllChecked(group.refs, select) },
                        isChecked = ::isChecked,
                        onToggleRef = ::toggle,
                        modifier = Modifier.animateItem(),
                    )
                }
            }

            if (unavailable.isNotEmpty()) {
                item(key = "picker-unavailable-head") {
                    Text(
                        text = "不可用条目（仍会保留）",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 4.dp, start = 4.dp),
                    )
                }
                items(unavailable, key = { "unavailable-${it.kind}:${it.key}" }) { ref ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = true, onCheckedChange = null)
                            Spacer(Modifier.width(6.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = ref.displayName.ifBlank { ref.key },
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "不可用",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 顶层一个分组：一行组头（可点展开），展开后是这一组的工具。 */
@Composable
private fun DiffusionRefGroupCard(
    group: DiffusionRefGroup,
    picked: Int,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onSetGroupChecked: (Boolean) -> Unit,
    isChecked: (DiffusionEntryRef) -> Boolean,
    onToggleRef: (DiffusionEntryRef) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 组头三态复选框：全选 / 部分 / 未选。点一下整组选中或整组取消。
    val groupCheckState = when {
        group.refs.isEmpty() || picked == 0 -> ToggleableState.Off
        picked == group.refs.size -> ToggleableState.On
        else -> ToggleableState.Indeterminate
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(if (expanded) 28.dp else 24.dp),
        color = if (expanded) {
            MaterialTheme.colorScheme.surfaceContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CardGroupIcon(
                    icon = group.kind.groupIcon(),
                    containerColor = if (expanded) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                    contentColor = if (expanded) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    },
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = group.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${group.subtitle} · ${group.refs.size} 项",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                // 计数胶囊：没选时显示总数，选了就换成已选数并高亮
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (picked > 0) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    },
                    contentColor = if (picked > 0) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    },
                ) {
                    Text(
                        text = (if (picked > 0) picked else group.refs.size).toString(),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
                // 整组全选：三态复选框（全选 / 部分 / 未选），点一下整组选中或取消
                TriStateCheckbox(
                    state = groupCheckState,
                    onClick = { onSetGroupChecked(groupCheckState != ToggleableState.On) },
                )
                ExpandChevron(expanded)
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
                Column(
                    modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
                ) {
                    group.refs.forEach { ref ->
                        DiffusionRefRow(
                            ref = ref,
                            checked = isChecked(ref),
                            showKind = false,
                            onToggle = { onToggleRef(ref) },
                        )
                    }
                }
            }
        }
    }
}

/** 一行工具：复选框 + 名字（+ 可选 kind 小标签）。 */
@Composable
private fun DiffusionRefRow(
    ref: DiffusionEntryRef,
    checked: Boolean,
    showKind: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onToggle,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = if (checked) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        contentColor = if (checked) {
            MaterialTheme.colorScheme.onSecondaryContainer
        } else {
            MaterialTheme.colorScheme.onSurface
        },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = checked, onCheckedChange = null)
            Spacer(Modifier.width(6.dp))
            Text(
                text = ref.displayName.ifBlank { ref.key },
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (showKind) {
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Text(
                        text = ref.kind.entryKindLabel(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ExpandChevron(expanded: Boolean) {
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "chevron",
    )
    Icon(
        imageVector = HugeIcons.ArrowRight01,
        contentDescription = null,
        modifier = Modifier.size(20.dp).rotate(rotation),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private fun String.groupIcon(): ImageVector = when (this) {
    "mcp" -> HugeIcons.McpServer
    "local" -> HugeIcons.Wrench01
    else -> HugeIcons.Sparkles
}
