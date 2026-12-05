package me.rerere.rikkahub.data.ai.tools.local

import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.sessionpool.AutoReturnPolicy
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.datastore.SilentNotifyBehavior
import me.rerere.rikkahub.data.datastore.effectiveAutoReturnPolicy
import me.rerere.rikkahub.data.datastore.effectiveSilentNotifyBehavior
import me.rerere.rikkahub.data.sessionpool.AutoReturnMode
import me.rerere.rikkahub.data.sessionpool.ReturnToSender
import me.rerere.rikkahub.data.sessionpool.SessionPoolMessage
import me.rerere.rikkahub.data.sessionpool.AutoReturnDecision
import me.rerere.rikkahub.data.sessionpool.SessionPoolStore
import me.rerere.rikkahub.data.sessionpool.resolveAutoReturn
import me.rerere.rikkahub.data.sessionpool.serialName
import me.rerere.rikkahub.data.sessionpool.memberOf
import me.rerere.rikkahub.data.sessionpool.sessionPoolOf
import me.rerere.rikkahub.service.ChatService
import org.koin.core.context.GlobalContext
import kotlin.uuid.Uuid

private const val SESSION_POOL_QUERY = "session_pool_query"
private const val SESSION_POOL_SEND = "session_pool_send"
private const val SESSION_POOL_RECEIVE = "session_pool_receive"

internal fun buildSessionPoolTools(
    settingsStore: SettingsStore,
    store: SessionPoolStore,
    conversationId: Uuid,
): List<Tool> = listOf(
    buildSessionPoolQueryTool(settingsStore, store, conversationId),
    buildSessionPoolSendTool(settingsStore, store, conversationId),
    buildSessionPoolReceiveTool(settingsStore, store, conversationId),
)

