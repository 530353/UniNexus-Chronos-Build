package com.example.timetable.wear

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

private val WearBlack = Color(0xFF080B09)
private val WearEmerald = Color(0xFF4ADE80)
private val WearEmeraldDim = Color(0xFF1F3D2B)
private val WearSurface = Color(0xFF141A16)
private val WearSurfaceSelected = Color(0xFF214A32)
private val WearMuted = Color(0xFF9FB0A6)
private val WearGold = Color(0xFFFBBF24)
private val WearWarn = Color(0xFFF87171)

private const val PREFS_NAME = "chronos_wear_v21"
private const val KEY_PENDING_QUEUE = "pending_quick_entries"
private const val KEY_LUNCH_JSON = "cached_lunch_json"

class WearMainActivity : ComponentActivity(), DataClient.OnDataChangedListener {
    private val stateJson = mutableStateOf<JSONObject?>(null)
    private val lunchJson = mutableStateOf<JSONObject?>(null)
    private val pendingCount = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        loadCachedLunch()
        refreshPendingCount()
        setContent {
            WearChronosApp(
                synced = stateJson.value,
                syncedLunch = lunchJson.value,
                pendingQueueCount = pendingCount.intValue,
                onSendCommuteHome = { onResult ->
                    sendMessageToPhone("/chronos/v2/open_commute_home", "go", onResult)
                },
                onSendLunchRating = { stars, onResult ->
                    sendMessageToPhone("/chronos/v2/lunch_rating", stars.toString(), onResult)
                },
                onSubmitQuickEntry = { type, subject, content, period, onResult ->
                    val payload = JSONObject().apply {
                        put("type", type)
                        put("subject", subject)
                        put("content", content)
                        if (period != null) put("period", period)
                        put("timestamp", System.currentTimeMillis())
                    }
                    sendMessageToPhone("/chronos/v2/quick_entry", payload.toString()) { delivered ->
                        if (delivered) {
                            onResult(true, "已同步：$subject・$content")
                        } else {
                            enqueuePendingQuickEntry(payload)
                            onResult(false, "已暫存（待藍牙連線同步）")
                        }
                    }
                }
            )
        }
    }

    override fun onResume() {
        super.onResume()
        runCatching { Wearable.getDataClient(this).addListener(this) }
        flushPendingQuickEntries()
    }

    override fun onPause() {
        runCatching { Wearable.getDataClient(this).removeListener(this) }
        super.onPause()
    }

    override fun onDataChanged(events: DataEventBuffer) {
        for (event in events) {
            if (event.type != DataEvent.TYPE_CHANGED) continue
            val path = event.dataItem.uri.path
            val raw = DataMapItem.fromDataItem(event.dataItem).dataMap.getString("payload_json") ?: continue
            runCatching {
                val obj = JSONObject(raw)
                when (path) {
                    "/chronos/v2/state" -> stateJson.value = obj
                    "/chronos/v2/lunch_today" -> {
                        lunchJson.value = obj
                        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                            .edit()
                            .putString(KEY_LUNCH_JSON, raw)
                            .apply()
                    }
                }
            }
        }
    }

    private fun loadCachedLunch() {
        val raw = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_LUNCH_JSON, null) ?: return
        runCatching { lunchJson.value = JSONObject(raw) }
    }

    private fun refreshPendingCount() {
        val raw = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_PENDING_QUEUE, "[]") ?: "[]"
        pendingCount.intValue = runCatching { JSONArray(raw).length() }.getOrDefault(0)
    }

    private fun enqueuePendingQuickEntry(item: JSONObject) {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val arr = runCatching { JSONArray(prefs.getString(KEY_PENDING_QUEUE, "[]") ?: "[]") }.getOrElse { JSONArray() }
        arr.put(item)
        prefs.edit().putString(KEY_PENDING_QUEUE, arr.toString()).apply()
        pendingCount.intValue = arr.length()
    }

    private fun flushPendingQuickEntries() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val arr = runCatching { JSONArray(prefs.getString(KEY_PENDING_QUEUE, "[]") ?: "[]") }.getOrElse { return }
        if (arr.length() == 0) return

        runCatching {
            Wearable.getNodeClient(this).connectedNodes.addOnSuccessListener { nodes ->
                if (nodes.isEmpty()) return@addOnSuccessListener
                val nodeId = nodes.first().id
                for (i in 0 until arr.length()) {
                    val data = arr.getJSONObject(i).toString().toByteArray(Charsets.UTF_8)
                    Wearable.getMessageClient(this).sendMessage(nodeId, "/chronos/v2/quick_entry", data)
                }
                prefs.edit().putString(KEY_PENDING_QUEUE, "[]").apply()
                pendingCount.intValue = 0
            }
        }
    }

    private fun sendMessageToPhone(path: String, message: String, onDone: (Boolean) -> Unit) {
        runCatching {
            Wearable.getNodeClient(this).connectedNodes
                .addOnSuccessListener { nodes ->
                    if (nodes.isEmpty()) {
                        onDone(false)
                        return@addOnSuccessListener
                    }
                    val nodeId = nodes.first().id
                    val data = message.toByteArray(Charsets.UTF_8)
                    Wearable.getMessageClient(this).sendMessage(nodeId, path, data)
                        .addOnSuccessListener { onDone(true) }
                        .addOnFailureListener { onDone(false) }
                }
                .addOnFailureListener { onDone(false) }
        }.onFailure { onDone(false) }
    }
}

