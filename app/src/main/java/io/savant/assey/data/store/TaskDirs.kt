package io.savant.assey.data.store

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 任务私有目录的布局：`filesDir/tasks/<taskId>/`。
 *
 * 单独抽出来，是为了让「任务目录在哪」只有一个答案 —— TaskRunner、TaskActions、
 * 启动清理都需要它，散在各处拼路径迟早会拼歪。
 */
@Singleton
class TaskDirs @Inject constructor(
    @ApplicationContext context: Context
) {
    private val root = File(context.filesDir, "tasks")

    fun root(): File = root

    fun of(taskId: String): File = File(root, taskId)
}
