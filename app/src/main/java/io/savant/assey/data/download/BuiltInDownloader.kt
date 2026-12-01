package io.savant.assey.data.download

import io.savant.assey.data.parser.MineruApi
import io.savant.assey.domain.DownloadMode
import java.io.File
import java.io.InputStream

/**
 * 内置方案：走 [MineruApi] 的 `@Streaming` 下载，进度直接从字节流读出来。
 * 优点是进度细、取消即时；缺点是必须由 App 进程完成，进程被杀就断。
 */
class BuiltInDownloader(
    private val api: MineruApi
) : ResultDownloader {

    override val mode: DownloadMode = DownloadMode.BUILT_IN

    override val canStream: Boolean = true

    override suspend fun download(
        url: String,
        dest: File,
        taskKey: String,
        onProgress: (done: Long, total: Long) -> Unit
    ): File {
        api.download(url, dest, onProgress)
        return dest
    }

    override suspend fun stream(
        url: String,
        onProgress: (done: Long, total: Long) -> Unit,
        consume: (InputStream) -> Unit
    ) {
        api.downloadStream(url, onProgress, consume)
    }
}
