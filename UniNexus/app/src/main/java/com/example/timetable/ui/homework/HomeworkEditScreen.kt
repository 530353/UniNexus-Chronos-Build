package com.example.timetable.ui.homework

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import com.example.timetable.data.HomeworkType
import com.example.timetable.data.HomeworkWithItems
import com.example.timetable.data.Subject
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

private fun startOfDay(millis: Long): Long = Calendar.getInstance().apply {
    timeInMillis = millis
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis

@Composable
fun HomeworkEditScreen(
    viewModel: HomeworkViewModel,
    existing: HomeworkWithItems? = null,
    onDone: () -> Unit
) {
    val context = LocalContext.current
    val subjects by viewModel.subjects.collectAsState()
    val selectable = remember(subjects) { subjects.filter { it.category.name != "FIXED" } }

    var subjectId by remember { mutableStateOf(existing?.homework?.subjectId ?: selectable.firstOrNull()?.id ?: 0L) }
    var title by remember { mutableStateOf(existing?.homework?.title ?: "") }
    var type by remember { mutableStateOf(existing?.homework?.type ?: HomeworkType.ASSIGNMENT) }
    var estimated by remember { mutableStateOf(existing?.homework?.estimatedMinutes?.toString() ?: "") }
    var dueAt by remember { mutableStateOf(existing?.homework?.dueAt ?: System.currentTimeMillis()) }
    var dateChoices by remember { mutableStateOf<List<Long>>(emptyList()) }
    var bindingText by remember { mutableStateOf("") }
    var remindTwo by remember { mutableStateOf(existing?.homework?.remindTwoDaysBefore ?: false) }
    var remindOne by remember { mutableStateOf(existing?.homework?.remindDayBefore ?: true) }
    var remindToday by remember { mutableStateOf(existing?.homework?.remindOnDay ?: true) }
    var subItems by remember { mutableStateOf(existing?.items?.map { it.id to it.content } ?: listOf(null to "")) }

    // 若是新增且選了科目，自動帶入下一次上課日
    LaunchedEffect(subjectId, existing) {
        if (existing == null && subjectId != 0L) {
            dueAt = viewModel.nextDueForSubject(subjectId)
        }
    }
    LaunchedEffect(subjectId, dueAt) {
        if (subjectId == 0L) return@LaunchedEffect
        dateChoices = viewModel.upcomingSessions(subjectId, 4)
        val binding = viewModel.bindingForDate(subjectId, dueAt)
        bindingText = if (binding == null) {
            "ℹ️ 這天沒有這科的課，會使用純日期提醒"
        } else {
            "✅ 這天有課：第 ${binding.second} 節（仍可自行修改日期）"
        }
    }

    val scope = rememberCoroutineScope()
    val sdf = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault())

    LazyColumn(modifier = Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text(if (existing == null) "新增作業" else "編輯作業", style = MaterialTheme.typography.titleLarge)
        }
        item {
            var expanded by remember { mutableStateOf(false) }
            val selName = selectable.find { it.id == subjectId }?.name ?: "選擇科目"
            OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) { Text(selName) }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                selectable.forEach { s ->
                    DropdownMenuItem(text = { Text(s.name) }, onClick = { subjectId = s.id; expanded = false })
                }
            }
        }
        item { OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("標題") }, modifier = Modifier.fillMaxWidth()) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HomeworkType.values().forEach { t ->
                    FilterChip(selected = type == t, onClick = { type = t }, label = { Text("${typeIcon(t)} ${typeLabel(t)}", fontSize = 11.sp) })
                }
            }
        }
        item { OutlinedTextField(value = estimated, onValueChange = { estimated = it.filter { c-> c.isDigit() } }, label = { Text("預估時間 (分鐘，可留白)") }, modifier = Modifier.fillMaxWidth()) }
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("📅 什麼時候要交？", fontWeight = FontWeight.Bold)
                    Text("先選常用日期；下下週或沒有上課的日期也可以選。", fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        dateChoices.forEach { date ->
                            FilterChip(
                                selected = startOfDay(date) == startOfDay(dueAt),
                                onClick = { dueAt = date },
                                label = { Text(SimpleDateFormat("MM/dd 週E", Locale.getDefault()).format(Date(date)), fontSize = 12.sp) },
                                modifier = Modifier.height(48.dp)
                            )
                        }
                        FilterChip(
                            selected = false,
                            onClick = {
                                val cal = Calendar.getInstance().apply { timeInMillis = dueAt }
                                try {
                                    DatePickerDialog(context, { _, y, m, d ->
                                        TimePickerDialog(context, { _, h, min ->
                                            cal.set(y, m, d, h, min); dueAt = cal.timeInMillis
                                        }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), true).show()
                                    }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
                                } catch (_: Exception) {}
                            },
                            label = { Text("更後面…", fontSize = 12.sp) },
                            modifier = Modifier.height(48.dp)
                        )
                    }
                    Text("繳交：${sdf.format(Date(dueAt))}", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text(bindingText, fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
                }
            }
        }
        item { Text("子項目", fontSize = 14.sp) }
        items(subItems.size) { idx ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = subItems[idx].second, onValueChange = { v ->
                    subItems = subItems.toMutableList().also { it[idx] = it[idx].first to v }
                }, modifier = Modifier.weight(1f), label = { Text("子項目 ${idx+1}") })
                TextButton(onClick = { subItems = subItems.toMutableList().also { it.removeAt(idx) } }) { Text("刪除") }
            }
        }
        item {
            TextButton(onClick = { subItems = subItems + (null to "") }) { Text("+ 新增子項目") }
        }
        item {
            Text("提醒", fontSize = 14.sp)
            Row { Checkbox(checked = remindTwo, onCheckedChange = { remindTwo = it }); Text("前 2 天 20:00") }
            Row { Checkbox(checked = remindOne, onCheckedChange = { remindOne = it }); Text("前一天 20:00") }
            Row { Checkbox(checked = remindToday, onCheckedChange = { remindToday = it }); Text("當天 07:00") }
        }
        item {
            Button(enabled = title.isNotBlank() && subjectId != 0L, onClick = {
                val mins = estimated.toIntOrNull()
                val subs = subItems.map { it.second }.filter { it.isNotBlank() }
                if (existing == null) viewModel.addHomework(subjectId, title, type, mins, dueAt, remindTwo, remindOne, remindToday, subs)
                else viewModel.updateHomework(existing, subjectId, title, type, mins, dueAt, remindTwo, remindOne, remindToday, subItems.map { it.first to it.second })
                onDone()
            }, modifier = Modifier.fillMaxWidth()) { Text("儲存") }
        }
    }
}
