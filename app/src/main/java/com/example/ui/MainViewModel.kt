package com.example.ui

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.MyAiApp
import com.example.agent.AgentTriggerParser
import com.example.agent.AutonomyLevel
import com.example.agent.AutomationSuggestion
import com.example.ai.AiRequest
import com.example.ai.AiStreamEvent
import com.example.ai.AiEngineFactory
import com.example.ai.AnthropicClaudeEngine
import com.example.ai.CustomCloudProviderEngine
import com.example.ai.GeminiApiEngine
import com.example.ai.FirebaseGeminiEngine
import com.example.ai.NetworkMonitor
import com.example.ai.OfflineRuleBasedEngine
import com.example.ai.SearchResult
import com.example.ai.SecureSearchClient
import com.example.data.local.AgentLogEntity
import com.example.data.local.AgentMessageEntity
import com.example.data.local.AgentStepEntity
import com.example.data.local.AgentTaskEntity
import com.example.data.local.ConversationEntity
import com.example.data.local.LearningExperienceEntity
import com.example.data.local.MemoryFactEntity
import com.example.data.local.MemoryScope
import com.example.data.local.MessageEntity
import com.example.data.local.ReminderEntity
import com.example.data.local.SkillEntity
import com.example.data.local.VerificationReportEntity
import com.example.orchestrator.ResourceSnapshot
import com.example.data.model.ActionKind
import com.example.data.model.ChatAttachment
import com.example.data.model.ChatJsonCodec
import com.example.data.model.PendingAction
import com.example.data.model.WebSearchSource
import com.example.data.settings.AiProviderType
import com.example.data.settings.AppLanguage
import com.example.data.settings.AppSettings
import com.example.data.settings.ThemeMode
import com.example.reminders.ReminderReceiver
import com.example.system.AttachmentReader
import com.example.system.DeviceActions
import com.example.system.DeviceMonitor
import com.example.system.DeviceSnapshot
import com.example.voice.SpeechState
import com.example.voice.TtsState
import com.example.voice.VoiceManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "MainViewModel"
private const val RECENT_LOG_LIMIT = 8
private const val JOURNAL_LOG_LIMIT = 200
private val VOICE_STOP_WORDS = listOf("стоп", "хватит", "закончим", "конец диалога")

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as MyAiApp
    private val repo = app.assistantRepository
    val settingsRepo = app.settingsRepository
    private val scheduler = app.reminderScheduler
    private val voiceManager = VoiceManager(application)
    private val agentExecutor = app.taskExecutor
    private val agentWorkScheduler = app.agentWorkScheduler
    private val skillsManager = app.skillsManager
    private val memoryManager = app.memoryManager
    private val resourceManager = app.resourceManager
    private val aiOrchestrator = app.aiOrchestrator

    private val offlineEngine = OfflineRuleBasedEngine()
    private val customCloudEngine = CustomCloudProviderEngine(settingsRepo)
    private val engineFactory = AiEngineFactory(application, settingsRepo)
    private val searchClient = SecureSearchClient(settingsRepo)
    private val geminiEngine by lazy {
        FirebaseGeminiEngine(application) {
            settings.value.geminiPrimaryModel
        }
    }

    val settings: StateFlow<AppSettings> = settingsRepo.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AppSettings()
    )

    val conversations: StateFlow<List<ConversationEntity>> = repo.conversations.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    val approvedMemory: StateFlow<List<MemoryFactEntity>> = repo.approvedMemory.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    val pendingMemory: StateFlow<List<MemoryFactEntity>> = repo.pendingMemory.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    val reminders: StateFlow<List<ReminderEntity>> = repo.reminders.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    val activeAgentTasks: StateFlow<List<AgentTaskEntity>> = agentExecutor.activeTasksFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    val historyAgentTasks: StateFlow<List<AgentTaskEntity>> = agentExecutor.historyTasksFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    val skills: StateFlow<List<SkillEntity>> = skillsManager.skillsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    val learningExperiences: StateFlow<List<LearningExperienceEntity>> = memoryManager.experiencesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    private val _selectedAgentTaskId = MutableStateFlow<Long?>(null)
    val selectedAgentTaskId: StateFlow<Long?> = _selectedAgentTaskId.asStateFlow()

    val selectedTaskSteps: StateFlow<List<AgentStepEntity>> = _selectedAgentTaskId
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else agentExecutor.observeSteps(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val selectedTaskLogs: StateFlow<List<AgentLogEntity>> = _selectedAgentTaskId
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else agentExecutor.observeLogs(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val selectedTaskMessages: StateFlow<List<AgentMessageEntity>> = _selectedAgentTaskId
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else aiOrchestrator.observeMessages(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val selectedTaskVerification: StateFlow<VerificationReportEntity?> = _selectedAgentTaskId
        .flatMapLatest { id -> if (id == null) flowOf(null) else aiOrchestrator.observeLatestVerification(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val resourceSnapshot: StateFlow<ResourceSnapshot> = resourceManager
        .observeTodaySnapshot(settingsRepo.settingsFlow)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ResourceSnapshot())

    val recentAgentLogs: StateFlow<List<AgentLogEntity>> = app.database.agentLogDao()
        .observeRecent(RECENT_LOG_LIMIT)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val journalLogs: StateFlow<List<AgentLogEntity>> = app.database.agentLogDao()
        .observeRecent(JOURNAL_LOG_LIMIT)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // ---------- Developer Studio ----------
    val devProjects: StateFlow<List<com.example.data.local.DevProjectEntity>> = app.devStudioRepository
        .observeProjects()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _studioProjectId = MutableStateFlow<Long?>(null)
    val studioProjectId: StateFlow<Long?> = _studioProjectId.asStateFlow()

    val studioFiles: StateFlow<List<com.example.data.local.DevFileEntity>> = _studioProjectId
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else app.devStudioRepository.observeFiles(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _studioArchitect = MutableStateFlow<StudioArchitectState>(StudioArchitectState.Idle)
    val studioArchitect: StateFlow<StudioArchitectState> = _studioArchitect.asStateFlow()

    private val _studioNotice = MutableStateFlow<String?>(null)
    val studioNotice: StateFlow<String?> = _studioNotice.asStateFlow()

    fun openStudioProject(id: Long?) {
        _studioProjectId.value = id
        _studioArchitect.value = StudioArchitectState.Idle
    }

    fun clearStudioNotice() { _studioNotice.value = null }

    fun createStudioProject(name: String, template: com.example.studio.ProjectTemplate) = viewModelScope.launch {
        val id = app.devStudioRepository.createProject(name, template)
        _studioProjectId.value = id
        logStudio("Создан проект «${name.ifBlank { template.title }}» (${template.title})")
    }

    fun deleteStudioProject(id: Long) = viewModelScope.launch {
        val name = app.devStudioRepository.getProject(id)?.name.orEmpty()
        app.devStudioRepository.deleteProject(id)
        if (_studioProjectId.value == id) _studioProjectId.value = null
        logStudio("Удалён проект «$name»")
    }

    fun saveStudioFile(path: String, content: String) = viewModelScope.launch {
        val projectId = _studioProjectId.value ?: return@launch
        app.devStudioRepository.saveFile(projectId, path, content)
            .onSuccess { isNew -> _studioNotice.value = if (isNew) "Файл создан" else "Сохранено" }
            .onFailure { _studioNotice.value = it.message }
    }

    fun deleteStudioFile(path: String) = viewModelScope.launch {
        val projectId = _studioProjectId.value ?: return@launch
        app.devStudioRepository.deleteFile(projectId, path)
        _studioNotice.value = "Файл $path удалён"
    }

    /** AI-архитектор: предлагает файлы. Ничего не записывается до «Применить». */
    fun runStudioArchitect(request: String, focusPath: String? = null) = viewModelScope.launch {
        val projectId = _studioProjectId.value ?: return@launch
        if (request.isBlank()) return@launch
        val project = app.devStudioRepository.getProject(projectId) ?: return@launch
        _studioArchitect.value = StudioArchitectState.Working
        val files = app.devStudioRepository.getFiles(projectId)
        val context = com.example.studio.ArchitectPrompts.projectContext(project.name, project.template, files)
        val userPrompt = buildString {
            append(context)
            if (focusPath != null) append("\nРабота с файлом: $focusPath\n")
            append("\nЗадача: ").append(request.trim())
        }
        val outcome = app.aiOrchestrator.generateOnce(
            role = com.example.orchestrator.AgentRole.CODING,
            systemPrompt = com.example.studio.ArchitectPrompts.SYSTEM,
            userPrompt = userPrompt,
            complexity = com.example.orchestrator.TaskComplexity.COMPLEX
        )
        if (!outcome.success) {
            _studioArchitect.value = StudioArchitectState.Failed(outcome.errorMessage ?: "Модель не ответила")
            return@launch
        }
        if (outcome.providerName == com.example.data.settings.AiProviderType.OFFLINE_LOCAL.key) {
            _studioArchitect.value = StudioArchitectState.Failed(
                "Для AI-архитектора нужна облачная модель и интернет. Офлайн-режим код не пишет."
            )
            return@launch
        }
        val parsed = com.example.studio.ArchitectParser.parse(outcome.text)
        if (parsed.files.isEmpty()) {
            _studioArchitect.value = StudioArchitectState.Failed(
                "Модель ответила без файлов в нужном формате. Её ответ: " + outcome.text.take(400)
            )
            return@launch
        }
        val existing = files.associateBy { it.path }
        _studioArchitect.value = StudioArchitectState.Proposal(
            summary = parsed.summary,
            files = parsed.files.map { f ->
                StudioProposedFile(f.path, f.content, existing[f.path]?.content)
            },
            rejectedPaths = parsed.rejectedPaths,
            modelName = outcome.modelName
        )
        logStudio("AI-архитектор (${outcome.modelName}) предложил ${parsed.files.size} файл(ов) для «${project.name}»")
    }

    fun applyStudioProposal() = viewModelScope.launch {
        val projectId = _studioProjectId.value ?: return@launch
        val proposal = _studioArchitect.value as? StudioArchitectState.Proposal ?: return@launch
        val result = app.devStudioRepository.applyFiles(
            projectId,
            proposal.files.map { com.example.studio.StudioFile(it.path, it.content) }
        )
        _studioArchitect.value = StudioArchitectState.Idle
        _studioNotice.value = "Применено: новых ${result.created}, изменено ${result.updated}"
        logStudio("Применены файлы архитектора: новых ${result.created}, изменено ${result.updated}")
    }

    fun dismissStudioProposal() { _studioArchitect.value = StudioArchitectState.Idle }

    fun exportStudioProject(uri: Uri) = viewModelScope.launch {
        val projectId = _studioProjectId.value ?: return@launch
        val project = app.devStudioRepository.getProject(projectId) ?: return@launch
        val files = app.devStudioRepository.getFiles(projectId)
        val ok = runCatching {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                app.contentResolver.openOutputStream(uri)?.use {
                    com.example.studio.ProjectZip.write(project.name, files, it)
                } ?: error("Не удалось открыть файл")
            }
        }
        _studioNotice.value = ok.fold(
            onSuccess = { "Архив сохранён: ${files.size} файл(ов)" },
            onFailure = { "Архив не сохранён: ${it.message}" }
        )
    }

    // ---------- Безопасность, диагностика, резервные копии ----------
    private val _diagnostics = MutableStateFlow<List<com.example.system.Diagnostics.Check>>(emptyList())
    val diagnostics: StateFlow<List<com.example.system.Diagnostics.Check>> = _diagnostics.asStateFlow()

    private val _securityNotice = MutableStateFlow<String?>(null)
    val securityNotice: StateFlow<String?> = _securityNotice.asStateFlow()
    fun clearSecurityNotice() { _securityNotice.value = null }

    fun runDiagnostics() = viewModelScope.launch {
        val settings = settingsRepo.getSnapshot()
        _diagnostics.value = withContext(Dispatchers.IO) {
            com.example.system.Diagnostics.run(app, app.database, settings, NetworkMonitor.isOnline(app))
        }
    }

    fun diagnosticsReport(): String {
        val version = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull() ?: "?"
        return com.example.system.Diagnostics.report(_diagnostics.value, version)
    }

    fun setAppLock(enabled: Boolean) = viewModelScope.launch { settingsRepo.setAppLock(enabled) }
    fun setSecureScreen(enabled: Boolean) = viewModelScope.launch { settingsRepo.setSecureScreen(enabled) }

    fun exportBackup(uri: Uri, password: String) = viewModelScope.launch {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val json = com.example.system.Backup.toJson(com.example.system.Backup.collect(app.database))
                val out = if (password.isNotEmpty()) com.example.system.Backup.encrypt(json, password.toCharArray()) else json
                app.contentResolver.openOutputStream(uri)?.use { it.write(out.toByteArray(Charsets.UTF_8)) } ?: error("Не удалось открыть файл")
            }
        }
        _securityNotice.value = result.fold(
            onSuccess = { if (password.isNotEmpty()) "Копия сохранена и зашифрована паролем" else "Копия сохранена без пароля" },
            onFailure = { "Копия не сохранена: ${it.message}" }
        )
    }

    fun importBackup(uri: Uri, password: String) = viewModelScope.launch {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val text = app.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: error("Не удалось открыть файл")
                require(text.length < 50_000_000) { "Файл слишком большой" }
                val json = if (com.example.system.Backup.isEncrypted(text)) {
                    require(password.isNotEmpty()) { "Копия зашифрована: введите пароль" }
                    com.example.system.Backup.decrypt(text, password.toCharArray())
                } else text
                com.example.system.Backup.restore(app.database, com.example.system.Backup.parse(json))
            }
        }
        result.onSuccess { (r, reminders) -> reminders.forEach { app.reminderScheduler.schedule(it) } }
        _securityNotice.value = result.fold(
            onSuccess = { (r, _) ->
                "Восстановлено: памяти ${r.memory}, напоминаний ${r.reminders}, проектов ${r.projects}, сценариев ${r.automations} (выключены)." +
                    if (r.skipped > 0) " Пропущено повторов и устаревших: ${r.skipped}." else ""
            },
            onFailure = { "Не восстановлено: ${it.message}" }
        )
    }

    // ---------- Автоматизации и модули ----------
    val automations: StateFlow<List<com.example.data.local.AutomationEntity>> = app.database.automationDao()
        .observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _automationNotice = MutableStateFlow<String?>(null)
    val automationNotice: StateFlow<String?> = _automationNotice.asStateFlow()

    fun clearAutomationNotice() { _automationNotice.value = null }

    fun createAutomation(
        name: String,
        trigger: com.example.automation.AutomationTrigger,
        triggerParam: String,
        action: com.example.automation.AutomationAction,
        actionParam: String
    ) = viewModelScope.launch {
        val error = com.example.automation.AutomationRules.validate(name, trigger, triggerParam, action, actionParam)
        if (error != null) {
            _automationNotice.value = error
            return@launch
        }
        val entity = com.example.data.local.AutomationEntity(
            name = name.trim(),
            triggerType = trigger.key,
            triggerParam = triggerParam.trim(),
            actionType = action.key,
            actionParam = actionParam.trim()
        )
        val id = app.database.automationDao().insert(entity)
        app.automationScheduler.schedule(entity.copy(id = id))
        _automationNotice.value = "Сценарий «${entity.name}» включён"
    }

    fun setAutomationEnabled(id: Long, enabled: Boolean) = viewModelScope.launch {
        val dao = app.database.automationDao()
        val entity = dao.getById(id) ?: return@launch
        val updated = entity.copy(isEnabled = enabled)
        dao.update(updated)
        app.automationScheduler.schedule(updated)
    }

    fun runAutomationNow(id: Long) {
        app.automationScheduler.runNow(id)
        _automationNotice.value = "Запуск отправлен. Результат появится в карточке."
    }

    fun deleteAutomation(id: Long) = viewModelScope.launch {
        app.automationScheduler.cancel(id)
        app.database.automationDao().delete(id)
    }

    fun setPluginEnabled(id: String, enabled: Boolean) = viewModelScope.launch {
        app.settingsRepository.setPluginEnabled(id, enabled)
        if (id == com.example.plugins.Plugins.AUTOMATIONS) {
            app.database.automationDao().getAll().forEach { a ->
                if (enabled) app.automationScheduler.schedule(a) else app.automationScheduler.cancel(a.id)
            }
        }
    }

    // ---------- GitHub для Developer Studio ----------
    private val _studioGitHub = MutableStateFlow(StudioGitHubState())
    val studioGitHub: StateFlow<StudioGitHubState> = _studioGitHub.asStateFlow()

    private val _gitHubTokenStatus = MutableStateFlow<String?>(null)
    val gitHubTokenStatus: StateFlow<String?> = _gitHubTokenStatus.asStateFlow()

    private suspend fun gitHubClient(): com.example.studio.GitHubClient? {
        val token = app.settingsRepository.readDecryptedGitHubToken()
        if (token.isBlank()) {
            _studioGitHub.value = _studioGitHub.value.copy(busy = false, message = "Добавьте токен GitHub в Настройках")
            return null
        }
        return com.example.studio.GitHubClient(token)
    }

    private fun gitHubWork(label: String, block: suspend (com.example.studio.GitHubClient) -> String?) = viewModelScope.launch {
        val client = gitHubClient() ?: return@launch
        _studioGitHub.value = _studioGitHub.value.copy(busy = true, message = label)
        val result = runCatching {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { block(client) }
        }
        _studioGitHub.value = _studioGitHub.value.copy(
            busy = false,
            message = result.fold(onSuccess = { it }, onFailure = { "Ошибка: ${it.message}" })
        )
    }

    fun saveGitHubToken(token: String) = viewModelScope.launch {
        val ok = app.settingsRepository.saveGitHubToken(token)
        _gitHubTokenStatus.value = when {
            !ok -> "Не удалось зашифровать токен"
            token.isBlank() -> "Токен удалён"
            else -> "Токен сохранён"
        }
    }

    fun testGitHubToken(typedToken: String) = viewModelScope.launch {
        _gitHubTokenStatus.value = "Проверяю…"
        val token = typedToken.trim().ifBlank { app.settingsRepository.readDecryptedGitHubToken() }
        if (token.isBlank()) {
            _gitHubTokenStatus.value = "Введите токен"
            return@launch
        }
        val result = runCatching {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.example.studio.GitHubClient(token).login() }
        }
        _gitHubTokenStatus.value = result.fold({ "Подключено как $it" }, { "Ошибка: ${it.message}" })
    }

    fun loadStudioRepos() = gitHubWork("Загружаю репозитории…") { client ->
        val repos = client.listRepos()
        _studioGitHub.value = _studioGitHub.value.copy(repos = repos)
        if (repos.isEmpty()) "Репозиториев нет" else null
    }

    fun linkStudioRepo(repo: String, branch: String) = viewModelScope.launch {
        val projectId = _studioProjectId.value ?: return@launch
        val cleanRepo = repo.trim()
        val cleanBranch = branch.trim().ifBlank { "main" }
        if (!com.example.studio.GitHubParsing.isValidFullName(cleanRepo) || !com.example.studio.GitHubParsing.isValidBranch(cleanBranch)) {
            _studioGitHub.value = _studioGitHub.value.copy(message = "Репозиторий в виде владелец/имя, ветка латиницей")
            return@launch
        }
        app.devStudioRepository.linkGitHub(projectId, cleanRepo, cleanBranch)
        _studioGitHub.value = _studioGitHub.value.copy(message = "Проект связан с $cleanRepo ($cleanBranch)", runs = emptyList())
    }

    fun createStudioRepo(name: String) {
        val projectId = _studioProjectId.value ?: return
        gitHubWork("Создаю приватный репозиторий…") { client ->
            val project = app.devStudioRepository.getProject(projectId)
            val repo = client.createPrivateRepo(name, project?.description?.ifBlank { project.name }.orEmpty())
            app.devStudioRepository.linkGitHub(projectId, repo.fullName, repo.defaultBranch)
            "Создан приватный репозиторий ${repo.fullName}"
        }
    }

    fun pushStudioToGitHub(commitMessage: String) {
        val projectId = _studioProjectId.value ?: return
        gitHubWork("Отправляю файлы в GitHub…") { client ->
            val project = app.devStudioRepository.getProject(projectId) ?: error("Проект не найден")
            require(project.githubRepo.isNotBlank()) { "Сначала свяжите проект с репозиторием" }
            val files = app.devStudioRepository.getFiles(projectId)
            val result = client.pushFiles(
                project.githubRepo,
                project.githubBranch,
                files,
                commitMessage.trim().ifBlank { "My AI Developer Studio: обновление проекта" }
            )
            logStudio("Отправлено в ${project.githubRepo}: ${result.filesPushed} файл(ов), коммит ${result.commitSha.take(7)}")
            _studioGitHub.value = _studioGitHub.value.copy(lastCommitUrl = result.commitUrl)
            "Отправлено ${result.filesPushed} файл(ов) одним коммитом ${result.commitSha.take(7)}"
        }
    }

    fun refreshStudioRuns() {
        val projectId = _studioProjectId.value ?: return
        gitHubWork("Обновляю сборки…") { client ->
            val project = app.devStudioRepository.getProject(projectId) ?: error("Проект не найден")
            require(project.githubRepo.isNotBlank()) { "Проект не связан с репозиторием" }
            val runs = client.listRuns(project.githubRepo, project.githubBranch)
            _studioGitHub.value = _studioGitHub.value.copy(runs = runs)
            if (runs.isEmpty()) "Сборок пока нет. Добавьте CI и отправьте проект." else null
        }
    }

    fun rerunStudioRun(runId: Long) {
        val projectId = _studioProjectId.value ?: return
        gitHubWork("Перезапускаю упавшие задачи…") { client ->
            val project = app.devStudioRepository.getProject(projectId) ?: error("Проект не найден")
            client.rerunFailed(project.githubRepo, runId)
            "Перезапуск отправлен. Обновите список через минуту."
        }
    }

    /** AI разбирает лог упавшей сборки и предлагает исправление файлами. */
    fun analyzeStudioRun(runId: Long) {
        val projectId = _studioProjectId.value ?: return
        gitHubWork("Читаю лог сборки…") { client ->
            val project = app.devStudioRepository.getProject(projectId) ?: error("Проект не найден")
            val (steps, excerpt) = client.failureReport(project.githubRepo, runId)
            if (excerpt.isBlank() && steps.isEmpty()) return@gitHubWork "GitHub не отдал лог этой сборки"
            val request = buildString {
                append("Сборка GitHub Actions упала. Найди причину и исправь файлы проекта.\n")
                if (steps.isNotEmpty()) append("Упавшие шаги: ${steps.joinToString()}\n")
                append("Выдержка из лога:\n").append(excerpt)
            }
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { runStudioArchitect(request) }
            "Лог передан AI-архитектору. Исправление появится в карточке архитектора."
        }
    }

    /** Предлагает файл CI для шаблона проекта. Применяется кнопкой, как и файлы архитектора. */
    fun proposeStudioCi() = viewModelScope.launch {
        val projectId = _studioProjectId.value ?: return@launch
        val project = app.devStudioRepository.getProject(projectId) ?: return@launch
        val template = com.example.studio.ProjectTemplate.fromKey(project.template)
        val existing = app.devStudioRepository.getFiles(projectId).firstOrNull { it.path == com.example.studio.CiWorkflows.PATH }
        _studioArchitect.value = StudioArchitectState.Proposal(
            summary = "Файл GitHub Actions для шаблона «${template.title}». Сборка запускается при каждой отправке в GitHub.",
            files = listOf(
                StudioProposedFile(com.example.studio.CiWorkflows.PATH, com.example.studio.CiWorkflows.forTemplate(template), existing?.content)
            ),
            rejectedPaths = emptyList(),
            modelName = "шаблон"
        )
    }

    fun clearStudioGitHubMessage() { _studioGitHub.value = _studioGitHub.value.copy(message = null) }

    // Журнал агентов привязан к задачам, поэтому действия студии пишутся в системный лог.
    private fun logStudio(message: String) {
        android.util.Log.i("DevStudio", message)
    }

    private val _deviceSnapshot = MutableStateFlow(DeviceSnapshot())
    val deviceSnapshot: StateFlow<DeviceSnapshot> = _deviceSnapshot.asStateFlow()

    private val _automationSuggestions = MutableStateFlow<List<AutomationSuggestion>>(emptyList())
    val automationSuggestions: StateFlow<List<AutomationSuggestion>> = _automationSuggestions.asStateFlow()

    val ttsState: StateFlow<TtsState> = voiceManager.ttsState
    val speechState: StateFlow<SpeechState> = voiceManager.speechState

    private val _activeConversationId = MutableStateFlow<Long?>(null)
    val activeConversationId: StateFlow<Long?> = _activeConversationId.asStateFlow()

    val messages: StateFlow<List<MessageEntity>> = _activeConversationId
        .flatMapLatest { id ->
            if (id == null) flowOf(emptyList()) else repo.observeMessages(id)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    private val _composerText = MutableStateFlow("")
    val composerText: StateFlow<String> = _composerText.asStateFlow()

    private val _stagedAttachments = MutableStateFlow<List<ChatAttachment>>(emptyList())
    val stagedAttachments: StateFlow<List<ChatAttachment>> = _stagedAttachments.asStateFlow()

    // Объявлено до init: его читают наблюдатели голосового диалога
    private val _voiceDialogActive = MutableStateFlow(false)
    val voiceDialogActive: StateFlow<Boolean> = _voiceDialogActive.asStateFlow()

    private val _isGenerating = MutableStateFlow(false)
    val isGenerating: StateFlow<Boolean> = _isGenerating.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val _customTestStatus = MutableStateFlow<String?>(null)
    val customTestStatus: StateFlow<String?> = _customTestStatus.asStateFlow()

    private val _isTestingCustomProvider = MutableStateFlow(false)
    val isTestingCustomProvider: StateFlow<Boolean> = _isTestingCustomProvider.asStateFlow()

    private val _isOnline = MutableStateFlow(NetworkMonitor.isOnline(application))
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    private var generationJob: Job? = null

    init {
        viewModelScope.launch {
            // Голосовой диалог: когда озвучка ответа закончилась, снова слушаем
            var wasSpeaking = false
            voiceManager.ttsState.collect { state ->
                if (wasSpeaking && !state.isSpeaking && _voiceDialogActive.value && !_isGenerating.value) {
                    listenForVoiceDialogTurn()
                }
                wasSpeaking = state.isSpeaking
            }
        }
        viewModelScope.launch {
            // Ошибка распознавания (тишина, нет сети) завершает голосовой диалог, чтобы он не крутился вхолостую
            voiceManager.speechState.collect { state ->
                if (_voiceDialogActive.value && !state.isListening && state.errorMessage != null) {
                    _voiceDialogActive.value = false
                }
            }
        }
        viewModelScope.launch {
            skillsManager.ensureDefaultSkillsSeeded()
            refreshAutomationSuggestions()
        }
        viewModelScope.launch {
            // Select most recent conversation if one exists, otherwise keep null for clean welcome orb.
            conversations.collect { list ->
                if (_activeConversationId.value == null && list.isNotEmpty() && !hasUserClearedChat) {
                    _activeConversationId.value = list.first().id
                }
            }
        }
        viewModelScope.launch {
            historyAgentTasks.collect {
                refreshAutomationSuggestions()
            }
        }
    }

    private var hasUserClearedChat = false

    fun refreshConnectivity() {
        _isOnline.value = NetworkMonitor.isOnline(app)
    }

    fun updateComposerText(value: String) {
        _composerText.value = value
    }

    fun clearSnackbar() {
        _snackbarMessage.value = null
    }

    fun showMessage(msg: String) {
        _snackbarMessage.value = msg
    }

    fun startNewConversation() {
        stopGeneration()
        voiceManager.stopSpeaking()
        hasUserClearedChat = true
        _activeConversationId.value = null
        _stagedAttachments.value = emptyList()
        _composerText.value = ""
    }

    fun selectConversation(id: Long) {
        stopGeneration()
        hasUserClearedChat = false
        _activeConversationId.value = id
    }

    fun renameConversation(id: Long, title: String) {
        viewModelScope.launch {
            repo.renameConversation(id, title)
            _snackbarMessage.value = "Диалог переименован"
        }
    }

    fun deleteConversation(id: Long) {
        viewModelScope.launch {
            repo.deleteConversation(id)
            if (_activeConversationId.value == id) {
                hasUserClearedChat = true
                _activeConversationId.value = null
            }
            _snackbarMessage.value = "Диалог удалён"
        }
    }

    fun attachFromUri(uri: Uri, forceImage: Boolean = false) {
        viewModelScope.launch {
            val attachment = withContext(Dispatchers.IO) {
                AttachmentReader.readMetadata(app, uri, forceImage)
            }
            _stagedAttachments.value = (_stagedAttachments.value + attachment).take(5)
        }
    }

    /** Отправляет готовую команду вместе с прикреплёнными файлами. */
    fun sendAttachmentPrompt(prompt: String) {
        if (_stagedAttachments.value.isEmpty()) return
        _composerText.value = prompt
        sendMessage()
    }

    fun removeStagedAttachment(uriString: String) {
        _stagedAttachments.value = _stagedAttachments.value.filterNot { it.uriString == uriString }
    }

    fun sendMessage(overridePrompt: String? = null, forceOfflineOnce: Boolean = false) {
        val text = (overridePrompt ?: _composerText.value).trim()
        val attachments = if (overridePrompt == null) _stagedAttachments.value else emptyList()
        if (text.isBlank() && attachments.isEmpty()) return
        if (_isGenerating.value) return

        val effectivePrompt = text.ifBlank { "Проанализируй прикреплённые вложения." }
        if (overridePrompt == null) {
            _composerText.value = ""
            _stagedAttachments.value = emptyList()
        }

        // Route explicit autonomous triggers or complex multi-step requests to the Central Brain (AIOrchestrator)
        val shouldOrchestrate = overridePrompt == null && attachments.isEmpty() &&
            aiOrchestrator.shouldOrchestrateFromConversation(effectivePrompt)
        if (shouldOrchestrate) {
            val agentGoal = AgentTriggerParser.extractGoalOrNull(effectivePrompt) ?: effectivePrompt
            viewModelScope.launch {
                val convId = _activeConversationId.value ?: run {
                    val newId = repo.createConversation(agentGoal.take(40))
                    hasUserClearedChat = false
                    _activeConversationId.value = newId
                    newId
                }
                repo.insertMessage(convId, "user", effectivePrompt)
                val routing = aiOrchestrator.classifyAndRoute(agentGoal)
                val level = settings.value.defaultAutonomyLevel
                val taskId = aiOrchestrator.createOrchestratedTask(agentGoal, source = "chat", autonomyLevel = level)
                _selectedAgentTaskId.value = taskId
                agentWorkScheduler.enqueueTaskNow(taskId)
                repo.insertMessage(
                    conversationId = convId,
                    role = "assistant",
                    content = "Центральный координатор принял задачу: **«$agentGoal»**.\n\n" +
                        "Маршрут: **${routing.category.titleRu}** (${routing.complexity.titleRu}) · модель **`${routing.primaryModel}`**.\n" +
                        "Команда агентов: **${routing.assignedAgents.joinToString(" → ") { it.shortLabel }}**.\n\n" +
                        "Отслеживать обмен сообщениями между агентами, самопроверку и подтверждать действия можно во вкладке **«Агент»**.",
                    providerLabel = "AI Orchestrator · Задача #$taskId"
                )
            }
            return
        }

        generationJob?.cancel()
        generationJob = viewModelScope.launch {
            _isGenerating.value = true
            try {
                refreshConnectivity()
                val currentSettings = settingsRepo.getSnapshot()
                val convId = _activeConversationId.value ?: run {
                    val title = effectivePrompt.take(42).let {
                        if (effectivePrompt.length > 42) "$it…" else it
                    }
                    val newId = repo.createConversation(title)
                    hasUserClearedChat = false
                    _activeConversationId.value = newId
                    newId
                }

                val historyBefore = repo.getMessagesOnce(convId)
                repo.insertMessage(
                    conversationId = convId,
                    role = "user",
                    content = effectivePrompt,
                    attachments = attachments
                )

                val assistantMsgId = repo.insertMessage(
                    conversationId = convId,
                    role = "assistant",
                    content = "",
                    providerLabel = "Подготовка…"
                )

                // Optional secure web search backend step
                var searchSources: List<WebSearchSource> = emptyList()
                val shouldOffline = forceOfflineOnce ||
                    currentSettings.offlineModeForced ||
                    currentSettings.providerType == AiProviderType.OFFLINE_LOCAL ||
                    !_isOnline.value

                if (!shouldOffline && currentSettings.searchEnabled) {
                    repo.updateMessageContent(assistantMsgId, "Выполняю веб-поиск через защищённый бэкенд…", false, "Веб-поиск")
                    when (val result = searchClient.search(effectivePrompt, currentSettings.language.code)) {
                        is SearchResult.Success -> {
                            searchSources = result.sources
                            repo.updateMessageSources(assistantMsgId, searchSources)
                        }
                        is SearchResult.NotConfigured -> {
                            _snackbarMessage.value = result.message
                        }
                        is SearchResult.Error -> {
                            _snackbarMessage.value = result.message
                        }
                    }
                }

                val activeMemory = if (currentSettings.useMemoryInPrompts) {
                    repo.getActiveMemoryFactsOnce()
                } else emptyList()
                val activeReminders = repo.getActiveRemindersOnce()

                val aiRequest = AiRequest(
                    userPrompt = effectivePrompt,
                    history = historyBefore,
                    attachments = attachments,
                    memoryFacts = activeMemory,
                    searchSources = searchSources,
                    systemLanguageCode = currentSettings.language.code,
                    activeReminders = activeReminders
                )

                val engine = when {
                    shouldOffline -> offlineEngine
                    currentSettings.providerType == AiProviderType.CUSTOM_OPENAI_COMPATIBLE -> customCloudEngine
                    currentSettings.providerType == AiProviderType.GEMINI_API ||
                        currentSettings.providerType == AiProviderType.ANTHROPIC_CLAUDE -> engineFactory.engineFor(currentSettings.providerType)
                    com.example.ai.FirebaseStatus.isConfigured(app) -> geminiEngine
                    // Firebase в сборке нет: берём модель по ключу, если она есть, иначе объясняем, что сделать
                    currentSettings.hasGeminiApiKey -> engineFactory.engineFor(AiProviderType.GEMINI_API)
                    currentSettings.hasAnthropicApiKey -> engineFactory.engineFor(AiProviderType.ANTHROPIC_CLAUDE)
                    currentSettings.customEndpointUrl.isNotBlank() && currentSettings.hasCustomApiKey -> customCloudEngine
                    else -> com.example.ai.FirebaseUnavailableEngine()
                }

                if (!forceOfflineOnce && !currentSettings.offlineModeForced &&
                    currentSettings.providerType != AiProviderType.OFFLINE_LOCAL && !_isOnline.value
                ) {
                    _snackbarMessage.value = "Нет интернета — ответ сформирован в офлайн-режиме"
                }

                var finalReply = ""
                engine.streamReply(aiRequest).collect { event ->
                    when (event) {
                        is AiStreamEvent.Delta -> {
                            repo.updateMessageContent(
                                messageId = assistantMsgId,
                                content = event.text,
                                isError = false,
                                providerLabel = event.providerLabel
                            )
                        }
                        is AiStreamEvent.Complete -> {
                            finalReply = event.fullText
                            repo.updateMessageContent(
                                messageId = assistantMsgId,
                                content = event.fullText,
                                isError = false,
                                providerLabel = event.providerLabel
                            )
                            if (event.proposedAction != null &&
                                com.example.plugins.Plugins.isEnabled(settingsRepo.getSnapshot(), com.example.plugins.Plugins.DEVICE_ACTIONS)
                            ) {
                                repo.updateMessagePendingAction(assistantMsgId, event.proposedAction)
                            }
                        }
                        is AiStreamEvent.Error -> {
                            repo.updateMessageContent(
                                messageId = assistantMsgId,
                                content = event.message,
                                isError = true,
                                providerLabel = engine.label
                            )
                        }
                    }
                }

                if (finalReply.isNotBlank() && (currentSettings.autoSpeakReplies || _voiceDialogActive.value)) {
                    voiceManager.speak(
                        text = finalReply,
                        messageId = assistantMsgId,
                        localeTag = currentSettings.ttsLocaleTag,
                        rate = currentSettings.ttsRate,
                        pitch = currentSettings.ttsPitch,
                        voiceName = currentSettings.ttsVoiceName
                    )
                } else if (_voiceDialogActive.value) {
                    // Ответ пустой или ошибка: слушаем дальше, чтобы диалог не обрывался
                    listenForVoiceDialogTurn()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Unexpected chat send error", e)
                _snackbarMessage.value = "Ошибка отправки: ${e.localizedMessage ?: "неизвестно"}"
            } finally {
                _isGenerating.value = false
            }
        }
    }

    fun stopGeneration() {
        generationJob?.cancel()
        generationJob = null
        _isGenerating.value = false
    }

    fun retryFromErrorMessage(errorMsg: MessageEntity) {
        val convId = errorMsg.conversationId
        viewModelScope.launch {
            val all = repo.getMessagesOnce(convId)
            val idx = all.indexOfFirst { it.id == errorMsg.id }
            val previousUser = if (idx > 0) all.take(idx).lastOrNull { it.role == "user" } else null
            repo.deleteMessage(errorMsg.id)
            if (previousUser != null) {
                sendMessage(overridePrompt = previousUser.content)
            }
        }
    }

    fun confirmPendingAction(message: MessageEntity, action: PendingAction) {
        viewModelScope.launch {
            when (action.kind) {
                ActionKind.CREATE_REMINDER -> {
                    val trigger = action.triggerAtMillis ?: (System.currentTimeMillis() + 3_600_000L)
                    val id = repo.insertReminder(
                        ReminderEntity(
                            title = action.payload.ifBlank { action.title },
                            notes = "Создано из чата My AI",
                            triggerAtMillis = trigger
                        )
                    )
                    val reminder = repo.getReminderById(id)
                    if (reminder != null) {
                        val scheduled = scheduler.schedule(reminder)
                        repo.setReminderScheduled(id, scheduled)
                    }
                    _snackbarMessage.value = "Напоминание «${action.title}» сохранено"
                }
                ActionKind.OPEN_APP -> {
                    val res = DeviceActions.launchApp(app, action.payload)
                    _snackbarMessage.value = res.exceptionOrNull()?.localizedMessage
                        ?: "Открываю «${action.title}»"
                }
                ActionKind.OPEN_SETTING -> {
                    val res = DeviceActions.launchSetting(app, action.payload)
                    _snackbarMessage.value = res.exceptionOrNull()?.localizedMessage
                        ?: "Открываю «${action.title}»"
                }
                ActionKind.PROPOSE_MEMORY -> {
                    repo.addMemoryFact(
                        content = action.payload,
                        category = "personal",
                        approved = true,
                        sourceMessageId = message.id
                    )
                    _snackbarMessage.value = "Факт сохранён в долгосрочную память"
                }
                ActionKind.CREATE_NOTE -> {
                    repo.addMemoryFact(
                        content = action.payload,
                        category = "notes",
                        approved = true,
                        sourceMessageId = message.id
                    )
                    _snackbarMessage.value = "Заметка сохранена в разделе «Память»"
                }
                ActionKind.CREATE_CALENDAR_EVENT -> {
                    val start = action.triggerAtMillis ?: (System.currentTimeMillis() + 3_600_000L)
                    val res = DeviceActions.insertCalendarEvent(app, action.payload.ifBlank { action.title }, start)
                    _snackbarMessage.value = res.exceptionOrNull()?.localizedMessage
                        ?: "Открываю календарь: проверьте и сохраните событие"
                }
            }
            repo.updateMessagePendingAction(message.id, action.copy(status = "confirmed"))
        }
    }

    fun cancelPendingAction(message: MessageEntity, action: PendingAction) {
        viewModelScope.launch {
            repo.updateMessagePendingAction(message.id, action.copy(status = "cancelled"))
            _snackbarMessage.value = "Действие отменено"
        }
    }

    fun proposeMemoryFromMessage(message: MessageEntity) {
        viewModelScope.launch {
            val snippet = message.content.trim().take(240)
            if (snippet.isBlank()) return@launch
            repo.addMemoryFact(
                content = snippet,
                category = "other",
                approved = false,
                sourceMessageId = message.id
            )
            _snackbarMessage.value = "Предложено сохранить в память — подтвердите во вкладке «Память»"
        }
    }

    // Memory CRUD
    fun addMemoryFact(content: String, category: String, scope: MemoryScope = MemoryScope.ALL) {
        if (content.isBlank()) return
        viewModelScope.launch {
            repo.addMemoryFact(content, category, approved = true, scope = scope)
            _snackbarMessage.value = "Добавлено в память"
        }
    }

    fun approveMemoryFact(id: Long) {
        viewModelScope.launch {
            repo.approveMemoryFact(id)
            _snackbarMessage.value = "Факт одобрен"
        }
    }

    fun updateMemoryFact(fact: MemoryFactEntity) {
        viewModelScope.launch {
            repo.updateMemoryFact(fact)
            _snackbarMessage.value = "Факт обновлён"
        }
    }

    fun setMemoryEnabled(id: Long, enabled: Boolean) {
        viewModelScope.launch { repo.setMemoryEnabled(id, enabled) }
    }

    fun deleteMemoryFact(id: Long) {
        viewModelScope.launch {
            repo.deleteMemoryFact(id)
            _snackbarMessage.value = "Удалено из памяти"
        }
    }

    // Reminders CRUD
    fun createReminder(title: String, notes: String, triggerAtMillis: Long, repeatDaily: Boolean) {
        if (title.isBlank()) return
        viewModelScope.launch {
            val id = repo.insertReminder(
                ReminderEntity(
                    title = title.trim(),
                    notes = notes.trim(),
                    triggerAtMillis = triggerAtMillis,
                    repeatDaily = repeatDaily
                )
            )
            val entity = repo.getReminderById(id)
            val scheduled = if (entity != null) scheduler.schedule(entity) else false
            repo.setReminderScheduled(id, scheduled)
            _snackbarMessage.value = if (scheduled) "Напоминание запланировано" else "Напоминание сохранено (время уже прошло)"
        }
    }

    fun updateReminder(reminder: ReminderEntity) {
        viewModelScope.launch {
            scheduler.cancel(reminder.id)
            val scheduled = if (!reminder.isDone) scheduler.schedule(reminder) else false
            repo.updateReminder(reminder.copy(isAlarmScheduled = scheduled))
            _snackbarMessage.value = "Напоминание обновлено"
        }
    }

    fun toggleReminderDone(reminder: ReminderEntity) {
        viewModelScope.launch {
            val nextDone = !reminder.isDone
            if (nextDone) {
                scheduler.cancel(reminder.id)
                repo.updateReminder(reminder.copy(isDone = true, isAlarmScheduled = false))
            } else {
                val scheduled = scheduler.schedule(reminder)
                repo.updateReminder(reminder.copy(isDone = false, isAlarmScheduled = scheduled))
            }
        }
    }

    fun deleteReminder(reminder: ReminderEntity) {
        viewModelScope.launch {
            scheduler.cancel(reminder.id)
            repo.deleteReminder(reminder.id)
            _snackbarMessage.value = "Напоминание удалено"
        }
    }

    fun sendTestNotification(): Boolean {
        val sent = ReminderReceiver.showNotification(
            app,
            99991,
            "Тестовое уведомление My AI",
            "Уведомления работают корректно."
        )
        _snackbarMessage.value = if (sent) "Тестовое уведомление отправлено" else "Нет разрешения POST_NOTIFICATIONS"
        return sent
    }

    fun canScheduleExactAlarms(): Boolean = scheduler.canScheduleExactAlarms()

    // Voice & Clipboard
    fun toggleSpeakMessage(messageId: Long, text: String) {
        val current = ttsState.value
        if (current.isSpeaking && current.activeMessageId == messageId) {
            voiceManager.stopSpeaking()
        } else {
            val s = settings.value
            voiceManager.speak(text, messageId, s.ttsLocaleTag, s.ttsRate, s.ttsPitch, s.ttsVoiceName)
        }
    }

    fun testVoicePlayback() {
        val s = settings.value
        val sample = if (s.ttsLocaleTag.startsWith("en")) {
            "Hello! My AI voice output is ready."
        } else {
            "Привет! Голосовой синтез My AI работает отлично."
        }
        voiceManager.speak(sample, -1L, s.ttsLocaleTag, s.ttsRate, s.ttsPitch, s.ttsVoiceName)
    }

    fun stopSpeaking() = voiceManager.stopSpeaking()

    fun startSpeechInput() {
        val locale = settings.value.speechLocaleTag
        voiceManager.startListening(locale) { recognized ->
            val current = _composerText.value
            _composerText.value = if (current.isBlank()) recognized else "$current $recognized"
        }
    }

    fun stopSpeechInput() = voiceManager.stopListening()

    fun clearSpeechError() = voiceManager.clearSpeechError()

    fun copyToClipboard(text: String) {
        val cm = app.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText("My AI", text))
        _snackbarMessage.value = "Скопировано в буфер обмена"
    }

    // Settings updates
    fun setLanguage(lang: AppLanguage) = viewModelScope.launch { settingsRepo.updateLanguage(lang) }
    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { settingsRepo.updateThemeMode(mode) }
    fun setProviderType(type: AiProviderType) = viewModelScope.launch { settingsRepo.updateProviderType(type) }
    fun setGeminiModel(model: String) = viewModelScope.launch { settingsRepo.updateGeminiModel(model) }
    fun setOfflineForced(offline: Boolean) = viewModelScope.launch { settingsRepo.updateOfflineForced(offline) }
    fun setSearchEnabled(enabled: Boolean) = viewModelScope.launch { settingsRepo.updateSearchEnabled(enabled) }

    fun saveCustomProvider(endpoint: String, model: String, newApiKey: String?) {
        viewModelScope.launch {
            settingsRepo.updateCustomProvider(endpoint, model)
            if (newApiKey != null) {
                val ok = settingsRepo.saveCustomApiKey(newApiKey)
                if (!ok) {
                    _snackbarMessage.value = "Не удалось зашифровать ключ через Android Keystore"
                    return@launch
                }
            }
            _snackbarMessage.value = "Настройки облачного провайдера сохранены"
        }
    }

    fun testCustomProviderConnection(endpoint: String, model: String, typedKey: String) {
        viewModelScope.launch {
            _isTestingCustomProvider.value = true
            _customTestStatus.value = null
            val keyToUse = typedKey.ifBlank { settingsRepo.readDecryptedCustomApiKey() }
            val result = customCloudEngine.testConnection(endpoint, model, keyToUse)
            _customTestStatus.value = result.fold(
                onSuccess = { it },
                onFailure = { "Ошибка: ${it.localizedMessage ?: "не удалось подключиться"}" }
            )
            _isTestingCustomProvider.value = false
        }
    }

    /** Сохраняет ключ (если введён) и модель для Gemini API. Пустой ключ "" удаляет сохранённый. */
    fun saveGeminiApi(model: String, newApiKey: String?) = viewModelScope.launch {
        if (model.isNotBlank()) settingsRepo.updateGeminiModel(model)
        if (newApiKey != null) {
            val ok = settingsRepo.saveGeminiApiKey(newApiKey)
            _snackbarMessage.value = when {
                !ok -> "Не удалось зашифровать ключ"
                newApiKey.isBlank() -> "Ключ Gemini API удалён"
                else -> "Ключ Gemini API сохранён"
            }
        } else {
            _snackbarMessage.value = "Настройки Gemini API сохранены"
        }
    }

    /** Сохраняет ключ (если введён) и модель для Claude. Пустой ключ "" удаляет сохранённый. */
    fun saveAnthropic(model: String, newApiKey: String?) = viewModelScope.launch {
        if (model.isNotBlank()) settingsRepo.updateAnthropicModel(model)
        if (newApiKey != null) {
            val ok = settingsRepo.saveAnthropicApiKey(newApiKey)
            _snackbarMessage.value = when {
                !ok -> "Не удалось зашифровать ключ"
                newApiKey.isBlank() -> "Ключ Anthropic удалён"
                else -> "Ключ Anthropic сохранён"
            }
        } else {
            _snackbarMessage.value = "Настройки Claude сохранены"
        }
    }

    private val _keyedTestStatus = MutableStateFlow<Pair<AiProviderType, String>?>(null)
    val keyedTestStatus: StateFlow<Pair<AiProviderType, String>?> = _keyedTestStatus.asStateFlow()

    /** Проверяет ключ: введённый сейчас или сохранённый. */
    fun testKeyedProvider(provider: AiProviderType, model: String, typedKey: String) = viewModelScope.launch {
        _keyedTestStatus.value = provider to "Проверяю…"
        val result = when (provider) {
            AiProviderType.GEMINI_API -> {
                val key = typedKey.ifBlank { settingsRepo.readDecryptedGeminiApiKey() }
                GeminiApiEngine(settingsRepo).testConnection(key, model)
            }
            AiProviderType.ANTHROPIC_CLAUDE -> {
                val key = typedKey.ifBlank { settingsRepo.readDecryptedAnthropicApiKey() }
                AnthropicClaudeEngine(settingsRepo).testConnection(key, model)
            }
            else -> Result.failure(IllegalArgumentException("Проверка не поддерживается"))
        }
        _keyedTestStatus.value = provider to result.fold({ it }, { "Ошибка: ${it.localizedMessage ?: "нет ответа"}" })
    }

    fun saveSearchSettings(enabled: Boolean, backendUrl: String, newBearerToken: String?) {
        viewModelScope.launch {
            settingsRepo.updateSearchSettings(enabled, backendUrl)
            if (newBearerToken != null) {
                val ok = settingsRepo.saveSearchApiKey(newBearerToken)
                if (!ok) {
                    _snackbarMessage.value = "Не удалось зашифровать токен поиска через Android Keystore"
                    return@launch
                }
            }
            _snackbarMessage.value = "Настройки веб-поиска сохранены"
        }
    }

    fun updateVoice(
        autoSpeak: Boolean? = null,
        rate: Float? = null,
        pitch: Float? = null,
        ttsLocale: String? = null,
        speechLocale: String? = null,
        voiceName: String? = null,
        continuousDialog: Boolean? = null
    ) = viewModelScope.launch {
        settingsRepo.updateVoiceSettings(autoSpeak, rate, pitch, ttsLocale, speechLocale, voiceName, continuousDialog)
    }

    fun availableTtsVoices(): List<String> = voiceManager.availableVoices(settings.value.ttsLocaleTag)

    // --- Голосовой диалог: слушать → ответить вслух → снова слушать ---
    fun startVoiceDialog() {
        _voiceDialogActive.value = true
        listenForVoiceDialogTurn()
    }

    fun stopVoiceDialog() {
        _voiceDialogActive.value = false
        voiceManager.stopListening()
        voiceManager.stopSpeaking()
    }

    private fun listenForVoiceDialogTurn() {
        if (!_voiceDialogActive.value) return
        voiceManager.startListening(settings.value.speechLocaleTag) { recognized ->
            if (!_voiceDialogActive.value) return@startListening
            if (VOICE_STOP_WORDS.any { recognized.trim().lowercase().startsWith(it) }) {
                stopVoiceDialog()
                _snackbarMessage.value = "Голосовой диалог завершён"
                return@startListening
            }
            _composerText.value = recognized
            sendMessage()
        }
    }

    fun updatePrivacy(
        useMemory: Boolean? = null,
        suggestMemory: Boolean? = null,
        confirmActions: Boolean? = null
    ) = viewModelScope.launch {
        settingsRepo.updatePrivacySettings(useMemory, suggestMemory, confirmActions)
    }

    fun clearAllChats() = viewModelScope.launch {
        repo.clearAllConversations()
        hasUserClearedChat = true
        _activeConversationId.value = null
        _snackbarMessage.value = "История всех диалогов очищена"
    }

    fun clearAllMemory() = viewModelScope.launch {
        repo.clearAllMemory()
        _snackbarMessage.value = "Долгосрочная память очищена"
    }

    fun exportAllDataToUri(uri: Uri) = viewModelScope.launch {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val json = repo.exportDataAsJson()
                app.contentResolver.openOutputStream(uri)?.use { stream ->
                    stream.write(json.toByteArray(Charsets.UTF_8))
                } ?: error("Не удалось открыть файл для записи")
            }
        }
        _snackbarMessage.value = if (result.isSuccess) {
            "Данные экспортированы в JSON"
        } else {
            "Ошибка экспорта: ${result.exceptionOrNull()?.localizedMessage}"
        }
    }

    fun openExternalUrl(url: String) {
        val res = DeviceActions.openExternalUrl(app, url)
        if (res.isFailure) {
            _snackbarMessage.value = "Не удалось открыть ссылку"
        }
    }

    fun launchAppIntent(key: String, title: String) {
        val res = DeviceActions.launchApp(app, key)
        _snackbarMessage.value = res.exceptionOrNull()?.localizedMessage ?: "Открываю «$title»"
    }

    fun launchSettingIntent(key: String, title: String) {
        val res = DeviceActions.launchSetting(app, key)
        _snackbarMessage.value = res.exceptionOrNull()?.localizedMessage ?: "Открываю «$title»"
    }

    override fun onCleared() {
        super.onCleared()
        stopGeneration()
        voiceManager.release()
    }

    fun activeProviderBadge(settings: AppSettings, online: Boolean): String = when {
        settings.offlineModeForced || settings.providerType == AiProviderType.OFFLINE_LOCAL -> "Офлайн"
        !online -> "Нет сети · Офлайн"
        settings.providerType == AiProviderType.CUSTOM_OPENAI_COMPATIBLE ->
            if (settings.customModelName.isNotBlank()) "API · ${settings.customModelName}" else "Свой API"
        settings.providerType == AiProviderType.GEMINI_API ->
            if (settings.hasGeminiApiKey) "Gemini API · ${settings.geminiPrimaryModel}" else "Gemini API · нет ключа"
        settings.providerType == AiProviderType.ANTHROPIC_CLAUDE ->
            if (settings.hasAnthropicApiKey) "Claude · ${settings.anthropicModel}" else "Claude · нет ключа"
        else -> "Gemini"
    }

    fun decodeAttachments(msg: MessageEntity): List<ChatAttachment> =
        ChatJsonCodec.decodeAttachments(msg.attachmentsJson)

    fun decodeSources(msg: MessageEntity): List<WebSearchSource> =
        ChatJsonCodec.decodeSources(msg.sourcesJson)

    fun decodeAction(msg: MessageEntity): PendingAction? =
        ChatJsonCodec.decodePendingAction(msg.pendingActionJson)

    // --- Autonomous Agent, Skills & Self-Learning ---
    fun setDefaultAutonomyLevel(level: AutonomyLevel) = viewModelScope.launch {
        settingsRepo.updateAutonomyLevel(level)
        _snackbarMessage.value = "Режим автономности: ${level.titleRu}"
    }

    // --- Command Center ---
    fun refreshDeviceSnapshot() {
        viewModelScope.launch(Dispatchers.IO) {
            _deviceSnapshot.value = DeviceMonitor.snapshot(app)
        }
    }

    /** Останавливает все активные задачи агентов и их фоновые запуски. */
    fun stopAllAgentTasks() = viewModelScope.launch {
        val active = activeAgentTasks.value
        if (active.isEmpty()) {
            _snackbarMessage.value = "Активных задач нет"
            return@launch
        }
        active.forEach { task ->
            agentExecutor.cancelTask(task.id)
            agentWorkScheduler.cancelTaskWork(task.id)
            agentWorkScheduler.cancelRecurringTask(task.id)
        }
        _snackbarMessage.value = "Остановлено задач: ${active.size}"
    }

    fun selectAgentTask(taskId: Long?) {
        _selectedAgentTaskId.value = taskId
    }

    fun launchAgentTask(
        goal: String,
        autonomyOverride: AutonomyLevel? = null,
        isScheduled: Boolean = false,
        intervalHours: Int = 24
    ) {
        val cleanGoal = goal.trim()
        if (cleanGoal.isBlank()) return
        viewModelScope.launch {
            val level = autonomyOverride ?: settings.value.defaultAutonomyLevel
            val taskId = aiOrchestrator.createOrchestratedTask(cleanGoal, source = "agent", autonomyLevel = level)
            if (isScheduled) {
                app.database.agentTaskDao().getById(taskId)?.let { entity ->
                    app.database.agentTaskDao().update(entity.copy(isScheduled = true, scheduleIntervalHours = intervalHours))
                }
                agentWorkScheduler.scheduleRecurringTask(taskId, intervalHours)
                _snackbarMessage.value = "Мультиагентная задача поставлена на автозапуск (каждые $intervalHours ч.)"
            } else {
                _snackbarMessage.value = "Координатор запустил команду агентов в фоне"
            }
            _selectedAgentTaskId.value = taskId
            agentWorkScheduler.enqueueTaskNow(taskId)
        }
    }

    fun setEconomyMode(enabled: Boolean) = viewModelScope.launch {
        settingsRepo.updateResourceControls(economyMode = enabled)
        _snackbarMessage.value = if (enabled) "Экономный режим API включён" else "Экономный режим выключен"
    }

    fun setDailyBudgetUsd(budget: Float) = viewModelScope.launch {
        settingsRepo.updateResourceControls(dailyBudgetUsd = budget)
    }

    fun setMaxTaskRetries(retries: Int) = viewModelScope.launch {
        settingsRepo.updateResourceControls(maxTaskRetries = retries)
    }

    fun setMaxOrchestrationSteps(steps: Int) = viewModelScope.launch {
        settingsRepo.updateResourceControls(maxOrchestrationSteps = steps)
    }

    fun setSelfVerificationEnabled(enabled: Boolean) = viewModelScope.launch {
        settingsRepo.updateResourceControls(enableSelfVerification = enabled)
    }

    fun approveAgentStep(taskId: Long, stepId: Long) = viewModelScope.launch {
        agentExecutor.approveAwaitingStep(taskId, stepId)
        agentWorkScheduler.enqueueTaskNow(taskId)
    }

    fun skipAgentStep(taskId: Long, stepId: Long) = viewModelScope.launch {
        agentExecutor.skipAwaitingStep(taskId, stepId)
        agentWorkScheduler.enqueueTaskNow(taskId)
    }

    fun pauseAgentTask(taskId: Long) = viewModelScope.launch {
        agentExecutor.pauseTask(taskId)
        agentWorkScheduler.cancelTaskWork(taskId)
        _snackbarMessage.value = "Задача поставлена на паузу"
    }

    fun resumeAgentTask(taskId: Long) = viewModelScope.launch {
        agentExecutor.resumeTask(taskId)
        agentWorkScheduler.enqueueTaskNow(taskId)
        _snackbarMessage.value = "Задача возобновлена"
    }

    fun cancelAgentTask(taskId: Long) = viewModelScope.launch {
        agentExecutor.cancelTask(taskId)
        agentWorkScheduler.cancelTaskWork(taskId)
        agentWorkScheduler.cancelRecurringTask(taskId)
        _snackbarMessage.value = "Задача отменена"
    }

    fun deleteAgentTask(taskId: Long) = viewModelScope.launch {
        agentWorkScheduler.cancelTaskWork(taskId)
        agentWorkScheduler.cancelRecurringTask(taskId)
        agentExecutor.deleteTask(taskId)
        if (_selectedAgentTaskId.value == taskId) _selectedAgentTaskId.value = null
    }

    fun recordTaskFeedback(task: AgentTaskEntity, feedback: String, newInstruction: String) = viewModelScope.launch {
        if (newInstruction.isBlank()) return@launch
        memoryManager.recordUserCorrection(task, feedback, newInstruction)
        _snackbarMessage.value = "Исправление сохранено в опыт агента"
    }

    fun saveTaskAsSkill(task: AgentTaskEntity, customName: String) = viewModelScope.launch {
        val steps = app.database.agentStepDao().getForTaskOnce(task.id)
        if (steps.isEmpty()) {
            _snackbarMessage.value = "Нет этапов для создания навыка"
            return@launch
        }
        skillsManager.createSkillFromCompletedTask(task, steps, customName.trim().ifBlank { null })
        _snackbarMessage.value = "Новый навык сохранён в библиотеку"
    }

    fun createUserSkill(
        name: String,
        description: String,
        instruction: String,
        permissions: String,
        inputDesc: String,
        outputDesc: String,
        validationRule: String
    ) = viewModelScope.launch {
        skillsManager.createUserSkill(name, description, instruction, permissions, inputDesc, outputDesc, validationRule)
        _snackbarMessage.value = "Навык «$name» создан"
    }

    fun updateSkill(skill: SkillEntity) = viewModelScope.launch {
        skillsManager.updateSkill(skill)
        _snackbarMessage.value = "Навык обновлён"
    }

    fun toggleSkillEnabled(id: Long, enabled: Boolean) = viewModelScope.launch {
        skillsManager.toggleSkill(id, enabled)
    }

    fun deleteSkill(id: Long) = viewModelScope.launch {
        skillsManager.deleteSkill(id)
        _snackbarMessage.value = "Навык удалён"
    }

    fun updateExperience(exp: LearningExperienceEntity) = viewModelScope.launch {
        memoryManager.updateExperience(exp)
        _snackbarMessage.value = "Запись опыта обновлена"
    }

    fun deleteExperience(id: Long) = viewModelScope.launch {
        memoryManager.deleteExperience(id)
        _snackbarMessage.value = "Запись опыта удалена"
    }

    fun refreshAutomationSuggestions() = viewModelScope.launch {
        _automationSuggestions.value = memoryManager.detectRecurringTasks()
    }
}

data class StudioProposedFile(val path: String, val content: String, val previousContent: String?) {
    val isNew: Boolean get() = previousContent == null
    val isUnchanged: Boolean get() = previousContent == content
}

sealed interface StudioArchitectState {
    data object Idle : StudioArchitectState
    data object Working : StudioArchitectState
    data class Proposal(
        val summary: String,
        val files: List<StudioProposedFile>,
        val rejectedPaths: List<String>,
        val modelName: String
    ) : StudioArchitectState
    data class Failed(val message: String) : StudioArchitectState
}

data class StudioGitHubState(
    val busy: Boolean = false,
    val message: String? = null,
    val repos: List<com.example.studio.GitHubRepo> = emptyList(),
    val runs: List<com.example.studio.GitHubRun> = emptyList(),
    val lastCommitUrl: String? = null
)
