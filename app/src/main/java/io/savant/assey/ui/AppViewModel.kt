package io.savant.assey.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.savant.assey.BuildConfig
import io.savant.assey.R
import io.savant.assey.core.newId
import io.savant.assey.core.nowMillis
import io.savant.assey.core.userMessage
import io.savant.assey.data.TaskActions
import io.savant.assey.data.export.ResultPublisher
import io.savant.assey.data.export.Exporter
import io.savant.assey.data.files.FileIntake
import io.savant.assey.data.model.TaskModel
import io.savant.assey.data.store.SettingsStore
import io.savant.assey.data.update.AppUpdate
import io.savant.assey.data.update.UpdateChecker
import io.savant.assey.domain.ParseOptions
import io.savant.assey.domain.Settings
import io.savant.assey.domain.SourceKind
import io.savant.assey.domain.TaskRecord
import io.savant.assey.domain.TaskStatus
import io.savant.assey.service.TaskService
import io.savant.assey.ui.home.HomeIntent
import io.savant.assey.ui.home.HomeUiState
import io.savant.assey.ui.home.ImportOptionsDraft
import io.savant.assey.ui.home.PendingFile
import io.savant.assey.ui.tasks.TaskIntent
import io.savant.assey.ui.tasks.TaskUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds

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
 * 一次性的导航意图。
 *
 * 导航本身归 NavController 管，ViewModel 只负责说「该去哪儿」——
 * 用 Channel 而不是 StateFlow，是因为「返回」这类事件不该在重组时被重复消费。
 */
sealed interface NavTarget {
    data class Task(val id: String) : NavTarget
    data object Home : NavTarget
    data object Settings : NavTarget
    data object Chat : NavTarget
    data object Back : NavTarget
}

/** 新版本提示框上的两个动作。 */
enum class UpdateIntent {
    /** 去 GitHub release 页面下载。 */
    Open,

    /** 以后再说：关掉就行，下一个版本发布前不再提。 */
    Dismiss
}

/**
 * 首页 / 任务页 / 设置页共用的 ViewModel。
 *
 * 只持有 UI 状态与事件，真正的重活在 TaskRunner + 前台服务里；业务数据本身都在
 * 单例的 StateFlow 中，所以旋转屏幕、进程内重建都不会丢进度。
 */
