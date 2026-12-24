package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.studio.CodeChecker
import com.example.studio.ProjectPaths
import com.example.studio.ProjectTemplate
import com.example.ui.MainViewModel
import com.example.ui.StudioArchitectState

@Composable
fun DevStudioScreen(viewModel: MainViewModel, onBack: () -> Unit) {
    val projects by viewModel.devProjects.collectAsStateWithLifecycle()
    val projectId by viewModel.studioProjectId.collectAsStateWithLifecycle()
    val files by viewModel.studioFiles.collectAsStateWithLifecycle()
    val architect by viewModel.studioArchitect.collectAsStateWithLifecycle()
    val notice by viewModel.studioNotice.collectAsStateWithLifecycle()
    var editingPath by rememberSaveable { mutableStateOf<String?>(null) }

    val project = projects.firstOrNull { it.id == projectId }

    BackHandler(enabled = editingPath != null || projectId != null) {
        if (editingPath != null) editingPath = null else viewModel.openStudioProject(null)
    }

    Column(modifier = Modifier.fillMaxSize().testTag("dev_studio_screen")) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
        ) {
            IconButton(onClick = {
                when {
                    editingPath != null -> editingPath = null
                    projectId != null -> viewModel.openStudioProject(null)
                    else -> onBack()
                }
            }, modifier = Modifier.testTag("studio_back")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = when {
                        editingPath != null -> editingPath.orEmpty().substringAfterLast('/')
                        project != null -> project.name
                        else -> "Developer Studio"
                    },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = when {
                        editingPath != null -> editingPath.orEmpty()
                        project != null -> "${ProjectTemplate.fromKey(project.template).title} · файлов: ${files.size}"
                        else -> "Проекты, код и AI-архитектор"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        notice?.let { msg ->
            Text(
                msg,
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp).testTag("studio_notice")
            )
            LaunchedEffect(msg) {
                kotlinx.coroutines.delay(3_000)
                viewModel.clearStudioNotice()
            }
        }

        val path = editingPath
        when {
            project == null -> ProjectList(viewModel)
            path != null -> {
                val file = files.firstOrNull { it.path == path }
                FileEditor(
                    viewModel = viewModel,
                    path = path,
                    initialContent = file?.content.orEmpty(),
                    architect = architect,
                    onDeleted = { editingPath = null }
                )
            }
            else -> ProjectDetail(
                viewModel = viewModel,
                projectName = project.name,
                githubRepo = project.githubRepo,
                githubBranch = project.githubBranch,
                filePaths = files.map { it.path },
                architect = architect,
                onOpenFile = { editingPath = it }
            )
        }
    }
}

