package io.savant.assey.core

import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * 生成一个随机 UUID 字符串。
 *
 * 统一从这里取 ID：调用方不用各自 import java.util.UUID，将来若要换成
 * 去连字符短 ID 或其他格式，只改这一处。
 */
@OptIn(ExperimentalUuidApi::class)
fun newId(): String = Uuid.generateV7().toString()
