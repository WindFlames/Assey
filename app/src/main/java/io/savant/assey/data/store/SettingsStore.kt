package io.savant.assey.data.store

import android.content.Context
import io.savant.assey.domain.ChatProtocol
import io.savant.assey.domain.DownloadMode
import io.savant.assey.domain.MineruModel
import io.savant.assey.domain.ParserKind
import io.savant.assey.domain.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import androidx.core.content.edit

class SettingsStore(
    context: Context,
    private val secure: SecureStore
) {
    private val prefs = context.getSharedPreferences("assay_settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<Settings> = _state.asStateFlow()

    fun snapshot(): Settings = _state.value

    fun update(block: (Settings) -> Settings) {
        val next = block(_state.value)
        persist(next)
        _state.value = next
    }

    private fun load(): Settings {
        val token = prefs.getString(KEY_TOKEN, null)?.let { secure.decrypt(it, AAD_TOKEN) }.orEmpty()
        val apiKey = prefs.getString(KEY_API_KEY, null)?.let { secure.decrypt(it, AAD_API_KEY) }.orEmpty()
        val chatKey = prefs.getString(KEY_CHAT_API_KEY, null)
            ?.let { secure.decrypt(it, AAD_CHAT_KEY) }
            .orEmpty()
        val loaded = Settings(
            mineruToken = token,
            parserKind = enumOrDefault(prefs.getString(KEY_PARSER, null), ParserKind.AUTO),
            downloadMode = enumOrDefault(prefs.getString(KEY_DOWNLOAD_MODE, null), DownloadMode.BUILT_IN),
            defaultModel = MineruModel.fromValue(prefs.getString(KEY_MODEL, null)),
            defaultLanguage = prefs.getString(KEY_LANGUAGE, "ch") ?: "ch",
            isOcr = prefs.getBoolean(KEY_OCR, false),
            enableFormula = prefs.getBoolean(KEY_FORMULA, true),
            enableTable = prefs.getBoolean(KEY_TABLE, true),
            autoTranslate = prefs.getBoolean(KEY_AUTO_TRANSLATE, false),
            translatorBaseUrl = prefs.getString(KEY_TRANSLATOR_BASE, "").orEmpty(),
            translatorModel = prefs.getString(KEY_TRANSLATOR_MODEL, "").orEmpty(),
            translatorApiKey = apiKey,
            chatBaseUrl = prefs.getString(KEY_CHAT_BASE, "").orEmpty(),
            chatModel = prefs.getString(KEY_CHAT_MODEL, "").orEmpty(),
            chatProtocol = enumOrDefault(
                prefs.getString(KEY_CHAT_PROTOCOL, null),
                ChatProtocol.AUTO
            ),
            chatApiKey = chatKey,
            chatSystemPrompt = prefs.getString(KEY_CHAT_PROMPT, Settings.DEFAULT_CHAT_PROMPT)
                ?: Settings.DEFAULT_CHAT_PROMPT
        )
        // 读到旧版手写 AES 密文时，一次性改写成 Tink 密文，之后这条分支就不会再走
        if (secure.upgradedFromLegacy) persist(loaded)
        return loaded
    }

    private fun persist(settings: Settings) {
        prefs.edit {
            putString(KEY_TOKEN, seal(KEY_TOKEN, settings.mineruToken, AAD_TOKEN))
                putString(KEY_API_KEY, seal(KEY_API_KEY, settings.translatorApiKey, AAD_API_KEY))
                putString(KEY_PARSER, settings.parserKind.name)
                putString(KEY_DOWNLOAD_MODE, settings.downloadMode.name)
                putString(KEY_MODEL, settings.defaultModel.value)
                putString(KEY_LANGUAGE, settings.defaultLanguage)
                putBoolean(KEY_OCR, settings.isOcr)
                putBoolean(KEY_FORMULA, settings.enableFormula)
                putBoolean(KEY_TABLE, settings.enableTable)
                putBoolean(KEY_AUTO_TRANSLATE, settings.autoTranslate)
                putString(KEY_TRANSLATOR_BASE, settings.translatorBaseUrl)
                putString(KEY_TRANSLATOR_MODEL, settings.translatorModel)
                putString(KEY_CHAT_API_KEY, seal(KEY_CHAT_API_KEY, settings.chatApiKey, AAD_CHAT_KEY))
                putString(KEY_CHAT_BASE, settings.chatBaseUrl)
                putString(KEY_CHAT_MODEL, settings.chatModel)
                putString(KEY_CHAT_PROTOCOL, settings.chatProtocol.name)
                putString(KEY_CHAT_PROMPT, settings.chatSystemPrompt)
        }
    }

    /**
     * 加密失败（Keystore 不可用）时返回原密文而不是 null：
     * `putString(key, null)` 会把这条记录删掉，等于把用户已存的 Key 弄丢。
     */
    private fun seal(key: String, plain: String, purpose: String): String? =
        secure.encrypt(plain, purpose) ?: prefs.getString(key, null)

    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String?, fallback: T): T =
        raw?.let { name -> enumValues<T>().firstOrNull { it.name == name } } ?: fallback

    companion object {
        private const val KEY_TOKEN = "mineru_token_enc"
        private const val KEY_API_KEY = "translator_key_enc"
        private const val KEY_PARSER = "parser_kind"
        private const val KEY_DOWNLOAD_MODE = "download_mode"
        private const val KEY_MODEL = "default_model"
        private const val KEY_LANGUAGE = "default_language"
        private const val KEY_OCR = "is_ocr"
        private const val KEY_FORMULA = "enable_formula"
        private const val KEY_TABLE = "enable_table"
        private const val KEY_AUTO_TRANSLATE = "auto_translate"
        private const val KEY_TRANSLATOR_BASE = "translator_base"
        private const val KEY_TRANSLATOR_MODEL = "translator_model"
        private const val KEY_CHAT_BASE = "chat_base"
        private const val KEY_CHAT_MODEL = "chat_model"
        private const val KEY_CHAT_PROTOCOL = "chat_protocol"
        private const val KEY_CHAT_API_KEY = "chat_key_enc"
        private const val KEY_CHAT_PROMPT = "chat_prompt"

        /** 加密用的字段标识（AAD）：密文与字段绑定，换个字段存就解不开。 */
        private const val AAD_TOKEN = "mineru_token"
        private const val AAD_API_KEY = "translator_key"
        private const val AAD_CHAT_KEY = "chat_key"

        /** 用户可能粘贴 "Bearer xxx"、带引号或首尾空白，统一清理。 */
        fun sanitizeToken(raw: String): String = raw
            .trim()
            .trim('"', '\'', '“', '”')
            .removePrefix("Bearer ")
            .removePrefix("bearer ")
            .trim()
            .trim('"', '\'', '“', '”')
            .trim()
    }
}
