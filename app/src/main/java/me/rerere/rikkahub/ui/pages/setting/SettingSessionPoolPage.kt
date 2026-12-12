package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.HelpCircle
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Chat01
import me.rerere.hugeicons.stroke.Delete02
import me.rerere.hugeicons.stroke.MessageMultiple01
import me.rerere.hugeicons.stroke.MoreVertical
import me.rerere.rikkahub.R
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.data.datastore.SilentNotifyBehavior
import me.rerere.rikkahub.data.datastore.effectiveAutoReturnPolicy
import me.rerere.rikkahub.data.datastore.effectiveSilentNotifyBehavior
import me.rerere.rikkahub.data.datastore.SessionPoolConfig
import me.rerere.rikkahub.data.datastore.SessionPoolMember
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.bindConfig
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.data.sessionpool.AutoReturnMode
import me.rerere.rikkahub.data.sessionpool.AutoReturnPolicy
import me.rerere.rikkahub.data.sessionpool.SessionPoolStore
import me.rerere.rikkahub.ui.components.ai.AssistantPicker
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.Greeting
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.components.ui.UIAvatar
import me.rerere.rikkahub.ui.theme.CustomColors
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import kotlin.uuid.Uuid

class SessionPoolVM(
    private val settingsStore: SettingsStore,
    private val conversationRepository: ConversationRepository,
    private val sessionPoolStore: SessionPoolStore,
) : ViewModel() {
    val settings = settingsStore.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = settingsStore.settingsFlow.value,
    )

    fun save(pool: SessionPoolConfig) {
        viewModelScope.launch {
            settingsStore.update { settings ->
                val exists = settings.sessionPools.any { it.id == pool.id }
                settings.copy(
                    sessionPools = if (exists) {
                        settings.sessionPools.map { if (it.id == pool.id) pool else it }
                    } else {
                        settings.sessionPools + pool
                    }
                )
            }
        }
    }

    fun delete(poolId: Uuid) {
        viewModelScope.launch {
            sessionPoolStore.clearAwaitingForPool(poolId)
            settingsStore.update { settings ->
                settings.copy(sessionPools = settings.sessionPools.filterNot { it.id == poolId })
            }
        }
    }

    /**
     * 编辑中的草稿。点「子代理设置 / 子代理会话」会跳到独立路由，编辑面板被整个拆掉，
     * 返回时靠它把未保存的修改原样放回来，否则改了半天的池配置会静默丢失。
     */
    private val _editingDraft = MutableStateFlow<SessionPoolConfig?>(null)
    val editingDraft: StateFlow<SessionPoolConfig?> = _editingDraft.asStateFlow()

    fun stashEditingDraft(pool: SessionPoolConfig) {
        _editingDraft.value = pool
    }

    fun clearEditingDraft() {
        _editingDraft.value = null
    }

    private val _anonymousEnabled = MutableStateFlow<Map<Uuid, Boolean>>(emptyMap())
    val anonymousEnabled: StateFlow<Map<Uuid, Boolean>> = _anonymousEnabled.asStateFlow()

    fun loadAnonymousEnabled(ids: Collection<Uuid>) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val loaded = ids.distinct().mapNotNull { id ->
                conversationRepository.getConversationById(id)?.let { conversation ->
                    id to (conversation.config?.anonymousSubagentEnabled == true)
                }
            }.toMap()
            _anonymousEnabled.update { it + loaded }
        }
    }

    fun setAnonymousSubagentEnabled(conversationId: Uuid, enabled: Boolean) {
        viewModelScope.launch {
            val conversation = conversationRepository.getConversationById(conversationId) ?: return@launch
            val settings = settingsStore.awaitLoaded()
            val base = conversation.config ?: conversation.bindConfig(settings).config ?: return@launch
            if (base.anonymousSubagentEnabled != enabled) {
                conversationRepository.updateConversationConfig(
                    conversation.copy(config = base.copy(anonymousSubagentEnabled = enabled))
                )
            }
            _anonymousEnabled.update { it + (conversationId to enabled) }
        }
    }
}

