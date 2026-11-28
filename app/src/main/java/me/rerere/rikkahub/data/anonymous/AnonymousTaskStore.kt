package me.rerere.rikkahub.data.anonymous

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.uuid.Uuid

@Serializable
enum class TaskStatus { QUEUED, RUNNING, DONE, FAILED, CANCELLED, ARCHIVED }

@Serializable
data class AnonymousTask(
    val id: Uuid = Uuid.random(),
    val hostConversationId: Uuid,
    val childConversationId: Uuid,
    val title: String = "",
    val prompt: String = "",
    val status: TaskStatus = TaskStatus.QUEUED,
    val startNodeId: Uuid? = null,
    val modelPresetId: Uuid? = null,
    val toolPresetId: Uuid? = null,
    val promptPresetId: Uuid? = null,
    val resolvedSummary: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val startedAt: Long? = null,
    val finishedAt: Long? = null,
    val result: String? = null,
    val error: String? = null,
    val reported: Boolean = false,
)

/** 匿名子代理任务记录；独立 JSON 文件，避免污染会话表。 */
class AnonymousTaskStore(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val file = File(context.filesDir, "anonymous_tasks/tasks.json")
    private val mutex = Mutex()
    private val _tasks = MutableStateFlow<List<AnonymousTask>>(emptyList())
    val tasks = _tasks.asStateFlow()
    private var loaded = false

    suspend fun ensureLoaded() = mutex.withLock { loadLocked() }

    suspend fun add(task: AnonymousTask) = mutex.withLock {
        loadLocked()
        _tasks.value = _tasks.value + task
        persistLocked()
    }

    suspend fun update(id: Uuid, transform: (AnonymousTask) -> AnonymousTask) = mutex.withLock {
        loadLocked()
        _tasks.value = _tasks.value.map { if (it.id == id) transform(it) else it }
        persistLocked()
    }

    suspend fun get(id: Uuid): AnonymousTask? = mutex.withLock {
        loadLocked()
        _tasks.value.firstOrNull { it.id == id }
    }

    suspend fun listForHost(hostId: Uuid): List<AnonymousTask> = mutex.withLock {
        loadLocked()
        _tasks.value.filter { it.hostConversationId == hostId }.sortedByDescending { it.createdAt }
    }

    suspend fun runningForChild(childId: Uuid): AnonymousTask? = mutex.withLock {
        loadLocked()
        _tasks.value.firstOrNull { it.childConversationId == childId && it.status == TaskStatus.RUNNING }
    }

    private fun loadLocked() {
        if (loaded) return
        loaded = true
        _tasks.value = runCatching {
            if (!file.isFile) return@runCatching emptyList()
            json.decodeFromString<List<AnonymousTask>>(file.readText())
        }.getOrDefault(emptyList())
    }

    private suspend fun persistLocked() = withContext(Dispatchers.IO) {
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(json.encodeToString(_tasks.value))
        }
    }
}
