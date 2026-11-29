package io.savant.assey.data.chat

import io.savant.assey.core.AppError
import io.savant.assey.core.net.ApiClient
import io.savant.assey.core.net.Auth
import io.savant.assey.core.net.BackendProfile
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
 * 请求构造、鉴权、取消、错误映射都在 [ApiClient]；这里只管
 * 「把对话压成 messages 数组」和「从 SSE 里抠出文本增量」。
 *
 * 不用 openai-java 的流式接口：它的 chunk 模型对「只取文本增量」太重，
 * 而且这里要能直接读 SSE 原文，兼容各家（DeepSeek / vLLM / 中转）不完全一致的返回。
 */
internal class OpenAiChatBackend(private val api: ApiClient) : ChatBackend {

    override val id: String = "openai"

    override suspend fun stream(req: ChatRequest, onDelta: (String) -> Unit): String {
        val profile = BackendProfile(
            id = "chat",
            displayName = "对话服务",
            baseUrl = req.baseUrl,
            auth = Auth.Bearer({ req.apiKey }),
            // 流式输出可能长时间没有新数据，读超时必须关掉
            timeouts = Timeouts(readSeconds = 0)
        )
        return api.stream(profile, PATH, buildBody(req)) { payload ->
            // 有些中转站会忽略 stream:true 直接回整段 JSON，这里兜一下
            val isEventStream = payload.contentType?.contains("event-stream", true) == true
            if (!isEventStream) {
                val content = parseDelta(payload.source.readUtf8())
                if (content.isNullOrEmpty()) {
                    throw AppError.BackendError(message = "模型返回的内容为空")
                }
                onDelta(content)
                return@stream content
            }

            val answer = StringBuilder()
            payload.forEachSseData { data ->
                if (data == "[DONE]") return@forEachSseData false
                val delta = parseDelta(data)
                if (!delta.isNullOrEmpty()) {
                    answer.append(delta)
                    onDelta(delta)
                }
                true
            }
            if (answer.isEmpty()) {
                throw AppError.BackendError(message = "模型没有返回任何内容，换个模型或稍后再试")
            }
            answer.toString()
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
        const val PATH = "chat/completions"
    }
}
