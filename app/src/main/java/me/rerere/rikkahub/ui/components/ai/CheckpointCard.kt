package me.rerere.rikkahub.ui.components.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.rerere.ai.core.MessageRole
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowUpRight01
import me.rerere.hugeicons.stroke.Delete01
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.model.CheckpointEntry
import me.rerere.rikkahub.data.model.CheckpointStatus
import me.rerere.rikkahub.ui.components.richtext.MarkdownBlock

internal const val PREVIEW_LINES = 3

/**
 * 停用最后一个生效中的检查点时要先警告：完整历史会直接发给模型。
 * 页面和对话框共用这一份判断。
 */
internal fun requiresDisableConfirmation(
    entries: List<CheckpointEntry>,
    entry: CheckpointEntry,
): Boolean = entry.status == CheckpointStatus.ACTIVE &&
    entries.count { it.status != CheckpointStatus.DISABLED } == 1

@Composable
internal fun CheckpointCard(
    ordinal: Int,
    entry: CheckpointEntry,
    generating: Boolean,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit,
    onJumpToMessage: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable(entry.message.id) { mutableStateOf(false) }
    val summary = remember(entry.message) { entry.message.toText() }

    Surface(
        modifier = modifier.fillMaxWidth(),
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

            if (entry.coveredFirstExcerpt != null) {
                CoveredRangeBlock(
                    firstExcerpt = entry.coveredFirstExcerpt,
                    firstRole = entry.coveredFirstRole,
                    lastExcerpt = entry.coveredLastExcerpt,
                    lastRole = entry.coveredLastRole,
                )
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

            if (onJumpToMessage != null) {
                TextButton(
                    onClick = onJumpToMessage,
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                ) {
                    Icon(
                        imageVector = HugeIcons.ArrowUpRight01,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.size(4.dp))
                    Text(
                        text = stringResource(R.string.chat_page_compress_jump_to_message),
                        style = MaterialTheme.typography.labelLarge,
                    )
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
internal fun CheckpointStatusChip(status: CheckpointStatus) {
    val container: androidx.compose.ui.graphics.Color
    val content: androidx.compose.ui.graphics.Color
    val label: String
    when (status) {
        CheckpointStatus.ACTIVE -> {
            container = MaterialTheme.colorScheme.primaryContainer
            content = MaterialTheme.colorScheme.onPrimaryContainer
            label = stringResource(R.string.chat_page_compress_status_active)
        }
        CheckpointStatus.INJECTED -> {
            container = MaterialTheme.colorScheme.surfaceContainerHighest
            content = MaterialTheme.colorScheme.onSurfaceVariant
            label = stringResource(R.string.chat_page_compress_status_injected)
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
internal fun formatCheckpointTime(entry: CheckpointEntry): String {
    val time = entry.message.createdAt
    fun pad(value: Int, width: Int = 2) = value.toString().padStart(width, '0')
    return "${pad(time.year, 4)}-${pad(time.monthNumber)}-${pad(time.dayOfMonth)} " +
        "${pad(time.hour)}:${pad(time.minute)}"
}

/**
 * 覆盖区间：让用户认出这段压缩覆盖了哪一段对话。
 * 左侧 3dp 竖条只是装饰，不参与语义。
 */
@Composable
private fun CoveredRangeBlock(
    firstExcerpt: String?,
    firstRole: MessageRole?,
    lastExcerpt: String?,
    lastRole: MessageRole?,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
    ) {
        Box {
            Column(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                RangeRow(
                    label = stringResource(R.string.chat_page_compress_range_from),
                    excerpt = firstExcerpt,
                    role = firstRole,
                )
                if (lastExcerpt != null) {
                    RangeRow(
                        label = stringResource(R.string.chat_page_compress_range_to),
                        excerpt = lastExcerpt,
                        role = lastRole,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.outlineVariant)
            )
        }
    }
}

@Composable
private fun RangeRow(
    label: String,
    excerpt: String?,
    role: MessageRole?,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(16.dp),
        )
        Text(
            text = excerpt?.let { coveredRolePrefix(role) + it }.orEmpty(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 覆盖消息的角色前缀：用户「你：」，其余「助手：」。 */
private fun coveredRolePrefix(role: MessageRole?): String =
    if (role == MessageRole.USER) "你：" else "助手："
