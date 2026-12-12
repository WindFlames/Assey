package io.savant.assey.data.chat

import android.content.Context
import androidx.room3.withWriteTransaction
import io.savant.assey.core.net.AppJson
import io.savant.assey.core.nowMillis
import io.savant.assey.domain.ChatSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * 会话持久化：历史记录存 Room 数据库 `chat.db`，由 [ChatDb] 定义表结构。
 *
 * 与任务列表不同，对话没有跨进程并发写入的需求（只由 ChatViewModel 改），
 * 所以读写分工是：UI 立刻看的走内存 StateFlow，写库在本类里做防抖合并 ——
 * 流式输出时内容每秒会变几十次，逐次写库会把磁盘 IO 打满，
 * 这里沿用「取消上一个、延迟 500ms 再写」的节奏，只把改动过的会话整条重写。
 *
 * 旧版把会话整体存在 `filesDir/chat/sessions.json`：首次启动发现库里没有
 * 数据而旧文件还在时自动导入一次，然后把旧文件改名留档，不会重复导入。
 */
class ChatStore(context: Context, private val db: ChatDatabase) {

    private val legacyFile = File(File(context.filesDir, "chat"), "sessions.json")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _sessions = MutableStateFlow(load())
    val sessions: StateFlow<List<ChatSession>> = _sessions.asStateFlow()

    /** 防抖窗口内改过的会话 id，写库时只重写这些，别的会话不陪跑。 */
    private val pendingIds: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private var pendingWrite: Job? = null

    fun get(id: String): ChatSession? = _sessions.value.firstOrNull { it.id == id }

    fun upsert(session: ChatSession) {
        val exists = _sessions.value.any { it.id == session.id }
        val next = if (exists) {
            _sessions.value.map { if (it.id == session.id) session else it }
        } else {
            listOf(session) + _sessions.value
        }
        publish(setOf(session.id), next)
    }

    fun mutate(id: String, block: (ChatSession) -> ChatSession) {
        val now = nowMillis()
        val next = _sessions.value.map { session ->
            if (session.id != id) {
                session
            } else {
                // 更新时间戳统一在这里做，历史列表才能按最近活跃排序
                block(session).copy(updatedAt = now)
            }
        }
        publish(setOf(id), next)
    }

    fun delete(id: String) {
        pendingIds.remove(id)
        _sessions.value = _sessions.value.filterNot { it.id == id }
        // 消息表挂着外键级联删除，删会话行就够
        scope.launch { runCatching { db.chatDao().deleteSession(id) } }
    }

    /** 立即落盘（流式结束、页面销毁时调用），跳过防抖。 */
    fun flush() {
        pendingWrite?.cancel()
        scope.launch { flushPending() }
    }

    private fun publish(ids: Set<String>, list: List<ChatSession>) {
        _sessions.value = list.sortedByDescending { it.updatedAt }
        pendingIds.addAll(ids)
        pendingWrite?.cancel()
        pendingWrite = scope.launch {
            delay(500)
            flushPending()
        }
    }

    private suspend fun flushPending() {
        val ids = pendingIds.toList()
        if (ids.isEmpty()) return
        pendingIds.removeAll(ids.toSet())
        val snapshot = _sessions.value.filter { it.id in ids }
        if (snapshot.isEmpty()) return
        runCatching {
            db.withWriteTransaction {
                snapshot.forEach { session ->
                    db.chatDao().replaceSession(session.toRow(), session.toMessageRows())
                }
            }
        }
    }

    /** 启动时读库；库是空的就尝试把旧 JSON 导进来。 */
    private fun load(): List<ChatSession> = runBlocking(Dispatchers.IO) {
        val fromDb = runCatching {
            db.chatDao().loadAll().map { it.toDomain() }
        }.getOrElse { emptyList() }
        if (fromDb.isNotEmpty()) fromDb else importLegacy()
    }

    private suspend fun importLegacy(): List<ChatSession> {
        if (!legacyFile.isFile) return emptyList()
        val migrated = runCatching {
            val text = legacyFile.readText()
            if (text.isBlank()) emptyList() else AppJson.decodeFromString<List<ChatSession>>(text)
        }.getOrElse {
            // 文件损坏就备份一份，别让用户的历史对话被下次写入直接覆盖掉
            runCatching { legacyFile.renameTo(File(legacyFile.parentFile, "sessions.corrupt.json")) }
            emptyList()
        }
        if (migrated.isNotEmpty()) {
            db.withWriteTransaction {
                migrated.forEach { session ->
                    db.chatDao().replaceSession(session.toRow(), session.toMessageRows())
                }
            }
        }
        // 导入完成后旧文件改名留档，下次启动不再重复导入
        runCatching { legacyFile.renameTo(File(legacyFile.parentFile, "sessions.json.migrated")) }
        return migrated.sortedByDescending { it.updatedAt }
    }
}
