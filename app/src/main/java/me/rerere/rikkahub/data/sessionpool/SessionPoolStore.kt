package me.rerere.rikkahub.data.sessionpool

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import me.rerere.rikkahub.data.datastore.SessionPoolConfig
import me.rerere.rikkahub.data.datastore.SessionPoolMember
import me.rerere.rikkahub.data.datastore.effectiveAutoReturnPolicy
import me.rerere.rikkahub.data.datastore.Settings
import me.rerere.rikkahub.data.files.FileFolders
import java.io.File
import kotlin.uuid.Uuid

/** 自动回传的单条消息级开关 */
@Serializable
enum class ReturnToSender {
    @SerialName("default")
    DEFAULT,

    @SerialName("on")
    ON,

    @SerialName("off")
    OFF,
}

/** 会话池的自动回传策略。NOT_FORCED 表示不强制，由消息自己的 return_to_sender 决定。 */
@Serializable
enum class AutoReturnPolicy {
    @SerialName("not_forced")
    NOT_FORCED,

    @SerialName("forced_none")
    FORCED_NONE,

    @SerialName("forced_passive")
    FORCED_PASSIVE,

    @SerialName("forced_active")
    FORCED_ACTIVE,
}

/** 对外展示/工具描述里用的稳定名字，和持久化值保持一致。 */
val AutoReturnPolicy.serialName: String
    get() = when (this) {
        AutoReturnPolicy.NOT_FORCED -> "not_forced"
        AutoReturnPolicy.FORCED_NONE -> "forced_none"
        AutoReturnPolicy.FORCED_PASSIVE -> "forced_passive"
        AutoReturnPolicy.FORCED_ACTIVE -> "forced_active"
    }

/**
 * [AutoReturnPolicy] 的持久化映射。
 *
 * 旧数据里的 `"off"` 表示「强制开关当时是关的」，即不强制；直接当 [AutoReturnPolicy.FORCED_NONE]
 * 会让历史用户重新落回「消息级 return_to_sender 被吞掉」的老 bug，所以显式映射到
 * [AutoReturnPolicy.NOT_FORCED]。未知值同样退回不强制。
 */
object AutoReturnPolicySerializer : KSerializer<AutoReturnPolicy> {
    override val descriptor = PrimitiveSerialDescriptor("AutoReturnPolicy", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: AutoReturnPolicy) =
        encoder.encodeString(
            when (value) {
                AutoReturnPolicy.NOT_FORCED -> "not_forced"
                AutoReturnPolicy.FORCED_NONE -> "forced_none"
                AutoReturnPolicy.FORCED_PASSIVE -> "forced_passive"
                AutoReturnPolicy.FORCED_ACTIVE -> "forced_active"
            }
        )

    override fun deserialize(decoder: Decoder): AutoReturnPolicy =
        when (decoder.decodeString()) {
            "forced_none" -> AutoReturnPolicy.FORCED_NONE
            "forced_passive" -> AutoReturnPolicy.FORCED_PASSIVE
            "forced_active" -> AutoReturnPolicy.FORCED_ACTIVE
            // 旧的 "off" 表示「强制开关当时是关的」，即不强制；
            // 映射成 FORCED_NONE 会让历史用户重新落入「消息级被吞」的 bug。
            "off" -> AutoReturnPolicy.NOT_FORCED
            else -> AutoReturnPolicy.NOT_FORCED
        }
}

/** 自动回传的投递方式：跟随原消息 / 活跃注入 / 静默存储（旧字段，仅兼容） */
@Serializable
enum class AutoReturnMode {
    @SerialName("inherit")
    INHERIT,

    @SerialName("active")
    ACTIVE,

    @SerialName("passive")
    PASSIVE,
}

