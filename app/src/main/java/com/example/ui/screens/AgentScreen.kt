package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoMode
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.agent.AgentStepStatus
import com.example.agent.AgentTaskStatus
import com.example.agent.AgentTool
import com.example.agent.AutonomyLevel
import com.example.data.local.AgentLogEntity
import com.example.data.local.AgentMessageEntity
import com.example.data.local.AgentStepEntity
import com.example.data.local.AgentTaskEntity
import com.example.data.local.LearningExperienceEntity
import com.example.data.local.SkillEntity
import com.example.data.local.VerificationReportEntity
import com.example.orchestrator.AgentRole
import com.example.orchestrator.SelfVerifier
import com.example.ui.MainViewModel
import com.example.ui.components.EmptyStateBlock
import com.example.ui.components.StatusPill
import com.example.ui.theme.MyAiGradients
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val activeTasks by viewModel.activeAgentTasks.collectAsStateWithLifecycle()
    val historyTasks by viewModel.historyAgentTasks.collectAsStateWithLifecycle()
    val skills by viewModel.skills.collectAsStateWithLifecycle()
    val experiences by viewModel.learningExperiences.collectAsStateWithLifecycle()
    val suggestions by viewModel.automationSuggestions.collectAsStateWithLifecycle()
    val selectedTaskId by viewModel.selectedAgentTaskId.collectAsStateWithLifecycle()
    val selectedSteps by viewModel.selectedTaskSteps.collectAsStateWithLifecycle()
    val selectedLogs by viewModel.selectedTaskLogs.collectAsStateWithLifecycle()
    val selectedMessages by viewModel.selectedTaskMessages.collectAsStateWithLifecycle()
    val selectedVerification by viewModel.selectedTaskVerification.collectAsStateWithLifecycle()
    val resourceSnapshot by viewModel.resourceSnapshot.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(0) }
    var goalInput by remember { mutableStateOf("") }
    var showDetailSheet by remember { mutableStateOf(false) }
    var feedbackTask by remember { mutableStateOf<AgentTaskEntity?>(null) }
    var skillFromTask by remember { mutableStateOf<AgentTaskEntity?>(null) }
    var showSkillEditor by remember { mutableStateOf(false) }
    var editingSkill by remember { mutableStateOf<SkillEntity?>(null) }
    var editingExp by remember { mutableStateOf<LearningExperienceEntity?>(null) }

    val selectedTask = remember(selectedTaskId, activeTasks, historyTasks) {
        (activeTasks + historyTasks).firstOrNull { it.id == selectedTaskId }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            if (selectedTab == 2) {
                FloatingActionButton(
                    onClick = {
                        editingSkill = null
                        showSkillEditor = true
                    },
                    containerColor = MaterialTheme.colorScheme.secondary,
                    contentColor = MaterialTheme.colorScheme.onSecondary,
                    modifier = Modifier.testTag("add_skill_fab")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = "Создать навык")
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
                // Header + Autonomy Selector + Quick Goal Launcher
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 2.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "Агент My AI",
                                    style = MaterialTheme.typography.headlineSmall.copy(
                                        brush = MyAiGradients.accentHorizontal
                                    )
                                )
                                Text(
                                    "Планирование · выполнение · проверка · самообучение",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            StatusPill(
                                text = "${activeTasks.size} активн.",
                                dotColor = if (activeTasks.any { it.status == AgentTaskStatus.RUNNING.key }) {
                                    MaterialTheme.colorScheme.secondary
                                } else MaterialTheme.colorScheme.primary
                            )
                        }

                        // Central Brain Resource & Budget Bar
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(
                                1.dp,
                                if (resourceSnapshot.budgetExceeded) MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
                                else MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    val costStr = String.format(Locale.US, "%.3f", resourceSnapshot.todayCostUsd)
                                    val limitStr = String.format(Locale.US, "%.2f", resourceSnapshot.dailyBudgetUsd)
                                    Text(
                                        text = if (resourceSnapshot.budgetExceeded) {
                                            "Лимит достигнут ($costStr / $limitStr $) · локальный режим"
                                        } else {
                                            "Бюджет сегодня: $$costStr / $$limitStr · токены ~${resourceSnapshot.totalTokensToday}"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (resourceSnapshot.budgetExceeded) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    LinearProgressIndicator(
                                        progress = { resourceSnapshot.budgetRatio },
                                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(999.dp)),
                                        color = if (resourceSnapshot.budgetExceeded) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
                                    )
                                }
                                FilterChip(
                                    selected = settings.economyMode,
                                    onClick = { viewModel.setEconomyMode(!settings.economyMode) },
                                    label = { Text(if (settings.economyMode) "Эконом ✓" else "Эконом") },
                                    modifier = Modifier.testTag("agent_economy_chip")
                                )
                            }
                        }

                        // Autonomy Mode Selector
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AutonomyLevel.entries.forEach { level ->
                                FilterChip(
                                    selected = settings.defaultAutonomyLevel == level,
                                    onClick = { viewModel.setDefaultAutonomyLevel(level) },
                                    label = { Text(level.titleRu) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = when (level) {
                                                AutonomyLevel.CONTROLLED -> Icons.Filled.Security
                                                AutonomyLevel.AUTONOMOUS -> Icons.Filled.AutoAwesome
                                                AutonomyLevel.AUTOMATIC -> Icons.Filled.AutoMode
                                            },
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    modifier = Modifier.testTag("autonomy_${level.key}")
                                )
                            }
                        }

                        // Direct Autonomous Task Launcher
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = goalInput,
                                onValueChange = { goalInput = it },
                                placeholder = { Text("My AI, выполни задачу…") },
                                singleLine = true,
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("agent_goal_input")
                            )
                            Button(
                                onClick = {
                                    if (goalInput.isNotBlank()) {
                                        viewModel.launchAgentTask(goalInput)
                                        goalInput = ""
                                        selectedTab = 0
                                    }
                                },
                                enabled = goalInput.isNotBlank(),
                                modifier = Modifier
                                    .height(52.dp)
                                    .testTag("agent_launch_button")
                            ) {
                                Icon(Icons.Filled.RocketLaunch, contentDescription = "Запустить задачу", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }

                // 4 Section Tabs
                PrimaryTabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = MaterialTheme.colorScheme.background
                ) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text("Актив (${activeTasks.size})", maxLines = 1) },
                        modifier = Modifier.testTag("agent_tab_active")
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text("История", maxLines = 1) },
                        modifier = Modifier.testTag("agent_tab_history")
                    )
                    Tab(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        text = { Text("Навыки", maxLines = 1) },
                        modifier = Modifier.testTag("agent_tab_skills")
                    )
                    Tab(
                        selected = selectedTab == 3,
                        onClick = { selectedTab = 3 },
                        text = { Text("Опыт", maxLines = 1) },
                        modifier = Modifier.testTag("agent_tab_experience")
                    )
                }

                when (selectedTab) {
                    0 -> ActiveTasksTab(
                        tasks = activeTasks,
                        onOpenDetails = { task ->
                            viewModel.selectAgentTask(task.id)
                            showDetailSheet = true
                        },
                        onPause = { viewModel.pauseAgentTask(it.id) },
                        onResume = { viewModel.resumeAgentTask(it.id) },
                        onCancel = { viewModel.cancelAgentTask(it.id) },
                        onApproveStep = { task ->
                            task.awaitingStepId?.let { stepId -> viewModel.approveAgentStep(task.id, stepId) }
                        },
                        onSkipStep = { task ->
                            task.awaitingStepId?.let { stepId -> viewModel.skipAgentStep(task.id, stepId) }
                        },
                        onLaunchQuickExample = { example -> viewModel.launchAgentTask(example) }
                    )
                    1 -> HistoryTasksTab(
                        tasks = historyTasks,
                        onOpenDetails = { task ->
                            viewModel.selectAgentTask(task.id)
                            showDetailSheet = true
                        },
                        onGiveFeedback = { feedbackTask = it },
                        onSaveAsSkill = { skillFromTask = it },
                        onDelete = { viewModel.deleteAgentTask(it.id) }
                    )
                    2 -> SkillsLibraryTab(
                        skills = skills,
                        onToggle = { id, enabled -> viewModel.toggleSkillEnabled(id, enabled) },
                        onRun = { skill ->
                            viewModel.launchAgentTask("Используй навык «${skill.name}»: ${skill.description}")
                            selectedTab = 0
                        },
                        onEdit = {
                            editingSkill = it
                            showSkillEditor = true
                        },
                        onDelete = { viewModel.deleteSkill(it.id) }
                    )
                    3 -> ExperienceTab(
                        experiences = experiences,
                        suggestions = suggestions,
                        onAutomate = { sug ->
                            viewModel.launchAgentTask(
                                goal = sug.sampleGoal,
                                autonomyOverride = AutonomyLevel.AUTOMATIC,
                                isScheduled = true,
                                intervalHours = sug.recommendedIntervalHours
                            )
                            selectedTab = 0
                        },
                        onEdit = { editingExp = it },
                        onDelete = { viewModel.deleteExperience(it.id) }
                    )
                }
            }
        }
    }

    // Full Step-by-Step Task Journal + Inter-Agent Bus + Self-Verification Sheet
    if (showDetailSheet && selectedTask != null) {
        TaskDetailsSheet(
            task = selectedTask,
            steps = selectedSteps,
            logs = selectedLogs,
            messages = selectedMessages,
            verification = selectedVerification,
            onPause = { viewModel.pauseAgentTask(selectedTask.id) },
            onResume = { viewModel.resumeAgentTask(selectedTask.id) },
            onCancel = { viewModel.cancelAgentTask(selectedTask.id) },
            onApproveStep = { stepId -> viewModel.approveAgentStep(selectedTask.id, stepId) },
            onSkipStep = { stepId -> viewModel.skipAgentStep(selectedTask.id, stepId) },
            onDismiss = { showDetailSheet = false }
        )
    }

    // User Feedback / Correction Dialog (Self-Learning)
    feedbackTask?.let { task ->
        var feedback by remember(task.id) { mutableStateOf("") }
        var instruction by remember(task.id) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { feedbackTask = null },
            title = { Text("Исправить и обучить агента") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Опишите, что стоит улучшить в задаче «${task.title}». Инструкция сохранится в опыте и будет применяться в похожих задачах.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = feedback,
                        onValueChange = { feedback = it },
                        label = { Text("Что пошло не так / пожелание") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = instruction,
                        onValueChange = { instruction = it },
                        label = { Text("Инструкция на будущее") },
                        placeholder = { Text("Например: всегда включать итоговый список задач") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.recordTaskFeedback(task, feedback, instruction)
                        feedbackTask = null
                    },
                    enabled = instruction.isNotBlank()
                ) { Text("Запомнить урок") }
            },
            dismissButton = {
                TextButton(onClick = { feedbackTask = null }) { Text("Отмена") }
            }
        )
    }

    // Save Completed Task as Skill Dialog
    skillFromTask?.let { task ->
        var name by remember(task.id) { mutableStateOf("Навык: ${task.title.take(30)}") }
        AlertDialog(
            onDismissRequest = { skillFromTask = null },
            title = { Text("Создать навык из задачи") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Название навыка") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.saveTaskAsSkill(task, name)
                        skillFromTask = null
                    },
                    enabled = name.isNotBlank()
                ) { Text("Сохранить навык") }
            },
            dismissButton = {
                TextButton(onClick = { skillFromTask = null }) { Text("Отмена") }
            }
        )
    }

    // Create / Edit Skill Dialog
    if (showSkillEditor) {
        SkillEditorDialog(
            initial = editingSkill,
            onDismiss = {
                showSkillEditor = false
                editingSkill = null
            },
            onSave = { name, desc, instr, perms, input, output, rule ->
                val target = editingSkill
                if (target != null) {
                    viewModel.updateSkill(
                        target.copy(
                            name = name,
                            description = desc,
                            instruction = instr,
                            requiredPermissions = perms,
                            inputDescription = input,
                            outputDescription = output,
                            validationRule = rule
                        )
                    )
                } else {
                    viewModel.createUserSkill(name, desc, instr, perms, input, output, rule)
                }
                showSkillEditor = false
                editingSkill = null
            }
        )
    }

    // Edit Learning Experience Dialog
    editingExp?.let { exp ->
        var instruction by remember(exp.id) { mutableStateOf(exp.learnedInstruction) }
        AlertDialog(
            onDismissRequest = { editingExp = null },
            title = { Text("Изменить инструкцию опыта") },
            text = {
                OutlinedTextField(
                    value = instruction,
                    onValueChange = { instruction = it },
                    label = { Text("Усвоенная инструкция") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.updateExperience(exp.copy(learnedInstruction = instruction.trim()))
                        editingExp = null
                    },
                    enabled = instruction.isNotBlank()
                ) { Text("Сохранить") }
            },
            dismissButton = {
                TextButton(onClick = { editingExp = null }) { Text("Отмена") }
            }
        )
    }
}

