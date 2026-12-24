package com.example.timetable.ui.timetable

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.timetable.data.AppContainer
import com.example.timetable.data.AppSettings
import com.example.timetable.data.PeriodTime
import com.example.timetable.data.Subject
import com.example.timetable.data.SubjectCategory
import com.example.timetable.data.chronos.*
import com.example.timetable.ui.chronos.ChronosColors
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.*

private enum class TimetableTab(val label: String) {
    WEEKLY("週課表"),
    TODAY("今日節次")
}

private data class AccentPalette(val bg: Color, val stripe: Color)

private val SoftAccentPalettes = listOf(
    AccentPalette(Color(0xFFE6F0EA), Color(0xFF2F5D46)),
    AccentPalette(Color(0xFFF6EFE2), Color(0xFF9C7233)),
    AccentPalette(Color(0xFFE5ECEF), Color(0xFF476978)),
    AccentPalette(Color(0xFFF3ECE6), Color(0xFF8C5B42)),
    AccentPalette(Color(0xFFECEAEF), Color(0xFF6B5D7A)),
    AccentPalette(Color(0xFFE8EEE9), Color(0xFF4B7059))
)

/**
 * 模組 B 全新課表頁：
 * - 頂部當日全天活動橫幅（區分學校／個人）＋「已自動投影為今日時間軸鎖定行程」提示條＋「日曆來源」與「週三 5–6 節」按鈕
 * - [週課表 | 今日節次] 分段切換器
 * - 週課表：無雜亂格線粉彩圓角卡片、今日欄位 #2F5D46 高亮、獨立虛線「午休 12:00–13:05」列、學校覆蓋與個人重疊明確標記
 * - 今日節次：寬敞單欄卡片（含早自習 0、1–8、午休 99），顯示教室、老師、對齊活動與進行中／下一節進度條
 * - 節次詳情 Bottom Sheet：原課程＋日曆事件詳情＋一鍵請假／公假抽離／復原正常上課
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun TimetableScreen(
    viewModel: TimetableViewModel,
    homeworkViewModel: com.example.timetable.ui.homework.HomeworkViewModel,
    container: AppContainer? = null,
    onMoreEdit: (Long) -> Unit,
    onOpenToday: () -> Unit = {},
    onOpenCalendarSources: () -> Unit = {}
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsState()
    val zone = ChronosJson.TAIPEI_ZONE
    val todayDate = remember { LocalDate.now(zone) }
    val todayStr = todayDate.toString()

    val settings by (container?.preferencesManager?.settings?.collectAsState(initial = AppSettings())
        ?: remember { mutableStateOf(AppSettings()) })
    val subjectsList by (container?.subjectDao?.observeAll()?.collectAsState(initial = emptyList())
        ?: remember { mutableStateOf(emptyList()) })
    val entriesList by (container?.timetableDao?.observeAll()?.collectAsState(initial = emptyList())
        ?: remember { mutableStateOf(emptyList()) })
    val scheduleEvents by (container?.scheduleEventDao?.observeAll()?.collectAsState(initial = emptyList())
        ?: remember { mutableStateOf(emptyList()) })
    val calendarRulesToday by (container?.schoolCalendarRuleDao?.observeByDate(todayStr)?.collectAsState(initial = emptyList())
        ?: remember { mutableStateOf(emptyList()) })
    val overridesToday by (container?.periodOverrideDao?.observeByDate(todayStr)?.collectAsState(initial = emptyList())
        ?: remember { mutableStateOf(emptyList()) })

    // Load week calendar events safely (Mon–Fri)
    val mondayDate = remember(todayDate) { todayDate.minusDays((todayDate.dayOfWeek.value - 1).toLong()) }
    val externalWeekEvents = remember(settings.schoolCalendarIds, settings.personalCalendarIds, settings.importedIcsEventsJson, mondayDate) {
        CalendarRepository.loadExternalEvents(context, settings, mondayDate, mondayDate.plusDays(6), zone)
    }

    val todayAlignment = remember(
        todayDate, subjectsList, entriesList, state.periodTimes, scheduleEvents,
        calendarRulesToday, overridesToday, externalWeekEvents
    ) {
        CalendarPeriodAligner.alignDay(
            date = todayDate,
            subjects = subjectsList,
            timetableEntries = entriesList,
            periodTimesList = state.periodTimes,
            scheduleEvents = scheduleEvents,
            calendarRules = calendarRulesToday,
            periodOverrides = overridesToday,
            externalEvents = externalWeekEvents,
            zone = zone
        )
    }

    // Build quick lookup (dayOfWeek 1..5, period) -> AlignedPeriod for weekly overlay indicators
    val weeklyAlignMap = remember(
        mondayDate, subjectsList, entriesList, state.periodTimes, scheduleEvents, externalWeekEvents
    ) {
        val map = mutableMapOf<Pair<Int, Int>, AlignedPeriod>()
        for (dow in 1..5) {
            val d = mondayDate.plusDays((dow - 1).toLong())
            val al = CalendarPeriodAligner.alignDay(
                date = d,
                subjects = subjectsList,
                timetableEntries = entriesList,
                periodTimesList = state.periodTimes,
                scheduleEvents = scheduleEvents,
                calendarRules = emptyList(),
                periodOverrides = if (d == todayDate) overridesToday else emptyList(),
                externalEvents = externalWeekEvents,
                zone = zone
            )
            al.periods.forEach { ap -> map[dow to ap.base.period] = ap }
        }
        map
    }

    var activeTab by remember { mutableStateOf(TimetableTab.WEEKLY) }
    var selectedKey by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var showWedInfoDialog by remember { mutableStateOf(false) }

    val periodMap = remember(state.periodTimes) { state.periodTimes.associateBy { it.period } }
    val days = listOf("週一", "週二", "週三", "週四", "週五")
    val hScroll = rememberScrollState()
    val snackbarHost = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val hasAllDay = todayAlignment.allDaySchoolEvents.isNotEmpty() || todayAlignment.allDayPersonalEvents.isNotEmpty()

    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
            // Top bar title
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "課表",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    if (state.subtitle.isNotEmpty()) {
                        Text(state.subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(
                        onClick = onOpenCalendarSources,
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.2f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Default.Sync, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                            Text("日曆來源", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Surface(
                        onClick = { showWedInfoDialog = true },
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        border = BorderStroke(1.dp, ChronosColors.Amber.copy(alpha = 0.25f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Default.CalendarMonth, contentDescription = null, tint = ChronosColors.Amber, modifier = Modifier.size(14.dp))
                            Text("週三 5–6 節", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = ChronosColors.Amber)
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // All-day event banner (school / personal)
            if (hasAllDay) {
                Surface(
                    color = if (todayAlignment.isSchoolHoliday) ChronosColors.DangerBg else ChronosColors.AmberBg,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, (if (todayAlignment.isSchoolHoliday) ChronosColors.Danger else ChronosColors.Amber).copy(alpha = 0.25f)),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (todayAlignment.allDaySchoolEvents.isNotEmpty()) {
                            Text(
                                "學校全天：" + todayAlignment.allDaySchoolEvents.joinToString("、") { it.title } +
                                    if (todayAlignment.isSchoolHoliday) "（放假／停課日，可清空今日鎖定）" else "",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (todayAlignment.isSchoolHoliday) ChronosColors.Danger else ChronosColors.Amber
                            )
                        }
                        if (todayAlignment.allDayPersonalEvents.isNotEmpty()) {
                            Text(
                                "個人全天：" + todayAlignment.allDayPersonalEvents.joinToString("、") { it.title },
                                fontSize = 12.sp,
                                color = ChronosColors.InkMuted
                            )
                        }
                    }
                }
            }

            // Locked projection hint bar
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().clickable { onOpenToday() }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "已自動投影為今日時間軸鎖定行程",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                    Text("查看時間軸", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                }
            }

            Spacer(Modifier.height(10.dp))

            // [週課表 | 今日節次] Segmented Switcher
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(14.dp))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                TimetableTab.entries.forEach { tab ->
                    val selected = tab == activeTab
                    Surface(
                        onClick = { activeTab = tab },
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(modifier = Modifier.padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                            Text(
                                tab.label,
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            if (activeTab == TimetableTab.WEEKLY) {
                WeeklyGridView(
                    state = state,
                    periodMap = periodMap,
                    days = days,
                    hScroll = hScroll,
                    weeklyAlignMap = weeklyAlignMap,
                    onClickPeriod = { day, period -> selectedKey = day to period },
                    onLunchClick = { selectedKey = (state.todayColumn?.takeIf { it in 1..5 } ?: 1) to 99 },
                    modifier = Modifier.weight(1f)
                )
            } else {
                TodayPeriodsView(
                    alignedPeriods = todayAlignment.periods,
                    onClickPeriod = { period ->
                        selectedKey = (todayDate.dayOfWeek.value.coerceIn(1, 5)) to period
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
        SnackbarHost(hostState = snackbarHost, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp))
    }

    if (showWedInfoDialog) {
        AlertDialog(
            containerColor = MaterialTheme.colorScheme.surface,
            onDismissRequest = { showWedInfoDialog = false },
            title = { Text("學校行事曆（週三 5–6 節）", fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    "優先順序：單日請假／公假 ＞ 學校日曆事件 ＞ 週三 5–6 節手動規則。\n\n前往「日曆來源」可訂閱平鎮高中行事曆或匯入 .ics；也可到「今日」時間軸點擊週三 5–6 節 1 秒快選。",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(onClick = { showWedInfoDialog = false; onOpenCalendarSources() }) { Text("設定日曆來源") }
            },
            dismissButton = {
                TextButton(onClick = { showWedInfoDialog = false; onOpenToday() }) { Text("前往今日") }
            }
        )
    }

    selectedKey?.let { (day, period) ->
        val aligned = weeklyAlignMap[day to period]
            ?: todayAlignment.periods.firstOrNull { it.base.period == period }
        val entry = state.entries[day to period]
        val subject = entry?.let { state.subjects[it.subjectId] }
        val periodTime = state.periodTimes.find { it.period == period }
        val targetDateStr = if (day == todayDate.dayOfWeek.value) todayStr else mondayDate.plusDays((day - 1).toLong()).toString()

        ModalBottomSheet(
            onDismissRequest = { selectedKey = null },
            containerColor = MaterialTheme.colorScheme.surface,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Header: original course + aligned calendar event details
                Text(
                    "${TimetableProjectionEngine.periodLabel(period)}（${periodTime?.startTime ?: "--:--"}–${periodTime?.endTime ?: "--:--"}）",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    aligned?.displayTitle ?: subject?.name ?: if (period == 99) "午休" else "空堂",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (aligned?.originalSubjectName != null) {
                    Text("原固定課程：${aligned.originalSubjectName}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                // Calendar event info badges
                aligned?.schoolCalendarEvent?.let { ev ->
                    Surface(color = ChronosColors.SageLight, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "學校日曆覆蓋：${ev.title}" + (ev.location?.let { "\n地點：$it" } ?: ""),
                            fontSize = 12.sp, color = ChronosColors.Sage,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
                aligned?.personalOverlapEvent?.let { ev ->
                    Surface(color = ChronosColors.AmberBg, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "個人 Google 日曆重疊：${ev.title}（${RescheduleEngine.formatHm(ev.startAt)}–${RescheduleEngine.formatHm(ev.endAt)}）",
                            fontSize = 12.sp, color = ChronosColors.Amber,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                // 1-tap override actions: 請假 / 公假抽離 / 復原正常上課
                if (container != null) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            modifier = Modifier.weight(1f),
                            onClick = {
                                scope.launch {
                                    container.periodOverrideDao.upsert(
                                        PeriodOverride(
                                            date = targetDateStr,
                                            period = period,
                                            overrideType = "personal_leave",
                                            leaveSubtype = "事假",
                                            title = "事假",
                                            releaseToFreeSlot = true
                                        )
                                    )
                                    selectedKey = null
                                    snackbarHost.showSnackbar("已標記今日請假（釋出可用空檔）")
                                }
                            }
                        ) { Text("標記請假", fontSize = 12.sp) }

                        Button(
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = ChronosColors.Amber),
                            onClick = {
                                scope.launch {
                                    val reason = aligned?.personalOverlapEvent?.title ?: "公假抽離"
                                    container.periodOverrideDao.upsert(
                                        PeriodOverride(
                                            date = targetDateStr,
                                            period = period,
                                            overrideType = "official_leave",
                                            leaveSubtype = "公假",
                                            title = reason,
                                            releaseToFreeSlot = false
                                        )
                                    )
                                    selectedKey = null
                                    snackbarHost.showSnackbar("已標記公假抽離（不計入扣考）")
                                }
                            }
                        ) { Text("公假抽離", fontSize = 12.sp) }
                    }
                    if (aligned?.base?.override != null) {
                        val ov = aligned.base.override
                        TextButton(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                scope.launch {
                                    container.periodOverrideDao.softDeleteById(ov.id)
                                    selectedKey = null
                                    snackbarHost.showSnackbar("已復原正常上課")
                                }
                            }
                        ) { Text("復原正常上課", color = ChronosColors.Sage, fontWeight = FontWeight.SemiBold) }
                    }
                    // Module 3: 1-tap Jump to Pingzhen HS Leave System with clipboard summary
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            val leaveTypeLabel = aligned?.base?.override?.leaveSubtype ?: "請假／公假"
                            val summary = "日期：$targetDateStr\n節次：${TimetableProjectionEngine.periodLabel(period)}\n科目：${subject?.name ?: "午休/空堂"}\n假別：$leaveTypeLabel"
                            val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("請假摘要", summary))
                            android.widget.Toast.makeText(context, "已複製請假摘要，正在開啟請假系統", android.widget.Toast.LENGTH_SHORT).show()
                            val url = settings.leaveSystemUrl.ifBlank { "https://www.pjhs.tyc.edu.tw/" }
                            runCatching {
                                context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
                            }
                        }
                    ) {
                        Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp), tint = ChronosColors.Sage)
                        Spacer(Modifier.width(6.dp))
                        Text("前往學校請假系統（自動複製摘要）", fontSize = 12.sp, color = ChronosColors.Sage)
                    }
                }

                if (period in 1..8) {
                    HorizontalDivider(color = ChronosColors.Divider)
                    ClassDetailSheet(
                        day = day,
                        period = period,
                        subject = subject,
                        periodTime = periodTime,
                        vm = homeworkViewModel,
                        onDismiss = { selectedKey = null },
                        onSaved = { msg ->
                            selectedKey = null
                            scope.launch { snackbarHost.showSnackbar(msg) }
                        },
                        onMoreEdit = { id -> selectedKey = null; onMoreEdit(id) },
                        isTutoring = entry?.isTutoring == true
                    )
                } else {
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WeeklyGridView(
    state: TimetableUiState,
    periodMap: Map<Int, PeriodTime>,
    days: List<String>,
    hScroll: androidx.compose.foundation.ScrollState,
    weeklyAlignMap: Map<Pair<Int, Int>, AlignedPeriod>,
    onClickPeriod: (Int, Int) -> Unit,
    onLunchClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.5.dp, ChronosColors.Divider)
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(vertical = 10.dp, horizontal = 6.dp)) {
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(hScroll)) {
                Box(modifier = Modifier.width(56.dp).padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                    Text("節", fontSize = 11.sp, color = ChronosColors.InkMuted)
                }
                days.forEachIndexed { idx, label ->
                    val dayNum = idx + 1
                    val isToday = state.todayColumn == dayNum
                    Box(
                        modifier = Modifier
                            .width(84.dp)
                            .padding(horizontal = 3.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isToday) ChronosColors.Sage else Color.Transparent)
                            .padding(vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            label,
                            fontSize = 13.sp,
                            fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
                            color = if (isToday) Color.White else ChronosColors.Ink
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Box(modifier = Modifier.weight(1f).horizontalScroll(hScroll)) {
                LazyColumn(
                    modifier = Modifier.width(476.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                    contentPadding = PaddingValues(bottom = 12.dp)
                ) {
                    itemsIndexed(state.visiblePeriods) { _, period ->
                        if (period == 5) {
                            DashedLunchRow(onClick = onLunchClick)
                        }
                        val pt = periodMap[period]
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.width(56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("$period", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = ChronosColors.Ink)
                                Text(pt?.startTime ?: "--", fontSize = 10.sp, color = ChronosColors.InkMuted)
                            }
                            days.forEachIndexed { idx, _ ->
                                val day = idx + 1
                                val entry = state.entries[day to period]
                                val subject = entry?.let { state.subjects[it.subjectId] }
                                val aligned = weeklyAlignMap[day to period]
                                val palette = when {
                                    aligned?.isSchoolOverridden == true -> AccentPalette(ChronosColors.SageLight, ChronosColors.Sage)
                                    aligned?.base?.override?.overrideType == "official_leave" -> AccentPalette(ChronosColors.AmberBg, ChronosColors.Amber)
                                    aligned?.base?.override?.overrideType == "personal_leave" -> AccentPalette(ChronosColors.CardMuted, ChronosColors.InkMuted)
                                    else -> subjectPalette(subject)
                                }
                                val displayLabel = when {
                                    aligned?.isSchoolOverridden == true -> aligned.displayTitle.take(4)
                                    aligned?.base?.override != null -> aligned.displayTitle.take(4)
                                    subject != null -> compactName(subject.name)
                                    else -> ""
                                }

                                Box(
                                    modifier = Modifier
                                        .width(84.dp)
                                        .height(60.dp)
                                        .padding(horizontal = 3.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (displayLabel.isNotEmpty()) palette.bg else Color.Transparent)
                                        .combinedClickable(onClick = { onClickPeriod(day, period) })
                                ) {
                                    if (displayLabel.isNotEmpty()) {
                                        Box(
                                            modifier = Modifier.width(3.dp).fillMaxHeight().background(palette.stripe).align(Alignment.CenterStart)
                                        )
                                        Column(
                                            modifier = Modifier.fillMaxSize().padding(start = 7.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                                            verticalArrangement = Arrangement.Center,
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Text(
                                                displayLabel,
                                                fontSize = 12.sp,
                                                lineHeight = 14.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = ChronosColors.Ink,
                                                textAlign = TextAlign.Center,
                                                maxLines = 2
                                            )
                                            if (aligned?.isSchoolOverridden == true) {
                                                Text("校曆", fontSize = 9.sp, color = ChronosColors.Sage, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                        Icon(
                                            Icons.Default.Lock,
                                            contentDescription = "已鎖定",
                                            tint = palette.stripe.copy(alpha = 0.55f),
                                            modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).size(9.dp)
                                        )
                                        if (aligned?.hasPersonalOverlap == true) {
                                            Box(
                                                Modifier.align(Alignment.TopEnd).padding(4.dp).size(7.dp).clip(CircleShape).background(ChronosColors.Danger)
                                            )
                                        } else if ((day to period) in state.hwDots || (day to period) in state.examDots) {
                                            Box(
                                                Modifier.align(Alignment.TopEnd).padding(4.dp).size(6.dp).clip(CircleShape)
                                                    .background(if ((day to period) in state.examDots) ChronosColors.Amber else ChronosColors.Sage)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LegendItem(ChronosColors.Sage, "學校行事曆覆蓋")
                            LegendItem(ChronosColors.Danger, "個人日曆重疊")
                            LegendItem(ChronosColors.Amber, "考試")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DashedLunchRow(onClick: () -> Unit) {
    val lineColor = ChronosColors.Amber.copy(alpha = 0.55f)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(1.dp)) {
            drawLine(
                color = lineColor,
                start = Offset(0f, 0f),
                end = Offset(size.width, 0f),
                strokeWidth = 2f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
            )
        }
        Surface(color = ChronosColors.Card, shape = RoundedCornerShape(8.dp)) {
            Text(
                "午休 12:00–13:05 · 點擊請假／公假",
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = ChronosColors.Amber,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun TodayPeriodsView(
    alignedPeriods: List<AlignedPeriod>,
    onClickPeriod: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val fmt = remember { DateTimeFormatter.ofPattern("HH:mm") }
    val nowTime = remember { LocalTime.now() }
    val nextIndex = remember(alignedPeriods, nowTime) {
        alignedPeriods.indexOfFirst { ap ->
            runCatching { LocalTime.parse(ap.base.startTime, fmt).isAfter(nowTime) }.getOrDefault(false)
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        itemsIndexed(alignedPeriods) { idx, ap ->
            val p = ap.base
            val startT = runCatching { LocalTime.parse(p.startTime, fmt) }.getOrNull()
            val endT = runCatching { LocalTime.parse(p.endTime, fmt) }.getOrNull()
            val isCurrent = startT != null && endT != null && !nowTime.isBefore(startT) && nowTime.isBefore(endT)
            val isNext = !isCurrent && idx == nextIndex
            val progress = if (isCurrent && startT != null && endT != null) {
                val total = Duration.between(startT, endT).toMinutes().coerceAtLeast(1)
                Duration.between(startT, nowTime).toMinutes().coerceIn(0, total).toFloat() / total.toFloat()
            } else 0f

            val cardBg = when {
                isCurrent -> ChronosColors.SageLight
                ap.isSchoolOverridden -> Color(0xFFEDF5F0)
                ap.hasPersonalOverlap -> ChronosColors.AmberBg
                else -> ChronosColors.Card
            }

            Card(
                onClick = { onClickPeriod(p.period) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = cardBg),
                border = BorderStroke(
                    width = if (isCurrent) 1.5.dp else 1.dp,
                    color = if (isCurrent) ChronosColors.Sage else if (ap.hasPersonalOverlap) ChronosColors.Danger.copy(alpha = 0.4f) else ChronosColors.Divider
                )
            ) {
                Column(Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.width(64.dp)) {
                            Text(p.startTime, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = if (isCurrent) ChronosColors.Sage else ChronosColors.Ink)
                            Text(p.endTime, fontSize = 11.sp, color = ChronosColors.InkMuted)
                        }
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(42.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(if (ap.hasPersonalOverlap) ChronosColors.Danger else if (ap.isLocked) ChronosColors.Sage else ChronosColors.Amber)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(p.label, fontSize = 11.sp, color = ChronosColors.InkMuted)
                                if (ap.isSchoolOverridden) {
                                    Surface(color = ChronosColors.Sage, shape = RoundedCornerShape(6.dp)) {
                                        Text("學校行事曆", fontSize = 9.sp, color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp))
                                    }
                                }
                                if (isCurrent) {
                                    Surface(color = ChronosColors.Sage, shape = RoundedCornerShape(6.dp)) {
                                        Text("進行中", fontSize = 9.sp, color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp))
                                    }
                                } else if (isNext) {
                                    Surface(color = ChronosColors.AmberBg, shape = RoundedCornerShape(6.dp)) {
                                        Text("下一節", fontSize = 9.sp, color = ChronosColors.Amber, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp))
                                    }
                                }
                            }
                            Text(ap.displayTitle, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = ChronosColors.Ink)
                            if (ap.originalSubjectName != null) {
                                Text("原課程：${ap.originalSubjectName}", fontSize = 11.sp, color = ChronosColors.InkMuted)
                            }
                            if (!ap.displayLocation.isNullOrBlank()) {
                                Text(ap.displayLocation!!, fontSize = 12.sp, color = ChronosColors.InkMuted)
                            }
                            ap.personalOverlapEvent?.let { ov ->
                                Spacer(Modifier.height(4.dp))
                                Surface(color = ChronosColors.DangerBg, shape = RoundedCornerShape(6.dp)) {
                                    Text(
                                        "日曆重疊：${ov.title}",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = ChronosColors.Danger,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                        if (ap.isLocked) {
                            Icon(Icons.Default.Lock, contentDescription = "已鎖定", tint = ChronosColors.InkMuted.copy(alpha = 0.5f), modifier = Modifier.size(14.dp))
                        }
                    }
                    if (isCurrent) {
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                            color = ChronosColors.Sage,
                            trackColor = Color.White
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LegendItem(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(color))
        Text(label, fontSize = 11.sp, color = ChronosColors.InkMuted)
    }
}

private fun subjectPalette(subject: Subject?): AccentPalette {
    if (subject == null) return AccentPalette(Color.Transparent, ChronosColors.Divider)
    if (subject.category == SubjectCategory.FIXED) return AccentPalette(ChronosColors.AmberBg, ChronosColors.Amber)
    return SoftAccentPalettes[(subject.id.toInt() and 0x7FFF) % SoftAccentPalettes.size]
}

private fun compactName(name: String): String {
    val clean = when (name) {
        "彈性時間_自主學習" -> "自主學習"
        "公民與社會" -> "公民社會"
        else -> name.replace("Ⅰ", "").replace("Ⅱ", "").replace("_", "").trim()
    }
    return if (clean.length > 4) clean.take(4) else clean
}
