package com.example.timetable.ui.selfstudy

import android.app.DatePickerDialog
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.timetable.data.SelfStudyLog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** M5：108 課綱彈性自主學習週記畫面。 */
@Composable
fun SelfStudyScreen(viewModel: SelfStudyViewModel) {
    val logs by viewModel.logs.collectAsState()
    var editing by remember { mutableStateOf<SelfStudyLog?>(null) }
    var showAdd by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAdd = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = androidx.compose.ui.graphics.Color.White
            ) { Text("＋", fontSize = 20.sp) }
        }
    ) { padding ->
        if (logs.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "還沒有自主學習紀錄。點右下角「＋」記錄這週的學習內容與反思。",
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(logs, key = { it.id }) { log ->
                    SelfStudyRow(log = log, onClick = { editing = log })
                }
            }
        }
    }

    if (showAdd) {
        SelfStudyEditDialog(
            initial = null,
            onDismiss = { showAdd = false },
            onSave = { date, period, content, reflection ->
                viewModel.addLog(date, period, content, reflection)
                showAdd = false
            }
        )
    }
    editing?.let { log ->
        SelfStudyEditDialog(
            initial = log,
            onDismiss = { editing = null },
            onSave = { date, period, content, reflection ->
                viewModel.updateLog(log.copy(date = date, period = period, content = content, reflection = reflection))
                editing = null
            },
            onDelete = {
                viewModel.deleteLog(log.id)
                editing = null
            }
        )
    }
}

@Composable
private fun SelfStudyRow(log: SelfStudyLog, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(log.date, fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)
                Text(periodLabel(log.period), fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)
            }
            Text(log.content, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
            if (!log.reflection.isNullOrBlank()) {
                Text(
                    "反思：${log.reflection}",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun SelfStudyEditDialog(
    initial: SelfStudyLog?,
    onDismiss: () -> Unit,
    onSave: (String, Int, String, String?) -> Unit,
    onDelete: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val sdf = remember { SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()) }
    var date by remember { mutableStateOf(initial?.date ?: sdf.format(Date())) }
    var period by remember { mutableStateOf(initial?.period ?: 5) }
    var content by remember { mutableStateOf(initial?.content ?: "") }
    var reflection by remember { mutableStateOf(initial?.reflection ?: "") }
    var periodExpanded by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "新增自主學習" else "編輯自主學習") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        val parts = date.split("-")
                        val y = parts.getOrNull(0)?.toIntOrNull() ?: 2026
                        val m = (parts.getOrNull(1)?.toIntOrNull() ?: 1) - 1
                        val d = parts.getOrNull(2)?.toIntOrNull() ?: 1
                        DatePickerDialog(context, { _, yy, mm, dd ->
                            date = String.format(Locale.getDefault(), "%04d-%02d-%02d", yy, mm + 1, dd)
                        }, y, m, d).show()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("日期：$date") }

                Box {
                    OutlinedButton(
                        onClick = { periodExpanded = true },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("節次：${periodLabel(period)}") }
                    DropdownMenu(expanded = periodExpanded, onDismissRequest = { periodExpanded = false }) {
                        periodOptions.forEach { p ->
                            DropdownMenuItem(
                                text = { Text(periodLabel(p)) },
                                onClick = { period = p; periodExpanded = false }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text("學習內容／主題") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = reflection,
                    onValueChange = { reflection = it },
                    label = { Text("反思（可留空）") },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = { confirmDelete = true }) {
                        Text("刪除", color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(
                    enabled = content.isNotBlank(),
                    onClick = { onSave(date, period, content.trim(), reflection.ifBlank { null }) }
                ) { Text("儲存") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )

    if (confirmDelete && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("刪除這筆紀錄？") },
            text = { Text("刪除後無法復原。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDelete()
                }) { Text("刪除") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("取消") } }
        )
    }
}

/** 節次選項：早自習(-1)、午休(0)、第 1～8 節。 */
private val periodOptions = listOf(-1, 0) + (1..8)

private fun periodLabel(period: Int): String = when (period) {
    -1 -> "早自習"
    0 -> "午休"
    else -> "第 $period 節"
}
