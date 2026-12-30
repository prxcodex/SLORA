package com.slora.assistant.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.slora.assistant.Route
import com.slora.assistant.SloraApp
import com.slora.assistant.core.GeminiClient
import com.slora.assistant.core.KeyCheck
import kotlinx.coroutines.launch

@Composable
fun SetupScreen(app: SloraApp, onNavigate: (Route) -> Unit) {
    var key by remember { mutableStateOf(app.secureKeyStore.getKey() ?: "") }
    var status by remember { mutableStateOf<String?>(null) }
    var hasKey by remember { mutableStateOf(app.secureKeyStore.hasKey()) }
    val scope = rememberCoroutineScope()

    fun checkAndSave(candidate: String) {
        scope.launch {
            when (val result = GeminiClient().validateKey(candidate)) {
                is KeyCheck.Valid -> {
                    app.secureKeyStore.saveKey(candidate.trim())
                    hasKey = true
                    status = "Valid: ${result.detail}"
                }
                is KeyCheck.Invalid -> {
                    status = "Invalid: ${result.message}"
                }
            }
        }
    }

    Column {
        if (hasKey) {
            Text(text = app.secureKeyStore.maskedKey())
        }
        OutlinedTextField(
            value = key,
            onValueChange = { key = it },
            label = { Text("Gemini API key") },
            singleLine = true
        )
        if (hasKey) {
            Button(onClick = {
                val existing = app.secureKeyStore.getKey().orEmpty()
                key = existing
                checkAndSave(existing)
            }) {
                Text("Change")
            }
            Button(onClick = {
                app.secureKeyStore.clearKey()
                hasKey = false
                key = ""
                status = null
            }) {
                Text("Delete")
            }
        }
        Button(onClick = { checkAndSave(key) }) {
            Text("Check & Save")
        }
        status?.let { message -> Text(text = message) }
    }
}
