package io.savant.assey.data.store

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import io.savant.assey.core.net.AppJson
import io.savant.assey.domain.ChatProtocol
import io.savant.assey.domain.ProfileKind
import io.savant.assey.domain.ProviderProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.ListSerializer
import java.util.UUID

/**
 * 服务商配置方案的存储：翻译与对话各一份清单，JSON 落盘在独立的 profiles DataStore 里。
 *
 * 与 [SettingsStore] 同一套设计——对外同步快照（设置页的草稿在非协程上下文也要能读），
 * DataStore 的 Flow 负责回灌。Key 只在两处接触明文：
 *  - [save]：把草稿里的 Key 加密进方案；
 *  - [revealKey]：应用方案时解密出来填回草稿。
 * 其余界面（清单、名字、端点、模型）全部只见密文或非敏感字段。
 */
class ProviderProfileStore(
    context: Context,
    private val secure: SecureStore
) {
    private val store = context.profilesDataStore
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _translator = MutableStateFlow<List<ProviderProfile>>(emptyList())
    val translator: StateFlow<List<ProviderProfile>> = _translator.asStateFlow()

    private val _chat = MutableStateFlow<List<ProviderProfile>>(emptyList())
    val chat: StateFlow<List<ProviderProfile>> = _chat.asStateFlow()

    init {
        val initial = runCatching { runBlocking(Dispatchers.IO) { store.data.first() } }.getOrNull()
        if (initial != null) {
            _translator.value = decode(initial[KEY_TRANSLATOR])
            _chat.value = decode(initial[KEY_CHAT])
        }
        scope.launch {
            store.data.collect { prefs ->
                _translator.value = decode(prefs[KEY_TRANSLATOR])
                _chat.value = decode(prefs[KEY_CHAT])
            }
        }
    }

    fun snapshot(kind: ProfileKind): List<ProviderProfile> = when (kind) {
        ProfileKind.TRANSLATOR -> _translator.value
        ProfileKind.CHAT -> _chat.value
    }

    /**
     * 把一份端点配置存成方案，返回方案 id。Key 加密失败（Keystore 不可用）时方案照样存，
     * 只是 Key 为空——应用后回落到「跟随翻译服务」或手填，总比拒绝保存好。
     */
    fun save(
        kind: ProfileKind,
        name: String,
        baseUrl: String,
        model: String,
        apiKey: String,
        protocol: ChatProtocol? = null
    ): String {
        val id = UUID.randomUUID().toString()
        val purpose = if (kind == ProfileKind.CHAT) AAD_CHAT_KEY else AAD_API_KEY
        val profile = ProviderProfile(
            id = id,
            name = name.trim().ifBlank { defaultName(kind) },
            baseUrl = baseUrl.trim(),
            model = model.trim(),
            apiKeyEnc = secure.encrypt(apiKey.trim(), purpose) ?: "",
            protocol = protocol
        )
        updateList(kind) { it + profile }
        return id
    }

    fun delete(kind: ProfileKind, id: String) {
        updateList(kind) { list -> list.filterNot { it.id == id } }
    }

    /** 应用方案时取回明文 Key；解密失败返回空串，宁可回落也不要抛异常打断界面。 */
    fun revealKey(kind: ProfileKind, id: String): String {
        val profile = snapshot(kind).firstOrNull { it.id == id } ?: return ""
        val purpose = if (kind == ProfileKind.CHAT) AAD_CHAT_KEY else AAD_API_KEY
        return secure.decrypt(profile.apiKeyEnc, purpose).orEmpty()
    }

    fun profile(kind: ProfileKind, id: String): ProviderProfile? =
        snapshot(kind).firstOrNull { it.id == id }

    private fun updateList(kind: ProfileKind, block: (List<ProviderProfile>) -> List<ProviderProfile>) {
        when (kind) {
            ProfileKind.TRANSLATOR -> _translator.value = block(_translator.value)
            ProfileKind.CHAT -> _chat.value = block(_chat.value)
        }
        scope.launch {
            store.edit { prefs ->
                prefs[KEY_TRANSLATOR] = AppJson.encodeToString(
                    ListSerializer(ProviderProfile.serializer()), _translator.value
                )
                prefs[KEY_CHAT] = AppJson.encodeToString(
                    ListSerializer(ProviderProfile.serializer()), _chat.value
                )
            }
        }
    }

    private fun decode(raw: String?): List<ProviderProfile> =
        raw?.let {
            runCatching {
                AppJson.decodeFromString(ListSerializer(ProviderProfile.serializer()), it)
            }.getOrNull()
        }.orEmpty()

    private fun defaultName(kind: ProfileKind): String = when (kind) {
        ProfileKind.TRANSLATOR -> "翻译方案"
        ProfileKind.CHAT -> "对话方案"
    }

    private companion object {
        val KEY_TRANSLATOR = stringPreferencesKey("translator_profiles")
        val KEY_CHAT = stringPreferencesKey("chat_profiles")

        /** 与 SettingsStore 里两个 Key 字段共用 AAD：语义相同（同一把 Key 换了个存放处）。 */
        private const val AAD_API_KEY = "translator_key"
        private const val AAD_CHAT_KEY = "chat_key"
    }
}
