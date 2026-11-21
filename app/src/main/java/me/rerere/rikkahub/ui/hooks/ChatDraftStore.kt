package me.rerere.rikkahub.ui.hooks

import android.content.Context
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import me.rerere.rikkahub.utils.JsonInstant
import kotlin.uuid.Uuid

/**
 * 输入草稿的本地持久化。
 *
 * 只保存文本和附件 URI，不保存大文件本体。按会话分 key 存放在 SharedPreferences，
 * 进程被系统回收、从文件选择器返回后都能恢复。
 */
object ChatDraftStore {
    private const val PREFS_NAME = "rikkahub.chat_drafts"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun key(conversationId: Uuid): String = "draft_$conversationId"

    fun load(context: Context, conversationId: Uuid): ChatDraft? {
        val raw = prefs(context).getString(key(conversationId), null) ?: return null
        return runCatching { JsonInstant.decodeFromString<ChatDraft>(raw) }.getOrNull()
    }

    fun save(context: Context, conversationId: Uuid, draft: ChatDraft) {
        // commit 而不是 apply：进程被系统回收/文件选择器抢占时，草稿必须尽快落盘。
        runCatching {
            prefs(context).edit()
                .putString(key(conversationId), JsonInstant.encodeToString(draft))
                .commit()
        }
    }

    fun clear(context: Context, conversationId: Uuid) {
        runCatching {
            prefs(context).edit().remove(key(conversationId)).commit()
        }
    }
}
