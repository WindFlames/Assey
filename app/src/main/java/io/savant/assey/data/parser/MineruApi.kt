package io.savant.assey.data.parser

import io.savant.assey.core.AppError
import io.savant.assey.core.httpError
import io.savant.assey.core.net.ApiClient
import io.savant.assey.core.net.AppJson
import io.savant.assey.core.net.Auth
import io.savant.assey.core.net.BackendProfile
import io.savant.assey.core.net.asTextOrNull
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import okhttp3.Response
import java.io.File
import java.io.InputStream

/**
 * MinerU 调用层：后端描述 + 每个接口的路径与出入参，负责
 *  1. 用 [BackendProfile] 声明「`/api/v4/` 下的请求才带 Token」，与其它后端共用同一套鉴权；
 *  2. 把 HTTP 状态码 / 业务 code 统一翻译成 [AppError]；
 *  3. 把 DTO 收敛成内部快照，并把上传、下载的进度回调暴露给上层。
 *
 * 传输全部走 [ApiClient]，JSON 由 kotlinx.serialization 在编译期生成序列化器，
 * 所以这一层没有 Retrofit 接口、没有反射查类，R8 裁剪后也不会在运行时找不到序列化器。
 *
 * 轮询节奏与阶段提示留在各 Parser，这一层不做业务判断。
 */
