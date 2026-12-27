package me.rerere.rikkahub.data.datastore

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import me.rerere.ai.core.ReasoningLevel
import me.rerere.ai.provider.ProviderSetting
import me.rerere.asr.ASRProviderSetting
import me.rerere.mediagen.provider.MediaGenerationProviderSetting
import me.rerere.rikkahub.data.ai.mcp.McpServerConfig
import me.rerere.rikkahub.data.anonymous.AnonymousHostConfig
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionLifecyclePreset
import me.rerere.rikkahub.data.ai.tools.diffusion.CatalogPlacement
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionGuideStyle
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionSearchFallback
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionToolCategory
import me.rerere.rikkahub.data.ai.prompts.DEFAULT_OCR_PROMPT
import me.rerere.rikkahub.data.ai.prompts.DEFAULT_SUGGESTION_PROMPT
import me.rerere.rikkahub.data.ai.prompts.DEFAULT_TITLE_PROMPT
import me.rerere.rikkahub.data.ai.prompts.DEFAULT_TRANSLATION_PROMPT
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Avatar
import me.rerere.rikkahub.data.model.DEFAULT_PHONE_USE_BLOCKED_APPS
import me.rerere.rikkahub.data.model.Lorebook
import me.rerere.rikkahub.data.model.PromptInjection
import me.rerere.rikkahub.data.model.QuickMessage
import me.rerere.rikkahub.data.model.Tag
import me.rerere.rikkahub.data.sessionpool.AutoReturnMode
import me.rerere.rikkahub.data.sessionpool.AutoReturnPolicy
import me.rerere.rikkahub.data.sessionpool.AutoReturnPolicySerializer
import me.rerere.rikkahub.data.sync.s3.S3Config
import me.rerere.rikkahub.ui.theme.CustomTheme
import me.rerere.rikkahub.ui.theme.PresetThemes
import me.rerere.search.SearchCommonOptions
import me.rerere.search.SearchServiceOptions
import me.rerere.tts.provider.TTSProviderSetting
import kotlin.uuid.Uuid

/**
 * 备份时即使不选择普通文件，也要额外保留的文件预设。
 *
 * 新增预设时保持 [Set] 的默认值兼容：旧设置反序列化后会得到默认的“美化文件 + 会话池”。
 */
@Serializable
enum class FileWhitelistPreset {
    @SerialName("beautification")
    BEAUTIFICATION,
    @SerialName("session_pool")
    SESSION_POOL,
}

/** 会话池成员：一条会话在池中的别名（tag）与简介 */
@Serializable
data class SessionPoolMember(
    val conversationId: Uuid,
    val tag: String,
    val description: String = "",
    /** 成员离开池后置 false：保留历史消息可追溯，不再参与投递 */
    val active: Boolean = true,
)

/** 静默消息处理方式：只落盘 / 插入通知卡 / 插入并拉起一轮 */
@Serializable
enum class SilentNotifyBehavior {
    SILENT,
    NOTICE,
    ACTIVE,
}

/** 会话池：多个会话之间互相发送消息的受控通道 */
@Serializable
data class SessionPoolConfig(
    val id: Uuid = Uuid.random(),
    val name: String,
    val description: String = "",
    val members: List<SessionPoolMember> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    /** 池级「自动回传（默认）」开关；默认关闭 */
    val autoReturnEnabled: Boolean = false,
    /** 池级默认回传投递方式；inherit 表示跟随原消息 mode（旧字段，仅兼容） */
    val autoReturnMode: AutoReturnMode = AutoReturnMode.INHERIT,
    /** 池级自动回传策略；NOT_FORCED 表示不强制，由消息自己的参数决定 */
    @Serializable(with = AutoReturnPolicySerializer::class)
    val autoReturnPolicy: AutoReturnPolicy = AutoReturnPolicy.NOT_FORCED,
    /** 旧字段：true 等价 NOTICE，保留只读兼容旧数据 */
    val silentNotifyEnabled: Boolean = false,
    /** 静默消息处理方式 */
    val silentNotifyBehavior: SilentNotifyBehavior = SilentNotifyBehavior.SILENT,
)

