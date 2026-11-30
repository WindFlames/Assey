package io.savant.assey.data.update

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import io.savant.assey.core.Http
import io.savant.assey.core.isNewerVersion
import io.savant.assey.core.net.asTextOrNull
import io.savant.assey.core.net.parseJsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import okhttp3.Request
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** GitHub 上的一条 release，只留提示框用得到的字段。 */
data class AppUpdate(
    /** 去掉 `v` 前缀的版本号，例如 `2.1.0`。 */
    val version: String,
    /** release 说明的摘要，可能为空。 */
    val notes: String,
    /** release 页面地址，装了浏览器就能直接打开。 */
    val url: String
)

/**
 * 检查 GitHub 上有没有比当前更新的 release。
 *
 * 只做三件事：查一次、判断是不是更新、记住「这个版本已经提示过」。
 * 不负责界面，也不负责下载——真正的 APK 由 CI 挂在 release 里。
 *
 * 全部静默失败：没网、GitHub 被墙、限流（未带 token 时 60 次/小时/IP）都只是
 * 「这次没有更新」，不该让用户看到任何报错。
 */
@Singleton
class UpdateChecker @Inject constructor(
    @ApplicationContext context: Context,
    private val http: Http
) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * @param currentVersion 当前安装的版本（`BuildConfig.VERSION_NAME`）。
     * @return 有更新时返回它，否则 null。
     */
    suspend fun latest(currentVersion: String): AppUpdate? = withContext(Dispatchers.IO) {
        val json = fetchLatest() ?: return@withContext null
        val tag = json["tag_name"]?.asTextOrNull()?.trim().orEmpty()
        val version = tag.removePrefix("v").removePrefix("V")
        if (version.isBlank() || !isNewerVersion(version, currentVersion)) return@withContext null

        AppUpdate(
            version = version,
            notes = summarize(json["body"]?.asTextOrNull().orEmpty()),
            url = json["html_url"]?.asTextOrNull()?.takeIf { it.startsWith("http") } ?: RELEASES_PAGE
        )
    }

    /** 这个版本还没提示过？同一版本只弹一次，用户点掉之后不再打扰。 */
    fun shouldPrompt(version: String): Boolean = prefs.getString(KEY_PROMPTED, null) != version

    /**
     * 记下「已经提示过这个版本」。
     *
     * 在弹出前就记，而不是等用户点掉：进程被系统杀掉也不会下次再弹一遍，
     * 反正 release 页面随时能从设置里翻到（这里宁可少弹，不要反复烦）。
     */
    fun markPrompted(version: String) {
        prefs.edit { putString(KEY_PROMPTED, version) }
    }

    /**
     * 打 GitHub 的 latest release 接口。
     *
     * 单独压一个 8 秒的总超时：共享 client 的读超时是 120 秒，那是给 SSE 与
     * 大文件下载用的，让更新检查挂着两分钟毫无意义。
     */
    private fun fetchLatest(): JsonObject? = runCatching {
        val request = Request.Builder()
            .url(LATEST_API)
            .header("Accept", "application/vnd.github+json")
            .build()
        http.client.newBuilder()
            .callTimeout(8, TimeUnit.SECONDS)
            .build()
            .newCall(request)
            .execute()
            .use { response ->
                if (!response.isSuccessful) return@use null
                parseJsonObject(response.body.string())
            }
    }.getOrNull()

    /** 自动生成的 release notes 往往带标题和 Changelog 尾巴，掐头去尾留几行就够看。 */
    private fun summarize(body: String, limit: Int = 240): String {
        val text = body.lineSequence()
            .map { it.trim().trimStart('#', '*', '-', ' ') }
            .filter { line ->
                line.isNotBlank() &&
                    !line.startsWith("Full Changelog", ignoreCase = true) &&
                    !line.startsWith("**Full Changelog**", ignoreCase = true)
            }
            .take(4)
            .joinToString("\n")
        return if (text.length > limit) text.take(limit).trimEnd() + "…" else text
    }

    private companion object {
        const val PREFS = "assey_update"
        const val KEY_PROMPTED = "prompted_version"
        const val REPO = "WindFlames/Assey"
        const val LATEST_API = "https://api.github.com/repos/$REPO/releases/latest"
        const val RELEASES_PAGE = "https://github.com/$REPO/releases"
    }
}
