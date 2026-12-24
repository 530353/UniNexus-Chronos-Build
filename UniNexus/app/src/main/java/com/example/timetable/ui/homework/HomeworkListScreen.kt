package com.example.timetable.ui.homework

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.app.DatePickerDialog
import com.example.timetable.data.HomeworkWithItems
import com.example.timetable.ui.parseColor
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Schedule
import com.example.timetable.ui.chronos.ChronosColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeworkListScreen(
    viewModel: HomeworkViewModel,
    onEdit: (Long) -> Unit,
    onAdd: () -> Unit,
    onScheduleToTimeline: (com.example.timetable.data.Homework) -> Unit = {}
) {
    val list by viewModel.homeworks.collectAsState()
    val subjects by viewModel.subjects.collectAsState()
    val subjectMap = remember(subjects) { subjects.associateBy { it.id } }

    val cal = remember { Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) } }
    val todayStart = cal.timeInMillis
    val tomorrowStart = todayStart + 86400000L
    val dayAfter = todayStart + 2 * 86400000L
    val weekEnd = todayStart + 7 * 86400000L

    val sections = remember(list) {
        val undone = list.filter { !it.homework.isDone }
        val overdue = undone.filter { it.homework.dueAt < todayStart }.sortedBy { it.homework.dueAt }
        val today = undone.filter { it.homework.dueAt in todayStart until tomorrowStart }.sortedBy { it.homework.dueAt }
        val tomorrow = undone.filter { it.homework.dueAt in tomorrowStart until dayAfter }.sortedBy { it.homework.dueAt }
        val thisWeek = undone.filter { it.homework.dueAt in dayAfter until weekEnd }.sortedBy { it.homework.dueAt }
        val later = undone.filter { it.homework.dueAt >= weekEnd }.sortedBy { it.homework.dueAt }
        listOf(
            Triple("逾期", overdue, ChronosColors.Danger),
            Triple("今日要交", today, ChronosColors.Sage),
            Triple("明天要交", tomorrow, ChronosColors.Amber),
            Triple("本週", thisWeek, ChronosColors.InkMuted),
            Triple("之後", later, ChronosColors.InkMuted)
        ).filter { it.second.isNotEmpty() }
    }
    val doneList = remember(list) { list.filter { it.homework.isDone }.sortedByDescending { it.homework.dueAt } }
    val snackbarHost = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showDone by remember { mutableStateOf(false) }
    var confirmHw by remember { mutableStateOf<HomeworkWithItems?>(null) }
    var detailHw by remember { mutableStateOf<HomeworkWithItems?>(null) }
    val haptic = LocalHapticFeedback.current

    val weeklyRate by viewModel.weeklyRate.collectAsState()
    val rateText = if (weeklyRate < 0) "本週尚無作業" else "本週完成率 ${(weeklyRate * 100).toInt()}%"
    var quickText by remember { mutableStateOf("") }
    var quickSelected by remember { mutableStateOf<Long?>(null) }
    var quickDates by remember { mutableStateOf<List<Long>>(emptyList()) }
    var quickDate by remember { mutableStateOf<Long?>(null) }
    var showQuickDatePicker by remember { mutableStateOf(false) }

    LaunchedEffect(subjects) {
        if (quickSelected == null && subjects.isNotEmpty()) {
            quickSelected = subjects.firstOrNull { it.category.name != "FIXED" }?.id
        }
    }
    LaunchedEffect(quickSelected) {
        val sid = quickSelected
        if (sid != null) {
            val dates = viewModel.upcomingSessions(sid, 4)
            quickDates = dates
            quickDate = dates.firstOrNull()
        } else {
            quickDates = emptyList()
            quickDate = null
        }
    }
    val todayOnly = list.count { !it.homework.isDone && it.homework.dueAt in todayStart until tomorrowStart }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHost) },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onAdd,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = Color.White,
                shape = CircleShape
            ) { Icon(Icons.Default.Add, contentDescription = "新增作業") }
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "今日待交 $todayOnly 筆",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        rateText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            if (list.isEmpty()) {
                Column(
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text("還沒有作業", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "點右下角 ＋ 或使用下方快速新增列記下第一筆作業",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(vertical = 10.dp)
                    )
                    Button(onClick = onAdd, shape = RoundedCornerShape(12.dp)) { Text("新增作業") }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    sections.forEach { (title, itemsIn, color) ->
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(title, color = color, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.width(8.dp))
                                Surface(color = color.copy(alpha = 0.12f), shape = RoundedCornerShape(8.dp)) {
                                    Text(
                                        "${itemsIn.size}",
                                        fontSize = 11.sp,
                                        color = color,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }
                        items(itemsIn, key = { it.homework.id }) { hw ->
                            val sub = subjectMap[hw.homework.subjectId]
                            HomeworkCardChronos(
                                hw = hw,
                                subjectName = sub?.name ?: "—",
                                color = sub?.color ?: "#90CAF9",
                                onToggle = {
                                    val undone = hw.items.count { !it.isDone }
                                    if (undone > 0) confirmHw = hw
                                    else {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        viewModel.setDone(hw.homework.id, true)
                                    }
                                },
                                onClick = { detailHw = hw },
                                onSchedule = {
                                    onScheduleToTimeline(hw.homework)
                                    scope.launch {
                                        snackbarHost.showSnackbar("已將「${hw.homework.title}」排入今日時間軸")
                                    }
                                }
                            )
                        }
                    }
                    if (doneList.isNotEmpty()) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable { showDone = !showDone }.padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("已完成 ${doneList.size} 筆", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(if (showDone) " ▲" else " ▼", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        if (showDone) {
                            items(doneList, key = { it.homework.id }) { hw ->
                                val sub = subjectMap[hw.homework.subjectId]
                                HomeworkCardChronos(
                                    hw = hw,
                                    subjectName = sub?.name ?: "—",
                                    color = sub?.color ?: "#90CAF9",
                                    isDone = true,
                                    onToggle = { viewModel.setDone(hw.homework.id, false) },
                                    onClick = { detailHw = hw },
                                    onSchedule = {}
                                )
                            }
                        }
                    }
                    item { Spacer(Modifier.height(72.dp)) }
                }
            }

            QuickAddBar(
                subjects = subjects,
                selectedId = quickSelected,
                onSelect = { quickSelected = it },
                text = quickText,
                onTextChange = { quickText = it },
                dateOptions = quickDates,
                selectedDate = quickDate,
                onSelectDate = { quickDate = it },
                onPickLater = { showQuickDatePicker = true },
                onDone = {
                    if (quickText.isBlank() || quickSelected == null) return@QuickAddBar
                    val sid = quickSelected!!
                    val title = quickText.trim()
                    scope.launch {
                        val due = quickDate ?: viewModel.nextDueForSubject(sid)
                        val bind = viewModel.bindingForDate(sid, due)
                        viewModel.addHomework(
                            sid, title, com.example.timetable.data.HomeworkType.ASSIGNMENT, null, due, false, true, true, emptyList(),
                            classDay = bind?.first, classPeriod = bind?.second, classDate = startOfDayMillis(due)
                        )
                        val subName = subjectMap[sid]?.name ?: ""
                        val diff = due - System.currentTimeMillis()
                        val tag = when {
                            diff < 86400000 -> "今天要交"
                            diff < 2 * 86400000 -> "明天要交"
                            else -> SimpleDateFormat("MM/dd", Locale.getDefault()).format(Date(due)) + "要交"
                        }
                        quickText = ""
                        val res = snackbarHost.showSnackbar("已記下：$subName $title · $tag", actionLabel = "編輯")
                        if (res == SnackbarResult.ActionPerformed) {
                            val newest = viewModel.homeworks.value.filter { it.homework.title == title && it.homework.subjectId == sid }.maxByOrNull { it.homework.id }
                            newest?.let { onEdit(it.homework.id) }
                        }
                    }
                }
            )
            if (showQuickDatePicker) {
                QuickDatePickerDialog(
                    onDismiss = { showQuickDatePicker = false },
                    onPicked = { millis ->
                        showQuickDatePicker = false
                        quickDates = (quickDates + millis).distinct().sorted()
                        quickDate = millis
                    }
                )
            }
        }
    }
    if (confirmHw != null) {
        val undone = confirmHw!!.items.count { !it.isDone }
        AlertDialog(
            containerColor = MaterialTheme.colorScheme.surface,
            onDismissRequest = { confirmHw = null },
            title = { Text("確認完成") },
            text = { Text("還有 $undone 個子項目未完成，全部標記完成嗎？") },
            confirmButton = {
                TextButton(onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    viewModel.setDone(confirmHw!!.homework.id, true)
                    confirmHw = null
                }) { Text("全部完成") }
            },
            dismissButton = { TextButton(onClick = { confirmHw = null }) { Text("取消") } }
        )
    }
    detailHw?.let { stale ->
        val live = list.find { it.homework.id == stale.homework.id } ?: stale
        val subName = subjectMap[live.homework.subjectId]?.name ?: "—"
        ModalBottomSheet(onDismissRequest = { detailHw = null }, containerColor = MaterialTheme.colorScheme.surface) {
            HomeworkDetailSheet(hw = live, subjectName = subName, viewModel = viewModel, onMoreEdit = { detailHw = null; onEdit(live.homework.id) }, onDismiss = { detailHw = null })
        }
    }
}

