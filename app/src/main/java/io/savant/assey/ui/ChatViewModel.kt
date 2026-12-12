package io.savant.assey.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.savant.assey.R
import io.savant.assey.core.newId
import io.savant.assey.core.nowMillis
import io.savant.assey.core.userMessage
import io.savant.assey.data.chat.ChatApi
import io.savant.assey.data.chat.ChatStore
import io.savant.assey.data.store.SettingsStore
import io.savant.assey.domain.ChatMessage
import io.savant.assey.domain.ChatRequest
import io.savant.assey.domain.ChatRole
import io.savant.assey.domain.ChatSession
import io.savant.assey.domain.Settings
import io.savant.assey.ui.chat.ChatEffect
import io.savant.assey.ui.chat.ChatIntent
import io.savant.assey.ui.chat.ChatUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 对话的状态与副作用。
 *
 * 和任务链路不同，这里所有事都在主进程内存里完成：消息先写进 [ChatStore] 的 StateFlow
 * （UI 立刻能看到），流式增量不断覆盖最后一条 assistant 消息，落盘交给 store 去抖。
 *
 * 对外只有一份 [ChatUiState]：会话、流式标志、输入框、历史面板合成一个对象；
 * 界面发 [ChatIntent]，提示条走 [ChatEffect]。
 *
 * ViewModel 销毁时把还没落盘的增量刷一次，避免刚生成的内容随 Activity 一起消失。
 */
