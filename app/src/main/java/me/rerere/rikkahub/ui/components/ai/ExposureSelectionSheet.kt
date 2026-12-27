package me.rerere.rikkahub.ui.components.ai

import androidx.compose.foundation.background
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowLeft01
import me.rerere.hugeicons.stroke.ArrowRight01
import me.rerere.rikkahub.data.ai.mcp.McpExposure
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.SkillExposure
import me.rerere.rikkahub.data.model.skillExposure
import me.rerere.rikkahub.data.model.withSkillExposure

/** 降一档：开放→扩散→关闭→开放。 */
internal fun McpExposure.stepDown(): McpExposure = when (this) {
    McpExposure.EXPOSED -> McpExposure.HIDDEN
    McpExposure.HIDDEN -> McpExposure.DISABLED
    McpExposure.DISABLED -> McpExposure.EXPOSED
}

/** 升一档：关闭→扩散→开放→关闭。 */
internal fun McpExposure.stepUp(): McpExposure = when (this) {
    McpExposure.DISABLED -> McpExposure.HIDDEN
    McpExposure.HIDDEN -> McpExposure.EXPOSED
    McpExposure.EXPOSED -> McpExposure.DISABLED
}

internal fun SkillExposure.asMcpExposure(): McpExposure = when (this) {
    SkillExposure.DISABLED -> McpExposure.DISABLED
    SkillExposure.HIDDEN -> McpExposure.HIDDEN
    SkillExposure.EXPOSED -> McpExposure.EXPOSED
}

internal fun McpExposure.asSkillExposure(): SkillExposure = when (this) {
    McpExposure.DISABLED -> SkillExposure.DISABLED
    McpExposure.HIDDEN -> SkillExposure.HIDDEN
    McpExposure.EXPOSED -> SkillExposure.EXPOSED
}

/** 技能多选步进：逐项按自己当前的三态推一档，混合选中不会被抹平。 */
internal fun Assistant.stepSelectedSkillExposures(names: Set<String>, up: Boolean): Assistant {
    var updated = this
    names.forEach { name ->
        val current = updated.skillExposure(name).asMcpExposure()
        val next = if (up) current.stepUp() else current.stepDown()
        updated = updated.withSkillExposure(name, next.asSkillExposure())
    }
    return updated
}

/** 技能多选统一设为某一档。 */
internal fun Assistant.setSelectedSkillExposures(names: Set<String>, exposure: McpExposure): Assistant {
    var updated = this
    names.forEach { name -> updated = updated.withSkillExposure(name, exposure.asSkillExposure()) }
    return updated
}

/**
 * 多选后的底部批量操作条（Skills / MCP 共用）。
 *
 * 不是模态弹窗：不遮列表、不抢点击，出现后还能继续点选更多条目；只有点「退出多选」才离开多选。
 * - 左：降一档（开放→扩散→关闭→开放），右：升一档（反向）：逐项推一档，混合选中不会被抹平
 * - 统一设为 开放/扩散/关闭：直接覆盖全部所选
 * 出现/退出动画由宿主用 AnimatedVisibility（MotionScheme 空间曲线）做，这里只管内容和按压缩放。
 */
@Composable
internal fun ExposureSelectionBar(
    count: Int,
    unitLabel: String,
    onStepDown: () -> Unit,
    onStepUp: () -> Unit,
    onSetAll: (McpExposure) -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 8.dp,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "已选 $count 个$unitLabel",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = "点条目继续加选 · 也可长按其它条目",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                TextButton(onClick = onExit) { Text("退出多选") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StepCard(
                    title = "降一档",
                    subtitle = "开放→扩散→关闭→开放",
                    icon = HugeIcons.ArrowLeft01,
                    onClick = onStepDown,
                    modifier = Modifier.weight(1f),
                )
                StepCard(
                    title = "升一档",
                    subtitle = "关闭→扩散→开放→关闭",
                    icon = HugeIcons.ArrowRight01,
                    onClick = onStepUp,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "统一设为",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                listOf(McpExposure.EXPOSED, McpExposure.HIDDEN, McpExposure.DISABLED).forEach { exposure ->
                    BatchSetChip(exposure = exposure, onClick = { onSetAll(exposure) }, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun StepCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "stepCardPress",
    )
    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceBright,
        modifier = modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(16.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.labelLarge)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun BatchSetChip(
    exposure: McpExposure,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val content = exposureContentColor(exposure)
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = exposureContainerColor(exposure),
        contentColor = content,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(content),
            )
            Text(
                text = exposureLabel(exposure),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
            )
        }
    }
}
