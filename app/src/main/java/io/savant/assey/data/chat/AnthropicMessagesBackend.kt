package io.savant.assey.data.chat

import io.savant.assey.core.AppError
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
 * Anthropic **Messages** 协议：`POST /v1/messages`。
 *
 * 与 OpenAI 兼容侧的三处硬差异：
 *  - 凭据走 `x-api-key`（不是 `Authorization: Bearer`），且必须带 `anthropic-version`
 *  - `system` 是**顶层字段**，不能作为一条 `role: system` 的消息
 *  - `max_tokens` **必填**（不传直接 400），因此这里给了默认值
 *
 * 协议细节都在这几十行里，所以不再引官方 SDK：
 * 它一个包 48.8MB，R8 之后仍会让安装包多 3MB，而这里真正用到的只有一条 SSE 流。
 */
internal class AnthropicMessagesBackend(api: Api) : SseChatBackend(api) {

    override val id: String = "anthropic"

    override val decoder: ChunkDecoder = AnthropicDecoder

    override fun path(): String = PATH

    override fun profile(req: ChatRequest): BackendProfile {
        val key = req.apiKey.trim()
        if (key.isEmpty()) {
            throw AppError.InvalidInput("Anthropic 需要 API Key，请到设置页填写")
        }
        return BackendProfile(
            id = "chat",
            displayName = displayName,
            baseUrl = anthropicBase(req.baseUrl),
            auth = Auth.Token("x-api-key", { key }),
            headers = mapOf("anthropic-version" to VERSION),
            timeouts = Timeouts(readSeconds = 0)
        )
    }

    override fun body(req: ChatRequest): JsonObject = buildJsonObject {
        put("model", req.model)
        put("max_tokens", req.maxTokens ?: DEFAULT_MAX_TOKENS)
        put("stream", true)
        put("temperature", req.temperature)
        req.systemPrompt?.takeIf { it.isNotBlank() }?.let { put("system", it) }
        putJsonArray("messages") {
            req.turns().forEach { turn ->
                addJsonObject {
                    put("role", turn.role)
                    put("content", turn.content)
                }
            }
        }
    }

    private companion object {
        const val PATH = "v1/messages"
        const val VERSION = "2023-06-01"
        const val DEFAULT_MAX_TOKENS = 4096
    }
}

/**
 * 把用户填的地址收成「根地址」，路径那边固定拼 `v1/messages`。
 *
 * 用户可能填 `https://api.anthropic.com`、`.../v1`、`.../v1/messages` 甚至 `.../messages`，
 * 四种都收成域名根：这样 [AnthropicMessagesBackend] 与模型列表（`v1/models`）能共用同一个 base。
 */
internal fun anthropicBase(raw: String): String {
    val stripped = BackendProfile.stripEndpoint(
        raw,
        "v1/messages",
        "messages",
        "v1/models",
        "models"
    )
    return stripped.trim().trimEnd('/').removeSuffix("/v1").trimEnd('/')
}
