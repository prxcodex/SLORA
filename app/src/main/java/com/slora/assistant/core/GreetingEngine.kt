package com.slora.assistant.core

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object GreetingEngine {
    private val lastUsed = HashMap<String, Int>()

    private fun partOfDay(now: Calendar): String {
        return when (now.get(Calendar.HOUR_OF_DAY)) {
            in 4..11 -> "morning"
            in 12..15 -> "afternoon"
            in 16..19 -> "evening"
            else -> "night"
        }
    }

    fun timeGreeting(language: String, now: Calendar = Calendar.getInstance()): String {
        val part = partOfDay(now)
        return when (language) {
            "bn" -> when (part) {
                "morning" -> "শুভ সকাল"
                "afternoon" -> "শুভ দুপুর"
                "evening" -> "শুভ সন্ধ্যা"
                else -> "শুভ রাত্রি"
            }
            "hi" -> when (part) {
                "morning" -> "सुप्रभात"
                "afternoon" -> "नमस्कार"
                "evening" -> "शुभ संध्या"
                else -> "शुभ रात्रि"
            }
            else -> when (part) {
                "morning" -> "Good morning"
                "afternoon" -> "Good afternoon"
                "evening" -> "Good evening"
                else -> "Good evening"
            }
        }
    }

    /** Returns a varied wake-up line reflecting time of day, language and a little randomness. */
    fun nextWakeGreeting(
        language: String,
        assistantName: String,
        now: Calendar = Calendar.getInstance()
    ): String {
        val key = "$language-${partOfDay(now)}"
        val pool = wakePool(language, partOfDay(now), assistantName)
        val previous = lastUsed[key]
        var index = (0 until pool.size).random()
        if (pool.size > 1 && index == previous) index = (index + 1 + (0 until pool.size - 1).random()) % pool.size
        lastUsed[key] = index
        return pool[index]
    }

    private fun wakePool(language: String, part: String, name: String): List<String> = when (language) {
        "bn" -> when (part) {
            "morning" -> listOf(
                "শুভ সকাল বস! আজ কী দিয়ে শুরু করতে চান?",
                "গুড মর্নিং বস! আমি হাজির। আজকের দিনটা কীভাবে শুরু করব?",
                "শুভ সকাল! ঘুম থেকে উঠেই ডাকলেন — বলুন, কী করতে পারি?",
                "সকাল সকাল মনে পড়ল বসের! আজ কী পরিকল্পনা?"
            )
            "afternoon" -> listOf(
                "শুভ দুপুর বস! আমাকে ডাকলেন কী কারণে?",
                "হ্যালো বস, দুপুরের কথা শুনছি। বলুন কী দরকার?",
                "শুভ দুপুর! খাওয়াদাওয়ার মাঝে ডাকলেন, নাকি জরুরি কিছু আছে?",
                "আসসালামু আলাইকুম বস! দুপুরের এই সময়ে কীভাবে সাহায্য করি?"
            )
            "evening" -> listOf(
                "শুভ সন্ধ্যা বস! এখন আপনার জন্য কী করতে পারি?",
                "সন্ধ্যার শুভেচ্ছা বস! দিনটা কেমন কাটল?",
                "হ্যালো বস, সন্ধ্যায় হাজির! কী জানতে চান?",
                "শুভ সন্ধ্যা! কাজ শেষে একটু আড্ডা দেব, নাকি দরকারি কাজ আছে?"
            )
            else -> listOf(
                "শুভ রাত্রি বস! ঘুমানোর আগে কিছু জানতে চান?",
                "এত রাতে ডাকলেন বস? বলুন, কী দরকার?",
                "হ্যালো বস, রাত জেগে আছি। কী নিয়ে ভাবছেন?",
                "শুভ রাত্রি! ঘুমের আগে আমাকে কী জানতে চান?"
            )
        }
        "hi" -> when (part) {
            "morning" -> listOf(
                "सुप्रभात बॉस! आज की शुरुआत किससे करें?",
                "गुड मॉर्निंग बॉस! मैं हाज़िर हूँ, बताइए क्या करना है?",
                "सुबह-सुबह याद आया? बताइए, मैं क्या मदद करूँ?"
            )
            "afternoon" -> listOf(
                "नमस्कार बॉस! दोपहर में किसलिए याद किया?",
                "हैलो बॉस, मैं सुन रही हूँ। बताइए क्या चाहिए?",
                "नमस्ते! दिन कैसा चल रहा है, बॉस?"
            )
            "evening" -> listOf(
                "शुभ संध्या बॉस! अब मैं आपके लिए क्या करूँ?",
                "गुड इवनिंग बॉस! दिन कैसा बीता?",
                "हैलो बॉस! शाम को याद किया — बताइए क्या जानना है?"
            )
            else -> listOf(
                "शुभ रात्रि बॉस! सोने से पहले कुछ पूछना है?",
                "इतनी रात में याद किया बॉस? बताइए क्या मदद करूँ?",
                "हैलो बॉस, मैं जाग रही हूँ। क्या चल रहा है?"
            )
        }
        else -> when (part) {
            "morning" -> listOf(
                "Good morning, boss! What are we starting the day with?",
                "Morning, boss! I'm up and listening — how can I help?",
                "Rise and shine, boss! What's first on your mind today?",
                "Hey boss, fresh day, fresh plans. Where do we begin?"
            )
            "afternoon" -> listOf(
                "Good afternoon, boss! What did you need?",
                "Hey boss, I'm here. How's your afternoon going?",
                "Good afternoon! Taking a break, or is there something important?",
                "Hi boss — afternoon check-in. What can I do for you?"
            )
            "evening" -> listOf(
                "Good evening, boss! What can I do for you right now?",
                "Hey boss, how did your day go?",
                "Good evening! Ready for a chat or a quick task?",
                "Evening, boss! I'm all ears — what's on your mind?"
            )
            else -> listOf(
                "Good evening, boss! Something on your mind before bed?",
                "Hey boss, still awake? What do you need?",
                "I'm here, boss. A quick question before you wind down?",
                "Late night, boss? Tell me what you're thinking about."
            )
        }
    }

    fun formattedTime(now: Long = System.currentTimeMillis()): String =
        SimpleDateFormat("d MMM yyyy, h:mm a", Locale.getDefault()).format(Date(now))
}
