package io.savant.assey.domain

import androidx.annotation.StringRes
import io.savant.assey.R
import io.savant.assey.core.nowMillis
import kotlinx.serialization.Serializable
import java.io.File
import kotlin.time.Instant

/** 解析后端选择。 */
enum class ParserKind(@StringRes val labelRes: Int) {
    AUTO(R.string.label_parser_auto),
    PRECISION(R.string.label_parser_precision),
    LITE(R.string.label_parser_lite)
}

enum class SourceKind { LOCAL_FILE, REMOTE_URL }

/**
 * MinerU 解析模型版本，对应请求体的 `model_version`。
 *  - [VLM]：多模态大模型，公式/表格/版式还原更好，官方默认
 *  - [PIPELINE]：传统管线，兼容性最好，输出结构最稳定
 *  - [HTML]：面向网页/HTML 类文档
 */
enum class MineruModel(val value: String, val label: String) {
    VLM("vlm", "VLM"),
    PIPELINE("pipeline", "Pipeline"),
    HTML("MinerU-HTML", "HTML");

    companion object {
        val DEFAULT = VLM

        /** 容错解析：本地旧数据、接口返回的未知取值统一回落到默认模型。 */
        fun fromValue(raw: String?): MineruModel {
            val key = raw?.trim().orEmpty()
            if (key.isEmpty()) return DEFAULT
            return entries.firstOrNull { it.value.equals(key, ignoreCase = true) } ?: DEFAULT
        }
    }
}

/**
 * 结果包下载方式。
 *  - BUILT_IN：App 内用 OkHttp 流式下载，进度在任务页与通知栏
 *  - EXTERNAL：交给系统 DownloadManager，通知栏可见，可切后台甚至退出 App
 */
enum class DownloadMode(@StringRes val labelRes: Int, @StringRes val descRes: Int) {
    BUILT_IN(R.string.label_download_builtin, R.string.desc_download_builtin),
    EXTERNAL(R.string.label_download_external, R.string.desc_download_external)
}

enum class TaskStatus(@StringRes val labelRes: Int) {
    /** 已入队、等着前面那个跑完。前台服务一次只跑一个任务，多选导入时其余的就停在这里。 */
    QUEUED(R.string.status_queued),
    DRAFT(R.string.status_draft),
    COPYING(R.string.status_copying),
    UPLOADING(R.string.status_uploading),
    PARSING(R.string.status_parsing),
    DOWNLOADING(R.string.status_downloading),
    EXTRACTING(R.string.status_extracting),
    TRANSLATING(R.string.status_translating),
    DONE(R.string.status_done),
    FAILED(R.string.status_failed),
    CANCELED(R.string.status_canceled);

    val isRunning: Boolean
        get() = this == QUEUED || this == DRAFT || this == COPYING || this == UPLOADING ||
            this == PARSING || this == DOWNLOADING || this == EXTRACTING || this == TRANSLATING

    val isTerminal: Boolean
        get() = this == DONE || this == FAILED || this == CANCELED
}

enum class TranslateStatus(@StringRes val labelRes: Int) {
    NONE(R.string.translate_none),
    RUNNING(R.string.status_translating),
    DONE(R.string.translate_done),
    FAILED(R.string.translate_failed)
}

/** 解析阶段（领域层，不暴露任何后端专有概念）。 */
enum class ParseStage {
    PREPARING,
    REQUESTING,
    UPLOADING,
    QUEUED,
    PARSING,
    DOWNLOADING,
    EXTRACTING,
    FINISHED
}

/** 解析选项。字段名即 tasks.json 里的键名，改名等于丢弃用户已有任务。 */
@Serializable
data class ParseOptions(
    /** 解析模型版本，按官方取值持久化（见 [MineruModelSerializer]） */
    @Serializable(with = MineruModelSerializer::class)
    val model: MineruModel = MineruModel.DEFAULT,
    /** 空串表示全部页码，格式如 1-10 或 2,4-6 */
    val pageRanges: String = "",
    val isOcr: Boolean = false,
    val enableFormula: Boolean = true,
    val enableTable: Boolean = true,
    val language: String = "ch"
)

data class ParseRequest(
    val localFile: File?,
    val url: String?,
    val options: ParseOptions,
    val fileName: String,
    val dataId: String
) {
    init {
        require((localFile == null) != (url == null)) { "localFile 与 url 必须二选一" }
    }
}

data class ParseProgress(
    val stage: ParseStage,
    val message: String = "",
    val pagesDone: Int = 0,
    val pagesTotal: Int = 0,
    val bytesDone: Long = 0L,
    val bytesTotal: Long = 0L,
    /**
     * 可用于进程重启后续跑的后端任务标识（MinerU 的 batch_id / task_id）。
     * 只有后端已经真正受理任务后才会非空。
     */
    val resumeToken: String? = null
)

data class ParseResult(
    val markdown: String,
    /** 图片等资源目录；无图后端为 null。Markdown 内的相对路径以此目录为根。 */
    val assetsDir: File?,
    val backendId: String
)

/**
 * 持久化在本地的一条任务记录。
 *
 * 序列化规则见 `domain/Serializers.kt`：枚举宁可回落也不抛异常，
 * 因为一条坏数据不该让「历史任务」整页消失。
 */
