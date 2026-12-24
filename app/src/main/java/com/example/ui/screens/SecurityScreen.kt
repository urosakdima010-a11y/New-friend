package com.example.ui.screens

import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.system.Backup
import com.example.system.Diagnostics
import com.example.ui.MainViewModel
import java.time.LocalDate

@Composable
fun SecurityScreen(viewModel: MainViewModel, onBack: () -> Unit) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val checks by viewModel.diagnostics.collectAsStateWithLifecycle()
    val notice by viewModel.securityNotice.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val deviceSecure = remember {
        (context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)?.isDeviceSecure == true
    }
    var exportPassword by rememberSaveable { mutableStateOf("") }
    var importPassword by rememberSaveable { mutableStateOf("") }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) { viewModel.exportBackup(uri, exportPassword); exportPassword = "" }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { viewModel.importBackup(uri, importPassword); importPassword = "" }
    }
    LaunchedEffect(Unit) { viewModel.runDiagnostics() }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp).testTag("security_screen"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад") }
                Text("Безопасность и диагностика", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            }
        }
        notice?.let { msg ->
            item {
                Text(msg, color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("security_notice"))
                LaunchedEffect(msg) { kotlinx.coroutines.delay(6_000); viewModel.clearSecurityNotice() }
            }
        }

        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Защита", style = MaterialTheme.typography.titleMedium)
                    SecuritySwitch(
                        title = "Блокировка приложения",
                        subtitle = if (deviceSecure) "Отпечаток, лицо или PIN телефона при входе и после 1 минуты в фоне"
                        else "Сначала задайте блокировку экрана в настройках телефона",
                        checked = settings.appLockEnabled && deviceSecure,
                        enabled = deviceSecure,
                        tag = "security_app_lock",
                        onChange = viewModel::setAppLock
                    )
                    SecuritySwitch(
                        title = "Запрет скриншотов",
                        subtitle = "Экран приложения не попадёт на скриншоты, запись экрана и в список недавних",
                        checked = settings.secureScreen,
                        enabled = true,
                        tag = "security_secure_screen",
                        onChange = viewModel::setSecureScreen
                    )
                    Text(
                        "Ключи API и токен GitHub хранятся зашифрованными в Android Keystore. Опасные действия агентов всегда ждут вашего подтверждения.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Самодиагностика", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { viewModel.runDiagnostics() }, modifier = Modifier.testTag("diagnostics_run")) { Text("Проверить") }
                Spacer(Modifier.size(6.dp))
                OutlinedButton(onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("My AI диагностика", viewModel.diagnosticsReport()))
                }, enabled = checks.isNotEmpty()) { Text("Копировать") }
            }
        }
        items(checks) { c ->
            Row(Modifier.fillMaxWidth().testTag("diag_${c.title}")) {
                Text(
                    c.status.label,
                    color = when (c.status) {
                        Diagnostics.Status.OK -> MaterialTheme.colorScheme.primary
                        Diagnostics.Status.WARN -> MaterialTheme.colorScheme.tertiary
                        Diagnostics.Status.FAIL -> MaterialTheme.colorScheme.error
                    },
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(end = 8.dp)
                )
                Column {
                    Text(c.title, fontWeight = FontWeight.Medium)
                    Text(c.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Резервная копия", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "В копию входят память, активные напоминания, проекты Developer Studio и сценарии. Ключи API и токены в неё не попадают.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = exportPassword,
                        onValueChange = { exportPassword = it },
                        label = { Text(if (Backup.canEncrypt()) "Пароль копии, от ${Backup.MIN_PASSWORD} символов (можно пусто)" else "Шифрование доступно с Android 8") },
                        enabled = Backup.canEncrypt(),
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth().testTag("backup_export_password")
                    )
                    if (exportPassword.isEmpty()) {
                        Text(
                            "Без пароля в файле будет открытый текст вашей памяти. Храните его как личный документ.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                    Button(
                        onClick = { exportLauncher.launch("myai-backup-${LocalDate.now()}.json") },
                        enabled = exportPassword.isEmpty() || exportPassword.length >= Backup.MIN_PASSWORD,
                        modifier = Modifier.testTag("backup_export")
                    ) { Text("Сохранить копию") }

                    OutlinedTextField(
                        value = importPassword,
                        onValueChange = { importPassword = it },
                        label = { Text("Пароль копии, если она зашифрована") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json", "application/octet-stream", "*/*")) }, modifier = Modifier.testTag("backup_import")) {
                        Text("Восстановить из копии")
                    }
                    Text(
                        "Восстановление добавляет данные к текущим и ничего не удаляет. Сценарии после восстановления выключены.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        item { Spacer(Modifier.size(16.dp)) }
    }
}

@Composable
private fun SecuritySwitch(title: String, subtitle: String, checked: Boolean, enabled: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled, modifier = Modifier.testTag(tag))
    }
}
