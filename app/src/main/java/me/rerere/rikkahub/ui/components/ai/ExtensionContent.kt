package me.rerere.rikkahub.ui.components.ai

import androidx.annotation.StringRes
import androidx.compose.ui.draw.alpha
import androidx.compose.runtime.remember
import androidx.compose.material3.Checkbox
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.foundation.shape.RoundedCornerShape

import androidx.compose.material3.Surface

import me.rerere.rikkahub.data.model.SkillExposure

import me.rerere.rikkahub.data.skills.groupSkillsByCategory


import me.rerere.rikkahub.ui.components.ui.RotatingChevron

import me.rerere.rikkahub.data.ai.mcp.McpExposure

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.state.ToggleableState
import kotlin.uuid.Uuid
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.Link01
import me.rerere.hugeicons.stroke.Package
import me.rerere.hugeicons.stroke.Search01
import me.rerere.hugeicons.stroke.Settings03
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.model.Lorebook
import me.rerere.rikkahub.data.model.PromptInjection
import me.rerere.rikkahub.data.model.QuickMessage
import me.rerere.rikkahub.data.skills.SkillMetadata

/*
 * 扩展选择器（上滑栏 / 助手扩展页）的列表由一组 LazyListScope 片段组成：
 * 搜索栏、标签栏和各类扩展列表在同一个 LazyColumn 里，列表上滑时一起被带走。
 */

/** 快捷消息的勾选列表项。 */
fun LazyListScope.quickMessageExtensionItems(
    quickMessages: List<QuickMessage>,
    selectedIds: Set<Uuid>,
    onToggle: (Uuid, Boolean) -> Unit,
    onManage: (() -> Unit)?,
    colors: ListItemColors,
) {
    extensionSegment(items = quickMessages, onManage = onManage, key = { it.id }) { quickMessage, shapes ->
        ExtensionListItem(
            title = quickMessage.title.ifBlank { stringResource(R.string.extension_content_unnamed) },
            description = quickMessage.content,
            descriptionMaxLines = 2,
            checked = selectedIds.contains(quickMessage.id),
            onCheckedChange = { checked -> onToggle(quickMessage.id, checked) },
            shapes = shapes,
            colors = colors,
        )
    }
}

/** 模式注入的勾选列表项。 */
fun LazyListScope.modeInjectionExtensionItems(
    modeInjections: List<PromptInjection.ModeInjection>,
    selectedIds: Set<Uuid>,
    onToggle: (Uuid, Boolean) -> Unit,
    onManage: (() -> Unit)?,
    colors: ListItemColors,
) {
    extensionSegment(items = modeInjections, onManage = onManage) { injection, shapes ->
        ExtensionListItem(
            title = injection.name.ifBlank { stringResource(R.string.extension_content_unnamed) },
            checked = selectedIds.contains(injection.id),
            onCheckedChange = { checked -> onToggle(injection.id, checked) },
            shapes = shapes,
            colors = colors,
        )
    }
}

/** 世界书的勾选列表项。 */
fun LazyListScope.lorebookExtensionItems(
    lorebooks: List<Lorebook>,
    selectedIds: Set<Uuid>,
    onToggle: (Uuid, Boolean) -> Unit,
    onManage: (() -> Unit)?,
    colors: ListItemColors,
) {
    extensionSegment(items = lorebooks, onManage = onManage) { lorebook, shapes ->
        ExtensionListItem(
            title = lorebook.name.ifBlank { stringResource(R.string.extension_content_unnamed_lorebook) },
            description = lorebook.description,
            checked = selectedIds.contains(lorebook.id),
            onCheckedChange = { checked -> onToggle(lorebook.id, checked) },
            shapes = shapes,
            colors = colors,
        )
    }
}

/**
 * Skills 列表：按分类分组。分类（大类）只有一个开/关总闸：关掉只是暂停整个大类，
 * 成员各自的三态原样保留（展开后变淡），再打开就恢复；大类本身没有三态。
 * 成员仍是三态胶囊；长按成员进入多选（跨分类累加），由宿主弹出批量面板。
 */
