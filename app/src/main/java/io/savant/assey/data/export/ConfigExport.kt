package io.savant.assey.data.export

import io.savant.assey.domain.ProviderProfile
import io.savant.assey.domain.Settings
import kotlinx.serialization.Serializable

/**
 * 配置导出文件（下载/Assey/青简配置_*.json）的数据结构。
 *
 * 全部用基本类型 + 枚举 name 存，不直接序列化 domain 类：Settings 以后加字段、
 * 改枚举名时，旧导出文件仍能被读懂；version 字段留给导入功能做兼容判断。
 *
 * 文件里包含明文 Token/Key——这是配置导出的本意（换机、备份、迁移到新设备），
 * 但也意味着导出文件本身就是敏感数据，导出完成的提示里要讲清楚。
 */
@Serializable
data class ConfigExport(
    /** 导出文件格式版本，从 1 开始。 */
    val version: Int = 1,
    /** 导出时刻的 Unix 毫秒。 */
    val exportedAt: Long,
    val settings: SettingsExport,
    /** 翻译服务商方案清单（Key 已解出明文）。 */
    val translatorProfiles: List<ProfileExport> = emptyList(),
    /** 对话服务商方案清单（Key 已解出明文）。 */
    val chatProfiles: List<ProfileExport> = emptyList()
)

@Serializable
data class SettingsExport(
    val mineruToken: String = "",
    val parserKind: String = "",
    val downloadMode: String = "",
    val defaultModel: String = "",
    val defaultLanguage: String = "",
    val isOcr: Boolean = false,
    val enableFormula: Boolean = true,
    val enableTable: Boolean = true,
    val autoTranslate: Boolean = false,
    val translatorBaseUrl: String = "",
    val translatorModel: String = "",
    val translatorApiKey: String = "",
    val chatBaseUrl: String = "",
    val chatModel: String = "",
    val chatProtocol: String = "",
    val chatApiKey: String = "",
    val chatSystemPrompt: String = "",
    val themeMode: String = "",
    val appLanguage: String = "",
    val palette: String = ""
)

@Serializable
data class ProfileExport(
    val name: String,
    val baseUrl: String,
    val model: String,
    val apiKey: String = "",
    val protocol: String? = null
)

fun Settings.toSettingsExport() = SettingsExport(
    mineruToken = mineruToken,
    parserKind = parserKind.name,
    downloadMode = downloadMode.name,
    defaultModel = defaultModel.name,
    defaultLanguage = defaultLanguage,
    isOcr = isOcr,
    enableFormula = enableFormula,
    enableTable = enableTable,
    autoTranslate = autoTranslate,
    translatorBaseUrl = translatorBaseUrl,
    translatorModel = translatorModel,
    translatorApiKey = translatorApiKey,
    chatBaseUrl = chatBaseUrl,
    chatModel = chatModel,
    chatProtocol = chatProtocol.name,
    chatApiKey = chatApiKey,
    chatSystemPrompt = chatSystemPrompt,
    themeMode = themeMode.name,
    appLanguage = appLanguage.name,
    palette = palette.name
)

/** 方案导出时 Key 传明文：解密动作（ProviderProfileStore.revealKey）留在调用方。 */
fun ProviderProfile.toProfileExport(apiKey: String) = ProfileExport(
    name = name,
    baseUrl = baseUrl,
    model = model,
    apiKey = apiKey,
    protocol = protocol?.name
)
