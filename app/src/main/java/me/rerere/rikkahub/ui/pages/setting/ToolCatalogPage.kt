package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Search01
import me.rerere.rikkahub.data.ai.mcp.McpExposure
import me.rerere.rikkahub.data.ai.tools.ToolCatalogEntry
import me.rerere.rikkahub.data.ai.tools.ToolCatalogGroup
import me.rerere.rikkahub.data.ai.tools.buildToolCatalog
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.SkillExposure
import me.rerere.rikkahub.data.model.mcpToolExposureKey
import me.rerere.rikkahub.data.model.withLocalToolExposure
import me.rerere.rikkahub.data.model.withMcpServerExposure
import me.rerere.rikkahub.data.model.withSkillExposure
import me.rerere.rikkahub.data.skills.SkillManager
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.theme.CustomColors
import org.koin.compose.koinInject
import kotlinx.coroutines.launch

/**
 * 工具管理页。
 *
 * 三处原本各自维护一份工具列表（助手工具页、子代理工具预设、扩散目录）合成一页。
 * 结构是「组 → （MCP 才有）服务器 → 条目」三层，但渲染时压平成一条 LazyColumn，
 * 靠缩进表达层级：Compose 里同方向嵌套滚动容器会互相抢测量，树只能拍平。
 *
 * 每个条目点一下展开一张 Material You 小卡片选三态。没有把三个按钮直接铺在行里，
 * 是因为行宽放不下三个中文按钮还不挤，而且大部分时候用户只是扫一眼当前状态。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolCatalogPage() {
    val settingsStore: SettingsStore = koinInject()
    val skillManager: SkillManager = koinInject()
    val settings by settingsStore.settingsFlow.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val scope = rememberCoroutineScope()

    var query by remember { mutableStateOf("") }
    // 不能把 settings.assistants 当 key：改一次三态它就会变，选中项会被弹回第一个
    var assistantId by remember { mutableStateOf(settings.assistants.firstOrNull()?.id) }
    var expandedServers by remember { mutableStateOf(emptySet<String>()) }
    var expandedEntries by remember { mutableStateOf(emptySet<String>()) }

    val assistant = settings.assistants.firstOrNull { it.id == assistantId }
        ?: settings.assistants.firstOrNull()
    val skills = remember { skillManager.listSkills() }
    val entries = remember(settings, assistant, skills) {
        if (assistant == null) emptyList()
        else buildToolCatalog(settings, assistant, skills)
    }

    fun setExposure(entry: ToolCatalogEntry, exposure: McpExposure) {
        val target = assistant ?: return
        scope.launch {
            settingsStore.update { current ->
                current.copy(
                    assistants = current.assistants.map { candidate ->
                        if (candidate.id != target.id) candidate else candidate.applying(entry, exposure)
                    }
                )
            }
        }
    }

    fun resetInheritance(entry: ToolCatalogEntry) {
        val target = assistant ?: return
        val serverId = entry.serverId ?: return
        val toolName = entry.toolName ?: return
        scope.launch {
            settingsStore.update { current ->
                current.copy(
                    assistants = current.assistants.map { candidate ->
                        if (candidate.id != target.id) candidate
                        else candidate.copy(
                            mcpToolExposure = candidate.mcpToolExposure -
                                mcpToolExposureKey(serverId, toolName)
                        )
                    }
                )
            }
        }
    }

    fun setServerExposure(subgroup: String, exposure: McpExposure) {
        val target = assistant ?: return
        val serverId = settings.mcpServers
            .firstOrNull { it.commonOptions.name.ifBlank { it.id.toString() } == subgroup }
            ?.id ?: return
        scope.launch {
            settingsStore.update { current ->
                current.copy(
                    assistants = current.assistants.map { candidate ->
                        if (candidate.id != target.id) candidate
                        else candidate.withMcpServerExposure(serverId, exposure)
                    }
                )
            }
        }
    }

    val rows = remember(entries, query, expandedServers) {
        buildCatalogRows(entries, query, expandedServers)
    }

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("工具管理") },
                navigationIcon = { BackButton() },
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
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item(key = "search") {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("按名称或说明搜索") },
                    leadingIcon = { Icon(HugeIcons.Search01, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                )
            }

            if (settings.assistants.size > 1 && query.isBlank()) {
                item(key = "assistant") {
                    Column(Modifier.padding(top = 4.dp)) {
                        Text(
                            text = "正在编辑：${assistant?.name?.ifBlank { "未命名助手" } ?: "—"}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            settings.assistants.forEach { item ->
                                val selected = item.id == assistant?.id
                                Surface(
                                    onClick = { assistantId = item.id },
                                    shape = RoundedCornerShape(50),
                                    color = if (selected) MaterialTheme.colorScheme.secondary
                                    else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    contentColor = if (selected) MaterialTheme.colorScheme.onSecondary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                ) {
                                    Text(
                                        text = item.name.ifBlank { "未命名" },
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            items(rows, key = { it.key }) { row ->
                when (row) {
                    is CatalogRow.GroupHeader -> GroupHeader(row)
                    is CatalogRow.ServerHeader -> ServerHeaderRow(
                        row = row,
                        onToggle = {
                            expandedServers = if (row.name in expandedServers) {
                                expandedServers - row.name
                            } else {
                                expandedServers + row.name
                            }
                        },
                        onSetServer = { setServerExposure(row.name, it) },
                    )

                    is CatalogRow.Entry -> {
                        val expanded = row.entry.id in expandedEntries
                        EntryCard(
                            entry = row.entry,
                            depth = row.depth,
                            expanded = expanded,
                            onToggle = {
                                expandedEntries = if (expanded) {
                                    expandedEntries - row.entry.id
                                } else {
                                    expandedEntries + row.entry.id
                                }
                            },
                            onPick = { setExposure(row.entry, it) },
                            onReset = { resetInheritance(row.entry) },
                        )
                    }
                }
            }

            if (rows.isEmpty()) {
                item(key = "empty") {
                    Text(
                        text = "没有匹配的条目。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }

            item(key = "footer") {
                Text(
                    text = "暴露 = 直接给模型；隐藏 = 只在扩散目录里可查；禁用 = 完全不可用。" +
                        "MCP 工具默认跟随服务器，单独改过之后会一直以单独设置为准。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp, bottom = 24.dp),
                )
            }
        }
    }
}

/** 把条目摊成一组稳定可 diff 的行。 */
private sealed interface CatalogRow {
    val key: String

