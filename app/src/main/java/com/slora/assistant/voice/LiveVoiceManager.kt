package com.slora.assistant.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.slora.assistant.SloraApp
import com.slora.assistant.core.GeminiClient
import com.slora.assistant.core.GeminiOutcome
import com.slora.assistant.core.GeminiRequest
import com.slora.assistant.core.LanguageOptions
import com.slora.assistant.core.PromptBuilder
import com.slora.assistant.core.VoiceCatalog
import com.slora.assistant.core.VoiceSpeaker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

enum class LiveVoiceState { IDLE, LISTENING, THINKING, SPEAKING, ERROR }

/**
 * Live voice conversation: microphone -> SpeechRecognizer -> Gemini (voice-mode
 * system prompt) -> TextToSpeech with the selected voice preset. It keeps
 * listening after each reply until the user stops it.
 */
class LiveVoiceManager(private val app: SloraApp) {
    private val _state = MutableStateFlow(LiveVoiceState.IDLE)
    val state: StateFlow<LiveVoiceState> = _state.asStateFlow()

    private val _transcript = MutableStateFlow("")
    val transcript: StateFlow<String> = _transcript.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var recognizer: SpeechRecognizer? = null
    private val speaker = VoiceSpeaker(app)
    private var active = false
    private var context: Context? = null

    fun start(context: Context) {
        if (active) return
        this.context = context.applicationContext
        active = true
        _state.value = LiveVoiceState.LISTENING
        startListening()
    }

    fun stop() {
        active = false
        _state.value = LiveVoiceState.IDLE
        stopRecognizer()
        speaker.stop()
    }

    private fun startListening() {
        val ctx = context ?: return
        if (!active) return
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) {
            _state.value = LiveVoiceState.ERROR
            _transcript.value = "Speech recognition is not available on this device."
            return
        }
        stopRecognizer()
        val sr = SpeechRecognizer.createSpeechRecognizer(ctx)
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                val text = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                if (text.isNotEmpty()) {
                    _transcript.value = text
                    handleUtterance(text)
                } else if (active) {
                    startListening()
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onError(error: Int) {
                if (active) startListening()
            }

            override fun onBeginningOfSpeech() {}
            override fun onEndOfSpeech() {}
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        recognizer = sr
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            val lang = LanguageOptions.speechTag(app.settings.data.value.language)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang)
        }
        try {
            sr.startListening(intent)
        } catch (_: Exception) {
            _state.value = LiveVoiceState.ERROR
            _transcript.value = "Couldn't start the microphone."
        }
    }

    private fun stopRecognizer() {
        val sr = recognizer
        recognizer = null
        if (sr != null) {
            try { sr.stopListening() } catch (_: Exception) {}
            try { sr.cancel() } catch (_: Exception) {}
            try { sr.destroy() } catch (_: Exception) {}
        }
    }

    private fun handleUtterance(text: String) {
        _state.value = LiveVoiceState.THINKING
        scope.launch {
            val key = app.secureKeyStore.getKey()
            if (key.isNullOrBlank()) {
                _state.value = LiveVoiceState.ERROR
                _transcript.value = "Add a Gemini API key first."
                return@launch
            }
            val settings = app.settings.data.value
            val systemPrompt = PromptBuilder.systemPrompt(settings, "", false, true, null)
            val contents = JSONArray().put(
                JSONObject().put("role", "user").put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", text))
                )
            )
            val request = GeminiRequest(systemPrompt, contents, null)
            when (val outcome = GeminiClient().generate(key, request)) {
                is GeminiOutcome.Text -> speakReply(outcome.text)
                is GeminiOutcome.Failure -> {
                    _state.value = LiveVoiceState.ERROR
                    _transcript.value = outcome.message
                }
                is GeminiOutcome.ToolCalls -> {
                    // Voice mode: don't execute phone actions; just explain.
                    _transcript.value = "Phone actions aren't available in live voice mode."
                    if (active) {
                        _state.value = LiveVoiceState.LISTENING
                        startListening()
                    } else {
                        _state.value = LiveVoiceState.IDLE
                    }
                }
            }
        }
    }

    private fun speakReply(text: String) {
        if (!active) {
            _state.value = LiveVoiceState.IDLE
            return
        }
        _state.value = LiveVoiceState.SPEAKING
        val settings = app.settings.data.value
        val profile = VoiceCatalog.byId(settings.voiceId)
        val tag = LanguageOptions.speechTag(settings.language)
        speaker.speak(
            text = text,
            profile = profile,
            languageTag = tag,
            onStart = {},
            onDone = {
                if (active) {
                    _state.value = LiveVoiceState.LISTENING
                    startListening()
                } else {
                    _state.value = LiveVoiceState.IDLE
                }
            },
            onError = {
                _state.value = LiveVoiceState.ERROR
                _transcript.value = "Text-to-speech failed on this device."
            }
        )
    }
}
