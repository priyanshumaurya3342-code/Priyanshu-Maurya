package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class ReplyLanguage(val code: String, val speechLocale: String) {
    AUTO("auto", "en-IN"),
    ENGLISH("en", "en-IN"),
    HINDI("hi", "hi-IN");

    companion object {
        fun fromCode(raw: String?): ReplyLanguage =
            entries.firstOrNull { it.code == raw } ?: AUTO
    }
}

enum class InputSource(val code: String) {
    TEXT("text"),
    VOICE("voice");

    companion object {
        fun fromCode(raw: String?): InputSource =
            entries.firstOrNull { it.code == raw } ?: TEXT
    }
}

enum class ChatRole(val code: String) {
    USER("user"),
    MODEL("model");

    companion object {
        fun fromCode(raw: String?): ChatRole =
            entries.firstOrNull { it.code == raw } ?: USER
    }
}

enum class ThemeMode(val code: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    companion object {
        fun fromCode(raw: String?): ThemeMode =
            entries.firstOrNull { it.code == raw } ?: SYSTEM
    }
}

@Keep
@IgnoreExtraProperties
data class Conversation(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val lastMessagePreview: String = "",
    val languagePreference: String = ReplyLanguage.AUTO.code,
    val messageCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    val resolvedLanguage: ReplyLanguage
        get() = ReplyLanguage.fromCode(languagePreference)
}

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val role: String = ChatRole.USER.code,
    val text: String = "",
    val inputSource: String = InputSource.TEXT.code,
    @ServerTimestamp val createdAt: Timestamp? = null,
) {
    val resolvedRole: ChatRole
        get() = ChatRole.fromCode(role)

    val resolvedInputSource: InputSource
        get() = InputSource.fromCode(inputSource)
}

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

data class StarterPrompt(
    val title: String,
    val prompt: String,
    val badge: String,
)

val DefaultStarterPrompts = listOf(
    StarterPrompt(
        title = "Quantum computing",
        prompt = "Explain quantum computing in simple terms with a real-life example.",
        badge = "EN",
    ),
    StarterPrompt(
        title = "सुबह की दिनचर्या",
        prompt = "बेहतर स्वास्थ्य और ऊर्जा के लिए सुबह की एक सरल दिनचर्या बताएं।",
        badge = "हिं",
    ),
    StarterPrompt(
        title = "Draft a follow-up email",
        prompt = "Write a polite, concise follow-up email after a job interview.",
        badge = "EN",
    ),
    StarterPrompt(
        title = "Python बनाम Kotlin",
        prompt = "Python और Kotlin में मुख्य अंतर क्या हैं? शुरुआती के लिए कौन सा बेहतर है?",
        badge = "हिं",
    ),
)

fun deriveConversationTitle(prompt: String): String {
    val cleaned = prompt
        .replace(Regex("\\s+"), " ")
        .trim()
        .ifEmpty { "New Chat" }
    return if (cleaned.length <= 52) cleaned else cleaned.take(49).trimEnd() + "…"
}

fun deriveMessagePreview(text: String): String {
    val cleaned = text
        .replace(Regex("[#*`>]+"), "")
        .replace(Regex("\\s+"), " ")
        .trim()
    return if (cleaned.length <= 140) cleaned else cleaned.take(137).trimEnd() + "…"
}
