package io.savant.assey.core.net

import io.savant.assey.core.AppError
import io.savant.assey.core.Http
import io.savant.assey.core.mapIoError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody
import retrofit2.HttpException
import retrofit2.Response as RetrofitResponse
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.PUT
import retrofit2.http.Streaming
import retrofit2.http.Url
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit

/**
 * 全应用唯一的网络入口，建在 Retrofit 之上。
 *
 * 分工：
 *  - **Retrofit 拼地址**：每个 [BackendProfile] 给一个归一化好的 baseUrl（带 scheme、
 *    以 `/` 结尾），接口方法里因此只写相对路径（`chat/completions`、`api/v4/...`）。
 *    用户把地址填到接口一级时，由 [BackendProfile.stripEndpoint] 在进入网络层之前摘掉尾巴。
 *  - **鉴权与超时按 profile 派生**：每个 profile 派生一个 OkHttpClient，
 *    [ProfileInterceptor] 按请求路径注入 Token（MinerU 的预签名地址不能带鉴权）。
 *    Token 由 lambda 实时读取，所以接口实例可以长期持有。
 *  - **只有预签名地址用 `@Url`**：上传/下载拿到的是一条完整 URL，跟 baseUrl 无关。
 *  - **[call]** 负责把 `HttpException` / `IOException` / 反序列化失败统一翻成 [AppError]。
 *  - **SSE 仍然走 OkHttp**：okhttp-sse 要的是原始 `Request` 与实时回调，
 *    Retrofit 没有对应能力，硬套只会把流式解析写成回调查询。
 */
class Api(private val http: Http) {

    /**
     * 按 profile 派生 client：只追加 header / 鉴权拦截器与超时，
     * 连接池、dispatcher、已有拦截器都从共享的 [Http.client] 继承。
     *
     * 每次调用返回新实例是安全的——OkHttp 的派生 client 共享底层资源。
     */
    fun client(profile: BackendProfile): OkHttpClient =
        http.client.newBuilder()
            .addInterceptor(ProfileInterceptor(profile))
            .apply {
                profile.timeouts.connectSeconds?.let { connectTimeout(it, TimeUnit.SECONDS) }
                profile.timeouts.readSeconds?.let { readTimeout(it, TimeUnit.SECONDS) }
                profile.timeouts.writeSeconds?.let { writeTimeout(it, TimeUnit.SECONDS) }
                profile.timeouts.callSeconds?.let { callTimeout(it, TimeUnit.SECONDS) }
            }
            .build()

    /**
     * 取出某个后端的接口实现。
     *
     * 不缓存 Retrofit 实例：鉴权头由拦截器在每次请求时现取，但**超时**是按 profile 派生的，
     * 同一份接口类型可能对应不同 profile（例如用另一份 Token 去探测），缓存只会拿错配置。
     * Retrofit 与动态代理的构造都是纯对象分配，连接复用发生在 OkHttpClient 内部。
     */
    fun <T> service(profile: BackendProfile, type: Class<T>): T =
        retrofit(profile.baseUrl.asBaseUrl(), client(profile)).create(type)

    inline fun <reified T> service(profile: BackendProfile): T = service(profile, T::class.java)

    private fun retrofit(baseUrl: String, client: OkHttpClient): Retrofit =
        Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(client)
            .addConverterFactory(AppJson.asConverterFactory(JSON))
            .build()

    // ---------------- 执行 ----------------

    /**
     * 统一的执行壳：把各类异常归一成 [AppError]，协程取消仍然是取消。
     *
     * [onHttpError] 用于特定调用方改写非 2xx 文案（MinerU 的业务码比 HTTP 状态码更准）；
     * 为空时用按 profile 生成的通用文案。
     */
    suspend fun <T> call(
        profile: BackendProfile? = null,
        onHttpError: ((HttpFailure) -> AppError)? = null,
        block: suspend () -> T
    ): T = try {
        block()
    } catch (e: AppError) {
        throw e
    } catch (e: HttpException) {
        val http = HttpFailure(
            code = e.code(),
            body = runCatching { e.response()?.errorBody()?.string() }.getOrNull().orEmpty(),
            retryAfter = e.response()?.headers()?.get(RETRY_AFTER)
        )
        throw onHttpError?.invoke(http) ?: failure(http, profile)
    } catch (e: SerializationException) {
        throw AppError.BackendError(
            message = "${profile?.displayName ?: "服务"}返回了无法解析的内容"
        )
    } catch (e: IOException) {
        // 用户点了「停止」时 OkHttp 会以 IOException 结束，这不是网络错误
        if (!currentCoroutineContext().isActive) throw CancellationException("已取消")
        throw mapIoError(e)
    }

