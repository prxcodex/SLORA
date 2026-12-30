# SLORA Implementation Contract (for UI/service subagents)

Read this file plus the existing sources under
`app/src/main/java/com/slora/assistant/` before writing any file.

## Environment / conventions

- Kotlin + Jetpack Compose, package root `com.slora.assistant`.
- Do NOT add new Gradle dependencies. Only use what is already declared:
  Compose BOM (ui, material3, material-icons-extended, ui-graphics,
  tooling-preview), navigation-compose, activity-compose, core-ktx,
  lifecycle-runtime(-compose), OkHttp, kotlinx-coroutines(-android).
- No Room, no Retrofit, no new libraries.
- Files must compile against compileSdk 35 / minSdk 26. Avoid APIs that
  require API > 26 without version guards (e.g. `RecognitionMode.CONTINUOUS`
  is API 31+; avoid it).
- Use only standard framework APIs (SpeechRecognizer, TextToSpeech,
  ActivityResultContracts, Intent, etc.) plus the app classes below.
- Prefer `collectAsState()` from `androidx.compose.runtime`.

## Navigation contract

MainActivity (package `com.slora.assistant`) defines:

```kotlin
sealed interface Route {
    object Setup : Route
    object Chat : Route
    object LiveVoice : Route
    object History : Route
    object Customize : Route
    object PhoneControl : Route
    object Settings : Route
}
```

MainActivity hosts a top bar and switches content by route. Every screen
composable has the signature:

```kotlin
@Composable
fun XxxScreen(app: SloraApp, onNavigate: (Route) -> Unit)
```

So each subagent must define exactly one top-level composable per screen file,
named `SetupScreen`, `ChatScreen`, `LiveVoiceScreen`, `HistoryScreen`,
`CustomizeScreen`, `PhoneControlScreen`, `SettingsScreen`. MainActivity
(owned by the MainActivity subagent) calls these by name in a `when`.

`app: SloraApp` gives access to:
- `app.settings: AppSettings`
- `app.secureKeyStore: SecureKeyStore`
- `app.repository: ChatRepository`
- `app.attachmentStore: AttachmentStore`

## App APIs (exact signatures)

### SloraApp
```kotlin
class SloraApp : Application() {
    val settings: AppSettings
    val secureKeyStore: SecureKeyStore
    val database: SloraDatabase
    val attachmentStore: AttachmentStore
    val repository: ChatRepository
}
```

### AppSettings
```kotlin
class AppSettings(context: Context) {
    val data: StateFlow<SettingsData>
    fun update(transform: (SettingsData) -> SettingsData)
    fun setPhoneControlEnabled(enabled: Boolean)
    fun setWakeWordEnabled(enabled: Boolean)
}
```
`SettingsData` fields (all `val`): `assistantName: String`,
`avatarId: String`, `customAvatarPath: String?`, `voiceId: String`,
`personalityId: String`, `responseStyleId: String`, `themeMode: String`,
`accentId: String`, `language: String`, `humanLike: Boolean`,
`phoneControlEnabled: Boolean`, `wakeWordEnabled: Boolean`.

### SecureKeyStore
```kotlin
fun saveKey(apiKey: String)
fun getKey(): String?
fun hasKey(): Boolean
fun clearKey()
fun maskedKey(): String
```

### ChatRepository
```kotlin
val chats: StateFlow<List<Chat>>
val messages: StateFlow<List<ChatMessage>>
val activeChatId: StateFlow<Long?>
suspend fun loadChats()
suspend fun newChat()
suspend fun selectChat(id: Long)
suspend fun ensureChat(firstMessage: String): Long
suspend fun appendMessage(chatId: Long, role: String, content: String,
    attachment: Attachment? = null, action: PendingAction? = null): ChatMessage
suspend fun updateAction(messageId: Long, action: PendingAction)
suspend fun renameChat(id: Long, newTitle: String)
suspend fun deleteChat(id: Long)
suspend fun clearAllHistory()
suspend fun snapshotMessages(chatId: Long): List<ChatMessage>
suspend fun snapshotChat(id: Long): Chat?
suspend fun activeChatIdSnapshot(): Long?
```

