package me.rerere.rikkahub.data.repository

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.rerere.rikkahub.AppScope
import me.rerere.workspace.RootfsInstallProgress
import me.rerere.workspace.RootfsInstallStage
import java.util.concurrent.ConcurrentHashMap

/**
 * Rootfs 安装的后台任务管理器。
 *
 * 安装任务运行在 [AppScope]，不绑定 WorkspaceDetailVM 的 viewModelScope；因此用户切到
 * 后台、返回列表或销毁详情页时，下载和写盘仍会继续。UI 通过 Flow 观察进度。
 */
data class RootfsInstallState(
    val running: Boolean = false,
    val progress: RootfsInstallProgress? = null,
    val error: String? = null,
)

class RootfsInstallManager(
    private val appScope: AppScope,
    private val repository: WorkspaceRepository,
) {
    private val states = MutableStateFlow<Map<String, RootfsInstallState>>(emptyMap())
    val state: StateFlow<Map<String, RootfsInstallState>> = states.asStateFlow()

    private val jobs = ConcurrentHashMap<String, Job>()
    private val lock = Any()

    fun progress(id: String): Flow<RootfsInstallProgress?> =
        states.map { it[id]?.progress }.distinctUntilChanged()

    fun error(id: String): Flow<String?> =
        states.map { it[id]?.error }.distinctUntilChanged()

    fun isRunning(id: String): Flow<Boolean> =
        states.map { it[id]?.running == true }.distinctUntilChanged()

    /**
     * 启动后台安装；同一 workspace 已有任务时返回 null。
     */
    fun start(id: String, url: String): Job? = synchronized(lock) {
        if (url.isBlank() || jobs[id]?.isActive == true) {
            null
        } else {
            update(id) {
                it.copy(
                    running = true,
                    progress = RootfsInstallProgress(RootfsInstallStage.DOWNLOADING),
                    error = null,
                )
            }

            val job = appScope.launch(Dispatchers.IO) {
                try {
                    repository.installRootfs(id, url) { progress ->
                        update(id) { it.copy(progress = progress) }
                    }
                    update(id) { it.copy(running = false, progress = null, error = null) }
                } catch (e: CancellationException) {
                    update(id) { it.copy(running = false, progress = null) }
                    throw e
                } catch (e: Throwable) {
                    update(id) {
                        it.copy(
                            running = false,
                            progress = null,
                            error = e.message?.takeIf { it.isNotBlank() } ?: "Rootfs 安装失败",
                        )
                    }
                } finally {
                    jobs.remove(id)
                }
            }
            jobs[id] = job
            job
        }
    }

    fun dismissError(id: String) {
        update(id) { it.copy(error = null) }
    }

    fun cancel(id: String) {
        jobs.remove(id)?.cancel()
    }

    private fun update(id: String, transform: (RootfsInstallState) -> RootfsInstallState) {
        states.update { current ->
            current + (id to transform(current[id] ?: RootfsInstallState()))
        }
    }
}