    data class GroupHeader(
        val group: ToolCatalogGroup,
        val count: Int,
    ) : CatalogRow {
        override val key: String get() = "group-${group.name}"
    }

    data class ServerHeader(
        val name: String,
        val total: Int,
        val exposed: Int,
        val expanded: Boolean,
        val serverExposure: McpExposure,
    ) : CatalogRow {
        override val key: String get() = "server-$name"
    }

    data class Entry(
        val entry: ToolCatalogEntry,
        val depth: Int,
    ) : CatalogRow {
        override val key: String get() = "entry-${entry.group.name}-${entry.id}"
    }
}

private fun buildCatalogRows(
    entries: List<ToolCatalogEntry>,
    query: String,
    expandedServers: Set<String>,
): List<CatalogRow> {
    val needle = query.trim().lowercase()
    if (needle.isNotEmpty()) {
        // 搜索时压平：层级在搜索场景里只会碍事
        return entries
            .filter { entry ->
                entry.title.lowercase().contains(needle) ||
                    entry.description.lowercase().contains(needle) ||
                    entry.subgroup?.lowercase()?.contains(needle) == true
            }
            .map { CatalogRow.Entry(it, depth = 0) }
    }

    return buildList {
        ToolCatalogGroup.entries.forEach { group ->
            val inGroup = entries.filter { it.group == group }
            if (inGroup.isEmpty()) return@forEach
            add(CatalogRow.GroupHeader(group, inGroup.size))

            if (group == ToolCatalogGroup.MCP) {
                inGroup.groupBy { it.subgroup.orEmpty() }.toSortedMap().forEach { (server, tools) ->
                    add(
                        CatalogRow.ServerHeader(
                            name = server,
                            total = tools.size,
                            exposed = tools.count { it.exposure == McpExposure.EXPOSED },
                            expanded = server in expandedServers,
                            serverExposure = tools.first().inherited ?: McpExposure.EXPOSED,
                        )
                    )
                    if (server in expandedServers) {
                        tools.forEach { add(CatalogRow.Entry(it, depth = 1)) }
                    }
                }
            } else {
                inGroup.forEach { add(CatalogRow.Entry(it, depth = 0)) }
            }
        }
    }
}

