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
import androidx.compose.foundation.lazy.items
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
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Folder01
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.ai.mcp.McpExposure
import me.rerere.rikkahub.data.ai.tools.ToolCatalogGroup
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionEntryRef
import me.rerere.rikkahub.data.ai.tools.buildToolCatalog
import me.rerere.rikkahub.data.ai.tools.diffusion.CatalogPlacement
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionGuideStyle
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionSearchFallback
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionToolCategory
import me.rerere.rikkahub.data.ai.tools.diffusion.diffusionGuideText
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.skills.SkillManager
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.tools.catalogSummaryItems
import me.rerere.rikkahub.ui.components.tools.rememberCatalogSummaryState
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.components.ui.OptionPickerCard
import me.rerere.rikkahub.ui.components.ui.PickerOption
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.theme.CustomColors
import org.koin.compose.koinInject
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.text.style.TextOverflow
import me.rerere.rikkahub.data.ai.tools.DiffusionEntry
import me.rerere.rikkahub.data.ai.tools.diffusion.buildCatalogBlock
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
import androidx.compose.material3.Icon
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
 * - **工具**：扩散目录自身的行为——自定义分类（大分类，每类带一段给模型看的 catalog）、
 *   引导强度、目录注入、检索回退与生命周期预设。
 * - **目录**：给每个工具写一行摘要。模型检索时看到的就是这一行。这里是「措辞」。
 *
 * 工具三态（暴露 / 隐藏 / 禁用）**不在这里**：它们挂在助手上，是「某个助手用哪些工具」
 * 的选择，归助手设置里的 MCP 工具页 / 本地工具页 / 扩展页管。这一页只回答「扩散目录
 * 怎么和模型打交道」。catalog 不是「设置项集合」——它是工具的轻量摘要层，所以目录 Tab
 * 只放摘要编辑，检索回退档位和生命周期预设放到工具 Tab 底部。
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
                    // ── 自定义分类（大分类）──────────────────────────
                    // 工具三态（暴露 / 隐藏 / 禁用）是按助手的设置，去助手设置里改；
                    // 这里改为管理「大分类」：一组条目 + 一段给模型看的 catalog 文字。
                    item(key = "category-hint") {
                        Text(
                            text = "工具三态（暴露 / 隐藏 / 禁用）在助手设置里按助手调整。这里管理" +
                                "自定义分类：一个分类是一组条目加一段写给模型看的 catalog；" +
                                "模型调用 diffusion_mode 的 catalog 会看到它，还能按分类一次性挂载。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                        )
                    }

                    item(key = "categories") {
                        CardGroup {
                            val categories = settings.diffusionToolCategories
                            if (categories.isEmpty()) {
                                item(
                                    headlineContent = { Text("还没有自定义分类") },
                                    supportingContent = {
                                        Text("分类可以横跨 MCP 工具、本地工具和技能")
                                    },
                                )
                            }
                            categories.forEach { category ->
                                item(
                                    onClick = {
                                        navController.navigate(
                                            Screen.DiffusionCategoryEditor(category.id.toString())
                                        )
                                    },
                                    leadingContent = {
                                        CardGroupIcon(
                                            icon = HugeIcons.Folder01,
                                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                        )
                                    },
                                    headlineContent = {
                                        Text(category.name.ifBlank { "未命名分类" })
                                    },
                                    supportingContent = {
                                        Text(
                                            text = categorySummaryLine(category),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    trailingContent = {
                                        Icon(HugeIcons.ArrowRight01, contentDescription = "编辑分类")
                                    },
                                )
                            }
                            item(
                                onClick = { navController.navigate(Screen.DiffusionCategoryEditor("new")) },
                                leadingContent = {
                                    CardGroupIcon(
                                        icon = HugeIcons.Add01,
                                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                    )
                                },
                                headlineContent = { Text("新建分类") },
                            )
                        }
                    }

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
                    item(key = "catalog-placement") {
                        SegmentedValueRow(
                            title = "注入位置",
                            supporting = "只列写了摘要的条目；选写进哪里",
                            value = settings.diffusionCatalogPlacement.label(),
                        ) { dismiss ->
                            MenuCaption("注入位置")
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

                    item(key = "catalog-preview") {
                        CatalogInjectionPreview(
                            entries = entries,
                            categories = settings.diffusionToolCategories,
                            placement = settings.diffusionCatalogPlacement,
                        )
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
                    // 自定义分类的 catalog：和工具摘要同属「措辞」层，写在这里；是否注入、注到哪
                    // （对话开头 / 工具 schema / 系统提示词），由工具 Tab 的「目录内容 / 写入位置」决定
                    val categories = settings.diffusionToolCategories
                    if (categories.isNotEmpty()) {
                        item(key = "category-catalog-hint") {
                            Text(
                                text = "自定义分类的 catalog：是否写进对话开头 / schema / 系统提示词，" +
                                    "由「工具」Tab 的目录注入设置决定。点一行去编辑。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                            )
                        }
                        items(categories, key = { "category-catalog-${it.id}" }) { category ->
                            Surface(
                                onClick = {
                                    navController.navigate(
                                        Screen.DiffusionCategoryEditor(category.id.toString())
                                    )
                                },
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceBright,
                                modifier = Modifier.fillMaxWidth().animateItem(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = category.name.ifBlank { "未命名分类" },
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = category.catalog.trim().ifBlank { "还没写 catalog" },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Icon(HugeIcons.ArrowRight01, contentDescription = "编辑 catalog")
                                }
                            }
                        }
                    }

                    catalogSummaryItems(
                        entries = entries,
                        state = summaryState,
                        onCommit = { entry, text ->
                            pageState.setCatalogSummary(entry.id, text)
                            summaryState.commit(entry.id)
                        },
                        footer = "写了摘要的条目，检索时用你写的那一行；没写的回退到工具描述的前 60 字。" +
                            "摘要也会参与检索，所以里面出现的词都搜得到。" +
                            "未挂载目录的注入也只列写了摘要的条目——没写的不进请求。",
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

/** 分类列表那一行的副标题：条目数 · 是否停用 · catalog 的第一行。 */
private fun categorySummaryLine(category: DiffusionToolCategory): String = buildString {
    append("${category.entries.size} 个条目")
    if (!category.enabled) append(" · 已停用")
    val catalog = category.catalog.trim()
        .lineSequence()
        .firstOrNull { it.isNotBlank() }
        .orEmpty()
    if (catalog.isNotBlank()) {
        append(" · ")
        append(catalog)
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

private fun CatalogPlacement.label(): String = when (this) {
    CatalogPlacement.CHAT_START -> "会话开头"
    CatalogPlacement.DIFFUSION_MODE -> "扩散模式"
    CatalogPlacement.SYSTEM_PROMPT -> "系统提示词"
}

private fun CatalogPlacement.detail(): String = when (this) {
    CatalogPlacement.CHAT_START ->
        "在第一条用户消息前插一条内部消息，不混进人格提示词"
    CatalogPlacement.DIFFUSION_MODE ->
        "写进 diffusion_mode 工具的描述（工具定义的一部分），模型在工具清单里直接读到"
    CatalogPlacement.SYSTEM_PROMPT ->
        "追加在系统提示词末尾（助手提示词和记忆之后）"
}

/** 预览用：把工具目录条目换算成扩散 ref。本地工具没有稳定映射（运行时的名字是工具函数名），跳过。 */
private fun ToolCatalogEntry.previewRef(): DiffusionEntryRef? = when (group) {
    ToolCatalogGroup.MCP -> {
        val server = serverId
        val tool = toolName
        if (server != null && tool != null) DiffusionEntryRef("mcp", "$server/$tool", title) else null
    }
    ToolCatalogGroup.SKILL -> DiffusionEntryRef("skill", skillName ?: title, "skill:$title")
    ToolCatalogGroup.LOCAL -> null
}

/** 把当前配置下模型实际会看到的内容显示出来，附体积估算。 */
@Composable
private fun CatalogInjectionPreview(
    entries: List<ToolCatalogEntry>,
    categories: List<DiffusionToolCategory>,
    placement: CatalogPlacement,
) {
    // 预览按条目 id 造一个和运行时一致的形状：只有「扩散」状态的条目算未挂载目录；
    // 「开放」的条目按 ref 参与自定义分类的可见性判断（和 ChatToolSession.exposedRefs 一致）
    val hidden = remember(entries) { entries.filter { it.exposure == McpExposure.HIDDEN } }
    val injected = remember(hidden) {
        hidden.map { entry ->
            val kind = entry.group.name.lowercase()
            DiffusionEntry(
                name = entry.title,
                id = entry.id,
                description = entry.description,
                summary = entry.summary,
                kind = kind,
                server = entry.subgroup,
                ref = entry.previewRef() ?: DiffusionEntryRef(kind, entry.title, entry.title),
            )
        }
    }
    val exposedRefs = remember(entries) {
        entries.mapNotNull { entry -> entry.takeIf { it.exposure == McpExposure.EXPOSED }?.previewRef() }
    }
    val categoryOf: (DiffusionEntry) -> String = { e ->
        e.server?.takeIf { it.isNotBlank() } ?: e.kind
    }
    val activeCategories = remember(categories) {
        categories.filter { it.enabled && it.name.isNotBlank() }
    }

    // 三个写入位置共用同一段文本；运行时是 buildDiffusionCatalogBlock(controller)
    val block = remember(injected, activeCategories, exposedRefs) {
        buildCatalogBlock(injected, categoryOf, activeCategories, exposedRefs)
    }
    if (block.isBlank()) {
        // 未挂载条目一个摘要都没写（或没有未挂载条目）：注入块为空，说明一下为什么看不到
        if (hidden.isNotEmpty() && hidden.none { it.summary.isNotBlank() }) {
            Text(
                text = "未挂载条目里还没有写摘要的（目录 Tab），注入内容为空。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
            )
        }
        return
    }
    val tokens = estimateCatalogTokens(block.length)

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
            Text(
                text = when (placement) {
                    CatalogPlacement.CHAT_START -> "会话开头（第一条用户消息之前的一条内部消息）："
                    CatalogPlacement.DIFFUSION_MODE -> "扩散模式工具的描述："
                    CatalogPlacement.SYSTEM_PROMPT -> "系统提示词末尾："
                },
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 6.dp),
            )
            Text(
                text = block,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 4.dp),
                maxLines = 14,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${block.length} 字符 · 约 $tokens tokens（每轮）",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}