private fun buildSessionPoolQueryTool(
    settingsStore: SettingsStore,
    store: SessionPoolStore,
    conversationId: Uuid,
): Tool = Tool(
    name = SESSION_POOL_QUERY,
    description = """
        Query the current conversation's session pool. Returns the pool name and description,
        all member sessions (tag + description), the current unread count, and recent cross-session
        messages with short previews. Use this first to learn which sessions you can talk to.
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("limit", buildJsonObject {
                    put("type", "integer")
                    put("description", "Maximum number of recent messages to list (default 20, max 100)")
                })
            }
        )
    },
    execute = { input ->
        val limit = input.jsonPrimitiveOrNull("limit")?.intOrNull?.coerceIn(1, 100) ?: 20
        val settings = settingsStore.awaitLoaded()
        val pool = settings.sessionPoolOf(conversationId)
            ?: return@Tool listOf(UIMessagePart.Text(errorJson("This conversation is not in any session pool")))
        val me = pool.memberOf(conversationId)
        store.ensureLoaded()
        val messages = store.messages.value.filter { it.poolId == pool.id }
        val unread = messages.count { it.toConversationId == conversationId && conversationId !in it.readBy }
        val payload = buildJsonObject {
            putJsonObject("pool") {
                put("id", pool.id.toString())
                put("name", pool.name)
                put("description", pool.description)
                put("auto_return_enabled", pool.autoReturnEnabled)
                put("auto_return_mode", pool.autoReturnMode.name.lowercase())
                put("auto_return_policy", pool.effectiveAutoReturnPolicy().name.lowercase())
            }
            putJsonObject("me") {
                put("conversation_id", conversationId.toString())
                put("tag", me?.tag.orEmpty())
            }
            putJsonArray("members") {
                pool.members.forEach { member ->
                    add(buildJsonObject {
                        put("conversation_id", member.conversationId.toString())
                        put("tag", member.tag)
                        put("description", member.description)
                        put("active", member.active)
                    })
                }
            }
            put("unread_count", unread)
            putJsonArray("messages") {
                messages.sortedByDescending { it.createdAt }.take(limit).forEach { message ->
                    add(buildJsonObject {
                        put("id", message.id.toString())
                        put("from_tag", message.fromTag)
                        put("to_tag", message.toTag.orEmpty())
                        put("mode", message.mode)
                        put("created_at", message.createdAt)
                        put("read", conversationId in message.readBy)
                        put("return_to_sender", message.returnToSender.name.lowercase())
                        put("auto_return_mode", message.autoReturnMode.name.lowercase())
                        put("is_auto_reply", message.isAutoReply)
                        put("hop_count", message.hopCount)
                        put("awaiting_reply", message.awaitingReply)
                        put("failed", message.failed)
                        put("failed_reason", message.failedReason.orEmpty())
                        put("is_error_report", message.isErrorReport)
                        put("preview", message.content.take(160))
                    })
                }
            }
        }
        listOf(UIMessagePart.Text(payload.toString()))
    }
)

private fun buildSessionPoolSendTool(
    settingsStore: SettingsStore,
    store: SessionPoolStore,
    conversationId: Uuid,
): Tool = Tool(
    name = SESSION_POOL_SEND,
    description = """
        Send a message to another conversation in the current session pool, selected by its tag.
        mode='passive': the message is stored and the receiver must call session_pool_receive to read it.
        mode='active': the message is also injected into the receiver conversation as a session-pool notice
        and starts a new turn there (like a user message, but marked as coming from another session).
        return_to_sender asks the receiver to send its final answer back: 'on' requests a return,
        'default' and 'off' do not. auto_return_mode controls delivery ('active' wakes the sender,
        'passive' stores silently). When the pool policy is FORCED_NONE / FORCED_PASSIVE / FORCED_ACTIVE
        this parameter is ignored and the pool's mode wins. Current pool policy: ${
            settingsStore.settingsFlow.value.sessionPoolOf(conversationId)
                ?.effectiveAutoReturnPolicy()?.serialName ?: AutoReturnPolicy.NOT_FORCED.serialName
        }.
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("target_tag", buildJsonObject {
                    put("type", "string")
                    put("description", "Tag of the target session in the pool (see session_pool_query)")
                })
                put("content", buildJsonObject {
                    put("type", "string")
                    put("description", "Message content to deliver")
                })
                put("mode", buildJsonObject {
                    put("type", "string")
                    put("description", "passive (store only) or active (also start a turn in the receiver)")
                    putJsonArray("enum") { add("passive"); add("active") }
                    put("default", "passive")
                })
                put("return_to_sender", buildJsonObject {
                    put("type", "string")
                    put(
                        "description",
                        "on requests that the receiver sends its final answer back to you; " +
                            "default and off do not. Ignored when the pool forces a return mode.",
                    )
                    putJsonArray("enum") { add("default"); add("on"); add("off") }
                    put("default", "default")
                })
                put("auto_return_mode", buildJsonObject {
                    put("type", "string")
                    put("description", "inherit (follow this message's mode), active (wake the sender with a notice), passive (store silently; sender must read)")
                    putJsonArray("enum") { add("inherit"); add("active"); add("passive") }
                    put("default", "inherit")
                })
            },
            required = listOf("target_tag", "content")
        )
    },
    execute = { input ->
        val settings = settingsStore.awaitLoaded()
        val pool = settings.sessionPoolOf(conversationId)
            ?: return@Tool listOf(UIMessagePart.Text(errorJson("This conversation is not in any session pool")))
        val me = pool.memberOf(conversationId)
            ?: return@Tool listOf(UIMessagePart.Text(errorJson("Current conversation is not a member of the pool")))
        val targetTag = input.jsonPrimitiveOrNull("target_tag")?.contentOrNull
            ?: return@Tool listOf(UIMessagePart.Text(errorJson("target_tag is required")))
        val content = input.jsonPrimitiveOrNull("content")?.contentOrNull
            ?: return@Tool listOf(UIMessagePart.Text(errorJson("content is required")))
        if (content.isBlank()) return@Tool listOf(UIMessagePart.Text(errorJson("content must not be blank")))
        val target = pool.members.firstOrNull { it.tag == targetTag && it.active }
            ?: return@Tool listOf(UIMessagePart.Text(errorJson("No session with tag '$targetTag' in this pool")))
        if (target.conversationId == conversationId) {
            return@Tool listOf(UIMessagePart.Text(errorJson("Cannot send a session-pool message to yourself")))
        }
        val mode = input.jsonPrimitiveOrNull("mode")?.contentOrNull?.takeIf { it == "active" } ?: "passive"
        val returnToSender = when (input.jsonPrimitiveOrNull("return_to_sender")?.contentOrNull) {
            "on" -> ReturnToSender.ON
            "off" -> ReturnToSender.OFF
            else -> ReturnToSender.DEFAULT
        }
        val autoReturnMode = when (input.jsonPrimitiveOrNull("auto_return_mode")?.contentOrNull) {
            "active" -> AutoReturnMode.ACTIVE
            "passive" -> AutoReturnMode.PASSIVE
            else -> AutoReturnMode.INHERIT
        }
        val message = SessionPoolMessage(
            poolId = pool.id,
            fromConversationId = conversationId,
            fromTag = me.tag,
            toConversationId = target.conversationId,
            toTag = target.tag,
            content = content,
            mode = mode,
            returnToSender = returnToSender,
            autoReturnMode = autoReturnMode,
        )
        store.append(message)
        val policy = pool.effectiveAutoReturnPolicy()
        // passive 投递永久纯静默：只落盘，不插卡、不拉起
        val canStartTurn = mode == "active"
        // 和运行时同一条决策：强制值看池，NOT_FORCED 看消息自己
        val shouldReturn = canStartTurn && resolveAutoReturn(pool, message) != AutoReturnDecision.None
        var autoReturnArmed = false
        if (mode == "active") {
            // 主动模式：作为通知注入目标会话，空闲时会主动开一轮（不是真正的 USER 消息）
            val posted = runCatching {
                GlobalContext.get().get<ChatService>().postSessionPoolNotice(
                    conversationId = target.conversationId,
                    key = "session_pool:${message.id}",
                    notice = UIMessagePart.Notice(
                        title = "Session pool · ${me.tag}",
                        text = "Message from session '${me.tag}' in pool '${pool.name}':\n\n$content",
                    ),
                )
            }.getOrDefault(false)
            if (posted) {
                store.markNotified(setOf(message.id), target.conversationId)
            }
            if (posted && canStartTurn) {
                // 不论要不要回传都要挂着，错误回传靠它找到待处理消息
                store.setAwaitingReply(setOf(message.id), true)
                autoReturnArmed = shouldReturn
            }
        }
        val payload = buildJsonObject {
            put("status", "sent")
            put("message_id", message.id.toString())
            put("to_tag", target.tag)
            put("mode", mode)
            put("active_turn_started", mode == "active")
            put("return_to_sender", returnToSender.name.lowercase())
            put("auto_return_mode", autoReturnMode.name.lowercase())
            put("auto_return_policy", policy.name.lowercase())
            put("auto_return_expected", autoReturnArmed)
        }
        listOf(UIMessagePart.Text(payload.toString()))
    }
)

