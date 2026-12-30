package com.slora.assistant

import android.app.Application
import com.slora.assistant.automation.ReminderScheduler
import com.slora.assistant.core.AppSettings
import com.slora.assistant.core.AttachmentStore
import com.slora.assistant.core.ChatRepository
import com.slora.assistant.core.SecureKeyStore
import com.slora.assistant.core.SloraDatabase

class SloraApp : Application() {
    lateinit var settings: AppSettings
        private set
    lateinit var secureKeyStore: SecureKeyStore
        private set
    lateinit var database: SloraDatabase
        private set
    lateinit var attachmentStore: AttachmentStore
        private set
    lateinit var repository: ChatRepository
        private set

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        settings = AppSettings(this)
        secureKeyStore = SecureKeyStore(this)
        database = SloraDatabase(this)
        attachmentStore = AttachmentStore(this)
        repository = ChatRepository(this)
        try {
            // Warm up key access only if a key is already stored; no-op on fresh install.
            secureKeyStore.getKey()
        } catch (_: Exception) {
        }
        try {
            ReminderScheduler.ensureReminderChannel(this)
        } catch (_: Exception) {
        }
    }
}
