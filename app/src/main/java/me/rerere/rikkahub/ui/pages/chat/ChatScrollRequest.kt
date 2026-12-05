package me.rerere.rikkahub.ui.pages.chat

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 从压缩记录页跳回对话时的一次性滚动请求。
 *
 * 记录页是独立路由，拿不到 ChatPage 的 LazyListState；这里存一份待处理的请求，
 * ChatPage 组合时读走并调用 `chatListState.requestScrollToItem(index)`，
 * 效果与概览页的 onJumpToMessage 一致。
 */
internal object ChatScrollRequest {
    private val _request = MutableStateFlow<Pair<String, Int>?>(null)
    val request: StateFlow<Pair<String, Int>?> = _request.asStateFlow()

    fun post(conversationId: String, index: Int) {
        _request.value = conversationId to index
    }

    fun consume() {
        _request.value = null
    }
}
