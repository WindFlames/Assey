package io.savant.assey.data.translate

import io.savant.assey.core.AppError
import io.savant.assey.core.net.ApiClient
import io.savant.assey.domain.Settings
import io.savant.assey.domain.Translator

/**
 * 翻译后端工厂。翻译服务没有内置厂商默认值：用户填的 Base URL + 模型名 + Key
 * 就是全部配置，任何 OpenAI 兼容端点（OpenAI / DeepSeek / vLLM / Ollama …）都能直接用。
 *
 * 只有 Index-Translate 需要额外的请求参数，靠 URL 识别；其余一律走通用实现。
 * 新增翻译后端只需加实现类并在这里注册。
 */
class TranslatorFactory(
    private val api: ApiClient,
    private val settingsProvider: () -> Settings
) {

    /** 当前设置是否足以发起翻译，UI 用它决定是否展示「翻译」入口。 */
    fun isConfigured(settings: Settings = settingsProvider()): Boolean = settings.translatorReady

    fun create(): Translator {
        val settings = settingsProvider()
        return create(settings.translatorBaseUrl, settings.translatorModel, settings.translatorApiKey)
    }

    fun create(baseUrl: String, model: String, apiKey: String): Translator {
        val base = baseUrl.trim()
        val effectiveModel = model.trim()
        if (base.isEmpty() || effectiveModel.isEmpty()) {
            throw AppError.TranslationError("翻译服务未配置：请到设置页填写 Base URL 与模型名")
        }
        return if (isIndexTranslate(base)) {
            IndexTranslateTranslator(api, base, effectiveModel, apiKey.trim())
        } else {
            OpenAiCompatibleTranslator(api, base, effectiveModel, apiKey.trim())
        }
    }

    private fun isIndexTranslate(baseUrl: String): Boolean =
        baseUrl.lowercase().contains("index-translate")
}