/**
 * 生效的自动回传策略。
 *
 * 新字段是显式的强制值就直接用；否则按旧字段推导，兼容从未重新保存过的池：
 * 旧开关关着 → 不强制；开着 → 按旧的投递方式映射成对应的强制值。
 */
fun SessionPoolConfig.effectiveAutoReturnPolicy(): AutoReturnPolicy {
    if (autoReturnPolicy != AutoReturnPolicy.NOT_FORCED) return autoReturnPolicy
    if (!autoReturnEnabled) return AutoReturnPolicy.NOT_FORCED
    return when (autoReturnMode) {
        AutoReturnMode.ACTIVE -> AutoReturnPolicy.FORCED_ACTIVE
        AutoReturnMode.PASSIVE -> AutoReturnPolicy.FORCED_PASSIVE
        AutoReturnMode.INHERIT -> AutoReturnPolicy.FORCED_PASSIVE
    }
}

/** 旧配置迁移：silentNotifyEnabled=true 视为 NOTICE；新字段优先 */
fun SessionPoolConfig.effectiveSilentNotifyBehavior(): SilentNotifyBehavior =
    if (silentNotifyBehavior == SilentNotifyBehavior.SILENT && silentNotifyEnabled) {
        SilentNotifyBehavior.NOTICE
    } else {
        silentNotifyBehavior
    }

