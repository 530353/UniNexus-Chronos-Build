package com.example.timetable.ui.features

import android.content.Intent
import android.net.Uri
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.example.timetable.data.TeacherDirectory
import com.example.timetable.data.TeacherGroup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.Charset
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private const val DIRECTORY_URL = "https://www.pjhs.tyc.edu.tw/MS_msg1?PS=IWW5WzG1Q34wDMNmyCGhgUOsKuUpQn7bnUs1QWojb18%3D"
private const val HANDBOOK_URL = "https://www.pjhs.tyc.edu.tw/MF_files/96_20260916140616_115%E5%AD%B8%E5%B9%B4%E5%BA%A6%E5%AD%B8%E7%94%9F%E6%89%8B%E5%86%8A_.pdf"
private const val ACADEMIC_URL = "https://www.pjhs.tyc.edu.tw/TB_msg1?PS=864Q8U4bMXZUNAMP84n7FwSfyxZizwPCkbrnVnTr0fedAr4rRH5FYUmSu26hsCgK"
private const val STUDENT_URL = "https://www.pjhs.tyc.edu.tw/TB_msg1?PS=TAoSCgJLCiDx07pdXN3pGuJc7bCBp8wk0KEIEscoJ3ddSPup8yLBJGWrJlLK6BaQ"
private const val REPAIR_URL = "https://www.pjhs.tyc.edu.tw/ERP_msg1?PS=munuTlth3BBwvedWZhsXhSP2gaxVZRcFnd1wI%2fZLbJ4%3d"

internal data class SchoolContact(val department: String, val name: String, val extension: String, val duties: String = "")
internal data class SchoolAnswer(val question: String, val answer: String, val office: String, val extension: String?, val source: String, val page: Int? = null)
private data class HandbookPage(val number: Int, val text: String)
private data class StaffMember(val name: String, val position: String, val telephone: String, val email: String)
private data class OfficeDuty(val name: String, val text: String)
private data class OfficeData(val office: String, val membersUrl: String, val dutiesUrl: String, val members: List<StaffMember>, val duties: List<OfficeDuty>)

