package com.slora.assistant.automation

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.AlarmClock
import android.provider.Settings
import com.slora.assistant.core.ActionStatus
import com.slora.assistant.core.ActionStep
import com.slora.assistant.core.ActionTypes
import com.slora.assistant.core.GeminiFunctionCall
import com.slora.assistant.core.PendingAction
import java.text.SimpleDateFormat
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

sealed interface PlanResult {
    data class Plan(val action: PendingAction) : PlanResult
    data class Rejected(val message: String) : PlanResult
}

/**
 * Converts untrusted model tool calls into a strictly validated, human-readable
 * action plan. Anything uncertain is rejected before the user ever sees Approve.
 */
class ActionPlanner(private val context: Context) {
    private val pm: PackageManager = context.packageManager

    private data class ResolvedApp(val packageName: String, val label: String)

    private data class SettingSpec(val key: String, val label: String, val action: String)

    private class PlanException(message: String) : Exception(message)

    private val settingsSpecs: List<SettingSpec> = listOf(
        SettingSpec("settings", "Settings", Settings.ACTION_SETTINGS),
        SettingSpec("wifi", "Wi-Fi", Settings.ACTION_WIFI_SETTINGS),
        SettingSpec("bluetooth", "Bluetooth", Settings.ACTION_BLUETOOTH_SETTINGS),
        SettingSpec("sound", "Sound", Settings.ACTION_SOUND_SETTINGS),
        SettingSpec("display", "Display", Settings.ACTION_DISPLAY_SETTINGS),
        SettingSpec("location", "Location", Settings.ACTION_LOCATION_SOURCE_SETTINGS),
        SettingSpec("battery", "Battery", Settings.ACTION_BATTERY_SAVER_SETTINGS),
        SettingSpec("data_usage", "Data usage", Settings.ACTION_DATA_USAGE_SETTINGS),
        SettingSpec("apps", "Apps", Settings.ACTION_APPLICATION_SETTINGS),
        SettingSpec("notifications", "Notifications", Settings.ACTION_APP_NOTIFICATION_SETTINGS),
        SettingSpec("date_time", "Date & time", Settings.ACTION_DATE_SETTINGS),
        SettingSpec("device_info", "Device info", Settings.ACTION_DEVICE_INFO_SETTINGS),
        SettingSpec("storage", "Storage", Settings.ACTION_INTERNAL_STORAGE_SETTINGS),
        SettingSpec("language", "Language", Settings.ACTION_LOCALE_SETTINGS),
        SettingSpec("airplane_mode", "Airplane mode", Settings.ACTION_AIRPLANE_MODE_SETTINGS),
        SettingSpec("nfc", "NFC", Settings.ACTION_NFC_SETTINGS)
    )

    fun plan(calls: List<GeminiFunctionCall>): PlanResult {
        return try {
            PlanResult.Plan(buildPlan(calls))
        } catch (e: PlanException) {
            PlanResult.Rejected(e.message ?: "I can't do that safely.")
        }
    }

