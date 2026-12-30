package com.slora.assistant.core

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

enum class VoiceGender { MALE, FEMALE }

data class VoiceProfile(
    val id: String,
    val name: String,
    val gender: VoiceGender,
    val title: String,
    val description: String,
    val pitch: Float,
    val rate: Float
)

/**
 * These are real, tunable presets. Each preset is rendered by an installed
 * Android TextToSpeech voice (locale-matched when available) plus pitch/rate.
 * No fictional vendor voice IDs are used.
 */
object VoiceCatalog {
    val profiles: List<VoiceProfile> = listOf(
        VoiceProfile(
            id = "male_deep", name = "Arjun", gender = VoiceGender.MALE,
            title = "Deep & Heavy",
            description = "A grounded, cinematic baritone for calm authority.",
            pitch = 0.76f, rate = 0.92f
        ),
        VoiceProfile(
            id = "male_young", name = "Kabir", gender = VoiceGender.MALE,
            title = "Young & Energetic",
            description = "Bright, upbeat and quick — great for casual chats.",
            pitch = 1.04f, rate = 1.08f
        ),
        VoiceProfile(
            id = "male_calm", name = "Dev", gender = VoiceGender.MALE,
            title = "Calm & Soft",
            description = "A gentle, unhurried tone that feels reassuring.",
            pitch = 0.90f, rate = 0.90f
        ),
        VoiceProfile(
            id = "male_smart", name = "Rivan", gender = VoiceGender.MALE,
            title = "Smart & Confident",
            description = "Crisp and composed, with a confident modern edge.",
            pitch = 0.96f, rate = 1.00f
        ),
        VoiceProfile(
            id = "male_pro", name = "Aditya", gender = VoiceGender.MALE,
            title = "Clear & Professional",
            description = "Polished, articulate and easy to follow.",
            pitch = 0.88f, rate = 0.98f
        ),
        VoiceProfile(
            id = "female_sweet", name = "Aria", gender = VoiceGender.FEMALE,
            title = "Sweet & Soft",
            description = "Warm, friendly and softly expressive.",
            pitch = 1.16f, rate = 0.95f
        ),
        VoiceProfile(
            id = "female_young", name = "Zara", gender = VoiceGender.FEMALE,
            title = "Young & Lively",
            description = "Sparkling, cheerful and full of energy.",
            pitch = 1.12f, rate = 1.08f
        ),
        VoiceProfile(
            id = "female_calm", name = "Meera", gender = VoiceGender.FEMALE,
            title = "Calm & Natural",
            description = "Relaxed and natural, like a close friend.",
            pitch = 1.00f, rate = 0.92f
        ),
        VoiceProfile(
            id = "female_smart", name = "Ishani", gender = VoiceGender.FEMALE,
            title = "Smart & Confident",
            description = "Clear, poised and quietly confident.",
            pitch = 1.05f, rate = 1.00f
        ),
        VoiceProfile(
            id = "female_pro", name = "Noor", gender = VoiceGender.FEMALE,
            title = "Mature & Professional",
            description = "Elegant, composed and broadcast-clear.",
            pitch = 0.95f, rate = 0.95f
        )
    )

    fun byId(id: String): VoiceProfile = profiles.firstOrNull { it.id == id } ?: profiles[5]

    fun previewLine(name: String, languageTag: String): String {
        val safeName = name.ifBlank { "SLORA" }
        return when (Locale.forLanguageTag(languageTag).language) {
            "bn" -> "হ্যালো, আমি $safeName। আমি আপনার কথা শুনছি। আজ কীভাবে সাহায্য করতে পারি?"
            "hi" -> "नमस्ते, मैं $safeName हूँ। बताइए, मैं आपकी क्या मदद कर सकूँ?"
            else -> "Hi, I'm $safeName. This is how I sound. How can I help you today?"
        }
    }
}

object LanguageOptions {
    val choices: List<Pair<String, String>> = listOf(
        "auto" to "Auto (device + mirror user)",
        "en" to "English",
        "bn" to "বাংলা (Bangla)",
        "hi" to "हिन्दी (Hindi)"
    )

    fun speechTag(setting: String): String = when (setting) {
        "en" -> "en-IN"
        "bn" -> "bn-IN"
        "hi" -> "hi-IN"
        else -> Locale.getDefault().toLanguageTag().ifBlank { "en-US" }
    }

    fun label(setting: String): String = choices.firstOrNull { it.first == setting }?.second ?: choices.first().second

    fun greetingLanguage(setting: String): String {
        if (setting != "auto") return setting
        val lang = Locale.getDefault().language
        return if (lang == "bn" || lang == "hi") lang else "en"
    }
}

data class AppliedVoice(
    val requestedTag: String,
    val actualTag: String,
    val engineVoice: String?,
    val fallbackUsed: Boolean
)

/**
 * Wraps Android TextToSpeech with real installed voice selection.
 * All methods must be called from the main thread.
 */
class VoiceSpeaker(context: Context) : TextToSpeech.OnInitListener {
    private val appContext = context.applicationContext
    private var tts: TextToSpeech? = null
    private var initialized = false
    private var failed = false
    private var initPending = false
    private val readyCallbacks = ArrayList<(Boolean) -> Unit>()

