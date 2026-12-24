package com.example.timetable.ui.features

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.timetable.data.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LearningToolsScreen(container: AppContainer, kind: LearningKind, onBack: () -> Unit) {
    val dao = container.database.learningDao()
    val records by dao.observeItems().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var query by rememberSaveable { mutableStateOf("") }
    var onlyPending by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<LearningItem?>(null) }
    var saving by remember { mutableStateOf(false) }
    var today by remember { mutableStateOf(LocalDate.now()) }
    LaunchedEffect(Unit) { while (true) { today = LocalDate.now(); delay(30000) } }
    val all = records.filter { it.kind == kind.name }
    val visible = all.filter { (!onlyPending || !it.done) &&
        listOf(it.title, it.subject, it.detail).any { text -> text.contains(query, ignoreCase = true) } }
    fun write(item: LearningItem, close: Boolean = false) {
        if (saving) return
        scope.launch {
            saving = true
            try {
                LearningProgress.validate(item)
                dao.save(item)
                if (close) { adding = false; editingId = null }
                if (BackupManager.backupNow(container.appContext) == null)
                    snackbar.showSnackbar("已儲存在手機；自動備份失敗，請至設定重新備份")
            } catch (e: Exception) { snackbar.showSnackbar("儲存失敗，請檢查內容後重試") }
            finally { saving = false }
        }
    }
    Scaffold(topBar = { TopAppBar(title = { Text(kind.label) }, navigationIcon = {
        TextButton(onClick = onBack) { Text("返回") }
    }) }, snackbarHost = { SnackbarHost(snackbar) }, floatingActionButton = {
        ExtendedFloatingActionButton(onClick = { adding = true }) { Text("＋ 新增") }
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Text(kind.description, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            item { OutlinedTextField(query, { query = it }, label = { Text("搜尋標題、科目與內容") }, modifier = Modifier.fillMaxWidth(), singleLine = true) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("共 ${all.size} 筆", modifier = Modifier.padding(top = 12.dp))
                    if (kind in listOf(LearningKind.PLAN, LearningKind.MISTAKE, LearningKind.CARD, LearningKind.READING, LearningKind.GOAL)) {
                        FilterChip(selected = onlyPending, onClick = { onlyPending = !onlyPending }, label = { Text("只看未完成") })
                        Text("完成 ${all.count { it.done }}", modifier = Modifier.padding(top = 12.dp))
                    }
                }
            }
            if (visible.isEmpty()) item { Text(if (all.isEmpty()) "還沒有紀錄，點「＋ 新增」開始。" else "沒有符合條件的紀錄。", modifier = Modifier.padding(vertical = 32.dp)) }
            items(visible, key = { it.id }) { item ->
                LearningItemCard(item, kind, today, saving, onEdit = { editingId = item.id },
                    onDelete = { deleting = item }, onChange = { write(it) })
            }
        }
    }
    val editing = records.firstOrNull { it.id == editingId }
    if (adding || editing != null) {
        key(editing?.id ?: "new") {
            LearningEditor(kind, editing, saving, onDismiss = { if (!saving) { adding = false; editingId = null } },
                onSave = { write(it, true) })
        }
    }
    deleting?.let { item -> AlertDialog(onDismissRequest = { deleting = null }, title = { Text("刪除「${item.title}」？") },
        text = { Text("刪除前會先保留備份。") }, confirmButton = {
            TextButton(enabled = !saving, onClick = {
                scope.launch {
                    saving = true
                    try {
                        checkNotNull(BackupManager.snapshotSemester(container.appContext, "before_delete"))
                        dao.delete(item.id); deleting = null
                        BackupManager.backupNow(container.appContext)
                    } catch (e: Exception) { snackbar.showSnackbar("刪除未完成，請重試") }
                    finally { saving = false }
                }
            }) { Text("刪除") }
        }, dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } }) }
}

