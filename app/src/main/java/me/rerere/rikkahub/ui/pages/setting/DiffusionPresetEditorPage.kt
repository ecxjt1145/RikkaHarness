package me.rerere.rikkahub.ui.pages.setting

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import kotlinx.coroutines.delay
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.AiMagic
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Clock01
import me.rerere.hugeicons.stroke.Delete02
import me.rerere.hugeicons.stroke.MessageMultiple01
import me.rerere.hugeicons.stroke.Wrench01
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionEntryRef
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionLifecyclePreset
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionScope
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionSharedRules
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionToolRule
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionTrigger
import me.rerere.rikkahub.data.ai.tools.diffusion.IdleTimeoutTrigger
import me.rerere.rikkahub.data.ai.tools.diffusion.ModelChangeTrigger
import me.rerere.rikkahub.data.ai.tools.diffusion.ToolMountedTrigger
import me.rerere.rikkahub.data.ai.tools.diffusion.TurnBasis
import me.rerere.rikkahub.data.ai.tools.diffusion.TurnCountTrigger
import me.rerere.rikkahub.data.ai.tools.diffusion.effectiveTriggers
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.skills.SkillManager
import me.rerere.rikkahub.data.skills.SkillMetadata
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.components.ui.switchItem
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.ui.toast.ToastType
import org.koin.compose.koinInject
import kotlin.uuid.Uuid

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiffusionPresetEditorPage(presetId: String) {
    val settingsStore: SettingsStore = koinInject()
    val skillManager: SkillManager = koinInject()
    val settings by settingsStore.settingsFlow.collectAsStateWithLifecycle()
    val navController = LocalNavController.current
    val toaster = LocalToaster.current
    val scope = rememberCoroutineScope()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var preset by remember { mutableStateOf<DiffusionLifecyclePreset?>(null) }
    var showScopePicker by remember { mutableStateOf(false) }
    var editingSharedTrigger by remember { mutableStateOf<DiffusionTrigger?>(null) }
    var editingRule by remember { mutableStateOf<DiffusionToolRule?>(null) }
    var showRuleTargetPicker by remember { mutableStateOf(false) }
    var entrancePlayed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entrancePlayed = true }

    LaunchedEffect(presetId, settings) {
        if (preset != null) return@LaunchedEffect
        if (settings.init) return@LaunchedEffect
        preset = if (presetId == "new") {
            DiffusionLifecyclePreset()
        } else {
            settings.diffusionLifecyclePresets.firstOrNull { it.id.toString() == presetId }
                ?: DiffusionLifecyclePreset()
        }
    }

    val skills by produceState(initialValue = emptyList<SkillMetadata>(), Unit) {
        value = withContext(Dispatchers.IO) {
            runCatching { skillManager.listSkills() }.getOrDefault(emptyList())
        }
    }
    val refs = remember(settings.mcpServers, skills) { buildDiffusionRefCatalog(settings, skills) }
    val modelOptions = remember(settings.providers) { buildDiffusionModelOptions(settings) }

    fun update(transform: (DiffusionLifecyclePreset) -> DiffusionLifecyclePreset) {
        preset = preset?.let(transform)
    }

    fun save() {
        val current = preset ?: return
        if (current.name.isBlank()) {
            toaster.show("名称不能为空", type = ToastType.Error)
            return
        }
        val invalidTrigger = current.sharedRules.effectiveTriggers()
            .firstOrNull { !isTriggerValid(it) }
            ?: current.toolRules.flatMap { it.effectiveTriggers() }
                .firstOrNull { !isTriggerValid(it) }
        if (invalidTrigger != null) {
            toaster.show("存在空配置的触发器", type = ToastType.Error)
            return
        }
        val cleaned = current.copy(
            sharedRules = current.sharedRules.copy(
                triggers = current.sharedRules.effectiveTriggers(),
                idleTimeoutMillis = null,
            ),
            toolRules = current.toolRules.map { rule ->
                rule.copy(
                    triggers = rule.effectiveTriggers(),
                    idleTimeoutMillis = null,
                    unmountOnModelChange = false,
                    unmountWhenMounted = emptyList(),
                )
            },
        )
        scope.launch {
            settingsStore.update { latest ->
                val exists = latest.diffusionLifecyclePresets.any { it.id == cleaned.id }
                latest.copy(
                    diffusionLifecyclePresets = if (exists) {
                        latest.diffusionLifecyclePresets.map { if (it.id == cleaned.id) cleaned else it }
                    } else {
                        latest.diffusionLifecyclePresets + cleaned
                    }
                )
            }
            navController.popBackStack()
        }
    }

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = {
                    Text(
                        preset?.name?.ifBlank { "未命名预设" }
                            ?: if (presetId == "new") "新建预设" else "扩散预设"
                    )
                },
                navigationIcon = { BackButton() },
                actions = { TextButton(onClick = ::save, enabled = preset != null) { Text("保存") } },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors,
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { padding ->
        val current = preset
        if (current == null) {
            Text("加载中…", modifier = Modifier.padding(padding).padding(16.dp))
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                StaggeredSection(entrancePlayed, 0) {
                    EditorSectionTitle("基础")
                }
            }
            item {
                StaggeredSection(entrancePlayed, 0) {
                    CardGroup(
                        modifier = Modifier.animateContentSize(
                            animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                        ),
                    ) {
                        formItem(headlineContent = { Text("名称") }) {
                            OutlinedTextField(
                                value = current.name,
                                onValueChange = { value -> update { it.copy(name = value) } },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                            )
                        }
                        formItem(headlineContent = { Text("说明") }) {
                            OutlinedTextField(
                                value = current.description,
                                onValueChange = { value -> update { it.copy(description = value) } },
                                modifier = Modifier.fillMaxWidth(),
                                minLines = 2,
                                maxLines = 4,
                            )
                        }
                        switchItem(
                            checked = current.enabled,
                            onCheckedChange = { enabled -> update { it.copy(enabled = enabled) } },
                            headlineContent = { Text("启用") },
                        )
                    }
                }
            }

            item {
                StaggeredSection(entrancePlayed, 1) {
                    EditorSectionTitle("作用范围")
                }
            }
            item {
                StaggeredSection(entrancePlayed, 1) {
                    CardGroup(
                        modifier = Modifier.animateContentSize(
                            animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                        ),
                    ) {
                        item(
                            onClick = { showScopePicker = true },
                            leadingContent = {
                                CardGroupIcon(
                                    icon = HugeIcons.AiMagic,
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            },
                            headlineContent = { Text(scopeLabel(current.scope)) },
                            supportingContent = {
                                Text(
                                    text = "控制哪些扩散条目会被预设管理",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            trailingContent = { Icon(HugeIcons.ArrowRight01, contentDescription = "选择作用范围") },
                        )
                        if (current.scope is DiffusionScope.Selected &&
                            (current.scope as DiffusionScope.Selected).entries.isEmpty()
                        ) {
                            item(
                                headlineContent = {
                                    Text(
                                        "指定范围为空：本预设不会管理任何工具。",
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                },
                            )
                        }
                    }
                }
            }

            item {
                StaggeredSection(entrancePlayed, 2) {
                    EditorSectionTitle("共享触发")
                }
            }
            item {
                StaggeredSection(entrancePlayed, 2) {
                    CardGroup(
                        modifier = Modifier.animateContentSize(
                            animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                        ),
                    ) {
                        current.sharedRules.effectiveTriggers().forEach { trigger ->
                            item(
                                onClick = { editingSharedTrigger = trigger },
                                leadingContent = {
                                    CardGroupIcon(
                                        icon = HugeIcons.Clock01,
                                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                },
                                headlineContent = { Text(triggerSummary(trigger, modelOptions, refs)) },
                                trailingContent = { Icon(HugeIcons.ArrowRight01, contentDescription = "编辑触发") },
                            )
                        }
                        item(
                            onClick = { editingSharedTrigger = IdleTimeoutTrigger(60_000) },
                            headlineContent = { Text("+ 添加共享空闲触发") },
                        )
                        item(
                            onClick = { editingSharedTrigger = TurnCountTrigger(8, TurnBasis.USER_TURNS) },
                            headlineContent = { Text("+ 添加共享回合触发") },
                        )
                    }
                }
            }

            item {
                StaggeredSection(entrancePlayed, 3) {
                    EditorSectionTitle("单工具规则")
                }
            }
            item {
                StaggeredSection(entrancePlayed, 3) {
                    CardGroup(
                        modifier = Modifier.animateContentSize(
                            animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                        ),
                    ) {
                        if (current.toolRules.isEmpty()) {
                            item(headlineContent = { Text("还没有单工具规则") })
                        }
                        current.toolRules.forEach { rule ->
                            item(
                                onClick = { editingRule = rule },
                                leadingContent = {
                                    CardGroupIcon(
                                        icon = HugeIcons.Wrench01,
                                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                    )
                                },
                                headlineContent = {
                                    Text(rule.target.displayName.ifBlank { rule.target.key })
                                },
                                supportingContent = {
                                    Text(
                                        text = rule.effectiveTriggers()
                                            .joinToString(" · ") { triggerSummary(it, modelOptions, refs) }
                                            .ifBlank { "无触发器" },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                trailingContent = { Icon(HugeIcons.ArrowRight01, contentDescription = "编辑规则") },
                            )
                        }
                        item(
                            onClick = { showRuleTargetPicker = true },
                            headlineContent = { Text("+ 添加单工具规则") },
                        )
                    }
                }
            }
        }
    }

    if (showScopePicker) {
        val current = preset ?: return
        Dialog(
            onDismissRequest = { showScopePicker = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                DiffusionEntryPickerPage(
                    refs = refs,
                    selected = (current.scope as? DiffusionScope.Selected)?.entries.orEmpty(),
                    onBack = { showScopePicker = false },
                    onConfirm = { entries ->
                        update { it.copy(scope = DiffusionScope.Selected(entries)) }
                        showScopePicker = false
                    },
                )
            }
        }
    }

    editingSharedTrigger?.let { trigger ->
        DiffusionTriggerSheet(
            initial = trigger,
            modelOptions = modelOptions,
            refs = refs,
            allowedKinds = setOf(TriggerKind.IDLE, TriggerKind.TURN),
            onDismiss = { editingSharedTrigger = null },
            onDelete = {
                update { current ->
                    current.copy(
                        sharedRules = current.sharedRules.copy(
                            triggers = current.sharedRules.effectiveTriggers().filterNot { it == trigger },
                            idleTimeoutMillis = null,
                        )
                    )
                }
                editingSharedTrigger = null
            },
            onSave = { saved ->
                update { current ->
                    val list = current.sharedRules.effectiveTriggers().toMutableList()
                    val index = list.indexOfFirst { it == trigger }
                    if (index >= 0) list[index] = saved else list += saved
                    current.copy(sharedRules = DiffusionSharedRules(triggers = list))
                }
                editingSharedTrigger = null
            },
        )
    }

    if (showRuleTargetPicker) {
        DiffusionRefSinglePickerSheet(
            refs = refs,
            existingTargets = preset?.toolRules?.map { it.target }.orEmpty(),
            onDismiss = { showRuleTargetPicker = false },
            onSelect = { ref ->
                val rule = DiffusionToolRule(target = ref)
                update { it.copy(toolRules = it.toolRules + rule) }
                showRuleTargetPicker = false
                editingRule = rule
            },
        )
    }

    editingRule?.let { rule ->
        DiffusionRuleEditorSheet(
            initial = rule,
            modelOptions = modelOptions,
            refs = refs,
            onDismiss = { editingRule = null },
            onDelete = {
                update { current ->
                    current.copy(toolRules = current.toolRules.filterNot { it.target.matches(rule.target) })
                }
                editingRule = null
            },
            onSave = { saved ->
                update { current ->
                    current.copy(toolRules = current.toolRules.map {
                        if (it.target.matches(saved.target)) saved else it
                    })
                }
                editingRule = null
            },
        )
    }
}

private enum class TriggerKind { IDLE, TURN, MODEL_CHANGE, TOOL_MOUNTED }

private enum class RuleView { LIST, KIND_PICKER, TRIGGER_EDITOR, DELETE_CONFIRM }

private fun scopeLabel(scope: DiffusionScope): String = when (scope) {
    DiffusionScope.All -> "全部扩散条目"
    is DiffusionScope.Selected -> "指定条目（${scope.entries.size}）"
}

@Composable
private fun EditorSectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp),
    )
}

@Composable
private fun StaggeredSection(
    visible: Boolean,
    index: Int,
    content: @Composable () -> Unit,
) {
    AnimatedVisibility(
        visible = rememberEntrance(visible, sectionStaggerDelay(index)),
        enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) +
            slideInVertically(
                animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                initialOffsetY = { it / 6 },
            ),
    ) {
        content()
    }
}

/**
 * 入场错峰：保留原有的逐条延迟，但曲线统一走 [MaterialTheme.motionScheme] 弹簧，
 * 不再写死 tween(220)——那和全局的弹簧动画不是同一种手感。
 */
@Composable
private fun rememberEntrance(visible: Boolean, delayMillis: Int): Boolean {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(visible) {
        if (visible) {
            delay(delayMillis.toLong())
            shown = true
        } else {
            shown = false
        }
    }
    return shown
}

private fun sectionStaggerDelay(index: Int): Int = (index * 50).coerceAtMost(180)

private fun isTriggerValid(trigger: DiffusionTrigger): Boolean = when (trigger) {
    is IdleTimeoutTrigger -> trigger.timeoutMillis > 0
    is TurnCountTrigger -> trigger.turns > 0
    is ModelChangeTrigger -> true
    is ToolMountedTrigger -> trigger.entries.isNotEmpty()
}

private fun triggerSummary(
    trigger: DiffusionTrigger,
    models: List<DiffusionModelOption>,
    refs: List<DiffusionEntryRef>,
): String = when (trigger) {
    is IdleTimeoutTrigger -> "空闲 ${formatDuration(trigger.timeoutMillis)}"
    is TurnCountTrigger -> when (trigger.basis) {
        TurnBasis.USER_TURNS -> "${trigger.turns} 个用户回合后"
        TurnBasis.TOOL_INVOCATIONS -> "${trigger.turns} 次工具调用后"
    }
    is ModelChangeTrigger -> buildList {
        if (trigger.fromModelIds.isNotEmpty()) {
            add("从 " + trigger.fromModelIds.joinToString("、") { modelName(it, models) })
        }
        if (trigger.toModelIds.isNotEmpty()) {
            add("到 " + trigger.toModelIds.joinToString("、") { modelName(it, models) })
        }
        if (trigger.allowedModelIds.isNotEmpty()) {
            add("仅保持 " + trigger.allowedModelIds.joinToString("、") { modelName(it, models) })
        }
        if (isEmpty()) add("任意模型切换")
    }.joinToString(" · ")
    is ToolMountedTrigger -> "挂载 " + trigger.entries.joinToString("、") {
        it.displayName.ifBlank { refs.firstOrNull { ref -> ref.matches(it) }?.displayName ?: it.key }
    } + " 时卸载"
}

private fun modelName(id: Uuid, options: List<DiffusionModelOption>): String =
    options.firstOrNull { it.id == id }?.displayName ?: "不可用($id)"

private fun formatDuration(millis: Long): String = when {
    millis % 3_600_000L == 0L -> "${millis / 3_600_000L} 小时"
    millis % 60_000L == 0L -> "${millis / 60_000L} 分钟"
    else -> "${millis / 1_000L} 秒"
}

private fun durationAndUnit(millis: Long): Pair<String, Long> = when {
    millis > 0 && millis % 3_600_000L == 0L -> (millis / 3_600_000L).toString() to 3_600_000L
    millis > 0 && millis % 60_000L == 0L -> (millis / 60_000L).toString() to 60_000L
    else -> (millis.coerceAtLeast(1_000L) / 1_000L).toString() to 1_000L
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DiffusionTriggerSheet(
    initial: DiffusionTrigger,
    modelOptions: List<DiffusionModelOption>,
    refs: List<DiffusionEntryRef>,
    allowedKinds: Set<TriggerKind>,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)?,
    onSave: (DiffusionTrigger) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        TriggerEditorContent(
            initial = initial,
            modelOptions = modelOptions,
            refs = refs,
            allowedKinds = allowedKinds,
            onCancel = onDismiss,
            onDelete = onDelete,
            onSave = onSave,
        )
    }
}