fun LazyListScope.skillExtensionItems(
    skills: List<SkillMetadata>,
    skillExposureOf: (String) -> SkillExposure,
    skillCategories: List<me.rerere.rikkahub.data.skills.SkillCategory> = emptyList(),
    categoryEnabledOf: (Uuid) -> Boolean = { true },
    expandedCategories: Set<String>,
    onToggleCategory: (String) -> Unit,
    onCategoryEnabledChange: (Uuid, Boolean) -> Unit = { _, _ -> },
    onExposureChange: (String, SkillExposure) -> Unit,
    selectionMode: Boolean = false,
    selectedSkillNames: Set<String> = emptySet(),
    onSkillLongPress: (String) -> Unit = {},
    onToggleSkillSelected: (String) -> Unit = {},
    onToggleSkillGroupSelected: (Set<String>) -> Unit = {},
    onManage: (() -> Unit)?,
    colors: ListItemColors,
) {
    val groups = groupSkillsByCategory(skills, skillCategories)
    groups.forEach { group ->
        val enabled = categoryEnabledOf(group.id)
        val groupSelectedCount = if (selectionMode) {
            group.skills.count { it.name in selectedSkillNames }
        } else {
            0
        }
        item(key = "skill-category-${group.name}") {
            Box(Modifier.animateItem()) {
                SkillCategoryHeader(
                    name = group.name,
                    count = group.skills.size,
                    enabled = enabled,
                    selectedCount = groupSelectedCount,
                    selectionMode = selectionMode,
                    expanded = group.name in expandedCategories,
                    // 多选时点宿主（分类头）= 对本分类下所有技能全局框选 / 取消
                    onClick = {
                        if (selectionMode) {
                            onToggleSkillGroupSelected(group.skills.mapTo(HashSet()) { it.name })
                        } else {
                            onToggleCategory(group.name)
                        }
                    },
                    onEnabledChange = { onCategoryEnabledChange(group.id, it) },
                )
            }
        }
        if (group.name in expandedCategories) {
            items(
                items = group.skills,
                key = { skill -> skill.skillDir.absolutePath },
            ) { skill ->
                Box(Modifier.animateItem()) {
                    SkillExposureListItem(
                        title = skill.name,
                        description = skill.description,
                        exposure = skillExposureOf(skill.name),
                        paused = !enabled,
                        selectionMode = selectionMode,
                        selected = skill.name in selectedSkillNames,
                        onClick = { if (selectionMode) onToggleSkillSelected(skill.name) },
                        onLongPress = { onSkillLongPress(skill.name) },
                        onExposureChange = { onExposureChange(skill.name, it) },
                        colors = colors,
                    )
                }
            }
        }
    }
    if (onManage != null) {
        item(key = "extension-manage") {
            ManageButton(onClick = onManage)
        }
    }
}

/**
 * 分类表头：分类名 + 数量 + 总闸开关 + 展开箭头（整行点击展开）。
 * 关掉后数量行显示「已暂停」，成员胶囊仍显示各自的三态（变淡）。
 */
@Composable
private fun SkillCategoryHeader(
    name: String,
    count: Int,
    enabled: Boolean,
    selectedCount: Int,
    selectionMode: Boolean,
    expanded: Boolean,
    onClick: () -> Unit,
    onEnabledChange: (Boolean) -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceBright,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (selectionMode) {
                TriStateCheckbox(
                    state = when {
                        count > 0 && selectedCount == count -> ToggleableState.On
                        selectedCount > 0 -> ToggleableState.Indeterminate
                        else -> ToggleableState.Off
                    },
                    onClick = null,
                )
            }
            Column(Modifier.weight(1f)) {
                Text(text = name, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = buildString {
                        append("$count 个技能")
                        if (!enabled) append(" · 已暂停")
                        if (selectedCount > 0) append(" · 已选 $selectedCount")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // 多选时总闸开关让位给宿主框选（头部整行点击 = 全选/取消本分类全部技能）
            if (!selectionMode) {
                Switch(checked = enabled, onCheckedChange = onEnabledChange)
            }
            RotatingChevron(expanded = expanded, size = 16.dp)
        }
    }
}

/**
 * 技能行：整行可点（多选模式下切换选中）、长按进入多选；右侧是三态胶囊。
 * 大类暂停时整行变淡（胶囊仍显示自己的三态），多选模式下换成复选框。
 */
@Composable
private fun SkillExposureListItem(
    title: String,
    description: String,
    exposure: SkillExposure,
    paused: Boolean,
    selectionMode: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
    onExposureChange: (SkillExposure) -> Unit,
    colors: ListItemColors,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        colors.containerColor
    }
    val contentColor = if (selected) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        contentColor = contentColor,
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (paused && !selectionMode) 0.55f else 1f)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick,
                onLongClick = onLongPress,
            ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (selectionMode) {
                Checkbox(checked = selected, onCheckedChange = null)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (selected) {
                        contentColor.copy(alpha = 0.8f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // 多选时状态照常显示（只读胶囊），选的时候不用猜这条现在是什么状态
            if (selectionMode) {
                ExposureStatePill(exposure = exposure.asMcpExposure())
            } else {
                ExposurePill(
                    exposure = exposure.asMcpExposure(),
                    onSelect = { onExposureChange(it.asSkillExposure()) },
                )
            }
        }
    }
}