    private var activeUtterance: String? = null
    private var onDoneCallback: (() -> Unit)? = null
    private var onErrorCallback: (() -> Unit)? = null
    private var onStartCallback: (() -> Unit)? = null

    init {
        createEngine()
    }

    private fun createEngine() {
        initPending = true
        initialized = false
        failed = false
        tts = TextToSpeech(appContext, this)
    }

    override fun onInit(status: Int) {
        initPending = false
        if (status == TextToSpeech.SUCCESS) {
            initialized = true
            failed = false
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    if (utteranceId != null && utteranceId == activeUtterance) onStartCallback?.invoke()
                }

                override fun onDone(utteranceId: String?) {
                    if (utteranceId != null && utteranceId == activeUtterance) {
                        val callback = onDoneCallback
                        clearCallbacks()
                        callback?.invoke()
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    handleError(utteranceId)
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    handleError(utteranceId)
                }
            })
        } else {
            initialized = false
            failed = true
        }
        val callbacks = readyCallbacks.toList()
        readyCallbacks.clear()
        callbacks.forEach { it(initialized) }
    }

    private fun handleError(utteranceId: String?) {
        if (utteranceId != null && utteranceId == activeUtterance) {
            val callback = onErrorCallback
            clearCallbacks()
            callback?.invoke()
        }
    }

    private fun clearCallbacks() {
        activeUtterance = null
        onDoneCallback = null
        onErrorCallback = null
        onStartCallback = null
    }

    fun whenReady(callback: (Boolean) -> Unit) {
        when {
            initialized -> callback(true)
            initPending -> readyCallbacks.add(callback)
            failed -> {
                readyCallbacks.add(callback)
                tts?.shutdown()
                createEngine()
            }
            else -> callback(false)
        }
    }

    fun applyProfile(profile: VoiceProfile, languageTag: String): AppliedVoice {
        val engine = tts ?: return AppliedVoice(languageTag, languageTag, null, true)
        val requested = Locale.forLanguageTag(languageTag)
        var locale = requested
        var fallback = false
        var result = engine.setLanguage(requested)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            fallback = true
            val device = Locale.getDefault()
            locale = if (device.language != requested.language) device else Locale.US
            result = engine.setLanguage(locale)
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                locale = Locale.US
                engine.setLanguage(locale)
            }
        }
        val chosen = selectInstalledVoice(engine, profile, locale)
        if (chosen != null) {
            try {
                engine.voice = chosen
            } catch (_: Exception) {
            }
        }
        engine.setPitch(profile.pitch.coerceIn(0.5f, 1.6f))
        engine.setSpeechRate(profile.rate.coerceIn(0.6f, 1.4f))
        return AppliedVoice(
            requestedTag = languageTag,
            actualTag = (chosen?.locale ?: locale).toLanguageTag(),
            engineVoice = chosen?.name,
            fallbackUsed = fallback
        )
    }

    private fun selectInstalledVoice(engine: TextToSpeech, profile: VoiceProfile, locale: Locale): android.speech.tts.Voice? {
        val voices = try {
            engine.voices?.toList().orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
        if (voices.isEmpty()) return null
        val langMatches = voices.filter { it.locale.language.equals(locale.language, ignoreCase = true) }
        if (langMatches.isEmpty()) return null
        return langMatches.maxByOrNull { voice ->
            var score = 0
            if (!voice.isNetworkConnectionRequired) score += 4
            if (voice.locale.country.equals(locale.country, ignoreCase = true)) score += 3
            if (voice.locale.toLanguageTag().equals(locale.toLanguageTag(), ignoreCase = true)) score += 1
            val hint = voiceGenderHint(voice)
            if (hint != null) {
                if (hint == profile.gender) score += 3 else score -= 2
            }
            if (voice.name.contains("local", ignoreCase = true)) score += 1
            score
        }
    }

    private fun voiceGenderHint(voice: android.speech.tts.Voice): VoiceGender? {
        val features = voice.features?.joinToString(" ")?.lowercase().orEmpty()
        val name = voice.name.lowercase()
        val combined = "$features $name"
        if (combined.contains("female") || combined.contains("gender=f") || combined.contains("#f")) return VoiceGender.FEMALE
        if (combined.contains("male") || combined.contains("gender=m") || combined.contains("#m")) return VoiceGender.MALE
        return null
    }

    fun speak(
        text: String,
        profile: VoiceProfile,
        languageTag: String,
        onStart: (() -> Unit)? = null,
        onDone: (() -> Unit)? = null,
        onError: (() -> Unit)? = null
    ): AppliedVoice? {
        if (!initialized) {
            onError?.invoke()
            return null
        }
        val engine = tts ?: run { onError?.invoke(); return null }
        val applied = applyProfile(profile, languageTag)
        val utteranceId = "slora-${System.nanoTime()}"
        activeUtterance = utteranceId
        onStartCallback = onStart
        onDoneCallback = onDone
        onErrorCallback = onError
        val params = Bundle()
        val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
        if (result == TextToSpeech.ERROR) {
            clearCallbacks()
            onError?.invoke()
            return null
        }
        return applied
    }

    fun stop() {
        clearCallbacks()
        try {
            tts?.stop()
        } catch (_: Exception) {
        }
    }

    fun shutdown() {
        clearCallbacks()
        readyCallbacks.clear()
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Exception) {
        }
        tts = null
        initialized = false
    }
}
