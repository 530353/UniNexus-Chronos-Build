package com.example.timetable.ui.grades

import android.app.DatePickerDialog
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.timetable.data.Exam
import com.example.timetable.data.ExamType
import com.example.timetable.data.Grade
import com.example.timetable.data.CertificatePdfExporter
import com.example.timetable.data.CreditCalculator
import com.example.timetable.data.CreditCourse
import com.example.timetable.data.CreditRules
import com.example.timetable.ui.homework.HomeworkViewModel
import com.example.timetable.ui.timetable.GradeEntrySheet
import com.example.timetable.ui.timetable.examTypeLabel
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

private data class GradedRow(val exam: Exam, val grade: Grade, val pct: Double)

/**
 * M4：成績分頁。科目 chip＋趨勢折線圖＋平均/最高低/趨勢＋考試列表；
 * 全部＝各科平均＋學分加權平均。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GradesScreen(
    viewModel: HomeworkViewModel,
    container: com.example.timetable.data.AppContainer? = null
) {
    val context = LocalContext.current
    val exams by viewModel.exams.collectAsState()
    val grades by viewModel.grades.collectAsState()
    val subjects by viewModel.subjects.collectAsState()
    val appSettings by viewModel.settings.collectAsState()
    val snackbarHost = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val timetableEntries by (container?.timetableDao?.observeAll()?.collectAsState(initial = emptyList())
        ?: remember { mutableStateOf(emptyList()) })
    val allOverrides by (container?.periodOverrideDao?.observeByDate("")?.collectAsState(initial = emptyList())
        ?: remember { mutableStateOf(emptyList()) })
    var loadedOverrides by remember { mutableStateOf<List<com.example.timetable.data.chronos.PeriodOverride>>(emptyList()) }
    LaunchedEffect(container) {
        if (container != null) {
            loadedOverrides = container.periodOverrideDao.getAllActive()
        }
    }
    var alertsExpanded by remember { mutableStateOf(false) }

    var selectedSubject by remember { mutableStateOf<Long?>(null) } // null = 全部
    var gradeTarget by remember { mutableStateOf<Exam?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var menuExamId by remember { mutableStateOf<Long?>(null) }
    var editExamTarget by remember { mutableStateOf<Exam?>(null) }
    var pendingDeleteExam by remember { mutableStateOf<Exam?>(null) }
    var pendingDeleteGrade by remember { mutableStateOf<Exam?>(null) }

    val selectable = remember(subjects) { subjects.filter { it.category.name != "FIXED" } }
    val gradeMap = remember(grades) { grades.associateBy { it.examId } }
    fun gradedOf(subjectId: Long): List<GradedRow> {
        return exams.filter { it.subjectId == subjectId }
            .mapNotNull { e -> gradeMap[e.id]?.let { GradedRow(e, it, it.score / it.fullScore * 100) } }
            .sortedBy { it.exam.examAt }
    }
    // 學分摘要：統一交給學分計算核心，避免 UI 自行維護規則。
    val creditSummary = remember(exams, grades, selectable) {
        val courses = selectable.map { subject ->
            val rows = gradedOf(subject.id)
            CreditCourse(
                id = subject.id,
                name = subject.name,
                category = subject.category,
                credits = subject.credits,
                scorePercent = rows.takeIf { it.isNotEmpty() }?.map { it.pct }?.average()
            )
        }
        CreditCalculator.calculate(CreditRules(), courses)
    }

    val threeInOneAlert = remember(creditSummary, subjects, timetableEntries, loadedOverrides, allOverrides) {
        com.example.timetable.data.chronos.AcademicAlertEngine.evaluate(
            creditSummary = creditSummary,
            subjects = subjects,
            timetableEntries = timetableEntries,
            periodOverrides = loadedOverrides
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHost) },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAdd = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = Color.White
            ) { Text("+", fontSize = 22.sp) }
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "成績與學分",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f)
                )
            }
            // Subject filter chips
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(selected = selectedSubject == null, onClick = { selectedSubject = null }, label = { Text("全部", fontSize = 12.sp) }, modifier = Modifier.height(34.dp))
                selectable.forEach { s ->
                    FilterChip(selected = selectedSubject == s.id, onClick = { selectedSubject = s.id }, label = { Text(s.name.replace("Ⅰ", ""), fontSize = 12.sp) }, modifier = Modifier.height(34.dp))
                }
            }
            Spacer(Modifier.height(8.dp))

            val sid = selectedSubject
            if (sid == null) {
                LazyColumn(
                    modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Module 2: Expandable 3-in-1 Academic Alert Overview Card
                    item {
                        fun levelColor(l: com.example.timetable.data.chronos.AlertLevel) = when (l) {
                            com.example.timetable.data.chronos.AlertLevel.GREEN -> com.example.timetable.ui.chronos.ChronosColors.Sage
                            com.example.timetable.data.chronos.AlertLevel.AMBER -> com.example.timetable.ui.chronos.ChronosColors.Amber
                            com.example.timetable.data.chronos.AlertLevel.RED -> com.example.timetable.ui.chronos.ChronosColors.Danger
                        }
                        Surface(
                            modifier = Modifier.fillMaxWidth().clickable { alertsExpanded = !alertsExpanded },
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Text("三合一預警總覽", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                                    Text(if (alertsExpanded) "收合明細 ▲" else "展開明細 ▼", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf(
                                        Triple("學分進度", threeInOneAlert.creditLevel, "取得 ${creditSummary.earnedTotal}"),
                                        Triple("缺曠安全", threeInOneAlert.attendanceLevel, if (threeInOneAlert.attendanceLevel == com.example.timetable.data.chronos.AlertLevel.GREEN) "安全" else "需留意"),
                                        Triple("畢業門檻", threeInOneAlert.graduationLevel, if (threeInOneAlert.graduationLevel == com.example.timetable.data.chronos.AlertLevel.GREEN) "正常" else "警示")
                                    ).forEach { (label, level, valText) ->
                                        val c = levelColor(level)
                                        Surface(
                                            color = c.copy(alpha = 0.12f),
                                            shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text(label, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                Text(valText, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = c)
                                            }
                                        }
                                    }
                                }
                                if (alertsExpanded) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                                    Text("公假抽離已完全排除，不計入 1/3 扣考累計。", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    threeInOneAlert.subjectAlerts.forEach { sa ->
                                        val c = levelColor(sa.level)
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                            Text(sa.subjectName, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
                                            Text(
                                                "請假 ${sa.countedAbsencePeriods}/${sa.maxAllowedPeriodsBeforeFail}（剩餘 ${sa.remainingSafePeriods} 節）" +
                                                    if (sa.excludedOfficialLeavePeriods > 0) " · 公假${sa.excludedOfficialLeavePeriods}不計" else "",
                                                fontSize = 11.sp,
                                                color = c,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item {
                        // Top KPI card matching 03 mockup: Weighted Avg + Estimated Credit Ring
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp).fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("學分加權平均", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        if (creditSummary.weightedAverage == null) "—"
                                        else String.format("%.1f", creditSummary.weightedAverage),
                                        style = MaterialTheme.typography.headlineLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "必修 ${creditSummary.earnedRequired} ・ 選修 ${creditSummary.earnedElective}",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                val targetCredits = (selectable.mapNotNull { it.credits }.sum()).coerceAtLeast(1)
                                val ratio = (creditSummary.earnedTotal.toFloat() / targetCredits.toFloat()).coerceIn(0f, 1f)
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("預估學分", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Spacer(Modifier.height(6.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Text(
                                            "${creditSummary.earnedTotal} / $targetCredits",
                                            fontSize = 18.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        val ringColor = MaterialTheme.colorScheme.primary
                                        val trackColor = MaterialTheme.colorScheme.primaryContainer
                                        Canvas(modifier = Modifier.size(34.dp)) {
                                            drawArc(
                                                color = trackColor,
                                                startAngle = 0f,
                                                sweepAngle = 360f,
                                                useCenter = false,
                                                style = Stroke(width = 7f)
                                            )
                                            drawArc(
                                                color = ringColor,
                                                startAngle = -90f,
                                                sweepAngle = ratio * 360f,
                                                useCenter = false,
                                                style = Stroke(width = 7f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Side-by-side quick actions matching 03 mockup
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = { showAdd = true },
                                modifier = Modifier.weight(1f).height(44.dp),
                                shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                                ),
                                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) { Text("快速記小考", fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
                            OutlinedButton(
                                onClick = {
                                    val firstUngraded = exams.firstOrNull { gradeMap[it.id] == null } ?: exams.firstOrNull()
                                    if (firstUngraded != null) gradeTarget = firstUngraded else showAdd = true
                                },
                                modifier = Modifier.weight(1f).height(44.dp),
                                shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                                ),
                                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) { Text("批次登分", fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
                        }
                    }

                    items(selectable) { s ->
                        val rows = gradedOf(s.id)
                        Card(
                            modifier = Modifier.fillMaxWidth().clickable { selectedSubject = s.id },
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp).fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(s.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                                Text(
                                    if (rows.isEmpty()) "尚無成績" else String.format("%.1f", rows.map { it.pct }.average()),
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (rows.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                    if (exams.isEmpty()) {
                        item {
                            Column(modifier = Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("還沒有考試紀錄，點上方「快速記小考」或右下角 ＋ 開始建立。", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    item { Spacer(Modifier.height(16.dp)) }
                }
            } else {
                // 單科
                val rows = gradedOf(sid)
                val subName = selectable.find { it.id == sid }?.name ?: ""
                LazyColumn(modifier = Modifier.weight(1f).padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("$subName 本學期", fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)
                                if (rows.isEmpty()) {
                                    Text("還沒有成績，右下角＋登記第一筆", fontSize = 14.sp)
                                } else {
                                    val avg = rows.map { it.pct }.average()
                                    val mx = rows.maxByOrNull { it.pct }!!
                                    val mn = rows.minByOrNull { it.pct }!!
                                    Text("平均 ${String.format("%.1f", avg)}", style = MaterialTheme.typography.headlineSmall)
                                    Text("最高 ${fmtScore(mx)} ｜ 最低 ${fmtScore(mn)}", fontSize = 13.sp)
                                    Text(trendText(rows), fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                    if (rows.isNotEmpty()) {
                        item {
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text("趨勢", fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)
                                    TrendChart(rows.map { SimpleDateFormat("MM/dd", Locale.getDefault()).format(Date(it.exam.examAt)) to it.pct })
                                }
                            }
                        }
                    }
                    items(rows.reversed()) { r ->
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Row(modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 4.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f).clickable { gradeTarget = r.exam }) {
                                    Text(r.exam.title, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                    Text(
                                        "${SimpleDateFormat("MM/dd", Locale.getDefault()).format(Date(r.exam.examAt))} · ${examTypeLabel(r.exam.type)}" +
                                            (r.grade.rank?.let { " · 班排 $it" } ?: "") +
                                            (r.grade.note?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                                        fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary
                                    )
                                }
                                Text("${fmtNum(r.grade.score)}/${fmtNum(r.grade.fullScore)}", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                Box {
                                    IconButton(onClick = { menuExamId = if (menuExamId == r.exam.id) null else r.exam.id }) {
                                        Icon(Icons.Default.MoreVert, contentDescription = "更多", tint = MaterialTheme.colorScheme.secondary)
                                    }
                                    DropdownMenu(expanded = menuExamId == r.exam.id, onDismissRequest = { menuExamId = null }) {
                                        DropdownMenuItem(text = { Text("登記／編輯成績") }, onClick = { menuExamId = null; gradeTarget = r.exam })
                                        DropdownMenuItem(text = { Text("編輯考試") }, onClick = { menuExamId = null; editExamTarget = r.exam })
                                        if (gradeMap[r.exam.id] != null) {
                                            DropdownMenuItem(text = { Text("刪除成績") }, onClick = { menuExamId = null; pendingDeleteGrade = r.exam })
                                        }
                                        DropdownMenuItem(text = { Text("刪除考試", color = MaterialTheme.colorScheme.error) }, onClick = { menuExamId = null; pendingDeleteExam = r.exam })
                                    }
                                }
                            }
                        }
                    }
                    item { Spacer(Modifier.height(60.dp)) }
                }
            }
            // Bottom forest-green primary CTA matching 03 mockup
            Surface(
                color = MaterialTheme.colorScheme.background,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Button(
                    onClick = {
                        scope.launch {
                            val result = CertificatePdfExporter.exportTranscript(context, appSettings)
                            snackbarHost.showSnackbar(if (result == null) "目前還沒有可匯出的成績" else "正式成績單已匯出：$result")
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = Color.White
                    )
                ) { Text("匯出正式數位成績單 PDF", fontWeight = FontWeight.SemiBold) }
            }
        }
    }

    // 正式成績單是全科彙整，不隨目前選中的科目切換。
    // 入口固定放在成績頁頂端，避免被誤認成單科證明。

    gradeTarget?.let { exam ->
        val subName = selectable.find { it.id == exam.subjectId }?.name ?: ""
        AlertDialog(
            onDismissRequest = { gradeTarget = null },
            title = { Text("登記成績") },
            text = {
                GradeEntrySheet(exam = exam, subjectName = subName, vm = viewModel,
                    onDismiss = { gradeTarget = null },
                    onSaved = { msg -> gradeTarget = null; scope.launch { snackbarHost.showSnackbar(msg) } })
            },
            confirmButton = {}
        )
    }
    editExamTarget?.let { exam ->
        val subName = selectable.find { it.id == exam.subjectId }?.name ?: ""
        ExamEditDialog(
            exam = exam,
            subjectName = subName,
            onDismiss = { editExamTarget = null },
            onSave = { updated ->
                viewModel.updateExam(updated)
                editExamTarget = null
                scope.launch { snackbarHost.showSnackbar("✅ 考試已更新") }
            }
        )
    }
    pendingDeleteGrade?.let { exam ->
        AlertDialog(
            onDismissRequest = { pendingDeleteGrade = null },
            title = { Text("刪除這筆成績？") },
            text = { Text("只會刪除「${exam.title}」的分數，考試本身保留。") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteGrade(exam.id)
                    pendingDeleteGrade = null
                    scope.launch { snackbarHost.showSnackbar("🗑️ 成績已刪除") }
                }) { Text("刪除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { pendingDeleteGrade = null }) { Text("取消") } }
        )
    }
    pendingDeleteExam?.let { exam ->
        AlertDialog(
            onDismissRequest = { pendingDeleteExam = null },
            title = { Text("刪除這場考試？") },
            text = { Text("「${exam.title}」與其成績都會一起刪除，無法復原。") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteExam(exam.id)
                    pendingDeleteExam = null
                    scope.launch { snackbarHost.showSnackbar("🗑️ 考試已刪除") }
                }) { Text("刪除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { pendingDeleteExam = null }) { Text("取消") } }
        )
    }
    if (showAdd) {
        AddGradeDialog(viewModel = viewModel, onDismiss = { showAdd = false }, onSaved = { msg ->
            showAdd = false
            scope.launch { snackbarHost.showSnackbar(msg) }
        })
    }
}

/** 編輯考試基本資料：名稱、類型、日期、範圍。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExamEditDialog(
    exam: Exam,
    subjectName: String,
    onDismiss: () -> Unit,
    onSave: (Exam) -> Unit
) {
    val context = LocalContext.current
    val sdf = remember { SimpleDateFormat("yyyy/MM/dd", Locale.getDefault()) }
    var title by remember { mutableStateOf(exam.title) }
    var type by remember { mutableStateOf(exam.type) }
    var scope by remember { mutableStateOf(exam.scope ?: "") }
    var examAt by remember { mutableStateOf(exam.examAt) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("編輯考試") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(subjectName, fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("考試名稱") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("類型", fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ExamType.values().forEach { t ->
                        FilterChip(selected = type == t, onClick = { type = t }, label = { Text(examTypeLabel(t), fontSize = 12.sp) })
                    }
                }
                OutlinedButton(onClick = {
                    val cal = Calendar.getInstance().apply { timeInMillis = examAt }
                    try {
                        DatePickerDialog(context, { _, y, m, d ->
                            cal.set(y, m, d, 8, 0, 0); examAt = cal.timeInMillis
                        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
                    } catch (_: Exception) {}
                }, modifier = Modifier.fillMaxWidth()) { Text("日期：${sdf.format(Date(examAt))}") }
                OutlinedTextField(value = scope, onValueChange = { scope = it }, label = { Text("範圍（選填）") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(enabled = title.isNotBlank(), onClick = {
                onSave(exam.copy(title = title.trim(), type = type, scope = scope.ifBlank { null }, examAt = examAt))
            }) { Text("儲存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

private fun fmtNum(d: Double): String = if (d % 1 == 0.0) d.toInt().toString() else d.toString()
private fun fmtScore(r: GradedRow): String = "${fmtNum(r.grade.score)}（${SimpleDateFormat("MM/dd", Locale.getDefault()).format(Date(r.exam.examAt))}）"

private fun trendText(rows: List<GradedRow>): String {
    if (rows.size < 2) return "多記兩次才看得出趨勢"
    val diff = rows.last().pct - rows[rows.size - 2].pct
    return when {
        diff > 0.05 -> "較上次 +${String.format("%.1f", diff)} 📈"
        diff < -0.05 -> "較上次 ${String.format("%.1f", diff)} 📉"
        else -> "跟上次差不多 ➖"
    }
}

/** 自繪趨勢折線圖（免外部圖表依賴，離線可編譯）：X=考試日期，Y=百分比，標註分數 */
@Composable
private fun TrendChart(points: List<Pair<String, Double>>) {
    val lineColor = MaterialTheme.colorScheme.primary
    Canvas(modifier = Modifier.fillMaxWidth().height(190.dp).padding(top = 8.dp)) {
        val w = size.width
        val h = size.height - 28.dp.toPx() // 留 x 標籤
        val leftPad = 30.dp.toPx()
        val maxY = 100.0
        val paint = android.graphics.Paint().apply {
            color = android.graphics.Color.GRAY
            textSize = 10.dp.toPx()
        }
        // 格線＋Y 標籤
        listOf(0.0, 25.0, 50.0, 75.0, 100.0).forEach { v ->
            val y = (h - (v / maxY * h)).toFloat()
            drawLine(Color.Gray.copy(alpha = 0.4f), Offset(leftPad, y), Offset(w, y), strokeWidth = 1f)
            drawContext.canvas.nativeCanvas.drawText(v.toInt().toString(), 2f, y + 4.dp.toPx(), paint)
        }
        if (points.isEmpty()) return@Canvas
        fun x(i: Int): Float {
            if (points.size == 1) return (leftPad + w) / 2
            return (leftPad + i.toFloat() / (points.size - 1) * (w - leftPad)).toFloat()
        }
        fun y(v: Double): Float = (h - (v / maxY * h)).toFloat()
        // 折線
        if (points.size > 1) {
            val path = Path()
            points.forEachIndexed { i, p -> if (i == 0) path.moveTo(x(i), y(p.second)) else path.lineTo(x(i), y(p.second)) }
            drawPath(path, lineColor, style = Stroke(width = 3.dp.toPx()))
        }
        points.forEachIndexed { i, p ->
            drawCircle(lineColor, radius = 5.dp.toPx(), center = Offset(x(i), y(p.second)))
            drawContext.canvas.nativeCanvas.drawText(
                String.format("%.0f", p.second), x(i) - 10.dp.toPx(), (y(p.second) - 8.dp.toPx()).coerceAtLeast(12.dp.toPx()), paint
            )
            // x 標籤（最多 6 個）
            val step = maxOf(1, points.size / 6 + if (points.size % 6 == 0) 0 else 0)
            if (i % step == 0 || i == points.size - 1) {
                drawContext.canvas.nativeCanvas.drawText(p.first, x(i) - 12.dp.toPx(), h + 16.dp.toPx(), paint)
            }
        }
    }
}

