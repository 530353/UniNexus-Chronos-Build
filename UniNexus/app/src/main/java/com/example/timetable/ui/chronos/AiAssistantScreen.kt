package com.example.timetable.ui.chronos

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.timetable.data.AppContainer
import com.example.timetable.data.chronos.ByokAiConfig
import com.example.timetable.data.chronos.ChronosJson
import com.example.timetable.data.chronos.CloudSyncClient
import com.example.timetable.data.chronos.SecureAiKeyStore
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

data class AiChatMessage(
    val id: Long = System.nanoTime(),
    val isUser: Boolean,
    val text: String,
    val timeLabel: String = LocalTime.now(ChronosJson.TAIPEI_ZONE).format(DateTimeFormatter.ofPattern("HH:mm")),
    val actions: List<CloudSyncClient.AiAgentActionResult> = emptyList(),
    val apiUsed: String? = null,
    val isError: Boolean = false
)

private data class AiQuickCommand(
    val label: String,
    val slash: String,
    val desc: String,
    val prompt: String
)

private val AI_QUICK_COMMANDS = listOf(
    AiQuickCommand("🛡️ 扣考健檢", "/健檢", "檢查今日課表、作業與扣考法規風險", "幫我檢查今天課表、未完成作業跟有沒有快扣考的科目"),
    AiQuickCommand("＋ 數學作業", "/作業", "新增作業並連動帶物清單", "幫我新增一個明天交的數學作業，預估 40 分鐘，順便把計算機加進帶物清單"),
    AiQuickCommand("🔄 調課自習", "/調課", "覆寫今日單節課表", "把今天第 5 節改成自習課"),
    AiQuickCommand("🚌 回家公車", "/公車", "查詢平鎮高中往營房前即時公車", "查一下現在平鎮高中往營房前最快的回家公車"),
    AiQuickCommand("⏱ 今晚讀書", "/讀書", "依未完成作業自動排程時間軸", "請幫我安排今晚最適合的作業與複習順序並排進時間軸")
)

/**
 * Full-screen route wrapper (kept for backward compatibility with existing navigation).
 */
@Composable
fun AiAssistantScreen(
    container: AppContainer,
    onBack: () -> Unit
) {
    val messages = remember { mutableStateListOf<AiChatMessage>() }
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = ChronosColors.Paper
    ) {
        AiAssistantChatContent(
            container = container,
            messages = messages,
            onClose = onBack,
            isSheet = false
        )
    }
}

/**
 * 90+ Point Reusable Chronos AI Chat Surface
 * Used by BOTH the global floating ✦ button BottomSheet and AiAssistantScreen.
 */
