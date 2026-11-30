package io.savant.assey.core

/**
 * 版本号比较。够用就好，不追求完整的 semver 语义：
 *
 *  - 先去掉前缀 `v` / `V`（GitHub 的 tag 是 `v2.0.0`，`BuildConfig.VERSION_NAME` 是 `2.0.0`）；
 *  - 按 `.` 切段，每段只取开头的数字；遇到第一个不带数字的段就停
 *    （`1.3.0-rc1` 按 `1.3.0` 算，预发布版不会比正式版「更新」）；
 *  - 段数不一样时短的补 0（`1.0` 与 `1.0.0` 相等）。
 *
 * @return 负数表示 left 更旧，0 表示同版本，正数表示 left 更新。
 */
fun compareVersions(left: String, right: String): Int {
    val a = versionSegments(left)
    val b = versionSegments(right)
    for (i in 0 until maxOf(a.size, b.size)) {
        val x = a.getOrElse(i) { 0 }
        val y = b.getOrElse(i) { 0 }
        if (x != y) return x.compareTo(y)
    }
    return 0
}

/** [candidate] 是否比 [current] 新。两者格式随意（带不带 v、几段都行）。 */
fun isNewerVersion(candidate: String, current: String): Boolean =
    compareVersions(candidate, current) > 0

private fun versionSegments(raw: String): List<Int> {
    val trimmed = raw.trim().removePrefix("v").removePrefix("V")
    if (trimmed.isEmpty()) return emptyList()
    val result = mutableListOf<Int>()
    for (segment in trimmed.split('.')) {
        val digits = segment.takeWhile { it.isDigit() }
        if (digits.isEmpty()) break
        // 段太长超出 Int 就当成到此为止，不至于因为一个畸形 tag 崩掉
        result += digits.toIntOrNull() ?: break
        if (digits.length < segment.length) break
    }
    return result
}
