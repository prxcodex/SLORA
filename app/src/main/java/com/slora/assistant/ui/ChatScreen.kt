package com.slora.assistant.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.slora.assistant.Route
import com.slora.assistant.SloraApp
import com.slora.assistant.automation.ActionPlanner
import com.slora.assistant.automation.AutomationEngine
import com.slora.assistant.automation.PhoneCommandGate
import com.slora.assistant.automation.PlanResult
import com.slora.assistant.core.ActionStatus
import com.slora.assistant.core.Attachment
import com.slora.assistant.core.AttachmentImport
import com.slora.assistant.core.AvatarCatalog
import com.slora.assistant.core.ChatMessage
import com.slora.assistant.core.GeminiClient
import com.slora.assistant.core.GeminiOutcome
import com.slora.assistant.core.GeminiRequest
import com.slora.assistant.core.PromptBuilder
import kotlinx.coroutines.launch

@Composable
fun ChatScreen(app: SloraApp, onNavigate: (Route) -> Unit) {
    val settings by app.settings.data.collectAsState()
    val messages by app.repository.messages.collectAsState()
    val listState = rememberLazyListState()
    var input by remember { mutableStateOf("") }
    var pendingAttachment by remember { mutableStateOf<Attachment?>(null) }
    var isThinking by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val avatarRes = AvatarCatalog.byId(settings.avatarId).drawableRes

    val attachLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            when (val import = app.attachmentStore.importFromUri(uri)) {
                is AttachmentImport.Success -> {
                    pendingAttachment = import.attachment
                    statusText = null
                }
                is AttachmentImport.Failure -> statusText = import.message
            }
        }
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1)
    }

    suspend fun sendMessage() {
        val text = input.trim()
        val attachment = pendingAttachment
        if (text.isEmpty() && attachment == null) return
        val key = app.secureKeyStore.getKey()
        if (key.isNullOrBlank()) {
            statusText = "Add a Gemini API key first (Setup)."
            return
        }
        isThinking = true
        try {
            val chatId = app.repository.activeChatIdSnapshot()
                ?: app.repository.ensureChat(text.ifBlank { "Attached file: ${attachment?.name ?: ""}" })
            app.repository.appendMessage(chatId, ChatMessage.ROLE_USER, text, attachment)
            pendingAttachment = null
            val history = app.repository.snapshotMessages(chatId)
            val phoneTools = settings.phoneControlEnabled && PhoneCommandGate.mightBeDirectCommand(text)
            val summary = app.repository.snapshotChat(chatId)?.summary ?: ""
            val systemPrompt = PromptBuilder.systemPrompt(settings, summary, phoneTools, false, null)
            val contents = PromptBuilder.buildContents(history)
            val tools = if (phoneTools) PromptBuilder.buildToolDeclarations() else null
            val request = GeminiRequest(systemPrompt, contents, tools)
            when (val outcome = GeminiClient().generate(key, request)) {
                is GeminiOutcome.Text -> {
                    app.repository.appendMessage(chatId, ChatMessage.ROLE_ASSISTANT, outcome.text)
                }
                is GeminiOutcome.ToolCalls -> {
                    when (val plan = ActionPlanner(app).plan(outcome.calls)) {
                        is PlanResult.Plan -> {
                            app.repository.appendMessage(chatId, ChatMessage.ROLE_ACTION, plan.action.summary, action = plan.action)
                        }
                        is PlanResult.Rejected -> {
                            app.repository.appendMessage(chatId, ChatMessage.ROLE_ASSISTANT, plan.message)
                        }
                    }
                }
                is GeminiOutcome.Failure -> {
                    app.repository.appendMessage(chatId, ChatMessage.ROLE_ASSISTANT, outcome.message)
                }
            }
        } catch (e: Exception) {
            statusText = "Something went wrong: ${e.message ?: "please try again."}"
        } finally {
            isThinking = false
            input = ""
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(8.dp)) {
        Row {
            Image(painter = painterResource(avatarRes), contentDescription = settings.assistantName)
            Text(settings.assistantName)
            Button(onClick = { scope.launch { app.repository.newChat() } }) { Text("New chat") }
            Button(onClick = { onNavigate(Route.LiveVoice) }) { Text("Voice") }
            Button(onClick = { onNavigate(Route.History) }) { Text("History") }
            Button(onClick = { onNavigate(Route.Customize) }) { Text("Customize") }
        }
        LazyColumn(state = listState, modifier = Modifier.weight(1f)) {
            items(messages) { message ->
                MessageRow(message, app)
            }
        }
        pendingAttachment?.let { att ->
            Text("Attached: ${att.name}")
        }
        Row {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                singleLine = true
            )
            Button(onClick = { attachLauncher.launch("*/*") }) { Text("Attach") }
            Button(onClick = { scope.launch { sendMessage() } }, enabled = !isThinking) {
                Text(if (isThinking) "…" else "Send")
            }
        }
        statusText?.let { Text(it) }
    }
}

@Composable
private fun MessageRow(message: ChatMessage, app: SloraApp) {
    if (message.action != null) {
        ActionCard(message, app)
    } else {
        val prefix = if (message.isUser) "You" else app.settings.data.value.assistantName
        Column {
            if (message.attachment != null) {
                Text("📎 ${message.attachment.name}")
            }
            Text("$prefix: ${message.content}")
        }
    }
}

@Composable
private fun ActionCard(message: ChatMessage, app: SloraApp) {
    val action = message.action ?: return
    val scope = rememberCoroutineScope()
    Card(modifier = Modifier.padding(vertical = 4.dp)) {
        Column(modifier = Modifier.padding(8.dp)) {
            Text(action.title)
            Text(action.summary)
            action.steps.forEach { step ->
                Text("• ${step.title}")
            }
            Text("Status: ${action.status}")
            action.result?.let { Text("Result: $it") }
            if (action.isPending) {
                Row {
                    Button(onClick = {
                        AutomationEngine.start(app, message.chatId, message.id, action)
                    }) { Text("Approve") }
                    Button(onClick = {
                        scope.launch {
                            app.repository.updateAction(message.id, action.withStatus(ActionStatus.CANCELLED, "Rejected by the user."))
                        }
                    }) { Text("Reject") }
                }
            }
        }
    }
}
