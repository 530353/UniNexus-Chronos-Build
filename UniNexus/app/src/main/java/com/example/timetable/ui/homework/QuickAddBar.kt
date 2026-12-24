package com.example.timetable.ui.homework

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.timetable.data.Subject
import com.example.timetable.data.TimetableEntry

@Composable
fun QuickAddBar(
    subjects: List<Subject>,
    selectedId: Long?,
    onSelect: (Long) -> Unit,
    text: String,
    onTextChange: (String) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    // M4 跨週：日期 chips（本週＋下週有課日）＋更後面
    dateOptions: List<Long> = emptyList(),
    selectedDate: Long? = null,
    onSelectDate: (Long) -> Unit = {},
    onPickLater: () -> Unit = {}
) {
    val selectable = remember(subjects) { subjects.filter { it.category.name != "FIXED" } }
    val focusReq = remember { FocusRequester() }
    val chipScroll = rememberScrollState()
    // 選中科目時自動捲到可見（估算 chip 寬 72dp）
    LaunchedEffect(selectedId, selectable) {
        val idx = selectable.indexOfFirst { it.id == selectedId }
        if (idx >= 0) chipScroll.animateScrollTo((idx * 200).coerceAtLeast(0))
    }
    Column(modifier = modifier.fillMaxWidth()) {
    // M5：平鎮高中常用作業類型，點一下就能接著輸入頁碼。
    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        listOf("習作 P.", "講義 P.", "學習單 ", "訂正 ", "背單字 ", "帶用具 ").forEach { tag ->
            FilterChip(
                selected = false,
                onClick = { onTextChange(if (text.isBlank()) tag else "$text $tag") },
                label = { Text(tag.trim(), fontSize = 11.sp) },
                modifier = Modifier.height(32.dp)
            )
        }
    }
    // M4：日期列（本週＋下週有課日＋更後面）
    if (dateOptions.isNotEmpty()) {
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val sdf = remember { java.text.SimpleDateFormat("MM/dd", java.util.Locale.getDefault()) }
            dateOptions.forEach { d ->
                FilterChip(
                    selected = selectedDate == d,
                    onClick = { onSelectDate(d) },
                    label = { Text(sdf.format(java.util.Date(d)), fontSize = 12.sp, maxLines = 1) },
                    modifier = Modifier.height(32.dp)
                )
            }
            FilterChip(
                selected = false,
                onClick = onPickLater,
                label = { Text("更後面…", fontSize = 12.sp, maxLines = 1) },
                modifier = Modifier.height(32.dp)
            )
        }
    }
    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(modifier = Modifier.weight(1f).horizontalScroll(chipScroll), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            selectable.forEach { s ->
                FilterChip(
                    selected = selectedId == s.id,
                    onClick = { onSelect(s.id) },
                    label = { Text(s.name.replace("Ⅰ",""), fontSize = 12.sp, maxLines = 1) },
                    modifier = Modifier.height(36.dp)
                )
            }
        }
        OutlinedTextField(
            value = text,
            onValueChange = onTextChange,
            placeholder = { Text("記作業…例如：習作 P.12", fontSize = 13.sp) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                onDone()
                // 保留焦點與鍵盤，可連續記多筆
                try { focusReq.requestFocus() } catch (_: Exception) {}
            }),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).focusRequester(focusReq)
        )
        IconButton(
            onClick = {
                onDone()
                try { focusReq.requestFocus() } catch (_: Exception) {}
            },
            enabled = text.isNotBlank() && selectedId != null,
            modifier = Modifier.size(48.dp)
        ) { Text("➤", fontSize = 20.sp) }
    }
    }
}

/** 推算目前/下一節課的科目 id */
fun currentOrNextSubjectId(entries: List<TimetableEntry>, periodTimes: List<com.example.timetable.data.PeriodTime>): Long? {
    val now = java.util.Calendar.getInstance()
    val dow = when(now.get(java.util.Calendar.DAY_OF_WEEK)){
        java.util.Calendar.MONDAY->1; java.util.Calendar.TUESDAY->2; java.util.Calendar.WEDNESDAY->3; java.util.Calendar.THURSDAY->4; java.util.Calendar.FRIDAY->5; else -> return null
    }
    val nowMin = now.get(java.util.Calendar.HOUR_OF_DAY)*60 + now.get(java.util.Calendar.MINUTE)
    // 找今天下一節
    val todayEntries = entries.filter { it.dayOfWeek == dow }.sortedBy { it.period }
    for (e in todayEntries) {
        val pt = periodTimes.find { it.period == e.period } ?: continue
        val start = pt.startTime.split(":").let { (it[0].toIntOrNull()?:0)*60 + (it[1].toIntOrNull()?:0) }
        if (nowMin <= start + 5) return e.subjectId
    }
    // 否則找未來最近一天
    for (offset in 1..7) {
        val cal = java.util.Calendar.getInstance().apply { add(java.util.Calendar.DAY_OF_YEAR, offset) }
        val d = when(cal.get(java.util.Calendar.DAY_OF_WEEK)){
            java.util.Calendar.MONDAY->1; java.util.Calendar.TUESDAY->2; java.util.Calendar.WEDNESDAY->3; java.util.Calendar.THURSDAY->4; java.util.Calendar.FRIDAY->5; else -> continue
        }
        entries.filter { it.dayOfWeek == d }.minByOrNull { it.period }?.let { return it.subjectId }
    }
    return null
}
