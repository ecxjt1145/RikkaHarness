package me.rerere.rikkahub.data.sessionpool

import me.rerere.rikkahub.data.datastore.SessionPoolConfig
import me.rerere.rikkahub.data.datastore.effectiveAutoReturnPolicy
import me.rerere.rikkahub.utils.JsonInstant
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.uuid.Uuid

class SessionPoolAutoReturnTest {
    private fun pool(
        policy: AutoReturnPolicy,
        enabled: Boolean = false,
        mode: AutoReturnMode = AutoReturnMode.INHERIT,
    ) = SessionPoolConfig(
        name = "pool",
        autoReturnEnabled = enabled,
        autoReturnMode = mode,
        autoReturnPolicy = policy,
    )

    private fun message(
        returnToSender: ReturnToSender = ReturnToSender.DEFAULT,
        autoReturnMode: AutoReturnMode = AutoReturnMode.INHERIT,
        mode: String = "passive",
        isAutoReply: Boolean = false,
        hopCount: Int = 0,
        replyToMessageId: Uuid? = null,
    ) = SessionPoolMessage(
        poolId = Uuid.random(),
        fromConversationId = Uuid.random(),
        fromTag = "a",
        toConversationId = Uuid.random(),
        content = "hi",
        mode = mode,
        returnToSender = returnToSender,
        autoReturnMode = autoReturnMode,
        isAutoReply = isAutoReply,
        hopCount = hopCount,
        replyToMessageId = replyToMessageId,
    )

    // ---- 决策矩阵 ----

    @Test
    fun `not forced plus on plus passive returns passively`() {
        val decision = resolveAutoReturn(
            pool(AutoReturnPolicy.NOT_FORCED),
            message(ReturnToSender.ON, AutoReturnMode.PASSIVE),
        )
        assertEquals(AutoReturnDecision.Passive, decision)
    }

    @Test
    fun `not forced plus on plus active returns actively`() {
        val decision = resolveAutoReturn(
            pool(AutoReturnPolicy.NOT_FORCED),
            message(ReturnToSender.ON, AutoReturnMode.ACTIVE),
        )
        assertEquals(AutoReturnDecision.Active, decision)
    }

    @Test
    fun `not forced plus on plus inherit follows an active message mode`() {
        val decision = resolveAutoReturn(
            pool(AutoReturnPolicy.NOT_FORCED),
            message(ReturnToSender.ON, AutoReturnMode.INHERIT, mode = "active"),
        )
        assertEquals(AutoReturnDecision.Active, decision)
    }

    @Test
    fun `not forced plus on plus inherit follows a passive message mode`() {
        val decision = resolveAutoReturn(
            pool(AutoReturnPolicy.NOT_FORCED),
            message(ReturnToSender.ON, AutoReturnMode.INHERIT, mode = "passive"),
        )
        assertEquals(AutoReturnDecision.Passive, decision)
    }

    @Test
    fun `not forced plus default returns nothing`() {
        val decision = resolveAutoReturn(
            pool(AutoReturnPolicy.NOT_FORCED),
            message(ReturnToSender.DEFAULT),
        )
        assertEquals(AutoReturnDecision.None, decision)
    }

    @Test
    fun `not forced plus off returns nothing`() {
        val decision = resolveAutoReturn(
            pool(AutoReturnPolicy.NOT_FORCED),
            message(ReturnToSender.OFF),
        )
        assertEquals(AutoReturnDecision.None, decision)
    }

    @Test
    fun `forced none ignores an on message`() {
        val decision = resolveAutoReturn(
            pool(AutoReturnPolicy.FORCED_NONE),
            message(ReturnToSender.ON, AutoReturnMode.ACTIVE),
        )
        assertEquals(AutoReturnDecision.None, decision)
    }

    @Test
    fun `forced passive ignores an active message`() {
        val decision = resolveAutoReturn(
            pool(AutoReturnPolicy.FORCED_PASSIVE),
            message(ReturnToSender.ON, AutoReturnMode.ACTIVE),
        )
        assertEquals(AutoReturnDecision.Passive, decision)
    }

    @Test
    fun `forced active ignores an off message`() {
        val decision = resolveAutoReturn(
            pool(AutoReturnPolicy.FORCED_ACTIVE),
            message(ReturnToSender.OFF),
        )
        assertEquals(AutoReturnDecision.Active, decision)
    }

    @Test
    fun `auto reply is never returned`() {
        AutoReturnPolicy.entries.forEach { policy ->
            val decision = resolveAutoReturn(
                pool(policy),
                message(ReturnToSender.ON, AutoReturnMode.ACTIVE, isAutoReply = true),
            )
            assertEquals("policy=$policy", AutoReturnDecision.None, decision)
        }
    }

