package com.example.timetable

import android.app.Instrumentation
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import androidx.room.withTransaction
import com.example.timetable.data.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

/** 僅供隔離模擬器使用；不打包進使用者 APK。 */
class NativeSafetyRunner : Instrumentation() {
    private val results = mutableListOf<String>()
    private var uiOnly = false
    private var checks = "all"
    override fun onCreate(arguments: Bundle?) { super.onCreate(arguments); uiOnly = arguments?.getString("uiOnly") == "true"; checks = arguments?.getString("checks") ?: "all"; start() }
    override fun onStart() {
        try {
            if (!uiOnly) runBlocking { dataChecks() }
            if (checks != "data") uiChecks()
            finish(Activity.RESULT_OK, Bundle().apply { putString("results", results.joinToString("\n")) })
        } catch (t: Throwable) {
            runCatching { screenshot("failure") }
            finish(Activity.RESULT_CANCELED, Bundle().apply {
                putString("results", results.joinToString("\n")); putString("failure", t.stackTraceToString())
            })
        }
    }

    private suspend fun dataChecks() {
        val context = targetContext
        val db = AppDatabase.getInstance(context)
        check(db.openHelper.writableDatabase.version == 7)
        check(PreferencesManager(context).isSeeded.first())
        val existingGrade = db.gradeDao().getAll().single { it.note == "upgrade-preserve" }
        val exam = checkNotNull(db.examDao().getById(existingGrade.examId))
        check(existingGrade.score == 85.5 && existingGrade.rank == 5 && existingGrade.classAvg == 78.25)
        results += "PASS actual Room 5/6 -> 7 migration and decimal grade preservation"
        val dao = db.learningDao()
        // 測試前已驗證特有合成成績標記；重建本測試的新功能 fixture。
        db.withTransaction {
            db.openHelper.writableDatabase.execSQL("DELETE FROM learning_items")
            db.openHelper.writableDatabase.execSQL("DELETE FROM focus_sessions")
        }
        val photoBitmap = android.graphics.Bitmap.createBitmap(640, 320, android.graphics.Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(photoBitmap).apply {
            drawColor(android.graphics.Color.WHITE)
            val paint = android.graphics.Paint().apply { color = android.graphics.Color.DKGRAY; textSize = 42f; isAntiAlias = true }
            drawText("QA example: 2x + 3 = 7", 28f, 100f, paint)
            paint.color = android.graphics.Color.RED
            drawText("Check: x = 2", 28f, 200f, paint)
        }
        val photo = java.io.ByteArrayOutputStream().use { bytes ->
            photoBitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, bytes)
            java.util.Base64.getEncoder().encodeToString(bytes.toByteArray())
        }
        photoBitmap.recycle()
        val photoFile = File(context.cacheDir, "qa-photo.jpg").apply { writeBytes(java.util.Base64.getDecoder().decode(photo)) }
        val importedPhoto = com.example.timetable.ui.features.LearningPhoto.read(context, android.net.Uri.fromFile(photoFile))
        check(importedPhoto.isNotBlank() && importedPhoto.length <= 350000)
        checkNotNull(android.graphics.BitmapFactory.decodeByteArray(java.util.Base64.getDecoder().decode(importedPhoto), 0,
            java.util.Base64.getDecoder().decode(importedPhoto).size)).recycle()
        results += "PASS photo import/resize/JPEG decode with portable backup data"
        val records = LearningKind.entries.map { kind ->
            LearningItem(kind = kind.name, title = "測試：${kind.label}", detail = "題目／答案／學習筆記\n第二行保留",
                subject = if (kind == LearningKind.RESOURCE) "https://example.com/material" else "數學",
                targetDate = "2026-10-25", total = 30, progress = 2,
                tasks = if (kind == LearningKind.PLAN) PlanChecklist.encode(listOf(PlanTask(text = "讀講義", done = true), PlanTask(text = "做習題"))) else "[]",
                photoBase64 = if (kind == LearningKind.MISTAKE) photo else "")
        }
        records.forEach { LearningProgress.validate(it); dao.save(it) }
        check(dao.getItems().size == 10)
        val plan = records.first { it.kind == "PLAN" }
        dao.save(plan.copy(done = true, title = "已修改計畫", tasks = PlanChecklist.encode(PlanChecklist.decode(plan.tasks).map { it.copy(done = true) })))
        check(dao.getItems().first { it.id == plan.id }.done)
        val habit = records.first { it.kind == "HABIT" }
        dao.save(LearningProgress.toggleToday(habit, LocalDate.of(2026, 10, 18)))
        check(LearningProgress.dates(dao.getItems().first { it.id == habit.id }).size == 1)
        results += "PASS ten learning modules create/edit/check-in persistence"
        val now = System.currentTimeMillis()
        dao.start("暫停續計測試", 1, now, planId = plan.id)
        val timer = dao.getSessions().first()
        dao.control(timer.id, "PAUSE", now + 10000)
        check(dao.getSessions().first().remainingMs == 50000L)
        dao.control(timer.id, "RESUME", now + 20000)
        check(!dao.settle(now + 69999))
        check(dao.settle(now + 70000))
        check(!dao.settle(now + 80000))
        check(dao.getSessions().count { it.state == "COMPLETED" } == 1)
        check(dao.getSessions().first().planId == plan.id)
        results += "PASS focus pause/resume/deadline/exactly-once completion"
        val backup = checkNotNull(BackupManager.backupNow(context))
        val savedItems = dao.getItems().sortedBy { it.id }
        val savedSessions = dao.getSessions()
        savedItems.forEach { dao.delete(it.id) }
        check(BackupManager.restoreFromFile(context, backup))
        check(dao.getItems().sortedBy { it.id } == savedItems)
        check(dao.getSessions() == savedSessions)
        check(db.gradeDao().getByExam(exam.id) == existingGrade)
        check(db.examDao().getById(exam.id)?.remindDaysBefore == exam.remindDaysBefore)
        results += "PASS version 7 JSON roundtrip checklist/photo/linked focus and complete grade"
        val version6 = JSONObject(backup.readText()).apply {
            put("version", 6)
            val items = getJSONArray("learningItems")
            for (i in 0 until items.length()) {
                val item = items.getJSONObject(i)
                item.remove("tasks"); item.remove("photoBase64")
                if (item.getString("kind") == "PLAN") item.put("done", false)
            }
            val focus = getJSONArray("focusSessions")
            for (i in 0 until focus.length()) focus.getJSONObject(i).remove("planId")
        }
        val old6File = File(context.cacheDir, "version6-test.json").apply { writeText(version6.toString()) }
        check(BackupManager.restoreFromFile(context, old6File))
        check(dao.getItems().sortedBy { it.id } == savedItems)
        check(dao.getSessions() == savedSessions)
        results += "PASS version 6 restore preserves existing checklist/photo/plan links"
        val legacy = JSONObject(backup.readText()).apply {
            put("version", 4); remove("learningItems"); remove("focusSessions")
            val exams = getJSONArray("exams")
            for (i in 0 until exams.length()) { exams.getJSONObject(i).remove("grade"); exams.getJSONObject(i).remove("remindDaysBefore") }
        }
        val legacyFile = File(context.cacheDir, "legacy-test.json").apply { writeText(legacy.toString()) }
        check(BackupManager.restoreFromFile(context, legacyFile))
        check(dao.getItems().sortedBy { it.id } == savedItems)
        check(dao.getSessions() == savedSessions)
        check(db.gradeDao().getByExam(exam.id) == existingGrade)
        check(db.examDao().getById(exam.id)?.remindDaysBefore == exam.remindDaysBefore)
        results += "PASS legacy backup preserves all new modules, grades and reminder days"
        val corrupt = JSONObject(backup.readText()).apply {
            getJSONArray("learningItems").getJSONObject(0).put("title", "MUST ROLL BACK")
            getJSONArray("exams").getJSONObject(0).put("subjectId", -99999)
        }
        val badFile = File(context.cacheDir, "corrupt-test.json").apply { writeText(corrupt.toString()) }
        check(!BackupManager.restoreFromFile(context, badFile))
        check(dao.getItems().sortedBy { it.id } == savedItems)
        check(db.gradeDao().getByExam(exam.id) == existingGrade)
        badFile.writeText("{}")
        check(!BackupManager.restoreFromFile(context, badFile))
        check(dao.getItems().sortedBy { it.id } == savedItems)
        results += "PASS invalid backup rejected and foreign-key failure rolls back entire transaction"
        val disposable = LearningItem(kind = "NOTE", title = "delete-test")
        dao.save(disposable); dao.delete(disposable.id)
        check(dao.getItems().none { it.id == disposable.id })
        results += "PASS new record deletion"
    }

