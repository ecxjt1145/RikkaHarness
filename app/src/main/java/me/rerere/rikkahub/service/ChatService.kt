package me.rerere.rikkahub.service

import android.app.Application
import android.util.Log
import androidx.annotation.StringRes
import androidx.core.net.toUri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.completeWith
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import me.rerere.ai.agent.AgentEvent
import me.rerere.ai.agent.AgentFinishReason
import me.rerere.ai.agent.RetryAttempt
import me.rerere.ai.agent.runAgent
import me.rerere.ai.core.MessageRole
import me.rerere.ai.provider.BuiltInTools
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.ModelAbility
import me.rerere.ai.ui.ToolApprovalState
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart
import me.rerere.ai.ui.isEmptyInputMessage
import me.rerere.common.android.Logging
import me.rerere.rikkahub.AppScope
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.ai.ChatRequestFactory
import me.rerere.rikkahub.data.ai.ChatTurnContext
import me.rerere.rikkahub.data.ai.ConversationMetaGenerator
import me.rerere.rikkahub.data.ai.MemoryConsolidationScheduler
import me.rerere.rikkahub.data.ai.TranslationHandler
import me.rerere.rikkahub.data.ai.mcp.McpManager
import me.rerere.rikkahub.data.ai.prompts.buildCompressPrompt
import me.rerere.rikkahub.data.ai.tools.InvalidMcpServerNamesException
import me.rerere.rikkahub.data.ai.tools.ChatToolFactory
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionChangeActor
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionChangeEvent
import me.rerere.rikkahub.data.ai.tools.diffusion.appended
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionLifecycleEngine
import me.rerere.rikkahub.data.ai.tools.diffusion.DiffusionRuntimeSnapshot
import me.rerere.rikkahub.data.ai.tools.diffusion.incrementDiffusionUserTurn
import me.rerere.rikkahub.data.ai.tools.shouldUseExternalWebSearch
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.datastore.getCurrentAssistant
import me.rerere.rikkahub.data.event.AppEvent
import me.rerere.rikkahub.data.event.AppEventBus
import me.rerere.rikkahub.data.files.FilesManager
import me.rerere.rikkahub.data.model.Assistant
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.data.model.ConversationConfig
import me.rerere.rikkahub.data.model.compressionRange
import me.rerere.rikkahub.data.model.legacySummaryCandidates
import me.rerere.rikkahub.data.model.baselineToolNamesBefore
import me.rerere.rikkahub.data.model.withToolChangeContext
import me.rerere.rikkahub.data.model.lastUserMessageIdBefore
import me.rerere.rikkahub.data.model.looksLikeLegacySummary
import me.rerere.rikkahub.data.model.toConversationConfig
import me.rerere.rikkahub.data.model.bindConfig
import me.rerere.rikkahub.data.model.cancelInterruptedTools
import me.rerere.rikkahub.data.model.deleteMessage
import me.rerere.rikkahub.data.model.editMessage
import me.rerere.rikkahub.data.model.effectiveDiffusionPresetIds
import me.rerere.rikkahub.data.model.fillModelSnapshots
import me.rerere.rikkahub.data.model.fork
import me.rerere.rikkahub.data.model.getAssistantOf
import me.rerere.rikkahub.data.model.getChatModelOf
import me.rerere.rikkahub.data.model.getStoredAssistantOf
import me.rerere.rikkahub.data.model.insertContextCheckpoint
import me.rerere.rikkahub.data.model.isAwaitingToolApproval
import me.rerere.rikkahub.data.model.lastContextTokens
import me.rerere.rikkahub.data.model.localFileUrls
import me.rerere.rikkahub.data.model.replaceUserRegexes
import me.rerere.rikkahub.data.model.selectBranch
import me.rerere.rikkahub.data.model.toMessageNode
import me.rerere.rikkahub.data.model.withAssistantUpdate
import me.rerere.rikkahub.data.model.withNodeFavorite
import me.rerere.rikkahub.data.model.withToolApproval
import me.rerere.rikkahub.data.model.withTranslation
import me.rerere.rikkahub.data.model.withoutConversationFields
import me.rerere.rikkahub.data.model.withoutUnresumableToolCalls
import me.rerere.rikkahub.data.repository.ConversationRepository
import me.rerere.rikkahub.data.repository.FolderRepository
import me.rerere.rikkahub.data.anonymous.AnonymousTask
import me.rerere.rikkahub.data.anonymous.AnonymousTaskStore
import me.rerere.rikkahub.data.anonymous.AnonymousResolvedConfig
import me.rerere.rikkahub.data.anonymous.TaskStatus
import me.rerere.rikkahub.data.sessionpool.AutoReturnDecision
import me.rerere.rikkahub.data.sessionpool.AutoReturnMode
import me.rerere.rikkahub.data.sessionpool.AutoReturnPolicy
import me.rerere.rikkahub.data.sessionpool.ReturnToSender
import me.rerere.rikkahub.data.sessionpool.SessionPoolMessage
import me.rerere.rikkahub.data.sessionpool.SessionPoolStore
import me.rerere.rikkahub.data.sessionpool.memberOf
import me.rerere.rikkahub.data.datastore.SilentNotifyBehavior
import me.rerere.rikkahub.data.datastore.effectiveAutoReturnPolicy
import me.rerere.rikkahub.data.datastore.effectiveSilentNotifyBehavior
import me.rerere.rikkahub.data.sessionpool.resolveAutoReturn
import me.rerere.rikkahub.data.sessionpool.sessionPoolOf
import me.rerere.rikkahub.web.BadRequestException
import me.rerere.rikkahub.web.NotFoundException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.uuid.Uuid
import me.rerere.rikkahub.data.ai.mcp.McpExposure

private const val TAG = "ChatService"
private const val MAX_SESSION_POOL_NOTICE_QUEUE = 5

data class ChatError(
    val id: Uuid = Uuid.random(),
    val title: String? = null,
    val error: Throwable,
    val conversationId: Uuid? = null,
    val timestamp: Long = System.currentTimeMillis(),
    val solution: ChatErrorSolution? = null,
)

enum class ChatErrorSolution {
    CheckFastModelSettings,
}

