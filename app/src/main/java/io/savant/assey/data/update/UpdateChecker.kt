package io.savant.assey.data.update

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dagger.hilt.android.qualifiers.ApplicationContext
import io.savant.assey.core.isNewerVersion
import io.savant.assey.core.net.Api
import io.savant.assey.core.net.BackendProfile
import io.savant.assey.core.net.Timeouts
import io.savant.assey.data.store.updateDataStore
import kotlinx.coroutines.flow.first
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.http.GET
import retrofit2.http.Path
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

/** `GET /repos/{owner}/{repo}/releases/latest` 的响应，只取三个字段。 */
@Serializable
internal data class GitHubRelease(
    @SerialName("tag_name") val tagName: String? = null,
    @SerialName("body") val body: String? = null,
    @SerialName("html_url") val htmlUrl: String? = null
)

internal interface GitHubEndpoints {

    @GET("repos/{owner}/{repo}/releases/latest")
    suspend fun latest(@Path("owner") owner: String, @Path("repo") repo: String): GitHubRelease
}

/**
 * 检查 GitHub 上有没有比当前更新的 release。
 *
 * 只做三件事：查一次、判断是不是更新、记住「这个版本已经提示过」。
 * 不负责界面，也不负责下载——真正的 APK 由 CI 挂在 release 里。
 *
 * 全部静默失败：没网、GitHub 被墙、限流（未带 token 时 60 次/小时/IP）都只是
 * 「这次没有更新」，不该让用户看到任何报错。
 *
 * 「提示过」的标记存在 Preferences DataStore（[updateDataStore]），
 * 不再用 SharedPreferences；老数据由 DataStore 的迁移自动搬过来。
 */
@Singleton
class UpdateChecker @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: Api
) {

    /**
     * 旁路调用，单独压一个 8 秒总超时：共享 client 的读超时是 120 秒，那是给 SSE 与
     * 大文件下载用的，让更新检查挂着两分钟毫无意义。
     */
    private val profile = BackendProfile(
        id = "github",
        baseUrl = "https://api.github.com/",
        displayName = "GitHub",
        headers = mapOf("Accept" to "application/vnd.github+json"),
        timeouts = Timeouts(callSeconds = 8)
    )

    private val endpoints = api.service<GitHubEndpoints>(profile)

    /**
     * @param currentVersion 当前安装的版本（`BuildConfig.VERSION_NAME`）。
     * @return 有更新时返回它，否则 null。
     */
    suspend fun latest(currentVersion: String): AppUpdate? {
        val release = fetchLatest() ?: return null
        val tag = release.tagName.orEmpty().trim()
        val version = tag.removePrefix("v").removePrefix("V")
        if (version.isBlank() || !isNewerVersion(version, currentVersion)) return null

        return AppUpdate(
            version = version,
            notes = summarize(release.body.orEmpty()),
            url = release.htmlUrl?.takeIf { it.startsWith("http") } ?: RELEASES_PAGE
        )
    }

    /** 这个版本还没提示过？同一版本只弹一次，用户点掉之后不再打扰。 */
    suspend fun shouldPrompt(version: String): Boolean =
        context.updateDataStore.data.first()[KEY_PROMPTED] != version

    /**
     * 记下「已经提示过这个版本」。
     *
     * 在弹出前就记，而不是等用户点掉：进程被系统杀掉也不会下次再弹一遍，
     * 反正 release 页面随时能从设置里翻到（这里宁可少弹，不要反复烦）。
     */
    suspend fun markPrompted(version: String) {
        context.updateDataStore.edit { prefs -> prefs[KEY_PROMPTED] = version }
    }

    /** 任何失败（含 404、限流、断网）都当作「没有更新」。 */
    private suspend fun fetchLatest(): GitHubRelease? = runCatching {
        api.call(profile) { endpoints.latest(OWNER, REPO) }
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
        val GraphQL = """
        {
            repository(owner: "WindFlames", name: "Assey") {
                latestRelease {
                    tagName
                    name
                    url
                    publishedAt
                    description
                }
            }
        }
        """.trimIndent()
        val KEY_PROMPTED = stringPreferencesKey("prompted_version")
        const val OWNER = "WindFlames"
        const val REPO = "Assey"
        const val RELEASES_PAGE = "https://github.com/$OWNER/$REPO/releases"
    }
}
