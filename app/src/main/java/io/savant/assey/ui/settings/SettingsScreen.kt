package io.savant.assey.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.annotation.DrawableRes
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import io.savant.assey.domain.AppLanguage
import io.savant.assey.domain.AppPalette
import io.savant.assey.domain.ChatProtocol
import io.savant.assey.domain.DownloadMode
import io.savant.assey.domain.MineruModel
import io.savant.assey.domain.ModelProvider
import io.savant.assey.domain.ParserKind
import io.savant.assey.domain.ProfileKind
import io.savant.assey.domain.ProviderProfile
import io.savant.assey.domain.ThemeMode
import io.savant.assey.R
import io.savant.assey.ui.components.AsseySnackbarHost
import io.savant.assey.ui.components.MenuFieldRow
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
                        Text(stringResource(state.section.titleRes))
                        if (state.isDirty) {
                            Text(
                                stringResource(R.string.settings_dirty),
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }
                },
                navigationIcon = {
                    // 根列表本身是一级页，回首页交给底栏；只有进到子节或改过参数时才需要返回箭头
                    if (!state.atRoot || state.isDirty) {
                        IconButton(onClick = onBack) {
                            Icon(
                                painterResource(R.drawable.ic_arrow_back),
                                contentDescription = stringResource(R.string.cd_back))
                        }
                    }
                }
            )
        },
        snackbarHost = { AsseySnackbarHost(snackbarHost) }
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

            // 外观三档（配色/主题/语言）选完即时生效、不走保存；
            // 保存栏只服务子页里的草稿，改完退回列表时先把改动存掉再出来
            if (state.isDirty && !state.atRoot) {
                SaveBar(state, onIntent)
            }

            Text(
                stringResource(R.string.settings_keystore_note),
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
            title = { Text(stringResource(R.string.settings_discard_title)) },
            text = { Text(stringResource(R.string.settings_discard_message)) },
            confirmButton = {
                TextButton(onClick = { onIntent(SettingsIntent.DiscardAndBack) }) {
                    Text(stringResource(R.string.action_discard), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { onIntent(SettingsIntent.DismissDiscard) }) { Text(stringResource(R.string.action_keep_editing)) }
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
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        GroupLabel(stringResource(R.string.group_parse))
        SettingsGroup {
            SettingsRow(
                iconRes = R.drawable.ic_tune,
                title = stringResource(R.string.row_parser_title),
                subtitle = parserSummary(state),
                onClick = { onIntent(SettingsIntent.OpenSection(SettingsSection.PARSER)) }
            )
            HorizontalDivider(Modifier.padding(start = 68.dp, end = 16.dp))
            SettingsRow(
                iconRes = R.drawable.ic_key,
                title = stringResource(R.string.row_token_title),
                subtitle = tokenSummary(state),
                onClick = { onIntent(SettingsIntent.OpenSection(SettingsSection.TOKEN)) }
            )
        }

        GroupLabel(stringResource(R.string.group_model_service))
        SettingsGroup {
            SettingsRow(
                iconRes = R.drawable.ic_translate,
                title = stringResource(R.string.row_translator_title),
                subtitle = translatorSummary(state),
                onClick = { onIntent(SettingsIntent.OpenSection(SettingsSection.TRANSLATOR)) }
            )
            HorizontalDivider(Modifier.padding(start = 68.dp, end = 16.dp))
            SettingsRow(
                iconRes = R.drawable.ic_forum,
                title = stringResource(R.string.row_chat_title),
                subtitle = chatSummary(state),
                onClick = { onIntent(SettingsIntent.OpenSection(SettingsSection.CHAT)) }
            )
        }

        GroupLabel(stringResource(R.string.group_appearance))
        SettingsGroup {
            Column(Modifier.padding(vertical = 4.dp)) {
                OptionMenuField(
                    label = stringResource(R.string.field_palette),
                    selected = state.form.palette,
                    options = AppPalette.entries,
                    optionLabel = { stringResource(it.labelRes) },
                    optionDescription = {
                        when (it) {
                            AppPalette.VIOLET -> stringResource(R.string.desc_palette_violet)
                            AppPalette.GREEN -> stringResource(R.string.desc_palette_green)
                            AppPalette.BLUE -> stringResource(R.string.desc_palette_blue)
                        }
                    },
                    onSelect = { onIntent(SettingsIntent.PaletteChanged(it)) },
                    flat = true
                )
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                OptionMenuField(
                    label = stringResource(R.string.field_theme),
                    selected = state.form.themeMode,
                    options = ThemeMode.entries,
                    optionLabel = { stringResource(it.labelRes) },
                    optionDescription = {
                        when (it) {
                            ThemeMode.SYSTEM -> stringResource(R.string.desc_theme_system)
                            ThemeMode.LIGHT -> stringResource(R.string.desc_theme_light)
                            ThemeMode.DARK -> stringResource(R.string.desc_theme_dark)
                        }
                    },
                    onSelect = { onIntent(SettingsIntent.ThemeModeChanged(it)) },
                    flat = true
                )
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                OptionMenuField(
                    label = stringResource(R.string.field_ui_language),
                    selected = state.form.appLanguage,
                    options = AppLanguage.entries,
                    optionLabel = { stringResource(it.labelRes) },
                    optionDescription = {
                        when (it) {
                            AppLanguage.SYSTEM -> stringResource(R.string.desc_language_system)
                            AppLanguage.CHINESE -> stringResource(R.string.desc_language_chinese)
                            AppLanguage.ENGLISH -> stringResource(R.string.desc_language_english)
                        }
                    },
                    onSelect = { onIntent(SettingsIntent.AppLanguageChanged(it)) },
                    flat = true
                )
            }
        }

        Text(
            readinessSummary(state),
            fontSize = 11.sp,
            lineHeight = 17.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp, start = 16.dp, end = 8.dp)
        )

        GroupLabel(stringResource(R.string.group_data))
        SettingsGroup {
            SettingsRow(
                iconRes = R.drawable.ic_download,
                title = stringResource(R.string.row_export_config_title),
                subtitle = stringResource(R.string.row_export_config_subtitle),
                onClick = { onIntent(SettingsIntent.ExportConfig) }
            )
        }
    }
}

