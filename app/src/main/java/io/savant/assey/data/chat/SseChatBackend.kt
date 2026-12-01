package io.savant.assey.data.chat

import io.savant.assey.core.AppError
import io.savant.assey.core.net.Api
import io.savant.assey.core.net.BackendProfile
import io.savant.assey.core.net.SseFrame
import io.savant.assey.core.net.parseJsonObject
import io.savant.assey.domain.ChatBackend
import io.savant.assey.domain.ChatRequest
import kotlinx.serialization.json.JsonObject

/**
 * 三种对话协议共用的骨架：发 SSE、逐帧解码、把增量攒成完整回答。
 *
 * 协议之间的差别只有四处，都由子类给：请求路径、请求体、鉴权/profile、[ChunkDecoder]。
 * 循环本身（含「对端忽略 stream 直接回整段 JSON」的兜底）只写一遍。
 */
internal abstract class SseChatBackend(protected val api: Api) : ChatBackend {

    /** 错误提示里的服务名，用于「对话服务返回了无法解析的内容」这类文案。 */
    protected open val displayName: String get() = "对话服务"

    protected abstract val decoder: ChunkDecoder

    protected abstract fun profile(req: ChatRequest): BackendProfile

    protected abstract fun path(): String

    protected abstract fun body(req: ChatRequest): JsonObject

    override suspend fun stream(req: ChatRequest, onDelta: (String) -> Unit): String {
        val answer = StringBuilder()

        // 对端忽略 stream:true 时会回一整个 JSON，此时 okhttp-sse 交出一帧 Plain
        var plain: String? = null

        api.sse(profile(req), path(), body(req)) { session ->
            var finished = false
            while (!finished) {
                val frame = session.next() ?: break
                if (frame is SseFrame.Plain) {
                    plain = frame.body
                    break
                }
                val event = frame as SseFrame.Event
                when (val chunk = decoder.decode(event.type, event.data)) {
                    is Chunk.Text -> if (chunk.text.isNotEmpty()) {
                        answer.append(chunk.text)
                        onDelta(chunk.text)
                    }

                    Chunk.Done -> finished = true
                    Chunk.Ignore -> Unit
                }
            }
        }

        val whole = plain
        if (whole != null) return emitWhole(whole, onDelta)

        if (answer.isEmpty()) {
            throw AppError.BackendError(message = "模型没有返回任何内容，换个模型或稍后再试")
        }
        return answer.toString()
    }

    /** 非流式响应的兜底：整段正文一次回调出去（UI 侧表现为「唰」地出现，不是逐字）。 */
    private fun emitWhole(body: String, onDelta: (String) -> Unit): String {
        val json = parseJsonObject(body)
            ?: throw AppError.BackendError(message = "$displayName 返回了无法解析的内容")
        val text = decoder.fullText(json)?.takeIf { it.isNotBlank() }
            ?: throw AppError.BackendError(message = "模型返回的内容为空")
        onDelta(text)
        return text
    }
}
