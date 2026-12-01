package io.savant.assey.data.chat

import io.savant.assey.core.AppError
import io.savant.assey.core.net.Api
import io.savant.assey.core.net.Auth
import io.savant.assey.core.net.BackendProfile
import io.savant.assey.core.net.SseFrame
import io.savant.assey.core.net.Timeouts
import io.savant.assey.core.net.asArrayOrNull
import io.savant.assey.core.net.asObjectOrNull
import io.savant.assey.core.net.asStringOrNull
import io.savant.assey.core.net.parseJsonObject
import io.savant.assey.domain.ChatBackend
import io.savant.assey.domain.ChatRequest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * OpenAI Chat Completions 协议（`POST /chat/completions`，SSE `choices[].delta.content`）。
 *
 * 请求构造、鉴权、取消、错误映射都在 [Api]；
 * 这里只管「把对话压成 messages 数组」和「从事件流里抠出文本增量」。
 *
 * 事件流用 okhttp-sse 解析（见 [io.savant.assey.core.net.SseSession]），不引厂商 SDK：
 * 各家（DeepSeek / vLLM / 中转站）的 chunk 字段不完全一致，自己解析 JSON 比适配 SDK 模型更稳。
 */
internal class OpenAiChatBackend(private val api: Api) : ChatBackend {

    override val id: String = "openai"

    override suspend fun stream(req: ChatRequest, onDelta: (String) -> Unit): String {
        val profile = BackendProfile(
            id = "chat",
            displayName = "对话服务",
            // 用户可能把整条 `/chat/completions` 填进设置，摘掉后才是 baseUrl
            baseUrl = BackendProfile.stripEndpoint(req.baseUrl, CHAT_PATH),
            auth = Auth.Bearer({ req.apiKey }),
            // 流式输出可能长时间没有新数据，读超时必须关掉
            timeouts = Timeouts(readSeconds = 0)
        )
        return api.sse(profile, CHAT_PATH, buildBody(req)) { session ->
            val answer = StringBuilder()
            var plain: String? = null

            while (true) {
                val frame = session.next() ?: break
                // 中转站忽略 stream:true 时会整段返回，交给下面的非流式分支
                if (frame is SseFrame.Plain) {
                    plain = frame.body
                    break
                }
                val data = (frame as SseFrame.Event).data
                if (data.trim() == DONE) break
                parseDelta(data)?.takeIf { it.isNotEmpty() }?.let { delta ->
                    answer.append(delta)
                    onDelta(delta)
                }
            }

            val single = plain
            if (single != null) {
                val content = parseDelta(single)
                if (content.isNullOrEmpty()) {
                    throw AppError.BackendError(message = "模型返回的内容为空")
                }
                onDelta(content)
                content
            } else {
                if (answer.isEmpty()) {
                    throw AppError.BackendError(message = "模型没有返回任何内容，换个模型或稍后再试")
                }
                answer.toString()
            }
        }
    }

    private fun buildBody(req: ChatRequest): JsonObject = buildJsonObject {
        put("model", req.model)
        put("stream", true)
        put("temperature", req.temperature)
        req.maxTokens?.let { put("max_tokens", it) }
        putJsonArray("messages") {
            req.systemPrompt?.takeIf { it.isNotBlank() }?.let { prompt ->
                addJsonObject {
                    put("role", "system")
                    put("content", prompt)
                }
            }
            req.turns().forEach { turn ->
                addJsonObject {
                    put("role", turn.role)
                    put("content", turn.content)
                }
            }
        }
    }

    /** 取一段增量：兼容 delta.content（流式）与 message.content（不支持流式时的整段返回）。 */
    private fun parseDelta(payload: String): String? {
        val obj = parseJsonObject(payload) ?: return null
        obj["error"]?.asObjectOrNull()?.let { error ->
            throw AppError.BackendError(
                message = error["message"].asStringOrNull() ?: "模型返回错误"
            )
        }
        val choice = obj["choices"].asArrayOrNull()?.firstOrNull()?.asObjectOrNull() ?: return null
        return choice["delta"].asObjectOrNull()?.get("content").asStringOrNull()
            ?: choice["message"].asObjectOrNull()?.get("content").asStringOrNull()
    }

    private companion object {
        const val CHAT_PATH = "chat/completions"
        const val DONE = "[DONE]"
    }
}