/** LazyColumn 里的空状态一格：占住大半视口，让图标和文字大致居中。 */
fun LazyListScope.extensionEmptyItem(
    message: String,
    buttonText: String? = null,
    onAction: (() -> Unit)? = null,
    icon: ImageVector = HugeIcons.Package,
) {
    item(key = "extension-empty") {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillParentMaxHeight(0.8f),
        ) {
            ExtensionEmptyState(
                message = message,
                buttonText = buttonText,
                onAction = onAction,
                icon = icon,
            )
        }
    }
}

// 扩展项的分段列表，末尾可带一个跳转到管理页的按钮
private fun <T> LazyListScope.extensionSegment(
    items: List<T>,
    onManage: (() -> Unit)?,
    key: ((T) -> Any)? = null,
    itemContent: @Composable (item: T, shapes: ListItemShapes) -> Unit,
) {
    val itemKey: ((Int, T) -> Any)? = key?.let { keyOf -> { _, item -> keyOf(item) } }
    itemsIndexed(items = items, key = itemKey) { index, item ->
        itemContent(item, ListItemDefaults.segmentedShapes(index = index, count = items.size))
    }
    if (onManage != null) {
        item(key = "extension-manage") {
            ManageButton(onClick = onManage)
        }
    }
}

/** 扩展选择器（上滑栏 / 助手扩展页）顶部的全局搜索栏：跨快捷消息、模式注入、世界书、Skills。 */
@Composable
fun ExtensionSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    TextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier.fillMaxWidth(),
        placeholder = { Text(stringResource(R.string.extension_search_placeholder)) },
        leadingIcon = { Icon(HugeIcons.Search01, contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(HugeIcons.Cancel01, contentDescription = stringResource(R.string.skills_page_clear_search))
                }
            }
        },
        singleLine = true,
        shape = CircleShape,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceBright,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceBright,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
    )
}

/** 全局搜索的命中结果，按类型分组。 */
data class ExtensionSearchMatches(
    val quickMessages: List<QuickMessage>,
    val modeInjections: List<PromptInjection.ModeInjection>,
    val lorebooks: List<Lorebook>,
    val skills: List<SkillMetadata>,
) {
    val isEmpty: Boolean
        get() = quickMessages.isEmpty() && modeInjections.isEmpty() &&
            lorebooks.isEmpty() && skills.isEmpty()
}

/** 在四类扩展（快捷消息 / 模式注入 / 世界书 / Skills）里按关键词过滤；工具管理不参与搜索。 */
fun extensionSearchMatches(
    query: String,
    quickMessages: List<QuickMessage>,
    modeInjections: List<PromptInjection.ModeInjection>,
    lorebooks: List<Lorebook>,
    skills: List<SkillMetadata>,
): ExtensionSearchMatches {
    val needle = query.trim()
    return ExtensionSearchMatches(
        quickMessages = quickMessages.filter {
            it.title.contains(needle, true) || it.content.contains(needle, true)
        },
        modeInjections = modeInjections.filter {
            it.name.contains(needle, true) || it.content.contains(needle, true)
        },
        lorebooks = lorebooks.filter {
            it.name.contains(needle, true) || it.description.contains(needle, true)
        },
        skills = skills.filter {
            it.name.contains(needle, true) || it.description.contains(needle, true)
        },
    )
}

/**
 * 全局搜索结果：把四类扩展里命中 query 的条目按类型分节排进当前 LazyColumn。
 * 「工具管理」那页是本地工具 / 扩散模式 / 子代理，不参与搜索。
 */