private data class QuickEntryDraft(
    val type: String, // "homework" | "exam"
    val defaultSubject: String,
    val period: Int?
)

@Composable
private fun WearChronosApp(
    synced: JSONObject?,
    syncedLunch: JSONObject?,
    pendingQueueCount: Int,
    onSendCommuteHome: ((Boolean) -> Unit) -> Unit,
    onSendLunchRating: (Int, (Boolean) -> Unit) -> Unit,
    onSubmitQuickEntry: (String, String, String, Int?, (Boolean, String) -> Unit) -> Unit
) {
    val zone = remember { ZoneId.of("Asia/Taipei") }
    var nowTime by remember { mutableStateOf(LocalTime.now(zone)) }
    val todayIso = remember { LocalDate.now(zone).toString() }
    var feedback by remember { mutableStateOf("") }
    var feedbackError by remember { mutableStateOf(false) }
    var selectedStars by remember(synced) { mutableIntStateOf(synced?.optInt("lunchRating", 0) ?: 0) }
    var draft by remember { mutableStateOf<QuickEntryDraft?>(null) }

    val includePeriod8 = synced?.optBoolean("includePeriod8", false) ?: false

    // Auto-clear feedback banner after 3 seconds
    LaunchedEffect(feedback) {
        if (feedback.isNotEmpty()) {
            delay(3000L)
            feedback = ""
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            nowTime = LocalTime.now(zone)
            delay(30_000L)
        }
    }

    val slot = remember(nowTime, includePeriod8) {
        WearScheduleEngine.resolve(nowTime, includePeriod8)
    }

    // Real lunch text: NEVER falls back to fake "美味午餐"
    val lunchSource = syncedLunch ?: synced
    val realLunchText = remember(lunchSource, todayIso) {
        WearScheduleEngine.formatLunchText(
            lunchDate = lunchSource?.optString("lunchDate", "").orEmpty(),
            todayIso = todayIso,
            mainDish = lunchSource?.optString("lunchMain", "").orEmpty(),
            sideDishes = lunchSource?.optString("lunchSides", "").orEmpty(),
            fallbackPreview = lunchSource?.optString("lunchPreview", "").orEmpty()
        )
    }
    val realLunchVendor = lunchSource?.optString("lunchVendor", "").orEmpty()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(WearBlack),
        contentAlignment = Alignment.Center
    ) {
        val activeDraft = draft
        if (activeDraft != null) {
            QuickEntryDialogScreen(
                draft = activeDraft,
                onCancel = { draft = null },
                onConfirm = { subject, content ->
                    onSubmitQuickEntry(activeDraft.type, subject, content, activeDraft.period) { ok, msg ->
                        feedback = msg
                        feedbackError = !ok
                        draft = null
                    }
                }
            )
            return@Box
        }

        // Outer circular progress ring for AMOLED round 466x466 watch
        Canvas(modifier = Modifier.fillMaxSize().padding(6.dp)) {
            drawArc(
                color = WearEmeraldDim,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round)
            )
            val sweep = 360f * (slot.progressPercent / 100f)
            drawArc(
                color = if (slot.mode == WearSlotMode.NAP) WearEmerald.copy(alpha = 0.4f) else WearEmerald,
                startAngle = -90f,
                sweepAngle = sweep,
                useCenter = false,
                style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = if (slot.silent) "🔇 ${slot.label}" else slot.label,
                color = WearEmerald,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(Modifier.height(4.dp))

            when (slot.mode) {
                WearSlotMode.MORNING -> {
                    Text("07:03 專車", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("倒數 ${slot.minutesRemaining} 分", color = WearEmerald, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    val sTemp = synced?.optString("shuanglianTempC", "--") ?: "--"
                    val bPop = synced?.optString("beishiPop", "--") ?: "--"
                    Text("雙連 ${sTemp}° · 北勢雨 ${bPop}%", color = WearMuted, fontSize = 11.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        synced?.optString("upcomingSummary", "今日無緊急考試") ?: "今日無緊急考試",
                        color = Color.White,
                        fontSize = 11.sp,
                        textAlign = TextAlign.Center,
                        maxLines = 2
                    )
                }

                WearSlotMode.PERIOD_1_3, WearSlotMode.PERIOD_4, WearSlotMode.PERIOD_5_7, WearSlotMode.PERIOD_8 -> {
                    Text("${slot.progressPercent}%", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                    Text("下課倒數 ${slot.minutesRemaining} 分", color = WearMuted, fontSize = 11.sp)
                    if (slot.mode == WearSlotMode.PERIOD_4) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = if (realLunchText == WearScheduleEngine.NO_LUNCH_TEXT) realLunchText else "午餐：$realLunchText",
                            color = if (realLunchText == WearScheduleEngine.NO_LUNCH_TEXT) WearMuted else WearGold,
                            fontSize = 10.sp,
                            maxLines = 2,
                            textAlign = TextAlign.Center
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(slot.encouragement, color = WearEmerald.copy(alpha = 0.9f), fontSize = 10.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(6.dp))
                    val currentSubj = synced?.optString("currentSubject", "").orEmpty()
                        .takeIf { it in WearScheduleEngine.QUICK_SUBJECTS } ?: "其他"
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        QuickPill("＋作業") {
                            draft = QuickEntryDraft("homework", currentSubj, slot.periodNumber)
                        }
                        QuickPill("＋考試") {
                            draft = QuickEntryDraft("exam", currentSubj, slot.periodNumber)
                        }
                    }
                }

                WearSlotMode.LUNCH -> {
                    Text("今日午餐", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    if (realLunchVendor.isNotBlank() && realLunchText != WearScheduleEngine.NO_LUNCH_TEXT) {
                        Text(realLunchVendor, color = WearMuted, fontSize = 9.sp, maxLines = 1, textAlign = TextAlign.Center)
                    }
                    Text(
                        text = realLunchText,
                        color = if (realLunchText == WearScheduleEngine.NO_LUNCH_TEXT) WearMuted else WearGold,
                        fontSize = 11.sp,
                        textAlign = TextAlign.Center,
                        maxLines = 2
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        (1..5).forEach { star ->
                            Text(
                                text = "★",
                                fontSize = 22.sp,
                                color = if (star <= selectedStars) WearGold else Color(0xFF39423D),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable {
                                        selectedStars = star
                                        onSendLunchRating(star) { ok ->
                                            feedback = if (ok) "已同步評分 $star 星" else "藍牙未連線，評分未送達"
                                            feedbackError = !ok
                                        }
                                    }
                                    .padding(2.dp)
                            )
                        }
                    }
                }

                WearSlotMode.NAP -> {
                    Text("靜音護眼模式", color = Color.White.copy(alpha = 0.75f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    val reminder = synced?.optString("officialLeaveReminder", "下午無公假抽離") ?: "下午無公假抽離"
                    Text(reminder, color = WearEmerald.copy(alpha = 0.85f), fontSize = 11.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(2.dp))
                    Text("（公假不計扣考）", color = WearMuted.copy(alpha = 0.7f), fontSize = 10.sp)
                }

                WearSlotMode.AFTER_SCHOOL -> {
                    Text(slot.encouragement, color = WearMuted, fontSize = 11.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = {
                            onSendCommuteHome { ok ->
                                feedback = if (ok) "已通知手機開啟回家路線" else "藍牙未連線，請先確認手機"
                                feedbackError = !ok
                            }
                        },
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = WearEmerald, contentColor = WearBlack),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)
                    ) {
                        Text("🚌 準備出發", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            if (pendingQueueCount > 0 && feedback.isEmpty()) {
                Spacer(Modifier.height(3.dp))
                Text("待同步佇列：$pendingQueueCount 筆", color = WearGold, fontSize = 9.sp)
            }
            if (feedback.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    feedback,
                    color = if (feedbackError) WearGold else WearEmerald,
                    fontSize = 10.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 2
                )
            }
        }
    }
}

/**
 * Silent round-screen Quick-Entry form for Xiaomi Watch 2 Pro (466×466 AMOLED).
 * Lets the user pick subject, pick template OR dictate via Wear OS voice input, then Cancel or Confirm.
 */
@Composable
private fun QuickEntryDialogScreen(
    draft: QuickEntryDraft,
    onCancel: () -> Unit,
    onConfirm: (subject: String, content: String) -> Unit
) {
    val templates = if (draft.type == "exam") WearScheduleEngine.EXAM_TEMPLATES else WearScheduleEngine.HOMEWORK_TEMPLATES
    var selectedSubject by remember { mutableStateOf(draft.defaultSubject) }
    var selectedContent by remember { mutableStateOf(templates.first()) }
    var voiceHint by remember { mutableStateOf("") }

    val voiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
        if (!spoken.isNullOrBlank()) {
            selectedContent = spoken
            voiceHint = ""
        } else {
            voiceHint = "未辨識到語音，請點選模板"
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WearBlack)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = if (draft.type == "exam") "🔇 登記考試" else "🔇 登記作業",
            color = WearEmerald,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold
        )

        // 1. Subject picker row (horizontal scroll)
        Text("選科目：$selectedSubject", color = Color.White, fontSize = 11.sp)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            WearScheduleEngine.QUICK_SUBJECTS.forEach { subj ->
                val active = subj == selectedSubject
                Surface(
                    onClick = { selectedSubject = subj },
                    shape = RoundedCornerShape(999.dp),
                    color = if (active) WearSurfaceSelected else WearSurface
                ) {
                    Text(
                        subj,
                        color = if (active) WearEmerald else Color.White,
                        fontSize = 11.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }

        // 2. Content templates + optional voice input
        Text("內容：$selectedContent", color = WearGold, fontSize = 11.sp, textAlign = TextAlign.Center, maxLines = 2)
        templates.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                pair.forEach { tpl ->
                    val active = tpl == selectedContent
                    Surface(
                        onClick = { selectedContent = tpl },
                        shape = RoundedCornerShape(999.dp),
                        color = if (active) WearSurfaceSelected else WearSurface
                    ) {
                        Text(
                            tpl,
                            color = if (active) WearEmerald else Color.White,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        }

        // Voice input (gracefully falls back to templates if unavailable)
        Surface(
            onClick = {
                runCatching {
                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-TW")
                        putExtra(RecognizerIntent.EXTRA_PROMPT, if (draft.type == "exam") "請說出考試內容" else "請說出作業內容")
                    }
                    voiceLauncher.launch(intent)
                }.onFailure {
                    voiceHint = "裝置不支援語音，請改點上方模板"
                }
            },
            shape = RoundedCornerShape(999.dp),
            color = WearSurface
        ) {
            Text("🎤 語音輸入", color = WearMuted, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp))
        }
        if (voiceHint.isNotEmpty()) {
            Text(voiceHint, color = WearWarn, fontSize = 9.sp, textAlign = TextAlign.Center)
        }

        Spacer(Modifier.height(2.dp))
        // 3. Explicit Cancel / Confirm buttons
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(
                onClick = onCancel,
                shape = RoundedCornerShape(999.dp),
                color = WearSurface
            ) {
                Text("取消", color = WearMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
            }
            Surface(
                onClick = { onConfirm(selectedSubject, selectedContent) },
                shape = RoundedCornerShape(999.dp),
                color = WearEmerald
            ) {
                Text("確認送出", color = WearBlack, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
            }
        }
    }
}

@Composable
private fun QuickPill(text: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = WearSurface
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
}
