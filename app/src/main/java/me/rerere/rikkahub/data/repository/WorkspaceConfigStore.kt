package me.rerere.rikkahub.data.repository

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.workspace.WorkspaceBindMount
import me.rerere.workspace.WorkspaceExecutionMode

data class WorkspaceRuntimeConfig(
    val executionMode: WorkspaceExecutionMode = WorkspaceExecutionMode.PROOT,
    val bindMounts: List<WorkspaceBindMount> = emptyList(),
    val sharedStoragePath: String? = null,
)

/**
 * 工作区运行时配置的内存缓存 (key = workspace root)。
 *
 * WorkspaceManager 的执行器选择与挂载表都需要按 root 同步查询, 而 Room 查询是 suspend 的,
 * 不适合作为 Manager 构造参数里的同步 Provider。因此 Repository 在读取/写入实体时同步更新
 * 这份缓存, Manager 的 Provider 直接读缓存。
 */
class WorkspaceConfigStore {
    private val state = MutableStateFlow<Map<String, WorkspaceRuntimeConfig>>(emptyMap())

    fun configFor(root: String): WorkspaceRuntimeConfig =
        state.value[root] ?: WorkspaceRuntimeConfig()

    fun apply(workspace: WorkspaceEntity) {
        val config = WorkspaceRuntimeConfig(
            executionMode = workspace.executionModeEnum(),
            bindMounts = workspace.bindMountsToWorkspace(),
            sharedStoragePath = workspace.sharedStoragePath,
        )
        state.update { it + (workspace.root to config) }
    }

    fun applyAll(workspaces: List<WorkspaceEntity>) {
        val map = workspaces.associate { workspace ->
            workspace.root to WorkspaceRuntimeConfig(
                executionMode = workspace.executionModeEnum(),
                bindMounts = workspace.bindMountsToWorkspace(),
                sharedStoragePath = workspace.sharedStoragePath,
            )
        }
        state.update { it + map }
    }

    fun remove(root: String) {
        state.update { it - root }
    }
}
