package me.rerere.rikkahub.privilege

import android.content.Context
import android.content.pm.PackageManager
import android.os.ParcelFileDescriptor
import android.util.Log
import com.rosan.dhizuku.api.Dhizuku
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import moe.shizuku.server.IRemoteProcess
import moe.shizuku.server.IShizukuService
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuBinderWrapper
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/** 已授权的外部提权通道。NONE 表示只使用应用自身 UID。 */
enum class PrivilegeChannelType {
    AUTO,
    ROOT,
    SHIZUKU,
    DHIZUKU,
    NONE,
}

data class PrivilegeStatus(
    val type: PrivilegeChannelType,
    val available: Boolean,
    val authorized: Boolean,
    val uid: Int? = null,
    val detail: String = "",
) {
    val usable: Boolean get() = available && authorized
}

interface PrivilegeChannel {
    val type: PrivilegeChannelType
    fun status(): PrivilegeStatus
    suspend fun startProcess(
        command: String,
        cwd: String = "",
        env: Map<String, String> = emptyMap(),
    ): Process
}

/**
 * 只消费已经存在的 Root / Shizuku / Dhizuku 通道。
 *
 * 这里不会调用 Shizuku.requestPermission / Dhizuku.requestPermission，
 * 也不会启动管理器界面；没有授权时只报告不可用。
 */
class PrivilegeChannelManager(private val context: Context) {
    private val rootChannel = RootPrivilegeChannel()
    private val shizukuChannel = ShizukuPrivilegeChannel()
    private val dhizukuChannel = DhizukuPrivilegeChannel(context)

    private val _statuses = MutableStateFlow<List<PrivilegeStatus>>(emptyList())
    val statuses: StateFlow<List<PrivilegeStatus>> = _statuses.asStateFlow()

    init {
        runCatching {
            Shizuku.addBinderReceivedListenerSticky(object : Shizuku.OnBinderReceivedListener {
                override fun onBinderReceived() {
                    refresh()
                }
            })
            Shizuku.addBinderDeadListener(object : Shizuku.OnBinderDeadListener {
                override fun onBinderDead() {
                    refresh()
                }
            })
        }
        refresh()
    }

    fun refresh(): List<PrivilegeStatus> {
        val list = listOf(
            rootChannel.status(),
            shizukuChannel.status(),
            dhizukuChannel.status(),
        )
        _statuses.value = list
        return list
    }

    fun status(type: PrivilegeChannelType): PrivilegeStatus = when (type) {
        PrivilegeChannelType.ROOT -> rootChannel.status()
        PrivilegeChannelType.SHIZUKU -> shizukuChannel.status()
        PrivilegeChannelType.DHIZUKU -> dhizukuChannel.status()
        PrivilegeChannelType.NONE -> PrivilegeStatus(
            type = PrivilegeChannelType.NONE,
            available = true,
            authorized = true,
            detail = "应用自身 UID",
        )
        PrivilegeChannelType.AUTO -> autoChannel().status()
    }

    private fun autoChannel(): PrivilegeChannel =
        listOf(rootChannel, shizukuChannel, dhizukuChannel)
            .firstOrNull { it.status().usable }
            ?: object : PrivilegeChannel {
                override val type = PrivilegeChannelType.NONE
                override fun status() = PrivilegeStatus(
                    type = PrivilegeChannelType.NONE,
                    available = true,
                    authorized = true,
                    detail = "应用自身 UID",
                )
                override suspend fun startProcess(command: String, cwd: String, env: Map<String, String>): Process =
                    error("No privilege channel available")
            }

    suspend fun startProcess(
        type: PrivilegeChannelType,
        command: String,
        cwd: String = "",
        env: Map<String, String> = emptyMap(),
    ): Process {
        val channel = when (type) {
            PrivilegeChannelType.ROOT -> rootChannel
            PrivilegeChannelType.SHIZUKU -> shizukuChannel
            PrivilegeChannelType.DHIZUKU -> dhizukuChannel
            PrivilegeChannelType.AUTO -> autoChannel()
            PrivilegeChannelType.NONE -> error("No privilege channel selected")
        }
        val status = channel.status()
        check(status.usable) { "${type.name} 通道不可用：${status.detail}" }
        return channel.startProcess(command, cwd, env)
    }
}

