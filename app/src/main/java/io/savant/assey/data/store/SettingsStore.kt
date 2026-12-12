package io.savant.assey.data.store

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import io.savant.assey.domain.AppLanguage
import io.savant.assey.domain.AppPalette
import io.savant.assey.domain.ChatProtocol
import io.savant.assey.domain.DownloadMode
import io.savant.assey.domain.MineruModel
import io.savant.assey.domain.ParserKind
import io.savant.assey.domain.Settings
import io.savant.assey.domain.ThemeMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicInteger

/**
 * 用户设置的唯一读写口，落盘用 **Preferences DataStore**（替代早期的 SharedPreferences）。
 *
 * 三个设计点：
 *  - **对外仍是同步快照**：`snapshot()` 被前台服务、解析器、翻译器在任意线程调用，
 *    改成一堆 `suspend fun` 会把这些调用链全部染红；所以这里用一份 [MutableStateFlow]
 *    做内存副本，DataStore 的 Flow 负责把它刷新到最新，写盘异步进行。
 *  - **冷启动同步读一次**：设置里带 Token，异步加载会让首屏短暂显示「未配置」，
 *    刚恢复的任务也可能读到空凭据。DataStore 只读一个小文件，这一次是毫秒级。
 *  - **密文只在这里出现**：Token / API Key 交给 [SecureStore] 加密后落盘，
 *    内存里的 [Settings] 永远是明文，界面拿到的也是明文（展示时再脱敏）。
 */
