package me.rerere.rikkahub.data.ai.mcp

import android.content.Context
import android.util.Log
import java.io.File

/**
 * su 切 root 后用于逃出应用 mount namespace 的壳脚本。
 *
 * 应用进程的 /data/data 是私有 tmpfs，su 只切 uid 不切 mount namespace，因此 root 也看不到
 * /data/data/com.termux。这个脚本先 nsenter 回 init 的 mount namespace 再执行 su 传来的
 * "-c <command>"。设备不支持 setns 时直接按原命令执行。
 *
 * SystemProcessLauncher (系统 API 的 stdio MCP) 与 ChrootShellRunner (工作区 chroot) 共用。
 */
object SuNamespaceShell {
    private const val FILE_NAME = "mcp_ns_shell.sh"

    fun ensure(context: Context, namespacePid: Int = 1): File {
        val pid = namespacePid.coerceAtLeast(0)
        val fileName = if (pid == 1) FILE_NAME else "mcp_ns_shell_$pid.sh"
        val file = File(context.filesDir, fileName)
        val script = if (pid == 0) {
            """#!/system/bin/sh
exec /system/bin/sh "$@"
"""
        } else {
            """#!/system/bin/sh
if /system/bin/nsenter -t $pid -m -- true 2>/dev/null; then
  exec /system/bin/nsenter -t $pid -m -- /system/bin/sh "$@"
fi
exec /system/bin/sh "$@"
"""
        }
        return runCatching {
            val current = if (file.isFile) runCatching { file.readText() }.getOrNull() else null
            if (current != script) {
                file.writeText(script)
                file.setExecutable(true, false)
            }
            file
        }.getOrElse {
            Log.w(TAG, "Failed to write namespace shell script", it)
            file
        }
    }

    private const val TAG = "SuNamespaceShell"
}