private class RootPrivilegeChannel : PrivilegeChannel {
    override val type = PrivilegeChannelType.ROOT

    private fun su(): File? = listOf(
        File("/system/bin/su"),
        File("/system/xbin/su"),
        File("/data/local/tmp/su"),
        File("/data/data/com.termux/files/usr/bin/su"),
    ).firstOrNull { it.isFile }

    override fun status(): PrivilegeStatus {
        val su = su()
        return PrivilegeStatus(
            type = type,
            available = su != null,
            authorized = su != null,
            detail = su?.absolutePath ?: "未找到 su",
        )
    }

    override suspend fun startProcess(command: String, cwd: String, env: Map<String, String>): Process {
        val binary = su() ?: error("su binary not found")
        val process = ProcessBuilder(binary.absolutePath, "-c", command)
            .directory(cwd.takeIf { it.isNotBlank() }?.let(::File) ?: File("/"))
            .redirectErrorStream(false)
            .apply { environment().putAll(env) }
            .start()
        return process
    }
}

private class ShizukuPrivilegeChannel : PrivilegeChannel {
    override val type = PrivilegeChannelType.SHIZUKU

    override fun status(): PrivilegeStatus {
        val alive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        val granted = alive && runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        return PrivilegeStatus(
            type = type,
            available = alive,
            authorized = granted,
            uid = if (alive) runCatching { Shizuku.getUid() }.getOrNull() else null,
            detail = when {
                !alive -> "Shizuku binder 未连接"
                !granted -> "Shizuku 已连接，但未授权"
                else -> "Shizuku 已授权"
            },
        )
    }

    override suspend fun startProcess(command: String, cwd: String, env: Map<String, String>): Process {
        check(status().usable) { "Shizuku 未授权" }
        val binder = Shizuku.getBinder() ?: error("Shizuku binder unavailable")
        val service = IShizukuService.Stub.asInterface(ShizukuBinderWrapper(binder))
        val remote = service.newProcess(
            arrayOf("/system/bin/sh", "-c", command),
            env.map { (key, value) -> "$key=$value" }.toTypedArray(),
            cwd.takeIf { it.isNotBlank() },
        )
        return ShizukuProcess(remote)
    }
}

private class ShizukuProcess(private val remote: IRemoteProcess) : Process() {
    private val output by lazy { ParcelFileDescriptor.AutoCloseOutputStream(remote.outputStream) }
    private val input by lazy { ParcelFileDescriptor.AutoCloseInputStream(remote.inputStream) }
    private val error by lazy { ParcelFileDescriptor.AutoCloseInputStream(remote.errorStream) }

    override fun getOutputStream(): OutputStream = output
    override fun getInputStream(): InputStream = input
    override fun getErrorStream(): InputStream = error
    override fun waitFor(): Int = remote.waitFor()
    override fun exitValue(): Int = remote.exitValue()
    override fun destroy() = remote.destroy()
}

private class DhizukuPrivilegeChannel(private val context: Context) : PrivilegeChannel {
    override val type = PrivilegeChannelType.DHIZUKU

    override fun status(): PrivilegeStatus {
        val initialized = runCatching { Dhizuku.init(context) }.getOrDefault(false)
        val granted = initialized && runCatching { Dhizuku.isPermissionGranted() }.getOrDefault(false)
        return PrivilegeStatus(
            type = type,
            available = initialized,
            authorized = granted,
            detail = when {
                !initialized -> "Dhizuku 未连接"
                !granted -> "Dhizuku 已连接，但未授权"
                else -> "Dhizuku 已授权"
            },
        )
    }

    override suspend fun startProcess(command: String, cwd: String, env: Map<String, String>): Process {
        check(status().usable) { "Dhizuku 未授权" }
        return Dhizuku.newProcess(
            arrayOf("/system/bin/sh", "-c", command),
            env.map { (key, value) -> "$key=$value" }.toTypedArray(),
            cwd.takeIf { it.isNotBlank() }?.let(::File),
        )
    }
}