/** 设置 → 会话池页面（配置入口；工具开关在扩展管理 → 工具管理） */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingSessionPoolPage(vm: SessionPoolVM = koinViewModel()) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var showHelp by remember { mutableStateOf(false) }
    val navController = LocalNavController.current
    val anonymousEnabled by vm.anonymousEnabled.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(stringResource(R.string.session_pool_page_title)) },
                navigationIcon = { BackButton() },
                actions = {
                    IconButton(onClick = { showHelp = true }) {
                        Icon(HugeIcons.HelpCircle, contentDescription = "会话池帮助")
                    }
                },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors,
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(innerPadding)
                .padding(16.dp),
        ) {
            SessionPoolManagerSection(
                vm = vm,
                anonymousEnabled = anonymousEnabled,
                onSetAnonymousSubagentEnabled = vm::setAnonymousSubagentEnabled,
                onOpenAnonymous = { hostId ->
                    navController.navigate(Screen.AnonymousSessions(hostId.toString()))
                },
                onOpenAnonymousSettings = { hostId ->
                    navController.navigate(Screen.AnonymousHostSettings(hostId.toString()))
                },
            )
        }
    }

    if (showHelp) {
        SessionPoolHelpSheet(onDismiss = { showHelp = false })
    }
}

/** 会话池管理区块：Material You 卡片列表 + 新建 + 编辑。 */
@Composable
fun SessionPoolManagerSection(
    vm: SessionPoolVM = koinViewModel(),
    anonymousEnabled: Map<Uuid, Boolean> = emptyMap(),
    onSetAnonymousSubagentEnabled: (Uuid, Boolean) -> Unit = { _, _ -> },
    onOpenAnonymous: (Uuid) -> Unit = {},
    onOpenAnonymousSettings: (Uuid) -> Unit = {},
) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    var editingPool by remember { mutableStateOf<SessionPoolConfig?>(null) }
    // 从子代理页面返回时重新打开编辑面板，并把跳走前暂存的草稿放回去
    LaunchedEffect(Unit) {
        vm.editingDraft.value?.let { draft ->
            editingPool = draft
            vm.clearEditingDraft()
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(R.string.session_pool_page_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(R.string.session_pool_page_tagline),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ) {
                Text(
                    text = stringResource(
                        R.string.session_pool_page_pool_count,
                        settings.sessionPools.size,
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }

        CardGroup {
            item(
                onClick = { editingPool = SessionPoolConfig(name = "") },
                leadingContent = { CardGroupIcon(HugeIcons.Add01) },
                headlineContent = { Text(stringResource(R.string.session_pool_page_new)) },
            )
        }

        if (settings.sessionPools.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceBright,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = HugeIcons.MessageMultiple01,
                        contentDescription = null,
                        modifier = Modifier.size(36.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = stringResource(R.string.session_pool_page_empty),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(R.string.session_pool_page_empty_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        } else {
            settings.sessionPools.forEachIndexed { index, pool ->
                val memberCountText = stringResource(
                    R.string.session_pool_page_member_count,
                    pool.members.count { it.active },
                )
                AnimatedVisibility(
                    visible = rememberEntrance(true, staggerDelay(index)),
                    enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) +
                        slideInVertically(
                            animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                            initialOffsetY = { it / 8 },
                        ),
                ) {
                    CardGroup {
                        item(
                            onClick = { editingPool = pool },
                            leadingContent = { CardGroupIcon(HugeIcons.MessageMultiple01) },
                            supportingContent = {
                                Text(
                                    buildString {
                                        if (pool.description.isNotBlank()) {
                                            append(pool.description)
                                            append(" · ")
                                        }
                                        append(memberCountText)
                                        append(" · ")
                                        append(
                                            stringResource(
                                                if (pool.autoReturnEnabled) {
                                                    R.string.session_pool_page_auto_return_on
                                                } else {
                                                    R.string.session_pool_page_auto_return_off
                                                }
                                            )
                                        )
                                    }
                                )
                            },
                            headlineContent = { Text(pool.name) },
                        )
                    }
                }
            }
        }
    }

    editingPool?.let { pool ->
        SessionPoolEditSheet(
            pool = pool,
            settings = settings,
            onDismiss = {
                vm.clearEditingDraft()
                editingPool = null
            },
            onSave = { updated ->
                vm.save(updated)
                vm.loadAnonymousEnabled(updated.members.map { it.conversationId })
                vm.clearEditingDraft()
                editingPool = null
            },
            onDelete = {
                vm.delete(pool.id)
                vm.clearEditingDraft()
                editingPool = null
            },
            onStashDraft = vm::stashEditingDraft,
            // 导航前只摘掉面板，不清草稿：草稿已经 stash，返回后还要靠它恢复
            onCloseForNavigation = { editingPool = null },
            onOpenAnonymous = onOpenAnonymous,
            onOpenAnonymousSettings = onOpenAnonymousSettings,
            anonymousEnabled = anonymousEnabled,
            onSetAnonymousSubagentEnabled = onSetAnonymousSubagentEnabled,
            onLoadAnonymousEnabled = vm::loadAnonymousEnabled,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionPoolHelpSheet(onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "会话池帮助",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
            HelpSection(
                title = "会话池是什么",
                lines = listOf(
                    "让多个会话共享一条消息通道。每个成员有一个「tag」（短名），发送时用它指定目标。",
                    "一个会话目前只能加入一个池。",
                ),
            )
            HelpSection(
                title = "三种动作",
                lines = listOf(
                    "看（session_pool_query）：查看池内成员、未读数、最近消息",
                    "发（session_pool_send）：向指定 tag 投递一条消息",
                    "读（session_pool_receive）：展开发给自己的未读消息，并标记已读",
                ),
            )
            HelpSection(
                title = "两种投递方式（发送时选）",
                lines = listOf(
                    "静默：消息只放进对方的池子里，不叫醒对方。对方下次主动查时才会看到。",
                    "活跃：消息放进池子，同时叫醒对方处理一轮。会产生一次模型调用。",
                ),
            )
            HelpSection(
                title = "自动回传（池级）",
                lines = listOf(
                    "对方处理完成后，要不要把结果自动送回发起方。",
                    "关闭：不回传，发起方需自己来读",
                    "强制静默回传：结果落库，不叫醒发起方",
                    "强制活跃回传：结果送达并叫醒发起方",
                    "注意：这里的选择会覆盖单条消息里的参数，是池级的强制策略。",
                ),
            )
            HelpSection(
                title = "静默回传提醒（池级）",
                lines = listOf(
                    "当自动回传是「强制静默」时，结果可能一直没人注意。这一项决定要不要提醒发起方。",
                    "不提醒：结果只在池里躺着，发起方需自己查",
                    "消息通知：在发起方对话里放一张卡片，下次对话时自动带进上下文，不额外消耗额度",
                    "活跃：放卡片并立刻叫醒发起方，会产生一次模型调用",
                ),
            )
            HelpSection(
                title = "小提示",
                lines = listOf(
                    "自动回传有每小时次数上限，超过会自动关闭该池的自动回传",
                    "发起方会话离开池后，等待中的回传会被标记失败",
                    "错误回传独立于自动回传：即使回传关闭，处理失败仍会以静默方式告知",
                ),
            )
        }
    }
}

@Composable
private fun HelpSection(title: String, lines: List<String>) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            lines.forEach { line ->
                Text(
                    text = "• $line",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 20.sp,
                )
            }
        }
    }
}

@Composable
private fun SessionPoolSection(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceBright,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            content()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionPoolEditSheet(
    pool: SessionPoolConfig,
    settings: Settings,
    onDismiss: () -> Unit,
    onSave: (SessionPoolConfig) -> Unit,
    onDelete: () -> Unit,
    onOpenAnonymous: (Uuid) -> Unit = {},
    onOpenAnonymousSettings: (Uuid) -> Unit = {},
    onStashDraft: (SessionPoolConfig) -> Unit = {},
    onCloseForNavigation: () -> Unit = {},
    anonymousEnabled: Map<Uuid, Boolean> = emptyMap(),
    onSetAnonymousSubagentEnabled: (Uuid, Boolean) -> Unit = { _, _ -> },
    onLoadAnonymousEnabled: (Collection<Uuid>) -> Unit = {},
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    // ModalBottomSheet 是独立窗口，会把主窗口的导航转场整个挡住；
    // 直接 navigate 时面板被瞬间销毁，看起来就是「闪一下」。先走完收起动画再跳。
    fun navigateAfterSheetHidden(navigate: () -> Unit) {
        scope.launch {
            runCatching { sheetState.hide() }
            onCloseForNavigation()
            navigate()
        }
    }
    val isNew = remember(pool.id) { pool.name.isBlank() }
    var name by remember(pool.id) { mutableStateOf(pool.name) }
    var description by remember(pool.id) { mutableStateOf(pool.description) }
    val members = remember(pool.id) {
        mutableStateListOf<SessionPoolMember>().apply { addAll(pool.members) }
    }
    LaunchedEffect(members.map { it.conversationId }) {
        onLoadAnonymousEnabled(members.map { it.conversationId })
    }
    var showAddMember by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    var autoReturnPolicy by remember(pool.id) { mutableStateOf(pool.effectiveAutoReturnPolicy()) }
    var silentNotifyBehavior by remember(pool.id) {
        mutableStateOf(pool.effectiveSilentNotifyBehavior())
    }
    var errorRes by remember { mutableStateOf<Int?>(null) }

    // 面板里此刻的内容。跳去子代理页面之前存一份，返回后靠它恢复。
    // 旧字段一起归一化，否则 effectiveXxx() 会从旧值推导出和界面不一致的结果。
    fun currentDraft() = pool.copy(
        name = name.trim(),
        description = description.trim(),
        members = members.toList(),
        autoReturnEnabled = autoReturnPolicy != AutoReturnPolicy.NOT_FORCED,
        autoReturnMode = when (autoReturnPolicy) {
            AutoReturnPolicy.FORCED_ACTIVE -> AutoReturnMode.ACTIVE
            AutoReturnPolicy.FORCED_PASSIVE -> AutoReturnMode.PASSIVE
            AutoReturnPolicy.FORCED_NONE,
            AutoReturnPolicy.NOT_FORCED -> AutoReturnMode.INHERIT
        },
        autoReturnPolicy = autoReturnPolicy,
        silentNotifyEnabled = silentNotifyBehavior == SilentNotifyBehavior.NOTICE,
        silentNotifyBehavior = silentNotifyBehavior,
    )

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 标题区：M3 圆形图标 + 标题 + 说明
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    Icon(
                        imageVector = HugeIcons.MessageMultiple01,
                        contentDescription = null,
                        modifier = Modifier
                            .padding(12.dp)
                            .size(24.dp),
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(
                            if (isNew) R.string.session_pool_page_new else R.string.session_pool_page_edit
                        ),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(R.string.session_pool_page_sheet_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            SessionPoolSection(title = stringResource(R.string.session_pool_page_basic_info)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.session_pool_page_name)) },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.session_pool_page_description)) },
                    minLines = 2,
                    maxLines = 4,
                    shape = MaterialTheme.shapes.medium,
                )
            }

            SessionPoolSection(title = stringResource(R.string.session_pool_page_auto_return_policy)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.session_pool_page_auto_return_force),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = stringResource(R.string.session_pool_page_auto_return_force_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = autoReturnPolicy != AutoReturnPolicy.NOT_FORCED,
                        onCheckedChange = { checked ->
                            autoReturnPolicy = if (checked) {
                                // 打开时默认强制静默；已经在强制档位就保持不变
                                if (autoReturnPolicy == AutoReturnPolicy.NOT_FORCED) {
                                    AutoReturnPolicy.FORCED_PASSIVE
                                } else {
                                    autoReturnPolicy
                                }
                            } else {
                                AutoReturnPolicy.NOT_FORCED
                            }
                        },
                    )
                }
                AnimatedVisibility(
                    visible = autoReturnPolicy != AutoReturnPolicy.NOT_FORCED,
                    enter = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) + fadeIn(),
                    exit = shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()) + fadeOut(),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        // Miuix 风格胶囊分段：灰色槽底 + 白色选中块
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            listOf(
                                AutoReturnPolicy.FORCED_NONE to R.string.session_pool_page_auto_return_forced_none,
                                AutoReturnPolicy.FORCED_PASSIVE to R.string.session_pool_page_auto_return_forced_passive,
                                AutoReturnPolicy.FORCED_ACTIVE to R.string.session_pool_page_auto_return_forced_active,
                            ).forEach { (policy, label) ->
                                val selected = autoReturnPolicy == policy
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(
                                            if (selected) MaterialTheme.colorScheme.surface else Color.Transparent
                                        )
                                        .clickable { autoReturnPolicy = policy }
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = stringResource(label),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        Text(
                            text = stringResource(
                                when (autoReturnPolicy) {
                                    AutoReturnPolicy.FORCED_NONE ->
                                        R.string.session_pool_page_auto_return_forced_none_desc
                                    AutoReturnPolicy.FORCED_ACTIVE ->
                                        R.string.session_pool_page_auto_return_forced_active_desc
                                    else ->
                                        R.string.session_pool_page_auto_return_forced_passive_desc
                                }
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                AnimatedVisibility(
                    visible = autoReturnPolicy == AutoReturnPolicy.NOT_FORCED,
                    enter = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) + fadeIn(),
                    exit = shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()) + fadeOut(),
                ) {
                    Text(
                        text = stringResource(R.string.session_pool_page_auto_return_not_forced_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            SessionPoolSection(title = stringResource(R.string.session_pool_page_silent_behavior)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.session_pool_page_silent_behavior_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = silentNotifyBehavior == SilentNotifyBehavior.SILENT,
                            onClick = { silentNotifyBehavior = SilentNotifyBehavior.SILENT },
                            label = { Text(stringResource(R.string.session_pool_page_silent_silent)) },
                        )
                        FilterChip(
                            selected = silentNotifyBehavior == SilentNotifyBehavior.NOTICE,
                            onClick = { silentNotifyBehavior = SilentNotifyBehavior.NOTICE },
                            label = { Text(stringResource(R.string.session_pool_page_silent_notice)) },
                        )
                        FilterChip(
                            selected = silentNotifyBehavior == SilentNotifyBehavior.ACTIVE,
                            onClick = { silentNotifyBehavior = SilentNotifyBehavior.ACTIVE },
                            label = { Text(stringResource(R.string.session_pool_page_silent_active)) },
                        )
                    }
                }
            }

            // 成员区标题
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.session_pool_page_members),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = stringResource(R.string.session_pool_page_member_count, members.count { it.active }),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FilledTonalButton(onClick = { showAddMember = true }) {
                    Icon(HugeIcons.Add01, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.session_pool_page_add_member))
                }
            }

            // 成员卡片：Material You surfaceBright 卡片
            Column(
                modifier = Modifier.animateContentSize(
                    animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                members.forEachIndexed { index, member ->
                    AnimatedVisibility(
                        visible = rememberEntrance(true, staggerDelay(index)),
                        enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) +
                            slideInVertically(
                                animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                                initialOffsetY = { it / 4 },
                            ),
                    ) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surfaceBright,
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    ) {
                                        Icon(
                                            imageVector = HugeIcons.Chat01,
                                            contentDescription = null,
                                            modifier = Modifier
                                                .padding(8.dp)
                                                .size(16.dp),
                                        )
                                    }
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = member.memberNameOrId(),
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = stringResource(R.string.session_pool_page_member_number, index + 1),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        if (!member.active) {
                                            Text(
                                                text = stringResource(R.string.session_pool_page_member_left),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.error,
                                            )
                                        }
                                    }
                                    var memberMenuOpen by remember(member.conversationId) { mutableStateOf(false) }
                                    Box {
                                        IconButton(onClick = { memberMenuOpen = true }) {
                                            Icon(HugeIcons.MoreVertical, contentDescription = "更多")
                                        }
                                        DropdownMenu(
                                            expanded = memberMenuOpen,
                                            onDismissRequest = { memberMenuOpen = false },
                                        ) {
                                            val enabled = anonymousEnabled[member.conversationId] == true
                                            DropdownMenuItem(
                                                text = { Text("启用子代理") },
                                                trailingIcon = {
                                                    Switch(
                                                        checked = enabled,
                                                        onCheckedChange = null,
                                                    )
                                                },
                                                onClick = {
                                                    onSetAnonymousSubagentEnabled(member.conversationId, !enabled)
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = { Text("子代理设置") },
                                                onClick = {
                                                    memberMenuOpen = false
                                                    onStashDraft(currentDraft())
                                                    navigateAfterSheetHidden {
                                                        onOpenAnonymousSettings(member.conversationId)
                                                    }
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = { Text("子代理会话") },
                                                onClick = {
                                                    memberMenuOpen = false
                                                    onStashDraft(currentDraft())
                                                    navigateAfterSheetHidden {
                                                        onOpenAnonymous(member.conversationId)
                                                    }
                                                },
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = {
                                            members[index] = member.copy(active = !member.active)
                                        },
                                    ) {
                                        Icon(
                                            imageVector = if (member.active) HugeIcons.Delete02 else HugeIcons.Add01,
                                            contentDescription = stringResource(
                                                if (member.active) R.string.session_pool_page_delete
                                                else R.string.session_pool_page_restore_member
                                            ),
                                            tint = if (member.active) MaterialTheme.colorScheme.error
                                            else MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                                OutlinedTextField(
                                    value = member.tag,
                                    onValueChange = { value -> members[index] = member.copy(tag = value.trim()) },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text(stringResource(R.string.session_pool_page_member_tag)) },
                                    singleLine = true,
                                    enabled = member.active,
                                    shape = MaterialTheme.shapes.medium,
                                )
                                OutlinedTextField(
                                    value = member.description,
                                    onValueChange = { value -> members[index] = member.copy(description = value) },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text(stringResource(R.string.session_pool_page_member_desc)) },
                                    minLines = 1,
                                    maxLines = 3,
                                    enabled = member.active,
                                    shape = MaterialTheme.shapes.medium,
                                )
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = errorRes != null,
                enter = expandVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) +
                    fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
                exit = shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()) +
                    fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
            ) {
                errorRes?.let { res ->
                    Text(
                        text = stringResource(res),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!isNew) {
                    TextButton(
                        onClick = { showDelete = true },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) {
                        Icon(HugeIcons.Delete02, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.session_pool_page_delete))
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.session_pool_page_cancel))
                }
                Button(
                    onClick = {
                        val tags = members.filter { it.active }.map { it.tag }
                        errorRes = when {
                            name.isBlank() -> R.string.session_pool_page_name_required
                            members.none { it.active } -> R.string.session_pool_page_members_required
                            tags.any { it.isBlank() } -> R.string.session_pool_page_tag_blank
                            tags.distinct().size != tags.size -> R.string.session_pool_page_tag_duplicate
                            else -> null
                        }
                        if (errorRes == null) {
                            onSave(
                                pool.copy(
                                    name = name.trim(),
                                    description = description.trim(),
                                    members = members.toList(),
                                    autoReturnEnabled = autoReturnPolicy != AutoReturnPolicy.NOT_FORCED,
                                    // 旧字段写回一个等价的值，旧读者不会看到矛盾状态
                                    autoReturnMode = when (autoReturnPolicy) {
                                        AutoReturnPolicy.FORCED_ACTIVE -> AutoReturnMode.ACTIVE
                                        AutoReturnPolicy.FORCED_PASSIVE -> AutoReturnMode.PASSIVE
                                        AutoReturnPolicy.FORCED_NONE,
                                        AutoReturnPolicy.NOT_FORCED -> AutoReturnMode.INHERIT
                                    },
                                    autoReturnPolicy = autoReturnPolicy,
                                    silentNotifyBehavior = silentNotifyBehavior,
                                )
                            )
                        }
                    },
                    enabled = name.isNotBlank() && members.any { it.active },
                ) {
                    Text(stringResource(R.string.session_pool_page_save))
                }
            }
        }
    }

    if (showAddMember) {
        SessionPoolMemberPickerDrawer(
            initialAssistantId = settings.assistantId,
            settings = settings,
            excludedConversationIds = members.filter { it.active }.map { it.conversationId }.toSet(),
            currentPoolId = pool.id,
            existingPools = settings.sessionPools,
            onDismiss = { showAddMember = false },
            onPick = { conversation ->
                val existingIndex = members.indexOfFirst { it.conversationId == conversation.id }
                if (existingIndex >= 0) {
                    val existing = members[existingIndex]
                    members[existingIndex] = existing.copy(
                        active = true,
                        tag = existing.tag.takeIf { it.isNotBlank() }
                            ?: conversation.title.takeIf { it.isNotBlank() }
                            ?: "session-${members.count { it.active } + 1}",
                    )
                } else {
                    members.add(
                        SessionPoolMember(
                            conversationId = conversation.id,
                            tag = conversation.title.takeIf { it.isNotBlank() }
                                ?: "session-${members.count { it.active } + 1}",
                        )
                    )
                }
                showAddMember = false
            },
        )
    }

    if (showDelete) {
        AlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text(stringResource(R.string.session_pool_page_delete_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    showDelete = false
                    onDelete()
                }) {
                    Text(stringResource(R.string.session_pool_page_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDelete = false }) {
                    Text(stringResource(R.string.session_pool_page_cancel))
                }
            },
        )
    }
}