fun LazyListScope.extensionSearchResultItems(
    matches: ExtensionSearchMatches,
    quickMessageSelected: Set<Uuid>,
    onQuickMessageToggle: (Uuid, Boolean) -> Unit,
    modeInjectionSelected: Set<Uuid>,
    onModeInjectionToggle: (Uuid, Boolean) -> Unit,
    lorebookSelected: Set<Uuid>,
    onLorebookToggle: (Uuid, Boolean) -> Unit,
    skillExposureOf: (String) -> SkillExposure,
    onSkillToggle: (String, Boolean) -> Unit,
    colors: ListItemColors,
) {
    if (matches.isEmpty) {
        item(key = "search-no-result") {
            Text(
                text = stringResource(R.string.extension_search_no_result),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
            )
        }
        return
    }
    searchSection(
        titleRes = R.string.extension_selector_tab_quick_messages,
        items = matches.quickMessages,
        key = { it.id },
    ) { quickMessage, shapes ->
        ExtensionListItem(
            title = quickMessage.title.ifBlank { stringResource(R.string.extension_content_unnamed) },
            description = quickMessage.content,
            descriptionMaxLines = 2,
            checked = quickMessageSelected.contains(quickMessage.id),
            onCheckedChange = { onQuickMessageToggle(quickMessage.id, it) },
            shapes = shapes,
            colors = colors,
        )
    }
    searchSection(
        titleRes = R.string.extension_selector_tab_mode_injections,
        items = matches.modeInjections,
        key = { it.id },
    ) { injection, shapes ->
        ExtensionListItem(
            title = injection.name.ifBlank { stringResource(R.string.extension_content_unnamed) },
            checked = modeInjectionSelected.contains(injection.id),
            onCheckedChange = { onModeInjectionToggle(injection.id, it) },
            shapes = shapes,
            colors = colors,
        )
    }
    searchSection(
        titleRes = R.string.extension_selector_tab_lorebooks,
        items = matches.lorebooks,
        key = { it.id },
    ) { lorebook, shapes ->
        ExtensionListItem(
            title = lorebook.name.ifBlank { stringResource(R.string.extension_content_unnamed_lorebook) },
            description = lorebook.description,
            checked = lorebookSelected.contains(lorebook.id),
            onCheckedChange = { onLorebookToggle(lorebook.id, it) },
            shapes = shapes,
            colors = colors,
        )
    }
    searchSection(
        titleRes = R.string.extension_selector_tab_skills,
        items = matches.skills,
        key = { it.skillDir.absolutePath },
    ) { skill, shapes ->
        ExtensionListItem(
            title = skill.name,
            description = skill.description,
            checked = skillExposureOf(skill.name) == SkillExposure.EXPOSED,
            onCheckedChange = { onSkillToggle(skill.name, it) },
            shapes = shapes,
            colors = colors,
        )
    }
}

private fun <T> LazyListScope.searchSection(
    @StringRes titleRes: Int,
    items: List<T>,
    key: (T) -> Any,
    row: @Composable (item: T, shapes: ListItemShapes) -> Unit,
) {
    if (items.isEmpty()) return
    item(key = "search-header-$titleRes") {
        Text(
            text = stringResource(titleRes),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 2.dp),
        )
    }
    itemsIndexed(items = items, key = { _, item -> key(item) }) { index, item ->
        row(item, ListItemDefaults.segmentedShapes(index = index, count = items.size))
    }
}

@Composable
private fun ExtensionListItem(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    shapes: ListItemShapes,
    colors: ListItemColors,
    description: String = "",
    // 技能等的描述可能很长，完整内容在管理页看
    descriptionMaxLines: Int = 3,
) {
    SegmentedListItem(
        checked = checked,
        onCheckedChange = onCheckedChange,
        shapes = shapes,
        colors = colors,
        supportingContent = if (description.isNotBlank()) {
            {
                Text(
                    text = description,
                    maxLines = descriptionMaxLines,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else null,
        trailingContent = {
            // 整行都能点击切换，开关只用来显示状态
            Switch(checked = checked, onCheckedChange = null)
        },
    ) {
        Text(title)
    }
}

@Composable
private fun ManageButton(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        FilledTonalButton(onClick = onClick) {
            Icon(
                imageVector = HugeIcons.Settings03,
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.IconSize),
            )
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text(stringResource(R.string.extension_content_manage))
        }
    }
}

@Composable
fun ExtensionEmptyState(
    message: String,
    description: String? = null,
    buttonText: String? = null,
    onAction: (() -> Unit)? = null,
    icon: ImageVector = HugeIcons.Package,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Box(
            modifier = Modifier
                .size(96.dp)
                .background(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = MaterialShapes.Cookie9Sided.toShape(),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(40.dp),
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (description != null) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
        if (buttonText != null && onAction != null) {
            FilledTonalButton(onClick = onAction) {
                Icon(
                    imageVector = HugeIcons.Link01,
                    contentDescription = null,
                    modifier = Modifier.size(ButtonDefaults.IconSize),
                )
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(buttonText)
            }
        }
    }
}
