package com.slora.assistant.automation

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * System-bound accessibility service. It is inert by default:
 *  - it never handles or stores accessibility events,
 *  - it never reads the screen unless an approved SLORA UI step opens AutomationSession,
 *  - AutomationSession is closed immediately after the single approved step (or on any error).
 */
class AutomationAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _connected.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Intentionally empty. SLORA never monitors the screen or typed content.
    }

    override fun onInterrupt() {
        // The active task (if any) times out or is stopped by AutomationEngine.
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        detach()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        detach()
        super.onDestroy()
    }

    private fun detach() {
        if (instance === this) {
            instance = null
            _connected.value = false
        }
        AutomationSession.close("Accessibility service disconnected.")
    }

    /** Only called while AutomationSession is open for an approved task. */
    fun activeRoot(): AccessibilityNodeInfo? {
        return try {
            rootInActiveWindow
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        @Volatile
        private var instance: AutomationAccessibilityService? = null

        private val _connected = MutableStateFlow(false)
        val connected: StateFlow<Boolean> = _connected.asStateFlow()

        fun current(): AutomationAccessibilityService? = instance

        fun isConnected(): Boolean = instance != null
    }
}
