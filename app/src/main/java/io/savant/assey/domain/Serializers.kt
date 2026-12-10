package io.savant.assey.domain

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlin.time.Instant

/**
 * 本地持久化（tasks.json / sessions.json）用到的枚举序列化器。
 *
 * 为什么不用 `coerceInputValues` 一把梭：它只会回落到「属性默认值」，
 * 而这里的语义是「这个枚举读到垃圾值时应该退化成什么」。例如未知的任务状态该是
 * FAILED（让用户看见异常），不该是 DRAFT（看起来还能继续跑）。
 *
 * 读取一律宽松：字段改名、版本降级、用户手改文件都不该让整份数据读不出来。
 */

/** 枚举按 [name] 存；读到未知值时回落到 [fallback]。 */
internal fun <T> enumFallbackSerializer(
    serialName: String,
    entries: List<T>,
    fallback: T,
    name: (T) -> String
): KSerializer<T> = object : KSerializer<T> {

    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor(serialName, PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: T) = encoder.encodeString(name(value))

    override fun deserialize(decoder: Decoder): T {
        val raw = runCatching { decoder.decodeString() }.getOrNull() ?: return fallback
        return entries.firstOrNull { name(it).equals(raw, ignoreCase = true) } ?: fallback
    }
}

internal object TaskStatusSerializer : KSerializer<TaskStatus> by enumFallbackSerializer(
    "TaskStatus", TaskStatus.entries, TaskStatus.FAILED, TaskStatus::name
)

internal object TranslateStatusSerializer : KSerializer<TranslateStatus> by enumFallbackSerializer(
    "TranslateStatus", TranslateStatus.entries, TranslateStatus.NONE, TranslateStatus::name
)

internal object SourceKindSerializer : KSerializer<SourceKind> by enumFallbackSerializer(
    "SourceKind", SourceKind.entries, SourceKind.LOCAL_FILE, SourceKind::name
)

/**
 * `MineruModel` 存官方取值（vlm / pipeline / MinerU-HTML），而不是枚举名：
 * 这个字段同时要发给后端，两种形态不一致会让人以为存错了。
 */
internal object MineruModelSerializer : KSerializer<MineruModel> {

    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("MineruModel", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: MineruModel) = encoder.encodeString(value.value)

    override fun deserialize(decoder: Decoder): MineruModel =
        MineruModel.fromValue(runCatching { decoder.decodeString() }.getOrNull())
}

/** 缺失或读不出来的时间戳统一当 0（未知），不要用「现在」——否则旧文件会被顶到列表最前。 */
internal val UnknownTime: Instant = Instant.fromEpochMilliseconds(0L)

/**
 * 时间戳落盘固定用 epoch 毫秒（Long），而不是 kotlinx 给 `kotlin.time.Instant` 的默认 ISO 字符串。
 *
 * 旧版 sessions.json 里写的就是数字；换成 Instant 后如果跟着改格式，用户手里的历史对话会整份
 * 读不出来 —— ChatStore 遇到坏文件会把它备份成 sessions.corrupt.json 再清空列表，等于丢记录。
 * 读的时候两种都认（数字 / ISO-8601），将来真要换格式也不必写迁移。
 */
internal object InstantEpochMillisSerializer : KSerializer<Instant> {

    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("InstantEpochMillis", PrimitiveKind.LONG)

    override fun serialize(encoder: Encoder, value: Instant) =
        encoder.encodeLong(value.toEpochMilliseconds())

    override fun deserialize(decoder: Decoder): Instant {
        // 只有 JSON 解码路径拿得到 JsonElement；别的场合按未知处理，不让一个时间戳毁掉整份数据
        val primitive = (decoder as? JsonDecoder)?.decodeJsonElement() as? JsonPrimitive
        return when {
            primitive == null || primitive is JsonNull -> UnknownTime
            primitive.isString ->
                runCatching { Instant.parse(primitive.content) }.getOrDefault(UnknownTime)

            else -> primitive.longOrNull?.let { Instant.fromEpochMilliseconds(it) } ?: UnknownTime
        }
    }
}