/** 会话池中的一条消息；[mode] 为 passive / active。 */
@Serializable
data class SessionPoolMessage(
    val id: Uuid = Uuid.random(),
    val poolId: Uuid,
    val fromConversationId: Uuid,
    val fromTag: String,
    val toConversationId: Uuid,
    val toTag: String? = null,
    val content: String,
    val mode: String = "passive",
    val createdAt: Long = System.currentTimeMillis(),
    /** 哪些会话已经通过 session_pool_receive 展开过这条消息 */
    val readBy: Set<Uuid> = emptySet(),
    /** 哪些会话已经被静默消息通知提示过（与 readBy 分离，避免重复提示） */
    val notifiedBy: Set<Uuid> = emptySet(),
    // ===== 自动回传字段（全部默认值，兼容旧数据） =====
    val returnToSender: ReturnToSender = ReturnToSender.DEFAULT,
    /** 自动回传投递方式；inherit 表示跟随发起消息的 mode */
    val autoReturnMode: AutoReturnMode = AutoReturnMode.INHERIT,
    /** 本消息是否为自动回传生成 */
    val isAutoReply: Boolean = false,
    /** 已经过几跳 */
    val hopCount: Int = 0,
    /** 本条回传回应的是哪条消息 */
    val replyToMessageId: Uuid? = null,
    /** 是否正在等待接收方自动回传 */
    val awaitingReply: Boolean = false,
    val awaitingSince: Long? = null,
    val repliedAt: Long? = null,
    /** 投递二次校验失败（目标已离开池等） */
    val failed: Boolean = false,
    val failedReason: String? = null,
    /** 接收端处理失败后回传的错误回执（UI 用 title 前缀渲染成红色卡片） */
    val isErrorReport: Boolean = false,
)

@Serializable
private data class AutoReturnStats(
    val timestamps: Map<String, List<Long>> = emptyMap(),
)

private const val PENDING_TIMEOUT_MS = 30 * 60 * 1000L
private const val AUTO_RETURN_WINDOW_MS = 60 * 60 * 1000L

