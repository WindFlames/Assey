package io.savant.assey.data.chat

import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Embedded
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.Insert
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Relation
import androidx.room3.RoomDatabase
import androidx.room3.Transaction
import androidx.room3.Upsert
import io.savant.assey.domain.ChatMessage
import io.savant.assey.domain.ChatRole
import io.savant.assey.domain.ChatSession
import kotlin.time.Instant

/**
 * 会话历史记录的 Room 存储层。
 *
 * 拆成两张表：会话一行，消息随所属会话级联删除（onDelete = CASCADE）。
 * 消息用 (sessionId, messageId) 做主键，另存一个 orderIndex 记录原始顺序 ——
 * 时间戳在同一毫秒内可能撞车，靠它排序才稳。
 *
 * 领域模型（domain/Chat.kt）不直接当 Entity 用：Room 的注解会顺着序列化器
 * 把 Instant 一类类型牵进表结构，映射边界留在本文件里，改动互不牵连。
 */
@Entity(tableName = "chat_sessions")
data class ChatSessionEntity(
    @PrimaryKey val id: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(
    tableName = "chat_messages",
    primaryKeys = ["sessionId", "messageId"],
    foreignKeys = [
        ForeignKey(
            entity = ChatSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("sessionId")]
)
data class ChatMessageEntity(
    val sessionId: String,
    val messageId: String,
    val orderIndex: Int,
    val role: String,
    val content: String,
    val createdAt: Long,
    val error: Boolean
)

/** 一次查询带出会话及其全部消息，免得上层自己拼。 */
data class SessionWithMessages(
    @Embedded val session: ChatSessionEntity,
    // Room3 的 @Relation 参数改成了复数数组（parentColumns/entityColumns），语义同 Room2 的单数形式
    @Relation(parentColumns = ["id"], entityColumns = ["sessionId"])
    val messages: List<ChatMessageEntity>
)

@Dao
interface ChatDao {

    @Transaction
    @Query("SELECT * FROM chat_sessions ORDER BY updatedAt DESC")
    suspend fun loadAll(): List<SessionWithMessages>

    @Upsert
    suspend fun upsertSession(session: ChatSessionEntity)

    @Insert
    suspend fun insertMessages(messages: List<ChatMessageEntity>)

    @Query("DELETE FROM chat_messages WHERE sessionId = :sessionId")
    suspend fun clearMessages(sessionId: String)

    @Query("DELETE FROM chat_sessions WHERE id = :sessionId")
    suspend fun deleteSession(sessionId: String)

    /**
     * 会话内容整体重写：消息列表在流式输出里每轮都变，
     * 与其逐条 diff，不如事务里删干净再重插，顺序永远和内存一致。
     */
    @Transaction
    suspend fun replaceSession(session: ChatSessionEntity, messages: List<ChatMessageEntity>) {
        upsertSession(session)
        clearMessages(session.id)
        if (messages.isNotEmpty()) insertMessages(messages)
    }
}

@Database(
    entities = [ChatSessionEntity::class, ChatMessageEntity::class],
    version = 1,
    // schema JSON 导到 schemas/（Room3 Gradle 插件的 schemaDirectory）：改表结构时
    // 靠这些文件核对兼容性、写迁移测试，别再关掉
    exportSchema = true
)
abstract class ChatDatabase : RoomDatabase() {
    abstract fun chatDao(): ChatDao
}

// —— 下面是 Room 行与领域模型的映射边界 ——

fun SessionWithMessages.toDomain(): ChatSession = ChatSession(
    id = session.id,
    title = session.title,
    createdAt = Instant.fromEpochMilliseconds(session.createdAt),
    updatedAt = Instant.fromEpochMilliseconds(session.updatedAt),
    messages = messages.sortedBy { it.orderIndex }.map { it.toDomain() }
)

private fun ChatMessageEntity.toDomain(): ChatMessage = ChatMessage(
    id = messageId,
    // 枚举按 name 存，读取失败回落到 USER，和旧 JSON 的容错口径一致
    role = runCatching { ChatRole.valueOf(role) }.getOrDefault(ChatRole.USER),
    content = content,
    createdAt = Instant.fromEpochMilliseconds(createdAt),
    error = error
)

fun ChatSession.toRow(): ChatSessionEntity = ChatSessionEntity(
    id = id,
    title = title,
    createdAt = createdAt.toEpochMilliseconds(),
    updatedAt = updatedAt.toEpochMilliseconds()
)

fun ChatSession.toMessageRows(): List<ChatMessageEntity> = messages.mapIndexed { index, message ->
    ChatMessageEntity(
        sessionId = id,
        messageId = message.id,
        orderIndex = index,
        role = message.role.name,
        content = message.content,
        createdAt = message.createdAt.toEpochMilliseconds(),
        error = message.error
    )
}
