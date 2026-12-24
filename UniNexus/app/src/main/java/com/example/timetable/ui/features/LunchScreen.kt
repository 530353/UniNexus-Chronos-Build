package com.example.timetable.ui.features

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.timetable.data.AppDatabase
import com.example.timetable.data.LunchDay
import com.example.timetable.data.LunchLink
import com.example.timetable.data.LunchMenu
import com.example.timetable.data.LunchSheet
import com.example.timetable.data.LunchWorkbook
import com.example.timetable.data.chronos.LunchRating
import com.example.timetable.data.chronos.WearSyncBridge
import com.example.timetable.ui.chronos.ChronosColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

private data class TodayLunchHighlight(
    val date: LocalDate,
    val vendor: String,
    val mainDish: String,
    val sideDishes: List<Pair<String, String>>,
    val sourceTitle: String
)

private fun weekdayLabel(dayOfWeek: DayOfWeek): String = when (dayOfWeek) {
    DayOfWeek.MONDAY -> "週一"
    DayOfWeek.TUESDAY -> "週二"
    DayOfWeek.WEDNESDAY -> "週三"
    DayOfWeek.THURSDAY -> "週四"
    DayOfWeek.FRIDAY -> "週五"
    DayOfWeek.SATURDAY -> "週六"
    DayOfWeek.SUNDAY -> "週日"
}

