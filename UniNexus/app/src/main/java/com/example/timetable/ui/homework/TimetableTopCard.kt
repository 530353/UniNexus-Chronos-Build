package com.example.timetable.ui.homework

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.timetable.data.HomeworkWithItems
import java.util.Calendar

@Composable
fun TimetableTopCard(list: List<HomeworkWithItems>, onNavigate: () -> Unit, onToggle: ((Long, Boolean)->Unit)? = null) {
    val cal = Calendar.getInstance()
    cal.set(Calendar.HOUR_OF_DAY,0); cal.set(Calendar.MINUTE,0); cal.set(Calendar.SECOND,0); cal.set(Calendar.MILLISECOND,0)
    val todayStart = cal.timeInMillis
    val tomorrowStart = todayStart + 86400000
    val dayAfter = todayStart + 2*86400000
    val today = list.filter { !it.homework.isDone && it.homework.dueAt in todayStart until tomorrowStart }.sortedBy { it.homework.dueAt }.take(3)
    val tomorrow = list.filter { !it.homework.isDone && it.homework.dueAt in tomorrowStart until dayAfter }.sortedBy { it.homework.dueAt }.take(3)
    val extraToday = list.count { !it.homework.isDone && it.homework.dueAt in todayStart until tomorrowStart } - today.size
    val extraTomorrow = list.count { !it.homework.isDone && it.homework.dueAt in tomorrowStart until dayAfter } - tomorrow.size

    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onNavigate).padding(bottom = 8.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (today.isEmpty() && tomorrow.isEmpty()) {
                Text("✨ 近期沒有要交的作業", fontSize = 14.sp)
            } else {
                if (today.isNotEmpty()) {
                    Text("今天要交 (${today.size}${if(extraToday>0) "+$extraToday" else ""})", style = MaterialTheme.typography.titleSmall)
                    today.forEach { hw ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Text("• ${hw.homework.title}", fontSize = 12.sp, modifier = Modifier.weight(1f))
                            if (onToggle != null) androidx.compose.material3.Checkbox(checked = hw.homework.isDone, onCheckedChange = { onToggle(hw.homework.id, it) }, modifier = Modifier.size(48.dp))
                        }
                    }
                    if (extraToday>0) Text("+${extraToday} 項", fontSize = 11.sp)
                }
                if (tomorrow.isNotEmpty()) {
                    Text("明天要交 (${tomorrow.size}${if(extraTomorrow>0) "+$extraTomorrow" else ""})", style = MaterialTheme.typography.titleSmall)
                    tomorrow.forEach { hw ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Text("• ${hw.homework.title}", fontSize = 12.sp, modifier = Modifier.weight(1f))
                            if (onToggle != null) androidx.compose.material3.Checkbox(checked = hw.homework.isDone, onCheckedChange = { onToggle(hw.homework.id, it) }, modifier = Modifier.size(48.dp))
                        }
                    }
                    if (extraTomorrow>0) Text("+${extraTomorrow} 項", fontSize = 11.sp)
                }
            }
        }
    }
}
