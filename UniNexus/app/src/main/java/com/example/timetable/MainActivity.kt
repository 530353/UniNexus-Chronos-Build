package com.example.timetable

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.timetable.data.AppSettings
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Today
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.fillMaxHeight
import com.example.timetable.ui.chronos.AiAssistantChatContent
import com.example.timetable.ui.chronos.AiChatMessage
import com.example.timetable.ui.chronos.AuditLogScreen
import com.example.timetable.ui.chronos.ChronosColors
import com.example.timetable.ui.chronos.MoreOverviewScreen
import com.example.timetable.ui.chronos.ProposalInboxScreen
import com.example.timetable.ui.chronos.TodayTimelineScreen
import com.example.timetable.ui.grades.GradesScreen
import com.example.timetable.ui.features.FeaturesScreen
import com.example.timetable.ui.homework.HomeworkEditScreen
import com.example.timetable.ui.homework.HomeworkListScreen
import com.example.timetable.ui.homework.HomeworkViewModel
import com.example.timetable.ui.navigation.Screen
import com.example.timetable.ui.periods.PeriodsScreen
import com.example.timetable.ui.periods.PeriodsViewModel
import com.example.timetable.ui.selfstudy.SelfStudyScreen
import com.example.timetable.ui.selfstudy.SelfStudyViewModel
import com.example.timetable.ui.settings.SettingsScreen
import com.example.timetable.ui.subjects.SubjectsScreen
import com.example.timetable.ui.subjects.SubjectsViewModel
import com.example.timetable.ui.theme.TimetableTheme
import com.example.timetable.ui.timetable.TimetableScreen
import com.example.timetable.ui.timetable.TimetableViewModel

class MainActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as TimetableApplication
        setContent {
            // M3：外觀設定立即生效（深淺色/主題色/字體大小）
            val settings by app.container.preferencesManager.settings.collectAsState(initial = AppSettings())
            val systemDark = isSystemInDarkTheme()
            val dark = when (settings.themeMode) { "light" -> false; "dark" -> true; else -> systemDark }
            TimetableTheme(
                darkTheme = dark,
                primaryHex = settings.themeColor,
                fontScale = app.container.preferencesManager.fontScaleOf(settings)
            ) {
                val navController = rememberNavController()
                // Chronos Phase 1 5-tab bar: 今日 / 課表 / 作業 / 成績 / 更多
                val items = listOf(Screen.Today, Screen.Timetable, Screen.Homework, Screen.Grades, Screen.More)
                var showPermDialog by remember { mutableStateOf(false) }
                val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
                LaunchedEffect(Unit) {
                    if (Build.VERSION.SDK_INT >= 33) {
                        val granted = ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                        if (!granted) showPermDialog = true
                    }
                }
                if (showPermDialog) {
                    AlertDialog(
                        onDismissRequest = { showPermDialog = false },
                        title = { Text("需要通知權限") },
                        text = { Text("作業提醒需要發送通知，才能在到期前提醒你。請允許通知權限。") },
                        confirmButton = {
                            TextButton(onClick = {
                                showPermDialog = false
                                if (Build.VERSION.SDK_INT >= 33) permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }) { Text("允許") }
                        },
                        dismissButton = { TextButton(onClick = { showPermDialog = false }) { Text("稍後") } }
                    )
                }

                val mainScope = rememberCoroutineScope()
                androidx.compose.runtime.DisposableEffect(Unit) {
                    val msgListener = com.example.timetable.data.chronos.WearSyncBridge.createMessageListener(
                        object : com.example.timetable.data.chronos.WearSyncBridge.IncomingWatchCallback {
                            override fun onOpenCommuteHome() {
                                runOnUiThread {
                                    navController.navigate(Screen.CommuteHome.route) { launchSingleTop = true }
                                }
                            }
                            override fun onQuickEntry(entry: com.example.timetable.data.chronos.WearSyncBridge.QuickEntryPayload) {
                                mainScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                    val db = app.container.database
                                    val subjects = db.subjectDao().getAll()
                                    val matched = subjects.firstOrNull {
                                        it.name.equals(entry.subject, ignoreCase = true) ||
                                            it.name.contains(entry.subject, ignoreCase = true) ||
                                            entry.subject.contains(it.name, ignoreCase = true)
                                    } ?: subjects.firstOrNull()
                                    val subjectId = matched?.id ?: db.subjectDao().insert(
                                        com.example.timetable.data.Subject(
                                            name = entry.subject,
                                            credits = null,
                                            category = com.example.timetable.data.SubjectCategory.FIXED,
                                            teacher = null,
                                            color = "#2F5D46",
                                            remoteUuid = com.example.timetable.data.chronos.UuidV7.generate(entry.timestamp),
                                            updatedAt = entry.timestamp
                                        )
                                    )
                                    val zone = java.time.ZoneId.of("Asia/Taipei")
                                    val tomorrowDue = java.time.LocalDate.now(zone)
                                        .plusDays(1)
                                        .atTime(8, 0)
                                        .atZone(zone)
                                        .toInstant()
                                        .toEpochMilli()
                                    if (entry.type == "exam") {
                                        db.examDao().insert(
                                            com.example.timetable.data.Exam(
                                                subjectId = subjectId,
                                                title = entry.content,
                                                type = com.example.timetable.data.ExamType.QUIZ,
                                                scope = "來自小米手錶快速登記",
                                                examAt = tomorrowDue,
                                                score = null,
                                                fullScore = 100,
                                                classPeriod = entry.period,
                                                createdAt = entry.timestamp,
                                                remoteUuid = com.example.timetable.data.chronos.UuidV7.generate(entry.timestamp),
                                                updatedAt = entry.timestamp
                                            )
                                        )
                                    } else {
                                        val hwType = if (entry.content.contains("帶")) {
                                            com.example.timetable.data.HomeworkType.BRING_ITEM
                                        } else {
                                            com.example.timetable.data.HomeworkType.ASSIGNMENT
                                        }
                                        db.homeworkDao().insert(
                                            com.example.timetable.data.Homework(
                                                subjectId = subjectId,
                                                title = entry.content,
                                                type = hwType,
                                                estimatedMinutes = 20,
                                                dueAt = tomorrowDue,
                                                classPeriod = entry.period,
                                                createdAt = entry.timestamp,
                                                remoteUuid = com.example.timetable.data.chronos.UuidV7.generate(entry.timestamp),
                                                updatedAt = entry.timestamp
                                            )
                                        )
                                    }
                                    runOnUiThread {
                                        val label = if (entry.type == "exam") "考試" else "作業"
                                        android.widget.Toast.makeText(
                                            this@MainActivity,
                                            "手錶已同步$label：${entry.subject}・${entry.content}",
                                            android.widget.Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            }
                            override fun onLunchRating(stars: Int) {
                                val today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Taipei")).toString()
                                mainScope.launch {
                                    app.container.database.lunchRatingDao().upsert(
                                        com.example.timetable.data.chronos.LunchRating(
                                            date = today,
                                            stars = stars.coerceIn(1, 5),
                                            note = "來自小米手錶評分",
                                            updatedAt = System.currentTimeMillis()
                                        )
                                    )
                                }
                            }
                            override fun onPackingToggle(label: String, checked: Boolean) {
                                // Future: match packing item by label and update check state
                            }
                        }
                    )
                    val client = com.google.android.gms.wearable.Wearable.getMessageClient(this@MainActivity)
                    runCatching { client.addListener(msgListener) }
                    onDispose { runCatching { client.removeListener(msgListener) } }
                }

                var showGlobalAiSheet by remember { mutableStateOf(false) }
                val globalAiMessages = remember { mutableStateListOf<AiChatMessage>() }
                val rootBackStack by navController.currentBackStackEntryAsState()
                val rootCurrentRoute = rootBackStack?.destination?.route

                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = if (dark) MaterialTheme.colorScheme.background else ChronosColors.Paper,
                    floatingActionButton = {
                        if (!showGlobalAiSheet && rootCurrentRoute != Screen.AiAssistant.route) {
                            val hasLocalPlusFab = rootCurrentRoute == Screen.Homework.route ||
                                rootCurrentRoute == Screen.Grades.route
                            FloatingActionButton(
                                onClick = { showGlobalAiSheet = true },
                                modifier = Modifier.padding(bottom = if (hasLocalPlusFab) 72.dp else 0.dp),
                                shape = CircleShape,
                                containerColor = ChronosColors.Sage,
                                contentColor = androidx.compose.ui.graphics.Color.White,
                                elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AutoAwesome,
                                    contentDescription = "AI",
                                    modifier = Modifier.size(25.dp)
                                )
                            }
                        }
                    },
                    bottomBar = {
                        val current = rootCurrentRoute
                        val liftDp = settings.navBarLiftDp.coerceIn(0, 64)
                        androidx.compose.foundation.layout.Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    androidx.compose.ui.graphics.Brush.verticalGradient(
                                        colors = listOf(
                                            (if (dark) MaterialTheme.colorScheme.background else ChronosColors.Paper).copy(alpha = 0f),
                                            (if (dark) MaterialTheme.colorScheme.background else ChronosColors.Paper).copy(alpha = 0.96f),
                                            if (dark) MaterialTheme.colorScheme.background else ChronosColors.Paper
                                        )
                                    )
                                )
                                .navigationBarsPadding(),
                            horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally
                        ) {
                            // Floating Pill Bottom Navigation Bar
                            androidx.compose.material3.Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp)
                                    .padding(top = 8.dp),
                                shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
                                color = if (dark) MaterialTheme.colorScheme.surface else ChronosColors.Card,
                                shadowElevation = 6.dp,
                                border = androidx.compose.foundation.BorderStroke(
                                    1.dp,
                                    if (dark) MaterialTheme.colorScheme.outline else ChronosColors.Divider
                                )
                            ) {
                                androidx.compose.foundation.layout.Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceEvenly,
                                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                                ) {
                                    items.forEach { screen ->
                                        val isMoreSubRoute = screen == Screen.More && current in listOf(
                                            Screen.Features.route, Screen.Subjects.route, Screen.Settings.route,
                                            Screen.Periods.route, Screen.SelfStudy.route, Screen.Focus.route,
                                            Screen.Proposals.route, Screen.Audit.route, Screen.CalendarSources.route,
                                            Screen.PackingList.route, Screen.AiAssistant.route
                                        ) || (screen == Screen.More && current?.startsWith("learning/") == true)
                                        val isHwSubRoute = screen == Screen.Homework && current?.startsWith("homework") == true
                                        val isSelected = current == screen.route || isMoreSubRoute || isHwSubRoute
                                        val activeBg = if (isSelected) MaterialTheme.colorScheme.primaryContainer else androidx.compose.ui.graphics.Color.Transparent
                                        val contentTint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                        androidx.compose.material3.Surface(
                                            onClick = {
                                                navController.navigate(screen.route) {
                                                    popUpTo(navController.graph.startDestinationId) { saveState = true }
                                                    launchSingleTop = true
                                                    restoreState = screen != Screen.More
                                                }
                                            },
                                            shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
                                            color = activeBg,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            androidx.compose.foundation.layout.Column(
                                                modifier = Modifier.padding(vertical = 7.dp, horizontal = 4.dp),
                                                horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                                                verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center
                                            ) {
                                                when (screen) {
                                                    is Screen.Today -> Icon(Icons.Default.Today, contentDescription = screen.label, tint = contentTint, modifier = Modifier.size(20.dp))
                                                    is Screen.Homework -> Icon(Icons.Default.CheckCircle, contentDescription = screen.label, tint = contentTint, modifier = Modifier.size(20.dp))
                                                    is Screen.Timetable -> Icon(Icons.Default.DateRange, contentDescription = screen.label, tint = contentTint, modifier = Modifier.size(20.dp))
                                                    is Screen.Grades -> Icon(Icons.Default.Star, contentDescription = screen.label, tint = contentTint, modifier = Modifier.size(20.dp))
                                                    is Screen.More -> Icon(Icons.Default.MoreHoriz, contentDescription = screen.label, tint = contentTint, modifier = Modifier.size(20.dp))
                                                    else -> Icon(Icons.Default.CheckCircle, contentDescription = screen.label, tint = contentTint, modifier = Modifier.size(20.dp))
                                                }
                                                androidx.compose.foundation.layout.Spacer(Modifier.height(2.dp))
                                                Text(
                                                    screen.label,
                                                    color = contentTint,
                                                    fontSize = 11.sp,
                                                    fontWeight = if (isSelected) androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Normal,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            // Non-interactive lifted cushion area with vector sprout icon + phrase when liftDp >= 24
                            if (liftDp >= 24) {
                                androidx.compose.foundation.layout.Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(liftDp.dp),
                                    contentAlignment = androidx.compose.ui.Alignment.Center
                                ) {
                                    androidx.compose.foundation.layout.Row(
                                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)
                                    ) {
                                        // Minimalist vector sprout drawn on Canvas
                                        val sproutColor = ChronosColors.Sage.copy(alpha = 0.72f)
                                        androidx.compose.foundation.Canvas(modifier = Modifier.size(14.dp)) {
                                            val w = size.width
                                            val h = size.height
                                            drawLine(
                                                color = sproutColor,
                                                start = androidx.compose.ui.geometry.Offset(w * 0.5f, h * 0.92f),
                                                end = androidx.compose.ui.geometry.Offset(w * 0.5f, h * 0.42f),
                                                strokeWidth = 2.2f,
                                                cap = androidx.compose.ui.graphics.StrokeCap.Round
                                            )
                                            drawOval(
                                                color = sproutColor,
                                                topLeft = androidx.compose.ui.geometry.Offset(w * 0.14f, h * 0.22f),
                                                size = androidx.compose.ui.geometry.Size(w * 0.36f, h * 0.26f)
                                            )
                                            drawOval(
                                                color = sproutColor.copy(alpha = 0.85f),
                                                topLeft = androidx.compose.ui.geometry.Offset(w * 0.50f, h * 0.18f),
                                                size = androidx.compose.ui.geometry.Size(w * 0.36f, h * 0.28f)
                                            )
                                        }
                                        Text(
                                            "Chronos · 慢慢來，比較快",
                                            fontSize = 10.sp,
                                            fontWeight = androidx.compose.ui.text.font.FontWeight.Light,
                                            letterSpacing = 0.6.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.62f)
                                        )
                                    }
                                }
                            } else {
                                androidx.compose.foundation.layout.Spacer(Modifier.height((liftDp.coerceAtLeast(6)).dp))
                            }
                        }
                    }
                ) { innerPadding ->
                    val homeworkVm = remember { HomeworkViewModel(app.container, applicationContext) }
                    NavHost(
                        navController = navController,
                        startDestination = Screen.Today.route,
                        modifier = Modifier.padding(innerPadding)
                    ) {
                        composable(Screen.Today.route) {
                            TodayTimelineScreen(
                                container = app.container,
                                onOpenProposals = { navController.navigate(Screen.Proposals.route) { launchSingleTop = true } },
                                onOpenAudit = { navController.navigate(Screen.Audit.route) { launchSingleTop = true } },
                                onOpenFocus = { navController.navigate(Screen.Focus.route) { launchSingleTop = true } },
                                onOpenPackingList = { navController.navigate(Screen.PackingList.route) { launchSingleTop = true } },
                                onOpenAiAssistant = { showGlobalAiSheet = true },
                                onOpenSettings = { navController.navigate(Screen.Settings.route) { launchSingleTop = true } }
                            )
                        }
                        composable(Screen.PackingList.route) {
                            com.example.timetable.ui.chronos.PackingListScreen(
                                container = app.container,
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable(Screen.AiAssistant.route) {
                            com.example.timetable.ui.chronos.AiAssistantScreen(
                                container = app.container,
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable(Screen.CommuteHome.route) {
                            com.example.timetable.ui.chronos.CommuteHomeScreen(
                                container = app.container,
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable(Screen.SchoolPortalSync.route) {
                            com.example.timetable.ui.chronos.SchoolPortalSyncScreen(
                                container = app.container,
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable(Screen.Lunch.route) {
                            com.example.timetable.ui.features.LunchScreen(
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable(Screen.SchoolInfo.route) {
                            com.example.timetable.ui.features.SchoolInfoScreen(
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable(Screen.More.route) {
                            MoreOverviewScreen(
                                container = app.container,
                                onOpen = { screen ->
                                    navController.navigate(screen.route) { launchSingleTop = true }
                                }
                            )
                        }
                        composable(Screen.CalendarSources.route) {
                            com.example.timetable.ui.chronos.CalendarSettingsScreen(
                                container = app.container,
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable(Screen.Proposals.route) {
                            ProposalInboxScreen(
                                container = app.container,
                                onBack = { navController.popBackStack() },
                                onOpenAudit = { navController.navigate(Screen.Audit.route) { launchSingleTop = true } }
                            )
                        }
                        composable(Screen.Audit.route) {
                            AuditLogScreen(
                                container = app.container,
                                onBack = { navController.popBackStack() }
                            )
                        }
                        com.example.timetable.data.LearningKind.entries.forEach { kind ->
                            composable(Screen.Learning(kind).route) {
                                com.example.timetable.ui.features.LearningToolsScreen(app.container, kind) { navController.popBackStack() }
                            }
                        }
                        composable(Screen.Focus.route) {
                            com.example.timetable.ui.features.FocusScreen(app.container) { navController.popBackStack() }
                        }
                        composable(Screen.Features.route) {
                            FeaturesScreen(onOpen = { screen ->
                                navController.navigate(screen.route) { launchSingleTop = true }
                            })
                        }
                        composable(Screen.Homework.route) {
                            val hwScope = rememberCoroutineScope()
                            Scaffold(
                                containerColor = MaterialTheme.colorScheme.background,
                                topBar = {
                                    TopAppBar(
                                        colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
                                            containerColor = MaterialTheme.colorScheme.background
                                        ),
                                        title = { Text("作業", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold) }
                                    )
                                }
                            ) { padding ->
                                androidx.compose.foundation.layout.Box(Modifier.padding(padding)) {
                                    HomeworkListScreen(
                                        viewModel = homeworkVm,
                                        onEdit = { id -> navController.navigate(Screen.HomeworkEdit.route(id)) },
                                        onAdd = { navController.navigate(Screen.HomeworkAdd.route) },
                                        onScheduleToTimeline = { hw ->
                                            hwScope.launch {
                                                val zone = com.example.timetable.data.chronos.ChronosJson.TAIPEI_ZONE
                                                val today = java.time.LocalDate.now(zone)
                                                val dayStart = today.atStartOfDay(zone).toInstant().toEpochMilli()
                                                val dayEnd = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
                                                val existing = app.container.timeBlockDao.getInRangeByLane("plan", dayStart, dayEnd)
                                                val dur = (hw.estimatedMinutes ?: 40).coerceIn(15, 180)
                                                val earliest = today.atTime(17, 0).atZone(zone).toInstant().toEpochMilli()
                                                val free = com.example.timetable.data.chronos.RescheduleEngine.findFreeWindows(
                                                    today, earliest, existing.map { it.startAt to it.endAt }, zone
                                                )
                                                val slot = free.firstOrNull { (s, e) -> (e - s) >= dur * 60_000L }
                                                if (slot != null) {
                                                    app.container.timeBlockDao.upsert(
                                                        com.example.timetable.data.chronos.TimeBlock(
                                                            title = hw.title,
                                                            lane = "plan",
                                                            startAt = slot.first,
                                                            endAt = slot.first + dur * 60_000L,
                                                            tier = 2,
                                                            isLocked = false,
                                                            source = "homework",
                                                            homeworkId = hw.id,
                                                            colorHex = "#2F5D46",
                                                            createdAt = System.currentTimeMillis(),
                                                            updatedAt = System.currentTimeMillis()
                                                        )
                                                    )
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                        }
                        composable(Screen.HomeworkAdd.route) {
                            HomeworkEditScreen(viewModel = homeworkVm, existing = null, onDone = { navController.popBackStack() })
                        }
                        composable(Screen.HomeworkEdit.route) { backStack ->
                            val id = backStack.arguments?.getString("id")?.toLongOrNull() ?: -1L
                            val list by homeworkVm.homeworks.collectAsState()
                            val existing = list.find { it.homework.id == id }
                            if (existing != null) {
                                HomeworkEditScreen(viewModel = homeworkVm, existing = existing, onDone = { navController.popBackStack() })
                            }
                        }
                        composable(Screen.Timetable.route) {
                            val vm = remember { TimetableViewModel(app.container) }
                            TimetableScreen(
                                viewModel = vm,
                                homeworkViewModel = homeworkVm,
                                container = app.container,
                                onMoreEdit = { id -> navController.navigate(Screen.HomeworkEdit.route(id)) },
                                onOpenToday = {
                                    navController.navigate(Screen.Today.route) {
                                        popUpTo(navController.graph.startDestinationId) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                onOpenCalendarSources = {
                                    navController.navigate(Screen.CalendarSources.route) { launchSingleTop = true }
                                }
                            )
                        }
                        composable(Screen.Grades.route) {
                            GradesScreen(viewModel = homeworkVm, container = app.container)
                        }
                        composable(Screen.Subjects.route) {
                            val vm = remember { SubjectsViewModel(app.container) }
                            SubjectsScreen(viewModel = vm)
                        }
                        composable(Screen.Settings.route) {
                            SettingsScreen(
                                container = app.container,
                                onOpenPeriods = { navController.navigate(Screen.Periods.route) },
                                onOpenSelfStudy = { navController.navigate(Screen.SelfStudy.route) }
                            )
                        }
                        composable(Screen.Periods.route) {
                            val vm = remember { PeriodsViewModel(app.container) }
                            PeriodsScreen(viewModel = vm)
                        }
                        composable(Screen.SelfStudy.route) {
                            val vm = remember { SelfStudyViewModel(app.container) }
                            SelfStudyScreen(viewModel = vm)
                        }
                    }
                }

                if (showGlobalAiSheet) {
                    val aiSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                    ModalBottomSheet(
                        onDismissRequest = { showGlobalAiSheet = false },
                        sheetState = aiSheetState,
                        containerColor = ChronosColors.Paper,
                        dragHandle = { androidx.compose.material3.BottomSheetDefaults.DragHandle() }
                    ) {
                        androidx.compose.foundation.layout.Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .fillMaxHeight(0.9f)
                        ) {
                            AiAssistantChatContent(
                                container = app.container,
                                messages = globalAiMessages,
                                onClose = { showGlobalAiSheet = false },
                                isSheet = true
                            )
                        }
                    }
                }
            }
        }
    }
}