@Composable
private fun LearningItemCard(item: LearningItem, kind: LearningKind, today: LocalDate, busy: Boolean,
    onEdit: () -> Unit, onDelete: () -> Unit, onChange: (LearningItem) -> Unit) {
    var revealed by rememberSaveable(item.id) { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current
    var linkError by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(item.title, style = MaterialTheme.typography.titleMedium)
            if (item.subject.isNotBlank()) Text(item.subject, color = MaterialTheme.colorScheme.primary)
            if (item.targetDate.isNotBlank()) {
                val days = ChronoUnit.DAYS.between(today, LocalDate.parse(item.targetDate))
                Text("${item.targetDate} · " + when { days > 0 -> "還有 $days 天"; days == 0L -> "就是今天"; else -> "已過 ${-days} 天" })
            }
            if (kind == LearningKind.PLAN) Text("預計 ${item.total} 分鐘")
            if (kind == LearningKind.PLAN) {
                val tasks = remember(item.tasks) { PlanChecklist.decode(item.tasks) }
                if (tasks.isNotEmpty()) {
                    Text("${tasks.count { it.done }} / ${tasks.size} 項完成")
                    LinearProgressIndicator(progress = { tasks.count { it.done }.toFloat() / tasks.size }, modifier = Modifier.fillMaxWidth())
                    tasks.forEach { task ->
                        Row {
                            Checkbox(checked = task.done, enabled = !busy, onCheckedChange = { checked ->
                                val updated = PlanChecklist.toggle(item.tasks, task.id, checked)
                                onChange(item.copy(tasks = updated, done = PlanChecklist.completed(updated)))
                            })
                            Text(task.text, modifier = Modifier.weight(1f).padding(top = 12.dp))
                        }
                    }
                }
            }
            if (kind == LearningKind.MISTAKE) LearningPhotoPreview(item.photoBase64)
            if (kind == LearningKind.CARD) {
                OutlinedButton(onClick = { revealed = !revealed }) { Text(if (revealed) "收起答案" else "翻面看答案") }
                if (revealed) Text(item.detail.ifBlank { "尚未填寫答案" })
            } else if (item.detail.isNotBlank()) Text(item.detail)
            if (kind in listOf(LearningKind.READING, LearningKind.GOAL)) {
                LinearProgressIndicator(progress = { if (item.total > 0) item.progress.toFloat() / item.total else 0f }, modifier = Modifier.fillMaxWidth())
                Text("${item.progress} / ${item.total}" + if (kind == LearningKind.READING) " 頁" else "（單位自訂於標題）")
                TextButton(enabled = !busy && item.progress < item.total, onClick = {
                    val progress = (item.progress + 1).coerceAtMost(item.total)
                    onChange(item.copy(progress = progress, done = progress == item.total))
                }) { Text("進度 ＋1") }
            }
            if (kind == LearningKind.HABIT) {
                val dates = LearningProgress.dates(item)
                Text("連續 ${LearningProgress.streak(item, today)} 天 · 累積 ${dates.size} 天")
                OutlinedButton(enabled = !busy, onClick = { onChange(LearningProgress.toggleToday(item, today)) }) {
                    Text(if (today.toString() in dates) "今天已打卡 · 點此取消" else "今天打卡")
                }
            }
            if (kind in listOf(LearningKind.PLAN, LearningKind.MISTAKE, LearningKind.CARD)) {
                Row { Checkbox(checked = item.done, enabled = !busy, onCheckedChange = { checked ->
                    onChange(item.copy(done = checked, tasks = if (kind == LearningKind.PLAN)
                        PlanChecklist.encode(PlanChecklist.decode(item.tasks).map { it.copy(done = checked) }) else item.tasks))
                })
                    Text(if (kind == LearningKind.PLAN) "已完成" else "已熟悉", modifier = Modifier.padding(top = 12.dp)) }
            }
            if (kind == LearningKind.RESOURCE) {
                TextButton(onClick = { try { uriHandler.openUri(item.subject) } catch (e: Exception) { linkError = true } }) { Text("開啟教材網址") }
                if (linkError) Text("目前沒有可開啟此網址的瀏覽器")
            }
            Row { TextButton(enabled = !busy, onClick = onEdit) { Text("編輯") }; TextButton(enabled = !busy, onClick = onDelete) { Text("刪除") } }
        }
    }
}

