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
import me.rerere.rikkahub.data.ai.tools.diffusion.CatalogContent
import me.rerere.rikkahub.data.ai.tools.diffusion.CatalogPlacement
import me.rerere.rikkahub.data.ai.tools.diffusion.CatalogScope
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
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Slider
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import kotlin.math.roundToInt
import me.rerere.rikkahub.data.ai.tools.DiffusionEntry
import me.rerere.rikkahub.data.ai.tools.diffusion.buildCatalogBlock
import me.rerere.rikkahub.data.ai.tools.diffusion.buildCatalogEnum
import me.rerere.rikkahub.data.ai.tools.diffusion.estimateCatalogTokens
import androidx.compose.ui.Alignment
import me.rerere.rikkahub.data.ai.tools.ToolCatalogEntry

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

                    // ── 目录注入：三个维度各自独立 ──────────────────────
                    item(key = "catalog-content-hint") {
                        SectionHint(
                            title = "目录内容",
                            text = "未挂载的工具要不要写进 diffusion_mode 的描述里，让模型一开始就知道有什么。" +
                                "写进去省掉一次「先查目录」的往返，代价是每轮都付这段 token。",
                            topPadding = 20.dp,
                        )
                    }

                    item(key = "catalog-content-picker") {
                        OptionPickerCard(
                            options = CatalogContent.entries.map { value ->
                                PickerOption(value, value.label(), value.detail())
                            },
                            selected = settings.diffusionCatalogContent,
                            onSelect = pageState::setCatalogContent,
                        )
                    }

                    // 只有选了注入，后面两个维度才有意义
                    if (settings.diffusionCatalogContent != CatalogContent.OFF) {
                        item(key = "catalog-placement-hint") {
                            SectionHint(
                                title = "写入位置",
                                text = "描述是散文，模型读起来自然；schema enum 是结构化的，" +
                                    "模型传错会被挡下，而且只放名字，改摘要不影响它。",
                                topPadding = 16.dp,
                            )
                        }

                        item(key = "catalog-placement-picker") {
                            OptionPickerCard(
                                options = CatalogPlacement.entries.map { value ->
                                    PickerOption(value, value.label(), value.detail())
                                },
                                selected = settings.diffusionCatalogPlacement,
                                onSelect = pageState::setCatalogPlacement,
                            )
                        }

                        item(key = "catalog-scope-hint") {
                            SectionHint(
                                title = "覆盖范围",
                                text = "全部条目最省事但最费 token；每类前 N 条是折中；" +
                                    "只写分类不写名字不会产生锚点，但模型仍得再查一次。",
                                topPadding = 16.dp,
                            )
                        }

                        item(key = "catalog-scope-picker") {
                            OptionPickerCard(
                                options = CatalogScope.entries.map { value ->
                                    PickerOption(value, value.label(), value.detail())
                                },
                                selected = settings.diffusionCatalogScope,
                                onSelect = pageState::setCatalogScope,
                            )
                        }

                        if (settings.diffusionCatalogScope == CatalogScope.TOP_N) {
                            item(key = "catalog-topn") {
                                TopNSlider(
                                    value = settings.diffusionCatalogTopN,
                                    onChange = pageState::setCatalogTopN,
                                )
                            }
                        }

                        item(key = "catalog-preview") {
                            CatalogInjectionPreview(
                                entries = entries,
                                content = settings.diffusionCatalogContent,
                                placement = settings.diffusionCatalogPlacement,
                                scope = settings.diffusionCatalogScope,
                                topN = settings.diffusionCatalogTopN,
                            )
                        }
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

// ── 目录注入相关的小组件 ─────────────────────────────────────

/** 一段小标题 + 说明，用于把三个维度分开。 */
@Composable
private fun SectionHint(title: String, text: String, topPadding: Dp = 16.dp) {
    Column(modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = topPadding, bottom = 8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 每类取几条。用滑杆而不是输入框：范围小、只需要粗调。 */
@Composable
private fun TopNSlider(value: Int, onChange: (Int) -> Unit) {
    Column(modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "每个分类取",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "$value 条",
                style = MaterialTheme.typography.labelLarge,
            )
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.roundToInt()) },
            valueRange = 1f..20f,
            steps = 18,
        )
    }
}