    /**
     * 只发请求、不判状态码，把状态码与响应体原样交给调用方。
     *
     * 用于「探测凭据是否被接受」这类场景：401 和「业务码 A0202」都是失败，
     * 但两者的响应体都要读出来才能区分，走 [call] 反而会把有用信息变成异常。
     *
     * [path] 是相对路径，由 profile 的 baseUrl 拼成完整地址。
     */
    suspend fun probe(profile: BackendProfile, path: String): Exchange = withContext(Dispatchers.IO) {
        val response = call(profile) { transferService(profile).probe(profile.endpoint(path)) }
        val body = (if (response.isSuccessful) response.body() else response.errorBody())
            ?.string()
            .orEmpty()
        Exchange(response.code(), body)
    }

    // ---------------- 流式 ----------------

    /**
     * 发起 SSE 请求，把 [SseSession] 交给 [block] 逐帧读。
     *
     * 事件解析交给官方 okhttp-sse（多行 `data:` 合并、注释/心跳、`retry` 都在里面），
     * 这里只做两件事：把回调式事件转成挂起式，以及确保退出时连接一定被关掉。
     * 非 SSE 的整段响应会以 [SseFrame.Plain] 出现，由上层兜底解析。
     */
    suspend fun <T> sse(
        profile: BackendProfile,
        path: String,
        body: JsonObject,
        block: suspend (SseSession) -> T
    ): T = coroutineScope {
        val request = Request.Builder()
            .url(profile.endpoint(path))
            .post(AppJson.encodeToString(JsonObject.serializer(), body).toRequestBody(JSON))
            .header("Accept", "text/event-stream")
            .build()
        val session = openSse(
            client = client(profile),
            request = request,
            errorFor = { cause, response ->
                when {
                    response != null -> failure(
                        HttpFailure(
                            code = response.code,
                            body = runCatching { response.body.string() }.getOrDefault(""),
                            retryAfter = response.header(RETRY_AFTER)
                        ),
                        profile
                    )

                    cause is IOException -> mapIoError(cause)
                    cause != null -> AppError.NetworkError(
                        cause.message?.takeIf { it.isNotBlank() } ?: "连接中断，请重试"
                    )

                    else -> AppError.NetworkError("连接中断，请重试")
                }
            }
        )
        try {
            block(session)
        } finally {
            session.cancel()
        }
    }

    // ---------------- 下载 ----------------

    /** 下载到文件，带进度；服务端给了 Content-Length 时校验完整性。 */
    suspend fun download(
        url: String,
        dest: File,
        onProgress: (done: Long, total: Long) -> Unit = { _, _ -> }
    ) {
        downloadStream(url, onProgress) { payload ->
            dest.parentFile?.mkdirs()
            dest.outputStream().buffered(BUFFER_BYTES).use { output ->
                payload.input.copyTo(output, BUFFER_BYTES)
            }
            if (payload.contentLength > 0 && dest.length() != payload.contentLength) {
                throw AppError.NetworkError("下载不完整，请重试")
            }
        }
    }

    /**
     * 边下边处理：字节流直接交给 [block]，App 内不落临时文件。
     * 用于「下载结果包 → 立刻解压」，省掉一次写盘再读回。
     */
    suspend fun <T> downloadStream(
        url: String,
        onProgress: (done: Long, total: Long) -> Unit = { _, _ -> },
        block: (Download) -> T
    ): T = withContext(Dispatchers.IO) {
        // 预签名地址，不带任何鉴权头：直接用共享 client，不派生 profile
        val body = call<ResponseBody> { transfer.download(url) }
        body.use { payload ->
            val total = payload.contentLength()
            var done = 0L
            val raw = payload.byteStream()
            val counting = object : FilterInputStream(raw) {
                private fun advance(read: Int) {
                    if (read <= 0) return
                    done += read
                    onProgress(done, total)
                }

                override fun read(): Int = super.read().also { advance(it) }

                override fun read(b: ByteArray, off: Int, len: Int): Int =
                    super.read(b, off, len).also { advance(it) }
            }
            block(Download(total, counting))
        }
    }

    // ---------------- 上传 ----------------

