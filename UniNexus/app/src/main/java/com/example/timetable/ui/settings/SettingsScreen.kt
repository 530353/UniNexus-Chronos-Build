package com.example.timetable.ui.settings

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.timetable.data.AppContainer
import com.example.timetable.R
import com.example.timetable.data.AppSettings
import com.example.timetable.data.BackupManager
import com.example.timetable.data.ErrorLog
import com.example.timetable.data.SeedData
import com.example.timetable.notification.AlarmScheduler
import com.example.timetable.ui.parseColor
import com.example.timetable.ui.theme.ThemeColors
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * M3：設定頁（外觀/通知/課表/資料），全部存 DataStore、改動立即生效。
 */
@Composable
fun SettingsScreen(container: AppContainer, onOpenPeriods: () -> Unit, onOpenSelfStudy: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { container.preferencesManager }
    val settings by prefs.settings.collectAsState(initial = AppSettings())
    val snackbarHost = remember { SnackbarHostState() }
    var dialog by remember { mutableStateOf<String?>(null) }
    var semesterName by remember { mutableStateOf("") }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val stream = context.contentResolver.openInputStream(uri)
                val ok = if (stream != null) BackupManager.restoreFromStream(context, stream) else false
                snackbarHost.showSnackbar(if (ok) "✅ 備份已還原" else "還原失敗，檔案格式怪怪的？")
            } catch (_: Exception) {
                snackbarHost.showSnackbar("讀不到這個檔案，再試一次？")
            }
        }
    }

    fun snack(msg: String) { scope.launch { snackbarHost.showSnackbar(msg) } }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHost) }
    ) { padding ->
        LazyColumn(modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text(
                    "設定",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(bottom = 2.dp)
                )
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                        Text(stringResource(R.string.app_tagline), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            item {
                SettingCard("外觀與操作") {
                    SettingRow("深色模式", themeModeLabel(settings.themeMode), { dialog = "themeMode" })
                    SettingRow("主題色", settings.themeColorName(), { dialog = "themeColor" })
                    SettingRow("字體大小", if (settings.fontSize == "large") "大" else "標準", { dialog = "fontSize" })
                    Spacer(Modifier.height(6.dp))
                    Text("底部導覽列抬升高度", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        "避開螢幕底部觸控盲區，調整「今日」等按鈕離底緣的高度",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(0 to "0dp 標準", 32 to "32dp 推薦", 48 to "48dp 加高").forEach { (dpValue, label) ->
                            FilterChip(
                                selected = settings.navBarLiftDp == dpValue,
                                onClick = { scope.launch { prefs.setNavBarLiftDp(dpValue) } },
                                label = { Text(label, fontSize = 12.sp) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
            item {
                var workerUrlInput by remember(settings.workerUrl) { mutableStateOf(settings.workerUrl) }
                var syncTokenInput by remember(settings.syncToken) { mutableStateOf(settings.syncToken) }
                var busRoutesInput by remember(settings.busRoutes) { mutableStateOf(settings.busRoutes) }
                var leaveUrlInput by remember(settings.leaveSystemUrl) { mutableStateOf(settings.leaveSystemUrl) }
                var syncing by remember { mutableStateOf(false) }

                SettingCard("雲端同步與校務代理設定") {
                    OutlinedTextField(
                        value = workerUrlInput,
                        onValueChange = { workerUrlInput = it },
                        label = { Text("Cloudflare Worker URL") },
                        placeholder = { Text(com.example.timetable.data.chronos.CloudSyncClient.DEFAULT_WORKER_URL) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    TextButton(
                        onClick = { workerUrlInput = com.example.timetable.data.chronos.CloudSyncClient.DEFAULT_WORKER_URL }
                    ) { Text("填入預設 Worker 網址") }
                    Spacer(Modifier.height(4.dp))
                    OutlinedTextField(
                        value = syncTokenInput,
                        onValueChange = { syncTokenInput = it },
                        label = { Text("Sync Token（選填）") },
                        singleLine = true,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = busRoutesInput,
                        onValueChange = { busRoutesInput = it },
                        label = { Text("多路線桃園公車（逗號分隔）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = leaveUrlInput,
                        onValueChange = { leaveUrlInput = it },
                        label = { Text("校務請假系統網址") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (settings.lastSyncAt > 0L) {
                            "最後同步：${SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()).format(Date(settings.lastSyncAt))}"
                        } else "尚未同步過",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            modifier = Modifier.weight(1f),
                            onClick = {
                                scope.launch {
                                    prefs.setWorkerUrl(workerUrlInput)
                                    prefs.setSyncToken(syncTokenInput)
                                    prefs.setBusRoutes(busRoutesInput)
                                    prefs.setLeaveSystemUrl(leaveUrlInput.ifBlank { "https://www.pjhs.tyc.edu.tw/" })
                                    snack("已儲存代理與多路線公車設定")
                                }
                            }
                        ) { Text("儲存設定") }
                        Button(
                            modifier = Modifier.weight(1f),
                            enabled = !syncing,
                            onClick = {
                                syncing = true
                                scope.launch {
                                    prefs.setWorkerUrl(workerUrlInput)
                                    prefs.setSyncToken(syncTokenInput)
                                    prefs.setBusRoutes(busRoutesInput)
                                    val res = com.example.timetable.data.chronos.CloudSyncClient.syncNow(
                                        db = container.database,
                                        workerUrl = workerUrlInput,
                                        syncToken = syncTokenInput,
                                        lastSyncAt = settings.lastSyncAt,
                                        includePeriod8 = settings.showPeriod8,
                                        busRoutes = busRoutesInput,
                                        todayLunchMenuJson = com.example.timetable.data.chronos.WearSyncBridge.readCachedTodayLunchJson(context)
                                    )
                                    if (res.ok) {
                                        prefs.setLastSyncAt(System.currentTimeMillis())
                                        res.remoteIncludePeriod8?.let { prefs.setShowPeriod8(it) }
                                    }
                                    syncing = false
                                    snack(res.message)
                                }
                            }
                        ) { Text(if (syncing) "同步中…" else "立即同步") }
                    }
                }
            }
            item {
                val initialCreds = remember { com.example.timetable.data.chronos.SecureSchoolPortalStore.load(context) }
                var portalUser by remember { mutableStateOf(initialCreds.username) }
                var portalPass by remember { mutableStateOf(initialCreds.password) }
                var portalUrl by remember { mutableStateOf(initialCreds.portalUrl) }
                SettingCard("🔐 平鎮高中校務系統加密保險箱") {
                    Text(
                        "帳密僅使用 Android Keystore AES-256-GCM 加密儲存於 noBackupFilesDir，嚴格排除於 JSON 備份與雲端同步外。",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = portalUser,
                        onValueChange = { portalUser = it },
                        label = { Text("校務系統帳號（學號）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = portalPass,
                        onValueChange = { portalPass = it },
                        label = { Text("校務系統密碼") },
                        singleLine = true,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = portalUrl,
                        onValueChange = { portalUrl = it },
                        label = { Text("SCH_UI 系統網址") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            modifier = Modifier.weight(1f),
                            onClick = {
                                com.example.timetable.data.chronos.SecureSchoolPortalStore.clear(context)
                                portalUser = ""
                                portalPass = ""
                                snack("已清除本機校務系統加密帳密")
                            }
                        ) { Text("清除帳密") }
                        Button(
                            modifier = Modifier.weight(1f),
                            onClick = {
                                com.example.timetable.data.chronos.SecureSchoolPortalStore.save(
                                    context,
                                    com.example.timetable.data.chronos.SchoolPortalCredentials(portalUser, portalPass, portalUrl)
                                )
                                snack("已以 Keystore AES-256-GCM 加密儲存")
                            }
                        ) { Text("加密儲存") }
                    }
                }
            }
            item {
                SettingCard("🔔 通知") {
                    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) { Text("作業前一日提醒", fontSize = 14.sp); Text("每天 ${settings.dayBeforeTime}", fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary) }
                        Switch(checked = settings.dayBeforeEnabled, onCheckedChange = { scope.launch { prefs.setDayBeforeEnabled(it); AlarmScheduler.rescheduleAll(context) } })
                    }
                    SettingRow("前一日提醒時間", settings.dayBeforeTime, { pickTime(context, settings.dayBeforeTime) { scope.launch { prefs.setDayBeforeTime(it); AlarmScheduler.rescheduleAll(context) } } })
                    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) { Text("作業當日提醒", fontSize = 14.sp); Text("每天 ${settings.onDayTime}", fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary) }
                        Switch(checked = settings.onDayEnabled, onCheckedChange = { scope.launch { prefs.setOnDayEnabled(it); AlarmScheduler.rescheduleAll(context) } })
                    }
                    SettingRow("當日提醒時間", settings.onDayTime, { pickTime(context, settings.onDayTime) { scope.launch { prefs.setOnDayTime(it); AlarmScheduler.rescheduleAll(context) } } })
                    SettingRow("考試提前天數", "${settings.examAdvanceDays} 天", { dialog = "examDays" })
                    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) { Text("打勾震動回饋", fontSize = 14.sp) }
                        Switch(checked = settings.hapticEnabled, onCheckedChange = { scope.launch { prefs.setHaptic(it) } })
                    }
                    SettingRow("允許背景執行", "點我去系統設定放行", {
                        try { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                        catch (_: Exception) { snack("打不開系統設定，到設定 App 裡找電池選項") }
                    })
                }
            }
            item {
                SettingCard("📅 課表") {
                    SettingRow("段考倒數", if (settings.countdownDate > 0) settings.countdownTitle else "尚未設定", { dialog = "countdown" })
                    SettingRow("節次時間", "08:10–16:55，共 8 節", onOpenPeriods)
                    SettingRow("每天顯示節數", "${settings.visiblePeriods} 節", { dialog = "periods" })
                    SettingRow("週開始日", weekLabel(settings.weekStart), { dialog = "weekStart" })
                    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) { Text("顯示第 8 節輔導課", fontSize = 14.sp) }
                        Switch(checked = settings.showPeriod8, onCheckedChange = { scope.launch { prefs.setShowPeriod8(it) } })
                    }
                    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("顯示早自習列", fontSize = 14.sp)
                            Text("第 1 節前 07:50–08:10，可排行程", fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
                        }
                        Switch(checked = settings.showMorningStudy, onCheckedChange = { scope.launch { prefs.setShowMorningStudy(it) } })
                    }
                    SettingRow("補課模式", makeupLabel(settings.makeupDay), { dialog = "makeup" })
                }
            }
            item {
                SettingCard("🗂️ 自主學習") {
                    SettingRow("自主學習週記", "記錄彈性學習的內容與反思", onOpenSelfStudy)
                }
            }
            item {
                SettingCard("💾 資料") {
                    SettingRow("成績證明單資料", "姓名／班級／學號／學校／學期", { dialog = "certificate" })
                    SettingRow("匯出備份", "存到下載資料夾，不需網路", {
                        scope.launch {
                            val name = BackupManager.exportLatestToDownloads(context)
                            snack(if (name != null) "✅ 已匯出：$name" else "匯出失敗，再試一次？")
                        }
                    })
                    SettingRow("匯入還原", "作業與週記取代、考試合併；保留還原前快照", { importLauncher.launch("application/json") })
                    SettingRow("重新匯入預設課表", "會覆蓋目前課表，作業保留", { dialog = "reseed" })
                    SettingRow("匯出成績（CSV）", "存到下載資料夾，Excel 可開", {
                        scope.launch {
                            val name = com.example.timetable.data.GradeExporter.exportToDownloads(context)
                            snack(if (name != null) "✅ 已匯出：$name" else "還沒有考試可匯出")
                        }
                    })
                    SettingRow("匯出學分交換檔（JSON）", "給學分預警網頁匯入", {
                        scope.launch {
                            val name = com.example.timetable.data.CreditExchangeExporter.exportToDownloads(context, settings)
                            snack(if (name != null) "✅ 已匯出：$name" else "匯出失敗，再試一次？")
                        }
                    })
                    SettingRow("學期封存", "舊學期資料封存可回顧", { semesterName = ""; dialog = "semester" })
                    SettingRow("匯出錯誤記錄", "App 怪怪時給人看的", {
                        scope.launch {
                            val name = ErrorLog.exportToDownloads(context)
                            snack(if (name != null) "✅ 已匯出：$name" else "還沒有錯誤記錄可匯出")
                        }
                    })
                }
            }
            item { Spacer(Modifier.height(60.dp)) }
        }
    }

    // ---- 對話框 ----
    when (dialog) {
        "themeMode" -> RadioDialog("深色模式", listOf("system" to "跟隨系統", "light" to "永遠淺色", "dark" to "永遠深色"), settings.themeMode, { dialog = null }, { scope.launch { prefs.setThemeMode(it); dialog = null } })
        "themeColor" -> {
            AlertDialog(
                onDismissRequest = { dialog = null },
                title = { Text("主題色") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeColors.chunked(3).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                row.forEach { (name, hex) ->
                                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { scope.launch { prefs.setThemeColor(hex); dialog = null } }.padding(8.dp)) {
                                        Box(Modifier.size(48.dp).clip(CircleShape).background(parseColor(hex)))
                                        Text(name, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { dialog = null }) { Text("關閉") } }
            )
        }
        "fontSize" -> RadioDialog("字體大小", listOf("standard" to "標準", "large" to "大"), settings.fontSize, { dialog = null }, { scope.launch { prefs.setFontSize(it); dialog = null } })
        "examDays" -> RadioDialog("考試提前天數", listOf("1" to "1 天", "2" to "2 天", "3" to "3 天", "5" to "5 天", "7" to "7 天"), settings.examAdvanceDays.toString(), { dialog = null }, { scope.launch { prefs.setExamAdvanceDays(it.toInt()); AlarmScheduler.rescheduleAll(context); dialog = null } })
        "periods" -> RadioDialog("每天顯示節數", listOf("6" to "6 節", "7" to "7 節", "8" to "8 節"), settings.visiblePeriods.toString(), { dialog = null }, { scope.launch { prefs.setVisiblePeriods(it.toInt()); dialog = null } })
        "weekStart" -> RadioDialog("週開始日（本週完成率分界用）", (1..7).map { it.toString() to weekLabel(it) }, settings.weekStart.toString(), { dialog = null }, { scope.launch { prefs.setWeekStart(it.toInt()); dialog = null } })
        "makeup" -> RadioDialog("補課模式（今天照哪天課表）", listOf("0" to "關閉") + (1..5).map { it.toString() to makeupLabel(it) }, settings.makeupDay.toString(), { dialog = null }, { scope.launch { prefs.setMakeupDay(it.toInt()); dialog = null } })
        "reseed" -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("重新匯入預設課表？") },
            text = { Text("目前的課表會被 110 班預設課表覆蓋，作業和考試會保留。") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        try {
                            SeedData.reseedTimetable(container.database)
                            BackupManager.backupNow(context)
                            container.refreshTodayWidget()
                            snack("✅ 課表已還原為預設")
                        } catch (_: Exception) { snack("還原失敗，再試一次？") }
                        dialog = null
                    }
                }) { Text("確定") }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("取消") } }
        )
        "semester" -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("學期封存") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("把現在全部資料存成一份具名快照，之後可回顧。", fontSize = 13.sp)
                    OutlinedTextField(value = semesterName, onValueChange = { semesterName = it }, label = { Text("學期名稱，例如：高一上") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(enabled = semesterName.isNotBlank(), onClick = {
                    scope.launch {
                        val f = BackupManager.snapshotSemester(context, semesterName.trim())
                        snack(if (f != null) "✅ 已封存：${f.name}" else "封存失敗，再試一次？")
                        dialog = null
                    }
                }) { Text("封存") }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("取消") } }
        )
        "countdown" -> CountdownDialog(
            settings = settings,
            onDismiss = { dialog = null },
            onSave = { title, date ->
                scope.launch { prefs.setCountdownTitle(title); prefs.setCountdownDate(date); dialog = null; snack("✅ 倒數已設定") }
            }
        )
        "certificate" -> CertificateSettingsDialog(
            settings = settings,
            onDismiss = { dialog = null },
            onSave = { name, clazz, number, school, semester, code ->
                scope.launch {
                    prefs.setStudentName(name)
                    prefs.setStudentClass(clazz)
                    prefs.setStudentNumber(number)
                    prefs.setSchoolName(school)
                    prefs.setSemesterName(semester)
                    prefs.setCertificateCodeEnabled(code)
                    dialog = null
                    snack("✅ 成績證明單資料已保存")
                }
            }
        )
    }
}

