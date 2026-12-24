package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.studio.ProjectPaths
import com.example.ui.MainViewModel

/** GitHub в проекте: связать репозиторий, отправить файлы, смотреть сборки и разбирать ошибки. */
@Composable
fun StudioGitHubCard(
    viewModel: MainViewModel,
    hasToken: Boolean,
    projectName: String,
    linkedRepo: String,
    linkedBranch: String,
    fileCount: Int
) {
    val state by viewModel.studioGitHub.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var repoInput by rememberSaveable(linkedRepo) { mutableStateOf(linkedRepo) }
    var branchInput by rememberSaveable(linkedBranch) { mutableStateOf(linkedBranch.ifBlank { "main" }) }
    var showPush by rememberSaveable { mutableStateOf(false) }
    var showCreate by rememberSaveable { mutableStateOf(false) }
    var showRepos by rememberSaveable { mutableStateOf(false) }

    fun open(url: String) {
        if (url.startsWith("https://github.com/")) {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        }
    }

    Card(Modifier.fillMaxWidth().testTag("studio_github")) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.CloudUpload, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(6.dp))
                Text("GitHub и сборки", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (state.busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            }
            if (!hasToken) {
                Text(
                    "Добавьте токен GitHub в Настройках → GitHub. Нужны права Contents, Actions и Workflows на нужные репозитории.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                return@Column
            }

            OutlinedTextField(
                value = repoInput,
                onValueChange = { repoInput = it.trim() },
                label = { Text("Репозиторий: владелец/имя") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth().testTag("studio_github_repo")
            )
            OutlinedTextField(
                value = branchInput,
                onValueChange = { branchInput = it.trim() },
                label = { Text("Ветка") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth().testTag("studio_github_branch")
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { viewModel.linkStudioRepo(repoInput, branchInput) },
                    enabled = repoInput != linkedRepo || branchInput != linkedBranch,
                    modifier = Modifier.testTag("studio_github_link")
                ) { Text("Связать") }
                OutlinedButton(onClick = { showRepos = true; viewModel.loadStudioRepos() }) { Text("Мои") }
                OutlinedButton(onClick = { showCreate = true }) { Text("Новый") }
            }
            if (linkedRepo.isNotBlank()) {
                Text("Связан: $linkedRepo · $linkedBranch", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { showPush = true }, enabled = !state.busy && fileCount > 0, modifier = Modifier.testTag("studio_github_push")) {
                        Text("Отправить")
                    }
                    OutlinedButton(onClick = { viewModel.refreshStudioRuns() }, enabled = !state.busy, modifier = Modifier.testTag("studio_github_runs")) {
                        Text("Сборки")
                    }
                    OutlinedButton(onClick = { viewModel.proposeStudioCi() }, modifier = Modifier.testTag("studio_github_ci")) {
                        Text("CI")
                    }
                }
            }
            state.message?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
            }
            state.lastCommitUrl?.takeIf { it.startsWith("https://github.com/") }?.let { url ->
                TextButton(onClick = { open(url) }) { Text("Открыть коммит") }
            }
            if (state.runs.isNotEmpty()) {
                HorizontalDivider()
                state.runs.forEach { run ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        Text(
                            "${run.statusLabel} · ${run.name} · ${run.headSha}",
                            color = when {
                                run.isFailed -> MaterialTheme.colorScheme.error
                                run.conclusion == "success" -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.onSurface
                            },
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(run.createdAt.replace('T', ' ').removeSuffix("Z"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = { open(run.htmlUrl) }) { Text("Открыть") }
                            if (run.isFailed) {
                                TextButton(onClick = { viewModel.analyzeStudioRun(run.id) }, modifier = Modifier.testTag("studio_run_analyze_${run.id}")) {
                                    Text("Разобрать ошибку")
                                }
                                TextButton(onClick = { viewModel.rerunStudioRun(run.id) }) { Text("Перезапустить") }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPush) {
        var message by rememberSaveable { mutableStateOf("Обновление из My AI Developer Studio") }
        AlertDialog(
            onDismissRequest = { showPush = false },
            title = { Text("Отправить в $linkedRepo?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Все $fileCount файл(ов) проекта уйдут одним коммитом в ветку $linkedBranch. Файлы с теми же путями в репозитории заменятся, остальные останутся.")
                    OutlinedTextField(value = message, onValueChange = { message = it }, label = { Text("Описание коммита") }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.pushStudioToGitHub(message); showPush = false }, modifier = Modifier.testTag("studio_github_push_confirm")) {
                    Text("Отправить")
                }
            },
            dismissButton = { TextButton(onClick = { showPush = false }) { Text("Отмена") } }
        )
    }

    if (showCreate) {
        var name by rememberSaveable { mutableStateOf(ProjectPaths.slug(projectName)) }
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("Новый приватный репозиторий") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Репозиторий будет приватным, его видите только вы.")
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it.trim() },
                        label = { Text("Имя: латиница, цифры, . _ -") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = com.example.studio.GitHubParsing.isValidNewRepoName(name),
                    onClick = { viewModel.createStudioRepo(name); showCreate = false }
                ) { Text("Создать") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Отмена") } }
        )
    }

    if (showRepos) {
        AlertDialog(
            onDismissRequest = { showRepos = false },
            title = { Text("Мои репозитории") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (state.repos.isEmpty()) Text(if (state.busy) "Загружаю…" else "Список пуст")
                    state.repos.take(30).forEach { repo ->
                        Text(
                            (if (repo.isPrivate) "🔒 " else "") + repo.fullName,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    repoInput = repo.fullName
                                    branchInput = repo.defaultBranch
                                    showRepos = false
                                }
                                .padding(vertical = 6.dp)
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showRepos = false }) { Text("Закрыть") } }
        )
    }
}

/** Токен GitHub в Настройках. Хранится зашифрованным, наружу не показывается. */
@Composable
fun GitHubTokenSettings(viewModel: MainViewModel, hasToken: Boolean, masked: String) {
    val status by viewModel.gitHubTokenStatus.collectAsStateWithLifecycle()
    var token by rememberSaveable { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            if (hasToken) "Токен сохранён: $masked" else "Токен не добавлен",
            style = MaterialTheme.typography.bodyMedium
        )
        Text(
            "Создайте fine-grained токен на github.com → Settings → Developer settings → Personal access tokens. " +
                "Выберите только нужные репозитории и права Contents, Actions и Workflows: чтение и запись.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
            value = token,
            onValueChange = { token = it.trim() },
            label = { Text(if (hasToken) "Новый токен" else "Токен") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
            modifier = Modifier.fillMaxWidth().testTag("github_token_input")
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { viewModel.saveGitHubToken(token); token = "" }, enabled = token.isNotBlank(), modifier = Modifier.testTag("github_token_save")) {
                Text("Сохранить")
            }
            OutlinedButton(onClick = { viewModel.testGitHubToken(token) }, enabled = token.isNotBlank() || hasToken) { Text("Проверить") }
            if (hasToken) OutlinedButton(onClick = { viewModel.saveGitHubToken("") }) { Text("Удалить") }
        }
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary) }
    }
}
