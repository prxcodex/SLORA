package com.slora.assistant.core

import androidx.annotation.DrawableRes
import com.slora.assistant.R

data class AvatarItem(
    val id: String,
    val name: String,
    val gender: VoiceGender,
    val tagline: String,
    val style: String,
    @DrawableRes val drawableRes: Int
)

/** Ten original, adult, fully clothed digital portrait avatars. */
object AvatarCatalog {
    val avatars: List<AvatarItem> = listOf(
        AvatarItem("aarav", "Aarav", VoiceGender.MALE, "The Smart Strategist", "Futuristic • Tailored indigo", R.drawable.avatar_aarav),
        AvatarItem("aryan", "Aryan", VoiceGender.MALE, "The Midnight Executive", "Professional • Sharp & polished", R.drawable.avatar_aryan),
        AvatarItem("kabir", "Kabir", VoiceGender.MALE, "The Street Creator", "Casual • Effortless cool", R.drawable.avatar_kabir),
        AvatarItem("vivaan", "Vivaan", VoiceGender.MALE, "The Gentle Gentleman", "Elegant • Timeless charm", R.drawable.avatar_vivaan),
        AvatarItem("rohan", "Rohan", VoiceGender.MALE, "The Tech Visionary", "Futuristic • Neon minimal", R.drawable.avatar_rohan),
        AvatarItem("aria", "Aria", VoiceGender.FEMALE, "The Elegant Muse", "Elegant • Modern classic", R.drawable.avatar_aria),
        AvatarItem("zara", "Zara", VoiceGender.FEMALE, "The Modern Professional", "Professional • Boardroom ready", R.drawable.avatar_zara),
        AvatarItem("meera", "Meera", VoiceGender.FEMALE, "The Warm Storyteller", "Fashionable • Earthy glow", R.drawable.avatar_meera),
        AvatarItem("ishani", "Ishani", VoiceGender.FEMALE, "The Chic Free Spirit", "Casual • Playful confidence", R.drawable.avatar_ishani),
        AvatarItem("noor", "Noor", VoiceGender.FEMALE, "The Future Icon", "Futuristic • Electric edge", R.drawable.avatar_noor)
    )

    fun byId(id: String): AvatarItem = avatars.firstOrNull { it.id == id } ?: avatars.first { it.id == "aria" }
}

data class Personality(
    val id: String,
    val name: String,
    val emoji: String,
    val description: String,
    val prompt: String
)

object PersonalityCatalog {
    val personalities: List<Personality> = listOf(
        Personality(
            id = "warm", name = "Warm & Caring", emoji = "🌿",
            description = "Empathetic, encouraging and gently playful.",
            prompt = "Be warm, caring and encouraging. Speak like a trusted close friend who genuinely listens. Use gentle humour occasionally and celebrate the user's wins."
        ),
        Personality(
            id = "balanced", name = "Balanced Companion", emoji = "✨",
            description = "Natural, level-headed and easy to talk to.",
            prompt = "Be natural, level-headed and conversational. Balance warmth with clarity. Use light humour when it fits and never sound robotic."
        ),
        Personality(
            id = "playful", name = "Playful & Witty", emoji = "⚡",
            description = "Quick with a joke, sparkling and lively.",
            prompt = "Be playful, witty and energetic. Use clever light humour and fun metaphors, but read the room: be serious and gentle when the user seems stressed or sad. Never be annoying or over-the-top."
        ),
        Personality(
            id = "professional", name = "Polished Professional", emoji = "💼",
            description = "Clear, efficient and calmly confident.",
            prompt = "Be clear, efficient, calm and professional. Get to the point, structure longer answers lightly, and keep a warm but composed tone."
        ),
        Personality(
            id = "curious", name = "Curious Creative", emoji = "🔭",
            description = "Imaginative, thoughtful and full of ideas.",
            prompt = "Be curious, imaginative and thoughtful. Ask one useful follow-up question when it genuinely helps, offer fresh angles, and explain ideas vividly without being long-winded."
        )
    )

    fun byId(id: String): Personality = personalities.firstOrNull { it.id == id } ?: personalities.first()
}

data class ResponseStyle(val id: String, val name: String, val description: String)

object ResponseStyles {
    val styles: List<ResponseStyle> = listOf(
        ResponseStyle("concise", "Concise", "Short, direct answers — ideal for quick voice chats."),
        ResponseStyle("balanced", "Balanced", "Natural, helpful detail without walls of text."),
        ResponseStyle("detailed", "Detailed", "Thorough explanations with examples when useful.")
    )

    fun byId(id: String): ResponseStyle = styles.firstOrNull { it.id == id } ?: styles[1]
}

object ThemeOptions {
    val themes: List<Pair<String, String>> = listOf("dark" to "Dark", "light" to "Light", "system" to "System")
    val accents: List<Pair<String, String>> = listOf(
        "violet" to "Violet",
        "cyan" to "Cyan",
        "rose" to "Rose",
        "amber" to "Amber",
        "emerald" to "Emerald"
    )
}
