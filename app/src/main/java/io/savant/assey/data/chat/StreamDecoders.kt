package io.savant.assey.data.chat

import io.savant.assey.core.AppError
import io.savant.assey.core.net.asArrayOrNull
import io.savant.assey.core.net.asObjectOrNull
import io.savant.assey.core.net.asStringOrNull
import io.savant.assey.core.net.parseJsonObject
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 从一帧事件里读到的东西。
 *
 * 只区分「有文本」「结束了」「无关」三种：三种协议的流里有大量进度类事件
 * （`response.in_progress`、`message_delta`、`ping`），都没有正文，
 * 让解码器自己判断要不要吐字，上层循环就不用按协议分支了。
 */
internal sealed interface Chunk {

    data class Text(val text: String) : Chunk

    /** 流可以收了（`[DONE]`、`message_stop`、`response.completed`）。 */
    data object Done : Chunk

    /** 与正文无关的帧，跳过。 */
    data object Ignore : Chunk
}

/**
 * 一种协议的流式解码器。
 *
 * 三个实现都是**纯函数**（输入一帧字符串、输出 [Chunk]），不发请求、不持有连接，
 * 所以能直接单测：构造一段真实的 SSE 数据丢进去，断言吐出的文本。
 * 这也是不用厂商 SDK 的主要理由——SDK 把「一帧」包成了只有它自己认识的对象，
 * 想测就得先起一个假服务器。
 */
internal interface ChunkDecoder {

    /**
     * 解一帧。
     *
     * [type] 是 SSE 的 `event:` 字段（Anthropic 与 Responses 会写，Chat Completions 通常为空），
     * 部分实现同时把类型塞在 JSON 的 `type` 里，两者取其一即可。
     * 服务端在流里报错时直接抛 [AppError]，由上层统一展示。
     */
    fun decode(type: String?, data: String): Chunk

    /** 对端忽略 `stream: true`、直接回整段 JSON 时，从响应体里取正文。 */
    fun fullText(body: JsonObject): String?
}

// ---------------------------------------------------------------------------
// OpenAI Chat Completions：choices[].delta.content
// ---------------------------------------------------------------------------

/**
 * `POST /chat/completions`。
 *
 * 兼容面最宽，也最不统一：`content` 可能是字符串，也可能是 `[{type,text}]` 分段数组；
 * 中转站有时把整段答案塞在 `choices[].message.content` 里（忽略 stream 的表现）。
 * 三种形态都在这里兜住。
 */
internal object ChatCompletionsDecoder : ChunkDecoder {

    private const val DONE = "[DONE]"

    override fun decode(type: String?, data: String): Chunk {
        val payload = data.trim()
        if (payload == DONE) return Chunk.Done
        val body = parseJsonObject(payload) ?: return Chunk.Ignore
        body.serviceError()?.let { throw it }
        // 只取第一个 choice：本项目的请求不带 n，多候选场景在这里没有意义
        val choice = body["choices"].asArrayOrNull()?.firstOrNull().asObjectOrNull()
        return choice?.choiceText()?.let { Chunk.Text(it) } ?: Chunk.Ignore
    }

    override fun fullText(body: JsonObject): String? {
        body.serviceError()?.let { throw it }
        return body["choices"].asArrayOrNull()
            ?.mapNotNull { it.asObjectOrNull()?.choiceText() }
            ?.joinToString("")
            ?.takeIf { it.isNotEmpty() }
    }
}

// ---------------------------------------------------------------------------
// OpenAI Responses：response.output_text.delta
// ---------------------------------------------------------------------------

/**
 * `POST /responses`（OpenAI 新版接口）。
 *
 * 与 Chat Completions 的差别不止路径：请求体用 `input` 而不是 `messages`，
 * 令牌上限叫 `max_output_tokens`，流里的正文只出现在 `response.output_text.delta`，
 * 结束标志是 `response.completed`（而不是 `[DONE]`）。
 */
internal object ResponsesDecoder : ChunkDecoder {

    override fun decode(type: String?, data: String): Chunk {
        val body = parseJsonObject(data.trim()) ?: return Chunk.Ignore
        val kind = body["type"].asStringOrNull() ?: type.orEmpty()
        return when (kind) {
            // 正文增量；`response.refusal.delta` 也带 delta 字段，但那是拒答说明，不当正文
            "response.output_text.delta" -> body["delta"].asStringOrNull()
                ?.let { Chunk.Text(it) } ?: Chunk.Ignore

            "response.completed", "response.incomplete" -> Chunk.Done

            "response.failed", "error" -> {
                // failed 事件的错误常常嵌在 response 里：{"response":{"error":{"message":...}}}
                val nested = body["response"].asObjectOrNull()?.serviceError()
                throw nested ?: body.serviceError()
                ?: AppError.BackendError(message = "模型返回错误，请稍后重试")
            }

            // in_progress / output_item.added / content_part.added / done 系列都没有正文
            else -> Chunk.Ignore
        }
    }

