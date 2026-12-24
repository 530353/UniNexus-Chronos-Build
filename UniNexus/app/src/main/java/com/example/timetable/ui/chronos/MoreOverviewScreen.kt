package com.example.timetable.ui.chronos

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ListAlt
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.timetable.data.AppContainer
import com.example.timetable.data.AppSettings
import com.example.timetable.ui.navigation.Screen
import kotlinx.coroutines.launch

/**
 * Bento grouped 「更多」 overview tab (03_設計書 §2.3).
 * Consolidates Chronos tools, nav bar lift selector, Calendar sources entry, existing UniNexus features,
 * and Phase 4 placeholder buttons (LINE 班群整合 & 科技小日報 marked 「即將推出」).
 */
@Composable
fun MoreOverviewScreen(
    container: AppContainer? = null,
    onOpen: (Screen) -> Unit
) {
    var comingSoonTitle by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val settings by (container?.preferencesManager?.settings?.collectAsState(initial = AppSettings())
        ?: remember { mutableStateOf(AppSettings()) })

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(Modifier.padding(bottom = 4.dp)) {
                Text("更多", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = ChronosColors.Ink)
                Spacer(Modifier.height(4.dp))
                Text("時間管理、學習工具與校園協作入口", style = MaterialTheme.typography.bodyMedium, color = ChronosColors.InkMuted)
            }
        }

        if (container != null) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = ChronosColors.Card),
                    border = BorderStroke(1.dp, ChronosColors.Divider)
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("底部導覽列抬高高度", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = ChronosColors.Ink)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(0 to "0dp 標準", 32 to "32dp 推薦", 48 to "48dp 加高").forEach { (dpValue, label) ->
                                FilterChip(
                                    selected = settings.navBarLiftDp == dpValue,
                                    onClick = { scope.launch { container.preferencesManager.setNavBarLiftDp(dpValue) } },
                                    label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }

        item { SectionHeader("AI 與時間管理") }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MoreCard("AI 學習助理", "BYOK 保險箱／跳轉 Gemini", Icons.Default.AutoAwesome, Modifier.weight(1f)) { onOpen(Screen.AiAssistant) }
                MoreCard("書包攜帶清單", "依課表自動帶出課本裝備", Icons.Default.Backpack, Modifier.weight(1f)) { onOpen(Screen.PackingList) }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MoreCard("提案緩衝區", "檢視並套用重排提案", Icons.Default.Schedule, Modifier.weight(1f)) { onOpen(Screen.Proposals) }
                MoreCard("變更日誌", "套用／略過／撤銷紀錄", Icons.Default.History, Modifier.weight(1f)) { onOpen(Screen.Audit) }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MoreCard("日曆來源", "Google 日曆與 .ics 匯入", Icons.Default.CalendarMonth, Modifier.weight(1f)) { onOpen(Screen.CalendarSources) }
                MoreCard("專注計時", "精確寫入實際時間軸", Icons.Default.Timer, Modifier.weight(1f)) { onOpen(Screen.Focus) }
            }
        }
        item {
            val ctx = androidx.compose.ui.platform.LocalContext.current
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MoreCard("前往學校請假系統", "開啟平鎮高中請假頁面", Icons.Default.OpenInNew, Modifier.weight(1f)) {
                    val url = settings.leaveSystemUrl.ifBlank { "https://www.pjhs.tyc.edu.tw/" }
                    runCatching {
                        ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
                    }
                }
                MoreCard("科目管理", "教室、老師與學分", Icons.AutoMirrored.Filled.ListAlt, Modifier.weight(1f)) { onOpen(Screen.Subjects) }
            }
        }

        item { SectionHeader("學習與校園協作") }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MoreCard("回家路線小幫手", "07:03 專車／4 站牌往營房前", Icons.Default.DirectionsBus, Modifier.weight(1f)) { onOpen(Screen.CommuteHome) }
                MoreCard("校務出缺勤同步", "平鎮高中 SCH_UI 自動抓取", Icons.Default.Sync, Modifier.weight(1f)) { onOpen(Screen.SchoolPortalSync) }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MoreCard("午餐菜單與評分", "每日菜色＋1–5 星評分同步", Icons.Default.Restaurant, Modifier.weight(1f)) { onOpen(Screen.Lunch) }
                MoreCard("平鎮高中校務資訊", "處室、教師名錄、178 頁手冊", Icons.Default.School, Modifier.weight(1f)) { onOpen(Screen.SchoolInfo) }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MoreCard("自主學習", "108 課綱週記紀錄", Icons.AutoMirrored.Filled.MenuBook, Modifier.weight(1f)) { onOpen(Screen.SelfStudy) }
                MoreCard("學習工具箱", "錯題／筆記／複習卡", Icons.Default.Apps, Modifier.weight(1f)) { onOpen(Screen.Features) }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PlaceholderMoreCard("LINE 班群整合", "公告轉待辦與接龍範本", Icons.Default.Forum, Modifier.weight(1f)) {
                    comingSoonTitle = "LINE 班群整合"
                }
                PlaceholderMoreCard("科技小日報", "每日精選科技快訊", Icons.Default.Newspaper, Modifier.weight(1f)) {
                    comingSoonTitle = "科技小日報"
                }
            }
        }

        item { SectionHeader("設定與資料主權") }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MoreCard("節次時間", "調整早自習與 1–8 節", Icons.Default.Schedule, Modifier.weight(1f)) { onOpen(Screen.Periods) }
                MoreCard("設定與備份", "主題、通知與 JSON v2 備份", Icons.Default.Settings, Modifier.weight(1f)) { onOpen(Screen.Settings) }
            }
        }
    }

    if (comingSoonTitle != null) {
        AlertDialog(
            containerColor = ChronosColors.Card,
            onDismissRequest = { comingSoonTitle = null },
            title = { Text(comingSoonTitle!!, color = ChronosColors.Ink) },
            text = { Text("此功能已預留版位，將於後續階段（Phase 4）正式開放，目前 Phase 1 MVP 尚未啟用後端連線。", color = ChronosColors.InkMuted) },
            confirmButton = {
                TextButton(onClick = { comingSoonTitle = null }) {
                    Text("知道了", color = ChronosColors.Sage)
                }
            }
        )
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = ChronosColors.Sage,
        modifier = Modifier.padding(top = 4.dp)
    )
}

@Composable
private fun MoreCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = ChronosColors.Card),
        border = BorderStroke(1.dp, ChronosColors.Divider)
    ) {
        Column(Modifier.padding(14.dp)) {
            Icon(icon, contentDescription = null, tint = ChronosColors.Sage, modifier = Modifier.size(24.dp))
            Spacer(Modifier.height(10.dp))
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = ChronosColors.Ink)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = ChronosColors.InkMuted)
        }
    }
}

@Composable
private fun PlaceholderMoreCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = ChronosColors.CardMuted),
        border = BorderStroke(1.dp, ChronosColors.Divider)
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Icon(icon, contentDescription = null, tint = ChronosColors.InkMuted, modifier = Modifier.size(22.dp))
                Spacer(Modifier.weight(1f))
                Surface(color = ChronosColors.AmberBg, shape = RoundedCornerShape(6.dp)) {
                    Text(
                        "即將推出",
                        style = MaterialTheme.typography.labelSmall,
                        color = ChronosColors.Amber,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = ChronosColors.Ink)
            Spacer(Modifier.height(2.dp))
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = ChronosColors.InkMuted)
        }
    }
}
