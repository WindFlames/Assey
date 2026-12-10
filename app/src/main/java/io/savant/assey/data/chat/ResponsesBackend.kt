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


internal class ResponsesBackend(api: Api) : SseChatBackend(api) {

    override val id: String = "responses"

    override val decoder: ChunkDecoder = ResponsesDecoder

    override fun path(): String = PATH

    override fun profile(req: ChatRequest): BackendProfile = BackendProfile(
        id = "chat",
        displayName = displayName,
        baseUrl = BackendProfile.stripEndpoint(req.baseUrl, PATH, CHAT_PATH, MODELS_PATH),
        auth = Auth.Bearer({ req.apiKey }),
        timeouts = Timeouts(readSeconds = 0)
    )

    override fun body(req: ChatRequest): JsonObject = buildJsonObject {
        put("model", req.model)
        put("stream", true)
        req.systemPrompt?.takeIf { it.isNotBlank() }?.let { put("instructions", it) }
        req.maxTokens?.let { put("max_output_tokens", it) }
        putJsonArray("input") {
            req.turns().forEach { turn ->
                addJsonObject {
                    put("role", turn.role)
                    // content 用纯字符串即可，Responses 接受这种最简形态；
                    // 用 {type:"input_text"} 分段写法反而在部分中转上不被支持
                    put("content", turn.content)
                }
            }
        }
    }

    private companion object {
        const val PATH = "responses"
        const val CHAT_PATH = "chat/completions"
        const val MODELS_PATH = "models"
    }
}
