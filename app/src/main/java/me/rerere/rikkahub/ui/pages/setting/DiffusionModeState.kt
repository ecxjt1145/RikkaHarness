package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.ai.mcp.McpExposure
import me.rerere.rikkahub.data.ai.tools.ToolCatalogEntry
import me.rerere.rikkahub.data.ai.tools.applying
import me.rerere.rikkahub.data.ai.tools.ToolCatalogGroup
import me.rerere.rikkahub.data.ai.tools.diffusion.CatalogContent
import me.rerere.rikkahub.data.ai.tools.diffusion.CatalogPlacement
import me.rerere.rikkahub.data.ai.tools.diffusion.CatalogScope
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionGuideStyle
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionSearchFallback
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.model.SkillExposure
import me.rerere.rikkahub.data.model.mcpToolExposureKey
import me.rerere.rikkahub.data.model.withLocalToolExposure
import me.rerere.rikkahub.data.model.withMcpServerExposure
import me.rerere.rikkahub.data.model.withSkillExposure
import org.koin.compose.koinInject
import kotlin.uuid.Uuid

/**
 * 扩散模式页的写入端。
 *
 * 页面本身只读 `SettingsStore.settingsFlow`，所有写动作集中在这里。
 *
 * **工具三态对全部助手生效。** 数据模型里三套字段都挂在 `Assistant` 上，但页面上不再
 * 提供按助手切换：这个页面回答的是「这台设备上给模型用哪些工具」，不是「某个助手用哪些」。
 * 因此一次修改会写进所有助手，避免出现「我改了但其实只改了一个」。
 */
class DiffusionModeState(
    private val store: SettingsStore,
    private val scope: CoroutineScope,
) {
    fun setSearchFallback(value: DiffusionSearchFallback) {
        scope.launch {
            store.update { it.copy(diffusionSearchFallback = value) }
        }
    }

    fun setGuideStyle(value: DiffusionGuideStyle) {
        scope.launch {
            store.update { it.copy(diffusionGuideStyle = value) }
        }
    }

    fun setCatalogContent(value: CatalogContent) {
        scope.launch { store.update { it.copy(diffusionCatalogContent = value) } }
    }

    fun setCatalogPlacement(value: CatalogPlacement) {
        scope.launch { store.update { it.copy(diffusionCatalogPlacement = value) } }
    }

    fun setCatalogScope(value: CatalogScope) {
        scope.launch { store.update { it.copy(diffusionCatalogScope = value) } }
    }

    fun setCatalogTopN(value: Int) {
        scope.launch { store.update { it.copy(diffusionCatalogTopN = value.coerceIn(1, 50)) } }
    }

    fun setToolExposure(entry: ToolCatalogEntry, exposure: McpExposure) {
        scope.launch {
            store.update { current ->
                current.copy(assistants = current.assistants.map { it.applying(entry, exposure) })
            }
        }
    }

    fun resetToolInheritance(entry: ToolCatalogEntry) {
        val serverId = entry.serverId ?: return
        val toolName = entry.toolName ?: return
        val key = mcpToolExposureKey(serverId, toolName)
        scope.launch {
            store.update { current ->
                current.copy(
                    assistants = current.assistants.map { assistant ->
                        assistant.copy(mcpToolExposure = assistant.mcpToolExposure - key)
                    }
                )
            }
        }
    }

    /** 写一行摘要；传空串等于删掉，回退到工具自带的描述。 */
    fun setCatalogSummary(entryId: String, text: String) {
        val trimmed = text.trim()
        scope.launch {
            store.update { current ->
                val next = current.diffusionCatalogSummaries.toMutableMap()
                if (trimmed.isEmpty()) next.remove(entryId) else next[entryId] = trimmed
                current.copy(diffusionCatalogSummaries = next)
            }
        }
    }

    fun setServerExposure(serverId: Uuid, exposure: McpExposure) {
        scope.launch {
            store.update { current ->
                current.copy(
                    assistants = current.assistants.map { it.withMcpServerExposure(serverId, exposure) }
                )
            }
        }
    }
}

@Composable
fun rememberDiffusionModeState(): DiffusionModeState {
    val store: SettingsStore = koinInject()
    val scope = rememberCoroutineScope()
    return remember(store, scope) { DiffusionModeState(store, scope) }
}
