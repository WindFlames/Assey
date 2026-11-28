package io.savant.assey.domain

import io.savant.assey.core.net.AppJson
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * sessions.json 的往返与向后兼容。
 *
 * 用户的历史对话只有这一份文件，字段名或枚举处理一变就等于清空聊天记录，
 * 所以把「旧文件仍能读」也写成用例。
 */
class ChatSerializationTest {

    @Test
    fun `round trip keeps messages and roles`() {
        val session = ChatSession(
            id = "s-1",
            title = "什么是 R8",
            createdAt = 1000L,
            updatedAt = 2000L,
            messages = listOf(
                ChatMessage(id = "m-1", role = ChatRole.USER, content = "你好", createdAt = 1100L),
                ChatMessage(
                    id = "m-2",
                    role = ChatRole.ASSISTANT,
                    content = "你好，有什么可以帮你？",
                    createdAt = 1200L
                ),
                ChatMessage(id = "m-3", role = ChatRole.ASSISTANT, content = "超时", error = true)
            )
        )

        val restored = AppJson.decodeFromString<List<ChatSession>>(
            AppJson.encodeToString(listOf(session))
        ).single()

        assertEquals(session, restored)
        // 角色按 name 存，方便人眼排查
        assertTrue(AppJson.encodeToString(session).contains("\"role\":\"USER\""))
    }

    @Test
    fun `legacy file with unknown role falls back to user`() {
        val legacy = """
            [
              {
                "id": "s-old",
                "title": "旧会话",
                "messages": [
                  { "id": "m", "role": "SYSTEM", "content": "hi" },
                  { "id": "m2" }
                ]
              }
            ]
        """.trimIndent()

        val session = AppJson.decodeFromString<List<ChatSession>>(legacy).single()

        assertEquals("s-old", session.id)
        assertEquals(ChatRole.USER, session.messages[0].role)
        assertEquals(ChatRole.USER, session.messages[1].role)
        assertEquals("", session.messages[1].content)
        assertEquals(0L, session.messages[1].createdAt)
    }
}
