package io.savant.assey.data.store

import io.savant.assey.core.net.AppJson
import io.savant.assey.domain.TaskRecord
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/**
 * tasks.json 的序列化入口，用 kotlinx.serialization 直接读写 [TaskRecord]。
 *
 * 兼容性约定：
 *  - 字段名与 [TaskRecord] 属性名一致，沿用旧文件的键名，无需迁移
 *    （序列化器里的名字是编译期常量，混淆不会改变写出去的 JSON）
 *  - 枚举按名字持久化；MineruModel 例外，按官方取值（vlm / pipeline / MinerU-HTML）存
 *    —— 具体规则见 `domain/Serializers.kt`
 *  - 未知/缺失的枚举值回落到安全默认值，避免一个坏字段让整条任务都读不出来
 *  - [AppJson] 忽略多余字段、缺失字段用属性默认值兜底
 */
internal object TaskJson {

    fun encode(tasks: List<TaskRecord>): String = AppJson.encodeToString(tasks)

    fun decode(text: String): List<TaskRecord> =
        AppJson.decodeFromString<List<TaskRecord>>(text)
            .filter { it.id.isNotBlank() }
            .sortedByDescending { it.createdAt }
}
