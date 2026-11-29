package io.savant.assey.data.download

import android.app.DownloadManager
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import io.savant.assey.core.AppError
import io.savant.assey.domain.DownloadMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.time.Duration.Companion.milliseconds

/**
 * 外部方案：把传输交给系统 DownloadManager。
 *
 * 流程：
 *  1. `enqueue` 到应用专属外部目录（`Android/data/<pkg>/files/Download/Assey/<taskKey>/`），
 *     只是中转，无需存储权限，也不会污染用户的「下载」目录；
 *  2. 轮询系统侧状态，把字节进度回吐给上层（任务页、通知栏照常显示）；
 *  3. 下载完成后复制回 App 私有任务目录，随即删掉系统侧副本。
 *
 * 真正交付给用户的是解压后的目录，由 `ResultPublisher` 发布到 `下载/Assey/<名称>/`，
 * 所以这里不再保留 zip —— 一个包和解压结果各留一份只会让用户看不懂。
 *
 * 进程被杀时 DownloadManager 会继续下载；重启后任务会按 resumeToken 重新走一遍
 * （同 taskKey 的残留记录与文件会先被清掉，不会互相覆盖或报 FILE_ALREADY_EXISTS）。
 * 任务取消时协程被中断，`finally` 里 remove 掉系统任务，通知随之消失。
 */
