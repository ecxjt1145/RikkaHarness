package me.rerere.rikkahub.ui.components.ai

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.ui.draw.alpha
import androidx.compose.material3.Checkbox
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.border
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.util.fastFilter
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Alert01
import me.rerere.hugeicons.stroke.ArrowLeft01
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.Check
import me.rerere.hugeicons.stroke.Eye
import me.rerere.hugeicons.stroke.Icon1stBracket
import me.rerere.hugeicons.stroke.Layers01
import me.rerere.hugeicons.stroke.McpServer
import me.rerere.hugeicons.stroke.Sparkles
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.mcp.McpExposure
import me.rerere.rikkahub.data.ai.mcp.McpTool
import me.rerere.rikkahub.data.ai.mcp.McpManager
import me.rerere.rikkahub.data.ai.mcp.McpServerConfig
import me.rerere.rikkahub.data.ai.mcp.McpStatus
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.mcpServerEnabled
import me.rerere.rikkahub.data.model.mcpToolExposureKey
import me.rerere.rikkahub.data.model.mcpToolExposureOf
import me.rerere.rikkahub.data.model.withMcpServerEnabled
import me.rerere.rikkahub.data.model.withMcpToolExposure
import me.rerere.rikkahub.ui.components.ui.RotatingChevron
import me.rerere.rikkahub.ui.components.ui.Tag
import me.rerere.rikkahub.ui.components.ui.TagType
import me.rerere.ui.components.ToggleSurface
import org.koin.compose.koinInject
import kotlin.uuid.Uuid

@Composable
fun McpPickerButton(
    assistant: Assistant,
    servers: List<McpServerConfig>,
    mcpManager: McpManager,
    modifier: Modifier = Modifier,
    onUpdateAssistant: (Assistant) -> Unit
) {
    var showMcpPicker by remember { mutableStateOf(false) }
    val status by mcpManager.syncingStatus.collectAsStateWithLifecycle()
    val loading = status.values.any { it == McpStatus.Connecting }
    val enabledServers = servers.fastFilter {
        it.commonOptions.enable && assistant.mcpServerEnabled(it.id)
    }
    ToggleSurface(
        modifier = modifier,
        checked = enabledServers.isNotEmpty(),
        onClick = {
            showMcpPicker = true
        }
    ) {
        Row(
            modifier = Modifier
                .padding(vertical = 8.dp, horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier.size(24.dp),
                contentAlignment = Alignment.Center
            ) {
                if (loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp)
                    )
                } else {
                    BadgedBox(
                        badge = {
                            if (enabledServers.isNotEmpty()) {
                                Badge(
                                    containerColor = MaterialTheme.colorScheme.tertiaryContainer
                                ) {
                                    Text(text = enabledServers.size.toString())
                                }
                            }
                        }
                    ) {
                        Icon(
                            imageVector = HugeIcons.McpServer,
                            contentDescription = stringResource(R.string.mcp_picker_title),
                        )
                    }

                }
            }
        }
    }
    if (showMcpPicker) {
        ModalBottomSheet(
            onDismissRequest = { showMcpPicker = false },
            sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
        ) {
            Column(
                modifier = Modifier.Companion
                    .fillMaxWidth()
                    .fillMaxHeight(0.7f)
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = stringResource(id = R.string.mcp_picker_title),
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold
                    )
                )
                AnimatedVisibility(loading) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(vertical = 4.dp)
                    ) {
                        LinearWavyProgressIndicator()
                        Text(
                            text = stringResource(id = R.string.mcp_picker_syncing),
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                }
                McpPicker(
                    assistant = assistant,
                    servers = servers,
                    onUpdateAssistant = {
                        onUpdateAssistant(it)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )
            }
        }
    }
}

@Composable
fun McpPickerListItem(
    assistant: Assistant,
    servers: List<McpServerConfig>,
    mcpManager: McpManager,
    shapes: ListItemShapes,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val status by mcpManager.syncingStatus.collectAsStateWithLifecycle()
    val loading = status.values.any { it == McpStatus.Connecting }
    val enabledServers = servers.fastFilter {
        it.commonOptions.enable && assistant.mcpServerEnabled(it.id)
    }

    SegmentedListItem(
        onClick = onClick,
        shapes = shapes,
        modifier = modifier,
        leadingContent = {
            if (loading) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp))
            } else {
                Icon(
                    imageVector = HugeIcons.McpServer,
                    contentDescription = null,
                )
            }
        },
        trailingContent = {
            if (enabledServers.isNotEmpty()) {
                CountBadge(count = enabledServers.size)
            }
        },
    ) {
        Text(stringResource(R.string.mcp_picker_title))
    }
}

