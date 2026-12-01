package io.savant.assey.data.chat

import io.savant.assey.core.AppError
import io.savant.assey.core.net.Api
import io.savant.assey.core.net.Auth
import io.savant.assey.core.net.BackendProfile
import io.savant.assey.core.net.Timeouts
import io.savant.assey.core.net.asArrayOrNull
import io.savant.assey.core.net.asObjectOrNull
import io.savant.assey.core.net.asStringOrNull
import io.savant.assey.core.net.asTextOrNull
import io.savant.assey.domain.ChatProtocol
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive
import retrofit2.http.GET
import retrofit2.http.Query

/**
 * 读端点上的模型清单。
 *
 * 两条路径各不相同，但返回形状基本一致（`{"data":[{"id":...}]}`）：
 *  - OpenAI 兼容 / Responses：`GET {base}/models`
 *  - Anthropic：`GET {base}/v1/models`，并且**默认只回 20 条**，必须显式带 `limit`
 *
 * 用法是「填完 Base URL 点一下按钮，把候选灌进模型下拉框」——模型名本来就没法穷举，
 * 但让用户翻文档抄一遍又是纯粹的浪费。
 */
class ChatModelCatalog(private val api: Api) {

    suspend fun list(baseUrl: String, apiKey: String, protocol: ChatProtocol): List<String> {
        val raw = baseUrl.trim()
        if (raw.isEmpty()) throw AppError.InvalidInput("请先填写对话服务的 Base URL")
        return when (protocol.resolve(raw)) {
            ChatProtocol.ANTHROPIC -> anthropic(raw, apiKey.trim())
            else -> openAiCompatible(raw, apiKey.trim())
        }
    }

    private suspend fun openAiCompatible(baseUrl: String, apiKey: String): List<String> {
        val profile = BackendProfile(
            id = "chat",
            displayName = "对话服务",
            baseUrl = BackendProfile.stripEndpoint(baseUrl, CHAT_PATH, RESPONSES_PATH, MODELS_PATH),
            auth = Auth.Bearer({ apiKey }),
            // 列表本身很小，但有的中转要现查上游，给足 30 秒总时限
            timeouts = Timeouts(callSeconds = 30)
        )
        val payload = api.call(profile) { api.service<ModelListEndpoints>(profile).list() }
        return parseModelIds(payload).ifEmpty { throw emptyOrError(payload) }
    }

    private suspend fun anthropic(baseUrl: String, apiKey: String): List<String> {
        if (apiKey.isEmpty()) {
            throw AppError.InvalidInput("读取 Anthropic 模型列表需要 API Key，请到设置页填写")
        }
        val profile = BackendProfile(
            id = "chat",
            displayName = "对话服务",
            baseUrl = anthropicBase(baseUrl),
            auth = Auth.Token("x-api-key", { apiKey }),
            headers = mapOf("anthropic-version" to ANTHROPIC_VERSION),
            timeouts = Timeouts(callSeconds = 30)
        )
        val endpoints = api.service<ModelListEndpoints>(profile)

        // 默认 limit=20，翻页靠 last_id；正常账号一页就够，MAX_PAGES 只是防服务端一直说 has_more
        val ids = LinkedHashSet<String>()
        var afterId: String? = null
        var pages = 0
        while (pages < MAX_PAGES) {
            val payload = api.call(profile) { endpoints.list(ANTHROPIC_PAGE_SIZE, afterId) }
            ids += parseModelIds(payload).ifEmpty { throw emptyOrError(payload) }
            val next = nextAfterId(payload)
            if (next == null || next == afterId) break
            afterId = next
            pages++
        }
        return ids.toList()
    }

    /** 空清单要么是真没有，要么是中转把错误摊在 200 的响应体里。 */
    private fun emptyOrError(payload: JsonElement): AppError =
        AppError.BackendError(
            message = errorMessageOf(payload) ?: "端点没有返回任何模型，检查 Base URL 与 Key 是否正确"
        )

    private companion object {
        const val CHAT_PATH = "chat/completions"
        const val RESPONSES_PATH = "responses"
        const val MODELS_PATH = "models"
        const val ANTHROPIC_VERSION = "2023-06-01"
        const val ANTHROPIC_PAGE_SIZE = 1000
        const val MAX_PAGES = 5
    }
}

/**
 * 模型列表接口。
 *
 * Anthropic 用 `after_id` 翻页，OpenAI 兼容侧不认这两个参数——多传的 query 会被忽略，
 * 所以一个接口声明够两家用，不必为翻页拆成两条。
 */
internal interface ModelListEndpoints {

    @GET("models")
    suspend fun list(
        @Query("limit") limit: Int? = null,
        @Query("after_id") afterId: String? = null
    ): JsonElement
}

/**
 * 从列表响应里取模型名。
 *
 * 兼容三种返回：`{"data":[{"id":...}]}`（OpenAI / Anthropic 标准）、
 * `{"models":[{"name":...}]}`（Ollama 原生接口）、以及裸数组 `["a","b"]`。
 * 顺序按服务端给的来，去重后直接当候选列表——厂商自己的排序通常比字典序有意义。
 */
internal fun parseModelIds(payload: JsonElement): List<String> {
    val root = payload.asObjectOrNull()
    val array = payload.asArrayOrNull()
        ?: root?.get("data").asArrayOrNull()
        ?: root?.get("models").asArrayOrNull()
        ?: return emptyList()

    return array.mapNotNull { item ->
        val obj = item.asObjectOrNull()
        if (obj == null) {
            item.asStringOrNull()
        } else {
            (obj["id"] ?: obj["name"] ?: obj["model"]).asStringOrNull()
        }
    }.filter { it.isNotBlank() }.distinct()
}

/** Anthropic 的下一页游标：`has_more == true` 时取 `last_id`，否则没有下一页。 */
internal fun nextAfterId(payload: JsonElement): String? {
    val root = payload.asObjectOrNull() ?: return null
    val more = root["has_more"]?.jsonPrimitive?.booleanOrNull ?: return null
    if (!more) return null
    return root["last_id"].asStringOrNull()?.takeIf { it.isNotBlank() }
}

/** 有的中转把错误摊在 200 的响应体里，抽一句话出来。 */
internal fun errorMessageOf(payload: JsonElement): String? {
    val root = payload.asObjectOrNull() ?: return null
    val error = root["error"].asObjectOrNull() ?: return null
    return error["message"].asTextOrNull() ?: error["type"].asStringOrNull()
}
