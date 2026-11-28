package io.savant.assey.data.translate

import io.savant.assey.core.net.ApiClient
import io.savant.assey.core.net.AppJson
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.encodeToJsonElement

/**
 * Index-Translate 默认实现（免 Token，OpenAI 兼容）。
 * 专有参数 chat_template_kwargs 只存在于本类，不会泄漏到领域层。
 */
class IndexTranslateTranslator(
    api: ApiClient,
    baseUrl: String,
    model: String,
    apiKey: String
) : ChatCompletionsTranslator(api, baseUrl, model, apiKey) {

    override val id: String = ID

    override val extraBody: JsonElement =
        AppJson.encodeToJsonElement(
            IndexTranslateExtraBody(
                chatTemplateKwargs = ChatTemplateKwargs(enableThinking = false)
            )
        )

    companion object {
        const val ID = "index-translate"
        const val BASE_URL = "https://index-translate.bilibili.com/v1"
        const val DEFAULT_MODEL = "Index-Translate-35B-A3B"
    }
}

/**
 * Index-Translate 的附加请求体：序列化成 JSON 对象后按顶层 key 并入请求。
 * 字段名走 `@SerialName`，保持后端要求的 snake_case。
 */
@Serializable
data class IndexTranslateExtraBody(
    @SerialName("chat_template_kwargs")
    val chatTemplateKwargs: ChatTemplateKwargs
)

@Serializable
data class ChatTemplateKwargs(
    @SerialName("enable_thinking")
    val enableThinking: Boolean
)
