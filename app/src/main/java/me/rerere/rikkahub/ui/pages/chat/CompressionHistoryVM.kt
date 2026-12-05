package me.rerere.rikkahub.ui.pages.chat

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.model.Conversation
import me.rerere.rikkahub.service.ChatService
import kotlin.uuid.Uuid

/**
 * 压缩历史页：列出会话里的全部压缩检查点，支持启用/停用和删除。
 * 列表始终来自仓库的会话流，不做本地快照，改动后自然刷新。
 */
class CompressionHistoryVM(
    id: String,
    private val context: Application,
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
            }.onFailure { error ->
                chatService.addError(
                    error = error,
                    conversationId = conversationId,
                    title = context.getString(R.string.error_title_operation),
                )
            }
        }
    }

    fun deleteCheckpoint(messageId: Uuid) {
        viewModelScope.launch {
            runCatching {
                chatService.deleteMessage(conversationId, messageId, failIfMissing = false)
            }.onFailure { error ->
                chatService.addError(
                    error = error,
                    conversationId = conversationId,
                    title = context.getString(R.string.error_title_operation),
                )
            }
        }
    }
}
