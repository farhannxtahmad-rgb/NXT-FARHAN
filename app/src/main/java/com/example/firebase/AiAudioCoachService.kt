package com.example.firebase

import android.util.Log
import com.example.model.SyncSettings
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "AiAudioCoachService"
private const val PRIMARY_MODEL_NAME = "gemini-4-hydrogen"
private const val FALLBACK_MODEL_NAME = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

data class AiAudioTuningRecommendation(
    val summary: String,
    val diagnosis: String,
    val tips: List<String>,
    val suggestedSync: SyncSettings
)

/**
 * Firebase AI Logic service powering Fam Sound Tracker's Gemini Audio Coach.
 * Uses gemini-4-hydrogen (ThinkingLevel.LOW) with automatic failover to
 * gemini-3.5-flash-lite (ThinkingLevel.MINIMAL) and split coroutine timeouts.
 */
class AiAudioCoachService {

    private val coachSystemInstruction = content {
        text(
            "You are the built-in AI Sound Engineer for Fam Sound Tracker, a low-latency " +
                "Android + Windows desktop Wi-Fi and USB ADB audio streaming " +
                "and multi-phone speaker sync app. Give concise, practical, accurate audio " +
                "engineering and network sync advice grounded in the user's live telemetry " +
                "(RTT latency, jitter, buffer fill, transport mode Wi-Fi vs USB_ADB, and sync settings)."
        )
    }

    private val audioTuningSchema = Schema.obj(
        properties = mapOf(
            "summary" to Schema.string(description = "One-sentence headline summary of the recommended tuning"),
            "diagnosis" to Schema.string(description = "Short technical diagnosis of current latency, jitter, and transport"),
            "tips" to Schema.array(
                items = Schema.string(),
                description = "2 to 4 actionable short bullet tips for cleaner sync"
            ),
            "recommendedBufferMs" to Schema.integer(description = "Recommended target jitter buffer in ms (10 to 200)"),
            "recommendedCalibrationMs" to Schema.integer(description = "Recommended lip-sync calibration offset in ms (-200 to 200)"),
            "adaptiveBuffering" to Schema.boolean(description = "Whether adaptive jitter buffering should be enabled"),
            "driftCorrection" to Schema.boolean(description = "Whether clock drift correction should be enabled"),
            "lowLatencyMode" to Schema.boolean(description = "Whether low-latency playback mode should be enabled"),
            "useTcpAudioFallback" to Schema.boolean(description = "Whether TCP fallback should be enabled instead of UDP")
        )
    )

    private fun createChatModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            systemInstruction = coachSystemInstruction,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )

    private fun createTuningModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            systemInstruction = coachSystemInstruction,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = audioTuningSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            }
        )

    private val primaryChatModel by lazy {
        createChatModel(modelName = PRIMARY_MODEL_NAME, level = ThinkingLevel.LOW)
    }

    private val fallbackChatModel by lazy {
        createChatModel(modelName = FALLBACK_MODEL_NAME, level = ThinkingLevel.MINIMAL)
    }

    private val primaryTuningModel by lazy {
        createTuningModel(modelName = PRIMARY_MODEL_NAME, level = ThinkingLevel.LOW)
    }

    private val fallbackTuningModel by lazy {
        createTuningModel(modelName = FALLBACK_MODEL_NAME, level = ThinkingLevel.MINIMAL)
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    /**
     * Streams a multi-turn chat reply while preserving split-timeout failover across models.
     */
    suspend fun sendChatMessageStream(
        history: List<Content>,
        userMessageWithContext: String,
        onStreamingText: (String) -> Unit
    ): String {
        return runWithFallback(primaryChatModel, fallbackChatModel) { model ->
            val chat = model.startChat(history = history)
            val accumulated = StringBuilder()
            chat.sendMessageStream(userMessageWithContext).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    accumulated.append(delta)
                    onStreamingText(accumulated.toString())
                }
            }
            accumulated.toString()
        }
    }

    /**
     * Generates a structured JSON audio sync recommendation by streaming raw JSON chunks
     * under a strict responseSchema and parsing directly with JSONObject.
     */
    suspend fun analyzeTelemetryAndRecommend(telemetrySummary: String): AiAudioTuningRecommendation {
        val prompt = buildString {
            appendLine("Analyze the following live Fam Sound Tracker audio telemetry and settings,")
            appendLine("and return an optimal SyncSettings tuning recommendation as strict JSON:")
            appendLine(telemetrySummary)
        }
        val jsonString = runWithFallback(primaryTuningModel, fallbackTuningModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }
        check(jsonString.isNotBlank()) { "Gemini returned an empty JSON response." }

        val json = JSONObject(jsonString)
        val tipsArray = json.optJSONArray("tips")
        val tips = if (tipsArray != null) {
            (0 until tipsArray.length()).mapNotNull { idx ->
                tipsArray.optString(idx).takeIf { it.isNotBlank() }
            }
        } else {
            emptyList()
        }

        val suggestedSync = SyncSettings(
            targetBufferMs = json.optInt("recommendedBufferMs", 35).coerceIn(10, 200),
            latencyCalibrationMs = json.optInt("recommendedCalibrationMs", 0).coerceIn(-200, 200),
            adaptiveBuffering = json.optBoolean("adaptiveBuffering", true),
            driftCorrection = json.optBoolean("driftCorrection", true),
            lowLatencyMode = json.optBoolean("lowLatencyMode", true),
            useTcpAudioFallback = json.optBoolean("useTcpAudioFallback", false)
        )

        return AiAudioTuningRecommendation(
            summary = json.optString("summary", "Recommended studio sync tuning"),
            diagnosis = json.optString("diagnosis", "Optimized based on your current transport and buffer settings."),
            tips = tips,
            suggestedSync = suggestedSync
        )
    }
}
