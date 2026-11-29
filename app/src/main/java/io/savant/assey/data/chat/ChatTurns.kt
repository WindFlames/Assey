package io.savant.assey.data.chat

import io.savant.assey.domain.ChatRequest

/** 协议无关的一轮对话。 */
internal data class ChatTurn(val role: String, val content: String)

/**
 * 把本地会话压成两家协议都能吃的一串 turns：
 *  - 丢掉错误占位与空的 assistant 占位（那是 UI 状态，不是模型输出，发过去只会污染上下文）；
 *  - 合并连续同角色消息（Anthropic 不接受连续两条 assistant）；
 *  - 丢掉开头的 assistant（Anthropic 要求首条必须是 user，OpenAI 也不受影响）。
 */
internal fun ChatRequest.turns(): List<ChatTurn> {
    val out = ArrayList<ChatTurn>()
    messages.forEach { message ->
        if (message.error) return@forEach
        if (!message.isUser && message.content.isBlank()) return@forEach
        val role = if (message.isUser) "user" else "assistant"
        val last = out.lastOrNull()
        if (last != null && last.role == role) {
            out[out.lastIndex] = last.copy(content = last.content + "\n\n" + message.content)
        } else {
            out.add(ChatTurn(role, message.content))
        }
    }
    while (out.isNotEmpty() && out.first().role != "user") out.removeAt(0)
    return out
}
