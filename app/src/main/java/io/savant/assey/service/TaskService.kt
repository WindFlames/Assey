package io.savant.assey.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dagger.hilt.android.AndroidEntryPoint
import io.savant.assey.data.TaskRunner
import io.savant.assey.data.model.TaskModel
import io.savant.assey.domain.TaskStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 前台服务承载真正的解析/翻译流水线：
 *  - dataSync 类型，锁屏/切后台继续跑
 *  - 通知栏实时进度 + 取消
 *  - 进程被杀后由 TaskActions 重新拉起并续轮询
 *
 * 一次只跑一个任务，其余的排进 [queue] 逐个来。
 * 早期版本没有队列，多选导入时每来一个新的 start 就 cancel 掉上一个，
 * 于是只有最后一个能跑完、前面的全被判成「已取消」；文件根本没上传过，
 * 看起来就像「只有最后一个成功」。任务本身要串行：复制、解析、翻译都会写
 * tasks.json 与同一份任务目录，并发只会互相踩。
 */
@AndroidEntryPoint
class TaskService : Service() {

    @Inject
    lateinit var taskModel: TaskModel

    @Inject
    lateinit var runner: TaskRunner

    /** 真正干活的协程（IO）；服务销毁时统一取消。 */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * 队列泵与状态读写都跑在主线程，[queue] / [active] 因此不需要加锁：
     * onStartCommand 也在主线程，两边不会同时改。
     */
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val queue = ArrayDeque<PendingJob>()
    private var pump: Job? = null
    private var active: PendingJob? = null
    private var activeJob: Job? = null
    private var notifyJob: Job? = null
    private var foregroundStarted = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startNotificationLoop()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                cancelWork(intent.getStringExtra(EXTRA_TASK_ID))
                if (active == null && queue.isEmpty()) stopForegroundCompat()
                return START_NOT_STICKY
            }

            ACTION_START -> Unit
            else -> return START_NOT_STICKY
        }

        val taskId = intent.getStringExtra(EXTRA_TASK_ID) ?: run {
            stopSelf()
            return START_NOT_STICKY
        }
        val mode = runCatching {
            TaskRunner.Mode.valueOf(intent.getStringExtra(EXTRA_MODE) ?: TaskRunner.Mode.PARSE.name)
        }.getOrDefault(TaskRunner.Mode.PARSE)

        val task = taskModel.get(taskId)
        val notification = if (task != null) {
            Notifications.build(this, task, queued = queue.size)
        } else {
            Notifications.fallback(this, "Assey", "准备任务…")
        }
        try {
            ServiceCompat.startForeground(
                this,
                Notifications.NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
            foregroundStarted = true
        } catch (e: Exception) {
            // Android 12+ 后台启动前台服务受限：直接把任务标记为失败，避免静默卡死
            taskModel.update(taskId, forcePersist = true) {
                it.copy(
                    status = TaskStatus.FAILED,
                    stageLabel = "无法启动后台任务",
                    errorKind = "FOREGROUND",
                    errorMessage = "系统拒绝启动后台任务，请保持 App 在前台后重试"
                )
            }
            if (active == null && queue.isEmpty()) stopSelf()
            return START_NOT_STICKY
        }

        enqueue(PendingJob(taskId, mode))
        return START_NOT_STICKY
    }

    /** 入队；同一个任务（同模式）不重复排队，正在跑的也不会被再插一份。 */
    private fun enqueue(job: PendingJob) {
        if (active == job || queue.contains(job)) return
        queue.addLast(job)
        if (pump?.isActive != true) pump = mainScope.launch { drain() }
    }

    /** 逐个取队首执行：等一个跑完（或被取消）再启动下一个。 */
    private suspend fun drain() {
        while (true) {
            val next = queue.removeFirstOrNull() ?: break
            active = next
            val running = scope.launch { runner.run(next.taskId, next.mode) }
            activeJob = running
            // 队列里的任务此刻才开始复制，把「排队中」换成真实阶段由 runner 负责
            running.join()
            activeJob = null
            active = null
        }
        stopForegroundCompat()
    }

    /**
     * 取消：正在跑的直接掐协程（runner 会把任务标成已取消并清目录）；
     * 还在排队的直接摘出去——它从来没开始过，runner 永远不会碰它，
     * 得在这里补一次「已取消」，否则会一直停在排队中。
     */
    private fun cancelWork(taskId: String?) {
        val running = active
        if (taskId == null || running == null || running.taskId == taskId) {
            activeJob?.cancel()
        }
        if (taskId == null) {
            val dropped = queue.toList()
            queue.clear()
            dropped.forEach { markCanceled(it.taskId) }
            return
        }
        val dropped = queue.filter { it.taskId == taskId }
        if (dropped.isNotEmpty()) {
            queue.removeAll { it.taskId == taskId }
            dropped.forEach { markCanceled(it.taskId) }
        }
    }

    private fun markCanceled(taskId: String) {
        taskModel.update(taskId, forcePersist = true) {
            if (it.status != TaskStatus.QUEUED) {
                it
            } else {
                it.copy(
                    status = TaskStatus.CANCELED,
                    stageLabel = "已取消",
                    errorKind = null,
                    errorMessage = null
                )
            }
        }
    }

    /** 通知栏跟着当前任务走；一次订阅，服务存续期间一直有效。 */
    private fun startNotificationLoop() {
        if (notifyJob?.isActive == true) return
        notifyJob = mainScope.launch {
            var lastUpdate = 0L
            taskModel.tasks.collect { list ->
                val id = active?.taskId ?: return@collect
                val current = list.firstOrNull { it.id == id } ?: return@collect
                val now = System.currentTimeMillis()
                if (now - lastUpdate >= 500 || current.status.isTerminal) {
                    lastUpdate = now
                    Notifications.update(this@TaskService, current, queued = queue.size)
                }
            }
        }
    }

    private fun stopForegroundCompat() {
        runCatching {
            if (foregroundStarted) {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                foregroundStarted = false
            }
            Notifications.cancel(this)
        }
        stopSelf()
    }

    override fun onDestroy() {
        activeJob?.cancel()
        pump?.cancel()
        mainScope.cancel()
        scope.cancel()
        super.onDestroy()
    }

    /** 排队中的一项：任务 id + 做什么。同 id 不同模式算两件事（例如重试与翻译）。 */
    private data class PendingJob(val taskId: String, val mode: TaskRunner.Mode)

    companion object {
        const val ACTION_START = "io.savant.assey.action.START"
        const val ACTION_CANCEL = "io.savant.assey.action.CANCEL"
        const val EXTRA_TASK_ID = "task_id"
        const val EXTRA_MODE = "mode"

        fun startParse(context: Context, taskId: String) =
            start(context, taskId, TaskRunner.Mode.PARSE)

        fun startResume(context: Context, taskId: String) =
            start(context, taskId, TaskRunner.Mode.RESUME)

        fun startTranslate(context: Context, taskId: String) =
            start(context, taskId, TaskRunner.Mode.TRANSLATE)

        fun cancel(context: Context, taskId: String) {
            val intent = Intent(context, TaskService::class.java).apply {
                action = ACTION_CANCEL
                putExtra(EXTRA_TASK_ID, taskId)
            }
            // 取消不需要前台服务；直接投递到已运行的服务即可
            runCatching { context.startService(intent) }
        }

        private fun start(context: Context, taskId: String, mode: TaskRunner.Mode) {
            val intent = Intent(context, TaskService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_TASK_ID, taskId)
                putExtra(EXTRA_MODE, mode.name)
            }
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
