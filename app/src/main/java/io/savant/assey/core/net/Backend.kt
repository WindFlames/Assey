package io.savant.assey.core.net

import io.savant.assey.core.AppError
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * 一个后端服务的连接与鉴权描述。
 *
 * 应用要对接几类形态完全不同的服务，差异只有这几项：
 *  - MinerU：`Bearer` 只对 `/api/v4/` 加（预签名上传/下载地址带上就会被拒）
 *  - Index-Translate：必须自定义 `User-Agent`，Key 为空时仍要发 `Bearer EMPTY`
 *  - 任意 OpenAI 兼容端点：Bearer 可选（本地 vLLM / Ollama 不校验）
 *  - Anthropic Messages：凭据走 `x-api-key` 且要带 `anthropic-version`，用 [Auth.Token] 表达
 *
 * 把这些差异收敛到 profile 后，上层只关心「往哪个路径发什么 JSON」。
 * 地址在这里一次性归一（补 scheme、补末尾斜杠），接口声明里因此只写相对路径，
 * 拼 URL 这件事交给 Retrofit。
 */
class BackendProfile(
    val id: String,
    /** 用户填的原始地址（可能缺 scheme、可能把整条接口地址都填进来）。用前先过 [asBaseUrl]。 */
    val baseUrl: String,
    /** 错误提示里用的中文名，例如「翻译服务」。留空则用 [id]。 */
    val displayName: String = id,
    val auth: Auth = Auth.None,
    /** 固定附加的请求头，如 Index-Translate 的自定义 UA。 */
    val headers: Map<String, String> = emptyMap(),
    val timeouts: Timeouts = Timeouts()
) {

    /**
     * 拼接完整地址。只给不走 Retrofit 的调用用（SSE 要自己构造 `Request`），
     * 其余地方写相对路径即可。
     */
    fun endpoint(path: String): String {
        val base = baseUrl.asBaseUrl()
        return if (path.isBlank()) base else base + path.trimStart('/')
    }

    companion object {

        /**
         * 用户可能把整条接口地址填进设置（`.../v1/chat/completions`）。
         * 把末尾的接口路径摘掉，剩下的才是 baseUrl；[suffixes] 按从长到短给。
         *
         * 摘不出来就原样返回 —— 说明用户填的本来就是 base（或自定义路径），
         * 由调用方补上自己的相对路径。
         */
        fun stripEndpoint(raw: String, vararg suffixes: String): String {
            val text = raw.trim().trimEnd('/')
            val hit = suffixes.firstOrNull { text.endsWith("/$it") } ?: return text
            return text.dropLast(hit.length + 1)
        }
    }
}

/**
 * 归一成 Retrofit 认的 baseUrl：补 scheme、补末尾斜杠，顺手把不合法地址挡在这里。
 *
 * 不带 scheme 时按主机名猜：局域网地址给 `http`（Ollama / vLLM 多半是 http），
 * 其余给 `https`。猜错了用户会在测试连接时看到明确报错，比「必须先手打 https://」友好。
 */
internal fun String.asBaseUrl(): String {
    val text = trim()
    if (text.isEmpty()) throw AppError.InvalidInput("请先在设置里填写服务地址")
    val withScheme = when {
        text.startsWith("http://", ignoreCase = true) ||
            text.startsWith("https://", ignoreCase = true) -> text

        isLocalHost(text) -> "http://$text"

        else -> "https://$text"
    }
    val url = withScheme.toHttpUrlOrNull()
        ?: throw AppError.InvalidInput("服务地址格式不正确：$text")
    val normalized = url.toString()
    return if (normalized.endsWith("/")) normalized else "$normalized/"
}

/** `localhost`、回环、私有网段：这些几乎只会是明文 http。 */
private fun isLocalHost(hostAndPath: String): Boolean {
    val host = hostAndPath.substringBefore('/').substringBefore(':').lowercase()
    if (host == "localhost" || host == "127.0.0.1" || host == "[::1]") return true
    if (host.startsWith("192.168.") || host.startsWith("10.")) return true
    return PRIVATE_172.matches(host)
}

private val PRIVATE_172 = Regex("""172\.(1[6-9]|2\d|3[01])\..*""")

/** 请求鉴权方式。token 用 lambda 取，服务地址与 Key 在设置里可以随时改。 */
sealed interface Auth {

    /** 针对某个请求路径要加的鉴权头；空表示不加。 */
    fun headersFor(path: String): Map<String, String>

    /** 不加任何鉴权头。 */
    data object None : Auth {
        override fun headersFor(path: String): Map<String, String> = emptyMap()
    }

    /**
     * 加 `Authorization: Bearer <token>`。
     * @param pathPrefix 非空时只对以此开头的路径生效（MinerU 的预签名地址不能带鉴权）。
     * token 为空则不加头。
     */
    class Bearer(
        private val tokenProvider: () -> String,
        private val pathPrefix: String? = null
    ) : Auth {

        override fun headersFor(path: String): Map<String, String> {
            if (pathPrefix != null && !path.startsWith(pathPrefix)) return emptyMap()
            val token = tokenProvider().trim()
            return if (token.isEmpty()) emptyMap() else mapOf("Authorization" to "Bearer $token")
        }
    }

    /**
     * 把凭据原样放进指定 header。token 为空则不加头。
     */
    class Token(
        private val name: String,
        private val tokenProvider: () -> String
    ) : Auth {

        override fun headersFor(path: String): Map<String, String> {
            val token = tokenProvider().trim()
            return if (token.isEmpty()) emptyMap() else mapOf(name to token)
        }
    }
}

/**
 * 超时覆盖。null 表示沿用 [io.savant.assey.core.Http] 里的默认值。
 * 读超时传 0 表示「永不超时」，SSE 长连接用这个值；
 * [callSeconds] 是整个请求的总时限，给「不该拖太久」的旁路调用用（如检查更新）。
 */
data class Timeouts(
    val connectSeconds: Long? = null,
    val readSeconds: Long? = null,
    val writeSeconds: Long? = null,
    val callSeconds: Long? = null
)
