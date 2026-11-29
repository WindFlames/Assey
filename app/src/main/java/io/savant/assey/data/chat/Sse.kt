package io.savant.assey.data.chat

import io.savant.assey.core.net.ApiStream

/**
 * 逐行读 SSE 的 `data:` 段。
 *
 * 空行是事件分隔，`:` 开头是注释/心跳，`event:`/`id:` 两家的解析都用不到
 * （Anthropic 的事件类型也写在 data 的 JSON 里）。
 * [onData] 返回 false 时停止读取——OpenAI 的 `[DONE]`、Anthropic 的 `message_stop` 都靠它。
 */
internal inline fun ApiStream.forEachSseData(onData: (String) -> Boolean) {
    while (true) {
        val line = source.readUtf8Line() ?: return
        if (line.isEmpty() || line.startsWith(":")) continue
        if (!line.startsWith("data:")) continue
        val data = line.removePrefix("data:").trim()
        if (data.isEmpty()) continue
        if (!onData(data)) return
    }
}
