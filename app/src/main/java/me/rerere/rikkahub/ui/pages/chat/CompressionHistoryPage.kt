package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.model.CheckpointEntry
import me.rerere.rikkahub.data.model.CheckpointStatus
import me.rerere.rikkahub.data.model.checkpointEntries
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.richtext.MarkdownBlock
import me.rerere.ui.components.RikkaConfirmDialog
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

private const val PREVIEW_LINES = 3

/**
 * 压缩历史：列出会话里的每一个压缩检查点，可启用/停用或删除。
 * 只有最后一个启用的检查点真正决定发给模型的历史从哪里开始。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompressionHistoryPage(
    id: String,
    vm: CompressionHistoryVM = koinViewModel(parameters = { parametersOf(id) }),
) {
    val conversation by vm.conversation.collectAsStateWithLifecycle()
    val generating by vm.isGenerating.collectAsStateWithLifecycle()
    val entries = remember(conversation.messageNodes) {
        conversation.currentMessages.checkpointEntries()
    }
    // 只允许停用一次最后一个启用的检查点：确认框里要说清楚后果
    var pendingDisable by remember { mutableStateOf<CheckpointEntry?>(null) }
    var pendingDelete by remember { mutableStateOf<CheckpointEntry?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.chat_page_compress_history)) },
                navigationIcon = { BackButton() },
            )
        }
    ) { innerPadding ->
        if (entries.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.chat_page_compress_history_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 12.dp,
                end = 12.dp,
                top = innerPadding.calculateTopPadding() + 8.dp,
                bottom = innerPadding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(entries, key = { _, entry -> entry.message.id }) { index, entry ->
                CheckpointCard(
                    ordinal = index + 1,
                    entry = entry,
                    generating = generating,
                    onToggle = { enabled ->
                        val activeCount = entries.count { it.status != CheckpointStatus.DISABLED }
                        // 停用最后一个生效的检查点时先警告：完整历史会直接发给模型
                        if (!enabled && entry.status == CheckpointStatus.ACTIVE && activeCount == 1) {
                            pendingDisable = entry
                        } else {
                            vm.setCheckpointEnabled(entry.message.id, enabled)
                        }
                    },
                    onDelete = { pendingDelete = entry },
                )
            }
        }
    }

    pendingDisable?.let { entry ->
        RikkaConfirmDialog(
            show = true,
            title = stringResource(R.string.chat_page_compress_disable_last_title),
            confirmText = stringResource(R.string.confirm),
            dismissText = stringResource(R.string.cancel),
            onConfirm = {
                pendingDisable = null
                vm.setCheckpointEnabled(entry.message.id, false)
            },
            onDismiss = { pendingDisable = null },
            text = {
                Text(stringResource(R.string.chat_page_compress_disable_last_message))
            },
        )
    }

    pendingDelete?.let { entry ->
        RikkaConfirmDialog(
            show = true,
            title = stringResource(R.string.chat_page_compress_delete_confirm_title),
            confirmText = stringResource(R.string.delete),
            dismissText = stringResource(R.string.cancel),
            onConfirm = {
                pendingDelete = null
                vm.deleteCheckpoint(entry.message.id)
            },
            onDismiss = { pendingDelete = null },
            text = {
                Text(stringResource(R.string.chat_page_compress_delete_confirm_message))
            },
        )
    }
}

@Composable
private fun CheckpointCard(
    ordinal: Int,
    entry: CheckpointEntry,
    generating: Boolean,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    var expanded by rememberSaveable(entry.message.id) { mutableStateOf(false) }
    val summary = remember(entry.message) { entry.message.toText() }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "#$ordinal",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = formatCheckpointTime(entry),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                CheckpointStatusChip(status = entry.status)
            }

            Text(
                text = stringResource(
                    R.string.chat_page_compress_covered_summary,
                    entry.coveredNodeCount,
                    entry.summaryCharCount,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (expanded) {
                MarkdownBlock(content = summary)
                TextButton(onClick = { expanded = false }) {
                    Text(stringResource(R.string.chat_page_compress_collapse))
                }
            } else {
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = PREVIEW_LINES,
                    overflow = TextOverflow.Ellipsis,
                )
                TextButton(onClick = { expanded = true }) {
                    Text(stringResource(R.string.chat_page_compress_expand))
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Switch(
                    checked = entry.message.checkpointEnabled,
                    onCheckedChange = { enabled -> onToggle(enabled) },
                    enabled = !generating,
                )
                Spacer(Modifier.weight(1f))
                IconButton(
                    onClick = onDelete,
                    enabled = !generating,
                ) {
                    Icon(
                        imageVector = HugeIcons.Delete01,
                        contentDescription = stringResource(R.string.delete),
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@Composable
private fun CheckpointStatusChip(status: CheckpointStatus) {
    val container: androidx.compose.ui.graphics.Color
    val content: androidx.compose.ui.graphics.Color
    val label: String
    when (status) {
        CheckpointStatus.ACTIVE -> {
            container = MaterialTheme.colorScheme.primaryContainer
            content = MaterialTheme.colorScheme.onPrimaryContainer
            label = stringResource(R.string.chat_page_compress_status_active)
        }
        CheckpointStatus.OVERRIDDEN -> {
            container = MaterialTheme.colorScheme.surfaceContainerHighest
            content = MaterialTheme.colorScheme.onSurfaceVariant
            label = stringResource(R.string.chat_page_compress_status_overridden)
        }
        CheckpointStatus.DISABLED -> {
            container = MaterialTheme.colorScheme.surfaceContainerHighest
            content = MaterialTheme.colorScheme.outline
            label = stringResource(R.string.chat_page_compress_status_disabled)
        }
    }
    Surface(
        shape = MaterialTheme.shapes.small,
        color = container,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = content,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

/** 检查点创建时间，固定成 yyyy-MM-dd HH:mm，不跟随系统格式。 */
private fun formatCheckpointTime(entry: CheckpointEntry): String {
    val time = entry.message.createdAt
    fun pad(value: Int, width: Int = 2) = value.toString().padStart(width, '0')
    return "${pad(time.year, 4)}-${pad(time.monthNumber)}-${pad(time.dayOfMonth)} " +
        "${pad(time.hour)}:${pad(time.minute)}"
}
