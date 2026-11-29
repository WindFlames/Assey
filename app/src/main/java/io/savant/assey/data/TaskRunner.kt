package io.savant.assey.data

import android.net.Uri
import io.savant.assey.core.AppError
import io.savant.assey.core.errorKind
import io.savant.assey.core.userMessage
import io.savant.assey.data.export.ResultPublisher
import io.savant.assey.data.files.AssetShortener
import io.savant.assey.data.files.FileIntake
import io.savant.assey.data.model.TaskModel
import io.savant.assey.data.parser.ParserFactory
import io.savant.assey.data.store.SettingsStore
import io.savant.assey.data.store.TaskDirs
import io.savant.assey.data.translate.TranslatorFactory
import io.savant.assey.domain.ParseProgress
import io.savant.assey.domain.ParseRequest
import io.savant.assey.domain.ParseResult
import io.savant.assey.domain.ParseStage
import io.savant.assey.domain.Settings
import io.savant.assey.domain.SourceKind
import io.savant.assey.domain.TaskStatus
import io.savant.assey.domain.TranslateStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 任务流水线：复制 → 选后端 → 解析 → 落盘 → （可选）翻译。
 * 所有 UI 交互只通过 TaskModel 的状态变化体现。
 */
@Singleton
class TaskRunner @Inject constructor(
    private val tasks: TaskModel,
    private val dirs: TaskDirs,
    private val intake: FileIntake,
    private val parsers: ParserFactory,
    private val publisher: ResultPublisher,
    private val settingsStore: SettingsStore,
    private val translators: TranslatorFactory
) {

    enum class Mode { PARSE, RESUME, TRANSLATE }

    suspend fun run(taskId: String, mode: Mode) {
        try {
            when (mode) {
                Mode.PARSE -> parse(taskId)
                Mode.RESUME -> resume(taskId)
                Mode.TRANSLATE -> translate(taskId)
            }
        } catch (e: CancellationException) {
            onCancelled(taskId)
            throw e
        } catch (e: Throwable) {
            // 阻塞网络调用被取消时可能以 IOException 形式抛出，这里统一按取消处理
            if (!currentCoroutineContext().isActive) {
                onCancelled(taskId)
                throw CancellationException("任务已取消")
            }
            val task = tasks.get(taskId)
            val translationFailure = task?.markdownPath != null &&
                (mode == Mode.TRANSLATE ||
                    task.status == TaskStatus.TRANSLATING ||
                    task.translateStatus == TranslateStatus.RUNNING)
            if (translationFailure) {
                // 翻译失败不能把已解析的原文结果标记成整体失败
                tasks.update(taskId, forcePersist = true) {
                    it.copy(
                        status = TaskStatus.DONE,
                        stageLabel = "翻译失败",
                        translateStatus = TranslateStatus.FAILED,
                        errorKind = e.errorKind(),
                        errorMessage = e.userMessage()
                    )
                }
            } else {
                tasks.update(taskId, forcePersist = true) {
                    it.copy(
                        status = TaskStatus.FAILED,
                        stageLabel = "失败",
                        errorKind = e.errorKind(),
                        errorMessage = e.userMessage()
                    )
                }
            }
        }
    }

    private suspend fun parse(taskId: String) {
        val task = tasks.get(taskId) ?: return
        val settings = settingsStore.snapshot()
        val taskDir = dirs.of(taskId).apply { mkdirs() }

        var localFile: File? = null
        var size = task.sizeBytes

        if (task.sourceKind == SourceKind.LOCAL_FILE) {
            val uri = task.sourceUri?.let(Uri::parse)
                ?: throw AppError.InvalidInput("缺少本地文件信息，请重新选择文件")
            val fileName = intake.normalizeName(task.title, null)
            val dest = File(taskDir, "source-${task.id}-$fileName")
            tasks.update(taskId, forcePersist = true) {
                it.copy(status = TaskStatus.COPYING, stageLabel = "复制文件", errorMessage = null)
            }
            size = intake.copyTo(uri, dest, Settings.MAX_FILE_BYTES) { done, total ->
                tasks.update(taskId) {
                    it.copy(bytesDone = done, bytesTotal = if (total > 0) total else it.bytesTotal)
                }
            }
            localFile = dest
            tasks.update(taskId, forcePersist = true) {
                it.copy(localPath = dest.absolutePath, sizeBytes = size)
            }
        } else {
            val url = task.remoteUrl
            if (url.isNullOrBlank() || !(url.startsWith("http://") || url.startsWith("https://"))) {
                throw AppError.InvalidInput("请填写有效的 http/https PDF 链接")
            }
        }

        if (size > Settings.MAX_FILE_BYTES) {
            throw AppError.FileTooLarge("文件大小 ${size / 1024 / 1024}MB，超过 20MB 限制")
        }

        val selection = parsers.select(
            kind = settings.parserKind,
            sizeBytes = size,
            isUrl = task.sourceKind == SourceKind.REMOTE_URL
        )
        val parser = selection.parser

        tasks.update(taskId, forcePersist = true) {
            it.copy(
                backendId = parser.id,
                backendName = parsers.nameOf(parser),
                supportsImages = parser.supportsImages,
                warning = selection.warning,
                status = TaskStatus.UPLOADING,
                stageLabel = "准备上传",
                errorKind = null,
                errorMessage = null,
                bytesDone = 0
            )
        }

        val request = ParseRequest(
            localFile = localFile,
            url = if (localFile == null) task.remoteUrl else null,
            options = task.options,
            fileName = intake.normalizeName(task.title, null),
            dataId = task.id
        )

        val result = parser.parse(request) { progress -> applyProgress(taskId, progress) }
        finishParse(taskId, result, autoTranslate = task.autoTranslate)
    }

    private suspend fun resume(taskId: String) {
        val task = tasks.get(taskId) ?: return
        val parser = parsers.byId(task.backendId)
            ?: throw AppError.BackendError(message = "找不到原解析后端，请重新提交")
        val token = task.resumeToken
            ?: throw AppError.BackendError(message = "任务缺少恢复标识，请重新提交")

        tasks.update(taskId, forcePersist = true) {
            it.copy(status = TaskStatus.PARSING, stageLabel = "继续等待解析", errorMessage = null)
        }
        val result = parser.resume(token, task.id, task.options) { progress ->
            applyProgress(taskId, progress)
        }
        finishParse(taskId, result, autoTranslate = task.autoTranslate && task.translatedPath == null)
    }

    private suspend fun finishParse(taskId: String, result: ParseResult, autoTranslate: Boolean) {
        val task = tasks.get(taskId) ?: return
        val taskDir = dirs.of(taskId).apply { mkdirs() }
        val assetsDir = result.assetsDir
        val markdownFile = if (assetsDir != null) {
            File(assetsDir, "full.md")
        } else {
            File(taskDir, "full.md")
        }
        markdownFile.parentFile?.mkdirs()
        // 上游图片是 hash 长名，这里统一改成 0.jpg / 1.jpg 这类短序号并同步改写引用，
        // 必须在写 full.md 之前做，翻译产物才会继承短名。
        val markdown = AssetShortener.shorten(result.markdown, assetsDir)
        markdownFile.writeText(markdown)

        // 结果目录直接发布到「下载/Assey/<标题>/」：用户拿到的是能翻的正文与配图，
        // 不是一个还得自己解压的包。发布失败不影响阅读（私有副本还在），只记一条警告。
        var published: String? = null
        var publishWarning: String? = null
        try {
            published = publisher.publishResult(
                markdown = markdownFile,
                assetsDir = assetsDir,
                folder = publisher.folderFor(task.title)
            )
        } catch (e: Throwable) {
            publishWarning = "已解析，但保存到下载目录失败：${e.userMessage()}"
        }

        tasks.update(taskId, forcePersist = true) {
            it.copy(
                status = TaskStatus.DONE,
                stageLabel = "解析完成",
                markdownPath = markdownFile.absolutePath,
                assetsPath = assetsDir?.absolutePath,
                publishedPath = published,
                backendId = result.backendId,
                errorKind = null,
                errorMessage = null,
                warning = publishWarning ?: it.warning,
                bytesDone = it.bytesTotal
            )
        }

        if (autoTranslate && translators.isConfigured()) {
            try {
                translate(taskId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                tasks.update(taskId, forcePersist = true) {
                    it.copy(
                        status = TaskStatus.DONE,
                        translateStatus = TranslateStatus.FAILED,
                        stageLabel = "翻译失败",
                        errorKind = e.errorKind(),
                        errorMessage = e.userMessage()
                    )
                }
            }
        }
    }

    private suspend fun translate(taskId: String) {
        val task = tasks.get(taskId) ?: return
        val markdownPath = task.markdownPath
            ?: throw AppError.InvalidInput("还没有可翻译的 Markdown")
        val markdown = File(markdownPath).takeIf { it.isFile }?.readText()
            ?: throw AppError.StorageError("Markdown 文件已丢失，请重新解析")

        val translator = translators.create()
        tasks.update(taskId, forcePersist = true) {
            it.copy(
                status = TaskStatus.TRANSLATING,
                translateStatus = TranslateStatus.RUNNING,
                stageLabel = "翻译中",
                pagesDone = 0,
                pagesTotal = 0,
                errorKind = null,
                errorMessage = null
            )
        }

        val translated = translator.translate(markdown, "中文") { done, total ->
            tasks.update(taskId) {
                it.copy(
                    stageLabel = "翻译中 $done/$total",
                    pagesDone = done,
                    pagesTotal = total
                )
            }
        }

        currentCoroutineContext().ensureActive()
        val targetDir = task.assetsPath?.let(::File)
            ?: File(markdownPath).parentFile
            ?: dirs.of(taskId)
        val target = File(targetDir, "translated.md")
        target.writeText(translated)
        // 译文也补一份到下载目录，用户在文件管理器里看到的与 App 内是同一套内容
        task.publishedPath?.let { root ->
            runCatching { publisher.publishFile(target, root) }
        }

        tasks.update(taskId, forcePersist = true) {
            it.copy(
                status = TaskStatus.DONE,
                translateStatus = TranslateStatus.DONE,
                translatedPath = target.absolutePath,
                stageLabel = "翻译完成",
                pagesDone = it.pagesTotal,
                errorKind = null,
                errorMessage = null
            )
        }
    }

    private fun applyProgress(taskId: String, progress: ParseProgress) {
        val current = tasks.get(taskId) ?: return
        val status = when (progress.stage) {
            ParseStage.REQUESTING, ParseStage.PREPARING -> TaskStatus.UPLOADING
            ParseStage.UPLOADING -> TaskStatus.UPLOADING
            ParseStage.QUEUED, ParseStage.PARSING -> TaskStatus.PARSING
            ParseStage.DOWNLOADING -> TaskStatus.DOWNLOADING
            ParseStage.EXTRACTING -> TaskStatus.EXTRACTING
            ParseStage.FINISHED -> TaskStatus.DONE
        }
        val stageChanged = current.status != status
        val tokenChanged = progress.resumeToken != null && progress.resumeToken != current.resumeToken

        tasks.update(taskId, forcePersist = stageChanged || tokenChanged) {
            it.copy(
                status = status,
                stageLabel = progress.message.ifBlank { status.label },
                pagesDone = if (progress.pagesTotal > 0) progress.pagesDone else it.pagesDone,
                pagesTotal = if (progress.pagesTotal > 0) progress.pagesTotal else it.pagesTotal,
                bytesDone = if (progress.bytesTotal > 0) progress.bytesDone else it.bytesDone,
                bytesTotal = if (progress.bytesTotal > 0) progress.bytesTotal else it.bytesTotal,
                resumeToken = progress.resumeToken ?: it.resumeToken
            )
        }
    }

    private fun onCancelled(taskId: String) {
        val task = tasks.get(taskId)
        // 翻译阶段取消：保留已解析的 Markdown 与图片，只回退翻译状态
        val keepParsed = task != null &&
            task.markdownPath != null &&
            (task.status == TaskStatus.TRANSLATING || task.translateStatus == TranslateStatus.RUNNING)
        if (keepParsed) {
            tasks.update(taskId, forcePersist = true) {
                it.copy(
                    status = TaskStatus.DONE,
                    stageLabel = "翻译已取消",
                    translateStatus = TranslateStatus.NONE,
                    errorKind = null,
                    errorMessage = null
                )
            }
            return
        }

        val taskDir = dirs.of(taskId)
        runCatching { taskDir.deleteRecursively() }
        tasks.update(taskId, forcePersist = true) {
            it.copy(
                status = TaskStatus.CANCELED,
                stageLabel = "已取消",
                resumeToken = null,
                markdownPath = null,
                assetsPath = null,
                translatedPath = null,
                translateStatus = TranslateStatus.NONE,
                pagesDone = 0,
                pagesTotal = 0,
                bytesDone = 0,
                bytesTotal = 0,
                errorKind = null,
                errorMessage = null
            )
        }
    }
}
