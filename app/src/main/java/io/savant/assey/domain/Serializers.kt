package io.savant.assey.domain

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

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
