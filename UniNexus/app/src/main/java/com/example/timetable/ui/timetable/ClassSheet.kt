package com.example.timetable.ui.timetable

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.timetable.data.Exam
import com.example.timetable.data.ExamType
import com.example.timetable.data.HomeworkType
import com.example.timetable.data.HomeworkWithItems
import com.example.timetable.data.PeriodTime
import com.example.timetable.data.ScheduleEvent
import com.example.timetable.data.ScheduleType
import com.example.timetable.data.Subject
import com.example.timetable.data.SubjectCategory
import com.example.timetable.ui.homework.HomeworkViewModel
import com.example.timetable.ui.homework.typeIcon
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

private enum class SheetMode { LIST, HW_FORM, EXAM_FORM, EVENT_FORM }

private fun dowOf(millis: Long): Int? {
    val cal = Calendar.getInstance().apply { timeInMillis = millis }
    return when (cal.get(Calendar.DAY_OF_WEEK)) {
        Calendar.MONDAY -> 1; Calendar.TUESDAY -> 2; Calendar.WEDNESDAY -> 3
        Calendar.THURSDAY -> 4; Calendar.FRIDAY -> 5; else -> null
    }
}

private fun todayStartMillis(): Long {
    return Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}

/** 本週該星期的日期（00:00），供行程預設用 */
private fun sessionDateThisWeek(day: Int): Long {
    val cal = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }
    val target = when (day) {
        1 -> Calendar.MONDAY; 2 -> Calendar.TUESDAY; 3 -> Calendar.WEDNESDAY
        4 -> Calendar.THURSDAY; else -> Calendar.FRIDAY
    }
    // 找到本週該星期（週一起算）
    while (cal.get(Calendar.DAY_OF_WEEK) != Calendar.MONDAY) cal.add(Calendar.DAY_OF_YEAR, -1)
    while (cal.get(Calendar.DAY_OF_WEEK) != target) cal.add(Calendar.DAY_OF_YEAR, 1)
    return cal.timeInMillis
}

/**
 * M3：課堂詳情 BottomSheet。該堂課作業＋考試列表，三按鈕；
 * 表單在同一視窗內展開（chip 可選、輸入框可聚焦），儲存後自動收回。
 */
