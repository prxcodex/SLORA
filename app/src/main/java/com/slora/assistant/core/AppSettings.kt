package com.slora.assistant.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SettingsData(
    val assistantName: String = "SLORA",
    val avatarId: String = "aria",
    val customAvatarPath: String? = null,
    val voiceId: String = "female_warm",
    val personalityId: String = "warm",
    val responseStyleId: String = "balanced",
    val themeMode: String = "dark",
    val accentId: String = "violet",
    val language: String = "auto",
    val humanLike: Boolean = true,
    val phoneControlEnabled: Boolean = false,
    val wakeWordEnabled: Boolean = false
)

/**
 * Non-secret preferences. The Gemini API key is never stored here; it lives in
 * SecureKeyStore encrypted with an Android Keystore AES-GCM key.
 */
class AppSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("slora_settings", Context.MODE_PRIVATE)
    private val _data = MutableStateFlow(read())
    val data: StateFlow<SettingsData> = _data.asStateFlow()

    private fun read(): SettingsData {
        val d = SettingsData()
        return SettingsData(
            assistantName = prefs.getString(KEY_NAME, d.assistantName)?.trim().orEmpty().ifBlank { "SLORA" }.take(24),
            avatarId = prefs.getString(KEY_AVATAR, d.avatarId) ?: d.avatarId,
            customAvatarPath = prefs.getString(KEY_CUSTOM_AVATAR, null),
            voiceId = prefs.getString(KEY_VOICE, d.voiceId) ?: d.voiceId,
            personalityId = prefs.getString(KEY_PERSONALITY, d.personalityId) ?: d.personalityId,
            responseStyleId = prefs.getString(KEY_STYLE, d.responseStyleId) ?: d.responseStyleId,
            themeMode = prefs.getString(KEY_THEME, d.themeMode) ?: d.themeMode,
            accentId = prefs.getString(KEY_ACCENT, d.accentId) ?: d.accentId,
            language = prefs.getString(KEY_LANGUAGE, d.language) ?: d.language,
            humanLike = prefs.getBoolean(KEY_HUMAN_LIKE, d.humanLike),
            phoneControlEnabled = prefs.getBoolean(KEY_PHONE_CONTROL, d.phoneControlEnabled),
            wakeWordEnabled = prefs.getBoolean(KEY_WAKE_WORD, d.wakeWordEnabled)
        )
    }

    fun update(transform: (SettingsData) -> SettingsData) {
        val next = transform(_data.value).let {
            it.copy(assistantName = it.assistantName.trim().ifBlank { "SLORA" }.take(24))
        }
        prefs.edit()
            .putString(KEY_NAME, next.assistantName)
            .putString(KEY_AVATAR, next.avatarId)
            .putString(KEY_CUSTOM_AVATAR, next.customAvatarPath)
            .putString(KEY_VOICE, next.voiceId)
            .putString(KEY_PERSONALITY, next.personalityId)
            .putString(KEY_STYLE, next.responseStyleId)
            .putString(KEY_THEME, next.themeMode)
            .putString(KEY_ACCENT, next.accentId)
            .putString(KEY_LANGUAGE, next.language)
            .putBoolean(KEY_HUMAN_LIKE, next.humanLike)
            .putBoolean(KEY_PHONE_CONTROL, next.phoneControlEnabled)
            .putBoolean(KEY_WAKE_WORD, next.wakeWordEnabled)
            .apply()
        _data.value = next
    }

    fun setPhoneControlEnabled(enabled: Boolean) = update { it.copy(phoneControlEnabled = enabled) }
    fun setWakeWordEnabled(enabled: Boolean) = update { it.copy(wakeWordEnabled = enabled) }

    companion object {
        private const val KEY_NAME = "assistant_name"
        private const val KEY_AVATAR = "avatar_id"
        private const val KEY_CUSTOM_AVATAR = "custom_avatar_path"
        private const val KEY_VOICE = "voice_id"
        private const val KEY_PERSONALITY = "personality_id"
        private const val KEY_STYLE = "response_style"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_ACCENT = "accent_id"
        private const val KEY_LANGUAGE = "language"
        private const val KEY_HUMAN_LIKE = "human_like"
        private const val KEY_PHONE_CONTROL = "phone_control_enabled"
        private const val KEY_WAKE_WORD = "wake_word_enabled"
    }
}
