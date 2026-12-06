package me.rerere.rikkahub.ui.pages.anonymous

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.ai.provider.ModelType
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Settings02
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.mcp.McpServerConfig
import me.rerere.rikkahub.data.ai.tools.local.LocalToolOption
import me.rerere.rikkahub.data.anonymous.AnonymousHostConfig
import me.rerere.rikkahub.data.anonymous.AnonymousModelPreset
import me.rerere.rikkahub.data.anonymous.AnonymousPromptPreset
import me.rerere.rikkahub.data.anonymous.AnonymousToolPreset
import me.rerere.rikkahub.data.anonymous.anonymousHostConfigFor
import me.rerere.rikkahub.data.anonymous.capabilitySummary
import me.rerere.rikkahub.data.anonymous.fromAssistant
import me.rerere.rikkahub.data.anonymous.withDefaultsFromAssistant
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.datastore.findModelById
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.data.skills.SkillManager
import me.rerere.rikkahub.data.skills.SkillMetadata
import me.rerere.rikkahub.ui.components.ai.ModelField
import me.rerere.rikkahub.ui.components.ai.ModelListSheet
import me.rerere.rikkahub.ui.components.ai.rememberModelListState
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupScope
import me.rerere.rikkahub.ui.components.ui.switchItem
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.ui.toast.ToastType
import org.koin.compose.koinInject
import kotlin.uuid.Uuid

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnonymousHostSettingsPage(hostId: String) {
    val hostUuid = remember(hostId) { Uuid.parse(hostId) }
    val repo: ConversationRepository = koinInject()
    val settingsStore: SettingsStore = koinInject()
    val skillManager: SkillManager = koinInject()
    val settings by settingsStore.settingsFlow.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val toaster = LocalToaster.current
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    var host by remember { mutableStateOf<Conversation?>(null) }
    var config by remember { mutableStateOf<AnonymousHostConfig?>(null) }
    var saving by remember { mutableStateOf(false) }
    var showDefaultConfig by remember { mutableStateOf(false) }
    var editingModelPreset by remember { mutableStateOf<AnonymousModelPreset?>(null) }
    var editingToolPreset by remember { mutableStateOf<AnonymousToolPreset?>(null) }
    var editingPromptPreset by remember { mutableStateOf<AnonymousPromptPreset?>(null) }

    LaunchedEffect(hostUuid, settings) {
        if (config != null) return@LaunchedEffect
        if (settings.init) return@LaunchedEffect
        val loadedHost = repo.getConversationById(hostUuid) ?: return@LaunchedEffect
        host = loadedHost
        val stored = settings.anonymousHostConfigFor(hostUuid)
        val assistant = settings.assistants.firstOrNull { it.id == loadedHost.assistantId }
        config = stored ?: assistant?.let {
            AnonymousHostConfig.fromAssistant(
                hostConversationId = hostUuid,
                assistant = it,
                fallbackModelId = settings.chatModelId,
            )
        }
    }

    val skills by produceState(initialValue = emptyList<SkillMetadata>(), hostUuid) {
        value = withContext(Dispatchers.IO) {
            runCatching { skillManager.listSkills() }.getOrDefault(emptyList())
        }
    }

    fun updateConfig(transform: (AnonymousHostConfig) -> AnonymousHostConfig) {
        config = config?.let { transform(it).copy(updatedAt = System.currentTimeMillis()) }
    }

    fun save() {
        val current = config ?: return
        saving = true
        scope.launch {
            runCatching {
                settingsStore.update { latest ->
                    val exists = latest.anonymousHostConfigs.any { it.hostConversationId == hostUuid }
                    latest.copy(
                        anonymousHostConfigs = if (exists) {
                            latest.anonymousHostConfigs.map {
                                if (it.hostConversationId == hostUuid) current else it
                            }
                        } else {
                            latest.anonymousHostConfigs + current
                        }
                    )
                }
            }.onSuccess {
                toaster.show("子代理初始化设置已保存")
            }.onFailure {
                toaster.show(it.message ?: "保存失败", type = ToastType.Error)
            }
            saving = false
        }
    }

    val modelListState = rememberModelListState(
        modelId = config?.defaultModelId,
        providers = settings.providers,
        type = ModelType.CHAT,
    )
    ModelListSheet(
        state = modelListState,
        onSelect = { model -> updateConfig { it.copy(defaultModelId = model.id) } },
    )

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = {
                    Column {
                        Text("子代理初始化")
                        host?.let { Text("宿主：${it.title}", style = MaterialTheme.typography.labelSmall) }
                    }
                },
                navigationIcon = { BackButton() },
                actions = {
                    TextButton(onClick = ::save, enabled = config != null && !saving) {
                        Text(if (saving) "保存中…" else "保存")
                    }
                },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors,
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        val currentConfig = config
        val currentHost = host
        if (currentConfig == null || currentHost == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(16.dp),
            ) {
                Text("正在加载配置…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(innerPadding)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionTitle("宿主配置")
            CardGroup {
                item(
                    onClick = { showDefaultConfig = true },
                    headlineContent = { Text("默认配置") },
                    supportingContent = {
                        Text(
                            text = defaultSummary(currentConfig, settings),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    trailingContent = {
                        Icon(HugeIcons.ArrowRight01, contentDescription = "打开默认配置")
                    },
                )
                switchItem(
                    checked = currentConfig.aiCustomizationEnabled,
                    onCheckedChange = { enabled ->
                        updateConfig { it.copy(aiCustomizationEnabled = enabled) }
                    },
                    headlineContent = { Text("允许 AI 挑选预设") },
                    supportingContent = {
                        Text(
                            text = if (currentConfig.aiCustomizationEnabled) {
                                "宿主 AI 可以在下列预设中选择；未选中时使用默认配置"
                            } else {
                                "严格使用默认配置；预设保留但宿主 AI 不能选择"
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }

            ModelPresetSection(
                presets = currentConfig.modelPresets,
                enabled = currentConfig.aiCustomizationEnabled,
                onAdd = { editingModelPreset = AnonymousModelPreset() },
                onEdit = { editingModelPreset = it },
            )
            ToolPresetSection(
                presets = currentConfig.toolPresets,
                enabled = currentConfig.aiCustomizationEnabled,
                onAdd = { editingToolPreset = AnonymousToolPreset() },
                onEdit = { editingToolPreset = it },
            )
            PromptPresetSection(
                presets = currentConfig.promptPresets,
                enabled = currentConfig.aiCustomizationEnabled,
                onAdd = { editingPromptPreset = AnonymousPromptPreset() },
                onEdit = { editingPromptPreset = it },
            )
        }
    }

    val defaultConfig = config
    val defaultHost = host
    if (showDefaultConfig && defaultConfig != null && defaultHost != null) {
        ModalBottomSheet(
            onDismissRequest = { showDefaultConfig = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxHeight(0.94f)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp)
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "默认配置",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { showDefaultConfig = false }) { Text("完成") }
                }
                DefaultModelCard(
                    modelListState = modelListState,
                    onCopyFromAssistant = {
                        val assistant = settings.assistants.firstOrNull { it.id == defaultHost.assistantId }
                        if (assistant != null) {
                            updateConfig { it.withDefaultsFromAssistant(assistant, settings.chatModelId) }
                        } else {
                            toaster.show("找不到宿主所属助手", type = ToastType.Error)
                        }
                    },
                )
                DefaultLocalToolsCard(config = defaultConfig, onUpdate = ::updateConfig)
                DefaultMcpCard(
                    config = defaultConfig,
                    mcpServers = settings.mcpServers,
                    onUpdate = ::updateConfig,
                )
                DefaultSkillsCard(
                    config = defaultConfig,
                    skills = skills,
                    onUpdate = ::updateConfig,
                )
                DefaultPromptCard(config = defaultConfig, onUpdate = ::updateConfig)
                DefaultGenerationCard(config = defaultConfig, onUpdate = ::updateConfig)
            }
        }
    }

    editingModelPreset?.let { initial ->
        ModelPresetDialog(
            initial = initial,
            settings = settings,
            onDismiss = { editingModelPreset = null },
            onSave = { preset ->
                updateConfig { current ->
                    current.copy(modelPresets = current.modelPresets.toMutableList().apply { upsert(preset) })
                }
                editingModelPreset = null
            },
        )
    }
    editingToolPreset?.let { initial ->
        ToolPresetDialog(
            initial = initial,
            settings = settings,
            skills = skills,
            onDismiss = { editingToolPreset = null },
            onSave = { preset ->
                updateConfig { current ->
                    current.copy(toolPresets = current.toolPresets.toMutableList().apply { upsert(preset) })
                }
                editingToolPreset = null
            },
        )
    }
    editingPromptPreset?.let { initial ->
        PromptPresetDialog(
            initial = initial,
            onDismiss = { editingPromptPreset = null },
            onSave = { preset ->
                updateConfig { current ->
                    current.copy(promptPresets = current.promptPresets.toMutableList().apply { upsert(preset) })
                }
                editingPromptPreset = null
            },
        )
    }
}

private fun defaultSummary(config: AnonymousHostConfig, settings: Settings): String {
    val modelName = config.defaultModelId
        ?.let { settings.findModelById(it)?.displayName }
        ?: "未选择模型"
    return buildString {
        append(modelName)
        append(" · ")
        append("${config.defaultLocalTools.size} 个本地工具")
        append(" · ")
        append("${config.defaultMcpServers.size} 个 MCP")
        append(" · ")
        append("${config.defaultSkills.size} 个 Skill")
    }
}

@Composable
private fun SectionTitle(text: String, inactive: Boolean = false) {
    Text(
        text = if (inactive) "$text · AI 不可选择" else text,
        style = MaterialTheme.typography.titleSmall,
        color = if (inactive) {
            MaterialTheme.colorScheme.onSurfaceVariant
        } else {
            MaterialTheme.colorScheme.primary
        },
        modifier = Modifier.padding(start = 4.dp, top = 4.dp),
    )
}

@Composable
private fun DefaultModelCard(
    modelListState: me.rerere.rikkahub.ui.components.ai.ModelListState,
    onCopyFromAssistant: () -> Unit,
) {
    CardGroup {
        item(
            onClick = { modelListState.open() },
            headlineContent = { Text("模型") },
            supportingContent = {
                Text(
                    text = modelListState.currentModel?.displayName ?: "未选择模型",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            trailingContent = { Icon(HugeIcons.ArrowRight01, contentDescription = "选择模型") },
        )
        item(
            onClick = onCopyFromAssistant,
            headlineContent = { Text("从所属助手复制默认值") },
            supportingContent = {
                Text(
                    text = "只刷新默认配置，保留 AI 开关、预设目录和现有子会话",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
        )
    }
}

@Composable
private fun DefaultLocalToolsCard(
    config: AnonymousHostConfig,
    onUpdate: ((AnonymousHostConfig) -> AnonymousHostConfig) -> Unit,
) {
    SectionTitle("本地工具")
    CardGroup {
        localToolItems(
            selected = config.defaultLocalTools,
            onChange = { tools -> onUpdate { it.copy(defaultLocalTools = tools) } },
        )
    }
}

@Composable
private fun DefaultMcpCard(
    config: AnonymousHostConfig,
    mcpServers: List<McpServerConfig>,
    onUpdate: ((AnonymousHostConfig) -> AnonymousHostConfig) -> Unit,
) {
    SectionTitle("MCP 服务器")
    if (mcpServers.isEmpty()) {
        EmptyHint("尚未配置 MCP 服务器")
    } else {
        CardGroup {
            mcpServers.forEach { server ->
                switchItem(
                    checked = server.id in config.defaultMcpServers,
                    onCheckedChange = { checked ->
                        onUpdate { current ->
                            current.copy(
                                defaultMcpServers = if (checked) {
                                    current.defaultMcpServers + server.id
                                } else {
                                    current.defaultMcpServers - server.id
                                }
                            )
                        }
                    },
                    headlineContent = { Text(server.displayName()) },
                    supportingContent = {
                        Text(
                            text = server.transportLabel(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun DefaultSkillsCard(
    config: AnonymousHostConfig,
    skills: List<SkillMetadata>,
    onUpdate: ((AnonymousHostConfig) -> AnonymousHostConfig) -> Unit,
) {
    SectionTitle("Skills")
    if (skills.isEmpty()) {
        EmptyHint("没有可用的 Skill")
    } else {
        CardGroup {
            skills.forEach { skill ->
                switchItem(
                    checked = skill.name in config.defaultSkills,
                    onCheckedChange = { checked ->
                        onUpdate { current ->
                            current.copy(
                                defaultSkills = if (checked) {
                                    current.defaultSkills + skill.name
                                } else {
                                    current.defaultSkills - skill.name
                                }
                            )
                        }
                    },
                    headlineContent = { Text(skill.name) },
                    supportingContent = {
                        Text(
                            text = skill.description,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun DefaultPromptCard(
    config: AnonymousHostConfig,
    onUpdate: ((AnonymousHostConfig) -> AnonymousHostConfig) -> Unit,
) {
    SectionTitle("系统提示词")
    CardGroup {
        formItem(
            headlineContent = { Text("默认系统提示词") },
            supportingContent = {
                Text(
                    text = "留空时使用空提示词，不回退到助手",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
        ) {
            OutlinedTextField(
                value = config.defaultSystemPrompt,
                onValueChange = { text -> onUpdate { it.copy(defaultSystemPrompt = text) } },
                modifier = Modifier.fillMaxWidth(),
                minLines = 4,
                maxLines = 10,
            )
        }
    }
}

@Composable
private fun DefaultGenerationCard(
    config: AnonymousHostConfig,
    onUpdate: ((AnonymousHostConfig) -> AnonymousHostConfig) -> Unit,
) {
    SectionTitle("生成参数")
    CardGroup {
        formItem(
            headlineContent = { Text("温度") },
            supportingContent = { Text("留空则继承宿主所属助手；0 - 2") },
            trailingContent = {
                Switch(
                    checked = config.defaultTemperature != null,
                    onCheckedChange = { enabled ->
                        onUpdate { it.copy(defaultTemperature = if (enabled) 1.0f else null) }
                    },
                )
            },
        ) {
            AnimatedVisibility(
                visible = config.defaultTemperature != null,
                enter = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) +
                fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
            exit = shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()) +
                fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
            ) {
                NumberField(
                    value = config.defaultTemperature?.toString().orEmpty(),
                    range = 0f..2f,
                    onValueChange = { value -> onUpdate { it.copy(defaultTemperature = value) } },
                )
            }
        }
        formItem(
            headlineContent = { Text("Top P") },
            supportingContent = { Text("留空则继承宿主所属助手；0 - 1") },
            trailingContent = {
                Switch(
                    checked = config.defaultTopP != null,
                    onCheckedChange = { enabled ->
                        onUpdate { it.copy(defaultTopP = if (enabled) 1.0f else null) }
                    },
                )
            },
        ) {
            AnimatedVisibility(
                visible = config.defaultTopP != null,
                enter = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) +
                fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
            exit = shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()) +
                fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
            ) {
                NumberField(
                    value = config.defaultTopP?.toString().orEmpty(),
                    range = 0f..1f,
                    onValueChange = { value -> onUpdate { it.copy(defaultTopP = value) } },
                )
            }
        }
        item(
            headlineContent = { Text("流式输出") },
            supportingContent = { Text("留空则跟随供应商设置") },
            trailingContent = {
                Switch(
                    checked = config.defaultStreamOutput ?: true,
                    onCheckedChange = { enabled -> onUpdate { it.copy(defaultStreamOutput = enabled) } },
                )
            },
        )
        formItem(
            headlineContent = { Text("上下文消息条数") },
            supportingContent = { Text("留空则继承宿主所属助手；0 表示不限制") },
        ) {
            OutlinedTextField(
                value = config.defaultContextLimit?.toString().orEmpty(),
                onValueChange = { text ->
                    onUpdate {
                        it.copy(
                            defaultContextLimit = text.toIntOrNull()?.takeIf { n -> n >= 0 },
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                placeholder = { Text("跟随宿主助手") },
            )
        }
        item(
            headlineContent = { Text("网页搜索") },
            supportingContent = { Text("默认是否允许网页搜索工具") },
            trailingContent = {
                Switch(
                    checked = config.defaultEnableWebSearch,
                    onCheckedChange = { enabled -> onUpdate { it.copy(defaultEnableWebSearch = enabled) } },
                )
            },
        )
    }
}

@Composable
private fun ModelPresetSection(
    presets: List<AnonymousModelPreset>,
    enabled: Boolean,
    onAdd: () -> Unit,
    onEdit: (AnonymousModelPreset) -> Unit,
) {
    SectionTitle("模型预设", inactive = !enabled)
    CardGroup {
        if (presets.isEmpty()) {
            item(headlineContent = { Text("还没有模型预设") })
        } else {
            presets.forEach { preset ->
                item(
                    onClick = { onEdit(preset) },
                    headlineContent = { Text(preset.name.ifBlank { "未命名模型预设" }) },
                    supportingContent = {
                        Text(
                            text = presetRowDetail(preset.description, preset.enabled),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    trailingContent = { Icon(HugeIcons.ArrowRight01, contentDescription = "编辑") },
                )
            }
        }
        item(onClick = onAdd, headlineContent = { Text("+ 新建模型预设") })
    }
}

@Composable
private fun ToolPresetSection(
    presets: List<AnonymousToolPreset>,
    enabled: Boolean,
    onAdd: () -> Unit,
    onEdit: (AnonymousToolPreset) -> Unit,
) {
    SectionTitle("工具预设", inactive = !enabled)
    CardGroup {
        if (presets.isEmpty()) {
            item(headlineContent = { Text("还没有工具预设") })
        } else {
            presets.forEach { preset ->
                item(
                    onClick = { onEdit(preset) },
                    headlineContent = { Text(preset.name.ifBlank { "未命名工具预设" }) },
                    supportingContent = {
                        Text(
                            text = presetRowDetail(preset.description, preset.enabled),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    trailingContent = { Icon(HugeIcons.ArrowRight01, contentDescription = "编辑") },
                )
            }
        }
        item(onClick = onAdd, headlineContent = { Text("+ 新建工具预设") })
    }
}

@Composable
private fun PromptPresetSection(
    presets: List<AnonymousPromptPreset>,
    enabled: Boolean,
    onAdd: () -> Unit,
    onEdit: (AnonymousPromptPreset) -> Unit,
) {
    SectionTitle("提示词预设", inactive = !enabled)
    CardGroup {
        if (presets.isEmpty()) {
            item(headlineContent = { Text("还没有提示词预设") })
        } else {
            presets.forEach { preset ->
                item(
                    onClick = { onEdit(preset) },
                    headlineContent = { Text(preset.name.ifBlank { "未命名提示词预设" }) },
                    supportingContent = {
                        Text(
                            text = presetRowDetail(preset.description, preset.enabled),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    trailingContent = { Icon(HugeIcons.ArrowRight01, contentDescription = "编辑") },
                )
            }
        }
        item(onClick = onAdd, headlineContent = { Text("+ 新建提示词预设") })
    }
}

private fun presetRowDetail(description: String, enabled: Boolean): String =
    listOfNotNull(
        description.takeIf { it.isNotBlank() },
        "已停用".takeIf { !enabled },
    ).joinToString(" · ").ifBlank { " " }

@Composable
private fun EmptyHint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

private fun CardGroupScope.localToolItems(
    selected: List<LocalToolOption>,
    onChange: (List<LocalToolOption>) -> Unit,
) {
    LOCAL_TOOL_OPTIONS.forEach { option ->
        switchItem(
            checked = option in selected,
            onCheckedChange = { checked ->
                onChange(
                    if (checked) {
                        if (option in selected) selected else selected + option
                    } else {
                        selected - option
                    }
                )
            },
            headlineContent = { Text(localToolLabel(option)) },
            supportingContent = {
                Text(
                    text = localToolDescription(option),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
        )
    }
}

private val LOCAL_TOOL_OPTIONS = listOf(
    LocalToolOption.TimeInfo,
    LocalToolOption.JavascriptEngine,
    LocalToolOption.Clipboard,
    LocalToolOption.Tts,
    LocalToolOption.AskUser,
    LocalToolOption.ScreenTime,
    LocalToolOption.Calendar,
    LocalToolOption.ChartDisplay,
    LocalToolOption.PhoneUse,
)

private fun localToolLabel(option: LocalToolOption): String = when (option) {
    LocalToolOption.JavascriptEngine -> "JavaScript 引擎"
    LocalToolOption.TimeInfo -> "时间信息"
    LocalToolOption.Clipboard -> "剪贴板"
    LocalToolOption.Tts -> "文字转语音"
    LocalToolOption.AskUser -> "询问用户"
    LocalToolOption.ScreenTime -> "屏幕时间"
    LocalToolOption.Calendar -> "日历"
    LocalToolOption.ChartDisplay -> "图表显示"
    LocalToolOption.PhoneUse -> "Phone Use"
    LocalToolOption.SessionPool -> "Session Pool"
    LocalToolOption.DiffusionMode -> "Diffusion Mode"
}

private fun localToolDescription(option: LocalToolOption): String = when (option) {
    LocalToolOption.JavascriptEngine -> "使用 QuickJS 执行 JavaScript 代码"
    LocalToolOption.TimeInfo -> "读取当前日期、星期、时间和时区"
    LocalToolOption.Clipboard -> "读取或写入设备剪贴板纯文本"
    LocalToolOption.Tts -> "让 AI 使用 TTS 朗读文本"
    LocalToolOption.AskUser -> "向用户提问并等待回答"
    LocalToolOption.ScreenTime -> "读取应用使用时长统计"
    LocalToolOption.Calendar -> "查询或创建日历事件"
    LocalToolOption.ChartDisplay -> "生成并展示图表"
    LocalToolOption.PhoneUse -> "通过无障碍操作手机界面"
    LocalToolOption.SessionPool -> "会话池工具"
    LocalToolOption.DiffusionMode -> "扩散模式隐藏工具"
}

private fun McpServerConfig.displayName(): String =
    commonOptions.name.ifBlank { id.toString() }

private fun McpServerConfig.transportLabel(): String = when (this) {
    is McpServerConfig.SseTransportServer -> "SSE MCP 服务器"
    is McpServerConfig.StreamableHTTPServer -> "Streamable HTTP MCP 服务器"
    is McpServerConfig.StdioServer -> "Stdio MCP 服务器"
}

@Composable
private fun NumberField(
    value: String,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float?) -> Unit,
) {
    var input by remember { mutableStateOf(value) }
    val parsed = input.toFloatOrNull()
    OutlinedTextField(
        value = input,
        onValueChange = {
            input = it
            parsedValueOrNull(it, range)?.let(onValueChange)
        },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        isError = input.isNotEmpty() && (parsed == null || parsed !in range),
        supportingText = { Text("${range.start} - ${range.endInclusive}") },
    )
}

private fun parsedValueOrNull(text: String, range: ClosedFloatingPointRange<Float>): Float? =
    text.toFloatOrNull()?.takeIf { it in range }

@Composable
private fun ModelPresetDialog(
    initial: AnonymousModelPreset,
    settings: Settings,
    onDismiss: () -> Unit,
    onSave: (AnonymousModelPreset) -> Unit,
) {
    var name by remember(initial.id) { mutableStateOf(initial.name) }
    var description by remember(initial.id) { mutableStateOf(initial.description) }
    var enabled by remember(initial.id) { mutableStateOf(initial.enabled) }
    var modelId by remember(initial.id) { mutableStateOf(initial.modelId) }
    var temperature by remember(initial.id) { mutableStateOf(initial.temperature?.toString().orEmpty()) }
    var topP by remember(initial.id) { mutableStateOf(initial.topP?.toString().orEmpty()) }
    var contextLimit by remember(initial.id) { mutableStateOf(initial.contextMessageLimit?.toString().orEmpty()) }
    val modelListState = rememberModelListState(modelId, settings.providers, ModelType.CHAT)
    ModelListSheet(
        state = modelListState,
        onSelect = { model -> modelId = model.id },
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.name.isBlank()) "新建模型预设" else "编辑模型预设") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("名称") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("用途说明（宿主 AI 会据此判断）") },
                    minLines = 2,
                    maxLines = 4,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("启用")
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
                ModelField(model = modelListState.currentModel, onClick = { modelListState.open() })
                OutlinedTextField(
                    value = temperature,
                    onValueChange = { temperature = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("温度（留空跟随默认）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                OutlinedTextField(
                    value = topP,
                    onValueChange = { topP = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Top P（留空跟随默认）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                OutlinedTextField(
                    value = contextLimit,
                    onValueChange = { contextLimit = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("上下文消息条数（留空跟随默认）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        initial.copy(
                            name = name.trim(),
                            description = description.trim(),
                            enabled = enabled,
                            modelId = modelId,
                            temperature = temperature.toFloatOrNull()?.coerceIn(0f, 2f),
                            topP = topP.toFloatOrNull()?.coerceIn(0f, 1f),
                            contextMessageLimit = contextLimit.toIntOrNull()?.takeIf { it >= 0 },
                        )
                    )
                },
                enabled = name.isNotBlank() && description.isNotBlank() && modelId != null,
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun ToolPresetDialog(
    initial: AnonymousToolPreset,
    settings: Settings,
    skills: List<SkillMetadata>,
    onDismiss: () -> Unit,
    onSave: (AnonymousToolPreset) -> Unit,
) {
    var name by remember(initial.id) { mutableStateOf(initial.name) }
    var description by remember(initial.id) { mutableStateOf(initial.description) }
    var enabled by remember(initial.id) { mutableStateOf(initial.enabled) }
    var localTools by remember(initial.id) { mutableStateOf(initial.localTools) }
    var mcpServers by remember(initial.id) { mutableStateOf(initial.mcpServers) }
    var selectedSkills by remember(initial.id) { mutableStateOf(initial.skills) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.name.isBlank()) "新建工具预设" else "编辑工具预设") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("名称") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("用途说明（宿主 AI 会据此判断）") },
                    minLines = 2,
                    maxLines = 4,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("启用")
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
                Text("本地工具", style = MaterialTheme.typography.titleSmall)
                CardGroup {
                    localToolItems(selected = localTools, onChange = { localTools = it })
                }
                Text("MCP 服务器", style = MaterialTheme.typography.titleSmall)
                if (settings.mcpServers.isEmpty()) {
                    Text("未配置 MCP 服务器", style = MaterialTheme.typography.bodySmall)
                } else {
                    CardGroup {
                        settings.mcpServers.forEach { server ->
                            switchItem(
                                checked = server.id in mcpServers,
                                onCheckedChange = { checked ->
                                    mcpServers = if (checked) mcpServers + server.id else mcpServers - server.id
                                },
                                headlineContent = { Text(server.displayName()) },
                            )
                        }
                    }
                }
                Text("Skills", style = MaterialTheme.typography.titleSmall)
                if (skills.isEmpty()) {
                    Text("没有可用 Skill", style = MaterialTheme.typography.bodySmall)
                } else {
                    CardGroup {
                        skills.forEach { skill ->
                            switchItem(
                                checked = skill.name in selectedSkills,
                                onCheckedChange = { checked ->
                                    selectedSkills = if (checked) selectedSkills + skill.name else selectedSkills - skill.name
                                },
                                headlineContent = { Text(skill.name) },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        initial.copy(
                            name = name.trim(),
                            description = description.trim(),
                            enabled = enabled,
                            localTools = localTools,
                            mcpServers = mcpServers,
                            skills = selectedSkills,
                        )
                    )
                },
                enabled = name.isNotBlank() && description.isNotBlank(),
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun PromptPresetDialog(
    initial: AnonymousPromptPreset,
    onDismiss: () -> Unit,
    onSave: (AnonymousPromptPreset) -> Unit,
) {
    var name by remember(initial.id) { mutableStateOf(initial.name) }
    var description by remember(initial.id) { mutableStateOf(initial.description) }
    var enabled by remember(initial.id) { mutableStateOf(initial.enabled) }
    var systemPrompt by remember(initial.id) { mutableStateOf(initial.systemPrompt) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.name.isBlank()) "新建提示词预设" else "编辑提示词预设") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("名称") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("用途说明（宿主 AI 会据此判断）") },
                    minLines = 2,
                    maxLines = 4,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("启用")
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
                OutlinedTextField(
                    value = systemPrompt,
                    onValueChange = { systemPrompt = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("系统提示词（可留空）") },
                    minLines = 6,
                    maxLines = 12,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        initial.copy(
                            name = name.trim(),
                            description = description.trim(),
                            enabled = enabled,
                            systemPrompt = systemPrompt,
                        )
                    )
                },
                enabled = name.isNotBlank() && description.isNotBlank(),
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

private fun MutableList<AnonymousModelPreset>.upsert(preset: AnonymousModelPreset) {
    val index = indexOfFirst { it.id == preset.id }
    if (index >= 0) this[index] = preset else add(preset)
}

private fun MutableList<AnonymousToolPreset>.upsert(preset: AnonymousToolPreset) {
    val index = indexOfFirst { it.id == preset.id }
    if (index >= 0) this[index] = preset else add(preset)
}

private fun MutableList<AnonymousPromptPreset>.upsert(preset: AnonymousPromptPreset) {
    val index = indexOfFirst { it.id == preset.id }
    if (index >= 0) this[index] = preset else add(preset)
}

