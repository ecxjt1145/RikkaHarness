package me.rerere.rikkahub.data.ai.tools.local

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
sealed class LocalToolOption {
    @Serializable
    @SerialName("javascript_engine")
    data object JavascriptEngine : LocalToolOption()

    @Serializable
    @SerialName("time_info")
    data object TimeInfo : LocalToolOption()

    @Serializable
    @SerialName("clipboard")
    data object Clipboard : LocalToolOption()

    @Serializable
    @SerialName("tts")
    data object Tts : LocalToolOption()

    @Serializable
    @SerialName("ask_user")
    data object AskUser : LocalToolOption()

    @Serializable
    @SerialName("screen_time")
    data object ScreenTime : LocalToolOption()

    @Serializable
    @SerialName("calendar")
    data object Calendar : LocalToolOption()

    @Serializable
    @SerialName("chart_display")
    data object ChartDisplay : LocalToolOption()

    @Serializable
    @SerialName("phone_use")
    data object PhoneUse : LocalToolOption()

    @Serializable
    @SerialName("session_pool")
    data object SessionPool : LocalToolOption()

    /** 「渗透」：在当前会话被压缩截断的历史消息里检索（只搜本会话）。 */
    @Serializable
    @SerialName("history_search")
    data object HistorySearch : LocalToolOption()

    /**
     * 旧测试版遗留：3.3.0-beta.10 的一个调试构建曾把「会话检索」写进 localTools，
     * SerialName 是 `recent_chats`。这个占位只为了让那份存档还能反序列化（否则读设置
     * 失败会直接退出），不注册任何工具；规范化设置时会被清掉。
     */
    @Deprecated("Legacy placeholder for settings saved by an early beta build")
    @Serializable
    @SerialName("recent_chats")
    data object LegacyRecentChats : LocalToolOption()

    @Serializable
    @SerialName("diffusion_mode")
    data object DiffusionMode : LocalToolOption()
}
