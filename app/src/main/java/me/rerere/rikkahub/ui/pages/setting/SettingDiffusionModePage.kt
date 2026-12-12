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
import me.rerere.rikkahub.ui.components.ui.SegmentedValueRow
import me.rerere.rikkahub.ui.components.ui.MenuCaption
import me.rerere.rikkahub.ui.components.ui.MenuOptionItem
import me.rerere.rikkahub.ui.components.ui.MenuDivider
import me.rerere.rikkahub.ui.components.ui.MenuLinkItem
import me.rerere.hugeicons.stroke.Book01
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton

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
    var showGuidePreview by remember { mutableStateOf(false) }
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
            // 8dp：M3 卡片之间要有呼吸，2dp 时相邻卡片的圆角会互相抵掉
            verticalArrangement = Arrangement.spacedBy(8.dp),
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

                    // ── 引导强度 ──────────────────────────────────
                    item(key = "guide") {
                        SegmentedValueRow(
                            title = "引导强度",
                            supporting = "写进工具描述的引导说多少",
                            value = settings.diffusionGuideStyle.label(),
                        ) { dismiss ->
                            MenuCaption("引导强度")
                            DiffusionGuideStyle.entries.forEach { value ->
                                MenuOptionItem(
                                    label = value.label(),
                                    supporting = value.detail(),
                                    selected = settings.diffusionGuideStyle == value,
                                    onClick = {
                                        pageState.setGuideStyle(value)
                                        dismiss()
                                    },
                                )
                            }
                            MenuDivider()
                            MenuLinkItem(
                                label = "查看当前引导原文",
                                icon = HugeIcons.Book01,
                                onClick = { dismiss(); showGuidePreview = true },
                            )
                        }
                    }

                    // ── 目录注入 ──────────────────────────────────
                    item(key = "catalog-content") {
                        SegmentedValueRow(
                            title = "目录内容",
                            supporting = "未挂载的工具要不要写进请求",
                            value = settings.diffusionCatalogContent.label(),
                        ) { dismiss ->
                            MenuCaption("目录内容")
                            CatalogContent.entries.forEach { value ->
                                MenuOptionItem(
                                    label = value.label(),
                                    supporting = value.detail(),
                                    selected = settings.diffusionCatalogContent == value,
                                    onClick = {
                                        pageState.setCatalogContent(value)
                                        dismiss()
                                    },
                                )
                            }
                        }
                    }

                    if (settings.diffusionCatalogContent != CatalogContent.OFF) {
                        item(key = "catalog-placement") {
                            SegmentedValueRow(
                                title = "写入位置",
                                supporting = "工具描述 / schema / 系统提示词",
                                value = settings.diffusionCatalogPlacement.label(),
                            ) { dismiss ->
                                MenuCaption("写入位置")
                                CatalogPlacement.entries.forEach { value ->
                                    MenuOptionItem(
                                        label = value.label(),
                                        supporting = value.detail(),
                                        selected = settings.diffusionCatalogPlacement == value,
                                        onClick = {
                                            pageState.setCatalogPlacement(value)
                                            dismiss()
                                        },
                                    )
                                }
                            }
                        }

                        item(key = "catalog-scope") {
                            SegmentedValueRow(
                                title = "覆盖范围",
                                supporting = "注入多少条目",
                                value = settings.diffusionCatalogScope.label(),
                            ) { dismiss ->
                                MenuCaption("覆盖范围")
                                CatalogScope.entries.forEach { value ->
                                    MenuOptionItem(
                                        label = value.label(),
                                        supporting = value.detail(),
                                        selected = settings.diffusionCatalogScope == value,
                                        onClick = {
                                            pageState.setCatalogScope(value)
                                            dismiss()
                                        },
                                    )
                                }
                            }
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

                    // ── 检索回退 ──────────────────────────────────
                    item(key = "fallback") {
                        SegmentedValueRow(
                            title = "检索回退",
                            supporting = "查不到时给什么",
                            value = settings.diffusionSearchFallback.label(),
                        ) { dismiss ->
                            MenuCaption("检索回退")
                            DiffusionSearchFallback.entries.forEach { value ->
                                MenuOptionItem(
                                    label = value.label(),
                                    supporting = value.detail(),
                                    selected = settings.diffusionSearchFallback == value,
                                    onClick = {
                                        pageState.setSearchFallback(value)
                                        dismiss()
                                    },
                                )
                            }
                        }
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
    if (showGuidePreview) {
        AlertDialog(
            onDismissRequest = { showGuidePreview = false },
            title = { Text("当前引导原文") },
            text = {
                Text(
                    text = diffusionGuideText(
                        settings.diffusionGuideStyle,
                        entries.mapTo(LinkedHashSet()) { entry ->
                            when (entry.group) {
                                ToolCatalogGroup.MCP -> entry.subgroup ?: "mcp"
                                ToolCatalogGroup.LOCAL -> "local"
                                ToolCatalogGroup.SKILL -> "skill"
                            }
                        }.size,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = {
                TextButton(onClick = { showGuidePreview = false }) { Text("关闭") }
            },
        )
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
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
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
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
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
