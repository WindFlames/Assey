package io.savant.assey.ui.tasks

import io.savant.assey.domain.TaskRecord
import io.savant.assey.ui.PublicationState

/**
 * 任务页状态。
 *
 * [task] 为 null 表示任务不存在或已被删除——界面据此显示「任务不存在」，
 * 不再自己从任务列表里捞。
 */
data class TaskUiState(
    val task: TaskRecord? = null,
    val tab: Int = 0,
    val confirmDelete: Boolean = false,
    val publication: PublicationState = PublicationState.NOT_PUBLISHED
) {
    val exists: Boolean get() = task != null

    /** 有译文才显示 tab；tab 的归一化在 ViewModel 里做，这里只做判断。 */
    val hasTranslation: Boolean get() = task?.translatedPath != null

    /** 当前是否在看译文（也决定导出/分享的是哪一份）。 */
    val translated: Boolean get() = tab == 1 && hasTranslation

    /** 当前要渲染的 Markdown 文件。 */
    val markdownPath: String?
        get() = if (translated) task?.translatedPath else task?.markdownPath
}

/** 任务页动作，导航也在里面。 */
sealed interface TaskIntent {
    /** 进入任务页：绑定任务并触发一次结果完整性校验。 */
    data class Enter(val taskId: String) : TaskIntent

    data class SelectTab(val index: Int) : TaskIntent

    data object RequestDelete : TaskIntent
    data object DismissDelete : TaskIntent
    data object Delete : TaskIntent

    data object CancelTask : TaskIntent
    data object Retry : TaskIntent
    data object Retranslate : TaskIntent
    data object Republish : TaskIntent

    data object ExportMarkdown : TaskIntent
    data object ExportZip : TaskIntent
    data object ShareMarkdown : TaskIntent
    data object ShareZip : TaskIntent

    data object OpenSettings : TaskIntent
    data object Back : TaskIntent
}