@Serializable
data class Settings(
    @Transient
    val init: Boolean = false,
    val dynamicColor: Boolean = true,
    @Deprecated("Superseded by ConversationConfig.anonymousSubagentEnabled; retained for deserialization only.")
    val anonymousSubagentEnabled: Boolean = true,
    val themeId: String = PresetThemes[0].id,
    val customThemes: List<CustomTheme> = emptyList(),
    val developerMode: Boolean = false,
    val displaySetting: DisplaySetting = DisplaySetting(),
    val networkSetting: NetworkSetting = NetworkSetting(),
    val favoriteModels: List<Uuid> = emptyList(),
    val chatModelId: Uuid = Uuid.random(),
    val fastModelId: Uuid = Uuid.random(),
    val fastModelReasoningLevel: ReasoningLevel = ReasoningLevel.AUTO,
    // 记忆整理用的模型，没设置时用快速模型
    val memoryModelId: Uuid? = null,
    val memoryModelReasoningLevel: ReasoningLevel = ReasoningLevel.AUTO,
    val imageGenerationModelId: Uuid = Uuid.random(),
    val enableAutoTitle: Boolean = true,
    val titlePrompt: String = DEFAULT_TITLE_PROMPT,
    val translateModeId: Uuid = Uuid.random(),
    val translatePrompt: String = DEFAULT_TRANSLATION_PROMPT,
    val translateThinkingBudget: Int = 0,
    // 翻译页的目标语言，存 BCP 47 语言标签
    val translateTargetLanguage: String = "zh-CN",
    val enableSuggestion: Boolean = true,
    val suggestionPrompt: String = DEFAULT_SUGGESTION_PROMPT,
    // 回复结束后上下文占用达到聊天模型上下文窗口的 autoCompressThreshold 时自动压缩历史
    val enableAutoCompress: Boolean = true,
    val autoCompressThreshold: Float = 0.8f,
    // Phone Use 禁止操作的应用包名；用户可自定义追加/移除
    val phoneUseBlockedApps: List<String> = DEFAULT_PHONE_USE_BLOCKED_APPS.toList(),
    val ocrModelId: Uuid = Uuid.random(),
    val ocrPrompt: String = DEFAULT_OCR_PROMPT,
    val assistantId: Uuid = DEFAULT_ASSISTANT_ID,
    val providers: List<ProviderSetting> = DEFAULT_PROVIDERS,
    val assistants: List<Assistant> = DEFAULT_ASSISTANTS,
    val assistantTags: List<Tag> = emptyList(),
    val searchServices: List<SearchServiceOptions> = listOf(SearchServiceOptions.DEFAULT),
    val searchCommonOptions: SearchCommonOptions = SearchCommonOptions(),
    val searchServiceSelected: Int = 0,
    val mcpServers: List<McpServerConfig> = emptyList(),
    val webDavConfig: WebDavConfig = WebDavConfig(),
    val s3Config: S3Config = S3Config(),
    // RemoteFileStore 上传临时素材用的桶，和备份的 s3Config 互不影响；items 字段在这里不使用
    val uploadS3Config: S3Config = S3Config(),
    val mediaGenerationProviders: List<MediaGenerationProviderSetting> = emptyList(),
    val ttsProviders: List<TTSProviderSetting> = DEFAULT_TTS_PROVIDERS,
    val selectedTTSProviderId: Uuid = DEFAULT_SYSTEM_TTS_ID,
    val defaultTTSPlaybackSpeed: Float = 1.0f,
    val asrProviders: List<ASRProviderSetting> = emptyList(),
    val selectedASRProviderId: Uuid? = null,
    val modeInjections: List<PromptInjection.ModeInjection> = DEFAULT_MODE_INJECTIONS,
    val lorebooks: List<Lorebook> = emptyList(),
    val quickMessages: List<QuickMessage> = emptyList(),
    val webServerEnabled: Boolean = false,
    val webServerPort: Int = 8080,
    val webServerJwtEnabled: Boolean = false,
    val webServerAccessPassword: String = "",
    val webServerLocalhostOnly: Boolean = false,
    val backupReminderConfig: BackupReminderConfig = BackupReminderConfig(),
    /** 备份文件白名单预设；默认保留头像、助手背景图和会话池消息。 */
    val enabledFileWhitelistPresets: Set<FileWhitelistPreset> =
        setOf(FileWhitelistPreset.BEAUTIFICATION, FileWhitelistPreset.SESSION_POOL),
    /** 会话池配置；每个会话最多加入一个池 */
    val sessionPools: List<SessionPoolConfig> = emptyList(),
    /** 按宿主会话保存的匿名子代理初始化配置与预设 */
    val anonymousHostConfigs: List<AnonymousHostConfig> = emptyList(),
    /** 扩散模式预设目录；只作为可复用目录，不全局应用 */
    val diffusionLifecyclePresets: List<DiffusionLifecyclePreset> = emptyList(),
    /** 目录检索查不到时的回退档位；默认引导档，兜底档需用户显式开启 */
    val diffusionSearchFallback: DiffusionSearchFallback = DiffusionSearchFallback.GUIDED,
    /**
     * 目录工具描述里那段引导说多少。
     *
     * 引导写在工具定义里，不写系统提示词——后者参与 persona 锚定。
     */
    val diffusionGuideStyle: DiffusionGuideStyle = DiffusionGuideStyle.STANDARD,
    /** 目录写到哪：会话开头 / 扩散模式 / 系统提示词。 */
    val diffusionCatalogPlacement: CatalogPlacement = CatalogPlacement.SYSTEM_PROMPT,
    /**
     * 用户自己写的一行摘要，key 见 [me.rerere.rikkahub.data.ai.tools.catalogEntryId]。
     *
     * 这是 catalog 的全部内容——模型在检索结果里看到的就是这一行。没写的条目回退到
     * 工具自带的描述（会被截到一句）。写短、写准，比对着长描述做摘要更有效。
     */
    val diffusionCatalogSummaries: Map<String, String> = emptyMap(),
    /**
     * 用户自定义的 Skills 分类（大分类）。
     *
     * 分类本身不进入 AI 的目录，也没有三态：只有一个挂在助手上的开/关总闸
     * （见 Assistant.disabledSkillCategories）。关掉 = 暂停整个大类，成员的三态原样保留。
     * 成员存技能名；没被任何分类收进去的技能在界面上归「未分类」。
     */
    val skillCategories: List<me.rerere.rikkahub.data.skills.SkillCategory> = emptyList(),
    /**
     * 用户自定义的扩散工具分类（大分类）。
     *
     * 分类有自己的 catalog 文字，`diffusion_mode` 的 catalog 结果会把它返回给模型；
     * 模型也可以按分类名搜索（`{"category": ...}`）或一次性挂载整类。
     */
    val diffusionToolCategories: List<DiffusionToolCategory> = emptyList(),
    val sponsorAlertDismissedAt: Int = 0,
) {
    companion object {
        // 构造一个用于初始化的settings, 但它不能用于保存，防止使用初始值存储
        fun dummy() = Settings(init = true)
    }
}

