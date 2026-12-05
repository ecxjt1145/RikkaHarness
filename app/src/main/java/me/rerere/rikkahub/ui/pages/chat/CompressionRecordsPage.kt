package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.FilledTonalButton
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import me.rerere.ai.ui.UIMessage
import me.rerere.rikkahub.data.model.LegacySummaryCandidate
import me.rerere.rikkahub.data.model.legacySummaryCandidates
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.Search01
import me.rerere.hugeicons.stroke.SearchRemove
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.model.CheckpointEntry
import me.rerere.rikkahub.data.model.CheckpointStatus
import me.rerere.rikkahub.data.model.checkpointEntries
import me.rerere.rikkahub.ui.components.ai.CheckpointCard
import me.rerere.rikkahub.ui.components.ai.requiresDisableConfirmation
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.utils.plus
import me.rerere.ui.components.RikkaConfirmDialog
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

private val SearchBarHeight = 52.dp
private const val EmptyKey = "CompressionRecordsEmpty"
private const val LegacySectionKey = "CompressionRecordsLegacy"
// 超过这个数量，侧边圆点会挤在一起，改为缩小尺寸
private const val CROWDED_DOT_COUNT = 12

/**
 * 压缩记录：全屏列出会话里的每一个压缩检查点，可启用/停用、删除，或跳回对话。
 * 顶部是常驻的圆形搜索框，右侧是时间轴式的导航圆点。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompressionRecordsPage(
    id: String,
    onJumpToNode: (Int) -> Unit,
    vm: CompressionHistoryVM = koinViewModel(parameters = { parametersOf(id) }),
) {
    val conversation by vm.conversation.collectAsStateWithLifecycle()
    val generating by vm.isGenerating.collectAsStateWithLifecycle()

    var searchQuery by rememberSaveable { mutableStateOf("") }
    val query = searchQuery.trim()

    val entries = remember(conversation.messageNodes) {
        conversation.currentMessages.checkpointEntries()
    }
    val filtered = remember(entries, query) {
        if (query.isEmpty()) entries else entries.filter { it.matches(query) }
    }

    // 未纳管的旧摘要：识别是只读的，加入管理才写库
    val legacyCandidates = remember(conversation.messageNodes) {
        conversation.legacySummaryCandidates()
    }
    val filteredCandidates = remember(legacyCandidates, query) {
        if (query.isEmpty()) {
            legacyCandidates
        } else {
            legacyCandidates.filter { it.message.toText().contains(query, ignoreCase = true) }
        }
    }
    // 卡片在列表里的下标 -> 跳回对话时滚动到的节点下标（检查点后面那个节点）
    val nodeIndexById = remember(conversation.messageNodes) {
        conversation.messageNodes.mapIndexed { index, node -> node.currentMessage.id to index + 1 }.toMap()
    }

    // 停用最后一个生效中的检查点前要确认；删除一律先确认
    var pendingDisable by remember { mutableStateOf<CheckpointEntry?>(null) }
    var pendingDelete by remember { mutableStateOf<CheckpointEntry?>(null) }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val currentCardIndex by remember {
        derivedStateOf {
            if (filtered.isEmpty()) -1 else listState.firstVisibleItemIndex.coerceIn(0, filtered.lastIndex)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.chat_page_compress_history)) },
                navigationIcon = { BackButton() },
                actions = {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    ) {
                        Text(
                            text = stringResource(
                                R.string.chat_page_compress_records_count,
                                entries.size,
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                        )
                    }
                },
            )
        }
    ) { innerPadding ->
        val searchBarTop = innerPadding.calculateTopPadding() + 8.dp
        val listTop = searchBarTop + SearchBarHeight + 12.dp

        Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp) + PaddingValues(
                    top = listTop,
                    bottom = 32.dp + innerPadding.calculateBottomPadding(),
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .topFadingEdge(listTop),
            ) {
                if (filteredCandidates.isNotEmpty()) {
                    item(key = LegacySectionKey) {
                        LegacySummarySection(
                            candidates = filteredCandidates,
                            generating = generating,
                            onAdopt = { candidate -> vm.adoptLegacySummary(candidate.message.id) },
                            onAdoptAll = { vm.adoptAllLegacySummaries() },
                        )
                    }
                }

                if (filtered.isEmpty() && filteredCandidates.isEmpty()) {
                    item(key = EmptyKey) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 96.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = HugeIcons.SearchRemove,
                                contentDescription = null,
                                modifier = Modifier.size(40.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = stringResource(R.string.search_page_no_results),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                itemsIndexed(filtered, key = { _, entry -> entry.message.id }) { index, entry ->
                    val nodeIndex = nodeIndexById[entry.message.id]
                    CheckpointCard(
                        ordinal = index + 1,
                        entry = entry,
                        generating = generating,
                        onToggle = { enabled ->
                            if (!enabled && requiresDisableConfirmation(entries, entry)) {
                                pendingDisable = entry
                            } else {
                                vm.setCheckpointEnabled(entry.message.id, enabled)
                            }
                        },
                        onDelete = { pendingDelete = entry },
                        onJumpToMessage = nodeIndex?.let { target ->
                            { onJumpToNode(target) }
                        },
                        modifier = Modifier.animateItem(),
                    )
                }
            }

            CompressionSearchBar(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = searchBarTop),
            )

            if (filtered.isNotEmpty()) {
                CheckpointRail(
                    entries = filtered,
                    currentIndex = currentCardIndex,
                    onSelect = { index -> scope.launch { listState.animateScrollToItem(index) } },
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(top = listTop),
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

/** 摘要正文或覆盖区间里任一段命中即可，忽略大小写。 */
private fun CheckpointEntry.matches(query: String): Boolean {
    val haystack = buildString {
        append(message.toText())
        coveredFirstExcerpt?.let { append(' ').append(it) }
        coveredLastExcerpt?.let { append(' ').append(it) }
    }
    return haystack.contains(query, ignoreCase = true)
}

