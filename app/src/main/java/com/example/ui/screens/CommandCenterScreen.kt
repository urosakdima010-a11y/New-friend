package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.agent.AgentTaskStatus
import com.example.orchestrator.AgentRole
import com.example.system.DeviceSnapshot
import com.example.ui.MainViewModel
import com.example.ui.components.ConfirmActionDialog
import com.example.ui.components.PermissionRationaleDialog
import com.example.ui.components.StatusPill
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.LuminousTurquoise
import com.example.ui.theme.RoyalPurple
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Command Center — главный экран My AI 2.0. Показывает только реальные данные приложения
 * и ведёт в уже работающие разделы.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CommandCenterScreen(
    viewModel: MainViewModel,
    onOpenChat: () -> Unit,
    onOpenAgents: () -> Unit,
    onOpenMemory: () -> Unit,
    onOpenTasks: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenJournal: () -> Unit,
    onOpenStudio: () -> Unit = {},
    onOpenAutomations: () -> Unit = {},
    onOpenSecurity: () -> Unit = {}
) {
    val context = LocalContext.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val composerText by viewModel.composerText.collectAsStateWithLifecycle()
    val speech by viewModel.speechState.collectAsStateWithLifecycle()
    val activeTasks by viewModel.activeAgentTasks.collectAsStateWithLifecycle()
    val recentLogs by viewModel.recentAgentLogs.collectAsStateWithLifecycle()
    val approvedMemory by viewModel.approvedMemory.collectAsStateWithLifecycle()
    val pendingMemory by viewModel.pendingMemory.collectAsStateWithLifecycle()
    val skills by viewModel.skills.collectAsStateWithLifecycle()
    val experiences by viewModel.learningExperiences.collectAsStateWithLifecycle()
    val reminders by viewModel.reminders.collectAsStateWithLifecycle()
    val resources by viewModel.resourceSnapshot.collectAsStateWithLifecycle()
    val device by viewModel.deviceSnapshot.collectAsStateWithLifecycle()

    var showMicRationale by remember { mutableStateOf(false) }
    var confirmStopAll by remember { mutableStateOf(false) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) viewModel.startSpeechInput()
        else viewModel.showMessage("Для голосового ввода нужно разрешение на микрофон.")
    }

    LaunchedEffect(Unit) {
        viewModel.refreshConnectivity()
        viewModel.refreshDeviceSnapshot()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("command_center_screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Заголовок
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Command Center",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Всё управление My AI на одном экране",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onOpenSettings, modifier = Modifier.testTag("cc_open_settings")) {
                Icon(Icons.Filled.Settings, contentDescription = "Настройки")
            }
        }

        // Статус AI
        CcCard(title = "Статус AI", icon = Icons.Filled.AutoAwesome) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatusPill(
                    text = viewModel.activeProviderBadge(settings, isOnline),
                    dotColor = if (isOnline) LuminousTurquoise else MaterialTheme.colorScheme.error
                )
                StatusPill(
                    text = if (isOnline) "Сеть есть" else "Нет сети",
                    dotColor = if (isOnline) LuminousTurquoise else MaterialTheme.colorScheme.error
                )
                if (resources.economyMode) {
                    StatusPill(text = "Экономный режим", dotColor = RoyalPurple)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Сегодня: запросов к моделям ${resources.callsToday}, " +
                    "токенов ${resources.totalTokensToday}, " +
                    String.format(Locale.US, "≈ $%.3f из $%.2f", resources.todayCostUsd, resources.dailyBudgetUsd),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Ввод
        CcCard(title = "Новая команда", icon = Icons.Filled.ChatBubble) {
            OutlinedTextField(
                value = if (speech.isListening && speech.partialText.isNotBlank()) speech.partialText else composerText,
                onValueChange = { viewModel.updateComposerText(it) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("cc_input"),
                placeholder = { Text("Напишите или скажите, что сделать") },
                minLines = 2,
                maxLines = 5,
                trailingIcon = {
                    IconButton(
                        onClick = {
                            if (speech.isListening) {
                                viewModel.stopSpeechInput()
                            } else {
                                val hasPerm = ContextCompat.checkSelfPermission(
                                    context, Manifest.permission.RECORD_AUDIO
                                ) == PackageManager.PERMISSION_GRANTED
                                if (hasPerm) viewModel.startSpeechInput() else showMicRationale = true
                            }
                        },
                        modifier = Modifier.testTag("cc_mic")
                    ) {
                        Icon(
                            imageVector = if (speech.isListening) Icons.Filled.MicOff else Icons.Filled.Mic,
                            contentDescription = if (speech.isListening) "Остановить запись" else "Голосовой ввод"
                        )
                    }
                }
            )
            speech.errorMessage?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        if (composerText.isNotBlank()) {
                            viewModel.sendMessage()
                            onOpenChat()
                        }
                    },
                    enabled = composerText.isNotBlank(),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("cc_send_chat")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("В чат")
                }
                OutlinedButton(
                    onClick = {
                        val goal = composerText
                        if (goal.isNotBlank()) {
                            viewModel.launchAgentTask(goal)
                            viewModel.updateComposerText("")
                            onOpenAgents()
                        }
                    },
                    enabled = composerText.isNotBlank(),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("cc_launch_autonomous")
                ) {
                    Icon(Icons.Filled.RocketLaunch, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Автономно")
                }
            }
        }

        // Активные задачи и агенты
        CcCard(
            title = "Активные задачи · ${activeTasks.size}",
            icon = Icons.Filled.RocketLaunch,
            onClick = onOpenAgents
        ) {
            if (activeTasks.isEmpty()) {
                Text(
                    "Сейчас агенты свободны.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                activeTasks.take(3).forEach { task ->
                    val status = AgentTaskStatus.entries.firstOrNull { it.key == task.status }
                    Text(task.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                    Text(
                        "${status?.labelRu ?: task.status} · ${task.progressPercent}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LinearProgressIndicator(
                        progress = { task.progressPercent / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 8.dp),
                        color = ElectricBlue
                    )
                }
                if (activeTasks.size > 3) {
                    Text("И ещё ${activeTasks.size - 3}", style = MaterialTheme.typography.bodySmall)
                }
                Button(
                    onClick = { confirmStopAll = true },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("cc_stop_all")
                ) {
                    Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Остановить всё")
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Команда: " + AgentRole.SPECIALISTS.joinToString(" · ") { it.shortLabel },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Уведомления
        val activeReminders = reminders.count { !it.isDone }
        CcCard(title = "Уведомления", icon = Icons.Filled.NotificationsActive) {
            CcRow("Активных напоминаний", activeReminders.toString(), onClick = onOpenTasks)
            CcRow("Ждут одобрения в памяти", pendingMemory.size.toString(), onClick = onOpenMemory)
            val awaiting = activeTasks.count { it.status == AgentTaskStatus.AWAITING_CONFIRMATION.key }
            CcRow("Задач ждут подтверждения", awaiting.toString(), onClick = onOpenAgents)
        }

        // Память
        CcCard(title = "Память", icon = Icons.Filled.Psychology, onClick = onOpenMemory) {
            CcRow("Фактов", approvedMemory.size.toString())
            CcRow("Навыков", skills.size.toString())
            CcRow("Записей опыта", experiences.size.toString())
        }

        // Ресурсы устройства
        CcCard(title = "Ресурсы устройства", icon = Icons.Filled.Memory) {
            DeviceResources(device)
            TextButton(
                onClick = { viewModel.refreshDeviceSnapshot() },
                modifier = Modifier.testTag("cc_refresh_device")
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Обновить")
            }
        }

        // Последние действия
        CcCard(title = "Последние действия", icon = Icons.Filled.History, onClick = onOpenJournal) {
            if (recentLogs.isEmpty()) {
                Text(
                    "Пока пусто: здесь появятся шаги агентов.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                val fmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
                recentLogs.forEach { log ->
                    Row(modifier = Modifier.padding(vertical = 2.dp)) {
                        Text(
                            fmt.format(Date(log.timestamp)),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(44.dp)
                        )
                        Text(
                            "${log.level}: ${log.message}",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            TextButton(onClick = onOpenJournal, modifier = Modifier.testTag("cc_open_journal")) {
                Text("Весь журнал действий")
            }
        }

        // Быстрый доступ
        CcCard(title = "Модули", icon = Icons.Filled.AutoAwesome) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                QuickModule("Чат", Icons.Filled.ChatBubble, "cc_module_chat", onOpenChat)
                QuickModule("Агенты", Icons.Filled.RocketLaunch, "cc_module_agents", onOpenAgents)
                QuickModule("Память", Icons.Filled.Psychology, "cc_module_memory", onOpenMemory)
                QuickModule("Задачи", Icons.Filled.NotificationsActive, "cc_module_tasks", onOpenTasks)
                if (com.example.plugins.Plugins.isEnabled(settings, com.example.plugins.Plugins.DEV_STUDIO)) {
                    QuickModule("Developer Studio", Icons.Filled.Code, "cc_module_studio", onOpenStudio)
                }
                QuickModule("Автоматизации", Icons.Filled.AutoAwesome, "cc_module_automations", onOpenAutomations)
                QuickModule("Безопасность", Icons.Filled.Shield, "cc_module_security", onOpenSecurity)
                QuickModule("Журнал", Icons.Filled.History, "cc_module_journal", onOpenJournal)
                QuickModule("Настройки", Icons.Filled.Settings, "cc_module_settings", onOpenSettings)
            }
        }

        Spacer(Modifier.height(8.dp))
    }

    if (showMicRationale) {
        PermissionRationaleDialog(
            icon = Icons.Filled.Mic,
            title = "Доступ к микрофону",
            explanation = "My AI использует микрофон только когда вы нажимаете кнопку записи. Фоновая прослушка не ведётся.",
            confirmText = "Разрешить",
            onConfirm = {
                showMicRationale = false
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            },
            onDismiss = { showMicRationale = false }
        )
    }

    if (confirmStopAll) {
        ConfirmActionDialog(
            icon = Icons.Filled.Stop,
            title = "Остановить все задачи?",
            body = "Все активные задачи агентов и их автозапуски будут отменены.",
            confirmLabel = "Остановить",
            isDestructive = true,
            onConfirm = {
                confirmStopAll = false
                viewModel.stopAllAgentTasks()
            },
            onDismiss = { confirmStopAll = false }
        )
    }
}

@Composable
private fun DeviceResources(device: DeviceSnapshot) {
    if (device.takenAt == 0L) {
        Text("Считываю данные…", style = MaterialTheme.typography.bodySmall)
        return
    }
    ResourceBar(
        label = "Оперативная память",
        value = "свободно ${DeviceSnapshot.formatBytes(device.ramAvailableBytes)} из ${DeviceSnapshot.formatBytes(device.ramTotalBytes)}" +
            if (device.lowMemory) " · мало памяти" else "",
        ratio = device.ramUsedRatio
    )
    ResourceBar(
        label = "Хранилище",
        value = "свободно ${DeviceSnapshot.formatBytes(device.storageFreeBytes)} из ${DeviceSnapshot.formatBytes(device.storageTotalBytes)}",
        ratio = device.storageUsedRatio
    )
    device.batteryPercent?.let { pct ->
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
            Icon(Icons.Filled.BatteryChargingFull, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                "Батарея $pct%" + if (device.isCharging) " · заряжается" else "",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
    Text(
        "Приложение занимает ${DeviceSnapshot.formatBytes(device.appHeapUsedBytes)} из ${DeviceSnapshot.formatBytes(device.appHeapMaxBytes)} доступных",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp)
    )
}

@Composable
private fun ResourceBar(label: String, value: String, ratio: Float) {
    Column(modifier = Modifier.padding(vertical = 4.dp)) {
        Text("$label: $value", style = MaterialTheme.typography.bodySmall)
        LinearProgressIndicator(
            progress = { ratio },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            color = if (ratio > 0.9f) MaterialTheme.colorScheme.error else LuminousTurquoise
        )
    }
}

@Composable
private fun CcCard(
    title: String,
    icon: ImageVector,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = ElectricBlue, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun CcRow(label: String, value: String, onClick: (() -> Unit)? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun QuickModule(label: String, icon: ImageVector, tag: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.testTag(tag)) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label)
    }
}
