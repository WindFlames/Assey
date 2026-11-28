package io.savant.assey.core.net

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * 全应用共用的 JSON 配置：读的时候尽量宽容，写的时候一条不漏。
 *
 * - `encodeDefaults = true` —— 必须打开。默认值是「属性默认值」时，kotlinx 会跳过不写；
 *   而 [io.savant.assey.domain.TaskRecord] 的 `createdAt` 默认值是 `System.currentTimeMillis()`，
 *   同一毫秒内构造再编码就会被判定成「等于默认值」而丢掉，读回来变成另一个时间。
 *   这个开关也顺带保证请求体里 `enable_formula = true` 这类默认值照样发出去，
 *   不让后端替我们猜。
 * - `explicitNulls = false` —— null 不写。对应「没填的参数就别出现在请求体里」。
 * - `ignoreUnknownKeys` / `coerceInputValues` / `isLenient` —— 只在读的时候起作用：
 *   未知字段忽略、非法值回落默认值、容忍非标准 JSON（个别中转会返回裸字符串）。
 */
internal val AppJson: Json = Json {
    encodeDefaults = true
    explicitNulls = false
    ignoreUnknownKeys = true
    coerceInputValues = true
    isLenient = true
}

// ---------------- 取值工具 ----------------
// 服务端字段的类型并不总是稳定（数字/字符串混用、对象/数组混用），
// 统一按 JsonElement 取，再按需要的形态转换，比强转安全。

internal fun JsonElement?.asObjectOrNull(): JsonObject? = this as? JsonObject

internal fun JsonElement?.asArrayOrNull(): JsonArray? = this as? JsonArray

/** 只接受字符串字面量；数字/布尔返回 null（`code: 0` 这种走 [asTextOrNull]）。 */
internal fun JsonElement?.asStringOrNull(): String? = (this as? JsonPrimitive)?.contentOrNull

/** 任意标量的文本形态，用来兼容 `code: 0` 与 `code: "0"` 两种写法。 */
internal fun JsonElement?.asTextOrNull(): String? =
    (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

/** 解析成对象；不是合法 JSON 或不是对象时返回 null，由调用方决定怎么报错。 */
internal fun parseJsonObject(text: String): JsonObject? =
    runCatching { AppJson.parseToJsonElement(text).asObjectOrNull() }.getOrNull()
