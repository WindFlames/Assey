package io.savant.assey.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import io.savant.assey.domain.ChatProtocol
import io.savant.assey.domain.DownloadMode
import io.savant.assey.domain.MineruModel
import io.savant.assey.domain.ModelProvider
import io.savant.assey.domain.ParserKind
import io.savant.assey.ui.components.ModelMenuField
import io.savant.assey.ui.components.OptionMenuField

/**
 * 设置页的入口：在这里把 ViewModel 的 StateFlow 与一次性事件接到界面上。
 *
 * [SettingsScreen] 本身是纯函数式的——只吃 [SettingsUiState]、只发 [SettingsIntent]，
 * 因此可以直接在 Preview 或测试里喂一个状态就渲染，不需要真机上的 Hilt 图。
 */
@Composable
fun SettingsRoute(
    snackbarHost: SnackbarHostState,
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is SettingsEffect.Message -> snackbarHost.showSnackbar(effect.text)
                SettingsEffect.NavigateBack -> onBack()
            }
        }
    }

    SettingsScreen(
        state = state,
        onIntent = viewModel::onIntent,
        onBack = { viewModel.onIntent(SettingsIntent.Back) },
        snackbarHost = snackbarHost
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    onIntent: (SettingsIntent) -> Unit,
    onBack: () -> Unit,
    snackbarHost: SnackbarHostState
) {
    // 子页要能返回列表，列表上有未保存修改时返回要先确认——统一交给 Back 处理，
    // 系统返回键与顶栏返回走同一条路
    BackHandler(enabled = state.discardPrompt || !state.atRoot || state.isDirty) {
        onIntent(SettingsIntent.Back)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(state.section.title)
                        if (state.isDirty) {
                            Text(
                                "有未保存的修改",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHost) }
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (state.section) {
                SettingsSection.ROOT -> SettingsRoot(state, onIntent)
                SettingsSection.PARSER -> ParserSection(state, onIntent)
                SettingsSection.TOKEN -> TokenSection(state, onIntent)
                SettingsSection.TRANSLATOR -> TranslatorSection(state, onIntent)
                SettingsSection.CHAT -> ChatSection(state, onIntent)
            }

            // Token 的检测结论贴在输入框下方的 supportingText 里；翻译与对话用结果卡片
            val probe = state.probe
            if (!state.atRoot && probe.target != null && probe.target != ProbeTarget.TOKEN) {
                ProbeCard(probe) { onIntent(SettingsIntent.DismissProbe) }
            }

            SaveBar(state, onIntent)

            Text(
                "Token 与 API Key 使用 Android Keystore 加密后保存在本机，不会写入安装包。",
                fontSize = 11.sp,
                lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(16.dp))
        }
    }

    if (state.discardPrompt) {
        AlertDialog(
            onDismissRequest = { onIntent(SettingsIntent.DismissDiscard) },
            title = { Text("放弃未保存的修改？") },
            text = { Text("改过的 Token、端点、默认参数都会回到上次保存的样子。") },
            confirmButton = {
                TextButton(onClick = { onIntent(SettingsIntent.DiscardAndBack) }) {
                    Text("放弃修改", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { onIntent(SettingsIntent.DismissDiscard) }) { Text("继续编辑") }
            }
        )
    }
}

/**
 * 根列表：四行条目，每行带当前值摘要。
 *
 * 摘要不是装饰——哪一块没配好可以直接看出来（比如翻译服务显示「未配置完成」），
 * 不用挨个点进去翻。
 */
