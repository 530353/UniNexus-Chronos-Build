package com.example.timetable.ui.chronos

import android.annotation.SuppressLint
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.timetable.data.AppContainer
import com.example.timetable.data.chronos.AttendanceRecord
import com.example.timetable.data.chronos.SchoolPortalSyncEngine
import com.example.timetable.data.chronos.SecureSchoolPortalStore
import com.example.timetable.data.chronos.SemesterAttendanceSummary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private fun leaveTypeLabel(type: String): String = when (type) {
    "official_leave" -> "公假（排除扣考）"
    "sick_leave" -> "病假"
    "personal_leave" -> "事假"
    "bereavement_leave" -> "喪假"
    "truancy" -> "曠課"
    "late" -> "遲到"
    "absent" -> "缺席"
    else -> "其他"
}

/**
 * Pingzhen High School SCH_UI attendance sync screen (v2.2):
 * - Auto-logs in with Keystore AES-256-GCM credentials
 * - Auto-clicks 「出勤記錄」 menu item
 * - Recursively scrapes main document + same-origin iframes for BOTH real tables:
 *   1) 學期出勤總計表
 *   2) 【本學期】出勤紀錄 (逐日逐節明細表)
 * - Displays clean Chronos summary & detail cards plus toggleable WebView debug pane.
 */