    private fun buildPlan(calls: List<GeminiFunctionCall>): PendingAction {
        if (calls.isEmpty()) throw PlanException("I couldn't work out a safe phone action for that request.")
        if (calls.size > 3) throw PlanException("For safety, I can only handle up to three simple steps at once.")

        val steps = ArrayList<ActionStep>()
        var currentApp: ResolvedApp? = null
        var uiAdded = false

        for (call in calls) {
            val name = call.name
            if (name !in setOf("open_app", "open_setting", "set_alarm", "set_reminder", "ui_action")) {
                throw PlanException("I don't know how to do that safely, so I didn't prepare any action.")
            }
            if (name in setOf("open_setting", "set_alarm", "set_reminder")) {
                if (calls.size > 1 || steps.isNotEmpty()) {
                    throw PlanException("I can only handle one separate phone task at a time. Please ask me one action at a time.")
                }
                return buildSingleDirect(name, call.args)
            }
            when (name) {
                "open_app" -> {
                    if (uiAdded) throw PlanException("I can't open another app after an on-screen action.")
                    if (currentApp != null || steps.isNotEmpty()) {
                        throw PlanException("Only one app can be opened in a single approved task.")
                    }
                    val appName = call.args["app_name"].orEmpty().trim()
                    if (appName.isEmpty()) throw PlanException("Which app would you like me to open?")
                    val opened = resolveOpenOrSetting(appName)
                    when (opened) {
                        is OpenedApp.App -> {
                            currentApp = opened.app
                            steps.add(
                                ActionStep(
                                    type = ActionTypes.OPEN_APP,
                                    title = "Open ${opened.app.label}",
                                    params = mapOf("package" to opened.app.packageName, "label" to opened.app.label)
                                )
                            )
                        }
                        is OpenedApp.Setting -> {
                            steps.add(
                                ActionStep(
                                    type = ActionTypes.OPEN_SETTING,
                                    title = "Open ${opened.spec.label} settings",
                                    params = mapOf("action" to opened.spec.action, "label" to opened.spec.label)
                                )
                            )
                            return PendingAction(
                                title = "Open ${opened.spec.label} settings",
                                summary = "SLORA will open the ${opened.spec.label} page in Android Settings. You stay in control of every toggle.",
                                steps = steps,
                                requiresAccessibility = false
                            )
                        }
                    }
                }
                "ui_action" -> {
                    if (uiAdded) throw PlanException("Only one on-screen action can run per approved task.")
                    if (steps.any { it.type != ActionTypes.OPEN_APP }) {
                        throw PlanException("That combination isn't supported safely. Please ask for one app and one on-screen step at a time.")
                    }
                    val action = normalizeUiAction(call.args["action"].orEmpty())
                    if (action !in UI_ACTIONS) {
                        throw PlanException("That on-screen action isn't supported. I can tap a named control, scroll, or go back/home.")
                    }
                    val appNameArg = call.args["app_name"].orEmpty().trim()
                    val targetApp: ResolvedApp = if (currentApp == null) {
                        if (appNameArg.isEmpty()) throw PlanException("Which app should I act in?")
                        val opened = resolveOpenOrSetting(appNameArg)
                        if (opened is OpenedApp.Setting) {
                            throw PlanException("For Settings, ask me to open the specific settings page directly — on-screen tapping isn't allowed inside Settings.")
                        }
                        val app = (opened as OpenedApp.App).app
                        steps.add(
                            ActionStep(
                                type = ActionTypes.OPEN_APP,
                                title = "Open ${app.label}",
                                params = mapOf("package" to app.packageName, "label" to app.label)
                            )
                        )
                        currentApp = app
                        app
                    } else {
                        val current = currentApp!!
                        if (appNameArg.isNotBlank()) {
                            val probe = resolveInstalledApp(appNameArg)
                            if (probe != null && probe.packageName != current.packageName) {
                                throw PlanException("The on-screen action must happen in ${current.label}, the app being opened.")
                            }
                        }
                        current
                    }
                    if (SensitiveGuard.isSensitivePackage(targetApp.packageName) || SensitiveGuard.isSystemSettings(targetApp.packageName)) {
                        throw PlanException("For your safety, I can't run on-screen automation in banking, payment, password, authentication or system Settings screens.")
                    }
                    var targetText = call.args["target_text"].orEmpty().trim().replace(Regex("\\s+"), " ")
                    if (action == "tap_text") {
                        if (targetText.isEmpty()) throw PlanException("Which visible control should I tap? Tell me its exact label.")
                        if (targetText.length > 60) throw PlanException("That control label is too long. Give me a short, exact label.")
                    } else {
                        targetText = ""
                    }
                    val uiStep = buildUiStep(action, targetText, targetApp)
                    steps.add(uiStep)
                    uiAdded = true
                }
            }
        }
        if (steps.isEmpty()) throw PlanException("I couldn't work out a safe phone action for that request.")
        if (uiAdded) {
            val openStep = steps.first()
            val uiStep = steps.last()
            val title = "${openStep.title} and ${uiSentence(uiStep)}"
            val summary = "SLORA will ${openStep.title.lowercase()} and, once it is on screen, ${uiSentence(uiStep)}. " +
                "Accessibility turns on only for that single step, stops right after it, and aborts if the screen looks sensitive or the control can't be identified exactly."
            return PendingAction(title = title, summary = summary, steps = steps, requiresAccessibility = true)
        }
        val appStep = steps.single()
        val label = appStep.param("label") ?: "the app"
        return PendingAction(
            title = "Open $label",
            summary = "SLORA will launch $label (${appStep.param("package").orEmpty()}). No other action will be performed.",
            steps = steps,
            requiresAccessibility = false
        )
    }

    private sealed interface OpenedApp {
        data class App(val app: ResolvedApp) : OpenedApp
        data class Setting(val spec: SettingSpec) : OpenedApp
    }

