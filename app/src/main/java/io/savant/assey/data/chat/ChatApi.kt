package io.savant.assey.data.chat

import io.savant.assey.core.AppError
import io.savant.assey.core.net.Api
import io.savant.assey.domain.ChatProtocol
import io.savant.assey.domain.ChatRequest

/**
 * 对话的中间层：按协议把请求分给具体实现，上层只看到「送一轮上下文，收文本增量」。
 *
 * 目前两套协议：
 *  - [OpenAiChatBackend]：`/chat/completions`，`choices[].delta.content`
 *  - [AnthropicChatBackend]：官方 Anthropic Java SDK（Messages API）
 *
 * 协议来自 [ChatRequest.protocol]；AUTO 时按 Base URL 猜（含 anthropic / claude 走 Anthropic）。
 * OpenAI 兼容侧仍自己解析 SSE：各家（DeepSeek / vLLM / 中转站）的 chunk 字段并不一致，
 * 适配 SDK 反而更脆；Anthropic 只有一个官方实现，直接用它。
 */
class ChatApi(private val api: Api) {

    private val openAi = OpenAiChatBackend(api)
    private val anthropic = AnthropicChatBackend()

    suspend fun stream(req: ChatRequest, onDelta: (String) -> Unit): String {
        if (req.baseUrl.isBlank() || req.model.isBlank()) {
            throw AppError.InvalidInput("对话服务未配置：请到设置页填写 Base URL 与模型名")
        }
        return when (req.protocol.resolve(req.baseUrl)) {
            ChatProtocol.ANTHROPIC -> anthropic.stream(req, onDelta)
            else -> openAi.stream(req, onDelta)
        }
    }
}