@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SchoolPortalSyncScreen(
    container: AppContainer,
    onBack: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val creds = remember { SecureSchoolPortalStore.load(ctx) }
    val savedRecords by container.database.attendanceRecordDao().observeAll().collectAsState(initial = emptyList())

    var statusText by remember {
        mutableStateOf(
            if (creds.isConfigured) "已準備就緒：登入後將自動點進「出勤記錄」並穿透 iframe 擷取雙表格。"
            else "尚未設定校務系統帳密，請先至「設定」頁面填入（加密存於本機 Keystore）。"
        )
    }
    var summary by remember { mutableStateOf<SemesterAttendanceSummary?>(null) }
    var showWebView by remember { mutableStateOf(true) }
    var autoTriedLogin by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    fun extractNow(wv: WebView) {
        wv.evaluateJavascript(SchoolPortalSyncEngine.buildDomExtractScript()) { json ->
            val parsed = SchoolPortalSyncEngine.parseDualTablesJson(json ?: "{}")
            summary = parsed.summary
            if (parsed.records.isEmpty() && parsed.summary == null) {
                statusText = "目前頁面尚未偵測到出勤總計或逐日明細表，請確認已進入「出勤記錄」後再點「立即擷取」。"
            } else {
                scope.launch {
                    if (parsed.records.isNotEmpty()) {
                        container.database.attendanceRecordDao().upsertAll(parsed.records)
                    }
                    val officialCount = parsed.records.count { it.isOfficialLeave }
                    val countedCount = parsed.records.size - officialCount
                    val semInfo = parsed.summary?.let {
                        "學期「${it.semester}」公假 ${it.officialLeave} 節、病假 ${it.sickLeave} 節、事假 ${it.personalLeave} 節、曠課 ${it.truancy} 節"
                    } ?: "未偵測到總計表"
                    statusText = "已同步完成：$semInfo；明細 ${parsed.records.size} 筆（公假 $officialCount 筆排除扣考、計入 $countedCount 筆）。"
                }
            }
        }
    }

    Scaffold(
        containerColor = ChronosColors.Paper,
        topBar = {
            TopAppBar(
                title = { Text("平鎮高中出勤記錄同步", color = ChronosColors.Ink, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = ChronosColors.Ink)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = ChronosColors.Paper)
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Controls Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = ChronosColors.Card),
                border = BorderStroke(1.dp, ChronosColors.Divider)
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(statusText, style = MaterialTheme.typography.bodySmall, color = ChronosColors.InkMuted)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            onClick = {
                                val wv = webViewRef ?: return@Button
                                if (creds.isConfigured) {
                                    wv.evaluateJavascript(
                                        SchoolPortalSyncEngine.buildAutoLoginScript(creds.username, creds.password)
                                    ) { res ->
                                        statusText = "自動登入狀態：$res"
                                    }
                                } else {
                                    statusText = "請先於設定頁儲存校務系統帳號與密碼"
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = ChronosColors.Sage),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) { Text("自動登入") }

                        OutlinedButton(
                            onClick = {
                                val wv = webViewRef ?: return@OutlinedButton
                                wv.evaluateJavascript(SchoolPortalSyncEngine.buildOpenAttendanceMenuScript()) { res ->
                                    statusText = "選單切換：$res（載入後可點「立即擷取」）"
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) { Text("進「出勤記錄」") }

                        Button(
                            onClick = { webViewRef?.let(::extractNow) },
                            colors = ButtonDefaults.buttonColors(containerColor = ChronosColors.Ink),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) { Text("立即擷取") }

                        TextButton(onClick = { showWebView = !showWebView }) {
                            Text(if (showWebView) "隱藏校務網頁" else "顯示校務網頁", color = ChronosColors.Sage)
                        }
                    }
                }
            }

            // Semester Summary Card (Table 1)
            summary?.let { s ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = ChronosColors.Card),
                    border = BorderStroke(1.dp, ChronosColors.Sage)
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("學期出勤總計（${s.semester}）", fontWeight = FontWeight.Bold, color = ChronosColors.Ink)
                            Surface(color = ChronosColors.SageLight, shape = RoundedCornerShape(999.dp)) {
                                Text(
                                    "公假 ${s.officialLeave} 節（排除扣考）",
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = ChronosColors.Sage
                                )
                            }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            SummaryPill("病假 ${s.sickLeave}")
                            SummaryPill("事假 ${s.personalLeave}")
                            SummaryPill("喪假 ${s.bereavementLeave}")
                            SummaryPill("曠課 ${s.truancy}", warn = s.truancy > 0)
                            SummaryPill("遲到 ${s.late}")
                            SummaryPill("早讀缺 ${s.morningAbsent}")
                            SummaryPill("升旗缺 ${s.flagRaiseAbsent}")
                            SummaryPill("午休缺 ${s.napAbsent}")
                        }
                    }
                }
            }

            // WebView pane (kept visible by default or collapsible for inspecting synced Room records)
            if (showWebView) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, ChronosColors.Divider)
                ) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { context ->
                            WebView(context).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                webViewClient = object : WebViewClient() {
                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        super.onPageFinished(view, url)
                                        val wv = view ?: return
                                        if (url.isNullOrBlank()) return
                                        if (!autoTriedLogin && creds.isConfigured && url.contains("SCH_UI") && !url.contains("SIndex.aspx")) {
                                            autoTriedLogin = true
                                            wv.evaluateJavascript(
                                                SchoolPortalSyncEngine.buildAutoLoginScript(creds.username, creds.password),
                                                null
                                            )
                                        } else if (url.contains("SIndex.aspx")) {
                                            statusText = "已進入 SIndex.aspx，嘗試自動開啟「出勤記錄」…"
                                            scope.launch {
                                                delay(800)
                                                wv.evaluateJavascript(SchoolPortalSyncEngine.buildOpenAttendanceMenuScript(), null)
                                                delay(1500)
                                                extractNow(wv)
                                            }
                                        }
                                    }
                                }
                                loadUrl(creds.portalUrl.ifBlank { SchoolPortalSyncEngine.PORTAL_URL })
                                webViewRef = this
                            }
                        }
                    )
                }
            } else {
                // Detailed Room records list (Table 2)
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        Text(
                            "逐日逐節出勤明細（共 ${savedRecords.size} 筆，公假 ${savedRecords.count { it.isOfficialLeave }} 筆已排除扣考）",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = ChronosColors.Ink
                        )
                    }
                    items(savedRecords, key = { it.id }) { rec: AttendanceRecord ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = if (rec.isOfficialLeave) ChronosColors.SageLight else ChronosColors.Card
                            ),
                            border = BorderStroke(1.dp, ChronosColors.Divider)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("${rec.date} · ${rec.periods}", fontWeight = FontWeight.SemiBold, color = ChronosColors.Ink)
                                    Text(rec.reason, style = MaterialTheme.typography.bodySmall, color = ChronosColors.InkMuted)
                                }
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (rec.isOfficialLeave) ChronosColors.Sage else Color(0xFFFEF6E4)
                                ) {
                                    Text(
                                        leaveTypeLabel(rec.leaveType),
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (rec.isOfficialLeave) Color.White else Color(0xFF946200)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryPill(text: String, warn: Boolean = false) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (warn) Color(0xFFFDF2EF) else ChronosColors.Paper,
        border = BorderStroke(1.dp, if (warn) Color(0xFFF2C9BF) else ChronosColors.Divider)
    ) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall,
            color = if (warn) Color(0xFFB33A22) else ChronosColors.Ink
        )
    }
}
