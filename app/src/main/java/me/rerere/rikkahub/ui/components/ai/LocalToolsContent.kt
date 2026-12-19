package me.rerere.rikkahub.ui.components.ai

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.AiMagic
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.Check
import me.rerere.hugeicons.stroke.Settings02
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.mcp.McpExposure
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionLifecyclePreset
import me.rerere.rikkahub.data.ai.tools.local.LocalToolOption
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.localToolExposure
import me.rerere.rikkahub.data.model.withLocalToolExposure
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.pages.setting.presetIdleSummary
import me.rerere.rikkahub.ui.pages.setting.presetSummary
import me.rerere.rikkahub.ui.theme.CustomColors
import kotlin.uuid.Uuid
import me.rerere.rikkahub.ui.components.ui.SegmentedValueRow
import me.rerere.rikkahub.ui.components.ui.MenuCaption
import me.rerere.rikkahub.ui.components.ui.MenuOptionItem
import me.rerere.rikkahub.ui.components.ui.MenuDivider
import me.rerere.rikkahub.ui.components.ui.MenuLinkItem
import me.rerere.hugeicons.stroke.MessageMultiple01

private val LOCAL_TOOL_OPTIONS = listOf(
    LocalToolOption.JavascriptEngine,
    LocalToolOption.TimeInfo,
    LocalToolOption.Clipboard,
    LocalToolOption.Tts,
    LocalToolOption.AskUser,
    LocalToolOption.ScreenTime,
    LocalToolOption.Calendar,
    LocalToolOption.ChartDisplay,
    LocalToolOption.PhoneUse,
    LocalToolOption.SessionPool,
)

/**
 * 上划栏里的当前会话工具快照:
 * - 扩散模式是会话级开关
 * - 本地工具使用 关闭 / 隐藏 / 开放 三段式
 *
 * 这里只修改 session 视角的 Assistant, 由 ChatVM 决定写回会话快照还是助手默认值。
 */
