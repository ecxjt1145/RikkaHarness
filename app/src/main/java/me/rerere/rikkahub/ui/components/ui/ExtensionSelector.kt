package me.rerere.rikkahub.ui.components.ui

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Book01
import me.rerere.hugeicons.stroke.MagicWand01
import me.rerere.hugeicons.stroke.Puzzle
import me.rerere.hugeicons.stroke.Wrench01
import me.rerere.hugeicons.stroke.Zap
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.mcp.McpExposure
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionLifecyclePreset
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.SkillExposure
import me.rerere.rikkahub.data.model.withSkillExposure
import me.rerere.rikkahub.ui.components.ai.stepSelectedSkillExposures
import me.rerere.rikkahub.ui.components.ai.setSelectedSkillExposures
import me.rerere.rikkahub.ui.components.ai.ExposureSelectionBar
import me.rerere.rikkahub.data.skills.groupSkillsByCategory
import me.rerere.rikkahub.data.skills.withSkillCategoryEnabled
import me.rerere.rikkahub.data.skills.isSkillCategoryEnabled
import me.rerere.rikkahub.data.model.skillExposure
import me.rerere.rikkahub.data.skills.effectiveSkillExposure
import me.rerere.rikkahub.data.skills.SkillManager
import me.rerere.rikkahub.data.skills.SkillMetadata
import me.rerere.rikkahub.ui.components.ai.DiffusionPresetPickerSheet
import me.rerere.rikkahub.ui.components.ai.ExtensionSearchBar
import me.rerere.rikkahub.ui.components.ai.ExtensionSearchMatches
import me.rerere.rikkahub.ui.components.ai.extensionEmptyItem
import me.rerere.rikkahub.ui.components.ai.extensionSearchMatches
import me.rerere.rikkahub.ui.components.ai.extensionSearchResultItems
import me.rerere.rikkahub.ui.components.ai.localToolsItems
import me.rerere.rikkahub.ui.components.ai.lorebookExtensionItems
import me.rerere.rikkahub.ui.components.ai.modeInjectionExtensionItems
import me.rerere.rikkahub.ui.components.ai.quickMessageExtensionItems
import me.rerere.rikkahub.ui.components.ai.skillExtensionItems
import org.koin.compose.koinInject
import kotlin.math.floor
import kotlin.uuid.Uuid

internal enum class ExtensionTab(
    override val icon: ImageVector,
    @param:StringRes private val labelRes: Int,
) : PagerTab {
    QUICK_MESSAGES(HugeIcons.Zap, R.string.extension_selector_tab_quick_messages),
    MODE_INJECTIONS(HugeIcons.MagicWand01, R.string.extension_selector_tab_mode_injections),
    LOREBOOKS(HugeIcons.Book01, R.string.extension_selector_tab_lorebooks),
    SKILLS(HugeIcons.Puzzle, R.string.extension_selector_tab_skills),
    TOOLS(HugeIcons.Wrench01, R.string.extension_selector_tab_tools);

    override val label: String
        @Composable get() = stringResource(labelRes)
}

/**
 * 扩展管理（上滑栏里的扩展页）。
 *
 * 布局：HorizontalPager 只分页列表内容；搜索栏 + 标签栏是一份叠在顶部的 header，
 * 跟着当前页列表的滚动位移一起往上收（不是每页各放一份，否则左右滑时会出现
 * 两份搜索栏/标签栏并排滑动的错位）。搜索态禁用左右翻页，避免边搜索边换底层 tab。
 */
