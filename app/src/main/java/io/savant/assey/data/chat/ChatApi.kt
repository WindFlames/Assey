package io.savant.assey.data.chat

import io.savant.assey.core.AppError
import io.savant.assey.core.net.Api
import io.savant.assey.domain.ChatProtocol
import io.savant.assey.domain.ChatRequest

/**
 * 对话的中间层：按协议把请求分给具体实现，上层只看到「送一轮上下文，收文本增量」。
 *
 * 三套协议都是自己解析 SSE（[ChatCompletionsDecoder] / [ResponsesDecoder] / [AnthropicDecoder]）：
 *  - [ChatCompletionsBackend]：`chat/completions`，兼容面最广
 *  - [ResponsesBackend]：`responses`，OpenAI 新版接口
 *  - [AnthropicMessagesBackend]：`v1/messages`，`x-api-key` 鉴权
 *
 * 协议来自 [ChatRequest.protocol]；AUTO 时按 Base URL 猜（含 anthropic / claude 走 Messages）。
 * 不引厂商 SDK 的理由见 [ChatProtocol]：各家 chunk 字段本来就不一致，SDK 只解决其中一家，
 * 却要多带几 MB。
 */
class ChatApi(private val api: Api) {

    private val chatCompletions = ChatCompletionsBackend(api)
    private val responses = ResponsesBackend(api)
    private val anthropic = AnthropicMessagesBackend(api)
    private val catalog = ChatModelCatalog(api)

    suspend fun stream(req: ChatRequest, onDelta: (String) -> Unit): String {
        if (req.baseUrl.isBlank() || req.model.isBlank()) {
            throw AppError.InvalidInput("对话服务未配置：请到设置页填写 Base URL 与模型名")
        }
        return when (req.protocol.resolve(req.baseUrl)) {
            ChatProtocol.ANTHROPIC -> anthropic
            ChatProtocol.RESPONSES -> responses
            else -> chatCompletions
        }.stream(req, onDelta)
    }

    /**
     * 读取端点支持的模型名。
     *
     * 与 [stream] 一样按协议分流：Anthropic 要 `v1/models` 且必须带 `limit`，
     * 其余走 `models`。返回的顺序即界面菜单的顺序。
     */
    suspend fun models(
        baseUrl: String,
        apiKey: String,
        protocol: ChatProtocol = ChatProtocol.AUTO
    ): List<String> = catalog.list(baseUrl, apiKey, protocol)
}
