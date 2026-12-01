package io.savant.assey.data.parser

import io.savant.assey.core.AppError
import io.savant.assey.core.httpError
import io.savant.assey.core.net.Api
import io.savant.assey.core.net.AppJson
import io.savant.assey.core.net.Auth
import io.savant.assey.core.net.BackendProfile
import io.savant.assey.core.net.HttpFailure
import io.savant.assey.core.net.asTextOrNull
import kotlinx.serialization.decodeFromString
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import java.io.File
import java.io.InputStream

/**
 * MinerU 的接口声明。
 *
 * MinerU 只有一个站点（`mineru.net`），所以 baseUrl 写死在 [MineruApi] 里，
 * 这里只写相对路径，拼接交给 Retrofit。
 */
internal interface MineruEndpoints {

    @POST("api/v4/file-urls/batch")
    suspend fun createUploadBatch(@Body body: UploadBatchRequest): MineruResponse<UploadBatchData>

    @POST("api/v4/extract/task/batch")
    suspend fun createUrlBatch(@Body body: UrlBatchRequest): MineruResponse<BatchData>

    @GET("api/v4/extract-results/batch/{batchId}")
    suspend fun batchResult(@Path("batchId") batchId: String): MineruResponse<BatchResultData>

    @POST("api/v1/agent/parse/file")
    suspend fun createLiteFileTask(@Body body: LiteFileRequest): MineruResponse<LiteSubmitData>

    @POST("api/v1/agent/parse/url")
    suspend fun createLiteUrlTask(@Body body: LiteUrlRequest): MineruResponse<LiteSubmitData>

    @GET("api/v1/agent/parse/{taskId}")
    suspend fun liteResult(@Path("taskId") taskId: String): MineruResponse<LiteResultData>
}

/**
 * MinerU 调用层：后端描述 + 每个接口的出入参，负责
 *  1. 用 [BackendProfile] 声明「`/api/v4/` 下的请求才带 Token」，与其它后端共用同一套鉴权；
 *  2. 把 HTTP 状态码 / 业务 code 统一翻译成 [AppError]；
 *  3. 把 DTO 收敛成内部快照，并把上传、下载的进度回调暴露给上层。
 *
 * 传输与 JSON 都由 Retrofit 完成（见 [Api]），这一层只做「拆包 + 转快照」，
 * 轮询节奏与阶段提示留在各 Parser，不做业务判断。
 */
class MineruApi(
    private val api: Api,
    private val tokenProvider: () -> String = { "" }
) {

    private val profile = BackendProfile(
        id = "mineru",
        displayName = "MinerU",
        baseUrl = BASE_URL,
        // 预签名上传/下载地址不能带鉴权，否则对象存储会直接拒绝
        auth = Auth.Bearer({ tokenProvider() }, AUTH_PATH_PREFIX)
    )

    /** 接口实例持有 profile 的引用，Token 每次请求都由拦截器现取，不必重建。 */
    private val endpoints = api.service<MineruEndpoints>(profile)

    /** 用指定 Token 复制一份客户端，供设置页「测试 Token」使用。 */
    fun withToken(token: String): MineruApi = MineruApi(api, { token })

    // ---------------- 精准解析 ----------------

    suspend fun createUploadBatch(body: UploadBatchRequest): BatchTicket {
        val data = unwrap(call { endpoints.createUploadBatch(body) })
        return BatchTicket(
            batchId = data.batchId.required("MinerU 未返回 batch_id"),
            uploadUrl = data.fileUrls?.firstNotNullOfOrNull { it.urlOrNull() }
        )
    }

    suspend fun createUrlBatch(body: UrlBatchRequest): BatchTicket {
        val data = unwrap(call { endpoints.createUrlBatch(body) })
        return BatchTicket(
            batchId = data.batchId.required("MinerU 未返回 batch_id"),
            uploadUrl = null
        )
    }

    suspend fun batchResult(batchId: String): List<MineruResultItem> {
        val data = unwrap(call { endpoints.batchResult(batchId) })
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
     * 所以走 [Api.probe] 拿到原始状态码与响应体，而不是让它变成异常。
     */
    suspend fun probeBatch(batchId: String): BatchProbe {
        val response = api.probe(profile, PATH_BATCH_RESULT + batchId)
        val biz = bizError(response.body)
        return BatchProbe(response.code, biz?.first, biz?.second)
    }

    // ---------------- 轻量解析 ----------------

    suspend fun createLiteFileTask(body: LiteFileRequest): LiteTicket {
        val data = unwrap(call { endpoints.createLiteFileTask(body) })
        return LiteTicket(
            taskId = data.taskId.required("轻量解析未返回 task_id"),
            uploadUrl = (data.fileUrl ?: data.uploadUrl)?.takeIf { it.isNotBlank() }
        )
    }

    suspend fun createLiteUrlTask(body: LiteUrlRequest): LiteTicket {
        val data = unwrap(call { endpoints.createLiteUrlTask(body) })
        return LiteTicket(
            taskId = data.taskId.required("轻量解析未返回 task_id"),
            uploadUrl = null
        )
    }

    suspend fun liteResult(taskId: String): LiteTaskState {
        val data = unwrap(call { endpoints.liteResult(taskId) })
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

    /** 统一执行：非 2xx 优先按业务码翻译（Token 失效、队列已满都在这里）。 */
    private suspend fun <T> call(block: suspend () -> T): T =
        api.call(profile, onHttpError = ::failure, block = block)

    /**
     * 校验业务码并取出 `data`。
     * `code` 缺失或为 `0` 视为成功；其余交给 [mineruError] 翻译成领域错误。
     */
    private fun <T> unwrap(response: MineruResponse<T>): T {
        if (!response.isSuccess) throw mineruError(response.codeText, response.msg)
        return response.data ?: throw AppError.BackendError(message = "解析服务未返回数据")
    }

    /** 非 2xx：优先按业务码判断，否则回落到 HTTP 状态码。 */
    private fun failure(http: HttpFailure): AppError {
        val biz = bizError(http.body)
        if (biz != null) return mineruError(biz.first, biz.second)
        return httpError(http.code, http.body, http.retryAfter)
    }

    companion object {
        /** MinerU 只有一个站点，地址不做成可配置项。 */
        const val BASE_URL = "https://mineru.net/"
        const val STATE_PENDING = "pending"

        /** 只有业务接口需要 Token。 */
        private const val AUTH_PATH_PREFIX = "/api/v4/"

        /** 探测请求用的路径前缀（相对 baseUrl 拼接）。 */
        private const val PATH_BATCH_RESULT = "api/v4/extract-results/batch/"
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
