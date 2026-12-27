package me.rerere.rikkahub.ui.components.ai

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.Check
import me.rerere.hugeicons.stroke.Eye
import me.rerere.hugeicons.stroke.Layers01
import me.rerere.hugeicons.stroke.Sparkles
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.mcp.McpExposure
import me.rerere.rikkahub.ui.components.ui.RotatingChevron

/**
 * 三态暴露（关闭 / 扩散 / 开放）的唯一控件：单状态胶囊 + 下拉菜单。
 *
 * MCP 服务器、MCP 工具、Skills、本地工具四处共用这一份。之前每行都在右边摆一个
 * 184dp 宽的三段式按钮组，标题被挤得换行；改成胶囊后只占当前状态一个字的宽度，
 * 点开菜单再选，列表不再拥挤。
 *
 * [mounted] / [onToggleMounted] 只有扩散目录里的 MCP 工具才有：扩散态额外给一个
 * 「挂载 / 解挂到当前会话」的菜单项，其余调用方不传就不会出现。
 */
@Composable
internal fun ExposurePill(
    exposure: McpExposure,
    onSelect: (McpExposure) -> Unit,
    modifier: Modifier = Modifier,
    mounted: Boolean = false,
    onToggleMounted: ((Boolean) -> Unit)? = null,
    /** 分类表头的汇总不一致时没有单一状态：显示「混合」，菜单里也不预选任何一档。 */
    mixed: Boolean = false,
) {
    var expanded by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    // 按下时缩到 0.96：手指按下的那一帧就得到反馈，松开用同一套 expressive spring 弹回。
    // （0.96 而不是更小：芯片本来就小，再缩会显得抖）
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "exposurePillPress",
    )
    // 关闭 / 扩散 / 开放 之间切换时用主题运动曲线做颜色和文字的过渡，避免硬切
    val containerColor by animateColorAsState(
        targetValue = if (mixed) {
            MaterialTheme.colorScheme.surfaceContainerHighest
        } else {
            exposureContainerColor(exposure)
        },
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "toolPillContainerColor",
    )
    val contentColor by animateColorAsState(
        targetValue = if (mixed) {
            MaterialTheme.colorScheme.onSurfaceVariant
        } else {
            exposureContentColor(exposure)
        },
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "toolPillContentColor",
    )
    val labelInSpec = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
    val labelOutSpec = MaterialTheme.motionScheme.fastSpatialSpec<IntOffset>()
    val labelFadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val labelFadeOutSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()

    // 芯片本身 32dp 高；外层用 M3 的最小可交互尺寸撑到 48dp 触控区，视觉不变
    Box(modifier.minimumInteractiveComponentSize(), contentAlignment = Alignment.Center) {
        Row(
            modifier = Modifier
                .height(32.dp)
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                }
                .animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())
                .clip(RoundedCornerShape(16.dp))
                .background(containerColor)
                // 边框直接从动画后的内容色派生，不再单独 animate 一次——两层动画会错拍
                .border(1.dp, contentColor.copy(alpha = 0.16f), RoundedCornerShape(16.dp))
                .clickable(
                    interactionSource = interactionSource,
                    indication = LocalIndication.current,
                    role = Role.DropdownList,
                    onClick = { expanded = true },
                )
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(contentColor),
            )
            AnimatedContent(
                // mixed 不是三态之一：targetState 用 null 表示，标签显示「混合」
                targetState = if (mixed) null else exposure,
                transitionSpec = {
                    // 菜单顺序是 关闭 → 扩散 → 开放（从上往下）：往后一档从下方滑上来，
                    // 退回上一档从上方滑下去，方向和用户在菜单里的移动一致
                    val up = (targetState?.ordinal ?: -1) > (initialState?.ordinal ?: -1)
                    val enter = slideInVertically(labelInSpec) { half -> if (up) half else -half } +
                        fadeIn(labelFadeInSpec)
                    val exit = slideOutVertically(labelOutSpec) { half -> if (up) -half else half } +
                        fadeOut(labelFadeOutSpec)
                    enter togetherWith exit
                },
                label = "toolPillLabel",
            ) { state ->
                Text(
                    text = state?.let { exposureLabel(it) } ?: "混合",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = contentColor,
                    maxLines = 1,
                )
            }
            RotatingChevron(
                expanded = expanded,
                tint = contentColor,
                size = 14.dp,
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.width(232.dp),
        ) {
            McpExposure.entries.forEach { value ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(
                                text = exposureLabel(value),
                                style = MaterialTheme.typography.labelLarge,
                            )
                            Text(
                                text = stringResource(exposureDescriptionRes(value)),
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = exposureIcon(value),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    trailingIcon = {
                        if (!mixed && exposure == value) {
                            Icon(
                                imageVector = HugeIcons.Check,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    },
                    onClick = {
                        onSelect(value)
                        expanded = false
                    },
                )
            }
            if (exposure == McpExposure.HIDDEN && onToggleMounted != null) {
                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(
                                if (mounted) R.string.mcp_diffusion_unmount else R.string.mcp_diffusion_mount
                            ),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = if (mounted) HugeIcons.Check else HugeIcons.Layers01,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    onClick = {
                        onToggleMounted?.invoke(!mounted)
                        expanded = false
                    },
                )
            }
        }
    }
}


