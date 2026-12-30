package com.slora.assistant.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.slora.assistant.Route
import com.slora.assistant.SloraApp
import com.slora.assistant.voice.LiveVoiceManager
import com.slora.assistant.voice.LiveVoiceState

@Composable
fun LiveVoiceScreen(app: SloraApp, onNavigate: (Route) -> Unit) {
    val manager = remember { LiveVoiceManager(app) }
    val state by manager.state.collectAsState()
    val transcript by manager.transcript.collectAsState()
    val context = LocalContext.current

    DisposableEffect(Unit) {
        onDispose { manager.stop() }
    }

    val key = app.secureKeyStore.getKey()

    Column {
        Text("Live voice: ${state.name.lowercase()}")
        if (transcript.isNotBlank()) Text(transcript)
        if (key.isNullOrBlank()) {
            Text("Add a Gemini API key first.")
            Button(onClick = { onNavigate(Route.Setup) }) { Text("Go to Setup") }
        } else {
            Row {
                Button(onClick = { manager.start(context) }, enabled = state == LiveVoiceState.IDLE || state == LiveVoiceState.ERROR) {
                    Text("Start live voice")
                }
                Button(onClick = { manager.stop() }, enabled = state != LiveVoiceState.IDLE) {
                    Text("Stop")
                }
            }
        }
        Text("When active, SLORA listens, thinks, then speaks the reply and keeps listening.")
    }
}
