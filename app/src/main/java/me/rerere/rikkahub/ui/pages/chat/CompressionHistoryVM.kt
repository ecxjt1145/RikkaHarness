package me.rerere.rikkahub.ui.pages.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.service.ChatService
import kotlin.uuid.Uuid

/**
 * 压缩记录页：列出会话里的全部压缩检查点，支持启用/停用和删除。
 * 列表始终来自仓库的会话流，不做本地快照，改动后自然刷新。
 *
 * 必须在 Koin 里注册（[me.rerere.rikkahub.di.viewModelModule]），否则 koinViewModel 会崩。
 */
class CompressionHistoryVM(
    id: String,
    private val chatService: ChatService,
) : ViewModel() {
    private val conversationId: Uuid = Uuid.parse(id)

    val conversation: StateFlow<Conversation> = chatService.getConversationFlow(conversationId)

    /** 会话正在生成：改动会和写回复抢同一个会话，禁止操作 */
    val isGenerating: StateFlow<Boolean> = chatService
        .getGenerationJobStateFlow(conversationId)
        .map { job -> job?.isActive == true }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    init {
        chatService.addConversationReference(conversationId)
        viewModelScope.launch {
            chatService.initializeConversation(conversationId)
        }
    }

    override fun onCleared() {
        chatService.removeConversationReference(conversationId)
    }

    fun setCheckpointEnabled(messageId: Uuid, enabled: Boolean) {
        viewModelScope.launch {
            runCatching {
                chatService.setCheckpointEnabled(conversationId, messageId, enabled)
            }
        }
    }

    fun deleteCheckpoint(messageId: Uuid) {
        viewModelScope.launch {
            runCatching {
                chatService.deleteMessage(conversationId, messageId, failIfMissing = false)
            }
        }
    }

    fun adoptLegacySummary(messageId: Uuid) {
        viewModelScope.launch {
            runCatching {
                chatService.adoptLegacySummary(conversationId, messageId)
            }
        }
    }

    fun adoptAllLegacySummaries() {
        viewModelScope.launch {
            runCatching {
                chatService.adoptAllLegacySummaries(conversationId)
            }
        }
    }
}