@Composable
internal fun exposureLabel(value: McpExposure): String = stringResource(
    when (value) {
        McpExposure.DISABLED -> R.string.skill_exposure_disabled
        McpExposure.HIDDEN -> R.string.skill_exposure_hidden
        McpExposure.EXPOSED -> R.string.skill_exposure_exposed
    }
)

@StringRes
internal fun exposureDescriptionRes(value: McpExposure): Int = when (value) {
    McpExposure.DISABLED -> R.string.mcp_exposure_disabled_desc
    McpExposure.HIDDEN -> R.string.mcp_exposure_hidden_desc
    McpExposure.EXPOSED -> R.string.mcp_exposure_exposed_desc
}

internal fun exposureIcon(value: McpExposure): ImageVector = when (value) {
    McpExposure.DISABLED -> HugeIcons.Cancel01
    McpExposure.HIDDEN -> HugeIcons.Sparkles
    McpExposure.EXPOSED -> HugeIcons.Eye
}

@Composable
internal fun exposureContainerColor(value: McpExposure): Color = when (value) {
    // 全部使用 Material You 动态色板中的色调角色，避免红绿灯式语义色
    McpExposure.DISABLED -> MaterialTheme.colorScheme.surfaceContainerHighest
    McpExposure.HIDDEN -> MaterialTheme.colorScheme.tertiaryContainer
    McpExposure.EXPOSED -> MaterialTheme.colorScheme.primaryContainer
}

@Composable
internal fun exposureContentColor(value: McpExposure): Color = when (value) {
    McpExposure.DISABLED -> MaterialTheme.colorScheme.onSurfaceVariant
    McpExposure.HIDDEN -> MaterialTheme.colorScheme.onTertiaryContainer
    McpExposure.EXPOSED -> MaterialTheme.colorScheme.onPrimaryContainer
}


/**
 * 只读的状态胶囊（多选模式下显示）：和 [ExposurePill] 同款外观，但不可点、没有箭头。
 * 多选时不隐藏右侧状态 —— 选的时候要能看见每条现在是什么状态。
 */
@Composable
internal fun ExposureStatePill(
    exposure: McpExposure,
    modifier: Modifier = Modifier,
) {
    val containerColor = exposureContainerColor(exposure)
    val contentColor = exposureContentColor(exposure)
    Row(
        modifier = modifier
            .height(30.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(containerColor)
            .border(1.dp, contentColor.copy(alpha = 0.16f), RoundedCornerShape(16.dp))
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(contentColor),
        )
        Text(
            text = exposureLabel(exposure),
            style = MaterialTheme.typography.labelMedium.copy(
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = contentColor,
            maxLines = 1,
        )
    }
}