@Composable
private fun GroupHeader(row: CatalogRow.GroupHeader) {
    val label = when (row.group) {
        ToolCatalogGroup.MCP -> "MCP"
        ToolCatalogGroup.LOCAL -> "助手工具"
        ToolCatalogGroup.SKILL -> "技能"
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 4.dp, top = 12.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = row.count.toString(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ServerHeaderRow(
    row: CatalogRow.ServerHeader,
    onToggle: () -> Unit,
    onSetServer: (McpExposure) -> Unit,
) {
    Column {
        Surface(
            onClick = onToggle,
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = row.name,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${row.exposed}/${row.total} 暴露",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ExposureBadge(row.serverExposure)
                Spacer(Modifier.width(6.dp))
                Chevron(row.expanded)
            }
        }
        AnimatedVisibility(
            visible = row.expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, start = 12.dp, end = 12.dp),
            ) {
                Column(Modifier.padding(10.dp)) {
                    Text(
                        text = "整台服务器",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    ExposurePills(
                        current = row.serverExposure,
                        onPick = onSetServer,
                    )
                    if (row.serverExposure == McpExposure.DISABLED) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "服务器被禁用时，下面的工具无论怎么设都不会生效。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EntryCard(
    entry: ToolCatalogEntry,
    depth: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
    onPick: (McpExposure) -> Unit,
    onReset: () -> Unit,
) {
    Column(modifier = Modifier.padding(start = if (depth > 0) 20.dp else 0.dp)) {
        Surface(
            onClick = onToggle,
            shape = RoundedCornerShape(16.dp),
            color = if (expanded) MaterialTheme.colorScheme.secondaryContainer
            else MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = entry.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (entry.description.isNotBlank()) {
                        Text(
                            text = entry.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                ExposureBadge(entry.exposure)
                Spacer(Modifier.width(6.dp))
                Chevron(expanded)
            }
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, start = 8.dp, end = 8.dp),
            ) {
                Column(Modifier.padding(10.dp)) {
                    ExposurePills(current = entry.exposure, onPick = onPick)
                    if (entry.canInherit && entry.inherited != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (entry.overridden) {
                                "已单独设置；服务器默认是「${entry.inherited.label()}」"
                            } else {
                                "跟随服务器：「${entry.inherited.label()}」"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (entry.overridden) {
                            TextButton(onClick = onReset) { Text("恢复跟随服务器") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExposurePills(
    current: McpExposure,
    onPick: (McpExposure) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        McpExposure.entries.forEach { value ->
            val selected = current == value
            Surface(
                onClick = { onPick(value) },
                shape = RoundedCornerShape(50),
                color = if (selected) MaterialTheme.colorScheme.secondary
                else MaterialTheme.colorScheme.surface,
                contentColor = if (selected) MaterialTheme.colorScheme.onSecondary
                else MaterialTheme.colorScheme.onSurfaceVariant,
            ) {
                Text(
                    text = value.label(),
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun ExposureBadge(exposure: McpExposure) {
    val (text, container) = when (exposure) {
        McpExposure.EXPOSED -> "暴露" to MaterialTheme.colorScheme.primaryContainer
        McpExposure.HIDDEN -> "隐藏" to MaterialTheme.colorScheme.secondaryContainer
        McpExposure.DISABLED -> "禁用" to MaterialTheme.colorScheme.surfaceContainerHighest
    }
    Surface(
        shape = RoundedCornerShape(50),
        color = container,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            maxLines = 1,
        )
    }
}

@Composable
private fun Chevron(expanded: Boolean) {
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "chevron",
    )
    Icon(
        imageVector = HugeIcons.ArrowRight01,
        contentDescription = null,
        modifier = Modifier.size(16.dp).rotate(rotation),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

private fun McpExposure.label(): String = when (this) {
    McpExposure.EXPOSED -> "暴露"
    McpExposure.HIDDEN -> "隐藏"
    McpExposure.DISABLED -> "禁用"
}

/** 把一个条目的三态写进目标助手。 */
private fun Assistant.applying(entry: ToolCatalogEntry, exposure: McpExposure): Assistant =
    when (entry.group) {
        ToolCatalogGroup.MCP -> {
            val serverId = entry.serverId
            val toolName = entry.toolName
            if (serverId == null || toolName == null) {
                this
            } else {
                copy(mcpToolExposure = mcpToolExposure + (mcpToolExposureKey(serverId, toolName) to exposure))
            }
        }

        ToolCatalogGroup.LOCAL -> entry.localOption?.let { withLocalToolExposure(it, exposure) } ?: this
        ToolCatalogGroup.SKILL -> entry.skillName?.let {
            withSkillExposure(
                it,
                when (exposure) {
                    McpExposure.EXPOSED -> SkillExposure.EXPOSED
                    McpExposure.HIDDEN -> SkillExposure.HIDDEN
                    McpExposure.DISABLED -> SkillExposure.DISABLED
                },
            )
        } ?: this
    }
