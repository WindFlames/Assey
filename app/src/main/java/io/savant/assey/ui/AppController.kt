package io.savant.assey.ui

import android.content.Intent
import android.net.Uri
import io.savant.assey.AppContainer
import io.savant.assey.core.userMessage
import io.savant.assey.data.files.FileIntake
import io.savant.assey.data.store.SettingsStore
import io.savant.assey.domain.ParseOptions
import io.savant.assey.domain.Settings
import io.savant.assey.domain.SourceKind
import io.savant.assey.domain.TaskRecord
import io.savant.assey.domain.TaskStatus
import io.savant.assey.service.TaskService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.util.UUID

/** 结果发布到公共下载区之后的状态；打开历史页时校验一次。 */
enum class PublicationState {
    /** 还没有发布过（未完成、轻量解析失败等），不提示。 */
    NOT_PUBLISHED,
    CHECKING,
    /** 下载目录里的 full.md 还在。 */
    OK,
    /** 文件被用户或清理软件挪走/删掉了。 */
    MISSING
}

/**
 * 轻量 Controller：持有 UI 事件与导航状态，真正的重活在 TaskService 里。
 * 所有业务状态都在 AppContainer 的单例 StateFlow 中，Activity 重建不会丢。
 */
class AppController(private val container: AppContainer) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val settings: StateFlow<Settings> = container.settings.state
    val tasks = container.taskModel.tasks
    // 对话状态按需创建：不进对话页就不读会话文件
    val chat by lazy { ChatController(container) }
    val route = MutableStateFlow("home")
    val toast = MutableStateFlow<String?>(null)
    val busy = MutableStateFlow(false)
    val testResult = MutableStateFlow<String?>(null)
    val publication = MutableStateFlow(PublicationState.NOT_PUBLISHED)

    fun openTask(id: String) {
        route.value = "task/$id"
        checkPublication(id)
    }

    fun openSettings() {
        route.value = "settings"
    }

    fun openChat() {
        chat.ensureVisible()
        route.value = "chat"
    }

    fun back() {
        route.value = "home"
    }

    fun consumeToast() {
        toast.value = null
    }

    fun clearTestResult() {
        testResult.value = null
    }

    fun defaultOptions(): ParseOptions = settings.value.toParseOptions()

    fun importUri(uri: Uri, options: ParseOptions = defaultOptions()) =
        importUris(listOf(uri), options)

    /**
     * 批量导入。逐个处理而不是并发：复制文件、建任务都要写 tasks.json，
     * 串行才不会互相覆盖；重复项直接跳过，避免同一份 PDF 被解析两遍白花一次额度。
     */
    fun importUris(uris: List<Uri>, options: ParseOptions = defaultOptions()) {
        if (uris.isEmpty()) return
        scope.launch {
            val seen = HashSet<String>()
            var imported = 0
            var duplicates = 0
            var failed = 0
            var lastTaskId: String? = null
            var firstMessage: String? = null

            for (uri in uris) {
                if (!seen.add(uri.toString())) {
                    duplicates++
                    continue
                }
                when (val result = importOne(uri, options)) {
                    is ImportResult.Imported -> {
                        imported++
                        lastTaskId = result.taskId
                    }

                    is ImportResult.Duplicate -> {
                        duplicates++
                        if (firstMessage == null) firstMessage = result.message
                    }

                    is ImportResult.Failed -> {
                        failed++
                        if (firstMessage == null) firstMessage = result.message
                    }
                }
            }

            lastTaskId?.let { route.value = "task/$it" }
            toast.value = if (uris.size == 1) {
                firstMessage
            } else {
                buildString {
                    if (imported > 0) append("已导入 $imported 个")
                    if (duplicates > 0) {
                        if (isNotEmpty()) append("，")
                        append("跳过 $duplicates 个重复")
                    }
                    if (failed > 0) {
                        if (isNotEmpty()) append("，")
                        append("$failed 个失败")
                    }
                }.ifBlank { "没有可导入的文件" }
            }
        }
    }

    private suspend fun importOne(uri: Uri, options: ParseOptions): ImportResult {
        return try {
            runCatching {
                container.appContext.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val name = withContext(Dispatchers.IO) { container.intake.displayName(uri) }
            val mime = withContext(Dispatchers.IO) {
                runCatching { container.appContext.contentResolver.getType(uri) }.getOrNull()
            }
            val size = withContext(Dispatchers.IO) { container.intake.sizeOf(uri) }
            if (size != null && size > Settings.MAX_FILE_BYTES) {
                return ImportResult.Failed(
                    "${FileIntake.formatSize(size)} 超过 20MB 限制，已跳过"
                )
            }
            val title = container.intake.normalizeName(name, mime)
            duplicateOf(uri, title, size)?.let { existing ->
                return ImportResult.Duplicate(
                    "「${existing.title}」已在任务列表中，未重复解析",
                    existing.id
                )
            }
            val record = TaskRecord(
                id = UUID.randomUUID().toString(),
                title = title,
                sourceKind = SourceKind.LOCAL_FILE,
                sourceUri = uri.toString(),
                sizeBytes = size ?: 0L,
                options = options,
                status = TaskStatus.DRAFT,
                autoTranslate = settings.value.autoTranslate && settings.value.translatorReady
            )
            container.taskModel.add(record)
            TaskService.startParse(container.appContext, record.id)
            ImportResult.Imported(record.id)
        } catch (e: Throwable) {
            ImportResult.Failed("导入失败：${e.userMessage()}")
        }
    }

    /**
     * 判定「同一个文件」：先看文档 URI（同一份文件再选一次通常是同一个 URI），
     * 再看文件名+大小。失败/取消的任务不算重复——用户可能就是想重来一次。
     */
    private fun duplicateOf(uri: Uri, title: String, size: Long?): TaskRecord? =
        container.taskModel.tasks.value.firstOrNull { task ->
            if (task.sourceKind != SourceKind.LOCAL_FILE) return@firstOrNull false
            if (task.status == TaskStatus.FAILED || task.status == TaskStatus.CANCELED) {
                return@firstOrNull false
            }
            if (task.sourceUri == uri.toString()) return@firstOrNull true
            if (!task.title.equals(title, ignoreCase = true)) return@firstOrNull false
            size == null || size <= 0L || task.sizeBytes == size
        }

    /** 打开历史任务时校验一次：结果在公共下载区，用户可能已经挪走或删掉。 */
    private fun checkPublication(taskId: String) {
        val task = container.taskModel.get(taskId)
        val root = task?.publishedPath
        if (task == null || task.status != TaskStatus.DONE || root == null) {
            publication.value = PublicationState.NOT_PUBLISHED
            return
        }
        publication.value = PublicationState.CHECKING
        scope.launch {
            val exists = withContext(Dispatchers.IO) {
                container.publisher.exists(root, FULL_MARKDOWN)
            }
            publication.value = if (exists) PublicationState.OK else PublicationState.MISSING
        }
    }

    /** 下载目录里的结果没了：用私有副本重新发布一份。 */
    fun republish(taskId: String) {
        scope.launch {
            val task = container.taskModel.get(taskId) ?: return@launch
            val markdown = task.markdownPath?.let(::File)?.takeIf { it.isFile }
            if (markdown == null) {
                toast.value = "本地副本已丢失，无法重新保存，请重新解析"
                return@launch
            }
            val assets = task.assetsPath?.let(::File)
            val folder = container.publisher.folderFor(task.title)
            val result = withContext(Dispatchers.IO) {
                runCatching { container.publisher.publishResult(markdown, assets, folder) }
            }
            result.onSuccess { root ->
                container.taskModel.update(taskId, forcePersist = true) {
                    it.copy(publishedPath = root)
                }
                task.translatedPath?.let { path ->
                    val translated = File(path)
                    if (translated.isFile) {
                        withContext(Dispatchers.IO) {
                            runCatching { container.publisher.publishFile(translated, root) }
                        }
                    }
                }
                publication.value = PublicationState.OK
                toast.value = "已重新保存到 下载/Assey/$folder"
            }.onFailure {
                toast.value = "保存失败：${it.userMessage()}"
            }
        }
    }

    fun importUrl(url: String, options: ParseOptions = defaultOptions()) {
        val trimmed = url.trim()
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            toast.value = "请填写以 http:// 或 https:// 开头的 PDF 链接"
            return
        }
        // 同一个链接重复提交没有意义，直接打开已有任务
        container.taskModel.tasks.value.firstOrNull {
            it.sourceKind == SourceKind.REMOTE_URL &&
                it.remoteUrl == trimmed &&
                it.status != TaskStatus.FAILED &&
                it.status != TaskStatus.CANCELED
        }?.let { existing ->
            toast.value = "该链接已在任务列表中，未重复解析"
            openTask(existing.id)
            return
        }
        scope.launch {
            val rawName = trimmed.substringAfterLast('/').substringBefore('?').ifBlank { "remote.pdf" }
            val title = container.intake.normalizeName(rawName, "application/pdf")
            val record = TaskRecord(
                id = UUID.randomUUID().toString(),
                title = title,
                sourceKind = SourceKind.REMOTE_URL,
                remoteUrl = trimmed,
                options = options,
                status = TaskStatus.DRAFT,
                autoTranslate = settings.value.autoTranslate && settings.value.translatorReady
            )
            container.taskModel.add(record)
            route.value = "task/${record.id}"
            runCatching { TaskService.startParse(container.appContext, record.id) }
                .onFailure { toast.value = "启动解析失败：${it.userMessage()}" }
        }
    }

    fun cancel(taskId: String) {
        container.cancelTask(taskId)
    }

    fun retry(taskId: String) {
        runCatching { container.retryTask(taskId) }
            .onFailure { toast.value = "重试失败：${it.userMessage()}" }
    }

    fun retranslate(taskId: String) {
        val settings = container.settings.snapshot()
        if (!settings.translatorReady) {
            toast.value = "翻译服务未配置：请到设置页填写 Base URL 与模型名"
            return
        }
        runCatching { TaskService.startTranslate(container.appContext, taskId) }
            .onFailure { toast.value = "启动翻译失败：${it.userMessage()}" }
    }

    fun delete(taskId: String) {
        container.deleteTask(taskId)
        route.value = "home"
    }

    fun exportMarkdown(taskId: String, translated: Boolean) {
        scope.launch {
            val task = container.taskModel.get(taskId) ?: return@launch
            try {
                val name = withContext(Dispatchers.IO) {
                    container.exporter.exportMarkdown(task, translated)
                }
                toast.value = "已保存到 下载/Assey/$name"
            } catch (e: Throwable) {
                toast.value = "导出失败：${e.userMessage()}"
            }
        }
    }

    fun exportZip(taskId: String) {
        scope.launch {
            val task = container.taskModel.get(taskId) ?: return@launch
            try {
                val name = withContext(Dispatchers.IO) { container.exporter.exportZip(task) }
                toast.value = "已保存到 下载/Assey/$name"
            } catch (e: Throwable) {
                toast.value = "导出失败：${e.userMessage()}"
            }
        }
    }

    fun shareMarkdown(taskId: String, translated: Boolean) {
        val task = container.taskModel.get(taskId) ?: return
        runCatching { container.exporter.shareMarkdown(task, translated) }
            .onFailure { toast.value = "分享失败：${it.userMessage()}" }
    }

    fun shareZip(taskId: String) {
        val task = container.taskModel.get(taskId) ?: return
        runCatching { container.exporter.shareZip(task) }
            .onFailure { toast.value = "分享失败：${it.userMessage()}" }
    }

    fun updateSettings(block: (Settings) -> Settings) {
        container.settings.update(block)
    }

    fun testToken(rawToken: String) {
        scope.launch {
            busy.value = true
            testResult.value = null
            val token = SettingsStore.sanitizeToken(rawToken)
            // 读取响应体是阻塞网络 IO，必须切到 IO 线程
            val result = withContext(Dispatchers.IO) { container.tokenChecker.check(token) }
            testResult.value = result.fold(
                onSuccess = { "Token 有效，可以使用精准解析 ✅" },
                onFailure = { "Token 校验失败：${it.userMessage()}" }
            )
            busy.value = false
        }
    }

    fun testTranslator(baseUrl: String, model: String, apiKey: String) {
        scope.launch {
            busy.value = true
            testResult.value = null
            try {
                val translator = container.translatorFactory.create(baseUrl, model, apiKey)
                val sample = "The quick brown fox jumps over the lazy dog."
                val output = withContext(Dispatchers.IO) {
                    withTimeout(90_000) {
                        translator.translate(sample, "中文") { _, _ -> }
                    }
                }
                testResult.value = "翻译服务可用 ✅ 示例：$output"
            } catch (e: Throwable) {
                testResult.value = "翻译服务不可用：${e.userMessage()}"
            } finally {
                busy.value = false
            }
        }
    }
}

fun Settings.toParseOptions(): ParseOptions = ParseOptions(
    model = defaultModel,
    pageRanges = "",
    isOcr = isOcr,
    enableFormula = enableFormula,
    enableTable = enableTable,
    language = defaultLanguage
)

/** 单次导入的结果，批量导入靠它汇总提示。 */
private sealed interface ImportResult {
    data class Imported(val taskId: String) : ImportResult
    data class Duplicate(val message: String, val taskId: String) : ImportResult
    data class Failed(val message: String) : ImportResult
}

/** 完整性校验只看这一个文件：有 full.md 就说明结果目录还在。 */
private const val FULL_MARKDOWN = "full.md"
