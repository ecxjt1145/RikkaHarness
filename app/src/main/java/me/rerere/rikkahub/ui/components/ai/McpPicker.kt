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
import androidx.compose.foundation.border
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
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
import me.rerere.rikkahub.data.model.mcpServerExposure
import me.rerere.rikkahub.data.model.mcpToolExposureOf
import me.rerere.rikkahub.data.model.withMcpServerExposure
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
        it.commonOptions.enable && assistant.mcpServerExposure(it.id) != McpExposure.DISABLED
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
        it.commonOptions.enable && assistant.mcpServerExposure(it.id) != McpExposure.DISABLED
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

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        enabledServers.forEachIndexed { _, server ->
            item(key = "server-${server.id}") {
                val status by mcpManager.getStatus(server).collectAsStateWithLifecycle(McpStatus.Idle)
                val serverExposure = assistant.mcpServerExposure(server.id)
                val expanded = server.id in expandedServers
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
                        // 整个服务器头部区域都可点击展开，按钮自己会消费点击
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = LocalIndication.current,
                                ) {
                                    expandedServers = if (expanded) {
                                        expandedServers - server.id
                                    } else {
                                        expandedServers + server.id
                                    }
                                },
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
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
                                    text = mcpStatusLabel(status),
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                ServerExposureSelector(
                                    exposure = serverExposure,
                                    onSelect = { value ->
                                        onUpdateAssistant(assistant.withMcpServerExposure(server.id, value))
                                        if (value != McpExposure.HIDDEN) {
                                            server.commonOptions.tools
                                                .map { tool -> "mcp__${server.commonOptions.name}__${tool.name}" }
                                                .filter { it in mountedDiffusionTools }
                                                .forEach { toolName -> onSetDiffusionToolMounted(toolName, false) }
                                        }
                                    },
                                )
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
                                    AnimatedVisibility(
                                        visible = expanded,
                                        enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
                                    ) {
                                        Column {
                                            ToolExposureRow(
                                                tool = tool,
                                                mounted = mounted,
                                                exposure = assistant.mcpToolExposureOf(
                                                    serverId = server.id,
                                                    toolName = tool.name,
                                                    default = tool.exposure,
                                                ),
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
    onToggleMounted: (Boolean) -> Unit,
    onSelect: (McpExposure) -> Unit,
) {
    // 工具行不再单独成卡片：直接作为父卡片内的平铺行，父卡片向下延长
    Column(
        modifier = Modifier.padding(horizontal = 2.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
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
            ToolExposurePill(
                exposure = exposure,
                mounted = mounted,
                onToggleMounted = onToggleMounted,
                onSelect = onSelect,
            )
        }
    }
}

/** 服务器级三态：Expressive 连接式按钮组，选中项变宽并滑入图标。 */
@Composable
private fun ServerExposureSelector(
    exposure: McpExposure,
    onSelect: (McpExposure) -> Unit,
) {
    SingleChoiceSegmentedButtonRow(modifier = Modifier.width(184.dp)) {
        McpExposure.entries.forEachIndexed { index, value ->
            SegmentedButton(
                selected = exposure == value,
                onClick = { onSelect(value) },
                shape = SegmentedButtonDefaults.itemShape(index, McpExposure.entries.size),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = exposureContainerColor(value),
                    activeContentColor = exposureContentColor(value),
                ),
            ) {
                Text(
                    text = exposureLabel(value),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 工具级三态：单状态胶囊 + 下拉菜单，避免每个工具重复三个按钮。 */
@Composable
private fun ToolExposurePill(
    exposure: McpExposure,
    mounted: Boolean,
    onToggleMounted: (Boolean) -> Unit,
    onSelect: (McpExposure) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    // 关闭 / 扩散 / 开放 之间切换时用主题运动曲线做颜色和文字的过渡，避免硬切
    val containerColor by animateColorAsState(
        targetValue = exposureContainerColor(exposure),
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "toolPillContainerColor",
    )
    val contentColor by animateColorAsState(
        targetValue = exposureContentColor(exposure),
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "toolPillContentColor",
    )
    val borderColor by animateColorAsState(
        targetValue = contentColor.copy(alpha = 0.16f),
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "toolPillBorderColor",
    )
    val labelInSpec = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
    val labelOutSpec = MaterialTheme.motionScheme.fastSpatialSpec<IntOffset>()
    val labelFadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val labelFadeOutSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()

    Box {
        Row(
            modifier = Modifier
                .height(32.dp)
                .animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())
                .clip(RoundedCornerShape(16.dp))
                .background(containerColor)
                .border(1.dp, borderColor, RoundedCornerShape(16.dp))
                .clickable { expanded = true }
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .graphicsLayer {
                        alpha = 1f
                    }
                    .background(contentColor),
            )
            AnimatedContent(
                targetState = exposure,
                transitionSpec = {
                    (slideInVertically(labelInSpec) { it / 2 } + fadeIn(labelFadeInSpec)) togetherWith
                        (slideOutVertically(labelOutSpec) { -it / 2 } + fadeOut(labelFadeOutSpec))
                },
                label = "toolPillLabel",
            ) { state ->
                Text(
                    text = exposureLabel(state),
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = contentColor,
                    maxLines = 1,
                )
            }
            RotatingChevron(
                expanded = expanded,
                tint = contentColor,
                size = 14.dp,
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.width(232.dp),
        ) {
            McpExposure.entries.forEach { value ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(
                                text = exposureLabel(value),
                                style = MaterialTheme.typography.labelLarge,
                            )
                            Text(
                                text = stringResource(exposureDescriptionRes(value)),
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = exposureIcon(value),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    trailingIcon = {
                        if (exposure == value) {
                            Icon(
                                imageVector = HugeIcons.Check,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    },
                    onClick = {
                        onSelect(value)
                        expanded = false
                    },
                )
            }
            if (exposure == McpExposure.HIDDEN) {
                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(
                                if (mounted) R.string.mcp_diffusion_unmount else R.string.mcp_diffusion_mount
                            ),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = if (mounted) HugeIcons.Check else HugeIcons.Layers01,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    onClick = {
                        onToggleMounted(!mounted)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
private fun exposureLabel(value: McpExposure): String = stringResource(
    when (value) {
        McpExposure.DISABLED -> R.string.skill_exposure_disabled
        McpExposure.HIDDEN -> R.string.skill_exposure_hidden
        McpExposure.EXPOSED -> R.string.skill_exposure_exposed
    }
)

@StringRes
private fun exposureDescriptionRes(value: McpExposure): Int = when (value) {
    McpExposure.DISABLED -> R.string.mcp_exposure_disabled_desc
    McpExposure.HIDDEN -> R.string.mcp_exposure_hidden_desc
    McpExposure.EXPOSED -> R.string.mcp_exposure_exposed_desc
}

private fun exposureIcon(value: McpExposure): ImageVector = when (value) {
    McpExposure.DISABLED -> HugeIcons.Cancel01
    McpExposure.HIDDEN -> HugeIcons.Sparkles
    McpExposure.EXPOSED -> HugeIcons.Eye
}

@Composable
private fun exposureContainerColor(value: McpExposure): Color = when (value) {
    // 全部使用 Material You 动态色板中的色调角色，避免红绿灯式语义色
    McpExposure.DISABLED -> MaterialTheme.colorScheme.surfaceContainerHighest
    McpExposure.HIDDEN -> MaterialTheme.colorScheme.tertiaryContainer
    McpExposure.EXPOSED -> MaterialTheme.colorScheme.primaryContainer
}

@Composable
private fun exposureContentColor(value: McpExposure): Color = when (value) {
    McpExposure.DISABLED -> MaterialTheme.colorScheme.onSurfaceVariant
    McpExposure.HIDDEN -> MaterialTheme.colorScheme.onTertiaryContainer
    McpExposure.EXPOSED -> MaterialTheme.colorScheme.onPrimaryContainer
}
