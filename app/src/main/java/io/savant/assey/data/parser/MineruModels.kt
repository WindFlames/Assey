package io.savant.assey.data.parser

import io.savant.assey.core.net.asStringOrNull
import io.savant.assey.core.net.asTextOrNull
import io.savant.assey.domain.MineruModel
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * MinerU 接口的传输模型（DTO）与内部快照。
 *
 * 约定：
 *  - `@SerialName` 与官方文档字段严格一致，避免命名策略带来的歧义
 *  - 可选字段一律可空并提供默认值；`explicitNulls = false`，所以不填的参数不会出现在请求体里
 *  - 类型不稳定的字段用 [JsonElement] 承接（官方同一个字段不同版本给数字或字符串）
 *  - DTO 只在 [MineruApi] 内部流转，各 Parser 只接触下面「内部快照」
 */

// ---------------- 通用响应外框 ----------------

/**
 * 官方统一响应：`{ code, msg, trace_id, data }`。
 *
 * `code` 用 [JsonElement] 承接后再归一成字符串：官方文档写的是数字 `0`，
 * 实际有中转会返回字符串 `"0"`，直接声明成 String 会在反序列化时报类型不符。
 */
@Serializable
data class MineruResponse<T>(
    @SerialName("code") val code: JsonElement? = null,
    @SerialName("msg") val msg: String? = null,
    @SerialName("trace_id") val traceId: String? = null,
    @SerialName("data") val data: T? = null
) {
    /** 归一化后的业务码；缺失视为成功。 */
    val codeText: String? get() = code.asTextOrNull()

    val isSuccess: Boolean get() = codeText == null || codeText == "0"
}

// ---------------- 精准解析：请求 ----------------

@Serializable
data class UploadBatchRequest(
    @SerialName("enable_formula") val enableFormula: Boolean = true,
    @SerialName("enable_table") val enableTable: Boolean = true,
    @SerialName("language") val language: String = "ch",
    /** 取值为 [io.savant.assey.domain.MineruModel.value]，DTO 只负责原样传输。 */
    @SerialName("model_version") val modelVersion: String = MineruModel.DEFAULT.value,
    @SerialName("files") val files: List<UploadFileEntry>
)

@Serializable
data class UploadFileEntry(
    @SerialName("name") val name: String,
    @SerialName("data_id") val dataId: String,
    @SerialName("is_ocr") val isOcr: Boolean = false,
    @SerialName("page_ranges") val pageRanges: String? = null
)

@Serializable
data class UrlBatchRequest(
    @SerialName("enable_formula") val enableFormula: Boolean = true,
    @SerialName("enable_table") val enableTable: Boolean = true,
    @SerialName("language") val language: String = "ch",
    /** 取值为 [io.savant.assey.domain.MineruModel.value]，DTO 只负责原样传输。 */
    @SerialName("model_version") val modelVersion: String = MineruModel.DEFAULT.value,
    @SerialName("files") val files: List<UrlFileEntry>
)

@Serializable
data class UrlFileEntry(
    @SerialName("url") val url: String,
    @SerialName("name") val name: String,
    @SerialName("data_id") val dataId: String,
    @SerialName("is_ocr") val isOcr: Boolean = false,
    @SerialName("page_ranges") val pageRanges: String? = null
)

// ---------------- 精准解析：响应 ----------------

@Serializable
data class UploadBatchData(
    @SerialName("batch_id") val batchId: String? = null,
    /** 官方是字符串数组；这里用 [JsonElement] 兼容对象数组 `[{ "file_url": ... }]`。 */
    @SerialName("file_urls") val fileUrls: List<JsonElement>? = null
)

/** `file_urls` 的两种形态（`"https://..."` 或 `{ "file_url": "..." }`）取同一个值。 */
internal fun JsonElement.urlOrNull(): String? {
    val direct = asStringOrNull()
    if (direct != null) return direct.takeIf { it.isNotBlank() }
    val objectValue = this as? JsonObject ?: return null
    return (objectValue["file_url"] ?: objectValue["url"]).asStringOrNull()
        ?.takeIf { it.isNotBlank() }
}

