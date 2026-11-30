package io.savant.assey.ui.settings

import io.savant.assey.domain.DownloadMode
import io.savant.assey.domain.MineruModel
import io.savant.assey.domain.ParserKind
import io.savant.assey.domain.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * UiState 是纯数据，脏标记、清洗、脱敏都能在 JVM 上直接断言，
 * 不需要把 Android 设备或 Compose 测试拉进来。
 */
class SettingsUiStateTest {

    @Test
    fun `草稿与已保存快照一致时不算脏`() {
        val saved = Settings(parserKind = ParserKind.LITE)
        val state = SettingsUiState(form = SettingsForm.from(saved), saved = saved)

        assertFalse(state.isDirty)
        assertFalse(state.canSave)
    }

    @Test
    fun `改了任意一个字段都算脏`() {
        val saved = Settings(parserKind = ParserKind.LITE)
        val state = SettingsUiState(
            form = SettingsForm.from(saved).copy(downloadMode = DownloadMode.EXTERNAL),
            saved = saved
        )

        assertTrue(state.isDirty)
        assertTrue(state.canSave)
    }

    @Test
    fun `保存时去首尾空白并把空语言回落为 ch`() {
        val form = SettingsForm(
            mineruToken = "  token-123  ",
            language = "   ",
            defaultModel = MineruModel.PIPELINE
        )

        val settings = form.toSettings()

        assertEquals("token-123", settings.mineruToken)
        assertEquals("ch", settings.defaultLanguage)
        assertEquals(MineruModel.PIPELINE, settings.defaultModel)
    }

    @Test
    fun `清洗后的草稿与已保存快照相等，脏标记会自己消掉`() {
        val form = SettingsForm(mineruToken = "  token-123  ")
        val saved = form.toSettings()

        val state = SettingsUiState(form = SettingsForm.from(saved), saved = saved)

        assertFalse(state.isDirty)
    }

    @Test
    fun `测试按钮只看对应配置是否填齐`() {
        val empty = SettingsUiState()
        assertFalse(empty.canTestToken)
        assertFalse(empty.canTestTranslator)

        val filled = SettingsUiState(
            form = SettingsForm(
                mineruToken = "token",
                translatorBaseUrl = "https://api.example.com/v1",
                translatorModel = "gpt-4o-mini"
            )
        )
        assertTrue(filled.canTestToken)
        assertTrue(filled.canTestTranslator)
    }

    @Test
    fun `已保存的 Token 只露出首尾`() {
        assertEquals("未保存 Token", SettingsUiState().savedTokenSummary)
        assertEquals("••••", maskSecret("short"))

        val masked = maskSecret("sk-abcdef1234567890")
        assertEquals("sk-a••••7890", masked)
        assertFalse(masked.contains("cdef"))
    }

    @Test
    fun `本地只看得出明显有误的 Token`() {
        val good = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.c2ln"
        assertNull(obviousTokenIssue(""))
        assertNull(obviousTokenIssue(good))

        // 带前缀、带链接、带中文、带空白、太短，都算「一眼就知道复制错了」
        assertTrue(obviousTokenIssue("Bearer $good")!!.contains("Bearer"))
        assertTrue(obviousTokenIssue("https://mineru.net/apiManage")!!.contains("链接"))
        assertTrue(obviousTokenIssue("$good 中文")!!.contains("全角"))
        assertTrue(obviousTokenIssue("eyJhbGci OiJIUzI1NiJ9")!!.contains("空白"))
        assertTrue(obviousTokenIssue("abc123")!!.contains("没复制完整"))
    }

    @Test
    fun `Token 提示优先展示最近一次检测结论`() {
        val good = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.c2ln"
        val saved = Settings(mineruToken = good)
        val form = SettingsForm.from(saved)

        val passed = SettingsUiState(
            form = form,
            saved = saved,
            probe = SettingsProbe.Success(ProbeTarget.TOKEN, "Token 有效")
        )
        assertEquals(FieldTone.POSITIVE, passed.tokenHint.tone)
        assertFalse(passed.tokenHint.isError)

        val failed = SettingsUiState(
            form = form,
            saved = saved,
            probe = SettingsProbe.Failure(ProbeTarget.TOKEN, "Token 无效或已过期（HTTP 401）")
        )
        assertEquals(FieldTone.NEGATIVE, failed.tokenHint.tone)
        assertTrue(failed.tokenHint.isError)
        assertTrue(failed.tokenHint.text.contains("401"))
    }

    @Test
    fun `本地就能看出的错误不需要联网检测也描红`() {
        val state = SettingsUiState(form = SettingsForm(mineruToken = "Bearer abc"))

        assertEquals(FieldTone.NEGATIVE, state.tokenHint.tone)
        assertTrue(state.tokenHint.isError)
    }

    @Test
    fun `翻译服务的检测结论不会串到 Token 提示上`() {
        val good = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.c2ln"
        val saved = Settings(mineruToken = good)
        val state = SettingsUiState(
            form = SettingsForm.from(saved),
            saved = saved,
            probe = SettingsProbe.Failure(ProbeTarget.TRANSLATOR, "翻译服务不可用")
        )

        assertEquals(FieldTone.NEUTRAL, state.tokenHint.tone)
        assertFalse(state.tokenHint.text.contains("翻译"))
    }

    @Test
    fun `未填 Token 时提示会说明将走轻量解析`() {
        val hint = SettingsUiState().tokenHint

        assertEquals(FieldTone.NEUTRAL, hint.tone)
        assertTrue(hint.text.contains("轻量"))
    }

    @Test
    fun `默认停在根列表，进入子页后才知道不在根`() {
        val root = SettingsUiState()
        assertTrue(root.atRoot)
        assertEquals("设置", root.section.title)

        val chat = root.copy(section = SettingsSection.CHAT)
        assertFalse(chat.atRoot)
        assertEquals("对话服务", chat.section.title)
    }

    @Test
    fun `根列表摘要能看出哪一块还没配好`() {
        val empty = SettingsUiState()
        assertTrue(empty.tokenSummary.contains("未配置"))
        assertTrue(empty.translatorSummary.contains("未配置"))
        assertTrue(empty.readiness.contains("轻量"))

        val filledSettings = Settings(
            mineruToken = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.c2ln",
            translatorBaseUrl = "https://api.deepseek.com/v1",
            translatorModel = "deepseek-chat",
            chatModel = "deepseek-chat"
        )
        val filled = SettingsUiState(
            form = SettingsForm.from(filledSettings),
            saved = filledSettings
        )
        assertTrue(filled.tokenSummary.startsWith("已保存"))
        assertEquals("DeepSeek · deepseek-chat", filled.translatorSummary)
        assertTrue(filled.readiness.contains("精准解析"))
    }

    @Test
    fun `改过的 Token 在摘要里会标出尚未保存`() {
        val saved = Settings(mineruToken = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.c2ln")
        val state = SettingsUiState(
            form = SettingsForm.from(saved).copy(mineruToken = "eyJhbGciOiJIUzI1NiJ9.bmV3"),
            saved = saved
        )

        assertTrue(state.tokenSummary.contains("尚未保存"))
    }

    @Test
    fun `对话端点留空时摘要说明跟随翻译服务`() {
        val settings = Settings(
            translatorBaseUrl = "https://api.deepseek.com/v1",
            translatorModel = "deepseek-chat",
            chatModel = ""
        )
        val state = SettingsUiState(form = SettingsForm.from(settings), saved = settings)

        assertEquals("跟随翻译服务", state.chatSummary)
    }
}
