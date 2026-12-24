package com.example.timetable.ui.subjects

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.timetable.data.Subject
import com.example.timetable.data.SubjectCategory
import com.example.timetable.ui.EightColors
import com.example.timetable.ui.parseColor

@Composable
fun SubjectsScreen(viewModel: SubjectsViewModel) {
    val subjects by viewModel.subjects.collectAsState()
    // 固定項目排最後並區隔
    val sorted = remember(subjects) {
        val (fixed, rest) = subjects.partition { it.category == SubjectCategory.FIXED }
        rest + fixed
    }
    var editing by remember { mutableStateOf<Subject?>(null) }
    var showAdd by remember { mutableStateOf(false) }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(onClick = { showAdd = true }) { Text("＋") }
        }
    ) { padding ->
        LazyColumn(modifier = Modifier.fillMaxSize().padding(padding).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(sorted) { s ->
                SubjectRow(subject = s, onClick = { editing = s })
            }
        }
    }

    editing?.let { sub ->
        EditDialog(subject = sub, onDismiss = { editing = null }, onSave = { updated ->
            viewModel.updateSubject(updated)
            editing = null
        })
    }
    if (showAdd) {
        AddDialog(onDismiss = { showAdd = false }, onAdd = { name, credits, cat, teacher, color, classroom ->
            viewModel.addSubject(name, credits, cat, teacher, color, classroom)
            showAdd = false
        })
    }
}

@Composable
private fun SubjectRow(subject: Subject, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(modifier = Modifier.size(20.dp).clip(CircleShape).background(parseColor(subject.color)).border(1.dp, Color.Gray, CircleShape))
            Column(modifier = Modifier.weight(1f)) {
                Text(subject.name, fontSize = 14.sp)
                Text(
                    "學分：${subject.credits?.toString() ?: "—"}  老師：${subject.teacher ?: "—"}  地點：${subject.classroom ?: "—"}",
                    fontSize = 12.sp, color = Color.Gray
                )
            }
        }
    }
}

private fun label(c: SubjectCategory) = when (c) {
    SubjectCategory.REQUIRED -> "部定必修"
    SubjectCategory.ELECTIVE -> "選修"
    SubjectCategory.FIXED -> "固定項目"
}

@Composable
private fun EditDialog(subject: Subject, onDismiss: () -> Unit, onSave: (Subject) -> Unit) {
    var name by remember { mutableStateOf(subject.name) }
    var creditsText by remember { mutableStateOf(subject.credits?.toString() ?: "") }
    var teacher by remember { mutableStateOf(subject.teacher ?: "") }
    var classroom by remember { mutableStateOf(subject.classroom ?: "") }
    var color by remember { mutableStateOf(subject.color) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("編輯科目") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("名稱") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = creditsText, onValueChange = { creditsText = it.filter { ch -> ch.isDigit() } }, label = { Text("學分（可留空）") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = teacher, onValueChange = { teacher = it }, label = { Text("老師") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = classroom, onValueChange = { classroom = it }, label = { Text("上課教室／地點") }, modifier = Modifier.fillMaxWidth())
                Text("顏色", fontSize = 12.sp)
                ColorPicker(selected = color, onSelect = { color = it })
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val credits = creditsText.toIntOrNull()
                onSave(subject.copy(name = name, credits = credits, teacher = teacher.ifBlank { null }, color = color, classroom = classroom.ifBlank { null }))
            }) { Text("儲存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun AddDialog(onDismiss: () -> Unit, onAdd: (String, Int?, SubjectCategory, String?, String, String?) -> Unit) {
    var name by remember { mutableStateOf("") }
    var creditsText by remember { mutableStateOf("") }
    var teacher by remember { mutableStateOf("") }
    var classroom by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(SubjectCategory.REQUIRED) }
    var color by remember { mutableStateOf(EightColors[0]) }
    var expanded by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新增科目") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("名稱") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = creditsText, onValueChange = { creditsText = it.filter { ch -> ch.isDigit() } }, label = { Text("學分") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = teacher, onValueChange = { teacher = it }, label = { Text("老師") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = classroom, onValueChange = { classroom = it }, label = { Text("上課教室／地點") }, modifier = Modifier.fillMaxWidth())
                Box {
                    TextButton(onClick = { expanded = true }) { Text("類別：${label(category)}") }
                    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        DropdownMenuItem(text = { Text("部定必修") }, onClick = { category = SubjectCategory.REQUIRED; expanded = false })
                        DropdownMenuItem(text = { Text("選修") }, onClick = { category = SubjectCategory.ELECTIVE; expanded = false })
                        DropdownMenuItem(text = { Text("固定項目") }, onClick = { category = SubjectCategory.FIXED; expanded = false })
                    }
                }
                ColorPicker(selected = color, onSelect = { color = it })
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                onAdd(name, creditsText.toIntOrNull(), category, teacher.ifBlank { null }, color, classroom.ifBlank { null })
            }) { Text("新增") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun ColorPicker(selected: String, onSelect: (String) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        EightColors.forEach { c ->
            val isSelected = c == selected
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(parseColor(c))
                    .border(if (isSelected) 3.dp else 1.dp, if (isSelected) Color.Black else Color.Gray, CircleShape)
                    .clickable { onSelect(c) }
            )
        }
    }
}
