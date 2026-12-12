package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import kotlinx.coroutines.delay
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Add01
import me.rerere.hugeicons.stroke.AiMagic
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.hugeicons.stroke.Tick02
import me.rerere.rikkahub.Screen
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionLifecyclePreset
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionScope
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionSearchFallback
import me.rerere.rikkahub.data.ai.tools.diffusion.effectiveTriggers
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.ui.components.nav.BackButton
import me.rerere.rikkahub.ui.components.ui.CardGroup
import me.rerere.rikkahub.ui.components.ui.CardGroupIcon
import me.rerere.rikkahub.ui.components.ui.cardGroupItemShape
import me.rerere.rikkahub.ui.context.LocalNavController
import me.rerere.rikkahub.ui.theme.CustomColors
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingDiffusionModePage() {
    val settingsStore: SettingsStore = koinInject()
    val settings by settingsStore.settingsFlow.collectAsStateWithLifecycle()
    val navController = LocalNavController.current
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var entrancePlayed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entrancePlayed = true }
    val presets = settings.diffusionLifecyclePresets
    val scope = rememberCoroutineScope()

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("扩散模式") },
                navigationIcon = { BackButton() },
                scrollBehavior = scrollBehavior,
                colors = CustomColors.topBarColors,
            )
        },
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = CustomColors.topBarColors.containerColor,
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            item {
                Text(
                    text = "预设可复用于多个会话；只有会话里选中的预设才会生效。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                )
            }

            if (presets.isEmpty()) {
                item {
                    AnimatedVisibility(
                        visible = rememberEntrance(entrancePlayed, 0),
                        enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) +
                            slideInVertically(
                                animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                                initialOffsetY = { it / 6 },
                            ),
                        modifier = Modifier.animateItem(),
                    ) {
                        Surface(
                            shape = cardGroupItemShape(0, 1),
                            color = CustomColors.listItemColors.containerColor,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            ListItem(
                                colors = CustomColors.listItemColors,
                                headlineContent = { Text("还没有扩散生命周期预设") },
                                supportingContent = { Text("点击下方新建一套可复用的规则") },
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(
                    items = presets,
                    key = { _, preset -> preset.id.toString() },
                ) { index, preset ->
                    AnimatedVisibility(
                        visible = rememberEntrance(entrancePlayed, staggerDelay(index)),
                        enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) +
                            slideInVertically(
                                animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                                initialOffsetY = { it / 6 },
                            ),
                        modifier = Modifier.animateItem(),
                    ) {
                        DiffusionPresetRow(
                            preset = preset,
                            index = index,
                            count = presets.size,
                            onClick = {
                                navController.navigate(Screen.DiffusionPresetEditor(preset.id.toString()))
                            },
                        )
                    }
                }
            }

            item {
                Text(
                    text = "目录检索查不到时的回退方式。三档只影响「查不到」之后给什么，\n查得到的时候行为一致。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                )
            }

            item {
                AnimatedVisibility(
                    visible = rememberEntrance(entrancePlayed, 120),
                    enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) +
                        slideInVertically(
                            animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                            initialOffsetY = { it / 6 },
                        ),
                    modifier = Modifier.animateItem(),
                ) {
                    CardGroup {
                        DiffusionSearchFallback.entries.forEachIndexed { index, value ->
                            item(
                                onClick = {
                                    scope.launch {
                                        settingsStore.update { it.copy(diffusionSearchFallback = value) }
                                    }
                                },
                                headlineContent = { Text(value.label()) },
                                supportingContent = { Text(value.detail()) },
                                trailingContent = {
                                    if (settings.diffusionSearchFallback == value) {
                                        Icon(
                                            imageVector = HugeIcons.Tick02,
                                            contentDescription = "当前",
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                },
                            )
                        }
                    }
                }
            }

            item {
                AnimatedVisibility(
                    visible = rememberEntrance(entrancePlayed, 180),
                    enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) +
                        slideInVertically(
                            animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                            initialOffsetY = { it / 6 },
                        ),
                    modifier = Modifier.animateItem(),
                ) {
                CardGroup(modifier = Modifier.padding(top = 8.dp)) {
                    item(
                        onClick = { navController.navigate(Screen.DiffusionPresetEditor("new")) },
                        leadingContent = {
                            CardGroupIcon(
                                icon = HugeIcons.Add01,
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                        },
                        headlineContent = { Text("新建扩散预设") },
                        supportingContent = { Text("创建一套可复用的生命周期规则") },
                    )
                }
                }
            }
        }
    }
}

@Composable
private fun DiffusionPresetRow(
    preset: DiffusionLifecyclePreset,
    index: Int,
    count: Int,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = cardGroupItemShape(index, count),
        color = CustomColors.listItemColors.containerColor,
        modifier = Modifier.fillMaxWidth(),
    ) {
        ListItem(
            colors = CustomColors.listItemColors,
            leadingContent = {
                CardGroupIcon(
                    icon = HugeIcons.AiMagic,
                    containerColor = if (preset.enabled) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    contentColor = if (preset.enabled) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            },
            headlineContent = {
                Text(
                    text = preset.name.ifBlank { "未命名预设" } +
                        if (preset.enabled) "" else "（已停用）",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            supportingContent = {
                Text(
                    text = "${presetSummary(preset)} · ${presetIdleSummary(preset)}",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            trailingContent = {
                Icon(HugeIcons.ArrowRight01, contentDescription = "编辑")
            },
        )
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

private fun staggerDelay(index: Int): Int = (index * 50).coerceAtMost(180)

internal fun presetSummary(preset: DiffusionLifecyclePreset): String {
    val scope = when (val value = preset.scope) {
        DiffusionScope.All -> "全部扩散条目"
        is DiffusionScope.Selected -> "指定 ${value.entries.size} 个条目"
    }
    val shared = preset.sharedRules.effectiveTriggers().size
    val tool = preset.toolRules.sumOf { it.effectiveTriggers().size }
    return "$scope · 共享触发 $shared · 单工具触发 $tool"
}

private fun DiffusionSearchFallback.label(): String = when (this) {
    DiffusionSearchFallback.STRICT -> "严格"
    DiffusionSearchFallback.GUIDED -> "引导（默认）"
    DiffusionSearchFallback.FALLBACK -> "兜底"
}

private fun DiffusionSearchFallback.detail(): String = when (this) {
    DiffusionSearchFallback.STRICT ->
        "查不到就说查不到，一个近似结果都不给。最不容易让模型基于假前提规划"
    DiffusionSearchFallback.GUIDED ->
        "词全部出现但没落在同一条目时，给出覆盖最多的几条并注明覆盖比例；" +
            "都不合适时退回分类大纲，只给分类名和数量"
    DiffusionSearchFallback.FALLBACK ->
        "在引导档之上再多一层：已经指定了分类、分类内仍然没结果时，出示该分类下几条作为兜底。" +
            "容易让模型反复改写查询直到撞上兜底，建议只在调试时开"
}