@Composable
private fun TriggerEditorContent(
    initial: DiffusionTrigger,
    modelOptions: List<DiffusionModelOption>,
    refs: List<DiffusionEntryRef>,
    allowedKinds: Set<TriggerKind>,
    onCancel: () -> Unit,
    onDelete: (() -> Unit)?,
    onSave: (DiffusionTrigger) -> Unit,
) {
    var kind by remember(initial) {
        mutableStateOf(kindOf(initial).takeIf { it in allowedKinds } ?: allowedKinds.first())
    }
    var durationText by remember(initial) {
        mutableStateOf(
            (initial as? IdleTimeoutTrigger)?.let { durationAndUnit(it.timeoutMillis).first } ?: "5"
        )
    }
    var unitMillis by remember(initial) {
        mutableStateOf((initial as? IdleTimeoutTrigger)?.let { durationAndUnit(it.timeoutMillis).second } ?: 60_000L)
    }
    var fromModelIds by remember(initial) {
        mutableStateOf((initial as? ModelChangeTrigger)?.fromModelIds.orEmpty())
    }
    var toModelIds by remember(initial) {
        mutableStateOf((initial as? ModelChangeTrigger)?.toModelIds.orEmpty())
    }
    var allowedModelIds by remember(initial) {
        mutableStateOf((initial as? ModelChangeTrigger)?.allowedModelIds.orEmpty())
    }
    var mountedEntries by remember(initial) {
        mutableStateOf((initial as? ToolMountedTrigger)?.entries.orEmpty())
    }
    var turnsText by remember(initial) {
        mutableStateOf((initial as? TurnCountTrigger)?.turns?.toString() ?: "8")
    }
    var turnBasis by remember(initial) {
        mutableStateOf((initial as? TurnCountTrigger)?.basis ?: TurnBasis.USER_TURNS)
    }
    var confirmDelete by remember(initial) { mutableStateOf(false) }

    if (confirmDelete && onDelete != null) {
        DeleteConfirmationContent(
            title = "删除这个触发器？",
            description = "保存规则后，这个触发器会从规则中移除；其他触发器不受影响。",
            onCancel = { confirmDelete = false },
            onConfirm = onDelete,
        )
        return
    }

    val currentTrigger = when (kind) {
        TriggerKind.IDLE -> IdleTimeoutTrigger((durationText.toLongOrNull()?.times(unitMillis)) ?: 0L)
        TriggerKind.TURN -> TurnCountTrigger(turnsText.toIntOrNull() ?: 0, turnBasis)
        TriggerKind.MODEL_CHANGE -> ModelChangeTrigger(fromModelIds, toModelIds, allowedModelIds)
        TriggerKind.TOOL_MOUNTED -> ToolMountedTrigger(mountedEntries)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 720.dp)
            .animateContentSize(animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()),
    ) {
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 16.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("编辑触发器", style = MaterialTheme.typography.titleLarge)
            Text(
                text = "条件满足时会自动卸载目标工具；多个触发器之间是“或”的关系。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            val kinds = TriggerKind.entries.filter { it in allowedKinds }
            if (kinds.size > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    kinds.forEach { option ->
                        FilterChip(
                            selected = kind == option,
                            onClick = { kind = option },
                            label = { Text(option.label()) },
                            leadingIcon = {
                                Icon(
                                    imageVector = triggerKindIcon(option),
                                    contentDescription = null,
                                    modifier = Modifier,
                                )
                            },
                        )
                    }
                }
            }

            val triggerDefaultEffects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
            val triggerFastEffects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
            AnimatedContent(
                targetState = kind,
                transitionSpec = {
                    fadeIn(triggerDefaultEffects) togetherWith fadeOut(triggerFastEffects)
                },
                contentKey = { it },
                modifier = Modifier.animateContentSize(
                    animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                ),
            ) { selectedKind ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (selectedKind) {
                TriggerKind.IDLE -> {
                    CardGroup {
                        formItem(
                            headlineContent = { Text("空闲时长") },
                            supportingContent = { Text("从挂载或最后一次真实调用开始计算") },
                        ) {
                            OutlinedTextField(
                                value = durationText,
                                onValueChange = { durationText = it },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                listOf(1_000L to "秒", 60_000L to "分钟", 3_600_000L to "小时").forEach { (value, label) ->
                                    FilterChip(
                                        selected = unitMillis == value,
                                        onClick = { unitMillis = value },
                                        label = { Text(label) },
                                    )
                                }
                            }
                        }
                    }
                }
                TriggerKind.TURN -> {
                    CardGroup {
                        formItem(
                            headlineContent = { Text("触发前经过的回合数") },
                            supportingContent = { Text("按所选基准累计，达到数目后卸载") },
                        ) {
                            OutlinedTextField(
                                value = turnsText,
                                onValueChange = { turnsText = it },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            )
                        }
                        formItem(
                            headlineContent = { Text("计数基准") },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                FilterChip(
                                    selected = turnBasis == TurnBasis.USER_TURNS,
                                    onClick = { turnBasis = TurnBasis.USER_TURNS },
                                    label = { Text("用户回合") },
                                )
                                FilterChip(
                                    selected = turnBasis == TurnBasis.TOOL_INVOCATIONS,
                                    onClick = { turnBasis = TurnBasis.TOOL_INVOCATIONS },
                                    label = { Text("工具调用") },
                                )
                            }
                            Text(
                                text = when (turnBasis) {
                                    TurnBasis.USER_TURNS -> "经过 N 个用户发起的回合后卸载；通知和子代理轮不计入。"
                                    TurnBasis.TOOL_INVOCATIONS -> "这个工具自挂载以来被真实调用 N 次后卸载。"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                TriggerKind.MODEL_CHANGE -> {
                    ModelSelectionCard(
                        label = "从模型（空 = 任意）",
                        options = modelOptions,
                        selected = fromModelIds,
                        onChange = { fromModelIds = it },
                    )
                    ModelSelectionCard(
                        label = "到模型（空 = 任意）",
                        options = modelOptions,
                        selected = toModelIds,
                        onChange = { toModelIds = it },
                    )
                    ModelSelectionCard(
                        label = "仅保持这些模型（空 = 不限）",
                        options = modelOptions,
                        selected = allowedModelIds,
                        onChange = { allowedModelIds = it },
                    )
                    Text(
                        text = "多个条件按 AND 组合；删除的模型会显示为不可用并保留。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TriggerKind.TOOL_MOUNTED -> {
                    RefSelectionCard(
                        refs = refs,
                        selected = mountedEntries,
                        onChange = { mountedEntries = it },
                    )
                    Text(
                        text = "成功的“未挂载 → 已挂载”会触发；重复挂载和失败不触发。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                    }
                }
            }

            if (onDelete != null) {
                EditorSectionTitle("危险操作")
                CardGroup {
                    item(
                        onClick = { confirmDelete = true },
                        leadingContent = {
                            CardGroupIcon(
                                icon = HugeIcons.Delete02,
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        },
                        headlineContent = {
                            Text("删除这个触发器", color = MaterialTheme.colorScheme.error)
                        },
                        supportingContent = { Text("保存后从当前规则中移除") },
                    )
                }
            }
        }
        SheetActionRow(
            onCancel = onCancel,
            onSave = { onSave(currentTrigger) },
            saveEnabled = isTriggerValid(currentTrigger),
        )
    }
}

@Composable
private fun SheetActionRow(
    onCancel: () -> Unit,
    onSave: () -> Unit,
    saveEnabled: Boolean = true,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onCancel) { Text("取消") }
        Spacer(Modifier.weight(1f))
        Button(onClick = onSave, enabled = saveEnabled) { Text("保存") }
    }
}

@Composable
private fun DeleteConfirmationContent(
    title: String,
    description: String,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        Text(description, style = MaterialTheme.typography.bodyMedium)
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onCancel) { Text("取消") }
            Spacer(Modifier.weight(1f))
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) { Text("删除") }
        }
    }
}