    override fun fullText(body: JsonObject): String? {
        body.serviceError()?.let { throw it }
        return body["output"].asArrayOrNull()
            ?.mapNotNull { it.asObjectOrNull() }
            ?.flatMap { item -> item["content"].asArrayOrNull().orEmpty() }
            ?.mapNotNull { part -> part.asObjectOrNull()?.get("text").asStringOrNull() }
            ?.joinToString("")
            ?.takeIf { it.isNotEmpty() }
    }
}

// ---------------------------------------------------------------------------
// Anthropic Messages：content_block_delta
// ---------------------------------------------------------------------------

/**
 * `POST /v1/messages`。
 *
 * Anthropic 的流把「文本块开始 / 增量 / 结束」拆成独立事件，正文只在两类事件里：
 *  - `content_block_delta` 且 `delta.type == text_delta`（思考块是 `thinking_delta`，跳过）
 *  - `content_block_start` 且 `content_block.type == text`（个别中转把首段直接塞这里）
 * `message_stop` 收流，`event: error` 带 `error.message`。
 */
internal object AnthropicDecoder : ChunkDecoder {

    override fun decode(type: String?, data: String): Chunk {
        val body = parseJsonObject(data.trim()) ?: return Chunk.Ignore
        val kind = body["type"].asStringOrNull() ?: type.orEmpty()
        return when (kind) {
            "content_block_delta" -> {
                val delta = body["delta"].asObjectOrNull()
                val deltaType = delta?.get("type").asStringOrNull()
                // thinking_delta 是推理过程，input_json_delta 是工具入参，都不是要展示的正文
                if (deltaType != null && deltaType != "text_delta") {
                    Chunk.Ignore
                } else {
                    delta?.get("text").asStringOrNull()?.let { Chunk.Text(it) } ?: Chunk.Ignore
                }
            }

            "content_block_start" -> {
                val block = body["content_block"].asObjectOrNull()
                if (block == null || block["type"].asStringOrNull() != "text") {
                    Chunk.Ignore
                } else {
                    block["text"].asStringOrNull()?.let { Chunk.Text(it) } ?: Chunk.Ignore
                }
            }

            "message_stop" -> Chunk.Done

            "error" -> throw body.serviceError()
                ?: AppError.BackendError(message = "模型返回错误，请稍后重试")

            // message_start / message_delta / content_block_stop / ping
            else -> Chunk.Ignore
        }
    }

    override fun fullText(body: JsonObject): String? {
        body.serviceError()?.let { throw it }
        return body["content"].asArrayOrNull()
            ?.mapNotNull { it.asObjectOrNull() }
            ?.filter { it["type"].asStringOrNull() == "text" }
            ?.mapNotNull { it["text"].asStringOrNull() }
            ?.joinToString("")
            ?.takeIf { it.isNotEmpty() }
    }
}

// ---------------------------------------------------------------------------
// 共用的小工具
// ---------------------------------------------------------------------------

/**
 * 从 Chat Completions 的一个 choice 里取正文。
 *
 * 流式读 `delta.content`，整段返回读 `message.content`；两者都可能是分段数组。
 */
private fun JsonObject.choiceText(): String? {
    val content = this["delta"].asObjectOrNull()?.get("content")
        ?: this["message"].asObjectOrNull()?.get("content")
    return content.asText()
}

/** 字符串原样取；分段数组（`[{type:"text",text:"..."}]`）拼接。 */
private fun JsonElement?.asText(): String? = when (this) {
    is JsonPrimitive -> asStringOrNull()
    else -> asArrayOrNull()
        ?.mapNotNull { part -> part.asObjectOrNull()?.get("text").asStringOrNull() }
        ?.joinToString("")
}

/**
 * 各家在流里报错的形状：`{"error":{"message":"..."}}`、
 * `{"error":{"type":"overloaded_error","message":"..."}}`、
 * Responses 的 `{"error":{"code":"...","message":"..."}}`。
 * 取不到 message 时返回通用错误，至少让用户知道是服务端拒的。
 */
private fun JsonObject.serviceError(): AppError? {
    val error = this["error"] as? JsonObject ?: return null
    val message = error["message"].asStringOrNull()
        ?: error["type"].asStringOrNull()
        ?: "模型返回错误"
    return AppError.BackendError(message = message)
}
