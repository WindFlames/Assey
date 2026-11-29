package io.savant.assey.data.parser

import java.io.File
import java.util.Locale

/**
 * 结果包裁剪：只留 `*.md` 与图片，其余（`*_content_list.json`、`*_middle.json`、
 * `*_model.json`、`*_layout.pdf`、`*_span.pdf` 这类只有程序读得懂的中间产物）直接删掉。
 *
 * 用户看到的目录因此只剩「正文 + 配图」，导出 ZIP 与发布到下载区的内容也随之干净。
 * 删完后顺手清掉空目录，避免留下 `images/` 之类的空壳。
 */
object ResultPruner {

    /** @return 删掉的文件数，仅用于日志与阶段文案。 */
    fun prune(root: File): Int {
        if (!root.isDirectory) return 0
        // 先取快照：边遍历边删会让 FileTreeWalk 拿到失效条目
        val entries = root.walkTopDown().toList()
        var removed = 0

        entries.filter { it.isFile }.forEach { file ->
            if (!keep(file)) {
                if (runCatching { file.delete() }.getOrDefault(false)) removed++
            }
        }

        // 由深到浅删空目录，父目录才有机会跟着变空
        entries.filter { it.isDirectory && it != root }
            .sortedByDescending { it.path.length }
            .forEach { dir ->
                if (dir.list()?.isEmpty() != false) runCatching { dir.delete() }
            }
        return removed
    }

    private fun keep(file: File): Boolean {
        val ext = file.extension.lowercase(Locale.ROOT)
        if (ext == "md") return true
        return ext in IMAGE_EXTENSIONS
    }

    private val IMAGE_EXTENSIONS = setOf(
        "jpg", "jpeg", "png", "webp", "gif", "bmp", "svg", "tif", "tiff"
    )
}