@Composable
fun ClassDetailSheet(
    day: Int,
    period: Int,
    subject: Subject?,
    periodTime: PeriodTime?,
    vm: HomeworkViewModel,
    onDismiss: () -> Unit,
    onSaved: (String) -> Unit,
    onMoreEdit: (Long) -> Unit,
    isTutoring: Boolean = false
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val subjects by vm.subjects.collectAsState()
    var mode by remember { mutableStateOf(SheetMode.LIST) }
    var version by remember { mutableStateOf(0) }
    var hws by remember { mutableStateOf<List<HomeworkWithItems>>(emptyList()) }
    var exams by remember { mutableStateOf<List<Exam>>(emptyList()) }
    var expandedExamId by remember { mutableStateOf<Long?>(null) }
    var gradeExamId by remember { mutableStateOf<Long?>(null) }
    val allEvents by vm.events.collectAsState()

    LaunchedEffect(day, period, version) {
        val (h, e) = vm.bindingLists(day, period)
        hws = h
        exams = e
    }

    val dayName = listOf("", "週一", "週二", "週三", "週四", "週五").getOrElse(day) { "週$day" }
    val meta = "$dayName · 第 $period 節 · ${periodTime?.startTime ?: "--"}–${periodTime?.endTime ?: "--"}" +
        (subject?.teacher?.let { " · $it 老師" } ?: "") +
        (subject?.classroom?.let { " · 上課地點：$it" } ?: "")

    Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(modifier = Modifier.width(40.dp).height(4.dp))
        }
        Text(subject?.name ?: "空堂", style = MaterialTheme.typography.titleLarge)
        Text(meta, fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)

        if (mode == SheetMode.LIST) {
            Text("📝 這堂課的作業", fontSize = 14.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            if (hws.isEmpty()) {
                Text("📝 目前沒有這堂課的作業，按下方「＋記作業」馬上記一筆", fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)
            } else {
                hws.forEach { hw ->
                    Row(modifier = Modifier.fillMaxWidth().clickable { onMoreEdit(hw.homework.id) }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = hw.homework.isDone,
                            onCheckedChange = {
                                vm.setDone(hw.homework.id, it)
                                version++
                            },
                            modifier = Modifier.size(48.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${typeIcon(hw.homework.type)} ${hw.homework.title}", fontSize = 14.sp)
                            Text(SimpleDateFormat("MM/dd HH:mm 要交", Locale.getDefault()).format(Date(hw.homework.dueAt)), fontSize = 11.sp, color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                }
            }
            Text("📋 這堂課的考試", fontSize = 14.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            if (exams.isEmpty()) {
                Text("📋 目前沒有這堂課的考試，按下方「＋記考試」馬上記一筆", fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)
            } else {
                exams.forEach { exam ->
                    val subName = subjects.find { it.id == exam.subjectId }?.name ?: ""
                    Column(modifier = Modifier.fillMaxWidth().clickable { expandedExamId = if (expandedExamId == exam.id) null else exam.id }.padding(vertical = 4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = exam.isDone,
                                onCheckedChange = { vm.setExamDone(exam.id, it); version++ },
                                modifier = Modifier.size(48.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text("$subName ${exam.title}", fontSize = 14.sp)
                                val scoreText = if (exam.score != null && exam.fullScore != null) " · ${exam.score}/${exam.fullScore}分" else ""
                                Text("${examTypeLabel(exam.type)} · ${SimpleDateFormat("MM/dd", Locale.getDefault()).format(Date(exam.examAt))}$scoreText", fontSize = 11.sp, color = MaterialTheme.colorScheme.secondary)
                            }
                        }
                        if (expandedExamId == exam.id) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(start = 48.dp)) {
                                Button(onClick = { gradeExamId = exam.id }, modifier = Modifier.height(48.dp)) { Text("登記成績", fontSize = 12.sp) }
                                TextButton(onClick = { vm.deleteExam(exam.id); expandedExamId = null; version++ }, modifier = Modifier.height(48.dp)) { Text("刪除考試", fontSize = 12.sp) }
                            }
                        }
                        if (gradeExamId == exam.id) {
                            GradeEntrySheet(
                                exam = exam,
                                subjectName = subjects.find { it.id == exam.subjectId }?.name ?: "",
                                vm = vm,
                                onDismiss = { gradeExamId = null },
                                onSaved = { msg -> gradeExamId = null; onSaved(msg) }
                            )
                        }
                    }
                }
            }
            // M4：該堂行程（紫點對應，不排提醒）
            val dayEvents = remember(allEvents, day, period) {
                val start = todayStartMillis()
                allEvents.filter { it.period == period && dowOf(it.date) == day && it.date >= start }
                    .sortedBy { it.date }
            }
            Text("🟣 這堂課的行程", fontSize = 14.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            if (dayEvents.isEmpty()) {
                Text("這個時段沒有行程", fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
            } else {
                val evSdf = remember { SimpleDateFormat("MM/dd", Locale.getDefault()) }
                dayEvents.forEach { e ->
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(e.title, fontSize = 14.sp)
                            Text("${scheduleTypeLabel(e.type)} · ${evSdf.format(Date(e.date))}", fontSize = 11.sp, color = MaterialTheme.colorScheme.secondary)
                        }
                        TextButton(onClick = { vm.deleteEvent(e.id); version++ }, modifier = Modifier.height(48.dp)) { Text("刪除", fontSize = 12.sp) }
                    }
                }
            }
            if (subject == null || subject.category != SubjectCategory.FIXED) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { mode = SheetMode.HW_FORM }, modifier = Modifier.weight(1f).height(48.dp)) { Text("＋記作業", fontSize = 14.sp) }
                    Button(onClick = { mode = SheetMode.EXAM_FORM }, modifier = Modifier.weight(1f).height(48.dp)) { Text("＋記考試", fontSize = 14.sp) }
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f).height(48.dp)) { Text("關閉", fontSize = 14.sp) }
                }
                // M4：輔導課格子加「在這節排行程」
                if (isTutoring) {
                    Button(onClick = { mode = SheetMode.EVENT_FORM }, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text("＋在這節排行程", fontSize = 14.sp) }
                }
            } else {
                Text("固定項目只顯示基本資訊", fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
                OutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text("關閉") }
            }
        } else if (mode == SheetMode.HW_FORM) {
            HomeworkInlineForm(
                day = day, period = period, defaultSubjectId = subject?.takeIf { it.category != SubjectCategory.FIXED }?.id,
                subjects = subjects, vm = vm,
                onBack = { mode = SheetMode.LIST },
                onSaved = onSaved
            )
        } else if (mode == SheetMode.EXAM_FORM) {
            ExamInlineForm(
                day = day, period = period, defaultSubjectId = subject?.takeIf { it.category != SubjectCategory.FIXED }?.id,
                subjects = subjects, vm = vm,
                onBack = { mode = SheetMode.LIST },
                onSaved = onSaved
            )
        } else {
            EventSheet(
                date = sessionDateThisWeek(day),
                period = period,
                label = "🟣 在這節排行程（${subject?.name ?: ""} 第 $period 節）",
                vm = vm,
                onDismiss = { mode = SheetMode.LIST },
                onSaved = onSaved
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}

fun examTypeLabel(t: ExamType): String = when (t) {
    ExamType.QUIZ -> "小考"
    ExamType.MIDTERM -> "段考"
    ExamType.MOCK -> "模擬考"
    ExamType.FIRST_MIDTERM -> "第一次段考"
    ExamType.SECOND_MIDTERM -> "第二次段考"
    ExamType.FINAL_EXAM -> "期末考"
}

fun scheduleTypeLabel(t: ScheduleType): String = when (t) {
    ScheduleType.LEAVE -> "公假"
    ScheduleType.MEETING -> "約談"
    ScheduleType.OTHER -> "其他"
}

/**
 * M4：行程 BottomSheet（早自習/午休/某節）。列出該時段行程＋內嵌表單，
 * 儲存自動收回。行程不排提醒，只在課堂詳情列出。
 */
@Composable
fun EventSheet(
    date: Long,
    period: Int,
    label: String,
    vm: HomeworkViewModel,
    onDismiss: () -> Unit,
    onSaved: (String) -> Unit
) {
    val context = LocalContext.current
    val events by vm.events.collectAsState()
    var title by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(ScheduleType.LEAVE) }
    var note by remember { mutableStateOf("") }
    var dateState by remember(date) { mutableStateOf(date) }
    val focusReq = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        try { focusReq.requestFocus(); keyboard?.show() } catch (_: Exception) {}
    }
    val shown = remember(events, dateState) {
        events.filter { it.date == dateState && it.period == period }.sortedBy { it.createdAt }
    }
    val sdf = remember { SimpleDateFormat("MM/dd（E）", Locale.getDefault()) }

    Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.titleLarge)
        Text(sdf.format(Date(dateState)), fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)
        if (shown.isEmpty()) {
            Text("🟣 這個時段還沒有行程，在下方直接記一筆", fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)
        } else {
            shown.forEach { e ->
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(e.title, fontSize = 14.sp)
                        val sub = scheduleTypeLabel(e.type) + (e.note?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")
                        Text(sub, fontSize = 11.sp, color = MaterialTheme.colorScheme.secondary)
                    }
                    TextButton(onClick = { vm.deleteEvent(e.id) }, modifier = Modifier.height(48.dp)) { Text("刪除", fontSize = 12.sp) }
                }
            }
        }
        OutlinedTextField(
            value = title, onValueChange = { title = it },
            label = { Text("標題，例如：公假－全年級") },
            modifier = Modifier.fillMaxWidth().focusRequester(focusReq),
            singleLine = true
        )
        Text("類型", fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ScheduleType.values().forEach { t ->
                FilterChip(selected = type == t, onClick = { type = t }, label = { Text(scheduleTypeLabel(t), fontSize = 12.sp) }, modifier = Modifier.height(48.dp))
            }
        }
        OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("備註（可留白）") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        DateEditRow(label = "日期", millis = dateState, onPick = { pickDateTime(context, dateState) { dateState = startOfDay(it) } })
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                enabled = title.isNotBlank(),
                onClick = {
                    vm.addEvent(dateState, period, title, type, note)
                    title = ""
                    note = ""
                    onSaved("✅ 行程已記下")
                },
                modifier = Modifier.weight(1f).height(48.dp)
            ) { Text("💾 儲存") }
            OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f).height(48.dp)) { Text("關閉") }
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun ExamScoreEditor(exam: Exam, vm: HomeworkViewModel, onDone: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(start = 48.dp)) {
        TextButton(onClick = { vm.deleteExam(exam.id); onDone() }, modifier = Modifier.height(48.dp)) { Text("刪除考試", fontSize = 12.sp) }
    }
}

