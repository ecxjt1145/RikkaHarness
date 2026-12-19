package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.ai.tools.diffusion.CatalogPlacement
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionGuideStyle
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionSearchFallback
import me.rerere.rikkahub.data.datastore.SettingsStore
import org.koin.compose.koinInject

/**
 * 扩散模式页的写入端。
 *
 * 页面本身只读 `SettingsStore.settingsFlow`，所有写动作集中在这里。
 *
 * **工具三态不在这里改。** 暴露 / 隐藏 / 禁用挂在 [me.rerere.rikkahub.data.model.Assistant]
 * 上，属于单个助手的选择，归「助手设置」管（MCP 工具页、本地工具页、扩展页）。
 * 这个页面只管扩散目录本身的行为：引导强度、目录注入、检索回退、catalog 摘要；
 * 自定义分类在 [DiffusionCategoryEditorPage] 里编辑。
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

    fun setCatalogPlacement(value: CatalogPlacement) {
        scope.launch { store.update { it.copy(diffusionCatalogPlacement = value) } }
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
}

@Composable
fun rememberDiffusionModeState(): DiffusionModeState {
    val store: SettingsStore = koinInject()
    val scope = rememberCoroutineScope()
    return remember(store, scope) { DiffusionModeState(store, scope) }
}