@Composable
private fun SettingsRoot(state: SettingsUiState, onIntent: (SettingsIntent) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GroupLabel("解析")
        SettingsGroup {
            SettingsRow(
                icon = Icons.Outlined.Tune,
                title = "解析设置",
                subtitle = state.parserSummary,
                onClick = { onIntent(SettingsIntent.OpenSection(SettingsSection.PARSER)) }
            )
            HorizontalDivider(Modifier.padding(start = 56.dp))
            SettingsRow(
                icon = Icons.Outlined.Key,
                title = "MinerU Token",
                subtitle = state.tokenSummary,
                onClick = { onIntent(SettingsIntent.OpenSection(SettingsSection.TOKEN)) }
            )
        }

        GroupLabel("模型服务")
        SettingsGroup {
            SettingsRow(
                icon = Icons.Outlined.Translate,
                title = "翻译服务",
                subtitle = state.translatorSummary,
                onClick = { onIntent(SettingsIntent.OpenSection(SettingsSection.TRANSLATOR)) }
            )
            HorizontalDivider(Modifier.padding(start = 56.dp))
            SettingsRow(
                icon = Icons.Outlined.Forum,
                title = "对话服务",
                subtitle = state.chatSummary,
                onClick = { onIntent(SettingsIntent.OpenSection(SettingsSection.CHAT)) }
            )
        }

        Text(
            state.readiness,
            fontSize = 11.sp,
            lineHeight = 17.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp, start = 4.dp)
        )
    }
}

@Composable
private fun SettingsGroup(content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column { content() }
    }
}

@Composable
private fun GroupLabel(text: String) {
    Text(
        text,
        fontSize = 12.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
    )
}

@Composable
private fun SettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    ListItem(
        onClick = onClick,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        },
        trailingContent = {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        supportingContent = {
            Text(
                subtitle,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2
            )
        },
        content = { Text(title, fontSize = 15.sp) }
    )
}

// ---------------- 子页 ----------------

@Composable
private fun ParserSection(state: SettingsUiState, onIntent: (SettingsIntent) -> Unit) {
    SectionHint("这些是新建任务时的默认值；导入面板里可以临时改，不会回写到这里。")

    OptionMenuField(
        label = "解析后端",
        selected = state.form.parserKind,
        options = ParserKind.entries,
        optionLabel = { it.label },
        optionDescription = { kind ->
            when (kind) {
                ParserKind.AUTO -> "有 Token 走精准（服务端 ≤200MB），否则轻量（≤10MB，无图片）"
                ParserKind.PRECISION -> "MinerU 精准解析，返回 Markdown + 图片，本地不限制文件大小"
                ParserKind.LITE -> "免 Token，仅 Markdown，服务端限 ≤10MB / ≤20 页"
            }
        },
        onSelect = { onIntent(SettingsIntent.ParserKindChanged(it)) }
    )

    OptionMenuField(
        label = "结果下载方式",
        selected = state.form.downloadMode,
        options = DownloadMode.entries,
        optionLabel = { it.label },
        optionDescription = { it.description },
        onSelect = { onIntent(SettingsIntent.DownloadModeChanged(it)) }
    )
    Text(
        "两种方式都只影响结果包的传输：解析完成后统一把正文与图片存到「下载/Assey/<标题>/」，" +
            "中间产物会删掉。系统下载在半途被杀后也能继续。",
        fontSize = 11.sp,
        lineHeight = 16.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )

    HorizontalDivider(Modifier.padding(vertical = 4.dp))

    OptionMenuField(
        label = "默认模型",
        selected = state.form.defaultModel,
        options = MineruModel.entries,
        optionLabel = { it.label },
        optionDescription = { model ->
            when (model) {
                MineruModel.VLM -> "多模态大模型，公式与版式还原更好（官方默认）"
                MineruModel.PIPELINE -> "传统管线，兼容性最好，输出结构最稳定"
                MineruModel.HTML -> "面向网页 / HTML 类文档"
            }
        },
        onSelect = { onIntent(SettingsIntent.DefaultModelChanged(it)) },
        supporting = "只影响新建任务，已有任务保持不变"
    )

    OutlinedTextField(
        value = state.form.language,
        onValueChange = { onIntent(SettingsIntent.LanguageChanged(it)) },
        label = { Text("默认语言") },
        placeholder = { Text("ch / en") },
        singleLine = true,
        supportingText = { Text("留空按 ch 处理") },
        modifier = Modifier.fillMaxWidth()
    )

    SwitchLine(
        title = "OCR",
        description = "扫描件才需要开启",
        checked = state.form.isOcr,
        onCheckedChange = { onIntent(SettingsIntent.OcrChanged(it)) }
    )
    SwitchLine(
        title = "公式识别",
        description = "保留 LaTeX 公式",
        checked = state.form.enableFormula,
        onCheckedChange = { onIntent(SettingsIntent.FormulaChanged(it)) }
    )
    SwitchLine(
        title = "表格识别",
        description = "保留 Markdown 表格",
        checked = state.form.enableTable,
        onCheckedChange = { onIntent(SettingsIntent.TableChanged(it)) }
    )

    HorizontalDivider(Modifier.padding(vertical = 4.dp))

    SwitchLine(
        title = "解析完成后自动翻译",
        description = "关闭后仍可在结果页手动翻译",
        checked = state.form.autoTranslate,
        onCheckedChange = { onIntent(SettingsIntent.AutoTranslateChanged(it)) }
    )
}

