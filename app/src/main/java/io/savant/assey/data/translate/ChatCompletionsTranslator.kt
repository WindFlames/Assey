package io.savant.assey.data.translate

import io.savant.assey.core.AppError
import io.savant.assey.core.net.ApiClient
import io.savant.assey.core.net.Auth
import io.savant.assey.core.net.BackendProfile
import io.savant.assey.core.net.Timeouts
import io.savant.assey.core.net.asArrayOrNull
import io.savant.assey.core.net.asObjectOrNull
import io.savant.assey.core.net.asStringOrNull
import io.savant.assey.core.net.parseJsonObject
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
 * 请求只做一次 `POST /chat/completions`，所以不走 openai-java SDK——它为覆盖全部接口
 * 带进来 37000 多个模型/Builder 类（APK 里 dex 的 84%）。传输细节交给 [ApiClient]，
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
    private val api: ApiClient,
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
        baseUrl = baseUrl,
        auth = Auth.Bearer({ apiKey.ifBlank { blankKeyToken } }),
        headers = mapOf("User-Agent" to USER_AGENT),
        // 单块翻译可能较慢
        timeouts = Timeouts(readSeconds = TRANSLATE_READ_TIMEOUT_SECONDS)
    )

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
        val raw = api.postJson(profile, CHAT_PATH, buildBody(prompt))
        val text = extractContent(raw)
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

    /** 取 `choices[0].message.content`；服务端把错误塞在 body 里时优先报那条。 */
    private fun extractContent(raw: String): String {
        val root = parseJsonObject(raw)
            ?: throw AppError.BackendError(
                message = "翻译服务返回了无法解析的内容：${raw.take(120).replace("\n", " ")}"
            )
        root["error"]?.asObjectOrNull()?.let { error ->
            throw AppError.BackendError(
                message = error["message"].asStringOrNull() ?: "翻译服务返回错误"
            )
        }
        return root["choices"].asArrayOrNull()
            ?.firstOrNull()
            ?.asObjectOrNull()
            ?.get("message")
            .asObjectOrNull()
            ?.get("content")
            .asStringOrNull()
            .orEmpty()
    }

    companion object {
        const val USER_AGENT = "Assey/1.0 (Android; personal use)"

        /** 单块翻译可能较慢，读超时放宽到 10 分钟。 */
        private const val TRANSLATE_READ_TIMEOUT_SECONDS = 600L

        private const val CHAT_PATH = "chat/completions"
    }
}
