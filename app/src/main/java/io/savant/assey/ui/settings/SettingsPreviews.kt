package io.savant.assey.ui.settings

import android.content.res.Configuration
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import io.savant.assey.domain.ChatProtocol
import io.savant.assey.domain.DownloadMode
import io.savant.assey.domain.MineruModel
import io.savant.assey.domain.ParserKind
import io.savant.assey.domain.Settings
import io.savant.assey.ui.theme.AsseyTheme

/**
 * 设置页的预览集合。
 *
 * 单独放一个文件，而不是往 `SettingsScreen.kt` 里叠 `@Preview`：
 * 预览要覆盖的是「状态」，而状态构造（尤其是填满一遍所有字段）比界面代码还长，
 * 混在一起会淹没真正要读的渲染逻辑。
 *
 * 约定：
 *  - 每个预览只表达一种状态，名字写清楚它证明什么；
 *  - 根列表与四个子页各有一份，子页高度给足，避免下半截被裁掉后以为「没渲染」；
 *  - 深色单独一份，颜色在这里最容易出问题（错误色、禁用态在深色下对比度不同）。
 */

/** 一份「配好了」的设置，用来当多数预览的底稿。 */
private val FilledSettings = Settings(
    mineruToken = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJhc2VleSJ9.c2lnbmF0dXJl",
    parserKind = ParserKind.AUTO,
    downloadMode = DownloadMode.EXTERNAL,
    defaultModel = MineruModel.PIPELINE,
    defaultLanguage = "ch",
    isOcr = true,
    autoTranslate = true,
    translatorBaseUrl = "https://api.deepseek.com/v1",
    translatorModel = "deepseek-chat",
    translatorApiKey = "sk-1234567890abcdef",
    chatBaseUrl = "https://api.deepseek.com/v1",
    chatModel = "deepseek-chat",
    chatProtocol = ChatProtocol.CHAT_COMPLETIONS
)

private fun filledState(
    probe: SettingsProbe = SettingsProbe.Idle,
    discardPrompt: Boolean = false,
    section: SettingsSection = SettingsSection.ROOT
) = SettingsUiState(
    form = SettingsForm.from(FilledSettings),
    saved = FilledSettings,
    probe = probe,
    discardPrompt = discardPrompt,
    section = section
)

/**
 * 预览用的假 Activity 环境。
 *
 * `SettingsScreen` 里有 `BackHandler`（有未保存修改时拦系统返回），而它要求
 * `LocalOnBackPressedDispatcherOwner` 存在，否则直接抛异常；Layoutlib 的预览里没有这个东西，
 * 所以这里塞一个不会被触发的空分发器，换预览能正常渲染。
 */
private class PreviewBackHost : OnBackPressedDispatcherOwner, LifecycleOwner {
    private val registry = LifecycleRegistry(this).apply { currentState = Lifecycle.State.RESUMED }
    override val lifecycle: Lifecycle get() = registry
    override val onBackPressedDispatcher = OnBackPressedDispatcher()
}

@Composable
private fun PreviewScreen(state: SettingsUiState) {
    val backHost = remember { PreviewBackHost() }
    CompositionLocalProvider(LocalOnBackPressedDispatcherOwner provides backHost) {
        AsseyTheme {
            SettingsScreen(
                state = state,
                onIntent = {},
                onBack = {},
                snackbarHost = remember { SnackbarHostState() }
            )
        }
    }
}

/** 根列表（空配置）：四行摘要都写着「还没配」，一眼看出缺什么。 */
@Preview(name = "设置 · 列表（空配置）", showBackground = true, widthDp = 400, heightDp = 900)
@Composable
private fun SettingsEmptyPreview() {
    PreviewScreen(SettingsUiState())
}

/** 根列表（配置齐全）：四行摘要都带当前值，保存按钮显示「已保存」并禁用。 */
@Preview(name = "设置 · 列表（已保存）", showBackground = true, widthDp = 400, heightDp = 900)
@Composable
private fun SettingsSavedPreview() {
    PreviewScreen(filledState())
}