@HiltViewModel
class AppViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsStore: SettingsStore,
    private val taskModel: TaskModel,
    private val intake: FileIntake,
    private val exporter: Exporter,
    private val publisher: ResultPublisher,
    private val taskActions: TaskActions,
    private val updateChecker: UpdateChecker
) : ViewModel() {

    val settings: StateFlow<Settings> = settingsStore.state
    val tasks: StateFlow<List<TaskRecord>> = taskModel.tasks

    private val _navigation = Channel<NavTarget>(Channel.BUFFERED)
    val navigation: Flow<NavTarget> = _navigation.receiveAsFlow()

    private val _toast = MutableStateFlow<String?>(null)
    val toast: StateFlow<String?> = _toast.asStateFlow()

    /** 首页导入面板的草稿；初始值取当前设置，保证「默认选项」与设置页一致。 */
    private val _home = MutableStateFlow(
        HomeUiState(options = ImportOptionsDraft.from(settingsStore.snapshot()))
    )
    val home: StateFlow<HomeUiState> = _home.asStateFlow()

    private val _publication = MutableStateFlow(PublicationState.NOT_PUBLISHED)

    /** 任务页的「当前任务 + 页内开关」；同时只有一个任务页在前台，一份状态就够。 */
    private val _taskScreen = MutableStateFlow(TaskScreenLocal())

    val task: StateFlow<TaskUiState> =
        combine(taskModel.tasks, _taskScreen, _publication) { tasks, local, publication ->
            val record = local.taskId?.let { id -> tasks.firstOrNull { it.id == id } }
            TaskUiState(
                task = record,
                // 译文没了就退回原文，界面不用再拿 LaunchedEffect 纠正 tab
                tab = if (record?.translatedPath != null) local.tab else 0,
                confirmDelete = local.confirmDelete,
                publication = publication
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TaskUiState())

    /** 有更新时交给根组件弹一次提示；用户点掉后置空。 */
    private val _update = MutableStateFlow<AppUpdate?>(null)
    val update: StateFlow<AppUpdate?> = _update.asStateFlow()

    /** 冷启动只跑一次：清理孤儿目录 + 续上被系统打断的任务 + 问一次有没有新版。 */
    init {
        taskActions.recoverInterrupted()
        checkForUpdate()
    }

    /**
     * 查一次 GitHub Release。全部失败路径都静默——没网、被墙、限流都只是「没有更新」。
     * 同一个版本只弹一次，靠 [UpdateChecker.shouldPrompt] 挡住。
     */
    private fun checkForUpdate() {
        viewModelScope.launch {
            val latest = updateChecker.latest(BuildConfig.VERSION_NAME) ?: return@launch
            if (!updateChecker.shouldPrompt(latest.version)) return@launch
            // 弹出前就记账：进程被杀掉也不会下次再弹一遍
            updateChecker.markPrompted(latest.version)
            _update.value = latest
        }
    }

    fun onUpdateIntent(intent: UpdateIntent) {
        val target = _update.value
        _update.value = null
        if (intent == UpdateIntent.Open && target != null) {
            runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(target.url))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }.onFailure {
                _toast.value = context.getString(R.string.toast_no_browser, target.url)
            }
        }
    }

    /**
     * 明确等启动恢复跑完。Activity 处理外部 Intent 之前调用它，
     * 免得「从通知点进来」的任务在被接管之前先被误判为中断。
     */
    fun ensureStarted() {
        taskActions.recoverInterrupted()
    }

    fun openTask(id: String) {
        // 先把任务页绑到目标任务上：导航完成的第一帧就能渲染，不会闪一下「任务不存在」
        _taskScreen.value = TaskScreenLocal(taskId = id)
        navigate(NavTarget.Task(id))
    }

    fun openSettings() {
        navigate(NavTarget.Settings)
    }

    fun openChat() {
        navigate(NavTarget.Chat)
    }

    /** 底栏回首页：和「删掉当前任务后落回列表」走同一个目的地。 */
    fun goHome() {
        navigate(NavTarget.Home)
    }

    fun back() {
        navigate(NavTarget.Back)
    }

    fun consumeToast() {
        _toast.value = null
    }

    /**
     * 首页的全部动作：改草稿、拉起面板、导入、导航。
     *
     * 首页没有自己的 ViewModel——导入要建任务、要跳转，本来就是这个 ViewModel 的职责；
     * 界面因此只认一份 [HomeUiState]。
     */
    fun onHomeIntent(intent: HomeIntent) {
        val language = settingsStore.snapshot().defaultLanguage
        when (intent) {
            is HomeIntent.UrlChanged -> _home.update { it.copy(url = intent.value) }
            HomeIntent.OpenSheet -> _home.update { it.copy(sheetOpen = true) }
            HomeIntent.CloseSheet -> _home.update { it.copy(sheetOpen = false) }
            HomeIntent.ToggleAdvanced -> _home.update { it.copy(advancedOpen = !it.advancedOpen) }

            is HomeIntent.ModelChanged -> editOptions { it.copy(model = intent.value) }
            is HomeIntent.PageRangesChanged -> editOptions { it.copy(pageRanges = intent.value) }
            is HomeIntent.OcrChanged -> editOptions { it.copy(isOcr = intent.value) }
            is HomeIntent.FormulaChanged -> editOptions { it.copy(enableFormula = intent.value) }
            is HomeIntent.TableChanged -> editOptions { it.copy(enableTable = intent.value) }

            is HomeIntent.AddFiles -> addFiles(intent.uris)
            is HomeIntent.RemovePending ->
                _home.update { it.copy(pending = it.pending.filterNot { f -> f.uri == intent.uri }) }

            HomeIntent.ClearPending -> _home.update { it.copy(pending = emptyList()) }
            HomeIntent.StartPending -> startPending()

            HomeIntent.SubmitUrl -> {
                val current = _home.value
                _home.update { it.copy(url = "", sheetOpen = false) }
                importUrl(current.url, current.options.toParseOptions(language))
            }

            is HomeIntent.OpenTask -> openTask(intent.id)

            is HomeIntent.ShowActions -> _home.update { it.copy(actionTaskId = intent.taskId) }
            HomeIntent.DismissActions -> _home.update { it.copy(actionTaskId = null) }

            HomeIntent.StartRename -> {
                val id = _home.value.actionTaskId ?: return
                val title = taskModel.get(id)?.title ?: return
                _home.update {
                    it.copy(actionTaskId = null, renameTaskId = id, renameDraft = title)
                }
            }

            is HomeIntent.RenameDraftChanged ->
                _home.update { it.copy(renameDraft = intent.value) }

            HomeIntent.ConfirmRename -> confirmRename()
            HomeIntent.CancelRename -> _home.update { it.copy(renameTaskId = null, renameDraft = "") }

            is HomeIntent.RequestDelete -> {
                val id = intent.taskId ?: _home.value.actionTaskId ?: return
                _home.update { it.copy(actionTaskId = null, deleteTaskId = id) }
            }

            HomeIntent.ConfirmDelete -> {
                val id = _home.value.deleteTaskId
                _home.update { it.copy(deleteTaskId = null) }
                if (id != null) deleteFromHome(id)
            }

            HomeIntent.DismissDelete -> _home.update { it.copy(deleteTaskId = null) }
        }
    }

    private fun confirmRename() {
        val state = _home.value
        val id = state.renameTaskId ?: return
        val result = taskActions.rename(id, state.renameDraft)
        _home.update { it.copy(renameTaskId = null, renameDraft = "") }
        if (result == null) {
            _toast.value = context.getString(R.string.toast_rename_missing)
            return
        }
        if (result.unchanged) return
        _toast.value = when {
            result.folderMoved -> context.getString(R.string.toast_rename_moved, result.title)
            taskModel.get(id)?.publishedPath != null ->
                context.getString(R.string.toast_rename_stuck, result.title)

            else -> context.getString(R.string.toast_renamed, result.title)
        }
    }

    /** 首页直接删任务：就停在这一页，不导航。 */
    private fun deleteFromHome(taskId: String) {
        taskActions.delete(taskId)
        _toast.value = context.getString(R.string.toast_deleted)
    }

    private inline fun editOptions(block: (ImportOptionsDraft) -> ImportOptionsDraft) {
        _home.update { it.copy(options = block(it.options)) }
    }

    /**
     * 任务页的全部动作。
     *
     * [TaskIntent.Enter] 进来时顺手做一次结果完整性校验——结果在公共下载区，
     * 用户可能已经挪走，每次进入都要重新确认。
     */
    fun onTaskIntent(intent: TaskIntent) {
        val taskId = _taskScreen.value.taskId
        when (intent) {
            is TaskIntent.Enter -> {
                _taskScreen.value = TaskScreenLocal(taskId = intent.taskId)
                verifyPublication(intent.taskId)
            }

            TaskIntent.Back -> back()
            TaskIntent.OpenSettings -> openSettings()

            is TaskIntent.SelectTab -> _taskScreen.update { it.copy(tab = intent.index) }
            TaskIntent.RequestDelete -> _taskScreen.update { it.copy(confirmDelete = true) }
            TaskIntent.DismissDelete -> _taskScreen.update { it.copy(confirmDelete = false) }
            TaskIntent.Delete -> {
                _taskScreen.update { it.copy(confirmDelete = false) }
                taskId?.let(::delete)
            }

            TaskIntent.CancelTask -> taskId?.let(::cancel)
            TaskIntent.Retry -> taskId?.let(::retry)
            TaskIntent.Retranslate -> taskId?.let(::retranslate)
            TaskIntent.Republish -> taskId?.let(::republish)

            // tab 为 1 只可能发生在有译文的任务上（UiState 里已经归一化过）
            TaskIntent.ExportMarkdown ->
                taskId?.let { exportMarkdown(it, _taskScreen.value.tab == 1) }

            TaskIntent.ExportZip -> taskId?.let(::exportZip)
            TaskIntent.ShareMarkdown ->
                taskId?.let { shareMarkdown(it, _taskScreen.value.tab == 1) }

            TaskIntent.ShareZip -> taskId?.let(::shareZip)
        }
    }

    fun defaultOptions(): ParseOptions = settings.value.toParseOptions()

    fun importUri(uri: Uri, options: ParseOptions = defaultOptions()) =
        importUris(listOf(uri), options)

    /**
     * 单文件直通（外部「用 Assey 打开」入口）：建任务 → 入队 → 打开任务页。
     *
     * 首页的多选不走这里，而是先落到待上传列表，让用户看清都有哪些文件再开始。
     */
    fun importUris(uris: List<Uri>, options: ParseOptions = defaultOptions()) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val files = withContext(Dispatchers.IO) {
                uris.distinctBy { it.toString() }.map { inspect(it) }
            }
            val (ready, rejected) = files.partition { it.ready }
            if (ready.isEmpty()) {
                _toast.value =
                    rejected.firstOrNull()?.problem ?: context.getString(R.string.toast_nothing_importable)
                return@launch
            }
            // 建任务要连写 N 次 tasks.json，放主线程会卡顿
            val ids = withContext(Dispatchers.IO) { submit(ready, options) }
            _toast.value = if (rejected.isEmpty()) {
                null
            } else {
                context.getString(R.string.toast_import_partial, ids.size, rejected.size)
            }
            ids.lastOrNull()?.let { navigate(NavTarget.Task(it)) }
        }
    }

    /**
     * 选择器返回的文件先进「待上传列表」：名字、大小、能不能传都在这里算好。
     *
     * 不直接建任务，是因为一次选十几个文件时用户需要先看到列表、剔掉不满意的，
     * 也不想让「格式不支持」这种问题等到传完才报。
     */
    private fun addFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        _home.update { it.copy(sheetOpen = true, resolvingFiles = true) }
        viewModelScope.launch {
            val inspected = withContext(Dispatchers.IO) {
                uris.distinctBy { it.toString() }.map { inspect(it) }
            }
            _home.update { state ->
                val seen = state.pending.map { it.dedupeKey }.toMutableSet()
                val fresh = inspected.filter { seen.add(it.dedupeKey) }
                state.copy(pending = state.pending + fresh, resolvingFiles = false)
            }
        }
    }

    /** 列表里能传的那些一次性建任务、入队；有问题的留在列表里让用户自己删。 */
    private fun startPending() {
        val state = _home.value
        val ready = state.readyPending
        if (ready.isEmpty()) return
        val skipped = state.pending.size - ready.size
        _home.update { it.copy(pending = emptyList(), sheetOpen = false) }
        viewModelScope.launch {
            val options = state.options.toParseOptions(settingsStore.snapshot().defaultLanguage)
            val ids = withContext(Dispatchers.IO) { submit(ready, options) }
            _toast.value = buildString {
                append(context.getString(R.string.toast_pending_added, ids.size))
                if (skipped > 0) append(context.getString(R.string.toast_pending_skipped, skipped))
            }
        }
    }

    /**
     * 建任务并逐个投递给前台服务。
     *
     * 服务端一次只跑一个（它会自己排队），但这里必须把每一个都投出去——
     * 早先的做法是「新任务来了就取消上一个」，多选时前面几个会被判成已取消。
     *
     * @return 新建任务的 id，顺序与入参一致。
     */
    private fun submit(files: List<PendingFile>, options: ParseOptions): List<String> {
        val current = settingsStore.snapshot()
        val now = nowMillis()
        return files.mapIndexed { index, file ->
            val record = TaskRecord(
                id = newId(),
                title = file.name,
                sourceKind = SourceKind.LOCAL_FILE,
                sourceUri = file.uriString,
                sizeBytes = file.sizeBytes,
                options = options,
                status = TaskStatus.QUEUED,
                // 队列态的展示文案由状态名按 locale 解析，阶段留空
                stageLabel = "",
                autoTranslate = current.autoTranslate && current.translatorReady,
                createdAt =now - index.seconds
            )
            taskModel.add(record)
            runCatching { TaskService.startParse(context, record.id) }
                .onFailure { error ->
                    taskModel.update(record.id, forcePersist = true) {
                        it.copy(
                            status = TaskStatus.FAILED,
                            stageLabel = context.getString(R.string.stage_start_failed),
                            errorMessage = error.userMessage()
                        )
                    }
                }
            record.id
        }
    }

    /** 读名字、MIME、大小，顺便判定能不能传——判定结果直接写进列表行。 */
    private suspend fun inspect(uri: Uri): PendingFile {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        val name = withContext(Dispatchers.IO) { intake.displayName(uri) }
        val mime = withContext(Dispatchers.IO) {
            runCatching { context.contentResolver.getType(uri) }.getOrNull()
        }
        val size = withContext(Dispatchers.IO) { runCatching { intake.sizeOf(uri) }.getOrNull() }
        val title = intake.normalizeName(name, mime)
        val problem = when {
            !FileIntake.isSupported(name, mime) ->
                context.getString(R.string.problem_unsupported, FileIntake.SUPPORTED_FORMATS_HINT)

            duplicateOf(uri, title, size) != null ->
                context.getString(R.string.problem_duplicate)

            else -> null
        }
        return PendingFile(
            uriString = uri.toString(),
            name = title,
            sizeBytes = size ?: 0L,
            problem = problem
        )
    }

    /**
     * 判定「同一个文件」：先看文档 URI（同一份文件再选一次通常是同一个 URI），
     * 再看文件名+大小。失败/取消的任务不算重复——用户可能就是想重来一次。
     */
    private fun duplicateOf(uri: Uri, title: String, size: Long?): TaskRecord? =
        taskModel.tasks.value.firstOrNull { task ->
            if (task.sourceKind != SourceKind.LOCAL_FILE) return@firstOrNull false
            if (task.status == TaskStatus.FAILED || task.status == TaskStatus.CANCELED) {
                return@firstOrNull false
            }
            if (task.sourceUri == uri.toString()) return@firstOrNull true
            if (!task.title.equals(title, ignoreCase = true)) return@firstOrNull false
            size == null || size <= 0L || task.sizeBytes == size
        }

    /**
     * 打开任务页时校验一次：结果在公共下载区，用户可能已经挪走或删掉。
     * 由 NavHost 的目的地在进入时调用，从其他页面返回也会重新确认。
     */
    fun verifyPublication(taskId: String) {
        val task = taskModel.get(taskId)
        val root = task?.publishedPath
        if (task == null || task.status != TaskStatus.DONE || root == null) {
            _publication.value = PublicationState.NOT_PUBLISHED
            return
        }
        _publication.value = PublicationState.CHECKING
        viewModelScope.launch {
            val exists = withContext(Dispatchers.IO) {
                publisher.exists(root, FULL_MARKDOWN)
            }
            _publication.value = if (exists) PublicationState.OK else PublicationState.MISSING
        }
    }

    /** 下载目录里的结果没了：用私有副本重新发布一份。 */
    fun republish(taskId: String) {
        viewModelScope.launch {
            val task = taskModel.get(taskId) ?: return@launch
            val markdown = task.markdownPath?.let(::File)?.takeIf { it.isFile }
            if (markdown == null) {
                _toast.value = context.getString(R.string.toast_local_copy_lost)
                return@launch
            }
            val assets = task.assetsPath?.let(::File)
            val folder = publisher.folderFor(task.title)
            val result = withContext(Dispatchers.IO) {
                runCatching { publisher.publishResult(markdown, assets, folder) }
            }
            result.onSuccess { root ->
                taskModel.update(taskId, forcePersist = true) {
                    it.copy(publishedPath = root)
                }
                task.translatedPath?.let { path ->
                    val translated = File(path)
                    if (translated.isFile) {
                        withContext(Dispatchers.IO) {
                            runCatching { publisher.publishFile(translated, root) }
                        }
                    }
                }
                _publication.value = PublicationState.OK
                _toast.value = context.getString(R.string.toast_resaved, folder)
            }.onFailure {
                _toast.value = context.getString(R.string.toast_save_failed, it.userMessage())
            }
        }
    }

    fun importUrl(url: String, options: ParseOptions = defaultOptions()) {
        val trimmed = url.trim()
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            _toast.value = context.getString(R.string.toast_bad_url)
            return
        }
        // 同一个链接重复提交没有意义，直接打开已有任务
        taskModel.tasks.value.firstOrNull {
            it.sourceKind == SourceKind.REMOTE_URL &&
                it.remoteUrl == trimmed &&
                it.status != TaskStatus.FAILED &&
                it.status != TaskStatus.CANCELED
        }?.let { existing ->
            _toast.value = context.getString(R.string.toast_url_duplicate)
            openTask(existing.id)
            return
        }
        viewModelScope.launch {
            val rawName = trimmed.substringAfterLast('/').substringBefore('?').ifBlank { "remote.pdf" }
            val title = intake.normalizeName(rawName, "application/pdf")
            val record = TaskRecord(
                id = newId(),
                title = title,
                sourceKind = SourceKind.REMOTE_URL,
                remoteUrl = trimmed,
                options = options,
                status = TaskStatus.DRAFT,
                autoTranslate = settings.value.autoTranslate && settings.value.translatorReady
            )
            taskModel.add(record)
            navigate(NavTarget.Task(record.id))
            runCatching { TaskService.startParse(context, record.id) }
                .onFailure { _toast.value = context.getString(R.string.toast_start_parse_failed, it.userMessage()) }
        }
    }

    fun cancel(taskId: String) {
        taskActions.cancel(taskId)
    }

    fun retry(taskId: String) {
        runCatching { taskActions.retry(taskId) }
            .onFailure { _toast.value = context.getString(R.string.toast_retry_failed, it.userMessage()) }
    }

    fun retranslate(taskId: String) {
        val current = settingsStore.snapshot()
        if (!current.translatorReady) {
            _toast.value = context.getString(R.string.toast_translator_unconfigured)
            return
        }
        runCatching { TaskService.startTranslate(context, taskId) }
            .onFailure { _toast.value = context.getString(R.string.toast_start_translate_failed, it.userMessage()) }
    }

    /** 任务页的删除：删完回首页，页面本身已经不存在了。 */
    fun delete(taskId: String) {
        taskActions.delete(taskId)
        navigate(NavTarget.Home)
    }

    fun exportMarkdown(taskId: String, translated: Boolean) {
        viewModelScope.launch {
            val task = taskModel.get(taskId) ?: return@launch
            try {
                val name = withContext(Dispatchers.IO) {
                    exporter.exportMarkdown(task, translated)
                }
                _toast.value = context.getString(R.string.toast_saved_to, name)
            } catch (e: Throwable) {
                _toast.value = context.getString(R.string.toast_export_failed, e.userMessage())
            }
        }
    }

    fun exportZip(taskId: String) {
        viewModelScope.launch {
            val task = taskModel.get(taskId) ?: return@launch
            try {
                val name = withContext(Dispatchers.IO) { exporter.exportZip(task) }
                _toast.value = context.getString(R.string.toast_saved_to, name)
            } catch (e: Throwable) {
                _toast.value = context.getString(R.string.toast_export_failed, e.userMessage())
            }
        }
    }

    fun shareMarkdown(taskId: String, translated: Boolean) {
        val task = taskModel.get(taskId) ?: return
        runCatching { exporter.shareMarkdown(task, translated) }
            .onFailure { _toast.value = context.getString(R.string.toast_share_failed, it.userMessage()) }
    }

    fun shareZip(taskId: String) {
        val task = taskModel.get(taskId) ?: return
        runCatching { exporter.shareZip(task) }
            .onFailure { _toast.value = context.getString(R.string.toast_share_failed, it.userMessage()) }
    }

    private fun navigate(target: NavTarget) {
        _navigation.trySend(target)
    }

    private companion object {
        /** 完整性校验只看这一个文件：有 full.md 就说明结果目录还在。 */
        const val FULL_MARKDOWN = "full.md"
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

/** 任务页里与任务本身无关的页内状态：看的是哪条、停在哪个 tab、删除确认框开着没有。 */
private data class TaskScreenLocal(
    val taskId: String? = null,
    val tab: Int = 0,
    val confirmDelete: Boolean = false
)
