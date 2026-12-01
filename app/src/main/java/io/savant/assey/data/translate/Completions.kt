package io.savant.assey.data.translate

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import retrofit2.http.Body
import retrofit2.http.POST

/**
 * OpenAI Chat Completions 的接口声明与响应模型。
 *
 * 路径是相对 baseUrl 的：`https://api.deepseek.com/v1` + `chat/completions`。
 * 用户如果直接把整条接口地址填进设置，由 [ChatCompletionsTranslator] 先把尾巴摘掉。
 *
 * 各家兼容端点的字段高度一致，只有 `content` 的类型会飘（纯文本 / 分块数组 / null），
 * 所以它用 [JsonElement] 承接，取不到字符串时由调用方当成空内容处理，而不是让反序列化炸掉。
 */
internal interface CompletionsEndpoints {

    @POST("chat/completions")
    suspend fun complete(@Body body: JsonObject): CompletionsResponse
}

@Serializable
internal data class CompletionsResponse(
    @SerialName("choices") val choices: List<CompletionChoice>? = null,
    @SerialName("error") val error: CompletionError? = null
)

@Serializable
internal data class CompletionChoice(
    @SerialName("message") val message: CompletionMessage? = null
)

@Serializable
internal data class CompletionMessage(
    @SerialName("content") val content: JsonElement? = null
)

@Serializable
internal data class CompletionError(
    @SerialName("message") val message: String? = null
)
