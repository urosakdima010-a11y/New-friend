package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.automation.AutomationAction
import com.example.automation.AutomationRules
import com.example.automation.AutomationTrigger
import com.example.plugins.Plugins
import com.example.ui.MainViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AutomationsScreen(viewModel: MainViewModel, onBack: () -> Unit) {
    val automations by viewModel.automations.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val notice by viewModel.automationNotice.collectAsStateWithLifecycle()
    var showCreate by rememberSaveable { mutableStateOf(false) }
    var confirmDeleteId by rememberSaveable { mutableStateOf<Long?>(null) }
    val fmt = remember { SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()) }
    val automationsOn = Plugins.isEnabled(settings, Plugins.AUTOMATIONS)

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp).testTag("automations_screen"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад") }
                Column {
                    Text("Автоматизации и модули", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Сценарии запускает Android по расписанию. Точное время может сдвинуться на несколько минут.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        notice?.let { msg ->
            item {
                Text(msg, color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall)
                LaunchedEffect(msg) {
                    kotlinx.coroutines.delay(3_000)
                    viewModel.clearAutomationNotice()
                }
            }
        }
        item {
            Button(
                onClick = { showCreate = true },
                enabled = automationsOn,
                modifier = Modifier.fillMaxWidth().testTag("automation_new")
            ) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Новый сценарий")
            }
            if (!automationsOn) {
                Text("Модуль «Автоматизации» выключен ниже.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
        if (automations.isEmpty()) {
            item {
                Text(
                    "Сценариев пока нет. Например: каждый день в 08:30 — отчёт о телефоне, или на зарядке — задача агентам.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        items(automations, key = { it.id }) { a ->
            Card(Modifier.fillMaxWidth().testTag("automation_${a.id}")) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(a.name, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Switch(checked = a.isEnabled, onCheckedChange = { viewModel.setAutomationEnabled(a.id, it) })
                    }
                    Text(AutomationRules.describe(a), style = MaterialTheme.typography.bodySmall)
                    val last = a.lastRunAt?.let { "Последний запуск ${fmt.format(Date(it))}: ${a.lastResult}" } ?: "Ещё не запускался"
                    Text(last, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { viewModel.runAutomationNow(a.id) }, enabled = automationsOn, modifier = Modifier.testTag("automation_run_${a.id}")) {
                            Text("Запустить сейчас")
                        }
                        TextButton(onClick = { confirmDeleteId = a.id }) { Text("Удалить", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }
        item {
            Text("Модули", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
            Text(
                "Встроенные части приложения. Сторонний код My AI не загружает: так чужой модуль не получит доступ к вашим данным.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        items(Plugins.all, key = { "plugin_" + it.id }) { p ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().testTag("plugin_${p.id}")) {
                Column(Modifier.weight(1f)) {
                    Text(p.title, fontWeight = FontWeight.Medium)
                    Text(p.description, style = MaterialTheme.typography.bodySmall)
                    Text("Использует: ${p.uses}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = Plugins.isEnabled(settings, p.id),
                    onCheckedChange = { viewModel.setPluginEnabled(p.id, it) },
                    modifier = Modifier.testTag("plugin_switch_${p.id}")
                )
            }
        }
        item { Spacer(Modifier.size(16.dp)) }
    }

    if (showCreate) {
        var name by rememberSaveable { mutableStateOf("") }
        var triggerKey by rememberSaveable { mutableStateOf(AutomationTrigger.DAILY_AT.key) }
        var triggerParam by rememberSaveable { mutableStateOf("08:30") }
        var actionKey by rememberSaveable { mutableStateOf(AutomationAction.DEVICE_REPORT.key) }
        var actionParam by rememberSaveable { mutableStateOf("") }
        val trigger = AutomationTrigger.fromKey(triggerKey) ?: AutomationTrigger.DAILY_AT
        val action = AutomationAction.fromKey(actionKey) ?: AutomationAction.DEVICE_REPORT
        val error = AutomationRules.validate(name, trigger, triggerParam, action, actionParam)
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("Новый сценарий") },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    item {
                        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Название") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("automation_name"))
                        Text("Когда", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                    }
                    items(AutomationTrigger.entries) { t ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().selectable(t.key == triggerKey) {
                            triggerKey = t.key
                            triggerParam = if (t == AutomationTrigger.DAILY_AT) "08:30" else "6"
                        }) {
                            RadioButton(selected = t.key == triggerKey, onClick = null)
                            Text(t.title)
                        }
                    }
                    item {
                        OutlinedTextField(value = triggerParam, onValueChange = { triggerParam = it.trim() }, label = { Text(trigger.paramHint) },
                            singleLine = true, modifier = Modifier.fillMaxWidth().testTag("automation_trigger_param"))
                        Text("Что делать", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                    }
                    items(AutomationAction.entries) { act ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().selectable(act.key == actionKey) { actionKey = act.key }) {
                            RadioButton(selected = act.key == actionKey, onClick = null)
                            Text(act.title)
                        }
                    }
                    item {
                        if (action.needsParam) {
                            OutlinedTextField(value = actionParam, onValueChange = { actionParam = it }, label = { Text(action.paramHint) },
                                modifier = Modifier.fillMaxWidth().testTag("automation_action_param"))
                        }
                        if (action == AutomationAction.AGENT_TASK) {
                            Text(
                                "Опасные шаги задачи (оплата, удаление, отправка) всё равно будут ждать вашего подтверждения.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text("Не больше ${AutomationRules.MAX_RUNS_PER_DAY} запусков в сутки.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (error != null && name.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = error == null, onClick = {
                    viewModel.createAutomation(name, trigger, triggerParam, action, actionParam)
                    showCreate = false
                }, modifier = Modifier.testTag("automation_create_confirm")) { Text("Создать") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Отмена") } }
        )
    }

    confirmDeleteId?.let { id ->
        AlertDialog(
            onDismissRequest = { confirmDeleteId = null },
            title = { Text("Удалить сценарий?") },
            text = { Text("Сценарий перестанет запускаться.") },
            confirmButton = { TextButton(onClick = { viewModel.deleteAutomation(id); confirmDeleteId = null }) { Text("Удалить") } },
            dismissButton = { TextButton(onClick = { confirmDeleteId = null }) { Text("Отмена") } }
        )
    }
}
