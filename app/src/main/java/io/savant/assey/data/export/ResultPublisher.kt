package io.savant.assey.data.export

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import io.savant.assey.core.AppError
import java.io.File
import java.util.Locale

/**
 * 把解析结果**目录**直接发布到公共下载区：`下载/Assey/<名称>/`。
 *
 * 为什么不是发布 zip：用户拿到的是能直接翻的 Markdown + 图片，而不是一个还要自己解压的包；
 * 系统「下载」与文件管理器里一眼就能找到、能直接打开。
 *
 * 走 MediaStore 而不是 `File` 路径：minSdk 35 起公共目录没有可写路径，
 * MediaStore 才是唯一稳定通道，也不需要任何存储权限。每个文件一条记录，
 * `RELATIVE_PATH` 带上子目录即可还原出目录树（`images/` 下按原相对路径写入，
 * Markdown 里的图片引用不用改）。
 *
 * 覆盖语义：写入前先删掉同目录同名的旧记录，否则 MediaStore 会生成 `full (1).md`。
 * 删不掉（比如用户接管过该文件）时退回新增，不阻断保存。
 */
class ResultPublisher(private val context: Context) {

    private val collection: Uri get() = MediaStore.Downloads.EXTERNAL_CONTENT_URI

    /**
     * 发布一次解析结果。
     *
     * @param markdown 结果 Markdown，放在目录最外层
     * @param assetsDir 图片等资源的根目录；Markdown 内的相对路径以它为基准
     * @param folder 目录名（同 [folderFor]）
     * @return 相对路径，形如 `Download/Assey/论文A/`，后续用于追加译文与完整性校验
     */
    fun publishResult(markdown: File, assetsDir: File?, folder: String): String {
        val root = rootOf(folder)
        write(root + markdown.name, markdown)
        if (assetsDir != null && assetsDir.isDirectory) {
            assetsDir.walkTopDown()
                .filter { it.isFile && isImage(it.name) }
                .forEach { file ->
                    val relative = file.relativeTo(assetsDir).path.replace('\\', '/')
                    write(root + relative, file)
                }
        }
        return root
    }

    /** 往已发布的目录里补一个文件（译文就是这条路径）。 */
    fun publishFile(file: File, root: String) =
        write(root.trimEnd('/') + "/" + file.name, file)

    /**
     * 只看一个文件在不在：历史页的完整性校验就查 full.md 这一条。
     * 先按精确路径匹配；个别 ROM 会把 `RELATIVE_PATH` 的结尾斜杠或大小写归一化，
     * 匹配不到时用前缀兜一层，避免误报「文件不见了」。
     */
    fun exists(root: String?, name: String): Boolean {
        if (root.isNullOrBlank()) return false
        val resolver = context.contentResolver
        val exact = "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND " +
            "${MediaStore.MediaColumns.DISPLAY_NAME} = ?"
        if (queryExists(resolver, exact, arrayOf(root, name))) return true
        val prefix = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? ESCAPE '\\' AND " +
            "${MediaStore.MediaColumns.DISPLAY_NAME} = ?"
        return queryExists(resolver, prefix, arrayOf(root.escapeLike() + "%", name))
    }

    /** 删除整棵已发布的目录；任务被删除或重试时调用。 */
    fun delete(root: String?) {
        if (root.isNullOrBlank()) return
        // 目录名里的 `_` 是 LIKE 的通配符，不转义会误伤同前缀的其他任务
        val pattern = root.escapeLike() + "%"
        runCatching {
            context.contentResolver.delete(
                collection,
                "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? ESCAPE '\\'",
                arrayOf(pattern)
            )
        }
    }

