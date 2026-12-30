package com.slora.assistant.ui

import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.slora.assistant.Route
import com.slora.assistant.SloraApp
import com.slora.assistant.core.ThemeOptions
import com.slora.assistant.voice.WakeWordService

@Composable
fun SettingsScreen(app: SloraApp, onNavigate: (Route) -> Unit) {
    val settings by app.settings.data.collectAsState()
    val context = app.applicationContext

    Column {
        OutlinedTextField(
            value = settings.assistantName,
            onValueChange = { newValue -> app.settings.update { it.copy(assistantName = newValue) } },
            label = { Text("Assistant name") }
        )

        Row {
            Text("Wake word")
            Switch(
                checked = settings.wakeWordEnabled,
                onCheckedChange = { checked ->
                    app.settings.setWakeWordEnabled(checked)
                    if (checked) {
                        val serviceIntent = Intent(context, WakeWordService::class.java).setAction(WakeWordService.ACTION_START)
                        ContextCompat.startForegroundService(context, serviceIntent)
                    } else {
                        context.stopService(Intent(context, WakeWordService::class.java))
                    }
                }
            )
        }

        Row {
            Text("Human-like")
            Switch(
                checked = settings.humanLike,
                onCheckedChange = { checked -> app.settings.update { it.copy(humanLike = checked) } }
            )
        }

        Text("Theme")
        for ((id, label) in ThemeOptions.themes) {
            val selected = settings.themeMode == id
            Button(onClick = { app.settings.update { s -> s.copy(themeMode = id) } }) {
                Text(label)
                if (selected) Text("Selected")
            }
        }

        Text("Accent")
        for ((id, label) in ThemeOptions.accents) {
            val selected = settings.accentId == id
            Button(onClick = { app.settings.update { s -> s.copy(accentId = id) } }) {
                Text(label)
                if (selected) Text("Selected")
            }
        }
    }
}
