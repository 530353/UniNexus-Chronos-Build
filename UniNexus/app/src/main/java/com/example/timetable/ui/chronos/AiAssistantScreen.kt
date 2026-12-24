package com.example.timetable.ui.chronos

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.timetable.data.AppContainer
import com.example.timetable.data.chronos.ByokAiConfig
import com.example.timetable.data.chronos.ChronosJson
import com.example.timetable.data.chronos.CloudSyncClient
import com.example.timetable.data.chronos.SecureAiKeyStore
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * Module 4: BYOK AI Encrypted Vault (AndroidKeyStore AES-256-GCM)
 * + 1-tap Jump to Gemini with structured schedule/homework/exam prompt.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiAssistantScreen(
    container: AppContainer,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyStore = remember { SecureAiKeyStore(context) }

    var savedConfig by remember { mutableStateOf(keyStore.load()) }
    var apiKeyInput by remember { mutableStateOf(savedConfig.apiKey) }
    var baseUrlInput by remember { mutableStateOf(savedConfig.baseUrl) }
    var modelInput by remember { mutableStateOf(savedConfig.model) }
    var userQuestion by remember { mutableStateOf("請幫我安排今晚最適合的作業與複習順序") }
    var aiReply by remember { mutableStateOf<String?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    val subjects by container.subjectDao.observeAll().collectAsState(initial = emptyList())
    val entries by container.timetableDao.observeAll().collectAsState(initial = emptyList())
    val hwList by container.homeworkDao.observeUndoneWithItems().collectAsState(initial = emptyList())

    fun buildPromptSummary(): String {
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
            appendLine("【今日課表 ${today}】${classesOf(today)}")
            appendLine("【明日課表 ${tomorrow}】${classesOf(tomorrow)}")
            appendLine("【未完成作業】\n$pendingHw")
            appendLine("【我的問題】${userQuestion.trim()}")
            appendLine("請以繁體中文提供簡潔、不壓縮睡眠（23:00–07:00）的具體排程建議。")
        }
    }

    Scaffold(
        containerColor = ChronosColors.Paper,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = ChronosColors.Paper),
                title = { Text("AI 學習助理", color = ChronosColors.Ink, fontWeight = FontWeight.SemiBold) },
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
                    Surface(color = ChronosColors.SageLight, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(statusMessage!!, color = ChronosColors.Sage, fontSize = 12.sp, modifier = Modifier.padding(12.dp))
                    }
                }
            }

            // Card 1: Zero-Key 1-tap Jump to Gemini
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = ChronosColors.Card),
                    border = BorderStroke(1.dp, ChronosColors.Divider)
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = ChronosColors.Sage, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("零門檻跳轉 Gemini（免 Key）", fontWeight = FontWeight.Bold, color = ChronosColors.Ink)
                        }
                        Text(
                            "自動彙整今日／明日課表與未完成作業成結構化提示詞，複製到剪貼簿並直接開啟 Gemini。",
                            fontSize = 12.sp,
                            color = ChronosColors.InkMuted
                        )
                        OutlinedTextField(
                            value = userQuestion,
                            onValueChange = { userQuestion = it },
                            label = { Text("想問 AI 什麼？") },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 2
                        )
                        Button(
                            onClick = {
                                val prompt = buildPromptSummary()
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("Chronos Prompt", prompt))
                                statusMessage = "已複製課表與作業摘要，正在開啟 Gemini…"
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://gemini.google.com/")))
                                }.onFailure {
                                    statusMessage = "已複製提示詞，請手動開啟 Gemini 貼上"
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = ChronosColors.Sage),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("複製課表摘要並開啟 Gemini", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            // Card 2: Full-Control AI Agent (100% system permissions) + BYOK Direct Fallback
            if (savedConfig.isConfigured) {
                item {
                    val settings by container.preferencesManager.settings.collectAsState(initial = null)
                    var fullControlMode by remember { mutableStateOf(true) }
                    var executedActions by remember { mutableStateOf<List<CloudSyncClient.AiAgentActionResult>>(emptyList()) }

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = ChronosColors.Card),
                        border = BorderStroke(1.dp, ChronosColors.Sage.copy(alpha = 0.45f))
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    if (fullControlMode) "🔥 AI 全權限總控模式（100% 操控）" else "👀 AI 唯讀建議模式",
                                    fontWeight = FontWeight.Bold,
                                    color = ChronosColors.Sage
                                )
                                Switch(
                                    checked = fullControlMode,
                                    onCheckedChange = { fullControlMode = it }
                                )
                            }
                            Text(
                                "支援 /responses 與 /chat/completions。開啟全權限後，AI 可直接新增／修改／刪除課表、調課、作業、考試、成績、時間軸、請假與帶物清單並同步至雲端。",
                                fontSize = 11.sp,
                                color = ChronosColors.InkMuted
                            )
                            Button(
                                enabled = !isLoading,
                                onClick = {
                                    isLoading = true
                                    aiReply = null
                                    executedActions = emptyList()
                                    scope.launch {
                                        val wUrl = settings?.workerUrl.orEmpty()
                                        val sToken = settings?.syncToken.orEmpty()
                                        if (fullControlMode && wUrl.isNotBlank() && sToken.isNotBlank()) {
                                            val res = CloudSyncClient.invokeFullControlAiAgent(
                                                workerUrl = wUrl,
                                                syncToken = sToken,
                                                config = savedConfig,
                                                message = userQuestion,
                                                fullControl = true
                                            )
                                            isLoading = false
                                            res.onSuccess { resp ->
                                                aiReply = resp.reply
                                                executedActions = resp.executedActions
                                                if (resp.executedActions.any { it.ok }) {
                                                    CloudSyncClient.syncNow(
                                                        db = container.database,
                                                        workerUrl = wUrl,
                                                        syncToken = sToken,
                                                        lastSyncAt = settings?.lastSyncAt ?: 0L,
                                                        includePeriod8 = settings?.showPeriod8 ?: false
                                                    )
                                                    container.refreshTodayWidget()
                                                    statusMessage = "AI 已執行 ${resp.executedActions.count { it.ok }} 項系統操作並同步完成"
                                                }
                                            }.onFailure {
                                                statusMessage = "AI 總控失敗：${it.message ?: "請檢查金鑰與網路"}"
                                            }
                                        } else {
                                            val res = CloudSyncClient.askByokAi(savedConfig, buildPromptSummary())
                                            isLoading = false
                                            res.onSuccess { aiReply = it }
                                                .onFailure { statusMessage = "請求失敗：${it.message ?: "請檢查金鑰與網路"}" }
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = ChronosColors.Sage),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(if (isLoading) "AI 思考與執行中…" else if (fullControlMode) "下達全權限指令" else "產生唯讀建議")
                            }
                            if (executedActions.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    executedActions.forEach { act ->
                                        Surface(
                                            color = if (act.ok) ChronosColors.SageLight else ChronosColors.CardMuted,
                                            shape = RoundedCornerShape(8.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                "${if (act.ok) "✅" else "❌"} ${act.summary}",
                                                fontSize = 12.sp,
                                                color = ChronosColors.Ink,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            if (aiReply != null) {
                                Surface(color = ChronosColors.SageLight, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    Text(aiReply!!, color = ChronosColors.Ink, fontSize = 13.sp, modifier = Modifier.padding(12.dp))
                                }
                            }
                        }
                    }
                }
            }

            // Card 3: Encrypted BYOK Vault Settings
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = ChronosColors.Card),
                    border = BorderStroke(1.dp, ChronosColors.Divider)
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Key, contentDescription = null, tint = ChronosColors.Amber, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("BYOK 加密保險箱（Android Keystore）", fontWeight = FontWeight.Bold, color = ChronosColors.Ink)
                        }
                        Text(
                            "金鑰採 AES-256-GCM 加密存於本機 noBackupFilesDir，絕不上傳雲端、絕不寫入備份 JSON。",
                            fontSize = 11.sp,
                            color = ChronosColors.InkMuted
                        )
                        OutlinedTextField(
                            value = apiKeyInput,
                            onValueChange = { apiKeyInput = it },
                            label = { Text("API Key") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = baseUrlInput,
                            onValueChange = { baseUrlInput = it },
                            label = { Text("Base URL（OpenAI / Gemini 相容）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = modelInput,
                            onValueChange = { modelInput = it },
                            label = { Text("Model 名稱") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    keyStore.clear()
                                    savedConfig = ByokAiConfig()
                                    apiKeyInput = ""
                                    statusMessage = "已清除本機加密金鑰"
                                }
                            ) { Text("清除金鑰", color = ChronosColors.Danger) }
                            Button(
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = ChronosColors.Sage),
                                onClick = {
                                    val cfg = ByokAiConfig(apiKeyInput, baseUrlInput, modelInput)
                                    keyStore.save(cfg)
                                    savedConfig = cfg
                                    statusMessage = "已加密儲存至 Android Keystore 保險箱"
                                }
                            ) { Text("加密儲存") }
                        }
                    }
                }
            }
        }
    }
}
