package io.savant.assey.domain

import kotlinx.serialization.Serializable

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
    val createdAt: Long = 0L,
    val error: Boolean = false
) {
    val isUser: Boolean get() = role == ChatRole.USER
}

/** 一次完整的会话。消息量大也不分页，直接整体存在 JSON 里。 */
@Serializable
data class ChatSession(
    val id: String = "",
    val title: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val messages: List<ChatMessage> = emptyList()
)

/** 对话协议：决定请求路径、鉴权头和响应怎么解析。 */
enum class ChatProtocol(val label: String) {
    /** 按地址猜：含 anthropic / claude 的走 Anthropic，其余按 OpenAI 处理。 */
    AUTO("自动识别"),
    OPENAI("OpenAI 兼容"),
    ANTHROPIC("Anthropic");

    fun resolve(baseUrl: String): ChatProtocol = when (this) {
        AUTO -> {
            val url = baseUrl.lowercase()
            if (url.contains("anthropic") || url.contains("claude")) ANTHROPIC else OPENAI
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