/**
 * M4：登記成績表單（課堂抽屜＋成績頁共用）。
 * 分數異常（負數/超過滿分）白話提示、不閃退。
 */
@Composable
fun GradeEntrySheet(
    exam: Exam,
    subjectName: String,
    vm: HomeworkViewModel,
    onDismiss: () -> Unit,
    onSaved: (String) -> Unit
) {
    val grades by vm.grades.collectAsState()
    val existing = remember(grades, exam.id) { grades.find { it.examId == exam.id } }
    var score by remember(exam.id, existing) { mutableStateOf(existing?.score?.toString() ?: exam.score?.toString() ?: "") }
    var full by remember(exam.id, existing) { mutableStateOf(existing?.fullScore?.toString() ?: exam.fullScore?.toString() ?: "100") }
    var rank by remember(exam.id, existing) { mutableStateOf(existing?.rank?.toString() ?: "") }
    var avg by remember(exam.id, existing) { mutableStateOf(existing?.classAvg?.toString() ?: "") }
    var note by remember(exam.id, existing) { mutableStateOf(existing?.note ?: "") }
    var error by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("📝 登記成績（$subjectName ${exam.title}）", fontSize = 14.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(value = score, onValueChange = { score = it.filter { c -> c.isDigit() || c == '.' }; error = null }, label = { Text("分數", fontSize = 11.sp) }, modifier = Modifier.weight(1f), singleLine = true)
            OutlinedTextField(value = full, onValueChange = { full = it.filter { c -> c.isDigit() || c == '.' }; error = null }, label = { Text("滿分", fontSize = 11.sp) }, modifier = Modifier.weight(1f), singleLine = true)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(value = rank, onValueChange = { rank = it.filter { c -> c.isDigit() } }, label = { Text("班排（選填）", fontSize = 11.sp) }, modifier = Modifier.weight(1f), singleLine = true)
            OutlinedTextField(value = avg, onValueChange = { avg = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("班平均（選填）", fontSize = 11.sp) }, modifier = Modifier.weight(1f), singleLine = true)
        }
        OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("備註（選填）", fontSize = 11.sp) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    val s = score.toDoubleOrNull()
                    val f = full.toDoubleOrNull() ?: 100.0
                    if (s == null || s < 0 || s > f || f <= 0) {
                        error = "分數怪怪的，確認一下？（要在 0～滿分之間）"
                        return@Button
                    }
                    vm.saveGrade(exam.id, s, f, rank.toIntOrNull(), avg.toDoubleOrNull(), note)
                    onSaved("✅ 成績已登記")
                },
                modifier = Modifier.weight(1f).height(48.dp)
            ) { Text("💾 儲存") }
            OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f).height(48.dp)) { Text("返回") }
        }
    }
}

