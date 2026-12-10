package io.savant.assey.core

import kotlin.time.Clock
import kotlin.time.Instant

/**
 * 当前时间，固定截断到毫秒。
 *
 * tasks.json / sessions.json 的时间戳按 epoch 毫秒存（旧版就是这个形态，改格式老文件会读不出来），
 * 而 `Clock.System.now()` 在 JVM 上带纳秒。内存保留纳秒的话，落盘再读回来就差一截：
 * 列表排序会在同一毫秒内抖动，往返一致性也无从保证。统一从这里取时间，内存精度与磁盘精度对齐。
 */
fun nowMillis(): Instant = Instant.fromEpochMilliseconds(Clock.System.now().toEpochMilliseconds())
