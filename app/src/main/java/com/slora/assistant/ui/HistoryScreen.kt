package com.slora.assistant.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.slora.assistant.Route
import com.slora.assistant.SloraApp
import com.slora.assistant.core.Chat
import kotlinx.coroutines.launch

@Composable
fun HistoryScreen(app: SloraApp, onNavigate: (Route) -> Unit) {
    val chats by app.repository.chats.collectAsState()
    var renameTarget by remember { mutableStateOf<Chat?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<Chat?>(null) }
    var clearAll by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column {
        Button(onClick = { scope.launch { app.repository.newChat() } }) {
            Text("New chat")
        }
        Button(onClick = { clearAll = true }) {
            Text("Clear all")
        }
        LazyColumn {
            items(chats) { chat ->
                Column {
                    Button(onClick = { scope.launch { app.repository.selectChat(chat.id) } }) {
                        Text(chat.title)
                    }
                    Row {
                        Button(onClick = { renameTarget = chat; renameText = chat.title }) {
                            Text("Rename")
                        }
                        Button(onClick = { deleteTarget = chat }) {
                            Text("Delete")
                        }
                    }
                }
            }
        }
    }

    renameTarget?.let { chat ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename chat") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it }
                )
            },
            confirmButton = {
                Button(onClick = {
                    val id = chat.id
                    val newTitle = renameText
                    scope.launch {
                        app.repository.renameChat(id, newTitle)
                    }
                    renameTarget = null
                }) {
                    Text("Rename")
                }
            },
            dismissButton = {
                Button(onClick = { renameTarget = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    deleteTarget?.let { chat ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete chat") },
            text = { Text("Delete this chat and its messages?") },
            confirmButton = {
                Button(onClick = {
                    val id = chat.id
                    scope.launch {
                        app.repository.deleteChat(id)
                    }
                    deleteTarget = null
                }) {
                    Text("Delete")
                }
            },
            dismissButton = {
                Button(onClick = { deleteTarget = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (clearAll) {
        AlertDialog(
            onDismissRequest = { clearAll = false },
            title = { Text("Clear all history") },
            text = { Text("Delete all chats and messages?") },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        app.repository.clearAllHistory()
                    }
                    clearAll = false
                }) {
                    Text("Clear all")
                }
            },
            dismissButton = {
                Button(onClick = { clearAll = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}
