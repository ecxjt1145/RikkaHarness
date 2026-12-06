package me.rerere.rikkahub.ui.pages.anonymous

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import me.rerere.ai.provider.ModelType
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.tools.local.LocalToolOption
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.ConversationConfig
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.service.ChatService
import me.rerere.rikkahub.ui.components.ai.ModelField
import me.rerere.rikkahub.ui.components.ai.ModelListSheet
import me.rerere.rikkahub.ui.components.ai.rememberModelListState
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.switchItem
import me.rerere.rikkahub.ui.theme.CustomColors
import org.koin.compose.koinInject
import kotlin.uuid.Uuid

/**
 * 匿名子会话的自定义模式：模型、系统提示词、采样参数、流式输出、上下文条数和本地工具。
 * 未开启自定义模式时全部继承宿主所属助手。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnonymousEditPage(childId: String) {
    val conversationId = remember(childId) { Uuid.parse(childId) }
    val repo: ConversationRepository = koinInject()
    val settingsStore: SettingsStore = koinInject()
    val chatService: ChatService = koinInject()
    val settings by settingsStore.settingsFlow.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    var conversation by remember { mutableStateOf<Conversation?>(null) }
    var hostTitle by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(conversationId) {
        val child = repo.getConversationById(conversationId)
        conversation = child
        hostTitle = child?.parentId?.let { parentId ->
            repo.getConversationById(parentId)?.title
        }.orEmpty()
        loading = false
    }

    fun updateConfig(transform: (ConversationConfig) -> ConversationConfig) {
        val current = conversation ?: return
        val config = current.config ?: return
        conversation = current.copy(config = transform(config))
        scope.launch {
            runCatching { chatService.updateAnonymousConfig(conversationId, transform) }
        }
    }

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = {
                    Column {
                        Text("自定义模式")
                        if (hostTitle.isNotBlank()) {
                            Text(
                                text = "宿主：$hostTitle",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                navigationIcon = { BackButton() },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors,
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        val current = conversation
        val config = current?.config
        if (loading || current == null || config == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(16.dp),
            ) {
                Text(
                    text = if (loading) "加载中…" else "这个子会话不存在或没有配置。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return@Scaffold
        }

        val modelListState = rememberModelListState(
            modelId = config.chatModelId,
            providers = settings.providers,
            type = ModelType.CHAT,
        )
        ModelListSheet(
            state = modelListState,
            onSelect = { model -> updateConfig { it.copy(chatModelId = model.id) } },
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(innerPadding)
                .padding(bottom = 16.dp)
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CardGroup {
                switchItem(
                    checked = config.customModeEnabled,
                    onCheckedChange = { enabled ->
                        updateConfig { it.copy(customModeEnabled = enabled) }
                    },
                    headlineContent = { Text("自定义模式") },
                    supportingContent = {
                        Text("开启后，模型、提示词和生成参数只覆盖这个匿名子会话；关闭时继承宿主所属助手。")
                    },
                )
            }

            AnimatedVisibility(
                visible = config.customModeEnabled,
                enter = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) +
                fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
            exit = shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()) +
                fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CardGroup {
                        formItem(
                            headlineContent = { Text("模型") },
                            supportingContent = { Text("匿名子会话使用的聊天模型") },
                        ) {
                            ModelField(
                                model = modelListState.currentModel,
                                onClick = { modelListState.open() },
                            )
                        }
                        formItem(
                            headlineContent = { Text("系统提示词") },
                            supportingContent = { Text("留空则继承宿主助手的系统提示词") },
                        ) {
                            OutlinedTextField(
                                value = config.systemPromptOverride.orEmpty(),
                                onValueChange = { value ->
                                    updateConfig {
                                        it.copy(systemPromptOverride = value.takeIf { text -> text.isNotBlank() })
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                minLines = 4,
                                maxLines = 10,
                                placeholder = { Text("继承宿主助手的系统提示词") },
                            )
                        }
                    }

                    CardGroup {
                        formItem(
                            headlineContent = { Text("温度") },
                            supportingContent = { Text("0 - 2；关闭则跟随宿主") },
                            trailingContent = {
                                Switch(
                                    checked = config.temperatureOverride != null,
                                    onCheckedChange = { enabled ->
                                        updateConfig {
                                            it.copy(temperatureOverride = if (enabled) 1.0f else null)
                                        }
                                    },
                                )
                            },
                        ) {
                            AnimatedVisibility(
                visible = config.temperatureOverride != null,
                enter = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) +
                fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
            exit = shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()) +
                fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
            ) {
                                NumberField(
                                    value = config.temperatureOverride?.toString().orEmpty(),
                                    range = 0f..2f,
                                    onValueChange = { value ->
                                        updateConfig { it.copy(temperatureOverride = value) }
                                    },
                                )
                            }
                        }
                        formItem(
                            headlineContent = { Text("Top P") },
                            supportingContent = { Text("0 - 1；关闭则跟随宿主") },
                            trailingContent = {
                                Switch(
                                    checked = config.topPOverride != null,
                                    onCheckedChange = { enabled ->
                                        updateConfig {
                                            it.copy(topPOverride = if (enabled) 1.0f else null)
                                        }
                                    },
                                )
                            },
                        ) {
                            AnimatedVisibility(
                visible = config.topPOverride != null,
                enter = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) +
                fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
            exit = shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()) +
                fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
            ) {
                                NumberField(
                                    value = config.topPOverride?.toString().orEmpty(),
                                    range = 0f..1f,
                                    onValueChange = { value ->
                                        updateConfig { it.copy(topPOverride = value) }
                                    },
                                )
                            }
                        }
                        item(
                            headlineContent = { Text("流式输出") },
                            supportingContent = { Text("开启后覆盖供应商的流式设置") },
                            trailingContent = {
                                Switch(
                                    checked = config.streamOutputOverride ?: true,
                                    onCheckedChange = { enabled ->
                                        updateConfig { it.copy(streamOutputOverride = enabled) }
                                    },
                                )
                            },
                        )
                        formItem(
                            headlineContent = { Text("上下文消息条数") },
                            supportingContent = { Text("留空则继承宿主助手；0 表示不限制") },
                        ) {
                            OutlinedTextField(
                                value = config.contextMessageLimitOverride?.toString().orEmpty(),
                                onValueChange = { value ->
                                    updateConfig {
                                        it.copy(
                                            contextMessageLimitOverride = value
                                                .toIntOrNull()
                                                ?.takeIf { number -> number >= 0 },
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                placeholder = { Text("跟随宿主助手") },
                            )
                        }
                    }

                    CardGroup {
                        switchItem(
                            checked = config.localTools.contains(LocalToolOption.TimeInfo),
                            onCheckedChange = { enabled ->
                                updateConfig {
                                    it.copy(localTools = it.localTools.withTool(LocalToolOption.TimeInfo, enabled))
                                }
                            },
                            headlineContent = { Text(stringResource(R.string.assistant_page_local_tools_time_info_title)) },
                            supportingContent = { Text(stringResource(R.string.assistant_page_local_tools_time_info_desc)) },
                        )
                        switchItem(
                            checked = config.localTools.contains(LocalToolOption.JavascriptEngine),
                            onCheckedChange = { enabled ->
                                updateConfig {
                                    it.copy(localTools = it.localTools.withTool(LocalToolOption.JavascriptEngine, enabled))
                                }
                            },
                            headlineContent = { Text(stringResource(R.string.assistant_page_local_tools_javascript_engine_title)) },
                            supportingContent = { Text(stringResource(R.string.assistant_page_local_tools_javascript_engine_desc)) },
                        )
                        switchItem(
                            checked = config.localTools.contains(LocalToolOption.Clipboard),
                            onCheckedChange = { enabled ->
                                updateConfig {
                                    it.copy(localTools = it.localTools.withTool(LocalToolOption.Clipboard, enabled))
                                }
                            },
                            headlineContent = { Text(stringResource(R.string.assistant_page_local_tools_clipboard_title)) },
                            supportingContent = { Text(stringResource(R.string.assistant_page_local_tools_clipboard_desc)) },
                        )
                        switchItem(
                            checked = config.localTools.contains(LocalToolOption.Tts),
                            onCheckedChange = { enabled ->
                                updateConfig {
                                    it.copy(localTools = it.localTools.withTool(LocalToolOption.Tts, enabled))
                                }
                            },
                            headlineContent = { Text(stringResource(R.string.assistant_page_local_tools_tts_title)) },
                            supportingContent = { Text(stringResource(R.string.assistant_page_local_tools_tts_desc)) },
                        )
                        switchItem(
                            checked = config.localTools.contains(LocalToolOption.AskUser),
                            onCheckedChange = { enabled ->
                                updateConfig {
                                    it.copy(localTools = it.localTools.withTool(LocalToolOption.AskUser, enabled))
                                }
                            },
                            headlineContent = { Text(stringResource(R.string.assistant_page_local_tools_ask_user_title)) },
                            supportingContent = { Text(stringResource(R.string.assistant_page_local_tools_ask_user_desc)) },
                        )
                        switchItem(
                            checked = config.localTools.contains(LocalToolOption.ScreenTime),
                            onCheckedChange = { enabled ->
                                updateConfig {
                                    it.copy(localTools = it.localTools.withTool(LocalToolOption.ScreenTime, enabled))
                                }
                            },
                            headlineContent = { Text(stringResource(R.string.assistant_page_local_tools_screen_time_title)) },
                            supportingContent = { Text(stringResource(R.string.assistant_page_local_tools_screen_time_desc)) },
                        )
                        switchItem(
                            checked = config.localTools.contains(LocalToolOption.Calendar),
                            onCheckedChange = { enabled ->
                                updateConfig {
                                    it.copy(localTools = it.localTools.withTool(LocalToolOption.Calendar, enabled))
                                }
                            },
                            headlineContent = { Text(stringResource(R.string.assistant_page_local_tools_calendar_title)) },
                            supportingContent = { Text(stringResource(R.string.assistant_page_local_tools_calendar_desc)) },
                        )
                        switchItem(
                            checked = config.localTools.contains(LocalToolOption.ChartDisplay),
                            onCheckedChange = { enabled ->
                                updateConfig {
                                    it.copy(localTools = it.localTools.withTool(LocalToolOption.ChartDisplay, enabled))
                                }
                            },
                            headlineContent = { Text(stringResource(R.string.assistant_page_local_tools_chart_display_title)) },
                            supportingContent = { Text(stringResource(R.string.assistant_page_local_tools_chart_display_desc)) },
                        )
                    }
                }
            }
        }
    }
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
        supportingText = {
            Text("${range.start} - ${range.endInclusive}")
        },
    )
}

private fun parsedValueOrNull(text: String, range: ClosedFloatingPointRange<Float>): Float? =
    text.toFloatOrNull()?.takeIf { it in range }

private fun List<LocalToolOption>.withTool(option: LocalToolOption, enabled: Boolean): List<LocalToolOption> =
    if (enabled) {
        if (contains(option)) this else this + option
    } else {
        filterNot { it == option }
    }
