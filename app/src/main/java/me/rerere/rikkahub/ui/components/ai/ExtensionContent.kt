package me.rerere.rikkahub.ui.components.ai

import androidx.annotation.StringRes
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
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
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

/** Skills 的勾选列表项。 */
fun LazyListScope.skillExtensionItems(
    skills: List<SkillMetadata>,
    enabledSkills: Set<String>,
    onToggle: (String, Boolean) -> Unit,
    onManage: (() -> Unit)?,
    colors: ListItemColors,
) {
    extensionSegment(items = skills, onManage = onManage, key = { it.skillDir.absolutePath }) { skill, shapes ->
        // 面向 AI 的技能入口只有 use_skill 一个工具；每个技能只决定是否进入它的可用列表
        ExtensionListItem(
            title = skill.name,
            description = skill.description,
            checked = skill.name in enabledSkills,
            onCheckedChange = { checked -> onToggle(skill.name, checked) },
            shapes = shapes,
            colors = colors,
        )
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
    enabledSkills: Set<String>,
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
            checked = skill.name in enabledSkills,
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
