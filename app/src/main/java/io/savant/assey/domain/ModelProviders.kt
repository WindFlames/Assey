package io.savant.assey.domain

/**
 * 常见模型服务商预设。
 *
 * 它只是「填写助手」：选中后把 Base URL 与推荐模型填进草稿，用户随后仍可随手改。
 * 因此**不参与持久化**——当前选中的服务商由 Base URL 反推（[fromBaseUrl]），
 * 用户把地址改成别家时界面自动回到「自定义」，不会出现「写着 DeepSeek、地址却是别家」的
 * 那种自相矛盾的状态。
 */
enum class ModelProvider(
    val label: String,
    val baseUrl: String,
    val models: List<String>,
    val note: String,
    val protocol: ChatProtocol = ChatProtocol.AUTO
) {
    DEEPSEEK(
        label = "DeepSeek",
        baseUrl = "https://api.deepseek.com/v1",
        models = listOf("deepseek-chat", "deepseek-reasoner"),
        note = "国内可直连，价格低；reasoner 偏推理"
    ),
    OPENAI(
        label = "OpenAI",
        baseUrl = "https://api.openai.com/v1",
        models = listOf("gpt-4o-mini", "gpt-4o", "gpt-4.1-mini"),
        note = "官方端点，需要能访问外网"
    ),
    ANTHROPIC(
        label = "Anthropic",
        baseUrl = "https://api.anthropic.com",
        models = listOf("claude-sonnet-4-5", "claude-haiku-4-5", "claude-opus-4-1"),
        note = "Messages 协议，只能用于对话",
        protocol = ChatProtocol.ANTHROPIC
    ),
    MOONSHOT(
        label = "Moonshot / Kimi",
        baseUrl = "https://api.moonshot.cn/v1",
        models = listOf("kimi-latest", "moonshot-v1-8k", "moonshot-v1-32k"),
        note = "长文本见长，按上下文长度分档"
    ),
    DASHSCOPE(
        label = "通义千问",
        baseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1",
        models = listOf("qwen-plus", "qwen-max", "qwen-turbo"),
        note = "阿里云百炼的 OpenAI 兼容入口"
    ),
    ZHIPU(
        label = "智谱 GLM",
        baseUrl = "https://open.bigmodel.cn/api/paas/v4",
        models = listOf("glm-4-plus", "glm-4-air", "glm-4-flash"),
        note = "GLM 系列，flash 最便宜"
    ),
    SILICONFLOW(
        label = "硅基流动",
        baseUrl = "https://api.siliconflow.cn/v1",
        models = listOf("deepseek-ai/DeepSeek-V3", "Qwen/Qwen2.5-72B-Instruct"),
        note = "一个端点聚合多家开源模型"
    ),
    OLLAMA(
        label = "Ollama（局域网）",
        baseUrl = "http://192.168.1.2:11434/v1",
        models = listOf("qwen2.5:7b", "llama3.1:8b"),
        note = "把 IP 换成电脑的局域网地址，手机上的 localhost 不是电脑"
    ),
    CUSTOM(
        label = "自定义",
        baseUrl = "",
        models = emptyList(),
        note = "手动填写端点与模型名"
    );

    companion object {
        /**
         * 翻译可选项：翻译链路只有 OpenAI 兼容一种实现，
         * 把 Anthropic 摆进来只会让人配出一个必然失败的组合。
         *
         * 「自定义」也不进菜单——当前服务商是由地址反推的，它不是一个可以点选的预设；
         * 摆在菜单里点了又没有反应，反而像坏了。
         */
        val translatorChoices: List<ModelProvider> =
            entries.filter { it != CUSTOM && it.protocol != ChatProtocol.ANTHROPIC }

        /** 对话可选项：两种协议都支持，Anthropic 也在内。 */
        val chatChoices: List<ModelProvider> = entries.filter { it != CUSTOM }

        /** 按 Base URL 反推服务商；认不出来（含留空）就是「自定义」。 */
        fun fromBaseUrl(raw: String): ModelProvider {
            val key = comparable(raw)
            if (key.isEmpty()) return CUSTOM
            return entries.firstOrNull { it != CUSTOM && comparable(it.baseUrl) == key } ?: CUSTOM
        }

        /**
         * 比较时忽略大小写、末尾斜杠与可选的 `/v1`。
         * 用户抄地址时多带少带 `/v1` 都很常见，严格相等会让预设「认不出自己填的地址」。
         */
        private fun comparable(raw: String): String =
            raw.trim().lowercase().trimEnd('/').removeSuffix("/v1").trimEnd('/')
    }
}
