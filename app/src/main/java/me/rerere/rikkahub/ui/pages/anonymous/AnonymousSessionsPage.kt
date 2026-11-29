package me.rerere.rikkahub.ui.pages.anonymous

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.ai.ui.UIMessagePart
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowDown01
import me.rerere.hugeicons.stroke.ArrowUp01
import me.rerere.hugeicons.stroke.Settings02
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.anonymous.AnonymousTask
import me.rerere.rikkahub.data.anonymous.AnonymousTaskStore
import me.rerere.rikkahub.data.anonymous.TaskStatus
import me.rerere.rikkahub.data.anonymous.resolveAnonymousConfig
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.service.ChatService
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.context.LocalToaster
import me.rerere.rikkahub.ui.theme.CustomColors
import me.rerere.ui.toast.ToastType
import org.koin.compose.koinInject
import kotlinx.coroutines.launch
import kotlin.uuid.Uuid

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnonymousSessionsPage(hostId: String) {
    val hostUuid = remember(hostId) { Uuid.parse(hostId) }
    val repo: ConversationRepository = koinInject()
    val taskStore: AnonymousTaskStore = koinInject()
    val chatService: ChatService = koinInject()
    val settingsStore: SettingsStore = koinInject()
    val toaster = LocalToaster.current
    val navController = LocalNavController.current
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val scope = rememberCoroutineScope()

    var host by remember { mutableStateOf<Conversation?>(null) }
    var showCreate by remember { mutableStateOf(false) }
    val allTasks by taskStore.tasks.collectAsStateWithLifecycle()
    val tasks = allTasks.filter { it.hostConversationId == hostUuid }
    val activeTasks = tasks.filter { it.status != TaskStatus.ARCHIVED }
    val archivedTasks = tasks.filter { it.status == TaskStatus.ARCHIVED }
    var archivedExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(hostUuid) {
        host = repo.getConversationById(hostUuid)
        taskStore.ensureLoaded()
    }

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("匿名会话") },
                navigationIcon = { BackButton() },
                actions = {
                    IconButton(onClick = {
                        navController.navigate(Screen.AnonymousHostSettings(hostId))
                    }) {
                        Icon(HugeIcons.Settings02, contentDescription = "子代理初始化设置")
                    }
                },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors,
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                val enabled = host?.config?.anonymousSubagentEnabled == true
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(
                        containerColor = if (enabled) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.errorContainer
                        },
                        contentColor = if (enabled) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onErrorContainer
                        },
                    ),
                ) {
                    Text(
                        text = if (enabled) {
                            "宿主 AI 可通过 anonymous_start 创建子代理任务。"
                        } else {
                            "当前会话未启用子代理工具，宿主 AI 无法调用 anonymous_start。可在会话池成员卡片菜单中开启。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
            item {
                Text(
                    text = "这些会话只与宿主通信，不会出现在普通会话列表或池成员选择器里。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 20.sp,
                )
            }
            if (activeTasks.isEmpty() && archivedTasks.isEmpty()) {
                item {
                    Text(
                        text = "还没有匿名子代理。宿主对话调用 anonymous_start，或点下面新建。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(activeTasks, key = { it.id.toString() }) { task ->
                AnonymousTaskCard(
                    task = task,
                    onClick = {
                        navController.navigate(Screen.Chat(task.childConversationId.toString()))
                    },
                    onEdit = {
                        navController.navigate(Screen.AnonymousEdit(task.childConversationId.toString()))
                    },
                )
            }
            if (archivedTasks.isNotEmpty()) {
                item {
                    TextButton(
                        onClick = { archivedExpanded = !archivedExpanded },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = if (archivedExpanded) HugeIcons.ArrowUp01 else HugeIcons.ArrowDown01,
                            contentDescription = null,
                        )
                        Text(
                            text = "已归档（${archivedTasks.size}）",
                            modifier = Modifier.padding(start = 6.dp),
                        )
                    }
                }
                if (archivedExpanded) {
                    items(archivedTasks, key = { "archived-${it.id}" }) { task ->
                        AnonymousTaskCard(
                            task = task,
                            onClick = {
                                navController.navigate(Screen.Chat(task.childConversationId.toString()))
                            },
                            onEdit = {
                                navController.navigate(Screen.AnonymousEdit(task.childConversationId.toString()))
                            },
                        )
                    }
                }
            }
            item {
                Button(
                    onClick = { showCreate = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("+ 新建子代理")
                }
            }
        }
    }

    if (showCreate) {
        CreateAnonymousDialog(
            onDismiss = { showCreate = false },
            onConfirm = { title, prompt ->
                val currentHost = host ?: return@CreateAnonymousDialog
                showCreate = false
                scope.launch {
                    val settings = settingsStore.awaitLoaded()
                    val resolved = runCatching { resolveAnonymousConfig(settings, currentHost) }
                        .getOrElse {
                            toaster.show(it.message ?: "子代理配置不可用", type = ToastType.Error)
                            return@launch
                        }
                    val child = runCatching {
                        chatService.newAnonymousConversation(currentHost, title, resolved)
                    }.getOrElse {
                        toaster.show(it.message ?: "创建子代理失败", type = ToastType.Error)
                        return@launch
                    }
                    val task = AnonymousTask(
                        hostConversationId = currentHost.id,
                        childConversationId = child.id,
                        title = title,
                        prompt = prompt,
                        status = TaskStatus.RUNNING,
                        modelPresetId = resolved.modelPresetId,
                        toolPresetId = resolved.toolPresetId,
                        promptPresetId = resolved.promptPresetId,
                        resolvedSummary = resolved.summary,
                        startedAt = System.currentTimeMillis(),
                    )
                    taskStore.add(task)
                    val promptNodeId = chatService.sendMessageAndAwaitUserNode(
                        conversationId = child.id,
                        content = listOf(UIMessagePart.Text(prompt)),
                        answer = true,
                    )
                    if (promptNodeId != null) {
                        taskStore.update(task.id) { it.copy(startNodeId = promptNodeId) }
                    }
                }
            },
        )
    }
}

@Composable
private fun AnonymousTaskCard(task: AnonymousTask, onClick: () -> Unit, onEdit: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = task.title.ifBlank { "子代理" },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = statusLabel(task.status),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    IconButton(onClick = onEdit) {
                        Icon(
                            imageVector = HugeIcons.Settings02,
                            contentDescription = "自定义模式",
                        )
                    }
                }
            }
            Text(
                text = task.result?.take(80) ?: task.error?.take(80) ?: task.prompt.take(80),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
            )
        }
    }
}

private fun statusLabel(status: TaskStatus): String = when (status) {
    TaskStatus.QUEUED -> "排队"
    TaskStatus.RUNNING -> "运行中"
    TaskStatus.DONE -> "完成"
    TaskStatus.FAILED -> "失败"
    TaskStatus.CANCELLED -> "已取消"
    TaskStatus.ARCHIVED -> "已归档"
}

@Composable
private fun CreateAnonymousDialog(onDismiss: () -> Unit, onConfirm: (String, String) -> Unit) {
    var title by remember { mutableStateOf("") }
    var prompt by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新建匿名子代理") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("名称") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("任务提示词") },
                    minLines = 3,
                    maxLines = 6,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (title.isNotBlank() && prompt.isNotBlank()) onConfirm(title.trim(), prompt.trim()) },
                enabled = title.isNotBlank() && prompt.isNotBlank(),
            ) { Text("开始") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
