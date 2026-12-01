package io.savant.assey.core.net

import okhttp3.MediaType
import okhttp3.RequestBody
import okio.BufferedSink
import java.io.File

/** 带进度的请求体，用于文件上传（Retrofit 的 `@PUT` 直接收它，不做任何包装）。 */
internal class ProgressRequestBody(
    private val file: File,
    private val onProgress: (done: Long, total: Long) -> Unit
) : RequestBody() {

    // MinerU 的预签名 PUT 不能带 Content-Type，默认 null
    override fun contentType(): MediaType? = null

    override fun contentLength(): Long = file.length()

    override fun writeTo(sink: BufferedSink) {
        val total = file.length()
        var written = 0L
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                sink.write(buffer, 0, read)
                written += read
                onProgress(written, total)
            }
        }
    }
}
