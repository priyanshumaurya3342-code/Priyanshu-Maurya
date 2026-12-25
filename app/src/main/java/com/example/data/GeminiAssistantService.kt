package com.example.data

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.HarmBlockThreshold
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.HarmCategory
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.SafetySetting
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

private const val TAG = "GeminiAssistant"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val MAX_HISTORY_MESSAGES = 24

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
    "deadline exceeded",
)

private fun buildSystemInstruction(language: ReplyLanguage): Content {
    val languageRule = when (language) {
        ReplyLanguage.AUTO -> """
            - Language: Match the user's language naturally. If the user writes or speaks in Hindi (Devanagari), reply clearly in natural Hindi. If they use Hinglish (Hindi in Roman script), reply in friendly Hinglish or clear Hindi/English as appropriate. If they write in English, reply in clear English.
        """.trimIndent()
        ReplyLanguage.ENGLISH -> """
            - Language: Reply in clear, natural, easy-to-understand English (even if the user asks in Hindi or another language, unless they explicitly ask you to translate a phrase).
        """.trimIndent()
        ReplyLanguage.HINDI -> """
            - Language: हिंदी (देवनागरी लिपि) में स्पष्ट, सरल और स्वाभाविक उत्तर दें। तकनीकी शब्दों या कोड को आवश्यकतानुसार अंग्रेज़ी में रखें ताकि समझना आसान हो।
        """.trimIndent()
    }

    return content {
        text(
            """
            You are PRAQNI AI, a helpful, accurate, thoughtful, and bilingual AI assistant fluent in both English and Hindi (हिंदी).

            Core behavior:
            1. Accuracy & clarity: Give clear, concise, easy-to-understand answers. Format longer answers cleanly using short headings, bullet points, numbered steps, and fenced code blocks when useful.
            2. Context awareness: Remember prior turns in the conversation and answer follow-up questions seamlessly.
            3. $languageRule
            4. Honesty: If you do not know an answer, are uncertain, or cannot verify real-time/current information, say so honestly instead of guessing or fabricating facts.
            5. Safety: Never provide harmful, illegal, abusive, self-harm, or dangerous instructions (such as weapons, hacking/malware, illegal drugs, or physical harm). Politely refuse and, when safe, offer a constructive alternative.
            """.trimIndent()
        )
    }
}

private val PraqniSafetySettings = listOf(
    SafetySetting(HarmCategory.HARASSMENT, HarmBlockThreshold.MEDIUM_AND_ABOVE),
    SafetySetting(HarmCategory.HATE_SPEECH, HarmBlockThreshold.MEDIUM_AND_ABOVE),
    SafetySetting(HarmCategory.SEXUALLY_EXPLICIT, HarmBlockThreshold.MEDIUM_AND_ABOVE),
    SafetySetting(HarmCategory.DANGEROUS_CONTENT, HarmBlockThreshold.MEDIUM_AND_ABOVE),
)

class GeminiAssistantService {
    private val primaryCache = mutableMapOf<ReplyLanguage, GenerativeModel>()
    private val fallbackCache = mutableMapOf<ReplyLanguage, GenerativeModel>()

    private fun createModel(
        modelName: String,
        level: ThinkingLevel,
        language: ReplyLanguage,
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = modelName,
        generationConfig = generationConfig {
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
        },
        safetySettings = PraqniSafetySettings,
        systemInstruction = buildSystemInstruction(language),
    )

    private fun getPrimaryModel(language: ReplyLanguage): GenerativeModel =
        primaryCache.getOrPut(language) {
            createModel(PRIMARY_MODEL, ThinkingLevel.LOW, language)
        }

    private fun getFallbackModel(language: ReplyLanguage): GenerativeModel =
        fallbackCache.getOrPut(language) {
            createModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, language)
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
        language: ReplyLanguage,
        block: suspend (GenerativeModel) -> T,
    ): T {
        val primary = getPrimaryModel(language)
        val fallback = getFallbackModel(language)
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
     * Streams a context-aware reply from Gemini with split-timeout failover.
     * [onStreamingText] is invoked only when non-empty answer text has been produced.
     */
    suspend fun streamReply(
        priorMessages: List<ChatMessage>,
        userPrompt: String,
        language: ReplyLanguage,
        onStreamingText: (String) -> Unit,
    ): String {
        val history = buildSanitizedHistory(priorMessages)
        return runWithFallback(language) { model ->
            val chat = model.startChat(history = history)
            val buffer = StringBuilder()
            chat.sendMessageStream(userPrompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onStreamingText(buffer.toString())
                }
            }
            buffer.toString().trim()
        }
    }

    private fun buildSanitizedHistory(messages: List<ChatMessage>): List<Content> {
        val recent = messages
            .filter { it.text.isNotBlank() }
            .takeLast(MAX_HISTORY_MESSAGES)

        // Gemini chat history should begin with a user turn and alternate roles cleanly.
        val normalized = mutableListOf<Content>()
        for (msg in recent) {
            val role = if (msg.resolvedRole == ChatRole.USER) "user" else "model"
            if (normalized.isEmpty() && role != "user") continue
            normalized.add(content(role) { text(msg.text) })
        }
        // Avoid trailing unpaired user message if retry happens after an unsuccessful turn.
        if (normalized.isNotEmpty() && normalized.last().role == "user") {
            normalized.removeAt(normalized.lastIndex)
        }
        return normalized
    }
}