@Composable
private fun LearningEditor(kind: LearningKind, initial: LearningItem?, busy: Boolean, onDismiss: () -> Unit, onSave: (LearningItem) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val draftId = rememberSaveable { initial?.id ?: java.util.UUID.randomUUID().toString() }
    var title by rememberSaveable { mutableStateOf(initial?.title ?: "") }
    var detail by rememberSaveable { mutableStateOf(initial?.detail ?: "") }
    var subject by rememberSaveable { mutableStateOf(initial?.subject ?: "") }
    var date by rememberSaveable { mutableStateOf(initial?.targetDate ?: if (kind == LearningKind.JOURNAL) LocalDate.now().toString() else "") }
    var total by rememberSaveable { mutableStateOf(initial?.total?.toString() ?: if (kind == LearningKind.PLAN) "30" else "100") }
    var progress by rememberSaveable { mutableStateOf(initial?.progress?.toString() ?: "0") }
    var tasksText by rememberSaveable { mutableStateOf(initial?.let { PlanChecklist.decode(it.tasks).joinToString("\n") { task -> task.text } } ?: "") }
    var photo by rememberSaveable { mutableStateOf(initial?.photoBase64 ?: "") }
    var photoLoading by remember { mutableStateOf(false) }
    var photoError by remember { mutableStateOf("") }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            photoLoading = true; photoError = ""
            try { photo = withContext(Dispatchers.IO) { LearningPhoto.read(context, uri) } }
            catch (e: Exception) { photoError = e.message ?: "照片讀取失敗，原有照片仍保留" }
            finally { photoLoading = false }
        }
    }
    val tasks = runCatching { if (kind == LearningKind.PLAN) PlanChecklist.reconcile(initial?.tasks ?: "[]", tasksText) else "[]" }
    val numeric = kind in listOf(LearningKind.PLAN, LearningKind.READING, LearningKind.GOAL)
    val dated = kind in listOf(LearningKind.PLAN, LearningKind.COUNTDOWN, LearningKind.JOURNAL, LearningKind.GOAL)
    val draft = (initial ?: LearningItem(id = draftId, kind = kind.name, title = "")).copy(title = title.trim(), detail = detail.trim(), subject = subject.trim(),
        targetDate = if (dated) date.trim() else "", total = if (numeric) total.toIntOrNull() ?: -1 else 0,
        progress = if (kind in listOf(LearningKind.READING, LearningKind.GOAL)) progress.toIntOrNull() ?: -1 else 0,
        tasks = tasks.getOrDefault("[]"), photoBase64 = if (kind == LearningKind.MISTAKE) photo else "")
    val valid = tasks.isSuccess && runCatching { LearningProgress.validate(draft) }.isSuccess
    AlertDialog(onDismissRequest = { if (!busy && !photoLoading) onDismiss() }, title = { Text(if (initial == null) "新增${kind.label}" else "編輯${kind.label}") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(title, { title = it }, label = { Text(when(kind) { LearningKind.CARD -> "題目"; LearningKind.READING -> "書名"; LearningKind.GOAL -> "目標與單位（如：練習題／題）"; else -> "標題" }) }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(subject, { subject = it }, label = { Text(if (kind == LearningKind.RESOURCE) "教材網址（https://…）" else "科目／分類（選填）") }, modifier = Modifier.fillMaxWidth())
            if (dated) OutlinedTextField(date, { date = it }, label = { Text("日期 YYYY-MM-DD" + if (kind in listOf(LearningKind.COUNTDOWN, LearningKind.JOURNAL)) "" else "（選填）") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            if (numeric) OutlinedTextField(total, { total = it }, label = { Text(when(kind) { LearningKind.PLAN -> "預計分鐘（1–1440）"; LearningKind.READING -> "總頁數"; else -> "目標數量" }) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
            if (kind in listOf(LearningKind.READING, LearningKind.GOAL)) OutlinedTextField(progress, { progress = it }, label = { Text("目前進度") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
            if (kind == LearningKind.PLAN) OutlinedTextField(tasksText, { tasksText = it }, label = { Text("小任務，每行一項（選填，最多 100 項）") }, minLines = 3, modifier = Modifier.fillMaxWidth())
            if (kind == LearningKind.MISTAKE) {
                LearningPhotoPreview(photo)
                Row {
                    TextButton(enabled = !busy && !photoLoading, onClick = { photoPicker.launch("image/*") }) { Text(if (photoLoading) "讀取中…" else "選取錯題照片") }
                    if (photo.isNotBlank()) TextButton(enabled = !busy && !photoLoading, onClick = { photo = "" }) { Text("移除照片") }
                }
                if (photoError.isNotBlank()) Text(photoError, color = MaterialTheme.colorScheme.error)
            }
            OutlinedTextField(detail, { detail = it }, label = { Text(when(kind) { LearningKind.CARD -> "答案與解釋"; LearningKind.MISTAKE -> "題目、正確解答與錯因"; LearningKind.JOURNAL -> "今天的收穫、困難與下一步"; else -> "筆記／備註" }) }, minLines = 3, modifier = Modifier.fillMaxWidth())
            if (!valid && title.isNotBlank()) Text("請檢查日期、網址及數字範圍；進度不可超過目標。", color = MaterialTheme.colorScheme.error)
        }
    }, confirmButton = { TextButton(enabled = valid && !busy && !photoLoading, onClick = {
        onSave(when {
            kind in listOf(LearningKind.READING, LearningKind.GOAL) -> draft.copy(done = draft.progress == draft.total)
            kind == LearningKind.PLAN && PlanChecklist.decode(draft.tasks).isNotEmpty() -> draft.copy(done = PlanChecklist.completed(draft.tasks))
            else -> draft
        })
    }) { Text(if (busy) "儲存中…" else "儲存") } }, dismissButton = { TextButton(enabled = !busy && !photoLoading, onClick = onDismiss) { Text("取消") } })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FocusScreen(container: AppContainer, onBack: () -> Unit) {
    val dao = container.database.learningDao()
    val sessions by dao.observeSessions().collectAsState(initial = emptyList())
    val learningItems by dao.observeItems().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var minutes by rememberSaveable { mutableStateOf("25") }
    var title by rememberSaveable { mutableStateOf("") }
    var planId by rememberSaveable { mutableStateOf("") }
    var planMenu by remember { mutableStateOf(false) }
    val plans = learningItems.filter { it.kind == LearningKind.PLAN.name }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var busy by remember { mutableStateOf(false) }
    val active = sessions.firstOrNull { it.state in listOf("RUNNING", "PAUSED") }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            try { if (dao.settle(now)) BackupManager.backupNow(container.appContext) }
            catch (e: Exception) { snackbar.showSnackbar("計時紀錄更新失敗，請重新開啟此頁") }
            delay(1000)
        }
    }
    fun action(block: suspend () -> Unit) {
        if (busy) return
        scope.launch {
            busy = true
            try { block(); if (BackupManager.backupNow(container.appContext) == null) snackbar.showSnackbar("已儲存計時，自動備份失敗") }
            catch (e: Exception) { snackbar.showSnackbar(e.message ?: "操作失敗，請重試") }
            finally { busy = false }
        }
    }
    Scaffold(topBar = { TopAppBar(title = { Text("專注計時") }, navigationIcon = { TextButton(onClick = onBack) { Text("返回") } }) },
        snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item { Text("離開頁面仍按時間計算，回到此頁會記錄完成；本版不提供背景到期通知。請勿在計時中調整系統時間。", style = MaterialTheme.typography.bodySmall) }
            item { Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (active == null) {
                    Box {
                        OutlinedButton(onClick = { planMenu = true }) { Text(plans.firstOrNull { it.id == planId }?.title ?: "自由專注／選擇讀書計畫") }
                        DropdownMenu(expanded = planMenu, onDismissRequest = { planMenu = false }) {
                            DropdownMenuItem(text = { Text("自由專注") }, onClick = { planId = ""; planMenu = false })
                            plans.forEach { plan -> DropdownMenuItem(text = { Text(plan.title) }, onClick = {
                                planId = plan.id; title = plan.title; planMenu = false
                            }) }
                        }
                    }
                    OutlinedTextField(title, { title = it }, label = { Text("這次要專注什麼？") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(minutes, { minutes = it }, label = { Text("分鐘（1–180）") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                    Button(enabled = !busy && (minutes.toIntOrNull() ?: 0) in 1..180, onClick = { action { dao.start(title.trim(), minutes.toInt(), planId = planId) } }) { Text("開始專注") }
                } else {
                    val seconds = (active.remaining(now) + 999) / 1000
                    Text(active.title, style = MaterialTheme.typography.titleLarge)
                    learningItems.firstOrNull { it.id == active.planId }?.let { Text("讀書計畫：${it.title}") }
                    Text("%02d:%02d".format(seconds / 60, seconds % 60), style = MaterialTheme.typography.displayLarge)
                    Text(if (active.state == "PAUSED") "已暫停" else "專注中")
                    Row {
                        Button(enabled = !busy, onClick = { action { dao.control(active.id, if (active.state == "PAUSED") "RESUME" else "PAUSE") } }) { Text(if (active.state == "PAUSED") "繼續" else "暫停") }
                        TextButton(enabled = !busy, onClick = { action { dao.control(active.id, "CANCEL") } }) { Text("結束本次") }
                    }
                }
            } } }
            val completed = sessions.filter { it.state == "COMPLETED" }
            item { Text("完成 ${completed.size} 次 · 累積 ${completed.sumOf { it.durationMs } / 60000} 分鐘", style = MaterialTheme.typography.titleMedium) }
            items(sessions.filter { it.state !in listOf("RUNNING", "PAUSED") }, key = { it.id }) { session ->
                Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp)) {
                    Text(session.title)
                    Text(if (session.state == "COMPLETED") "${session.durationMs / 60000} 分鐘 · 已完成"
                        else "已專注 ${(session.durationMs - session.remainingMs) / 1000} 秒 · 提早結束（不計入完成）")
                    Text(java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault()).format(java.util.Date(session.createdAt)))
                } }
            }
        }
    }
}
