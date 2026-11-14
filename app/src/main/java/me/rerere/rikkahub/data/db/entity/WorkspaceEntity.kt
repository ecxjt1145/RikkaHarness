package me.rerere.rikkahub.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import me.rerere.rikkahub.data.model.SshWorkspaceSettings
import me.rerere.rikkahub.data.model.WorkspaceBindMountConfig
import me.rerere.rikkahub.utils.JsonInstant
import java.io.File
import me.rerere.workspace.Workspace
import me.rerere.workspace.WorkspaceBindMount
import me.rerere.workspace.WorkspaceExecutionMode
import me.rerere.workspace.WorkspaceCapabilities
import me.rerere.workspace.WorkspaceManager
import me.rerere.workspace.WorkspaceShellStatus
import me.rerere.workspace.WorkspaceType
import me.rerere.workspace.ssh.SshWorkspaceBackend

@Entity(
    tableName = "workspaces",
    indices = [
        Index(value = ["root"], unique = true),
        Index(value = ["updated_at"]),
    ],
)
data class WorkspaceEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo("name")
    val name: String,
    @ColumnInfo("root")
    val root: String,
    @ColumnInfo("shell_status")
    val shellStatus: String = WorkspaceShellStatus.DISABLED.name,
    @ColumnInfo("created_at")
    val createdAt: Long,
    @ColumnInfo("updated_at")
    val updatedAt: Long,
    @ColumnInfo("last_access_at")
    val lastAccessAt: Long? = null,
    // 工具审批的用户覆盖项 (toolName -> needsApproval)，未覆盖的工具沿用默认值
    @ColumnInfo("tool_approvals", defaultValue = "{}")
    val toolApprovals: String = "{}",
    @ColumnInfo("shell_compatibility_mode", defaultValue = "0")
    val shellCompatibilityMode: Boolean = false,
    @ColumnInfo("type", defaultValue = "LOCAL")
    val type: String = WorkspaceType.LOCAL.name,
    // SSH 工作区的连接配置 (SshWorkspaceSettings 的 JSON, 凭据为 Keystore 密文), 本地工作区为 null
    @ColumnInfo("ssh_config")
    val sshConfig: String? = null,
    // 用户手动添加的绑定挂载 (WorkspaceBindMountConfig 的 JSON 数组), 仅本地工作区使用
    @ColumnInfo("bind_mounts", defaultValue = "[]")
    val bindMounts: String = "[]",
    // 本地工作区的执行方式: PROOT / CHROOT
    @ColumnInfo("execution_mode", defaultValue = "PROOT")
    val executionMode: String = WorkspaceExecutionMode.PROOT.name,
    // 共享安卓存储工作区的宿主机目录; 其他类型为 null
    @ColumnInfo("shared_storage_path")
    val sharedStoragePath: String? = null,
) {
    fun bindMountConfigs(): List<WorkspaceBindMountConfig> = runCatching {
        JsonInstant.decodeFromString<List<WorkspaceBindMountConfig>>(bindMounts)
    }.getOrDefault(emptyList())

    fun bindMountsToWorkspace(): List<WorkspaceBindMount> =
        bindMountConfigs()
            .filter { it.source.isNotBlank() && it.target.startsWith("/") && it.target != "/" }
            .map { WorkspaceBindMount(File(it.source), it.target, it.writable) }

    fun executionModeEnum(): WorkspaceExecutionMode =
        runCatching { WorkspaceExecutionMode.valueOf(executionMode) }
            .getOrDefault(WorkspaceExecutionMode.PROOT)

    fun isSsh(): Boolean = type == WorkspaceType.SSH.name

    fun capabilities(): WorkspaceCapabilities =
        runCatching { WorkspaceType.valueOf(type) }.getOrDefault(WorkspaceType.LOCAL).capabilities

    fun sshSettings(): SshWorkspaceSettings? = sshConfig?.let { config ->
        runCatching { JsonInstant.decodeFromString<SshWorkspaceSettings>(config) }.getOrNull()
    }

    /** 工作区文件目录在执行环境内的绝对路径, 不需要连接即可得到, 供界面展示 */
    fun workspaceDir(): String =
        if (isSsh()) {
            sshSettings()?.let { SshWorkspaceBackend.layoutOf(it.remoteDir).workspaceDir } ?: "/"
        } else if (sharedStoragePath != null) {
            sharedStoragePath ?: "/"
        } else {
            WorkspaceManager.ROOTFS_WORKSPACE_DIR
        }

    fun supportsTerminal(): Boolean =
        capabilities().terminal && shellStatus != WorkspaceShellStatus.DISABLED.name

    fun toolApprovalOverrides(): Map<String, Boolean> = runCatching {
        JsonInstant.decodeFromString<Map<String, Boolean>>(toolApprovals)
    }.getOrDefault(emptyMap())

    fun toWorkspace(): Workspace = Workspace(
        id = id,
        name = name,
        root = root,
        shellStatus = runCatching { WorkspaceShellStatus.valueOf(shellStatus) }
            .getOrDefault(WorkspaceShellStatus.DISABLED),
        createdAt = createdAt,
        updatedAt = updatedAt,
        lastAccessAt = lastAccessAt,
    )
}