    /** 预签名 PUT：不带鉴权头、不设置 Content-Type，带上传进度。 */
    suspend fun upload(
        url: String,
        file: File,
        onProgress: (done: Long, total: Long) -> Unit = { _, _ -> }
    ) {
        call<ResponseBody?>(
            onHttpError = { failure ->
                AppError.BackendError(
                    code = failure.code.toString(),
                    message = "文件上传失败（HTTP ${failure.code}），请重新提交任务" +
                        failure.body.take(80).replace("\n", " ")
                )
            }
        ) {
            transfer.upload(url, ProgressRequestBody(file, onProgress))
        }?.close()
    }

    // ---------------- 错误映射 ----------------

    /** 错误文案带上后端语境（「翻译服务鉴权失败」比「Token 无效」更好定位）。 */
    private fun failure(failure: HttpFailure, profile: BackendProfile?): AppError {
        val name = profile?.displayName
        return when (failure.code) {
            401, 403 -> AppError.AuthError(
                if (name != null) "${name}鉴权失败（HTTP ${failure.code}），请检查 API Key"
                else "Token 无效或已过期，请到设置页重新填写"
            )

            413 -> AppError.FileTooLarge(
                if (name != null) "${name}拒绝了过大的请求，请缩短内容后重试"
                else "文件超过服务端大小限制，已拒绝上传"
            )

            429 -> AppError.RateLimited(
                retryAfterSeconds = failure.retryAfter?.trim()?.toLongOrNull() ?: 10L,
                message = if (name != null) "${name}请求过于频繁，请稍后重试" else "请求过于频繁，请稍后重试"
            )

            else -> AppError.BackendError(
                code = failure.code.toString(),
                message = "${name ?: "服务"}返回错误（HTTP ${failure.code}）" +
                    failure.body.take(160).replace("\n", " ")
            )
        }
    }

    /**
     * 上传 / 下载 / 探测的接口：地址都是绝对地址（预签名），
     * 因此除了探测要借 profile 的鉴权头外，其余直接用不带鉴权的共享实例。
     */
    private fun transferService(profile: BackendProfile?): TransferEndpoints =
        if (profile == null) transfer else service(profile, TransferEndpoints::class.java)

    private val transfer: TransferEndpoints by lazy {
        retrofit(PLACEHOLDER_BASE, http.client).create(TransferEndpoints::class.java)
    }

    private companion object {
        val JSON = "application/json; charset=utf-8".toMediaType()

        /** 预签名接口都用 `@Url` 传绝对地址，这个 baseUrl 只是 Retrofit 的必填项。 */
        const val PLACEHOLDER_BASE = "http://localhost/"

        const val RETRY_AFTER = "Retry-After"
        const val BUFFER_BYTES = 64 * 1024
    }
}

/** 非 2xx 的原始信息，交给调用方决定怎么翻成领域错误。 */
class HttpFailure(
    val code: Int,
    val body: String,
    val retryAfter: String?
)

/** 不看状态码的原始响应，供 [Api.probe] 使用。 */
class Exchange(
    val code: Int,
    val body: String
)

/** 下载流与声明的长度（未知时为 -1）。 */
class Download(
    val contentLength: Long,
    val input: InputStream
)

/**
 * 纯传输接口：上传 / 下载 / 探测都打预签名地址或第三方地址，
 * 因此地址走 `@Url` 传完整 URL，由 [Api] 用不带鉴权的 client 发出去。
 */
internal interface TransferEndpoints {

    @PUT
    suspend fun upload(@Url url: String, @Body body: RequestBody): ResponseBody?

    /** `@Streaming` 让 Retrofit 不把整个包读进内存，字节边到边解压。 */
    @Streaming
    @GET
    suspend fun download(@Url url: String): ResponseBody

    /** 返回 `Response` 而不是 T：非 2xx 不抛异常，状态码与响应体都要给调用方。 */
    @GET
    suspend fun probe(@Url url: String): RetrofitResponse<ResponseBody>
}

/** 把 profile 的固定头与鉴权头注入每个请求。路径判断用真实请求路径，预签名地址自然不会命中。 */
private class ProfileInterceptor(private val profile: BackendProfile) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val builder = request.newBuilder()
        profile.headers.forEach { (name, value) -> builder.header(name, value) }
        profile.auth.headersFor(request.url.encodedPath).forEach { (name, value) ->
            builder.header(name, value)
        }
        return chain.proceed(builder.build())
    }
}
