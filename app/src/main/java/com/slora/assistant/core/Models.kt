package com.slora.assistant.core

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class Chat(
    val id: Long,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val summary: String = ""
)

data class Attachment(
    val path: String,
    val mime: String,
    val name: String,
    val sizeBytes: Long = 0L
) {
    val isImage: Boolean get() = mime.startsWith("image/")
    val isPdf: Boolean get() = mime == "application/pdf"
    val isText: Boolean get() = mime.startsWith("text/") || mime == "application/json"
}

data class ChatMessage(
    val id: Long,
    val chatId: Long,
    val role: String,
    val content: String,
    val attachment: Attachment? = null,
    val action: PendingAction? = null,
    val createdAt: Long = 0L
) {
    val isUser: Boolean get() = role == ROLE_USER
    val isAssistant: Boolean get() = role == ROLE_ASSISTANT
    val isAction: Boolean get() = role == ROLE_ACTION

    companion object {
        const val ROLE_USER = "user"
        const val ROLE_ASSISTANT = "assistant"
        const val ROLE_ACTION = "action"
    }
}

data class ActionStep(
    val type: String,
    val title: String,
    val params: Map<String, String> = emptyMap()
) {
    fun param(key: String): String? = params[key]
    fun requireParam(key: String): String = params[key] ?: ""
}

object ActionTypes {
    const val OPEN_APP = "OPEN_APP"
    const val OPEN_SETTING = "OPEN_SETTING"
    const val SET_ALARM = "SET_ALARM"
    const val SET_REMINDER = "SET_REMINDER"
    const val UI_TAP_TEXT = "UI_TAP_TEXT"
    const val UI_SCROLL = "UI_SCROLL"
    const val UI_GLOBAL = "UI_GLOBAL"
}

object ActionStatus {
    const val PENDING = "pending"
    const val APPROVED = "approved"
    const val RUNNING = "running"
    const val COMPLETED = "completed"
    const val FAILED = "failed"
    const val STOPPED = "stopped"
    const val CANCELLED = "cancelled"
    const val EXPIRED = "expired"
}

data class PendingAction(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val summary: String,
    val steps: List<ActionStep>,
    val requiresAccessibility: Boolean,
    val status: String = ActionStatus.PENDING,
    val result: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val expiresAt: Long = createdAt + DEFAULT_TTL_MS
) {
    val isPending: Boolean get() = status == ActionStatus.PENDING
    val isTerminal: Boolean
        get() = status == ActionStatus.COMPLETED || status == ActionStatus.FAILED ||
            status == ActionStatus.STOPPED || status == ActionStatus.CANCELLED ||
            status == ActionStatus.EXPIRED

    fun isExpired(now: Long = System.currentTimeMillis()): Boolean = isPending && now > expiresAt

    fun withStatus(newStatus: String, newResult: String? = result, newExpiry: Long = expiresAt): PendingAction =
        copy(status = newStatus, result = newResult, expiresAt = newExpiry)

    fun toJson(): String {
        val obj = JSONObject()
        obj.put("id", id)
        obj.put("title", title)
        obj.put("summary", summary)
        obj.put("requiresAccessibility", requiresAccessibility)
        obj.put("status", status)
        if (result != null) obj.put("result", result)
        obj.put("createdAt", createdAt)
        obj.put("expiresAt", expiresAt)
        val arr = JSONArray()
        steps.forEach { step ->
            val s = JSONObject()
            s.put("type", step.type)
            s.put("title", step.title)
            val p = JSONObject()
            step.params.forEach { (k, v) -> p.put(k, v) }
            s.put("params", p)
            arr.put(s)
        }
        obj.put("steps", arr)
        return obj.toString()
    }

    companion object {
        const val DEFAULT_TTL_MS = 2 * 60 * 1000L

        fun fromJson(raw: String?): PendingAction? {
            if (raw.isNullOrBlank()) return null
            return try {
                val obj = JSONObject(raw)
                val stepsArr = obj.optJSONArray("steps") ?: JSONArray()
                val steps = ArrayList<ActionStep>()
                for (i in 0 until stepsArr.length()) {
                    val s = stepsArr.optJSONObject(i) ?: continue
                    val pObj = s.optJSONObject("params") ?: JSONObject()
                    val params = LinkedHashMap<String, String>()
                    val keys = pObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        params[k] = pObj.optString(k, "")
                    }
                    steps.add(
                        ActionStep(
                            type = s.optString("type"),
                            title = s.optString("title"),
                            params = params
                        )
                    )
                }
                PendingAction(
                    id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                    title = obj.optString("title", "Phone action"),
                    summary = obj.optString("summary", ""),
                    steps = steps,
                    requiresAccessibility = obj.optBoolean("requiresAccessibility", false),
                    status = obj.optString("status", ActionStatus.PENDING),
                    result = if (obj.has("result") && !obj.isNull("result")) obj.optString("result") else null,
                    createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
                    expiresAt = obj.optLong("expiresAt", System.currentTimeMillis() + DEFAULT_TTL_MS)
                )
            } catch (_: Exception) {
                null
            }
        }
    }
}

data class Reminder(
    val id: Long,
    val text: String,
    val triggerAt: Long,
    val fired: Boolean = false
)
