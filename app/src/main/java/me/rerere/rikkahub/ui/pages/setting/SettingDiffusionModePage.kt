package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.ai.tools.ToolCatalogGroup
import me.rerere.rikkahub.data.ai.tools.buildToolCatalog
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionGuideStyle
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionSearchFallback
import me.rerere.rikkahub.data.ai.tools.diffusion.diffusionGuideText
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.skills.SkillManager
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.tools.catalogSummaryItems
import me.rerere.rikkahub.ui.components.tools.rememberCatalogSummaryState
import me.rerere.rikkahub.ui.components.tools.toolCatalogItems
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.components.ui.OptionPickerCard
import me.rerere.rikkahub.ui.components.ui.PickerOption
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.theme.CustomColors
import org.koin.compose.koinInject

private enum class DiffusionTab(val title: String) {
    TOOLS("工具"),
    CATALOG("目录"),
}

/**
 * 扩散模式页。
 *
 * 两个 Tab 对应两件事：
 *
 * - **工具**：哪些工具直接给模型（暴露）、只在目录里可查（隐藏）、完全不可用（禁用）。
 *   这里是「选择」。
 * - **目录**：给每个工具写一行摘要。模型检索时看到的就是这一行。这里是「措辞」。
 *
 * catalog 不是「设置项集合」——它是工具的轻量摘要层。所以这一页只放摘要编辑，
 * 检索回退档位和生命周期预设放到工具 Tab 底部，它们是工具行为的一部分。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingDiffusionModePage() {
    val settingsStore: SettingsStore = koinInject()
    val skillManager: SkillManager = koinInject()
    val settings by settingsStore.settingsFlow.collectAsStateWithLifecycle()
    val navController = LocalNavController.current
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    var tab by remember { mutableStateOf(DiffusionTab.TOOLS) }
    var entrancePlayed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entrancePlayed = true }

    val pageState = rememberDiffusionModeState()
    val catalogState = rememberToolCatalogState()

    val assistant = settings.assistants.firstOrNull()
    val skills = remember { skillManager.listSkills() }
    val entries = remember(settings, skills) {
        if (assistant == null) emptyList()
        else buildToolCatalog(settings, assistant, skills)
    }
    val summaryState = rememberCatalogSummaryState(entries)
    val presets = settings.diffusionLifecyclePresets

    Scaffold(
        topBar = {
            Column {
                LargeFlexibleTopAppBar(
                    title = { Text("扩散模式") },
                    navigationIcon = { BackButton() },
                    scrollBehavior = scrollBehavior,
                    colors = CustomColors.topBarColors,
                )
                // 放 topBar 里而不是列表第一项：列表一滚它就没了，切 Tab 要滑回顶部
                PrimaryTabRow(
                    selectedTabIndex = tab.ordinal,
                    containerColor = CustomColors.topBarColors.containerColor,
                ) {
                    DiffusionTab.entries.forEach { value ->
                        Tab(
                            selected = tab == value,
                            onClick = { tab = value },
                            text = { Text(value.title) },
                        )
                    }
                }
            }
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            when (tab) {
                DiffusionTab.TOOLS -> {
                    toolCatalogItems(
                        entries = entries,
                        query = catalogState.query,
                        expandedServers = catalogState.expandedServers,
                        expandedEntries = catalogState.expandedEntries,
                        onQueryChange = { catalogState.query = it },
                        onToggleServer = catalogState::toggleServer,
                        onToggleEntry = catalogState::toggleEntry,
                        exposureOf = { it.exposure },
                        onSetExposure = pageState::setToolExposure,
                        footer = null,
                    )

                    item(key = "guide-hint") {
                        Text(
                            text = "目录工具的描述里写多少引导。这段文字放在工具定义里，" +
                                "不放进系统提示词——后者参与人格锚定，不该塞功能说明。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 16.dp, bottom = 8.dp),
                        )
                    }

                    item(key = "guide-picker") {
                        OptionPickerCard(
                            options = DiffusionGuideStyle.entries.map { value ->
                                PickerOption(value, value.label(), value.detail())
                            },
                            selected = settings.diffusionGuideStyle,
                            onSelect = pageState::setGuideStyle,
                        )
                    }

                    item(key = "guide-preview") {
                        GuidePreviewCard(
                            style = settings.diffusionGuideStyle,
                            categories = entries
                                .mapTo(LinkedHashSet()) { entry ->
                                    when (entry.group) {
                                        ToolCatalogGroup.MCP -> entry.subgroup ?: "mcp"
                                        ToolCatalogGroup.LOCAL -> "local"
                                        ToolCatalogGroup.SKILL -> "skill"
                                    }
                                }
                                .size,
                        )
                    }

                    // 检索行为：查不到之后给什么。属于「工具」，不属于「目录」。
                    item(key = "fallback-hint") {
                        Text(
                            text = "检索查不到时的回退方式。三档只影响「查不到」之后给什么，查得到的时候行为一致。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 16.dp, bottom = 8.dp),
                        )
                    }

                    item(key = "fallback-picker") {
                        OptionPickerCard(
                            options = DiffusionSearchFallback.entries.map { value ->
                                PickerOption(value, value.label(), value.detail())
                            },
                            selected = settings.diffusionSearchFallback,
                            onSelect = pageState::setSearchFallback,
                        )
                    }

                    item(key = "preset-entry") {
                        CardGroup(modifier = Modifier.padding(top = 16.dp, bottom = 24.dp)) {
                            item(
                                onClick = {
                                    navController.navigate(Screen.DiffusionPresetEditor("new"))
                                },
                                leadingContent = {
                                    CardGroupIcon(
                                        icon = HugeIcons.Add01,
                                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                    )
                                },
                                headlineContent = {
                                    Text(if (presets.isEmpty()) "新建生命周期预设" else "新建生命周期预设")
                                },
                                supportingContent = {
                                    Text(
                                        if (presets.isEmpty()) {
                                            "还没有预设。预设决定挂载的工具什么时候被收回"
                                        } else {
                                            "已有 ${presets.size} 个预设；预设决定挂载的工具什么时候被收回"
                                        }
                                    )
                                },
                            )
                        }
                    }
                }

                DiffusionTab.CATALOG -> {
                    catalogSummaryItems(
                        entries = entries,
                        state = summaryState,
                        onCommit = { entry, text ->
                            pageState.setCatalogSummary(entry.id, text)
                            summaryState.commit(entry.id)
                        },
                        footer = "写了摘要的条目，检索时用你写的那一行；没写的回退到工具描述的前 60 字。" +
                            "摘要也会参与检索，所以里面出现的词都搜得到。",
                    )
                }
            }
        }
    }
}

private fun DiffusionSearchFallback.label(): String = when (this) {
    DiffusionSearchFallback.STRICT -> "严格"
    DiffusionSearchFallback.GUIDED -> "引导（默认）"
    DiffusionSearchFallback.FALLBACK -> "兜底"
}

private fun DiffusionSearchFallback.detail(): String = when (this) {
    DiffusionSearchFallback.STRICT ->
        "查不到就说查不到，一个近似结果都不给。最不容易让模型基于假前提规划"
    DiffusionSearchFallback.GUIDED ->
        "词全部出现但没落在同一条目时，给出覆盖最多的几条并注明覆盖比例；" +
            "都不合适时退回分类大纲，只给分类名和数量"
    DiffusionSearchFallback.FALLBACK ->
        "在引导档之上再多一层：已经指定了分类、分类内仍然没结果时，出示该分类下几条作为兜底。" +
            "容易让模型反复改写查询直到撞上兜底，建议只在调试时开"
}

private fun DiffusionGuideStyle.label(): String = when (this) {
    DiffusionGuideStyle.MINIMAL -> "极简"
    DiffusionGuideStyle.STANDARD -> "标准（默认）"
    DiffusionGuideStyle.DETAILED -> "详细"
}

private fun DiffusionGuideStyle.detail(): String = when (this) {
    DiffusionGuideStyle.MINIMAL ->
        "只说「有东西没加载」。省 token，但模型经常不知道还能查"
    DiffusionGuideStyle.STANDARD ->
        "说清存在、契约和分类数量。多数情况下用这档"
    DiffusionGuideStyle.DETAILED ->
        "再加「加载之后直接调、别通过目录转一手」。" +
            "模型反复把加载调用当成执行调用时，用这档纠正"
}

/** 把当前档位的引导原文显示出来，省得用户靠猜。 */
@Composable
private fun GuidePreviewCard(style: DiffusionGuideStyle, categories: Int) {
    val text = diffusionGuideText(style, categories)
    if (text.isBlank()) return
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 8.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                text = "模型实际看到的内容",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 4.dp),
            )
            Text(
                text = "${text.length} 字符",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}
