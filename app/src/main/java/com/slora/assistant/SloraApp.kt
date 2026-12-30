package com.slora.assistant

import android.app.Application
import com.slora.assistant.core.AppSettings
import com.slora.assistant.core.AttachmentStore
import com.slora.assistant.core.ChatRepository
import com.slora.assistant.core.SecureKeyStore
import com.slora.assistant.core.SloraDatabase
import com.slora.assistant.automation.ReminderScheduler

class SloraApp : Application() {
    val settings: AppSettings = AppSettings(this)
    val secureKeyStore: SecureKeyStore = SecureKeyStore(this)
    val database: SloraDatabase = SloraDatabase(this)
    val attachmentStore: AttachmentStore = AttachmentStore(this)
    val repository: ChatRepository by lazy { ChatRepository(this) }

    override fun onCreate() {
        super.onCreate()
        try {
            secureKeyStore.getKey()
        } catch (_: Exception) {
        }
        ReminderScheduler.ensureReminderChannel(this)
    }
}
