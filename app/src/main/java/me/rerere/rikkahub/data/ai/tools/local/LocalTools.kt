package me.rerere.rikkahub.data.ai.tools.local

import android.content.Context
import me.rerere.ai.core.Tool
import me.rerere.rikkahub.data.ai.mcp.McpManager
import me.rerere.rikkahub.data.ai.tools.DiffusionToolController
import me.rerere.rikkahub.data.ai.tools.createDiffusionModeTool
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.event.AppEventBus
import me.rerere.rikkahub.data.files.FilesManager
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.sessionpool.sessionPoolOf
import me.rerere.rikkahub.data.skills.SkillManager
import me.rerere.rikkahub.phoneuse.PhoneUseManager
import me.rerere.rikkahub.privilege.PrivilegeChannelManager
import me.rerere.rikkahub.phoneuse.isFloatingChatWindowOn
import me.rerere.tts.provider.TTSManager
import kotlin.uuid.Uuid

class LocalTools(
    private val context: Context,
    private val eventBus: AppEventBus,
    private val ttsManager: TTSManager,
    private val settingsStore: SettingsStore,
    private val mcpManager: McpManager,
    private val skillManager: SkillManager,
    private val phoneUseManager: PhoneUseManager,
    private val filesManager: FilesManager,
    private val privilegeChannelManager: PrivilegeChannelManager,
    private val sessionPoolStore: me.rerere.rikkahub.data.sessionpool.SessionPoolStore,
) {
    val javascriptTool by lazy { buildJavascriptTool() }

    val timeTool by lazy { buildTimeInfoTool() }

    val clipboardTool by lazy { buildClipboardTool(context) }

    val ttsTool by lazy { buildTextToSpeechTool(eventBus, ttsManager, settingsStore) }

    val askUserTool by lazy { buildAskUserTool() }

    val screenTimeTool by lazy { buildScreenTimeTool(context, eventBus) }

    val calendarQueryTool by lazy { buildCalendarQueryTool(context) }

    val calendarCreateTool by lazy { buildCalendarCreateTool(context) }

    val chartDisplayTool by lazy { buildChartDisplayTool() }

    val phoneUseTool by lazy {
        buildPhoneUseTool(
            ownPackageName = context.packageName,
            manager = phoneUseManager,
            blockedApps = { settingsStore.settingsFlow.value.phoneUseBlockedApps.toSet() },
            privilegeManager = privilegeChannelManager,
            privilegeChannel = { settingsStore.settingsFlow.value.phoneUsePrivilegeChannel },
            isFloatingWindowOn = { isFloatingChatWindowOn(context, settingsStore.settingsFlow.value) },
            saveScreenshot = { bytes ->
                filesManager.createChatFilesByByteArrays(
                    byteArrays = listOf(bytes),
                    displayName = "screenshot.jpg",
                    mimeType = "image/jpeg",
                ).first().toString()
            },
        )
    }

    fun getTools(
        options: List<LocalToolOption>,
        includeDiffusion: Boolean = true,
        diffusionController: DiffusionToolController? = null,
        conversationId: Uuid? = null,
        isAnonymous: Boolean = false,
        includeAnonymousTools: Boolean = true,
    ): List<Tool> {
        val tools = mutableListOf<Tool>()
        if (options.contains(LocalToolOption.JavascriptEngine)) {
            tools.add(javascriptTool)
        }
        if (options.contains(LocalToolOption.TimeInfo)) {
            tools.add(timeTool)
        }
        if (options.contains(LocalToolOption.Clipboard)) {
            tools.add(clipboardTool)
        }
        if (options.contains(LocalToolOption.Tts)) {
            tools.add(ttsTool)
        }
        if (options.contains(LocalToolOption.AskUser)) {
            tools.add(askUserTool)
        }
        if (options.contains(LocalToolOption.ScreenTime)) {
            tools.add(screenTimeTool)
        }
        if (options.contains(LocalToolOption.Calendar)) {
            tools.add(calendarQueryTool)
            tools.add(calendarCreateTool)
        }
        if (options.contains(LocalToolOption.ChartDisplay)) {
            tools.add(chartDisplayTool)
        }
        if (options.contains(LocalToolOption.PhoneUse) && PhoneUseManager.isSupported) {
            tools.add(phoneUseTool)
        }
        // 只有已经加入某个会话池的会话才暴露会话池工具；
        // 工具内部还会再按 poolId / 成员标签做一次强制校验。
        if (!isAnonymous && options.contains(LocalToolOption.SessionPool) && conversationId != null &&
            settingsStore.settingsFlow.value.sessionPoolOf(conversationId) != null
        ) {
            tools.addAll(buildSessionPoolTools(settingsStore, sessionPoolStore, conversationId))
        }
        // 匿名子代理工具只在非匿名宿主会话、且全局开关打开时注册
        if (includeAnonymousTools && !isAnonymous && conversationId != null &&
            settingsStore.settingsFlow.value.anonymousSubagentEnabled
        ) {
            tools.addAll(buildAnonymousTools(conversationId))
        }
        if (includeDiffusion && options.contains(LocalToolOption.DiffusionMode) && diffusionController != null) {
            tools.add(createDiffusionModeTool(diffusionController))
        }
        return tools
    }
}