class ChatService(
    private val context: Application,
    private val appScope: AppScope,
    private val appEventBus: AppEventBus,
    private val settingsStore: SettingsStore,
    private val conversationRepo: ConversationRepository,
    private val requestFactory: ChatRequestFactory,
    private val memoryConsolidationScheduler: MemoryConsolidationScheduler,
    private val translationHandler: TranslationHandler,
    private val metaGenerator: ConversationMetaGenerator,
    val mcpManager: McpManager,
    private val filesManager: FilesManager,
    private val folderRepository: FolderRepository,
    private val backgroundShellManager: BackgroundShellManager,
    private val sessionPoolStore: SessionPoolStore,
    private val anonymousTaskStore: AnonymousTaskStore,
    private val chatToolFactory: ChatToolFactory,
) {
    /** 每个会话最近一次插入「静默通知卡」的时间，同一分钟最多插一张，防刷屏 */
    private val sessionPoolNoticeThrottle = mutableMapOf<Uuid, Long>()
    /** 一次 agent 运行发给模型的消息，和回复要写进的节点 */
    private class ReplyTarget(val history: List<UIMessage>, val nodeId: Uuid) {
        /** 接着已有的助手消息写时是它的 id，新开回复时为空 */
        val continuedMessageId: Uuid? get() = history.lastOrNull()?.takeIf { it.role == MessageRole.ASSISTANT }?.id
    }

    private fun replyTargetOf(conversation: Conversation, regenerateNodeId: Uuid?): ReplyTarget {
        val nodes = conversation.messageNodes
        val history = if (regenerateNodeId != null) {
            val index = nodes.indexOfFirst { it.id == regenerateNodeId }
            check(index != -1) { "Message node $regenerateNodeId not found" }
            conversation.currentMessages.take(index)
        } else {
            conversation.currentMessages
        }
        val nodeId = when {
            history.lastOrNull()?.role == MessageRole.ASSISTANT -> nodes[history.lastIndex].id
            regenerateNodeId != null -> regenerateNodeId
            else -> Uuid.random()
        }
        return ReplyTarget(history, nodeId)
    }

    /** 一轮生成的结果 */
    private sealed interface TurnResult {
        data class Finished(val reason: AgentFinishReason) : TurnResult

        /** 没能完成：错误已经报告给用户，消息队列也已暂停 */
        data object Failed : TurnResult
    }

    private val conversationStore = object : ConversationStore {
        override suspend fun prepareWrite(): (Conversation) -> Conversation {
            // 会话落库即视为开始，此时把助手的配置固定到会话上
            val settings = settingsStore.awaitLoaded()
            return { it.bindConfig(settings).fillModelSnapshots(settings) }
        }

        override suspend fun write(previous: Conversation?, current: Conversation) {
            if (previous == null && !conversationRepo.existsConversationById(current.id)) {
                conversationRepo.insertConversation(current)
            } else {
                conversationRepo.updateConversation(current)
            }
            if (previous != null && previous.messageNodes !== current.messageNodes) {
                withContext(Dispatchers.IO) { deleteUnreferencedFiles(previous, current) }
                val currentNodeIds = current.messageNodes.mapTo(HashSet()) { it.id }
                val removedNodeIds = previous.messageNodes.map { it.id }.filterNot { it in currentNodeIds }
                if (removedNodeIds.isNotEmpty()) conversationRepo.deleteNodeFavorites(current.id, removedNodeIds)
            }
        }
    }

    private val sessionManager = ConversationSessionManager(
        scope = appScope,
        store = conversationStore,
        createInitialConversation = { id ->
            Conversation.ofId(id, assistantId = settingsStore.settingsFlow.value.getCurrentAssistant().id)
        },
        onGenerationFinished = ::onSessionGenerationFinished,
        onSessionRemoved = memoryConsolidationScheduler::onConversationLeft,
    )

    // 错误状态
    private val _errors = MutableStateFlow<List<ChatError>>(emptyList())
    val errors: StateFlow<List<ChatError>> = _errors.asStateFlow()

    /** 临时诊断：把聊天启动失败堆栈写到应用私有文件，便于无 UI 调试。 */
    private fun recordChatError(stage: String, error: Throwable) {
        ChatDebugLog.log(context, "ChatService $stage failed", error)
    }

    fun addError(
        error: Throwable,
        conversationId: Uuid? = null,
        title: String? = null,
        solution: ChatErrorSolution? = null,
    ) {
        if (error is CancellationException) return
        _errors.update {
            it + ChatError(title = title, error = error, conversationId = conversationId, solution = solution)
        }
    }

    fun dismissError(id: Uuid) {
        _errors.update { list -> list.filter { it.id != id } }
    }

    fun clearAllErrors() {
        _errors.value = emptyList()
    }

    // 生成完成流
    private val _generationDoneFlow = MutableSharedFlow<Uuid>()
    val generationDoneFlow: SharedFlow<Uuid> = _generationDoneFlow.asSharedFlow()

    fun cleanup() = runCatching { sessionManager.cleanup() }

    init {
        appScope.launch {
            backgroundShellManager.noticeEvents.collect { event ->
                when (event) {
                    is BackgroundShellNoticeEvent.Posted -> postNotice(event.conversationId, event.key, event.notice)
                    is BackgroundShellNoticeEvent.Withdrawn ->
                        sessionManager.get(event.conversationId)?.inbox?.withdraw(event.key)
                }
            }
        }
    }

    private fun onSessionGenerationFinished(session: ConversationSession, cause: Throwable?) {
        // 取消只来自停止（已自行暂停）或删除，这里再暂停会盖掉停止后用户发送时恢复的队列
        if (cause != null && cause !is CancellationException) session.inbox.pause()
        if (session.state.value.isAwaitingToolApproval) {
            session.inbox.failReplyWaiters(context.getString(R.string.chat_page_voice_tool_approval))
        }
        appScope.launch {
            // 匿名子代理任务先于会话池回传处理，避免池策略影响子代理结果
            if (cause == null) {
                runCatching { tryFinishAnonymousTask(session) }
            } else {
                runCatching { tryFailAnonymousTask(session, cause) }
            }
            // 先压缩再处理收件箱：压缩任务结束时会再回到这里
            if (cause == null && launchAutoCompressIfNeeded(session) != null) return@launch
            if (cause == null) {
                tryAutoReturn(session)
            } else {
                session.lastFinishReason = null
                tryReportError(session, cause)
            }
            dispatchInbox(session.id)
        }
    }

    /**
     * 接收方 turn 正常结束后，把最终文本自动投回发起方（会话池自动回传）。
     * 三层决策已由 shouldReturnToSender 实现；这里额外做 finishReason、空文本、
     * 目标离开池与每小时熔断校验。
     */
    private suspend fun tryAutoReturn(session: ConversationSession) {
        val reason = session.lastFinishReason
        session.lastFinishReason = null
        if (reason != AgentFinishReason.Completed) return

        val pending = sessionPoolStore.pendingReplyFor(session.id) ?: return
        // 先把等待标记清掉：无论发不发回传、失败与否，都不能让这条 pending 挂在下一轮
        sessionPoolStore.setAwaitingReply(setOf(pending.id), false)
        val settings = settingsStore.awaitLoaded()
        val pool = settings.sessionPools.firstOrNull { it.id == pending.poolId } ?: run {
            sessionPoolStore.markFailed(pending.id, "pool_deleted")
            return
        }
        val decision = resolveAutoReturn(pool, pending)
        if (decision == AutoReturnDecision.None) return
        // 目标会话必须仍在该池中且未离开
        val sender = pool.members.firstOrNull {
            it.conversationId == pending.fromConversationId && it.active
        }
        if (sender == null) {
            sessionPoolStore.markFailed(pending.id, "sender_left_pool")
            return
        }
        val me = pool.memberOf(session.id) ?: run {
            sessionPoolStore.markFailed(pending.id, "receiver_left_pool")
            return
        }
        val content = pickAutoReturnContent(session.state.value.currentMessages)
        if (content == null) {
            // 没有可回传的最终文本：放弃，避免把半成品送回去
            sessionPoolStore.setAwaitingReply(setOf(pending.id), false)
            return
        }
        // 每小时熔断：超过上限自动关闭该池的自动回传，避免失控烧额度
        if (!sessionPoolStore.tryRecordAutoReturn(pool.id)) {
            settingsStore.update { latest ->
                latest.copy(
                    sessionPools = latest.sessionPools.map { p ->
                        if (p.id == pool.id) {
                            // 熔断表示「停止回传」：用强制关闭，而不是不强制，
                            // 否则消息级 return_to_sender=on 还能继续触发
                            p.copy(autoReturnEnabled = false, autoReturnPolicy = AutoReturnPolicy.FORCED_NONE)
                        } else p
                    }
                )
            }
            Log.w(TAG, "auto-return hourly limit reached for pool=${pool.id}, disabled")
            sessionPoolStore.setAwaitingReply(setOf(pending.id), false)
            return
        }

        // 回传方式只由池级策略决定，消息级参数不再参与
        val replyMode = when (decision) {
            AutoReturnDecision.Active -> "active"
            AutoReturnDecision.Passive -> "passive"
            AutoReturnDecision.None -> return
        }

        val reply = SessionPoolMessage(
            poolId = pool.id,
            fromConversationId = session.id,
            fromTag = me.tag,
            toConversationId = pending.fromConversationId,
            toTag = pending.fromTag,
            content = content,
            mode = replyMode,
            returnToSender = ReturnToSender.OFF,
            isAutoReply = true,
            hopCount = pending.hopCount + 1,
            replyToMessageId = pending.id,
        )
        if (reply.hopCount > 1) {
            Log.w(TAG, "auto-return hop limit reached, dropping message=${pending.id}")
            sessionPoolStore.setAwaitingReply(setOf(pending.id), false)
            return
        }
        sessionPoolStore.append(reply)
        sessionPoolStore.markReplied(pending.id)

        when (reply.mode) {
            "active" -> {
                val posted = runCatching {
                    postSessionPoolNotice(
                        conversationId = reply.toConversationId,
                        key = "session_pool_auto:${reply.id}",
                        notice = UIMessagePart.Notice(
                            title = "Session pool · Auto return · ${reply.fromTag}",
                            text = "Auto return from session '${reply.fromTag}' in pool '${pool.name}':\n\n$content",
                        ),
                    )
                }.getOrDefault(false)
                if (!posted) {
                    Log.w(TAG, "auto-return notice queue full, reply kept passive message=${reply.id}")
                }
            }

            "passive" -> when (pool.effectiveSilentNotifyBehavior()) {
                SilentNotifyBehavior.SILENT -> Unit // 真·静默，发起方需自己 query/receive

                SilentNotifyBehavior.NOTICE -> {
                    runCatching {
                        insertSessionPoolNotice(
                            conversationId = reply.toConversationId,
                            notice = UIMessagePart.Notice(
                                title = "Session pool · 静默回传 · ${reply.fromTag}",
                                text = "${reply.content.take(200)}\n（完整内容请调用 session_pool_receive）",
                            ),
                        )
                    }.onFailure { Log.w(TAG, "insert silent-return notice failed", it) }
                }

                SilentNotifyBehavior.ACTIVE -> {
                    runCatching {
                        postSessionPoolNotice(
                            conversationId = reply.toConversationId,
                            key = "session_pool_auto:${reply.id}",
                            notice = UIMessagePart.Notice(
                                title = "Session pool · 静默回传 · ${reply.fromTag}",
                                text = "来自会话 '${reply.fromTag}' 的静默回传：\n\n${reply.content}",
                            ),
                        )
                    }.onFailure { Log.w(TAG, "post silent-return notice failed", it) }
                }
            }
        }
    }

    /**
     * 接收端 turn 失败时，把错误作为一条特殊消息回传给等待中的发起端。
     * 独立于 autoReturn；受每小时熔断限制，且绝不二次回传。
     */
    private suspend fun tryReportError(session: ConversationSession, cause: Throwable) {
        if (cause is CancellationException) return
        val pending = sessionPoolStore.pendingReplyFor(session.id) ?: return
        sessionPoolStore.setAwaitingReply(setOf(pending.id), false)
        val settings = settingsStore.awaitLoaded()
        val pool = settings.sessionPools.firstOrNull { it.id == pending.poolId } ?: run {
            sessionPoolStore.markFailed(pending.id, "pool_deleted")
            return
        }
        val me = pool.memberOf(session.id) ?: run {
            sessionPoolStore.markFailed(pending.id, "receiver_left_pool")
            return
        }
        val reason = cause.message?.take(300)?.takeIf { it.isNotBlank() }
            ?: cause::class.simpleName
            ?: "Unknown error"
        val errorMode = when (pool.effectiveAutoReturnPolicy()) {
            AutoReturnPolicy.FORCED_ACTIVE -> "active"
            else -> "passive" // FORCED_NONE / FORCED_PASSIVE / NOT_FORCED 都静默送达，不拉起对方
        }
        if (!sessionPoolStore.tryRecordAutoReturn(pool.id)) {
            sessionPoolStore.markFailed(pending.id, "error_report_hourly_limit")
            return
        }
        // 先标记失败，避免 pendingReplyFor 再次选中这条
        sessionPoolStore.markFailed(pending.id, reason)
        val errorMessage = SessionPoolMessage(
            poolId = pool.id,
            fromConversationId = session.id,
            fromTag = me.tag,
            toConversationId = pending.fromConversationId,
            toTag = pending.fromTag,
            content = "【处理失败】$reason",
            mode = errorMode,
            returnToSender = ReturnToSender.OFF,
            isErrorReport = true,
            hopCount = pending.hopCount + 1,
            replyToMessageId = pending.id,
        )
        if (errorMessage.hopCount > 1) return
        sessionPoolStore.append(errorMessage)
        if (errorMessage.mode == "active") {
            runCatching {
                postSessionPoolNotice(
                    conversationId = errorMessage.toConversationId,
                    key = "session_pool_error:${errorMessage.id}",
                    notice = UIMessagePart.Notice(
                        title = "Session pool · Error · ${errorMessage.fromTag}",
                        text = "会话池「${pool.name}」处理失败：\n\n$reason",
                    ),
                )
            }
        }
    }

    /** 只取最终 assistant 的 Text parts；最后一条为空时向前找最近一条非空文本。 */
    private fun pickAutoReturnContent(messages: List<UIMessage>): String? {
        fun textOf(message: UIMessage): String = message.parts
            .filterIsInstance<UIMessagePart.Text>()
            .joinToString("\n") { it.text }
            .trim()

        val assistants = messages.filter { it.role == MessageRole.ASSISTANT }
        assistants.lastOrNull()?.let { last ->
            textOf(last).takeIf { it.isNotBlank() }?.let { return it }
        }
        return assistants.asReversed()
            .mapNotNull { message -> textOf(message).takeIf { it.isNotBlank() } }
            .firstOrNull()
    }

    // 保留 UI/Web 的入口，生命周期和状态查询统一交给 SessionManager。
    fun addConversationReference(conversationId: Uuid) {
        sessionManager.acquire(conversationId)
    }

    fun removeConversationReference(conversationId: Uuid) {
        sessionManager.release(conversationId)
    }

    fun getConversationFlow(conversationId: Uuid): StateFlow<Conversation> =
        sessionManager.getConversationFlow(conversationId)

    /** 会话的最新内容：已加载的以内存为准，否则读数据库 */
    suspend fun getConversation(conversationId: Uuid): Conversation? =
        sessionManager.get(conversationId)?.takeIf { it.isInitialized }?.state?.value
            ?: conversationRepo.getConversationById(conversationId)

    fun getGenerationJobStateFlow(conversationId: Uuid): Flow<Job?> =
        sessionManager.getGenerationJobStateFlow(conversationId)

    fun getProcessingStatusFlow(conversationId: Uuid): StateFlow<String?> =
        sessionManager.getProcessingStatusFlow(conversationId)

    fun getReplyMessageIdFlow(conversationId: Uuid): StateFlow<Uuid?> =
        sessionManager.getReplyMessageIdFlow(conversationId)

    fun getGenerationStartedAtFlow(conversationId: Uuid): StateFlow<Long?> =
        sessionManager.getGenerationStartedAtFlow(conversationId)

    fun getConversationJobs(): Flow<Map<Uuid, Job?>> = sessionManager.getConversationJobs()

    /** 任务槽里的任务在做什么，槽空着时是 null */
    fun getActivityFlow(conversationId: Uuid): Flow<SessionActivity?> =
        sessionManager.getActivityFlow(conversationId)

    private fun launchGenerationJob(
        conversationId: Uuid,
        keepAliveInBackground: Boolean = true,
        activity: SessionActivity = SessionActivity.Generating,
        block: suspend () -> Unit,
    ): Job {
        if (!keepAliveInBackground) return appScope.launch(start = CoroutineStart.LAZY) { block() }

        return appScope.launch(start = CoroutineStart.LAZY) {
            val generationId = Uuid.random()
            val foregroundStarted = ChatGenerationForegroundService.acquire(
                context = context,
                generationId = generationId,
                conversationId = conversationId,
                activity = activity,
            )
            try {
                block()
            } finally {
                if (foregroundStarted) {
                    ChatGenerationForegroundService.release(context, generationId)
                }
            }
        }
    }

    // ---- 初始化对话 ----

    suspend fun initializeConversation(conversationId: Uuid) {
        withLoadedSession(conversationId) { session ->
            settingsStore.selectAssistant(session.state.value.assistantId)
        }
    }

    private suspend fun ensureInitialized(session: ConversationSession) {
        session.initialize(
            load = { loadConversation(session.id) },
            create = { newConversation(session.id) },
        )
    }

    /** 持有会话引用并确保已加载后执行 [block]；[createIfMissing] 为 false 时数据库里没有就抛 NotFoundException */
    private suspend fun <T> withLoadedSession(
        conversationId: Uuid,
        createIfMissing: Boolean = true,
        block: suspend (ConversationSession) -> T,
    ): T = sessionManager.withSession(conversationId) { session ->
        session.initialize(
            load = { loadConversation(conversationId) },
            create = {
                if (!createIfMissing) throw NotFoundException("Conversation not found")
                newConversation(conversationId)
            },
        )
        block(session)
    }

    // 新建对话, 并添加预设消息
    private suspend fun newConversation(conversationId: Uuid): Conversation {
        val assistant = settingsStore.awaitLoaded().getCurrentAssistant()
        return Conversation.ofId(
            id = conversationId,
            assistantId = assistant.id,
            newConversation = true
        ).updateCurrentMessages(assistant.presetMessages)
    }

    /**
     * 创建匿名子会话：基线取宿主所属助手，但模型、工具、提示词和生成参数
     * 全部使用已解析的宿主级快照，不写主题/文件夹。
     */
    suspend fun newAnonymousConversation(
        host: Conversation,
        title: String,
        resolved: AnonymousResolvedConfig,
    ): Conversation {
        val settings = settingsStore.awaitLoaded()
        val base = settings.assistants.firstOrNull { it.id == host.assistantId }
            ?: throw IllegalStateException("Host assistant not found")
        val child = Conversation.ofId(
            id = Uuid.random(),
            assistantId = base.id,
            newConversation = true,
        ).copy(
            title = title,
            parentId = host.id,
            isAnonymous = true,
            config = base.toConversationConfig().copy(
                chatModelId = resolved.modelId,
                reasoningLevel = resolved.reasoningLevel,
                enableWebSearch = resolved.enableWebSearch,
                mcpServers = resolved.mcpServers,
                hiddenMcpServers = emptySet(),
                mcpToolExposure = resolved.mcpToolExposure,
                localTools = resolved.localTools,
                hiddenLocalTools = emptyList(),
                enabledSkills = resolved.skills,
                hiddenSkills = emptySet(),
                // 解析出的技能列表就是子会话的全部技能：不继承宿主的分类三态和显式关闭
                disabledSkills = emptySet(),
                disabledSkillCategories = emptySet(),
                systemPromptOverride = resolved.systemPrompt,
                temperatureOverride = resolved.temperature,
                topPOverride = resolved.topP,
                streamOutputOverride = resolved.streamOutput,
                contextMessageLimitOverride = resolved.contextMessageLimit,
                customModeEnabled = true,
            ),
        ).updateCurrentMessages(base.presetMessages)
        conversationRepo.insertConversation(child)
        return child
    }

    /**
     * 匿名子代理任务完成：只取本任务起始节点之后的 assistant 文本，写进任务记录。
     *
     * 刻意不往宿主会话插任何消息：宿主和用户共用同一条消息流，插进去会和用户的输入混在一起，
     * 还会在宿主正在跑的那一轮里被读到，看起来像是被主动拉起的。
     * 宿主想知道结果，只能自己调 anonymous_list / anonymous_result。
     */
    private suspend fun tryFinishAnonymousTask(session: ConversationSession) {
        val task = anonymousTaskStore.runningForChild(session.id) ?: return
        val reason = session.lastFinishReason
        // AwaitingApproval / Paused 之后这一轮还会继续跑，保持 RUNNING 是对的；
        // Completed / StepLimitReached 都已经结束，必须给出结论，否则任务永远卡在 RUNNING。
        val finished = reason == AgentFinishReason.Completed ||
            reason == AgentFinishReason.StepLimitReached
        if (!finished) return
        val content = pickAnonymousResult(session.state.value, task.startNodeId)
        if (content == null) {
            // 子代理只调了工具、或者停在工具阶段，没有产出任何正文：
            // 不能就这么返回，否则任务永远停在 RUNNING，列表一直显示「运行中」。
            // 标记失败，宿主轮询 anonymous_list 时能看到状态和原因。
            val error = if (reason == AgentFinishReason.StepLimitReached) {
                "子代理达到步数上限，没有产生文本输出"
            } else {
                "子代理没有产生文本输出"
            }
            anonymousTaskStore.update(task.id) {
                it.copy(status = TaskStatus.FAILED, error = error, finishedAt = System.currentTimeMillis())
            }
            return
        }
        anonymousTaskStore.update(task.id) {
            it.copy(status = TaskStatus.DONE, result = content, finishedAt = System.currentTimeMillis())
        }
    }

    /** 匿名子代理失败/取消：只记录状态，同样不往宿主会话插消息。 */
    private suspend fun tryFailAnonymousTask(session: ConversationSession, cause: Throwable) {
        val task = anonymousTaskStore.runningForChild(session.id) ?: return
        val status = if (cause is CancellationException) TaskStatus.CANCELLED else TaskStatus.FAILED
        val error = cause.message?.take(300)?.takeIf { it.isNotBlank() } ?: cause::class.simpleName
        anonymousTaskStore.update(task.id) {
            it.copy(status = status, error = error, finishedAt = System.currentTimeMillis())
        }
    }

    private fun pickAnonymousResult(conversation: Conversation, startNodeId: Uuid?): String? {
        val nodes = conversation.messageNodes
        val startIndex = startNodeId?.let { id -> nodes.indexOfFirst { it.id == id } } ?: -1
        // 预设消息为空时创建任务拿不到 startNodeId；此时从最后一条 USER 消息之后取，
        // 避免把预设消息或 prompt 自己带进结果。
        val effectiveStart = if (startIndex >= 0) {
            startIndex
        } else {
            nodes.indexOfLast { it.role == MessageRole.USER }
        }
        val slice = if (effectiveStart >= 0) nodes.drop(effectiveStart + 1) else nodes
        fun textOf(node: me.rerere.rikkahub.data.model.MessageNode): String =
            node.messages.getOrNull(node.selectIndex)?.parts
                ?.filterIsInstance<UIMessagePart.Text>()
                ?.joinToString("\n") { it.text }
                ?.trim()
                .orEmpty()
        return slice.asReversed()
            .mapNotNull { node ->
                node.messages.getOrNull(node.selectIndex)
                    ?.takeIf { it.role == MessageRole.ASSISTANT }
                    ?.let { textOf(node).takeIf { text -> text.isNotBlank() } }
            }
            .firstOrNull()
    }


    /** 匿名子会话的自定义模式配置；走会话 session，避免生成中内存状态和数据库互相覆盖。 */
    suspend fun updateAnonymousConfig(
        conversationId: Uuid,
        update: (ConversationConfig) -> ConversationConfig,
    ) {
        withLoadedSession(conversationId) { session ->
            session.updateMetadata(
                transform = { conversation ->
                    val config = conversation.config ?: return@updateMetadata conversation
                    conversation.copy(config = update(config))
                },
                persist = conversationRepo::updateConversationConfig,
            )
        }
    }

    // 引入会话配置之前创建的会话没有固定配置，加载时按助手当前的值补上，之后不再随助手变化。
    private suspend fun loadConversation(conversationId: Uuid): Conversation? {
        val conversation = conversationRepo.getConversationById(conversationId) ?: return null
        // settingsFlow 在启动初期还是占位值，固定配置必须基于真实设置
        val bound = conversation.bindConfig(settingsStore.awaitLoaded())
        if (bound !== conversation) conversationRepo.updateConversationConfig(bound)
        return bound
    }

    /**
     * 加载会话后在最新状态上修改并落库。
     * 删除消息或切换分支也可能解除工具审批阻塞，落库后重新检查队列。
     */
    private suspend fun mutate(conversationId: Uuid, transform: (Conversation) -> Conversation): Conversation =
        withLoadedSession(conversationId) { session ->
            session.update(transform)
            session.flush().also { dispatchInbox(conversationId) }
        }

    // 只删上次落库时引用、这次落库不再引用的文件；只在内存里出现过的文件宁可漏删也不误删
    private fun deleteUnreferencedFiles(previous: Conversation, current: Conversation) {
        val session = sessionManager.get(current.id)
        val queuedFiles = (session?.inbox?.state?.value?.messages.orEmpty() +
            listOfNotNull(session?.submittingMessage))
            .flatMap { it.parts }.localFileUrls().map { it.toUri() }
        val retainedFiles = (current.files + queuedFiles).toSet()
        val deletedFiles = previous.files.filter { it !in retainedFiles }
        if (deletedFiles.isNotEmpty()) {
            filesManager.deleteChatFiles(deletedFiles)
            Log.w(TAG, "deleteUnreferencedFiles: $deletedFiles")
        }
    }

    // ---- 发送消息 ----

    fun getInboxFlow(conversationId: Uuid): StateFlow<InboxState> =
        sessionManager.getInboxFlow(conversationId)

    /** 删除收件箱里的一项：用户输入连同只被它引用的附件一起删，通知直接丢弃 */
    fun removeInboxItem(conversationId: Uuid, itemId: Uuid) {
        (sessionManager.get(conversationId)?.inbox?.remove(itemId) as? QueuedMessage)
            ?.let(::cleanupQueuedAttachments)
        dispatchInbox(conversationId)
    }

    fun beginEditQueuedMessage(conversationId: Uuid, messageId: Uuid): QueuedMessage? =
        sessionManager.get(conversationId)?.inbox?.beginEdit(messageId)

    fun finishEditQueuedMessage(
        conversationId: Uuid,
        messageId: Uuid,
        parts: List<UIMessagePart>? = null
    ) {
        sessionManager.get(conversationId)?.inbox?.finishEdit(messageId, parts)
            ?.let(::cleanupQueuedAttachments)
        dispatchInbox(conversationId)
    }

    private fun cleanupQueuedAttachments(previous: QueuedMessage) {
        val candidates = previous.parts.localFileUrls()
        if (candidates.isEmpty()) return
        appScope.launch {
            try {
                // 未打开的会话及未选中的分支也可能引用同一附件。
                val persistedReferences =
                    candidates.filter { conversationRepo.hasFileReference(it) }.toSet()
                // 数据库查询挂起期间队列可能已推进，删除前重新读取内存引用。
                val currentSessions = sessionManager.snapshot()
                val unusedFiles = unreferencedQueuedAttachmentUrls(
                    previous = previous,
                    conversations = currentSessions.map { it.state.value },
                    pendingMessages = currentSessions.flatMap {
                        it.inbox.state.value.messages + listOfNotNull(it.submittingMessage)
                    },
                ) - persistedReferences
                if (unusedFiles.isNotEmpty()) {
                    filesManager.deleteChatFiles(unusedFiles.map { it.toUri() })
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                // 无法确认引用时保留文件，避免误删。
                Log.w(TAG, "Failed to clean queued attachments", e)
            }
        }
    }

    fun resumeInbox(conversationId: Uuid) {
        sessionManager.get(conversationId)?.inbox?.resume()
        dispatchInbox(conversationId)
    }

    fun sendMessage(conversationId: Uuid, content: List<UIMessagePart>, answer: Boolean = true) {
        if (content.isEmptyInputMessage()) return
        val session = sessionManager.getOrCreate(conversationId)
        synchronized(session) {
            // 没有排队的用户输入时，新消息就是用户要继续的意思；等待中的通知跟着这一轮发出
            if (session.inbox.state.value.messages.isEmpty()) session.inbox.resume()
            session.inbox.enqueue(content, answer)
            dispatchInbox(conversationId)
        }
    }

    /**
     * 发送一条消息并等待它作为 USER 节点落进会话状态，返回该节点 id。
     *
     * 匿名子代理需要在任务记录里标记 prompt 的起始节点，但 [sendMessage] 是异步的；
     * 这里只等用户消息节点出现，不等待整轮生成，因此不会把异步子代理变成同步调用。
     */
    suspend fun sendMessageAndAwaitUserNode(
        conversationId: Uuid,
        content: List<UIMessagePart>,
        answer: Boolean = true,
    ): Uuid? {
        val session = sessionManager.getOrCreate(conversationId)
        session.initialize(
            load = { loadConversation(conversationId) },
            create = { throw NotFoundException("Conversation not found") },
        )
        val baseline = session.state.value.messageNodes.size
        sendMessage(conversationId, content, answer)
        var nodeId: Uuid? = null
        withTimeoutOrNull(5_000) {
            while (nodeId == null) {
                val node = session.state.value.messageNodes.getOrNull(baseline)
                if (node?.role == MessageRole.USER) {
                    nodeId = node.id
                } else {
                    delay(20)
                }
            }
        }
        return nodeId
    }

    /** Enqueue immediately; the result belongs to this item even after edits or later turns. */
    fun enqueueVoiceMessage(conversationId: Uuid, text: String): Deferred<String?> {
        val session = sessionManager.getOrCreate(conversationId)
        val reply = CompletableDeferred<String?>()
        synchronized(session) {
            check(text.isNotBlank()) { context.getString(R.string.chat_page_voice_empty) }
            check(!session.inbox.state.value.paused || session.inbox.state.value.messages.isEmpty()) {
                context.getString(R.string.chat_page_voice_resume_queue)
            }
            check(!session.state.value.isAwaitingToolApproval) {
                context.getString(R.string.chat_page_voice_tools_before_resume)
            }
            if (session.inbox.state.value.messages.isEmpty()) session.inbox.resume()
            session.inbox.enqueue(listOf(UIMessagePart.Text(text)), reply = reply)
            dispatchInbox(conversationId)
        }
        return reply
    }

    /**
     * 放入一条运行时通知，例如后台命令结束。
     * 正在生成时这一轮在下一步请求模型前取走；空闲时主动开一轮，不用等用户再发消息。
     */
    fun postNotice(conversationId: Uuid, key: String, notice: UIMessagePart.Notice) {
        sessionManager.getOrCreate(conversationId).inbox.post(key, notice)
        dispatchInbox(conversationId)
    }

    /**
     * 把会话池通知作为一条真正的 USER 消息落库，不触发模型生成（NOTICE 档）。
     * 只对已存在的会话生效，避免在会话列表里造出空会话；同一分钟最多插一张。
     */
    suspend fun insertSessionPoolNotice(
        conversationId: Uuid,
        notice: UIMessagePart.Notice,
        throttleMs: Long = 60_000L,
    ): Boolean {
        val now = System.currentTimeMillis()
        synchronized(sessionPoolNoticeThrottle) {
            val last = sessionPoolNoticeThrottle[conversationId] ?: 0L
            if (now - last < throttleMs) return false
            sessionPoolNoticeThrottle[conversationId] = now
        }
        val session = sessionManager.getOrCreate(conversationId)
        try {
            session.initialize(
                load = { loadConversation(conversationId) },
                create = { throw NotFoundException("Conversation not found") },
            )
        } catch (e: NotFoundException) {
            return false
        }
        session.update { it.copy(messageNodes = it.messageNodes + listOf(notice).toNoticeNode()) }
        session.flush()
        return true
    }

    /**
     * 会话池消息专用通知入口：收件箱里积压的通知过多时拒绝投递（保持 passive），
     * 防止 auto-return / active 消息无限堆积。返回 false 表示未注入。
     */
    fun postSessionPoolNotice(conversationId: Uuid, key: String, notice: UIMessagePart.Notice): Boolean {
        val session = sessionManager.getOrCreate(conversationId)
        if (session.inbox.state.value.notices.size >= MAX_SESSION_POOL_NOTICE_QUEUE) {
            Log.w(TAG, "session pool notice queue full for conversation=$conversationId, keep passive")
            return false
        }
        session.inbox.post(key, notice)
        dispatchInbox(conversationId)
        return true
    }

    /** 会话空闲时从收件箱开始下一轮：先发用户输入，只剩通知时单独开一轮 */
    private fun dispatchInbox(conversationId: Uuid): Job? {
        val session = sessionManager.get(conversationId) ?: return null
        synchronized(session) {
            if (!session.canStartNextTurn) return null
            return when (val next = session.inbox.takeNext() ?: return null) {
                is InboxTurn.Message -> {
                    session.submittingMessage = next.message
                    sendQueuedMessage(session, next.message)
                }

                InboxTurn.Notices -> sendQueuedNotices(session)
            }
        }
    }

    private fun sendQueuedMessage(session: ConversationSession, queued: QueuedMessage): Job {
        ChatDebugLog.log(context, "sendQueuedMessage start conversation=${session.id} answer=${queued.answer} parts=${queued.parts.size}")
        val conversationId = session.id
        // 新消息开始初始化前就清掉旧回复，初始化失败或任务启动前取消也不能留下旧预览。
        session.replyMessageId.value = null
        val job = launchGenerationJob(
            conversationId = conversationId,
            keepAliveInBackground = queued.answer,
        ) {
            try {
                ensureInitialized(session)
                finishInterruptedPendingTools(session)

                val settings = settingsStore.awaitLoaded()
                val assistant = settings.getStoredAssistantOf(session.state.value)
                val processedContent = queued.parts.replaceUserRegexes(assistant)

                // 添加消息到列表
                val previousIds = session.state.value.currentMessages.mapTo(HashSet()) { it.id }
                // 等待中的通知存成用户消息之前的节点：写进回复的话，重新生成时就丢了。
                // 不回复时留在收件箱，这一轮结束后单独开一轮
                val notices = if (queued.answer) session.inbox.takeNotices() else emptyList()
                session.update { latest ->
                    val withTurn = if (latest.isAnonymous) latest else latest.incrementDiffusionUserTurn(settings)
                    withTurn.copy(
                        messageNodes = withTurn.messageNodes +
                            listOfNotNull(notices.takeIf { n -> n.isNotEmpty() }?.toNoticeNode()) +
                            UIMessage(
                                role = MessageRole.USER,
                                parts = processedContent,
                            ).toMessageNode(),
                    )
                }
                session.flush()
                session.submittingMessage = null

                // 开始补全
                val result = if (queued.answer) runTurn(session) else null

                queued.reply?.completeWith(runCatching {
                    check(result != TurnResult.Failed) { context.getString(R.string.chat_page_voice_generation_failed) }
                    check((result as? TurnResult.Finished)?.reason !is AgentFinishReason.AwaitingApproval) {
                        context.getString(R.string.chat_page_voice_tool_approval)
                    }
                    session.state.value.currentMessages
                        .filter { it.id !in previousIds && it.role == MessageRole.ASSISTANT }
                        .joinToString("\n") { it.toText() }
                })
                // Voice owns playback, including when its observer has already left the page.
                // The ordinary autoplay collector must not read a late voice reply again.
                if (queued.reply == null) _generationDoneFlow.emit(conversationId)
            } catch (e: Exception) {
                queued.reply?.completeExceptionally(e)
                e.printStackTrace()
                reportFailure(session, e, R.string.error_title_send_message)
            }
        }
        job.invokeOnCompletion { cause ->
            if (cause != null) queued.reply?.completeExceptionally(cause)
            synchronized(session) {
                if (session.submittingMessage?.id == queued.id) session.submittingMessage = null
            }
        }
        session.setJob(job)
        return job
    }

    /** 只有通知在等时开的一轮：通知存成一个 user 节点，模型的回复是它的下一个节点 */
    private fun sendQueuedNotices(session: ConversationSession): Job {
        val conversationId = session.id
        session.replyMessageId.value = null
        val job = launchGenerationJob(conversationId = conversationId) {
            try {
                // 通知来自已经开始过的会话；会话刚被删除时不能重新创建
                session.initialize(
                    load = { loadConversation(conversationId) },
                    create = { throw NotFoundException("Conversation not found") },
                )
                // 加载前不知道是否在等审批；审批后执行完工具，这一轮会自己取走通知
                if (session.state.value.isAwaitingToolApproval) return@launchGenerationJob
                val notices = session.inbox.takeNotices()
                if (notices.isEmpty()) return@launchGenerationJob
                // 存成 user 节点：重新生成和分支都和普通消息一样
                session.update { it.copy(messageNodes = it.messageNodes + notices.toNoticeNode()) }
                session.flush()
                runTurn(session)
                _generationDoneFlow.emit(conversationId)
            } catch (e: NotFoundException) {
                Log.w(TAG, "sendQueuedNotices: conversation $conversationId not found, dropping notices")
                session.inbox.takeNotices()
            } catch (e: Exception) {
                reportFailure(session, e, R.string.error_title_generation)
            }
        }
        session.setJob(job)
        return job
    }

    private fun List<UIMessagePart.Notice>.toNoticeNode() =
        UIMessage(role = MessageRole.USER, parts = this).toMessageNode()

    // 发送、重新生成和审批失败时报告错误并暂停队列，排队的消息等用户处理完再继续
    private fun reportFailure(session: ConversationSession, error: Exception, @StringRes title: Int) {
        if (error is CancellationException) throw error
        session.inbox.pause()
        addError(error, session.id, title = context.getString(title))
    }

    // ---- 重新生成消息 ----

    /** 重新生成用户消息时去掉它之后的节点再回复；重新生成助手消息时在它的节点上新开一个分支 */
    fun regenerateAtMessage(conversationId: Uuid, messageId: Uuid) {
        val session = sessionManager.getOrCreate(conversationId)
        synchronized(session) {
            val previousJob = session.getJob()
            val job = launchGenerationJob(conversationId = conversationId) {
                try {
                    previousJob?.join()
                    session.replyMessageId.value = null
                    ensureInitialized(session)
                    val node = session.state.value.getMessageNodeByMessageId(messageId)
                        ?: return@launchGenerationJob
                    val settings = settingsStore.awaitLoaded()
                    session.tryUpdate { conversation ->
                        if (conversation.isAnonymous) {
                            null
                        } else {
                            conversation.incrementDiffusionUserTurn(settings)
                        }
                    }
                    session.flush()

                    if (node.role == MessageRole.USER) {
                        session.tryUpdate { conversation ->
                            val index = conversation.messageNodes.indexOfFirst { it.id == node.id }
                            // 查找之后这条消息被删掉了
                            if (index == -1) return@tryUpdate null
                            conversation.copy(messageNodes = conversation.messageNodes.take(index + 1))
                        } ?: return@launchGenerationJob
                        session.flush()
                        runTurn(session)
                    } else {
                        runTurn(session, regenerateNodeId = node.id)
                    }

                    _generationDoneFlow.emit(conversationId)
                } catch (e: Exception) {
                    reportFailure(session, e, R.string.error_title_regenerate_message)
                }
            }

            session.setJob(job)
        }
    }

    // ---- 处理工具调用审批 ----

    fun handleToolApproval(
        conversationId: Uuid,
        toolCallId: String,
        approved: Boolean,
        reason: String = "",
        answer: String? = null,
    ) {
        val session = sessionManager.getOrCreate(conversationId)
        synchronized(session) {
            val previousJob = session.getJob()

            val hasOtherPendingTools = session.state.value.currentMessages.any { message ->
                message.getTools().any { it.isPending && it.toolCallId != toolCallId }
            }

            val job = launchGenerationJob(
                conversationId = conversationId,
                keepAliveInBackground = !hasOtherPendingTools,
            ) {
                try {
                    afterPreviousGeneration(previousJob) {
                        ensureInitialized(session)
                        val newApprovalState = when {
                            answer != null -> ToolApprovalState.Answered(answer)
                            approved -> ToolApprovalState.Approved
                            else -> ToolApprovalState.Denied(reason)
                        }

                        val updated = session.tryUpdate { it.withToolApproval(toolCallId, newApprovalState) }
                            ?: return@afterPreviousGeneration
                        session.flush()

                        // Only continue generation when all pending tools are handled
                        if (!updated.isAwaitingToolApproval) {
                            runTurn(session)
                        }

                        _generationDoneFlow.emit(conversationId)
                    }
                } catch (e: Exception) {
                    reportFailure(session, e, R.string.error_title_tool_approval)
                }
            }

            session.setJob(job, cancelPrevious = false)
        }
    }

    // ---- 生成回复 ----

    /**
     * 生成一轮回复：请求模型、执行工具，直到模型不再调用工具、有工具需要审批或达到步数上限。
     *
     * 默认接着当前分支的末尾回复；[regenerateNodeId] 不为空时只发送这个节点之前的消息，回复作为它的新分支。
     * 发送的最后一条是助手消息时从它继续（比如审批之后），回复写回那条消息。
     * 开了自动压缩时，工具执行完发现上下文占用达到阈值就在这里压缩，之后的步骤写进检查点后面新的一条回复。
     * 失败时报告错误、暂停消息队列并返回 [TurnResult.Failed]；取消时直接抛出。
     */
    private suspend fun runTurn(session: ConversationSession, regenerateNodeId: Uuid? = null): TurnResult {
        ChatDebugLog.log(context, "runTurn start conversation=${session.id} regenerate=$regenerateNodeId")
        val conversationId = session.id
        session.lastFinishReason = null
        // 先清理上一轮状态；确定历史后，仅为真正的续写恢复消息 ID。
        session.replyMessageId.value = null
        // 生成开始前失败时通知只用来取消 Live Update，用不到发送者名称
        var senderName = ""
        try {
            val settings = settingsStore.awaitLoaded()
            // 清掉上一轮的建议；没法继续执行的工具调用发给模型会被拒绝，先去掉。
            // 重新生成时只清理要发给模型的节点，被重新生成的节点保持原样，旧回复留作分支
            val conversation = session.update { latest ->
                val untilNode = regenerateNodeId
                    ?.let { nodeId -> latest.messageNodes.indexOfFirst { it.id == nodeId } }
                    ?.takeIf { it != -1 }
                    ?: latest.messageNodes.size
                latest.copy(chatSuggestions = emptyList()).withoutUnresumableToolCalls(untilNode)
            }

            // 中途压缩把检查点插在回复之后；重新生成较早的消息时后面还有别的节点，不压缩
            val canCompress = regenerateNodeId == null || conversation.messageNodes.lastOrNull()?.id == regenerateNodeId

            val turn = requestFactory.createContext(
                settings = settings,
                conversation = conversation,
                // 历史渗透工具每次调用都读会话实时状态：中途压缩后也能搜到刚被截断的消息
                conversationMessages = { session.state.value.currentMessages },
                onMountedToolsChanged = {
                    // 生命周期快照会同时更新 mountedDiffusionTools；这里保留空回调，
                    // 避免挂载时重复写两次会话配置。
                },
                onDiffusionStateChanged = { snapshot -> applyDiffusionSnapshot(session, snapshot) },
                onDiffusionChangeLogChanged = { log -> applyDiffusionChangeLog(session, log) },
            )
            // 工具列表变化：基线来自历史，重发同一条消息也算得出同一个基线；
            // 首次请求只记快照不出通知。必须在确定 target.history 之前插好。
            val conversationForTurn = prepareToolChangeNotice(
                session = session,
                conversation = conversation,
                currentToolNames = turn.toolSession.tools().map { it.name },
                regenerateNodeId = regenerateNodeId,
            )
            var target = replyTargetOf(conversationForTurn, regenerateNodeId)
            // 接着上一条助手消息写时就是它，否则等第一次输出
            session.replyMessageId.value = target.continuedMessageId
            senderName = if (turn.assistant.useAssistantAvatar) {
                turn.assistant.name.ifEmpty { context.getString(R.string.assistant_page_default_assistant) }
            } else {
                turn.model.displayName
            }
            warnIfToolsUnavailable(turn, conversationId)

            var finishReason: AgentFinishReason? = null
            // 上一段是压缩后新开的；摘要加系统提示词本身就超过阈值时再压也没用，这一轮不再压缩
            var afterCompression = false
            var compressionUseless = false
            try {
                while (true) {
                    val replyNodeId = target.nodeId
                    val freshReply = afterCompression
                    val (request, hooks) = requestFactory.createAgent(
                        turn = turn,
                        messages = target.history,
                        processingStatus = session.processingStatus,
                        takePendingParts = session.inbox::takeNotices,
                        pauseAfterTools = pause@{ message ->
                            if (!canCompress || compressionUseless) return@pause false
                            // 同一条回复只试一次，压缩失败后接着它写时不再重试
                            if (message.id == session.autoCompressedReplyId) return@pause false
                            if (!reachesAutoCompressThreshold(turn.model, message.contextTokens())) return@pause false
                            if (freshReply && (message.stepCount ?: 0) <= 1) {
                                compressionUseless = true
                                return@pause false
                            }
                            true
                        },
                    )
                    finishReason = null
                    runAgent(request, hooks).flowOn(Dispatchers.IO).collect { event ->
                        when (event) {
                            is AgentEvent.MessageUpdated -> {
                                // 生成过程中只有网络重试的提示会留着，收到新内容说明重试已经成功
                                session.processingStatus.value = null
                                session.update { it.upsertMessage(replyNodeId, event.message) }
                                session.replyMessageId.value = event.message.id
                                // 流式内容不能只留在内存；进程被系统杀死时也要保留已经收到的部分。
                                session.checkpointIfNeeded()
                                // 通知等边缘副作用由 ChatNotificationManager 消费；
                                // tryEmit 不挂起，事件丢失只影响单次通知更新，不能反压生成链
                                appEventBus.tryEmit(
                                    AppEvent.ChatGenerationUpdate(conversationId, event.message, senderName)
                                )
                            }

                            is AgentEvent.Retrying -> {
                                logRetry(event.attempt)
                                session.processingStatus.value = retryStatus(event.attempt)
                            }

                            is AgentEvent.Finished -> {
                                Log.i(TAG, "runTurn: finished (${event.reason})")
                                finishReason = event.reason
                            }
                        }
                    }
                    if (finishReason != AgentFinishReason.Paused) break

                    afterCompression = compressMidTurn(session)
                    // 压缩成功：检查点在末尾，新开一条回复；失败：接着刚才那条回复写
                    target = replyTargetOf(session.state.value, regenerateNodeId = null)
                    session.replyMessageId.value = target.continuedMessageId
                }
            } finally {
                withContext(NonCancellable) {
                    session.processingStatus.value = null
                    // 可能被取消了，或者意外结束，兜底保存
                    val finished = session.finishGeneration()
                    // 生成结束：取消 Live Update 通知，后台时发送完成通知
                    appEventBus.emit(
                        AppEvent.ChatGenerationEnded(
                            conversationId = conversationId,
                            senderName = senderName,
                            contentPreview = finished.currentMessages.lastOrNull()
                                ?.toText()?.take(50)?.trim() ?: "",
                        )
                    )
                }
            }

            val reason = checkNotNull(finishReason)
            session.lastFinishReason = reason
            // 等待审批时这一轮还没结束，标题、建议和记忆整理等审批之后再做
            if (reason !is AgentFinishReason.AwaitingApproval) {
                sessionManager.launchWithSession(conversationId) { generateTitle(conversationId) }
                sessionManager.launchWithSession(conversationId) { generateSuggestion(conversationId) }
                if (turn.assistant.enableMemory) memoryConsolidationScheduler.onTurnFinished(session.state.value)
            }
            return TurnResult.Finished(reason)
        } catch (e: CancellationException) {
            ChatDebugLog.log(context, "runTurn CancellationException conversation=$conversationId", e)
            appEventBus.tryEmit(AppEvent.ChatGenerationEnded(conversationId, senderName, null))
            throw e
        } catch (e: InvalidMcpServerNamesException) {
            session.inbox.pause()
            addError(
                error = IllegalStateException(
                    context.getString(R.string.error_mcp_invalid_server_name, e.names.joinToString(", "))
                ),
                conversationId = conversationId,
            )
            return TurnResult.Failed
        } catch (e: Throwable) {
            // 兜底取消 Live Update 通知（生成开始前失败时上面的 finally 不会执行）
            ChatDebugLog.log(context, "runTurn catch conversation=$conversationId\n${e.stackTraceToString()}", e)
            appEventBus.tryEmit(AppEvent.ChatGenerationEnded(conversationId, senderName, null))
            session.inbox.pause()
            e.printStackTrace()
            addError(e, conversationId, title = context.getString(R.string.error_title_generation))
            Logging.log(TAG, "runTurn: $e")
            Logging.log(TAG, e.stackTraceToString())
            return TurnResult.Failed
        }
    }

    // 模型不支持工具调用时，搜索和 MCP 工具都不会生效，提醒一下
    private fun warnIfToolsUnavailable(turn: ChatTurnContext, conversationId: Uuid) {
        if (ModelAbility.TOOL in turn.model.abilities) return
        if (shouldUseExternalWebSearch(turn.assistant, turn.model) ||
            mcpManager.getAllAvailableTools(turn.assistant).isNotEmpty()
        ) {
            addError(
                IllegalStateException(context.getString(R.string.tools_warning)),
                conversationId,
                title = context.getString(R.string.error_title_tool_unavailable)
            )
        }
    }

    private fun logRetry(attempt: RetryAttempt) {
        Log.w(
            TAG,
            "Provider connection failed, retrying in ${attempt.delay} (${attempt.retry}/${attempt.maxRetries})",
            attempt.cause,
        )
    }

    private fun retryStatus(attempt: RetryAttempt): String {
        val reason = when (attempt.cause) {
            is UnknownHostException -> R.string.chat_generation_network_unknown_host
            is SocketTimeoutException -> R.string.chat_generation_network_timeout
            is ConnectException, is NoRouteToHostException -> R.string.chat_generation_network_unreachable
            else -> R.string.chat_generation_network_disconnected
        }
        return context.getString(
            R.string.chat_generation_network_retrying,
            context.getString(reason),
            attempt.retry,
            attempt.maxRetries,
        )
    }

    private suspend fun finishInterruptedPendingTools(session: ConversationSession) {
        session.tryUpdate { it.cancelInterruptedTools() }
        session.flush()
    }

    // ---- 生成标题 ----

    suspend fun generateTitle(
        conversationId: Uuid,
        force: Boolean = false
    ): Unit = withContext(Dispatchers.IO) {
        withLoadedSession<Unit>(conversationId) { session ->
            val incarnation = session.incarnation
            val conversation = session.state.value
            if (!force && conversation.title.isNotBlank()) return@withLoadedSession

            val settings = settingsStore.awaitLoaded()
            // 关掉自动生成后只跳过对话结束时的自动调用，手动重新生成照常执行
            if (!force && !settings.enableAutoTitle) return@withLoadedSession

            runCatching {
                val title = metaGenerator.generateTitle(settings, conversation)
                // 只写标题这一列：这时可能已经在生成下一轮，不能把还没生成完的内容一起落库。
                // 生成期间会话被删除的话不写入
                session.updateMetadata(
                    transform = { it.copy(title = title) },
                    persist = { conversationRepo.updateTitle(conversationId, title) },
                    expectedIncarnation = incarnation,
                )
            }.onFailure {
                it.printStackTrace()
                addError(
                    error = it,
                    conversationId = conversationId,
                    title = context.getString(R.string.error_title_generate_title),
                    solution = ChatErrorSolution.CheckFastModelSettings,
                )
            }
        }
    }

    // ---- 生成建议 ----

    private suspend fun generateSuggestion(conversationId: Uuid): Unit = withContext(Dispatchers.IO) {
        sessionManager.withSession<Unit>(conversationId) { session ->
            runCatching {
                val settings = settingsStore.awaitLoaded()
                if (!settings.enableSuggestion) return@runCatching

                // 上一轮的建议在这一轮开始时已经清掉了
                ensureInitialized(session)
                val incarnation = session.incarnation
                val suggestions = metaGenerator.generateSuggestions(settings, session.state.value)
                    ?: return@runCatching

                // 只写建议这一列，理由同标题
                session.updateMetadata(
                    transform = { it.copy(chatSuggestions = suggestions) },
                    persist = { conversationRepo.updateChatSuggestions(conversationId, suggestions) },
                    expectedIncarnation = incarnation,
                )
            }.onFailure {
                it.printStackTrace()
            }
        }
    }

    // ---- 压缩对话历史 ----

    /**
     * 把上一个检查点之后的消息压缩成摘要检查点。
     *
     * [keepRecentMessages] 为 0 时压缩全部消息，请求和上一轮对话前缀一致，缓存命中最好；
     * 大于 0 时最近的这些消息不参与压缩、留在检查点之后，对话已经超出模型上下文、整段发不出去时用来缩小压缩请求。
     */
    suspend fun compressConversation(
        conversationId: Uuid,
        additionalPrompt: String,
        keepRecentMessages: Int = 0,
    ): Result<Unit> = runCatching {
        withLoadedSession<Unit>(conversationId) { session ->
            val result = CompletableDeferred<Unit>()
            val job = synchronized(session) {
                // 生成中的回复还没写完，压缩不到它，检查点也不能插到它前面。
                // 等审批时允许压缩：保留区可以把待审批的工具留在检查点之后
                check(session.getJob() == null) { context.getString(R.string.chat_page_compress_blocked_generating) }
                launchCompressionJob(
                    session = session,
                    additionalPrompt = additionalPrompt,
                    keepRecentMessages = keepRecentMessages,
                    clearSuggestions = true,
                    onResult = result::completeWith,
                )
            }
            try {
                result.await()
            } catch (e: CancellationException) {
                // 压缩弹窗取消时调用方被取消，压缩任务跟着取消
                job.cancel()
                throw e
            }
        }
    }

    /**
     * 回复结束后上下文占用达到设置的比例时开一个任务自动压缩，返回这个任务；不需要压缩时返回 null。
     * 上一轮失败或被停止时队列是暂停的，这时不压缩，等用户恢复队列、下一轮结束后再看。
     */
    private fun launchAutoCompressIfNeeded(session: ConversationSession): Job? {
        synchronized(session) {
            val settings = settingsStore.settingsFlow.value
            if (!settings.enableAutoCompress || !session.isInitialized) return null
            if (!session.canStartNextTurn || session.inbox.state.value.paused) return null
            val conversation = session.state.value
            val reply = conversation.currentMessages.lastOrNull { it.role == MessageRole.ASSISTANT } ?: return null
            if (reply.id == session.autoCompressedReplyId) return null
            // 已经压缩过的话检查点在回复之后，这里取到的是 null
            val model = settings.getChatModelOf(conversation) ?: return null
            if (!reachesAutoCompressThreshold(model, conversation.lastContextTokens())) return null

            session.autoCompressedReplyId = reply.id
            return launchCompressionJob(
                session = session,
                additionalPrompt = "",
                keepRecentMessages = 0,
                // 建议是这一轮刚生成的，自动压缩不清掉
                clearSuggestions = false,
            ) { result ->
                result.onFailure { e ->
                    Log.w(TAG, "Auto compression failed", e)
                    // 这一轮的回复已经完成，压缩失败不暂停队列；取消时 addError 会忽略
                    addError(e, session.id, title = context.getString(R.string.error_title_auto_compress))
                }
            }
        }
    }

    /**
     * 开一个压缩任务占住任务槽，调用方须持有会话锁并确认槽是空的。
     *
     * 和生成共用任务槽：期间界面显示加载中，新消息照常排队、压缩完再发，停止生成能取消它，
     * 重新生成会取消它，审批会排在它后面。[onResult] 恰好调用一次，取消时收到 CancellationException。
     * 失败只交给 [onResult]，任务本身正常结束，免得被当成生成失败暂停收件箱。
     */
    private fun launchCompressionJob(
        session: ConversationSession,
        additionalPrompt: String,
        keepRecentMessages: Int,
        clearSuggestions: Boolean,
        onResult: (Result<Unit>) -> Unit,
    ): Job {
        // 成功回调之后、任务结束之前被取消的话完成回调还会再报一次取消，只认第一次
        val delivered = AtomicBoolean(false)
        val deliver = { result: Result<Unit> -> if (delivered.compareAndSet(false, true)) onResult(result) }
        val job = launchGenerationJob(conversationId = session.id, activity = SessionActivity.Compressing) {
            session.processingStatus.value = context.getString(R.string.chat_page_compressing)
            try {
                insertCompressionCheckpoint(session, additionalPrompt, keepRecentMessages, clearSuggestions)
                deliver(Result.success(Unit))
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                deliver(Result.failure(e))
            } finally {
                session.processingStatus.value = null
            }
        }
        // 包括任务还没进入函数体就被取消的情况
        job.invokeOnCompletion { cause -> if (cause != null) deliver(Result.failure(cause)) }
        session.setJob(job, activity = SessionActivity.Compressing)
        return job
    }

    private fun reachesAutoCompressThreshold(model: Model, contextTokens: Int?): Boolean {
        val settings = settingsStore.settingsFlow.value
        if (!settings.enableAutoCompress || contextTokens == null || model.contextLength <= 0) return false
        return contextTokens >= model.contextLength * settings.autoCompressThreshold
    }

    /**
     * 一轮回复的中途压缩上下文：这时回复里的工具都已经执行完，把到它为止的全部消息压成检查点。
     * 在生成任务里直接做，任务槽和前台服务一直占着，停止生成同样能取消。
     *
     * @return 是否压缩成功；失败时报告错误，这一轮照常继续
     */
    private suspend fun compressMidTurn(session: ConversationSession): Boolean {
        val reply = session.state.value.currentMessages.lastOrNull { it.role == MessageRole.ASSISTANT }
        session.autoCompressedReplyId = reply?.id
        // 压缩前把已经生成的内容存下来
        session.finishGeneration()
        session.setActivity(SessionActivity.Compressing)
        session.processingStatus.value = context.getString(R.string.chat_page_compressing)
        return try {
            insertCompressionCheckpoint(
                session = session,
                additionalPrompt = "",
                keepRecentMessages = 0,
                clearSuggestions = false,
                midTurn = true,
            )
            true
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Mid-turn compression failed", e)
            addError(e, session.id, title = context.getString(R.string.error_title_auto_compress))
            false
        } finally {
            session.processingStatus.value = null
            // 被取消时任务槽可能已经换成别的任务，不能改它的状态
            if (currentCoroutineContext().isActive) session.setActivity(SessionActivity.Generating)
        }
    }

    /**
     * 把上一个检查点之后、最近 [keepRecentMessages] 条之前的消息压缩成摘要检查点。
     * 只在占着任务槽的任务里调用：期间别的生成开始时会先取消它，提交时不用再检查是否在生成。
     */
    private suspend fun insertCompressionCheckpoint(
        session: ConversationSession,
        additionalPrompt: String,
        keepRecentMessages: Int,
        clearSuggestions: Boolean,
        midTurn: Boolean = false,
    ) {
        val conversation = session.state.value
        val nodes = conversation.messageNodes
        // 压缩请求读取 0..endIndex 的整段历史，新摘要天然包含上一份摘要；
        // 起点只决定“还有没有新内容可压缩”，固定取最后一个检查点，与是否启用无关
        val range = nodes.compressionRange(keepRecentMessages)
        val checkpointIndex = range.checkpointIndex
        // 压缩范围是 (checkpointIndex, endIndex)，之后的节点原样保留
        val endIndex = range.endIndex
        // 上一个检查点之后没有可压缩的消息
        if (range.isEmpty) {
            throw IllegalStateException(
                context.getString(
                    if (keepRecentMessages > 0) {
                        R.string.chat_page_compress_not_enough_messages
                    } else {
                        R.string.chat_page_compress_nothing_to_compress
                    }
                )
            )
        }
        // 未完成的工具调用没有结果，请求会被服务端拒绝；压到检查点之前也再不会执行。
        // 保留区里的不发给压缩请求，压缩后照常留在检查点之后，不用检查
        check(nodes.subList(checkpointIndex + 1, endIndex).none { node ->
            node.currentMessage.getTools().any { it.isPending || it.canResumeExecution }
        }) { context.getString(R.string.chat_page_compress_handle_pending_tools) }

        // 必须和对话用同一个模型、同一套请求组装，才能命中提示词缓存
        val turn = requestFactory.createContext(
            settings = settingsStore.awaitLoaded(),
            conversation = conversation,
            onDiffusionStateChanged = { snapshot -> applyDiffusionSnapshot(session, snapshot) },
        )
        val summary = requestFactory.generateCompressionSummary(
            turn = turn,
            messages = conversation.currentMessages.take(endIndex),
            compressPrompt = buildCompressPrompt(
                additionalPrompt = additionalPrompt,
                locale = Locale.getDefault().displayName,
                midTurn = midTurn,
            ),
        )

        // 原消息原样保留，摘要插在压缩范围的最后一条消息之后。摘要生成期间对话可能已变化，
        // 因此按节点定位插入到最新状态。
        session.update { latest ->
            val updated = latest.insertContextCheckpoint(
                afterNodeId = nodes[endIndex - 1].id,
                summary = summary,
            ) ?: throw IllegalStateException(
                context.getString(R.string.chat_page_compress_conversation_changed)
            )
            if (clearSuggestions) updated.copy(chatSuggestions = emptyList()) else updated
        }
        session.flush()
    }

    // ---- 聊天页配置 ----

    /**
     * 聊天页对助手的修改：会话持有的字段只改当前会话，其余写回助手设置。
     *
     * @param update 接收会话视角下的助手，返回修改后的助手
     */
    suspend fun updateChatAssistant(conversationId: Uuid, update: (Assistant) -> Assistant) {
        withLoadedSession(conversationId) { session ->
            val settings = settingsStore.awaitLoaded()
            val conversation = session.state.value
            val stored = settings.getStoredAssistantOf(conversation)
            val updated = update(settings.getAssistantOf(conversation))
            val assistant = updated.withoutConversationFields(conversation, stored)
            session.updateMetadata(
                transform = { it.withAssistantUpdate(updated, settings) },
                persist = conversationRepo::updateConversationConfig,
            )
            if (assistant != stored) {
                settingsStore.update { latest ->
                    latest.copy(assistants = latest.assistants.map { if (it.id == assistant.id) assistant else it })
                }
            }
        }
    }

    /**
     * 用户在 MCP 工具管理里直接挂载/解挂扩散工具。
     * 只改当前会话的 mountedDiffusionTools，不改变工具自身的 关闭/扩散/开放 状态。
     */
    suspend fun setDiffusionToolMounted(
        conversationId: Uuid,
        toolName: String,
        mounted: Boolean,
    ) {
        withLoadedSession(conversationId) { session ->
            val settings = settingsStore.awaitLoaded()
            session.updateMetadata(
                transform = { conversation ->
                    val bound = conversation.bindConfig(settings)
                    val config = bound.config ?: return@updateMetadata bound
                    val presets = config.effectiveDiffusionPresetIds().mapNotNull { id ->
                        settings.diffusionLifecyclePresets.firstOrNull { it.id == id && it.enabled }
                    }
                    val entries = chatToolFactory.diffusionEntries(
                        settings = settings,
                        assistant = settings.getAssistantOf(bound),
                        conversationId = bound.id,
                        isAnonymous = bound.isAnonymous,
                    )
                    val modelId = settings.getChatModelOf(bound)?.id
                    val snapshot = if (mounted) {
                        DiffusionLifecycleEngine.mount(
                            presets = presets,
                            mountedNames = config.mountedDiffusionTools,
                            mountStates = config.diffusionMountStates,
                            entries = entries,
                            targetName = toolName,
                            now = System.currentTimeMillis(),
                            currentModelId = modelId,
                            currentTurn = config.diffusionUserTurnCount,
                        ).snapshot
                    } else {
                        DiffusionLifecycleEngine.unmount(
                            mountedNames = config.mountedDiffusionTools,
                            mountStates = config.diffusionMountStates,
                            entries = entries,
                            targetName = toolName,
                        )
                    }
                    if (snapshot.mountedNames == config.mountedDiffusionTools &&
                        snapshot.mountStates == config.diffusionMountStates
                    ) {
                        bound
                    } else {
                        bound.copy(
                            config = config.copy(
                                mountedDiffusionTools = snapshot.mountedNames,
                                diffusionMountStates = snapshot.mountStates,
                                diffusionLastAutoUnmount = snapshot.lastAutoUnmount
                                    ?: config.diffusionLastAutoUnmount,
                                // 用户手动挂/摘不经过 ChatToolSession，事件直接写进配置，
                                // 下次构造会话时并进 changeLog
                                diffusionChangeLog = config.diffusionChangeLog.appended(
                                    DiffusionChangeEvent(
                                        name = toolName,
                                        mounted = mounted,
                                        actor = DiffusionChangeActor.USER,
                                    )
                                ),
                            )
                        )
                    }
                },
                persist = conversationRepo::updateConversationConfig,
            )
        }
    }

    /** 只记录当前会话选择的扩散生命周期预设；不自动挂载、不改变扩散开关。 */
    /**
     * 会话级子代理三态。
     *
     * 写的是 config 而不是助手：子代理开关只对当前会话有意义，
     * 换个会话不该继承。
     */
    suspend fun setSubagentExposure(conversationId: Uuid, exposure: McpExposure) {
        withLoadedSession(conversationId) { session ->
            val settings = settingsStore.awaitLoaded()
            session.updateMetadata(
                transform = { conversation ->
                    val bound = conversation.bindConfig(settings)
                    val config = bound.config ?: return@updateMetadata bound
                    if (config.anonymousSubagentExposure == exposure) {
                        bound
                    } else {
                        bound.copy(
                            config = config.copy(
                                anonymousSubagentExposure = exposure,
                                // 旧字段一并写，避免两者不一致
                                anonymousSubagentEnabled = exposure == McpExposure.EXPOSED,
                            )
                        )
                    }
                },
                persist = conversationRepo::updateConversationConfig,
            )
        }
    }

    suspend fun setDiffusionPresets(conversationId: Uuid, presetIds: List<Uuid>) {
        withLoadedSession(conversationId) { session ->
            val settings = settingsStore.awaitLoaded()
            session.updateMetadata(
                transform = { conversation ->
                    val bound = conversation.bindConfig(settings)
                    val config = bound.config ?: return@updateMetadata bound
                    if (config.effectiveDiffusionPresetIds() == presetIds) {
                        bound
                    } else {
                        bound.copy(
                            config = config.copy(
                                diffusionPresetIds = presetIds,
                                diffusionPresetId = null,
                            )
                        )
                    }
                },
                persist = conversationRepo::updateConversationConfig,
            )
        }
    }

    /**
     * 工具列表变化通知。
     *
     * 首次请求只把当前工具清单写进 initialToolSnapshot，不发通知；
     * 之后每次都和历史基线比较，有增减才插一条节点，位置在最后一条用户消息之前。
     */
    /**
     * 工具上下文：把这一轮实际能用的工具清单快照到用户消息上，并据此重算变化通知。
     *
     * 快照是唯一标准，通知只是它的展示。基线取上一条用户消息的快照，
     * 所以重新生成 B 时算的是 A → 新B，而不是 旧B → 新B。
     */
    private suspend fun prepareToolChangeNotice(
        session: ConversationSession,
        conversation: Conversation,
        currentToolNames: List<String>,
        regenerateNodeId: Uuid?,
    ): Conversation {
        val userMessageId = conversation.lastUserMessageIdBefore(regenerateNodeId)
        if (userMessageId == null) {
            ChatDebugLog.log(context, "toolChange skipped: no user message")
            return conversation
        }
        val sorted = currentToolNames.distinct().sorted()
        val baseline = conversation.baselineToolNamesBefore(userMessageId)
        val updated = conversation.withToolChangeContext(userMessageId, sorted)
        if (updated === conversation) {
            ChatDebugLog.log(
                context,
                "toolChange unchanged n=${sorted.size} baseline=${baseline.size}",
            )
            return conversation
        }
        val notice = updated.messageNodes
            .firstOrNull { it.currentMessage.id == userMessageId }
            ?.currentMessage?.toolChangeNotice
            .orEmpty()
        ChatDebugLog.log(
            context,
            if (notice.isEmpty()) {
                "toolChange snapshot recorded n=${sorted.size} baseline=${baseline.size}"
            } else {
                "toolChange notice set added=${sorted - baseline.toSet()} " +
                    "removed=${baseline.toSet() - sorted.toSet()}"
            },
        )
        return session.update { updated }
    }

    /** 扩散挂载/解挂记录写回会话配置；只是滚动窗口，不触发额外状态变更。 */
    private suspend fun applyDiffusionChangeLog(
        session: ConversationSession,
        changeLog: List<DiffusionChangeEvent>,
    ) {
        // config 为 null 时不能直接放弃，
        // 否则扩散事件流在从没改过设置的老会话里永远记不下来。
        val settings = settingsStore.awaitLoaded()
        session.update { latest ->
            val bound = latest.bindConfig(settings)
            val config = bound.config ?: return@update latest
            if (config.diffusionChangeLog == changeLog) bound
            else bound.copy(config = config.copy(diffusionChangeLog = changeLog))
        }
        session.checkpointIfNeeded()
    }

    private suspend fun applyDiffusionSnapshot(
        session: ConversationSession,
        snapshot: DiffusionRuntimeSnapshot,
    ) {
        // 扩散工具挂载/解挂/实际调用时写回会话配置；当前 AgentLoop 的工具列表
        // 由 ChatToolSession 的内存状态驱动，不依赖这次落库。
        val settings = settingsStore.awaitLoaded()
        session.update { latest ->
            val bound = latest.bindConfig(settings)
            val config = bound.config ?: return@update latest
            bound.copy(
                config = config.copy(
                    mountedDiffusionTools = snapshot.mountedNames,
                    diffusionMountStates = snapshot.mountStates,
                    diffusionLastAutoUnmount = snapshot.lastAutoUnmount
                        ?: config.diffusionLastAutoUnmount,
                )
            )
        }
        session.checkpointIfNeeded()
    }

    /**
     * 切换搜索方式，传 null 的一项保持不变。
     * 模型内置搜索在会话开始前是模型自身的开关，开始后固定在会话上。
     */
    suspend fun updateChatSearch(
        conversationId: Uuid,
        enableWebSearch: Boolean? = null,
        builtInSearch: Boolean? = null,
    ) {
        withLoadedSession(conversationId) { session ->
            val conversation = session.state.value
            if (conversation.config != null) {
                session.updateMetadata(
                    transform = {
                        it.copy(
                            config = it.config?.let { config ->
                                config.copy(
                                    enableWebSearch = enableWebSearch ?: config.enableWebSearch,
                                    builtInSearch = builtInSearch ?: config.builtInSearch,
                                )
                            }
                        )
                    },
                    persist = conversationRepo::updateConversationConfig,
                )
                return@withLoadedSession
            }
            settingsStore.update { settings ->
                val assistant = settings.getAssistantOf(conversation)
                val model = settings.getChatModelOf(conversation)
                settings.copy(
                    assistants = if (enableWebSearch == null) {
                        settings.assistants
                    } else {
                        settings.assistants.map {
                            if (it.id == assistant.id) it.copy(enableWebSearch = enableWebSearch) else it
                        }
                    },
                    providers = if (builtInSearch == null || model == null) {
                        settings.providers
                    } else {
                        settings.providers.map { provider ->
                            provider.editModel(
                                model.copy(
                                    tools = if (builtInSearch) {
                                        model.tools + BuiltInTools.Search
                                    } else {
                                        model.tools - BuiltInTools.Search
                                    }
                                )
                            )
                        }
                    },
                )
            }
        }
    }

    // 工作目录和配置一起按列落库；还没落过库的新会话先留在内存里，发出第一条消息时一起写入
    suspend fun updateWorkspaceCwd(conversationId: Uuid, workspaceCwd: String?) {
        withLoadedSession(conversationId) { session ->
            session.updateMetadata(
                transform = { it.copy(workspaceCwd = workspaceCwd) },
                persist = conversationRepo::updateConversationConfig,
            )
        }
    }

    suspend fun updateConversationSystemPrompt(conversationId: Uuid, systemPrompt: String?) {
        updateColumn(
            conversationId = conversationId,
            transform = { it.copy(customSystemPrompt = systemPrompt) },
            persist = { conversationRepo.updateCustomSystemPrompt(conversationId, systemPrompt) },
        )
    }

    suspend fun updateTitle(conversationId: Uuid, title: String) {
        updateColumn(
            conversationId = conversationId,
            transform = { it.copy(title = title) },
            persist = { conversationRepo.updateTitle(conversationId, title) },
        )
    }

    /**
     * 用户在聊天页改的单列字段：已落库的会话只写这一列，生成中也不会顺带写入还没生成完的回复；
     * 还没落过库的新会话整份落库，留下记录（没有内容的新会话仍然不写）。
     */
    private suspend fun updateColumn(
        conversationId: Uuid,
        transform: (Conversation) -> Conversation,
        persist: suspend () -> Unit,
    ) {
        withLoadedSession(conversationId) { session ->
            session.updateMetadata(transform, persist = { persist() })
            if (!session.existsInDatabase) session.flush()
        }
    }

    // ---- 会话元数据 ----

    private suspend fun updateConversationMetadata(
        conversationId: Uuid,
        transform: (Conversation) -> Conversation,
        persist: suspend (Conversation) -> Unit,
    ) {
        withLoadedSession(conversationId, createIfMissing = false) { session ->
            session.updateMetadata(transform, persist)
        }
    }

    suspend fun toggleConversationPinned(conversationId: Uuid) {
        updateConversationMetadata(
            conversationId = conversationId,
            transform = { it.copy(isPinned = !it.isPinned) },
            persist = { conversationRepo.updatePinStatus(conversationId, it.isPinned) },
        )
    }

    suspend fun moveConversationToAssistant(conversationId: Uuid, assistantId: Uuid) {
        updateConversationMetadata(
            conversationId = conversationId,
            // 文件夹属于助手，移动后清除原助手的文件夹归属。
            transform = { it.copy(assistantId = assistantId, folderId = null) },
            persist = { conversationRepo.updateConversationAssistant(conversationId, it.assistantId) },
        )
    }

    /**
     * 移动会话到文件夹（folderId 为 null 表示移出到未归类）。
     * 有 session 的会话先改内存，免得之后整份落库时写回旧的文件夹；没有的只改这一列，不必加载整个会话。
     */
    suspend fun moveConversationToFolder(conversationId: Uuid, folderId: Uuid?) {
        if (sessionManager.get(conversationId) == null) {
            conversationRepo.updateConversationFolderId(conversationId, folderId)
            // 写库期间页面可能刚好打开了这个会话，加载时读到的可能是旧值，再同步一次内存
            if (sessionManager.get(conversationId) == null) return
        }
        updateConversationMetadata(
            conversationId = conversationId,
            transform = { it.copy(folderId = folderId) },
            persist = { conversationRepo.updateConversationFolderId(conversationId, folderId) },
        )
    }

    /**
     * 还没开始的新会话跟随抽屉里选中的文件夹，首次落库时归入；已经落库的会话不受影响，移动走 [moveConversationToFolder]。
     */
    suspend fun updateDraftConversationFolder(conversationId: Uuid, folderId: Uuid?) {
        val folder = folderId?.let { folderRepository.getFolderById(it) }
        withLoadedSession(conversationId) { session ->
            session.updateDraft { latest ->
                // 文件夹属于助手：已被删除或不属于会话的助手时不归入
                val target = folder?.takeIf { it.assistantId == latest.assistantId }?.id
                if (latest.folderId == target) latest else latest.copy(folderId = target)
            }
        }
    }

    /**
     * 文件夹内是否存在正在生成回复的会话。
     * 仅活跃 session 可能在生成；内存态 folderId 为权威（移动会先同步内存态）。
     */
    fun hasGeneratingConversationInFolder(folderId: Uuid): Boolean {
        return sessionManager.snapshot().any { it.isGenerating && it.state.value.folderId == folderId }
    }

    /**
     * 删除文件夹（folder_id 归属会被清空，会话本身保留）。
     * 已加载的会话先改内存再删库，之后落库不会写回已删除的文件夹。
     */
    suspend fun deleteFolder(folderId: Uuid) {
        sessionManager.snapshot()
            .filter { it.isInitialized && it.state.value.folderId == folderId }
            .forEach { session ->
                // 这一列由下面删文件夹时统一清空，这里只改内存，不让会话因此变成有未落库的修改
                session.updateMetadata(
                    transform = { if (it.folderId == folderId) it.copy(folderId = null) else it },
                    persist = {},
                )
            }
        folderRepository.deleteFolder(folderId)
    }

    // ---- 删除会话 ----

    /**
     * 删除会话：停掉生成后在会话的写锁内删库，内存换成一个还没落过库的新会话。
     * 还停在这个会话上的页面看到的是空会话，之后再发消息会新建记录，不会写回已删除的那条。
     */
    suspend fun deleteConversation(conversationId: Uuid) {
        val session = sessionManager.getOrCreate(conversationId)
        discardQueuedMessages(session)
        session.replace(newConversation(conversationId), existsInDatabase = false) { previous ->
            conversationRepo.getConversationById(conversationId)?.let { conversationRepo.deleteConversation(it) }
            // 数据库那份不知道只在内存里出现过的附件
            previous?.let { filesManager.deleteChatFiles(it.files) }
        }
        sessionManager.removeIfIdle(session)
        // 后台命令随会话一起终止, 撤销删除也不会恢复; 终止要等宽限期, 不阻塞删除
        appScope.launch { backgroundShellManager.killConversation(conversationId) }
    }

    suspend fun deleteConversationsOfAssistant(assistantId: Uuid) {
        val persisted = conversationRepo.getConversationsOfAssistant(assistantId).first().map { it.id }
        val loaded = sessionManager.snapshot()
            .filter { it.isInitialized && it.state.value.assistantId == assistantId }
            .map { it.id }
        (persisted + loaded).distinct().forEach { deleteConversation(it) }
    }

    private fun discardQueuedMessages(session: ConversationSession) {
        session.inbox.pause()
        session.inbox.state.value.messages.forEach { queued ->
            (session.inbox.remove(queued.id) as? QueuedMessage)?.let(::cleanupQueuedAttachments)
        }
        session.inbox.takeNotices()
    }

    // ---- 翻译消息 ----

    fun translateMessage(
        conversationId: Uuid,
        message: UIMessage,
        targetLanguage: Locale
    ) {
        appScope.launch(Dispatchers.IO) {
            sessionManager.withSession<Unit>(conversationId) { session ->
                try {
                    ensureInitialized(session)
                    val settings = settingsStore.awaitLoaded()

                    val messageText = message.parts.filterIsInstance<UIMessagePart.Text>()
                        .joinToString("\n\n") { it.text }
                        .trim()

                    if (messageText.isBlank()) return@withSession

                    // Set loading state for translation
                    val loadingText = context.getString(R.string.translating)
                    session.update { it.withTranslation(message.id, loadingText) }

                    translationHandler.translateText(
                        settings = settings,
                        sourceText = messageText,
                        targetLanguage = targetLanguage
                    ) { translatedText ->
                        // Update translation field in real-time
                        session.update { it.withTranslation(message.id, translatedText) }
                    }.collect { /* Final translation already handled in onStreamUpdate */ }

                    session.flush()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    // Clear translation field on error
                    if (session.isInitialized) session.update { it.withTranslation(message.id, null) }
                    addError(e, conversationId, title = context.getString(R.string.error_title_translate_message))
                }
            }
        }
    }

    suspend fun clearTranslationField(conversationId: Uuid, messageId: Uuid) {
        mutate(conversationId) { it.withTranslation(messageId, null) }
    }

    // ---- 消息操作 ----

    suspend fun editMessage(
        conversationId: Uuid,
        messageId: Uuid,
        parts: List<UIMessagePart>
    ) {
        if (parts.isEmptyInputMessage()) return
        val settings = settingsStore.awaitLoaded()

        mutate(conversationId) { conversation ->
            conversation.editMessage(messageId, parts.replaceUserRegexes(settings.getStoredAssistantOf(conversation)))
        }
    }

    /**
     * 启用/停用一个压缩检查点。停用后该检查点不再截断历史，组装请求改从更早的启用检查点开始。
     * 生成期间不允许改动，和压缩使用同一条规则。
     */
    suspend fun setCheckpointEnabled(
        conversationId: Uuid,
        messageId: Uuid,
        enabled: Boolean,
    ) {
        withLoadedSession<Unit>(conversationId) { session ->
            synchronized(session) {
                check(session.getJob() == null) {
                    context.getString(R.string.chat_page_compress_blocked_generating)
                }
                val updated = session.tryUpdate { conversation ->
                    val node = conversation.getMessageNodeByMessageId(messageId)
                        ?: return@tryUpdate null
                    val message = node.messages.firstOrNull { it.id == messageId }
                        ?: return@tryUpdate null
                    // 不是检查点就什么都不做
                    if (!message.isContextCheckpoint) return@tryUpdate null
                    if (message.checkpointEnabled == enabled) return@tryUpdate null
                    conversation.upsertMessage(node.id, message.copy(checkpointEnabled = enabled))
                }
                if (updated == null) return@withLoadedSession
            }
            session.flush()
            dispatchInbox(conversationId)
        }
    }

    /**
     * 压缩上下文但不等结果：任务跑在 appScope 上，对话框关掉、离开聊天页都不会中断。
     * 失败通过 addError 报告。
     */
    fun compressConversationDetached(
        conversationId: Uuid,
        additionalPrompt: String,
        keepRecentMessages: Int = 0,
    ): Job = appScope.launch {
        compressConversation(conversationId, additionalPrompt, keepRecentMessages)
            .onFailure {
                addError(it, conversationId, title = context.getString(R.string.error_title_compress_conversation))
            }
    }

    /**
     * 把一条疑似摘要的消息纳入压缩检查点管理。默认停用：
     * 不改变发送行为，只是让它出现在压缩记录里并能被启停/删除。
     */
    suspend fun adoptLegacySummary(
        conversationId: Uuid,
        messageId: Uuid,
        enabled: Boolean = false,
    ) {
        withLoadedSession<Unit>(conversationId) { session ->
            synchronized(session) {
                check(session.getJob() == null) {
                    context.getString(R.string.chat_page_compress_blocked_generating)
                }
                val updated = session.tryUpdate { conversation ->
                    val node = conversation.getMessageNodeByMessageId(messageId)
                        ?: return@tryUpdate null
                    val message = node.messages.firstOrNull { it.id == messageId }
                        ?: return@tryUpdate null
                    // 会话可能已经变过，执行时再确认一次
                    if (!message.looksLikeLegacySummary()) return@tryUpdate null
                    // 只加标记，不插节点、不挪位置
                    conversation.upsertMessage(
                        node.id,
                        message.copy(isContextCheckpoint = true, checkpointEnabled = enabled),
                    )
                }
                if (updated == null) return@withLoadedSession
            }
            session.flush()
            dispatchInbox(conversationId)
        }
    }

    /** 一次性把当前所有疑似摘要的消息纳入管理；只落库一次。 */
    suspend fun adoptAllLegacySummaries(
        conversationId: Uuid,
        enabled: Boolean = false,
    ) {
        withLoadedSession<Unit>(conversationId) { session ->
            synchronized(session) {
                check(session.getJob() == null) {
                    context.getString(R.string.chat_page_compress_blocked_generating)
                }
                val updated = session.tryUpdate { conversation ->
                    val candidates = conversation.legacySummaryCandidates()
                    if (candidates.isEmpty()) return@tryUpdate null
                    // 逐个 upsert，但整批只在这一次 tryUpdate 里完成，只落库一次
                    candidates.fold(conversation) { acc, candidate ->
                        val node = acc.getMessageNodeByMessageId(candidate.message.id)
                            ?: return@fold acc
                        acc.upsertMessage(
                            node.id,
                            candidate.message.copy(
                                isContextCheckpoint = true,
                                checkpointEnabled = enabled,
                            ),
                        )
                    }
                }
                if (updated == null) return@withLoadedSession
            }
            session.flush()
            dispatchInbox(conversationId)
        }
    }

    suspend fun forkConversationAtMessage(
        conversationId: Uuid,
        messageId: Uuid
    ): Conversation {
        val source = withLoadedSession(conversationId) { it.state.value }
        val existingTitles = conversationRepo.getTitlesOfAssistant(source.assistantId)
        val fork = source.fork(messageId, existingTitles, copyFile = ::copyChatFile)
            ?: throw NotFoundException("Message not found")
        // 新会话直接落库，打开时再从数据库加载
        val forkConversation = conversationStore.prepareWrite()(fork)
        conversationRepo.insertConversation(forkConversation)
        memoryConsolidationScheduler.onConversationForked(forkConversation)
        return forkConversation
    }

    private fun copyChatFile(url: String): String =
        filesManager.createChatFilesByContents(listOf(url.toUri())).firstOrNull()?.toString() ?: url

    suspend fun selectMessageNode(
        conversationId: Uuid,
        nodeId: Uuid,
        selectIndex: Int
    ) {
        mutate(conversationId) { conversation ->
            val targetNode = conversation.messageNodes.firstOrNull { it.id == nodeId }
                ?: throw NotFoundException("Message node not found")
            if (selectIndex !in targetNode.messages.indices) {
                throw BadRequestException("Invalid selectIndex")
            }
            if (targetNode.selectIndex == selectIndex) return@mutate conversation
            conversation.selectBranch(nodeId, selectIndex)
        }
    }

    // 收藏记录在单独的表里，节点上的标记只用于显示，不需要落库
    suspend fun setNodeFavorite(conversationId: Uuid, nodeId: Uuid, favorite: Boolean) {
        val session = sessionManager.get(conversationId)?.takeIf { it.isInitialized } ?: return
        session.updateMetadata(transform = { it.withNodeFavorite(nodeId, favorite) }, persist = {})
    }

    suspend fun deleteMessage(
        conversationId: Uuid,
        messageId: Uuid,
        failIfMissing: Boolean = true,
    ) {
        mutate(conversationId) { conversation ->
            conversation.deleteMessage(messageId)
                ?: if (failIfMissing) throw NotFoundException("Message not found") else conversation
        }
    }

    suspend fun deleteMessage(
        conversationId: Uuid,
        message: UIMessage,
    ) {
        deleteMessage(conversationId, message.id, failIfMissing = false)
    }

    // 停止当前会话生成任务（不清理会话缓存）
    suspend fun stopGeneration(conversationId: Uuid) {
        val session = sessionManager.get(conversationId) ?: return
        val jobs = synchronized(session) {
            session.inbox.pause()
            session.cancelJobs()
        }
        if (jobs.isEmpty()) return
        jobs.forEach { it.join() }
        if (session.isInitialized) finishInterruptedPendingTools(session)
    }
}