@Serializable
data class TaskRecord(
    /** 缺 id 的记录在读盘时会被丢掉；给默认值是为了让「一条坏记录」不至于让整份文件解析失败。 */
    val id: String = "",
    val title: String = "",
    @Serializable(with = SourceKindSerializer::class)
    val sourceKind: SourceKind = SourceKind.LOCAL_FILE,
    val sourceUri: String? = null,
    val remoteUrl: String? = null,
    val localPath: String? = null,
    val sizeBytes: Long = 0L,
    val backendId: String? = null,
    val backendName: String? = null,
    val options: ParseOptions = ParseOptions(),
    @Serializable(with = TaskStatusSerializer::class)
    val status: TaskStatus = TaskStatus.DRAFT,
    val stageLabel: String = "",
    val pagesDone: Int = 0,
    val pagesTotal: Int = 0,
    val bytesDone: Long = 0L,
    val bytesTotal: Long = 0L,
    val resumeToken: String? = null,
    val errorKind: String? = null,
    val errorMessage: String? = null,
    val markdownPath: String? = null,
    val assetsPath: String? = null,
    val translatedPath: String? = null,
    /**
     * 结果目录在公共下载区的位置，形如 `Download/Assey/论文A/`。
     * 结果放在 App 外面，用户（或清理软件）可能挪走，打开历史时靠它做完整性校验。
     */
    val publishedPath: String? = null,
    @Serializable(with = TranslateStatusSerializer::class)
    val translateStatus: TranslateStatus = TranslateStatus.NONE,
    val supportsImages: Boolean = true,
    val warning: String? = null,
    val autoTranslate: Boolean = false,
    // 时间戳仍按 epoch 毫秒落盘：老版本 tasks.json 就是这个形态，换成 ISO 字符串老文件就读不出来了
    @Serializable(with = InstantEpochMillisSerializer::class)
    val createdAt: Instant = nowMillis(),
    @Serializable(with = InstantEpochMillisSerializer::class)
    val updatedAt: Instant = nowMillis()
) {
    val isRunning: Boolean get() = status.isRunning

    /** 0f..1f，无法计算时为 null。 */
    val progressFraction: Float?
        get() = when {
            status == TaskStatus.UPLOADING && bytesTotal > 0 -> (bytesDone.toFloat() / bytesTotal).coerceIn(0f, 1f)
            status == TaskStatus.COPYING && bytesTotal > 0 -> (bytesDone.toFloat() / bytesTotal).coerceIn(0f, 1f)
            status == TaskStatus.DOWNLOADING && bytesTotal > 0 -> (bytesDone.toFloat() / bytesTotal).coerceIn(0f, 1f)
            pagesTotal > 0 -> (pagesDone.toFloat() / pagesTotal).coerceIn(0f, 1f)
            else -> null
        }

    /**
     * 展示状态。翻译中的任务优先显示「翻译中」而非解析阶段；
     * 其余在运行态显示阶段文案，阶段为空回落到状态名。
     *
     * 域层拿不到资源，两个文案由调用方按当前 locale 解析：
     * UI 用 stringResource(task.status.labelRes)，通知用 context.getString。
     */
    fun displayStatus(statusText: String, translatingText: String): String = when {
        status == TaskStatus.TRANSLATING -> translatingText
        stageLabel.isNotBlank() && status.isRunning -> stageLabel
        else -> statusText
    }
}

data class Settings(
    val mineruToken: String = "",
    val parserKind: ParserKind = ParserKind.AUTO,
    val downloadMode: DownloadMode = DownloadMode.BUILT_IN,
    val defaultModel: MineruModel = MineruModel.DEFAULT,
    val defaultLanguage: String = "ch",
    val isOcr: Boolean = false,
    val enableFormula: Boolean = true,
    val enableTable: Boolean = true,
    val autoTranslate: Boolean = false,
    /** 翻译服务地址：任意 OpenAI 兼容端点，不预设厂商默认值，留空即未配置。 */
    val translatorBaseUrl: String = "",
    /** 翻译模型名，由所填端点决定。 */
    val translatorModel: String = "",
    val translatorApiKey: String = "",
    /** 对话服务地址：任意 OpenAI 兼容端点或 Anthropic Messages 端点，留空即未配置。 */
    val chatBaseUrl: String = "",
    /** 对话模型名，由所填端点决定。 */
    val chatModel: String = "",
    /** 对话协议；AUTO 按地址猜，猜不准时手动指定。 */
    val chatProtocol: ChatProtocol = ChatProtocol.AUTO,
    /** 对话服务的 Key；留空则复用翻译服务的 Key。 */
    val chatApiKey: String = "",
    val chatSystemPrompt: String = DEFAULT_CHAT_PROMPT,
    /** 界面主题档位：跟随系统或手动指定深浅色。 */
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    /** 界面语言档位：跟随系统或固定中英文。 */
    val appLanguage: AppLanguage = AppLanguage.SYSTEM,
    /** 品牌配色档位：与 AsseyTheme 的三套 scheme 对应。 */
    val palette: AppPalette = AppPalette.VIOLET
) {
    /** 翻译服务是否已配置：端点地址与模型名都填了才算。 */
    val translatorReady: Boolean
        get() = translatorBaseUrl.isNotBlank() && translatorModel.isNotBlank()

    /** 对话服务是否可用：地址（可回退到翻译服务）与模型名都要有。 */
    val chatReady: Boolean
        get() = (chatBaseUrl.isNotBlank() || translatorBaseUrl.isNotBlank()) && chatModel.isNotBlank()

    companion object {
        /**
         * 轻量接口的硬限制（服务端 10MB / 20 页），超过就必须走精准。
         *
         * 本地不再对文件大小设上限：早期那个 20MB 是随手写的，精准接口本身能吃 200MB，
         * 一部带图的 PPT 很容易顶到线，卡在本地只会让人觉得「明明服务端支持却传不上去」。
         */
        const val LITE_MAX_FILE_BYTES = 10L * 1024 * 1024
        const val DEFAULT_CHAT_PROMPT =
            "你是一个严谨、简洁的中文助手。回答用 Markdown，代码块标注语言；不确定的地方直说不确定。"
    }
}