// MCP 选择页，作为子页面嵌在加号 sheet 里
@Composable
internal fun McpPickerPage(
    assistant: Assistant,
    servers: List<McpServerConfig>,
    mcpManager: McpManager,
    mountedDiffusionTools: Set<String> = emptySet(),
    onSetDiffusionToolMounted: (String, Boolean) -> Unit = { _, _ -> },
    onUpdateAssistant: (Assistant) -> Unit,
    onBack: () -> Unit,
) {
    val status by mcpManager.syncingStatus.collectAsStateWithLifecycle()
    val loading = status.values.any { it == McpStatus.Connecting }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.7f)
            .padding(horizontal = 16.dp),
    ) {
        SheetHeader(
            title = stringResource(R.string.mcp_picker_title),
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(HugeIcons.ArrowLeft01, contentDescription = stringResource(R.string.back))
                }
            },
        )
        AnimatedVisibility(
            visible = loading,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(bottom = 16.dp)
            ) {
                LinearWavyProgressIndicator()
                Text(
                    text = stringResource(id = R.string.mcp_picker_syncing),
                    style = MaterialTheme.typography.bodyLarge
                )
            }
        }
        McpPicker(
            assistant = assistant,
            servers = servers,
            mountedDiffusionTools = mountedDiffusionTools,
            onSetDiffusionToolMounted = onSetDiffusionToolMounted,
            onUpdateAssistant = onUpdateAssistant,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(bottom = 16.dp),
        )
    }
}