class SettingsStore(
    context: Context,
    private val secure: SecureStore
) {
    private val store = context.settingsDataStore
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 正在落盘的修改数量；大于 0 时说明 DataStore 的最新一次回灌是旧值。 */
    private val pendingWrites = AtomicInteger(0)

    private val _state = MutableStateFlow(Settings())
    val state: StateFlow<Settings> = _state.asStateFlow()

    init {
        val initial = runCatching { runBlocking(Dispatchers.IO) { store.data.first() } }.getOrNull()
        if (initial != null) {
            _state.value = decode(initial)
            // 老版本手写 AES 的密文只在第一次读到，读完立刻整体重写成 Tink 格式
            if (secure.upgradedFromLegacy) scope.launch { write(_state.value) }
        }
        // 之后（含设置页自己写、以及其它进程内的改动）都靠 Flow 回灌
        scope.launch {
            store.data.collect { prefs ->
                // 本地还有没落盘完的修改时跳过：这次回灌的内容比内存里的状态旧，
                // 照单全收会把用户刚改的值闪回去
                if (pendingWrites.get() > 0) return@collect
                _state.value = decode(prefs)
            }
        }
    }

    fun snapshot(): Settings = _state.value

    /**
     * 改设置：先更新内存（界面立刻生效），再异步落盘。
     *
     * DataStore 的 `edit` 是串行化的，连续的两次修改不会互相覆盖；
     * 每次写的都是完整快照，所以「后一次覆盖前一次」正是期望语义。
     */
    fun update(block: (Settings) -> Settings) {
        val next = block(_state.value)
        if (next == _state.value) return
        _state.value = next
        pendingWrites.incrementAndGet()
        scope.launch {
            try {
                write(next)
            } finally {
                pendingWrites.decrementAndGet()
            }
        }
    }

    private fun decode(prefs: Preferences): Settings {
        val token = prefs[KEY_TOKEN]?.let { secure.decrypt(it, AAD_TOKEN) }.orEmpty()
        val apiKey = prefs[KEY_API_KEY]?.let { secure.decrypt(it, AAD_API_KEY) }.orEmpty()
        val chatKey = prefs[KEY_CHAT_KEY]?.let { secure.decrypt(it, AAD_CHAT_KEY) }.orEmpty()
        return Settings(
            mineruToken = token,
            parserKind = enumOrDefault(prefs[KEY_PARSER], ParserKind.AUTO),
            downloadMode = enumOrDefault(prefs[KEY_DOWNLOAD_MODE], DownloadMode.BUILT_IN),
            defaultModel = MineruModel.fromValue(prefs[KEY_MODEL]),
            defaultLanguage = prefs[KEY_LANGUAGE] ?: "ch",
            isOcr = prefs[KEY_OCR] ?: false,
            enableFormula = prefs[KEY_FORMULA] ?: true,
            enableTable = prefs[KEY_TABLE] ?: true,
            autoTranslate = prefs[KEY_AUTO_TRANSLATE] ?: false,
            translatorBaseUrl = prefs[KEY_TRANSLATOR_BASE].orEmpty(),
            translatorModel = prefs[KEY_TRANSLATOR_MODEL].orEmpty(),
            translatorApiKey = apiKey,
            chatBaseUrl = prefs[KEY_CHAT_BASE].orEmpty(),
            chatModel = prefs[KEY_CHAT_MODEL].orEmpty(),
            chatProtocol = enumOrDefault(prefs[KEY_CHAT_PROTOCOL], ChatProtocol.AUTO),
            chatApiKey = chatKey,
            chatSystemPrompt = prefs[KEY_CHAT_PROMPT] ?: Settings.DEFAULT_CHAT_PROMPT,
            themeMode = enumOrDefault(prefs[KEY_THEME_MODE], ThemeMode.SYSTEM),
            appLanguage = enumOrDefault(prefs[KEY_APP_LANGUAGE], AppLanguage.SYSTEM),
            palette = enumOrDefault(prefs[KEY_PALETTE], AppPalette.VIOLET)
        )
    }

    private suspend fun write(settings: Settings) {
        store.edit { prefs -> prefs.putAll(settings) }
    }

    /**
     * 写整份快照。密文由 [seal] 生成；
     * 加密失败（Keystore 不可用）时保留旧密文，`put(key, null)` 会把记录删掉，
     * 等于把用户已经存好的 Key 弄丢。
     */
    private fun MutablePreferences.putAll(settings: Settings) {
        this[KEY_TOKEN] = seal(KEY_TOKEN, settings.mineruToken, AAD_TOKEN)
        this[KEY_API_KEY] = seal(KEY_API_KEY, settings.translatorApiKey, AAD_API_KEY)
        this[KEY_PARSER] = settings.parserKind.name
        this[KEY_DOWNLOAD_MODE] = settings.downloadMode.name
        this[KEY_MODEL] = settings.defaultModel.value
        this[KEY_LANGUAGE] = settings.defaultLanguage
        this[KEY_OCR] = settings.isOcr
        this[KEY_FORMULA] = settings.enableFormula
        this[KEY_TABLE] = settings.enableTable
        this[KEY_AUTO_TRANSLATE] = settings.autoTranslate
        this[KEY_TRANSLATOR_BASE] = settings.translatorBaseUrl
        this[KEY_TRANSLATOR_MODEL] = settings.translatorModel
        this[KEY_CHAT_KEY] = seal(KEY_CHAT_KEY, settings.chatApiKey, AAD_CHAT_KEY)
        this[KEY_CHAT_BASE] = settings.chatBaseUrl
        this[KEY_CHAT_MODEL] = settings.chatModel
        this[KEY_CHAT_PROTOCOL] = settings.chatProtocol.name
        this[KEY_CHAT_PROMPT] = settings.chatSystemPrompt
        this[KEY_THEME_MODE] = settings.themeMode.name
        this[KEY_APP_LANGUAGE] = settings.appLanguage.name
        this[KEY_PALETTE] = settings.palette.name
    }

    private fun MutablePreferences.seal(
        key: Preferences.Key<String>,
        plain: String,
        purpose: String
    ): String = secure.encrypt(plain, purpose) ?: this[key] ?: ""

    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String?, fallback: T): T =
        raw?.let { name -> enumValues<T>().firstOrNull { it.name == name } } ?: fallback

    private companion object {
        val KEY_TOKEN = stringPreferencesKey("mineru_token_enc")
        val KEY_API_KEY = stringPreferencesKey("translator_key_enc")
        val KEY_PARSER = stringPreferencesKey("parser_kind")
        val KEY_DOWNLOAD_MODE = stringPreferencesKey("download_mode")
        val KEY_MODEL = stringPreferencesKey("default_model")
        val KEY_LANGUAGE = stringPreferencesKey("default_language")
        val KEY_OCR = booleanPreferencesKey("is_ocr")
        val KEY_FORMULA = booleanPreferencesKey("enable_formula")
        val KEY_TABLE = booleanPreferencesKey("enable_table")
        val KEY_AUTO_TRANSLATE = booleanPreferencesKey("auto_translate")
        val KEY_TRANSLATOR_BASE = stringPreferencesKey("translator_base")
        val KEY_TRANSLATOR_MODEL = stringPreferencesKey("translator_model")
        val KEY_CHAT_BASE = stringPreferencesKey("chat_base")
        val KEY_CHAT_MODEL = stringPreferencesKey("chat_model")
        val KEY_CHAT_PROTOCOL = stringPreferencesKey("chat_protocol")
        val KEY_CHAT_KEY = stringPreferencesKey("chat_key_enc")
        val KEY_CHAT_PROMPT = stringPreferencesKey("chat_prompt")
        val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        val KEY_APP_LANGUAGE = stringPreferencesKey("app_language")
        val KEY_PALETTE = stringPreferencesKey("palette")

        /** 加密用的字段标识（AAD）：密文与字段绑定，换个字段存就解不开。 */
        const val AAD_TOKEN = "mineru_token"
        const val AAD_API_KEY = "translator_key"
        const val AAD_CHAT_KEY = "chat_key"
    }
}
