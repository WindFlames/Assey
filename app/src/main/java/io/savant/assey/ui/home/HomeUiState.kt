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
 * 首页状态：底部导入面板的所有输入 + 面板本身的展开状态。
 *
 * 任务列表与设置不在这里——它们属于 AppViewModel 里的跨页数据，首页只读。
 */
data class HomeUiState(
    val url: String = "",
    val sheetOpen: Boolean = false,
    val advancedOpen: Boolean = false,
    val options: ImportOptionsDraft = ImportOptionsDraft()
) {
    val canSubmitUrl: Boolean get() = url.isNotBlank()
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
}
