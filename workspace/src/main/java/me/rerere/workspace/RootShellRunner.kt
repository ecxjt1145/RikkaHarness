package me.rerere.workspace

import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 通过 `su` 以 root 身份执行工作区命令。
 *
 * 这不是 PRoot 的替代沙箱，而是用户显式开启的特权模式：命令直接运行在宿主机
 * namespace 中，因此不受 Rootfs 路径隔离影响，也可以直接访问 /sdcard。
 *
 * 工作区文件目录和普通 bind mount 会通过根目录符号链接暴露给命令；文件工具仍然
 * 使用 WorkspaceManager 的宿主机路径解析，二者指向同一份文件。
 */
class RootShellRunner(
    private val suBinary: String = defaultSuBinary(),
) : WorkspaceShellRunner {
    /** 主动请求一次 root 授权，并检查 `su` 是否真的返回 uid=0。 */
    fun checkAccess(timeoutMillis: Long = 30_000L): Boolean {
        val process = try {
            ProcessBuilder(suBinary, "-c", "id -u")
                .redirectErrorStream(true)
                .start()
        } catch (_: Exception) {
            return false
        }
        return try {
            val finished = process.waitFor(timeoutMillis, TimeUnit.MILLISECONDS)
            if (!finished) {
                process.destroyForcibly()
                false
            } else {
                val output = process.inputStream.bufferedReader().use { it.readText() }
                process.exitValue() == 0 && output.trim() == "0"
            }
        } catch (_: Exception) {
            process.destroyForcibly()
            false
        }
    }

    override fun execute(context: WorkspaceShellContext): WorkspaceCommandResult {
        val process = try {
            startProcess(context)
        } catch (e: Exception) {
            return WorkspaceCommandResult(
                exitCode = 127,
                stdout = "",
                stderr = e.message ?: "Root shell is unavailable",
            )
        }
        return process.readResult(context.timeoutMillis, context.stdin)
    }

    override fun startProcess(context: WorkspaceShellContext): Process {
        require(context.command.isNotBlank()) { "Command is required" }
        return ProcessBuilder(suBinary, "-c", buildScript(context, context.command))
            .directory(context.filesDir)
            .redirectErrorStream(false)
            .apply { environment().putAll(context.extraEnv.toMap()) }
            .start()
    }

    override fun terminalLaunch(context: WorkspaceTerminalContext): WorkspaceTerminalLaunch =
        WorkspaceTerminalLaunch(
            executable = suBinary,
            cwd = context.filesDir.absolutePath,
            args = listOf("-c", buildScript(context, command = null)),
            env = emptyList(),
        )

    private fun buildScript(context: WorkspaceShellContext, command: String?): String {
        val workspace = context.filesDir.absolutePath.shellQuote()
        val cwd = context.workingDir.absolutePath.shellQuote()
        val setup = buildString {
            appendLine("set -e")
            appendLine("mkdir -p /mnt/rikkahub")
            appendLine(linkWorkspace(workspace))
            appendLine(linkBindMounts(context.bindMounts))
            appendLine("cd $cwd")
        }
        return if (command == null) {
            "$setup\nexec /system/bin/sh -i"
        } else {
            "$setup\nexec /system/bin/sh -c ${command.shellQuote()}"
        }
    }

    private fun buildScript(context: WorkspaceTerminalContext, command: String?): String {
        val workspace = context.filesDir.absolutePath.shellQuote()
        val setup = buildString {
            appendLine("set -e")
            appendLine("mkdir -p /mnt/rikkahub")
            appendLine(linkWorkspace(workspace))
            appendLine(linkBindMounts(context.bindMounts))
            appendLine("cd $workspace")
        }
        return if (command == null) {
            "$setup\nexec /system/bin/sh -i"
        } else {
            "$setup\nexec /system/bin/sh -c ${command.shellQuote()}"
        }
    }

    private fun linkWorkspace(workspace: String): String = """
        if [ -e /workspace ] && [ ! -L /workspace ]; then
          printf '%s\n' '/workspace exists and is not a symlink' >&2
          exit 1
        fi
        ln -sfn $workspace /workspace
    """.trimIndent()

    private fun linkBindMounts(bindMounts: List<WorkspaceBindMount>): String =
        bindMounts
            .filter { it.target.trimEnd('/') != "/sdcard" }
            .joinToString("\n") { mount ->
                val target = mount.target.trimEnd('/')
                val source = mount.source.absolutePath.shellQuote()
                """
                if [ -e $target ] && [ ! -L $target ]; then
                  printf '%s\n' '$target exists and is not a symlink' >&2
                  exit 1
                fi
                ln -sfn $source $target
                """.trimIndent()
            }

    private companion object {
        fun defaultSuBinary(): String =
            File("/system/bin/su").takeIf { it.isFile }?.absolutePath ?: "su"
    }
}
