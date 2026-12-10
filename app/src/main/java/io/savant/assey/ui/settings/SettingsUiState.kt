package io.savant.assey.ui.settings

import io.savant.assey.domain.AppLanguage
import io.savant.assey.domain.ChatProtocol
import io.savant.assey.domain.DownloadMode
import io.savant.assey.domain.MineruModel
import io.savant.assey.domain.ModelProvider
import io.savant.assey.domain.ParserKind
import io.savant.assey.domain.ProfileKind
import io.savant.assey.domain.ProviderProfile
import io.savant.assey.domain.Settings
import io.savant.assey.domain.ThemeMode

/**
 * 设置页的可编辑草稿。
 *
 * 与 [Settings] 的字段一一对应，唯一的区别是这里保留用户正在敲的原始输入，
 * 落盘时才做清洗（去首尾空白、语言留空回落到 `ch`）。字段同名带来一个便宜的好处：
 * 「有没有改动」可以用一次结构相等直接判断，不必给每个字段单独维护一个 dirty 标记。
 */
data class SettingsForm(
    val mineruToken: String = "",
    val parserKind: ParserKind = ParserKind.AUTO,
    val downloadMode: DownloadMode = DownloadMode.BUILT_IN,
    val defaultModel: MineruModel = MineruModel.DEFAULT,
    val language: String = "ch",
    val isOcr: Boolean = false,
    val enableFormula: Boolean = true,
    val enableTable: Boolean = true,
    val autoTranslate: Boolean = false,
    val translatorBaseUrl: String = "",
    val translatorModel: String = "",
    val translatorApiKey: String = "",
    val chatBaseUrl: String = "",
    val chatModel: String = "",
    val chatProtocol: ChatProtocol = ChatProtocol.AUTO,
    val chatApiKey: String = "",
    val chatSystemPrompt: String = Settings.DEFAULT_CHAT_PROMPT,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val appLanguage: AppLanguage = AppLanguage.SYSTEM
) {
    /** 翻译服务是否填齐：测试翻译服务的前提。 */
    val translatorReady: Boolean
        get() = translatorBaseUrl.isNotBlank() && translatorModel.isNotBlank()

    /** 清洗后交给 [SettingsStore] 的形态。 */
    fun toSettings(): Settings = Settings(
        mineruToken = mineruToken.trim(),
        parserKind = parserKind,
        downloadMode = downloadMode,
        defaultModel = defaultModel,
        defaultLanguage = language.trim().ifBlank { DEFAULT_LANGUAGE },
        isOcr = isOcr,
        enableFormula = enableFormula,
        enableTable = enableTable,
        autoTranslate = autoTranslate,
        translatorBaseUrl = translatorBaseUrl.trim(),
        translatorModel = translatorModel.trim(),
        translatorApiKey = translatorApiKey.trim(),
        chatBaseUrl = chatBaseUrl.trim(),
        chatModel = chatModel.trim(),
        chatProtocol = chatProtocol,
        chatApiKey = chatApiKey.trim(),
        chatSystemPrompt = chatSystemPrompt,
        themeMode = themeMode,
        appLanguage = appLanguage
    )

    companion object {
        private const val DEFAULT_LANGUAGE = "ch"

        fun from(settings: Settings): SettingsForm = SettingsForm(
            mineruToken = settings.mineruToken,
            parserKind = settings.parserKind,
            downloadMode = settings.downloadMode,
            defaultModel = settings.defaultModel,
            language = settings.defaultLanguage,
            isOcr = settings.isOcr,
            enableFormula = settings.enableFormula,
            enableTable = settings.enableTable,
            autoTranslate = settings.autoTranslate,
            translatorBaseUrl = settings.translatorBaseUrl,
            translatorModel = settings.translatorModel,
            translatorApiKey = settings.translatorApiKey,
            chatBaseUrl = settings.chatBaseUrl,
            chatModel = settings.chatModel,
            chatProtocol = settings.chatProtocol,
            chatApiKey = settings.chatApiKey,
            chatSystemPrompt = settings.chatSystemPrompt,
            themeMode = settings.themeMode,
            appLanguage = settings.appLanguage
        )
    }
}