private fun buildSessionPoolReceiveTool(
    settingsStore: SettingsStore,
    store: SessionPoolStore,
    conversationId: Uuid,
): Tool = Tool(
    name = SESSION_POOL_RECEIVE,
    description = """
        Expand and read the full content of unread session-pool messages sent to this conversation.
        Use this when you want to see what other sessions said. The messages are marked as read
        after this call. Use limit to control how many messages are expanded (default 20).
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("limit", buildJsonObject {
                    put("type", "integer")
                    put("description", "Maximum number of unread messages to expand (default 20, max 100)")
                })
            }
        )
    },
    execute = { input ->
        val limit = input.jsonPrimitiveOrNull("limit")?.intOrNull?.coerceIn(1, 100) ?: 20
        val settings = settingsStore.awaitLoaded()
        val pool = settings.sessionPoolOf(conversationId)
            ?: return@Tool listOf(UIMessagePart.Text(errorJson("This conversation is not in any session pool")))
        store.ensureLoaded()
        val unread = store.messages.value
            .filter { it.poolId == pool.id && it.toConversationId == conversationId && conversationId !in it.readBy }
            .sortedBy { it.createdAt }
            .take(limit)
        if (unread.isNotEmpty()) {
            store.markRead(unread.map { it.id }.toSet(), conversationId)
            val returnable = unread.filter {
                resolveAutoReturn(pool, it) != AutoReturnDecision.None && !it.failed
            }
            if (returnable.isNotEmpty()) {
                store.setAwaitingReply(returnable.map { it.id }.toSet(), true)
            }
        }
        val payload = buildJsonObject {
            put("pool", pool.name)
            put("auto_return_policy", pool.effectiveAutoReturnPolicy().name.lowercase())
            put("count", unread.size)
            putJsonArray("messages") {
                unread.forEach { message ->
                    add(buildJsonObject {
                        put("id", message.id.toString())
                        put("from_tag", message.fromTag)
                        put("mode", message.mode)
                        put("created_at", message.createdAt)
                        put("return_to_sender", message.returnToSender.name.lowercase())
                        put("auto_return_mode", message.autoReturnMode.name.lowercase())
                        put("is_auto_reply", message.isAutoReply)
                        put("hop_count", message.hopCount)
                        put("failed", message.failed)
                        put("is_error_report", message.isErrorReport)
                        put("content", message.content)
                    })
                }
            }
        }
        listOf(UIMessagePart.Text(payload.toString()))
    }
)

private fun errorJson(message: String): String = buildJsonObject { put("error", message) }.toString()

private fun kotlinx.serialization.json.JsonElement.jsonPrimitiveOrNull(key: String) =
    (this as? kotlinx.serialization.json.JsonObject)?.get(key)?.let { it as? kotlinx.serialization.json.JsonPrimitive }