internal object SchoolInfoData {
    val contacts = listOf(
        SchoolContact("校長室", "校長室", "110"), SchoolContact("校長室", "祕書", "111"), SchoolContact("校長室", "業務助理", "112"),
        SchoolContact("教務處", "教務主任", "210"), SchoolContact("教務處", "教學組", "211", "課表、多元選修、調課及課程"),
        SchoolContact("教務處", "註冊組", "212", "學生證補發、學籍、轉學、成績證明、獎助學金"),
        SchoolContact("教務處", "試務組", "213", "段考、補考、模擬考及升學考試報名"),
        SchoolContact("教務處", "設備組", "214", "教學設備、專科教室與設備損壞報修"),
        SchoolContact("教務處", "實驗研究組", "215", "重補修、實驗課程及語文競賽"), SchoolContact("教務處", "特教組", "216", "特殊教育服務與美術班相關業務"),
        SchoolContact("教務處", "印刷室", "217"), SchoolContact("教務處", "幹事", "218"),
        SchoolContact("學務處", "學務主任", "310"), SchoolContact("學務處", "訓育組／學務處幹事", "311", "班級幹部、校園活動及服務學習"),
        SchoolContact("學務處", "活動組", "312", "社團活動、班週會及學生手冊"), SchoolContact("學務處", "體育組", "313"), SchoolContact("學務處", "衛生組", "314", "午餐、環境衛生、健康檢查及學生保險"),
        SchoolContact("學務處", "健康中心", "316", "身體不適或校內健康問題"), SchoolContact("學務處", "主任教官", "320"),
        SchoolContact("學務處", "生活輔導組／教官室", "321", "請假、出缺勤、校園安全、交通車及生活輔導"),
        SchoolContact("總務處", "總務主任", "510"), SchoolContact("總務處", "事務組", "511"), SchoolContact("總務處", "文書組", "512"), SchoolContact("總務處", "出納組", "513"),
        SchoolContact("輔導處", "輔導主任", "610"), SchoolContact("輔導處", "輔導組", "611", "可洽詢輔導資源及轉介"), SchoolContact("輔導處", "輔導教師", "612 / 613", "與輔導教師聯繫"),
        SchoolContact("圖書與資訊", "圖書館主任", "820"), SchoolContact("圖書與資訊", "讀者服務／採編／流通櫃檯", "821"),
        SchoolContact("圖書與資訊", "資訊組／電腦機房", "233"), SchoolContact("圖書與資訊", "電腦教室 1", "231"), SchoolContact("圖書與資訊", "電腦教室 2", "232"),
        SchoolContact("行政", "人事室主任", "710"), SchoolContact("行政", "人事助理員", "711"), SchoolContact("行政", "會計室主任", "810"), SchoolContact("行政", "會計佐理員", "811"),
        SchoolContact("其他", "警衛室", "666"), SchoolContact("其他", "合作社", "888"),
        SchoolContact("教學研究室", "國文科", "221"), SchoolContact("教學研究室", "英文科", "222"), SchoolContact("教學研究室", "數學科", "223"), SchoolContact("教學研究室", "社會科", "224"), SchoolContact("教學研究室", "自然科", "225")
    )
    val answers = listOf(
        SchoolAnswer("學生證遺失或要補發怎麼辦？", "先向教務處註冊組詢問學生證補發，確認需準備的資料及最新辦理方式。", "註冊組", "212", ACADEMIC_URL),
        SchoolAnswer("生病或因事不能到校，要怎麼請假？", "先通知導師，並依請假類別準備證明；手冊列有線上及紙本流程。請向生輔組確認目前適用規定。", "生輔組／教官室", "321", HANDBOOK_URL, 22),
        SchoolAnswer("段考期間請假，如何辦理補考？", "手冊說明段考請假須依規定辦理並會知教務處，請儘速向試務組確認補考登記與證明文件。", "試務組", "213", HANDBOOK_URL, 22),
        SchoolAnswer("學籍、轉學、休學或成績證明要找誰？", "教務處註冊組辦理學籍異動與中英文成績證明等業務，先確認所需資料。", "註冊組", "212", ACADEMIC_URL),
        SchoolAnswer("課表、多元選修或調課有問題？", "可向教務處教學組詢問課表、多元選修與課程相關事宜。", "教學組", "211", ACADEMIC_URL),
        SchoolAnswer("便當菜色或午餐品質有問題？", "向學務處衛生組反映午餐業務；菜單可在本 App 的午餐便當菜單查看。", "衛生組", "314", STUDENT_URL),
        SchoolAnswer("在校身體不舒服，該找誰？", "先告知導師或附近師長，並視情況到健康中心尋求協助。", "健康中心", "316", DIRECTORY_URL),
        SchoolAnswer("社團、班級活動或學生手冊要問誰？", "學務處活動組負責社團、班週會與學生手冊等業務。活動組分機依組織成員資料列為 312，請向學校確認。", "學務處活動組", "312", STUDENT_URL),
        SchoolAnswer("交通車或出缺勤有問題？", "學務處生輔組負責學生專車與出缺勤管理，可向該組確認。", "生輔組／教官室", "321", STUDENT_URL),
        SchoolAnswer("遇到霸凌或校園安全問題怎麼辦？", "可以先向信任的導師、教官或輔導教師求助；生輔組業務包含校園安全與霸凌防治。", "生輔組／教官室", "321", STUDENT_URL),
        SchoolAnswer("課業、人際或情緒困擾想找人談？", "可向輔導處詢問適合的輔導資源，或直接聯繫輔導教師。", "輔導處", "611", DIRECTORY_URL),
        SchoolAnswer("教室教學設備損壞要找誰？", "教務處設備組業務包含教學設備管理與損壞修理申請，先告知老師並確認報修流程。", "設備組", "214", ACADEMIC_URL)
    )
    fun matches(query: String, vararg text: String): Boolean {
        val terms = query.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        val haystack = text.joinToString(" ").replace(Regex("\\s+"), "")
        return terms.all { term -> haystack.contains(term.replace(Regex("\\s+"), ""), ignoreCase = true) }
    }
    fun matchesDutyPosition(duty: String, position: String): Boolean {
        val aliases = when (duty) {
            "實驗研究組" -> listOf("實驗研究組", "實研組")
            "生輔組" -> listOf("生輔組", "生活輔導組")
            else -> listOf(duty)
        }
        return aliases.any { it.endsWith("組") && position.contains(it) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SchoolInfoScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    var tab by rememberSaveable { mutableStateOf("快速求助") }
    var query by rememberSaveable { mutableStateOf("") }
    var pageLimit by remember(query) { mutableIntStateOf(50) }
    var pages by remember { mutableStateOf<List<HandbookPage>>(emptyList()) }
    var teachers by remember { mutableStateOf<List<TeacherGroup>>(emptyList()) }
    var teacherStamp by remember { mutableStateOf("") }
    var teacherFilter by rememberSaveable { mutableStateOf("全部") }
    var teacherLoading by remember { mutableStateOf(false) }
    var teacherMessage by remember { mutableStateOf<String?>(null) }
    var offices by remember { mutableStateOf<List<OfficeData>>(emptyList()) }
    var expandedOffice by rememberSaveable { mutableStateOf<String?>(null) }
    var assetError by remember { mutableStateOf(false) }
    var chosenPage by remember { mutableStateOf<HandbookPage?>(null) }
    var callError by remember { mutableStateOf<String?>(null) }
    var hygieneClass by remember { mutableStateOf("") }
    var hygieneRows by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var hygieneMessage by remember { mutableStateOf("") }
    var entryClass by remember { mutableStateOf("") }
    var entrySeat by remember { mutableStateOf("") }
    var entryRecords by remember { mutableStateOf<List<List<String>>>(emptyList()) }
    var entryStatus by remember { mutableStateOf("") }
    var entryEnabled by remember { mutableStateOf(false) }
    LaunchedEffect(entryEnabled, entryClass, entrySeat) {
        if (entryEnabled) {
            while (true) {
                try {
                    val result = withContext(Dispatchers.IO) {
                        val c = URL("https://dept.pjhs.tyc.edu.tw/PJDC/manager/OPEN_search.aspx").openConnection() as HttpURLConnection
                        try {
                            c.connectTimeout = 12000; c.readTimeout = 15000; c.instanceFollowRedirects = false
                            check(c.responseCode == 200)
                            val text = c.inputStream.bufferedReader(Charset.forName("Big5")).use { it.readText() }
                            check(text.length < 2_000_000)
                            val rows = Regex("<tr\\b[^>]*>(.*?)</tr>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                            val cells = Regex("<t[dh]\\b[^>]*>(.*?)</t[dh]>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                            rows.findAll(text).map { row -> cells.findAll(row.groupValues[1]).map { android.text.Html.fromHtml(it.groupValues[1], android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim() }.toList() }
                                .filter { it.size == 7 && it[0].all(Char::isDigit) && it[0].isNotBlank() && (entryClass.isBlank() || it[2].contains(entryClass.trim())) && (entrySeat.isBlank() || it[3].trimStart('0') == entrySeat.trim().trimStart('0')) }.toList()
                        } finally { c.disconnect() }
                    }
                    entryRecords = result
                    entryStatus = "更新於 " + java.time.LocalTime.now().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss")) + " · 每分鐘更新"
                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                  catch (_: Exception) { entryStatus = "更新失敗，顯示的資料可能不是最新；請檢查網路。" }
                delay(60000)
            }
        }
    }
    var schoolService by remember { mutableStateOf<Pair<String, String>?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        try {
            val data = withContext(Dispatchers.IO) {
                val p = JSONArray(context.assets.open("school_handbook.json").bufferedReader(Charsets.UTF_8).use { it.readText() })
                val business = JSONArray(context.assets.open("school_business.json").bufferedReader(Charsets.UTF_8).use { it.readText() })
                val pageList = (0 until p.length()).map { p.getJSONObject(it).let { x -> HandbookPage(x.getInt("page"), x.getString("text")) } }
                val officeList = (0 until business.length()).map { i ->
                    val x = business.getJSONObject(i); val m = x.getJSONArray("members"); val d = x.getJSONArray("duties")
                    OfficeData(x.getString("office"), x.getString("membersUrl"), x.getString("dutiesUrl"),
                        (0 until m.length()).map { n -> m.getJSONObject(n).let { StaffMember(it.getString("name"), it.getString("position"), it.getString("telephone"), it.getString("email")) } },
                        (0 until d.length()).map { n -> d.getJSONObject(n).let { OfficeDuty(it.getString("name"), it.getString("text")) } })
                }
                pageList to officeList
            }
            pages = data.first; offices = data.second
            val snapshot = TeacherDirectory.load(context)
            teachers = snapshot.groups; teacherStamp = snapshot.fetchedAt
        } catch (_: Exception) { assetError = true }
    }
    fun open(url: String) { try { uri.openUri(url) } catch (_: Exception) { callError = "無法開啟連結，請稍後再試。" } }
    fun dial(ext: String?) {
        try {
            val number = "034287288" + if (ext.isNullOrBlank()) "" else "," + ext.substringBefore(' ').substringBefore('/')
            context.startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)))
        } catch (_: Exception) { callError = "無法開啟撥號畫面，學校總機是 03-4287288。" }
    }
    fun dialSafety() {
        try { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", "034288795", null))) }
        catch (_: Exception) { callError = "無法開啟撥號畫面，校安專線是 03-4288795。" }
    }
    Scaffold(topBar = { TopAppBar(title = { Text("學校資訊") }, navigationIcon = { TextButton(onClick = onBack) { Text("返回") } }) }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                    Column(Modifier.fillMaxWidth().padding(18.dp)) {
                        Text("平鎮高中學生服務", style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.height(6.dp)); Text("遇到問題，先找到能幫忙的人。")
                        Text("總機 03-4287288 · 校安 03-4288795", style = MaterialTheme.typography.bodyMedium)
                        Row {
                            TextButton(onClick = { dial(null) }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("撥打總機") }
                            TextButton(onClick = { dialSafety() }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("撥打校安") }
                            TextButton(onClick = { dial("322") }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("分機 322") }
                        }
                    }
                }
            }
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("快速求助", "電話分機", "業務職掌", "各科老師", "學生手冊", "入校紀錄", "衛生評分", "秩序評分", "班級經營").forEach { name ->
                        FilterChip(selected = tab == name, onClick = { tab = name; query = ""; hygieneRows = emptyList(); hygieneMessage = "" }, label = { Text(name) })
                    }
                }
            }
            if (tab != "班級經營" && tab != "入校紀錄" && tab != "衛生評分" && tab != "秩序評分") item {
                OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(when (tab) { "學生手冊" -> "搜尋手冊，例如請假、補考"; "各科老師" -> "搜尋老師姓名或科目"; else -> "搜尋問題、單位、分機或業務" }) })
            }
            item { Text("資料來源：平鎮高中官網；分機、職掌與手冊採 2026-11-12 快照，教師名單日期另列。人員與規定可能更新，辦理前請向學校確認。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            callError?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
            if (assetError) item { Text("部分資料讀取失敗，請重新開啟此頁。", color = MaterialTheme.colorScheme.error) }
            when (tab) {
                "快速求助" -> {
                    val answers = SchoolInfoData.answers.filter { SchoolInfoData.matches(query, it.question, it.answer, it.office, it.extension.orEmpty()) }
                    if (answers.isEmpty()) item { Text("找不到相符問題，請嘗試其他關鍵字或撥打總機。") }
                    items(answers) { answer -> Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp)) {
                        Text(answer.question, style = MaterialTheme.typography.titleMedium); Spacer(Modifier.height(8.dp))
                        Text(answer.answer); Spacer(Modifier.height(8.dp)); Text("建議聯繫：${answer.office}" + (answer.extension?.let { " · 分機 $it" } ?: " · 總機轉接"), color = MaterialTheme.colorScheme.primary)
                        if (answer.page != null) Text("來源：115 學年度學生手冊 PDF 第 ${answer.page} 頁", style = MaterialTheme.typography.bodySmall)
                        Row { TextButton(onClick = { dial(answer.extension) }) { Text("開啟撥號") }; TextButton(onClick = { open(answer.source) }) { Text("查看來源") }
                            if (answer.page != null) TextButton(onClick = { chosenPage = pages.firstOrNull { it.number == answer.page } }) { Text("讀手冊") }
                            if (answer.office == "設備組") TextButton(onClick = { open(REPAIR_URL) }) { Text("設備報修") }
                        }
                    } } }
                }
                "電話分機" -> {
                    val matches = SchoolInfoData.contacts.filter { SchoolInfoData.matches(query, it.department, it.name, it.extension, it.duties) }
                    if (matches.isEmpty()) item { Text("沒有符合的單位或分機。") }
                    items(matches) { c -> Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(14.dp)) {
                        Text("${c.department} · ${c.name}", style = MaterialTheme.typography.titleMedium)
                        Text("分機 ${c.extension}", color = MaterialTheme.colorScheme.primary)
                        if (c.duties.isNotBlank()) Text(c.duties)
                        Row { c.extension.split('/').map { it.trim() }.forEach { ext -> TextButton(onClick = { dial(ext) }) { Text("撥 $ext") } } }
                    } } }
                    item { TextButton(onClick = { open(DIRECTORY_URL) }) { Text("查看學校分機表") } }
                }
                "業務職掌" -> {
                    item { Text("官網按組別公布業務；承辦人名單按職稱列出，不推測個人負責哪一項。點開處室可查看完整內容。", style = MaterialTheme.typography.bodySmall) }
                    val matches = offices.filter { office -> SchoolInfoData.matches(query, office.office,
                        office.members.joinToString(" ") { "${it.name} ${it.position} ${it.telephone} ${it.email}" },
                        office.duties.joinToString(" ") { "${it.name} ${it.text}" }) }
                    if (offices.isEmpty() && !assetError) item { Text("正在讀取業務資料…") }
                    if (offices.isNotEmpty() && matches.isEmpty()) item { Text("沒有符合的處室、人員或業務。") }
                    items(matches, key = { it.office }) { office ->
                        val expanded = expandedOffice == office.office
                        Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp)) {
                            Text(office.office, style = MaterialTheme.typography.titleLarge)
                            Text("${office.members.size} 位公開成員 · " + if (office.duties.isEmpty()) "詳細分工尚未匯入" else "${office.duties.size} 組完整業務", style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = { expandedOffice = if (expanded) null else office.office }) { Text(if (expanded) "收合" else "查看承辦人及完整業務") }
                            if (expanded) {
                                Text("組織成員", style = MaterialTheme.typography.titleMedium)
                                office.members.forEach { member ->
                                    Spacer(Modifier.height(8.dp)); Text("${member.name} · ${member.position}", style = MaterialTheme.typography.titleSmall)
                                    if (member.telephone.isNotBlank()) Text("電話：${member.telephone}")
                                    if (member.email.isNotBlank()) Text("公務信箱：${member.email}", style = MaterialTheme.typography.bodySmall)
                                    val ext = Regex("(?:轉|#)\\s*(\\d{3,5})").find(member.telephone)?.groupValues?.get(1)
                                    if (ext != null) TextButton(onClick = { dial(ext) }) { Text("開啟撥號 · $ext") }
                                }
                                if (office.duties.isNotEmpty()) {
                                    Spacer(Modifier.height(12.dp)); HorizontalDivider(); Spacer(Modifier.height(12.dp))
                                    Text("各組業務", style = MaterialTheme.typography.titleMedium)
                                    office.duties.forEach { duty ->
                                        Spacer(Modifier.height(12.dp)); Text(duty.name, style = MaterialTheme.typography.titleSmall)
                                        val related = office.members.filter { SchoolInfoData.matchesDutyPosition(duty.name, it.position) }
                                        if (related.isNotEmpty()) Text("官網同組成員：" + related.joinToString("、") { "${it.name}（${it.position}）" }, color = MaterialTheme.colorScheme.primary)
                                        Text(duty.text)
                                    }
                                } else Text("此處室尚未整理可確認的完整職掌，請以學校公告為準。", style = MaterialTheme.typography.bodySmall)
                                TextButton(onClick = { open(office.membersUrl) }) { Text("官網組織成員來源") }
                                if (office.dutiesUrl.isNotBlank()) TextButton(onClick = { open(office.dutiesUrl) }) { Text("官網業務職掌來源") }
                            }
                        } }
                    }
                }
                "各科老師" -> {
                    item {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            (listOf("全部") + listOf("國文科", "英文科", "數學科", "自然科", "社會科", "藝能科")).forEach { parent ->
                                FilterChip(selected = teacherFilter == parent, onClick = { teacherFilter = parent }, label = { Text(parent) })
                            }
                        }
                    }
                    item {
                        Column {
                            Text("名單取得：$teacherStamp", style = MaterialTheme.typography.bodySmall)
                            TextButton(enabled = !teacherLoading, onClick = {
                                scope.launch {
                                    teacherLoading = true; teacherMessage = null
                                    try { val snapshot = TeacherDirectory.refresh(context); teachers = snapshot.groups; teacherStamp = snapshot.fetchedAt; teacherMessage = "已更新六類科目名單。" }
                                    catch (e: CancellationException) { throw e }
                                    catch (_: Exception) { teacherMessage = "更新失敗，保留原有名單；請檢查網路後重試。" }
                                    finally { teacherLoading = false }
                                }
                            }) { Text(if (teacherLoading) "正在更新…" else "更新官網名單") }
                            teacherMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                    val groups = teachers.filter { teacherFilter == "全部" || it.parent == teacherFilter }
                        .map { g -> g.copy(names = g.names.filter { SchoolInfoData.matches(query, g.parent, g.subject, it) }) }.filter { it.names.isNotEmpty() }
                    if (teachers.isEmpty() && !assetError) item { Text("正在讀取教師資料…") }
                    if (teachers.isNotEmpty() && groups.isEmpty()) item { Text("沒有符合的教師或科目。") }
                    items(groups, key = { it.parent + ":" + it.subject }) { g -> Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp)) {
                        Text(g.subject, style = MaterialTheme.typography.titleMedium)
                        if (g.subject != g.parent) Text("${g.parent} · ${g.names.size} 位", style = MaterialTheme.typography.bodySmall) else Text("${g.names.size} 位", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(6.dp)); g.names.forEach { name -> Text(name, modifier = Modifier.padding(vertical = 4.dp)) }
                        TextButton(onClick = { open(g.source) }) { Text("查閱該科官方名單") }
                    } } }
                    item { Text("目前整理國文、英文、數學、自然、社會、藝能；其他科目請向學校查詢。教師任教班級請以學校最新資訊為準。", style = MaterialTheme.typography.bodySmall) }
                }
                "學生手冊" -> {
                    item { Text("115 學年度手冊 · ${pages.size} 頁 · 內容由 PDF 擷取，可能有排版或辨識誤差。請以原始手冊及最新公告為準。", style = MaterialTheme.typography.bodySmall) }
                    item { TextButton(onClick = { open(HANDBOOK_URL) }) { Text("開啟官方完整手冊") } }
                    if (query.isBlank()) item { Text("輸入關鍵字，直接搜尋手冊各頁；例如「請假」、「補考」或「申訴」。") }
                    else {
                        val hits = pages.filter { SchoolInfoData.matches(query, it.text) }
                        item { Text("找到 ${hits.size} 頁" + if (hits.size > pageLimit) "，目前顯示前 $pageLimit 頁" else "") }
                        if (hits.isEmpty()) item { Text("找不到相符頁面。請更換關鍵字，或查看官方手冊。") }
                        items(hits.take(pageLimit)) { page ->
                            val clean = page.text.replace(Regex("\\s+"), " ").trim()
                            val pos = clean.indexOf(query.trim().substringBefore(' '), ignoreCase = true).coerceAtLeast(0)
                            val snippet = clean.substring((pos - 35).coerceAtLeast(0), (pos + 130).coerceAtMost(clean.length))
                            Card(onClick = { chosenPage = page }, modifier = Modifier.fillMaxWidth()) { Column(Modifier.padding(14.dp)) {
                                Text("PDF 第 ${page.number} 頁", style = MaterialTheme.typography.titleMedium); Text(snippet, maxLines = 4)
                                Text("點擊閱讀此頁", color = MaterialTheme.colorScheme.primary)
                            } }
                        }
                        if (hits.size > pageLimit) item { TextButton(onClick = { pageLimit += 50 }) { Text("顯示更多結果") } }
                    }
                }
                "衛生評分", "秩序評分" -> {
                    item { Text("查詢學校公開的班級評分；資料以學校網站為準。") }
                    item { OutlinedTextField(hygieneClass, { hygieneClass = it; hygieneRows = emptyList(); hygieneMessage = "" }, label = { Text("班級，例如 101") }, singleLine = true) }
                    item { Button(enabled = hygieneClass.isNotBlank(), onClick = {
                        val className = hygieneClass.trim()
                        val system = if (tab == "秩序評分") "PJECS" else "PJHTS"
                        scope.launch {
                            hygieneMessage = "查詢中…"; hygieneRows = emptyList()
                            try {
                                val result = withContext(Dispatchers.IO) {
                                    val c = URL("https://dept.pjhs.tyc.edu.tw/$system/manager/AC_admin.aspx").openConnection() as HttpURLConnection
                                    try {
                                        c.connectTimeout = 12000; c.readTimeout = 15000; c.instanceFollowRedirects = false; check(c.responseCode == 200)
                                        val text = c.inputStream.bufferedReader(Charset.forName("Big5")).use { it.readText() }; check(text.length < 2_000_000)
                                        val rows = Regex("<tr\\b[^>]*>(.*?)</tr>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                                        val cells = Regex("<t[dh]\\b[^>]*>(.*?)</t[dh]>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                                        var column = -1
                                        val found = mutableListOf<Pair<String, String>>()
                                        for (row in rows.findAll(text)) {
                                            val values = cells.findAll(row.groupValues[1]).map { android.text.Html.fromHtml(it.groupValues[1], android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim() }.toList()
                                            if (values.firstOrNull() == "日期") column = values.indexOf(className)
                                            else if (column > 0 && values.size > column && values[0].matches(Regex("\\d{4}/\\d{1,2}/\\d{1,2}.*"))) found.add(values[0] to values[column])
                                        }
                                        found
                                    } finally { c.disconnect() }
                                }
                                if (className == hygieneClass.trim() && ((system == "PJECS") == (tab == "秩序評分"))) { hygieneRows = result; hygieneMessage = if (result.isEmpty()) "沒有找到這個班級的公開評分。" else "已更新，來源為學校公開頁面。" }
                            } catch (e: CancellationException) { throw e } catch (_: Exception) { hygieneMessage = "讀取失敗，請檢查網路後再試。" }
                        }
                    }) { Text("查詢評分") } }
                    item { Text(hygieneMessage) }
                    items(hygieneRows) { (date, score) -> Card(Modifier.fillMaxWidth()) { Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween) { Text(date, Modifier.weight(1f)); Text(score) } } }
                }
                "入校紀錄" -> {
                    item { LaunchedEffect(Unit) { entryEnabled = true }; Text("學校公開的當日入校紀錄，每分鐘更新；班級與座號可選填以篩選。無紀錄不代表未到校。") }
                    item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(entryClass, { entryClass = it }, Modifier.weight(1f), label = { Text("班級") }, singleLine = true)
                        OutlinedTextField(entrySeat, { entrySeat = it }, Modifier.weight(1f), label = { Text("座號") }, singleLine = true)
                    } }
                    item { Text("目前顯示 ${entryRecords.size} 筆", style = MaterialTheme.typography.titleMedium) }
                    val categories = entryRecords.groupingBy { it[1] }.eachCount().toList().sortedByDescending { it.second }
                    items(categories) { (category, count) -> Column(Modifier.fillMaxWidth()) {
                        Text("$category：$count 筆")
                        LinearProgressIndicator(progress = { if (entryRecords.isEmpty()) 0f else count.toFloat() / entryRecords.size }, modifier = Modifier.fillMaxWidth())
                    } }
                    if (entryEnabled) item { Text(entryStatus.ifBlank { "正在查詢…" }) }
                    if (entryEnabled && entryStatus.startsWith("更新於") && entryRecords.isEmpty()) item { Text("目前沒有符合條件的紀錄。") }
                    items(entryRecords) { record -> Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp)) {
                        Text(record[1], style = MaterialTheme.typography.titleMedium)
                        Text("班級 ${record[2]} · 座號 ${record[3]}")
                        if (record[4].isNotBlank()) Text("入校  ${record[4]}")
                        if (record[5].isNotBlank()) Text("離校  ${record[5]}")
                        if (record[6].isNotBlank()) Text("週末／18 時後  ${record[6]}")
                    } } }
                    item { TextButton(onClick = { open("https://dept.pjhs.tyc.edu.tw/PJDC/manager/OPEN_search.aspx") }) { Text("查看學校資料來源") } }
                }
                "班級經營" -> {
                    item { Text("學校提供出缺席、秩序、衛生評分及進校紀錄等系統；部分服務可能需要登入或校內網路。") }
                    items(listOf(
                        "門禁申請" to "https://dept.pjhs.tyc.edu.tw/PJDC/manager/AC_admin.aspx",
                        "填寫設備報修" to "https://www.pjhs.tyc.edu.tw/ERP_msg2.aspx",
                        "設備報修進度" to REPAIR_URL,
                        "出缺席管理" to "https://dept.pjhs.tyc.edu.tw/PJMN/manager/AC_admin.aspx",
                        "秩序評分系統" to "https://dept.pjhs.tyc.edu.tw/PJECS/manager/AC_admin.aspx",
                        "衛生評分管理" to "https://dept.pjhs.tyc.edu.tw/PJHTS/manager/AC_admin.aspx",
                        "今日 8 點後進校紀錄" to "https://dept.pjhs.tyc.edu.tw/PJDC/manager/OPEN_search.aspx"
                    )) { (name, link) -> Card(onClick = { when (name) { "秩序評分系統" -> { hygieneRows = emptyList(); hygieneMessage = ""; tab = "秩序評分" }; "衛生評分管理" -> { hygieneRows = emptyList(); hygieneMessage = ""; tab = "衛生評分" }; else -> schoolService = name to link } }, modifier = Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp)) { Text(name, style = MaterialTheme.typography.titleMedium); Text("在 App 內開啟學校系統", color = MaterialTheme.colorScheme.primary) } } }
                    item { TextButton(onClick = { open("https://www.pjhs.tyc.edu.tw/Page1.htm") }) { Text("查看班級經營入口") } }
                }
            }
        }
    }
    schoolService?.let { (name, link) ->
        var serviceError by remember(link) { mutableStateOf(false) }
        var serviceLoading by remember(link) { mutableStateOf(true) }
        androidx.compose.ui.window.Dialog(onDismissRequest = { schoolService = null }, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(name, modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { schoolService = null }) { Text("關閉") }
                    }
                    Text("學校官方頁面；登入及驗證碼由學校系統處理。", modifier = Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
                    if (serviceLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (serviceError) Text("載入失敗，請檢查網路或稍後重試。", color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(12.dp))
                    AndroidView(modifier = Modifier.fillMaxSize(), factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            webViewClient = object : WebViewClient() {
                                override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) { serviceLoading = true; serviceError = false }
                                override fun onPageFinished(view: WebView, url: String?) { serviceLoading = false }
                                override fun onReceivedError(view: WebView, request: android.webkit.WebResourceRequest, error: android.webkit.WebResourceError) { if (request.isForMainFrame) { serviceLoading = false; serviceError = true } }
                                override fun shouldOverrideUrlLoading(view: WebView, request: android.webkit.WebResourceRequest): Boolean {
                                    val u = request.url
                                    return u.scheme != "https" || (u.host != "www.pjhs.tyc.edu.tw" && u.host != "dept.pjhs.tyc.edu.tw")
                                }
                            }
                            loadUrl(link)
                        }
                    }, onRelease = { it.stopLoading(); it.destroy() })
                }
            }
        }
    }
    chosenPage?.let { page -> AlertDialog(onDismissRequest = { chosenPage = null }, title = { Text("學生手冊 · PDF 第 ${page.number} 頁") },
        text = { Column(Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState())) { Text(page.text) } },
        confirmButton = { TextButton(onClick = { chosenPage = null }) { Text("關閉") } },
        dismissButton = { TextButton(onClick = { open(HANDBOOK_URL) }) { Text("官方 PDF") } }) }
}