@Composable
private fun HomeworkCardChronos(
    hw: HomeworkWithItems,
    subjectName: String,
    color: String,
    isDone: Boolean = hw.homework.isDone,
    onToggle: () -> Unit,
    onClick: () -> Unit,
    onSchedule: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val scale by animateFloatAsState(targetValue = if (isDone) 0.99f else 1f, label = "check-scale")
    val tag = dueTag(hw.homework.dueAt)
    val todayMidnight = remember {
        Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }
    val tagColor = when {
        hw.homework.dueAt < todayMidnight -> ChronosColors.Danger
        tag == "今天" || tag == "明天" -> ChronosColors.Amber
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().alpha(if (isDone) 0.6f else 1f).graphicsLayer(scaleX = scale, scaleY = scale),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Checkbox(
                    checked = isDone,
                    onCheckedChange = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onToggle()
                    },
                    modifier = Modifier.size(36.dp)
                )
                Spacer(Modifier.width(4.dp))
                Box(Modifier.size(9.dp).clip(CircleShape).background(parseColor(color)))
                Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                    Text(
                        hw.homework.title,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                    Text(
                        "$subjectName · 預估 ${hw.homework.estimatedMinutes ?: 40}m" +
                            if (hw.items.isNotEmpty()) " · ${hw.items.count { it.isDone }}/${hw.items.size} 項" else "",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(color = tagColor.copy(alpha = 0.12f), shape = RoundedCornerShape(8.dp)) {
                    Text(
                        tag,
                        color = tagColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
            if (!isDone) {
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = onSchedule,
                    modifier = Modifier.height(36.dp),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = Color.White
                    )
                ) {
                    Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("排入今日時間軸", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun QuickDatePickerDialog(onDismiss: () -> Unit, onPicked: (Long) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val cal = remember { Calendar.getInstance() }
    DisposableEffect(Unit) {
        try {
            DatePickerDialog(context, { _, y, m, d ->
                cal.set(y, m, d)
                onPicked(cal.timeInMillis)
            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).apply {
                setOnDismissListener { onDismiss() }
                show()
            }
        } catch (_: Exception) { onDismiss() }
        onDispose {}
    }
}

private fun startOfDayMillis(millis: Long): Long {
    return Calendar.getInstance().apply {
        timeInMillis = millis
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}

private fun dueTag(millis: Long): String {
    val cal = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY,0); set(Calendar.MINUTE,0); set(Calendar.SECOND,0); set(Calendar.MILLISECOND,0) }
    val todayStart = cal.timeInMillis
    val tomorrow = todayStart + 86400000
    val dayAfter = todayStart + 2*86400000
    return when {
        millis < todayStart -> "逾期"
        millis < tomorrow -> "今天"
        millis < dayAfter -> "明天"
        millis < todayStart + 3*86400000 -> "後天"
        else -> SimpleDateFormat("MM/dd", Locale.getDefault()).format(Date(millis))
    }
}