/** 会话池消息存储：内存 StateFlow + filesDir/session_pool 下的 JSON 文件落盘。 */
class SessionPoolStore(private val context: Context) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val file = File(context.filesDir, "${FileFolders.SESSION_POOL}/messages.json")
    private val statsFile = File(context.filesDir, "${FileFolders.SESSION_POOL}/auto_return_stats.json")
    private val mutex = Mutex()
    private val _messages = MutableStateFlow<List<SessionPoolMessage>>(emptyList())
    val messages = _messages.asStateFlow()
    private var loaded = false
    private var statsLoaded = false
    private var stats = AutoReturnStats()

    suspend fun ensureLoaded() = mutex.withLock { loadLocked() }

    suspend fun append(message: SessionPoolMessage) = mutex.withLock {
        loadLocked()
        _messages.value = _messages.value + message
        persistLocked()
    }

    suspend fun markRead(ids: Set<Uuid>, conversationId: Uuid) = mutex.withLock {
        loadLocked()
        _messages.value = _messages.value.map { message ->
            if (message.id in ids) {
                message.copy(
                    // 真读过之后，通知状态一并补齐，避免「读完又被提示一次」
                    readBy = message.readBy + conversationId,
                    notifiedBy = message.notifiedBy + conversationId,
                )
            } else {
                message
            }
        }
        persistLocked()
    }

    /**
     * 本池、本会话未读且没有被静默通知提示过的消息（不含自己发的、投递失败的）。
     * 必须带 poolId：messages.json 是全局共享的，只按 conversationId 过滤会把历史池的旧账翻出来。
     */
    suspend fun unreadFor(conversationId: Uuid, poolId: Uuid): List<SessionPoolMessage> = mutex.withLock {
        loadLocked()
        _messages.value
            .filter {
                it.poolId == poolId &&
                    it.toConversationId == conversationId &&
                    it.fromConversationId != conversationId &&
                    conversationId !in it.readBy &&
                    conversationId !in it.notifiedBy &&
                    !it.failed
            }
            .sortedBy { it.createdAt }
    }

    /** 静默通知注入后标记，保证同一条消息只提示一次 */
    suspend fun markNotified(ids: Set<Uuid>, conversationId: Uuid) = mutex.withLock {
        loadLocked()
        _messages.value = _messages.value.map { message ->
            if (message.id in ids && conversationId !in message.notifiedBy) {
                message.copy(notifiedBy = message.notifiedBy + conversationId)
            } else {
                message
            }
        }
        persistLocked()
    }

    /** 标记/取消「等待接收方自动回传」；置 true 时记录等待起点 */
    suspend fun setAwaitingReply(ids: Set<Uuid>, awaiting: Boolean) = mutex.withLock {
        loadLocked()
        val now = System.currentTimeMillis()
        var changed = false
        _messages.value = _messages.value.map { message ->
            if (message.id !in ids) return@map message
            if (awaiting) {
                if (message.awaitingReply) {
                    message
                } else {
                    changed = true
                    message.copy(awaitingReply = true, awaitingSince = now)
                }
            } else {
                if (!message.awaitingReply && message.awaitingSince == null) {
                    message
                } else {
                    changed = true
                    message.copy(awaitingReply = false, awaitingSince = null)
                }
            }
        }
        if (changed) persistLocked()
    }

    /**
     * 取本会话最早的一条待回传消息；超过 30 分钟未回传的自动失效。
     * 只返回仍有资格自动回传的消息（非自动回传、未失败、无跳数/回传来源）。
     */
    suspend fun pendingReplyFor(
        conversationId: Uuid,
        timeoutMs: Long = PENDING_TIMEOUT_MS,
    ): SessionPoolMessage? = mutex.withLock {
        loadLocked()
        val now = System.currentTimeMillis()
        var changed = false
        _messages.value = _messages.value.map { message ->
            if (message.awaitingReply &&
                message.toConversationId == conversationId &&
                !message.failed &&
                now - (message.awaitingSince ?: message.createdAt) > timeoutMs
            ) {
                changed = true
                message.copy(awaitingReply = false, awaitingSince = null)
            } else {
                message
            }
        }
        if (changed) persistLocked()
        _messages.value
            .filter {
                it.awaitingReply &&
                    it.toConversationId == conversationId &&
                    !it.failed &&
                    !it.isAutoReply &&
                    it.hopCount < 1 &&
                    it.replyToMessageId == null
            }
            .minByOrNull { it.createdAt }
    }

    suspend fun markReplied(messageId: Uuid, repliedAt: Long = System.currentTimeMillis()) = mutex.withLock {
        loadLocked()
        _messages.value = _messages.value.map { message ->
            if (message.id == messageId) {
                message.copy(awaitingReply = false, awaitingSince = null, repliedAt = repliedAt)
            } else {
                message
            }
        }
        persistLocked()
    }

    /** 池删除/关闭时清掉该池所有等待回传状态 */
    suspend fun clearAwaitingForPool(poolId: Uuid) = mutex.withLock {
        loadLocked()
        _messages.value = _messages.value.map { message ->
            if (message.poolId == poolId && (message.awaitingReply || message.awaitingSince != null)) {
                message.copy(awaitingReply = false, awaitingSince = null)
            } else {
                message
            }
        }
        persistLocked()
    }

    /** 投递二次校验失败：目标已离开池等 */
    suspend fun markFailed(messageId: Uuid, reason: String) = mutex.withLock {
        loadLocked()
        _messages.value = _messages.value.map { message ->
            if (message.id == messageId) {
                message.copy(
                    failed = true,
                    failedReason = reason,
                    awaitingReply = false,
                    awaitingSince = null,
                )
            } else {
                message
            }
        }
        persistLocked()
    }

    /** 自动回传每小时熔断计数；返回 true 表示本次允许并已计数 */
    suspend fun tryRecordAutoReturn(poolId: Uuid, maxPerHour: Int = 20): Boolean = mutex.withLock {
        loadStatsLocked()
        val now = System.currentTimeMillis()
        val key = poolId.toString()
        val recent = stats.timestamps[key].orEmpty().filter { it > now - AUTO_RETURN_WINDOW_MS }
        if (recent.size >= maxPerHour) {
            stats = stats.copy(timestamps = stats.timestamps + (key to recent))
            persistStatsLocked()
            return@withLock false
        }
        stats = stats.copy(timestamps = stats.timestamps + (key to (recent + now)))
        persistStatsLocked()
        true
    }

    private fun loadLocked() {
        if (loaded) return
        loaded = true
        _messages.value = runCatching {
            if (!file.isFile) return@runCatching emptyList()
            json.decodeFromString<List<SessionPoolMessage>>(file.readText())
        }.getOrDefault(emptyList())
    }

    private fun loadStatsLocked() {
        if (statsLoaded) return
        statsLoaded = true
        stats = runCatching {
            if (!statsFile.isFile) return@runCatching AutoReturnStats()
            json.decodeFromString<AutoReturnStats>(statsFile.readText())
        }.getOrDefault(AutoReturnStats())
    }

    private suspend fun persistLocked() = withContext(Dispatchers.IO) {
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(json.encodeToString(_messages.value))
        }
    }

    private suspend fun persistStatsLocked() = withContext(Dispatchers.IO) {
        runCatching {
            statsFile.parentFile?.mkdirs()
            statsFile.writeText(json.encodeToString(stats))
        }
    }
}

