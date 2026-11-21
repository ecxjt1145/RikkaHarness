package me.rerere.rikkahub.ui.components.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.ArrowUp01

/**
 * Material You 风格的展开指示箭头：折叠和展开之间旋转过渡，而不是瞬间替换两个图标。
 *
 * 旋转曲线取自主题的 MotionScheme（expressive spring），与全局动效风格保持一致。
 *
 * @param icon 基础箭头图标，默认向上箭头
 * @param collapsedRotation 折叠时的旋转角；默认 180°，向上箭头旋到指向下方
 * @param expandedRotation 展开时的旋转角；默认 0°
 */
@Composable
fun RotatingChevron(
    expanded: Boolean,
    modifier: Modifier = Modifier,
    icon: ImageVector = HugeIcons.ArrowUp01,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    size: Dp = 16.dp,
    collapsedRotation: Float = 180f,
    expandedRotation: Float = 0f,
) {
    val angle by animateFloatAsState(
        targetValue = if (expanded) expandedRotation else collapsedRotation,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "chevronAngle",
    )
    Icon(
        imageVector = icon,
        contentDescription = null,
        tint = tint,
        modifier = modifier
            .size(size)
            .graphicsLayer { rotationZ = angle },
    )
}
