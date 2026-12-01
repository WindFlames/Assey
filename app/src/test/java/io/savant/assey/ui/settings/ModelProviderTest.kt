package io.savant.assey.ui.settings

import io.savant.assey.domain.ChatProtocol
import io.savant.assey.domain.ModelProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 服务商预设只做两件事：按地址反推当前是哪一家、选中后帮忙填写端点与模型。
 * 两件都是纯函数，直接在 JVM 上断言，不用起界面。
 */
class ModelProviderTest {

    @Test
    fun `按地址反推服务商，忽略大小写与末尾斜杠`() {
        assertEquals(ModelProvider.DEEPSEEK, ModelProvider.fromBaseUrl("https://api.deepseek.com/v1"))
        assertEquals(ModelProvider.DEEPSEEK, ModelProvider.fromBaseUrl("  https://API.Deepseek.com/v1/  "))
        assertEquals(ModelProvider.ANTHROPIC, ModelProvider.fromBaseUrl("https://api.anthropic.com/v1"))
    }

    @Test
    fun `少写或多写 v1 都能认出同一家`() {
        // 用户从各家文档里抄地址时，/v1 是最常多带少带的一段
        assertEquals(ModelProvider.DEEPSEEK, ModelProvider.fromBaseUrl("https://api.deepseek.com"))
        assertEquals(ModelProvider.OPENAI, ModelProvider.fromBaseUrl("https://api.openai.com/v1/"))
    }

    @Test
    fun `认不出的地址与空地址都归为自定义`() {
        assertEquals(ModelProvider.CUSTOM, ModelProvider.fromBaseUrl(""))
        assertEquals(ModelProvider.CUSTOM, ModelProvider.fromBaseUrl("   "))
        assertEquals(ModelProvider.CUSTOM, ModelProvider.fromBaseUrl("https://my-proxy.internal/v1"))
    }

    @Test
    fun `翻译候选不含 Anthropic 与自定义`() {
        // 翻译链路只有 OpenAI 兼容一种实现，摆上 Anthropic 只会配出一个必然失败的组合
        assertFalse(ModelProvider.translatorChoices.contains(ModelProvider.ANTHROPIC))
        assertFalse(ModelProvider.translatorChoices.contains(ModelProvider.CUSTOM))
        assertTrue(ModelProvider.translatorChoices.contains(ModelProvider.DEEPSEEK))
        assertTrue(ModelProvider.chatChoices.contains(ModelProvider.ANTHROPIC))
    }

    @Test
    fun `选服务商会一起换掉端点与模型，Key 保持不动`() {
        val before = SettingsForm(translatorApiKey = "sk-keep", translatorModel = "my-alias")

        val after = before.withTranslatorProvider(ModelProvider.DEEPSEEK)

        assertEquals(ModelProvider.DEEPSEEK.baseUrl, after.translatorBaseUrl)
        assertEquals("deepseek-chat", after.translatorModel)
        assertEquals("sk-keep", after.translatorApiKey)
    }

    @Test
    fun `选自定义时什么都不动`() {
        val before = SettingsForm(translatorBaseUrl = "https://my-proxy/v1", translatorModel = "alias")

        assertEquals(before, before.withTranslatorProvider(ModelProvider.CUSTOM))
        assertEquals(before, before.withChatProvider(ModelProvider.CUSTOM))
    }

    @Test
    fun `对话选 Anthropic 会把协议一起切过去`() {
        val after = SettingsForm(chatProtocol = ChatProtocol.CHAT_COMPLETIONS)
            .withChatProvider(ModelProvider.ANTHROPIC)

        assertEquals(ModelProvider.ANTHROPIC.baseUrl, after.chatBaseUrl)
        assertEquals("claude-sonnet-4-5", after.chatModel)
        assertEquals(ChatProtocol.ANTHROPIC, after.chatProtocol)
    }

    @Test
    fun `换回 OpenAI 兼容的服务商时协议不会留在 Messages`() {
        val after = SettingsForm(chatProtocol = ChatProtocol.ANTHROPIC)
            .withChatProvider(ModelProvider.DEEPSEEK)

        assertEquals(ChatProtocol.AUTO, after.chatProtocol)
        // AUTO 会按地址解析成 Chat Completions，不用用户再手动改一次
        assertEquals(ChatProtocol.CHAT_COMPLETIONS, after.chatProtocol.resolve(after.chatBaseUrl))
    }

    @Test
    fun `对话端点留空时也能测，因为它回落到翻译服务`() {
        val inherited = SettingsUiState(
            form = SettingsForm(
                translatorBaseUrl = "https://api.deepseek.com/v1",
                translatorModel = "deepseek-chat",
                chatModel = "deepseek-chat"
            )
        )
        assertTrue(inherited.chatFollowsTranslator)
        assertTrue(inherited.canTestChat)

        // 只有模型名、两个地址都空：既没配对话也没配翻译，无从测起
        assertFalse(SettingsUiState(form = SettingsForm(chatModel = "deepseek-chat")).canTestChat)
        assertFalse(SettingsUiState().canTestChat)
    }

    @Test
    fun `当前服务商由草稿里的地址实时反推`() {
        val state = SettingsUiState(form = SettingsForm(chatBaseUrl = "https://api.moonshot.cn/v1"))

        assertEquals(ModelProvider.MOONSHOT, state.chatProvider)
        assertFalse(state.chatFollowsTranslator)
        assertEquals(listOf("kimi-latest", "moonshot-v1-8k", "moonshot-v1-32k"), state.chatModels)
    }
}
