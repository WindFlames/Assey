package io.savant.assey.core.net

import io.savant.assey.core.AppError
import io.savant.assey.core.Http
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

/**
 * [SseSession] 的行为验证：不引 mockwebserver，直接开一个只回一次响应的本地 socket，
 * 这样测到的是 OkHttp + okhttp-sse 的真实解析路径，而不是我们自己造的事件对象。
 */
class SseSessionTest {

    @Test
    fun `streams events in order and skips comments`() = runBlocking {
        OneShotServer(
            contentType = "text/event-stream",
            body = ": ping\n\ndata: {\"n\":1}\n\ndata: {\"n\":2}\n\n"
        ).use { server ->
            val frames = collect(server.port)
            val data = frames.map { (it as SseFrame.Event).data }
            assertEquals(listOf("{\"n\":1}", "{\"n\":2}"), data)
        }
    }

    @Test
    fun `non sse response comes back as plain body`() = runBlocking {
        OneShotServer(
            contentType = "application/json",
            body = "{\"ok\":true}"
        ).use { server ->
            val frames = collect(server.port)
            val plain = frames.single() as SseFrame.Plain
            assertEquals("{\"ok\":true}", plain.body)
        }
    }

    @Test
    fun `http error is mapped to app error with backend name`() = runBlocking {
        OneShotServer(
            status = "401 Unauthorized",
            contentType = "application/json",
            body = "{\"error\":{\"message\":\"bad key\"}}"
        ).use { server ->
            val error = runCatching { collect(server.port) }.exceptionOrNull()
            assertTrue("期望 AuthError，实际 $error", error is AppError.AuthError)
            assertTrue(error?.message.orEmpty().contains("测试服务"))
        }
    }

    @Test
    fun `cancel ends a pending read`() = runBlocking {
        OneShotServer(
            contentType = "text/event-stream",
            body = "",
            keepOpenMs = 5_000
        ).use { server ->
            val scope = this
            withTimeout(4_000) {
                ApiClient(Http()).sse(profile(server.port), PATH, BODY) { session ->
                    scope.launch {
                        delay(150)
                        session.cancel()
                    }
                    // 服务端什么都没发，这里应该挂起直到 cancel 把 Channel 关掉
                    assertNull(session.next())
                }
            }
        }
    }

    private suspend fun collect(port: Int): List<SseFrame> {
        val frames = mutableListOf<SseFrame>()
        ApiClient(Http()).sse(profile(port), PATH, BODY) { session ->
            while (true) {
                frames += session.next() ?: break
            }
        }
        return frames
    }

    private fun profile(port: Int) = BackendProfile(
        id = "test",
        baseUrl = "http://127.0.0.1:$port",
        displayName = "测试服务"
    )

    /** 只处理一次请求的极简 HTTP 服务端；不写 Content-Length，靠关连接结束响应体。 */
    private class OneShotServer(
        private val contentType: String,
        private val body: String,
        private val status: String = "200 OK",
        private val keepOpenMs: Long = 0
    ) : Closeable {

        private val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val port: Int = server.localPort

        private val worker = thread(start = false, isDaemon = true, name = "sse-test-server") {
            runCatching {
                server.accept().use { socket ->
                    val reader = socket.getInputStream().bufferedReader()
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                    }
                    val head = buildString {
                        append("HTTP/1.1 ").append(status).append("\r\n")
                        append("Content-Type: ").append(contentType).append("\r\n")
                        append("Connection: close\r\n\r\n")
                    }
                    socket.getOutputStream().apply {
                        write(head.toByteArray())
                        write(body.toByteArray())
                        flush()
                    }
                    // 留出「服务端迟迟不出字」的窗口，供取消测试用
                    if (keepOpenMs > 0) Thread.sleep(keepOpenMs)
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

    private companion object {
        const val PATH = "chat/completions"
        val BODY = buildJsonObject { put("stream", true) }
    }
}