/** 解析子页：后端、下载方式、默认模型、语言与三个开关都在一页里。 */
@Preview(name = "设置 · 解析子页", showBackground = true, widthDp = 400, heightDp = 1400)
@Composable
private fun SettingsParserSectionPreview() {
    PreviewScreen(filledState(section = SettingsSection.PARSER))
}

/** 对话走 Anthropic：协议被预设切成 Messages，翻译仍是 OpenAI 兼容（两条链路各配各的）。 */
@Preview(name = "设置 · 对话子页（Anthropic）", showBackground = true, widthDp = 400, heightDp = 1600)
@Composable
private fun SettingsAnthropicChatPreview() {
    val settings = FilledSettings.copy(
        chatBaseUrl = "https://api.anthropic.com",
        chatModel = "claude-sonnet-4-5",
        chatProtocol = ChatProtocol.ANTHROPIC
    )
    PreviewScreen(
        SettingsUiState(
            form = SettingsForm.from(settings),
            saved = settings,
            section = SettingsSection.CHAT
        )
    )
}

/** 检测通过：Token 提示转成主题色，图标同色。 */
@Preview(name = "设置 · Token 检测通过", showBackground = true, widthDp = 400, heightDp = 900)
@Composable
private fun SettingsTokenPassedPreview() {
    PreviewScreen(
        filledState(
            probe = SettingsProbe.Success(ProbeTarget.TOKEN, "Token 有效，可以使用精准解析"),
            section = SettingsSection.TOKEN
        )
    )
}

/** 明显有误：带 Bearer 前缀，本地直接描红，同时页面处于「有未保存的修改」。 */
@Preview(name = "设置 · Token 明显有误", showBackground = true, widthDp = 400, heightDp = 900)
@Composable
private fun SettingsTokenObviousIssuePreview() {
    PreviewScreen(
        SettingsUiState(
            form = SettingsForm.from(FilledSettings)
                .copy(mineruToken = "Bearer eyJhbGciOiJIUzI1NiJ9"),
            saved = FilledSettings,
            section = SettingsSection.TOKEN
        )
    )
}

/** 检测中：右侧按钮换成环形进度，提示为中性文案。 */
@Preview(name = "设置 · Token 检测中", showBackground = true, widthDp = 400, heightDp = 900)
@Composable
private fun SettingsTokenRunningPreview() {
    PreviewScreen(
        filledState(
            probe = SettingsProbe.Running(ProbeTarget.TOKEN),
            section = SettingsSection.TOKEN
        )
    )
}

/** 翻译服务失败：结果卡片在页尾，高度给足，避免误以为没渲染。 */
@Preview(name = "设置 · 翻译子页（失败）", showBackground = true, widthDp = 400, heightDp = 1300)
@Composable
private fun SettingsTranslatorFailedPreview() {
    PreviewScreen(
        filledState(
            probe = SettingsProbe.Failure(
                ProbeTarget.TRANSLATOR,
                "翻译服务不可用：HTTP 401，Key 无效或已过期"
            ),
            section = SettingsSection.TRANSLATOR
        )
    )
}

/** 有未保存修改时按返回：确认框盖在列表上，顶栏同时显示「有未保存的修改」。 */
@Preview(name = "设置 · 放弃修改确认", showBackground = true, widthDp = 400, heightDp = 900)
@Composable
private fun SettingsDiscardPromptPreview() {
    PreviewScreen(
        SettingsUiState(
            form = SettingsForm.from(FilledSettings).copy(language = "en"),
            saved = FilledSettings,
            discardPrompt = true
        )
    )
}

/** 深色下的根列表：检查摘要文字、箭头与禁用按钮的对比度。 */
@Preview(
    name = "设置 · 深色",
    showBackground = true,
    widthDp = 400,
    heightDp = 900,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun SettingsDarkPreview() {
    PreviewScreen(
        filledState(
            probe = SettingsProbe.Failure(ProbeTarget.TOKEN, "Token 无效或已过期（HTTP 401）")
        )
    )
}
