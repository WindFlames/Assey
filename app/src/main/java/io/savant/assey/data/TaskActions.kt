package io.savant.assey.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import io.savant.assey.data.export.ResultPublisher
import io.savant.assey.data.model.TaskModel
import io.savant.assey.data.store.TaskDirs
import io.savant.assey.domain.TaskStatus
import io.savant.assey.domain.TranslateStatus
import io.savant.assey.service.TaskService
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 跨「任务目录 + 公共下载区 + 元数据」的复合操作。
 *
 * 这三份数据必须一起变：删任务要连目录和已发布的副本一起删，重试要清掉上一轮
 * 的产物，否则下载目录里会留着一份和任务状态对不上的旧内容。放在这里，
 * ViewModel 只管触发，不关心清理顺序。
 */
@Singleton
class TaskActions @Inject constructor(
    @ApplicationContext private val context: Context,
    private val tasks: TaskModel,
    private val dirs: TaskDirs,
    private val publisher: ResultPublisher
) {

    private var recovered = false

    /**
     * 冷启动：先清掉没人认领的任务目录，再把上次被系统打断的任务接上。
     *
     * 只在进程内执行一次 —— Activity 因旋转重建时不能把仍在跑的任务误判为中断。
     */
    @Synchronized
    fun recoverInterrupted() {
        if (recovered) return
        recovered = true

        // 清理已被裁剪或删除的任务目录，避免长期使用后占满存储
        runCatching {
            val known = tasks.tasks.value.map { it.id }.toSet()
            dirs.root().listFiles()?.forEach { dir ->
                if (dir.isDirectory && dir.name !in known) dir.deleteRecursively()
            }
        }

        tasks.running().forEach { task ->
            when (task.status) {
                TaskStatus.PARSING, TaskStatus.DOWNLOADING -> {
                    if (task.resumeToken != null && task.backendId != null) {
                        TaskService.startResume(context, task.id)
                    } else {
                        markInterrupted(task.id)
                    }
                }

                TaskStatus.TRANSLATING -> {
                    val markdown = task.markdownPath
                    if (markdown != null && java.io.File(markdown).isFile) {
                        TaskService.startTranslate(context, task.id)
                    } else {
                        markInterrupted(task.id)
                    }
                }

                else -> markInterrupted(task.id)
            }
        }
    }

    fun cancel(taskId: String) {
        TaskService.cancel(context, taskId)
    }

    fun delete(taskId: String) {
        val task = tasks.get(taskId)
        // 先请求停止正在跑的任务，再删除目录、公共下载区里的副本与元数据
        if (task?.isRunning == true) cancel(taskId)
        runCatching { dirs.of(taskId).deleteRecursively() }
        runCatching { publisher.delete(task?.publishedPath) }
        tasks.remove(taskId)
    }

    fun retry(taskId: String) {
        val task = tasks.get(taskId) ?: return
        runCatching { dirs.of(taskId).deleteRecursively() }
        // 旧的发布结果一并清掉，避免下载目录里留着一份与任务状态不符的旧内容
        runCatching { publisher.delete(task.publishedPath) }
        tasks.update(taskId, forcePersist = true) {
            it.copy(
                status = TaskStatus.DRAFT,
                stageLabel = "准备重新解析",
                resumeToken = null,
                markdownPath = null,
                assetsPath = null,
                translatedPath = null,
                publishedPath = null,
                translateStatus = TranslateStatus.NONE,
                errorKind = null,
                errorMessage = null,
                warning = null,
                pagesDone = 0,
                pagesTotal = 0,
                bytesDone = 0,
                bytesTotal = 0,
                localPath = null
            )
        }
        TaskService.startParse(context, taskId)
    }

    private fun markInterrupted(taskId: String) {
        tasks.update(taskId, forcePersist = true) {
            it.copy(
                status = TaskStatus.FAILED,
                stageLabel = "已中断",
                errorKind = "INTERRUPTED",
                errorMessage = "任务在后台被系统中断，请重新提交（已上传内容不会保留）"
            )
        }
    }
}
