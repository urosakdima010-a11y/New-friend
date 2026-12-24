package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.example.data.local.AgentLogEntity
import com.example.ui.MainViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Группы событий журнала для фильтра. */
enum class JournalFilter(val titleRu: String, val levels: Set<String>?) {
    ALL("Все", null),
    ACTIONS("Шаги", setOf("STEP", "PLAN", "INFO")),
    CHECKS("Проверки", setOf("CHECK", "RECOVERY", "LEARNING")),
    USER("Подтверждения", setOf("USER")),
    ERRORS("Ошибки", setOf("ERROR"));

    fun matches(log: AgentLogEntity): Boolean = levels == null || log.level.uppercase(Locale.ROOT) in levels
}

/**
 * Журнал действий AI: все события агентов по всем задачам, новые сверху.
 */
@Composable
fun JournalScreen(viewModel: MainViewModel, onBack: () -> Unit) {
    val logs by viewModel.journalLogs.collectAsStateWithLifecycle()
    var filterName by rememberSaveable { mutableStateOf(JournalFilter.ALL.name) }
    val filter = JournalFilter.valueOf(filterName)
    val visible = logs.filter { filter.matches(it) }
    val fmt = remember { SimpleDateFormat("dd.MM HH:mm:ss", Locale.getDefault()) }

    Column(modifier = Modifier.fillMaxSize().testTag("journal_screen")) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
            }
            Column {
                Text("Журнал действий AI", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text(
                    "Последние ${logs.size} событий агентов",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            JournalFilter.entries.forEach { f ->
                FilterChip(
                    selected = f == filter,
                    onClick = { filterName = f.name },
                    label = { Text(f.titleRu) },
                    modifier = Modifier.testTag("journal_filter_${f.name.lowercase(Locale.ROOT)}")
                )
            }
        }
        if (visible.isEmpty()) {
            Text(
                "Событий нет.",
                modifier = Modifier.padding(16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(visible, key = { it.id }) { log ->
                    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Column(modifier = Modifier.width(96.dp)) {
                            Text(fmt.format(Date(log.timestamp)), style = MaterialTheme.typography.labelSmall)
                            Text(
                                "задача #${log.taskId}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                log.level,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (log.level == "ERROR") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                            )
                            Text(log.message, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}
