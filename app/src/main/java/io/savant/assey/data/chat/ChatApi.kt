package io.savant.assey.data.chat

import io.savant.assey.core.AppError
import io.savant.assey.core.net.ApiClient
import io.savant.assey.domain.ChatProtocol
import io.savant.assey.domain.ChatRequest

/**
 * 对话的中间层：按协议把请求分给具体实现，上层只看到「送一轮上下文，收文本增量」。
 *
 * 目前两套协议：
 *  - [OpenAiChatBackend]：`/chat/completions`，`choices[].delta.content`
 *  - [AnthropicChatBackend]：`/v1/messages`，`content_block_delta.delta.text`
 *
 * 协议来自 [ChatRequest.protocol]；AUTO 时按 Base URL 猜（含 anthropic / claude 走 Anthropic）。
 * 两边的 SSE 都由 okhttp-sse 解析，不依赖任何厂商 SDK；对端换成非流式的整段 JSON 也能兜。
 */
class ChatApi(private val api: ApiClient) {

    private val openAi = OpenAiChatBackend(api)
    private val anthropic = AnthropicChatBackend(api)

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
