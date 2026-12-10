package io.savant.assey.domain

import io.savant.assey.core.net.AppJson
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Instant

/**
 * sessions.json 的往返与向后兼容。
 *
 * 用户的历史对话只有这一份文件，字段名或枚举处理一变就等于清空聊天记录，
 * 所以把「旧文件仍能读」也写成用例——时间戳尤其容易踩：旧版写的是 epoch 毫秒。
 */
class ChatSerializationTest {

    private fun millis(value: Long) = Instant.fromEpochMilliseconds(value)

    @Test
    fun `round trip keeps messages and roles`() {
        val session = ChatSession(
            id = "s-1",
            title = "什么是 R8",
            createdAt = millis(1000),
            updatedAt = millis(2000),
            messages = listOf(
                ChatMessage(id = "m-1", role = ChatRole.USER, content = "你好", createdAt = millis(1100)),
                ChatMessage(
                    id = "m-2",
                    role = ChatRole.ASSISTANT,
                    content = "你好，有什么可以帮你？",
                    createdAt = millis(1200)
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
        // 缺字段按「未知」补齐，不能按当前时间——否则老会话会被排到最近列表最前
        assertEquals(UnknownTime, session.messages[1].createdAt)
        assertEquals(UnknownTime, session.updatedAt)
    }

    @Test
    fun `timestamps stay epoch millis on disk and iso strings are still readable`() {
        val legacy = """
            [
              {
                "id": "s-1",
                "title": "老格式",
                "createdAt": 1700000000000,
                "updatedAt": 1700000005000,
                "messages": [ { "id": "m", "content": "hi", "createdAt": 1700000000000 } ]
              }
            ]
        """.trimIndent()

        val session = AppJson.decodeFromString<List<ChatSession>>(legacy).single()
        assertEquals(millis(1700000000000), session.createdAt)
        assertEquals(millis(1700000005000), session.updatedAt)
        assertEquals(millis(1700000000000), session.messages.single().createdAt)

        // 写回去必须还是数字：换成 ISO 字符串就等于老版本 App 读不了新文件
        val encoded = AppJson.encodeToString(session)
        assertTrue(encoded.contains("\"createdAt\":1700000000000"))

        // 万一以后有文件写成了 ISO-8601，也要能读回来
        val iso = AppJson.decodeFromString<ChatSession>(
            """{ "id": "s-2", "createdAt": "2023-11-14T22:13:20Z" }"""
        )
        assertEquals(millis(1700000000000), iso.createdAt)
    }
}
