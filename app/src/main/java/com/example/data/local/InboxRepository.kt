package com.example.data.local

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

interface MessageInboxStore {
    val conversations: Flow<List<ConversationEntity>>
    val messages: Flow<List<MessageEntity>>
    val totalMessageCount: Flow<Int>

    fun loadNextPage()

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

@OptIn(ExperimentalCoroutinesApi::class)
class RoomMessageInboxRepository(
    private val dao: InboxDao,
    private val onCompactStorage: () -> Unit = {}
) : MessageInboxStore {

    private val visibleLimit = MutableStateFlow(PAGE_SIZE)

    override val conversations: Flow<List<ConversationEntity>> = dao.observeConversations(limit = 50)
    override val messages: Flow<List<MessageEntity>> = visibleLimit.flatMapLatest { limit ->
        dao.observeAllMessages(limit = limit)
    }
    override val totalMessageCount: Flow<Int> = dao.observeMessageCount()

    override fun loadNextPage() {
        visibleLimit.update { current ->
            (current + PAGE_SIZE).coerceAtMost(MAX_RETAINED_MESSAGES)
        }
    }

    override suspend fun saveCapturedMessage(
        text: String,
        glossSequence: String,
        confidence: Float,
        signCount: Int,
        timestampMs: Long
    ): Long {
        val cleanText = com.example.security.InputSanitizer.sanitizePlainText(text)
        if (cleanText.isEmpty()) return -1L
        val cleanGloss = com.example.security.InputSanitizer.sanitizePlainText(
            glossSequence,
            com.example.security.InputSanitizer.MAX_GLOSS_LENGTH
        )
        val safeConfidence = com.example.security.InputSanitizer.sanitizeConfidence(confidence)
        val safeSignCount = signCount.coerceAtLeast(0)

        val existing = dao.getLatestConversation()
        val conversationId = if (existing == null) {
            dao.insertConversation(
                ConversationEntity(
                    title = DEFAULT_CONVERSATION_TITLE,
                    lastMessagePreview = cleanText,
                    updatedAtMs = timestampMs
                )
            )
        } else {
            dao.updateConversationPreview(
                id = existing.id,
                lastMessagePreview = cleanText,
                updatedAtMs = timestampMs
            )
            existing.id
        }

        val insertedId = dao.insertMessage(
            MessageEntity(
                conversationId = conversationId,
                text = cleanText,
                glossSequence = cleanGloss,
                confidence = safeConfidence,
                signCount = safeSignCount,
                timestampMs = timestampMs
            )
        )
        dao.pruneOlderMessages(MAX_RETAINED_MESSAGES)
        val expiryCutoff = timestampMs - MESSAGE_RETENTION_MS
        if (expiryCutoff > 0L) {
            dao.deleteMessagesOlderThan(expiryCutoff)
        }
        return insertedId
    }

    override suspend fun deleteMessage(messageId: Long) {
        dao.deleteMessageById(messageId)
        compactStorage()
    }

    override suspend fun clearInbox() {
        dao.clearAllConversations()
        visibleLimit.value = PAGE_SIZE
        compactStorage()
    }

    private suspend fun compactStorage() {
        withContext(Dispatchers.IO) {
            runCatching { onCompactStorage() }
        }
    }

    companion object {
        private const val DEFAULT_CONVERSATION_TITLE = "Live Sign Session"
        const val PAGE_SIZE = 25
        const val MAX_RETAINED_MESSAGES = 200
        const val MESSAGE_RETENTION_MS = 30L * 24L * 60L * 60L * 1000L
    }
}

class InMemoryMessageInboxStore : MessageInboxStore {
    private val _conversations = MutableStateFlow<List<ConversationEntity>>(emptyList())
    override val conversations: Flow<List<ConversationEntity>> = _conversations.asStateFlow()

    private val allMessages = MutableStateFlow<List<MessageEntity>>(emptyList())
    private val visibleLimit = MutableStateFlow(RoomMessageInboxRepository.PAGE_SIZE)

    override val messages: Flow<List<MessageEntity>> = combine(allMessages, visibleLimit) { list, limit ->
        list.take(limit)
    }

    override val totalMessageCount: Flow<Int> = allMessages.map { it.size }

    private var nextMessageId = 1L

    override fun loadNextPage() {
        visibleLimit.update { current ->
            (current + RoomMessageInboxRepository.PAGE_SIZE)
                .coerceAtMost(RoomMessageInboxRepository.MAX_RETAINED_MESSAGES)
        }
    }

    override suspend fun saveCapturedMessage(
        text: String,
        glossSequence: String,
        confidence: Float,
        signCount: Int,
        timestampMs: Long
    ): Long {
        val clean = com.example.security.InputSanitizer.sanitizePlainText(text)
        if (clean.isEmpty()) return -1L
        val cleanGloss = com.example.security.InputSanitizer.sanitizePlainText(
            glossSequence,
            com.example.security.InputSanitizer.MAX_GLOSS_LENGTH
        )
        val safeConfidence = com.example.security.InputSanitizer.sanitizeConfidence(confidence)
        val safeSignCount = signCount.coerceAtLeast(0)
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
            glossSequence = cleanGloss,
            confidence = safeConfidence,
            signCount = safeSignCount,
            timestampMs = timestampMs
        )
        allMessages.value = (listOf(message) + allMessages.value)
            .take(RoomMessageInboxRepository.MAX_RETAINED_MESSAGES)
        return id
    }

    override suspend fun deleteMessage(messageId: Long) {
        allMessages.value = allMessages.value.filterNot { it.id == messageId }
    }

    override suspend fun clearInbox() {
        allMessages.value = emptyList()
        _conversations.value = emptyList()
        visibleLimit.value = RoomMessageInboxRepository.PAGE_SIZE
    }
}
