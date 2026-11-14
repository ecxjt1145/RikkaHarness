package me.rerere.workspace

import java.io.File

/**
 * 真 chroot 工作区执行器。
 *
 * 需要 root：通过打包在 APK 里的 su 切到 root，再用命名空间壳脚本回到 init 的
 * mount namespace，随后 mount --bind 把宿主机目录（包括用户手动挂载的
 * /data/data 等安卓真实路径）挂进 Rootfs，最后 chroot 进去执行。
 *
 * 挂载在命令进程退出后由 EXIT trap 尽力卸载；进程被强杀时可能残留挂载点，
 * 重跑时会重复 mount 并覆盖，不影响使用。
 */
class ChrootShellRunner(
    private val suBinary: File,
    private val namespaceShell: File,
    private val chrootBin: String = "/system/bin/chroot",
) : WorkspaceShellRunner {

    override fun execute(context: WorkspaceShellContext): WorkspaceCommandResult {
        val process = try {
            startProcess(context)
        } catch (e: Exception) {
            return WorkspaceCommandResult(
                exitCode = 127,
                stdout = "",
                stderr = e.message ?: "Chroot workspace is unavailable",
            )
        }
        return process.readResult(context.timeoutMillis, context.stdin)
    }

    override fun startProcess(context: WorkspaceShellContext): Process {
        require(WorkspaceManager.isUsableRootfs(context.linuxDir)) { "Rootfs is not installed" }
        require(suBinary.isFile) { "su binary not found: ${suBinary.absolutePath}" }
        require(namespaceShell.isFile) { "namespace shell not found: ${namespaceShell.absolutePath}" }

        return ProcessBuilder(
            suBinary.absolutePath,
            "-s",
            namespaceShell.absolutePath,
            "-c",
            buildScript(context, terminal = false),
        )
            .directory(context.filesDir)
            .redirectErrorStream(false)
            .apply { environment().putAll(context.extraEnv.toMap()) }
            .start()
    }

    override fun terminalLaunch(context: WorkspaceTerminalContext): WorkspaceTerminalLaunch =
        WorkspaceTerminalLaunch(
            executable = suBinary.absolutePath,
            cwd = context.filesDir.absolutePath,
            args = listOf("-s", namespaceShell.absolutePath, "-c", buildScript(context, terminal = true)),
            env = emptyList(),
        )

    private fun buildScript(
        context: WorkspaceShellContext,
        terminal: Boolean,
    ): String {
        val inner = buildString {
            appendLine("set -e")
            appendLine("ROOTFS=${context.linuxDir.absolutePath.shellQuote()}")
            appendLine("FILES=${context.filesDir.absolutePath.shellQuote()}")
            for ((key, value) in context.extraEnv) {
                appendLine("export ${key.shellQuote()}=${value.shellQuote()}")
            }
            appendSetup(context.linuxDir, context.filesDir, context.bindMounts)
            if (terminal) {
                val shell = WorkspaceManager.rootfsShell(context.linuxDir)
                appendLine("cd -- \"${'$'}ROOTFS${WorkspaceManager.ROOTFS_WORKSPACE_DIR}\"")
                appendLine("exec ${chrootBin.shellQuote()} \"${'$'}ROOTFS\" ${shell.shellQuote()} -l")
            } else {
                val innerCwd = innerCwd(context.cwd)
                appendLine(
                    "${chrootBin.shellQuote()} \"${'$'}ROOTFS\" /bin/sh -lc " +
                        "\"cd -- ${innerCwd.shellQuote()} && exec /bin/sh -c ${context.command.shellQuote()}\""
                )
            }
        }
        return wrapWithUnshare(inner)
    }

    private fun buildScript(
        context: WorkspaceTerminalContext,
        terminal: Boolean,
    ): String {
        val inner = buildString {
            appendLine("set -e")
            appendLine("ROOTFS=${context.linuxDir.absolutePath.shellQuote()}")
            appendLine("FILES=${context.filesDir.absolutePath.shellQuote()}")
            appendSetup(context.linuxDir, context.filesDir, context.bindMounts)
            val shell = WorkspaceManager.rootfsShell(context.linuxDir)
            appendLine("exec ${chrootBin.shellQuote()} \"${'$'}ROOTFS\" ${shell.shellQuote()} -l")
        }
        return wrapWithUnshare(inner)
    }

    /** 在新 mount namespace 里挂载并 chroot，避免挂载传播回全局命名空间。 */
    private fun wrapWithUnshare(inner: String): String = buildString {
        appendLine("if [ \"${'$'}{UNSHARED:-0}\" != \"1\" ]; then")
        appendLine("  if [ -x /data/data/com.termux/files/usr/bin/unshare ]; then")
        appendLine("    UNSHARED=1 exec /data/data/com.termux/files/usr/bin/unshare -m --propagation private /system/bin/sh -c ${inner.shellQuote()}")
        appendLine("  elif [ -x /system/bin/unshare ]; then")
        appendLine("    UNSHARED=1 exec /system/bin/unshare -m /system/bin/sh -c ${inner.shellQuote()}")
        appendLine("  fi")
        appendLine("fi")
        append(inner)
    }

    private fun StringBuilder.appendSetup(
        linuxDir: File,
        filesDir: File,
        mounts: List<WorkspaceBindMount>,
    ) {
        val workspaceDir = WorkspaceManager.ROOTFS_WORKSPACE_DIR
        val cleanup = mutableListOf(
            "\"${'$'}ROOTFS/proc\"",
            "\"${'$'}ROOTFS/sys\"",
            "\"${'$'}ROOTFS/dev\"",
            "\"${'$'}ROOTFS$workspaceDir\"",
        )

        appendLine("mkdir -p \"${'$'}ROOTFS/proc\" \"${'$'}ROOTFS/sys\" \"${'$'}ROOTFS/dev\" \"${'$'}ROOTFS$workspaceDir\"")
        appendLine("mount -t proc proc \"${'$'}ROOTFS/proc\" 2>/dev/null || echo 'chroot: proc mount failed' >&2")
        appendLine("mount -t sysfs sysfs \"${'$'}ROOTFS/sys\" 2>/dev/null || echo 'chroot: sys mount failed' >&2")
        appendLine("mount --bind /dev \"${'$'}ROOTFS/dev\" 2>/dev/null || echo 'chroot: /dev bind failed' >&2")
        appendLine("mount --bind \"${'$'}FILES\" \"${'$'}ROOTFS$workspaceDir\" || { echo 'chroot: workspace bind failed' >&2; exit 1; }")

        for (mount in mounts) {
            val target = mount.target.trimEnd('/')
            if (target == workspaceDir || target == "/") continue
            val source = mount.source.absolutePath
            appendLine("mkdir -p \"${'$'}ROOTFS$target\"")
            appendLine(
                "if [ -e ${source.shellQuote()} ]; then " +
                    "mount --bind ${source.shellQuote()} \"${'$'}ROOTFS$target\" || echo 'chroot: bind $target failed' >&2; " +
                    "else echo 'chroot: source missing: $source' >&2; fi"
            )
            cleanup += "\"${'$'}ROOTFS$target\""
        }

        appendLine(
            "trap 'for m in ${cleanup.joinToString(" ")}; do umount \"${'$'}m\" 2>/dev/null || true; done' EXIT"
        )
    }

    private fun innerCwd(cwd: String): String {
        val normalized = cwd.trim().trim('/')
        return if (normalized.isBlank()) {
            WorkspaceManager.ROOTFS_WORKSPACE_DIR
        } else {
            "${WorkspaceManager.ROOTFS_WORKSPACE_DIR}/$normalized"
        }
    }
}