@Composable
private fun CountdownDialog(settings: AppSettings, onDismiss: () -> Unit, onSave: (String, Long) -> Unit) {
    val context = LocalContext.current
    var title by remember { mutableStateOf(settings.countdownTitle) }
    var date by remember { mutableStateOf(settings.countdownDate.takeIf { it > 0 } ?: System.currentTimeMillis()) }
    val sdf = remember { SimpleDateFormat("yyyy/MM/dd", Locale.getDefault()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("🎯 設定考試倒數") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("名稱，例如：第一次段考") }, singleLine = true)
                OutlinedButton(onClick = {
                    val c = Calendar.getInstance().apply { timeInMillis = date }
                    DatePickerDialog(context, { _, y, m, d -> c.set(y, m, d, 8, 0, 0); date = c.timeInMillis }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show()
                }, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text("日期：${sdf.format(Date(date))}") }
            }
        },
        confirmButton = { TextButton(enabled = title.isNotBlank(), onClick = { onSave(title.trim(), date) }) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
private fun CertificateSettingsDialog(
    settings: AppSettings,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, String, Boolean) -> Unit
) {
    var name by remember { mutableStateOf(settings.studentName) }
    var clazz by remember { mutableStateOf(settings.studentClass) }
    var number by remember { mutableStateOf(settings.studentNumber) }
    var school by remember { mutableStateOf(settings.schoolName) }
    var semester by remember { mutableStateOf(settings.semesterName) }
    var code by remember { mutableStateOf(settings.certificateCodeEnabled) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("📄 成績證明單資料") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("填一次，之後就能快速產生單科 PDF。", fontSize = 13.sp, color = MaterialTheme.colorScheme.secondary)
                OutlinedTextField(name, { name = it }, label = { Text("學生姓名") }, singleLine = true)
                OutlinedTextField(clazz, { clazz = it }, label = { Text("班級") }, singleLine = true)
                OutlinedTextField(number, { number = it }, label = { Text("學號") }, singleLine = true)
                OutlinedTextField(school, { school = it }, label = { Text("學校正式名稱") }, singleLine = true)
                OutlinedTextField(semester, { semester = it }, label = { Text("學期名稱") }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("加入證明編號（離線驗證用）", modifier = Modifier.weight(1f), fontSize = 13.sp)
                    Switch(checked = code, onCheckedChange = { code = it })
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name, clazz, number, school, semester, code) }) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

