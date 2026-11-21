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
    fun start(
        command: String,
        cwd: String,
        processOptions: StdioProcessOptions = StdioProcessOptions(),
    ): Process {
        require(command.isNotBlank()) { "MCP stdio command is required" }
        Log.i(TAG, "Launching system API process command=$command cwd=$cwd")
        if (processOptions.runAsRoot) {
            // 旧配置常把整个命令写成 `/system/bin/su -c '...'`。Root 模式已经会
            // 提供 su，再套一层会变成三重 su，UMO 目标身份在第二层就会被降权。
            // 这里剥掉已有的外层 su -c，只把真正要执行的 payload 交给新启动链。
            return startAsRoot(stripExistingSuWrapper(command), cwd, processOptions)
        }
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
     * 通过打包的 su 启动 root 子进程。
     *
     * `suArguments` 原样交给 su；KernelSU 支持例如 `-G 3003,9997 10330` 的形式。
     * namespace 壳脚本会先 nsenter 到指定 PID 的 mount namespace，再执行命令。
     */
    private fun startAsRoot(
        command: String,
        cwd: String,
        processOptions: StdioProcessOptions,
    ): Process {
        val suBinary = findSuBinary()
            ?: error("Root MCP requested but no su binary was found")
        val namespaceShell = SuNamespaceShell.ensure(
            context = context,
            namespacePid = processOptions.mountNamespacePid,
        )
        val commandWithCwd = buildString {
            if (cwd.isNotBlank()) {
                append("cd -- ")
                append(cwd.shellQuote())
                append(" 2>/dev/null || exit 127; ")
            }
            append("exec /system/bin/sh -c ")
            append(normalizeScriptCommand(command).shellQuote())
        }
        // 不能把 -G/UID 直接挂在外层 su 上：KSU 会先降权，随后 nsenter 没有
        // CAP_SYS_ADMIN，进不了 init namespace。外层 su 只负责以 root 进入
        // namespace，内层 su 再做 UID/GID 降权并执行 MCP。
        val commandInNamespace = if (processOptions.runAsUid != null) {
            buildSetprivCommand(processOptions, commandWithCwd)
        } else if (processOptions.suArguments.isNotBlank()) {
            buildString {
                append(suBinary.absolutePath.shellQuote())
                append(" -c ")
                append(commandWithCwd.shellQuote())
                append(' ')
                append(processOptions.suArguments)
            }
        } else {
            commandWithCwd
        }
        val effectiveCommand = buildString {
            append(suBinary.absolutePath.shellQuote())
            append(" -s ")
            append(namespaceShell.absolutePath.shellQuote())
            append(" -c ")
            append(commandInNamespace.shellQuote())
        }
        Log.i(
            TAG,
            "Launching root MCP process su=${suBinary.name} namespacePid=${processOptions.mountNamespacePid}"
        )
        return ProcessBuilder(SYSTEM_SHELL, "-c", effectiveCommand)
            .directory(context.filesDir)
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
     * Android 内核通常没有 CONFIG_USER_NS，无法真正创建 user namespace。
     * 这里用 root 执行 setpriv：进程显示为自定义 UID，但保留 DAC 能力，
     * 以便读取 Termux 等 700 私有目录。
     */
    private fun buildSetprivCommand(
        processOptions: StdioProcessOptions,
        command: String,
    ): String {
        val setpriv = findSetprivBinary()
            ?: error("Custom UID requested but setpriv binary was not found")
        val uid = requireNotNull(processOptions.runAsUid)
        val args = buildList {
            add(setpriv.absolutePath)
            add("--reuid=$uid")
            add("--regid=${processOptions.runAsGid ?: uid}")
            if (processOptions.runAsGroups.isEmpty()) {
                add("--clear-groups")
            } else {
                add("--groups=${processOptions.runAsGroups.joinToString(",")}")
            }
            if (processOptions.grantDacAccess) {
                add("--inh-caps")
                add("+dac_override,+dac_read_search")
                add("--ambient-caps")
                add("+dac_override,+dac_read_search")
            }
            add("--")
            add("/system/bin/sh")
            add("-c")
            add(command)
        }
        return args.joinToString(" ") { it.shellQuote() }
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
            val namespaceShell = SuNamespaceShell.ensure(context)
            Log.i(TAG, "su shell rewritten to namespace shell $namespaceShell")
            return rewriteSuShell(rewritten, suBinary.absolutePath, namespaceShell.absolutePath)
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

    private fun findSuBinary(): File? {
        val candidates = listOf(
            File(context.applicationInfo.nativeLibraryDir, "libsu_bin.so"),
            File("/data/local/tmp/su"),
            File(context.filesDir, "su"),
            File("/data/data/com.termux/files/usr/bin/su"),
            File("/system/bin/su"),
        )
        return candidates.firstOrNull { it.isFile }
    }

    private fun findSetprivBinary(): File? {
        val candidates = listOf(
            File(TERMUX_SETPRIV),
            File("/system/bin/setpriv"),
            File("/system/xbin/setpriv"),
            File("/data/local/tmp/setpriv"),
        )
        // 应用 UID 通常无法 stat /data/data/com.termux；Termux 路径作为已知
        // 候选交给 root 侧执行，不能用 File.isFile 在这里提前判死。
        return candidates.firstOrNull { it.isFile }
            ?: File(TERMUX_SETPRIV)
    }

    private fun stripExistingSuWrapper(command: String): String {
        val wrapper = Regex(
            pattern = """^\s*(?:/system/bin/su|su)\s+(?:[^\s]+\s+)*-c\s+(['"])([\s\S]*)\1\s*$""",
            option = RegexOption.DOT_MATCHES_ALL,
        )
        val payload = wrapper.matchEntire(command)?.groupValues?.get(2)?.trim() ?: command
        // 常见的 `/system/bin/sh -c /path/to/script.sh` 也去掉一层 sh，后面
        // normalizeScriptCommand 会用显式解释器执行脚本。
        val nestedShell = Regex(
            pattern = """^\s*(?:/system/bin/sh|sh)\s+-c\s+(['"]?)(/[^\s'"]*\.sh)\1\s*$""",
            option = RegexOption.DOT_MATCHES_ALL,
        )
        return nestedShell.matchEntire(payload)?.groupValues?.get(2)?.trim() ?: payload
    }

    private fun normalizeScriptCommand(command: String): String {
        val trimmed = command.trim()
        return if (SCRIPT_PATH.matches(trimmed)) {
            "/system/bin/sh ${trimmed.shellQuote()}"
        } else {
            command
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
        const val TERMUX_SETPRIV = "/data/data/com.termux/files/usr/bin/setpriv"
        val SYSTEM_PATHS = listOf("/system/bin", "/system/xbin", "/vendor/bin", "/product/bin")
        val SCRIPT_PATH = Regex("""^(?:/[^\s]+|\.?/?[^\s]+)\.sh$""")
    }
}

private fun String.shellQuote(): String =
    "'" + replace("'", "'\\''") + "'"