    @Test
    fun `a message that already hopped once is never returned`() {
        AutoReturnPolicy.entries.forEach { policy ->
            val decision = resolveAutoReturn(
                pool(policy),
                message(ReturnToSender.ON, AutoReturnMode.ACTIVE, hopCount = 1),
            )
            assertEquals("policy=$policy", AutoReturnDecision.None, decision)
        }
    }

    @Test
    fun `a reply that points at another message is never returned`() {
        AutoReturnPolicy.entries.forEach { policy ->
            val decision = resolveAutoReturn(
                pool(policy),
                message(
                    ReturnToSender.ON,
                    AutoReturnMode.ACTIVE,
                    replyToMessageId = Uuid.random(),
                ),
            )
            assertEquals("policy=$policy", AutoReturnDecision.None, decision)
        }
    }

    // ---- 持久化 ----

    @Test
    fun `legacy off deserializes to not forced`() {
        // 旧数据的 "off" 是「强制开关当时是关的」，必须回到不强制，
        // 否则历史用户会重新落入「消息级 return_to_sender 被吞」的 bug
        val decoded = JsonInstant.decodeFromString(AutoReturnPolicySerializer, "\"off\"")

        assertEquals(AutoReturnPolicy.NOT_FORCED, decoded)
    }

    @Test
    fun `the four policies round-trip through their serial names`() {
        listOf(
            AutoReturnPolicy.NOT_FORCED to "not_forced",
            AutoReturnPolicy.FORCED_NONE to "forced_none",
            AutoReturnPolicy.FORCED_PASSIVE to "forced_passive",
            AutoReturnPolicy.FORCED_ACTIVE to "forced_active",
        ).forEach { (policy, name) ->
            val encoded = JsonInstant.encodeToString(AutoReturnPolicySerializer, policy)
            assertEquals("\"$name\"", encoded)
            assertEquals(policy, JsonInstant.decodeFromString(AutoReturnPolicySerializer, encoded))
            assertEquals(name, policy.serialName)
        }
    }

    @Test
    fun `an unknown stored policy falls back to not forced`() {
        assertEquals(
            AutoReturnPolicy.NOT_FORCED,
            JsonInstant.decodeFromString(AutoReturnPolicySerializer, "\"something_else\""),
        )
    }

    @Test
    fun `absent policy with the legacy switch off reads as not forced`() {
        // 从未重新保存过的池：新字段不存在，旧开关是关的
        val json = """
            {
              "name": "legacy pool",
              "autoReturnEnabled": false,
              "autoReturnMode": "inherit"
            }
        """.trimIndent()

        val config = JsonInstant.decodeFromString<SessionPoolConfig>(json)

        assertEquals(AutoReturnPolicy.NOT_FORCED, config.autoReturnPolicy)
        assertEquals(AutoReturnPolicy.NOT_FORCED, config.effectiveAutoReturnPolicy())
    }

    @Test
    fun `absent policy with the legacy switch on and active mode reads as forced active`() {
        val json = """
            {
              "name": "legacy pool",
              "autoReturnEnabled": true,
              "autoReturnMode": "active"
            }
        """.trimIndent()

        val config = JsonInstant.decodeFromString<SessionPoolConfig>(json)

        // 新字段缺省是不强制，但旧字段仍然能把它推导成强制活跃
        assertEquals(AutoReturnPolicy.NOT_FORCED, config.autoReturnPolicy)
        assertEquals(AutoReturnPolicy.FORCED_ACTIVE, config.effectiveAutoReturnPolicy())
    }

    @Test
    fun `absent policy with the legacy switch on and passive mode reads as forced passive`() {
        val json = """
            {
              "name": "legacy pool",
              "autoReturnEnabled": true,
              "autoReturnMode": "passive"
            }
        """.trimIndent()

        val config = JsonInstant.decodeFromString<SessionPoolConfig>(json)

        assertEquals(AutoReturnPolicy.FORCED_PASSIVE, config.effectiveAutoReturnPolicy())
    }

    @Test
    fun `an explicitly stored forced value survives the legacy fields`() {
        val json = """
            {
              "name": "pool",
              "autoReturnEnabled": true,
              "autoReturnMode": "active",
              "autoReturnPolicy": "forced_none"
            }
        """.trimIndent()

        val config = JsonInstant.decodeFromString<SessionPoolConfig>(json)

        assertEquals(AutoReturnPolicy.FORCED_NONE, config.autoReturnPolicy)
        assertEquals(AutoReturnPolicy.FORCED_NONE, config.effectiveAutoReturnPolicy())
    }
}