@Composable
fun McpPicker(
    assistant: Assistant,
    servers: List<McpServerConfig>,
    mountedDiffusionTools: Set<String> = emptySet(),
    onSetDiffusionToolMounted: (String, Boolean) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    colors: ListItemColors = ListItemDefaults.segmentedColors(),
    onUpdateAssistant: (Assistant) -> Unit
) {
    val mcpManager = koinInject<McpManager>()
    val enabledServers = servers.fastFilter { it.commonOptions.enable }
    var expandedServers by remember { mutableStateOf<Set<Uuid>>(emptySet()) }
    // 多选：长按工具进入，可跨服务器累加；批量操作在底部面板
    var selectMode by remember { mutableStateOf(false) }
    var selectedTools by remember { mutableStateOf(emptySet<String>()) }

    fun exitSelection() {
        selectMode = false
        selectedTools = emptySet()
    }

    fun updateSelectedTools(transform: (McpExposure) -> McpExposure) {
        if (selectedTools.isEmpty()) return
        var updated = assistant
        selectedTools.forEach { key ->
            val serverId = key.substringBefore('/')
            val toolName = key.substringAfter('/')
            val server = enabledServers.firstOrNull { it.id.toString() == serverId } ?: return@forEach
            val tool = server.commonOptions.tools.firstOrNull { it.name == toolName } ?: return@forEach
            val current = updated.mcpToolExposureOf(server.id, tool.name, tool.exposure)
            updated = updated.withMcpToolExposure(server.id, tool.name, transform(current))
        }
        onUpdateAssistant(updated)
    }

    val layoutDirection = LocalLayoutDirection.current
    val showBar = selectMode && selectedTools.isNotEmpty()
    val listPadding = if (showBar) {
        PaddingValues(
            start = contentPadding.calculateStartPadding(layoutDirection),
            top = contentPadding.calculateTopPadding(),
            end = contentPadding.calculateEndPadding(layoutDirection),
            bottom = contentPadding.calculateBottomPadding() + 200.dp,
        )
    } else {
        contentPadding
    }
    Box(modifier = modifier.fillMaxSize()) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = listPadding,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        enabledServers.forEachIndexed { _, server ->
            item(key = "server-${server.id}") {
                val status by mcpManager.getStatus(server).collectAsStateWithLifecycle(McpStatus.Idle)
                val serverEnabled = assistant.mcpServerEnabled(server.id)
                val expanded = server.id in expandedServers
                // 多选时宿主（服务器头）的全局框选状态：点一下选中/取消本服务器下全部工具
                val toolKeys = remember(server.id, server.commonOptions.tools) {
                    server.commonOptions.tools.mapTo(LinkedHashSet()) { tool ->
                        mcpToolExposureKey(server.id, tool.name)
                    }
                }
                val selectedCount = toolKeys.count { it in selectedTools }
                val allSelected = toolKeys.isNotEmpty() && selectedCount == toolKeys.size
                val interactionSource = remember { MutableInteractionSource() }
                val pressed by interactionSource.collectIsPressedAsState()
                val pressScale by animateFloatAsState(
                    targetValue = if (pressed) 0.985f else 1f,
                    animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                    label = "mcpCardPressScale",
                )
                Surface(
                    // animateItem 让某个服务器展开/收起时, 下方条目用弹簧动画让位而不是跳变
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateItem(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceBright,
                ) {
                    Column(
                        modifier = Modifier
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                            .graphicsLayer {
                                scaleX = pressScale
                                scaleY = pressScale
                            },
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        // 整个服务器头部区域都可点：平时展开/收起；多选时 = 对本服务器下所有工具全局框选
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = LocalIndication.current,
                                ) {
                                    if (selectMode) {
                                        if (toolKeys.isNotEmpty()) {
                                            selectedTools = if (allSelected) {
                                                selectedTools - toolKeys
                                            } else {
                                                selectedTools + toolKeys
                                            }
                                            if (selectedTools.isEmpty()) exitSelection()
                                        }
                                    } else {
                                        expandedServers = if (expanded) {
                                            expandedServers - server.id
                                        } else {
                                            expandedServers + server.id
                                        }
                                    }
                                },
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (selectMode) {
                                    TriStateCheckbox(
                                        state = when {
                                            allSelected -> ToggleableState.On
                                            selectedCount > 0 -> ToggleableState.Indeterminate
                                            else -> ToggleableState.Off
                                        },
                                        onClick = null,
                                    )
                                }
                                McpStatusIcon(status)
                                Text(
                                    text = server.commonOptions.name,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (server.commonOptions.tools.isNotEmpty()) {
                                    Tag(type = TagType.INFO) {
                                        Text(
                                            text = stringResource(
                                                R.string.mcp_picker_tools_count,
                                                server.commonOptions.tools.size,
                                            ),
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                        )
                                    }
                                    RotatingChevron(expanded = expanded, size = 14.dp)
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = buildString {
                                        append(mcpStatusLabel(status))
                                        if (!serverEnabled) append(" · 已暂停")
                                        if (selectMode) append(" · 已选 $selectedCount/${toolKeys.size}")
                                    },
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                // 服务器只有一个开/关：关掉只是暂停整个服务器，工具自己的三态不动
                                // 多选时让位给宿主框选（头部整行点击 = 全选/取消本服务器全部工具）
                                if (!selectMode) {
                                    Switch(
                                        checked = serverEnabled,
                                        onCheckedChange = { enabled ->
                                            onUpdateAssistant(assistant.withMcpServerEnabled(server.id, enabled))
                                            if (!enabled) {
                                                server.commonOptions.tools
                                                    .map { tool -> "mcp__${server.commonOptions.name}__${tool.name}" }
                                                    .filter { it in mountedDiffusionTools }
                                                    .forEach { toolName -> onSetDiffusionToolMounted(toolName, false) }
                                            }
                                        },
                                    )
                                }
                            }
                        }

                        // 工具列表用 MotionScheme（expressive spring）展开/收起，避免硬切
                        AnimatedVisibility(
                            visible = expanded,
                            enter = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) +
                                fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
                            exit = shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()) +
                                fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 2.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                server.commonOptions.tools.forEachIndexed { index, tool ->
                                    val exposedName = "mcp__${server.commonOptions.name}__${tool.name}"
                                    val mounted = exposedName in mountedDiffusionTools
                                    val key = mcpToolExposureKey(server.id, tool.name)
                                    AnimatedVisibility(
                                        visible = expanded,
                                        enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
                                    ) {
                                        Column {
                                            ToolExposureRow(
                                                tool = tool,
                                                exposure = assistant.mcpToolExposureOf(
                                                    serverId = server.id,
                                                    toolName = tool.name,
                                                    default = tool.exposure,
                                                ),
                                                mounted = mounted,
                                                paused = !serverEnabled,
                                                selectionMode = selectMode,
                                                selected = key in selectedTools,
                                                onClick = {
                                                    if (selectMode) {
                                                        selectedTools = if (key in selectedTools) selectedTools - key else selectedTools + key
                                                        if (selectedTools.isEmpty()) exitSelection()
                                                    }
                                                },
                                                onLongClick = {
                                                    if (!selectMode) {
                                                        selectMode = true
                                                        selectedTools = setOf(key)
                                                        // 进入多选自动展开全部服务器，方便跨服务器累加
                                                        expandedServers = enabledServers.mapTo(HashSet()) { it.id }
                                                    } else {
                                                        selectedTools = selectedTools + key
                                                    }
                                                },
                                                onToggleMounted = { next ->
                                                    onSetDiffusionToolMounted(exposedName, next)
                                                },
                                                onSelect = { value ->
                                                    onUpdateAssistant(
                                                        assistant.withMcpToolExposure(server.id, tool.name, value)
                                                    )
                                                    if (value != McpExposure.HIDDEN && mounted) {
                                                        onSetDiffusionToolMounted(exposedName, false)
                                                    }
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    AnimatedVisibility(
        visible = showBar,
        enter = slideInVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) { it } +
            fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
        exit = slideOutVertically(MaterialTheme.motionScheme.fastSpatialSpec()) { it } +
            fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
        modifier = Modifier.align(Alignment.BottomCenter),
    ) {
        ExposureSelectionBar(
            count = selectedTools.size,
            unitLabel = "工具",
            onStepDown = { updateSelectedTools { it.stepDown() } },
            onStepUp = { updateSelectedTools { it.stepUp() } },
            onSetAll = { exposure -> updateSelectedTools { exposure } },
            onExit = { exitSelection() },
        )
    }
    }
}

@Composable
private fun McpStatusIcon(status: McpStatus) {
    when (status) {
        McpStatus.Idle -> Icon(HugeIcons.Icon1stBracket, null)
        McpStatus.Connected -> Icon(HugeIcons.McpServer, null)
        McpStatus.Connecting,
        is McpStatus.Reconnecting,
        McpStatus.Authorizing -> CircularProgressIndicator(modifier = Modifier.size(22.dp))

        is McpStatus.Error,
        McpStatus.NeedsAuthorization -> Icon(
            imageVector = HugeIcons.Alert01,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
        )
    }
}

private fun mcpStatusLabel(status: McpStatus): String = when (status) {
    McpStatus.Idle -> "Idle"
    McpStatus.Connecting -> "Connecting"
    McpStatus.Connected -> "Connected"
    is McpStatus.Reconnecting -> "Reconnecting (${status.attempt}/${status.maxAttempts})"
    is McpStatus.Error -> "Error: ${status.message}"
    McpStatus.NeedsAuthorization -> "Needs authorization"
    McpStatus.Authorizing -> "Authorizing"
}

@Composable
private fun ToolExposureRow(
    tool: McpTool,
    exposure: McpExposure,
    mounted: Boolean,
    paused: Boolean,
    selectionMode: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleMounted: (Boolean) -> Unit,
    onSelect: (McpExposure) -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    // 工具行不再单独成卡片：直接作为父卡片内的平铺行，父卡片向下延长
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
            )
            .alpha(if (paused && !selectionMode) 0.55f else 1f)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (selectionMode) {
                Checkbox(checked = selected, onCheckedChange = null)
            }
            Text(
                text = tool.name,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (mounted) {
                Text(
                    text = stringResource(R.string.mcp_diffusion_mounted),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = tool.description.orEmpty(),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            // 多选时状态照常显示（只读胶囊），选的时候不用猜这条现在是什么状态
            if (selectionMode) {
                ExposureStatePill(exposure = exposure)
            } else {
                ExposurePill(
                    exposure = exposure,
                    onSelect = onSelect,
                    mounted = mounted,
                    onToggleMounted = onToggleMounted,
                )
            }
        }
    }
}
