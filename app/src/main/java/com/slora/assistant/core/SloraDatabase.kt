package com.slora.assistant.core

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class SloraDatabase(context: Context) : SQLiteOpenHelper(
    context.applicationContext, DB_NAME, null, DB_VERSION
) {
    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE chats (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                summary TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE messages (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                chat_id INTEGER NOT NULL,
                role TEXT NOT NULL,
                content TEXT NOT NULL DEFAULT '',
                attachment_path TEXT,
                attachment_mime TEXT,
                attachment_name TEXT,
                action_json TEXT,
                created_at INTEGER NOT NULL,
                FOREIGN KEY(chat_id) REFERENCES chats(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_messages_chat ON messages(chat_id, id)")
        db.execSQL(
            """
            CREATE TABLE reminders (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                text TEXT NOT NULL,
                trigger_at INTEGER NOT NULL,
                created_at INTEGER NOT NULL,
                fired INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Version 1 is the initial schema. Future migrations should be additive.
    }

    fun insertChat(title: String, now: Long = System.currentTimeMillis()): Long {
        val values = ContentValues().apply {
            put("title", title)
            put("created_at", now)
            put("updated_at", now)
            put("summary", "")
        }
        return writableDatabase.insertOrThrow("chats", null, values)
    }

    fun getChats(): List<Chat> {
        val result = ArrayList<Chat>()
        readableDatabase.query(
            "chats", arrayOf("id", "title", "created_at", "updated_at", "summary"),
            null, null, null, null, "updated_at DESC"
        ).use { c ->
            while (c.moveToNext()) result.add(c.toChat())
        }
        return result
    }

    fun getChat(id: Long): Chat? {
        readableDatabase.query(
            "chats", arrayOf("id", "title", "created_at", "updated_at", "summary"),
            "id=?", arrayOf(id.toString()), null, null, null, "1"
        ).use { c ->
            return if (c.moveToFirst()) c.toChat() else null
        }
    }

    fun renameChat(id: Long, title: String) {
        val values = ContentValues().apply {
            put("title", title)
            put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.update("chats", values, "id=?", arrayOf(id.toString()))
    }

    fun updateChatSummary(id: Long, summary: String) {
        val values = ContentValues().apply { put("summary", summary) }
        writableDatabase.update("chats", values, "id=?", arrayOf(id.toString()))
    }

    fun touchChat(id: Long, now: Long = System.currentTimeMillis()) {
        val values = ContentValues().apply { put("updated_at", now) }
        writableDatabase.update("chats", values, "id=?", arrayOf(id.toString()))
    }

    fun deleteChat(id: Long) {
        writableDatabase.delete("chats", "id=?", arrayOf(id.toString()))
    }

    fun clearHistory() {
        writableDatabase.delete("messages", null, null)
        writableDatabase.delete("chats", null, null)
    }

    fun insertMessage(
        chatId: Long,
        role: String,
        content: String,
        attachment: Attachment? = null,
        action: PendingAction? = null,
        now: Long = System.currentTimeMillis()
    ): Long {
        val values = ContentValues().apply {
            put("chat_id", chatId)
            put("role", role)
            put("content", content)
            if (attachment != null) {
                put("attachment_path", attachment.path)
                put("attachment_mime", attachment.mime)
                put("attachment_name", attachment.name)
            }
            if (action != null) put("action_json", action.toJson())
            put("created_at", now)
        }
        return writableDatabase.insertOrThrow("messages", null, values)
    }

    fun updateAction(messageId: Long, action: PendingAction) {
        val values = ContentValues().apply { put("action_json", action.toJson()) }
        writableDatabase.update("messages", values, "id=?", arrayOf(messageId.toString()))
    }

    fun updateMessageContent(messageId: Long, content: String) {
        val values = ContentValues().apply { put("content", content) }
        writableDatabase.update("messages", values, "id=?", arrayOf(messageId.toString()))
    }

    fun getMessages(chatId: Long): List<ChatMessage> {
        val result = ArrayList<ChatMessage>()
        readableDatabase.query(
            "messages",
            arrayOf(
                "id", "chat_id", "role", "content", "attachment_path", "attachment_mime",
                "attachment_name", "action_json", "created_at"
            ),
            "chat_id=?", arrayOf(chatId.toString()), null, null, "id ASC"
        ).use { c ->
            while (c.moveToNext()) result.add(c.toMessage())
        }
        return result
    }

    fun countMessages(chatId: Long): Int {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM messages WHERE chat_id=?", arrayOf(chatId.toString())).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    fun insertReminder(text: String, triggerAt: Long, now: Long = System.currentTimeMillis()): Long {
        val values = ContentValues().apply {
            put("text", text)
            put("trigger_at", triggerAt)
            put("created_at", now)
            put("fired", 0)
        }
        return writableDatabase.insertOrThrow("reminders", null, values)
    }

    fun markReminderFired(id: Long) {
        val values = ContentValues().apply { put("fired", 1) }
        writableDatabase.update("reminders", values, "id=?", arrayOf(id.toString()))
    }

    fun getPendingReminders(after: Long = System.currentTimeMillis()): List<Reminder> {
        val result = ArrayList<Reminder>()
        readableDatabase.query(
            "reminders", arrayOf("id", "text", "trigger_at", "fired"),
            "fired=0 AND trigger_at>?", arrayOf(after.toString()), null, null, "trigger_at ASC"
        ).use { c ->
            while (c.moveToNext()) {
                result.add(
                    Reminder(
                        id = c.getLong(0),
                        text = c.getString(1),
                        triggerAt = c.getLong(2),
                        fired = c.getInt(3) != 0
                    )
                )
            }
        }
        return result
    }

    fun getReminder(id: Long): Reminder? {
        readableDatabase.query(
            "reminders", arrayOf("id", "text", "trigger_at", "fired"),
            "id=?", arrayOf(id.toString()), null, null, null, "1"
        ).use { c ->
            return if (c.moveToFirst()) Reminder(c.getLong(0), c.getString(1), c.getLong(2), c.getInt(3) != 0) else null
        }
    }

    private fun Cursor.toChat(): Chat = Chat(
        id = getLong(0),
        title = getString(1),
        createdAt = getLong(2),
        updatedAt = getLong(3),
        summary = getString(4) ?: ""
    )

    private fun Cursor.toMessage(): ChatMessage {
        val attachPath = getStringOrNull(4)
        val attachment = if (attachPath != null) {
            Attachment(
                path = attachPath,
                mime = getString(5) ?: "application/octet-stream",
                name = getString(6) ?: "Attachment"
            )
        } else null
        return ChatMessage(
            id = getLong(0),
            chatId = getLong(1),
            role = getString(2),
            content = getString(3) ?: "",
            attachment = attachment,
            action = PendingAction.fromJson(getStringOrNull(7)),
            createdAt = getLong(8)
        )
    }

    private fun Cursor.getStringOrNull(index: Int): String? = if (isNull(index)) null else getString(index)

    companion object {
        private const val DB_NAME = "slora.db"
        private const val DB_VERSION = 1
    }
}
