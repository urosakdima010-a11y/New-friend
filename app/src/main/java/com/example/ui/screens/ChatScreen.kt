package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material.icons.outlined.Calculate
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.data.local.ConversationEntity
import com.example.data.local.MessageEntity
import com.example.data.model.ActionKind
import com.example.data.model.ChatAttachment
import com.example.data.model.PendingAction
import com.example.data.model.WebSearchSource
import com.example.ui.MainViewModel
import com.example.ui.components.FormattedChatText
import com.example.ui.components.PermissionRationaleDialog
import com.example.ui.components.StatusPill
import com.example.ui.theme.MyAiGradients
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    viewModel: MainViewModel,
    onOpenSettings: () -> Unit,
    onOpenAgent: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val conversations by viewModel.conversations.collectAsStateWithLifecycle()
    val activeConvId by viewModel.activeConversationId.collectAsStateWithLifecycle()
    val composerText by viewModel.composerText.collectAsStateWithLifecycle()
    val stagedAttachments by viewModel.stagedAttachments.collectAsStateWithLifecycle()
    val isGenerating by viewModel.isGenerating.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val ttsState by viewModel.ttsState.collectAsStateWithLifecycle()
    val speechState by viewModel.speechState.collectAsStateWithLifecycle()
    val voiceDialogActive by viewModel.voiceDialogActive.collectAsStateWithLifecycle()
    // Непрерывный диалог включается в Настройках → Голос
    val startVoice: () -> Unit = {
        if (settings.continuousVoiceDialog) viewModel.startVoiceDialog() else viewModel.startSpeechInput()
    }

    var showHistorySheet by remember { mutableStateOf(false) }
    var showAttachSheet by remember { mutableStateOf(false) }
    var showMicRationale by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        uri?.let { viewModel.attachFromUri(it, forceImage = true) }
    }

    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let { viewModel.attachFromUri(it, forceImage = false) }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startVoice()
        } else {
            viewModel.showMessage("Для голосового ввода нужно разрешение на микрофон.")
        }
    }

    LaunchedEffect(messages.size, messages.lastOrNull()?.content?.length) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    LaunchedEffect(speechState.errorMessage) {
        val err = speechState.errorMessage
        if (!err.isNullOrBlank()) {
            viewModel.showMessage(err)
            viewModel.clearSpeechError()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Top Header Bar
        Surface(
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
            tonalElevation = 2.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { showHistorySheet = true },
                    modifier = Modifier.testTag("chat_history_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.History,
                        contentDescription = stringResource(R.string.cd_open_history),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }

                Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
                    Text(
                        text = "My AI",
                        style = MaterialTheme.typography.titleLarge.copy(
                            brush = MyAiGradients.accentHorizontal
                        ),
                        maxLines = 1
                    )
                    val dotColor = when {
                        settings.offlineModeForced || !isOnline -> MaterialTheme.colorScheme.tertiary
                        settings.searchEnabled -> MaterialTheme.colorScheme.secondary
                        else -> MaterialTheme.colorScheme.primary
                    }
                    StatusPill(
                        text = viewModel.activeProviderBadge(settings, isOnline),
                        dotColor = dotColor
                    )
                }

                AnimatedVisibility(visible = ttsState.isSpeaking) {
                    IconButton(
                        onClick = { viewModel.stopSpeaking() },
                        modifier = Modifier.testTag("stop_tts_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Stop,
                            contentDescription = stringResource(R.string.cd_stop_tts),
                            tint = MaterialTheme.colorScheme.secondary
                        )
                    }
                }

                IconButton(
                    onClick = { viewModel.startNewConversation() },
                    modifier = Modifier.testTag("new_chat_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.AddComment,
                        contentDescription = stringResource(R.string.cd_new_chat),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        // Main Chat Content
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.TopCenter
        ) {
            if (messages.isEmpty()) {
                ChatEmptyWelcome(
                    isOffline = settings.offlineModeForced || !isOnline,
                    onPickPrompt = { prompt -> viewModel.sendMessage(prompt) },
                    modifier = Modifier.widthIn(max = 720.dp)
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 840.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(messages, key = { it.id }) { msg ->
                        ChatMessageBubble(
                            message = msg,
                            attachments = viewModel.decodeAttachments(msg),
                            sources = viewModel.decodeSources(msg),
                            pendingAction = viewModel.decodeAction(msg),
                            isSpeakingThis = ttsState.isSpeaking && ttsState.activeMessageId == msg.id,
                            onSpeak = { viewModel.toggleSpeakMessage(msg.id, msg.content) },
                            onCopy = { viewModel.copyToClipboard(msg.content) },
                            onProposeMemory = { viewModel.proposeMemoryFromMessage(msg) },
                            onRetry = { viewModel.retryFromErrorMessage(msg) },
                            onTryOffline = {
                                val prevIdx = messages.indexOfFirst { it.id == msg.id }
                                val userMsg = if (prevIdx > 0) messages.take(prevIdx).lastOrNull { it.role == "user" } else null
                                if (userMsg != null) {
                                    viewModel.sendMessage(overridePrompt = userMsg.content, forceOfflineOnce = true)
                                }
                            },
                            onConfirmAction = { action -> viewModel.confirmPendingAction(msg, action) },
                            onCancelAction = { action -> viewModel.cancelPendingAction(msg, action) },
                            onOpenSource = { url -> viewModel.openExternalUrl(url) }
                        )
                    }
                }
            }
        }

        // Voice Listening Indicator Bar
        AnimatedVisibility(visible = speechState.isListening) {
            VoiceListeningBar(
                partialText = speechState.partialText,
                rmsLevel = speechState.rmsLevel,
                onStop = { viewModel.stopSpeechInput() }
            )
        }

        // Bottom Composer Area
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                // Mode Quick Toggles
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = settings.searchEnabled,
                        onClick = {
                            if (!settings.searchEnabled && settings.searchBackendUrl.isBlank()) {
                                viewModel.showMessage("Укажите HTTPS-адрес бэкенда поиска в Настройках.")
                                onOpenSettings()
                            } else {
                                viewModel.setSearchEnabled(!settings.searchEnabled)
                            }
                        },
                        label = { Text("Веб-поиск") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.TravelExplore,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            selectedLeadingIconColor = MaterialTheme.colorScheme.secondary
                        ),
                        modifier = Modifier.testTag("chip_web_search")
                    )

                    FilterChip(
                        selected = settings.offlineModeForced,
                        onClick = { viewModel.setOfflineForced(!settings.offlineModeForced) },
                        label = { Text("Офлайн-режим") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.CloudOff,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            selectedLeadingIconColor = MaterialTheme.colorScheme.tertiary
                        ),
                        modifier = Modifier.testTag("chip_offline_mode")
                    )

                    FilterChip(
                        selected = false,
                        onClick = {
                            if (composerText.isNotBlank()) {
                                viewModel.launchAgentTask(composerText)
                                viewModel.updateComposerText("")
                                onOpenAgent()
                            } else {
                                onOpenAgent()
                            }
                        },
                        label = { Text("Агенту") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.Psychology,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        modifier = Modifier.testTag("chip_send_to_agent")
                    )

                    if (settings.autoSpeakReplies) {
                        StatusPill(
                            text = "Авто-голос",
                            dotColor = MaterialTheme.colorScheme.secondary
                        )
                    }
                }

                // Staged Attachment Previews
                AnimatedVisibility(visible = stagedAttachments.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        stagedAttachments.forEach { att ->
                            StagedAttachmentChip(
                                attachment = att,
                                onRemove = { viewModel.removeStagedAttachment(att.uriString) }
                            )
                        }
                    }
                }
                val attachmentSuggestions = if (com.example.plugins.Plugins.isEnabled(settings, com.example.plugins.Plugins.DOCUMENTS)) {
                    com.example.ai.AttachmentPrompts.suggestionsFor(stagedAttachments)
                } else emptyList()
                if (attachmentSuggestions.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        attachmentSuggestions.forEach { suggestion ->
                            AssistChip(
                                onClick = { viewModel.sendAttachmentPrompt(suggestion.prompt) },
                                label = { Text(suggestion.label) },
                                enabled = !isGenerating,
                                modifier = Modifier.testTag("attachment_prompt_${suggestion.label}")
                            )
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))

                // Input Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IconButton(
                        onClick = { showAttachSheet = true },
                        modifier = Modifier.testTag("attach_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AttachFile,
                            contentDescription = stringResource(R.string.cd_attach_file),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    OutlinedTextField(
                        value = composerText,
                        onValueChange = viewModel::updateComposerText,
                        placeholder = {
                            Text(
                                text = if (settings.offlineModeForced) "Команда или вопрос офлайн…"
                                else "Спросите My AI…",
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("chat_input_field"),
                        shape = RoundedCornerShape(24.dp),
                        maxLines = 4,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.secondary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer
                        )
                    )

                    IconButton(
                        onClick = {
                            if (voiceDialogActive) {
                                viewModel.stopVoiceDialog()
                            } else if (speechState.isListening) {
                                viewModel.stopSpeechInput()
                            } else {
                                val hasPerm = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.RECORD_AUDIO
                                ) == PackageManager.PERMISSION_GRANTED
                                if (hasPerm) {
                                    startVoice()
                                } else {
                                    showMicRationale = true
                                }
                            }
                        },
                        modifier = Modifier.testTag("voice_input_button")
                    ) {
                        Icon(
                            imageVector = if (speechState.isListening || voiceDialogActive) Icons.Filled.Stop else Icons.Filled.Mic,
                            contentDescription = if (speechState.isListening) {
                                stringResource(R.string.cd_stop_listening)
                            } else stringResource(R.string.cd_voice_input),
                            tint = if (speechState.isListening || voiceDialogActive) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.secondary
                        )
                    }

                    val canSend = composerText.isNotBlank() || stagedAttachments.isNotEmpty()
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(
                                if (isGenerating) {
                                    MaterialTheme.colorScheme.errorContainer
                                } else if (canSend) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                }
                            )
                            .clickable(
                                enabled = isGenerating || canSend,
                                onClick = {
                                    if (isGenerating) viewModel.stopGeneration()
                                    else viewModel.sendMessage()
                                }
                            )
                            .testTag("send_message_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isGenerating) Icons.Filled.Stop else Icons.AutoMirrored.Filled.Send,
                            contentDescription = if (isGenerating) {
                                stringResource(R.string.cd_stop_generation)
                            } else stringResource(R.string.cd_send_message),
                            tint = if (isGenerating) MaterialTheme.colorScheme.error
                            else if (canSend) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }

    // Attachment Picker Modal Sheet
    if (showAttachSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAttachSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Добавить вложение", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Используются системные окна Android — приложение не запрашивает доступ ко всему хранилищу.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            showAttachSheet = false
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                        .testTag("pick_photo_option")
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Filled.Image,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Spacer(Modifier.width(14.dp))
                        Column {
                            Text("Выбрать изображение", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Android Photo Picker (для анализа с Gemini)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            showAttachSheet = false
                            documentPickerLauncher.launch(arrayOf("*/*"))
                        }
                        .testTag("pick_file_option")
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Filled.Description,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary
                        )
                        Spacer(Modifier.width(14.dp))
                        Column {
                            Text("Выбрать файл", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "TXT, MD, JSON, CSV, код и документы",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }

    // Conversation History Modal Sheet
    if (showHistorySheet) {
        ConversationHistorySheet(
            conversations = conversations,
            activeConversationId = activeConvId,
            onSelect = { id ->
                viewModel.selectConversation(id)
                showHistorySheet = false
            },
            onNewChat = {
                viewModel.startNewConversation()
                showHistorySheet = false
            },
            onDelete = { id -> viewModel.deleteConversation(id) },
            onDismiss = { showHistorySheet = false }
        )
    }

    // Mic Permission Rationale Dialog
    if (showMicRationale) {
        PermissionRationaleDialog(
            icon = Icons.Filled.Mic,
            title = "Доступ к микрофону",
            explanation = "My AI использует микрофон только когда вы нажимаете кнопку записи, чтобы распознать русскую речь через системный сервис Android. Фоновая прослушка не ведётся.",
            confirmText = "Разрешить",
            onConfirm = {
                showMicRationale = false
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            },
            onDismiss = { showMicRationale = false }
        )
    }
}

@Composable
private fun ChatEmptyWelcome(
    isOffline: Boolean,
    onPickPrompt: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val pulse by rememberInfiniteTransition(label = "orbPulse").animateFloat(
        initialValue = 0.96f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(tween(2800), RepeatMode.Reverse),
        label = "orbScale"
    )

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .size(164.dp)
                    .scale(pulse)
                    .clip(CircleShape)
                    .border(1.5.dp, MyAiGradients.accentHorizontal, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_ai_orb_1797850949688),
                    contentDescription = stringResource(R.string.cd_ai_orb),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Spacer(Modifier.height(18.dp))
            Text(
                text = "Чем помочь сегодня?",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (isOffline) {
                    "Работаю локально без интернета: вычисления, напоминания, память и системные действия."
                } else {
                    "Пишите или говорите голосом на русском языке. Все действия с устройством требуют вашего подтверждения."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(16.dp))
        }

        val starters = listOf(
            StarterPrompt(
                Icons.Outlined.WbSunny,
                "Составь план на день",
                "Составь спокойный и продуктивный план на день из 5 пунктов"
            ),
            StarterPrompt(
                Icons.Outlined.NotificationsActive,
                "Напомни через 15 минут",
                "Напомни через 15 минут сделать разминку и выпить воды"
            ),
            StarterPrompt(
                Icons.Outlined.Calculate,
                "Посчитай офлайн",
                "Посчитай (128 * 6) / 4 + 35"
            ),
            StarterPrompt(
                Icons.Outlined.Settings,
                "Открой настройки Wi-Fi",
                "Открой настройки Wi-Fi"
            )
        )

        items(starters) { starter ->
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onPickPrompt(starter.prompt) }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = starter.icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(starter.title, style = MaterialTheme.typography.titleSmall)
                        Text(
                            starter.prompt,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

private data class StarterPrompt(val icon: ImageVector, val title: String, val prompt: String)

@Composable
private fun ChatMessageBubble(
    message: MessageEntity,
    attachments: List<ChatAttachment>,
    sources: List<WebSearchSource>,
    pendingAction: PendingAction?,
    isSpeakingThis: Boolean,
    onSpeak: () -> Unit,
    onCopy: () -> Unit,
    onProposeMemory: () -> Unit,
    onRetry: () -> Unit,
    onTryOffline: () -> Unit,
    onConfirmAction: (PendingAction) -> Unit,
    onCancelAction: (PendingAction) -> Unit,
    onOpenSource: (String) -> Unit
) {
    val isUser = message.role == "user"
    val timeText = remember(message.createdAt) {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(message.createdAt))
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
    ) {
        if (!isUser) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 4.dp, bottom = 4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(
                            if (message.isError) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.secondary
                        )
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = message.providerLabel.ifBlank { "My AI" },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (message.isError) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = timeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                )
            }
        }

        val bubbleShape = if (isUser) {
            RoundedCornerShape(20.dp, 6.dp, 20.dp, 20.dp)
        } else {
            RoundedCornerShape(6.dp, 20.dp, 20.dp, 20.dp)
        }

        Surface(
            shape = bubbleShape,
            color = when {
                isUser -> Color.Transparent
                message.isError -> MaterialTheme.colorScheme.errorContainer
                else -> MaterialTheme.colorScheme.surfaceContainer
            },
            border = if (!isUser && !message.isError) {
                BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            } else null,
            modifier = Modifier
                .widthIn(max = 340.dp)
                .then(
                    if (isUser) Modifier.clip(bubbleShape).background(MyAiGradients.userBubble)
                    else Modifier
                )
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                if (attachments.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .padding(bottom = 8.dp)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        attachments.forEach { att ->
                            if (att.isImage) {
                                AsyncImage(
                                    model = Uri.parse(att.uriString),
                                    contentDescription = att.displayName,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(92.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                )
                            } else {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            Icons.Filled.Description,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                            tint = MaterialTheme.colorScheme.secondary
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            att.displayName,
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (!isUser && message.content.isBlank() && !message.isError) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "Думаю…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else if (message.isError) {
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(
                            Icons.Filled.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp).padding(top = 2.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            message.content,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                } else if (isUser) {
                    Text(
                        text = message.content,
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color.White
                    )
                } else {
                    FormattedChatText(text = message.content)
                }
            }
        }

        // Web Search Source Links
        if (sources.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .widthIn(max = 340.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                sources.forEach { src ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.clickable { onOpenSource(src.url) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.secondary
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = src.title,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 160.dp)
                            )
                        }
                    }
                }
            }
        }

        // Explicit User Confirmation Card for Sensitive Actions
        if (pendingAction != null) {
            Spacer(Modifier.height(8.dp))
            PendingActionCard(
                action = pendingAction,
                onConfirm = { onConfirmAction(pendingAction) },
                onCancel = { onCancelAction(pendingAction) }
            )
        }

        // Message Action Bar (Assistant)
        if (!isUser && message.content.isNotBlank()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (message.isError) {
                    TextButton(onClick = onRetry) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Повторить")
                    }
                    TextButton(onClick = onTryOffline) {
                        Icon(Icons.Filled.CloudOff, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Офлайн-ответ")
                    }
                } else {
                    IconButton(onClick = onSpeak) {
                        Icon(
                            imageVector = if (isSpeakingThis) Icons.Filled.Stop else Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = if (isSpeakingThis) {
                                stringResource(R.string.cd_stop_tts)
                            } else stringResource(R.string.cd_speak_message),
                            tint = if (isSpeakingThis) MaterialTheme.colorScheme.secondary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(onClick = onCopy) {
                        Icon(
                            imageVector = Icons.Filled.ContentCopy,
                            contentDescription = stringResource(R.string.cd_copy_message),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(onClick = onProposeMemory) {
                        Icon(
                            imageVector = Icons.Filled.BookmarkAdd,
                            contentDescription = stringResource(R.string.cd_save_memory),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        } else if (isUser) {
            Text(
                text = timeText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.padding(end = 6.dp, top = 2.dp)
            )
        }
    }
}

@Composable
private fun PendingActionCard(
    action: PendingAction,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    val icon = when (action.kind) {
        ActionKind.CREATE_REMINDER -> Icons.Filled.NotificationsActive
        ActionKind.OPEN_SETTING -> Icons.Filled.Settings
        ActionKind.OPEN_APP -> Icons.AutoMirrored.Filled.OpenInNew
        ActionKind.PROPOSE_MEMORY -> Icons.Filled.Psychology
        ActionKind.CREATE_NOTE -> Icons.Filled.Psychology
        ActionKind.CREATE_CALENDAR_EVENT -> Icons.Filled.NotificationsActive
    }
    val accent = when (action.kind) {
        ActionKind.CREATE_REMINDER -> MaterialTheme.colorScheme.primary
        ActionKind.OPEN_SETTING -> MaterialTheme.colorScheme.tertiary
        ActionKind.OPEN_APP -> MaterialTheme.colorScheme.secondary
        ActionKind.PROPOSE_MEMORY -> MaterialTheme.colorScheme.secondary
        ActionKind.CREATE_NOTE -> MaterialTheme.colorScheme.secondary
        ActionKind.CREATE_CALENDAR_EVENT -> MaterialTheme.colorScheme.primary
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
        modifier = Modifier.widthIn(max = 330.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = when (action.status) {
                        "confirmed" -> "Подтверждено: ${action.title}"
                        "cancelled" -> "Отменено: ${action.title}"
                        else -> "Подтверждение действия"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = accent
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(action.title, style = MaterialTheme.typography.titleSmall)
            if (action.detail.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    action.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (action.status == "pending") {
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onConfirm,
                        colors = ButtonDefaults.buttonColors(containerColor = accent),
                        modifier = Modifier.testTag("confirm_pending_action")
                    ) {
                        Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Подтвердить")
                    }
                    OutlinedButton(onClick = onCancel) {
                        Text("Отмена")
                    }
                }
            }
        }
    }
}

@Composable
private fun StagedAttachmentChip(
    attachment: ChatAttachment,
    onRemove: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Row(
            modifier = Modifier.padding(start = 6.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (attachment.isImage) {
                AsyncImage(
                    model = Uri.parse(attachment.uriString),
                    contentDescription = attachment.displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(8.dp))
                )
            } else {
                Icon(
                    Icons.Filled.Description,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.width(6.dp))
            Text(
                attachment.displayName,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 120.dp)
            )
            IconButton(onClick = onRemove) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = stringResource(R.string.cd_remove_attachment),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun VoiceListeningBar(
    partialText: String,
    rmsLevel: Float,
    onStop: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(0.45f, 1.0f, 0.7f, 0.9f, 0.5f).forEach { factor ->
                    val h = (10 + (rmsLevel * 20f * factor)).dp
                    Box(
                        modifier = Modifier
                            .width(4.dp)
                            .height(h)
                            .clip(RoundedCornerShape(999.dp))
                            .background(MaterialTheme.colorScheme.secondary)
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = partialText.ifBlank { "Слушаю (RU)…" },
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onStop) {
                Icon(
                    Icons.Filled.Stop,
                    contentDescription = stringResource(R.string.cd_stop_listening),
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConversationHistorySheet(
    conversations: List<ConversationEntity>,
    activeConversationId: Long?,
    onSelect: (Long) -> Unit,
    onNewChat: () -> Unit,
    onDelete: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val dateFmt = remember { SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "История диалогов",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f)
                )
                Button(onClick = onNewChat) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Новый")
                }
            }
            Spacer(Modifier.height(12.dp))
            if (conversations.isEmpty()) {
                Text(
                    "Сохранённых диалогов пока нет.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 20.dp)
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(conversations, key = { it.id }) { conv ->
                        val isActive = conv.id == activeConversationId
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isActive) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(conv.id) }
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        conv.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        dateFmt.format(Date(conv.updatedAt)),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { onDelete(conv.id) }) {
                                    Icon(
                                        Icons.Filled.DeleteOutline,
                                        contentDescription = stringResource(R.string.cd_delete),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
