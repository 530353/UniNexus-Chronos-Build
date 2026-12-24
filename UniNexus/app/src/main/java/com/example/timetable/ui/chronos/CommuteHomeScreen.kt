package com.example.timetable.ui.chronos

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.timetable.data.AppContainer
import com.example.timetable.data.AppSettings
import com.example.timetable.data.chronos.CloudSyncClient
import com.example.timetable.data.chronos.HomeCommuteResponse
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/**
 * Smart Commute & After-School Home Route Planner Screen.
 * - Morning (before 08:00): Fixed 07:03 school shuttle countdown (does NOT query bus).
 * - After school / Watch "準備出發": Queries 4 candidate stops -> 營房前 with multi-route TDX ETA.
 * - Distinguishes TDX status clearly: unconfigured / auth_failed / api_error / no_service / ok.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommuteHomeScreen(
    container: AppContainer,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val settings by container.preferencesManager.settings.collectAsState(initial = AppSettings())
    var loading by remember { mutableStateOf(false) }
    var response by remember { mutableStateOf<HomeCommuteResponse?>(null) }
    var selectedStopId by remember { mutableStateOf(settings.favoriteHomeStop.ifBlank { "pjhs" }) }

    val nowTime = remember { LocalTime.now() }
    val isMorningMode = nowTime.hour < 8
    val shuttleTime = LocalTime.of(7, 3)
    val minsToShuttle = ChronoUnit.MINUTES.between(nowTime, shuttleTime)

    fun refresh() {
        loading = true
        scope.launch {
            val worker = settings.workerUrl.ifBlank { CloudSyncClient.DEFAULT_WORKER_URL }
            response = CloudSyncClient.fetchHomeCommute(worker, settings.busRoutes)
            loading = false
        }
    }

    LaunchedEffect(settings.workerUrl, settings.busRoutes) {
        if (!isMorningMode) refresh()
    }

    Scaffold(
        containerColor = ChronosColors.Paper,
        topBar = {
            TopAppBar(
                title = { Text("早晚通勤與回家路線", color = ChronosColors.Ink, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = ChronosColors.Ink)
                    }
                },
                actions = {
                    IconButton(onClick = { refresh() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "重新整理", tint = ChronosColors.Sage)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = ChronosColors.Paper)
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Morning 07:03 Shuttle card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = if (isMorningMode) ChronosColors.SageLight else ChronosColors.Card),
                    border = BorderStroke(1.dp, if (isMorningMode) ChronosColors.Sage else ChronosColors.Divider)
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Default.DirectionsBus, contentDescription = null, tint = ChronosColors.Sage, modifier = Modifier.size(28.dp))
                        Column(Modifier.weight(1f)) {
                            Text("早上上學專車（07:03）", fontWeight = FontWeight.Bold, color = ChronosColors.Ink)
                            Text(
                                if (minsToShuttle > 0) "距離發車還有約 $minsToShuttle 分鐘"
                                else "今日 07:03 專車已過發車時間（以下為放學回家路線）",
                                style = MaterialTheme.typography.bodySmall,
                                color = ChronosColors.InkMuted
                            )
                        }
                    }
                }
            }

            // Status & route info card
            item {
                val res = response
                val (badgeLabel, badgeBg, badgeFg) = when (res?.tdxStatus) {
                    "ok" -> Triple("TDX 即時連線正常", ChronosColors.SageLight, ChronosColors.Sage)
                    "unconfigured" -> Triple("未設定 TDX Secret", Color(0xFFFEF6E4), Color(0xFF946200))
                    "auth_failed" -> Triple("TDX 驗證失敗 (HTTP ${res.httpStatus ?: "?"})", Color(0xFFFDF2EF), Color(0xFFB33A22))
                    "api_error" -> Triple("TDX API 錯誤 (HTTP ${res.httpStatus ?: "?"})", Color(0xFFFDF2EF), Color(0xFFB33A22))
                    "no_service" -> Triple("目前無即時班次", ChronosColors.CardMuted, ChronosColors.InkMuted)
                    else -> Triple("點擊右上角查詢即時動態", ChronosColors.CardMuted, ChronosColors.InkMuted)
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = ChronosColors.Card),
                    border = BorderStroke(1.dp, ChronosColors.Divider)
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("平鎮高中 → 營房前（4 候選站牌）", fontWeight = FontWeight.Bold, color = ChronosColors.Ink)
                        Text("查詢路線：${settings.busRoutes}", style = MaterialTheme.typography.bodySmall, color = ChronosColors.InkMuted)
                        Surface(shape = RoundedCornerShape(999.dp), color = badgeBg) {
                            Text(badgeLabel, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall, color = badgeFg, fontWeight = FontWeight.SemiBold)
                        }
                        if (!res?.message.isNullOrBlank()) {
                            Text(res!!.message, style = MaterialTheme.typography.bodySmall, color = ChronosColors.InkMuted)
                        }
                        if (loading) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = ChronosColors.Sage)
                        }
                    }
                }
            }

            // 4 Candidate Stops selector
            val stops = response?.stops ?: emptyList()
            if (stops.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        stops.chunked(2).forEach { pair ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                pair.forEach { stop ->
                                    FilterChip(
                                        selected = selectedStopId == stop.id,
                                        onClick = {
                                            selectedStopId = stop.id
                                            scope.launch { container.preferencesManager.setFavoriteHomeStop(stop.id) }
                                        },
                                        label = { Text("${stop.name} (${stop.walkMinutes}分)") },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }

                val activeStop = stops.find { it.id == selectedStopId } ?: stops.first()
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = ChronosColors.Card),
                        border = BorderStroke(1.dp, ChronosColors.Divider)
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("📍 ${activeStop.name}", fontWeight = FontWeight.Bold, color = ChronosColors.Ink)
                            Text("步行約 ${activeStop.walkMinutes} 分鐘 · 路線：${activeStop.supportedRoutes.joinToString("、")}", style = MaterialTheme.typography.bodySmall, color = ChronosColors.InkMuted)
                            Text(activeStop.transferHint, style = MaterialTheme.typography.bodySmall, color = ChronosColors.InkMuted)
                        }
                    }
                }

                if (activeStop.plans.isEmpty()) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = ChronosColors.CardMuted)
                        ) {
                            Text(
                                "目前此站牌暫無即時到站資料可試算（系統嚴格不顯示假即時時間）。",
                                modifier = Modifier.padding(14.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = ChronosColors.InkMuted
                            )
                        }
                    }
                } else {
                    items(activeStop.plans) { plan ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = ChronosColors.Card),
                            border = BorderStroke(1.dp, ChronosColors.Divider)
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(plan.routeSummary, fontWeight = FontWeight.Bold, color = ChronosColors.Ink)
                                    Text(
                                        "步行 ${plan.walkMinutes} 分 + 等車 ${plan.waitEtaMinutes ?: "--"} 分 + 乘車 ${plan.rideMinutes} 分" +
                                            if (plan.transferMinutes > 0) " + 轉乘 ${plan.transferMinutes} 分" else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ChronosColors.InkMuted
                                    )
                                }
                                Surface(shape = RoundedCornerShape(999.dp), color = ChronosColors.SageLight) {
                                    Text(
                                        "${plan.totalMinutes ?: "--"} 分",
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        fontWeight = FontWeight.Bold,
                                        color = ChronosColors.Sage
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