@Composable
fun ExtensionSelector(
    modifier: Modifier = Modifier,
    assistant: Assistant,
    settings: Settings,
    onUpdate: (Assistant) -> Unit,
    onNavigateToQuickMessages: () -> Unit = {},
    onNavigateToPrompts: () -> Unit = {},
    onNavigateToSkills: () -> Unit = {},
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
    val skillManager: SkillManager = koinInject()
    var skills by remember { mutableStateOf<List<SkillMetadata>>(emptyList()) }

    LaunchedEffect(Unit) {
        // 打开扩展面板时清理运行时被删除的技能（残留的 enabledSkills 引用），
        // prune 顺带返回现存技能列表，避免重复读盘
        skills = skillManager.pruneOrphanedEnabledSkills()
    }

    val pagerState = rememberPagerState { ExtensionTab.entries.size }
    var query by rememberSaveable { mutableStateOf("") }
    val searching = query.isNotBlank()
    val searchMatches = remember(
        query, searching, settings.quickMessages, settings.modeInjections, settings.lorebooks, skills,
    ) {
        if (searching) {
            extensionSearchMatches(
                query = query,
                quickMessages = settings.quickMessages,
                modeInjections = settings.modeInjections,
                lorebooks = settings.lorebooks,
                skills = skills,
            )
        } else {
            ExtensionSearchMatches(emptyList(), emptyList(), emptyList(), emptyList())
        }
    }

    // 每页一个 LazyListState：header 收起的位移由页列表的滚动位置决定
    val listStates = remember { List(ExtensionTab.entries.size) { LazyListState() } }
    var headerHeightPx by remember { mutableIntStateOf(0) }

    fun collapseOf(state: LazyListState): Int =
        if (state.firstVisibleItemIndex > 0) headerHeightPx
        else state.firstVisibleItemScrollOffset.coerceAtMost(headerHeightPx)

    // 按 pager 的连续位置在当前页和相邻页之间插值：左右滑时 header 跟着两页的
    // 滚动状态平滑过渡，不会在翻页落定时硬跳一下
    val collapsePx by remember(listStates) {
        derivedStateOf {
            val last = listStates.lastIndex
            val position = (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                .coerceIn(0f, last.toFloat())
            val base = floor(position).toInt().coerceIn(0, last)
            val next = (base + 1).coerceAtMost(last)
            val fraction = (position - base).coerceIn(0f, 1f)
            val a = collapseOf(listStates[base])
            if (fraction == 0f || next == base) a
            else {
                val b = collapseOf(listStates[next])
                (a + (b - a) * fraction).toInt()
            }
        }
    }
    // 进出搜索态时把当前页滚回顶部，让 header 重新露出来
    LaunchedEffect(searching) {
        listStates[pagerState.currentPage.coerceIn(listStates.indices)].scrollToItem(0)
    }
    val topPadding = with(LocalDensity.current) { headerHeightPx.toDp() }

    Box(modifier = modifier.fillMaxWidth().clipToBounds()) {
        HorizontalPager(
            state = pagerState,
            userScrollEnabled = !searching,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val tab = ExtensionTab.entries[page]
            val itemColors = ListItemDefaults.segmentedColors()
            var showPresetPicker by remember { mutableStateOf(false) }
            // Skills 页签的分类展开状态（纯界面）
            var expandedSkillCategories by remember { mutableStateOf(emptySet<String>()) }
            // Skills 多选：长按进入，可跨分类累加；批量操作在底部面板
            var skillSelectMode by remember { mutableStateOf(false) }
            var selectedSkills by remember { mutableStateOf(emptySet<String>()) }
            var expandedBeforeSelect by remember { mutableStateOf(emptySet<String>()) }

            fun exitSkillSelection() {
                skillSelectMode = false
                selectedSkills = emptySet()
                expandedSkillCategories = expandedBeforeSelect
            }

            // stringResource 不能进 LazyColumn 的 content lambda，空状态文案先在这里取好
            val emptyMessage = when (tab) {
                ExtensionTab.QUICK_MESSAGES -> stringResource(R.string.extension_selector_quick_messages_empty)
                ExtensionTab.MODE_INJECTIONS -> stringResource(R.string.extension_selector_mode_injections_empty)
                ExtensionTab.LOREBOOKS -> stringResource(R.string.extension_selector_lorebooks_empty)
                ExtensionTab.SKILLS -> stringResource(R.string.extension_selector_skills_empty)
                ExtensionTab.TOOLS -> ""
            }
            val emptyButtonText = when (tab) {
                ExtensionTab.SKILLS -> stringResource(R.string.extension_selector_go_to_skills)
                else -> stringResource(R.string.extension_selector_go_to_extensions)
            }
            val emptyAction: (() -> Unit)? = when (tab) {
                ExtensionTab.QUICK_MESSAGES -> onNavigateToQuickMessages
                ExtensionTab.MODE_INJECTIONS, ExtensionTab.LOREBOOKS -> onNavigateToPrompts
                ExtensionTab.SKILLS -> onNavigateToSkills
                ExtensionTab.TOOLS -> null
            }

            Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                state = listStates[page],
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = topPadding,
                    bottom = if (tab == ExtensionTab.SKILLS && skillSelectMode) 200.dp else 16.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                if (searching) {
                    extensionSearchResultItems(
                        matches = searchMatches,
                        quickMessageSelected = assistant.quickMessageIds,
                        onQuickMessageToggle = { id, checked ->
                            val newIds = if (checked) assistant.quickMessageIds + id else assistant.quickMessageIds - id
                            onUpdate(assistant.copy(quickMessageIds = newIds))
                        },
                        modeInjectionSelected = assistant.modeInjectionIds,
                        onModeInjectionToggle = { id, checked ->
                            val newIds = if (checked) assistant.modeInjectionIds + id else assistant.modeInjectionIds - id
                            onUpdate(assistant.copy(modeInjectionIds = newIds))
                        },
                        lorebookSelected = assistant.lorebookIds,
                        onLorebookToggle = { id, checked ->
                            val newIds = if (checked) assistant.lorebookIds + id else assistant.lorebookIds - id
                            onUpdate(assistant.copy(lorebookIds = newIds))
                        },
                        skillExposureOf = { name -> assistant.effectiveSkillExposure(name, settings.skillCategories) },
                        onSkillToggle = { name, enabled ->
                            onUpdate(
                                assistant.withSkillExposure(
                                    name,
                                    if (enabled) SkillExposure.EXPOSED else SkillExposure.DISABLED,
                                )
                            )
                        },
                        colors = itemColors,
                    )
                } else {
                    when (tab) {
                        ExtensionTab.QUICK_MESSAGES -> {
                            if (settings.quickMessages.isEmpty()) {
                                extensionEmptyItem(
                                    message = emptyMessage,
                                    buttonText = emptyButtonText,
                                    onAction = emptyAction,
                                    icon = tab.icon,
                                )
                            } else {
                                quickMessageExtensionItems(
                                    quickMessages = settings.quickMessages,
                                    selectedIds = assistant.quickMessageIds,
                                    onToggle = { id, checked ->
                                        val newIds = if (checked) assistant.quickMessageIds + id
                                        else assistant.quickMessageIds - id
                                        onUpdate(assistant.copy(quickMessageIds = newIds))
                                    },
                                    onManage = onNavigateToQuickMessages,
                                    colors = itemColors,
                                )
                            }
                        }

                        ExtensionTab.MODE_INJECTIONS -> {
                            if (settings.modeInjections.isEmpty()) {
                                extensionEmptyItem(
                                    message = emptyMessage,
                                    buttonText = emptyButtonText,
                                    onAction = emptyAction,
                                    icon = tab.icon,
                                )
                            } else {
                                modeInjectionExtensionItems(
                                    modeInjections = settings.modeInjections,
                                    selectedIds = assistant.modeInjectionIds,
                                    onToggle = { id, checked ->
                                        val newIds = if (checked) assistant.modeInjectionIds + id
                                        else assistant.modeInjectionIds - id
                                        onUpdate(assistant.copy(modeInjectionIds = newIds))
                                    },
                                    onManage = onNavigateToPrompts,
                                    colors = itemColors,
                                )
                            }
                        }

                        ExtensionTab.LOREBOOKS -> {
                            if (settings.lorebooks.isEmpty()) {
                                extensionEmptyItem(
                                    message = emptyMessage,
                                    buttonText = emptyButtonText,
                                    onAction = emptyAction,
                                    icon = tab.icon,
                                )
                            } else {
                                lorebookExtensionItems(
                                    lorebooks = settings.lorebooks,
                                    selectedIds = assistant.lorebookIds,
                                    onToggle = { id, checked ->
                                        val newIds = if (checked) assistant.lorebookIds + id
                                        else assistant.lorebookIds - id
                                        onUpdate(assistant.copy(lorebookIds = newIds))
                                    },
                                    onManage = onNavigateToPrompts,
                                    colors = itemColors,
                                )
                            }
                        }

                        ExtensionTab.SKILLS -> {
                            if (skills.isEmpty()) {
                                extensionEmptyItem(
                                    message = emptyMessage,
                                    buttonText = emptyButtonText,
                                    onAction = emptyAction,
                                    icon = tab.icon,
                                )
                            } else {
                                skillExtensionItems(
                                    skills = skills,
                                    skillExposureOf = { name -> assistant.skillExposure(name) },
                                    skillCategories = settings.skillCategories,
                                    categoryEnabledOf = { id -> assistant.isSkillCategoryEnabled(id) },
                                    expandedCategories = expandedSkillCategories,
                                    onToggleCategory = { name ->
                                        expandedSkillCategories = if (name in expandedSkillCategories) {
                                            expandedSkillCategories - name
                                        } else {
                                            expandedSkillCategories + name
                                        }
                                    },
                                    onCategoryEnabledChange = { id, enabled ->
                                        onUpdate(assistant.withSkillCategoryEnabled(id, enabled))
                                    },
                                    onExposureChange = { name, exposure ->
                                        onUpdate(assistant.withSkillExposure(name, exposure))
                                    },
                                    selectionMode = skillSelectMode,
                                    selectedSkillNames = selectedSkills,
                                    onSkillLongPress = { name ->
                                        if (!skillSelectMode) {
                                            expandedBeforeSelect = expandedSkillCategories
                                            skillSelectMode = true
                                            selectedSkills = setOf(name)
                                            // 进入多选自动展开全部分类，方便跨类累加
                                            expandedSkillCategories = groupSkillsByCategory(skills, settings.skillCategories)
                                                .map { it.name }.toSet()
                                        } else {
                                            selectedSkills = selectedSkills + name
                                        }
                                    },
                                    onToggleSkillSelected = { name ->
                                        selectedSkills = if (name in selectedSkills) selectedSkills - name else selectedSkills + name
                                        if (selectedSkills.isEmpty()) exitSkillSelection()
                                    },
                                    onToggleSkillGroupSelected = { names ->
                                        selectedSkills = if (names.isNotEmpty() && names.all { it in selectedSkills }) {
                                            selectedSkills - names
                                        } else {
                                            selectedSkills + names
                                        }
                                        if (selectedSkills.isEmpty()) exitSkillSelection()
                                    },
                                    onManage = onNavigateToSkills,
                                    colors = itemColors,
                                )
                            }
                        }

                        ExtensionTab.TOOLS -> {
                            localToolsItems(
                                assistant = assistant,
                                onUpdate = onUpdate,
                                diffusionPresets = diffusionPresets,
                                selectedDiffusionPresetIds = selectedDiffusionPresetIds,
                                onOpenDiffusionPresetPicker = { showPresetPicker = true },
                                subagentExposure = subagentExposure,
                                onSetSubagentExposure = onSetSubagentExposure,
                                onOpenSubagentSessions = onOpenSubagentSessions,
                                onOpenSubagentSettings = onOpenSubagentSettings,
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = tab == ExtensionTab.SKILLS && skillSelectMode && selectedSkills.isNotEmpty(),
                enter = slideInVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) { it } +
                    fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
                exit = slideOutVertically(MaterialTheme.motionScheme.fastSpatialSpec()) { it } +
                    fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                ExposureSelectionBar(
                    count = selectedSkills.size,
                    unitLabel = "技能",
                    onStepDown = { onUpdate(assistant.stepSelectedSkillExposures(selectedSkills, up = false)) },
                    onStepUp = { onUpdate(assistant.stepSelectedSkillExposures(selectedSkills, up = true)) },
                    onSetAll = { exposure -> onUpdate(assistant.setSelectedSkillExposures(selectedSkills, exposure)) },
                    onExit = { exitSkillSelection() },
                )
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

        // 唯一的一份 header：不随 pager 翻页移动，跟着当前页列表上滑收起。
        // 实底色盖住从下面滑过的列表内容，收起时字不会从搜索栏和标签后面透出来。
        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .offset { IntOffset(0, -collapsePx) }
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .onSizeChanged { headerHeightPx = it.height }
                .padding(bottom = 12.dp),
        ) {
            ExtensionSearchBar(
                query = query,
                onQueryChange = { query = it },
            )
            AnimatedVisibility(
                visible = !searching,
                enter = fadeIn(tween(180, easing = HeaderEaseOut)) +
                    expandVertically(tween(180, easing = HeaderEaseOut)),
                exit = fadeOut(tween(120, easing = HeaderEaseOut)) +
                    shrinkVertically(tween(150, easing = HeaderEaseOut)),
            ) {
                Box(modifier = Modifier.padding(top = 12.dp)) {
                    PagerTabs(
                        pagerState = pagerState,
                        tabs = ExtensionTab.entries,
                    )
                }
            }
        }
    }
}

/** 进出搜索态时标签行收放的曲线：快起慢停，和系统动效一致。 */
private val HeaderEaseOut = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)