### Models (package com.slora.assistant.core)
```kotlin
data class Chat(id: Long, title: String, createdAt: Long, updatedAt: Long, summary: String = "")
data class ChatMessage(id: Long, chatId: Long, role: String, content: String,
    attachment: Attachment? = null, action: PendingAction? = null,
    createdAt: Long = 0L)
object ChatMessage { const val ROLE_USER = "user"; const val ROLE_ASSISTANT = "assistant"; const val ROLE_ACTION = "action" }
data class PendingAction(id: String, title: String, summary: String,
    steps: List<ActionStep>, requiresAccessibility: Boolean,
    status: String, result: String?, createdAt: Long, expiresAt: Long)
val PendingAction.isPending: Boolean  // status == "pending"
val PendingAction.isTerminal: Boolean
fun PendingAction.withStatus(newStatus: String, newResult: String? = result, newExpiry: Long = expiresAt): PendingAction
data class ActionStep(type: String, title: String, params: Map<String, String> = emptyMap())
fun ActionStep.param(key: String): String?
fun ActionStep.requireParam(key: String): String
object ActionStatus { const val PENDING="pending"; APPROVED; RUNNING; COMPLETED; FAILED; STOPPED; CANCELLED; EXPIRED }
data class Attachment(path: String, mime: String, name: String, sizeBytes: Long = 0L)
```

### GeminiClient (core)
```kotlin
class GeminiClient {
    suspend fun validateKey(apiKey: String): KeyCheck
    suspend fun generate(apiKey: String, request: GeminiRequest): GeminiOutcome
}
sealed interface KeyCheck { data class Valid(val detail: String); data class Invalid(val message: String) }
sealed interface GeminiOutcome {
    data class Text(val text: String)
    data class ToolCalls(val calls: List<GeminiFunctionCall>, val preamble: String)
    data class Failure(val message: String, val kind: GeminiErrorKind, val retryable: Boolean = false, val httpCode: Int? = null)
}
data class GeminiFunctionCall(val name: String, val args: Map<String, String>)
data class GeminiRequest(val systemPrompt: String, val contents: JSONArray,
    val tools: JSONArray? = null, val temperature: Double = 0.85,
    val maxOutputTokens: Int = 4096, val thinkingBudget: Int? = 0)
```

### PromptBuilder (core)
```kotlin
object PromptBuilder {
    fun systemPrompt(settings: SettingsData, summary: String, phoneToolsEnabled: Boolean,
        voiceMode: Boolean = false, extraInstruction: String? = null,
        now: Calendar = Calendar.getInstance()): String
    fun buildContents(messages: List<ChatMessage>): JSONArray
    fun buildToolDeclarations(): JSONArray
    fun titleFor(text: String): String
}
```

### Catalogs (core)
```kotlin
object AvatarCatalog { val avatars: List<AvatarItem> }
data class AvatarItem(id: String, name: String, gender: VoiceGender, tagline: String, style: String, @DrawableRes drawableRes: Int)
fun AvatarCatalog.byId(id: String): AvatarItem
object PersonalityCatalog { val personalities: List<Personality> }
data class Personality(id: String, name: String, emoji: String, description: String, prompt: String)
fun PersonalityCatalog.byId(id: String): Personality
object ResponseStyles { val styles: List<ResponseStyle> }
data class ResponseStyle(id: String, name: String, description: String)
fun ResponseStyles.byId(id: String): ResponseStyle
object ThemeOptions { val themes: List<Pair<String, String>>; val accents: List<Pair<String, String>> }
object VoiceCatalog { val profiles: List<VoiceProfile> }
data class VoiceProfile(id: String, name: String, gender: VoiceGender, title: String, description: String, pitch: Float, rate: Float)
fun VoiceCatalog.byId(id: String): VoiceProfile
object LanguageOptions { val choices: List<Pair<String, String>> }
```