@Composable
private fun SessionPoolMember.memberNameOrId(): String =
    tag.takeIf { it.isNotBlank() } ?: conversationId.toString().take(8)

/**
 * Material3 模态抽屉：用户信息 + 助手选择器 + 可加入的会话列表。
 * 使用 ModalNavigationDrawer 自带的标准遮罩、手势与开关动画。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionPoolMemberPickerDrawer(
    initialAssistantId: Uuid,
    settings: Settings,
    excludedConversationIds: Set<Uuid>,
    currentPoolId: Uuid,
    existingPools: List<SessionPoolConfig>,
    onDismiss: () -> Unit,
    onPick: (Conversation) -> Unit,
) {
    val repo: ConversationRepository = koinInject()
    var assistantId by remember { mutableStateOf(initialAssistantId) }
    val conversations by produceState<List<Conversation>>(initialValue = emptyList(), assistantId) {
        value = repo.getConversationsOfAssistant(assistantId).first()
    }
    var visible by remember { mutableStateOf(false) }
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        started = true
        visible = true
    }
    // 退出动画播完再真正移除
    LaunchedEffect(visible, started) {
        if (started && !visible) {
            delay(220)
            onDismiss()
        }
    }
    val scrimAlpha by animateFloatAsState(
        targetValue = if (visible) 0.32f else 0f,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "memberPickerScrim",
    )

    val availableConversations = conversations.filter { conversation ->
        conversation.id !in excludedConversationIds &&
            existingPools.none { pool ->
                pool.id != currentPoolId &&
                    pool.members.any { it.conversationId == conversation.id && it.active }
            }
    }

    Dialog(
        onDismissRequest = { visible = false },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // 可点击遮罩：点击收起
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = scrimAlpha))
                    .clickable(onClick = { visible = false }),
            )
            // Material3 抽屉：滑入/滑出 + 淡入淡出
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.CenterStart,
            ) {
                AnimatedVisibility(
                    visible = visible,
                    enter = slideInHorizontally(
                        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                        initialOffsetX = { -it },
                    ) + fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()),
                    exit = slideOutHorizontally(
                        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                        targetOffsetX = { -it },
                    ) + fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
                ) {
                    ModalDrawerSheet(
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(320.dp),
                        drawerContainerColor = MaterialTheme.colorScheme.surfaceBright,
                    ) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            // 用户信息区
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                val nickname = settings.displaySetting.userNickname
                                    .ifBlank { stringResource(R.string.user_default_name) }
                                UIAvatar(
                                    name = nickname,
                                    value = settings.displaySetting.userAvatar,
                                    modifier = Modifier.size(56.dp),
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = nickname,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Greeting(style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            AssistantPicker(
                                settings = settings.copy(assistantId = assistantId),
                                onSelectAssistant = { assistantId = it.id },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                onClickSetting = {},
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            // 列表标题
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 24.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.session_pool_page_add_member),
                                        style = MaterialTheme.typography.titleMedium,
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.session_pool_page_member_count,
                                            availableConversations.size,
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (availableConversations.isEmpty()) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(32.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    Icon(
                                        imageVector = HugeIcons.Chat01,
                                        contentDescription = null,
                                        modifier = Modifier.size(40.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Spacer(Modifier.height(12.dp))
                                    Text(
                                        text = stringResource(R.string.session_pool_page_no_conversations),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            } else {
                                LazyColumn(
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    items(
                                        items = availableConversations,
                                        key = { it.id.toString() },
                                    ) { conversation ->
                                        NavigationDrawerItem(
                                            label = {
                                                Text(
                                                    text = conversation.title.ifBlank {
                                                        conversation.id.toString().take(8)
                                                    },
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            },
                                            selected = false,
                                            onClick = { onPick(conversation) },
                                            icon = { Icon(HugeIcons.Chat01, contentDescription = null) },
                                            modifier = Modifier
                                                .padding(horizontal = 8.dp)
                                                .animateItem(),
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

/**
 * 入场错峰：曲线统一走 [MaterialTheme.motionScheme]，逐条延迟保留。
 * 与 SettingDiffusionModePage / DiffusionPresetEditorPage 里的同名实现一致。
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

private fun staggerDelay(index: Int): Int = (index * 50).coerceAtMost(180)
