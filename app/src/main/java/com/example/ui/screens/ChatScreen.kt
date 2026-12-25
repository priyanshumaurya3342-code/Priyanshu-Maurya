package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddComment
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.auth.signOutUser
import com.example.data.ChatRole
import com.example.data.Conversation
import com.example.data.InputSource
import com.example.data.ReplyLanguage
import com.example.data.UiState
import com.example.speech.TextToSpeechManager
import com.example.speech.VoiceInputManager
import com.example.speech.VoiceUiState
import com.example.ui.components.AssistantMessageItem
import com.example.ui.components.ChatComposer
import com.example.ui.components.ThinkingIndicator
import com.example.ui.components.UserMessageBubble
import com.example.ui.theme.LocalPraqniColors
import com.example.ui.theme.bilingualFontFamily
import com.example.viewmodel.ChatViewModel
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    currentUser: FirebaseUser,
    viewModel: ChatViewModel,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val conversationsState by viewModel.filteredConversations.collectAsStateWithLifecycle()
    val messagesState by viewModel.messagesState.collectAsStateWithLifecycle()
    val activeConversation by viewModel.activeConversation.collectAsStateWithLifecycle()
    val activeConversationId by viewModel.activeConversationId.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val selectedLanguage by viewModel.selectedLanguage.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val generationState by viewModel.generationState.collectAsStateWithLifecycle()
    val noticeMessage by viewModel.noticeMessage.collectAsStateWithLifecycle()

    var inputText by remember { mutableStateOf("") }
    var lastInputSource by remember { mutableStateOf(InputSource.TEXT) }
    var pendingDeleteConversation by remember { mutableStateOf<Conversation?>(null) }
    var languageMenuExpanded by remember { mutableStateOf(false) }

    val voiceManager = remember(context) {
        VoiceInputManager(context) { transcript ->
            inputText = transcript
            lastInputSource = InputSource.VOICE
        }
    }
    val ttsManager = remember(context) { TextToSpeechManager(context) }
    val voiceState by voiceManager.state.collectAsStateWithLifecycle()
    val speakingMessageId by ttsManager.speakingMessageId.collectAsStateWithLifecycle()

    DisposableEffect(voiceManager, ttsManager) {
        onDispose {
            voiceManager.release()
            ttsManager.release()
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            voiceManager.startListening(selectedLanguage)
        } else {
            scope.launch {
                snackbarHostState.showSnackbar(context.getString(R.string.voice_permission_denied))
            }
        }
    }

    fun triggerVoiceInput() {
        val hasPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPermission) {
            voiceManager.startListening(selectedLanguage)
        } else {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(voiceState) {
        val current = voiceState
        if (current is VoiceUiState.Error) {
            snackbarHostState.showSnackbar(current.message)
            voiceManager.clearError()
        }
    }

    LaunchedEffect(noticeMessage) {
        val msg = noticeMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearNotice()
        }
    }

    BackHandler(enabled = drawerState.isOpen) {
        scope.launch { drawerState.close() }
    }

    val firstName = remember(currentUser.displayName) {
        currentUser.displayName?.trim()?.substringBefore(" ")?.takeIf { it.isNotBlank() }
    }

    val handleSend: (String, InputSource) -> Unit = { text, source ->
        val trimmed = text.trim()
        if (trimmed.isNotEmpty() && !generationState.isGenerating) {
            ttsManager.stop()
            voiceManager.cancelListening()
            inputText = ""
            lastInputSource = InputSource.TEXT
            viewModel.sendMessage(trimmed, source)
        }
    }

    val drawerBody: @Composable (onClose: (() -> Unit)?) -> Unit = { onClose ->
        ChatDrawerContent(
            userName = currentUser.displayName,
            userEmail = currentUser.email,
            conversationsState = conversationsState,
            activeConversationId = activeConversationId,
            searchQuery = searchQuery,
            selectedLanguage = selectedLanguage,
            themeMode = themeMode,
            onSearchQueryChange = viewModel::updateSearchQuery,
            onNewChatClick = {
                ttsManager.stop()
                viewModel.startNewChat()
                onClose?.invoke()
            },
            onConversationClick = { conv ->
                ttsManager.stop()
                viewModel.openConversation(conv)
                onClose?.invoke()
            },
            onDeleteRequest = { conv ->
                pendingDeleteConversation = conv
            },
            onLanguageSelected = viewModel::selectLanguage,
            onThemeModeSelected = viewModel::setThemeMode,
            onSignOutClick = {
                ttsManager.stop()
                voiceManager.cancelListening()
                signOutUser(credentialManager, scope)
            },
            onCloseClick = onClose,
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExpanded = maxWidth >= 840.dp

        val mainContent: @Composable () -> Unit = {
            Scaffold(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding(),
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                snackbarHost = {
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier.navigationBarsPadding(),
                    )
                },
                topBar = {
                    TopAppBar(
                        modifier = Modifier.statusBarsPadding(),
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.background,
                        ),
                        navigationIcon = {
                            if (!isExpanded) {
                                IconButton(
                                    onClick = { scope.launch { drawerState.open() } },
                                    modifier = Modifier.testTag("open_drawer_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Menu,
                                        contentDescription = stringResource(R.string.cd_open_drawer),
                                        tint = MaterialTheme.colorScheme.onBackground,
                                    )
                                }
                            }
                        },
                        title = {
                            val titleText = activeConversation?.title
                                ?: stringResource(R.string.app_name)
                            Text(
                                text = titleText,
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontFamily = bilingualFontFamily(titleText),
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onBackground,
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        actions = {
                            // Compact Language Pill Selector (full 48.dp touch target)
                            Box {
                                Surface(
                                    onClick = { languageMenuExpanded = true },
                                    shape = RoundedCornerShape(12.dp),
                                    color = androidx.compose.ui.graphics.Color.Transparent,
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("language_chip"),
                                ) {
                                    Box(
                                        modifier = Modifier.padding(horizontal = 4.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = MaterialTheme.colorScheme.surfaceContainer,
                                            border = BorderStroke(1.dp, LocalPraqniColors.current.hairline),
                                        ) {
                                            val label = when (selectedLanguage) {
                                                ReplyLanguage.AUTO -> "Auto"
                                                ReplyLanguage.ENGLISH -> "EN"
                                                ReplyLanguage.HINDI -> "हिंदी"
                                            }
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelMedium.copy(
                                                    fontFamily = bilingualFontFamily(label),
                                                    color = MaterialTheme.colorScheme.primary,
                                                    fontWeight = FontWeight.SemiBold,
                                                ),
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            )
                                        }
                                    }
                                }
                                DropdownMenu(
                                    expanded = languageMenuExpanded,
                                    onDismissRequest = { languageMenuExpanded = false },
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Auto (English & हिंदी)") },
                                        onClick = {
                                            viewModel.selectLanguage(ReplyLanguage.AUTO)
                                            languageMenuExpanded = false
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.lang_en)) },
                                        onClick = {
                                            viewModel.selectLanguage(ReplyLanguage.ENGLISH)
                                            languageMenuExpanded = false
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.lang_hi)) },
                                        onClick = {
                                            viewModel.selectLanguage(ReplyLanguage.HINDI)
                                            languageMenuExpanded = false
                                        },
                                    )
                                }
                            }

                            IconButton(
                                onClick = {
                                    ttsManager.stop()
                                    viewModel.startNewChat()
                                },
                                modifier = Modifier.testTag("new_chat_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AddComment,
                                    contentDescription = stringResource(R.string.cd_new_chat),
                                    tint = MaterialTheme.colorScheme.onBackground,
                                )
                            }
                        },
                    )
                },
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val messages = (messagesState as? UiState.Success)?.data.orEmpty()
                    val showWelcome = activeConversationId == null &&
                        messages.isEmpty() &&
                        generationState.optimisticUserPrompt == null &&
                        !generationState.isGenerating

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .widthIn(max = 820.dp)
                            .fillMaxWidth(),
                    ) {
                        when {
                            showWelcome -> {
                                WelcomeEmptyChat(
                                    firstName = firstName,
                                    onStarterClick = { starter ->
                                        handleSend(starter, InputSource.TEXT)
                                    },
                                )
                            }

                            messagesState is UiState.Loading && generationState.optimisticUserPrompt == null -> {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(strokeWidth = 2.5.dp)
                                }
                            }

                            messagesState is UiState.Error -> {
                                val err = (messagesState as UiState.Error).message
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(24.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    ErrorNoticeCard(message = err, onRetry = null)
                                }
                            }

                            else -> {
                                val listState = rememberLazyListState()
                                val itemCount = messages.size +
                                    (if (generationState.optimisticUserPrompt != null) 1 else 0) +
                                    (if (generationState.isWaitingForFirstToken) 1 else 0) +
                                    (if (generationState.streamingText.isNotEmpty()) 1 else 0) +
                                    (if (generationState.errorMessage != null) 1 else 0)

                                LaunchedEffect(itemCount, generationState.streamingText.length) {
                                    if (itemCount > 0) {
                                        listState.animateScrollToItem(itemCount - 1)
                                    }
                                }

                                LazyColumn(
                                    state = listState,
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                                    verticalArrangement = Arrangement.spacedBy(18.dp),
                                ) {
                                    items(messages, key = { it.id }) { msg ->
                                        if (msg.resolvedRole == ChatRole.USER) {
                                            UserMessageBubble(
                                                text = msg.text,
                                                inputSource = msg.resolvedInputSource,
                                            )
                                        } else {
                                            AssistantMessageItem(
                                                messageId = msg.id,
                                                text = msg.text,
                                                isStreaming = false,
                                                isSpeaking = speakingMessageId == msg.id,
                                                onToggleSpeak = {
                                                    ttsManager.toggleSpeak(msg.id, msg.text)
                                                },
                                                onCopied = {
                                                    scope.launch {
                                                        snackbarHostState.showSnackbar(
                                                            context.getString(R.string.copied_toast)
                                                        )
                                                    }
                                                },
                                            )
                                        }
                                    }

                                    generationState.optimisticUserPrompt?.let { pendingPrompt ->
                                        item(key = "optimistic_user") {
                                            UserMessageBubble(
                                                text = pendingPrompt,
                                                inputSource = generationState.optimisticInputSource,
                                            )
                                        }
                                    }

                                    if (generationState.isWaitingForFirstToken && generationState.streamingText.isEmpty()) {
                                        item(key = "thinking") {
                                            ThinkingIndicator()
                                        }
                                    }

                                    if (generationState.streamingText.isNotEmpty()) {
                                        item(key = "streaming_assistant") {
                                            AssistantMessageItem(
                                                messageId = "streaming",
                                                text = generationState.streamingText,
                                                isStreaming = true,
                                                isSpeaking = false,
                                                onToggleSpeak = {},
                                                onCopied = {},
                                            )
                                        }
                                    }

                                    generationState.errorMessage?.let { errorMsg ->
                                        item(key = "error_card") {
                                            ErrorNoticeCard(
                                                message = errorMsg,
                                                onRetry = if (generationState.failedPrompt != null) {
                                                    { viewModel.retryLastFailed() }
                                                } else {
                                                    null
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    ChatComposer(
                        value = inputText,
                        onValueChange = {
                            inputText = it
                            if (lastInputSource == InputSource.VOICE && it.isBlank()) {
                                lastInputSource = InputSource.TEXT
                            }
                        },
                        isGenerating = generationState.isGenerating,
                        voiceState = voiceState,
                        onSendClick = { handleSend(inputText, lastInputSource) },
                        onStopGeneration = viewModel::stopGeneration,
                        onMicClick = { triggerVoiceInput() },
                        onStopListening = voiceManager::stopListening,
                        modifier = Modifier
                            .widthIn(max = 820.dp)
                            .navigationBarsPadding(),
                    )
                }
            }
        }

        if (isExpanded) {
            Row(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .width(310.dp)
                        .fillMaxHeight(),
                ) {
                    drawerBody(null)
                }
                VerticalDivider(color = LocalPraqniColors.current.hairline)
                Box(modifier = Modifier.weight(1f)) {
                    mainContent()
                }
            }
        } else {
            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    ModalDrawerSheet(
                        modifier = Modifier.width(308.dp),
                        drawerContainerColor = MaterialTheme.colorScheme.surface,
                        windowInsets = WindowInsets(0, 0, 0, 0),
                    ) {
                        drawerBody { scope.launch { drawerState.close() } }
                    }
                },
                content = mainContent,
            )
        }
    }

    pendingDeleteConversation?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteConversation = null },
            title = { Text(stringResource(R.string.delete_chat_title)) },
            text = { Text(stringResource(R.string.delete_chat_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteConversation(target.id)
                        pendingDeleteConversation = null
                    },
                ) {
                    Text(
                        text = stringResource(R.string.delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteConversation = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun ErrorNoticeCard(
    message: String,
    onRetry: (() -> Unit)?,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onErrorContainer,
                ),
                modifier = Modifier.weight(1f),
            )
            if (onRetry != null) {
                TextButton(
                    onClick = onRetry,
                    modifier = Modifier.testTag("retry_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.retry_label),
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        }
    }
}
