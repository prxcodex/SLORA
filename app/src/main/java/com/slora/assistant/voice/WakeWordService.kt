package com.slora.assistant.voice

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.slora.assistant.R

/**
 * Minimal "Hey SLORA" wake-word service stub.
 *
 * This service is only started when the user explicitly enables the wake-word
 * toggle. It runs as a foreground service with a visible notification so the
 * microphone usage is transparent. Full always-on hotword detection requires a
 * device-specific hotword engine; this stub keeps the service contract stable
 * and safe (no background mic capture, no hidden monitoring).
 */
class WakeWordService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(NOTIF_ID, buildNotification())
        return START_STICKY
    }

    override fun onDestroy() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        ensureChannel()
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_slora)
            .setContentTitle("SLORA wake word")
            .setContentText("Hey SLORA listening is enabled. Open SLORA to use voice.")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(CHANNEL_ID, "SLORA wake word", NotificationManager.IMPORTANCE_LOW)
                channel.setShowBadge(false)
                manager.createNotificationChannel(channel)
            }
        }
    }

    companion object {
        const val ACTION_START = "com.slora.assistant.action.WAKE_WORD_START"
        const val ACTION_STOP = "com.slora.assistant.action.WAKE_WORD_STOP"
        const val ACTION_WAKE_WORD = "com.slora.assistant.action.WAKE_WORD"
        private const val CHANNEL_ID = "slora_wake_word"
        private const val NOTIF_ID = 40_001
    }
}
