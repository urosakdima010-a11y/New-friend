package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.agent.AutonomyLevel
import com.example.data.settings.AiProviderType
import com.example.data.settings.AppLanguage
import com.example.data.settings.ThemeMode
import com.example.ui.MainViewModel
import com.example.ui.components.ConfirmActionDialog
import com.example.ui.components.StatusPill
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val customTestStatus by viewModel.customTestStatus.collectAsStateWithLifecycle()
    val keyedTestStatus by viewModel.keyedTestStatus.collectAsStateWithLifecycle()
    val ttsReady = viewModel.ttsState.collectAsStateWithLifecycle().value.isReady
    val isTestingCustom by viewModel.isTestingCustomProvider.collectAsStateWithLifecycle()
    val resourceSnapshot by viewModel.resourceSnapshot.collectAsStateWithLifecycle()

    // Local draft state for custom provider & search backend editors
    var customEndpoint by remember(settings.customEndpointUrl) { mutableStateOf(settings.customEndpointUrl) }
    var customModel by remember(settings.customModelName) { mutableStateOf(settings.customModelName) }
    var customKeyInput by remember { mutableStateOf("") }
    var showCustomKey by remember { mutableStateOf(false) }

    var searchUrl by remember(settings.searchBackendUrl) { mutableStateOf(settings.searchBackendUrl) }
    var searchTokenInput by remember { mutableStateOf("") }
    var showSearchToken by remember { mutableStateOf(false) }

    var confirmClearChats by remember { mutableStateOf(false) }
    var confirmClearMemory by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        uri?.let { viewModel.exportAllDataToUri(it) }
    }

    val micLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.showMessage(if (granted) "Доступ к микрофону предоставлен" else "Доступ к микрофону отклонён")
    }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.showMessage(if (granted) "Уведомления включены" else "Уведомления отклонены")
    }

    val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED
    val hasNotif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    } else true
    val hasExactAlarm = viewModel.canScheduleExactAlarms()

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Text("Настройки", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Язык, голос, AI-провайдер, поиск, приватность и разрешения",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // 1. Language & Theme
            item {
                SettingsSectionCard(icon = Icons.Filled.Palette, title = "Интерфейс и язык") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Filled.Language,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.secondary
                        )
                        Text("Язык ответов", style = MaterialTheme.typography.titleSmall)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppLanguage.entries.forEach { lang ->
                            FilterChip(
                                selected = settings.language == lang,
                                onClick = { viewModel.setLanguage(lang) },
                                label = { Text(lang.labelRu) }
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("Тема оформления", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.themeMode == mode,
                                onClick = { viewModel.setThemeMode(mode) },
                                label = { Text(mode.labelRu) },
                                modifier = Modifier.testTag("theme_chip_${mode.key}")
                            )
                        }
                    }
                }
            }

            // 2. Voice & TTS
            item {
                SettingsSectionCard(icon = Icons.Filled.RecordVoiceOver, title = "Голос и синтез речи") {
                    SettingsSwitchRow(
                        title = "Автоматически озвучивать ответы",
                        subtitle = "Читать новые ответы ассистента через Android TTS",
                        checked = settings.autoSpeakReplies,
                        onCheckedChange = { viewModel.updateVoice(autoSpeak = it) }
                    )
                    SettingsSwitchRow(
                        title = "Непрерывный голосовой диалог",
                        subtitle = "Микрофон в чате ведёт разговор: вы говорите, My AI отвечает вслух и снова слушает. Скажите «стоп», чтобы закончить",
                        checked = settings.continuousVoiceDialog,
                        onCheckedChange = { viewModel.updateVoice(continuousDialog = it) }
                    )
                    val voices = remember(settings.ttsLocaleTag, ttsReady) { viewModel.availableTtsVoices() }
                    if (voices.isNotEmpty()) {
                        Text("Голос", style = MaterialTheme.typography.labelMedium)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            FilterChip(
                                selected = settings.ttsVoiceName.isBlank(),
                                onClick = { viewModel.updateVoice(voiceName = "") },
                                label = { Text("По умолчанию") }
                            )
                            voices.forEachIndexed { i, name ->
                                FilterChip(
                                    selected = settings.ttsVoiceName == name,
                                    onClick = { viewModel.updateVoice(voiceName = name) },
                                    label = { Text("Голос ${i + 1}") },
                                    modifier = Modifier.testTag("tts_voice_$i")
                                )
                            }
                        }
                    }
                    Text(
                        "Скорость речи: ${String.format(Locale.US, "%.2f", settings.ttsRate)}×",
                        style = MaterialTheme.typography.labelMedium
                    )
                    Slider(
                        value = settings.ttsRate,
                        onValueChange = { viewModel.updateVoice(rate = it) },
                        valueRange = 0.6f..1.6f
                    )
                    Text(
                        "Тон голоса: ${String.format(Locale.US, "%.2f", settings.ttsPitch)}",
                        style = MaterialTheme.typography.labelMedium
                    )
                    Slider(
                        value = settings.ttsPitch,
                        onValueChange = { viewModel.updateVoice(pitch = it) },
                        valueRange = 0.7f..1.3f
                    )
                    Text("Язык озвучки и распознавания", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("ru-RU" to "Русский", "en-US" to "English").forEach { (tag, label) ->
                            FilterChip(
                                selected = settings.ttsLocaleTag == tag,
                                onClick = {
                                    viewModel.updateVoice(ttsLocale = tag, speechLocale = tag)
                                },
                                label = { Text(label) }
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = { viewModel.testVoicePlayback() },
                        modifier = Modifier.fillMaxWidth().testTag("test_voice_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Проверить озвучку")
                    }
                }
            }

            // 3. AI Provider & Offline Architecture
            item {
                SettingsSectionCard(icon = Icons.Filled.Cloud, title = "Провайдер AI и модели") {
                    AiProviderType.entries.forEach { provider ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.setProviderType(provider) }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = settings.providerType == provider,
                                onClick = { viewModel.setProviderType(provider) }
                            )
                            Spacer(Modifier.width(6.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(provider.titleRu, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    provider.subtitleRu,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    val firebaseReady = androidx.compose.runtime.remember { com.example.ai.FirebaseStatus.isConfigured(context) }
                    if (!firebaseReady) {
                        Text(
                            "В этой сборке Gemini через Firebase не работает. Выберите «Gemini API (ключ Google)» " +
                                "и вставьте бесплатный ключ с aistudio.google.com/apikey.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("firebase_not_configured")
                        )
                    }

                    AnimatedVisibility(visible = settings.providerType == AiProviderType.FIREBASE_GEMINI) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            HorizontalDivider()
                            Text("Основная модель Gemini", style = MaterialTheme.typography.labelMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = settings.geminiPrimaryModel == "gemini-4-hydrogen",
                                    onClick = { viewModel.setGeminiModel("gemini-4-hydrogen") },
                                    label = { Text("gemini-4-hydrogen") }
                                )
                                FilterChip(
                                    selected = settings.geminiPrimaryModel == "gemini-3.5-flash-lite",
                                    onClick = { viewModel.setGeminiModel("gemini-3.5-flash-lite") },
                                    label = { Text("flash-lite") }
                                )
                            }
                            Text(
                                if (firebaseReady) "Ключ API не требуется — запросы защищены Firebase App Check. При перегрузке или таймауте выполняется резервный переход на gemini-3.5-flash-lite."
                                else "Firebase в этой сборке не настроен, поэтому этот вариант не ответит. Выберите «Gemini API (ключ Google)».",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    AnimatedVisibility(visible = settings.providerType == AiProviderType.CUSTOM_OPENAI_COMPATIBLE) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            HorizontalDivider()
                            OutlinedTextField(
                                value = customEndpoint,
                                onValueChange = { customEndpoint = it },
                                label = { Text("HTTPS Endpoint URL") },
                                placeholder = { Text("https://api.example.com/v1") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = customModel,
                                onValueChange = { customModel = it },
                                label = { Text("Название модели") },
                                placeholder = { Text("например, gpt-4o-mini") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = customKeyInput,
                                onValueChange = { customKeyInput = it },
                                label = {
                                    Text(
                                        if (settings.hasCustomApiKey) "Новый API-ключ (текущий: ${settings.customApiKeyMasked})"
                                        else "API-ключ (шифруется в Android Keystore)"
                                    )
                                },
                                singleLine = true,
                                visualTransformation = if (showCustomKey) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    IconButton(onClick = { showCustomKey = !showCustomKey }) {
                                        Icon(
                                            if (showCustomKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                            contentDescription = "Показать/скрыть ключ"
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        viewModel.saveCustomProvider(
                                            customEndpoint,
                                            customModel,
                                            customKeyInput.takeIf { it.isNotBlank() }
                                        )
                                        customKeyInput = ""
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Filled.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Сохранить")
                                }
                                OutlinedButton(
                                    onClick = {
                                        viewModel.testCustomProviderConnection(customEndpoint, customModel, customKeyInput)
                                    },
                                    enabled = !isTestingCustom
                                ) {
                                    if (isTestingCustom) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    } else {
                                        Text("Тест")
                                    }
                                }
                            }
                            if (settings.hasCustomApiKey) {
                                TextButton(onClick = { viewModel.saveCustomProvider(customEndpoint, customModel, "") }) {
                                    Text("Удалить сохранённый ключ", color = MaterialTheme.colorScheme.error)
                                }
                            }
                            customTestStatus?.let { status ->
                                Text(
                                    status,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (status.startsWith("Подключено")) MaterialTheme.colorScheme.secondary
                                    else MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }

                    AnimatedVisibility(visible = settings.providerType == AiProviderType.GEMINI_API) {
                        KeyedProviderEditor(
                            tagPrefix = "gemini_api",
                            savedModel = settings.geminiPrimaryModel,
                            modelHint = "gemini-4-hydrogen",
                            hasKey = settings.hasGeminiApiKey,
                            maskedKey = settings.geminiApiKeyMasked,
                            keyHelp = "Ключ создаётся в Google AI Studio (раздел Get API key). Firebase не нужен.",
                            testStatus = keyedTestStatus?.takeIf { it.first == AiProviderType.GEMINI_API }?.second,
                            onSave = { model, key -> viewModel.saveGeminiApi(model, key) },
                            onTest = { model, key -> viewModel.testKeyedProvider(AiProviderType.GEMINI_API, model, key) }
                        )
                    }

                    AnimatedVisibility(visible = settings.providerType == AiProviderType.ANTHROPIC_CLAUDE) {
                        KeyedProviderEditor(
                            tagPrefix = "anthropic",
                            savedModel = settings.anthropicModel,
                            modelHint = "claude-opus-5-6",
                            hasKey = settings.hasAnthropicApiKey,
                            maskedKey = settings.anthropicApiKeyMasked,
                            keyHelp = "Ключ создаётся в Claude Console (platform.claude.com → API keys). " +
                                "По умолчанию claude-opus-5-6; дешевле — claude-sonnet-5-6 или claude-haiku-5-5.",
                            testStatus = keyedTestStatus?.takeIf { it.first == AiProviderType.ANTHROPIC_CLAUDE }?.second,
                            onSave = { model, key -> viewModel.saveAnthropic(model, key) },
                            onTest = { model, key -> viewModel.testKeyedProvider(AiProviderType.ANTHROPIC_CLAUDE, model, key) }
                        )
                    }

                    Text(
                        "Если выбранная модель недоступна, My AI сам переключится на другие провайдеры с ключами, а затем на офлайн-режим.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    HorizontalDivider()
                    SettingsSwitchRow(
                        title = "Принудительный офлайн-режим",
                        subtitle = "Не отправлять запросы в сеть; использовать встроенный локальный движок",
                        checked = settings.offlineModeForced,
                        onCheckedChange = viewModel::setOfflineForced
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                Icons.Filled.CloudOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                "Архитектура on-device LLM готова: интерфейс LocalOnDeviceEngine отделён от UI, поэтому сюда можно подключить MediaPipe LLM, llama.cpp (GGUF) или Gemini Nano без переделки экранов.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // 3b. Central Brain Resources & Self-Control
            item {
                SettingsSectionCard(icon = Icons.Filled.AutoAwesome, title = "Ресурсы и самоконтроль") {
                    SettingsSwitchRow(
                        title = "Экономный режим API",
                        subtitle = "Предпочитает flash-lite и локальные инструменты вместо дорогой модели",
                        checked = settings.economyMode,
                        onCheckedChange = viewModel::setEconomyMode
                    )
                    SettingsSwitchRow(
                        title = "Самопроверка результата",
                        subtitle = "Проверяет полноту, противоречия и повторяет неудачные этапы перед ответом",
                        checked = settings.enableSelfVerification,
                        onCheckedChange = viewModel::setSelfVerificationEnabled
                    )
                    HorizontalDivider()
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "Дневной лимит расходов: $${String.format(Locale.US, "%.2f", settings.dailyBudgetUsd)}",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Slider(
                            value = settings.dailyBudgetUsd,
                            onValueChange = { viewModel.setDailyBudgetUsd((it * 20).toInt() / 20f) },
                            valueRange = 0.05f..5.0f,
                            modifier = Modifier.testTag("settings_budget_slider")
                        )
                        Text(
                            "Сегодня: ~$${String.format(Locale.US, "%.4f", resourceSnapshot.todayCostUsd)} · токены ~${resourceSnapshot.totalTokensToday} · вызовов: ${resourceSnapshot.callsToday} · резерв: ${resourceSnapshot.fallbackCallsToday}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    HorizontalDivider()
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Максимум повторных попыток", style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(1, 2, 3, 4).forEach { count ->
                                FilterChip(
                                    selected = settings.maxTaskRetries == count,
                                    onClick = { viewModel.setMaxTaskRetries(count) },
                                    label = { Text("$count") }
                                )
                            }
                        }
                    }
                }
            }

            item {
                SettingsSectionCard(icon = Icons.Filled.Code, title = "GitHub") {
                    GitHubTokenSettings(viewModel, settings.hasGitHubToken, settings.gitHubTokenMasked)
                }
            }

            // 4. Secure Web Search Backend
            item {
                SettingsSectionCard(icon = Icons.Filled.TravelExplore, title = "Веб-поиск (защищённый бэкенд)") {
                    SettingsSwitchRow(
                        title = "Включить веб-поиск",
                        subtitle = "Передаёт запрос через ваш HTTPS-прокси без ключей поиска внутри APK",
                        checked = settings.searchEnabled,
                        onCheckedChange = viewModel::setSearchEnabled
                    )
                    OutlinedTextField(
                        value = searchUrl,
                        onValueChange = { searchUrl = it },
                        label = { Text("HTTPS URL поискового бэкенда") },
                        placeholder = { Text("https://search-proxy.example.com/search") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = searchTokenInput,
                        onValueChange = { searchTokenInput = it },
                        label = {
                            Text(
                                if (settings.hasSearchApiKey) "Новый токен (текущий: ${settings.searchApiKeyMasked})"
                                else "Bearer-токен (необязательно)"
                            )
                        },
                        singleLine = true,
                        visualTransformation = if (showSearchToken) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showSearchToken = !showSearchToken }) {
                                Icon(
                                    if (showSearchToken) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = "Показать/скрыть токен"
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            viewModel.saveSearchSettings(
                                settings.searchEnabled,
                                searchUrl,
                                searchTokenInput.takeIf { it.isNotBlank() }
                            )
                            searchTokenInput = ""
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Сохранить настройки поиска")
                    }
                    Text(
                        "Контракт прокси: POST JSON { \"query\", \"lang\", \"maxResults\" } → { \"results\": [{ \"title\", \"url\", \"snippet\" }] }.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 5. Privacy & Data
            item {
                SettingsSectionCard(icon = Icons.Filled.PrivacyTip, title = "Приватность и данные") {
                    SettingsSwitchRow(
                        title = "Использовать память в ответах",
                        subtitle = "Передавать только одобренные и включённые вами факты",
                        checked = settings.useMemoryInPrompts,
                        onCheckedChange = { viewModel.updatePrivacy(useMemory = it) }
                    )
                    SettingsSwitchRow(
                        title = "Подтверждать чувствительные действия",
                        subtitle = "Всегда спрашивать перед запуском приложений, настроек и напоминаний",
                        checked = settings.confirmSensitiveActions,
                        onCheckedChange = { viewModel.updatePrivacy(confirmActions = it) }
                    )
                    HorizontalDivider()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Уровень автономности агента по умолчанию", style = MaterialTheme.typography.titleSmall)
                    }
                    AutonomyLevel.entries.forEach { level ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.setDefaultAutonomyLevel(level) }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = settings.defaultAutonomyLevel == level,
                                onClick = { viewModel.setDefaultAutonomyLevel(level) }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(level.titleRu, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    level.subtitleRu,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = { exportLauncher.launch("my_ai_backup.json") },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Экспортировать историю и память (JSON)")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { confirmClearChats = true },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.DeleteForever, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.width(4.dp))
                            Text("Очистить чаты", color = MaterialTheme.colorScheme.error)
                        }
                        OutlinedButton(
                            onClick = { confirmClearMemory = true },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Очистить память", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            // 6. Permissions
            item {
                SettingsSectionCard(icon = Icons.Filled.Security, title = "Разрешения системы") {
                    PermissionRow(
                        icon = Icons.Filled.Mic,
                        title = "Микрофон (RECORD_AUDIO)",
                        subtitle = "Голосовой ввод по нажатию кнопки",
                        granted = hasMic,
                        onAction = {
                            if (hasMic) viewModel.launchSettingIntent("apps", "Разрешения My AI")
                            else micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    )
                    HorizontalDivider()
                    PermissionRow(
                        icon = Icons.Filled.NotificationsActive,
                        title = "Уведомления (POST_NOTIFICATIONS)",
                        subtitle = "Локальные напоминания в шторке",
                        granted = hasNotif,
                        onAction = {
                            if (!hasNotif && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                viewModel.launchSettingIntent("notifications", "Уведомления My AI")
                            }
                        }
                    )
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        HorizontalDivider()
                        PermissionRow(
                            icon = Icons.Filled.Security,
                            title = "Точные будильники",
                            subtitle = "Опционально для точного срабатывания напоминаний",
                            granted = hasExactAlarm,
                            onAction = {
                                viewModel.launchSettingIntent("exact_alarm", "Точные будильники")
                            }
                        )
                    }
                }
            }

            // 7. About & Transparent Disclosures
            item {
                SettingsSectionCard(icon = Icons.Filled.Info, title = "О приложении") {
                    Text(
                        "My AI · v${BuildConfig.VERSION_NAME} (${BuildConfig.APPLICATION_ID})",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        "• Встроенные диалоги, память и напоминания работают полностью локально (Room + DataStore).\n" +
                            "• Облачный Gemini подключён через Firebase AI Logic и App Check — без зашитых ключей.\n" +
                            "• Внешний веб-поиск и свой провайдер требуют ваших HTTPS-адресов / ключей (хранятся зашифрованно через Android Keystore).\n" +
                            "• Микрофон, синтез речи (TTS) и срабатывание будильников рекомендуется проверять на физическом устройстве Android.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item { Spacer(Modifier.height(18.dp)) }
        }
    }

    if (confirmClearChats) {
        ConfirmActionDialog(
            icon = Icons.Filled.DeleteForever,
            title = "Удалить все диалоги?",
            body = "Вся локальная история чатов на этом устройстве будет удалена без возможности восстановления.",
            confirmLabel = "Удалить",
            isDestructive = true,
            onConfirm = {
                confirmClearChats = false
                viewModel.clearAllChats()
            },
            onDismiss = { confirmClearChats = false }
        )
    }

    if (confirmClearMemory) {
        ConfirmActionDialog(
            icon = Icons.Filled.DeleteForever,
            title = "Очистить долгосрочную память?",
            body = "Все сохранённые и предложенные факты памяти будут безвозвратно удалены.",
            confirmLabel = "Очистить",
            isDestructive = true,
            onConfirm = {
                confirmClearMemory = false
                viewModel.clearAllMemory()
            },
            onDismiss = { confirmClearMemory = false }
        )
    }
}

@Composable
private fun SettingsSectionCard(
    icon: ImageVector,
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(title, style = MaterialTheme.typography.titleMedium)
            }
            content()
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun PermissionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    granted: Boolean,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (granted) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
            StatusPill(
                text = if (granted) "Разрешено" else "Не выдано",
                dotColor = if (granted) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
            )
        }
        TextButton(onClick = onAction) {
            Text(if (granted) "Изменить" else "Выдать")
        }
    }
}
