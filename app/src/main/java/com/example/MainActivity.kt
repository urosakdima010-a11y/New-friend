package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.core.configureAppCheck
import com.example.ui.MainViewModel
import com.example.ui.screens.AgentScreen
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.CommandCenterScreen
import com.example.ui.screens.JournalScreen
import com.example.ui.screens.MemoryScreen
import com.example.ui.screens.RemindersScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.MyAiTheme

const val ROUTE_HOME = "home"
const val ROUTE_CHAT = "chat"
const val ROUTE_AGENT = "agent"
const val ROUTE_MEMORY = "memory"
const val ROUTE_REMINDERS = "reminders"
const val ROUTE_SETTINGS = "settings"
const val ROUTE_JOURNAL = "journal"
const val ROUTE_STUDIO = "studio"
const val ROUTE_AUTOMATIONS = "automations"
const val ROUTE_SECURITY = "security"

private data class NavTab(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

// Настройки открываются из Command Center и чата, поэтому в нижней панели пять вкладок.
private val navTabs = listOf(
    NavTab(ROUTE_HOME, R.string.nav_home, Icons.Filled.Dashboard, Icons.Outlined.Dashboard, "nav_home"),
    NavTab(ROUTE_CHAT, R.string.nav_chat, Icons.Filled.ChatBubble, Icons.Outlined.ChatBubbleOutline, "nav_chat"),
    NavTab(ROUTE_AGENT, R.string.nav_agent, Icons.Filled.AutoAwesome, Icons.Outlined.AutoAwesome, "nav_agent"),
    NavTab(ROUTE_MEMORY, R.string.nav_memory, Icons.Filled.Psychology, Icons.Outlined.Psychology, "nav_memory"),
    NavTab(ROUTE_REMINDERS, R.string.nav_reminders, Icons.Filled.NotificationsActive, Icons.Outlined.NotificationsActive, "nav_reminders")
)

class MainActivity : ComponentActivity() {
    /** Показывается ли экран блокировки вместо приложения. */
    private val locked = androidx.compose.runtime.mutableStateOf(false)
    private var lockEnabled = false

    private val legacyUnlock = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) onUnlocked()
    }

    private fun onUnlocked() {
        com.example.system.AppLock.markUnlocked()
        locked.value = false
    }

    private fun requestUnlock() {
        val started = com.example.system.AppLock.promptModern(this) { ok -> if (ok) runOnUiThread { onUnlocked() } }
        if (!started) {
            val intent = com.example.system.AppLock.legacyIntent(this)
            if (intent != null) legacyUnlock.launch(intent) else onUnlocked()
        }
    }

    override fun onStart() {
        super.onStart()
        if (lockEnabled && com.example.system.AppLock.isDeviceSecure(this) && com.example.system.AppLock.needsUnlock(true)) {
            locked.value = true
        }
    }

    override fun onStop() {
        super.onStop()
        com.example.system.AppLock.backgroundAt = System.currentTimeMillis()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Настройку блокировки читаем до первого кадра, чтобы содержимое не мелькнуло без защиты.
        val startSettings = kotlinx.coroutines.runBlocking { (application as MyAiApp).settingsRepository.getSnapshot() }
        lockEnabled = startSettings.appLockEnabled
        if (startSettings.secureScreen) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)

        // STEP 1: Configure Firebase App Check with launch Intent before any UI, ViewModel, or AI call.
        configureAppCheck(this, intent)

        enableEdgeToEdge()

        val initialDestination = when (intent?.getStringExtra("navigate_to")) {
            "reminders" -> ROUTE_REMINDERS
            "memory" -> ROUTE_MEMORY
            "settings" -> ROUTE_SETTINGS
            "chat" -> ROUTE_CHAT
            else -> ROUTE_HOME
        }

        setContent {
            val vm: MainViewModel = viewModel()
            val settings by vm.settings.collectAsStateWithLifecycle()

            androidx.compose.runtime.LaunchedEffect(settings.secureScreen) {
                if (settings.secureScreen) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            }
            androidx.compose.runtime.LaunchedEffect(settings.appLockEnabled) {
                lockEnabled = settings.appLockEnabled
                // Только что включили блокировку в этом сеансе: текущий вход уже считается подтверждённым.
                if (settings.appLockEnabled && com.example.system.AppLock.unlockedAt == 0L && !locked.value) {
                    com.example.system.AppLock.markUnlocked()
                }
            }

            MyAiTheme(themeMode = settings.themeMode) {
                if (locked.value) {
                    com.example.ui.screens.LockGate(onUnlock = ::requestUnlock)
                } else {
                    MyAiRootShell(viewModel = vm, startRoute = initialDestination)
                }
            }
        }
    }
}