@Composable
fun AiAssistantChatContent(
    container: AppContainer,
    messages: SnapshotStateList<AiChatMessage>,
    onClose: () -> Unit,
    isSheet: Boolean = true
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyStore = remember { SecureAiKeyStore(context) }
    val listState = rememberLazyListState()

    var savedConfig by remember { mutableStateOf(keyStore.load()) }
    var fullControlMode by remember { mutableStateOf(true) }
    var inputText by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }
    var showSlashMenu by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var bannerNotice by remember { mutableStateOf<String?>(null) }

    val settings by container.preferencesManager.settings.collectAsState(initial = null)
    val subjects by container.subjectDao.observeAll().collectAsState(initial = emptyList())
    val entries by container.timetableDao.observeAll().collectAsState(initial = emptyList())
    val hwList by container.homeworkDao.observeUndoneWithItems().collectAsState(initial = emptyList())

    // Seed clean welcome message once
    LaunchedEffect(Unit) {
        if (messages.isEmpty()) {
            messages.add(
                AiChatMessage(
                    isUser = false,
                    text = if (savedConfig.isConfigured) {
                        "嗨！我已就緒，點下方快捷指令或輸入 / 即可直接操作課表、作業、帶物清單、時間軸與公車查詢。"
                    } else {
                        "嗨！點右上角「⚙」填好 API Key 與 Model 後，就能直接在這邊全權限操控你的 Chronos 系統；也可以先一鍵複製課表跳轉 Gemini。"
                    }
                )
            )
        }
    }

    LaunchedEffect(messages.size, isLoading) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    fun buildPromptSummary(question: String): String {
        val zone = ChronosJson.TAIPEI_ZONE
        val today = LocalDate.now(zone)
        val tomorrow = today.plusDays(1)
        val subMap = subjects.associateBy { it.id }

        fun classesOf(date: LocalDate): String {
            val dow = date.dayOfWeek.value
            if (dow !in 1..5) return "無正課（假日）"
            val names = entries.filter { it.dayOfWeek == dow }
                .sortedBy { it.period }
                .mapNotNull { e -> subMap[e.subjectId]?.name?.let { "第${e.period}節 $it" } }
            return if (names.isEmpty()) "無課表資料" else names.joinToString("、")
        }

        val pendingHw = hwList.take(8).joinToString("\n") {
            "- ${it.homework.title}（預估 ${it.homework.estimatedMinutes ?: 40} 分鐘）"
        }.ifBlank { "- 目前無未完成作業" }

        return buildString {
            appendLine("你是我的高中學習規劃助理，以下是我的 UniNexus Chronos 現況摘要：")
            appendLine("【今日課表 $today】${classesOf(today)}")
            appendLine("【明日課表 $tomorrow】${classesOf(tomorrow)}")
            appendLine("【未完成作業】\n$pendingHw")
            appendLine("【我的問題】${question.trim()}")
            appendLine("請以繁體中文提供簡潔、不壓縮睡眠（23:00–07:00）的具體排程建議。")
        }
    }

    fun sendPrompt(rawText: String) {
        val prompt = rawText.trim()
        if (prompt.isEmpty() || isLoading) return

        showSlashMenu = false
        inputText = ""
        bannerNotice = null
        messages.add(AiChatMessage(isUser = true, text = prompt))

        if (!savedConfig.isConfigured) {
            messages.add(
                AiChatMessage(
                    isUser = false,
                    text = "尚未設定 API Key，請先點右上角「⚙」完成連線設定。",
                    isError = true
                )
            )
            showSettingsDialog = true
            return
        }

        isLoading = true
        scope.launch {
            val wUrl = settings?.workerUrl.orEmpty()
            val sToken = settings?.syncToken.orEmpty()
            if (fullControlMode && wUrl.isNotBlank() && sToken.isNotBlank()) {
                val res = CloudSyncClient.invokeFullControlAiAgent(
                    workerUrl = wUrl,
                    syncToken = sToken,
                    config = savedConfig,
                    message = prompt,
                    fullControl = true
                )
                isLoading = false
                res.onSuccess { resp ->
                    messages.add(
                        AiChatMessage(
                            isUser = false,
                            text = resp.reply,
                            actions = resp.executedActions,
                            apiUsed = resp.apiUsed
                        )
                    )
                    if (resp.executedActions.any { it.ok }) {
                        CloudSyncClient.syncNow(
                            db = container.database,
                            workerUrl = wUrl,
                            syncToken = sToken,
                            lastSyncAt = settings?.lastSyncAt ?: 0L,
                            includePeriod8 = settings?.showPeriod8 ?: false
                        )
                        container.refreshTodayWidget()
                    }
                }.onFailure { err ->
                    messages.add(
                        AiChatMessage(
                            isUser = false,
                            text = "執行失敗：${err.message ?: "請檢查金鑰與網路"}",
                            isError = true
                        )
                    )
                }
            } else {
                val res = CloudSyncClient.askByokAi(savedConfig, buildPromptSummary(prompt))
                isLoading = false
                res.onSuccess { reply ->
                    messages.add(AiChatMessage(isUser = false, text = reply, apiUsed = "byok"))
                }.onFailure { err ->
                    messages.add(
                        AiChatMessage(
                            isUser = false,
                            text = "請求失敗：${err.message ?: "請檢查金鑰與網路"}",
                            isError = true
                        )
                    )
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ChronosColors.Paper)
            .imePadding()
    ) {
        // 1. Clean Minimalist Header
        Surface(
            color = ChronosColors.Card,
            tonalElevation = 0.dp,
            shadowElevation = 1.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    if (!isSheet) {
                        IconButton(onClick = onClose, modifier = Modifier.size(34.dp)) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "返回",
                                tint = ChronosColors.Ink,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                    }
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(ChronosColors.Sage),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Chronos AI",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = ChronosColors.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            if (savedConfig.isConfigured) "${savedConfig.model} · Responses API" else "尚未設定 API Key",
                            fontSize = 11.sp,
                            color = ChronosColors.InkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        onClick = { fullControlMode = !fullControlMode },
                        shape = RoundedCornerShape(999.dp),
                        color = if (fullControlMode) ChronosColors.Sage else ChronosColors.CardMuted
                    ) {
                        Text(
                            text = if (fullControlMode) "🔥 全權限" else "👀 唯讀",
                            color = if (fullControlMode) Color.White else ChronosColors.InkMuted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                    IconButton(onClick = { showSettingsDialog = true }, modifier = Modifier.size(34.dp)) {
                        Icon(
                            Icons.Default.Settings,
                            contentDescription = "AI 設定",
                            tint = ChronosColors.InkMuted,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    if (isSheet) {
                        IconButton(onClick = onClose, modifier = Modifier.size(34.dp)) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "關閉",
                                tint = ChronosColors.InkMuted,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }

        if (bannerNotice != null) {
            Surface(
                color = ChronosColors.SageLight,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    bannerNotice!!,
                    color = ChronosColors.Sage,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
        }

        // 2. Chat Message Stream
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(messages, key = { it.id }) { msg ->
                if (msg.isUser) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Surface(
                            shape = RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp),
                            color = ChronosColors.Sage,
                            modifier = Modifier.widthIn(max = 290.dp)
                        ) {
                            Column(Modifier.padding(horizontal = 13.dp, vertical = 9.dp)) {
                                Text(msg.text, color = Color.White, fontSize = 13.sp, lineHeight = 19.sp)
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    msg.timeLabel,
                                    color = Color.White.copy(alpha = 0.72f),
                                    fontSize = 10.sp,
                                    modifier = Modifier.align(Alignment.End)
                                )
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Start
                    ) {
                        Surface(
                            shape = RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp),
                            color = if (msg.isError) ChronosColors.DangerBg else ChronosColors.Card,
                            border = BorderStroke(
                                1.dp,
                                if (msg.isError) ChronosColors.Danger.copy(alpha = 0.3f) else ChronosColors.Divider
                            ),
                            modifier = Modifier.widthIn(max = 320.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    msg.text,
                                    color = if (msg.isError) ChronosColors.Danger else ChronosColors.Ink,
                                    fontSize = 13.sp,
                                    lineHeight = 20.sp
                                )
                                if (msg.actions.isNotEmpty()) {
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        msg.actions.forEach { act ->
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = if (act.ok) ChronosColors.SageLight else ChronosColors.DangerBg
                                            ) {
                                                Text(
                                                    text = "${if (act.ok) "✅" else "⚠️"} ${act.summary}",
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = if (act.ok) ChronosColors.Sage else ChronosColors.Danger,
                                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(msg.timeLabel, fontSize = 10.sp, color = ChronosColors.InkMuted)
                                    if (!msg.apiUsed.isNullOrBlank()) {
                                        Text(msg.apiUsed, fontSize = 10.sp, color = ChronosColors.InkMuted)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (isLoading) {
                item(key = "loading_indicator") {
                    Surface(
                        shape = RoundedCornerShape(18.dp, 18.dp, 18.dp, 4.dp),
                        color = ChronosColors.Card,
                        border = BorderStroke(1.dp, ChronosColors.Divider)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = ChronosColors.Sage
                            )
                            Text("思考與執行指令中…", fontSize = 12.sp, color = ChronosColors.InkMuted)
                        }
                    }
                }
            }
        }

        // 3. Slash Command Popover
        if (showSlashMenu) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                shape = RoundedCornerShape(18.dp),
                color = ChronosColors.Card,
                shadowElevation = 6.dp,
                border = BorderStroke(1.dp, ChronosColors.Divider)
            ) {
                Column(Modifier.padding(6.dp)) {
                    AI_QUICK_COMMANDS.forEach { cmd ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { sendPrompt(cmd.prompt) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = ChronosColors.SageLight
                            ) {
                                Text(
                                    cmd.slash,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = ChronosColors.Sage,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            Text(
                                cmd.desc,
                                fontSize = 12.sp,
                                color = ChronosColors.Ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // 4. Bottom Composer Bar + Scrollable Quick Chips
        Surface(
            color = ChronosColors.Card,
            tonalElevation = 0.dp,
            shadowElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AI_QUICK_COMMANDS.forEach { cmd ->
                        Surface(
                            onClick = { sendPrompt(cmd.prompt) },
                            shape = RoundedCornerShape(999.dp),
                            color = ChronosColors.Paper,
                            border = BorderStroke(1.dp, ChronosColors.Divider)
                        ) {
                            Text(
                                cmd.label,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = ChronosColors.Ink,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        onClick = { showSlashMenu = !showSlashMenu },
                        shape = RoundedCornerShape(12.dp),
                        color = if (showSlashMenu) ChronosColors.SageLight else ChronosColors.Paper,
                        border = BorderStroke(1.dp, ChronosColors.Divider),
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("/", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = ChronosColors.Sage)
                        }
                    }

                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { v ->
                            inputText = v
                            if (v == "/") showSlashMenu = true
                        },
                        placeholder = { Text("輸入指令或按 / 選功能…", fontSize = 13.sp, color = ChronosColors.InkMuted) },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ChronosColors.Sage,
                            unfocusedBorderColor = ChronosColors.Divider,
                            focusedContainerColor = ChronosColors.Paper,
                            unfocusedContainerColor = ChronosColors.Paper
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { sendPrompt(inputText) }),
                        modifier = Modifier.weight(1f)
                    )

                    FilledIconButton(
                        onClick = { sendPrompt(inputText) },
                        enabled = !isLoading && inputText.isNotBlank(),
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = ChronosColors.Sage,
                            contentColor = Color.White,
                            disabledContainerColor = ChronosColors.CardMuted,
                            disabledContentColor = ChronosColors.InkMuted
                        ),
                        modifier = Modifier.size(42.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Send,
                            contentDescription = "送出",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }

    // 5. BYOK Settings + Zero-Key Gemini Jump Dialog
    if (showSettingsDialog) {
        var apiKeyInput by remember { mutableStateOf(savedConfig.apiKey) }
        var baseUrlInput by remember { mutableStateOf(savedConfig.baseUrl) }
        var modelInput by remember { mutableStateOf(savedConfig.model) }

        AlertDialog(
            onDismissRequest = { showSettingsDialog = false },
            containerColor = ChronosColors.Card,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Key, contentDescription = null, tint = ChronosColors.Sage, modifier = Modifier.size(20.dp))
                    Text("AI 連線設定（BYOK）", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = ChronosColors.Ink)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "金鑰以 AndroidKeyStore AES-256-GCM 加密存於本機。",
                        fontSize = 11.sp,
                        color = ChronosColors.InkMuted
                    )
                    OutlinedTextField(
                        value = baseUrlInput,
                        onValueChange = { baseUrlInput = it },
                        label = { Text("Base URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = modelInput,
                        onValueChange = { modelInput = it },
                        label = { Text("Model") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = apiKeyInput,
                        onValueChange = { apiKeyInput = it },
                        label = { Text("API Key") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        onClick = {
                            val prompt = buildPromptSummary("請幫我安排今晚最適合的作業與複習順序")
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("Chronos Prompt", prompt))
                            bannerNotice = "已複製課表與作業摘要，正在開啟 Gemini…"
                            showSettingsDialog = false
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://gemini.google.com/")))
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("免 Key：複製課表並開啟 Gemini", fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val next = ByokAiConfig(
                            apiKey = apiKeyInput.trim(),
                            baseUrl = baseUrlInput.trim(),
                            model = modelInput.trim()
                        )
                        keyStore.save(next)
                        savedConfig = next
                        bannerNotice = "已加密儲存 AI 設定"
                        showSettingsDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ChronosColors.Sage)
                ) { Text("儲存") }
            },
            dismissButton = {
                TextButton(onClick = { showSettingsDialog = false }) {
                    Text("取消", color = ChronosColors.InkMuted)
                }
            }
        )
    }
}
