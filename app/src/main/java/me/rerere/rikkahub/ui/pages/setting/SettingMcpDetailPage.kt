package me.rerere.rikkahub.ui.pages.setting

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FloatingToolbarDefaults.ScreenOffset
import androidx.compose.material3.FloatingToolbarDefaults.floatingToolbarVerticalNestedScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.ai.core.InputSchema
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.ArrowUp01
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.hugeicons.stroke.FloppyDisk
import me.rerere.hugeicons.stroke.Settings03
import me.rerere.hugeicons.stroke.Tools
import me.rerere.hugeicons.stroke.View
import me.rerere.hugeicons.stroke.ViewOff
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.mcp.McpExposure
import me.rerere.rikkahub.data.ai.mcp.McpManager
import me.rerere.rikkahub.data.ai.mcp.McpServerConfig
import me.rerere.rikkahub.data.ai.mcp.McpTool
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.workspace.WorkspaceShellStatus
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.PagerTab
import me.rerere.rikkahub.ui.components.ui.PagerTabs
import me.rerere.rikkahub.ui.components.ui.Tag
import me.rerere.rikkahub.ui.components.ui.TagType
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.ui.components.FormItem
import me.rerere.ui.components.RikkaConfirmDialog
import me.rerere.ui.components.Switch
import me.rerere.ui.components.SwitchSize
import me.rerere.ui.toast.ToastType
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import kotlin.uuid.Uuid

private enum class McpDetailTab(
    override val icon: ImageVector,
    @param:StringRes private val labelRes: Int,
) : PagerTab {
    BASIC(HugeIcons.Settings03, R.string.setting_mcp_page_basic_settings),
    TOOLS(HugeIcons.Tools, R.string.setting_mcp_page_tools);

    override val label: String
        @Composable get() = stringResource(labelRes)
}