@Composable
private fun MyAiRootShell(
    viewModel: MainViewModel,
    startRoute: String
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: startRoute
    val pendingMemory by viewModel.pendingMemory.collectAsStateWithLifecycle()
    val activeAgentTasks by viewModel.activeAgentTasks.collectAsStateWithLifecycle()
    val reminders by viewModel.reminders.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(snackbarMessage) {
        snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSnackbar()
        }
    }

    val navigateToTab: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp
        val activeReminderCount = reminders.count { !it.isDone }

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        windowInsets = WindowInsets.navigationBars,
                        tonalElevation = 4.dp
                    ) {
                        navTabs.forEach { tab ->
                            val selected = currentRoute == tab.route
                            val badgeCount = when (tab.route) {
                                ROUTE_AGENT -> activeAgentTasks.size
                                ROUTE_MEMORY -> pendingMemory.size
                                ROUTE_REMINDERS -> activeReminderCount
                                else -> 0
                            }
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToTab(tab.route) },
                                icon = {
                                    BadgedBox(
                                        badge = {
                                            if (badgeCount > 0) {
                                                Badge(
                                                    containerColor = MaterialTheme.colorScheme.secondary,
                                                    contentColor = MaterialTheme.colorScheme.onSecondary
                                                ) {
                                                    Text(badgeCount.toString())
                                                }
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = stringResource(tab.labelRes)
                                        )
                                    }
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.secondary,
                                    selectedTextColor = MaterialTheme.colorScheme.secondary,
                                    indicatorColor = MaterialTheme.colorScheme.secondaryContainer
                                ),
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
                    .imePadding()
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
                    ) {
                        navTabs.forEach { tab ->
                            val selected = currentRoute == tab.route
                            val badgeCount = when (tab.route) {
                                ROUTE_AGENT -> activeAgentTasks.size
                                ROUTE_MEMORY -> pendingMemory.size
                                ROUTE_REMINDERS -> activeReminderCount
                                else -> 0
                            }
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateToTab(tab.route) },
                                icon = {
                                    BadgedBox(
                                        badge = {
                                            if (badgeCount > 0) {
                                                Badge(
                                                    containerColor = MaterialTheme.colorScheme.secondary,
                                                    contentColor = MaterialTheme.colorScheme.onSecondary
                                                ) { Text(badgeCount.toString()) }
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = stringResource(tab.labelRes)
                                        )
                                    }
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = startRoute,
                    modifier = Modifier.weight(1f).fillMaxSize()
                ) {
                    composable(ROUTE_HOME) {
                        CommandCenterScreen(
                            viewModel = viewModel,
                            onOpenChat = { navigateToTab(ROUTE_CHAT) },
                            onOpenAgents = { navigateToTab(ROUTE_AGENT) },
                            onOpenMemory = { navigateToTab(ROUTE_MEMORY) },
                            onOpenTasks = { navigateToTab(ROUTE_REMINDERS) },
                            onOpenSettings = { navigateToTab(ROUTE_SETTINGS) },
                            onOpenJournal = { navController.navigate(ROUTE_JOURNAL) },
                            onOpenStudio = { navController.navigate(ROUTE_STUDIO) },
                            onOpenAutomations = { navController.navigate(ROUTE_AUTOMATIONS) },
                            onOpenSecurity = { navController.navigate(ROUTE_SECURITY) }
                        )
                    }
                    composable(ROUTE_SECURITY) {
                        com.example.ui.screens.SecurityScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
                    }
                    composable(ROUTE_AUTOMATIONS) {
                        com.example.ui.screens.AutomationsScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
                    }
                    composable(ROUTE_STUDIO) {
                        com.example.ui.screens.DevStudioScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
                    }
                    composable(ROUTE_JOURNAL) {
                        JournalScreen(viewModel = viewModel, onBack = { navController.popBackStack() })
                    }
                    composable(ROUTE_CHAT) {
                        ChatScreen(
                            viewModel = viewModel,
                            onOpenSettings = { navigateToTab(ROUTE_SETTINGS) },
                            onOpenAgent = { navigateToTab(ROUTE_AGENT) }
                        )
                    }
                    composable(ROUTE_AGENT) {
                        AgentScreen(viewModel = viewModel)
                    }
                    composable(ROUTE_MEMORY) {
                        MemoryScreen(
                            viewModel = viewModel,
                            onOpenConversation = { id ->
                                viewModel.selectConversation(id)
                                navigateToTab(ROUTE_CHAT)
                            }
                        )
                    }
                    composable(ROUTE_REMINDERS) {
                        RemindersScreen(viewModel = viewModel)
                    }
                    composable(ROUTE_SETTINGS) {
                        SettingsScreen(viewModel = viewModel)
                    }
                }
            }
        }
    }
}
