package io.savant.assey.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import io.savant.assey.domain.ChatMessage
import io.savant.assey.domain.ChatSession
import io.savant.assey.R
import io.savant.assey.ui.ChatViewModel
import io.savant.assey.ui.components.MarkdownBubble
import io.savant.assey.ui.home.formatTime

/**
 * 对话页入口：接上 [ChatUiState] 与一次性提示，另负责「离开前刷盘」。
 */
@Composable
fun ChatRoute(
    snackbarHost: SnackbarHostState,
    modelName: String,
    bottomBar: @Composable () -> Unit,
    viewModel: ChatViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()

    LaunchedEffect(viewModel) {
        // 进来先选一条会话（没有就保持欢迎页）
        viewModel.ensureVisible()
        viewModel.effects.collect { effect ->
            when (effect) {
                is ChatEffect.Message -> snackbarHost.showSnackbar(effect.text)
            }
        }
    }

    // 离开页面时把还在去抖窗口里的增量立刻写盘，别等进程被杀
    DisposableEffect(Unit) {
        onDispose { viewModel.flush() }
    }

    // 键盘弹出时把底栏让出来：输入栏和导航栏一起悬在键盘上会挤成一团
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0

    ChatScreen(
        state = state,
        modelName = modelName,
        onIntent = viewModel::onIntent,
        snackbarHost = snackbarHost,
        bottomBar = if (imeVisible) NoBottomBar else bottomBar
    )
}

private val NoBottomBar: @Composable () -> Unit = {}

