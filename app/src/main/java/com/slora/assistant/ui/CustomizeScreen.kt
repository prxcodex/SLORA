package com.slora.assistant.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.painterResource
import com.slora.assistant.Route
import com.slora.assistant.SloraApp
import com.slora.assistant.core.AvatarCatalog
import com.slora.assistant.core.LanguageOptions
import com.slora.assistant.core.PersonalityCatalog
import com.slora.assistant.core.ResponseStyles
import com.slora.assistant.core.ThemeOptions
import com.slora.assistant.core.VoiceCatalog

@Composable
fun CustomizeScreen(app: SloraApp, onNavigate: (Route) -> Unit) {
    val settings by app.settings.data.collectAsState()
    val chooseImageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val path = app.attachmentStore.saveCustomAvatar(uri)
            if (path != null) {
                app.settings.update { it.copy(customAvatarPath = path) }
            }
        }
    }

    Column {
        OutlinedTextField(
            value = settings.assistantName,
            onValueChange = { newValue -> app.settings.update { it.copy(assistantName = newValue) } },
            label = { Text("Assistant name") }
        )

        Text("Avatar")
        for (it in AvatarCatalog.avatars) {
            val selected = settings.avatarId == it.id
            Button(onClick = { app.settings.update { s -> s.copy(avatarId = it.id) } }) {
                Image(painter = painterResource(it.drawableRes), contentDescription = it.name)
                Text(it.name)
                Text(it.tagline)
                if (selected) Text("Selected")
            }
        }

        Button(onClick = { chooseImageLauncher.launch("image/*") }) {
            Text("Choose image")
        }
        if (settings.customAvatarPath != null) Text("Custom avatar set")

        Text("Voice")
        for (it in VoiceCatalog.profiles) {
            val selected = settings.voiceId == it.id
            Button(onClick = { app.settings.update { s -> s.copy(voiceId = it.id) } }) {
                Text(it.name)
                Text(it.title)
                Text(it.description)
                if (selected) Text("Selected")
            }
        }

        Text("Personality")
        for (it in PersonalityCatalog.personalities) {
            val selected = settings.personalityId == it.id
            Button(onClick = { app.settings.update { s -> s.copy(personalityId = it.id) } }) {
                Text(it.name)
                Text(it.description)
                if (selected) Text("Selected")
            }
        }

        Text("Response style")
        for (it in ResponseStyles.styles) {
            val selected = settings.responseStyleId == it.id
            Button(onClick = { app.settings.update { s -> s.copy(responseStyleId = it.id) } }) {
                Text(it.name)
                Text(it.description)
                if (selected) Text("Selected")
            }
        }

        Text("Theme")
        for ((id, label) in ThemeOptions.themes) {
            val selected = settings.themeMode == id
            Button(onClick = { app.settings.update { s -> s.copy(themeMode = id) } }) {
                Text(label)
                if (selected) Text("Selected")
            }
        }

        Text("Language")
        for ((id, label) in LanguageOptions.choices) {
            val selected = settings.language == id
            Button(onClick = { app.settings.update { s -> s.copy(language = id) } }) {
                Text(label)
                if (selected) Text("Selected")
            }
        }

        Row {
            Text("Human-like")
            Switch(
                checked = settings.humanLike,
                onCheckedChange = { checked -> app.settings.update { it.copy(humanLike = checked) } }
            )
        }
    }
}
