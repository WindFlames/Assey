package io.savant.assey.data.chat

import io.savant.assey.core.net.Api
import io.savant.assey.core.net.Auth
import io.savant.assey.core.net.BackendProfile
import io.savant.assey.core.net.Timeouts
import io.savant.assey.domain.ChatRequest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * OpenAI **Chat Completions** 协议：`POST /chat/completions`。
 *
 * 兼容面最广——DeepSeek、vLLM、Ollama、各类中转站都认这套，
 * 所以「自动识别」认不出 Anthropic 时一律落到这里。
 *
 * 请求构造、鉴权、取消、HTTP 错误映射都在 [Api]；本类只负责把对话压成 `messages` 数组，
 * 以及把解出来的增量转给 [SseChatBackend] 的循环。
 */
internal class ChatCompletionsBackend(api: Api) : SseChatBackend(api) {

    override val id: String = "chat-completions"

    override val decoder: ChunkDecoder = ChatCompletionsDecoder

    override fun path(): String = PATH

    override fun profile(req: ChatRequest): BackendProfile = BackendProfile(
        id = "chat",
        displayName = displayName,
        // 用户可能把整条 `/chat/completions`、`/responses` 或 `/models` 填进设置，摘掉后才是 baseUrl
        baseUrl = BackendProfile.stripEndpoint(req.baseUrl, PATH, RESPONSES_PATH, MODELS_PATH),
        auth = Auth.Bearer({ req.apiKey }),
        // 流式输出可能长时间没有新数据，读超时必须关掉
        timeouts = Timeouts(readSeconds = 0)
    )

    override fun body(req: ChatRequest): JsonObject = buildJsonObject {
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

    private companion object {
        const val PATH = "chat/completions"
        const val RESPONSES_PATH = "responses"
        const val MODELS_PATH = "models"
    }
}