@Composable
private fun TokenSection(state: SettingsUiState, onIntent: (SettingsIntent) -> Unit) {
    SectionHint("精准解析需要 Token；不填也能用，只是会走免 Token 的轻量解析（无图片）。")
    TokenField(
        value = state.form.mineruToken,
        visible = state.secrets.mineruToken,
        hint = state.tokenHint,
        testing = state.probe.isRunningFor(ProbeTarget.TOKEN),
        enabled = !state.saving,
        canTest = state.canTestToken,
        onValueChange = { onIntent(SettingsIntent.TokenChanged(it)) },
        onToggleVisibility = { onIntent(SettingsIntent.ToggleSecret(SecretField.MINERU_TOKEN)) },
        onTest = { onIntent(SettingsIntent.TestToken) }
    )
    Text(
        "Token 在 mineru.net/apiManage 创建；输入框右侧的按钮可以先测一下再保存。",
        fontSize = 11.sp,
        lineHeight = 16.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun TranslatorSection(state: SettingsUiState, onIntent: (SettingsIntent) -> Unit) {
    val testing = state.probe.isRunningFor(ProbeTarget.TRANSLATOR)
    SectionHint("选服务商自动填端点；也可以指向任意 OpenAI 兼容端点。")

    OptionMenuField(
        label = "服务商",
        selected = state.translatorProvider,
        options = ModelProvider.translatorChoices,
        optionLabel = { it.label },
        optionDescription = { it.note },
        onSelect = { onIntent(SettingsIntent.TranslatorProviderChanged(it)) },
        enabled = !state.saving,
        supporting = "换服务商会把端点与模型一起换成推荐值，下面仍可手改"
    )
    OutlinedTextField(
        value = state.form.translatorBaseUrl,
        onValueChange = { onIntent(SettingsIntent.TranslatorBaseUrlChanged(it)) },
        label = { Text("Base URL") },
        placeholder = { Text("https://api.deepseek.com/v1") },
        singleLine = true,
        enabled = !state.saving,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        supportingText = { Text("要填到 /v1：实际请求是「这个地址 + /chat/completions」") },
        modifier = Modifier.fillMaxWidth()
    )
    ModelMenuField(
        label = "模型",
        value = state.form.translatorModel,
        options = state.translatorModels,
        placeholder = "deepseek-chat",
        enabled = !state.saving,
        supporting = if (state.translatorModels.isEmpty()) {
            "手填模型名；先选一个服务商就有候选可选"
        } else {
            "可从候选里选，也可以直接改；模型名写错会报错"
        },
        onValueChange = { onIntent(SettingsIntent.TranslatorModelChanged(it)) }
    )
    SecretField(
        value = state.form.translatorApiKey,
        visible = state.secrets.translatorKey,
        label = "API Key（可留空）",
        placeholder = "sk-…",
        supporting = "端点不需要鉴权时留空（本地 vLLM / Ollama）",
        enabled = !state.saving,
        onValueChange = { onIntent(SettingsIntent.TranslatorApiKeyChanged(it)) },
        onToggleVisibility = { onIntent(SettingsIntent.ToggleSecret(SecretField.TRANSLATOR_KEY)) }
    )
    OutlinedButton(
        onClick = { onIntent(SettingsIntent.TestTranslator) },
        enabled = state.canTestTranslator
    ) {
        if (testing) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
        }
        Text("测试翻译服务")
    }
}

@Composable
private fun ChatSection(state: SettingsUiState, onIntent: (SettingsIntent) -> Unit) {
    val testing = state.probe.isRunningFor(ProbeTarget.CHAT)
    SectionHint("OpenAI 兼容或 Anthropic Messages；Key 留空则复用翻译 Key。")

    OptionMenuField(
        label = "服务商",
        selected = state.chatProvider,
        options = ModelProvider.chatChoices,
        optionLabel = { it.label },
        optionDescription = { it.note },
        onSelect = { onIntent(SettingsIntent.ChatProviderChanged(it)) },
        enabled = !state.saving,
        supporting = when {
            !state.chatFollowsTranslator -> "换服务商会把端点、模型与协议一起换成推荐值"
            state.translatorProvider == ModelProvider.CUSTOM ->
                "Base URL 留空则跟随翻译服务（翻译还没配）；选服务商可以在这里单独配一套"

            else -> "Base URL 留空，当前跟翻译服务一致（${state.translatorProvider.label}）"
        }
    )
    OutlinedTextField(
        value = state.form.chatBaseUrl,
        onValueChange = { onIntent(SettingsIntent.ChatBaseUrlChanged(it)) },
        label = { Text("Base URL") },
        placeholder = { Text("留空则跟随翻译服务") },
        singleLine = true,
        enabled = !state.saving,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        supportingText = {
            Text(
                when (state.form.chatProtocol) {
                    ChatProtocol.CHAT_COMPLETIONS -> "会拼上 /chat/completions；填到 /v1 为止即可"
                    ChatProtocol.RESPONSES -> "会拼上 /responses；同样填到 /v1 为止"
                    ChatProtocol.ANTHROPIC -> "会拼上 /v1/messages（填到 /v1 或根地址都行）"
                    ChatProtocol.AUTO -> "按地址猜协议：含 anthropic / claude 走 Messages，其余走 Chat Completions"
                }
            )
        },
        modifier = Modifier.fillMaxWidth()
    )
    OptionMenuField(
        label = "协议",
        selected = state.form.chatProtocol,
        options = ChatProtocol.entries,
        optionLabel = { it.label },
        optionDescription = { protocol ->
            when (protocol) {
                ChatProtocol.AUTO -> "按地址猜：含 anthropic / claude 走 Messages，其余走 Chat Completions"
                ChatProtocol.CHAT_COMPLETIONS -> "POST /chat/completions，兼容面最广"
                ChatProtocol.RESPONSES -> "POST /responses，OpenAI 新版接口"
                ChatProtocol.ANTHROPIC -> "POST /v1/messages，x-api-key 鉴权"
            }
        },
        onSelect = { onIntent(SettingsIntent.ChatProtocolChanged(it)) },
        enabled = !state.saving
    )
    ModelMenuField(
        label = "模型",
        value = state.form.chatModel,
        options = state.chatModels,
        placeholder = "claude-sonnet-4-5",
        enabled = !state.saving,
        supporting = if (state.fetchedChatModels.isEmpty()) {
            "由端点决定，可以和翻译服务的模型不同；也可以直接从端点读"
        } else {
            "已从端点读到 ${state.fetchedChatModels.size} 个模型，点右侧箭头选择"
        },
        onValueChange = { onIntent(SettingsIntent.ChatModelChanged(it)) }
    )
    OutlinedButton(
        onClick = { onIntent(SettingsIntent.FetchChatModels) },
        enabled = state.canFetchChatModels
    ) {
        if (state.fetchingChatModels) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
        }
        Text("读取模型列表")
    }
    SecretField(
        value = state.form.chatApiKey,
        visible = state.secrets.chatKey,
        label = "API Key（可留空）",
        placeholder = "留空则复用翻译 Key",
        supporting = "留空时使用翻译服务的 Key",
        enabled = !state.saving,
        onValueChange = { onIntent(SettingsIntent.ChatApiKeyChanged(it)) },
        onToggleVisibility = { onIntent(SettingsIntent.ToggleSecret(SecretField.CHAT_KEY)) }
    )
    OutlinedTextField(
        value = state.form.chatSystemPrompt,
        onValueChange = { onIntent(SettingsIntent.ChatPromptChanged(it)) },
        label = { Text("System Prompt") },
        placeholder = { Text("留空则不发 system 消息") },
        minLines = 3,
        maxLines = 6,
        enabled = !state.saving,
        supportingText = { Text("每次请求都会带上；改完下一条消息就生效") },
        modifier = Modifier.fillMaxWidth()
    )
    OutlinedButton(
        onClick = { onIntent(SettingsIntent.TestChat) },
        enabled = state.canTestChat
    ) {
        if (testing) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
        }
        Text("测试对话服务")
    }
}

