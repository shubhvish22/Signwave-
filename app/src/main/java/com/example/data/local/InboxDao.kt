package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface InboxDao {
    @Query("SELECT * FROM conversations ORDER BY updatedAtMs DESC LIMIT :limit")
    fun observeConversations(limit: Int = 50): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations ORDER BY updatedAtMs DESC LIMIT 1")
    suspend fun getLatestConversation(): ConversationEntity?

    @Query("SELECT * FROM messages ORDER BY timestampMs DESC LIMIT :limit")
    fun observeAllMessages(limit: Int = 100): Flow<List<MessageEntity>>

    @Query("SELECT COUNT(*) FROM messages")
    fun observeMessageCount(): Flow<Int>

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY timestampMs DESC LIMIT :limit")
    fun observeMessagesForConversation(conversationId: Long, limit: Int = 100): Flow<List<MessageEntity>>

    @Insert
    suspend fun insertConversation(conversation: ConversationEntity): Long

    @Query("UPDATE conversations SET lastMessagePreview = :lastMessagePreview, updatedAtMs = :updatedAtMs WHERE id = :id")
    suspend fun updateConversationPreview(id: Long, lastMessagePreview: String, updatedAtMs: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: MessageEntity): Long

    @Query("DELETE FROM messages WHERE id = :messageId")
    suspend fun deleteMessageById(messageId: Long)

    @Query("DELETE FROM messages WHERE id NOT IN (SELECT id FROM messages ORDER BY timestampMs DESC LIMIT :maxRetained)")
    suspend fun pruneOlderMessages(maxRetained: Int)

    @Query("DELETE FROM messages WHERE timestampMs < :cutoffMs")
    suspend fun deleteMessagesOlderThan(cutoffMs: Long)

    @Query("DELETE FROM conversations WHERE id = :conversationId")
    suspend fun deleteConversationById(conversationId: Long)

    @Query("DELETE FROM conversations")
    suspend fun clearAllConversations()
}
