package com.example.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ChatMessage
import com.example.data.ChatRepository
import com.example.data.ChatRole
import com.example.data.Conversation
import com.example.data.GeminiAssistantService
import com.example.data.InputSource
import com.example.data.PreferencesStore
import com.example.data.ReplyLanguage
import com.example.data.ThemeMode
import com.example.data.UiState
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val TAG = "ChatViewModel"
private const val STOP_TIMEOUT_MS = 5_000L

data class GenerationState(
    val isGenerating: Boolean = false,
    val isWaitingForFirstToken: Boolean = false,
    val streamingText: String = "",
    val optimisticUserPrompt: String? = null,
    val optimisticInputSource: InputSource = InputSource.TEXT,
    val errorMessage: String? = null,
    val failedPrompt: String? = null,
    val failedInputSource: InputSource = InputSource.TEXT,
)

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModel(
    private val repository: ChatRepository,
    private val geminiService: GeminiAssistantService,
    private val preferencesStore: PreferencesStore,
    private val currentUserId: String,
) : ViewModel() {

    private val _activeConversationId = MutableStateFlow<String?>(null)
    val activeConversationId: StateFlow<String?> = _activeConversationId.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedLanguage = MutableStateFlow(preferencesStore.defaultLanguage.value)
    val selectedLanguage: StateFlow<ReplyLanguage> = _selectedLanguage.asStateFlow()

    private val _generationState = MutableStateFlow(GenerationState())
    val generationState: StateFlow<GenerationState> = _generationState.asStateFlow()

    private val _noticeMessage = MutableStateFlow<String?>(null)
    val noticeMessage: StateFlow<String?> = _noticeMessage.asStateFlow()

    val themeMode: StateFlow<ThemeMode> = preferencesStore.themeMode

    private var activeGenerationJob: Job? = null

    val conversationsState: StateFlow<UiState<List<Conversation>>> =
        repository.observeConversations(currentUserId)
            .map<List<Conversation>, UiState<List<Conversation>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing conversations", rootError)
                emit(UiState.Error(rootError.message ?: "Failed to load chat history."))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading,
            )

    val filteredConversations: StateFlow<UiState<List<Conversation>>> =
        combine(conversationsState, _searchQuery) { state, query ->
            when (state) {
                is UiState.Loading -> UiState.Loading
                is UiState.Error -> state
                is UiState.Success -> {
                    val trimmed = query.trim()
                    if (trimmed.isEmpty()) {
                        state
                    } else {
                        val lower = trimmed.lowercase()
                        UiState.Success(
                            state.data.filter { conv ->
                                conv.title.lowercase().contains(lower) ||
                                    conv.lastMessagePreview.lowercase().contains(lower)
                            }
                        )
                    }
                }
            }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = UiState.Loading,
        )

    val messagesState: StateFlow<UiState<List<ChatMessage>>> =
        _activeConversationId
            .flatMapLatest { convId ->
                if (convId == null) {
                    flowOf<UiState<List<ChatMessage>>>(UiState.Success(emptyList()))
                } else {
                    repository.observeMessages(currentUserId, convId)
                        .map<List<ChatMessage>, UiState<List<ChatMessage>>> { UiState.Success(it) }
                        .catch { error ->
                            val firestoreError = generateSequence(error) { it.cause }
                                .filterIsInstance<FirebaseFirestoreException>()
                                .firstOrNull()
                            if (firestoreError == null && error is CancellationException) throw error
                            val rootError = firestoreError ?: error
                            Log.w(TAG, "Error observing messages", rootError)
                            emit(UiState.Error(rootError.message ?: "Failed to load messages."))
                        }
                }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Success(emptyList()),
            )

    val activeConversation: StateFlow<Conversation?> =
        combine(conversationsState, _activeConversationId) { state, id ->
            if (id != null && state is UiState.Success) {
                state.data.firstOrNull { it.id == id }
            } else {
                null
            }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = null,
        )

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun selectLanguage(language: ReplyLanguage) {
        _selectedLanguage.value = language
        preferencesStore.setDefaultLanguage(language)
        val convId = _activeConversationId.value
        if (convId != null) {
            viewModelScope.launch {
                repository.updateConversationLanguage(currentUserId, convId, language)
            }
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        preferencesStore.setThemeMode(mode)
    }

    fun startNewChat() {
        stopGeneration()
        _activeConversationId.value = null
        _generationState.value = GenerationState()
    }

    fun openConversation(conversation: Conversation) {
        stopGeneration()
        _activeConversationId.value = conversation.id
        _selectedLanguage.value = conversation.resolvedLanguage
        _generationState.value = GenerationState()
    }

    fun deleteConversation(conversationId: String) {
        if (_activeConversationId.value == conversationId) {
            stopGeneration()
            _activeConversationId.value = null
            _generationState.value = GenerationState()
        }
        viewModelScope.launch {
            val result = repository.deleteConversation(currentUserId, conversationId)
            result.onFailure { err ->
                _noticeMessage.value = err.localizedMessage ?: "Failed to delete conversation."
            }
        }
    }

    fun clearNotice() {
        _noticeMessage.value = null
    }

    fun stopGeneration() {
        activeGenerationJob?.cancel()
        activeGenerationJob = null
        _generationState.update { current ->
            current.copy(
                isGenerating = false,
                isWaitingForFirstToken = false,
                streamingText = "",
                optimisticUserPrompt = null,
            )
        }
    }

    fun dismissError() {
        _generationState.update {
            it.copy(errorMessage = null, failedPrompt = null)
        }
    }

    fun retryLastFailed() {
        val state = _generationState.value
        val prompt = state.failedPrompt ?: return
        val source = state.failedInputSource
        sendMessage(prompt, source, isRetry = true)
    }

    fun sendMessage(
        rawPrompt: String,
        inputSource: InputSource = InputSource.TEXT,
        isRetry: Boolean = false,
    ) {
        val prompt = rawPrompt.trim()
        if (prompt.isEmpty() || _generationState.value.isGenerating) return

        val language = _selectedLanguage.value
        val priorSnapshot = (messagesState.value as? UiState.Success)?.data.orEmpty()
        val existingConversationId = _activeConversationId.value

        activeGenerationJob?.cancel()
        activeGenerationJob = viewModelScope.launch {
            _generationState.value = GenerationState(
                isGenerating = true,
                isWaitingForFirstToken = true,
                streamingText = "",
                optimisticUserPrompt = if (existingConversationId == null) prompt else null,
                optimisticInputSource = inputSource,
                errorMessage = null,
                failedPrompt = null,
            )

            try {
                // Step 1: Ensure conversation and user message exist in Firestore (skip duplicate save on retry)
                val targetConversationId: String
                val historyForGemini: List<ChatMessage>
                val countAfterUserMessage: Long

                if (existingConversationId == null) {
                    val createResult = repository.createConversationWithFirstMessage(
                        userId = currentUserId,
                        text = prompt,
                        inputSource = inputSource,
                        language = language,
                    )
                    targetConversationId = createResult.getOrElse { error ->
                        throw error
                    }
                    _activeConversationId.value = targetConversationId
                    historyForGemini = emptyList()
                    countAfterUserMessage = 1L
                } else {
                    targetConversationId = existingConversationId
                    if (isRetry) {
                        historyForGemini = priorSnapshot.dropLastWhile {
                            it.resolvedRole == ChatRole.USER && it.text.trim() == prompt
                        }
                        countAfterUserMessage = priorSnapshot.size.toLong().coerceAtLeast(1L)
                    } else {
                        historyForGemini = priorSnapshot
                        val nextCount = priorSnapshot.size.toLong() + 1L
                        val appendResult = repository.appendMessage(
                            userId = currentUserId,
                            conversationId = targetConversationId,
                            role = ChatRole.USER,
                            text = prompt,
                            inputSource = inputSource,
                            language = language,
                            nextMessageCount = nextCount,
                        )
                        appendResult.getOrElse { error -> throw error }
                        countAfterUserMessage = nextCount
                    }
                }

                // Clear optimistic prompt once Firestore holds the active conversation
                _generationState.update { it.copy(optimisticUserPrompt = null) }

                // Step 2: Stream response from Gemini via Firebase AI Logic
                val fullReply = geminiService.streamReply(
                    priorMessages = historyForGemini,
                    userPrompt = prompt,
                    language = language,
                    onStreamingText = { partial ->
                        _generationState.update {
                            it.copy(
                                isWaitingForFirstToken = false,
                                streamingText = partial,
                            )
                        }
                    },
                )

                if (fullReply.isBlank()) {
                    _generationState.value = GenerationState(
                        errorMessage = "PRAQNI AI returned an empty response. Please try again.",
                        failedPrompt = prompt,
                        failedInputSource = inputSource,
                    )
                    return@launch
                }

                // Step 3: Persist the completed assistant reply atomically
                val saveAiResult = repository.appendMessage(
                    userId = currentUserId,
                    conversationId = targetConversationId,
                    role = ChatRole.MODEL,
                    text = fullReply,
                    inputSource = InputSource.TEXT,
                    language = language,
                    nextMessageCount = countAfterUserMessage + 1L,
                )
                saveAiResult.onFailure { err ->
                    Log.e(TAG, "Failed to persist AI reply", err)
                    _noticeMessage.value = "Reply received, but failed to save to history."
                }

                _generationState.value = GenerationState()
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI generation timed out", e)
                _generationState.value = GenerationState(
                    errorMessage = "Response timed out. Please try again.",
                    failedPrompt = prompt,
                    failedInputSource = inputSource,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Chat turn failed", e)
                _generationState.value = GenerationState(
                    errorMessage = e.localizedMessage?.takeIf { it.isNotBlank() }
                        ?: "Something went wrong. Please try again.",
                    failedPrompt = prompt,
                    failedInputSource = inputSource,
                )
            } finally {
                activeGenerationJob = null
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        activeGenerationJob?.cancel()
    }
}
