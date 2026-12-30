package com.slora.assistant.automation

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.slora.assistant.core.PendingAction
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AccessibilityStatus { DISABLED, ENABLED_NOT_CONNECTED, CONNECTED }

object AutomationEngine {
    private val _running: MutableStateFlow<String?> = MutableStateFlow(null)
    val running: StateFlow<String?> = _running.asStateFlow()

    fun isBusy(): Boolean = _running.value != null

    fun setRunning(label: String?) {
        _running.value = label
    }

    fun start(context: Context, chatId: Long, messageId: Long, action: PendingAction): Boolean {
        if (isBusy()) return false
        _running.value = action.title
        val intent = Intent(context, AutomationService::class.java).apply {
            action = AutomationService.ACTION_START
            putExtra(AutomationService.EXTRA_ACTION_JSON, action.toJson())
            putExtra(AutomationService.EXTRA_MESSAGE_ID, messageId)
            putExtra(AutomationService.EXTRA_CHAT_ID, chatId)
        }
        return try {
            ContextCompat.startForegroundService(context, intent)
            true
        } catch (_: Exception) {
            _running.value = null
            false
        }
    }

    /** Immediate, in-memory stop. Any task that was running fails closed and cannot resume. */
    fun stop(context: Context) {
        AutomationSession.close("Stopped by user.")
        val active = AutomationService.activeInstance
        if (active != null) {
            active.requestStop("Stopped by you. No further actions were performed.")
        } else {
            _running.value = null
        }
    }

    fun accessibilityEnabledInSettings(context: Context): Boolean {
        val expected = ComponentName(context, AutomationAccessibilityService::class.java)
        val raw = try {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        } catch (_: Exception) {
            null
        }
        if (raw == null) return false
        return raw.split(':').any { part ->
            val cn = ComponentName.unflattenFromString(part.trim()) ?: return@any false
            cn.packageName == expected.packageName && cn.className == expected.className
        }
    }

    fun accessibilityStatus(context: Context): AccessibilityStatus {
        return when {
            !accessibilityEnabledInSettings(context) -> AccessibilityStatus.DISABLED
            AutomationAccessibilityService.isConnected() -> AccessibilityStatus.CONNECTED
            else -> AccessibilityStatus.ENABLED_NOT_CONNECTED
        }
    }
}

class AutomationStopReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == ACTION_STOP) {
            AutomationEngine.stop(context.applicationContext)
        }
    }

    companion object {
        const val ACTION_STOP = "com.slora.assistant.action.AUTOMATION_STOP"
    }
}
