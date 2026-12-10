package com.example.data.local

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

interface MessageInboxStore {
    val conversations: Flow<List<ConversationEntity>>
    val messages: Flow<List<MessageEntity>>

    suspend fun saveCapturedMessage(
        text: String,
        glossSequence: String,
        confidence: Float,
        signCount: Int,
        timestampMs: Long = System.currentTimeMillis()
    ): Long

    suspend fun deleteMessage(messageId: Long)

    suspend fun clearInbox()
}

class RoomMessageInboxRepository(
    private val dao: InboxDao,
    private val onCompactStorage: () -> Unit = {}
) : MessageInboxStore {

    override val conversations: Flow<List<ConversationEntity>> = dao.observeConversations(limit = 50)
    override val messages: Flow<List<MessageEntity>> = dao.observeAllMessages(limit = 100)

    override suspend fun saveCapturedMessage(
        text: String,
        glossSequence: String,
        confidence: Float,
        signCount: Int,
        timestampMs: Long
    ): Long {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) return -1L

        val existing = dao.getLatestConversation()
        val conversationId = if (existing == null) {
            dao.upsertConversation(
                ConversationEntity(
                    title = DEFAULT_CONVERSATION_TITLE,
                    lastMessagePreview = cleanText,
                    updatedAtMs = timestampMs
                )
            )
        } else {
            dao.upsertConversation(
                existing.copy(
                    lastMessagePreview = cleanText,
                    updatedAtMs = timestampMs
                )
            )
            existing.id
        }

        val insertedId = dao.insertMessage(
            MessageEntity(
                conversationId = conversationId,
                text = cleanText,
                glossSequence = glossSequence,
                confidence = confidence,
                signCount = signCount,
                timestampMs = timestampMs
            )
        )
        dao.pruneOlderMessages(MAX_RETAINED_MESSAGES)
        return insertedId
    }

    override suspend fun deleteMessage(messageId: Long) {
        dao.deleteMessageById(messageId)
        compactStorage()
    }

    override suspend fun clearInbox() {
        dao.clearAllConversations()
        compactStorage()
    }

    private suspend fun compactStorage() {
        withContext(Dispatchers.IO) {
            runCatching { onCompactStorage() }
        }
    }

    companion object {
        private const val DEFAULT_CONVERSATION_TITLE = "Live Sign Session"
        const val MAX_RETAINED_MESSAGES = 200
    }
}

class InMemoryMessageInboxStore : MessageInboxStore {
    private val _conversations = MutableStateFlow<List<ConversationEntity>>(emptyList())
    override val conversations: Flow<List<ConversationEntity>> = _conversations.asStateFlow()

    private val _messages = MutableStateFlow<List<MessageEntity>>(emptyList())
    override val messages: Flow<List<MessageEntity>> = _messages.asStateFlow()

    private var nextMessageId = 1L

    override suspend fun saveCapturedMessage(
        text: String,
        glossSequence: String,
        confidence: Float,
        signCount: Int,
        timestampMs: Long
    ): Long {
        val clean = text.trim()
        if (clean.isEmpty()) return -1L
        val conversation = ConversationEntity(
            id = 1L,
            title = "Live Sign Session",
            lastMessagePreview = clean,
            updatedAtMs = timestampMs
        )
        _conversations.value = listOf(conversation)
        val id = nextMessageId++
        val message = MessageEntity(
            id = id,
            conversationId = 1L,
            text = clean,
            glossSequence = glossSequence,
            confidence = confidence,
            signCount = signCount,
            timestampMs = timestampMs
        )
        _messages.value = (listOf(message) + _messages.value)
            .take(RoomMessageInboxRepository.MAX_RETAINED_MESSAGES)
        return id
    }

    override suspend fun deleteMessage(messageId: Long) {
        _messages.value = _messages.value.filterNot { it.id == messageId }
    }

    override suspend fun clearInbox() {
        _messages.value = emptyList()
        _conversations.value = emptyList()
    }
}
