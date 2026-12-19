package me.rerere.rikkahub.data.model

import me.rerere.rikkahub.data.ai.tools.local.LocalToolOption
import me.rerere.rikkahub.utils.JsonInstant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 旧测试版把本地工具写成 `recent_chats`，读档不能挂，规范化时要清掉。 */
class LegacyLocalToolTest {
    @Suppress("DEPRECATION")
    @Test
    fun `legacy recent_chats entry still deserializes and is stripped on normalize`() {
        val json = """{"id":"00000000-0000-0000-0000-000000000001","name":"a","localTools":[{"type":"diffusion_mode"},{"type":"recent_chats"}],"hiddenLocalTools":[{"type":"recent_chats"}]}"""
        val assistant = JsonInstant.decodeFromString<Assistant>(json)

        assertEquals(
            listOf(LocalToolOption.DiffusionMode, LocalToolOption.LegacyRecentChats),
            assistant.localTools,
        )
        assertTrue(LocalToolOption.LegacyRecentChats in assistant.hiddenLocalTools)

        assertEquals(listOf(LocalToolOption.DiffusionMode), assistant.localTools.withoutLegacyLocalTools())
        assertTrue(assistant.hiddenLocalTools.withoutLegacyLocalTools().isEmpty())
    }
}
