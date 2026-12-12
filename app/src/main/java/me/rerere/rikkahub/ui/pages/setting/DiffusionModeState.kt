package me.rerere.rikkahub.ui.pages.setting

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionSearchFallback
import me.rerere.rikkahub.data.datastore.SettingsStore
import org.koin.compose.koinInject

/**
 * 扩散模式设置页的写入端。
 *
 * 页面本身只需要读 [me.rerere.rikkahub.data.datastore.SettingsStore.settingsFlow]，
 * 写动作集中在这里，不再让每个 `onClick` 里伸一个 `scope.launch { store.update { ... } }`。
 * 这样这个类可以脱离 Composable 被调用和测试。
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
}

@Composable
fun rememberDiffusionModeState(): DiffusionModeState {
    val store: SettingsStore = koinInject()
    val scope = rememberCoroutineScope()
    return remember(store, scope) { DiffusionModeState(store, scope) }
}
