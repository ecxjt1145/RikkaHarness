package me.rerere.rikkahub.data.ai.mcp

import android.content.Context
import android.util.Log
import java.io.File

/**
 * 不选择工作区时，MCP stdio 子进程直接由应用进程通过 Android 系统 shell 启动。
 *
 * 这是应用 UID 的普通进程，不经过 PRoot，也没有 Rootfs 的路径隔离。
 * 命令内可以自行切换到 root，以访问 Termux 私有目录。
 * 命令的 stdout 必须是 MCP stdio JSON-RPC 输出，stderr 由 transport 作为日志读取。
 */
internal class SystemProcessLauncher(
    private val context: Context,
) {
    fun start(command: String, cwd: String): Process {
        require(command.isNotBlank()) { "MCP stdio command is required" }
        Log.i(TAG, "Launching system API process command=$command cwd=$cwd")
        val workingDirectory = resolveWorkingDirectory(cwd)
        val effectiveCommand = rewriteSystemSu(command)
        return ProcessBuilder(SYSTEM_SHELL, "-c", effectiveCommand)
            .directory(workingDirectory)
            .redirectErrorStream(false)
            .apply {
                environment()["HOME"] = context.filesDir.absolutePath
                environment()["TMPDIR"] = context.cacheDir.absolutePath
                val inheritedPath = environment()["PATH"].orEmpty()
                environment()["PATH"] = (
                    SYSTEM_PATHS + inheritedPath.split(':')
                    ).filter { it.isNotBlank() }.distinct().joinToString(":")
            }
            .start()
    }

    /**
     * 部分 ROM 不会把系统 su 暴露给普通应用进程（应用命名空间里根本没有这个文件），
     * 此时显式写的系统 su 会直接 127。若 Termux 安装了同款 KernelSU/Magisk su，
     * 则改写为 Termux 的 su 路径再执行。
     */
    private fun rewriteSystemSu(command: String): String {
        if (!command.contains("/system/bin/su")) return command

        // APK 的 nativeLibraryDir 对应用可执行；优先使用随包携带的 KernelSU su 副本。
        // 其次是 /data/local/tmp、应用私有目录、Termux 的 su。
        val candidates = listOf(
            File(context.applicationInfo.nativeLibraryDir, "libsu_bin.so"),
            File("/data/local/tmp/su"),
            File(context.filesDir, "su"),
            File("/data/data/com.termux/files/usr/bin/su"),
        )
        val suBinary = candidates.firstOrNull { it.isFile }
        if (suBinary != null) {
            Log.i(TAG, "rewrite su to $suBinary")
            val rewritten = command.replace("/system/bin/su", suBinary.absolutePath)
            val namespaceShell = ensureMountNamespaceShell()
            return if (namespaceShell != null) {
                Log.i(TAG, "su shell rewritten to namespace shell $namespaceShell")
                rewriteSuShell(rewritten, suBinary.absolutePath, namespaceShell.absolutePath)
            } else {
                rewritten
            }
        }
        return command
    }

    private fun rewriteSuShell(command: String, suBinary: String, shell: String): String {
        val shellArg = Regex("""-s\s+\S+""")
        return if (shellArg.containsMatchIn(command)) {
            command.replace(shellArg, "-s $shell")
        } else {
            command.replace(suBinary, "$suBinary -s $shell")
        }
    }

    private fun ensureMountNamespaceShell(): File? {
        val file = File(context.filesDir, "mcp_ns_shell.sh")
        val script = """#!/system/bin/sh
if /system/bin/nsenter -t 1 -m -- true 2>/dev/null; then
  exec /system/bin/nsenter -t 1 -m -- /system/bin/sh "$@"
fi
exec /system/bin/sh "$@"
"""
        return runCatching {
            val current = if (file.isFile) runCatching { file.readText() }.getOrNull() else null
            if (current != script) {
                file.writeText(script)
                file.setExecutable(true, false)
            }
            file
        }.getOrElse {
            Log.w(TAG, "Failed to write namespace shell script", it)
            null
        }
    }

    private fun resolveWorkingDirectory(cwd: String): File {
        if (cwd.isBlank()) return context.filesDir
        val requested = File(cwd)
        val directory = if (requested.isAbsolute) requested else File(context.filesDir, cwd)
        if (directory.isDirectory) return directory

        // 命令可能先以 app UID 启动，再切换到 root 进入 Termux 私有目录。
        // 不能用 app UID 的目录检查在这里提前判死；让命令自己 cd。
        Log.w(TAG, "System MCP cwd is not accessible to app UID, fallback to app files: $cwd")
        return context.filesDir
    }

    private companion object {
        const val TAG = "SystemProcessLauncher"
        const val SYSTEM_SHELL = "/system/bin/sh"
        val SYSTEM_PATHS = listOf("/system/bin", "/system/xbin", "/vendor/bin", "/product/bin")
    }
}