/**
 * 选中服务商后草稿要变成什么样。
 *
 * 预设是「填写助手」而不是独立配置：换服务商就跟着换端点与推荐模型，
 * 省得出现「选了 OpenAI、地址还停在 DeepSeek」这种配不上的组合。
 * [ModelProvider.CUSTOM] 什么都不动——它表示「我自己填」，此时清空反而是在毁输入。
 */
fun SettingsForm.withTranslatorProvider(provider: ModelProvider): SettingsForm =
    if (provider == ModelProvider.CUSTOM) {
        this
    } else {
        copy(
            translatorBaseUrl = provider.baseUrl,
            translatorModel = provider.models.firstOrNull() ?: translatorModel
        )
    }

/** 对话除了端点与模型，协议也要跟着切：Anthropic 预设留着 OpenAI 协议必然失败。 */
fun SettingsForm.withChatProvider(provider: ModelProvider): SettingsForm =
    if (provider == ModelProvider.CUSTOM) {
        this
    } else {
        copy(
            chatBaseUrl = provider.baseUrl,
            chatModel = provider.models.firstOrNull() ?: chatModel,
            chatProtocol = provider.protocol
        )
    }

/** 三个密钥各自的「明文/密文」开关，只影响显示，不进设置文件。 */
data class SecretVisibility(
    val mineruToken: Boolean = false,
    val translatorKey: Boolean = false,
    val chatKey: Boolean = false
)

enum class SecretField { MINERU_TOKEN, TRANSLATOR_KEY, CHAT_KEY }

/** 正在测的对象；结果卡片靠它说清楚「这条结论是哪一次测试的」。 */
enum class ProbeTarget(val label: String) {
    TOKEN("MinerU Token"),
    TRANSLATOR("翻译服务"),
    CHAT("对话服务")
}

/** 联网自检的状态机：不在测试中、测试中、有结论。 */
sealed interface SettingsProbe {
    /** 这条结论是哪一项的；[Idle] 没有结论，返回 null。 */
    val target: ProbeTarget?

    data object Idle : SettingsProbe {
        override val target: ProbeTarget? = null
    }

    data class Running(override val target: ProbeTarget) : SettingsProbe
    data class Success(override val target: ProbeTarget, val message: String) : SettingsProbe
    data class Failure(override val target: ProbeTarget, val message: String) : SettingsProbe
}

/**
 * 设置页的层级。
 *
 * 传统「列表 → 子页」结构：[ROOT] 只放分组条目与当前值摘要，复杂配置各自占一页。
 * 一页塞四张卡片时，改个模型名要滚很久，也很难看出「哪一块配漏了」；
 * 拆开之后根列表本身就是一份配置体检表。
 */
enum class SettingsSection(val title: String) {
    ROOT("设置"),
    PARSER("解析"),
    TOKEN("MinerU Token"),
    TRANSLATOR("翻译服务"),
    CHAT("对话服务");

    val isRoot: Boolean get() = this == ROOT
}

/**
 * 输入框下方那行提示的语气，界面据此上色：
 * 中性（灰）、可以用（主题色）、明显有问题（错误色）。
 */
enum class FieldTone { NEUTRAL, POSITIVE, NEGATIVE }

data class FieldHint(val tone: FieldTone, val text: String) {
    /** 输入框是否描红：只有「明显有问题」才描。 */
    val isError: Boolean get() = tone == FieldTone.NEGATIVE
}

/**
 * 不联网就能看出来的问题。
 *
 * 只报「明显有误」：宁可漏报，也不要拦住一个合法但长得奇怪的 Token，
 * 所以这里不做格式的正则匹配，只挑复制事故的典型特征。返回 null 表示本地看不出问题。
 */
