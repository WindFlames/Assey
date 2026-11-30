package io.savant.assey.ui.home

import android.net.Uri
import io.savant.assey.domain.MineruModel
import io.savant.assey.domain.ParseOptions
import io.savant.assey.domain.Settings

/**
 * 导入面板里的解析选项草稿。
 *
 * 和 [ParseOptions] 的区别：这里没有语言字段——语言跟着设置页的默认值走，
 * 首页不重复暴露，免得用户在两处改同一个东西。
 */
data class ImportOptionsDraft(
    val model: MineruModel = MineruModel.DEFAULT,
    val pageRanges: String = "",
    val isOcr: Boolean = false,
    val enableFormula: Boolean = true,
    val enableTable: Boolean = true
) {
    fun toParseOptions(language: String): ParseOptions = ParseOptions(
        model = model,
        pageRanges = pageRanges,
        isOcr = isOcr,
        enableFormula = enableFormula,
        enableTable = enableTable,
        language = language
    )

    /** 一句话概括，收起状态下也能看到当前选项。 */
    val summary: String
        get() = "默认：${model.label} · 公式${if (enableFormula) "开" else "关"}" +
            " · 表格${if (enableTable) "开" else "关"}"

    companion object {
        fun from(settings: Settings): ImportOptionsDraft = ImportOptionsDraft(
            model = settings.defaultModel,
            isOcr = settings.isOcr,
            enableFormula = settings.enableFormula,
            enableTable = settings.enableTable
        )
    }
}

/**
 * 首页状态：底部导入面板的所有输入、面板展开状态，以及任务卡片的操作弹层。
 *
 * 任务列表与设置不在这里——它们属于 AppViewModel 里的跨页数据，首页只读。
 *
 * 「哪张卡片正在被操作」放在这里而不是组合函数的 remember 里：旋转屏幕或从任务页
 * 返回时，重命名对话框和删除确认不会莫名消失。
 */
data class HomeUiState(
    val url: String = "",
    val sheetOpen: Boolean = false,
    val advancedOpen: Boolean = false,
    val options: ImportOptionsDraft = ImportOptionsDraft(),
    /** 长按卡片后弹出的操作表所指向的任务。 */
    val actionTaskId: String? = null,
    /** 正在重命名的任务与草稿；[renameTaskId] 为 null 表示没在改名。 */
    val renameTaskId: String? = null,
    val renameDraft: String = "",
    /** 待确认删除的任务。 */
    val deleteTaskId: String? = null
) {
    val canSubmitUrl: Boolean get() = url.isNotBlank()

    val renaming: Boolean get() = renameTaskId != null

    /** 空名字不让确认，避免标题被改成一片空白。 */
    val canConfirmRename: Boolean
        get() = renameTaskId != null && renameDraft.isNotBlank()
}

/** 首页动作；导航也在里面，界面因此只需要一个 `onIntent`。 */
sealed interface HomeIntent {
    data class UrlChanged(val value: String) : HomeIntent
    data object OpenSheet : HomeIntent
    data object CloseSheet : HomeIntent
    data object ToggleAdvanced : HomeIntent

    data class ModelChanged(val value: MineruModel) : HomeIntent
    data class PageRangesChanged(val value: String) : HomeIntent
    data class OcrChanged(val value: Boolean) : HomeIntent
    data class FormulaChanged(val value: Boolean) : HomeIntent
    data class TableChanged(val value: Boolean) : HomeIntent

    /** 选择器返回的文件，按当前选项入队。 */
    data class Import(val uris: List<Uri>) : HomeIntent
    data object SubmitUrl : HomeIntent

    data class OpenTask(val id: String) : HomeIntent
    data object OpenChat : HomeIntent
    data object OpenSettings : HomeIntent

    // 任务卡片：长按操作表 / 滑动删除 / 重命名
    data class ShowActions(val taskId: String) : HomeIntent
    data object DismissActions : HomeIntent
    data object StartRename : HomeIntent
    data class RenameDraftChanged(val value: String) : HomeIntent
    data object ConfirmRename : HomeIntent
    data object CancelRename : HomeIntent

    /** 请求删除（弹确认框）；[taskId] 为空时用操作表里选中的那一条。 */
    data class RequestDelete(val taskId: String? = null) : HomeIntent
    data object ConfirmDelete : HomeIntent
    data object DismissDelete : HomeIntent
}