@Composable
fun SettingMcpDetailPage(id: Uuid, vm: SettingVM = koinViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val navController = LocalNavController.current
    val config = settings.mcpServers.find { it.id == id } ?: return
    val pager = rememberPagerState { McpDetailTab.entries.size }
    val toaster = LocalToaster.current
    val context = LocalContext.current
    // 草稿放在页面这一层，切到工具页再切回来不会丢掉没保存的修改
    var draft by remember { mutableStateOf(config) }

    val onSave = {
        // 只合并基础设置里能改的字段，工具列表和 OAuth 状态以后台同步写回的为准
        vm.updateSettings { latest ->
            latest.copy(
                mcpServers = latest.mcpServers.map { server ->
                    if (server.id == id) {
                        draft.clone(
                            commonOptions = server.commonOptions.copy(
                                enable = draft.commonOptions.enable,
                                hidden = draft.commonOptions.hidden,
                                name = draft.commonOptions.name,
                                headers = draft.commonOptions.headers,
                            )
                        )
                    } else {
                        server
                    }
                }
            )
        }
        toaster.show(
            context.getString(R.string.setting_provider_page_save_success),
            type = ToastType.Success
        )
    }
    val onDelete = {
        vm.updateSettings { latest ->
            latest.copy(mcpServers = latest.mcpServers.filter { it.id != id })
        }
        navController.popBackStack()
    }
    val onToolChange = { tool: McpTool ->
        vm.updateSettings { latest ->
            latest.copy(
                mcpServers = latest.mcpServers.map { server ->
                    if (server.id == id) {
                        server.clone(
                            commonOptions = server.commonOptions.copy(
                                tools = server.commonOptions.tools.map {
                                    if (it.name == tool.name) {
                                        it.copy(
                                            enable = tool.enable,
                                            hidden = tool.hidden,
                                            needsApproval = tool.needsApproval,
                                        )
                                    } else {
                                        it
                                    }
                                }
                            )
                        )
                    } else {
                        server
                    }
                }
            )
        }
    }

    Scaffold(
        containerColor = CustomColors.topBarColors.containerColor,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    BackButton()
                },
                colors = CustomColors.topBarColors,
                title = {
                    Text(
                        text = config.commonOptions.name.ifBlank { "MCP" },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(it)
                .consumeWindowInsets(it)
        ) {
            PagerTabs(
                pagerState = pager,
                tabs = McpDetailTab.entries,
                modifier = Modifier.padding(vertical = 4.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
            )

            HorizontalPager(
                state = pager,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) { page ->
                when (McpDetailTab.entries[page]) {
                    McpDetailTab.BASIC -> {
                        McpBasicSettingsTab(
                            draft = draft,
                            onEdit = { draft = it },
                            onSave = onSave,
                            onDelete = onDelete,
                        )
                    }

                    McpDetailTab.TOOLS -> {
                        McpToolsConfigure(
                            config = config,
                            onToolChange = onToolChange,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun McpBasicSettingsTab(
    draft: McpServerConfig,
    onEdit: (McpServerConfig) -> Unit,
    onSave: () -> Unit,
    onDelete: () -> Unit,
) {
    var showDeleteDialog by remember { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf(true) }
    val canSave = draft.commonOptions.name.isNotBlank() &&
        isValidMcpName(draft.commonOptions.name) &&
        (draft !is McpServerConfig.StdioServer || draft.command.isNotBlank())

    Box(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
    ) {
        McpCommonOptionsConfigure(
            config = draft,
            update = onEdit,
            modifier = Modifier.floatingToolbarVerticalNestedScroll(
                expanded = expanded,
                onExpand = { expanded = true },
                onCollapse = { expanded = false },
            ),
        )

        // 键盘弹出时收起，不然会盖住正在输入的那一行
        AnimatedVisibility(
            visible = !WindowInsets.isImeVisible,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .offset(y = -ScreenOffset),
            enter = fadeIn() + scaleIn(initialScale = 0.8f),
            exit = fadeOut() + scaleOut(targetScale = 0.8f),
        ) {
            HorizontalFloatingToolbar(
                expanded = expanded,
                colors = CustomColors.floatingToolbarColors,
                leadingContent = {
                    IconButton(
                        onClick = {
                            showDeleteDialog = true
                        },
                    ) {
                        Icon(HugeIcons.Delete01, stringResource(R.string.delete))
                    }
                },
            ) {
                Button(
                    onClick = onSave,
                    enabled = canSave,
                ) {
                    Row(
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            HugeIcons.FloppyDisk,
                            contentDescription = stringResource(R.string.setting_mcp_page_save)
                        )
                        AnimatedVisibility(expanded) {
                            Row {
                                Spacer(modifier = Modifier.size(8.dp))
                                Text(stringResource(R.string.setting_mcp_page_save))
                            }
                        }
                    }
                }
            }
        }
    }

    RikkaConfirmDialog(
        show = showDeleteDialog,
        title = stringResource(R.string.confirm_delete),
        confirmText = stringResource(R.string.delete),
        dismissText = stringResource(R.string.cancel),
        onConfirm = {
            showDeleteDialog = false
            onDelete()
        },
        onDismiss = { showDeleteDialog = false },
    ) {
        Text(stringResource(R.string.common_delete_confirm_message, draft.commonOptions.name))
    }
}

@Composable
private fun McpCommonOptionsConfigure(
    config: McpServerConfig,
    update: (McpServerConfig) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            // 底部留出悬浮工具栏的位置
            .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 128.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 三态：彻底关闭 / 隐藏 / 对 AI 开放
        FormItem(
            label = {
                Text(stringResource(R.string.mcp_exposure_title))
            },
            description = {
                Text(stringResource(R.string.mcp_exposure_desc))
            }
        ) {
            McpExposureSelector(
                exposure = config.commonOptions.exposure,
                onExposureChange = { exposure ->
                    update(
                        when (config) {
                            is McpServerConfig.SseTransportServer -> config.copy(
                                commonOptions = config.commonOptions.withExposure(exposure)
                            )

                            is McpServerConfig.StreamableHTTPServer -> config.copy(
                                commonOptions = config.commonOptions.withExposure(exposure)
                            )

                            is McpServerConfig.StdioServer -> config.copy(
                                commonOptions = config.commonOptions.withExposure(exposure)
                            )
                        }
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        HorizontalDivider()

        // 名称输入框
        FormItem(
            label = {
                Text(stringResource(R.string.setting_mcp_page_name))
            },
            description = {
                Text(stringResource(R.string.setting_mcp_page_name_desc))
            }
        ) {
            val nameInvalid = !isValidMcpName(config.commonOptions.name)
            OutlinedTextField(
                value = config.commonOptions.name,
                onValueChange = { name ->
                    update(
                        when (config) {
                            is McpServerConfig.SseTransportServer -> config.copy(
                                commonOptions = config.commonOptions.copy(name = name)
                            )

                            is McpServerConfig.StreamableHTTPServer -> config.copy(
                                commonOptions = config.commonOptions.copy(name = name)
                            )

                            is McpServerConfig.StdioServer -> config.copy(
                                commonOptions = config.commonOptions.copy(name = name)
                            )
                        }
                    )
                },
                label = { Text(stringResource(R.string.setting_mcp_page_name)) },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(stringResource(R.string.setting_mcp_page_name_placeholder)) },
                isError = nameInvalid,
                supportingText = if (nameInvalid) {
                    { Text(stringResource(R.string.setting_mcp_page_name_invalid)) }
                } else null
            )
        }

        HorizontalDivider()

        // 传输类型选择
        FormItem(
            label = {
                Text(stringResource(R.string.setting_mcp_page_transport_type))
            },
            description = {
                Text(stringResource(R.string.setting_mcp_page_transport_type_desc))
            }
        ) {
            val transportTypes = listOf(
                "Streamable HTTP",
                "SSE",
                "Stdio"
            )
            val currentTypeIndex = when (config) {
                is McpServerConfig.StreamableHTTPServer -> 0
                is McpServerConfig.SseTransportServer -> 1
                is McpServerConfig.StdioServer -> 2
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                transportTypes.forEachIndexed { index, type ->
                    FilterChip(
                        selected = index == currentTypeIndex,
                        onClick = {
                            if (index != currentTypeIndex) {
                                val newConfig = when (index) {
                                    0 -> McpServerConfig.StreamableHTTPServer(
                                        id = config.id,
                                        commonOptions = config.commonOptions,
                                        url = when (config) {
                                            is McpServerConfig.SseTransportServer -> config.url
                                            is McpServerConfig.StreamableHTTPServer -> config.url
                                            is McpServerConfig.StdioServer -> ""
                                        }
                                    )

                                    1 -> McpServerConfig.SseTransportServer(
                                        id = config.id,
                                        commonOptions = config.commonOptions,
                                        url = when (config) {
                                            is McpServerConfig.SseTransportServer -> config.url
                                            is McpServerConfig.StreamableHTTPServer -> config.url
                                            is McpServerConfig.StdioServer -> ""
                                        }
                                    )

                                    2 -> McpServerConfig.StdioServer(
                                        id = config.id,
                                        commonOptions = config.commonOptions,
                                    )

                                    else -> config
                                }
                                update(newConfig)
                            }
                        },
                        label = {
                            Text(
                                text = type,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }
        }

        if (config is McpServerConfig.StdioServer) {
            McpStdioConfigure(config = config, update = update)
            HorizontalDivider()
        }

        if (config !is McpServerConfig.StdioServer) {
            // 服务器地址配置

        FormItem(
            label = {
                Text(stringResource(R.string.setting_mcp_page_server_url))
            },
            description = {
                Text(
                    when (config) {
                        is McpServerConfig.SseTransportServer -> stringResource(R.string.setting_mcp_page_sse_url_desc)
                        is McpServerConfig.StreamableHTTPServer -> stringResource(R.string.setting_mcp_page_streamable_http_url_desc)
                        is McpServerConfig.StdioServer -> ""
                    }
                )
            }
        ) {
            OutlinedTextField(
                value = when (config) {
                    is McpServerConfig.SseTransportServer -> config.url
                    is McpServerConfig.StreamableHTTPServer -> config.url
                    is McpServerConfig.StdioServer -> ""
                },
                onValueChange = { url ->
                    update(
                        when (config) {
                            is McpServerConfig.SseTransportServer -> config.copy(url = url)
                            is McpServerConfig.StreamableHTTPServer -> config.copy(url = url)
                            is McpServerConfig.StdioServer -> config
                        }
                    )
                },
                label = { Text(stringResource(R.string.setting_mcp_page_url_label)) },
                modifier = Modifier.fillMaxWidth(),
                placeholder = {
                    Text(
                        when (config) {
                            is McpServerConfig.SseTransportServer -> stringResource(R.string.setting_mcp_page_sse_url_placeholder)
                            is McpServerConfig.StreamableHTTPServer -> stringResource(R.string.setting_mcp_page_streamable_http_url_placeholder)
                            is McpServerConfig.StdioServer -> ""
                        }
                    )
                }
            )
        }

        HorizontalDivider()
        }

        if (config !is McpServerConfig.StdioServer) {
        // 请求头配置
        FormItem(
            label = {
                Text(stringResource(R.string.setting_mcp_page_custom_headers))
            },
            description = {
                Text(stringResource(R.string.setting_mcp_page_custom_headers_desc))
            }
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                config.commonOptions.headers.forEachIndexed { index, header ->
                    var headerName by remember(header.first) { mutableStateOf(header.first) }
                    var headerValue by remember(header.second) { mutableStateOf(header.second) }
                    var headerValueVisible by rememberSaveable { mutableStateOf(false) }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            OutlinedTextField(
                                value = headerName,
                                onValueChange = {
                                    headerName = it
                                    val updatedHeaders =
                                        config.commonOptions.headers.toMutableList()
                                    updatedHeaders[index] =
                                        it.trim() to updatedHeaders[index].second
                                    update(
                                        when (config) {
                                            is McpServerConfig.SseTransportServer -> config.copy(
                                                commonOptions = config.commonOptions.copy(headers = updatedHeaders)
                                            )

                                            is McpServerConfig.StreamableHTTPServer -> config.copy(
                                                commonOptions = config.commonOptions.copy(headers = updatedHeaders)
                                            )

                                            is McpServerConfig.StdioServer -> config
                                        }
                                    )
                                },
                                label = { Text(stringResource(R.string.setting_mcp_page_header_name)) },
                                modifier = Modifier.fillMaxWidth(),
                                placeholder = { Text(stringResource(R.string.setting_mcp_page_header_name_placeholder)) }
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = headerValue,
                                onValueChange = {
                                    headerValue = it
                                    val updatedHeaders =
                                        config.commonOptions.headers.toMutableList()
                                    updatedHeaders[index] = updatedHeaders[index].first to it.trim()
                                    update(
                                        when (config) {
                                            is McpServerConfig.SseTransportServer -> config.copy(
                                                commonOptions = config.commonOptions.copy(headers = updatedHeaders)
                                            )

                                            is McpServerConfig.StreamableHTTPServer -> config.copy(
                                                commonOptions = config.commonOptions.copy(headers = updatedHeaders)
                                            )

                                            is McpServerConfig.StdioServer -> config
                                        }
                                    )
                                },
                                label = { Text(stringResource(R.string.setting_mcp_page_header_value)) },
                                modifier = Modifier.fillMaxWidth(),
                                visualTransformation = if (headerValueVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    IconButton(onClick = { headerValueVisible = !headerValueVisible }) {
                                        Icon(
                                            if (headerValueVisible) HugeIcons.ViewOff else HugeIcons.View,
                                            contentDescription = null
                                        )
                                    }
                                },
                                placeholder = { Text(stringResource(R.string.setting_mcp_page_header_value_placeholder)) }
                            )
                        }
                        IconButton(onClick = {
                            val updatedHeaders = config.commonOptions.headers.toMutableList()
                            updatedHeaders.removeAt(index)
                            update(
                                when (config) {
                                    is McpServerConfig.SseTransportServer -> config.copy(
                                        commonOptions = config.commonOptions.copy(headers = updatedHeaders)
                                    )

                                    is McpServerConfig.StreamableHTTPServer -> config.copy(
                                        commonOptions = config.commonOptions.copy(headers = updatedHeaders)
                                    )

                                    is McpServerConfig.StdioServer -> config
                                }
                            )
                        }) {
                            Icon(
                                HugeIcons.Delete01,
                                contentDescription = stringResource(R.string.setting_mcp_page_delete_header)
                            )
                        }
                    }
                }

                Button(
                    onClick = {
                        val updatedHeaders = config.commonOptions.headers.toMutableList()
                        updatedHeaders.add("" to "")
                        update(
                            when (config) {
                                is McpServerConfig.SseTransportServer -> config.copy(
                                    commonOptions = config.commonOptions.copy(headers = updatedHeaders)
                                )

                                is McpServerConfig.StreamableHTTPServer -> config.copy(
                                    commonOptions = config.commonOptions.copy(headers = updatedHeaders)
                                )

                                is McpServerConfig.StdioServer -> config
                            }
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        HugeIcons.Add01,
                        contentDescription = stringResource(R.string.setting_mcp_page_add_header)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.setting_mcp_page_add_header))
                }
            }
        }
        }
    }
}

@Composable
private fun McpToolsConfigure(
    config: McpServerConfig,
    onToolChange: (McpTool) -> Unit,
) {
    val mcpManager = koinInject<McpManager>()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (mcpManager.getClient(config) == null) {
            item {
                Text(stringResource(R.string.setting_mcp_page_tools_unavailable_message))
            }
        }
        items(config.commonOptions.tools) { tool ->
            McpToolCard(
                tool = tool,
                onExposureChange = { onToolChange(tool.withExposure(it)) },
                onNeedsApprovalChange = { onToolChange(tool.copy(needsApproval = it)) },
            )
        }
    }
}

@Composable
private fun McpToolCard(
    tool: McpTool,
    onExposureChange: (McpExposure) -> Unit,
    onNeedsApprovalChange: (Boolean) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Card(
        colors = CardDefaults.cardColors(
            containerColor = CustomColors.listItemColors.containerColor
        )
    ) {
        Column(
            modifier = Modifier
                .animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())
                .fillMaxWidth()
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // 第一行：工具名称 + 展开/收起
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = tool.name,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        if (expanded) HugeIcons.ArrowUp01 else HugeIcons.ArrowDown01,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            // 第二行：需要审批 + 三态（彻底关闭 / 隐藏 / 对 AI 开放）
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(0.45f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.setting_mcp_page_needs_approval),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                    )
                    Switch(
                        checked = tool.needsApproval,
                        onCheckedChange = onNeedsApprovalChange,
                        size = SwitchSize.Small
                    )
                }
                McpExposureSelector(
                    exposure = tool.exposure,
                    onExposureChange = onExposureChange,
                    modifier = Modifier.weight(0.55f),
                )
            }
            // 展开后显示描述和参数
            if (expanded) {
                // 描述
                if (!tool.description.isNullOrBlank()) {
                    Text(
                        text = tool.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                    )
                }
                // 参数标签
                tool.inputSchema?.let { it as? InputSchema.Obj }?.let { schema ->
                    if (schema.properties.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            schema.properties.forEach { (key, _) ->
                                Tag(
                                    type = if (schema.required?.contains(key) == true) TagType.INFO else TagType.DEFAULT
                                ) {
                                    Text(
                                        text = key,
                                        style = MaterialTheme.typography.bodySmall,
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

@Composable
private fun McpStdioConfigure(
    config: McpServerConfig.StdioServer,
    update: (McpServerConfig) -> Unit,
) {
    val workspaceRepository = koinInject<WorkspaceRepository>()
    val workspaces by workspaceRepository.listFlow().collectAsStateWithLifecycle(emptyList<WorkspaceEntity>())
    val localWorkspaces = workspaces.filter {
        it.capabilities().rootfs && it.shellStatus == WorkspaceShellStatus.READY.name
    }
    val systemApi = config.workspaceId.isBlank()
    // 附加组输入框使用本地文本状态：如果直接绑到解析后的 List，用户输入逗号后
    // 会被立即规范化回 "3003" 而无法继续输入第二个组。
    var groupsText by remember(config.id) {
        mutableStateOf(config.processOptions.runAsGroups.joinToString(","))
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FormItem(
            label = { Text(stringResource(R.string.setting_mcp_page_stdio_workspace)) },
            description = { Text(stringResource(R.string.setting_mcp_page_stdio_workspace_desc)) },
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FilterChip(
                    selected = systemApi,
                    onClick = { update(config.copy(workspaceId = "")) },
                    label = { Text(stringResource(R.string.setting_mcp_page_stdio_workspace_system)) },
                )
                localWorkspaces.forEach { workspace ->
                    FilterChip(
                        selected = config.workspaceId == workspace.id,
                        onClick = { update(config.copy(workspaceId = workspace.id)) },
                        label = { Text(workspace.name) },
                    )
                }
            }
            if (localWorkspaces.isEmpty()) {
                Text(
                    text = stringResource(R.string.setting_mcp_page_stdio_workspace_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        FormItem(
            label = { Text(stringResource(R.string.setting_mcp_page_stdio_command)) },
            description = {
                Text(
                    stringResource(
                        if (systemApi) R.string.setting_mcp_page_stdio_command_desc_system
                        else R.string.setting_mcp_page_stdio_command_desc
                    )
                )
            },
        ) {
            OutlinedTextField(
                value = config.command,
                onValueChange = { update(config.copy(command = it)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.setting_mcp_page_stdio_command)) },
                placeholder = {
                    Text(
                        if (systemApi) "node /sdcard/mcp-server.js"
                        else "node /workspace/server/index.js"
                    )
                },
                maxLines = 4,
            )
        }

        FormItem(
            label = { Text(stringResource(R.string.setting_mcp_page_stdio_cwd)) },
            description = {
                Text(
                    stringResource(
                        if (systemApi) R.string.setting_mcp_page_stdio_cwd_desc_system
                        else R.string.setting_mcp_page_stdio_cwd_desc
                    )
                )
            },
        ) {
            OutlinedTextField(
                value = config.cwd,
                onValueChange = { update(config.copy(cwd = it)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.setting_mcp_page_stdio_cwd)) },
                placeholder = { Text(if (systemApi) "留空即可" else "server") },
            )
        }

        if (systemApi) {
            HorizontalDivider()

            FormItem(
                label = { Text(stringResource(R.string.setting_mcp_page_stdio_root_title)) },
                description = { Text(stringResource(R.string.setting_mcp_page_stdio_root_desc)) },
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.setting_mcp_page_stdio_root_switch),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = config.processOptions.runAsRoot,
                        onCheckedChange = { checked ->
                            update(
                                config.copy(
                                    processOptions = config.processOptions.copy(runAsRoot = checked)
                                )
                            )
                        },
                    )
                }
            }

            if (config.processOptions.runAsRoot) {
                OutlinedTextField(
                    value = config.processOptions.runAsUid?.toString().orEmpty(),
                    onValueChange = { value ->
                        update(
                            config.copy(
                                processOptions = config.processOptions.copy(
                                    runAsUid = value.trim().takeIf { it.isNotEmpty() }?.toIntOrNull(),
                                )
                            )
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.setting_mcp_page_stdio_custom_uid)) },
                    placeholder = { Text("留空 = root / 使用 su 参数") },
                    supportingText = {
                        Text(stringResource(R.string.setting_mcp_page_stdio_custom_uid_desc))
                    },
                    singleLine = true,
                )

                if (config.processOptions.runAsUid == null) {
                    OutlinedTextField(
                        value = config.processOptions.suArguments,
                        onValueChange = { value ->
                            update(
                                config.copy(
                                    processOptions = config.processOptions.copy(suArguments = value)
                                )
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.setting_mcp_page_stdio_su_args)) },
                        placeholder = { Text("-G 3003 -G 9997 10330") },
                        supportingText = {
                            Text(stringResource(R.string.setting_mcp_page_stdio_su_args_desc))
                        },
                        maxLines = 3,
                    )
                } else {
                    OutlinedTextField(
                        value = config.processOptions.runAsGid?.toString().orEmpty(),
                        onValueChange = { value ->
                            update(
                                config.copy(
                                    processOptions = config.processOptions.copy(
                                        runAsGid = value.trim().takeIf { it.isNotEmpty() }?.toIntOrNull(),
                                    )
                                )
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.setting_mcp_page_stdio_custom_gid)) },
                        placeholder = { Text("留空 = 与 UID 相同") },
                        singleLine = true,
                    )

                    OutlinedTextField(
                        value = groupsText,
                        onValueChange = { value ->
                            groupsText = value
                            update(
                                config.copy(
                                    processOptions = config.processOptions.copy(
                                        runAsGroups = value.split(',')
                                            .mapNotNull { it.trim().toIntOrNull() }
                                            .distinct(),
                                    )
                                )
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.setting_mcp_page_stdio_custom_groups)) },
                        placeholder = { Text("3003,9997") },
                        singleLine = true,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.setting_mcp_page_stdio_grant_dac),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = stringResource(R.string.setting_mcp_page_stdio_grant_dac_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = config.processOptions.grantDacAccess,
                            onCheckedChange = { checked ->
                                update(
                                    config.copy(
                                        processOptions = config.processOptions.copy(grantDacAccess = checked)
                                    )
                                )
                            },
                        )
                    }
                }

                OutlinedTextField(
                    value = config.processOptions.mountNamespacePid.toString(),
                    onValueChange = { value ->
                        value.toIntOrNull()
                            ?.takeIf { it >= 0 }
                            ?.let { pid ->
                                update(
                                    config.copy(
                                        processOptions = config.processOptions.copy(
                                            mountNamespacePid = pid,
                                        )
                                    )
                                )
                            }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.setting_mcp_page_stdio_namespace_pid)) },
                    placeholder = { Text("1") },
                    supportingText = {
                        Text(stringResource(R.string.setting_mcp_page_stdio_namespace_pid_desc))
                    },
                    singleLine = true,
                )
            }
        }
    }
}

@Composable
private fun McpExposureSelector(
    exposure: McpExposure,
    onExposureChange: (McpExposure) -> Unit,
    modifier: Modifier = Modifier,
) {
    SingleChoiceSegmentedButtonRow(modifier = modifier) {
        McpExposure.entries.forEachIndexed { index, value ->
            SegmentedButton(
                selected = exposure == value,
                onClick = { onExposureChange(value) },
                shape = SegmentedButtonDefaults.itemShape(index, McpExposure.entries.size),
            ) {
                Text(
                    text = stringResource(
                        when (value) {
                            McpExposure.DISABLED -> R.string.mcp_exposure_disabled
                            McpExposure.HIDDEN -> R.string.mcp_exposure_hidden
                            McpExposure.EXPOSED -> R.string.mcp_exposure_exposed
                        }
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun isValidMcpName(name: String): Boolean {
    return name.isEmpty() || name.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }
}