fun obviousTokenIssue(raw: String): String? {
    val token = raw.trim()
    if (token.isEmpty()) return null
    return when {
        // 带前缀是最常见的粘贴事故，先认它，否则会被下面的「含空白」截走
        token.startsWith("Bearer ", ignoreCase = true) ->
            "只填 Token 本身，不要带「Bearer 」前缀"

        token.startsWith("http://", ignoreCase = true) ||
            token.startsWith("https://", ignoreCase = true) ->
            "这是一个链接，不是 Token；到 mineru.net 的 API 管理页复制 Token"

        token.any { it.code > 0x7F } ->
            "Token 里出现了中文或全角字符，检查是否复制串行"

        token.any { it.isWhitespace() } ->
            "Token 中间有空白或换行，多半只复制到了一部分"

        token.length < MIN_TOKEN_LENGTH ->
            "只有 ${token.length} 位，Token 一般更长，可能没复制完整"

        else -> null
    }
}

private const val MIN_TOKEN_LENGTH = 16

/**
 * 设置页的完整状态：草稿 + 已保存快照 + 显示开关 + 自检结果 + 两个瞬时 UI 标志。
 *
 * 界面只读这一个对象，所有派生量（能否保存、能否测试、是否脏）都在这里算好，
 * 组合函数里不再出现 `rememberSaveable` 和跨 StateFlow 的拼装。
 */