@Serializable
data class BatchData(
    @SerialName("batch_id") val batchId: String? = null
)

@Serializable
data class BatchResultData(
    @SerialName("batch_id") val batchId: String? = null,
    @SerialName("extract_result") val extractResult: List<ExtractResultItem>? = null
)

@Serializable
data class ExtractResultItem(
    @SerialName("file_name") val fileName: String? = null,
    @SerialName("data_id") val dataId: String? = null,
    @SerialName("state") val state: String? = null,
    @SerialName("err_msg") val errMsg: String? = null,
    @SerialName("full_zip_url") val fullZipUrl: String? = null,
    @SerialName("extract_progress") val extractProgress: ExtractProgress? = null
)

@Serializable
data class ExtractProgress(
    @SerialName("extracted_pages") val extractedPages: Int = 0,
    @SerialName("total_pages") val totalPages: Int = 0,
    @SerialName("start_time") val startTime: String? = null
)

// ---------------- 轻量解析：请求 ----------------

@Serializable
data class LiteFileRequest(
    @SerialName("file_name") val fileName: String,
    @SerialName("language") val language: String = "ch",
    @SerialName("enable_table") val enableTable: Boolean = true,
    @SerialName("is_ocr") val isOcr: Boolean = false,
    @SerialName("enable_formula") val enableFormula: Boolean = true,
    /** 与精准解析不同：轻量接口字段名是单数 page_range，且只支持 `1-10` 或 `5`。 */
    @SerialName("page_range") val pageRange: String? = null
)

@Serializable
data class LiteUrlRequest(
    @SerialName("url") val url: String,
    @SerialName("file_name") val fileName: String,
    @SerialName("language") val language: String = "ch",
    @SerialName("enable_table") val enableTable: Boolean = true,
    @SerialName("is_ocr") val isOcr: Boolean = false,
    @SerialName("enable_formula") val enableFormula: Boolean = true,
    @SerialName("page_range") val pageRange: String? = null
)

// ---------------- 轻量解析：响应 ----------------

@Serializable
data class LiteSubmitData(
    @SerialName("task_id") val taskId: String? = null,
    @SerialName("file_url") val fileUrl: String? = null,
    /** 兼容旧版字段名。 */
    @SerialName("upload_url") val uploadUrl: String? = null
)

@Serializable
data class LiteResultData(
    @SerialName("task_id") val taskId: String? = null,
    @SerialName("state") val state: String? = null,
    @SerialName("markdown_url") val markdownUrl: String? = null,
    @SerialName("err_msg") val errMsg: String? = null,
    @SerialName("err_code") val errCode: Int? = null
)

// ---------------- 错误体 ----------------

/** 官方把失败原因放在 `{ code, msg }` 里，HTTP 状态码往往只是 400/200。 */
@Serializable
data class MineruErrorBody(
    @SerialName("code") val code: JsonElement? = null,
    @SerialName("msg") val msg: String? = null
)

// ---------------- 内部快照（Parser 只依赖这些） ----------------

/** 任务受理凭证：batch_id + 预签名上传地址（URL 提交时为空）。 */
data class BatchTicket(
    val batchId: String,
    val uploadUrl: String?
)

/** 轻量任务受理凭证：task_id + 预签名上传地址（URL 提交时为空）。 */
data class LiteTicket(
    val taskId: String,
    val uploadUrl: String?
)

/** 批次中单个文件的状态快照。 */
data class MineruResultItem(
    val dataId: String?,
    val state: String,
    val errMsg: String?,
    val zipUrl: String?,
    val pagesDone: Int,
    val pagesTotal: Int
)

/** 轻量解析的状态快照。 */
data class LiteTaskState(
    val state: String,
    val markdownUrl: String?,
    val errMsg: String?,
    val errCode: String?
)

/** Token 探测结果：不抛业务异常，交由调用方判定。 */
data class BatchProbe(
    val httpCode: Int,
    val bizCode: String?,
    val message: String?
)