/**
 * 对话页：单会话视图 + 底部输入栏，历史会话放在底部抽屉里。
 *
 * 渲染上有个取舍：assistant 的消息走 [MarkdownBubble]（CommonMark + GFM 全量，流式增量解析），
 * user 的消息直接按纯文本显示——用户输入的 Markdown 记号和气泡背景混在一起反而难看。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    state: ChatUiState,
    modelName: String,
    onIntent: (ChatIntent) -> Unit,
    snackbarHost: SnackbarHostState,
    bottomBar: @Composable () -> Unit = {}
) {
    val listState = rememberLazyListState()

    // 新消息或流式增量都会改变长度，滚到底让用户看到最新内容
    LaunchedEffect(state.messages.size, state.lastMessageLength) {
        val count = state.messages.size
        if (count > 0) listState.scrollToItem(count - 1)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            state.title,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                        Text(
                            modelName.ifBlank { stringResource(R.string.chat_no_service) },
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { onIntent(ChatIntent.OpenHistory) }) {
                        Icon(Icons.Default.History, contentDescription = stringResource(R.string.chat_history_title))
                    }
                    IconButton(onClick = { onIntent(ChatIntent.NewSession) }) {
                        Icon(Icons.Default.Add, contentDescription = stringResource(R.string.cd_new_chat))
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHost) },
        bottomBar = bottomBar
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .imePadding()
        ) {
            if (state.welcome) {
                EmptyChat(
                    modifier = Modifier.weight(1f),
                    onPick = { onIntent(ChatIntent.InputChanged(it)) }
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(state.messages, key = { it.id }) { message ->
                        MessageBubble(
                            message = message,
                            streaming = state.streaming && message.id == state.messages.last().id,
                            onCopy = { onIntent(ChatIntent.Copy(message.content)) },
                            onRetry = { onIntent(ChatIntent.Regenerate) }
                        )
                    }
                    if (state.typing) {
                        item(key = "typing") {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularProgressIndicator(
                                    Modifier.size(14.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    stringResource(R.string.chat_typing),
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            InputBar(
                value = state.input,
                onValueChange = { onIntent(ChatIntent.InputChanged(it)) },
                streaming = state.streaming,
                onSend = { onIntent(ChatIntent.Send) },
                onStop = { onIntent(ChatIntent.Stop) }
            )
        }
    }

    if (state.historyOpen) {
        ModalBottomSheet(onDismissRequest = { onIntent(ChatIntent.CloseHistory) }) {
            HistorySheet(
                sessions = state.sessions,
                activeId = state.activeId,
                onOpen = { onIntent(ChatIntent.OpenSession(it)) },
                onDelete = { onIntent(ChatIntent.DeleteSession(it)) }
            )
        }
    }
}

@Composable
private fun MessageBubble(
    message: ChatMessage,
    streaming: Boolean,
    onCopy: () -> Unit,
    onRetry: () -> Unit
) {
    if (message.isUser) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Surface(
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp)
            ) {
                Text(
                    message.content,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                )
            }
        }
        return
    }

    val container = if (message.error) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    Column(Modifier.fillMaxWidth()) {
        Surface(
            color = container,
            shape = RoundedCornerShape(16.dp, 16.dp, 16.dp, 4.dp),
            modifier = Modifier.widthIn(max = 640.dp)
        ) {
            // 选区由 Markdown 引擎自己管（跨块选择 + 系统复制菜单），不再套 SelectionContainer
            Box(Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                if (message.content.isBlank()) {
                    Text("…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    MarkdownBubble(message.content, streaming = streaming)
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (message.content.isNotBlank()) {
                TextButton(onClick = onCopy, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Icon(
                        Icons.Default.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.chat_copy), fontSize = 11.sp)
                }
            }
            if (message.error) {
                TextButton(onClick = onRetry, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Icon(
                        Icons.Default.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.chat_retry), fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun InputBar(
    value: String,
    onValueChange: (String) -> Unit,
    streaming: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit
) {
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 3.dp) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.weight(1f),
                placeholder = { Text(stringResource(R.string.chat_input_hint), fontSize = 14.sp) },
                maxLines = 6,
                shape = RoundedCornerShape(20.dp)
            )
            Spacer(Modifier.width(8.dp))
            FilledIconButton(
                onClick = { if (streaming) onStop() else onSend() },
                enabled = streaming || value.isNotBlank(),
                modifier = Modifier.padding(bottom = 4.dp)
            ) {
                Icon(
                    if (streaming) Icons.Default.Stop else Icons.AutoMirrored.Filled.Send,
                    contentDescription = if (streaming) stringResource(R.string.cd_stop) else stringResource(R.string.cd_send)
                )
            }
        }
    }
}

@Composable
private fun EmptyChat(modifier: Modifier = Modifier, onPick: (String) -> Unit) {
    val suggestions = listOf(
        stringResource(R.string.chat_suggestion_1),
        stringResource(R.string.chat_suggestion_2),
        stringResource(R.string.chat_suggestion_3)
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(stringResource(R.string.chat_welcome), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.chat_local_only),
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(20.dp))
        suggestions.forEach { text ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clickable { onPick(text) }
            ) {
                Text(
                    text,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    fontSize = 13.sp
                )
            }
        }
    }
}

@Composable
private fun HistorySheet(
    sessions: List<ChatSession>,
    activeId: String?,
    onOpen: (String) -> Unit,
    onDelete: (String) -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 24.dp)
    ) {
        Text(stringResource(R.string.chat_history_title), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        if (sessions.isEmpty()) {
            Text(
                stringResource(R.string.chat_history_empty),
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 24.dp)
            )
            return@Column
        }
        LazyColumn(Modifier.fillMaxWidth()) {
            items(sessions, key = { it.id }) { session ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .background(
                            if (session.id == activeId) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                            RoundedCornerShape(12.dp)
                        )
                        .padding(start = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        Modifier
                            .weight(1f)
                            .padding(vertical = 10.dp)
                    ) {
                        Text(session.title, fontWeight = FontWeight.Medium, maxLines = 1)
                        Text(
                            stringResource(R.string.chat_history_count, formatTime(session.updatedAt), session.messages.size),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { onOpen(session.id) }) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.cd_open))
                    }
                    IconButton(onClick = { onDelete(session.id) }) {
                        Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.cd_delete))
                    }
                }
            }
        }
    }
}