data class SettingsUiState(
    val form: SettingsForm = SettingsForm(),
    val saved: Settings = Settings(),
    val secrets: SecretVisibility = SecretVisibility(),
    val probe: SettingsProbe = SettingsProbe.Idle,
    val saving: Boolean = false,
    /** 有未保存修改时点返回：先问一句，别让改动静默消失。 */
    val discardPrompt: Boolean = false,
    /** 当前停在哪一层；根列表负责概览，子页负责编辑。 */
    val section: SettingsSection = SettingsSection.ROOT,
    /** 「读取模型列表」拉回来的候选；空表示没读过，菜单回落到服务商预设。 */
    val fetchedChatModels: List<String> = emptyList(),
    val fetchingChatModels: Boolean = false,
    /** 翻译/对话各自的配置方案清单与当前应用的方案 id（手动改端点后置空）。 */
    val translatorProfiles: List<ProviderProfile> = emptyList(),
    val chatProfiles: List<ProviderProfile> = emptyList(),
    val translatorProfileId: String? = null,
    val chatProfileId: String? = null
) {
    val isDirty: Boolean get() = form != SettingsForm.from(saved)

    /**
     * 外观（主题/语言）是否有未保存修改。根列表的保存栏只为它出现——
     * 外观是唯一在根列表上改的东西；子页改出来的脏标记带回根列表展示，
     * 看起来就像「保存按钮遗留在外面」。
     */
    val appearanceDirty: Boolean
        get() = form.themeMode != saved.themeMode || form.appLanguage != saved.appLanguage

    val atRoot: Boolean get() = section.isRoot

    /**
     * 当前端点对应的服务商，由 Base URL 反推而来。
     *
     * 之所以不单独存一个 `provider` 字段：用户随时可以手改地址，存下来的枚举会与地址脱节；
     * 反推则永远自洽——改成别家地址，界面立刻回到「自定义」。
     */
    val translatorProvider: ModelProvider get() = ModelProvider.fromBaseUrl(form.translatorBaseUrl)
    val chatProvider: ModelProvider get() = ModelProvider.fromBaseUrl(form.chatBaseUrl)

    /** 对话端点留空时回落到翻译服务，界面要如实说明，别让人以为对话没配。 */
    val chatFollowsTranslator: Boolean get() = form.chatBaseUrl.isBlank()
    val translatorModels: List<String> get() = translatorProvider.models

    /** 当前应用的方案名；没应用或手动改过端点后为 null，下拉里显示占位文案。 */
    val translatorProfileName: String?
        get() = translatorProfiles.firstOrNull { it.id == translatorProfileId }?.name
    val chatProfileName: String?
        get() = chatProfiles.firstOrNull { it.id == chatProfileId }?.name

    /**
     * 模型候选：读回来的清单优先，没读过才用服务商预设。
     *
     * 预设只是「猜的常用值」，端点实际支持的模型往往更多（自建别名、微调模型），
     * 读回来的才是权威的。
     */
    val chatModels: List<String>
        get() = fetchedChatModels.ifEmpty { chatProvider.models }

    /** 测试或保存或读列表进行中，输入与按钮统一置灰。 */
    val busy: Boolean get() = probe is SettingsProbe.Running || saving || fetchingChatModels

    val canTestToken: Boolean get() = form.mineruToken.isNotBlank() && !busy
    val canTestTranslator: Boolean get() = form.translatorReady && !busy

    /** 对话可测：模型名要有，端点可以留空回落到翻译服务。 */
    val canTestChat: Boolean
        get() = form.chatModel.isNotBlank() &&
            (form.chatBaseUrl.isNotBlank() || form.translatorBaseUrl.isNotBlank()) &&
            !busy

    /** 能不能去端点读模型列表：只要有地址就行，模型名反而是读出来的结果。 */
    val canFetchChatModels: Boolean
        get() = (form.chatBaseUrl.isNotBlank() || form.translatorBaseUrl.isNotBlank()) && !busy

    val canSave: Boolean get() = isDirty && !saving

    /** 已落盘的 Token 只露出首尾，用来确认「存进去的是哪一把」。 */
    val savedTokenSummary: String
        get() = if (saved.mineruToken.isBlank()) {
            "未保存 Token"
        } else {
            "已保存：${maskSecret(saved.mineruToken)}"
        }

    // ---- 根列表上的四行摘要：让「哪一块还没配好」一眼可见，不用逐页点进去 ----

    val parserSummary: String
        get() = "${form.parserKind.label} · ${form.defaultModel.label} · ${form.downloadMode.label}"

    val tokenSummary: String
        get() = when {
            form.mineruToken.isBlank() -> "未配置，只能走轻量解析"
            form.mineruToken != saved.mineruToken -> "已修改，尚未保存"
            else -> "已保存 ${maskSecret(saved.mineruToken)}"
        }

    val translatorSummary: String
        get() = if (form.translatorReady) {
            "${translatorProvider.label} · ${form.translatorModel}"
        } else {
            "未配置完成，翻译与对话都不可用"
        }

    val chatSummary: String
        get() = when {
            form.chatModel.isBlank() && chatFollowsTranslator -> "跟随翻译服务"
            form.chatModel.isBlank() -> "未填模型名"
            chatFollowsTranslator -> "${chatProvider.label} · ${form.chatModel}"
            else -> "${chatProvider.label} · ${form.chatModel}"
        }

    /** 根列表底部的一句话结论：现在能不能用精准解析。 */
    val readiness: String
        get() = when {
            form.mineruToken.isNotBlank() || saved.mineruToken.isNotBlank() ->
                "精准解析已配置；Token 无效时会自动回落到轻量解析"

            form.parserKind == ParserKind.LITE -> "当前固定使用轻量解析（免 Token、无图片）"

            else -> "未配置 Token：导入时会自动使用轻量解析（≤10MB，无图片）"
        }

    /**
     * Token 输入框唯一的一行提示。
     *
     * 优先级：最近一次检测的结论 > 本地能看出的明显错误 > 状态说明。
     * 检测结果只对「检测时那一份输入」有意义，所以改了 Token 之后由 ViewModel 把结论收回。
     */
    val tokenHint: FieldHint
        get() {
            val tokenProbe = probe.takeIf { it.target == ProbeTarget.TOKEN }
            return when (tokenProbe) {
                is SettingsProbe.Running -> FieldHint(FieldTone.NEUTRAL, "正在检测 Token…")

                is SettingsProbe.Success -> FieldHint(FieldTone.POSITIVE, tokenProbe.message)

                is SettingsProbe.Failure -> FieldHint(FieldTone.NEGATIVE, tokenProbe.message)

                else -> obviousTokenIssue(form.mineruToken)?.let { FieldHint(FieldTone.NEGATIVE, it) }
                    ?: FieldHint(
                        FieldTone.NEUTRAL,
                        when {
                            form.mineruToken.isBlank() ->
                                "未填写：只能用免 Token 的轻量解析（可在 mineru.net/apiManage 创建）"

                            form.mineruToken != saved.mineruToken -> "尚未保存，点右侧按钮可先检测"

                            else -> savedTokenSummary
                        }
                    )
            }
        }
}

