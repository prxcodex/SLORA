package com.slora.assistant.core

import com.slora.assistant.SloraApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Single source of truth for chats and messages. StateFlows stay in sync across
 * the chat screen, live voice screen and the automation foreground service.
 */
class ChatRepository(private val app: SloraApp) {
    private val db: SloraDatabase = app.database
    private val mutex = Mutex()

    private val _chats = MutableStateFlow<List<Chat>>(emptyList())
    val chats: StateFlow<List<Chat>> = _chats.asStateFlow()

    private val _activeChatId = MutableStateFlow<Long?>(null)
    val activeChatId: StateFlow<Long?> = _activeChatId.asStateFlow()

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    suspend fun loadChats() = withContext(Dispatchers.IO) {
        mutex.withLock { _chats.value = db.getChats() }
    }

    suspend fun newChat() = withContext(Dispatchers.IO) {
        mutex.withLock {
            _activeChatId.value = null
            _messages.value = emptyList()
        }
    }

    suspend fun selectChat(id: Long) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val chat = db.getChat(id) ?: return@withLock
            _activeChatId.value = id
            _messages.value = db.getMessages(id)
        }
    }

    suspend fun ensureChat(firstMessage: String): Long = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _activeChatId.value
            if (current != null && db.getChat(current) != null) return@withLock current
            val id = db.insertChat(PromptBuilder.titleFor(firstMessage))
            _activeChatId.value = id
            _messages.value = emptyList()
            _chats.value = db.getChats()
            id
        }
    }

    suspend fun appendMessage(
        chatId: Long,
        role: String,
        content: String,
        attachment: Attachment? = null,
        action: PendingAction? = null
    ): ChatMessage = withContext(Dispatchers.IO) {
        mutex.withLock {
            val now = System.currentTimeMillis()
            val id = db.insertMessage(chatId, role, content, attachment, action, now)
            db.touchChat(chatId, now)
            val message = ChatMessage(id, chatId, role, content, attachment, action, now)
            if (_activeChatId.value == chatId) _messages.value = db.getMessages(chatId)
            _chats.value = db.getChats()
            message
        }
    }

    suspend fun updateAction(messageId: Long, action: PendingAction) = withContext(Dispatchers.IO) {
        mutex.withLock {
            db.updateAction(messageId, action)
            val active = _activeChatId.value
            if (active != null) _messages.value = db.getMessages(active)
        }
    }

    suspend fun renameChat(id: Long, newTitle: String) = withContext(Dispatchers.IO) {
        val clean = newTitle.trim().take(80)
        if (clean.isEmpty()) return@withContext
        mutex.withLock {
            db.renameChat(id, clean)
            _chats.value = db.getChats()
        }
    }

    suspend fun deleteChat(id: Long) = withContext(Dispatchers.IO) {
        mutex.withLock {
            db.deleteChat(id)
            if (_activeChatId.value == id) {
                _activeChatId.value = null
                _messages.value = emptyList()
            }
            _chats.value = db.getChats()
        }
    }

    suspend fun clearAllHistory() = withContext(Dispatchers.IO) {
        mutex.withLock {
            db.clearHistory()
            _activeChatId.value = null
            _messages.value = emptyList()
            _chats.value = db.getChats()
            app.attachmentStore.clearAttachments()
        }
    }

    suspend fun updateSummary(chatId: Long, summary: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            db.updateChatSummary(chatId, summary)
            _chats.value = db.getChats()
        }
    }

    /** Working copy for background jobs without mutating UI state. */
    suspend fun snapshotMessages(chatId: Long): List<ChatMessage> = withContext(Dispatchers.IO) {
        mutex.withLock { db.getMessages(chatId) }
    }

    suspend fun snapshotChat(chatId: Long): Chat? = withContext(Dispatchers.IO) {
        mutex.withLock { db.getChat(chatId) }
    }

    suspend fun activeChatIdSnapshot(): Long? = _activeChatId.value
}
