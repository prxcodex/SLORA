package com.slora.assistant.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.slora.assistant.Route
import com.slora.assistant.SloraApp
import com.slora.assistant.automation.AutomationEngine

@Composable
fun PhoneControlScreen(app: SloraApp, onNavigate: (Route) -> Unit) {
    val settings by app.settings.data.collectAsState()
    val running by AutomationEngine.running.collectAsState()
    val context = app.applicationContext
    val busy = AutomationEngine.isBusy()
    val micGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    val notificationGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    val cameraGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    val accessibilityStatus = AutomationEngine.accessibilityStatus(context)

    Column {
        Row {
            Text("Phone control")
            Switch(
                checked = settings.phoneControlEnabled,
                onCheckedChange = { checked -> app.settings.setPhoneControlEnabled(checked) }
            )
        }

        Row {
            Text("Microphone")
            Text(if (micGranted) "Allowed" else "Denied")
        }
        Row {
            Text("Accessibility")
            Text(accessibilityStatus.name)
        }
        Row {
            Text("Notifications")
            Text(if (notificationGranted) "Allowed" else "Denied")
        }
        Row {
            Text("Camera")
            Text(if (cameraGranted) "Allowed" else "Denied")
        }
        Row {
            Text("Files/Media")
            Button(onClick = {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            }) {
                Text("Open app details")
            }
        }

        Row {
            Text("Wake word")
            Switch(
                checked = settings.wakeWordEnabled,
                onCheckedChange = { checked -> app.settings.setWakeWordEnabled(checked) }
            )
        }

        val busyText = if (busy) "yes" else "no"
        Text("Automation busy: " + busyText)
        Text("Automation task: " + (running ?: "none"))
        Button(onClick = { AutomationEngine.stop(context) }) {
            Text("Stop automation")
        }
    }
}
