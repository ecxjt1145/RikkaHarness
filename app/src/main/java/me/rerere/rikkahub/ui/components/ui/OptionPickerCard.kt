package me.rerere.rikkahub.ui.components.ui

import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.Tick02

/**
 * 单选列表里的一个选项。
 *
 * [description] 是可选的第二行；写长一点没关系，因为它只在被选中时才有意义，
 * 而选项数量通常不超过五个。
 */
data class PickerOption<T>(
    val value: T,
    val title: String,
    val description: String? = null,
)

/**
 * 三档以上的单选卡片组。
 *
 * 全仓库原来有 10 处各自用 [androidx.compose.material3.SingleChoiceSegmentedButtonRow]
 * 拼单选，宽度、间距、选中反馈各不相同。选项多到会换行时 segmented button 也不合适，
 * 用卡片列表更稳。
 */
@Composable
fun <T> OptionPickerCard(
    options: List<PickerOption<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    CardGroup(modifier = modifier) {
        options.forEach { option ->
            val isSelected = option.value == selected
            item(
                onClick = { onSelect(option.value) },
                headlineContent = { Text(option.title) },
                supportingContent = option.description?.let { text ->
                    { Text(text) }
                },
                trailingContent = if (isSelected) {
                    {
                        Icon(
                            imageVector = HugeIcons.Tick02,
                            contentDescription = "当前",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                } else {
                    null
                },
            )
        }
    }
}
