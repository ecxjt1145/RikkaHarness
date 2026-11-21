package me.rerere.rikkahub.phoneuse

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.privilege.PrivilegeChannelManager
import me.rerere.rikkahub.privilege.PrivilegeChannelType

/**
 * Phone Use 的可选提权执行层。
 *
 * AccessibilityService 仍然负责读屏、元素定位和文字输入；当用户在 Phone Use
 * 设置里选择了 Root/Shizuku/Dhizuku 时，点击、滑动和按键改为通过对应通道执行，
 * 以绕过部分 ROM 对无障碍手势的限制。通道未授权时自动回退到无障碍实现，不主动
 * 请求权限。
 */
class PrivilegePhoneController(
    private val base: PhoneController,
    private val privilegeManager: PrivilegeChannelManager,
    private val channel: PrivilegeChannelType,
) : PhoneController {
    private fun usable(): Boolean =
        channel != PrivilegeChannelType.NONE && privilegeManager.status(channel).usable

    override fun visiblePackages(): Set<String> = base.visiblePackages()

    override suspend fun captureScreen(): PhoneScreen = base.captureScreen()

    override suspend fun screenshot(maxSide: Int): ByteArray = base.screenshot(maxSide)

    override suspend fun gesture(
        fromX: Float,
        fromY: Float,
        toX: Float,
        toY: Float,
        durationMs: Long,
    ): Boolean {
        if (!usable()) return base.gesture(fromX, fromY, toX, toY, durationMs)
        val command = if (fromX == toX && fromY == toY) {
            "input tap ${fromX.toInt()} ${fromY.toInt()}"
        } else {
            "input swipe ${fromX.toInt()} ${fromY.toInt()} ${toX.toInt()} ${toY.toInt()} $durationMs"
        }
        return runCommand(command) || base.gesture(fromX, fromY, toX, toY, durationMs)
    }

    override suspend fun setText(elementIndex: Int?, text: String): Boolean =
        base.setText(elementIndex, text)

    override suspend fun pressKey(key: PhoneKey): Boolean {
        if (!usable()) return base.pressKey(key)
        val keyCode = when (key) {
            PhoneKey.BACK -> "KEYCODE_BACK"
            PhoneKey.HOME -> "KEYCODE_HOME"
            PhoneKey.RECENTS -> "KEYCODE_APP_SWITCH"
            PhoneKey.NOTIFICATIONS -> "KEYCODE_NOTIFICATION"
            PhoneKey.ENTER -> "KEYCODE_ENTER"
        }
        return runCommand("input keyevent $keyCode") || base.pressKey(key)
    }

    override fun listApps(): List<PhoneApp> = base.listApps()

    override fun openApp(packageName: String): Boolean = base.openApp(packageName)

    private suspend fun runCommand(command: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val process = privilegeManager.startProcess(
                type = channel,
                command = command,
                cwd = "",
                env = mapOf("PATH" to "/system/bin:/system/xbin:/vendor/bin"),
            )
            process.waitFor() == 0
        }.getOrDefault(false)
    }
}
