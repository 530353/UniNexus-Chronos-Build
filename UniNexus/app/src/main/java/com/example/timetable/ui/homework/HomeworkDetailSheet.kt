package com.example.timetable.ui.homework

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.timetable.data.HomeworkWithItems
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeworkDetailSheet(
    hw: HomeworkWithItems,
    subjectName: String,
    viewModel: HomeworkViewModel,
    onMoreEdit: () -> Unit,
    onDismiss: () -> Unit
) {
    val sdf = remember { SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault()) }
    var newSub by remember { mutableStateOf("") }
    Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(subjectName + " · " + hw.homework.title, style = MaterialTheme.typography.titleLarge)
        Text("繳交：${sdf.format(Date(hw.homework.dueAt))}", fontSize = 13.sp)
        Text("類型：${typeLabel(hw.homework.type)}  預估：${hw.homework.estimatedMinutes?.toString() ?: "—"} 分", fontSize = 12.sp)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Checkbox(
                checked = hw.homework.isDone,
                onCheckedChange = { viewModel.setDone(hw.homework.id, it) },
                modifier = Modifier.size(48.dp)
            )
            Text(if (hw.homework.isDone) "已完成" else "未完成", fontSize = 14.sp)
        }
        Text("子項目 ${hw.items.count { it.isDone }}/${hw.items.size}", fontSize = 12.sp)
        hw.items.forEachIndexed { idx, item ->
            var text by remember(item.id, item.content) { mutableStateOf(item.content) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Checkbox(
                    checked = item.isDone,
                    onCheckedChange = { viewModel.toggleSubItem(item) },
                    modifier = Modifier.size(48.dp)
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.weight(1f),
                    label = { Text("子項目 ${idx + 1}", fontSize = 11.sp) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        if (text.isNotBlank() && text != item.content) viewModel.updateSubItem(item.copy(content = text.trim()))
                    })
                )
                TextButton(
                    onClick = {
                        if (text.isNotBlank() && text != item.content) viewModel.updateSubItem(item.copy(content = text.trim()))
                    },
                    modifier = Modifier.height(48.dp)
                ) { Text("存", fontSize = 12.sp) }
                TextButton(onClick = { viewModel.deleteSubItem(item.id) }, modifier = Modifier.height(48.dp)) { Text("刪", fontSize = 12.sp) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            OutlinedTextField(
                value = newSub,
                onValueChange = { newSub = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("新增子項目…", fontSize = 12.sp) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = {
                    viewModel.addSubItem(hw.homework.id, newSub); newSub = ""
                })
            )
            Button(
                onClick = { viewModel.addSubItem(hw.homework.id, newSub); newSub = "" },
                enabled = newSub.isNotBlank(),
                modifier = Modifier.height(48.dp)
            ) { Text("＋") }
        }
        Button(onClick = onMoreEdit, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text("更多編輯") }
        TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text("關閉") }
        Spacer(Modifier.height(24.dp))
    }
}