@Composable
private fun ActiveTasksTab(
    tasks: List<AgentTaskEntity>,
    onOpenDetails: (AgentTaskEntity) -> Unit,
    onPause: (AgentTaskEntity) -> Unit,
    onResume: (AgentTaskEntity) -> Unit,
    onCancel: (AgentTaskEntity) -> Unit,
    onApproveStep: (AgentTaskEntity) -> Unit,
    onSkipStep: (AgentTaskEntity) -> Unit,
    onLaunchQuickExample: (String) -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (tasks.isEmpty()) {
            item {
                EmptyStateBlock(
                    icon = Icons.Filled.AutoAwesome,
                    title = "Нет активных задач",
                    subtitle = "Поручите цель выше — агент составит план, выполнит этапы через WorkManager, проверит результат и продолжит работу даже после закрытия экрана."
                )
            }
            item {
                Text("Быстрый запуск примеров", style = MaterialTheme.typography.titleSmall)
            }
            val examples = listOf(
                "Найди идеи планирования дня, учти мою память, составь план, посчитай бюджет (24 * 15) + 120 и напомни через 30 минут",
                "Проанализируй задачу и напиши функцию на Kotlin для проверки email с учётом безопасности",
                "Посчитай 4500 * 3 - 1200 и открой настройки Wi-Fi"
            )
            items(examples) { prompt ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onLaunchQuickExample(prompt) }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.RocketLaunch, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(prompt, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        } else {
            items(tasks, key = { it.id }) { task ->
                val status = AgentTaskStatus.entries.firstOrNull { it.key == task.status } ?: AgentTaskStatus.QUEUED
                val statusColor = when (status) {
                    AgentTaskStatus.RUNNING, AgentTaskStatus.PLANNING -> MaterialTheme.colorScheme.secondary
                    AgentTaskStatus.AWAITING_CONFIRMATION -> MaterialTheme.colorScheme.tertiary
                    AgentTaskStatus.PAUSED -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenDetails(task) }
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            StatusPill(text = status.labelRu, dotColor = statusColor)
                            Spacer(Modifier.width(8.dp))
                            if (task.isScheduled) {
                                StatusPill(text = "Каждые ${task.scheduleIntervalHours}ч", dotColor = MaterialTheme.colorScheme.primary)
                            }
                            Spacer(Modifier.weight(1f))
                            Text(
                                "${task.progressPercent}%",
                                style = MaterialTheme.typography.labelLarge,
                                color = statusColor
                            )
                        }
                        Text(task.title, style = MaterialTheme.typography.titleMedium)
                        if (task.planSummary.isNotBlank()) {
                            Text(
                                task.planSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        LinearProgressIndicator(
                            progress = { (task.progressPercent / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(999.dp)),
                            color = statusColor,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                        )

                        if (status == AgentTaskStatus.AWAITING_CONFIRMATION && task.awaitingStepId != null) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { onApproveStep(task) },
                                    modifier = Modifier.testTag("agent_approve_step")
                                ) {
                                    Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Подтвердить шаг")
                                }
                                OutlinedButton(onClick = { onSkipStep(task) }) {
                                    Icon(Icons.Filled.SkipNext, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Пропустить")
                                }
                            }
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (status == AgentTaskStatus.PAUSED) {
                                    Button(onClick = { onResume(task) }) {
                                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Продолжить")
                                    }
                                } else {
                                    OutlinedButton(onClick = { onPause(task) }) {
                                        Icon(Icons.Filled.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Пауза")
                                    }
                                }
                                TextButton(onClick = { onCancel(task) }) {
                                    Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error)
                                    Spacer(Modifier.width(4.dp))
                                    Text("Отмена", color = MaterialTheme.colorScheme.error)
                                }
                                Spacer(Modifier.weight(1f))
                                TextButton(onClick = { onOpenDetails(task) }) {
                                    Text("Журнал")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryTasksTab(
    tasks: List<AgentTaskEntity>,
    onOpenDetails: (AgentTaskEntity) -> Unit,
    onGiveFeedback: (AgentTaskEntity) -> Unit,
    onSaveAsSkill: (AgentTaskEntity) -> Unit,
    onDelete: (AgentTaskEntity) -> Unit
) {
    val fmt = remember { SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()) }
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (tasks.isEmpty()) {
            item {
                EmptyStateBlock(
                    icon = Icons.Filled.History,
                    title = "История пуста",
                    subtitle = "После завершения или ошибки задачи здесь появятся итоговый отчёт, анализ ошибок и кнопки обучения."
                )
            }
        } else {
            items(tasks, key = { it.id }) { task ->
                val isOk = task.status == AgentTaskStatus.COMPLETED.key
                val isFail = task.status == AgentTaskStatus.FAILED.key
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(
                        1.dp,
                        if (isFail) MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
                        else MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenDetails(task) }
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (isOk) Icons.Filled.CheckCircle
                                else if (isFail) Icons.Filled.ErrorOutline else Icons.Filled.Close,
                                contentDescription = null,
                                tint = if (isOk) MaterialTheme.colorScheme.secondary
                                else if (isFail) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(task.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            Text(
                                fmt.format(Date(task.completedAt ?: task.updatedAt)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (task.errorSummary.isNotBlank()) {
                            Text(
                                "Отчёт об ошибке: ${task.errorSummary}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        } else if (task.finalReport.isNotBlank()) {
                            Text(
                                task.finalReport,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(onClick = { onGiveFeedback(task) }) {
                                Icon(Icons.Filled.School, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Обучить")
                            }
                            if (isOk) {
                                TextButton(onClick = { onSaveAsSkill(task) }) {
                                    Icon(Icons.Filled.Extension, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("В навык")
                                }
                            }
                            IconButton(onClick = { onDelete(task) }) {
                                Icon(
                                    Icons.Filled.DeleteOutline,
                                    contentDescription = stringResource(R.string.cd_delete),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SkillsLibraryTab(
    skills: List<SkillEntity>,
    onToggle: (Long, Boolean) -> Unit,
    onRun: (SkillEntity) -> Unit,
    onEdit: (SkillEntity) -> Unit,
    onDelete: (SkillEntity) -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 92.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(skills, key = { it.id }) { skill ->
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(skill.name, style = MaterialTheme.typography.titleMedium)
                                if (skill.isUserCreated) {
                                    Spacer(Modifier.width(8.dp))
                                    StatusPill(text = "Свой", dotColor = MaterialTheme.colorScheme.tertiary)
                                }
                            }
                            Text(
                                "Использований: ${skill.usageCount} · Успешно: ${skill.successCount}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                        Switch(checked = skill.isEnabled, onCheckedChange = { onToggle(skill.id, it) })
                    }
                    Text(skill.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        "Разрешения: ${skill.requiredPermissions} · Проверка: ${skill.validationRule}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        if (skill.isEnabled) {
                            TextButton(onClick = { onRun(skill) }) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Запустить")
                            }
                        }
                        IconButton(onClick = { onEdit(skill) }) {
                            Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.cd_edit), modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { onDelete(skill) }) {
                            Icon(Icons.Filled.DeleteOutline, contentDescription = stringResource(R.string.cd_delete), modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExperienceTab(
    experiences: List<LearningExperienceEntity>,
    suggestions: List<com.example.agent.AutomationSuggestion>,
    onAutomate: (com.example.agent.AutomationSuggestion) -> Unit,
    onEdit: (LearningExperienceEntity) -> Unit,
    onDelete: (LearningExperienceEntity) -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                    Icon(Icons.Filled.Psychology, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "Самообучение работает через накопление опыта, учёт ошибок, исправлений пользователя и обновление инструкций/навыков. Веса базовой языковой модели локально не переобучаются.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (suggestions.isNotEmpty()) {
            item {
                Text("Предложения автоматизации", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.secondary)
            }
            items(suggestions, key = { it.signature }) { sug ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f))
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Повторяющаяся задача (${sug.occurrences}×)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
                            Text(sug.sampleGoal, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = { onAutomate(sug) }) {
                            Icon(Icons.Filled.Schedule, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Авто")
                        }
                    }
                }
            }
        }

        if (experiences.isEmpty()) {
            item {
                EmptyStateBlock(
                    icon = Icons.Filled.School,
                    title = "Опыт ещё не накоплен",
                    subtitle = "Запустите несколько задач или оставьте исправление в «Истории» — агент запомнит успешные шаги и ошибки."
                )
            }
        } else {
            item {
                Text("Накопленный опыт (${experiences.size})", style = MaterialTheme.typography.titleSmall)
            }
            items(experiences, key = { it.id }) { exp ->
                val badgeColor = when (exp.outcome) {
                    "FAILURE" -> MaterialTheme.colorScheme.error
                    "USER_CORRECTION" -> MaterialTheme.colorScheme.tertiary
                    else -> MaterialTheme.colorScheme.secondary
                }
                val badgeText = when (exp.outcome) {
                    "FAILURE" -> "Ошибка"
                    "USER_CORRECTION" -> "Исправление"
                    else -> "Успех"
                }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            StatusPill(text = badgeText, dotColor = badgeColor)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "Применено: ${exp.timesApplied}×",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.weight(1f))
                            IconButton(onClick = { onEdit(exp) }) {
                                Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.cd_edit), modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = { onDelete(exp) }) {
                                Icon(Icons.Filled.DeleteOutline, contentDescription = stringResource(R.string.cd_delete), modifier = Modifier.size(18.dp))
                            }
                        }
                        Text(exp.learnedInstruction, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Задача: ${exp.taskGoal}",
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TaskDetailsSheet(
    task: AgentTaskEntity,
    steps: List<AgentStepEntity>,
    logs: List<AgentLogEntity>,
    messages: List<AgentMessageEntity>,
    verification: VerificationReportEntity?,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onApproveStep: (Long) -> Unit,
    onSkipStep: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text(task.title, style = MaterialTheme.typography.titleLarge)
                Text(task.goal, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { (task.progressPercent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(999.dp))
                )
            }

            if (task.status == AgentTaskStatus.AWAITING_CONFIRMATION.key && task.awaitingStepId != null) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onApproveStep(task.awaitingStepId) }) { Text("Подтвердить шаг") }
                        OutlinedButton(onClick = { onSkipStep(task.awaitingStepId) }) { Text("Пропустить") }
                    }
                }
            } else if (task.status == AgentTaskStatus.RUNNING.key || task.status == AgentTaskStatus.PAUSED.key) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (task.status == AgentTaskStatus.PAUSED.key) {
                            Button(onClick = onResume) { Text("Продолжить") }
                        } else {
                            OutlinedButton(onClick = onPause) { Text("Пауза") }
                        }
                        TextButton(onClick = onCancel) {
                            Text("Отмена", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            item { Text("Этапы (${steps.size})", style = MaterialTheme.typography.titleSmall) }
            items(steps, key = { it.id }) { step ->
                val stepStatus = AgentStepStatus.entries.firstOrNull { it.key == step.status } ?: AgentStepStatus.PENDING
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "${step.orderIndex + 1}. ${step.title}",
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f)
                            )
                            Text(stepStatus.labelRu, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                        }
                        Text(
                            "Инструмент: ${AgentTool.fromKey(step.toolName).titleRu}" +
                                if (step.retryCount > 0) " · повторы: ${step.retryCount}" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (step.outputText.isNotBlank()) {
                            Text(step.outputText, style = MaterialTheme.typography.bodySmall)
                        }
                        if (step.validationNote.isNotBlank()) {
                            Text("✓ ${step.validationNote}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                        }
                        if (step.errorMessage.isNotBlank()) {
                            Text("⚠ ${step.errorMessage}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            if (verification != null) {
                item {
                    val doneItems = remember(verification.doneItemsJson) {
                        SelfVerifier.decodeStringList(verification.doneItemsJson)
                    }
                    val remainingItems = remember(verification.remainingItemsJson) {
                        SelfVerifier.decodeStringList(verification.remainingItemsJson)
                    }
                    val contradictions = remember(verification.contradictionsJson) {
                        SelfVerifier.decodeStringList(verification.contradictionsJson)
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (verification.passed) {
                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f)
                        } else {
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.30f)
                        },
                        border = BorderStroke(
                            1.dp,
                            if (verification.passed) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                        )
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    if (verification.passed) "Самопроверка пройдена ✓" else "Самопроверка выявила пробелы",
                                    style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    "попытка #${verification.attemptNumber}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                "Соответствие цели: ${verification.goalMatchScore}% · Полнота: ${verification.completenessScore}%",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            doneItems.forEach { Text("✓ $it", style = MaterialTheme.typography.labelSmall) }
                            remainingItems.forEach {
                                Text("• Осталось: $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                            }
                            contradictions.forEach {
                                Text("⚠ $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }

            if (messages.isNotEmpty()) {
                item {
                    HorizontalDivider()
                    Text("Обмен между агентами (${messages.size})", style = MaterialTheme.typography.titleSmall)
                }
                items(messages, key = { "msg_${it.id}" }) { msg ->
                    val fromLabel = AgentRole.fromKey(msg.fromAgent).shortLabel
                    val toLabel = AgentRole.fromKey(msg.toAgent).shortLabel
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "$fromLabel → $toLabel",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    msg.messageType,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                            Text(msg.summary, style = MaterialTheme.typography.bodySmall)
                            if (msg.payload.isNotBlank() && msg.payload != msg.summary) {
                                Text(
                                    msg.payload.take(220),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            item {
                HorizontalDivider()
                Text("Пошаговый журнал (${logs.size})", style = MaterialTheme.typography.titleSmall)
            }
            items(logs, key = { it.id }) { entry ->
                val levelColor = when (entry.level) {
                    "ERROR" -> MaterialTheme.colorScheme.error
                    "RECOVERY" -> MaterialTheme.colorScheme.tertiary
                    "CHECK", "LEARNING" -> MaterialTheme.colorScheme.secondary
                    else -> MaterialTheme.colorScheme.primary
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        timeFmt.format(Date(entry.timestamp)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "[${entry.level}]",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = levelColor
                    )
                    Text(
                        entry.message,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun SkillEditorDialog(
    initial: SkillEntity?,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, String, String, String) -> Unit
) {
    var name by remember(initial) { mutableStateOf(initial?.name.orEmpty()) }
    var desc by remember(initial) { mutableStateOf(initial?.description.orEmpty()) }
    var instr by remember(initial) { mutableStateOf(initial?.instruction.orEmpty()) }
    var perms by remember(initial) { mutableStateOf(initial?.requiredPermissions ?: "Не требуются") }
    var inputDesc by remember(initial) { mutableStateOf(initial?.inputDescription.orEmpty()) }
    var outputDesc by remember(initial) { mutableStateOf(initial?.outputDescription.orEmpty()) }
    var rule by remember(initial) { mutableStateOf(initial?.validationRule ?: "Непустой проверенный результат") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Новый навык" else "Редактировать навык") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Название") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Описание") }, maxLines = 2, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = instr, onValueChange = { instr = it }, label = { Text("Инструкция") }, minLines = 2, maxLines = 4, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = perms, onValueChange = { perms = it }, label = { Text("Разрешения") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = inputDesc, onValueChange = { inputDesc = it }, label = { Text("Входные данные") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = outputDesc, onValueChange = { outputDesc = it }, label = { Text("Выходные данные") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = rule, onValueChange = { rule = it }, label = { Text("Проверка результата") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name.trim(), desc.trim(), instr.trim(), perms.trim(), inputDesc.trim(), outputDesc.trim(), rule.trim()) },
                enabled = name.isNotBlank() && instr.isNotBlank()
            ) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}