/** 用户动作。界面只发意图，不直接改状态。 */
sealed interface SettingsIntent {
    data class TokenChanged(val value: String) : SettingsIntent
    data class ParserKindChanged(val value: ParserKind) : SettingsIntent
    data class DownloadModeChanged(val value: DownloadMode) : SettingsIntent
    data class DefaultModelChanged(val value: MineruModel) : SettingsIntent
    data class LanguageChanged(val value: String) : SettingsIntent
    data class ThemeModeChanged(val value: ThemeMode) : SettingsIntent
    data class AppLanguageChanged(val value: AppLanguage) : SettingsIntent
    data class OcrChanged(val value: Boolean) : SettingsIntent
    data class FormulaChanged(val value: Boolean) : SettingsIntent
    data class TableChanged(val value: Boolean) : SettingsIntent
    data class AutoTranslateChanged(val value: Boolean) : SettingsIntent
    /** 选了服务商预设：端点与推荐模型一起换。 */
    data class TranslatorProviderChanged(val value: ModelProvider) : SettingsIntent
    data class TranslatorBaseUrlChanged(val value: String) : SettingsIntent
    data class TranslatorModelChanged(val value: String) : SettingsIntent
    data class TranslatorApiKeyChanged(val value: String) : SettingsIntent
    data class ChatBaseUrlChanged(val value: String) : SettingsIntent
    /** 选了对话服务商：端点、模型、协议三者一起换。 */
    data class ChatProviderChanged(val value: ModelProvider) : SettingsIntent
    data class ChatModelChanged(val value: String) : SettingsIntent
    data class ChatProtocolChanged(val value: ChatProtocol) : SettingsIntent
    data class ChatApiKeyChanged(val value: String) : SettingsIntent
    data class ChatPromptChanged(val value: String) : SettingsIntent

    data class ToggleSecret(val field: SecretField) : SettingsIntent

    /** 把当前草稿里的端点配置存成命名方案。 */
    data class SaveProfile(val kind: ProfileKind, val name: String) : SettingsIntent
    /** 应用一套方案：端点/模型/Key（对话还有协议）整体写回草稿。 */
    data class ApplyProfile(val kind: ProfileKind, val id: String) : SettingsIntent
    data class DeleteProfile(val kind: ProfileKind, val id: String) : SettingsIntent

    data object TestToken : SettingsIntent
    data object TestTranslator : SettingsIntent
    data object TestChat : SettingsIntent
    /** 去端点读模型清单，灌进模型候选菜单。 */
    data object FetchChatModels : SettingsIntent
    data object DismissProbe : SettingsIntent

    data object Save : SettingsIntent
    /** 放弃草稿，回到已保存的那一份。 */
    data object Revert : SettingsIntent

    /** 根列表点条目：进入对应子页。 */
    data class OpenSection(val section: SettingsSection) : SettingsIntent

    /** 返回（含系统返回键）：子页先回列表，列表上有未保存修改时先弹确认。 */
    data object Back : SettingsIntent
    data object DismissDiscard : SettingsIntent
    data object DiscardAndBack : SettingsIntent
}

/** 一次性副作用：提示条与导航，不该在重组时被重复消费，所以走 Channel 而不是状态。 */
sealed interface SettingsEffect {
    data class Message(val text: String) : SettingsEffect
    data object NavigateBack : SettingsEffect
}

/** `sk-abcdef1234567890` → `sk-a••••7890`。 */
fun maskSecret(value: String): String = when {
    value.isBlank() -> "未保存"
    value.length <= 8 -> "••••"
    else -> value.take(4) + "••••" + value.takeLast(4)
}