class SystemDownloader(
    private val context: Context
) : ResultDownloader {

    override val mode: DownloadMode = DownloadMode.EXTERNAL

    private val manager: DownloadManager
        get() = context.getSystemService(DownloadManager::class.java)

    override suspend fun download(
        url: String,
        dest: File,
        taskKey: String,
        onProgress: (done: Long, total: Long) -> Unit
    ): File {
        val subPath = subPathOf(taskKey, dest.name)
        val id = withContext(Dispatchers.IO) {
            // 同一个 taskKey 的旧记录（含已完成）先清掉，否则会撞 FILE_ALREADY_EXISTS
            clearPrevious(subPath)
            enqueue(url, subPath)
        }

        try {
            await(id, dest, onProgress)
            return dest
        } finally {
            // 成功与否都清掉系统侧记录：成功时文件已复制完，失败时不能留半截
            runCatching { manager.remove(id) }
        }
    }

    /** 统一落在应用专属外部目录，只是传输中转，不占用公共「下载」。 */
    private fun enqueue(url: String, subPath: String): Long {
        val request = request(url, subPath) {
            setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, subPath)
        }
        return try {
            manager.enqueue(request)
        } catch (e: Exception) {
            throw AppError.NetworkError(
                "无法提交系统下载：${e.message ?: e.javaClass.simpleName}"
            )
        }
    }

    /**
     * 同一个 taskKey 的历史记录全部移除。
     * 走 DownloadManager 而不是直接删文件：记录里的目标可能是公共目录（旧版本曾把 zip 放那儿），
     * App 没有直接写权限，`remove(id)` 由下载提供方执行，文件会一并删掉。
     */
    private fun clearPrevious(subPath: String) {
        val query = DownloadManager.Query().setFilterByStatus(
            DownloadManager.STATUS_PENDING or
                DownloadManager.STATUS_RUNNING or
                DownloadManager.STATUS_PAUSED or
                DownloadManager.STATUS_SUCCESSFUL
        )
        val ids = ArrayList<Long>()
        runCatching {
            manager.query(query).use { cursor ->
                val idIndex = cursor.getColumnIndex(DownloadManager.COLUMN_ID)
                val uriIndex = cursor.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI)
                if (idIndex < 0 || uriIndex < 0) return@use
                while (cursor.moveToNext()) {
                    val local = cursor.getString(uriIndex) ?: continue
                    // 旧版本记录是小写的 assey/，忽略大小写一并清掉
                    if (local.endsWith(subPath, ignoreCase = true)) ids.add(cursor.getLong(idIndex))
                }
            }
        }
        ids.forEach { id -> runCatching { manager.remove(id) } }
        // 记录已被系统清理、文件却还在的情况：直接删本地残留，能删就删
        tempFiles(subPath).forEach { file -> runCatching { file.delete() } }
    }

    private fun request(
        url: String,
        subPath: String,
        destination: DownloadManager.Request.() -> Unit
    ): DownloadManager.Request =
        DownloadManager.Request(Uri.parse(url))
            .setTitle("Assey 解析结果")
            .setDescription("正在下载解析结果…")
            .setMimeType(if (subPath.endsWith(".md")) "text/markdown" else "application/zip")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(true)
            .apply(destination)

    private suspend fun await(
        id: Long,
        dest: File,
        onProgress: (done: Long, total: Long) -> Unit
    ) = withContext(Dispatchers.IO) {
        while (true) {
            val snapshot = query(id)
                ?: throw AppError.NetworkError("系统下载任务已丢失，请重新提交")
            when (snapshot.status) {
                DownloadManager.STATUS_SUCCESSFUL -> {
                    copyTo(id, dest)
                    onProgress(dest.length(), dest.length())
                    return@withContext
                }

                DownloadManager.STATUS_FAILED -> throw failureOf(snapshot.reason)

                DownloadManager.STATUS_PAUSED ->
                    throw AppError.NetworkError("系统下载已暂停（网络不可用），请重试")

                else -> onProgress(snapshot.done, snapshot.total)
            }
            delay(POLL_INTERVAL_MS.milliseconds)
        }
    }

    private fun query(id: Long): Snapshot? {
        val cursor = runCatching { manager.query(DownloadManager.Query().setFilterById(id)) }
            .getOrNull() ?: return null
        cursor.use {
            if (!it.moveToFirst()) return null
            return Snapshot(
                status = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
                reason = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)),
                done = it.longOrZero(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR),
                total = it.longOrZero(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
            )
        }
    }

    /**
     * 从系统下载记录里读回文件。
     * 不用 `COLUMN_LOCAL_URI` 转 `file://` 再开流：分区存储下公共目录的文件
     * App 没有直接路径权限，`openDownloadedFile` 才是下载提供方给的正式通道。
     */
    private fun copyTo(id: Long, dest: File) {
        dest.parentFile?.mkdirs()
        try {
            val fd = manager.openDownloadedFile(id)
                ?: throw AppError.StorageError("系统下载完成但找不到文件")
            ParcelFileDescriptor.AutoCloseInputStream(fd).use { from ->
                dest.outputStream().buffered().use { to -> from.copyTo(to) }
            }
        } catch (e: AppError) {
            throw e
        } catch (e: Exception) {
            throw AppError.StorageError("读取系统下载文件失败：${e.message ?: "未知错误"}")
        }
        if (!dest.isFile || dest.length() == 0L) {
            throw AppError.StorageError("系统下载的文件为空，请重试")
        }
    }

    private fun failureOf(reason: Int): AppError = when (reason) {
        DownloadManager.ERROR_INSUFFICIENT_SPACE ->
            AppError.StorageError("存储空间不足，系统下载失败")

        DownloadManager.ERROR_FILE_ALREADY_EXISTS,
        DownloadManager.ERROR_FILE_ERROR ->
            AppError.StorageError("系统下载写入文件失败，请重试")

        DownloadManager.ERROR_HTTP_DATA_ERROR,
        DownloadManager.ERROR_UNHANDLED_HTTP_CODE ->
            AppError.NetworkError("下载地址返回异常，请稍后重试")

        DownloadManager.ERROR_TOO_MANY_REDIRECTS ->
            AppError.NetworkError("下载地址跳转过多，请稍后重试")

        DownloadManager.ERROR_CANNOT_RESUME ->
            AppError.NetworkError("系统下载无法续传，请重试")

        else -> AppError.NetworkError("系统下载失败（code=$reason），请重试")
    }

    /**
     * 中转目录：`Android/data/<pkg>/files/Download/Assey/<taskKey>/<fileName>`。
     * 保留中文（空格换成下划线），只挡掉路径分隔符和文件系统非法字符。
     */
    private fun subPathOf(taskKey: String, fileName: String): String {
        val safeKey = sanitize(taskKey, "task")
        val safeName = sanitize(fileName, "result.zip")
        return "Assey/$safeKey/$safeName"
    }

    private fun sanitize(raw: String, fallback: String): String {
        val cleaned = raw.replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), "_")
            .replace(Regex("\\s+"), "_")
            .trim('_', '.', ' ')
        return cleaned.take(MAX_NAME_LENGTH).ifBlank { fallback }
    }

    /** 中转文件的实际路径（含旧版本小写 `assey/` 的残留），只用于清理。 */
    private fun tempFiles(subPath: String): List<File> {
        val root = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return emptyList()
        val oldPath = subPath.replaceFirst("Assey", "assey")
        return listOf(File(root, subPath), File(root, oldPath)).distinct()
    }

    private data class Snapshot(
        val status: Int,
        val reason: Int,
        val done: Long,
        val total: Long
    )

    private companion object {
        const val POLL_INTERVAL_MS = 700L
        const val MAX_NAME_LENGTH = 60
    }
}

private fun Cursor.longOrZero(column: String): Long {
    val index = getColumnIndex(column)
    return if (index >= 0 && !isNull(index)) getLong(index) else 0L
}