### Automation
```kotlin
class ActionPlanner(context: Context) {
    fun plan(calls: List<GeminiFunctionCall>): PlanResult
}
sealed interface PlanResult { data class Plan(val action: PendingAction); data class Rejected(val message: String) }

object AutomationEngine {
    fun start(context: Context, chatId: Long, messageId: Long, action: PendingAction): Boolean
    fun stop(context: Context)
    fun isBusy(): Boolean
    val running: StateFlow<String?>
    fun accessibilityStatus(context: Context): AccessibilityStatus
}
enum class AccessibilityStatus { DISABLED, ENABLED_NOT_CONNECTED, CONNECTED }

object PhoneCommandGate { fun mightBeDirectCommand(text: String): Boolean }
object SensitiveGuard {
    fun isSensitivePackage(p: String?): Boolean
    fun isSystemSettings(p: String?): Boolean
    fun textLooksSensitive(s: String): Boolean
}
```

### AttachmentStore
```kotlin
class AttachmentStore(context: Context) {
    fun importFromUri(uri: Uri, overrideMime: String? = null, overrideName: String? = null): AttachmentImport
    fun saveCustomAvatar(uri: Uri): String?
}
sealed interface AttachmentImport { data class Success(val attachment: Attachment); data class Failure(val message: String) }
```

### Screens and behaviors (summary)

- **SetupScreen**: input for the Gemini API key. "Check & Save": first
  `GeminiClient().validateKey(key)` (suspend, run in
  `rememberCoroutineScope`), on `KeyCheck.Valid` call
  `app.secureKeyStore.saveKey(key)`. Show status text. If a key already
  exists, show masked key with "Change" (prefills input with the existing
  key, re-validates and saves) and "Delete" (calls `clearKey()`).
- **ChatScreen**:
  - Shows avatar (`AvatarCatalog.byId(settings.avatarId).drawableRes`) via
    `painterResource`.
  - Message list from `app.repository.messages` (collectAsState).
  - Input field + Send + Attach (GetContent launcher →
    `app.attachmentStore.importFromUri(uri)` → append as user message with
    attachment, or show failure text).
  - Mic button toggles navigation to `Route.LiveVoice` via `onNavigate`.
  - "New chat" button calls `app.repository.newChat()`.
  - Send flow:
    1. `val key = app.secureKeyStore.getKey() ?: return show "Add a Gemini API key first"`.
    2. `val text = input.trim(); if blank return`.
    3. `val chatId = app.repository.activeChatIdSnapshot() ?: app.repository.ensureChat(text)`.
    4. Append user message:
       `app.repository.appendMessage(chatId, ChatMessage.ROLE_USER, text, attachment)`.
    5. `val history = app.repository.snapshotMessages(chatId)`.
    6. `val phoneTools = settings.phoneControlEnabled && PhoneCommandGate.mightBeDirectCommand(text)`.
    7. `val systemPrompt = PromptBuilder.systemPrompt(settings, summaryOf(chatId), phoneTools, false, null)`.
    8. `val contents = PromptBuilder.buildContents(history)`.
    9. `val tools = if (phoneTools) PromptBuilder.buildToolDeclarations() else null`.
    10. `val request = GeminiRequest(systemPrompt, contents, tools)`.
    11. `GeminiClient().generate(key, request)` inside `rememberCoroutineScope.launch`.
    12. Handle outcome:
       - `Text(t)`: append assistant message with `t`.
       - `ToolCalls(calls, _)`: `val plan = ActionPlanner(app).plan(calls)`;
         if `Plan(action)`: append message with role `ChatMessage.ROLE_ACTION`,
         content = action.summary, action = action;
         else (Rejected): append assistant message with `rejection.message`.
       - `Failure(msg)`: append assistant message with `msg`.
  - summaryOf: `app.repository.snapshotChat(chatId)?.summary ?: ""`.
  - Guard "thinking" with a local flag; disable send while thinking.
- **ActionCard** (render for a message with `action != null`):
  - Show title, summary, and each step's title plus its params.
  - If `action.isPending`: buttons "Approve" and "Reject".
    - Approve: `val started = AutomationEngine.start(context, chatId, message.id, action)`; if started, the service will update the action status.
    - Reject: `app.repository.updateAction(message.id, action.withStatus(ActionStatus.CANCELLED, "Rejected by the user."))`.
  - If action is running/terminal: show status and result.
