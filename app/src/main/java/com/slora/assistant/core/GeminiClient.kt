package com.slora.assistant.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

sealed interface KeyCheck {
    data class Valid(val detail: String) : KeyCheck
    data class Invalid(val message: String) : KeyCheck
}

enum class GeminiErrorKind {
    INVALID_KEY, QUOTA, NETWORK, TIMEOUT, MODEL_UNAVAILABLE, BLOCKED, EMPTY, SERVER, INVALID_REQUEST, UNKNOWN
}

data class GeminiFunctionCall(
    val name: String,
    val args: Map<String, String>
)

sealed interface GeminiOutcome {
    data class Text(val text: String) : GeminiOutcome
    data class ToolCalls(val calls: List<GeminiFunctionCall>, val preamble: String) : GeminiOutcome
    data class Failure(
        val message: String,
        val kind: GeminiErrorKind,
        val retryable: Boolean = false,
        val httpCode: Int? = null
    ) : GeminiOutcome
}

data class GeminiRequest(
    val systemPrompt: String,
    val contents: JSONArray,
    val tools: JSONArray? = null,
    val temperature: Double = 0.85,
    val maxOutputTokens: Int = 4096,
    val thinkingBudget: Int? = 0
)

class GeminiClient {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(100, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .callTimeout(130, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    suspend fun validateKey(apiKey: String): KeyCheck = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        if (key.isEmpty()) return@withContext KeyCheck.Invalid("Enter your Gemini API key first.")
        val request = Request.Builder()
            .url("$BASE_URL/models?pageSize=1")
            .header("x-goog-api-key", key)
            .get()
            .build()
        try {
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    KeyCheck.Valid("Key verified with Google Gemini.")
                } else {
                    val apiMessage = parseApiMessage(body)
                    when (response.code) {
                        400, 401, 403 -> KeyCheck.Invalid(
                            if (apiMessage.contains("api key", ignoreCase = true) || response.code == 401 || response.code == 403)
                                "Google rejected this API key. Check that you copied the whole key from Google AI Studio."
                            else "Google could not verify this key: ${shorten(apiMessage)}"
                        )
                        429 -> KeyCheck.Invalid("This key reached Google's quota limit, so it can't be verified right now. Try again later.")
                        in 500..599 -> KeyCheck.Invalid("Google Gemini is temporarily unavailable. Please try again in a moment.")
                        else -> KeyCheck.Invalid("Could not verify the key (HTTP ${response.code}). ${shorten(apiMessage)}")
                    }
                }
            }
        } catch (e: UnknownHostException) {
            KeyCheck.Invalid("No internet connection. Connect to the internet and try again.")
        } catch (e: SocketTimeoutException) {
            KeyCheck.Invalid("The connection timed out. Check your internet and try again.")
        } catch (e: IOException) {
            KeyCheck.Invalid("Couldn't reach Google Gemini. Check your connection and try again.")
        } catch (e: Exception) {
            KeyCheck.Invalid("Could not verify the key right now. Please try again.")
        }
    }

    suspend fun generate(apiKey: String, request: GeminiRequest): GeminiOutcome = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext GeminiOutcome.Failure(
                "No Gemini API key is saved. Add one in Settings → Gemini API key.",
                GeminiErrorKind.INVALID_KEY
            )
        }
        var lastFailure: GeminiOutcome.Failure? = null
        for ((index, model) in MODELS.withIndex()) {
            val attempt = callModel(apiKey, model, request)
            if (attempt is GeminiOutcome.Failure) {
                lastFailure = attempt
                val canFallback = index < MODELS.lastIndex && attempt.httpCode in FALLBACK_CODES
                if (canFallback) continue
                if (index == MODELS.lastIndex && attempt.httpCode == 404) {
                    return@withContext GeminiOutcome.Failure(
                        "No supported Gemini model is available for this API key. Check that the Generative Language API is enabled for your project.",
                        GeminiErrorKind.MODEL_UNAVAILABLE,
                        retryable = false,
                        httpCode = 404
                    )
                }
                return@withContext attempt
            }
            return@withContext attempt
        }
        lastFailure ?: GeminiOutcome.Failure("Gemini did not respond.", GeminiErrorKind.UNKNOWN, retryable = true)
    }

    private fun callModel(apiKey: String, model: String, request: GeminiRequest): GeminiOutcome {
        val payload = JSONObject().apply {
            put(
                "system_instruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", request.systemPrompt)))
            )
            put("contents", request.contents)
            put(
                "generationConfig",
                JSONObject().apply {
                    put("temperature", request.temperature)
                    put("topP", 0.95)
                    put("maxOutputTokens", request.maxOutputTokens)
                    if (model.startsWith("gemini-2.5") && request.thinkingBudget != null) {
                        put("thinkingConfig", JSONObject().put("thinkingBudget", request.thinkingBudget))
                    }
                }
            )
            if (request.tools != null) {
                put("tools", request.tools)
                put(
                    "tool_config",
                    JSONObject().put("function_calling_config", JSONObject().put("mode", "AUTO"))
                )
            }
        }
        val httpRequest = Request.Builder()
            .url("$BASE_URL/models/$model:generateContent")
            .header("x-goog-api-key", apiKey)
            .post(payload.toString().toRequestBody(jsonMedia))
            .build()
        return try {
            client.newCall(httpRequest).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    mapHttpError(response.code, body, model)
                } else {
                    parseSuccess(body)
                }
            }
        } catch (e: UnknownHostException) {
            GeminiOutcome.Failure(
                "No internet connection, or Gemini can't be reached. Check your connection and try again.",
                GeminiErrorKind.NETWORK,
                retryable = true
            )
        } catch (e: SocketTimeoutException) {
            GeminiOutcome.Failure(
                "Gemini took too long to respond. Please try again.",
                GeminiErrorKind.TIMEOUT,
                retryable = true
            )
        } catch (e: IOException) {
            GeminiOutcome.Failure(
                "The connection dropped before Gemini replied. Check your internet and try again.",
                GeminiErrorKind.NETWORK,
                retryable = true
            )
        } catch (e: Exception) {
            GeminiOutcome.Failure(
                "Something went wrong while reading Gemini's response. Please try again.",
                GeminiErrorKind.UNKNOWN,
                retryable = true
            )
        }
    }

    private fun parseSuccess(body: String): GeminiOutcome {
        return try {
            val root = JSONObject(body)
            val promptFeedback = root.optJSONObject("promptFeedback")
            val blockReason = promptFeedback?.optString("blockReason").orEmpty()
            if (blockReason.isNotBlank() && blockReason != "BLOCK_REASON_UNSPECIFIED") {
                return blocked()
            }
            val candidates = root.optJSONArray("candidates")
            if (candidates == null || candidates.length() == 0) {
                return GeminiOutcome.Failure(
                    "Gemini returned an empty response. Please try rephrasing your message.",
                    GeminiErrorKind.EMPTY,
                    retryable = true
                )
            }
            val candidate = candidates.getJSONObject(0)
            val finishReason = candidate.optString("finishReason").uppercase()
            if (finishReason in BLOCKED_FINISH_REASONS) return blocked()
            val parts = candidate.optJSONObject("content")?.optJSONArray("parts")
            val text = StringBuilder()
            val calls = ArrayList<GeminiFunctionCall>()
            if (parts != null) {
                for (i in 0 until parts.length()) {
                    val part = parts.optJSONObject(i) ?: continue
                    if (part.optBoolean("thought", false)) continue
                    part.optString("text", "").takeIf { it.isNotBlank() }?.let { text.append(it) }
                    val functionCall = part.optJSONObject("functionCall")
                    if (functionCall != null) {
                        val name = functionCall.optString("name")
                        val argsObj = functionCall.optJSONObject("args") ?: JSONObject()
                        val args = LinkedHashMap<String, String>()
                        val keys = argsObj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            val v = argsObj.opt(k)
                            if (v != null && v != JSONObject.NULL) args[k] = v.toString()
                        }
                        if (name.isNotBlank()) calls.add(GeminiFunctionCall(name, args))
                    }
                }
            }
            if (calls.isNotEmpty()) {
                return GeminiOutcome.ToolCalls(calls = calls, preamble = text.toString().trim())
            }
            val finalText = text.toString().trim()
            if (finalText.isEmpty()) {
                val msg = if (finishReason == "MAX_TOKENS") {
                    "The answer was cut off before any text was produced. Try asking for a shorter answer."
                } else {
                    "Gemini returned an empty response. Please try rephrasing your message."
                }
                GeminiOutcome.Failure(msg, GeminiErrorKind.EMPTY, retryable = true)
            } else {
                GeminiOutcome.Text(finalText)
            }
        } catch (_: Exception) {
            GeminiOutcome.Failure(
                "Gemini's response could not be read. Please try again.",
                GeminiErrorKind.UNKNOWN,
                retryable = true
            )
        }
    }

    private fun blocked(): GeminiOutcome.Failure = GeminiOutcome.Failure(
        "Gemini blocked that response (safety or content policy). Try asking in a different way.",
        GeminiErrorKind.BLOCKED,
        retryable = false
    )

    private fun mapHttpError(code: Int, body: String, model: String): GeminiOutcome.Failure {
        val apiMessage = parseApiMessage(body)
        val lower = apiMessage.lowercase()
        return when {
            code == 400 && (lower.contains("api key") || lower.contains("api_key")) -> GeminiOutcome.Failure(
                "That Gemini API key isn't valid. Update it in Settings → Gemini API key.",
                GeminiErrorKind.INVALID_KEY, httpCode = code
            )
            code == 400 && lower.contains("quota") -> quotaFailure(code)
            code == 400 -> GeminiOutcome.Failure(
                "Gemini rejected the request: ${shorten(apiMessage)}",
                GeminiErrorKind.INVALID_REQUEST, httpCode = code
            )
            code == 401 || code == 403 -> GeminiOutcome.Failure(
                "Gemini denied access with this API key. Check that the key is active and the Generative Language API is enabled for its project.",
                GeminiErrorKind.INVALID_KEY, httpCode = code
            )
            code == 404 -> GeminiOutcome.Failure(
                "The Gemini model ($model) isn't available for this API key.",
                GeminiErrorKind.MODEL_UNAVAILABLE, httpCode = code
            )
            code == 429 -> quotaFailure(code)
            code == 500 || code == 502 || code == 503 || code == 504 -> GeminiOutcome.Failure(
                "Gemini is temporarily unavailable (HTTP $code). Please try again in a moment.",
                GeminiErrorKind.SERVER, retryable = true, httpCode = code
            )
            code in 500..599 -> GeminiOutcome.Failure(
                "Gemini hit a server error (HTTP $code). Please try again.",
                GeminiErrorKind.SERVER, retryable = true, httpCode = code
            )
            else -> GeminiOutcome.Failure(
                "Gemini request failed (HTTP $code)${if (apiMessage.isNotBlank()) ": ${shorten(apiMessage)}" else "."}",
                GeminiErrorKind.UNKNOWN, retryable = code >= 500, httpCode = code
            )
        }
    }

    private fun quotaFailure(code: Int): GeminiOutcome.Failure = GeminiOutcome.Failure(
        "Gemini's quota or rate limit is exhausted for this API key. Wait a minute and try again — free-tier limits also reset over time in Google AI Studio.",
        GeminiErrorKind.QUOTA, retryable = true, httpCode = code
    )

    private fun parseApiMessage(body: String): String {
        return try {
            JSONObject(body).optJSONObject("error")?.optString("message").orEmpty()
        } catch (_: Exception) {
            ""
        }
    }

    private fun shorten(message: String, max: Int = 180): String {
        val clean = message.replace(Regex("\\s+"), " ").trim()
        return if (clean.length > max) clean.take(max - 1) + "…" else clean
    }

    companion object {
        private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
        val MODELS = listOf("gemini-2.5-flash", "gemini-2.0-flash")
        private val FALLBACK_CODES = setOf(404, 429, 500, 502, 503, 504)
        private val BLOCKED_FINISH_REASONS = setOf(
            "SAFETY", "RECITATION", "PROHIBITED_CONTENT", "BLOCKLIST", "SPII", "IMAGE_SAFETY"
        )
    }
}
