package com.example.timetable.ui.chronos

import android.Manifest
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.timetable.data.AppContainer
import com.example.timetable.data.AppSettings
import com.example.timetable.data.chronos.CalendarRepository
import com.example.timetable.data.chronos.DeviceCalendarInfo
import com.example.timetable.data.chronos.ExternalCalendarEvent
import com.example.timetable.data.chronos.IcsParser
import kotlinx.coroutines.launch

/**
 * Module A: Calendar sources & offline .ics import screen.
 * Strictly read-only (READ_CALENDAR); never writes back to Google Calendar or uploads to cloud.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarSettingsScreen(
    container: AppContainer,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = container.preferencesManager
    val settings by prefs.settings.collectAsState(initial = AppSettings())

    var hasPerm by remember { mutableStateOf(CalendarRepository.hasReadPermission(context)) }
    var deviceCalendars by remember { mutableStateOf<List<DeviceCalendarInfo>>(emptyList()) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPerm = granted
        if (granted) {
            deviceCalendars = CalendarRepository.listDeviceCalendars(context)
            statusMessage = "已授權唯讀日曆權限，共偵測到 ${deviceCalendars.size} 個日曆"
        } else {
            statusMessage = "尚未授權讀取日曆；你仍可離線使用課表或直接匯入 .ics 行事曆檔"
        }
    }

    val icsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val displayName = context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (c.moveToFirst() && idx >= 0) c.getString(idx) else null
                } ?: "school_calendar.ics"
                val content = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: error("無法讀取檔案")
                val parsed = IcsParser.parse(content)
                if (parsed.isEmpty()) {
                    statusMessage = "檔案內未找到有效的 VEVENT 行事曆項目"
                } else {
                    prefs.setImportedIcs(displayName, ExternalCalendarEvent.encodeList(parsed))
                    statusMessage = "已匯入「$displayName」（共 ${parsed.size} 筆活動）"
                }
            }.onFailure {
                statusMessage = "匯入 .ics 失敗：${it.message ?: "格式不正確"}"
            }
        }
    }

    LaunchedEffect(hasPerm) {
        if (hasPerm) {
            deviceCalendars = CalendarRepository.listDeviceCalendars(context)
        }
    }

    val importedCount = remember(settings.importedIcsEventsJson) {
        ExternalCalendarEvent.decodeList(settings.importedIcsEventsJson).size
    }

    Scaffold(
        containerColor = ChronosColors.Paper,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = ChronosColors.Paper),
                title = { Text("日曆來源", color = ChronosColors.Ink, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = ChronosColors.Ink)
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp)
        ) {
            if (statusMessage != null) {
                item {
                    Surface(
                        color = ChronosColors.SageLight,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            statusMessage!!,
                            color = ChronosColors.Sage,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            // Offline .ics import card (always available even without READ_CALENDAR)
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = ChronosColors.Card),
                    border = BorderStroke(1.dp, ChronosColors.Divider)
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.FileUpload, contentDescription = null, tint = ChronosColors.Sage, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("匯入 .ics 學校行事曆", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = ChronosColors.Ink)
                        }
                        Text(
                            "未訂閱公開日曆時，可直接選取平鎮高中行事曆的 .ics 檔案，本機離線解析並自動對齊每節課。",
                            style = MaterialTheme.typography.bodySmall,
                            color = ChronosColors.InkMuted
                        )
                        if (importedCount > 0) {
                            Surface(color = ChronosColors.AmberBg, shape = RoundedCornerShape(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "已匯入：${settings.importedIcsName.ifBlank { "行事曆" }}（$importedCount 筆）",
                                        fontSize = 12.sp,
                                        color = ChronosColors.Amber,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    IconButton(
                                        onClick = {
                                            scope.launch {
                                                prefs.clearImportedIcs()
                                                statusMessage = "已清除匯入的 .ics 行事曆"
                                            }
                                        },
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Icon(Icons.Default.Delete, contentDescription = "清除", tint = ChronosColors.Danger, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                        Button(
                            onClick = { icsLauncher.launch(arrayOf("text/calendar", "application/octet-stream", "*/*")) },
                            colors = ButtonDefaults.buttonColors(containerColor = ChronosColors.Sage),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("選擇 .ics 檔案匯入", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            // Permission gate card if READ_CALENDAR not yet granted
            if (!hasPerm) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = ChronosColors.AmberBg),
                        border = BorderStroke(1.dp, ChronosColors.Amber.copy(alpha = 0.25f))
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("尚未授權讀取日曆", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = ChronosColors.Amber)
                            Text(
                                "授權「唯讀讀取日曆」後，可自動列出手機上的 Google 日曆與平鎮高中訂閱行事曆。本 App 絕不修改日曆、絕不上傳任何資料至雲端；未授權時所有離線功能仍可正常運作。",
                                style = MaterialTheme.typography.bodySmall,
                                color = ChronosColors.Ink
                            )
                            Button(
                                onClick = { permLauncher.launch(Manifest.permission.READ_CALENDAR) },
                                colors = ButtonDefaults.buttonColors(containerColor = ChronosColors.Sage),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("前往授權")
                            }
                        }
                    }
                }
            } else if (deviceCalendars.isEmpty()) {
                item {
                    Surface(
                        color = ChronosColors.Card,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, ChronosColors.Divider),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "手機目前沒有已同步的日曆帳號。請先於 Google 日曆 App 同步帳號，或使用上方「匯入 .ics 學校行事曆」。",
                            style = MaterialTheme.typography.bodySmall,
                            color = ChronosColors.InkMuted,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                // Group 1: School calendars (overlay layer)
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                        Icon(Icons.Default.School, contentDescription = null, tint = ChronosColors.Sage, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("學校行事曆（覆蓋層）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = ChronosColors.Sage)
                    }
                    Text("例如：平鎮高中行事曆。重疊 ≥15 分鐘的節次會自動覆蓋顯示活動名稱並鎖定。", style = MaterialTheme.typography.bodySmall, color = ChronosColors.InkMuted)
                }
                items(deviceCalendars, key = { "school_${it.id}" }) { cal ->
                    CalendarToggleRow(
                        cal = cal,
                        checked = cal.id in settings.schoolCalendarIds,
                        onToggle = { checked ->
                            scope.launch {
                                val next = settings.schoolCalendarIds.toMutableSet().apply {
                                    if (checked) add(cal.id) else remove(cal.id)
                                }
                                prefs.setSchoolCalendarIds(next)
                            }
                        }
                    )
                }

                // Group 2: Personal Google calendars (conflict & timeline layer)
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                        Icon(Icons.Default.CalendarMonth, contentDescription = null, tint = ChronosColors.Amber, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("個人 Google 日曆（衝突偵測層）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = ChronosColors.Amber)
                    }
                    Text("與課堂重疊 ≥15 分鐘會顯示重疊提醒徽章；空堂或放學後行程自動投影至今日時間軸。", style = MaterialTheme.typography.bodySmall, color = ChronosColors.InkMuted)
                }
                items(deviceCalendars, key = { "personal_${it.id}" }) { cal ->
                    CalendarToggleRow(
                        cal = cal,
                        checked = cal.id in settings.personalCalendarIds,
                        onToggle = { checked ->
                            scope.launch {
                                val next = settings.personalCalendarIds.toMutableSet().apply {
                                    if (checked) add(cal.id) else remove(cal.id)
                                }
                                prefs.setPersonalCalendarIds(next)
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun CalendarToggleRow(
    cal: DeviceCalendarInfo,
    checked: Boolean,
    onToggle: (Boolean) -> Unit
) {
    Card(
        onClick = { onToggle(!checked) },
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = ChronosColors.Card),
        border = BorderStroke(1.dp, if (checked) ChronosColors.Sage.copy(alpha = 0.4f) else ChronosColors.Divider)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(Color(cal.colorInt))
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(cal.displayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = ChronosColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (cal.accountName.isNotBlank()) {
                    Text(cal.accountName, style = MaterialTheme.typography.labelSmall, color = ChronosColors.InkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Checkbox(checked = checked, onCheckedChange = onToggle)
        }
    }
}