    private fun find(node: AccessibilityNodeInfo?, text: String): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.text?.toString() == text || node.contentDescription?.toString() == text) return node
        for (i in 0 until node.childCount) find(node.getChild(i), text)?.let { return it }
        return null
    }
    private fun scroll(node: AccessibilityNodeInfo?): Boolean {
        if (node == null) return false
        if (node.isScrollable && node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) return true
        for (i in 0 until node.childCount) if (scroll(node.getChild(i))) return true
        return false
    }
    private fun click(text: String) {
        repeat(8) {
            uiAutomation.clearCache()
            var node = find(uiAutomation.rootInActiveWindow, text)
            if (node != null) {
                val bounds = android.graphics.Rect()
                node.getBoundsInScreen(bounds)
                while (node != null) {
                    if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) { Thread.sleep(1500); return }
                    node = node.parent
                }
                if (!bounds.isEmpty) {
                    val t = android.os.SystemClock.uptimeMillis()
                    uiAutomation.injectInputEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, bounds.exactCenterX(), bounds.exactCenterY(), 0), true)
                    uiAutomation.injectInputEvent(android.view.MotionEvent.obtain(t, t + 50, android.view.MotionEvent.ACTION_UP, bounds.exactCenterX(), bounds.exactCenterY(), 0), true)
                    Thread.sleep(1500)
                    return
                }
            }
            scroll(uiAutomation.rootInActiveWindow); Thread.sleep(300)
        }
        fun labels(node: AccessibilityNodeInfo?): String {
            if (node == null) return ""
            return "[${node.text}|${node.contentDescription}]" + (0 until node.childCount).joinToString { labels(node.getChild(it)) }
        }
        error("UI control not found: $text; ${labels(uiAutomation.rootInActiveWindow)}")
    }
    private fun screenshot(name: String) {
        val dir = File(targetContext.filesDir, "qa").apply { mkdirs() }
        val bitmap = checkNotNull(uiAutomation.takeScreenshot())
        File(dir, "$name.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
    private fun uiChecks() {
        if (find(uiAutomation.rootInActiveWindow, "Wait") != null) click("Wait")
        startActivitySync(Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Thread.sleep(1500)
        if (find(uiAutomation.rootInActiveWindow, "Wait") != null) click("Wait")
        if (find(uiAutomation.rootInActiveWindow, "稍後") != null) click("稍後")
        click("功能")
        screenshot("features")
        (if (checks == "focus") emptyList() else LearningKind.entries).forEach { kind ->
            click(kind.label)
            screenshot(kind.name.lowercase())
            click("＋ 新增")
            check(find(uiAutomation.rootInActiveWindow, "新增${kind.label}") != null)
            screenshot(kind.name.lowercase() + "-editor")
            click("取消")
            click("返回")
            // 返回功能首頁，讓每次搜尋從清單頂端開始。
            click("課表"); click("功能")
            results += "PASS native screen and editor ${kind.name}"
        }
        click("專注計時")
        screenshot("focus")
        uiAutomation.clearCache()
        click("開始專注")
        click("暫停")
        screenshot("focus-paused")
        click("返回")
        click("專注計時")
        click("繼續")
        click("結束本次")
        results += "PASS native focus screen"
    }
}
