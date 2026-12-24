package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.ConversationEntity
import com.example.agent.MemorySearch
import com.example.data.local.MemoryFactEntity
import com.example.data.local.MemoryScope
import com.example.ui.MainViewModel
import com.example.ui.components.EmptyStateBlock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val memoryCategories = listOf(
    "personal" to "Личное",
    "preferences" to "Предпочтения",
    "work" to "Работа",
    "projects" to "Проекты",
    "decisions" to "Решения",
    "docs" to "Документация",
    "notes" to "Заметки",
    "other" to "Другое"
)

private fun categoryLabel(key: String): String =
    memoryCategories.firstOrNull { it.first == key }?.second ?: "Другое"

@Composable
fun MemoryScreen(
    viewModel: MainViewModel,
    onOpenConversation: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val approved by viewModel.approvedMemory.collectAsStateWithLifecycle()
    val pending by viewModel.pendingMemory.collectAsStateWithLifecycle()
    val conversations by viewModel.conversations.collectAsStateWithLifecycle()
    val experiences by viewModel.learningExperiences.collectAsStateWithLifecycle()
    val skills by viewModel.skills.collectAsStateWithLifecycle()
    var memoryQuery by remember { mutableStateOf("") }

    var selectedTab by remember { mutableIntStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var editingFact by remember { mutableStateOf<MemoryFactEntity?>(null) }
    var showAddFactDialog by remember { mutableStateOf(false) }
    var renamingConv by remember { mutableStateOf<ConversationEntity?>(null) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            if (selectedTab == 0) {
                FloatingActionButton(
                    onClick = { showAddFactDialog = true },
                    containerColor = MaterialTheme.colorScheme.secondary,
                    contentColor = MaterialTheme.colorScheme.onSecondary,
                    modifier = Modifier.testTag("add_memory_fab")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = stringResource(R.string.cd_add_memory)
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 840.dp)
            ) {
                // Hero banner with generated neural art
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .height(124.dp)
                        .clip(RoundedCornerShape(22.dp))
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_memory_banner_1797850948615),
                        contentDescription = stringResource(R.string.cd_memory_banner),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.horizontalGradient(
                                    listOf(
                                        Color(0xD9070B14),
                                        Color(0x88070B14)
                                    )
                                )
                            )
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Filled.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "Хранится локально · Room DB",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Память и диалоги",
                            style = MaterialTheme.typography.headlineSmall,
                            color = Color.White
                        )
                        Text(
                            "Фактов: ${approved.size} · Диалогов: ${conversations.size}",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFD0DCF5)
                        )
                    }
                }

                PrimaryTabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = MaterialTheme.colorScheme.background
                ) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = {
                            Text(
                                if (pending.isNotEmpty()) "Факты (${pending.size} новых)" else "Факты"
                            )
                        },
                        modifier = Modifier.testTag("memory_tab_facts")
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text("Диалоги (${conversations.size})") },
                        modifier = Modifier.testTag("memory_tab_chats")
                    )
                }

                if (selectedTab == 0) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 14.dp,
                            bottom = 90.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item {
                            OutlinedTextField(
                                value = memoryQuery,
                                onValueChange = { memoryQuery = it },
                                placeholder = { Text("Поиск по всей памяти…") },
                                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                                trailingIcon = {
                                    if (memoryQuery.isNotEmpty()) {
                                        IconButton(onClick = { memoryQuery = "" }) {
                                            Icon(Icons.Filled.Close, contentDescription = "Очистить поиск")
                                        }
                                    }
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier.fillMaxWidth().testTag("memory_search_input")
                            )
                        }
                        if (memoryQuery.isNotBlank()) {
                            val hits = MemorySearch.search(
                                query = memoryQuery,
                                facts = approved + pending,
                                experiences = experiences,
                                skills = skills,
                                conversations = conversations
                            )
                            if (hits.isEmpty()) {
                                item {
                                    Text(
                                        "Ничего не найдено. Поиск идёт по фактам, опыту, навыкам и названиям диалогов.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.testTag("memory_search_empty")
                                    )
                                }
                            } else {
                                items(hits, key = { "hit_${it.kind}_${it.id}" }) { hit ->
                                    MemorySearchHitCard(
                                        hit = hit,
                                        onClick = {
                                            when (hit.kind) {
                                                MemorySearch.Kind.FACT ->
                                                    editingFact = (approved + pending).firstOrNull { it.id == hit.id }
                                                MemorySearch.Kind.CONVERSATION -> onOpenConversation(hit.id)
                                                else -> Unit
                                            }
                                        }
                                    )
                                }
                            }
                        } else {
                        if (pending.isNotEmpty()) {
                            item {
                                Text(
                                    "Ожидают вашего одобрения",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.padding(bottom = 2.dp)
                                )
                            }
                            items(pending, key = { "pending_${it.id}" }) { fact ->
                                PendingMemoryCard(
                                    fact = fact,
                                    onApprove = { viewModel.approveMemoryFact(fact.id) },
                                    onReject = { viewModel.deleteMemoryFact(fact.id) }
                                )
                            }
                            item { Spacer(Modifier.height(6.dp)) }
                        }

                        if (approved.isEmpty() && pending.isEmpty()) {
                            item {
                                EmptyStateBlock(
                                    icon = Icons.Filled.Psychology,
                                    title = "Долгосрочная память пуста",
                                    subtitle = "Добавьте важные факты вручную или напишите в чате «Запомни, что…». My AI использует только одобренные записи."
                                )
                            }
                        } else if (approved.isNotEmpty()) {
                            item {
                                Text(
                                    "Одобренные факты",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            items(approved, key = { "approved_${it.id}" }) { fact ->
                                ApprovedMemoryCard(
                                    fact = fact,
                                    onToggle = { enabled -> viewModel.setMemoryEnabled(fact.id, enabled) },
                                    onEdit = { editingFact = fact },
                                    onDelete = { viewModel.deleteMemoryFact(fact.id) }
                                )
                            }
                        }
                        }
                    }
                } else {
                    val filtered = remember(conversations, searchQuery) {
                        if (searchQuery.isBlank()) conversations
                        else conversations.filter { it.title.contains(searchQuery, ignoreCase = true) }
                    }
                    val fmt = remember { SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()) }

                    Column(modifier = Modifier.fillMaxSize()) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Поиск по диалогам…") },
                            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                            singleLine = true,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                        )

                        if (filtered.isEmpty()) {
                            EmptyStateBlock(
                                icon = Icons.Filled.Forum,
                                title = "Диалогов не найдено",
                                subtitle = "Начните беседу во вкладке «Чат» — история автоматически сохранится локально на устройстве."
                            )
                        } else {
                            LazyColumn(
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(filtered, key = { it.id }) { conv ->
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainer,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onOpenConversation(conv.id) }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    conv.title,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Spacer(Modifier.height(2.dp))
                                                Text(
                                                    fmt.format(Date(conv.updatedAt)),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            IconButton(onClick = { renamingConv = conv }) {
                                                Icon(
                                                    Icons.Filled.Edit,
                                                    contentDescription = stringResource(R.string.cd_edit),
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                            IconButton(onClick = { viewModel.deleteConversation(conv.id) }) {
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
        }
    }

    if (showAddFactDialog || editingFact != null) {
        MemoryFactDialog(
            initial = editingFact,
            onDismiss = {
                showAddFactDialog = false
                editingFact = null
            },
            onSave = { content, category, scope ->
                val target = editingFact
                if (target != null) {
                    viewModel.updateMemoryFact(target.copy(content = content, category = category, scope = scope.key))
                } else {
                    viewModel.addMemoryFact(content, category, scope)
                }
                showAddFactDialog = false
                editingFact = null
            }
        )
    }

    renamingConv?.let { conv ->
        var text by remember(conv.id) { mutableStateOf(conv.title) }
        AlertDialog(
            onDismissRequest = { renamingConv = null },
            title = { Text("Переименовать диалог") },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.renameConversation(conv.id, text)
                    renamingConv = null
                }) { Text("Сохранить") }
            },
            dismissButton = {
                TextButton(onClick = { renamingConv = null }) { Text("Отмена") }
            }
        )
    }
}

