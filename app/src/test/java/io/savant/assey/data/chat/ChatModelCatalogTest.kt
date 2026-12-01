package io.savant.assey.data.chat

import io.savant.assey.core.net.parseJsonObject
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 模型列表的解析规则。
 *
 * 三种形状都要认：OpenAI 的 `data[].id`、Ollama 原生接口的 `models[].name`、以及裸数组。
 * 真实端点各写各的，解析这段比请求本身更容易出错，所以单独测。
 */
class ChatModelCatalogTest {

    @Test
    fun `openai 的 data_id 列表`() {
        val payload = parseJsonObject(
            """{"object":"list","data":[{"id":"gpt-4o"},{"id":"gpt-4o-mini"}]}"""
        )
        assertEquals(listOf("gpt-4o", "gpt-4o-mini"), parseModelIds(payload!!))
    }

    @Test
    fun `ollama 原生接口的 models_name 也认`() {
        val payload = parseJsonObject(
            """{"models":[{"name":"qwen2.5:7b"},{"name":"llama3.1:8b"}]}"""
        )
        assertEquals(listOf("qwen2.5:7b", "llama3.1:8b"), parseModelIds(payload!!))
    }

    @Test
    fun `裸数组与重复项`() {
        // 裸数组不是对象，parseJsonObject 只认对象，这里直接按 JsonElement 解析
        val payload = Json.parseToJsonElement("""["a","b","a",""]""")
        assertEquals(listOf("a", "b"), parseModelIds(payload))
    }

    @Test
    fun `认不出的形状返回空列表而不是抛异常`() {
        assertEquals(emptyList<String>(), parseModelIds(parseJsonObject("""{"ok":true}""")!!))
        assertEquals(emptyList<String>(), parseModelIds(parseJsonObject("""{"data":[]}""")!!))
    }

    @Test
    fun `anthropic 的 has_more 与 last_id`() {
        val more = parseJsonObject(
            """{"data":[{"id":"claude-a"}],"has_more":true,"last_id":"claude-a"}"""
        )
        assertEquals("claude-a", nextAfterId(more!!))

        val done = parseJsonObject(
            """{"data":[{"id":"claude-a"}],"has_more":false,"last_id":"claude-a"}"""
        )
        assertNull(nextAfterId(done!!))

        // 老版本或中转可能不带 has_more，此时按「没有下一页」处理，避免无限翻页
        assertNull(nextAfterId(parseJsonObject("""{"data":[]}""")!!))
    }

    @Test
    fun `200 里摊着的错误能抽出文案`() {
        val payload = parseJsonObject(
            """{"error":{"type":"invalid_request_error","message":"invalid api key"}}"""
        )
        assertEquals("invalid api key", errorMessageOf(payload!!))
        assertNull(errorMessageOf(parseJsonObject("""{"data":[]}""")!!))
    }

    @Test
    fun `anthropic 的地址归一`() {
        // 四种填法都该收到域名根，供 v1/messages 与 v1/models 共用
        val expected = "https://api.anthropic.com"
        assertEquals(expected, anthropicBase("https://api.anthropic.com"))
        assertEquals(expected, anthropicBase("https://api.anthropic.com/"))
        assertEquals(expected, anthropicBase("https://api.anthropic.com/v1"))
        assertEquals(expected, anthropicBase("https://api.anthropic.com/v1/"))
        assertEquals(expected, anthropicBase("https://api.anthropic.com/v1/messages"))
        assertEquals(expected, anthropicBase("https://api.anthropic.com/messages"))
        assertEquals(expected, anthropicBase("https://api.anthropic.com/v1/models"))
        // 自定义路径要保留，只摘接口尾巴
        assertTrue(
            anthropicBase("https://relay.example/anthropic/v1/messages")
                .endsWith("/anthropic")
        )
    }
}