@Serializable
data class NetworkSetting(
    val userAgent: String = "",
    val proxyUrl: String = "",
    val proxyUsername: String = "",
    val proxyPassword: String = "",
    val enableAutoRetry: Boolean = true,
)

@Serializable
enum class ChatFontFamily {
    @SerialName("default")
    DEFAULT,

    @SerialName("serif")
    SERIF,

    @SerialName("monospace")
    MONOSPACE,

    @SerialName("custom")
    CUSTOM,
}

@Serializable
enum class BackgroundEffectType {
    @SerialName("blur")
    BLUR,

    @SerialName("glass")
    GLASS,
}

@Serializable
enum class ConversationSortOrder {
    @SerialName("update_time")
    UPDATE_TIME,

    @SerialName("create_time")
    CREATE_TIME,
}

@Serializable
data class DisplaySetting(
    val userAvatar: Avatar = Avatar.Dummy,
    val userNickname: String = "",
    val showUserAvatar: Boolean = true,
    val showAssistantBubble: Boolean = false,
    val splitAssistantBubbleByParagraph: Boolean = false,
    val bubbleOpacity: Float = 1.0f,
    val showModelIcon: Boolean = true,
    val showModelName: Boolean = true,
    val showDateTimeInMessage: Boolean = false,
    val showTokenUsage: Boolean = true,
    val showThinkingContent: Boolean = true,
    val autoCloseThinking: Boolean = true,
    val updateCheckDisabledUntilEpochMillis: Long = 0L,
    val showMessageJumper: Boolean = true,
    val messageJumperOnLeft: Boolean = false,
    val fontSizeRatio: Float = 1.0f,
    val enableMessageGenerationHapticEffect: Boolean = false,
    val skipCropImage: Boolean = true,
    val enableNotificationOnMessageGeneration: Boolean = false,
    val enableLiveUpdateNotification: Boolean = false,
    val enableFloatingChatWindow: Boolean = false,
    val codeBlockAutoWrap: Boolean = false,
    val codeBlockAutoCollapse: Boolean = false,
    val showLineNumbers: Boolean = false,
    val ttsOnlyReadQuoted: Boolean = false,
    val ttsOnlyReadOutsideBrackets: Boolean = false,
    val autoPlayTTSAfterGeneration: Boolean = false,
    val voiceModeListenWhileReplying: Boolean = true,
    val pasteLongTextAsFile: Boolean = false,
    val pasteLongTextThreshold: Int = 1000,
    val sendOnEnter: Boolean = false,
    val enableAutoScroll: Boolean = true,
    val enableLatexRendering: Boolean = true,
    val enableQuoteHighlight: Boolean = false,
    val enableBlurEffect: Boolean = false,
    val backgroundEffectType: BackgroundEffectType = BackgroundEffectType.BLUR,
    val chatFontFamily: ChatFontFamily = ChatFontFamily.DEFAULT,
    val chatCustomFontPath: String = "",
    val chatCustomFontName: String = "",
    val enableVolumeKeyScroll: Boolean = false,
    val volumeKeyScrollRatio: Float = 1.0f,
    val conversationSortOrder: ConversationSortOrder = ConversationSortOrder.UPDATE_TIME,
)

@Serializable
data class WebDavConfig(
    val url: String = "",
    val username: String = "",
    val password: String = "",
    val path: String = "rikkahub_backups",
    val items: List<BackupItem> = listOf(
        BackupItem.DATABASE,
        BackupItem.FILES
    ),
) {
    @Serializable
    enum class BackupItem {
        DATABASE,
        FILES,
    }
}

@Serializable
data class BackupReminderConfig(
    val enabled: Boolean = false,
    val intervalDays: Int = 7,
    val lastBackupTime: Long = 0L,
)