/** 圆形搜索框，结构对齐对话概览页的 PreviewSearchBar。 */
@Composable
private fun CompressionSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(SearchBarHeight),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.padding(start = 18.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = HugeIcons.Search01,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = stringResource(R.string.chat_page_compress_search_hint),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        imageVector = HugeIcons.Cancel01,
                        contentDescription = stringResource(R.string.chat_page_cancel),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

/**
 * 右侧时间轴：一个检查点一个圆点，点一下滚到对应卡片。
 * 常驻显示（70% 透明度），不做自动隐藏。
 */
@Composable
private fun CheckpointRail(
    entries: List<CheckpointEntry>,
    currentIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val crowded = entries.size > CROWDED_DOT_COUNT
    Column(
        modifier = modifier
            .width(26.dp)
            .fillMaxHeight(0.7f)
            .padding(end = 4.dp)
            .alpha(0.7f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        entries.forEachIndexed { index, entry ->
            if (index > 0) {
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .weight(1f)
                        .background(MaterialTheme.colorScheme.outlineVariant)
                )
            }
            val isCurrent = index == currentIndex
            val color = when (entry.status) {
                CheckpointStatus.ACTIVE -> MaterialTheme.colorScheme.primary
                CheckpointStatus.INJECTED -> MaterialTheme.colorScheme.outlineVariant
                CheckpointStatus.DISABLED -> MaterialTheme.colorScheme.surfaceContainerHighest
            }
            val dotSize = when {
                isCurrent -> if (crowded) 6.dp else 9.dp
                entry.status == CheckpointStatus.ACTIVE -> if (crowded) 5.dp else 9.dp
                else -> if (crowded) 4.dp else 7.dp
            }
            Box(
                modifier = Modifier
                    .size(13.dp)
                    .clip(CircleShape)
                    .clickable { onSelect(index) },
                contentAlignment = Alignment.Center,
            ) {
                if (isCurrent) {
                    Box(
                        modifier = Modifier
                            .size(dotSize + 3.dp)
                            .border(1.5.dp, MaterialTheme.colorScheme.primary, CircleShape)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(dotSize)
                        .background(color, CircleShape)
                )
            }
        }
    }
}

/**
 * 未纳管的旧摘要：内容看起来是压缩摘要但没打标记，识别只读，点「加入管理」才写库。
 * 加入后默认停用，不会改变发给模型的内容。
 */
@Composable
private fun LegacySummarySection(
    candidates: List<LegacySummaryCandidate>,
    generating: Boolean,
    onAdopt: (LegacySummaryCandidate) -> Unit,
    onAdoptAll: () -> Unit,
) {
    val totalChars = remember(candidates) { candidates.sumOf { it.charCount } }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .dashedBorder(MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.chat_page_compress_legacy_title),
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = stringResource(
                        R.string.chat_page_compress_legacy_count,
                        candidates.size,
                        totalChars.toString(),
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = stringResource(R.string.chat_page_compress_legacy_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            candidates.forEach { candidate ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.small)
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "node#${candidate.nodeIndex}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = formatLegacyDate(candidate.message),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "${candidate.charCount} 字",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.weight(1f))
                        TextButton(
                            onClick = { onAdopt(candidate) },
                            enabled = !generating,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.chat_page_compress_legacy_adopt),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                    Text(
                        text = candidate.message.toText(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            FilledTonalButton(
                onClick = onAdoptAll,
                enabled = !generating,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.chat_page_compress_legacy_adopt_all, candidates.size))
            }
        }
    }
}

/** 候选摘要的日期，和检查点卡片用同一种格式。 */
private fun formatLegacyDate(message: UIMessage): String {
    val time = message.createdAt
    fun pad(value: Int, width: Int = 2) = value.toString().padStart(width, '0')
    return "${pad(time.year, 4)}-${pad(time.monthNumber)}-${pad(time.dayOfMonth)} " +
        "${pad(time.hour)}:${pad(time.minute)}"
}

/** 虚线边框：未纳管的区块要和已生效的检查点卡片明显区分。 */
private fun Modifier.dashedBorder(color: Color, shape: Shape): Modifier = this.drawWithCache {
    val stroke = Stroke(
        width = 1.dp.toPx(),
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())),
    )
    val outline = shape.createOutline(size, layoutDirection, this)
    onDrawWithContent {
        drawContent()
        drawOutline(outline, color = color, style = stroke)
    }
}