private fun CatalogContent.label(): String = when (this) {
    CatalogContent.OFF -> "不注入"
    CatalogContent.NAME_HINT -> "名字 + 简短提示"
    CatalogContent.NAME_ONLY -> "只有名字"
}

private fun CatalogContent.detail(): String = when (this) {
    CatalogContent.OFF ->
        "模型只能主动调用才知道有什么。最省 token，但容易绕路"
    CatalogContent.NAME_HINT ->
        "信息最全，但摘要进了前缀——改摘要会让当前会话的缓存失效"
    CatalogContent.NAME_ONLY ->
        "体积小，改摘要也不影响前缀。想知道细节再让它 search"
}

private fun CatalogPlacement.label(): String = when (this) {
    CatalogPlacement.DESCRIPTION -> "描述（description）"
    CatalogPlacement.SCHEMA_ENUM -> "schema 参数 enum"
    CatalogPlacement.BOTH -> "两处都写"
}

private fun CatalogPlacement.detail(): String = when (this) {
    CatalogPlacement.DESCRIPTION ->
        "写成一段话。模型读着顺，但不会被约束"
    CatalogPlacement.SCHEMA_ENUM ->
        "把名字放进 entries 参数的 enum。传错会被挡下，且只放名字"
    CatalogPlacement.BOTH ->
        "重复付费，只在调试时用"
}

private fun CatalogScope.label(): String = when (this) {
    CatalogScope.ALL -> "全部条目"
    CatalogScope.TOP_N -> "每类前 N 条"
    CatalogScope.CATEGORIES -> "只写分类和数量"
}

private fun CatalogScope.detail(): String = when (this) {
    CatalogScope.ALL ->
        "一次说清，但条目多时体积大"
    CatalogScope.TOP_N ->
        "只列每类最常见的几个，体积和覆盖折中"
    CatalogScope.CATEGORIES ->
        "不给名字就不产生锚点，但模型还得再查一次"
}

/** 把当前配置下模型实际会看到的内容显示出来，附体积估算。 */
@Composable
private fun CatalogInjectionPreview(
    entries: List<ToolCatalogEntry>,
    content: CatalogContent,
    placement: CatalogPlacement,
    scope: CatalogScope,
    topN: Int,
) {
    // 预览按条目 id 造一个和运行时一致的形状
    val injected = remember(entries, content, placement, scope, topN) {
        entries.map { entry ->
            DiffusionEntry(
                name = entry.title,
                id = entry.id,
                description = entry.description,
                summary = entry.summary,
                kind = entry.group.name.lowercase(),
                server = entry.subgroup,
            )
        }
    }
    val categoryOf: (DiffusionEntry) -> String = { e ->
        e.server?.takeIf { it.isNotBlank() } ?: e.kind
    }

    val block = remember(injected, content, placement, scope, topN) {
        if (placement == CatalogPlacement.SCHEMA_ENUM) "" else
            buildCatalogBlock(injected, content, scope, topN, categoryOf)
    }
    val enumNames = remember(injected, placement, scope, topN) {
        if (placement == CatalogPlacement.DESCRIPTION) emptyList()
        else buildCatalogEnum(injected, scope, topN, categoryOf)
    }

    if (block.isBlank() && enumNames.isEmpty()) return

    val chars = block.length + enumNames.sumOf { it.length + 3 }
    val tokens = estimateCatalogTokens(chars)

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                text = "模型实际看到的内容",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (block.isNotBlank()) {
                Text(
                    text = block,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 6.dp),
                    maxLines = 14,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (enumNames.isNotEmpty()) {
                Text(
                    text = "schema enum：${enumNames.size} 个名字",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Text(
                    text = enumNames.take(12).joinToString(", ") +
                        if (enumNames.size > 12) " …" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = "$chars 字符 · 约 $tokens tokens（每轮）",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}