@Composable
private fun SectionHint(text: String) {
    Text(
        text,
        fontSize = 12.sp,
        lineHeight = 18.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

// ---------------- 通用块 ----------------

@Composable
private fun ProbeCard(probe: SettingsProbe, onDismiss: () -> Unit) {
    when (probe) {
        SettingsProbe.Idle -> Unit

        is SettingsProbe.Running -> Card(Modifier.fillMaxWidth()) {
            Row(
                Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text("正在测试${probe.target.label}…", fontSize = 12.sp)
            }
        }

        is SettingsProbe.Success -> ResultCard(
            title = "${probe.target.label}检查通过",
            message = probe.message,
            container = MaterialTheme.colorScheme.primaryContainer,
            content = MaterialTheme.colorScheme.onPrimaryContainer,
            onDismiss = onDismiss
        )

        is SettingsProbe.Failure -> ResultCard(
            title = "${probe.target.label}检查未通过",
            message = probe.message,
            container = MaterialTheme.colorScheme.errorContainer,
            content = MaterialTheme.colorScheme.onErrorContainer,
            onDismiss = onDismiss
        )
    }
}

@Composable
private fun ResultCard(
    title: String,
    message: String,
    container: Color,
    content: Color,
    onDismiss: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = container),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(title, fontSize = 13.sp, color = content)
            Spacer(Modifier.height(4.dp))
            Text(message, fontSize = 12.sp, lineHeight = 18.sp, color = content)
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    }
}

