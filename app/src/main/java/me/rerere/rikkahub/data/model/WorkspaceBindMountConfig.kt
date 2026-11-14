package me.rerere.rikkahub.data.model

import kotlinx.serialization.Serializable

/** 工作区用户手动添加的绑定挂载 (宿主机源目录 -> Rootfs 内目标目录) */
@Serializable
data class WorkspaceBindMountConfig(
    val source: String,
    val target: String,
    /** AI 写入该目录时免强制审批 */
    val writable: Boolean = false,
)
