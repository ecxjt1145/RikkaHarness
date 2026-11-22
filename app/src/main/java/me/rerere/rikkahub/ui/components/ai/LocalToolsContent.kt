package me.rerere.rikkahub.ui.components.ai

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.mcp.McpExposure
import me.rerere.rikkahub.data.ai.tools.local.LocalToolOption
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.localToolExposure
import me.rerere.rikkahub.data.model.withLocalToolExposure

private val LOCAL_TOOL_OPTIONS = listOf(
    LocalToolOption.JavascriptEngine,
    LocalToolOption.TimeInfo,
    LocalToolOption.Clipboard,
    LocalToolOption.Tts,
    LocalToolOption.AskUser,
    LocalToolOption.ScreenTime,
    LocalToolOption.Calendar,
    LocalToolOption.ChartDisplay,
    LocalToolOption.PhoneUse,
    LocalToolOption.SessionPool,
)

/**
 * 上划栏里的当前会话工具快照:
 * - 扩散模式是会话级开关
 * - 本地工具使用 关闭 / 隐藏 / 开放 三段式
 *
 * 这里只修改 session 视角的 Assistant, 由 ChatVM 决定写回会话快照还是助手默认值。
 */
@Composable
fun LocalToolsContent(
    assistant: Assistant,
    onUpdate: (Assistant) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    val diffusionEnabled = assistant.localTools.contains(LocalToolOption.DiffusionMode)
    val options = LOCAL_TOOL_OPTIONS

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.assistant_page_local_tools_diffusion_mode_title),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = stringResource(R.string.extension_tools_diffusion_mode_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = diffusionEnabled,
                    onCheckedChange = { checked ->
                        onUpdate(
                            assistant.copy(
                                localTools = if (checked) {
                                    assistant.localTools + LocalToolOption.DiffusionMode
                                } else {
                                    assistant.localTools - LocalToolOption.DiffusionMode
                                }
                            )
                        )
                    },
                )
            }
        }

        item {
            Text(
                text = stringResource(R.string.extension_tools_management_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }

        itemsIndexed(options, key = { _, option -> option.toString() }) { index, option ->
            val exposure = assistant.localToolExposure(option)
            SegmentedListItem(
                checked = exposure != McpExposure.DISABLED,
                onCheckedChange = { checked ->
                    onUpdate(
                        assistant.withLocalToolExposure(
                            option,
                            if (checked) McpExposure.EXPOSED else McpExposure.DISABLED,
                        )
                    )
                },
                shapes = ListItemDefaults.segmentedShapes(index, options.size),
                colors = ListItemDefaults.segmentedColors(),
                supportingContent = {
                    Text(stringResource(option.descriptionRes()))
                },
                trailingContent = {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.width(184.dp)) {
                        McpExposure.entries.forEachIndexed { buttonIndex, value ->
                            SegmentedButton(
                                selected = exposure == value,
                                onClick = {
                                    onUpdate(assistant.withLocalToolExposure(option, value))
                                },
                                shape = SegmentedButtonDefaults.itemShape(buttonIndex, McpExposure.entries.size),
                            ) {
                                Text(
                                    text = stringResource(
                                        when (value) {
                                            McpExposure.DISABLED -> R.string.skill_exposure_disabled
                                            McpExposure.HIDDEN -> R.string.skill_exposure_hidden
                                            McpExposure.EXPOSED -> R.string.skill_exposure_exposed
                                        }
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }
                    }
                },
            ) {
                Text(stringResource(option.titleRes()))
            }
        }
    }
}

@StringRes
private fun LocalToolOption.titleRes(): Int = when (this) {
    LocalToolOption.JavascriptEngine -> R.string.assistant_page_local_tools_javascript_engine_title
    LocalToolOption.TimeInfo -> R.string.assistant_page_local_tools_time_info_title
    LocalToolOption.Clipboard -> R.string.assistant_page_local_tools_clipboard_title
    LocalToolOption.Tts -> R.string.assistant_page_local_tools_tts_title
    LocalToolOption.AskUser -> R.string.assistant_page_local_tools_ask_user_title
    LocalToolOption.ScreenTime -> R.string.assistant_page_local_tools_screen_time_title
    LocalToolOption.Calendar -> R.string.assistant_page_local_tools_calendar_title
    LocalToolOption.ChartDisplay -> R.string.assistant_page_local_tools_chart_display_title
    LocalToolOption.PhoneUse -> R.string.assistant_page_local_tools_phone_use_title
    LocalToolOption.SessionPool -> R.string.assistant_page_local_tools_session_pool_title
    LocalToolOption.DiffusionMode -> R.string.assistant_page_local_tools_diffusion_mode_title
}

@StringRes
private fun LocalToolOption.descriptionRes(): Int = when (this) {
    LocalToolOption.JavascriptEngine -> R.string.assistant_page_local_tools_javascript_engine_desc
    LocalToolOption.TimeInfo -> R.string.assistant_page_local_tools_time_info_desc
    LocalToolOption.Clipboard -> R.string.assistant_page_local_tools_clipboard_desc
    LocalToolOption.Tts -> R.string.assistant_page_local_tools_tts_desc
    LocalToolOption.AskUser -> R.string.assistant_page_local_tools_ask_user_desc
    LocalToolOption.ScreenTime -> R.string.assistant_page_local_tools_screen_time_desc
    LocalToolOption.Calendar -> R.string.assistant_page_local_tools_calendar_desc
    LocalToolOption.ChartDisplay -> R.string.assistant_page_local_tools_chart_display_desc
    LocalToolOption.PhoneUse -> R.string.assistant_page_local_tools_phone_use_desc
    LocalToolOption.SessionPool -> R.string.assistant_page_local_tools_session_pool_desc
    LocalToolOption.DiffusionMode -> R.string.assistant_page_local_tools_diffusion_mode_desc
}