@HiltViewModel
class ChatViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: ChatStore,
    private val api: ChatApi,
    private val settingsStore: SettingsStore
) : ViewModel() {

    private val _activeId = MutableStateFlow<String?>(null)
    private val _streaming = MutableStateFlow(false)
    private val _input = MutableStateFlow("")
    private val _historyOpen = MutableStateFlow(false)

    val state: StateFlow<ChatUiState> = combine(
        store.sessions,
        _activeId,
        _streaming,
        _input,
        _historyOpen
    ) { sessions, activeId, streaming, input, historyOpen ->
        ChatUiState(
            sessions = sessions,
            activeId = activeId,
            streaming = streaming,
            input = input,
            historyOpen = historyOpen
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ChatUiState())

    private val _effects = Channel<ChatEffect>(Channel.BUFFERED)
    val effects: Flow<ChatEffect> = _effects.receiveAsFlow()

    private var job: Job? = null

    private val active: ChatSession? get() = _activeId.value?.let { store.get(it) }

    fun onIntent(intent: ChatIntent) {
        when (intent) {
            is ChatIntent.InputChanged -> _input.value = intent.value
            ChatIntent.Send -> send(_input.value)
            ChatIntent.Stop -> stop()
            ChatIntent.Regenerate -> regenerate()

            ChatIntent.NewSession -> newSession()
            is ChatIntent.OpenSession -> {
                open(intent.id)
                _historyOpen.value = false
            }

            is ChatIntent.DeleteSession -> delete(intent.id)

            ChatIntent.OpenHistory -> _historyOpen.value = true
            ChatIntent.CloseHistory -> _historyOpen.value = false

            is ChatIntent.Copy -> copy(intent.text)
        }
    }

    /**
     * 从首页进来时调用：没有选中会话就自动打开最近一条。
     * 一条都没有时保持 null——界面显示欢迎页，用户发第一句时才真正建会话，
     * 免得每次点进来都多出一个空的「新对话」。
     */
    fun ensureVisible() {
        val current = _activeId.value
        if (current != null && store.get(current) != null) return
        _activeId.value = store.sessions.value.firstOrNull()?.id
    }

    /** 页面销毁时把未落盘的增量写下去。 */
    fun flush() = store.flush()

    override fun onCleared() {
        stop()
        store.flush()
    }

    private fun open(id: String) {
        if (id == _activeId.value) return
        stop()
        _activeId.value = id
    }

    private fun newSession() {
        stop()
        val now = nowMillis()
        val session = ChatSession(
            id = newId(),
            title = context.getString(R.string.chat_new_session),
            createdAt = now,
            updatedAt = now
        )
        store.upsert(session)
        _activeId.value = session.id
    }

    private fun delete(id: String) {
        if (id == _activeId.value) stop()
        store.delete(id)
        if (id == _activeId.value) _activeId.value = store.sessions.value.firstOrNull()?.id
    }

    private fun send(raw: String) {
        val content = raw.trim()
        if (content.isEmpty() || _streaming.value) return
        val session = ensureSession()
        val now = nowMillis()
        val user = ChatMessage(
            id = newId(),
            role = ChatRole.USER,
            content = content,
            createdAt = now
        )
        val isFirst = session.messages.none { it.isUser }
        store.mutate(session.id) { current ->
            current.copy(
                title = if (isFirst) titleOf(content) else current.title,
                messages = current.messages + user
            )
        }
        _input.value = ""
        runStream(session.id, store.get(session.id)?.messages.orEmpty())
    }

    /** 重新生成：丢掉末尾的 assistant 消息，用已有上下文再请求一次。 */
    private fun regenerate() {
        val session = active ?: return
        if (_streaming.value) return
        val kept = session.messages.dropLastWhile { !it.isUser }
        if (kept.isEmpty() || !kept.last().isUser) return
        store.mutate(session.id) { it.copy(messages = kept) }
        runStream(session.id, kept)
    }

    private fun stop() {
        job?.cancel()
        job = null
        _streaming.value = false
    }

    private fun copy(text: String) {
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        manager.setPrimaryClip(ClipData.newPlainText("chat", text))
        _effects.trySend(ChatEffect.Message(context.getString(R.string.toast_copied)))
    }

    private fun runStream(sessionId: String, history: List<ChatMessage>) {
        val placeholder = ChatMessage(
            id = newId(),
            role = ChatRole.ASSISTANT,
            content = "",
            createdAt = nowMillis()
        )
        store.mutate(sessionId) { it.copy(messages = it.messages + placeholder) }

        val settings = settingsStore.snapshot()
        if (!settings.chatReady) {
            // 没配端点就不发请求，直接在占位气泡里说清楚去哪儿配
            val message = context.getString(R.string.chat_not_configured)
            store.mutate(sessionId) { session ->
                session.copy(
                    messages = session.messages.map {
                        if (it.id == placeholder.id) it.copy(content = message, error = true) else it
                    }
                )
            }
            _effects.trySend(ChatEffect.Message(message))
            store.flush()
            return
        }
        // 只带最近若干条，长对话不至于把上下文窗口一次打满
        val context = history.filterNot { it.error }.takeLast(MAX_CONTEXT_MESSAGES)

        _streaming.value = true
        job = viewModelScope.launch {
            try {
                api.stream(settings.toChatRequest(context)) { delta ->
                    store.mutate(sessionId) { session ->
                        session.copy(
                            messages = session.messages.map {
                                if (it.id == placeholder.id) it.copy(content = it.content + delta) else it
                            }
                        )
                    }
                }
            } catch (e: CancellationException) {
                markStopped(sessionId, placeholder.id)
            } catch (e: Throwable) {
                val message = e.userMessage()
                store.mutate(sessionId) { session ->
                    session.copy(
                        messages = session.messages.map {
                            if (it.id == placeholder.id) {
                                it.copy(content = message, error = true)
                            } else {
                                it
                            }
                        }
                    )
                }
                _effects.trySend(ChatEffect.Message(message))
            } finally {
                _streaming.value = false
                job = null
                store.flush()
            }
        }
    }

    /** 用户中途停止：保留已生成的内容，一个字都没出就标记成「已停止」。 */
    private fun markStopped(sessionId: String, messageId: String) {
        store.mutate(sessionId) { session ->
            session.copy(
                messages = session.messages.map {
                    if (it.id == messageId && it.content.isBlank()) {
                        it.copy(content = context.getString(R.string.chat_stopped), error = true)
                    } else {
                        it
                    }
                }
            )
        }
    }

    private fun ensureSession(): ChatSession {
        val current = active
        if (current != null) return current
        val now = nowMillis()
        val session = ChatSession(
            id = newId(),
            title = context.getString(R.string.chat_new_session),
            createdAt = now,
            updatedAt = now
        )
        store.upsert(session)
        _activeId.value = session.id
        return session
    }

    private fun titleOf(text: String): String {
        val single = text.replace('\n', ' ').trim()
        return if (single.length <= TITLE_LENGTH) single else single.take(TITLE_LENGTH) + "…"
    }

    private fun Settings.toChatRequest(history: List<ChatMessage>) = ChatRequest(
        // 留空则复用翻译服务的地址/Key，大多数中转站两边是同一套凭证
        baseUrl = chatBaseUrl.trim().ifBlank { translatorBaseUrl },
        apiKey = chatApiKey.trim().ifBlank { translatorApiKey },
        model = chatModel.trim(),
        protocol = chatProtocol,
        systemPrompt = chatSystemPrompt,
        messages = history
    )

    private companion object {
        const val MAX_CONTEXT_MESSAGES = 40
        const val TITLE_LENGTH = 18
    }
}
