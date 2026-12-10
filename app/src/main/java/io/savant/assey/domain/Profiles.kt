package io.savant.assey.domain

import kotlinx.serialization.Serializable

/**
 * 一套可切换的服务商配置方案。
 *
 * 用户往往不止一家中转/官方端点：翻译用 DeepSeek、对话走 Anthropic，或者公司里
 * 一台 Ollama 一朵云。「方案」把 端点 + 模型 + Key 打包起个名字存下来，
 * 换的时候一键应用，不用每次抄地址填 Key。
 *
 * [apiKeyEnc] 存的是密文（Tink，AAD 按用途绑定），与 [SecureStore] 的设置密钥同一套体系；
 * 明文只在「应用方案」写进设置草稿的那一瞬间存在。
 * [protocol] 只对对话方案有意义：切方案必须连协议一起切，Anthropic 端点挂着
 * Chat Completions 协议必然失败。
 */
@Serializable
data class ProviderProfile(
    val id: String,
    val name: String,
    val baseUrl: String,
    val model: String,
    val apiKeyEnc: String,
    val protocol: ChatProtocol? = null
)

/** 方案属于哪条服务链路；翻译与对话的字段结构不同，分开各存一份清单。 */
enum class ProfileKind { TRANSLATOR, CHAT }