@Composable
private fun PendingMemoryCard(
    fact: MemoryFactEntity,
    onApprove: () -> Unit,
    onReject: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "Предложение к сохранению",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.secondary
            )
            Spacer(Modifier.height(4.dp))
            Text(fact.content, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onApprove) {
                    Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Одобрить")
                }
                TextButton(onClick = onReject) {
                    Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Отклонить")
                }
            }
        }
    }
}

@Composable
private fun ApprovedMemoryCard(
    fact: MemoryFactEntity,
    onToggle: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        categoryLabel(fact.category),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                val scope = MemoryScope.fromKey(fact.scope)
                if (scope != MemoryScope.ALL) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        scope.titleRu,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.weight(1f))
                Switch(
                    checked = fact.isEnabled,
                    onCheckedChange = onToggle
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = fact.content,
                style = MaterialTheme.typography.bodyMedium,
                color = if (fact.isEnabled) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                IconButton(onClick = onEdit) {
                    Icon(
                        Icons.Filled.Edit,
                        contentDescription = stringResource(R.string.cd_edit),
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Filled.DeleteOutline,
                        contentDescription = stringResource(R.string.cd_delete),
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MemoryFactDialog(
    initial: MemoryFactEntity?,
    onDismiss: () -> Unit,
    onSave: (String, String, MemoryScope) -> Unit
) {
    var content by remember(initial) { mutableStateOf(initial?.content.orEmpty()) }
    var selectedCategory by remember(initial) { mutableStateOf(initial?.category ?: "personal") }
    var selectedScope by remember(initial) { mutableStateOf(MemoryScope.fromKey(initial?.scope)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Новый факт в память" else "Редактировать факт") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text("Что запомнить") },
                    placeholder = { Text("Например: я предпочитаю краткие ответы") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth().testTag("memory_content_input")
                )
                Text("Категория", style = MaterialTheme.typography.labelMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    memoryCategories.forEach { (key, label) ->
                        FilterChip(
                            selected = selectedCategory == key,
                            onClick = { selectedCategory = key },
                            label = { Text(label, maxLines = 1) }
                        )
                    }
                }
                Text("Кто видит запись", style = MaterialTheme.typography.labelMedium)
                MemoryScope.entries.forEach { scope ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedScope = scope }
                            .testTag("memory_scope_${scope.key}")
                    ) {
                        RadioButton(selected = selectedScope == scope, onClick = { selectedScope = scope })
                        Column {
                            Text(scope.titleRu, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                scope.descriptionRu,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(content.trim(), selectedCategory, selectedScope) },
                enabled = content.trim().isNotEmpty(),
                modifier = Modifier.testTag("memory_save_button")
            ) { Text("Сохранить") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        }
    )
}

@Composable
private fun MemorySearchHitCard(hit: MemorySearch.Hit, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("memory_hit_${hit.kind.name.lowercase()}")
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                if (hit.kind == MemorySearch.Kind.FACT) "${hit.kind.titleRu} · ${categoryLabel(hit.title)}" else hit.kind.titleRu,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.secondary
            )
            val main = if (hit.kind == MemorySearch.Kind.FACT) hit.snippet else hit.title
            Text(main, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (hit.kind != MemorySearch.Kind.FACT && hit.snippet.isNotBlank()) {
                Text(
                    hit.snippet,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
