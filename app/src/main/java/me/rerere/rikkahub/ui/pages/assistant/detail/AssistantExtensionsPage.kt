package me.rerere.rikkahub.ui.pages.assistant.detail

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
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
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
import me.rerere.rikkahub.ui.components.ai.ExtensionSearchBar
import me.rerere.rikkahub.ui.components.ai.ExtensionSearchMatches
import me.rerere.rikkahub.ui.components.ai.extensionEmptyItem
import me.rerere.rikkahub.ui.components.ai.extensionSearchMatches
import me.rerere.rikkahub.ui.components.ai.extensionSearchResultItems
import me.rerere.rikkahub.ui.components.ai.lorebookExtensionItems
import me.rerere.rikkahub.ui.components.ai.modeInjectionExtensionItems
import me.rerere.rikkahub.ui.components.ai.quickMessageExtensionItems
import me.rerere.rikkahub.ui.components.ai.skillExtensionItems
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.ExtensionTab
import me.rerere.rikkahub.ui.components.ui.PagerTabs
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.theme.CustomColors
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf
import kotlin.math.floor

@Composable
fun AssistantExtensionsPage(id: String) {
    val vm: AssistantDetailVM = koinViewModel(parameters = { parametersOf(id) })
    val assistant by vm.assistant.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val skills by vm.skills.collectAsStateWithLifecycle()
    val navController = LocalNavController.current
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val pagerState = rememberPagerState { ExtensionTab.entries.size }
    // 页面背景比 sheet 深，列表项用更亮的容器色才分得开
    val listColors = ListItemDefaults.segmentedColors(
        containerColor = MaterialTheme.colorScheme.surfaceBright,
    )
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

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.assistant_extensions_page_title)) },
                navigationIcon = { BackButton() },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors,
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .clipToBounds(),
        ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = !searching,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                // stringResource 不能进 LazyColumn 的 content lambda，空状态文案先在这里取好
                val emptyMessage = when (page) {
                    0 -> stringResource(R.string.assistant_extensions_page_empty_quick_messages)
                    1 -> stringResource(R.string.assistant_extensions_page_empty_mode_injections)
                    2 -> stringResource(R.string.assistant_extensions_page_empty_lorebooks)
                    3 -> stringResource(R.string.assistant_extensions_page_empty_skills)
                    else -> ""
                }
                val emptyButtonText = when (page) {
                    0, 3 -> stringResource(R.string.assistant_extensions_page_goto_extensions)
                    else -> stringResource(R.string.assistant_extensions_page_goto_prompts)
                }
                val emptyAction: (() -> Unit)? = when (page) {
                    0 -> ({ navController.navigate(Screen.QuickMessages) })
                    1, 2 -> ({ navController.navigate(Screen.Prompts) })
                    3 -> ({ navController.navigate(Screen.Skills) })
                    else -> null
                }

                Box(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listStates[page],
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = topPadding,
                        bottom = if (skillSelectMode) 200.dp else 8.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                ) {
                    if (searching) {
                        extensionSearchResultItems(
                            matches = searchMatches,
                            quickMessageSelected = assistant.quickMessageIds,
                            onQuickMessageToggle = { quickMessageId, checked ->
                                val newIds = if (checked) assistant.quickMessageIds + quickMessageId
                                else assistant.quickMessageIds - quickMessageId
                                vm.update(assistant.copy(quickMessageIds = newIds))
                            },
                            modeInjectionSelected = assistant.modeInjectionIds,
                            onModeInjectionToggle = { injId, checked ->
                                val newIds = if (checked) assistant.modeInjectionIds + injId
                                else assistant.modeInjectionIds - injId
                                vm.update(assistant.copy(modeInjectionIds = newIds))
                            },
                            lorebookSelected = assistant.lorebookIds,
                            onLorebookToggle = { lorebookId, checked ->
                                val newIds = if (checked) assistant.lorebookIds + lorebookId
                                else assistant.lorebookIds - lorebookId
                                vm.update(assistant.copy(lorebookIds = newIds))
                            },
                            skillExposureOf = { name -> assistant.effectiveSkillExposure(name, settings.skillCategories) },
                            onSkillToggle = { name, enabled ->
                                vm.update(
                                    assistant.withSkillExposure(
                                        name,
                                        if (enabled) SkillExposure.EXPOSED else SkillExposure.DISABLED,
                                    )
                                )
                            },
                            colors = listColors,
                        )
                    } else {
                        when (page) {
                            0 -> if (settings.quickMessages.isEmpty()) {
                                extensionEmptyItem(
                                    message = emptyMessage,
                                    buttonText = emptyButtonText,
                                    onAction = emptyAction,
                                    icon = ExtensionTab.QUICK_MESSAGES.icon,
                                )
                            } else {
                                quickMessageExtensionItems(
                                    quickMessages = settings.quickMessages,
                                    selectedIds = assistant.quickMessageIds,
                                    onToggle = { quickMessageId, checked ->
                                        val newIds = if (checked) assistant.quickMessageIds + quickMessageId
                                        else assistant.quickMessageIds - quickMessageId
                                        vm.update(assistant.copy(quickMessageIds = newIds))
                                    },
                                    onManage = { navController.navigate(Screen.QuickMessages) },
                                    colors = listColors,
                                )
                            }

                            1 -> if (settings.modeInjections.isEmpty()) {
                                extensionEmptyItem(
                                    message = emptyMessage,
                                    buttonText = emptyButtonText,
                                    onAction = emptyAction,
                                    icon = ExtensionTab.MODE_INJECTIONS.icon,
                                )
                            } else {
                                modeInjectionExtensionItems(
                                    modeInjections = settings.modeInjections,
                                    selectedIds = assistant.modeInjectionIds,
                                    onToggle = { injId, checked ->
                                        val newIds = if (checked) assistant.modeInjectionIds + injId
                                        else assistant.modeInjectionIds - injId
                                        vm.update(assistant.copy(modeInjectionIds = newIds))
                                    },
                                    onManage = { navController.navigate(Screen.Prompts) },
                                    colors = listColors,
                                )
                            }

                            2 -> if (settings.lorebooks.isEmpty()) {
                                extensionEmptyItem(
                                    message = emptyMessage,
                                    buttonText = emptyButtonText,
                                    onAction = emptyAction,
                                    icon = ExtensionTab.LOREBOOKS.icon,
                                )
                            } else {
                                lorebookExtensionItems(
                                    lorebooks = settings.lorebooks,
                                    selectedIds = assistant.lorebookIds,
                                    onToggle = { lorebookId, checked ->
                                        val newIds = if (checked) assistant.lorebookIds + lorebookId
                                        else assistant.lorebookIds - lorebookId
                                        vm.update(assistant.copy(lorebookIds = newIds))
                                    },
                                    onManage = { navController.navigate(Screen.Prompts) },
                                    colors = listColors,
                                )
                            }

                            3 -> if (skills.isEmpty()) {
                                extensionEmptyItem(
                                    message = emptyMessage,
                                    buttonText = emptyButtonText,
                                    onAction = emptyAction,
                                    icon = ExtensionTab.SKILLS.icon,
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
                                        vm.update(assistant.withSkillCategoryEnabled(id, enabled))
                                    },
                                    onExposureChange = { name, exposure ->
                                        vm.update(assistant.withSkillExposure(name, exposure))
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
                                    onManage = { navController.navigate(Screen.Skills) },
                                    colors = listColors,
                                )
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = skillSelectMode && selectedSkills.isNotEmpty(),
                enter = slideInVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) { it } +
                    fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
                exit = slideOutVertically(MaterialTheme.motionScheme.fastSpatialSpec()) { it } +
                    fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                ExposureSelectionBar(
                    count = selectedSkills.size,
                    unitLabel = "技能",
                    onStepDown = { vm.update(assistant.stepSelectedSkillExposures(selectedSkills, up = false)) },
                    onStepUp = { vm.update(assistant.stepSelectedSkillExposures(selectedSkills, up = true)) },
                    onSetAll = { exposure -> vm.update(assistant.setSelectedSkillExposures(selectedSkills, exposure)) },
                    onExit = { exitSkillSelection() },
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
                    .background(CustomColors.topBarColors.containerColor)
                    .onSizeChanged { headerHeightPx = it.height }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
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
}

/** 进出搜索态时标签行收放的曲线：快起慢停，和系统动效一致。 */
private val HeaderEaseOut = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)