private fun AppSettings.themeColorName(): String {
    return ThemeColors.find { it.second == themeColor }?.first ?: themeColor
}

private fun weekLabel(v: Int): String = when (v) {
    1 -> "週一"; 2 -> "週二"; 3 -> "週三"; 4 -> "週四"; 5 -> "週五"; 6 -> "週六"; else -> "週日"
}

private fun makeupLabel(v: Int): String = if (v == 0) "關閉" else "今天照${weekLabel(v)}課表"

private fun themeModeLabel(v: String): String = when (v) {
    "light" -> "永遠淺色"; "dark" -> "永遠深色"; else -> "跟隨系統"
}

private fun pickTime(context: android.content.Context, current: String, onPicked: (String) -> Unit) {
    val p = current.split(":")
    val h = p.getOrNull(0)?.toIntOrNull() ?: 20
    val m = p.getOrNull(1)?.toIntOrNull() ?: 0
    try {
        TimePickerDialog(context, { _, hour, minute ->
            onPicked(String.format("%02d:%02d", hour, minute))
        }, h, m, true).show()
    } catch (_: Exception) {}
}

@Composable
private fun SettingCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 4.dp))
            content()
        }
    }
}

@Composable
private fun SettingRow(title: String, value: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp)
            if (value.isNotEmpty()) Text(value, fontSize = 12.sp, color = MaterialTheme.colorScheme.secondary)
        }
        Text("›", fontSize = 18.sp, color = MaterialTheme.colorScheme.secondary)
    }
}

@Composable
private fun RadioDialog(title: String, options: List<Pair<String, String>>, selected: String, onDismiss: () -> Unit, onSelect: (String) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEach { (value, label) ->
                    Row(modifier = Modifier.fillMaxWidth().clickable { onSelect(value) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = selected == value, onClick = { onSelect(value) })
                        Text(label, fontSize = 14.sp, modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("關閉") } }
    )
}
