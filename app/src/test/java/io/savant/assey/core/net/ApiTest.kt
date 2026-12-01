package io.savant.assey.core.net

import io.savant.assey.core.AppError
import io.savant.assey.core.Http
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.http.GET
import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

/**
 * [Api] 的传输与错误映射验证：不起 Android 环境、不 mock Retrofit，
 * 用一个只回一次的本地 socket 把「请求真的发出去了、响应真的解析了」跑通。
 *
 * 接口方法只写相对路径（`echo`），baseUrl 由 [BackendProfile] 提供 ——
 * 这正是真实调用的形态。
 */
class ApiTest {

    @Test
    fun `json response is decoded into dto`() = runBlocking {
        OneShotServer(status = "200 OK", body = """{"ok":true,"msg":"hello"}""").use { server ->
            val api = Api(Http())
            val payload = api.call(profile(server.port)) {
                api.service<Echo>(profile(server.port)).echo()
            }
            assertEquals(true, payload.ok)
            assertEquals("hello", payload.message)
        }
    }

    @Test
    fun `http 401 becomes auth error with backend name`() = runBlocking {
        OneShotServer(
            status = "401 Unauthorized",
            body = """{"code":"A0202","msg":"invalid token"}"""
        ).use { server ->
            val api = Api(Http())
            val error = runCatching {
                api.call(profile(server.port)) {
                    api.service<Echo>(profile(server.port)).echo()
                }
            }.exceptionOrNull()
            assertTrue("期望 AuthError，实际 $error", error is AppError.AuthError)
            assertTrue(error?.message.orEmpty().contains("测试服务"))
        }
    }

    @Test
    fun `probe keeps raw status and body instead of throwing`() = runBlocking {
        OneShotServer(
            status = "404 Not Found",
            body = """{"code":"A0404","msg":"batch not found"}"""
        ).use { server ->
            // 相对路径：baseUrl + missing
            val exchange = Api(Http()).probe(profile(server.port), "missing")
            assertEquals(404, exchange.code)
            assertTrue(exchange.body.contains("batch not found"))
        }
    }

    @Test
    fun `unreachable host becomes network error`() = runBlocking {
        // 先占一个端口再关掉，保证这个端口上确实没有人监听
        val port = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
        val api = Api(Http())
        val error = runCatching {
            api.call(profile(port)) { api.service<Echo>(profile(port)).echo() }
        }.exceptionOrNull()
        assertTrue("期望 NetworkError，实际 $error", error is AppError.NetworkError)
    }

    @Test
    fun `base url gets scheme and trailing slash`() {
        assertEquals("https://api.deepseek.com/v1/", "https://api.deepseek.com/v1".asBaseUrl())
        assertEquals("https://api.deepseek.com/", "api.deepseek.com".asBaseUrl())
        // 局域网地址按明文 http 猜（Ollama / vLLM）
        assertEquals("http://192.168.1.2:11434/", "192.168.1.2:11434".asBaseUrl())
        assertEquals("https://api.anthropic.com/", "https://api.anthropic.com/".asBaseUrl())
    }

    @Test
    fun `endpoint path is stripped from user input`() {
        // 用户把整条接口地址填了进来，网络层要能退回到 base
        assertEquals(
            "https://api.deepseek.com/v1",
            BackendProfile.stripEndpoint("https://api.deepseek.com/v1/chat/completions", "chat/completions")
        )
        // 本来就是 base 时原样返回
        assertEquals(
            "https://api.deepseek.com/v1",
            BackendProfile.stripEndpoint("https://api.deepseek.com/v1", "chat/completions")
        )
        // 末尾斜杠也认
        assertEquals(
            "https://api.anthropic.com",
            BackendProfile.stripEndpoint("https://api.anthropic.com/v1/messages/", "v1/messages", "messages")
        )
    }

    private fun profile(port: Int) = BackendProfile(
        id = "test",
        baseUrl = "http://127.0.0.1:$port",
        displayName = "测试服务"
    )

    /** 只处理一次请求：读完请求头就回一段固定响应，然后关连接。 */
    private class OneShotServer(
        private val status: String,
        private val body: String,
        private val contentType: String = "application/json"
    ) : Closeable {

        private val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val port: Int = server.localPort

        private val worker = thread(start = false, isDaemon = true, name = "api-test-server") {
            runCatching {
                server.accept().use { socket ->
                    val reader = socket.getInputStream().bufferedReader()
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                    }
                    val bytes = body.toByteArray()
                    val head = buildString {
                        append("HTTP/1.1 ").append(status).append("\r\n")
                        append("Content-Type: ").append(contentType).append("\r\n")
                        append("Content-Length: ").append(bytes.size).append("\r\n")
                        append("Connection: close\r\n\r\n")
                    }
                    socket.getOutputStream().apply {
                        write(head.toByteArray())
                        write(bytes)
                        flush()
                    }
                }
            }
            runCatching { server.close() }
        }

        init {
            worker.start()
        }

        override fun close() {
            runCatching { server.close() }
            runCatching { worker.interrupt() }
        }
    }
}

@Serializable
internal data class EchoPayload(
    val ok: Boolean = false,
    @SerialName("msg") val message: String? = null
)

internal interface Echo {
    @GET("echo")
    suspend fun echo(): EchoPayload
}