@Composable
private fun SubjectDropdown(subjects: List<Subject>, selectedId: Long?, onSelect: (Long) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val selectable = remember(subjects) { subjects.filter { it.category != SubjectCategory.FIXED } }
    val name = selectable.find { it.id == selectedId }?.name ?: "選擇科目"
    OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text(name) }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
        selectable.forEach { s -> DropdownMenuItem(text = { Text(s.name) }, onClick = { onSelect(s.id); expanded = false }) }
    }
}

@Composable
private fun DateEditRow(label: String, millis: Long, onPick: () -> Unit) {
    OutlinedButton(onClick = onPick, modifier = Modifier.fillMaxWidth().height(48.dp)) {
        Text("$label：${SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()).format(Date(millis))}", fontSize = 13.sp)
    }
}

private fun pickDateTime(
    context: android.content.Context, current: Long, onPicked: (Long) -> Unit
) {
    val cal = Calendar.getInstance().apply { timeInMillis = current }
    try {
        DatePickerDialog(context, { _, y, m, d ->
            try {
                TimePickerDialog(context, { _, h, min ->
                    cal.set(y, m, d, h, min, 0)
                    cal.set(Calendar.MILLISECOND, 0)
                    onPicked(cal.timeInMillis)
                }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), true).show()
            } catch (_: Exception) {}
        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
    } catch (_: Exception) {}
}

private fun startOfDay(millis: Long): Long {
    return Calendar.getInstance().apply {
        timeInMillis = millis
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}

@Composable
private fun HomeworkInlineForm(
    day: Int, period: Int, defaultSubjectId: Long?,
    subjects: List<Subject>, vm: HomeworkViewModel,
    onBack: () -> Unit, onSaved: (String) -> Unit
) {
    val context = LocalContext.current
    val focusReq = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var subjectId by remember { mutableStateOf(defaultSubjectId ?: subjects.firstOrNull { it.category != SubjectCategory.FIXED }?.id ?: 0L) }
    var content by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(HomeworkType.ASSIGNMENT) }
    var dueAt by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(day, period) { dueAt = vm.nextSession(day, period) }
    // M4 跨週：換日期後自動帶節次（有課綁定、無課純日期）
    var bindPair by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var bindText by remember { mutableStateOf("") }
    LaunchedEffect(subjectId, dueAt) {
        val d = dueAt ?: return@LaunchedEffect
        val b = vm.bindingForDate(subjectId, d, preferPeriod = period)
        bindPair = b
        bindText = if (b == null) "純日期提醒（該日這科沒課）"
            else "綁定：週${listOf("", "一", "二", "三", "四", "五")[b.first]}第 ${b.second} 節"
    }
    val saveScope = rememberCoroutineScope()
    // 踩過的坑：動態展開的輸入框一定要主動要焦點，否則鍵盤彈不出來
    LaunchedEffect(Unit) {
        try { focusReq.requestFocus(); keyboard?.show() } catch (_: Exception) {}
    }

    Text("📝 記作業", fontSize = 15.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
    SubjectDropdown(subjects = subjects, selectedId = subjectId, onSelect = { subjectId = it })
    OutlinedTextField(
        value = content, onValueChange = { content = it },
        label = { Text("作業內容，例如：習作 Ch.3 P.12") },
        modifier = Modifier.fillMaxWidth().focusRequester(focusReq),
        singleLine = true
    )
    Text("類型", fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        HomeworkType.values().forEach { t ->
            FilterChip(selected = type == t, onClick = { type = t }, label = { Text(chipLabel(t), fontSize = 12.sp) }, modifier = Modifier.height(48.dp))
        }
    }
    dueAt?.let { d ->
        DateEditRow(label = "日期", millis = d, onPick = { pickDateTime(context, d) { dueAt = it } })
    }
    if (bindText.isNotEmpty()) Text(bindText, fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            enabled = content.isNotBlank() && subjectId != 0L && dueAt != null,
            onClick = {
                val d = dueAt ?: return@Button
                saveScope.launch {
                    val b = vm.bindingForDate(subjectId, d, preferPeriod = period)
                    vm.addHomework(subjectId, content.trim(), type, null, d, false, true, true, emptyList(), classDay = b?.first, classPeriod = b?.second, classDate = startOfDay(d))
                    onSaved("✅ 作業已記下")
                }
            },
            modifier = Modifier.weight(1f).height(48.dp)
        ) { Text("💾 儲存") }
        OutlinedButton(onClick = onBack, modifier = Modifier.weight(1f).height(48.dp)) { Text("返回") }
    }
}

private fun chipLabel(t: HomeworkType): String = when (t) {
    HomeworkType.ASSIGNMENT -> "📖 繳交"
    HomeworkType.BRING_ITEM -> "📷 帶物品"
    HomeworkType.SIGNATURE -> "✍️ 簽名"
    HomeworkType.SELF_STUDY -> "📝 自習"
}

@Composable
private fun ExamInlineForm(
    day: Int, period: Int, defaultSubjectId: Long?,
    subjects: List<Subject>, vm: HomeworkViewModel,
    onBack: () -> Unit, onSaved: (String) -> Unit
) {
    val context = LocalContext.current
    val focusReq = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var subjectId by remember { mutableStateOf(defaultSubjectId ?: subjects.firstOrNull { it.category != SubjectCategory.FIXED }?.id ?: 0L) }
    var name by remember { mutableStateOf("") }
    var type by remember { mutableStateOf(ExamType.QUIZ) }
    var scope by remember { mutableStateOf("") }
    var examAt by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(day, period) { examAt = vm.nextSession(day, period) }
    var bindPairEx by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var bindTextEx by remember { mutableStateOf("") }
    LaunchedEffect(subjectId, examAt) {
        val d = examAt ?: return@LaunchedEffect
        val b = vm.bindingForDate(subjectId, d, preferPeriod = period)
        bindPairEx = b
        bindTextEx = if (b == null) "純日期提醒（該日這科沒課）"
            else "綁定：週${listOf("", "一", "二", "三", "四", "五")[b.first]}第 ${b.second} 節"
    }
    val saveScopeEx = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        try { focusReq.requestFocus(); keyboard?.show() } catch (_: Exception) {}
    }

    Text("📋 記考試", fontSize = 15.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
    SubjectDropdown(subjects = subjects, selectedId = subjectId, onSelect = { subjectId = it })
    OutlinedTextField(
        value = name, onValueChange = { name = it },
        label = { Text("考試名稱，例如：L3 單字小考") },
        modifier = Modifier.fillMaxWidth().focusRequester(focusReq),
        singleLine = true
    )
    Text("類型", fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ExamType.values().forEach { t ->
            FilterChip(selected = type == t, onClick = { type = t }, label = { Text(examTypeLabel(t), fontSize = 12.sp) }, modifier = Modifier.height(48.dp))
        }
    }
    OutlinedTextField(value = scope, onValueChange = { scope = it }, label = { Text("範圍（可留白）") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
    examAt?.let { e ->
        DateEditRow(label = "日期", millis = e, onPick = { pickDateTime(context, e) { examAt = it } })
    }
    if (bindTextEx.isNotEmpty()) Text(bindTextEx, fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            enabled = name.isNotBlank() && subjectId != 0L && examAt != null,
            onClick = {
                val e = examAt ?: return@Button
                saveScopeEx.launch {
                    val b = vm.bindingForDate(subjectId, e, preferPeriod = period)
                    vm.addExam(subjectId, name.trim(), type, scope.ifBlank { null }, e, classDay = b?.first, classPeriod = b?.second, classDate = startOfDay(e))
                    onSaved("✅ 考試已記下")
                }
            },
            modifier = Modifier.weight(1f).height(48.dp)
        ) { Text("💾 儲存") }
        OutlinedButton(onClick = onBack, modifier = Modifier.weight(1f).height(48.dp)) { Text("返回") }
    }
}