    private fun resolveOpenOrSetting(appName: String): OpenedApp {
        val raw = appName.lowercase().trim()
        val normalized = normalize(raw)
        if (normalized in setOf("settings", "systemsettings", "devicesettings", "সেটিংস", "সেটিং", "सेटिंग्स", "सेटिंग")) {
            return OpenedApp.Setting(settingsSpecs.first { it.key == "settings" })
        }
        if (raw.contains("setting") || raw.contains("সেটিংস") || raw.contains("सेटिंग")) {
            val spec = matchSettingFromQuery(raw)
            if (spec != null) return OpenedApp.Setting(spec)
            throw PlanException("I can open specific settings pages like Wi-Fi, Bluetooth, Sound, Display or Battery. Which one do you need?")
        }
        val app = resolveInstalledApp(appName)
            ?: throw PlanException("I couldn't find \"$appName\" among the installed apps. Check the name and try again.")
        if (SensitiveGuard.isSensitivePackage(app.packageName)) {
            throw PlanException("For your safety, I can't open banking, payment, password, authentication or financial apps.")
        }
        return OpenedApp.App(app)
    }

    private fun resolveInstalledApp(queryRaw: String): ResolvedApp? {
        val aliases = mapOf(
            "yt" to "youtube", "insta" to "instagram", "fb" to "facebook", "wa" to "whatsapp",
            "gmaps" to "maps", "gmail" to "gmail", "browser" to "chrome"
        )
        var q = normalize(queryRaw)
        q = aliases[q] ?: q
        if (q.isBlank()) return null
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = try {
            pm.queryIntentActivities(launcher, 0)
        } catch (_: Exception) {
            emptyList()
        }
        val candidates = LinkedHashMap<String, String>()
        for (ri in resolved) {
            val pkg = ri.activityInfo?.packageName ?: continue
            if (pkg == context.packageName) continue
            val label = try {
                ri.loadLabel(pm).toString().trim()
            } catch (_: Exception) {
                pkg
            }
            if (label.isNotBlank()) candidates.putIfAbsent(pkg, label)
        }
        val scored = ArrayList<Pair<ResolvedApp, Int>>()
        for ((pkg, label) in candidates) {
            val nl = normalize(label)
            val np = normalize(pkg)
            val score = when {
                nl == q || np == q -> 100
                nl == q.removePrefix("google") && q.startsWith("google") && nl.length >= 3 -> 95
                nl.startsWith(q) || q.startsWith(nl) && nl.length >= 3 -> 80
                nl.contains(q) || (q.contains(nl) && nl.length >= 4) -> 65
                else -> 0
            }
            if (score > 0) scored.add(ResolvedApp(pkg, label) to score)
        }
        if (scored.isEmpty()) return null
        val best = scored.maxOf { it.second }
        val top = scored.filter { it.second == best }.map { it.first }.distinctBy { it.packageName }
        if (top.size != 1) {
            val names = top.take(4).joinToString(", ") { it.label }
            throw PlanException("I found more than one match ($names). Which app did you mean?")
        }
        return top.first()
    }

