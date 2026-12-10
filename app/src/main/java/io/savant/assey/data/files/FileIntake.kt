package io.savant.assey.data.files

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import io.savant.assey.core.AppError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.io.path.Path

/**
 * 从 content:// / file:// 流式复制到 App 私有目录，边复制边回报进度。
 *
 * 不设体积上限：一律 64KB 一块地流式读写，再大的文件也不会进内存；
 * 真正的上限在服务端（精准 200MB / 轻量 10MB），由 ParserFactory 按后端判定。
 */
class FileIntake(private val context: Context) {

    fun displayName(uri: Uri): String? {
        if (uri.scheme == "file") return uri.lastPathSegment
        runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0 && cursor.moveToFirst()) {
                    return cursor.getString(index)
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    fun sizeOf(uri: Uri): Long? {
        if (uri.scheme == "file") {
            return uri.path?.let { File(it).length() }
        }
        runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val index = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (index >= 0 && cursor.moveToFirst() && !cursor.isNull(index)) {
                    return cursor.getLong(index)
                }
            }
        }
        return null
    }

    suspend fun copyTo(
        uri: Uri,
        dest: File,
        onProgress: (done: Long, total: Long) -> Unit
    ): Long = withContext(Dispatchers.IO) {
        val knownSize = sizeOf(uri) ?: 0L
        dest.parentFile?.mkdirs()
        var total = 0L
        runCatching{
            val input = context.contentResolver.openInputStream(uri)
                ?: throw AppError.InvalidInput("无法读取所选文件")
            input.use { source ->
                dest.outputStream().buffered().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = source.read(buffer)
                        if (read < 0) break
                        total += read
                        output.write(buffer, 0, read)
                        onProgress(total, knownSize)
                    }
                }
            }
        }.onFailure{e->
            dest.delete()
            throw e
        }
        if (total == 0L) {
            dest.delete()
            throw AppError.InvalidInput("所选文件为空")
        }
        total
    }

    /**
     * 保证文件名带扩展名，MinerU 要求 files[].name 有正确后缀。
     *
     * 补错后缀比不补更糟：服务端按后缀判格式，直接回 -60002「文件格式匹配失败」，
     * 所以这里按 MIME 精确映射到 docx / pptx / doc / ppt，而不是一律补 .pdf。
     */
    fun normalizeName(name: String?, mimeType: String?): String {
        val raw = name?.trim().orEmpty().ifBlank { defaultName(mimeType) }
        val safe = raw.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        return if (extensionOf(safe).isNotEmpty()) safe else safe + defaultExtension(mimeType)
    }

    companion object {
        /** 图片类扩展名：只有这些才归到「选择图片」那个入口。 */
        private val IMAGE_EXTENSIONS = setOf(
            ".png", ".jpg", ".jpeg", ".jp2", ".webp", ".gif", ".bmp", ".tif", ".tiff"
        )

        /** 文档类扩展名（精准接口 /api/v4 支持）；与图片合起来就是 App 允许导入的全集。 */
        private val DOCUMENT_EXTENSIONS = setOf(
            ".pdf", ".doc", ".docx", ".ppt", ".pptx"
        )

        private val SUPPORTED_EXTENSIONS = IMAGE_EXTENSIONS + DOCUMENT_EXTENSIONS

        /** 轻量接口（/api/v1/agent/parse）只吃 docx/pptx，这两个老二进制格式必须走精准。 */
        private val LITE_UNSUPPORTED_EXTENSIONS = setOf(".doc", ".ppt")

        /**
         * 系统文件选择器的 MIME 过滤。
         * 只列 MinerU 认的类型；图片另外用一个 image 前缀的入口，避免把 heic 之类混进来。
         */
        val DOCUMENT_MIME_TYPES = arrayOf(
            "application/pdf",
            "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.ms-powerpoint",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        )

        private val SUPPORTED_MIME_TYPES = setOf(
            "application/pdf",
            "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/vnd.ms-powerpoint",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "image/png", "image/jpeg", "image/jpg", "image/webp",
            "image/gif", "image/bmp", "image/tiff", "image/jp2"
        )

        const val SUPPORTED_FORMATS_HINT = "PDF、Word（doc/docx）、PPT（ppt/pptx）或图片"

        /** `my.report.docx` → `.docx`；没有扩展名（或 `.gitignore` 这种）返回空串。 */
        fun extensionOf(name: String?): String {
            val base = name?.substringAfterLast('/')?.trim().orEmpty()
            val dot = base.lastIndexOf('.')
            if (dot <= 0 || dot == base.lastIndex) return ""
            return base.substring(dot).lowercase()
        }

        /**
         * 判断能否导入。扩展名优先（选择器的 DISPLAY_NAME 通常带后缀）；
         * 名字是「Unnamed」这类没有后缀的时候，退回 MIME 判断。
         */
        fun isSupported(name: String?, mimeType: String? = null): Boolean {
            val ext = extensionOf(name)
            if (ext.isNotEmpty()) return ext in SUPPORTED_EXTENSIONS
            val mime = mimeType?.lowercase() ?: return false
            return mime in SUPPORTED_MIME_TYPES
        }

        /** 轻量解析吃不下的格式（.doc / .ppt）。 */
        fun requiresPrecision(name: String?): Boolean =
            extensionOf(name) in LITE_UNSUPPORTED_EXTENSIONS

        /** 是不是图片；只用来挑列表图标，不参与能不能解析的判断。 */
        fun isImage(name: String?): Boolean = extensionOf(name) in IMAGE_EXTENSIONS

        private fun defaultExtension(mimeType: String?): String = when {
            mimeType == null -> ".pdf"
            mimeType.contains("pdf") -> ".pdf"
            mimeType == "image/jpeg" -> ".jpg"
            mimeType.startsWith("image/") -> ".png"
            mimeType.contains("wordprocessingml") -> ".docx"
            mimeType == "application/msword" -> ".doc"
            mimeType.contains("presentationml") -> ".pptx"
            mimeType == "application/vnd.ms-powerpoint" -> ".ppt"
            else -> ".pdf"
        }

        private fun defaultName(mimeType: String?): String {
            val stem = if (mimeType?.startsWith("image/") == true) "image" else "document"
            return stem + defaultExtension(mimeType)
        }

        fun formatSize(bytes: Long): String = when {
            bytes >= 1024 * 1024 -> String.format(Locale.CHINA,"%.1f MB", bytes / 1024.0 / 1024.0)
            bytes >= 1024 -> String.format(Locale.CHINA,"%.1f KB", bytes / 1024.0)
            else -> "$bytes B"
        }
    }
}