private fun extractHighlight(day: LunchDay, vendor: String, sourceTitle: String): TodayLunchHighlight {
    val main = day.dishes.firstOrNull { it.first.contains("主菜") }?.second
        ?: day.dishes.firstOrNull { it.first.contains("主食") }?.second
        ?: day.dishes.firstOrNull()?.second
        ?: ""
    val sides = day.dishes.filterNot { it.first.contains("主菜") && it.second == main }
    return TodayLunchHighlight(
        date = day.date,
        vendor = vendor,
        mainDish = main,
        sideDishes = sides,
        sourceTitle = sourceTitle
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LunchScreen(onBack: () -> Unit) {
    var selected by remember { mutableStateOf<LunchLink?>(null) }
    var links by remember { mutableStateOf<List<LunchLink>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var refresh by remember { mutableIntStateOf(0) }
    var document by remember { mutableStateOf<LunchLink?>(null) }
    var sheets by remember { mutableStateOf<List<LunchSheet>>(emptyList()) }
    var pages by remember { mutableStateOf<List<Bitmap>>(emptyList()) }
    var sheetIndex by remember { mutableIntStateOf(0) }
    var showReviews by remember(document?.url, sheetIndex) { mutableStateOf(false) }
    var watchSyncStatus by remember { mutableStateOf<String?>(null) }
    var todayHighlight by remember { mutableStateOf<TodayLunchHighlight?>(null) }
    var autoLoadedToday by remember { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(1f) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dao = remember { AppDatabase.getInstance(context).lunchRatingDao() }
    val allRatings by dao.observeAll().collectAsState(initial = emptyList())
    val listState = rememberLazyListState()
    val today = remember { LocalDate.now(ZoneId.of("Asia/Taipei")) }
    val isWeekend = today.dayOfWeek == DayOfWeek.SATURDAY || today.dayOfWeek == DayOfWeek.SUNDAY
    val todayIso = today.toString()
    val todayRatingObj = allRatings.firstOrNull { it.date == todayIso }
    var ratingFeedback by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(selected?.url, document?.url) { listState.scrollToItem(0) }
    BackHandler(enabled = document != null || selected != null) {
        if (document != null) document = null else selected = null
    }
    val browser = LocalUriHandler.current
    fun open(url: String) {
        try {
            browser.openUri(url)
        } catch (e: Exception) {
            error = "無法開啟連結：${e.message ?: "請確認已安裝瀏覽器"}"
        }
    }

    // Load announcement list or attachment list
    LaunchedEffect(selected?.url, refresh) {
        if (document != null) return@LaunchedEffect
        loading = true
        error = null
        links = emptyList()
        try {
            val html = LunchMenu.fetch(selected?.url ?: LunchMenu.INDEX)
            links = if (selected == null) LunchMenu.announcements(html) else LunchMenu.attachments(html)
            if (links.isEmpty()) {
                error = "目前沒有找到菜單附件，可能是學校尚未公告或網站版型已變更。"
            } else if (selected == null && !autoLoadedToday && !isWeekend) {
                // Auto-fetch latest month's first XLSX menu in background to populate top "今日午餐" card & sync watch
                autoLoadedToday = true
                runCatching {
                    val latestAnnouncement = links.first()
                    val monthHtml = LunchMenu.fetch(latestAnnouncement.url)
                    val files = LunchMenu.attachments(monthHtml)
                    val firstXlsx = files.firstOrNull { it.url.substringBefore('?').endsWith(".xlsx", true) }
                    if (firstXlsx != null) {
                        val bytes = LunchMenu.fetchBytes(firstXlsx.url)
                        val parsedSheets = withContext(Dispatchers.IO) { LunchWorkbook.parse(bytes) }
                        for (s in parsedSheets) {
                            val match = s.days.firstOrNull { it.date == today }
                            if (match != null) {
                                val vendor = listOf(firstXlsx.title, s.name).filter { it.isNotBlank() }.joinToString(" · ")
                                val hl = extractHighlight(match, vendor, latestAnnouncement.title)
                                todayHighlight = hl
                                WearSyncBridge.pushTodayLunchToWatch(
                                    context = context,
                                    dateIso = todayIso,
                                    vendor = hl.vendor,
                                    mainDish = hl.mainDish,
                                    sideDishes = hl.sideDishes.filterNot { it.first.contains("主食") }.map { it.second }
                                )
                                watchSyncStatus = "已自動同步今日（$todayIso）真實菜色至手錶：${hl.mainDish}"
                                break
                            }
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.e("LunchMenu", "Failed to fetch lunch index", e)
            error = "無法連線學校午餐網站：${e.message ?: e.javaClass.simpleName}（請檢查網路後點「重新整理」）"
        } finally {
            loading = false
        }
    }

    // Load & parse selected XLSX or PDF menu file
    LaunchedEffect(document?.url, refresh) {
        val target = document
        if (target == null) {
            sheets = emptyList()
            pages = emptyList()
            showReviews = false
            return@LaunchedEffect
        }
        loading = true
        error = null
        sheets = emptyList()
        pages = emptyList()
        sheetIndex = 0
        zoom = 1f
        watchSyncStatus = null
        try {
            val bytes = LunchMenu.fetchBytes(target.url)
            val lowerUrl = target.url.substringBefore('?').lowercase()
            when {
                lowerUrl.endsWith(".xlsx") -> {
                    sheets = withContext(Dispatchers.IO) { LunchWorkbook.parse(bytes) }
                    if (sheets.isEmpty()) {
                        error = "已下載 Excel 菜單（${bytes.size / 1024} KB），但找不到「日期／主菜」表頭，請點下方「開啟原始公告」檢視。"
                    }
                }
                lowerUrl.endsWith(".pdf") -> {
                    pages = withContext(Dispatchers.IO) {
                        val file = java.io.File.createTempFile("lunch_", ".pdf", context.cacheDir)
                        try {
                            file.writeBytes(bytes)
                            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                                PdfRenderer(fd).use { renderer ->
                                    require(renderer.pageCount in 1..8) { "PDF 頁數異常（${renderer.pageCount} 頁）" }
                                    (0 until renderer.pageCount).map { index ->
                                        renderer.openPage(index).use { page ->
                                            val width = 1600
                                            val height = (width.toLong() * page.height / page.width).toInt().coerceIn(1, 3600)
                                            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bmp ->
                                                bmp.eraseColor(Color.WHITE)
                                                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                            }
                                        }
                                    }
                                }
                            }
                        } finally {
                            file.delete()
                        }
                    }
                    watchSyncStatus = "PDF 菜單已顯示於下方；若需同步文字菜色至手錶，請優先點選同月份的 Excel（.xlsx）菜單。"
                }
                else -> {
                    error = "此檔案格式暫時無法於 App 內直接顯示，請點下方「開啟原始公告」。"
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.e("LunchMenu", "Unable to read menu", e)
            error = "無法讀取此菜單：${e.message ?: e.javaClass.simpleName}"
        } finally {
            loading = false
        }
    }

    // Automatically update pinned highlight & push today's real lunch menu to Xiaomi Watch 2 Pro
    LaunchedEffect(sheets, sheetIndex, document?.title) {
        val sheet = sheets.getOrNull(sheetIndex) ?: return@LaunchedEffect
        val doc = document ?: return@LaunchedEffect
        val todayMenu = sheet.days.firstOrNull { it.date == today } ?: return@LaunchedEffect
        val vendor = listOf(doc.title, sheet.name).filter { it.isNotBlank() }.joinToString(" · ")
        val hl = extractHighlight(todayMenu, vendor, doc.title)
        todayHighlight = hl
        WearSyncBridge.pushTodayLunchToWatch(
            context = context,
            dateIso = todayIso,
            vendor = hl.vendor,
            mainDish = hl.mainDish,
            sideDishes = hl.sideDishes.filterNot { it.first.contains("主食") }.map { it.second }
        )
        watchSyncStatus = "已同步今日（$todayIso）真實菜色至手錶：${hl.mainDish}"
    }

    Scaffold(
        containerColor = ChronosColors.Paper,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = ChronosColors.Paper),
                title = { Text("午餐菜單與評分", color = ChronosColors.Ink, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = {
                        if (document != null) document = null else if (selected != null) selected = null else onBack()
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = ChronosColors.Ink)
                    }
                },
                actions = {
                    IconButton(onClick = {
                        autoLoadedToday = false
                        refresh++
                    }) {
                        Icon(Icons.Default.Refresh, contentDescription = "重新整理", tint = ChronosColors.Sage)
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            state = listState,
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // === v2.2 TOP PINNED 「今日午餐」 HERO CARD ===
            item {
                val hl = todayHighlight
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = ChronosColors.Card),
                    border = BorderStroke(1.5.dp, if (hl != null) ChronosColors.Sage else ChronosColors.Divider)
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Surface(color = ChronosColors.SageLight, shape = RoundedCornerShape(999.dp)) {
                                    Text(
                                        "今日午餐",
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = ChronosColors.Sage
                                    )
                                }
                                Text(
                                    "$todayIso（${weekdayLabel(today.dayOfWeek)}）",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ChronosColors.InkMuted
                                )
                            }
                            TextButton(
                                onClick = {
                                    autoLoadedToday = false
                                    refresh++
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                            ) {
                                Text("重新整理", fontSize = 12.sp, color = ChronosColors.Sage)
                            }
                        }

                        if (hl != null) {
                            if (hl.vendor.isNotBlank()) {
                                Text(
                                    hl.vendor,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ChronosColors.InkMuted
                                )
                            }
                            Text(
                                hl.mainDish,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = ChronosColors.Ink
                            )
                            if (hl.sideDishes.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    hl.sideDishes.forEach { (cat, dish) ->
                                        Surface(
                                            color = ChronosColors.Paper,
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.dp, ChronosColors.Divider)
                                        ) {
                                            Text(
                                                "$cat：$dish",
                                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = ChronosColors.Ink
                                            )
                                        }
                                    }
                                }
                            }
                        } else if (isWeekend) {
                            Text(
                                "今日無供餐（週末例假日）",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = ChronosColors.InkMuted
                            )
                        } else {
                            Text(
                                if (loading) "正在自動查詢今日午餐菜色…" else "尚未查詢到今日菜單",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = ChronosColors.InkMuted
                            )
                            Text(
                                "可點選下方當月廠商的 Excel（.xlsx）菜單，系統會自動置頂顯示今日菜色並同步手錶。",
                                style = MaterialTheme.typography.bodySmall,
                                color = ChronosColors.InkMuted
                            )
                        }

                        HorizontalDivider(color = ChronosColors.Divider)

                        // Inline 1–5 star rating inside top pinned card
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                if (todayRatingObj != null) "今日評分：${todayRatingObj.stars}／5" else "為今日午餐評分",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = ChronosColors.Ink
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                val currentStars = todayRatingObj?.stars ?: 0
                                (1..5).forEach { n ->
                                    TextButton(
                                        onClick = {
                                            scope.launch {
                                                val existing = dao.getByDate(todayIso)
                                                dao.upsert(
                                                    (existing ?: LunchRating(date = todayIso, stars = n))
                                                        .copy(stars = n, updatedAt = System.currentTimeMillis())
                                                )
                                                ratingFeedback = "已儲存今日 $n 星評分（可同步手錶與雲端）"
                                            }
                                        },
                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                        modifier = Modifier.height(34.dp).widthIn(min = 32.dp)
                                    ) {
                                        Text(
                                            if (n <= currentStars) "★" else "☆",
                                            fontSize = 20.sp,
                                            color = if (n <= currentStars) androidx.compose.ui.graphics.Color(0xFFD99B00) else ChronosColors.InkMuted
                                        )
                                    }
                                }
                            }
                        }
                        ratingFeedback?.let {
                            Text(it, style = MaterialTheme.typography.labelSmall, color = ChronosColors.Sage)
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("平鎮高中官方每月菜單", style = MaterialTheme.typography.titleMedium, color = ChronosColors.Ink, fontWeight = FontWeight.Bold)
                    Text("點選月份與廠商即可切換不同菜單，系統將同步更新置頂卡片與小米手錶。", style = MaterialTheme.typography.bodySmall, color = ChronosColors.InkMuted)
                }
            }
            selected?.let { item { Text("公告：${it.title}", style = MaterialTheme.typography.titleSmall, color = ChronosColors.Sage, fontWeight = FontWeight.SemiBold) } }
            document?.let { item { Text("檔案：${it.title}", style = MaterialTheme.typography.titleSmall, color = ChronosColors.Ink, fontWeight = FontWeight.SemiBold) } }

            watchSyncStatus?.let { status ->
                item {
                    Surface(
                        color = ChronosColors.SageLight,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(status, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall, color = ChronosColors.Sage, fontWeight = FontWeight.Medium)
                    }
                }
            }

            if (loading) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), color = ChronosColors.Sage, strokeWidth = 2.dp)
                        Text("正在查詢平鎮高中午餐網站…", color = ChronosColors.InkMuted)
                    }
                }
            }

            error?.let { message ->
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color(0xFFFDF2EF)),
                        border = BorderStroke(1.dp, androidx.compose.ui.graphics.Color(0xFFF2C9BF)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(message, color = androidx.compose.ui.graphics.Color(0xFFB33A22), style = MaterialTheme.typography.bodySmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { refresh++ },
                                    colors = ButtonDefaults.buttonColors(containerColor = ChronosColors.Sage)
                                ) { Text("重新整理") }
                                OutlinedButton(onClick = { open(document?.url ?: selected?.url ?: LunchMenu.INDEX) }) {
                                    Text("開啟原始網頁")
                                }
                            }
                        }
                    }
                }
            }

            if (document == null) {
                items(links, key = { it.url }) { link ->
                    Card(
                        onClick = { if (selected == null) selected = link else document = link },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = ChronosColors.Card),
                        border = BorderStroke(1.dp, ChronosColors.Divider)
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Text(link.title, style = MaterialTheme.typography.titleMedium, color = ChronosColors.Ink)
                            Spacer(Modifier.height(4.dp))
                            val hint = when {
                                selected == null -> "點選查看各廠商菜單"
                                link.url.substringBefore('?').endsWith(".xlsx", true) -> "Excel 菜單（可自動解析菜色並同步手錶）"
                                else -> "PDF 菜單（可放大瀏覽原圖）"
                            }
                            Text(hint, style = MaterialTheme.typography.bodySmall, color = ChronosColors.Sage)
                        }
                    }
                }
            }

            if (document != null && (sheets.isNotEmpty() || pages.isNotEmpty())) {
                item {
                    OutlinedButton(onClick = { showReviews = !showReviews }) {
                        Text(if (showReviews) "收起歷史評分與心得" else "查看歷史評分／撰寫心得")
                    }
                }
                if (showReviews) {
                    item { LunchReviews(document = document!!, box = sheets.getOrNull(sheetIndex)?.name.orEmpty()) }
                }
            }

            if (sheets.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        sheets.forEachIndexed { index, sheet ->
                            FilterChip(
                                selected = sheetIndex == index,
                                onClick = { sheetIndex = index },
                                label = { Text(sheet.name) }
                            )
                        }
                    }
                }
                val days = sheets.getOrNull(sheetIndex)?.days.orEmpty().sortedBy { it.date }
                val ordered = days.filter { !it.date.isBefore(today) } + days.filter { it.date.isBefore(today) }
                items(ordered) { day ->
                    val isToday = day.date == today
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = if (isToday) ChronosColors.SageLight else ChronosColors.Card),
                        border = BorderStroke(1.dp, if (isToday) ChronosColors.Sage else ChronosColors.Divider)
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                day.date.toString() + "（${weekdayLabel(day.date.dayOfWeek)}）" + if (isToday) " · 今天" else "",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (isToday) ChronosColors.Sage else ChronosColors.Ink
                            )
                            day.dishes.forEach { (label, dish) ->
                                Text("$label：$dish", color = ChronosColors.Ink, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }

            if (pages.isNotEmpty()) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { zoom = (zoom - .5f).coerceAtLeast(1f) }) { Text("縮小") }
                        TextButton(onClick = { zoom = (zoom + .5f).coerceAtMost(3f) }) { Text("放大") }
                        Text("${(zoom * 100).toInt()}%", color = ChronosColors.InkMuted)
                    }
                }
                items(pages.size) { index ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("第 ${index + 1} 頁／共 ${pages.size} 頁", color = ChronosColors.InkMuted, style = MaterialTheme.typography.bodySmall)
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val imageWidth = maxWidth * zoom
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                                Image(
                                    pages[index].asImageBitmap(),
                                    contentDescription = "官方菜單第 ${index + 1} 頁",
                                    modifier = Modifier.width(imageWidth)
                                )
                            }
                        }
                    }
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { autoLoadedToday = false; refresh++ }) { Text("重新整理", color = ChronosColors.Sage) }
                    TextButton(onClick = { open(document?.url ?: selected?.url ?: LunchMenu.INDEX) }) { Text("開啟原始公告", color = ChronosColors.Sage) }
                }
            }
        }
    }
}