    private fun buildSingleDirect(name: String, args: Map<String, String>): PendingAction {
        return when (name) {
            "open_setting" -> {
                val key = normalizeSettingKey(args["setting"].orEmpty())
                val spec = settingsSpecs.firstOrNull { it.key == key }
                    ?: throw PlanException("That settings page isn't in my safe list. I can open: Wi-Fi, Bluetooth, Sound, Display, Location, Battery, Data usage, Apps, Notifications, Date & time, Device info, Storage, Language, Airplane mode or NFC.")
                ensureActivity(Intent(spec.action), "The ${spec.label} settings page isn't available on this device.")
                val step = ActionStep(
                    type = ActionTypes.OPEN_SETTING,
                    title = "Open ${spec.label} settings",
                    params = mapOf("action" to spec.action, "label" to spec.label)
                )
                PendingAction(
                    title = "Open ${spec.label} settings",
                    summary = "SLORA will open the ${spec.label} page in Android Settings. No toggle will be changed automatically.",
                    steps = listOf(step),
                    requiresAccessibility = false
                )
            }
            "set_alarm" -> {
                val hour = args["hour"]?.trim()?.toIntOrNull()
                    ?: throw PlanException("What hour should the alarm be set for?")
                val minute = args["minute"]?.trim()?.toIntOrNull() ?: 0
                if (hour !in 0..23 || minute !in 0..59) {
                    throw PlanException("Alarm time must use a valid 24-hour hour (0–23) and minute (0–59).")
                }
                val label = args["label"].orEmpty().trim().replace(Regex("\\s+"), " ").take(80)
                val intent = Intent(AlarmClock.ACTION_SET_ALARM)
                ensureActivity(intent, "No Clock app is available to set an alarm on this device.")
                val formatted = LocalTime.of(hour, minute).format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH))
                val params = mutableMapOf("hour" to hour.toString(), "minute" to minute.toString())
                if (label.isNotEmpty()) params["label"] = label
                val step = ActionStep(
                    type = ActionTypes.SET_ALARM,
                    title = "Set alarm for $formatted" + if (label.isNotEmpty()) " — $label" else "",
                    params = params
                )
                PendingAction(
                    title = "Set an alarm for $formatted",
                    summary = "SLORA will ask the system Clock app to create a one-time alarm for $formatted${if (label.isNotEmpty()) " labelled “$label”" else ""}. Some Clock apps may still ask you to confirm.",
                    steps = listOf(step),
                    requiresAccessibility = false
                )
            }
            "set_reminder" -> {
                val text = args["text"].orEmpty().trim().replace(Regex("\\s+"), " ").take(180)
                if (text.isEmpty()) throw PlanException("What should I remind you about?")
                val raw = args["datetime_iso"].orEmpty().trim()
                if (raw.isEmpty()) throw PlanException("When should I remind you? Give a date and time.")
                val local = parseLocalDateTime(raw)
                    ?: throw PlanException("I couldn't read that reminder time. Ask me again with a clear date and time.")
                val zone = ZoneId.systemDefault()
                val triggerAt = local.atZone(zone).toInstant().toEpochMilli()
                val now = System.currentTimeMillis()
                if (triggerAt <= now + 10_000L) {
                    throw PlanException("That reminder time is in the past or too close. Please choose a time at least a few seconds in the future.")
                }
                if (triggerAt > now + 366L * 24L * 60L * 60L * 1000L) {
                    throw PlanException("Reminders can be scheduled up to one year ahead.")
                }
                val formatted = SimpleDateFormat("EEE, d MMM 'at' h:mm a", Locale.ENGLISH).format(Date(triggerAt))
                val step = ActionStep(
                    type = ActionTypes.SET_REMINDER,
                    title = "Remind you $formatted — $text",
                    params = mapOf("text" to text, "triggerAt" to triggerAt.toString())
                )
                PendingAction(
                    title = "Set a reminder for $formatted",
                    summary = "SLORA will schedule a local reminder notification: “$text”. It fires once, and notifications must be allowed for SLORA to show it.",
                    steps = listOf(step),
                    requiresAccessibility = false
                )
            }
            else -> throw PlanException("I couldn't prepare that action safely.")
        }
    }

    private fun buildUiStep(action: String, targetText: String, app: ResolvedApp): ActionStep {
        val params = mutableMapOf(
            "action" to action,
            "package" to app.packageName,
            "label" to app.label
        )
        val title = when (action) {
            "tap_text" -> {
                params["target"] = targetText
                "Tap “$targetText” in ${app.label}"
            }
            "scroll_down" -> "Scroll down once in ${app.label}"
            "scroll_up" -> "Scroll up once in ${app.label}"
            "back" -> "Press Back in ${app.label}"
            "home" -> "Press Home while in ${app.label}"
            "recents" -> "Open Recents while in ${app.label}"
            "notifications" -> "Open the notification shade while in ${app.label}"
            "quick_settings" -> "Open Quick Settings while in ${app.label}"
            else -> throw PlanException("That on-screen action isn't supported.")
        }
        return ActionStep(ActionTypes.UI_TAP_TEXT, title, params).let { step ->
            // Keep the semantic type explicit; executor routes all UI_* types the same way.
            when (action) {
                "tap_text" -> step.copy(type = ActionTypes.UI_TAP_TEXT)
                "scroll_down", "scroll_up" -> step.copy(type = ActionTypes.UI_SCROLL)
                else -> step.copy(type = ActionTypes.UI_GLOBAL)
            }
        }
    }

    private fun uiSentence(step: ActionStep): String {
        return when (step.param("action")) {
            "tap_text" -> "tap the control labelled “${step.param("target").orEmpty()}”"
            "scroll_down" -> "scroll down once"
            "scroll_up" -> "scroll up once"
            "back" -> "press Back once"
            "home" -> "press Home once"
            "recents" -> "open Recents"
            "notifications" -> "pull down the notification shade"
            "quick_settings" -> "open Quick Settings"
            else -> "perform one on-screen step"
        }
    }

    private fun normalizeUiAction(raw: String): String {
        val a = raw.trim().lowercase().replace('-', '_').replace(' ', '_')
        return when (a) {
            "tap", "click", "tap_control", "click_text" -> "tap_text"
            "scroll", "scroll_down_once" -> "scroll_down"
            "scroll_up_once" -> "scroll_up"
            "go_back" -> "back"
            "go_home", "home_screen" -> "home"
            "recent", "recent_apps", "recents_screen" -> "recents"
            "notification", "notification_shade", "open_notifications" -> "notifications"
            "quick_setting", "quick_settings_panel", "open_quick_settings" -> "quick_settings"
            else -> a
        }
    }

    private fun normalize(raw: String): String = raw.lowercase().replace(Regex("[\\s\\-_.,'\"!?]+"), "")

    private fun normalizeSettingKey(raw: String): String {
        return when (val k = raw.trim().lowercase().replace(Regex("[\\s\\-]+"), "_")) {
            "wi_fi", "internet" -> "wifi"
            "sound_and_vibration", "sound_vibration" -> "sound"
            "data", "mobile_data", "network" -> "data_usage"
            "applications", "app" -> "apps"
            "notification" -> "notifications"
            "date", "time", "date_and_time" -> "date_time"
            "about_phone", "about_device", "device" -> "device_info"
            "language_and_input", "languages" -> "language"
            "airplane", "flight_mode" -> "airplane_mode"
            "battery_saver", "power" -> "battery"
            else -> k
        }
    }

    private fun matchSettingFromQuery(rawLower: String): SettingSpec? {
        val aliases: List<Pair<SettingSpec, List<String>>> = listOf(
            settingsSpecs.first { it.key == "wifi" } to listOf("wifi", "wi-fi", "ওয়াইফাই", "ওয়াই-ফাই", "वाईफाई", "वाई-फाई"),
            settingsSpecs.first { it.key == "bluetooth" } to listOf("bluetooth", "ব্লুটুথ", "ब्लूटूथ"),
            settingsSpecs.first { it.key == "sound" } to listOf("sound", "volume", "শব্দ", "সাউন্ড", "ध्वनि"),
            settingsSpecs.first { it.key == "display" } to listOf("display", "brightness", "ডিসপ্লে", "डिस्प्ले"),
            settingsSpecs.first { it.key == "location" } to listOf("location", "লোকেশন", "स्थान"),
            settingsSpecs.first { it.key == "battery" } to listOf("battery", "ব্যাটারি", "बैटरी"),
            settingsSpecs.first { it.key == "data_usage" } to listOf("data usage", "mobile data", "data", "ডাটা", "डेटा"),
            settingsSpecs.first { it.key == "apps" } to listOf("apps", "applications", "অ্যাপ", "ऐप"),
            settingsSpecs.first { it.key == "notifications" } to listOf("notification", "নোটিফিকেশন", "सूचना"),
            settingsSpecs.first { it.key == "date_time" } to listOf("date", "time", "তারিখ", "সময়", "तारीख", "समय"),
            settingsSpecs.first { it.key == "device_info" } to listOf("device info", "about phone", "about device", "ডিভাইস", "फोन के बारे में"),
            settingsSpecs.first { it.key == "storage" } to listOf("storage", "স্টোরেজ", "स्टोरेज"),
            settingsSpecs.first { it.key == "language" } to listOf("language", "ভাষা", "भाषा"),
            settingsSpecs.first { it.key == "airplane_mode" } to listOf("airplane", "flight mode", "এয়ারপ্লেন", "एयरप्लेन"),
            settingsSpecs.first { it.key == "nfc" } to listOf("nfc", "এনএফসি")
        )
        return aliases.firstOrNull { (_, words) -> words.any { rawLower.contains(it) } }?.first
    }

    private fun ensureActivity(intent: Intent, message: String) {
        if (intent.resolveActivity(pm) == null) throw PlanException(message)
    }

    private fun parseLocalDateTime(raw: String): LocalDateTime? {
        return try {
            LocalDateTime.parse(raw, DateTimeFormatter.ISO_LOCAL_DATE_TIME)
        } catch (_: Exception) {
            try {
                OffsetDateTime.parse(raw, DateTimeFormatter.ISO_OFFSET_DATE_TIME)
                    .atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime()
            } catch (_: Exception) {
                null
            }
        }
    }

    companion object {
        private val UI_ACTIONS = setOf(
            "tap_text", "scroll_down", "scroll_up", "back", "home", "recents", "notifications", "quick_settings"
        )
    }
}
