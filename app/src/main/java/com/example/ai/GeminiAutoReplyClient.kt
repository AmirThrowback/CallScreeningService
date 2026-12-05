package com.example.ai

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

object GeminiAutoReplyClient {

    private const val TAG = "GeminiAutoReplyClient"
    private const val MODEL_NAME = "gemini-3.8-flash"
    private const val TIMEOUT_MS = 45_000L

    private val model by lazy {
        Firebase.ai.generativeModel(
            modelName = MODEL_NAME,
            generationConfig = generationConfig {
                temperature = 0.4f
                maxOutputTokens = 120
            }
        )
    }

    suspend fun generateAutoReply(
        reason: String,
        freeTime: String,
        callerLabel: String? = null
    ): Result<String> {
        val cleanReason = reason.trim().ifBlank { "currently unavailable" }
        val cleanFreeTime = freeTime.trim().ifBlank { "later today" }
        val callerContext = callerLabel?.takeIf { it.isNotBlank() }?.let { "Caller: $it\n" } ?: ""

        val prompt = """
            Draft a single short, warm, polite SMS auto-reply for an incoming phone call that was just declined because the recipient is in Busy Mode.
            Requirements:
            - Clearly explain I am busy ($cleanReason).
            - Mention when I will be free ($cleanFreeTime).
            - Politely ask what the call is about.
            - Keep it concise, ideally under 160 characters (1-2 sentences).
            - Output plain SMS text only: no quotes, no markdown, no bullet points, no hashtags.
            ${callerContext}Context -> Busy reason: "$cleanReason" | Free time: "$cleanFreeTime"
        """.trimIndent()

        return try {
            val response = withTimeout(TIMEOUT_MS) {
                model.generateContent(prompt)
            }
            val rawText = response.text?.trim()?.removeSurrounding("\"")
            if (!rawText.isNullOrBlank()) {
                Result.success(rawText)
            } else {
                val msg = "Gemini returned an empty auto-reply."
                Log.e(TAG, msg)
                Result.failure(IllegalStateException(msg))
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Gemini auto-reply generation timed out", e)
            Result.failure(IllegalStateException("Gemini timed out after 45 seconds. Please check connectivity and try again.", e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Gemini auto-reply generation failed", e)
            Result.failure(e)
        }
    }

    fun buildFallbackReply(reason: String, freeTime: String): String {
        val cleanReason = reason.trim().ifBlank { "busy right now" }
        val cleanFreeTime = freeTime.trim().ifBlank { "later today" }
        return "Hi! I can't take calls right now ($cleanReason). I'll be free $cleanFreeTime. Could you text what this is about?"
    }
}
