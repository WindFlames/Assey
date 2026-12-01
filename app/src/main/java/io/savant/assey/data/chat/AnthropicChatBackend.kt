package io.savant.assey.data.chat

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.core.Timeout
import com.anthropic.core.http.AsyncStreamResponse
import com.anthropic.errors.AnthropicInvalidDataException
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.RawMessageStreamEvent
import io.savant.assey.core.AppError
import io.savant.assey.core.net.BackendProfile
import io.savant.assey.domain.ChatBackend
import io.savant.assey.domain.ChatRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import java.io.IOException
import java.time.Duration
import java.util.Optional
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Anthropic Messages 协议，走**官方 Java SDK**（`com.anthropic:anthropic-java`）。
 *
 * 之前是手写 okhttp-sse + JSON 抠字段，现在交给 SDK：
 *  - 请求体由 `MessageCreateParams` 构造，`system` 是顶层字段、`max_tokens` 必填这些细节
 *    不再靠注释提醒；
 *  - 流式事件有类型（`content_block_delta` / `message_stop` …），不用再按字符串 `type` 分支；
 *  - 错误分成 `Auth` / `RateLimit` / `BadRequest` 等子类，映射到 [AppError] 比看 HTTP 码准。
 *
 * 对本项目只有两处适配：
 *  1. SDK 的异步流是回调式的，这里用 [Channel] 桥成挂起式，退出时关掉流；
 *  2. SDK 的 baseUrl 要的是「到域名或 `/v1` 为止」的地址，而用户可能把整条
 *     `.../v1/messages` 填进设置，先用 [BackendProfile.stripEndpoint] 摘干净。
 */
internal class AnthropicChatBackend : ChatBackend {

    override val id: String = "anthropic"

    /** 一个 client 建一次就够（内部有自己的连接池与 JSON 映射），换 Key 或地址才重建。 */
    private var cached: Pair<String, AnthropicClient>? = null

    override suspend fun stream(req: ChatRequest, onDelta: (String) -> Unit): String {
        val apiKey = req.apiKey.trim()
        if (apiKey.isEmpty()) throw AppError.InvalidInput("Anthropic 需要 API Key，请到设置页填写")

        val base = anthropicBase(req.baseUrl)
        val client = clientFor(base, apiKey)
        val params = params(req)
        val emitted = AtomicBoolean(false)
        val counting: (String) -> Unit = { text ->
            emitted.set(true)
            onDelta(text)
        }

        return try {
            streamOnce(client, params, counting)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // 中转站忽略 stream:true 时会直接回一整个 JSON，SDK 按事件流解析就炸了。
            // 只要还没往外吐过字，就退回一次性请求再试一遍。
            if (emitted.get() || !isProtocolFailure(e)) throw translate(e)
            nonStreaming(client, params, onDelta)
        }
    }

    // ---------------- 流式 ----------------

    private suspend fun streamOnce(
        client: AnthropicClient,
        params: MessageCreateParams,
        onDelta: (String) -> Unit
    ): String = coroutineScope {
        val events = Channel<RawMessageStreamEvent>(Channel.UNLIMITED)
        val response = client.async().messages().createStreaming(params)
        response.subscribe(object : AsyncStreamResponse.Handler<RawMessageStreamEvent> {
            override fun onNext(value: RawMessageStreamEvent) {
                events.trySend(value)
            }

            override fun onComplete(error: Optional<Throwable>) {
                val cause = error.orElse(null)
                if (cause == null) events.close() else events.close(cause)
            }
        })

        val answer = StringBuilder()
        try {
            for (event in events) {
                when {
                    event.isContentBlockDelta() -> {
                        val delta = event.asContentBlockDelta().delta()
                        val text = if (delta.isText()) delta.asText().text() else ""
                        if (text.isNotEmpty()) {
                            answer.append(text)
                            onDelta(text)
                        }
                    }

                    event.isContentBlockStart() -> {
                        // 个别中转把首个文本块直接塞在 start 事件里
                        val block = event.asContentBlockStart().contentBlock()
                        val text = if (block.isText()) block.asText().text() else ""
                        if (text.isNotEmpty()) {
                            answer.append(text)
                            onDelta(text)
                        }
                    }

                    event.isMessageStop() -> break
                }
            }
        } finally {
            events.cancel()
            runCatching { response.close() }
        }

        if (answer.isEmpty()) {
            throw AppError.BackendError(message = "模型没有返回任何内容，换个模型或稍后再试")
        }
        answer.toString()
    }

    // ---------------- 非流式兜底 ----------------