@Composable
private fun SaveBar(state: SettingsUiState, onIntent: (SettingsIntent) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Button(
            onClick = { onIntent(SettingsIntent.Save) },
            enabled = state.canSave,
            modifier = Modifier
                .weight(1f)
                .height(48.dp)
        ) {
            if (state.saving) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("保存中…")
            } else {
                Text(if (state.isDirty) "保存设置" else "已保存")
            }
        }
        if (state.isDirty) {
            Spacer(Modifier.width(8.dp))
            TextButton(
                onClick = { onIntent(SettingsIntent.Revert) },
                enabled = !state.saving
            ) { Text("放弃修改") }
        }
    }
}

@Composable
private fun SwitchLine(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp)
            Text(
                description,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

// 加密输入框的新写法（OutlinedSecureTextField + TextFieldState）要求状态由
// rememberTextFieldState 持有，与「状态全部在 ViewModel」冲突；这里用值驱动 +
// VisualTransformation，虽然被标记为弃用，但让 UiState 保持唯一真相更划算。
@Suppress("DEPRECATION")
@Composable
private fun SecretField(
    value: String,
    visible: Boolean,
    label: String,
    supporting: String,
    enabled: Boolean,
    onValueChange: (String) -> Unit,
    onToggleVisibility: () -> Unit,
    placeholder: String? = null
) {
    val placeholderContent: (@Composable () -> Unit)? =
        if (placeholder.isNullOrBlank()) null else { { Text(placeholder) } }

    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = placeholderContent,
        singleLine = true,
        enabled = enabled,
        visualTransformation = if (visible) VisualTransformation.None
        else PasswordVisualTransformation(),
        trailingIcon = { SecretToggle(visible, onToggleVisibility) },
        supportingText = { Text(supporting) },
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun SecretToggle(visible: Boolean, onToggle: () -> Unit) {
    IconButton(onClick = onToggle) {
        Icon(
            if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
            contentDescription = if (visible) "隐藏" else "显示"
        )
    }
}

/** 只有「正在测的就是这一项」才转圈；测另一项时按钮只是置灰。 */
private fun SettingsProbe.isRunningFor(target: ProbeTarget): Boolean =
    this is SettingsProbe.Running && this.target == target
