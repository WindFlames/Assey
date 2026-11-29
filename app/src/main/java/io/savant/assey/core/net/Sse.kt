package io.savant.assey.core.net

import io.savant.assey.core.AppError
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources
import java.util.concurrent.atomic.AtomicBoolean

/** 流式响应的一帧。 */
sealed interface SseFrame {

    /**
     * 一条 SSE 事件。
     *
     * [type] 来自 `event:` 字段（Anthropic 的流用它标注事件类型），[data] 是 `data:` 的内容；
     * 多行 `data:` 的拼接、`:` 注释与心跳行都由 okhttp-sse 处理掉了。
     */
    data class Event(val type: String?, val data: String) : SseFrame

    /**
     * 对端回了 2xx 却不是 `text/event-stream` —— 部分中转站会忽略 `stream: true`
     * 直接返回整段 JSON，这时把响应体原样交出去，由上层按非流式解析。
     */
    data class Plain(val body: String) : SseFrame
}

/**
 * 一条 SSE 连接的挂起式视图。
 *
 * okhttp-sse 是回调式的（[EventSourceListener] 在 OkHttp 的 dispatcher 线程上回调），
 * 这里用 Channel 把事件转出来：`next()` 挂起直到下一帧，返回 null 表示流正常结束。
 *
 * 缓冲用 [Channel.UNLIMITED]：漏一帧就是丢一段模型输出，
 * 而服务端吐字的速度可能快过 UI 消费的速度，宁可多占几 KB 也不能丢。
 */
class SseSession internal constructor(
    private val signals: ReceiveChannel<Signal>,
    private val source: EventSource
) {

    private val cancelled = AtomicBoolean(false)

    /** 下一帧；流结束返回 null，出错抛 [AppError]。 */
    suspend fun next(): SseFrame? {
        while (true) {
            val signal = signals.receiveCatching().getOrNull() ?: return null
            when (signal) {
                is Signal.Frame -> return signal.frame
                is Signal.Failure -> throw signal.error
            }
        }
    }

    /**
     * 立即断开。重复调用无副作用。
     *
     * `call.cancel()` 之后 OkHttp 会以 IOException 结束读循环，
     * 但此时 Channel 已关闭，那一帧失败不会再被消费，用户看到的是取消而不是网络错误。
     */
    fun cancel() {
        if (cancelled.compareAndSet(false, true)) {
            source.cancel()
            signals.cancel()
        }
    }
}

/** 内部信号：正常帧，或一条待抛出的错误。 */
internal sealed interface Signal {
    class Frame(val frame: SseFrame) : Signal
    class Failure(val error: AppError) : Signal
}

/**
 * 建立 SSE 连接并把回调转成 [SseSession]。
 *
 * [errorFor] 由调用方提供：只有它知道这次请求打的是哪个后端，
 * 能把 401/429 翻成带语境的中文提示。
 */
internal fun openSse(
    client: OkHttpClient,
    request: Request,
    errorFor: (cause: Throwable?, response: Response?) -> AppError
): SseSession {
    val signals = Channel<Signal>(Channel.UNLIMITED)

    val listener = object : EventSourceListener() {

        override fun onEvent(
            eventSource: EventSource,
            id: String?,
            type: String?,
            data: String
        ) {
            signals.trySend(Signal.Frame(SseFrame.Event(type, data)))
        }

        override fun onClosed(eventSource: EventSource) {
            signals.close()
        }

        override fun onFailure(eventSource: EventSource, t: Throwable?, response: Response?) {
            // 状态码 2xx 却非 SSE：把整段响应体当普通 JSON 交给上层
            if (response != null && response.isSuccessful) {
                val body = runCatching { response.body.string() }.getOrNull()
                if (!body.isNullOrBlank()) {
                    signals.trySend(Signal.Frame(SseFrame.Plain(body)))
                }
                signals.close()
                return
            }
            signals.trySend(Signal.Failure(errorFor(t, response)))
            signals.close()
        }
    }

    val source = EventSources.createFactory(client).newEventSource(request, listener)
    return SseSession(signals, source)
}