@Composable
private fun ProjectList(viewModel: MainViewModel) {
    val projects by viewModel.devProjects.collectAsStateWithLifecycle()
    var showCreate by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Button(
            onClick = { showCreate = true },
            modifier = Modifier.fillMaxWidth().testTag("studio_new_project")
        ) {
            Icon(Icons.Filled.Add, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Новый проект")
        }
        Spacer(Modifier.size(8.dp))
        if (projects.isEmpty()) {
            Text(
                "Проектов пока нет. Создайте проект из шаблона, а AI-архитектор поможет с кодом.",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(projects, key = { it.id }) { p ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.openStudioProject(p.id) }
                        .testTag("studio_project_${p.id}")
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Code, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.name, fontWeight = FontWeight.SemiBold)
                            Text(
                                ProjectTemplate.fromKey(p.template).title,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCreate) {
        var name by rememberSaveable { mutableStateOf("") }
        var templateKey by rememberSaveable { mutableStateOf(ProjectTemplate.KOTLIN_CONSOLE.key) }
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("Новый проект") },
            text = {
                Column {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Название") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("studio_project_name")
                    )
                    Spacer(Modifier.size(8.dp))
                    ProjectTemplate.entries.forEach { t ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(selected = t.key == templateKey, onClick = { templateKey = t.key })
                                .testTag("studio_template_${t.key}")
                        ) {
                            RadioButton(selected = t.key == templateKey, onClick = { templateKey = t.key })
                            Text(t.title)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.createStudioProject(name, ProjectTemplate.fromKey(templateKey))
                        showCreate = false
                    },
                    modifier = Modifier.testTag("studio_create_confirm")
                ) { Text("Создать") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Отмена") } }
        )
    }
}

@Composable
private fun ProjectDetail(
    viewModel: MainViewModel,
    projectName: String,
    githubRepo: String,
    githubBranch: String,
    filePaths: List<String>,
    architect: StudioArchitectState,
    onOpenFile: (String) -> Unit
) {
    val projectId by viewModel.studioProjectId.collectAsStateWithLifecycle()
    var showNewFile by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var request by rememberSaveable { mutableStateOf("") }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) viewModel.exportStudioProject(uri)
    }
    val rows = remember(filePaths) { ProjectPaths.tree(filePaths) }
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        item {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                OutlinedButton(onClick = { showNewFile = true }, modifier = Modifier.testTag("studio_new_file")) {
                    Icon(Icons.Filled.Add, contentDescription = null); Spacer(Modifier.width(4.dp)); Text("Файл")
                }
                OutlinedButton(
                    onClick = { exportLauncher.launch("${ProjectPaths.slug(projectName)}.zip") },
                    modifier = Modifier.testTag("studio_export")
                ) {
                    Icon(Icons.Filled.Download, contentDescription = null); Spacer(Modifier.width(4.dp)); Text("ZIP")
                }
                OutlinedButton(onClick = { confirmDelete = true }, modifier = Modifier.testTag("studio_delete_project")) {
                    Icon(Icons.Filled.Delete, contentDescription = null); Spacer(Modifier.width(4.dp)); Text("Удалить")
                }
            }
        }
        item {
            ArchitectCard(
                request = request,
                onRequestChange = { request = it },
                onRun = { viewModel.runStudioArchitect(request) },
                architect = architect,
                onApply = { viewModel.applyStudioProposal(); request = "" },
                onDismiss = { viewModel.dismissStudioProposal() }
            )
        }
        if (com.example.plugins.Plugins.isEnabled(settings, com.example.plugins.Plugins.GITHUB)) item {
            StudioGitHubCard(
                viewModel = viewModel,
                hasToken = settings.hasGitHubToken,
                projectName = projectName,
                linkedRepo = githubRepo,
                linkedBranch = githubBranch,
                fileCount = filePaths.size
            )
        }
        item {
            Text("Файлы", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 6.dp))
        }
        items(rows, key = { (if (it.isDir) "d:" else "f:") + it.path }) { row ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (row.isDir) Modifier else Modifier.clickable { onOpenFile(row.path) })
                    .padding(start = (row.depth * 16).dp, top = 4.dp, bottom = 4.dp)
                    .testTag("studio_row_${row.path}")
            ) {
                Icon(
                    if (row.isDir) Icons.Filled.Folder else Icons.Filled.InsertDriveFile,
                    contentDescription = null,
                    tint = if (row.isDir) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(row.name, fontFamily = if (row.isDir) null else FontFamily.Monospace)
            }
        }
    }

    if (showNewFile) {
        var newPath by rememberSaveable { mutableStateOf("") }
        val valid = ProjectPaths.isSafe(ProjectPaths.normalize(newPath))
        AlertDialog(
            onDismissRequest = { showNewFile = false },
            title = { Text("Новый файл") },
            text = {
                Column {
                    OutlinedTextField(
                        value = newPath,
                        onValueChange = { newPath = it },
                        label = { Text("Путь, например src/Utils.kt") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None),
                        isError = newPath.isNotBlank() && !valid,
                        modifier = Modifier.fillMaxWidth().testTag("studio_new_file_path")
                    )
                    if (newPath.isNotBlank() && !valid) {
                        Text("Только латиница, цифры, . _ - и /", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = valid, onClick = {
                    val p = ProjectPaths.normalize(newPath)
                    viewModel.saveStudioFile(p, "")
                    showNewFile = false
                    onOpenFile(p)
                }, modifier = Modifier.testTag("studio_new_file_confirm")) { Text("Создать") }
            },
            dismissButton = { TextButton(onClick = { showNewFile = false }) { Text("Отмена") } }
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Удалить проект «$projectName»?") },
            text = { Text("Все файлы проекта удалятся с телефона. Это нельзя отменить.") },
            confirmButton = {
                TextButton(onClick = {
                    projectId?.let { viewModel.deleteStudioProject(it) }
                    confirmDelete = false
                }) { Text("Удалить", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Отмена") } }
        )
    }
}

@Composable
private fun ArchitectCard(
    request: String,
    onRequestChange: (String) -> Unit,
    onRun: () -> Unit,
    architect: StudioArchitectState,
    onApply: () -> Unit,
    onDismiss: () -> Unit,
    placeholder: String = "Что сделать? Например: добавь экран настроек"
) {
    Card(Modifier.fillMaxWidth().testTag("studio_architect")) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                Spacer(Modifier.width(6.dp))
                Text("AI-архитектор", fontWeight = FontWeight.SemiBold)
            }
            when (architect) {
                is StudioArchitectState.Proposal -> ProposalView(architect, onApply, onDismiss)
                else -> {
                    OutlinedTextField(
                        value = request,
                        onValueChange = onRequestChange,
                        placeholder = { Text(placeholder) },
                        modifier = Modifier.fillMaxWidth().testTag("studio_architect_input"),
                        minLines = 2
                    )
                    if (architect is StudioArchitectState.Failed) {
                        Text(architect.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Button(
                            onClick = onRun,
                            enabled = request.isNotBlank() && architect !is StudioArchitectState.Working,
                            modifier = Modifier.testTag("studio_architect_run")
                        ) { Text("Предложить") }
                        if (architect is StudioArchitectState.Working) {
                            Spacer(Modifier.width(10.dp))
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                            Text("Думает…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Text(
                        "Файлы не меняются, пока вы не нажмёте «Применить».",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun ProposalView(p: StudioArchitectState.Proposal, onApply: () -> Unit, onDismiss: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (p.summary.isNotBlank()) Text(p.summary.take(600), style = MaterialTheme.typography.bodyMedium)
        Text("Модель: ${p.modelName}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider()
        p.files.forEach { f ->
            val lines = f.content.lines().size
            val status = when {
                f.isNew -> "новый"
                f.isUnchanged -> "без изменений"
                else -> "изменится: было ${f.previousContent.orEmpty().lines().size} строк"
            }
            Text("${f.path} · $lines строк · $status", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
        }
        if (p.rejectedPaths.isNotEmpty()) {
            Text(
                "Пропущены небезопасные пути: ${p.rejectedPaths.joinToString()}",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onApply, modifier = Modifier.testTag("studio_apply")) { Text("Применить") }
            OutlinedButton(onClick = onDismiss, modifier = Modifier.testTag("studio_discard")) { Text("Отменить") }
        }
    }
}

@Composable
private fun FileEditor(
    viewModel: MainViewModel,
    path: String,
    initialContent: String,
    architect: StudioArchitectState,
    onDeleted: () -> Unit
) {
    var text by rememberSaveable(path, initialContent) { mutableStateOf(initialContent) }
    var issues by remember(path) { mutableStateOf<List<CodeChecker.Issue>?>(null) }
    var aiRequest by rememberSaveable(path) { mutableStateOf("") }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val changed = text != initialContent

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                Button(onClick = { viewModel.saveStudioFile(path, text) }, enabled = changed, modifier = Modifier.testTag("studio_save")) {
                    Icon(Icons.Filled.Save, contentDescription = null); Spacer(Modifier.width(4.dp)); Text("Сохранить")
                }
                OutlinedButton(onClick = { issues = CodeChecker.check(path, text) }, modifier = Modifier.testTag("studio_check")) {
                    Text("Проверить")
                }
                OutlinedButton(onClick = { confirmDelete = true }) {
                    Icon(Icons.Filled.Delete, contentDescription = null); Spacer(Modifier.width(4.dp)); Text("Удалить")
                }
            }
        }
        item {
            Text(
                "${ProjectPaths.languageOf(path)} · строк: ${text.lines().size}" + if (changed) " · есть несохранённые изменения" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        issues?.let { list ->
            item {
                Card(Modifier.fillMaxWidth().testTag("studio_issues")) {
                    Column(Modifier.padding(10.dp)) {
                        Text("Быстрая проверка (это не компиляция)", style = MaterialTheme.typography.labelMedium)
                        if (list.isEmpty()) Text("Очевидных ошибок не найдено.")
                        list.take(30).forEach { issue ->
                            Text(
                                "Строка ${issue.line}: ${issue.message}",
                                color = when (issue.severity) {
                                    CodeChecker.Severity.ERROR -> MaterialTheme.colorScheme.error
                                    CodeChecker.Severity.WARNING -> MaterialTheme.colorScheme.tertiary
                                    CodeChecker.Severity.INFO -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        }
        item {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth().heightIn(min = 320.dp).testTag("studio_editor")
            )
        }
        item {
            ArchitectCard(
                request = aiRequest,
                onRequestChange = { aiRequest = it },
                onRun = {
                    if (changed) viewModel.saveStudioFile(path, text)
                    viewModel.runStudioArchitect(aiRequest, focusPath = path)
                },
                architect = architect,
                onApply = { viewModel.applyStudioProposal(); aiRequest = "" },
                onDismiss = { viewModel.dismissStudioProposal() },
                placeholder = "Что изменить в этом файле? Например: найди ошибку"
            )
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Удалить файл $path?") },
            text = { Text("Файл удалится из проекта. Это нельзя отменить.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteStudioFile(path)
                    confirmDelete = false
                    onDeleted()
                }) { Text("Удалить", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Отмена") } }
        )
    }
}