/** 设置卡片：统一的圆角、底色，内容直接当 ColumnScope 写。 */
@Composable
private fun SettingsGroup(content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        content = content
    )
}

@Composable
private fun GroupLabel(text: String) {
    Text(
        text,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, top = 6.dp)
    )
}

@Composable
private fun SettingsRow(
    @DrawableRes iconRes: Int,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    ListItem(
        onClick = onClick,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = {
            // 图标垫一个色调圆底，行与行之间靠这枚「色点」区分，不再是一排灰图标
            Box(
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painterResource(iconRes),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
        },
        trailingContent = {
            Icon(
                painterResource(R.drawable.ic_arrow_right_s),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        supportingContent = {
            Text(
                subtitle,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2
            )
        },
        content = { Text(title, style = MaterialTheme.typography.titleMedium) }
    )
}

// ---------------- 子页 ----------------

@Composable
private fun ParserSection(state: SettingsUiState, onIntent: (SettingsIntent) -> Unit) {
    SectionHint(stringResource(R.string.parser_hint))

    SettingsGroup {
        Column(Modifier.padding(vertical = 4.dp)) {
            OptionMenuField(
                label = stringResource(R.string.field_parser_backend),
                selected = state.form.parserKind,
                options = ParserKind.entries,
                optionLabel = { stringResource(it.labelRes) },
                optionDescription = {
                    when (it) {
                        ParserKind.AUTO -> stringResource(R.string.desc_parser_auto)
                        ParserKind.PRECISION -> stringResource(R.string.desc_parser_precision)
                        ParserKind.LITE -> stringResource(R.string.desc_parser_lite)
                    }
                },
                onSelect = { onIntent(SettingsIntent.ParserKindChanged(it)) },
                flat = true
            )
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            OptionMenuField(
                label = stringResource(R.string.field_download_mode),
                selected = state.form.downloadMode,
                options = DownloadMode.entries,
                optionLabel = { stringResource(it.labelRes) },
                optionDescription = { stringResource(it.descRes) },
                onSelect = { onIntent(SettingsIntent.DownloadModeChanged(it)) },
                flat = true
            )
            Text(
                stringResource(R.string.download_mode_note),
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 10.dp)
            )
        }
    }

    val modelDescriptions = mapOf(
        MineruModel.VLM to stringResource(R.string.options_model_vlm),
        MineruModel.PIPELINE to stringResource(R.string.options_model_pipeline),
        MineruModel.HTML to stringResource(R.string.options_model_html)
    )
    SettingsGroup {
        Column(Modifier.padding(vertical = 4.dp)) {
            OptionMenuField(
                label = stringResource(R.string.field_default_model),
                selected = state.form.defaultModel,
                options = MineruModel.entries,
                optionLabel = { it.label },
                optionDescription = { modelDescriptions[it].orEmpty() },
                onSelect = { onIntent(SettingsIntent.DefaultModelChanged(it)) },
                supporting = stringResource(R.string.default_model_support),
                flat = true
            )
            OutlinedTextField(
                value = state.form.language,
                onValueChange = { onIntent(SettingsIntent.LanguageChanged(it)) },
                label = { Text(stringResource(R.string.field_language)) },
                placeholder = { Text("ch / en") },
                singleLine = true,
                supportingText = { Text(stringResource(R.string.language_support)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }

    SettingsGroup {
        Column(Modifier.padding(vertical = 8.dp)) {
            SwitchLine(
                title = "OCR",
                description = stringResource(R.string.settings_ocr_desc),
                checked = state.form.isOcr,
                onCheckedChange = { onIntent(SettingsIntent.OcrChanged(it)) },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
            SwitchLine(
                title = stringResource(R.string.options_formula),
                description = stringResource(R.string.options_formula_desc),
                checked = state.form.enableFormula,
                onCheckedChange = { onIntent(SettingsIntent.FormulaChanged(it)) },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
            SwitchLine(
                title = stringResource(R.string.options_table),
                description = stringResource(R.string.options_table_desc),
                checked = state.form.enableTable,
                onCheckedChange = { onIntent(SettingsIntent.TableChanged(it)) },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
            HorizontalDivider(
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                thickness = 0.5.dp
            )
            SwitchLine(
                title = stringResource(R.string.auto_translate),
                description = stringResource(R.string.auto_translate_desc),
                checked = state.form.autoTranslate,
                onCheckedChange = { onIntent(SettingsIntent.AutoTranslateChanged(it)) },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun TokenSection(state: SettingsUiState, onIntent: (SettingsIntent) -> Unit) {
    SectionHint(stringResource(R.string.token_section_hint))
    SettingsGroup {
        Column(
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            TokenField(
                value = state.form.mineruToken,
                visible = state.secrets.mineruToken,
                hint = tokenHint(state),
                testing = state.probe.isRunningFor(ProbeTarget.TOKEN),
                enabled = !state.saving,
                canTest = state.canTestToken,
                onValueChange = { onIntent(SettingsIntent.TokenChanged(it)) },
                onToggleVisibility = { onIntent(SettingsIntent.ToggleSecret(SecretField.MINERU_TOKEN)) },
                onTest = { onIntent(SettingsIntent.TestToken) }
            )
            Text(
                stringResource(R.string.token_create_note),
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun TranslatorSection(state: SettingsUiState, onIntent: (SettingsIntent) -> Unit) {
    val testing = state.probe.isRunningFor(ProbeTarget.TRANSLATOR)
    SectionHint(stringResource(R.string.translator_hint))

    ProfileCard(
        profiles = state.translatorProfiles,
        appliedName = state.translatorProfileName,
        defaultName = stringResource(state.translatorProvider.labelRes),
        onApply = { onIntent(SettingsIntent.ApplyProfile(ProfileKind.TRANSLATOR, it)) },
        onSave = { onIntent(SettingsIntent.SaveProfile(ProfileKind.TRANSLATOR, it)) },
        onDelete = {
            state.translatorProfileId?.let { id ->
                onIntent(SettingsIntent.DeleteProfile(ProfileKind.TRANSLATOR, id))
            }
        }
    )

    SettingsGroup {
        Column(
            Modifier.padding(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OptionMenuField(
                label = stringResource(R.string.field_provider),
                selected = state.translatorProvider,
                options = ModelProvider.translatorChoices,
                optionLabel = { stringResource(it.labelRes) },
                optionDescription = { stringResource(it.noteRes) },
                onSelect = { onIntent(SettingsIntent.TranslatorProviderChanged(it)) },
                enabled = !state.saving,
                supporting = stringResource(R.string.provider_switch_note),
                flat = true
            )
            OutlinedTextField(
                value = state.form.translatorBaseUrl,
                onValueChange = { onIntent(SettingsIntent.TranslatorBaseUrlChanged(it)) },
                label = { Text("Base URL") },
                placeholder = { Text("https://api.deepseek.com/v1") },
                singleLine = true,
                enabled = !state.saving,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                supportingText = { Text(stringResource(R.string.base_url_support)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            )
            ModelMenuField(
                label = stringResource(R.string.field_model),
                value = state.form.translatorModel,
                options = state.translatorModels,
                placeholder = "deepseek-chat",
                enabled = !state.saving,
                supporting = if (state.translatorModels.isEmpty()) {
                    stringResource(R.string.model_support_manual)
                } else {
                    stringResource(R.string.model_support_list)
                },
                onValueChange = { onIntent(SettingsIntent.TranslatorModelChanged(it)) },
                flat = true
            )
            SecretField(
                value = state.form.translatorApiKey,
                visible = state.secrets.translatorKey,
                label = stringResource(R.string.field_api_key),
                placeholder = "sk-…",
                supporting = stringResource(R.string.api_key_support_optional),
                enabled = !state.saving,
                onValueChange = { onIntent(SettingsIntent.TranslatorApiKeyChanged(it)) },
                onToggleVisibility = { onIntent(SettingsIntent.ToggleSecret(SecretField.TRANSLATOR_KEY)) },
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            OutlinedButton(
                onClick = { onIntent(SettingsIntent.TestTranslator) },
                enabled = state.canTestTranslator,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 12.dp)
            ) {
                if (testing) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(stringResource(R.string.action_test_translator))
            }
        }
    }
}

@Composable
private fun ChatSection(state: SettingsUiState, onIntent: (SettingsIntent) -> Unit) {
    val testing = state.probe.isRunningFor(ProbeTarget.CHAT)
    SectionHint(stringResource(R.string.chat_section_hint))

    ProfileCard(
        profiles = state.chatProfiles,
        appliedName = state.chatProfileName,
        defaultName = stringResource(state.chatProvider.labelRes),
        onApply = { onIntent(SettingsIntent.ApplyProfile(ProfileKind.CHAT, it)) },
        onSave = { onIntent(SettingsIntent.SaveProfile(ProfileKind.CHAT, it)) },
        onDelete = {
            state.chatProfileId?.let { id ->
                onIntent(SettingsIntent.DeleteProfile(ProfileKind.CHAT, id))
            }
        }
    )

    SettingsGroup {
        Column(
            Modifier.padding(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OptionMenuField(
                label = stringResource(R.string.field_provider),
                selected = state.chatProvider,
                options = ModelProvider.chatChoices,
                optionLabel = { stringResource(it.labelRes) },
                optionDescription = { stringResource(it.noteRes) },
                onSelect = { onIntent(SettingsIntent.ChatProviderChanged(it)) },
                enabled = !state.saving,
                supporting = when {
                    !state.chatFollowsTranslator -> stringResource(R.string.chat_provider_note_switch)
                    state.translatorProvider == ModelProvider.CUSTOM ->
                        stringResource(R.string.chat_provider_note_custom)

                    else -> stringResource(
                        R.string.chat_provider_note_follow,
                        stringResource(state.translatorProvider.labelRes)
                    )
                },
                flat = true
            )
            OutlinedTextField(
                value = state.form.chatBaseUrl,
                onValueChange = { onIntent(SettingsIntent.ChatBaseUrlChanged(it)) },
                label = { Text("Base URL") },
                placeholder = { Text(stringResource(R.string.chat_base_url_placeholder)) },
                singleLine = true,
                enabled = !state.saving,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                supportingText = {
                    Text(
                        when (state.form.chatProtocol) {
                            ChatProtocol.CHAT_COMPLETIONS -> stringResource(R.string.chat_url_support_chat)
                            ChatProtocol.RESPONSES -> stringResource(R.string.chat_url_support_responses)
                            ChatProtocol.ANTHROPIC -> stringResource(R.string.chat_url_support_anthropic)
                            ChatProtocol.AUTO -> stringResource(R.string.chat_url_support_auto)
                        }
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            )
            OptionMenuField(
                label = stringResource(R.string.field_protocol),
                selected = state.form.chatProtocol,
                options = ChatProtocol.entries,
                optionLabel = { stringResource(it.labelRes) },
                optionDescription = {
                    when (it) {
                        ChatProtocol.AUTO -> stringResource(R.string.desc_protocol_auto)
                        ChatProtocol.CHAT_COMPLETIONS ->
                            stringResource(R.string.desc_protocol_chat_completions)

                        ChatProtocol.RESPONSES -> stringResource(R.string.desc_protocol_responses)
                        ChatProtocol.ANTHROPIC -> stringResource(R.string.desc_protocol_anthropic)
                    }
                },
                onSelect = { onIntent(SettingsIntent.ChatProtocolChanged(it)) },
                enabled = !state.saving,
                flat = true
            )
            ModelMenuField(
                label = stringResource(R.string.field_model),
                value = state.form.chatModel,
                options = state.chatModels,
                placeholder = "claude-sonnet-4-5",
                enabled = !state.saving,
                supporting = if (state.fetchedChatModels.isEmpty()) {
                    stringResource(R.string.chat_model_support_no_fetch)
                } else {
                    stringResource(R.string.chat_model_support_fetched, state.fetchedChatModels.size)
                },
                onValueChange = { onIntent(SettingsIntent.ChatModelChanged(it)) },
                flat = true
            )
            OutlinedButton(
                onClick = { onIntent(SettingsIntent.FetchChatModels) },
                enabled = state.canFetchChatModels,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 12.dp)
            ) {
                if (state.fetchingChatModels) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(stringResource(R.string.action_fetch_models))
            }
        }
    }

    SettingsGroup {
        Column(
            Modifier.padding(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SecretField(
                value = state.form.chatApiKey,
                visible = state.secrets.chatKey,
                label = stringResource(R.string.field_api_key),
                placeholder = stringResource(R.string.chat_key_placeholder),
                supporting = stringResource(R.string.chat_key_support),
                enabled = !state.saving,
                onValueChange = { onIntent(SettingsIntent.ChatApiKeyChanged(it)) },
                onToggleVisibility = { onIntent(SettingsIntent.ToggleSecret(SecretField.CHAT_KEY)) },
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            OutlinedTextField(
                value = state.form.chatSystemPrompt,
                onValueChange = { onIntent(SettingsIntent.ChatPromptChanged(it)) },
                label = { Text("System Prompt") },
                placeholder = { Text(stringResource(R.string.system_prompt_placeholder)) },
                minLines = 3,
                maxLines = 6,
                enabled = !state.saving,
                supportingText = { Text(stringResource(R.string.system_prompt_support)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            )
            OutlinedButton(
                onClick = { onIntent(SettingsIntent.TestChat) },
                enabled = state.canTestChat,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 12.dp)
            ) {
                if (testing) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(stringResource(R.string.action_test_chat))
            }
        }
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

/**
 * 配置方案卡：把当前端点配置存成命名方案，或从清单里一键应用一套。
 *
 * 应用方案是「往草稿里填值」而不是直接落盘——和其他字段一样走「保存设置」确认，
 * 应用错了可以放弃修改；删除弹确认框，正在使用的端点不受影响。
 * 对话框与菜单开合都是瞬时视图状态，留在组合函数里。
 */
@Composable
private fun ProfileCard(
    profiles: List<ProviderProfile>,
    appliedName: String?,
    defaultName: String,
    onApply: (String) -> Unit,
    onSave: (String) -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    var nameDraft by remember { mutableStateOf("") }
    var confirmingDelete by remember { mutableStateOf(false) }

    SettingsGroup {
        Column(Modifier.padding(vertical = 4.dp)) {
            if (profiles.isEmpty()) {
                Text(
                    stringResource(R.string.profiles_none),
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                )
            } else {
                ExposedDropdownMenuBox(
                    expanded = menuOpen,
                    onExpandedChange = { menuOpen = it },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    MenuFieldRow(
                        label = stringResource(R.string.field_profile),
                        value = appliedName.orEmpty(),
                        expanded = menuOpen,
                        placeholder = stringResource(R.string.profiles_pick_placeholder),
                        flat = true,
                        modifier = Modifier.menuAnchor(
                            ExposedDropdownMenuAnchorType.PrimaryNotEditable,
                            true
                        )
                    )
                    ExposedDropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false }
                    ) {
                        profiles.forEach { profile ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(profile.name, fontSize = 14.sp)
                                        Text(
                                            profile.model.ifBlank { profile.baseUrl },
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                },
                                onClick = {
                                    menuOpen = false
                                    onApply(profile.id)
                                }
                            )
                        }
                    }
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                TextButton(onClick = {
                    nameDraft = defaultName
                    naming = true
                }) { Text(stringResource(R.string.profiles_save)) }
                Spacer(Modifier.width(8.dp))
                TextButton(
                    onClick = { confirmingDelete = true },
                    enabled = appliedName != null
                ) { Text(stringResource(R.string.profiles_delete)) }
            }
        }
    }

    if (naming) {
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text(stringResource(R.string.profiles_name_title)) },
            text = {
                OutlinedTextField(
                    value = nameDraft,
                    onValueChange = { nameDraft = it },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onSave(nameDraft.trim())
                        naming = false
                    },
                    enabled = nameDraft.isNotBlank()
                ) { Text(stringResource(R.string.action_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { naming = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (confirmingDelete && appliedName != null) {
        AlertDialog(
            onDismissRequest = { confirmingDelete = false },
            title = { Text(stringResource(R.string.profiles_delete_title)) },
            text = { Text(stringResource(R.string.profiles_delete_message, appliedName)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDelete()
                        confirmingDelete = false
                    }
                ) {
                    Text(
                        stringResource(R.string.action_discard),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmingDelete = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

// ---------------- 通用块 ----------------

// ---------------- 根列表摘要与 Token 提示 ----------------
// 文案依赖资源，必须在组合期解析；UiState 只留判断逻辑，字符串统一在这里拼。

@Composable
private fun parserSummary(state: SettingsUiState): String =
    stringResource(state.form.parserKind.labelRes) + " · " +
        state.form.defaultModel.label + " · " +
        stringResource(state.form.downloadMode.labelRes)

@Composable
private fun tokenSummary(state: SettingsUiState): String = when {
    state.form.mineruToken.isBlank() -> stringResource(R.string.root_token_none)
    state.form.mineruToken != state.saved.mineruToken -> stringResource(R.string.root_token_dirty)
    else -> stringResource(R.string.root_token_saved, maskSecret(state.saved.mineruToken))
}

@Composable
private fun translatorSummary(state: SettingsUiState): String =
    if (state.form.translatorReady) {
        stringResource(state.translatorProvider.labelRes) + " · " + state.form.translatorModel
    } else {
        stringResource(R.string.root_translator_incomplete)
    }

@Composable
private fun chatSummary(state: SettingsUiState): String = when {
    state.form.chatModel.isBlank() && state.chatFollowsTranslator ->
        stringResource(R.string.root_chat_follow)

    state.form.chatModel.isBlank() -> stringResource(R.string.root_chat_no_model)
    else -> stringResource(state.chatProvider.labelRes) + " · " + state.form.chatModel
}

/** 根列表底部的一句话结论：现在能不能用精准解析。 */
@Composable
private fun readinessSummary(state: SettingsUiState): String = when {
    state.form.mineruToken.isNotBlank() || state.saved.mineruToken.isNotBlank() ->
        stringResource(R.string.readiness_ok)

    state.form.parserKind == ParserKind.LITE -> stringResource(R.string.readiness_lite)
    else -> stringResource(R.string.readiness_none)
}

/**
 * Token 输入框唯一的一行提示。
 * 优先级：最近一次检测的结论 > 本地能看出的明显错误 > 状态说明。
 */
@Composable
private fun tokenHint(state: SettingsUiState): FieldHint {
    val tokenProbe = state.probe.takeIf { it.target == ProbeTarget.TOKEN }
    return when (tokenProbe) {
        is SettingsProbe.Running ->
            FieldHint(FieldTone.NEUTRAL, stringResource(R.string.token_hint_running))

        is SettingsProbe.Success -> FieldHint(FieldTone.POSITIVE, tokenProbe.message)

        is SettingsProbe.Failure -> FieldHint(FieldTone.NEGATIVE, tokenProbe.message)

        else -> {
            val issue = obviousTokenIssue(state.form.mineruToken)
            if (issue != null) {
                FieldHint(FieldTone.NEGATIVE, tokenIssueText(issue))
            } else {
                FieldHint(
                    FieldTone.NEUTRAL,
                    when {
                        state.form.mineruToken.isBlank() -> stringResource(R.string.token_hint_blank)
                        state.form.mineruToken != state.saved.mineruToken ->
                            stringResource(R.string.token_hint_unsaved)

                        state.saved.mineruToken.isBlank() -> stringResource(R.string.saved_token_none)
                        else ->
                            stringResource(R.string.saved_token_fmt, maskSecret(state.saved.mineruToken))
                    }
                )
            }
        }
    }
}

@Composable
private fun tokenIssueText(issue: TokenIssue): String = when (issue) {
    TokenIssue.BearerPrefix -> stringResource(R.string.token_issue_bearer)
    TokenIssue.LooksLikeUrl -> stringResource(R.string.token_issue_url)
    TokenIssue.NonAscii -> stringResource(R.string.token_issue_nonascii)
    TokenIssue.HasWhitespace -> stringResource(R.string.token_issue_whitespace)
    is TokenIssue.TooShort -> stringResource(R.string.token_issue_short, issue.length)
}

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
                Text(
                    stringResource(R.string.probe_running, stringResource(probe.target.labelRes)),
                    fontSize = 12.sp
                )
            }
        }

        is SettingsProbe.Success -> ResultCard(
            title = stringResource(
                R.string.probe_success_title,
                stringResource(probe.target.labelRes)
            ),
            message = probe.message,
            container = MaterialTheme.colorScheme.primaryContainer,
            content = MaterialTheme.colorScheme.onPrimaryContainer,
            onDismiss = onDismiss
        )

        is SettingsProbe.Failure -> ResultCard(
            title = stringResource(
                R.string.probe_failure_title,
                stringResource(probe.target.labelRes)
            ),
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
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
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
                Text(stringResource(R.string.saving))
            } else {
                Text(if (state.isDirty) stringResource(R.string.action_save_settings) else stringResource(R.string.already_saved))
            }
        }
        if (state.isDirty) {
            Spacer(Modifier.width(8.dp))
            TextButton(
                onClick = { onIntent(SettingsIntent.Revert) },
                enabled = !state.saving
            ) { Text(stringResource(R.string.action_discard)) }
        }
    }
}

@Composable
private fun SwitchLine(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier.fillMaxWidth(),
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
    modifier: Modifier = Modifier,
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
        modifier = modifier.fillMaxWidth()
    )
}

@Composable
private fun SecretToggle(visible: Boolean, onToggle: () -> Unit) {
    IconButton(onClick = onToggle) {
        Icon(
            painterResource(if (visible) R.drawable.ic_eye_off else R.drawable.ic_eye),
            contentDescription = if (visible) stringResource(R.string.cd_hide) else stringResource(R.string.cd_show)
        )
    }
}

/** 只有「正在测的就是这一项」才转圈；测另一项时按钮只是置灰。 */
private fun SettingsProbe.isRunningFor(target: ProbeTarget): Boolean =
    this is SettingsProbe.Running && this.target == target
