package io.savant.assey.data.chat

import io.savant.assey.core.AppError
import io.savant.assey.core.net.ApiClient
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
 * Anthropic Messages 协议（`POST /v1/messages`，SSE `content_block_delta.delta.text`）。
 *
 * 与 OpenAI 的差异全部收在本类：
 *  - 路径是 `/v1/messages`，不是 `/chat/completions`；
 *  - 凭据走 `x-api-key`，并必须带 `anthropic-version`；
 *  - `system` 是顶层字段，不进 messages；
 *  - `max_tokens` 必填；
 *  - 流式事件的类型写在 data 的 `type` 里，结束是 `message_stop` 而不是 `[DONE]`。
 *
 * 上下文顺序由 [turns] 统一裁剪：首条必须是 user、不能有连续同角色。
 */
internal class AnthropicChatBackend(private val api: ApiClient) : ChatBackend {

    override val id: String = "anthropic"

    override suspend fun stream(req: ChatRequest, onDelta: (String) -> Unit): String {
        val profile = BackendProfile(
            id = "chat",
            displayName = "对话服务",
            baseUrl = req.baseUrl,
            // Anthropic 不认 Authorization: Bearer
            auth = Auth.Token(HEADER_API_KEY, { req.apiKey }),
            headers = mapOf(HEADER_VERSION to API_VERSION),
            timeouts = Timeouts(readSeconds = 0)
        )
        return api.sse(profile, pathFor(req.baseUrl), buildBody(req)) { session ->
            val answer = StringBuilder()
            var plain: String? = null

            loop@ while (true) {
                val frame = session.next() ?: break
                // 中转站忽略 stream:true 时会整段返回
                if (frame is SseFrame.Plain) {
                    plain = frame.body
                    break
                }
                val event = parseJsonObject((frame as SseFrame.Event).data) ?: continue
                when (event["type"].asStringOrNull()) {
                    "content_block_delta" -> extractDelta(event)?.let { text ->
                        answer.append(text)
                        onDelta(text)
                    }

                    // 个别中转会把首个文本块直接放在 start 事件里
                    "content_block_start" -> extractBlockText(event)?.let { text ->
                        answer.append(text)
                        onDelta(text)
                    }

                    "message_stop" -> break@loop

                    "error" -> throw AppError.BackendError(
                        message = event["error"].asObjectOrNull()?.get("message").asStringOrNull()
                            ?: "模型返回错误"
                    )

                    else -> Unit
                }
            }

            val single = plain
            if (single != null) {
                val text = parseMessage(single)
                if (text.isEmpty()) {
                    throw AppError.BackendError(message = "模型返回的内容为空")
                }
                onDelta(text)
                text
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
        // Anthropic 必填；没指定时给一个够用的默认值
        put("max_tokens", req.maxTokens ?: DEFAULT_MAX_TOKENS)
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

    /** 非流式整段返回：`content` 是块数组，把文本块拼起来。 */
    private fun parseMessage(raw: String): String {
        val obj = parseJsonObject(raw) ?: return ""
        obj["error"].asObjectOrNull()?.let { error ->
            throw AppError.BackendError(
                message = error["message"].asStringOrNull() ?: "模型返回错误"
            )
        }
        return obj["content"].asArrayOrNull().orEmpty()
            .mapNotNull { block -> block.asObjectOrNull()?.get("text").asStringOrNull() }
            .joinToString("")
    }

    private fun extractDelta(event: JsonObject): String? =
        event["delta"].asObjectOrNull()?.get("text").asStringOrNull()?.takeIf { it.isNotEmpty() }

    private fun extractBlockText(event: JsonObject): String? =
        event["content_block"].asObjectOrNull()?.get("text").asStringOrNull()?.takeIf { it.isNotEmpty() }

    /**
     * Base URL 填到 `/v1` 为止（官方就是 `https://api.anthropic.com/v1`）；
     * 只填域名时自动补成 `/v1/messages`，省得用户踩路径坑。
     * 已经填了完整 `/v1/messages` 的，[BackendProfile.endpoint] 不会重复追加。
     */
    private fun pathFor(baseUrl: String): String =
        if (baseUrl.trim().trimEnd('/').endsWith("/v1")) MESSAGES_PATH else "v1/$MESSAGES_PATH"

    private companion object {
        const val MESSAGES_PATH = "messages"
        const val HEADER_API_KEY = "x-api-key"
        const val HEADER_VERSION = "anthropic-version"
        const val API_VERSION = "2023-06-01"
        const val DEFAULT_MAX_TOKENS = 4096
    }
}
