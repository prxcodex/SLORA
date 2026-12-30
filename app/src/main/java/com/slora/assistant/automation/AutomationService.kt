package com.slora.assistant.automation

import android.accessibilityservice.AccessibilityService
import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.IBinder
import android.provider.AlarmClock
import android.provider.Settings
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import com.slora.assistant.MainActivity
import com.slora.assistant.R
import com.slora.assistant.SloraApp
import com.slora.assistant.core.ActionStatus
import com.slora.assistant.core.ActionStep
import com.slora.assistant.core.ActionTypes
import com.slora.assistant.core.PendingAction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Short-lived foreground service that executes exactly one approved action plan.
 * It shows a persistent STOP notification, enforces a hard timeout, and can be
 * killed by the user at any moment.
 */
class AutomationService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var taskJob: Job? = null

    @Volatile
    private var stopRequested = false

    @Volatile
    private var stopMessage: String? = null

    private class TaskFailure(message: String) : Exception(message)

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        ensureChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            requestStop("Stopped by you. No further actions were performed.")
            return START_NOT_STICKY
        }
        if (intent?.action != ACTION_START) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (taskJob?.isActive == true) {
            // Never queue or overlap automation tasks.
            return START_NOT_STICKY
        }
        val action = PendingAction.fromJson(intent.getStringExtra(EXTRA_ACTION_JSON))
        val messageId = intent.getLongExtra(EXTRA_MESSAGE_ID, -1L)
        val chatId = intent.getLongExtra(EXTRA_CHAT_ID, -1L)
        if (action == null || messageId < 0 || chatId < 0) {
            cleanup()
            return START_NOT_STICKY
        }
        try {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE
            } else 0
            ServiceCompat.startForeground(this, NOTIF_ID, buildNotification(action.title, "Starting your approved task…"), type)
        } catch (_: Exception) {
            taskJob = serviceScope.launch {
                finish(chatId, messageId, action, ActionStatus.FAILED, "Android didn't allow the automation service to start. Nothing was done.")
                cleanup()
            }
            return START_NOT_STICKY
        }
        taskJob = serviceScope.launch { execute(chatId, messageId, action) }
        return START_NOT_STICKY
    }

    fun requestStop(message: String) {
        stopRequested = true
        stopMessage = message
        AutomationSession.close(message)
        val job = taskJob
        if (job != null && job.isActive) {
            job.cancel(CancellationException(message))
        } else {
            cleanup()
        }
    }

    override fun onDestroy() {
        AutomationSession.close("Automation service ended.")
        serviceScope.cancel()
        if (activeInstance === this) {
            activeInstance = null
            AutomationEngine.setRunning(null)
        }
        super.onDestroy()
    }

    private suspend fun execute(chatId: Long, messageId: Long, action: PendingAction) {
        val app = application as SloraApp
        val repo = app.repository
        var lastResult = ""
        try {
            repo.updateAction(messageId, action.copy(status = ActionStatus.RUNNING, result = null))
            for ((index, step) in action.steps.withIndex()) {
                if (stopRequested) throw CancellationException(stopMessage ?: "Stopped by you.")
                if (!serviceScope.isActive) throw CancellationException("The task was stopped.")
                updateNotification(action.title, "Step ${index + 1} of ${action.steps.size}: ${step.title}")
                lastResult = executeStep(step, action.id)
                delay(300)
            }
            finish(chatId, messageId, action, ActionStatus.COMPLETED, lastResult)
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                finish(chatId, messageId, action, ActionStatus.STOPPED, stopMessage ?: e.message ?: "Stopped. No further actions were performed.")
            }
        } catch (e: TaskFailure) {
            finish(chatId, messageId, action, ActionStatus.FAILED, e.message ?: "The task could not be completed safely.")
        } catch (e: Exception) {
            finish(chatId, messageId, action, ActionStatus.FAILED, "The task stopped unexpectedly. No further actions were performed.")
        } finally {
            cleanup()
        }
    }

    private suspend fun finish(chatId: Long, messageId: Long, action: PendingAction, status: String, result: String) {
        val app = application as SloraApp
        val repo = app.repository
        val cleanResult = result.trim().take(600)
        val finalAction = action.copy(status = status, result = cleanResult)
        try {
            repo.updateAction(messageId, finalAction)
        } catch (_: Exception) {
        }
        try {
            val text = when (status) {
                ActionStatus.COMPLETED -> "Done — ${action.title}. $cleanResult"
                ActionStatus.STOPPED -> "Stopped — $cleanResult"
                else -> "I stopped without completing that: $cleanResult"
            }
            repo.appendMessage(chatId, com.slora.assistant.core.ChatMessage.ROLE_ASSISTANT, text.trim())
        } catch (_: Exception) {
            // Chat may have been deleted while the task was running.
        }
    }

    private suspend fun executeStep(step: ActionStep, taskToken: String): String {
        if (stopRequested) throw CancellationException(stopMessage ?: "Stopped by you.")
        return when (step.type) {
            ActionTypes.OPEN_APP -> openApp(step)
            ActionTypes.OPEN_SETTING -> openSetting(step)
            ActionTypes.SET_ALARM -> setAlarm(step)
            ActionTypes.SET_REMINDER -> setReminder(step)
            ActionTypes.UI_TAP_TEXT, ActionTypes.UI_SCROLL, ActionTypes.UI_GLOBAL -> runUiStep(step, taskToken)
            else -> throw TaskFailure("That action isn't supported, so nothing was done.")
        }
    }

    private fun openApp(step: ActionStep): String {
        val pkg = step.param("package").orEmpty()
        val label = step.param("label").orEmpty().ifBlank { pkg }
        if (pkg.isBlank()) throw TaskFailure("The app wasn't specified, so nothing was opened.")
        if (SensitiveGuard.isSensitivePackage(pkg)) {
            throw TaskFailure("For your safety, banking, payment and authentication apps can't be opened by automation.")
        }
        val launch = packageManager.getLaunchIntentForPackage(pkg)
            ?: throw TaskFailure("$label isn't available on this phone anymore.")
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return try {
            startActivity(launch)
            "Opened $label."
        } catch (_: Exception) {
            throw TaskFailure("Android didn't let $label open. Nothing else was done.")
        }
    }

    private fun openSetting(step: ActionStep): String {
        val action = step.param("action").orEmpty()
        val label = step.param("label").orEmpty().ifBlank { "Settings" }
        if (!action.startsWith("android.settings.")) throw TaskFailure("That settings page isn't allowed.")
        val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (action == Settings.ACTION_APP_NOTIFICATION_SETTINGS) {
            intent.putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        }
        if (intent.resolveActivity(packageManager) == null) {
            // Fallback to the main settings screen if the specific page is unavailable.
            val fallback = Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (fallback.resolveActivity(packageManager) == null) {
                throw TaskFailure("The $label settings page isn't available on this phone.")
            }
            startActivity(fallback)
            return "Opened Settings (the $label page wasn't available on this device)."
        }
        return try {
            startActivity(intent)
            "Opened $label settings."
        } catch (_: Exception) {
            throw TaskFailure("Android didn't let the $label settings page open.")
        }
    }

    private fun setAlarm(step: ActionStep): String {
        val hour = step.param("hour")?.toIntOrNull() ?: throw TaskFailure("The alarm hour was invalid.")
        val minute = step.param("minute")?.toIntOrNull() ?: throw TaskFailure("The alarm minute was invalid.")
        if (hour !in 0..23 || minute !in 0..59) throw TaskFailure("The alarm time was invalid.")
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
        }
        if (intent.resolveActivity(packageManager) == null) throw TaskFailure("No Clock app is available to set an alarm.")
        val formatted = java.time.LocalTime.of(hour, minute)
            .format(java.time.format.DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH))
        return try {
            startActivity(intent)
            "Alarm requested for $formatted in the Clock app."
        } catch (_: Exception) {
            throw TaskFailure("The Clock app couldn't be opened, so no alarm was set.")
        }
    }

    private fun setReminder(step: ActionStep): String {
        val text = step.param("text").orEmpty()
        val triggerAt = step.param("triggerAt")?.toLongOrNull() ?: throw TaskFailure("The reminder time was invalid.")
        if (text.isBlank() || triggerAt <= System.currentTimeMillis()) throw TaskFailure("The reminder time has already passed.")
        ReminderScheduler.schedule(applicationContext, text, triggerAt)
        val formatted = SimpleDateFormat("EEE, d MMM 'at' h:mm a", Locale.ENGLISH).format(Date(triggerAt))
        val alarmManager = getSystemService(AlarmManager::class.java)
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager?.canScheduleExactAlarms() == true
        val whenText = if (exact) formatted else "around $formatted"
        val notificationsOn = NotificationManagerCompat.from(this).areNotificationsEnabled()
        return if (notificationsOn) {
            "Reminder scheduled for $whenText."
        } else {
            "Reminder saved for $whenText, but notifications are turned off, so allow SLORA notifications to receive the alert."
        }
    }

    // ---------------------------------------------------------------------
    // Accessibility-gated single on-screen step
    // ---------------------------------------------------------------------

    private suspend fun runUiStep(step: ActionStep, taskToken: String): String {
        val pkg = step.param("package").orEmpty()
        val label = step.param("label").orEmpty().ifBlank { pkg }
        val action = step.param("action").orEmpty()
        if (pkg.isBlank() || action.isBlank()) throw TaskFailure("The on-screen step was incomplete, so nothing was done.")
        if (SensitiveGuard.isSensitivePackage(pkg) || SensitiveGuard.isSystemSettings(pkg)) {
            throw TaskFailure("On-screen automation isn't allowed in banking, payment, authentication or system Settings screens.")
        }
        val service = AutomationAccessibilityService.current()
            ?: throw TaskFailure("Accessibility isn't connected. Enable SLORA Phone Control in Android's accessibility settings and try again. Nothing was done.")
        AutomationSession.open(taskToken, pkg, step.title)
        try {
            val root = waitForApprovedWindow(service, taskToken, pkg, label)
            ensureUnlockedAndOpen(taskToken, pkg)
            val result = when (action) {
                "tap_text" -> {
                    val target = step.param("target").orEmpty().trim()
                    if (target.isEmpty()) throw TaskFailure("No control label was given, so nothing was tapped.")
                    tapText(service, root, target, pkg, label, taskToken)
                }
                "scroll_down" -> scrollOnce(service, root, down = true, pkg = pkg, label = label, taskToken = taskToken)
                "scroll_up" -> scrollOnce(service, root, down = false, pkg = pkg, label = label, taskToken = taskToken)
                "back" -> globalAction(service, AccessibilityService.GLOBAL_ACTION_BACK, "Pressed Back once in $label.", taskToken, pkg)
                "home" -> globalAction(service, AccessibilityService.GLOBAL_ACTION_HOME, "Pressed Home from $label.", taskToken, pkg)
                "recents" -> globalAction(service, AccessibilityService.GLOBAL_ACTION_RECENTS, "Opened Recents from $label.", taskToken, pkg)
                "notifications" -> globalAction(service, AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS, "Opened the notification shade from $label.", taskToken, pkg)
                "quick_settings" -> globalAction(service, AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS, "Opened Quick Settings from $label.", taskToken, pkg)
                else -> throw TaskFailure("That on-screen action isn't supported, so nothing was done.")
            }
            delay(250)
            return result
        } finally {
            AutomationSession.close("Approved on-screen step finished.")
        }
    }

    private fun isDeviceLocked(): Boolean {
        val km = getSystemService(KeyguardManager::class.java)
        return km?.isDeviceLocked == true || km?.isKeyguardLocked == true
    }

    private suspend fun ensureUnlockedAndOpen(taskToken: String, pkg: String) {
        if (!AutomationSession.isOpenFor(taskToken) || stopRequested) {
            throw CancellationException("Stopped before acting.")
        }
        if (isDeviceLocked()) throw TaskFailure("The phone is locked, so I stopped without acting.")
        val current = AutomationAccessibilityService.current()?.activeRoot()
        if (current?.packageName?.toString() != pkg) {
            throw TaskFailure("The approved app is no longer on screen, so I stopped without acting.")
        }
    }

    private suspend fun waitForApprovedWindow(
        service: AutomationAccessibilityService,
        taskToken: String,
        pkg: String,
        label: String
    ): AccessibilityNodeInfo {
        val deadline = System.currentTimeMillis() + WINDOW_WAIT_MS
        while (true) {
            if (!AutomationSession.isOpenFor(taskToken) || stopRequested) {
                throw CancellationException("Stopped before acting.")
            }
            if (isDeviceLocked()) throw TaskFailure("The phone is locked, so I stopped without acting.")
            val root = service.activeRoot()
            val activePackage = root?.packageName?.toString()
            if (root != null && activePackage == pkg) {
                if (containsSensitiveContent(root)) {
                    throw TaskFailure("I detected a password, OTP, banking or authentication screen, so I stopped without acting.")
                }
                return root
            }
            if (System.currentTimeMillis() >= deadline) {
                throw TaskFailure("I couldn't bring $label to the front in time, so I stopped without acting.")
            }
            delay(250)
        }
    }

    private fun containsSensitiveContent(root: AccessibilityNodeInfo?): Boolean {
        if (root == null) return true
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < MAX_SCAN_NODES) {
            val node = queue.removeFirst()
            visited++
            try {
                if (node.isPassword) return true
                val values = listOfNotNull(
                    node.text?.toString(),
                    node.contentDescription?.toString(),
                    node.hintText?.toString(),
                    node.error?.toString()
                )
                for (value in values) {
                    val lower = value.lowercase(Locale.ROOT)
                    if (lower.isBlank()) continue
                    if (SensitiveGuard.textLooksSensitive(lower)) return true
                }
            } catch (_: Exception) {
                return true
            }
            for (i in 0 until node.childCount) {
                val child = try {
                    node.getChild(i)
                } catch (_: Exception) {
                    null
                }
                if (child != null) queue.add(child)
            }
        }
        return false
    }

    private fun findClickable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var current: AccessibilityNodeInfo? = node
        var depth = 0
        while (current != null && depth <= 5) {
            try {
                if (current.isClickable && current.isEnabled && current.isVisibleToUser) return current
            } catch (_: Exception) {
                return null
            }
            current = try {
                current.parent
            } catch (_: Exception) {
                null
            }
            depth++
        }
        return null
    }

    private suspend fun tapText(
        service: AutomationAccessibilityService,
        root: AccessibilityNodeInfo,
        target: String,
        pkg: String,
        label: String,
        taskToken: String
    ): String {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        val matches = LinkedHashMap<String, AccessibilityNodeInfo>()
        while (queue.isNotEmpty() && visited < MAX_SCAN_NODES) {
            val node = queue.removeFirst()
            visited++
            try {
                val text = node.text?.toString()?.trim().orEmpty()
                val desc = node.contentDescription?.toString()?.trim().orEmpty()
                if (text.equals(target, ignoreCase = true) || desc.equals(target, ignoreCase = true)) {
                    val clickable = findClickable(node)
                    if (clickable != null) {
                        val bounds = Rect()
                        clickable.getBoundsInScreen(bounds)
                        val key = "${bounds.left},${bounds.top},${bounds.right},${bounds.bottom}"
                        if (bounds.width() > 0 && bounds.height() > 0) matches.putIfAbsent(key, clickable)
                    }
                }
            } catch (_: Exception) {
                // Skip malformed nodes; fail closed below if the target can't be resolved.
            }
            for (i in 0 until node.childCount) {
                val child = try {
                    node.getChild(i)
                } catch (_: Exception) {
                    null
                }
                if (child != null) queue.add(child)
            }
        }
        if (matches.isEmpty()) {
            throw TaskFailure("I couldn't find a visible, tappable control labelled “$target” in $label, so I stopped without tapping.")
        }
        if (matches.size > 1) {
            throw TaskFailure("I found more than one control matching “$target” in $label, so I stopped without tapping to avoid the wrong one.")
        }
        if (containsSensitiveContent(service.activeRoot())) {
            throw TaskFailure("The screen looks sensitive, so I stopped without tapping.")
        }
        ensureUnlockedAndOpen(taskToken, pkg)
        val clickable = matches.values.first()
        val bounds = Rect()
        clickable.getBoundsInScreen(bounds)
        val clickedByAction = try {
            clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        } catch (_: Exception) {
            false
        }
        if (clickedByAction) return "Tapped “$target” in $label."
        val path = Path().apply {
            moveTo(bounds.exactCenterX(), bounds.exactCenterY())
        }
        val gesture = android.accessibilityservice.GestureDescription.Builder()
            .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(path, 0L, 60L))
            .build()
        val dispatched = try {
            service.dispatchGesture(gesture, null, null)
        } catch (_: Exception) {
            false
        }
        if (!dispatched) throw TaskFailure("The tap on “$target” couldn't be delivered, so I stopped.")
        return "Tapped “$target” in $label."
    }

    private fun findScrollable(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < MAX_SCAN_NODES) {
            val node = queue.removeFirst()
            visited++
            try {
                if (node.isScrollable && node.isVisibleToUser && node.isEnabled) return node
            } catch (_: Exception) {
            }
            for (i in 0 until node.childCount) {
                val child = try {
                    node.getChild(i)
                } catch (_: Exception) {
                    null
                }
                if (child != null) queue.add(child)
            }
        }
        return null
    }

    private suspend fun scrollOnce(
        service: AutomationAccessibilityService,
        root: AccessibilityNodeInfo,
        down: Boolean,
        pkg: String,
        label: String,
        taskToken: String
    ): String {
        ensureUnlockedAndOpen(taskToken, pkg)
        val scrollable = findScrollable(root)
        val direction = if (down) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        val performed = try {
            scrollable?.performAction(direction) == true
        } catch (_: Exception) {
            false
        }
        if (performed) return if (down) "Scrolled down once in $label." else "Scrolled up once in $label."
        // Fallback: one clearly visible swipe gesture.
        val metrics = resources.displayMetrics
        val w = metrics.widthPixels.toFloat()
        val h = metrics.heightPixels.toFloat()
        if (w <= 0f || h <= 0f) throw TaskFailure("The screen size couldn't be read, so I stopped without scrolling.")
        val path = Path().apply {
            if (down) {
                moveTo(w * 0.5f, h * 0.72f)
                lineTo(w * 0.5f, h * 0.34f)
            } else {
                moveTo(w * 0.5f, h * 0.34f)
                lineTo(w * 0.5f, h * 0.72f)
            }
        }
        val gesture = android.accessibilityservice.GestureDescription.Builder()
            .addStroke(android.accessibilityservice.GestureDescription.StrokeDescription(path, 0L, 320L))
            .build()
        val dispatched = try {
            service.dispatchGesture(gesture, null, null)
        } catch (_: Exception) {
            false
        }
        if (!dispatched) throw TaskFailure("The scroll gesture couldn't be delivered, so I stopped.")
        return if (down) "Scrolled down once in $label." else "Scrolled up once in $label."
    }

    private suspend fun globalAction(
        service: AutomationAccessibilityService,
        action: Int,
        successText: String,
        taskToken: String,
        pkg: String
    ): String {
        ensureUnlockedAndOpen(taskToken, pkg)
        val ok = try {
            service.performGlobalAction(action)
        } catch (_: Exception) {
            false
        }
        if (!ok) throw TaskFailure("Android didn't allow that navigation action, so I stopped.")
        return successText
    }

    // ---------------------------------------------------------------------
    // Notification + cleanup
    // ---------------------------------------------------------------------

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "SLORA phone automation",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Shown only while an approved phone-control task is running"
                    setShowBadge(false)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    private fun buildNotification(title: String, text: String): android.app.Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            10_001,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getBroadcast(
            this,
            10_002,
            Intent(this, AutomationStopReceiver::class.java).setAction(AutomationStopReceiver.ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_slora)
            .setContentTitle("SLORA · approved task running")
            .setContentText(text.ifBlank { title })
            .setStyle(NotificationCompat.BigTextStyle().bigText("$title\n$text"))
            .setContentIntent(openIntent)
            .addAction(R.drawable.ic_stat_slora, "STOP", stopIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    private fun updateNotification(title: String, text: String) {
        try {
            NotificationManagerCompat.from(this).notify(NOTIF_ID, buildNotification(title, text))
        } catch (_: Exception) {
        }
    }

    private fun cleanup() {
        AutomationSession.close("Task finished.")
        AutomationEngine.setRunning(null)
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
        }
        stopSelf()
    }

    companion object {
        const val ACTION_START = "com.slora.assistant.action.AUTOMATION_START"
        const val ACTION_STOP = "com.slora.assistant.action.AUTOMATION_STOP"
        const val EXTRA_ACTION_JSON = "action_json"
        const val EXTRA_MESSAGE_ID = "message_id"
        const val EXTRA_CHAT_ID = "chat_id"

        private const val CHANNEL_ID = "slora_automation"
        private const val NOTIF_ID = 20_001
        private const val WINDOW_WAIT_MS = 9_000L
        private const val MAX_SCAN_NODES = 1_800

        @Volatile
        var activeInstance: AutomationService? = null
            private set
    }
}
