package io.savant.assey.ui.settings

import android.app.LocaleManager
import android.content.Context
import android.os.LocaleList
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.savant.assey.R
import io.savant.assey.core.nowMillis
import io.savant.assey.core.userMessage
import io.savant.assey.core.net.AppJson
import io.savant.assey.data.chat.ChatApi
import io.savant.assey.data.export.ConfigExport
import io.savant.assey.data.export.Exporter
import io.savant.assey.data.export.toProfileExport
import io.savant.assey.data.export.toSettingsExport
import io.savant.assey.data.parser.MineruTokenChecker
import io.savant.assey.data.store.ProviderProfileStore
import io.savant.assey.data.store.SettingsStore
import io.savant.assey.data.translate.TranslatorFactory
import io.savant.assey.domain.AppLanguage
import io.savant.assey.domain.AppPalette
import io.savant.assey.domain.ChatMessage
import io.savant.assey.domain.ChatRequest
import io.savant.assey.domain.ChatRole
import io.savant.assey.domain.ProfileKind
import io.savant.assey.domain.Settings
import io.savant.assey.domain.ThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import javax.inject.Inject

/**
 * 设置页的唯一状态持有者。
 *
 * 全页只有一份 [SettingsUiState]：草稿、已保存快照、密钥显隐、自检结果、脏标记都在里面。
 * 界面收到 [SettingsIntent] 后不做判断，交给这里改状态；需要提示或导航时通过
 * [SettingsEffect] 发一次性事件——这样旋转屏幕不会重复弹提示，重组也不会重放动作。
 *
 * 保存与自检都在 `viewModelScope` 里跑，退出页面即取消，不会往已销毁的界面写状态。
 */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: SettingsStore,
    private val profiles: ProviderProfileStore,
    private val tokenChecker: MineruTokenChecker,
    private val translatorFactory: TranslatorFactory,
    private val chatApi: ChatApi,
    private val exporter: Exporter
) : ViewModel() {

    private val initial = store.snapshot()

    private val _state = MutableStateFlow(
        SettingsUiState(form = SettingsForm.from(initial), saved = initial)
    )
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    private val _effects = Channel<SettingsEffect>(Channel.BUFFERED)
    val effects: Flow<SettingsEffect> = _effects.receiveAsFlow()

    private var probeJob: Job? = null
    private var saveJob: Job? = null
    private var modelsJob: Job? = null

    init {
        // 别的地方（目前只有对话页复用 Key）改了设置时，跟着刷新「已保存」快照；
        // 用户正在改的草稿不覆盖——正在敲的东西不能被后台写盘冲掉。
        viewModelScope.launch {
            store.state.collect { latest ->
                _state.update { current ->
                    val untouched = current.form == SettingsForm.from(current.saved)
                    current.copy(
                        saved = latest,
                        form = if (untouched) SettingsForm.from(latest) else current.form
                    )
                }
            }
        }
        // 两份方案清单跟着存储走；方案在别处删掉时界面同步收起来
        viewModelScope.launch {
            profiles.translator.collect { list ->
                _state.update { it.copy(translatorProfiles = list) }
            }
        }
        viewModelScope.launch {
            profiles.chat.collect { list ->
                _state.update { it.copy(chatProfiles = list) }
            }
        }
    }

    fun onIntent(intent: SettingsIntent) {
        when (intent) {
            // 检测结论只对应「检测时那一份输入」：改了 Token 就把旧结论收起来，
            // 否则会出现「改过了还显示有效」这种骗人的提示。
            is SettingsIntent.TokenChanged -> _state.update { current ->
                current.copy(
                    form = current.form.copy(mineruToken = intent.value),
                    probe = if (current.probe.target == ProbeTarget.TOKEN) {
                        SettingsProbe.Idle
                    } else {
                        current.probe
                    }
                )
            }
            is SettingsIntent.ParserKindChanged -> editForm { it.copy(parserKind = intent.value) }
            is SettingsIntent.DownloadModeChanged -> editForm { it.copy(downloadMode = intent.value) }
            is SettingsIntent.DefaultModelChanged -> editForm { it.copy(defaultModel = intent.value) }
            is SettingsIntent.LanguageChanged -> editForm { it.copy(language = intent.value) }
            is SettingsIntent.ThemeModeChanged -> applyAppearance { it.copy(themeMode = intent.value) }
            is SettingsIntent.AppLanguageChanged ->
                applyAppearance { it.copy(appLanguage = intent.value) }

            is SettingsIntent.PaletteChanged -> applyAppearance { it.copy(palette = intent.value) }
            is SettingsIntent.OcrChanged -> editForm { it.copy(isOcr = intent.value) }
            is SettingsIntent.FormulaChanged -> editForm { it.copy(enableFormula = intent.value) }
            is SettingsIntent.TableChanged -> editForm { it.copy(enableTable = intent.value) }
            is SettingsIntent.AutoTranslateChanged -> editForm { it.copy(autoTranslate = intent.value) }
            is SettingsIntent.TranslatorProviderChanged ->
                editEndpoint(ProbeTarget.TRANSLATOR) { it.withTranslatorProvider(intent.value) }

            is SettingsIntent.TranslatorBaseUrlChanged ->
                editEndpoint(ProbeTarget.TRANSLATOR) { it.copy(translatorBaseUrl = intent.value) }

            is SettingsIntent.TranslatorModelChanged ->
                editEndpoint(ProbeTarget.TRANSLATOR) { it.copy(translatorModel = intent.value) }

            is SettingsIntent.TranslatorApiKeyChanged ->
                editEndpoint(ProbeTarget.TRANSLATOR) { it.copy(translatorApiKey = intent.value) }

            is SettingsIntent.ChatBaseUrlChanged ->
                editEndpoint(ProbeTarget.CHAT, resetModels = true) { it.copy(chatBaseUrl = intent.value) }

            is SettingsIntent.ChatProviderChanged ->
                editEndpoint(ProbeTarget.CHAT, resetModels = true) { it.withChatProvider(intent.value) }

            is SettingsIntent.ChatModelChanged ->
                editEndpoint(ProbeTarget.CHAT) { it.copy(chatModel = intent.value) }

            is SettingsIntent.ChatProtocolChanged ->
                editEndpoint(ProbeTarget.CHAT, resetModels = true) { it.copy(chatProtocol = intent.value) }

            is SettingsIntent.ChatApiKeyChanged ->
                editEndpoint(ProbeTarget.CHAT, resetModels = true) { it.copy(chatApiKey = intent.value) }

            is SettingsIntent.ChatPromptChanged -> editForm { it.copy(chatSystemPrompt = intent.value) }

            is SettingsIntent.ToggleSecret -> _state.update { current ->
                val secrets = current.secrets
                current.copy(
                    secrets = when (intent.field) {
                        SecretField.MINERU_TOKEN -> secrets.copy(mineruToken = !secrets.mineruToken)
                        SecretField.TRANSLATOR_KEY -> secrets.copy(translatorKey = !secrets.translatorKey)
                        SecretField.CHAT_KEY -> secrets.copy(chatKey = !secrets.chatKey)
                    }
                )
            }

            is SettingsIntent.SaveProfile -> saveProfile(intent.kind, intent.name)
            is SettingsIntent.ApplyProfile -> applyProfile(intent.kind, intent.id)
            is SettingsIntent.DeleteProfile -> deleteProfile(intent.kind, intent.id)

            SettingsIntent.TestToken -> testToken()
            SettingsIntent.TestTranslator -> testTranslator()
            SettingsIntent.TestChat -> testChat()
            SettingsIntent.FetchChatModels -> fetchChatModels()
            SettingsIntent.DismissProbe -> _state.update { it.copy(probe = SettingsProbe.Idle) }

            SettingsIntent.Save -> save()
            SettingsIntent.ExportConfig -> exportConfig()
            SettingsIntent.Revert -> _state.update {
                it.copy(form = SettingsForm.from(it.saved), probe = SettingsProbe.Idle)
            }

            is SettingsIntent.OpenSection -> _state.update { it.copy(section = intent.section) }

            // 返回分层：子页先回列表（草稿不丢），列表上才有「要不要放弃修改」的问题
            SettingsIntent.Back -> {
                val current = _state.value
                when {
                    current.discardPrompt -> _state.update { it.copy(discardPrompt = false) }
                    !current.section.isRoot ->
                        _state.update { it.copy(section = SettingsSection.ROOT) }

                    current.isDirty -> _state.update { it.copy(discardPrompt = true) }
                    else -> emit(SettingsEffect.NavigateBack)
                }
            }

            SettingsIntent.DismissDiscard -> _state.update { it.copy(discardPrompt = false) }
            SettingsIntent.DiscardAndBack -> {
                _state.update { it.copy(discardPrompt = false, form = SettingsForm.from(it.saved)) }
                emit(SettingsEffect.NavigateBack)
            }
        }
    }

    private fun save() {
        if (saveJob?.isActive == true) return
        val current = _state.value
        if (!current.isDirty) {
            emit(SettingsEffect.Message(context.getString(R.string.effect_no_changes)))
            return
        }
        val next = current.form.toSettings()
        saveJob = viewModelScope.launch {
            _state.update { it.copy(saving = true) }
            val result = runCatching {
                // 写 prefs 与 Keystore 加密都是阻塞 IO
                withContext(Dispatchers.IO) { store.update { next } }
                next
            }
            // 成功时把清洗后的值写回草稿：否则输入框里的首尾空白会让「脏」永远为真
            _state.update {
                val savedNow = result.getOrNull()
                it.copy(
                    saving = false,
                    saved = savedNow ?: it.saved,
                    form = if (savedNow != null) SettingsForm.from(savedNow) else it.form
                )
            }
            emit(
                SettingsEffect.Message(
                    result.fold(
                        onSuccess = { context.getString(R.string.effect_saved) },
                        onFailure = { context.getString(R.string.effect_save_failed, it.userMessage()) }
                    )
                )
            )
        }
    }

    /**
     * 外观三档（配色 / 深色模式 / 语言）**选完立即生效**，不走「改草稿 → 保存」流程。
     *
     * [SettingsStore.update] 先更新内存（界面当帧拿到新值）再异步落盘；
     * 草稿同步跟上，避免外观字段在新旧快照之间造成假脏标记。
     * 语言另外同步给系统 per-app locale：Activity 由系统重建，冷启动也由系统恢复。
     */
    private fun applyAppearance(block: (Settings) -> Settings) {
        val saved = _state.value.saved
        val next = block(saved)
        if (next == saved) return
        _state.update { current ->
            current.copy(
                saved = next,
                form = current.form.copy(
                    themeMode = next.themeMode,
                    appLanguage = next.appLanguage,
                    palette = next.palette
                )
            )
        }
        store.update { next }
        if (next.appLanguage != saved.appLanguage) applyLanguage(next.appLanguage)
    }

    private fun applyLanguage(language: AppLanguage) {
        runCatching {
            val manager = context.getSystemService(LocaleManager::class.java)
            manager.applicationLocales = if (language.tag.isEmpty()) {
                LocaleList.getEmptyLocaleList()
            } else {
                LocaleList.forLanguageTags(language.tag)
            }
        }
    }

    /**
     * 配置导出：把「已保存生效」的那一份配置（不是草稿）连同两份服务商方案
     * 写成 JSON，落到系统下载目录。方案里的 Key 是密文存储，导出前先解密——
     * 带上 Key 才能真正换机即用，代价是导出文件本身要当密码保管。
     */
    private fun exportConfig() {
        viewModelScope.launch {
            try {
                val config = ConfigExport(
                    exportedAt = nowMillis().toEpochMilliseconds(),
                    settings = _state.value.saved.toSettingsExport(),
                    translatorProfiles = profiles.snapshot(ProfileKind.TRANSLATOR).map { profile ->
                        profile.toProfileExport(profiles.revealKey(ProfileKind.TRANSLATOR, profile.id))
                    },
                    chatProfiles = profiles.snapshot(ProfileKind.CHAT).map { profile ->
                        profile.toProfileExport(profiles.revealKey(ProfileKind.CHAT, profile.id))
                    }
                )
                val json = AppJson.encodeToString(config)
                val name = withContext(Dispatchers.IO) { exporter.exportConfig(json) }
                emit(SettingsEffect.Message(context.getString(R.string.toast_saved_to, name)))
            } catch (e: Throwable) {
                emit(
                    SettingsEffect.Message(
                        context.getString(R.string.toast_export_failed, e.userMessage())
                    )
                )
            }
        }
    }

    private fun testToken() {
        val token = _state.value.form.mineruToken.trim()
        if (token.isEmpty()) {
            emit(SettingsEffect.Message(context.getString(R.string.effect_fill_token)))
            return
        }
        probeJob?.cancel()
        probeJob = viewModelScope.launch {
            _state.update { it.copy(probe = SettingsProbe.Running(ProbeTarget.TOKEN)) }
            // 读响应体是阻塞网络 IO，必须切到 IO 线程
            val result = withContext(Dispatchers.IO) { tokenChecker.check(token) }
            _state.update {
                it.copy(
                    probe = result.fold(
                        onSuccess = {
                            SettingsProbe.Success(
                                ProbeTarget.TOKEN,
                                context.getString(R.string.probe_token_ok)
                            )
                        },
                        onFailure = {
                            SettingsProbe.Failure(
                                ProbeTarget.TOKEN,
                                context.getString(R.string.probe_token_fail, it.userMessage())
                            )
                        }
                    )
                )
            }
        }
    }

    private fun testTranslator() {
        val form = _state.value.form
        probeJob?.cancel()
        probeJob = viewModelScope.launch {
            _state.update { it.copy(probe = SettingsProbe.Running(ProbeTarget.TRANSLATOR)) }
            val probe = try {
                val translator = translatorFactory.create(
                    baseUrl = form.translatorBaseUrl.trim(),
                    model = form.translatorModel.trim(),
                    apiKey = form.translatorApiKey.trim()
                )
                val output = withContext(Dispatchers.IO) {
                    withTimeout(PROBE_TIMEOUT_MS) {
                        translator.translate(SAMPLE_SENTENCE, "中文") { _, _ -> }
                    }
                }
                SettingsProbe.Success(
                    ProbeTarget.TRANSLATOR,
                    context.getString(R.string.probe_translator_ok, output)
                )
            } catch (e: Throwable) {
                // 页面销毁导致的取消不是失败结论，交回给取消逻辑
                if (e is CancellationException) throw e
                SettingsProbe.Failure(
                    ProbeTarget.TRANSLATOR,
                    context.getString(R.string.probe_translator_fail, e.userMessage())
                )
            }
            _state.update { it.copy(probe = probe) }
        }
    }

    /**
     * 对话自检：真发一条极短的消息。
     *
     * 不能拿翻译服务的测试代替——协议不同（Anthropic 走 `/v1/messages`、换鉴权头），
     * 模型也可能不同，翻译能通不代表对话能通。这里刻意不带 System Prompt：
     * 测的是「端点通不通」，不是「人格设定对不对」。
     */
    private fun testChat() {
        val form = _state.value.form
        // 与 ChatViewModel 的取值规则保持一致：留空回落到翻译服务的地址与 Key
        val baseUrl = form.chatBaseUrl.trim().ifBlank { form.translatorBaseUrl.trim() }
        if (baseUrl.isEmpty() || form.chatModel.isBlank()) {
            emit(SettingsEffect.Message(context.getString(R.string.effect_fill_chat)))
            return
        }
        probeJob?.cancel()
        probeJob = viewModelScope.launch {
            _state.update { it.copy(probe = SettingsProbe.Running(ProbeTarget.CHAT)) }
            val probe = try {
                val reply = withContext(Dispatchers.IO) {
                    withTimeout(PROBE_TIMEOUT_MS) {
                        chatApi.stream(
                            ChatRequest(
                                baseUrl = baseUrl,
                                apiKey = form.chatApiKey.trim().ifBlank { form.translatorApiKey.trim() },
                                model = form.chatModel.trim(),
                                systemPrompt = null,
                                messages = listOf(ChatMessage(role = ChatRole.USER, content = PROBE_QUESTION)),
                                protocol = form.chatProtocol
                            )
                        ) { _ -> }
                    }
                }
                SettingsProbe.Success(
                    ProbeTarget.CHAT,
                    context.getString(R.string.probe_chat_ok, reply.trim().take(60))
                )
            } catch (e: Throwable) {
                if (e is CancellationException) throw e
                SettingsProbe.Failure(
                    ProbeTarget.CHAT,
                    context.getString(R.string.probe_chat_fail, e.userMessage())
                )
            }
            _state.update { it.copy(probe = probe) }
        }
    }

    /**
     * 读对话端点的模型清单。
     *
     * 这是唯一一个「不用先有模型名」的按钮：用户往往只知道 Base URL 与 Key，
     * 让模型名从端点读回来，比让他去翻文档抄一遍靠谱。读失败不清空已有候选。
     */
    private fun fetchChatModels() {
        val form = _state.value.form
        val baseUrl = form.chatBaseUrl.trim().ifBlank { form.translatorBaseUrl.trim() }
        if (baseUrl.isEmpty()) {
            emit(SettingsEffect.Message(context.getString(R.string.effect_fill_base_url)))
            return
        }
        if (modelsJob?.isActive == true) return
        val apiKey = form.chatApiKey.trim().ifBlank { form.translatorApiKey.trim() }
        modelsJob = viewModelScope.launch {
            _state.update { it.copy(fetchingChatModels = true) }
            val result = runCatching {
                withTimeout(MODELS_TIMEOUT_MS) { chatApi.models(baseUrl, apiKey, form.chatProtocol) }
            }
            _state.update { current ->
                current.copy(
                    fetchingChatModels = false,
                    fetchedChatModels = result.getOrDefault(current.fetchedChatModels)
                )
            }
            emit(
                SettingsEffect.Message(
                    result.fold(
                        onSuccess = { models ->
                            if (models.isEmpty()) {
                                context.getString(R.string.probe_models_empty)
                            } else {
                                context.getString(R.string.probe_models_found, models.size)
                            }
                        },
                        onFailure = {
                            context.getString(R.string.probe_models_fail, it.userMessage())
                        }
                    )
                )
            )
        }
    }

    /**
     * 改端点 / 模型 / Key 之后，上一次的检测结论就不再代表当前配置，顺手收回；
     * 否则会出现「改完地址还挂着可用」这种骗人的卡片。
     *
     * [resetModels] 用于端点、协议、Key 变化：读回来的模型清单只对当时的端点有效，
     * 换一家还留着上一家的候选，点一下就是一个必然失败的模型名。
     */
    private fun editEndpoint(
        target: ProbeTarget,
        resetModels: Boolean = false,
        block: (SettingsForm) -> SettingsForm
    ) {
        _state.update { current ->
            current.copy(
                form = block(current.form),
                probe = if (current.probe.target == target) SettingsProbe.Idle else current.probe,
                fetchedChatModels = if (resetModels) emptyList() else current.fetchedChatModels,
                // 手动改端点后不再对应任何方案，撤销「当前方案」标记，下拉回到占位文案
                translatorProfileId = if (target == ProbeTarget.TRANSLATOR) {
                    null
                } else {
                    current.translatorProfileId
                },
                chatProfileId = if (target == ProbeTarget.CHAT) null else current.chatProfileId
            )
        }
    }

    private inline fun editForm(block: (SettingsForm) -> SettingsForm) {
        _state.update { it.copy(form = block(it.form)) }
    }

    /** 把当前草稿里的端点配置（含 Key，落库前加密）存成命名方案，并标为「当前方案」。 */
    private fun saveProfile(kind: ProfileKind, name: String) {
        val form = _state.value.form
        val id = when (kind) {
            ProfileKind.TRANSLATOR -> profiles.save(
                kind, name, form.translatorBaseUrl, form.translatorModel, form.translatorApiKey
            )
            // 对话存「生效值」：端点与 Key 留空时回落到翻译服务，方案必须自包含，
            // 否则翻译那边一换，这套方案就指向了别人的端点
            ProfileKind.CHAT -> profiles.save(
                kind, name,
                form.chatBaseUrl.trim().ifBlank { form.translatorBaseUrl.trim() },
                form.chatModel,
                form.chatApiKey.trim().ifBlank { form.translatorApiKey.trim() },
                form.chatProtocol
            )
        }
        _state.update {
            if (kind == ProfileKind.TRANSLATOR) it.copy(translatorProfileId = id)
            else it.copy(chatProfileId = id)
        }
        val savedName = profiles.profile(kind, id)?.name.orEmpty()
        emit(SettingsEffect.Message(context.getString(R.string.effect_profile_saved, savedName)))
    }

    /** 应用方案：端点/模型/Key（对话还有协议）整体写回草稿，等用户按「保存设置」落盘。 */
    private fun applyProfile(kind: ProfileKind, id: String) {
        val profile = profiles.profile(kind, id) ?: return
        val apiKey = profiles.revealKey(kind, id)
        when (kind) {
            ProfileKind.TRANSLATOR -> _state.update { current ->
                current.copy(
                    form = current.form.copy(
                        translatorBaseUrl = profile.baseUrl,
                        translatorModel = profile.model,
                        translatorApiKey = apiKey
                    ),
                    probe = if (current.probe.target == ProbeTarget.TRANSLATOR) {
                        SettingsProbe.Idle
                    } else {
                        current.probe
                    },
                    translatorProfileId = id
                )
            }

            ProfileKind.CHAT -> _state.update { current ->
                current.copy(
                    form = current.form.copy(
                        chatBaseUrl = profile.baseUrl,
                        chatModel = profile.model,
                        chatApiKey = apiKey,
                        chatProtocol = profile.protocol ?: current.form.chatProtocol
                    ),
                    probe = if (current.probe.target == ProbeTarget.CHAT) {
                        SettingsProbe.Idle
                    } else {
                        current.probe
                    },
                    fetchedChatModels = emptyList(),
                    chatProfileId = id
                )
            }
        }
        emit(SettingsEffect.Message(context.getString(R.string.effect_profile_applied, profile.name)))
    }

    private fun deleteProfile(kind: ProfileKind, id: String) {
        val name = profiles.profile(kind, id)?.name.orEmpty()
        profiles.delete(kind, id)
        _state.update {
            when {
                kind == ProfileKind.TRANSLATOR && it.translatorProfileId == id ->
                    it.copy(translatorProfileId = null)

                kind == ProfileKind.CHAT && it.chatProfileId == id ->
                    it.copy(chatProfileId = null)

                else -> it
            }
        }
        emit(SettingsEffect.Message(context.getString(R.string.effect_profile_deleted, name)))
    }

    private fun emit(effect: SettingsEffect) {
        _effects.trySend(effect)
    }

    private companion object {
        const val PROBE_TIMEOUT_MS = 90_000L
        /** 读模型列表不该拖太久：中转查上游有时很慢，但 30 秒还没回就该报错。 */
        const val MODELS_TIMEOUT_MS = 30_000L
        const val SAMPLE_SENTENCE = "The quick brown fox jumps over the lazy dog."
        const val PROBE_QUESTION = "只回复 OK 两个字母，不要解释。"
    }
}
