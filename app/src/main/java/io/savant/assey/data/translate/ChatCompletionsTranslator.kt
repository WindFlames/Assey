package io.savant.assey.data.translate

import io.savant.assey.core.AppError
import io.savant.assey.core.net.Api
import io.savant.assey.core.net.Auth
import io.savant.assey.core.net.BackendProfile
import io.savant.assey.core.net.Timeouts
import io.savant.assey.core.net.asObjectOrNull
import io.savant.assey.core.net.asStringOrNull
import io.savant.assey.domain.Translator
import io.savant.assey.md.MarkdownTranslationEngine
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * OpenAI Chat Completions 兼容翻译器的公共实现。
 *
 * 请求只做一次 `POST /chat/completions`，所以不引任何厂商 SDK——openai-java 这类库
 * 为覆盖全部接口会带进来上万个模型类。传输与 JSON 交给 Retrofit（见 [Api]），
 * 这里只描述「这个后端长什么样」和「怎么从响应里取文本」。
 *
 * 通用约定（对任意 OpenAI 兼容端点成立）：
 *  - 只依赖 Base URL + 模型名 + Key；
 *  - Key 留空 = 不带 Authorization 头（本地 vLLM / Ollama 就是这样）；
 *  - 响应取 `choices[0].message.content`。
 *
 * Index-Translate 的额外约束由子类覆盖：Key 为空仍要发 `Bearer EMPTY`
 * （服务端不校验但不能缺头），并附加 chat_template_kwargs。
 */
abstract class ChatCompletionsTranslator(
    private val api: Api,
    protected val baseUrl: String,
    protected val model: String,
    protected val apiKey: String
) : Translator {

    /**
     * 后端专有请求字段：一个 JSON 对象，按顶层 key 并入请求体。
     * 例如 Index-Translate 的 chat_template_kwargs。
     */
    protected open val extraBody: JsonElement? = null

    /** Key 留空时替代发送的令牌；空串表示干脆不发 Authorization 头。 */
    protected open val blankKeyToken: String = ""

    protected open val temperature: Double = 0.0
    protected open val maxTokens: Int = 4096

    private val profile = BackendProfile(
        id = "translate",
        displayName = "翻译服务",
        // 用户可能把整条 `.../v1/chat/completions` 填进设置：摘掉尾巴，剩下的是 baseUrl
        baseUrl = BackendProfile.stripEndpoint(baseUrl, CHAT_PATH),
        auth = Auth.Bearer({ apiKey.ifBlank { blankKeyToken } }),
        headers = mapOf("User-Agent" to USER_AGENT),
        // 单块翻译可能较慢
        timeouts = Timeouts(readSeconds = TRANSLATE_READ_TIMEOUT_SECONDS)
    )

    private val endpoints = api.service<CompletionsEndpoints>(profile)

    private val engine by lazy {
        MarkdownTranslationEngine(
            chat = { prompt -> completeOnce(prompt) }
        )
    }

    override suspend fun translate(
        markdown: String,
        target: String,
        onProgress: (done: Int, total: Int) -> Unit
    ): String = engine.translate(markdown, target, onProgress)

    protected open suspend fun completeOnce(prompt: String): String {
        val response = api.call(profile) {
            endpoints.complete(buildBody(prompt))
        }
        response.error?.message?.let { throw AppError.BackendError(message = it) }
        val text = response.choices
            ?.firstOrNull()
            ?.message
            ?.content
            .asStringOrNull()
            .orEmpty()
        if (text.isBlank()) {
            throw AppError.BackendError(message = "翻译服务返回了空内容")
        }
        return text
    }

    private fun buildBody(prompt: String): JsonObject = buildJsonObject {
        put("model", model)
        put("temperature", temperature)
        // 保留 max_tokens，兼容 Index-Translate / vLLM 等端点
        put("max_tokens", maxTokens)
        putJsonArray("messages") {
            addJsonObject {
                put("role", "user")
                put("content", prompt)
            }
        }
        // 专有字段按顶层 key 逐个并入；非对象形态直接跳过，避免打乱请求体结构
        extraBody?.asObjectOrNull()?.forEach { (key, value) -> put(key, value) }
    }

    companion object {
        const val USER_AGENT = "Assey/1.0 (Android; personal use)"

        /** 单块翻译可能较慢，读超时放宽到 10 分钟。 */
        private const val TRANSLATE_READ_TIMEOUT_SECONDS = 600L

        private const val CHAT_PATH = "chat/completions"
    }
}