@Composable
private fun TriggerKindPickerContent(
    allowedKinds: Set<TriggerKind>,
    onPick: (TriggerKind) -> Unit,
    onCancel: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("添加触发器", style = MaterialTheme.typography.titleLarge)
        Text(
            text = "选择一种触发条件；添加后可以继续编辑具体参数。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        CardGroup {
            TriggerKind.entries.filter { it in allowedKinds }.forEach { kind ->
                item(
                    onClick = { onPick(kind) },
                    leadingContent = {
                        CardGroupIcon(
                            icon = triggerKindIcon(kind),
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    },
                    headlineContent = { Text(kind.label()) },
                    supportingContent = { Text(kind.description()) },
                    trailingContent = { Icon(HugeIcons.ArrowRight01, contentDescription = "选择") },
                )
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onCancel) { Text("取消") }
        }
    }
}

@Composable
private fun RuleEditorContent(
    initial: DiffusionToolRule,
    triggers: List<DiffusionTrigger>,
    modelOptions: List<DiffusionModelOption>,
    refs: List<DiffusionEntryRef>,
    onEditTrigger: (DiffusionTrigger) -> Unit,
    onAddTrigger: () -> Unit,
    onDeleteRule: () -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 720.dp)
            .animateContentSize(animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()),
    ) {
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 16.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CardGroupIcon(
                    icon = HugeIcons.Wrench01,
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                )
                Column(modifier = Modifier.padding(start = 12.dp)) {
                    Text(
                        text = initial.target.displayName.ifBlank { initial.target.key },
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "规则作用对象",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            EditorSectionTitle("触发器")
            CardGroup(
                modifier = Modifier.animateContentSize(
                    animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                ),
            ) {
                if (triggers.isEmpty()) {
                    item(headlineContent = { Text("还没有触发器") })
                }
                triggers.forEach { trigger ->
                    item(
                        onClick = { onEditTrigger(trigger) },
                        leadingContent = {
                            CardGroupIcon(
                                icon = triggerKindIcon(kindOf(trigger)),
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        },
                        headlineContent = {
                            Text(
                                text = triggerSummary(trigger, modelOptions, refs),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        supportingContent = { Text(kindOf(trigger).description()) },
                        trailingContent = { Icon(HugeIcons.ArrowRight01, contentDescription = "编辑触发器") },
                    )
                }
            }
            CardGroup {
                item(
                    onClick = onAddTrigger,
                    leadingContent = {
                        CardGroupIcon(
                            icon = HugeIcons.Add01,
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    },
                    headlineContent = { Text("+ 添加触发器") },
                    supportingContent = { Text("空闲、回合、模型切换、工具挂载") },
                )
            }

            EditorSectionTitle("危险操作")
            CardGroup {
                item(
                    onClick = onDeleteRule,
                    leadingContent = {
                        CardGroupIcon(
                            icon = HugeIcons.Delete02,
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    },
                    headlineContent = {
                        Text("删除这条规则", color = MaterialTheme.colorScheme.error)
                    },
                    supportingContent = { Text("保存后这条规则会从预设中移除") },
                )
            }
        }
        SheetActionRow(
            onCancel = onCancel,
            onSave = onSave,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DiffusionRuleEditorSheet(
    initial: DiffusionToolRule,
    modelOptions: List<DiffusionModelOption>,
    refs: List<DiffusionEntryRef>,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
    onSave: (DiffusionToolRule) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var triggers by remember(initial.target) { mutableStateOf(initial.effectiveTriggers()) }
    var editingTrigger by remember { mutableStateOf<DiffusionTrigger?>(null) }
    var view by remember { mutableStateOf(RuleView.LIST) }

    BackHandler(enabled = view != RuleView.LIST) {
        view = RuleView.LIST
        editingTrigger = null
    }

    fun saveRule() {
        onSave(
            initial.copy(
                triggers = triggers,
                idleTimeoutMillis = null,
                unmountOnModelChange = false,
                unmountWhenMounted = emptyList(),
            )
        )
    }

    val ruleDefaultSpatial = MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.IntOffset>()
    val ruleFastSpatial = MaterialTheme.motionScheme.fastSpatialSpec<androidx.compose.ui.unit.IntOffset>()
    val ruleFastEffects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        AnimatedContent(
            targetState = view,
            transitionSpec = {
                val forward = targetState.ordinal > initialState.ordinal
                if (forward) {
                    (slideInHorizontally(ruleDefaultSpatial) { it } +
                        fadeIn(ruleFastEffects)) togetherWith
                        (slideOutHorizontally(ruleFastSpatial) { -it / 4 } +
                            fadeOut(ruleFastEffects))
                } else {
                    (slideInHorizontally(ruleDefaultSpatial) { -it } +
                        fadeIn(ruleFastEffects)) togetherWith
                        (slideOutHorizontally(ruleFastSpatial) { it / 4 } +
                            fadeOut(ruleFastEffects))
                }
            },
            contentKey = { it },
            modifier = Modifier.animateContentSize(
                animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
            ),
        ) { target ->
            when (target) {
                RuleView.DELETE_CONFIRM -> DeleteConfirmationContent(
                    title = "删除这条规则？",
                    description = "保存后规则会从预设中移除；关联工具本身不会被修改。",
                    onCancel = { view = RuleView.LIST },
                    onConfirm = onDelete,
                )
                RuleView.TRIGGER_EDITOR -> TriggerEditorContent(
                    initial = editingTrigger ?: defaultTrigger(TriggerKind.IDLE),
                    modelOptions = modelOptions,
                    refs = refs,
                    allowedKinds = TriggerKind.entries.toSet(),
                    onCancel = { view = RuleView.LIST; editingTrigger = null },
                    onDelete = {
                        val targetTrigger = editingTrigger
                        triggers = triggers.filterNot { it == targetTrigger }
                        view = RuleView.LIST
                        editingTrigger = null
                    },
                    onSave = { saved ->
                        val targetTrigger = editingTrigger
                        val index = triggers.indexOfFirst { it == targetTrigger }
                        triggers = if (index >= 0) {
                            triggers.toMutableList().also { it[index] = saved }
                        } else {
                            triggers + saved
                        }
                        view = RuleView.LIST
                        editingTrigger = null
                    },
                )
                RuleView.KIND_PICKER -> TriggerKindPickerContent(
                    allowedKinds = TriggerKind.entries.toSet(),
                    onPick = { kind ->
                        editingTrigger = defaultTrigger(kind)
                        view = RuleView.TRIGGER_EDITOR
                    },
                    onCancel = { view = RuleView.LIST },
                )
                RuleView.LIST -> RuleEditorContent(
                    initial = initial,
                    triggers = triggers,
                    modelOptions = modelOptions,
                    refs = refs,
                    onEditTrigger = {
                        editingTrigger = it
                        view = RuleView.TRIGGER_EDITOR
                    },
                    onAddTrigger = { view = RuleView.KIND_PICKER },
                    onDeleteRule = { view = RuleView.DELETE_CONFIRM },
                    onSave = ::saveRule,
                    onCancel = onDismiss,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DiffusionRefSinglePickerSheet(
    refs: List<DiffusionEntryRef>,
    existingTargets: List<DiffusionEntryRef>,
    onDismiss: () -> Unit,
    onSelect: (DiffusionEntryRef) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }
    val available = refs.filterNot { ref -> existingTargets.any { it.matches(ref) } }
    val filtered = available.filter {
        query.isBlank() || it.displayName.contains(query, true) || it.key.contains(query, true)
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(modifier = Modifier.fillMaxWidth().fillMaxHeight(0.8f)) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("选择要管理的工具", style = MaterialTheme.typography.titleLarge)
                Text(
                    text = "选择一个扩散条目作为这条规则的目标。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("搜索") },
                    singleLine = true,
                )
                CardGroup {
                    if (filtered.isEmpty()) {
                        item(headlineContent = { Text("没有匹配的工具") })
                    }
                    filtered.forEach { ref ->
                        item(
                            onClick = { onSelect(ref) },
                            leadingContent = {
                                CardGroupIcon(
                                    icon = HugeIcons.Wrench01,
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            },
                            headlineContent = {
                                Text(
                                    text = ref.displayName.ifBlank { ref.key },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            supportingContent = { Text(ref.kind.entryKindLabel()) },
                            trailingContent = { Icon(HugeIcons.ArrowRight01, contentDescription = "选择") },
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        }
    }
}

@Composable
private fun ModelSelectionCard(
    label: String,
    options: List<DiffusionModelOption>,
    selected: List<Uuid>,
    onChange: (List<Uuid>) -> Unit,
) {
    EditorSectionTitle(label)
    CardGroup {
        val extras = selected.filterNot { id -> options.any { it.id == id } }
        val rows = options + extras.map { DiffusionModelOption(it, "不可用", "已删除的模型") }
        if (rows.isEmpty()) {
            item(headlineContent = { Text("没有可选模型") })
        }
        rows.forEach { option ->
            item(
                onClick = {
                    onChange(if (option.id in selected) selected - option.id else selected + option.id)
                },
                leadingContent = { Checkbox(checked = option.id in selected, onCheckedChange = null) },
                headlineContent = {
                    Text(option.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                supportingContent = { Text(option.providerName) },
            )
        }
    }
}

@Composable
private fun RefSelectionCard(
    refs: List<DiffusionEntryRef>,
    selected: List<DiffusionEntryRef>,
    onChange: (List<DiffusionEntryRef>) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    OutlinedTextField(
        value = query,
        onValueChange = { query = it },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("搜索扩散条目") },
        singleLine = true,
    )
    val rows = buildList {
        addAll(refs)
        selected.filterNot { selectedRef -> refs.any { it.matches(selectedRef) } }.forEach { add(it) }
    }.filter {
        query.isBlank() || it.displayName.contains(query, true) || it.key.contains(query, true)
    }
    CardGroup {
        if (rows.isEmpty()) {
            item(headlineContent = { Text("没有匹配的条目") })
        }
        rows.forEach { ref ->
            val checked = selected.any { it.matches(ref) }
            item(
                onClick = {
                    onChange(if (checked) selected.filterNot { it.matches(ref) } else selected + ref)
                },
                leadingContent = { Checkbox(checked = checked, onCheckedChange = null) },
                headlineContent = {
                    Text(
                        text = ref.displayName.ifBlank { ref.key },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                supportingContent = { Text(ref.kind.entryKindLabel()) },
            )
        }
    }
}

private fun String.entryKindLabel(): String = when (this) {
    "mcp" -> "MCP 工具"
    "local" -> "本地工具"
    "skill" -> "Skill"
    else -> this
}

private fun triggerKindIcon(kind: TriggerKind) = when (kind) {
    TriggerKind.IDLE -> HugeIcons.Clock01
    TriggerKind.TURN -> HugeIcons.MessageMultiple01
    TriggerKind.MODEL_CHANGE -> HugeIcons.AiMagic
    TriggerKind.TOOL_MOUNTED -> HugeIcons.Wrench01
}

private fun TriggerKind.description(): String = when (this) {
    TriggerKind.IDLE -> "按真实时间空闲计时"
    TriggerKind.TURN -> "按用户回合或工具调用次数"
    TriggerKind.MODEL_CHANGE -> "切换会话模型时卸载"
    TriggerKind.TOOL_MOUNTED -> "其他扩散工具成功挂载时卸载"
}
private fun TriggerKind.label(): String = when (this) {
    TriggerKind.IDLE -> "空闲"
    TriggerKind.TURN -> "回合数"
    TriggerKind.MODEL_CHANGE -> "模型切换"
    TriggerKind.TOOL_MOUNTED -> "工具挂载"
}

private fun kindOf(trigger: DiffusionTrigger): TriggerKind = when (trigger) {
    is IdleTimeoutTrigger -> TriggerKind.IDLE
    is TurnCountTrigger -> TriggerKind.TURN
    is ModelChangeTrigger -> TriggerKind.MODEL_CHANGE
    is ToolMountedTrigger -> TriggerKind.TOOL_MOUNTED
}

private fun defaultTrigger(kind: TriggerKind): DiffusionTrigger = when (kind) {
    TriggerKind.IDLE -> IdleTimeoutTrigger(60_000)
    TriggerKind.TURN -> TurnCountTrigger(8, TurnBasis.USER_TURNS)
    TriggerKind.MODEL_CHANGE -> ModelChangeTrigger()
    TriggerKind.TOOL_MOUNTED -> ToolMountedTrigger(emptyList())
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DiffusionEntryPickerPage(
    refs: List<DiffusionEntryRef>,
    selected: List<DiffusionEntryRef>,
    onBack: () -> Unit,
    onConfirm: (List<DiffusionEntryRef>) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var selectedRefs by remember(selected) { mutableStateOf(selected.toSet()) }
    BackHandler(onBack = onBack)
    val groups = listOf(
        "mcp" to "MCP 工具",
        "local" to "本地工具",
        "skill" to "Skills",
    )
    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("选择作用范围") },
                navigationIcon = { BackButton() },
                actions = {
                    TextButton(onClick = { onConfirm(selectedRefs.toList()) }) { Text("确定") }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        ) {
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("搜索") },
                    singleLine = true,
                )
            }
            val filtered = refs.filter {
                query.isBlank() ||
                    it.displayName.contains(query, true) ||
                    it.key.contains(query, true)
            }
            groups.forEach { (kind, label) ->
                val group = filtered.filter { it.kind == kind }
                if (group.isNotEmpty()) {
                    item {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                        )
                    }
                    item {
                        CardGroup(modifier = Modifier.animateItem()) {
                            group.forEach { ref ->
                                val checked = selectedRefs.any { it.matches(ref) }
                                item(
                                    onClick = {
                                        selectedRefs = if (checked) {
                                            selectedRefs.filterNot { it.matches(ref) }.toSet()
                                        } else {
                                            selectedRefs + ref
                                        }
                                    },
                                    leadingContent = {
                                        Checkbox(checked = checked, onCheckedChange = null)
                                    },
                                    headlineContent = {
                                        Text(
                                            text = ref.displayName.ifBlank { ref.key },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    supportingContent = { Text(ref.kind.entryKindLabel()) },
                                )
                            }
                        }
                    }
                }
            }
            val extra = selectedRefs.filterNot { selectedRef -> refs.any { it.matches(selectedRef) } }
            if (extra.isNotEmpty()) {
                item {
                    Text(
                        text = "不可用条目（仍会保留）",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                    )
                }
                item {
                    CardGroup(modifier = Modifier.animateItem()) {
                        extra.forEach { ref ->
                            item(
                                leadingContent = { Checkbox(checked = true, onCheckedChange = null) },
                                headlineContent = { Text(ref.displayName.ifBlank { ref.key }) },
                                supportingContent = { Text("不可用", color = MaterialTheme.colorScheme.error) },
                            )
                        }
                    }
                }
            }
        }
    }
}