@Composable
fun LocalToolsContent(
    assistant: Assistant,
    onUpdate: (Assistant) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    diffusionPresets: List<DiffusionLifecyclePreset>,
    selectedDiffusionPresetIds: List<Uuid>,
    onToggleDiffusionPreset: (Uuid) -> Unit,
    onClearDiffusionPresets: () -> Unit,
    onManageDiffusionPresets: () -> Unit,
    subagentExposure: McpExposure = McpExposure.DISABLED,
    onSetSubagentExposure: (McpExposure) -> Unit = {},
    onOpenSubagentSessions: () -> Unit = {},
    onOpenSubagentSettings: () -> Unit = {},
) {
    val diffusionEnabled = assistant.localTools.contains(LocalToolOption.DiffusionMode)
    val options = LOCAL_TOOL_OPTIONS
    var showPresetPicker by remember { mutableStateOf(false) }
    val selectedPresets = selectedDiffusionPresetIds.mapNotNull { id ->
        diffusionPresets.firstOrNull { it.id == id && it.enabled }
    }

    Column(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
        // ── 扩散模式：分段控件触发，菜单里选生命周期 ──────────────
        item {
            SegmentedValueRow(
                title = stringResource(R.string.assistant_page_local_tools_diffusion_mode_title),
                supporting = stringResource(R.string.extension_tools_diffusion_mode_desc),
                value = when {
                    !diffusionEnabled -> "关闭"
                    selectedDiffusionPresetIds.isEmpty() -> "手动"
                    selectedPresets.isEmpty() -> "手动"
                    else -> selectedPresets.first().name.ifBlank { "预设" }
                },
            ) { dismiss ->
                MenuCaption("扩散模式")
                MenuOptionItem(
                    label = "关闭",
                    supporting = "不注册 diffusion_mode 工具",
                    selected = !diffusionEnabled,
                    onClick = {
                        onUpdate(assistant.copy(
                            localTools = assistant.localTools - LocalToolOption.DiffusionMode
                        ))
                        dismiss()
                    },
                )
                MenuOptionItem(
                    label = "开启",
                    supporting = "允许按需查询和挂载隐藏工具",
                    selected = diffusionEnabled,
                    onClick = {
                        onUpdate(assistant.copy(
                            localTools = assistant.localTools + LocalToolOption.DiffusionMode
                        ))
                        dismiss()
                    },
                )
                MenuDivider()
                MenuLinkItem(
                    label = "生命周期预设",
                    icon = HugeIcons.Settings02,
                    onClick = {
                        dismiss()
                        showPresetPicker = true
                    },
                )
            }
        }

        // ── Skills 使用（use_skill）：面向 AI 的技能入口只有这一个工具，三态 ──
        item {
            val skillExposure = assistant.skillToolExposure
            SegmentedValueRow(
                title = "Skills 使用",
                supporting = "use_skill 工具：关闭不注册，扩散可从目录挂载，开放直接进列表",
                value = when (skillExposure) {
                    McpExposure.DISABLED -> "关闭"
                    McpExposure.HIDDEN -> "扩散"
                    McpExposure.EXPOSED -> "开放"
                },
            ) { dismiss ->
                MenuCaption("Skills 使用")
                MenuOptionItem(
                    label = "关闭",
                    supporting = "不注册 use_skill 工具",
                    selected = skillExposure == McpExposure.DISABLED,
                    onClick = {
                        onUpdate(assistant.copy(skillToolExposure = McpExposure.DISABLED))
                        dismiss()
                    },
                )
                MenuOptionItem(
                    label = "扩散",
                    supporting = "不直接注册，目录里出现 use_skill 条目，挂载后才可用",
                    selected = skillExposure == McpExposure.HIDDEN,
                    onClick = {
                        onUpdate(assistant.copy(skillToolExposure = McpExposure.HIDDEN))
                        dismiss()
                    },
                )
                MenuOptionItem(
                    label = "开放",
                    supporting = "注册 use_skill，直接列出已启用的技能",
                    selected = skillExposure == McpExposure.EXPOSED,
                    onClick = {
                        onUpdate(assistant.copy(skillToolExposure = McpExposure.EXPOSED))
                        dismiss()
                    },
                )
            }
        }

        // ── 子代理：三态 + 两个入口 ────────────────────────────────
        item {
            SegmentedValueRow(
                title = "子代理",
                supporting = "启动 / 查询 / 读取子任务",
                value = when (subagentExposure) {
                    McpExposure.DISABLED -> "关闭"
                    McpExposure.HIDDEN -> "扩散"
                    McpExposure.EXPOSED -> "开放"
                },
            ) { dismiss ->
                MenuCaption("子代理")
                MenuOptionItem(
                    label = "关闭",
                    supporting = "不注册任何 anonymous_* 工具",
                    selected = subagentExposure == McpExposure.DISABLED,
                    onClick = { onSetSubagentExposure(McpExposure.DISABLED); dismiss() },
                )
                MenuOptionItem(
                    label = "扩散",
                    supporting = "不直接注册，可在目录里查到并挂载",
                    selected = subagentExposure == McpExposure.HIDDEN,
                    onClick = { onSetSubagentExposure(McpExposure.HIDDEN); dismiss() },
                )
                MenuOptionItem(
                    label = "开放",
                    supporting = "五个工具直接进列表，模型随时可用",
                    selected = subagentExposure == McpExposure.EXPOSED,
                    onClick = { onSetSubagentExposure(McpExposure.EXPOSED); dismiss() },
                )
                MenuDivider()
                MenuLinkItem(
                    label = "实例管理",
                    icon = HugeIcons.MessageMultiple01,
                    onClick = {
                        dismiss()
                        onOpenSubagentSessions()
                    },
                )
                MenuLinkItem(
                    label = "预设管理",
                    icon = HugeIcons.Settings02,
                    onClick = {
                        dismiss()
                        onOpenSubagentSettings()
                    },
                )
            }
        }

        item {
            Text(
                text = stringResource(R.string.extension_tools_management_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }

        itemsIndexed(options, key = { _, option -> option.toString() }) { index, option ->
            val exposure = assistant.localToolExposure(option)
            SegmentedListItem(
                checked = exposure != McpExposure.DISABLED,
                onCheckedChange = { checked ->
                    onUpdate(
                        assistant.withLocalToolExposure(
                            option,
                            if (checked) McpExposure.EXPOSED else McpExposure.DISABLED,
                        )
                    )
                },
                shapes = ListItemDefaults.segmentedShapes(index, options.size),
                colors = ListItemDefaults.segmentedColors(),
                supportingContent = {
                    Text(stringResource(option.descriptionRes()))
                },
                trailingContent = {
                    ExposurePill(
                        exposure = exposure,
                        onSelect = { onUpdate(assistant.withLocalToolExposure(option, it)) },
                    )
                },
            ) {
                Text(stringResource(option.titleRes()))
            }
        }
        }
    }

    if (showPresetPicker) {
        DiffusionPresetPickerSheet(
            presets = diffusionPresets,
            selectedPresetIds = selectedDiffusionPresetIds,
            onToggle = onToggleDiffusionPreset,
            onClear = onClearDiffusionPresets,
            onManage = {
                showPresetPicker = false
                onManageDiffusionPresets()
            },
            onDismiss = { showPresetPicker = false },
        )
    }
}

@Composable
private fun DiffusionPresetPickerSheet(
    presets: List<DiffusionLifecyclePreset>,
    selectedPresetIds: List<Uuid>,
    onToggle: (Uuid) -> Unit,
    onClear: () -> Unit,
    onManage: () -> Unit,
    onDismiss: () -> Unit,
) {
    val availablePresets = presets.filter { it.enabled }
    val manualRowColors = ListItemDefaults.colors(
        containerColor = animatedPresetRowColor(selectedPresetIds.isEmpty()),
    )
    val presetRowColors = availablePresets.associate { preset ->
        preset.id to ListItemDefaults.colors(
            containerColor = animatedPresetRowColor(selectedPresetIds.contains(preset.id)),
        )
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(HugeIcons.Settings02, contentDescription = null)
                Text(
                    "扩散生命周期",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            Text(
                text = "只对当前会话生效；不会自动挂载工具，也不会打开扩散开关。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            CardGroup {
                val manualSelected = selectedPresetIds.isEmpty()
                item(
                    onClick = onClear,
                    colors = manualRowColors,
                    leadingContent = {
                        CardGroupIcon(
                            icon = HugeIcons.Cancel01,
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    headlineContent = { Text("手动管理") },
                    supportingContent = { Text("不使用生命周期规则") },
                    trailingContent = {
                        AnimatedVisibility(
                            visible = manualSelected,
                            enter = scaleIn(MaterialTheme.motionScheme.defaultSpatialSpec()),
                            exit = scaleOut(MaterialTheme.motionScheme.fastSpatialSpec()),
                        ) {
                            Icon(HugeIcons.Check, contentDescription = "当前选择")
                        }
                    },
                )
                if (selectedPresetIds.any { id -> availablePresets.none { it.id == id } }) {
                    item(
                        leadingContent = {
                            CardGroupIcon(
                                icon = HugeIcons.Cancel01,
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        },
                        headlineContent = { Text("原预设不可用") },
                        supportingContent = { Text("预设已删除或未同步；当前按手动管理处理") },
                        trailingContent = { Text("当前") },
                    )
                }
                availablePresets.forEach { preset ->
                    val selected = selectedPresetIds.contains(preset.id)
                    val position = selectedPresetIds.indexOf(preset.id)
                    item(
                        onClick = { onToggle(preset.id) },
                        colors = presetRowColors[preset.id] ?: manualRowColors,
                        leadingContent = {
                            CardGroupIcon(
                                icon = HugeIcons.AiMagic,
                                containerColor = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                contentColor = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        },
                        headlineContent = { Text(preset.name.ifBlank { "未命名预设" }) },
                        supportingContent = {
                            Text(
                                text = "${presetSummary(preset)} · ${presetIdleSummary(preset)}",
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                        },
                        trailingContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (position >= 0) {
                                    Text(
                                        text = presetPositionLabel(position + 1),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                AnimatedVisibility(
                                    visible = selected,
                                    enter = scaleIn(MaterialTheme.motionScheme.defaultSpatialSpec()),
                                    exit = scaleOut(MaterialTheme.motionScheme.fastSpatialSpec()),
                                ) {
                                    Icon(HugeIcons.Check, contentDescription = "当前选择")
                                }
                            }
                        },
                    )
                }
            }
            TextButton(onClick = onManage, modifier = Modifier.fillMaxWidth()) {
                Text("管理生命周期预设")
            }
        }
    }
}

private fun presetPositionLabel(index: Int): String {
    val circled = listOf("①", "②", "③", "④", "⑤", "⑥", "⑦", "⑧", "⑨", "⑩",
        "⑪", "⑫", "⑬", "⑭", "⑮", "⑯", "⑰", "⑱", "⑲", "⑳")
    return circled.getOrNull(index - 1) ?: index.toString()
}

@Composable
private fun animatedPresetRowColor(selected: Boolean): Color {
    val color by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            CustomColors.listItemColors.containerColor
        },
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "presetRowColor",
    )
    return color
}

@StringRes
private fun LocalToolOption.titleRes(): Int = when (this) {
    LocalToolOption.JavascriptEngine -> R.string.assistant_page_local_tools_javascript_engine_title
    LocalToolOption.TimeInfo -> R.string.assistant_page_local_tools_time_info_title
    LocalToolOption.Clipboard -> R.string.assistant_page_local_tools_clipboard_title
    LocalToolOption.Tts -> R.string.assistant_page_local_tools_tts_title
    LocalToolOption.AskUser -> R.string.assistant_page_local_tools_ask_user_title
    LocalToolOption.ScreenTime -> R.string.assistant_page_local_tools_screen_time_title
    LocalToolOption.Calendar -> R.string.assistant_page_local_tools_calendar_title
    LocalToolOption.ChartDisplay -> R.string.assistant_page_local_tools_chart_display_title
    LocalToolOption.PhoneUse -> R.string.assistant_page_local_tools_phone_use_title
    LocalToolOption.SessionPool -> R.string.assistant_page_local_tools_session_pool_title
    LocalToolOption.DiffusionMode -> R.string.assistant_page_local_tools_diffusion_mode_title
}

@StringRes
private fun LocalToolOption.descriptionRes(): Int = when (this) {
    LocalToolOption.JavascriptEngine -> R.string.assistant_page_local_tools_javascript_engine_desc
    LocalToolOption.TimeInfo -> R.string.assistant_page_local_tools_time_info_desc
    LocalToolOption.Clipboard -> R.string.assistant_page_local_tools_clipboard_desc
    LocalToolOption.Tts -> R.string.assistant_page_local_tools_tts_desc
    LocalToolOption.AskUser -> R.string.assistant_page_local_tools_ask_user_desc
    LocalToolOption.ScreenTime -> R.string.assistant_page_local_tools_screen_time_desc
    LocalToolOption.Calendar -> R.string.assistant_page_local_tools_calendar_desc
    LocalToolOption.ChartDisplay -> R.string.assistant_page_local_tools_chart_display_desc
    LocalToolOption.PhoneUse -> R.string.assistant_page_local_tools_phone_use_desc
    LocalToolOption.SessionPool -> R.string.assistant_page_local_tools_session_pool_desc
    LocalToolOption.DiffusionMode -> R.string.assistant_page_local_tools_diffusion_mode_desc
}