    private suspend fun nonStreaming(
        client: AnthropicClient,
        params: MessageCreateParams,
        onDelta: (String) -> Unit
    ): String {
        val message = try {
            client.messages().create(params)
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            throw translate(e)
        }
        val text = message.content()
            .mapNotNull { block -> if (block.isText()) block.asText().text() else null }
            .joinToString("")
        if (text.isEmpty()) {
            throw AppError.BackendError(message = "模型返回的内容为空")
        }
        onDelta(text)
        return text
    }

    // ---------------- 请求 / 客户端 ----------------

    private fun params(req: ChatRequest): MessageCreateParams =
        MessageCreateParams.builder()
            .model(req.model)
            .maxTokens((req.maxTokens ?: DEFAULT_MAX_TOKENS).toLong())
            .apply {
                // 新版 SDK 不再把 temperature 做成具名参数（新模型默认忽略它），
                // 这里按附加字段原样带上，老模型仍能生效。
                additionalBodyProperties(mapOf("temperature" to JsonValue.from(req.temperature)))
            }
            .apply { req.systemPrompt?.takeIf { it.isNotBlank() }?.let { system(it) } }
            .apply {
                req.turns().forEach { turn ->
                    if (turn.role == "user") addUserMessage(turn.content)
                    else addAssistantMessage(turn.content)
                }
            }
            .build()

    /**
     * 用户可能填 `https://api.anthropic.com`、`.../v1` 或整条 `.../v1/messages`，
     * 统一收成 SDK 认的「到域名或 `/v1` 为止」的地址。
     */
    private fun anthropicBase(raw: String): String {
        val stripped = BackendProfile.stripEndpoint(raw, "v1/messages", "messages")
        val base = stripped.trim().trimEnd('/').removeSuffix("/v1").trimEnd('/')
        return base.ifBlank { DEFAULT_BASE_URL }
    }

    /**
     * 同一份 Key + 地址只建一个 client：SDK 构造会装配 Jackson 映射与连接池，
     * 每条消息都新建既慢又浪费。设置页改了 Key 才重建，旧实例顺手关掉。
     */
    private fun clientFor(baseUrl: String, apiKey: String): AnthropicClient = synchronized(this) {
        val key = "$baseUrl|$apiKey"
        cached?.let { (cachedKey, client) -> if (cachedKey == key) return client }
        val client = AnthropicOkHttpClient.builder()
            .apiKey(apiKey)
            .baseUrl(baseUrl)
            // 重试由 App 自己决定（失败要让用户看到并手动重试），不做静默重发
            .maxRetries(0)
            .timeout(
                Timeout.builder()
                    .connect(Duration.ofSeconds(30))
                    // 长回答可能几十秒没有新字节，读超时放宽；等用户点停止仍能立刻中断
                    .read(Duration.ofMinutes(10))
                    .request(Duration.ofMinutes(30))
                    .build()
            )
            .build()
        cached?.second?.let { runCatching { it.close() } }
        cached = key to client
        client
    }

    // ---------------- 错误 ----------------

    /** 响应结构不是事件流（多半是中转忽略了 stream）——可以安全地重试一次。 */
    private fun isProtocolFailure(e: Throwable): Boolean =
        e is AnthropicInvalidDataException ||
            e is AnthropicIoException ||
            e is IOException

    private fun translate(e: Throwable): AppError = when (e) {
        is AppError -> e
        is AnthropicServiceException -> when (e.statusCode()) {
            401, 403 -> AppError.AuthError("对话服务鉴权失败（HTTP ${e.statusCode()}），请检查 API Key")

            429 -> AppError.RateLimited(
                message = "对话服务请求过于频繁，请稍后重试"
            )

            else -> AppError.BackendError(
                code = e.statusCode().toString(),
                message = e.apiMessage().orElse(null)
                    ?: "对话服务返回错误（HTTP ${e.statusCode()}）"
            )
        }

        is AnthropicInvalidDataException -> AppError.BackendError(
            message = "对话服务返回了无法解析的内容"
        )

        is AnthropicIoException -> AppError.NetworkError(
            e.message?.takeIf { it.isNotBlank() } ?: "无法连接对话服务，请检查网络或地址"
        )

        is IOException -> AppError.NetworkError(
            e.message?.takeIf { it.isNotBlank() } ?: "网络连接失败"
        )

        else -> AppError.BackendError(
            message = e.message?.takeIf { it.isNotBlank() } ?: "对话失败，请稍后重试"
        )
    }

    private companion object {
        const val DEFAULT_BASE_URL = "https://api.anthropic.com"
        const val DEFAULT_MAX_TOKENS = 4096
    }
}