@Composable
private fun LunchReviews(document: LunchLink, box: String) {
    val context = LocalContext.current
    val dao = remember { AppDatabase.getInstance(context).lunchRatingDao() }
    val ratings by dao.observeAll().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var date by remember(document.url, box) { mutableStateOf(LocalDate.now(ZoneId.of("Asia/Taipei")).toString()) }
    var score by remember(document.url, box) { mutableIntStateOf(5) }
    var comment by remember(document.url, box) { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val dateValid = runCatching { LocalDate.parse(date) }.isSuccess

    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("歷史午餐評分與心得", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = ChronosColors.Ink)
        OutlinedTextField(date, { date = it }, label = { Text("用餐日期 YYYY-MM-DD") }, isError = date.isNotBlank() && !dateValid, singleLine = true, modifier = Modifier.fillMaxWidth())
        Text("評分：$score／5", color = ChronosColors.Ink)
        Row { (1..5).forEach { n -> TextButton(onClick = { score = n }, contentPadding = PaddingValues(horizontal = 4.dp)) { Text(if (n <= score) "★" else "☆", color = if (n <= score) androidx.compose.ui.graphics.Color(0xFFD99B00) else ChronosColors.InkMuted) } } }
        OutlinedTextField(comment, { comment = it }, label = { Text("心得（可留空）") }, modifier = Modifier.fillMaxWidth())
        Button(
            enabled = dateValid && !saving,
            colors = ButtonDefaults.buttonColors(containerColor = ChronosColors.Sage),
            onClick = {
                scope.launch {
                    saving = true
                    try {
                        val existing = dao.getByDate(date)
                        val entry = (existing ?: LunchRating(date = date, stars = score))
                            .copy(stars = score, note = comment.trim(), updatedAt = System.currentTimeMillis())
                        dao.upsert(entry)
                        comment = ""
                        message = "評分已儲存並可同步至手錶與雲端。"
                    } catch (e: Exception) {
                        message = "儲存失敗：${e.message ?: "請重試"}"
                    } finally {
                        saving = false
                    }
                }
            }
        ) { Text("儲存評分") }
        message?.let { Text(it, color = ChronosColors.Sage, style = MaterialTheme.typography.bodySmall) }
        if (ratings.isEmpty()) Text("目前沒有評分紀錄。", style = MaterialTheme.typography.bodySmall, color = ChronosColors.InkMuted)
        ratings.forEach { review ->
            Card(
                Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = ChronosColors.Card),
                border = BorderStroke(1.dp, ChronosColors.Divider)
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text("${review.date}　${"★".repeat(review.stars.coerceIn(1, 5))}", color = ChronosColors.Ink)
                    if (review.note.isNotBlank()) Text(review.note, color = ChronosColors.InkMuted, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
