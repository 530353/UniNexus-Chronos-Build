package com.example.timetable.ui.periods

import android.app.TimePickerDialog
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun PeriodsScreen(viewModel: PeriodsViewModel) {
    val times by viewModel.periodTimes.collectAsState()
    val context = LocalContext.current

    Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
        Button(onClick = { viewModel.resetToDefault() }, modifier = Modifier.fillMaxWidth()) {
            Text("重設為預設")
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 12.dp)) {
            items(times.sortedBy { it.period }) { pt ->
                Card(modifier = Modifier.fillMaxWidth().clickable {
                    // 先選開始時間，再選結束時間
                    showTimePicker(context, pt.startTime) { newStart ->
                        showTimePicker(context, pt.endTime) { newEnd ->
                            viewModel.updatePeriod(pt.period, newStart, newEnd)
                        }
                    }
                }) {
                    Row(modifier = Modifier.padding(14.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("第 ${pt.period} 節", style = MaterialTheme.typography.titleMedium)
                        Text("${pt.startTime} – ${pt.endTime}", fontSize = 14.sp)
                    }
                }
                // 單獨點擊開始/結束（更細緻）
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(modifier = Modifier.weight(1f), onClick = {
                        showTimePicker(context, pt.startTime) { ns -> viewModel.updatePeriod(pt.period, ns, pt.endTime) }
                    }) { Text("改開始", fontSize = 12.sp) }
                    Button(modifier = Modifier.weight(1f), onClick = {
                        showTimePicker(context, pt.endTime) { ne -> viewModel.updatePeriod(pt.period, pt.startTime, ne) }
                    }) { Text("改結束", fontSize = 12.sp) }
                }
            }
        }
    }
}

private fun showTimePicker(context: android.content.Context, current: String, onPicked: (String) -> Unit) {
    val parts = current.split(":")
    val h = parts.getOrNull(0)?.toIntOrNull() ?: 8
    val m = parts.getOrNull(1)?.toIntOrNull() ?: 0
    TimePickerDialog(context, { _, hour, minute ->
        onPicked(String.format("%02d:%02d", hour, minute))
    }, h, m, true).show()
}