class MineruApi(
    private val api: ApiClient,
    private val tokenProvider: () -> String = { "" },
    private val baseUrl: String = DEFAULT_BASE_URL
) {

    private val profile = BackendProfile(
        id = "mineru",
        displayName = "MinerU",
        baseUrl = baseUrl,
        // 预签名上传/下载地址不能带鉴权，否则对象存储会直接拒绝
        auth = Auth.Bearer({ tokenProvider() }, AUTH_PATH_PREFIX)
    )

    /** 用指定 Token 复制一份客户端，供设置页「测试 Token」使用。 */
    fun withToken(token: String): MineruApi = MineruApi(api, { token }, baseUrl)

    // ---------------- 精准解析 ----------------

    suspend fun createUploadBatch(body: UploadBatchRequest): BatchTicket {
        val data: UploadBatchData = post(PATH_UPLOAD_BATCH, body)
        return BatchTicket(
            batchId = data.batchId.required("MinerU 未返回 batch_id"),
            uploadUrl = data.fileUrls?.firstNotNullOfOrNull { it.urlOrNull() }
        )
    }

    suspend fun createUrlBatch(body: UrlBatchRequest): BatchTicket {
        val data: BatchData = post(PATH_URL_BATCH, body)
        return BatchTicket(
            batchId = data.batchId.required("MinerU 未返回 batch_id"),
            uploadUrl = null
        )
    }

    suspend fun batchResult(batchId: String): List<MineruResultItem> {
        val data: BatchResultData = get(PATH_BATCH_RESULT + batchId)
        return data.extractResult.orEmpty().map { item ->
            MineruResultItem(
                dataId = item.dataId,
                state = item.state?.takeIf { it.isNotBlank() } ?: STATE_PENDING,
                errMsg = item.errMsg?.takeIf { it.isNotBlank() },
                zipUrl = item.fullZipUrl?.takeIf { it.isNotBlank() },
                pagesDone = item.extractProgress?.extractedPages ?: 0,
                pagesTotal = item.extractProgress?.totalPages ?: 0
            )
        }
    }

    /**
     * 用「查询不存在的 batch」探测 Token 是否被服务端接受。
     * 这里不抛业务异常：鉴权失败与「batch 不存在」需要调用方区分，
     * 所以走 [ApiClient.probe] 拿到原始状态码与响应体，而不是让它变成异常。
     */
    suspend fun probeBatch(batchId: String): BatchProbe {
        val response = api.probe(profile, PATH_BATCH_RESULT + batchId)
        val biz = bizError(response.body)
        return BatchProbe(response.code, biz?.first, biz?.second)
    }

    // ---------------- 轻量解析 ----------------

    suspend fun createLiteFileTask(body: LiteFileRequest): LiteTicket {
        val data: LiteSubmitData = post(PATH_LITE_FILE, body)
        return LiteTicket(
            taskId = data.taskId.required("轻量解析未返回 task_id"),
            uploadUrl = (data.fileUrl ?: data.uploadUrl)?.takeIf { it.isNotBlank() }
        )
    }

    suspend fun createLiteUrlTask(body: LiteUrlRequest): LiteTicket {
        val data: LiteSubmitData = post(PATH_LITE_URL, body)
        return LiteTicket(
            taskId = data.taskId.required("轻量解析未返回 task_id"),
            uploadUrl = null
        )
    }

    suspend fun liteResult(taskId: String): LiteTaskState {
        val data: LiteResultData = get(PATH_LITE_RESULT + taskId)
        return LiteTaskState(
            state = data.state?.takeIf { it.isNotBlank() } ?: STATE_PENDING,
            markdownUrl = data.markdownUrl?.takeIf { it.isNotBlank() },
            errMsg = data.errMsg?.takeIf { it.isNotBlank() },
            errCode = data.errCode?.toString()
        )
    }

    // ---------------- 上传 / 下载 ----------------

    /** 预签名 PUT：不带鉴权头、不设置 Content-Type，带上传进度。 */
    suspend fun uploadFile(
        url: String,
        file: File,
        onProgress: (done: Long, total: Long) -> Unit = { _, _ -> }
    ) {
        api.upload(url, file, onProgress)
    }

    /** 流式下载到本地文件，带进度与完整性校验。 */
    suspend fun download(
        url: String,
        dest: File,
        onProgress: (done: Long, total: Long) -> Unit = { _, _ -> }
    ) {
        api.download(url, dest, onProgress)
    }

    /**
     * 边下边处理：响应字节流直接交给 [consume]，App 内不落 zip 文件。
     * 用于「下载结果包 → 立刻解压」，省掉一次临时文件的写入与读回。
     */
    suspend fun downloadStream(
        url: String,
        onProgress: (done: Long, total: Long) -> Unit = { _, _ -> },
        consume: (InputStream) -> Unit
    ) {
        api.downloadStream(url, onProgress) { payload -> consume(payload.input) }
    }

    // ---------------- 请求 / 响应 ----------------

    /** 提交类请求：请求体按 [AppJson]（带默认值）编码，响应统一拆 [MineruResponse]。 */
    private suspend inline fun <reified Req : Any, reified Res : Any> post(
        path: String,
        body: Req
    ): Res = unwrap(api.postJson(profile, path, AppJson.encodeToJsonElement(body).jsonObject, ::failure))

    private suspend inline fun <reified Res : Any> get(path: String): Res =
        unwrap(api.getJson(profile, path, ::failure))

    /**
     * 校验业务码并取出 `data`。
     * `code` 缺失或为 `0` 视为成功；其余交给 [mineruError] 翻译成领域错误。
     */
    private inline fun <reified Res : Any> unwrap(text: String): Res {
        val response = runCatching { AppJson.decodeFromString<MineruResponse<Res>>(text) }
            .getOrElse {
                throw AppError.BackendError(
                    message = "解析服务返回了无法解析的内容：${text.take(120).replace("\n", " ")}"
                )
            }
        if (!response.isSuccess) throw mineruError(response.codeText, response.msg)
        return response.data ?: throw AppError.BackendError(message = "解析服务未返回数据")
    }

    /** 非 2xx：优先按业务码判断（Token 失效、队列已满等都在这里），否则回落到 HTTP 状态码。 */
    private fun failure(response: Response): AppError {
        val body = runCatching { response.body.string() }.getOrDefault("")
        val biz = bizError(body)
        if (biz != null) return mineruError(biz.first, biz.second)
        return httpError(response.code, body, response.header("Retry-After"))
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://mineru.net"
        const val STATE_PENDING = "pending"

        /** 只有业务接口需要 Token。 */
        private const val AUTH_PATH_PREFIX = "/api/v4/"

        private const val PATH_UPLOAD_BATCH = "api/v4/file-urls/batch"
        private const val PATH_URL_BATCH = "api/v4/extract/task/batch"
        private const val PATH_BATCH_RESULT = "api/v4/extract-results/batch/"
        private const val PATH_LITE_FILE = "api/v1/agent/parse/file"
        private const val PATH_LITE_URL = "api/v1/agent/parse/url"
        private const val PATH_LITE_RESULT = "api/v1/agent/parse/"
    }
}

private fun String?.required(message: String): String =
    this ?: throw AppError.BackendError(message = message)

/** 官方把失败原因放在 `{ code, msg }` 里，HTTP 状态码往往只有 400。 */
private fun bizError(body: String?): Pair<String, String?>? {
    if (body.isNullOrBlank()) return null
    val parsed = runCatching { AppJson.decodeFromString<MineruErrorBody>(body) }.getOrNull() ?: return null
    val code = parsed.code.asTextOrNull() ?: return null
    if (code.isBlank() || code == "0") return null
    return code to parsed.msg?.takeIf { it.isNotBlank() }
}
