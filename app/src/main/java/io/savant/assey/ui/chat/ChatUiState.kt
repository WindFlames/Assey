package io.savant.assey.ui.chat

import io.savant.assey.domain.ChatSession

/**
 * 对话页状态。
 *
 * 会话列表与流式标志来自 [io.savant.assey.data.chat.ChatStore]，输入框与历史面板是页内状态；
 * 这里合成一份，界面不再分别 collect 四五个 StateFlow。
 */
data class ChatUiState(
    val sessions: List<ChatSession> = emptyList(),
    val activeId: String? = null,
    val streaming: Boolean = false,
    val input: String = "",
    val historyOpen: Boolean = false
) {
    val active: ChatSession? get() = sessions.firstOrNull { it.id == activeId }

    val messages get() = active?.messages.orEmpty()

    /** 没有会话或会话还是空的：显示欢迎页与建议问句。 */
    val welcome: Boolean get() = messages.isEmpty()

    val canSend: Boolean get() = input.isNotBlank() && !streaming

    /** 空回落到 null，占位文案「对话」由 ChatScreen 按资源出。 */
    val title: String?
        get() = active?.title?.takeIf { it.isNotBlank() }

    /** 占位气泡还是空的：显示「正在生成…」 */
    val typing: Boolean
        get() = streaming && messages.lastOrNull()?.content.isNullOrBlank()

    val lastMessageLength: Int get() = messages.lastOrNull()?.content?.length ?: 0
}

/** 对话页动作。 */
sealed interface ChatIntent {
    data class InputChanged(val value: String) : ChatIntent
    data object Send : ChatIntent
    data object Stop : ChatIntent

    /** 丢掉末尾的 assistant 回答，用已有上下文再请求一次。 */
    data object Regenerate : ChatIntent

    data object NewSession : ChatIntent
    data class OpenSession(val id: String) : ChatIntent
    data class DeleteSession(val id: String) : ChatIntent

    data object OpenHistory : ChatIntent
    data object CloseHistory : ChatIntent

    data class Copy(val text: String) : ChatIntent
}

/** 一次性副作用：只有提示条，走 Channel 免得重组时重复弹。 */
sealed interface ChatEffect {
    data class Message(val text: String) : ChatEffect
}