    /**
     * 把已发布的目录改名（任务重命名时同步），返回新的相对路径。
     *
     * 目录不是实体，MediaStore 里每条文件各带一段 `RELATIVE_PATH`，所以只能逐条改；
     * 全部改成功才算成功，中途失败会把已改的改回去——半套目录名比不改更糟。
     * 目录不存在（旧任务、或用户自己挪走了）返回 null，调用方保留原路径即可。
     */
    fun renameRoot(oldRoot: String?, folder: String): String? {
        val old = oldRoot?.takeIf { it.isNotBlank() } ?: return null
        val newRoot = rootOf(folder)
        if (newRoot.equals(old, ignoreCase = true)) return old

        val resolver = context.contentResolver
        val rows = mutableListOf<Pair<Uri, String>>()
        runCatching {
            resolver.query(
                collection,
                arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.RELATIVE_PATH),
                "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? ESCAPE '\\'",
                arrayOf(old.escapeLike() + "%"),
                null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    val relative = cursor.getString(1) ?: continue
                    rows.add(ContentUris.withAppendedId(collection, id) to relative)
                }
            }
        }
        if (rows.isEmpty()) return null

        val moved = mutableListOf<Pair<Uri, String>>()
        rows.forEach { (uri, relative) ->
            // RELATIVE_PATH 是目录（以 / 结尾），直接换掉前缀就能保留 images/ 之类的子目录
            val target = newRoot + relative.removePrefix(old)
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.RELATIVE_PATH, target)
            }
            val ok = runCatching { resolver.update(uri, values, null, null) > 0 }
                .getOrDefault(false)
            if (!ok) {
                moved.forEach { (doneUri, doneRelative) ->
                    val revert = ContentValues().apply {
                        put(MediaStore.MediaColumns.RELATIVE_PATH, doneRelative)
                    }
                    runCatching { resolver.update(doneUri, revert, null, null) }
                }
                return null
            }
            moved.add(uri to relative)
        }
        return newRoot
    }

    private fun String.escapeLike(): String =
        replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

    private fun queryExists(
        resolver: ContentResolver,
        selection: String,
        args: Array<String>
    ): Boolean = runCatching {
        resolver.query(
            collection,
            arrayOf(MediaStore.MediaColumns._ID),
            selection,
            args,
            null
        )?.use { it.moveToFirst() } ?: false
    }.getOrDefault(false)

    /** 文件夹名沿用文档标题，只去掉文件系统不认的字符。 */
    fun folderFor(title: String): String = folderName(title)

    private fun write(relativePath: String, file: File) {
        val trimmed = relativePath.trimEnd('/')
        val dir = trimmed.substringBeforeLast('/', missingDelimiterValue = "") + "/"
        val name = trimmed.substringAfterLast('/')
        if (name.isBlank()) throw AppError.StorageError("结果文件名无效")

        removeExisting(dir, name)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeOf(name))
            put(MediaStore.MediaColumns.RELATIVE_PATH, dir)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = context.contentResolver.insert(collection, values)
            ?: throw AppError.StorageError("无法写入下载目录")
        try {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { it.copyTo(out) }
            } ?: throw AppError.StorageError("无法写入下载目录")
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            context.contentResolver.update(uri, done, null, null)
        } catch (e: Throwable) {
            runCatching { context.contentResolver.delete(uri, null, null) }
            throw e as? AppError
                ?: AppError.StorageError("保存到下载目录失败：${e.message ?: "未知错误"}")
        }
    }

    private fun removeExisting(dir: String, name: String) {
        runCatching {
            context.contentResolver.delete(
                collection,
                "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND " +
                    "${MediaStore.MediaColumns.DISPLAY_NAME} = ?",
                arrayOf(dir, name)
            )
        }
    }

    /**
     * 目录名前缀。入参必须是 [folderFor] 的结果：这里只补分隔符，不再做一次「去扩展名」，
     * 否则 `v1.2_论文` 这种名字会被二次截断。
     */
    private fun rootOf(folder: String): String {
        val safe = folder.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifBlank { "paper" }
        return "${Environment.DIRECTORY_DOWNLOADS}/${ROOT_FOLDER}/$safe/"
    }

    private fun isImage(name: String): Boolean =
        name.substringAfterLast('.', "").lowercase(Locale.ROOT) in IMAGE_EXTENSIONS

    private fun mimeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
        "md" -> "text/markdown"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "bmp" -> "image/bmp"
        "svg" -> "image/svg+xml"
        "tif", "tiff" -> "image/tiff"
        else -> "image/jpeg"
    }

    companion object {
        /** 与导出一致：都落在「下载/Assey」这一个目录下，用户不用记两个地方。 */
        const val ROOT_FOLDER = "Assey"

        private val IMAGE_EXTENSIONS = setOf(
            "jpg", "jpeg", "png", "webp", "gif", "bmp", "svg", "tif", "tiff"
        )

        /**
         * 标题 → 目录名。
         * 与 `Exporter.exportBaseName` 同一套规则，导出的 md 和结果目录同名，对得上。
         */
        fun folderName(title: String): String {
            val raw = title.substringBeforeLast('.', missingDelimiterValue = title).ifBlank { "paper" }
            return raw.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")
                .trim('_', '.')
                .take(MAX_FOLDER_LENGTH)
                .ifBlank { "paper" }
        }

        private const val MAX_FOLDER_LENGTH = 60
    }
}
