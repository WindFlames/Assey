package io.savant.assey.domain

import androidx.annotation.StringRes
import io.savant.assey.R
import kotlinx.serialization.Serializable
import kotlin.time.Instant


/** 对话角色。序列化时按 name 存，读取失败回落到 USER。 */
@Serializable
enum class ChatRole { USER, ASSISTANT }

/**
 * 一条对话消息。
 *
 * 所有字段都给了默认值：历史文件缺字段时用默认值补齐，不会变成 null。
 * [error] 为 true 表示这条 assistant 消息存的是错误提示（不是模型输出），
 * UI 用不同配色展示，并允许点击重试。
 */
@Serializable
data class ChatMessage(
    val id: String = "",
    val role: ChatRole = ChatRole.USER,
    val content: String = "",
    @Serializable(with = InstantEpochMillisSerializer::class)
    val createdAt: Instant = UnknownTime,
    val error: Boolean = false
) {
    val isUser: Boolean get() = role == ChatRole.USER
}

/** 一次完整的会话。持久化在 Room 数据库里（见 data/chat/ChatDb.kt），消息不分页整体读取。 */
@Serializable
data class ChatSession(
    val id: String = "",
    val title: String = "",
    @Serializable(with = InstantEpochMillisSerializer::class)
    val createdAt: Instant = UnknownTime,
    @Serializable(with = InstantEpochMillisSerializer::class)
    val updatedAt: Instant = UnknownTime,
    val messages: List<ChatMessage> = emptyList()
)

/**
 * 对话协议：决定请求路径、请求体形状、鉴权头和响应怎么解析。
 *
 * 三种协议都由项目自己解析 SSE（见 `data/chat/StreamDecoders.kt`），不引厂商 SDK：
 * Anthropic 官方 SDK 一个包就 48.8MB，R8 之后仍要多带 3MB，只为三四个网页请求不划算。
 */
enum class ChatProtocol(@StringRes val labelRes: Int) {
    /** 按地址猜：含 anthropic / claude 的走 Messages，其余按 Chat Completions 处理。 */
    AUTO(R.string.label_protocol_auto),

    /** OpenAI `POST /chat/completions`，兼容面最广（DeepSeek / vLLM / 中转站都认）。 */
    CHAT_COMPLETIONS(R.string.label_protocol_chat),

    /** OpenAI `POST /responses`，新版接口；`input` 与 `max_output_tokens` 和上面不同。 */
    RESPONSES(R.string.label_protocol_responses),

    /** Anthropic `POST /v1/messages`，`system` 是顶层字段、`max_tokens` 必填。 */
    ANTHROPIC(R.string.label_protocol_messages);

    fun resolve(baseUrl: String): ChatProtocol = when (this) {
        AUTO -> {
            val url = baseUrl.lowercase()
            if (url.contains("anthropic") || url.contains("claude")) ANTHROPIC else CHAT_COMPLETIONS
        }

        else -> this
    }
}

/** 可替换的对话后端契约：上层只看到「送一轮上下文，拿文本增量」。 */
interface ChatBackend {
    val id: String

    /** 流式请求，每拿到一段文本增量回调 [onDelta]，返回完整回答。 */
    suspend fun stream(req: ChatRequest, onDelta: (String) -> Unit): String
}

/** 发给模型的请求参数（已按当前设置解析完成的最终值）。 */
data class ChatRequest(
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val systemPrompt: String?,
    val messages: List<ChatMessage>,
    val protocol: ChatProtocol = ChatProtocol.AUTO,
    val temperature: Double = 0.7,
    val maxTokens: Int? = null
)
