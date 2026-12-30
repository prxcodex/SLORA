package com.slora.assistant.automation

/**
 * Local, deterministic gate: phone-control tools are only offered to Gemini when the
 * user's own direct message looks like a device command. Attachments and model
 * output can never pass this gate. Even when it passes, a human must approve.
 */
object PhoneCommandGate {
    private val keywords = listOf(
        // English
        "open ", "launch ", "set alarm", "set an alarm", "alarm", "remind", "reminder",
        "tap ", "click ", "scroll", "go back", "go home", "recents", "recent apps",
        "quick settings", "notification shade", "pull down", "settings", "wi-fi", "wifi",
        "bluetooth", "airplane mode", "flashlight",
        // Bangla
        "খোল", "ওপেন", "চালু কর", "অ্যালার্ম", "এলার্ম", "মনে করি", "মনে করিয়ে", "রিমাইন্ডার",
        "ট্যাপ", "ক্লিক", "স্ক্রল", "ব্যাক", "হোম", "সেটিংস", "ওয়াইফাই", "ওয়াই-ফাই", "ব্লুটুথ",
        "নোটিফিকেশন", "কুইক সেটিংস",
        // Hindi (Devanagari + common Hinglish)
        "खोलो", "खोल", "खोलिए", "ओपन", "चालू कर", "अलार्म", "याद दिला", "रिमाइंडर",
        "टैप", "क्लिक", "स्क्रॉल", "वापस", "होम", "सेटिंग्स", "वाईफाई", "वाई-फाई", "ब्लूटूथ",
        "kholo", "khol do", "kholiye", "open kar", "open karo", "chalu kar", "alarm lagao",
        "yaad dilana", "yaad dila", "tap karo", "click karo", "scroll karo", "wapas", "settings kholo",
        "wifi kholo", "bluetooth kholo"
    )

    fun mightBeDirectCommand(text: String): Boolean {
        if (text.isBlank()) return false
        val lower = text.lowercase()
        return keywords.any { lower.contains(it) }
    }
}