- **LiveVoiceScreen** (also owns LiveVoiceManager):
  - States: Idle, Listening, Thinking, Speaking, Error.
  - "Start live voice" button: if no key → show setup message.
  - Uses SpeechRecognizer (framework) with a `RecognitionListener`; on
    result text, send to Gemini via `GeminiClient.generate` with system
    prompt from `PromptBuilder.systemPrompt(settings, "", false,
    voiceMode=true, null)`. Then speak the reply via
    `VoiceSpeaker(app).speak(text, profile, LanguageOptions.speechTag(settings.language), onStart, onDone, onError)`.
    `VoiceSpeaker(context)` constructor creates the engine; `speak` returns
    `AppliedVoice?`; if null → show error. Also `speaker.stop()`.
  - Continuous: after a turn, keep listening. Provide a stop button.
  - The LiveVoiceManager file will contain a class `LiveVoiceManager(app: SloraApp)`; the subagent designing it decides its API, but it must be usable from LiveVoiceScreen.
- **HistoryScreen**:
  - `val chats by app.repository.chats.collectAsState()`.
  - List each chat (title); tap → `app.repository.selectChat(id)`;
    also "New chat" button.
  - Rename (dialog with text field) → `app.repository.renameChat(id, newTitle)`;
    delete → `app.repository.deleteChat(id)`.
  - "Clear all" button → confirm → `app.repository.clearAllHistory()`.
- **CustomizeScreen**:
  - Assistant name: text field bound to settings via update.
  - Avatar selection: cards for all 10 `AvatarCatalog.avatars`: image
    (`painterResource(it.drawableRes)`) + name + tagline; selected state =
    `settings.avatarId == it.id`; onClick → update copy(avatarId = it.id).
  - Custom avatar: button "Choose image" using GetContent launcher; on
    result `app.attachmentStore.saveCustomAvatar(uri)` returns path?;
    set `customAvatarPath` via settings update.
  - Voice selection: list `VoiceCatalog.profiles`: name, title, description;
    select → update copy(voiceId = it.id).
  - Personality selection: `PersonalityCatalog.personalities`; select →
    copy(personalityId = it.id).
  - Response style: `ResponseStyles.styles`; select → copy(responseStyleId).
  - Theme: `ThemeOptions.themes` (dark/light/system) → copy(themeMode).
  - Language: `LanguageOptions.choices` → copy(language).
  - Human-like toggle: Switch bound to settings.humanLike.
- **PhoneControlScreen**:
  - Master switch: Switch bound to settings.phoneControlEnabled; also call
    `app.settings.setPhoneControlEnabled(...)`.
  - Permission rows: Microphone (RECORD_AUDIO via
    `ContextCompat.checkSelfPermission`), Accessibility (use
    `AutomationEngine.accessibilityStatus(context)`), Notification
    (POST_NOTIFICATIONS), Camera (CAMERA), Files/Media (row with a button
    to open app details settings: `Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))`).
  - Automation status: `AutomationEngine.isBusy()`, `AutomationEngine.running.collectAsState()`; stop button `AutomationEngine.stop(context)`.
  - Wake word toggle row (settings.wakeWordEnabled).
- **SettingsScreen** (general):
  - Assistant name, wake word toggle (call
    `app.settings.setWakeWordEnabled(enabled)`; when enabled, start
    `WakeWordService` via `ContextCompat.startForegroundService` with
    `WakeWordService.ACTION_START`; when disabled, stop it), human-like
    toggle, theme mode select, accent select.

## Important cross-file notes

- The manifest's MainActivity is `.MainActivity` (package
  `com.slora.assistant`). AutomationService and ReminderScheduler import
  `com.slora.assistant.MainActivity`, so the MainActivity file must define
  `class MainActivity : ComponentActivity()`.
- The manifest registers `.voice.WakeWordService`; the WakeWordService file
  must be in package `com.slora.assistant.voice` and define constants:
  `ACTION_START = "com.slora.assistant.action.WAKE_WORD_START"`,
  `ACTION_STOP = "com.slora.assistant.action.WAKE_WORD_STOP"`.
- Do not modify existing files unless strictly necessary.