/**
 * 三层决策，按这个顺序生效：系统兜底（自动回传 / 跳数 / 回传来源）> 池级强制 > 消息级参数。
 *
 * 池级只有三个 FORCED_* 值会盖过消息；[AutoReturnPolicy.NOT_FORCED] 时完全由消息自己的
 * return_to_sender / autoReturnMode 决定。
 */
sealed interface AutoReturnDecision {
    data object None : AutoReturnDecision
    data object Passive : AutoReturnDecision
    data object Active : AutoReturnDecision
}

/**
 * 决定一条池内消息要不要自动回传、以及怎么投递。
 *
 * 顺序：
 * 1. 系统兜底：自动回传、已跳过一次、或本身就是回传回复，一律不回传；
 * 2. 池级强制：[AutoReturnPolicy.FORCED_NONE] / [AutoReturnPolicy.FORCED_PASSIVE] /
 *    [AutoReturnPolicy.FORCED_ACTIVE] 直接决定结果，忽略消息级参数；
 * 3. 消息级：[AutoReturnPolicy.NOT_FORCED] 时读 return_to_sender，
 *    ON 再按 autoReturnMode 决定投递方式，OFF / DEFAULT 不回传。
 */
fun resolveAutoReturn(pool: SessionPoolConfig, message: SessionPoolMessage): AutoReturnDecision {
    if (message.isAutoReply || message.hopCount >= 1 || message.replyToMessageId != null) {
        return AutoReturnDecision.None
    }
    return when (pool.effectiveAutoReturnPolicy()) {
        AutoReturnPolicy.FORCED_NONE -> AutoReturnDecision.None
        AutoReturnPolicy.FORCED_PASSIVE -> AutoReturnDecision.Passive
        AutoReturnPolicy.FORCED_ACTIVE -> AutoReturnDecision.Active
        AutoReturnPolicy.NOT_FORCED -> when (message.returnToSender) {
            ReturnToSender.ON -> when (message.autoReturnMode) {
                AutoReturnMode.ACTIVE -> AutoReturnDecision.Active
                AutoReturnMode.PASSIVE -> AutoReturnDecision.Passive
                AutoReturnMode.INHERIT ->
                    if (message.mode == "active") AutoReturnDecision.Active
                    else AutoReturnDecision.Passive
            }
            ReturnToSender.OFF, ReturnToSender.DEFAULT -> AutoReturnDecision.None
        }
    }
}

/** 旧判定，保留给旧数据/外部调用；主流程改用 [resolveAutoReturn] */
fun shouldReturnToSender(poolEnabled: Boolean, message: SessionPoolMessage): Boolean {
    if (message.isAutoReply || message.hopCount >= 1 || message.replyToMessageId != null) return false
    return when (message.returnToSender) {
        ReturnToSender.ON -> true
        ReturnToSender.OFF -> false
        ReturnToSender.DEFAULT -> poolEnabled
    }
}

/** 当前会话所在的会话池（只算仍在池中的成员） */
fun Settings.sessionPoolOf(conversationId: Uuid): SessionPoolConfig? =
    sessionPools.firstOrNull { pool -> pool.members.any { it.conversationId == conversationId && it.active } }

fun SessionPoolConfig.memberOf(conversationId: Uuid): SessionPoolMember? =
    members.firstOrNull { it.conversationId == conversationId }

/** 一个会话暂时只能加入一个池；返回该会话是否已在其他池中 */
fun Settings.sessionPoolContains(conversationId: Uuid, exceptPoolId: Uuid? = null): Boolean =
    sessionPools.any { pool ->
        pool.id != exceptPoolId && pool.members.any { it.conversationId == conversationId && it.active }
    }
