package com.example.timetable.ui.chronos

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.timetable.data.AppContainer
import com.example.timetable.data.Homework
import com.example.timetable.data.chronos.*
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private enum class TimelineMode(val label: String) {
    PLAN("計畫"),
    ACTUAL("實際"),
    COMPARE("對照")
}

/**
 * Screen 01: Narrow-phone single-axis Today Timeline.
 * - Top [計畫 | 實際 | 對照] switcher
 * - Dynamic 4-layer projected periods (早自習 0, 1..8, 午休 99)
 * - Long-press 300ms + haptic feedback locks parent userScrollEnabled = false (Runbook #10)
 * - 5/10-minute snap indicator on drag
 * - Tap Bottom Sheet: 請假 / 公假抽離 (multi-period group_id) / 週三 5-6 節 1s quick picker
 * - Collapsible 待辦抽屜 with zero-friction "排入時段" button
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodayTimelineScreen(
    container: AppContainer,
    onOpenProposals: () -> Unit,
    onOpenAudit: () -> Unit,
    onOpenFocus: () -> Unit,
    onOpenPackingList: () -> Unit = {},
    onOpenAiAssistant: () -> Unit = {},
    onOpenSettings: () -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val zone = ChronosJson.TAIPEI_ZONE

    var selectedDate by remember { mutableStateOf(LocalDate.now(zone)) }
    var mode by remember { mutableStateOf(TimelineMode.PLAN) }
    var drawerExpanded by remember { mutableStateOf(false) }
    var isDraggingBlock by remember { mutableStateOf(false) }
    var dragMinutesDelta by remember { mutableIntStateOf(0) }
    var activeSheetPeriod by remember { mutableStateOf<TimetableProjectionEngine.ProjectedPeriod?>(null) }
    var activeBlockSheet by remember { mutableStateOf<TimeBlock?>(null) }
    var bannerMessage by remember { mutableStateOf<String?>(null) }
    var weatherSnapshot by remember { mutableStateOf<WeatherSnapshot?>(null) }
    var busArrivals by remember { mutableStateOf<List<BusArrivalSnapshot>>(emptyList()) }

    val dateStr = selectedDate.toString()
    val dayStartMs = selectedDate.atStartOfDay(zone).toInstant().toEpochMilli()
    val dayEndMs = selectedDate.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

    val subjects by container.subjectDao.observeAll().collectAsState(initial = emptyList())
    val entries by container.timetableDao.observeAll().collectAsState(initial = emptyList())
    val periodTimes by container.periodTimeDao.observeAll().collectAsState(initial = emptyList())
    val scheduleEvents by container.scheduleEventDao.observeAll().collectAsState(initial = emptyList())
    val calendarRules by container.schoolCalendarRuleDao.observeByDate(dateStr).collectAsState(initial = emptyList())
    val periodOverrides by container.periodOverrideDao.observeByDate(dateStr).collectAsState(initial = emptyList())
    val timeBlocks by container.timeBlockDao.observeInRange(dayStartMs, dayEndMs).collectAsState(initial = emptyList())
    val pendingBatches by container.proposalDao.observePendingBatches().collectAsState(initial = emptyList())
    val undoneHomeworkWithItems by container.homeworkDao.observeUndoneWithItems().collectAsState(initial = emptyList())
    val undoneHomeworks = remember(undoneHomeworkWithItems) { undoneHomeworkWithItems.map { it.homework } }
    val focusSessions by container.learningDao.observeSessions().collectAsState(initial = emptyList())

    // Sync completed focus sessions into lane="actual" with exact original minutes
    LaunchedEffect(focusSessions) {
        val completed = focusSessions.filter { it.state == "COMPLETED" }
        for (fs in completed) {
            if (container.timeBlockDao.getByFocusSessionId(fs.id) == null) {
                val startAt = fs.startedAt
                val endAt = (fs.startedAt + fs.durationMs).coerceAtLeast(fs.startedAt + 60_000L)
                container.timeBlockDao.upsert(
                    TimeBlock(
                        title = "專注：${fs.title}",
                        lane = "actual",
                        startAt = startAt,
                        endAt = endAt,
                        tier = 2,
                        isLocked = false,
                        source = "focus",
                        focusSessionId = fs.id,
                        colorHex = "#2F5D46",
                        createdAt = System.currentTimeMillis(),
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    val context = androidx.compose.ui.platform.LocalContext.current
    val appSettings by container.preferencesManager.settings.collectAsState(initial = com.example.timetable.data.AppSettings())
    val externalEvents = remember(selectedDate, appSettings.schoolCalendarIds, appSettings.personalCalendarIds, appSettings.importedIcsEventsJson) {
        CalendarRepository.loadExternalEvents(context, appSettings, selectedDate, selectedDate, zone)
    }

    val dailyAlignment = remember(
        selectedDate, subjects, entries, periodTimes, scheduleEvents, calendarRules, periodOverrides, externalEvents
    ) {
        CalendarPeriodAligner.alignDay(
            date = selectedDate,
            subjects = subjects,
            timetableEntries = entries,
            periodTimesList = periodTimes,
            scheduleEvents = scheduleEvents,
            calendarRules = calendarRules,
            periodOverrides = periodOverrides,
            externalEvents = externalEvents,
            zone = zone
        )
    }
    val projectedPeriods = remember(dailyAlignment, appSettings.showPeriod8) {
        dailyAlignment.periods.map { it.base }.filter { appSettings.showPeriod8 || it.period != 8 }
    }
    val planBlocks = remember(timeBlocks, dailyAlignment) {
        (timeBlocks.filter { it.lane == "plan" } + dailyAlignment.timelinePersonalBlocks).sortedBy { it.startAt }
    }
    val actualBlocks = remember(timeBlocks) { timeBlocks.filter { it.lane == "actual" } }

    Scaffold(
        containerColor = ChronosColors.Paper
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // Top bar: Date navigation + Proposal buffer badge
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("今日時間軸", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = ChronosColors.Ink)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { selectedDate = selectedDate.minusDays(1) }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "前一天", tint = ChronosColors.InkMuted)
                        }
                        Text(
                            selectedDate.format(DateTimeFormatter.ofPattern("yyyy/MM/dd (E)")),
                            style = MaterialTheme.typography.bodySmall,
                            color = ChronosColors.InkMuted,
                            modifier = Modifier.clickable { selectedDate = LocalDate.now(zone) }
                        )
                        IconButton(onClick = { selectedDate = selectedDate.plusDays(1) }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "後一天", tint = ChronosColors.InkMuted)
                        }
                    }
                }
                IconButton(onClick = onOpenAudit) {
                    Icon(Icons.Default.History, contentDescription = "變更日誌", tint = ChronosColors.InkMuted)
                }
                BadgedBox(
                    badge = {
                        if (pendingBatches.isNotEmpty()) {
                            Badge(containerColor = ChronosColors.Amber) {
                                Text("${pendingBatches.size}", color = ChronosColors.Card)
                            }
                        }
                    }
                ) {
                    FilledTonalIconButton(
                        onClick = onOpenProposals,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = ChronosColors.SageLight)
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = "提案緩衝區", tint = ChronosColors.Sage)
                    }
                }
            }

            // [計畫 | 實際 | 對照] Switcher
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .background(ChronosColors.CardMuted, RoundedCornerShape(12.dp))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                TimelineMode.entries.forEach { m ->
                    val selected = m == mode
                    Surface(
                        onClick = { mode = m },
                        shape = RoundedCornerShape(9.dp),
                        color = if (selected) ChronosColors.Sage else androidx.compose.ui.graphics.Color.Transparent,
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(modifier = Modifier.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                            Text(
                                m.label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) ChronosColors.Card else ChronosColors.InkMuted
                            )
                        }
                    }
                }
            }

            var dualWeather by remember { mutableStateOf<com.example.timetable.data.chronos.DualWeatherSnapshot?>(null) }
            LaunchedEffect(appSettings.workerUrl, appSettings.busRoutes) {
                dualWeather = CloudSyncClient.fetchDualWeather(appSettings.workerUrl)
                weatherSnapshot = dualWeather?.let {
                    WeatherSnapshot(it.maxPrecipitationProb, it.beishi.tempMinC, it.beishi.tempMaxC, it.source, it.fetchedAt)
                }
                busArrivals = if (appSettings.workerUrl.isNotBlank() && appSettings.busRoutes.isNotBlank()) {
                    CloudSyncClient.fetchBusArrivals(appSettings.workerUrl, appSettings.busRoutes)
                } else emptyList()
            }

            val localHourNow = remember { java.time.LocalTime.now(zone).hour }
            // Module 5 v2: Dual-location paper 出門小卡 (平鎮雙連里 & 平鎮北勢里 + 07:03 專車 / 多路線公車)
            Surface(
                color = ChronosColors.Card,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, ChronosColors.Divider),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .clickable { if (appSettings.workerUrl.isBlank()) onOpenSettings() }
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val dw = dualWeather
                    if (dw != null) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "🏠雙連里 ${dw.shuanglian.temperatureC?.let { "${it}°" } ?: "--"} 💧${dw.shuanglian.precipitationProbPercent}%",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = ChronosColors.Ink
                            )
                            Text("·", color = ChronosColors.InkMuted)
                            Text(
                                "🏫北勢里 ${dw.beishi.temperatureC?.let { "${it}°" } ?: "--"} 💧${dw.beishi.precipitationProbPercent}%",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = ChronosColors.Ink
                            )
                            Spacer(Modifier.weight(1f))
                            if (dw.shouldBringUmbrella) {
                                Text("☔帶傘", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = ChronosColors.Amber)
                            }
                        }
                    } else {
                        Text("雙地點天氣查詢中（離線可用）", style = MaterialTheme.typography.labelSmall, color = ChronosColors.InkMuted)
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        val commuteText = if (localHourNow < 8) {
                            "早上專車：07:03 準時出發"
                        } else if (appSettings.workerUrl.isBlank()) {
                            "公車：待連接 Cloudflare 代理（點擊設定）"
                        } else {
                            val nextBus = busArrivals.firstOrNull()
                            if (nextBus != null) "${nextBus.routeName} · ${nextBus.etaMinutes?.let { "${it}分" } ?: nextBus.statusText}"
                            else "放學路線：點擊「更多→回家路線小幫手」"
                        }
                        Text(commuteText, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = ChronosColors.Sage)
                    }
                }
            }

            // Module 1: After 18:00 local time shortcut for packing tomorrow's bag
            val localHour = remember { java.time.LocalTime.now(zone).hour }
            if (localHour >= 18) {
                Surface(
                    onClick = onOpenPackingList,
                    color = ChronosColors.AmberBg,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Backpack, contentDescription = null, tint = ChronosColors.Amber, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("準備明日書包（依課表自動整理）", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = ChronosColors.Amber, modifier = Modifier.weight(1f))
                        Text("開啟 ›", style = MaterialTheme.typography.labelSmall, color = ChronosColors.Amber)
                    }
                }
            }

            // Quick action strip: reschedule proposal + focus timer + AI assistant
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AssistChip(
                    onClick = {
                        scope.launch {
                            val generated = RescheduleEngine.buildCanonicalDelayScenario(selectedDate, zone)
                            container.proposalDao.upsertBatch(generated.batch)
                            container.proposalDao.upsertItems(generated.items)
                            bannerMessage = "已產生「英文閱讀延誤 30 分鐘」重排提案，點右上角 ✨ 前往確認。"
                        }
                    },
                    label = { Text("延誤重排", style = MaterialTheme.typography.labelMedium) },
                    leadingIcon = { Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(16.dp), tint = ChronosColors.Sage) },
                    colors = AssistChipDefaults.assistChipColors(containerColor = ChronosColors.Card),
                    border = BorderStroke(1.dp, ChronosColors.Divider)
                )
                AssistChip(
                    onClick = onOpenFocus,
                    label = { Text("專注", style = MaterialTheme.typography.labelMedium) },
                    leadingIcon = { Icon(Icons.Default.Timer, contentDescription = null, modifier = Modifier.size(16.dp), tint = ChronosColors.Sage) },
                    colors = AssistChipDefaults.assistChipColors(containerColor = ChronosColors.Card),
                    border = BorderStroke(1.dp, ChronosColors.Divider)
                )
                AssistChip(
                    onClick = onOpenAiAssistant,
                    label = { Text("AI 助理", style = MaterialTheme.typography.labelMedium) },
                    leadingIcon = { Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp), tint = ChronosColors.Sage) },
                    colors = AssistChipDefaults.assistChipColors(containerColor = ChronosColors.Card),
                    border = BorderStroke(1.dp, ChronosColors.Divider)
                )
            }

            if (bannerMessage != null) {
                Surface(
                    color = ChronosColors.SageLight,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 2.dp)
                        .clickable {
                            bannerMessage = null
                            onOpenProposals()
                        }
                ) {
                    Text(
                        bannerMessage!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = ChronosColors.Sage,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            if (isDraggingBlock) {
                Surface(
                    color = ChronosColors.AmberBg,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    val snapped = RescheduleEngine.snapMinutes(dragMinutesDelta, 5)
                    Text(
                        "拖曳調整中（背景捲動已鎖定）• 吸附刻度：${if (snapped >= 0) "+" else ""}${snapped} 分鐘",
                        style = MaterialTheme.typography.labelSmall,
                        color = ChronosColors.Amber,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }

            // Main Timeline List — userScrollEnabled locks to false while long-press dragging (Runbook #10)
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                userScrollEnabled = !isDraggingBlock,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (mode == TimelineMode.ACTUAL) {
                    if (actualBlocks.isEmpty()) {
                        item {
                            EmptyLaneCard("今日尚無實際紀錄", "完成一次專注計時後，將保留精確原始分鐘自動寫入實際軸。")
                        }
                    } else {
                        items(actualBlocks, key = { it.id }) { block ->
                            TimeBlockCard(block = block, badge = "實際", onDragStart = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                isDraggingBlock = true
                                dragMinutesDelta = 0
                            }, onDragDelta = { dy ->
                                dragMinutesDelta += (dy / 4f).toInt()
                            }, onDragEnd = {
                                val snapped = RescheduleEngine.snapMinutes(dragMinutesDelta, 5)
                                isDraggingBlock = false
                                dragMinutesDelta = 0
                                if (snapped != 0 && !block.isLocked) {
                                    scope.launch {
                                        val deltaMs = snapped * 60_000L
                                        container.timeBlockDao.upsert(
                                            block.copy(
                                                startAt = block.startAt + deltaMs,
                                                endAt = block.endAt + deltaMs,
                                                syncVersion = block.syncVersion + 1,
                                                updatedAt = System.currentTimeMillis()
                                            )
                                        )
                                    }
                                }
                            })
                        }
                    }
                } else {
                    if (mode == TimelineMode.COMPARE) {
                        item {
                            Row(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                                Text("計畫軸（${projectedPeriods.size + planBlocks.size}）", style = MaterialTheme.typography.labelMedium, color = ChronosColors.Sage, modifier = Modifier.weight(1f))
                                Text("實際軸（${actualBlocks.size}）", style = MaterialTheme.typography.labelMedium, color = ChronosColors.InkMuted, modifier = Modifier.weight(1f))
                            }
                        }
                    }

                    // Projected periods (早自習, 1..4, 午休, 5..8)
                    items(projectedPeriods, key = { "p_${it.date}_${it.period}" }) { p ->
                        ProjectedPeriodCard(
                            period = p,
                            showCompareActual = (mode == TimelineMode.COMPARE),
                            overlappingActual = if (mode == TimelineMode.COMPARE) {
                                actualBlocks.filter { it.startAt < p.endAt && it.endAt > p.startAt }
                            } else emptyList(),
                            onClick = { activeSheetPeriod = p }
                        )
                    }

                    // Scheduled plan time blocks (from proposals or homework drawer)
                    if (planBlocks.isNotEmpty()) {
                        item {
                            Text("已排入計畫塊", style = MaterialTheme.typography.labelMedium, color = ChronosColors.InkMuted, modifier = Modifier.padding(top = 6.dp))
                        }
                        items(planBlocks, key = { it.id }) { block ->
                            TimeBlockCard(
                                block = block,
                                badge = if (block.source == "google_calendar") "Google 日曆" else if (block.isLocked) "鎖定" else "計畫",
                                onClick = { activeBlockSheet = block },
                                onDragStart = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    isDraggingBlock = true
                                    dragMinutesDelta = 0
                                },
                                onDragDelta = { dy -> dragMinutesDelta += (dy / 4f).toInt() },
                                onDragEnd = {
                                    val snapped = RescheduleEngine.snapMinutes(dragMinutesDelta, 5)
                                    isDraggingBlock = false
                                    dragMinutesDelta = 0
                                    if (snapped != 0 && !block.isLocked) {
                                        scope.launch {
                                            val deltaMs = snapped * 60_000L
                                            container.timeBlockDao.upsert(
                                                block.copy(
                                                    startAt = block.startAt + deltaMs,
                                                    endAt = block.endAt + deltaMs,
                                                    syncVersion = block.syncVersion + 1,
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
            }

            // Collapsible bottom 待辦抽屜 (auto-pulls undone UniNexus homeworks)
            Surface(
                color = ChronosColors.Card,
                shadowElevation = 6.dp,
                shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { drawerExpanded = !drawerExpanded }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .background(ChronosColors.Sage, CircleShape)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "待辦抽屜（${undoneHomeworks.size} 項未完成作業）",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = ChronosColors.Ink,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            if (drawerExpanded) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp,
                            contentDescription = if (drawerExpanded) "收合" else "展開",
                            tint = ChronosColors.InkMuted
                        )
                    }
                    AnimatedVisibility(visible = drawerExpanded) {
                        if (undoneHomeworks.isEmpty()) {
                            Text(
                                "太棒了！目前沒有未完成作業。",
                                style = MaterialTheme.typography.bodySmall,
                                color = ChronosColors.InkMuted,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                            )
                        } else {
                            LazyColumn(
                                modifier = Modifier.heightIn(max = 200.dp),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(undoneHomeworks, key = { it.id }) { hw ->
                                    HomeworkDrawerRow(
                                        homework = hw,
                                        onSchedule = {
                                            scope.launch {
                                                val dur = (hw.estimatedMinutes ?: 40).coerceIn(15, 180)
                                                val busy = (projectedPeriods.filter { it.isLocked }.map { it.toTimeBlock() } + planBlocks)
                                                val earliest = selectedDate.atTime(17, 0).atZone(zone).toInstant().toEpochMilli()
                                                val free = RescheduleEngine.findFreeWindows(selectedDate, earliest, busy.map { it.startAt to it.endAt }, zone)
                                                val slot = free.firstOrNull { (s, e) -> (e - s) >= dur * 60_000L }
                                                if (slot != null) {
                                                    val block = TimeBlock(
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
                                                    container.timeBlockDao.upsert(block)
                                                    bannerMessage = "已將「${hw.title}」排入 ${RescheduleEngine.formatHm(block.startAt, zone)}–${RescheduleEngine.formatHm(block.endAt, zone)}"
                                                } else {
                                                    bannerMessage = "今日空檔不足，建議改排至明日。"
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val sheetPeriod = activeSheetPeriod
    if (sheetPeriod != null) {
        PeriodActionBottomSheet(
            period = sheetPeriod,
            container = container,
            onDismiss = { activeSheetPeriod = null }
        )
    }

    // Module 6: 1-tap write-back to Google Calendar via ACTION_INSERT (no OAuth required)
    val sheetBlock = activeBlockSheet
    if (sheetBlock != null) {
        ModalBottomSheet(
            onDismissRequest = { activeBlockSheet = null },
            containerColor = ChronosColors.Card
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(sheetBlock.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = ChronosColors.Ink)
                Text(
                    "${RescheduleEngine.formatHm(sheetBlock.startAt, zone)}–${RescheduleEngine.formatHm(sheetBlock.endAt, zone)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ChronosColors.InkMuted
                )
                if (!sheetBlock.note.isNullOrBlank()) {
                    Text(sheetBlock.note, style = MaterialTheme.typography.bodySmall, color = ChronosColors.InkMuted)
                }
                Button(
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = ChronosColors.Sage),
                    onClick = {
                        val intent = android.content.Intent(android.content.Intent.ACTION_INSERT).apply {
                            data = android.provider.CalendarContract.Events.CONTENT_URI
                            putExtra(android.provider.CalendarContract.Events.TITLE, sheetBlock.title)
                            putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME, sheetBlock.startAt)
                            putExtra(android.provider.CalendarContract.EXTRA_EVENT_END_TIME, sheetBlock.endAt)
                            putExtra(
                                android.provider.CalendarContract.Events.DESCRIPTION,
                                sheetBlock.note ?: "由 UniNexus Chronos 排程建立"
                            )
                        }
                        runCatching { context.startActivity(intent) }
                            .onFailure { bannerMessage = "找不到支援寫入的日曆 App" }
                        activeBlockSheet = null
                    }
                ) {
                    Icon(Icons.Default.CalendarMonth, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("加入 Google 日曆", fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun ProjectedPeriodCard(
    period: TimetableProjectionEngine.ProjectedPeriod,
    showCompareActual: Boolean,
    overlappingActual: List<TimeBlock>,
    onClick: () -> Unit
) {
    val bg = when {
        period.isPendingCalendarConfirmation -> ChronosColors.AmberBg
        period.isFreeSlot -> ChronosColors.FreeSlotBg
        period.override?.overrideType == "official_leave" -> ChronosColors.AmberBg
        else -> ChronosColors.Card
    }
    val borderColor = when {
        period.isPendingCalendarConfirmation -> ChronosColors.Amber.copy(alpha = 0.5f)
        period.isFreeSlot -> ChronosColors.Sage.copy(alpha = 0.5f)
        else -> ChronosColors.Divider
    }
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = bg),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.width(56.dp)) {
                Text(period.startTime, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = ChronosColors.Ink)
                Text(period.endTime, style = MaterialTheme.typography.labelSmall, color = ChronosColors.InkMuted)
            }
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(36.dp)
                    .background(if (period.isLocked) ChronosColors.Sage else ChronosColors.Amber, RoundedCornerShape(2.dp))
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(period.label, style = MaterialTheme.typography.labelSmall, color = ChronosColors.InkMuted)
                    if (period.isLocked) {
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Default.Lock, contentDescription = "已鎖定", tint = ChronosColors.InkMuted, modifier = Modifier.size(12.dp))
                    }
                    if (period.override?.groupId != null) {
                        Spacer(Modifier.width(4.dp))
                        Text("連續假單", style = MaterialTheme.typography.labelSmall, color = ChronosColors.Amber)
                    }
                }
                Text(
                    period.title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = if (period.isPendingCalendarConfirmation) ChronosColors.Amber else ChronosColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!period.location.isNullOrBlank()) {
                    Text(period.location, style = MaterialTheme.typography.bodySmall, color = ChronosColors.InkMuted, maxLines = 1)
                }
            }
            if (showCompareActual) {
                Surface(
                    color = ChronosColors.ActualLaneBg,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.width(96.dp)
                ) {
                    Text(
                        if (overlappingActual.isEmpty()) "—" else overlappingActual.first().title,
                        style = MaterialTheme.typography.labelSmall,
                        color = ChronosColors.InkMuted,
                        maxLines = 2,
                        modifier = Modifier.padding(6.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun TimeBlockCard(
    block: TimeBlock,
    badge: String,
    onClick: () -> Unit = {},
    onDragStart: () -> Unit,
    onDragDelta: (Float) -> Unit,
    onDragEnd: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(block.id, block.isLocked) {
                if (!block.isLocked) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { onDragStart() },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            onDragDelta(dragAmount.y)
                        },
                        onDragEnd = { onDragEnd() },
                        onDragCancel = { onDragEnd() }
                    )
                }
            },
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = ChronosColors.SageLight),
        border = BorderStroke(1.dp, ChronosColors.Sage.copy(alpha = 0.25f))
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.width(56.dp)) {
                Text(RescheduleEngine.formatHm(block.startAt), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = ChronosColors.Sage)
                Text(RescheduleEngine.formatHm(block.endAt), style = MaterialTheme.typography.labelSmall, color = ChronosColors.InkMuted)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(badge, style = MaterialTheme.typography.labelSmall, color = ChronosColors.Sage, fontWeight = FontWeight.SemiBold)
                Text(block.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = ChronosColors.Ink)
            }
            if (!block.isLocked) {
                Icon(Icons.Default.DragIndicator, contentDescription = "長按拖曳", tint = ChronosColors.InkMuted)
            }
        }
    }
}

@Composable
private fun HomeworkDrawerRow(homework: Homework, onSchedule: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(ChronosColors.CardMuted, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(homework.title, style = MaterialTheme.typography.bodyMedium, color = ChronosColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("預估 ${homework.estimatedMinutes ?: 40} 分鐘", style = MaterialTheme.typography.labelSmall, color = ChronosColors.InkMuted)
        }
        TextButton(onClick = onSchedule) {
            Text("排入時段", color = ChronosColors.Sage, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun EmptyLaneCard(title: String, subtitle: String) {
    Surface(
        color = ChronosColors.Card,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, ChronosColors.Divider),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = ChronosColors.Ink)
            Spacer(Modifier.height(4.dp))
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = ChronosColors.InkMuted)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PeriodActionBottomSheet(
    period: TimetableProjectionEngine.ProjectedPeriod,
    container: AppContainer,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var leaveSubtype by remember { mutableStateOf("事假") }
    var releaseFree by remember { mutableStateOf(true) }
    var officialTitle by remember { mutableStateOf("") }
    var officialLocation by remember { mutableStateOf("") }
    var multiPeriodCount by remember { mutableIntStateOf(1) }
    var customCalTitle by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = ChronosColors.Card
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                "${period.label}（${period.startTime}–${period.endTime}）• ${period.title}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = ChronosColors.Ink
            )

            // 1-second quick picker for Wednesday periods 5-6 calendar rules
            if (period.isCalendarDriven) {
                Text("週三第 5–6 節行事曆快選", style = MaterialTheme.typography.labelLarge, color = ChronosColors.Sage)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf("班週會", "學校活動", "社團課").forEach { option ->
                        AssistChip(
                            onClick = {
                                scope.launch {
                                    val ruleType = when (option) {
                                        "班週會" -> "class_meeting"
                                        "學校活動" -> "school_event"
                                        else -> "club"
                                    }
                                    container.schoolCalendarRuleDao.upsert(
                                        SchoolCalendarRule(
                                            date = period.date,
                                            period = period.period,
                                            ruleType = ruleType,
                                            title = option
                                        )
                                    )
                                    onDismiss()
                                }
                            },
                            label = { Text(option) }
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = customCalTitle,
                        onValueChange = { customCalTitle = it },
                        placeholder = { Text("自訂活動名稱") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        enabled = customCalTitle.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = ChronosColors.Sage),
                        onClick = {
                            scope.launch {
                                container.schoolCalendarRuleDao.upsert(
                                    SchoolCalendarRule(
                                        date = period.date,
                                        period = period.period,
                                        ruleType = "custom",
                                        title = customCalTitle.trim()
                                    )
                                )
                                onDismiss()
                            }
                        }
                    ) { Text("套用") }
                }
                HorizontalDivider(color = ChronosColors.Divider)
            }

            // Existing override cancel buttons (Runbook #05 group_id support)
            if (period.override != null) {
                val ov = period.override
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        modifier = Modifier.weight(1f),
                        onClick = {
                            scope.launch {
                                container.periodOverrideDao.softDeleteById(ov.id)
                                onDismiss()
                            }
                        }
                    ) { Text("僅取消本節", color = ChronosColors.Danger) }
                    if (ov.groupId != null) {
                        Button(
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = ChronosColors.Danger),
                            onClick = {
                                scope.launch {
                                    container.periodOverrideDao.softDeleteByGroupId(ov.groupId)
                                    onDismiss()
                                }
                            }
                        ) { Text("整組取消") }
                    }
                }
                HorizontalDivider(color = ChronosColors.Divider)
            }

            // Personal leave section
            Text("登記單日請假（不影響固定課表）", style = MaterialTheme.typography.labelLarge, color = ChronosColors.Ink)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("事假", "病假", "生理假", "其他").forEach { st ->
                    FilterChip(
                        selected = leaveSubtype == st,
                        onClick = { leaveSubtype = st },
                        label = { Text(st) }
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = releaseFree, onCheckedChange = { releaseFree = it })
                Spacer(Modifier.width(8.dp))
                Text(if (releaseFree) "釋出為可用空檔" else "標記為休息（不排程）", style = MaterialTheme.typography.bodySmall, color = ChronosColors.InkMuted)
            }
            Button(
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = ChronosColors.Sage),
                onClick = {
                    scope.launch {
                        container.periodOverrideDao.upsert(
                            PeriodOverride(
                                date = period.date,
                                period = period.period,
                                overrideType = "personal_leave",
                                leaveSubtype = leaveSubtype,
                                title = leaveSubtype,
                                releaseToFreeSlot = releaseFree
                            )
                        )
                        onDismiss()
                    }
                }
            ) { Text("登記請假") }

            HorizontalDivider(color = ChronosColors.Divider)

            // Official leave section
            Text("登記公假抽離（預設鎖定，不計入扣考）", style = MaterialTheme.typography.labelLarge, color = ChronosColors.Amber)
            OutlinedTextField(
                value = officialTitle,
                onValueChange = { officialTitle = it },
                label = { Text("事由（例如：科展集訓）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = officialLocation,
                onValueChange = { officialLocation = it },
                label = { Text("地點（選填）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("連續節數：", style = MaterialTheme.typography.bodySmall, color = ChronosColors.InkMuted)
                listOf(1, 2, 3).forEach { n ->
                    FilterChip(
                        selected = multiPeriodCount == n,
                        onClick = { multiPeriodCount = n },
                        label = { Text("${n}節") }
                    )
                }
            }
            Button(
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = ChronosColors.Amber),
                enabled = officialTitle.isNotBlank(),
                onClick = {
                    scope.launch {
                        val groupId = if (multiPeriodCount > 1) UuidV7.generate() else null
                        val order = listOf(0, 1, 2, 3, 4, 99, 5, 6, 7, 8)
                        val startIdx = order.indexOf(period.period).coerceAtLeast(0)
                        val targets = order.drop(startIdx).take(multiPeriodCount)
                        val list = targets.map { p ->
                            PeriodOverride(
                                date = period.date,
                                period = p,
                                overrideType = "official_leave",
                                leaveSubtype = "公假",
                                title = officialTitle.trim(),
                                location = officialLocation.trim().ifBlank { null },
                                releaseToFreeSlot = false,
                                groupId = groupId
                            )
                        }
                        container.periodOverrideDao.upsertAll(list)
                        onDismiss()
                    }
                }
            ) { Text("登記公假抽離") }

            Spacer(Modifier.height(16.dp))
        }
    }
}
