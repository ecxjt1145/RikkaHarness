package me.rerere.rikkahub.data.sessionpool

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import me.rerere.rikkahub.data.datastore.SessionPoolConfig
import me.rerere.rikkahub.data.datastore.SessionPoolMember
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

/** 自动回传的投递方式：跟随原消息 / 活跃注入 / 静默存储 */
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
            if (message.id in ids && conversationId !in message.readBy) {
                message.copy(readBy = message.readBy + conversationId)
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
 * 三层决策：系统兜底（自动回传/跳数/回传来源）> 消息级覆盖 > 池级默认。
 */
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
