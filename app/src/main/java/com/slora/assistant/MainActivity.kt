package com.slora.assistant

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontWeight
import com.slora.assistant.ui.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as? SloraApp
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface {
                    if (app != null) {
                        SloraRoot(app)
                    }
                }
            }
        }
    }
}

sealed interface Route {
    object Setup : Route
    object Chat : Route
    object LiveVoice : Route
    object History : Route
    object Customize : Route
    object PhoneControl : Route
    object Settings : Route
}

@Composable
fun SloraRoot(app: SloraApp) {
    var route by remember { mutableStateOf(if (app.secureKeyStore.hasKey()) Route.Chat else Route.Setup) }
    Column {
        TopBar(route, onNavigate = { route = it })
        when (route) {
            Route.Setup -> SetupScreen(app, onNavigate = { route = it })
            Route.Chat -> ChatScreen(app, onNavigate = { route = it })
            Route.LiveVoice -> LiveVoiceScreen(app, onNavigate = { route = it })
            Route.History -> HistoryScreen(app, onNavigate = { route = it })
            Route.Customize -> CustomizeScreen(app, onNavigate = { route = it })
            Route.PhoneControl -> PhoneControlScreen(app, onNavigate = { route = it })
            Route.Settings -> SettingsScreen(app, onNavigate = { route = it })
        }
    }
}

@Composable
fun TopBar(route: Route, onNavigate: (Route) -> Unit) {
    val routes = listOf(
        "Setup" to Route.Setup,
        "Chat" to Route.Chat,
        "Live" to Route.LiveVoice,
        "History" to Route.History,
        "Avatar" to Route.Customize,
        "Phone" to Route.PhoneControl,
        "Settings" to Route.Settings
    )
    Row(modifier = androidx.compose.ui.Modifier.horizontalScroll(rememberScrollState())) {
        routes.forEach { (label, r) ->
            val selected = route == r
            Button(onClick = { onNavigate(r) }) {
                Text(
                    text = label,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                )
            }
        }
    }
}