/**
 * ＋登記成績：漸進式 BottomSheet。
 * 先定位「哪一天／哪一節」，再進入科目與考試類型，避免一開始塞滿表單。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddGradeDialog(viewModel: HomeworkViewModel, onDismiss: () -> Unit, onSaved: (String) -> Unit) {
    val context = LocalContext.current
    val exams by viewModel.exams.collectAsState()
    val subjects by viewModel.subjects.collectAsState()
    val scope = rememberCoroutineScope()
    val selectable = remember(subjects) { subjects.filter { it.category.name != "FIXED" } }

    var step by remember { mutableStateOf(0) } // 0=入口、1=時間、2=考試
    var subjectId by remember { mutableStateOf(selectable.firstOrNull()?.id ?: 0L) }
    var selectedPeriod by remember { mutableStateOf(1) }
    var newExam by remember { mutableStateOf(false) }
    var examId by remember { mutableStateOf<Long?>(null) }
    var newTitle by remember { mutableStateOf("") }
    var newType by remember { mutableStateOf(ExamType.QUIZ) }
    var newDate by remember { mutableStateOf(System.currentTimeMillis() + 86400000) }
    var createdId by remember { mutableStateOf<Long?>(null) }

    val subjectExams = remember(exams, subjectId) { exams.filter { it.subjectId == subjectId }.sortedBy { it.examAt } }
    val targetExam = remember(subjectExams, examId, createdId) {
        createdId?.let { id -> subjectExams.find { it.id == id } }
            ?: examId?.let { id -> subjectExams.find { it.id == id } }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(modifier = Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(if (createdId == null) "🌟 登記一筆成績" else "填寫分數", style = MaterialTheme.typography.titleLarge)
            if (createdId == null) {
                Text(
                    when (step) {
                        0 -> "先從一個小選擇開始，慢慢來就好 🙂"
                        1 -> "第 1 步：這是哪一週、哪一節課？"
                        else -> "第 2 步：選科目與考試類型"
                    },
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
            if (createdId == null) {
                if (step == 0) {
                    Text("你想記錄哪一場考試的成績？", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Button(onClick = { step = 1 }, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                        Text("📅 選擇上課日期與節次", fontSize = 15.sp)
                    }
                    OutlinedButton(onClick = { step = 2 }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                        Text("📚 我知道考試，直接選科目", fontSize = 14.sp)
                    }
                    TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text("先不要，關閉") }
                } else {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                        Text(if (step == 1) "不用急，我們先定位這堂課 📅" else "很好，再選這次是什麼考試 ✨", modifier = Modifier.padding(12.dp), fontSize = 14.sp)
                    }
                    if (step == 1) {
                        OutlinedButton(onClick = {
                            val cal = Calendar.getInstance().apply { timeInMillis = newDate }
                            try { DatePickerDialog(context, { _, y, m, d -> cal.set(y, m, d, 8, 0, 0); newDate = cal.timeInMillis }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show() } catch (_: Exception) {}
                        }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                            Text("日期：${SimpleDateFormat("yyyy/MM/dd（E）", Locale.getDefault()).format(Date(newDate))}")
                        }
                        Text("第幾節？", fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            (1..8).forEach { p ->
                                FilterChip(selected = selectedPeriod == p, onClick = { selectedPeriod = p }, label = { Text("第${p}節", fontSize = 12.sp) }, modifier = Modifier.height(48.dp))
                            }
                        }
                        Button(onClick = { step = 2 }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("下一步：選科目與考試類型") }
                    } else {
                        var subExpanded by remember { mutableStateOf(false) }
                        OutlinedButton(onClick = { subExpanded = true }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                            Text("科目：${selectable.find { it.id == subjectId }?.name ?: "選擇科目"}")
                        }
                        DropdownMenu(expanded = subExpanded, onDismissRequest = { subExpanded = false }) {
                            selectable.forEach { s -> DropdownMenuItem(text = { Text(s.name) }, onClick = { subjectId = s.id; examId = null; newExam = false; subExpanded = false }) }
                        }
                        Text("考試類型", fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            ExamType.values().forEach { t ->
                                FilterChip(selected = newType == t, onClick = { newType = t }, label = { Text(examTypeLabel(t), fontSize = 12.sp) }, modifier = Modifier.height(48.dp))
                            }
                        }
                        var exExpanded by remember { mutableStateOf(false) }
                        val exLabel = if (newExam) "＋ 新增考試…" else subjectExams.find { it.id == examId }?.title ?: "選擇既有考試或新增"
                        OutlinedButton(onClick = { exExpanded = true }, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text(exLabel) }
                        DropdownMenu(expanded = exExpanded, onDismissRequest = { exExpanded = false }) {
                            subjectExams.forEach { e -> DropdownMenuItem(text = { Text(e.title) }, onClick = { examId = e.id; newExam = false; exExpanded = false }) }
                            DropdownMenuItem(text = { Text("＋ 新增考試…") }, onClick = { newExam = true; examId = null; exExpanded = false })
                        }
                        if (newExam) {
                            OutlinedTextField(value = newTitle, onValueChange = { newTitle = it }, label = { Text("考試名稱") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            Button(enabled = newTitle.isNotBlank() && subjectId != 0L, onClick = {
                                scope.launch { createdId = viewModel.createExam(subjectId, newTitle.trim(), newType, null, newDate) }
                            }, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text("下一步：填分數") }
                        } else if (examId != null) {
                            targetExam?.let { exam ->
                                val subName = selectable.find { it.id == exam.subjectId }?.name ?: ""
                                GradeEntrySheet(exam = exam, subjectName = subName, vm = viewModel, onDismiss = onDismiss, onSaved = onSaved)
                            }
                        }
                        TextButton(onClick = { step = if (step == 2) 1 else 0 }, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text("← 回上一步") }
                    }
                }
            } else {
                val exam = exams.find { it.id == createdId }
                if (exam != null) {
                    val subName = selectable.find { it.id == exam.subjectId }?.name ?: ""
                    GradeEntrySheet(exam = exam, subjectName = subName, vm = viewModel, onDismiss = onDismiss, onSaved = onSaved)
                } else Text("考試建立中…")
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
