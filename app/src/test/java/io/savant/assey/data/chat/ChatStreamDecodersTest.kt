package io.savant.assey.data.chat

import io.savant.assey.core.AppError
import io.savant.assey.core.net.parseJsonObject
import io.savant.assey.domain.ChatProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 三套流式解码器与模型列表解析的验证。
 *
 * 全部是纯字符串进、结构体出，不需要起服务器——这也是不引厂商 SDK 换来的好处：
 * SDK 把一帧包成自家对象，想测就得先伪造一个事件流。
 */
class ChatStreamDecodersTest {

    // ---------------- Chat Completions ----------------

    @Test
    fun `chat completions 逐段取 delta_content`() {
        val decoder = ChatCompletionsDecoder
        assertEquals(
            Chunk.Text("你"),
            decoder.decode(null, """{"choices":[{"delta":{"content":"你"}}]}""")
        )
        assertEquals(
            Chunk.Text("好"),
            decoder.decode(null, """{"choices":[{"delta":{"content":"好"}}]}""")
        )
        assertEquals(Chunk.Done, decoder.decode(null, "[DONE]"))
    }

    @Test
    fun `chat completions 兼容分段数组与 message_content`() {
        val decoder = ChatCompletionsDecoder
        // 部分厂商把 content 拆成 [{type:text,text:...}]
        assertEquals(
            Chunk.Text("分段"),
            decoder.decode(
                null,
                """{"choices":[{"delta":{"content":[{"type":"text","text":"分"},{"type":"text","text":"段"}]}}]}"""
            )
        )
        // 中转忽略 stream 时会把整段答案塞进 message
        assertEquals(
            Chunk.Text("整段"),
            decoder.decode(null, """{"choices":[{"message":{"content":"整段"}}]}""")
        )
    }

    @Test
    fun `chat completions 流里报错会抛出后端错误`() {
        val error = runCatching {
            ChatCompletionsDecoder.decode(null, """{"error":{"message":"quota exceeded"}}""")
        }.exceptionOrNull()

        assertTrue("期望 BackendError，实际 $error", error is AppError.BackendError)
        assertEquals("quota exceeded", error?.message)
    }

    @Test
    fun `chat completions 的非流式响应能整段取出来`() {
        val body = parseJsonObject(
            """{"choices":[{"message":{"content":"第一段"}},{"message":{"content":"第二段"}}]}"""
        )
        assertEquals("第一段第二段", ChatCompletionsDecoder.fullText(body!!))
    }

    // ---------------- Responses ----------------

    @Test
    fun `responses 只认 output_text_delta 并认 completed 收尾`() {
        val decoder = ResponsesDecoder
        assertEquals(
            Chunk.Text("你"),
            decoder.decode(
                "response.output_text.delta",
                """{"type":"response.output_text.delta","delta":"你"}"""
            )
        )
        // 过程类事件不该吐字
        assertEquals(
            Chunk.Ignore,
            decoder.decode("response.output_item.added", """{"type":"response.output_item.added"}""")
        )
        assertEquals(Chunk.Done, decoder.decode("response.completed", """{"type":"response.completed"}"""))
    }

    @Test
    fun `responses 的 failed 事件抛出服务端原因`() {
        val error = runCatching {
            ResponsesDecoder.decode(
                "response.failed",
                """{"type":"response.failed","response":{"error":{"message":"model not found"}}}"""
            )
        }.exceptionOrNull()

        assertTrue("期望 BackendError，实际 $error", error is AppError.BackendError)
        assertEquals("model not found", error?.message)
    }

    @Test
    fun `responses 的非流式响应按 output_content_text 拼`() {
        val body = parseJsonObject(
            """
            {"output":[
              {"type":"message","content":[{"type":"output_text","text":"甲"}]},
              {"type":"message","content":[{"type":"output_text","text":"乙"}]}
            ]}
            """.trimIndent()
        )
        assertEquals("甲乙", ResponsesDecoder.fullText(body!!))
    }

    // ---------------- Anthropic Messages ----------------

    @Test
    fun `messages 取 text_delta 并跳过思考块`() {
        val decoder = AnthropicDecoder
        assertEquals(
            Chunk.Text("你好"),
            decoder.decode(
                "content_block_delta",
                """{"type":"content_block_delta","delta":{"type":"text_delta","text":"你好"}}"""
            )
        )
        // 推理内容不是正文
        assertEquals(
            Chunk.Ignore,
            decoder.decode(
                "content_block_delta",
                """{"type":"content_block_delta","delta":{"type":"thinking_delta","thinking":"嗯…"}}"""
            )
        )
        // 工具入参也不是正文
        assertEquals(
            Chunk.Ignore,
            decoder.decode(
                "content_block_delta",
                """{"type":"content_block_delta","delta":{"type":"input_json_delta","partial_json":"{}"}}"""
            )
        )
        assertEquals(Chunk.Done, decoder.decode("message_stop", """{"type":"message_stop"}"""))
    }

    @Test
    fun `messages 的首块文本可能直接放在 content_block_start`() {
        assertEquals(
            Chunk.Text("开头"),
            AnthropicDecoder.decode(
                "content_block_start",
                """{"type":"content_block_start","content_block":{"type":"text","text":"开头"}}"""
            )
        )
        // 思考块的 start 也一样要跳过
        assertEquals(
            Chunk.Ignore,
            AnthropicDecoder.decode(
                "content_block_start",
                """{"type":"content_block_start","content_block":{"type":"thinking","thinking":""}}"""
            )
        )
    }

    @Test
    fun `messages 的错误事件取 error_message`() {
        val error = runCatching {
            AnthropicDecoder.decode(
                "error",
                """{"type":"error","error":{"type":"overloaded_error","message":"Overloaded"}}"""
            )
        }.exceptionOrNull()

        assertTrue("期望 BackendError，实际 $error", error is AppError.BackendError)
        assertEquals("Overloaded", error?.message)
    }

    @Test
    fun `messages 的非流式响应只拼 text 块`() {
        val body = parseJsonObject(
            """{"content":[{"type":"thinking","thinking":"略"},{"type":"text","text":"答复"}]}"""
        )
        assertEquals("答复", AnthropicDecoder.fullText(body!!))
    }

    // ---------------- 协议识别 ----------------

    @Test
    fun `自动识别只把 anthropic 地址判成 Messages`() {
        assertEquals(
            ChatProtocol.ANTHROPIC,
            ChatProtocol.AUTO.resolve("https://api.anthropic.com")
        )
        assertEquals(
            ChatProtocol.ANTHROPIC,
            ChatProtocol.AUTO.resolve("https://relay.example/claude")
        )
        // 其余一律走兼容面最广的 Chat Completions
        assertEquals(
            ChatProtocol.CHAT_COMPLETIONS,
            ChatProtocol.AUTO.resolve("https://api.deepseek.com/v1")
        )
        // 显式选了就照做，不再猜
        assertEquals(
            ChatProtocol.RESPONSES,
            ChatProtocol.RESPONSES.resolve("https://api.anthropic.com")
        )
    }
}
