package com.example.timetable.data

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.room.withTransaction
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * M3：本機自動備份（JSON，不需網路）。保留最近 7 個自動備份；
 * 學期快照（semester_ 開頭）不列入清理。
 */
object BackupManager {
    private const val MAX_AUTO = 7

    private fun backupDir(context: Context): File {
        return File(context.filesDir, "backups").apply { mkdirs() }
    }

    fun listBackups(context: Context): List<File> {
        val dir = backupDir(context)
        return (dir.listFiles { f -> f.name.endsWith(".json") }?.toList() ?: emptyList())
            .sortedByDescending { it.lastModified() }
    }

    /** 資料異動後呼叫：寫入自動備份＋清理＋記錄時間 */
    suspend fun backupNow(context: Context): File? = withContext(Dispatchers.IO) {
        try {
            val db = AppDatabase.getInstance(context)
            val prefs = PreferencesManager(context)
            val root = JSONObject()
            root.put("version", 8)
            root.put("backupSchemaVersion", 2)
            root.put("exportedAt", System.currentTimeMillis())
            db.withTransaction {
                // 作業＋子項目
                val hwArr = JSONArray()
                val allHw = db.homeworkDao().getAllWithDue()
                for (h in allHw) {
                    val withItems = db.homeworkDao().getWithItems(h.id)
                    val o = JSONObject()
                    o.put("subjectId", h.subjectId); o.put("title", h.title)
                    o.put("type", h.type.name); o.put("estimatedMinutes", h.estimatedMinutes ?: -1)
                    o.put("dueAt", h.dueAt); o.put("isDone", h.isDone)
                    o.put("remindTwoDaysBefore", h.remindTwoDaysBefore)
                    o.put("remindDayBefore", h.remindDayBefore); o.put("remindOnDay", h.remindOnDay)
                    o.put("classDay", h.classDay ?: -1); o.put("classPeriod", h.classPeriod ?: -1)
                    o.put("classDate", h.classDate ?: -1); o.put("createdAt", h.createdAt)
                    val items = JSONArray()
                    withItems?.items?.forEach { items.put(JSONObject().put("content", it.content).put("isDone", it.isDone)) }
                    o.put("items", items)
                    hwArr.put(o)
                }
                root.put("homeworks", hwArr)
                // 考試
                val exArr = JSONArray()
                for (e in db.examDao().getAll()) {
                    val grade = db.gradeDao().getByExam(e.id)
                    val gradeJson = grade?.let { g -> JSONObject()
                        .put("score", g.score).put("fullScore", g.fullScore)
                        .put("rank", g.rank ?: JSONObject.NULL).put("classAvg", g.classAvg ?: JSONObject.NULL)
                        .put("note", g.note ?: JSONObject.NULL).put("createdAt", g.createdAt)
                    } ?: JSONObject.NULL
                    exArr.put(JSONObject()
                        .put("id", e.id).put("remindDaysBefore", e.remindDaysBefore).put("grade", gradeJson)
                        .put("subjectId", e.subjectId).put("title", e.title).put("type", e.type.name)
                        .put("scope", e.scope ?: "").put("examAt", e.examAt)
                        .put("score", e.score ?: -1).put("fullScore", e.fullScore ?: -1)
                        .put("isDone", e.isDone)
                        .put("classDay", e.classDay ?: -1).put("classPeriod", e.classPeriod ?: -1)
                        .put("classDate", e.classDate ?: -1).put("createdAt", e.createdAt))
                }
                root.put("exams", exArr)
                // 節次時間
                val ptArr = JSONArray()
                for (p in db.periodTimeDao().getAll()) {
                    ptArr.put(JSONObject().put("period", p.period).put("startTime", p.startTime).put("endTime", p.endTime))
                }
                root.put("periodTimes", ptArr)
    
                // M5：自主學習週記
                val ssArr = JSONArray()
                for (l in db.selfStudyLogDao().getAll()) {
                    ssArr.put(JSONObject()
                        .put("date", l.date).put("period", l.period)
                        .put("content", l.content).put("reflection", l.reflection ?: "")
                        .put("createdAt", l.createdAt))
                }
                root.put("selfStudyLogs", ssArr)
                LearningBackup.export(db.learningDao(), root)
                com.example.timetable.data.chronos.ChronosBackup.export(db, root)
            }

            val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
            val file = File(backupDir(context), "auto_${ts}_${java.util.UUID.randomUUID()}.json")
            val pending = File(file.path + ".tmp")
            try {
                java.io.FileOutputStream(pending).use { out ->
                    out.write(root.toString().toByteArray(Charsets.UTF_8))
                    out.fd.sync()
                }
                check(pending.renameTo(file)) { "Cannot publish backup" }
            } finally { pending.delete() }
            // 清理：只保留最近 7 個 auto_
            val autos = listBackups(context).filter { it.name.startsWith("auto_") }
            autos.drop(MAX_AUTO).forEach { try { it.delete() } catch (_: Exception) {} }
            prefs.setLastBackupAt(System.currentTimeMillis())
            file
        } catch (t: Throwable) {
            ErrorLog.log(context, "Backup", "自動備份失敗，再試一次？", t)
            null
        }
    }

    /** 學期封存：具名快照，不會被自動清理 */
    suspend fun snapshotSemester(context: Context, name: String): File? = withContext(Dispatchers.IO) {
        val f = backupNow(context) ?: return@withContext null
        val safe = name.replace(Regex("[^0-9A-Za-z\\u4e00-\\u9fa5_-]"), "")
        val dest = File(backupDir(context), "semester_${safe}_${f.name.removePrefix("auto_")}")
        return@withContext try { f.copyTo(dest, overwrite = true); dest } catch (t: Throwable) {
            ErrorLog.log(context, "Backup", "學期封存失敗，再試一次？", t); null
        }
    }

    /** 作業與週記取代；考試合併，保留備份未包含的考試、成績及提醒。 */
    suspend fun restoreFromFile(context: Context, file: File): Boolean = withContext(Dispatchers.IO) {
        try {
            val root = JSONObject(file.readText())
            BackupRestorePolicy.validate(root)
            // 必須先保存快照；失敗時不進行任何還原。
            checkNotNull(snapshotSemester(context, "before_restore")) { "Cannot save recovery backup" }
            val db = AppDatabase.getInstance(context)
            val oldHomeworkIds = db.homeworkDao().getAllWithDue().map { it.id }
            val oldExamIds = db.examDao().getAll().map { it.id }
            db.withTransaction {
                LearningBackup.restore(db.learningDao(), root)
                if (!BackupRestorePolicy.isLegacyBackup(root)) {
                    com.example.timetable.data.chronos.ChronosBackup.restoreIfPresent(db, root)
                }
                // 舊備份缺少區段時，不清除該區段。
                if (root.has("homeworks")) db.homeworkDao().getAllWithDue().forEach { db.homeworkDao().deleteById(it.id) }
                val existingExams = db.examDao().getAll()
                // 舊版備份不含 selfStudyLogs，避免誤刪既有紀錄
                if (root.has("selfStudyLogs")) db.selfStudyLogDao().clearAll()
                // 作業
                val hwArr = root.optJSONArray("homeworks") ?: JSONArray()
                for (i in 0 until hwArr.length()) {
                    val o = hwArr.getJSONObject(i)
                    val id = db.homeworkDao().insert(Homework(
                        subjectId = o.getLong("subjectId"), title = o.getString("title"),
                        type = HomeworkType.valueOf(o.getString("type")),
                        estimatedMinutes = o.optInt("estimatedMinutes", -1).takeIf { it >= 0 },
                        dueAt = o.getLong("dueAt"), isDone = o.getBoolean("isDone"),
                        remindTwoDaysBefore = o.optBoolean("remindTwoDaysBefore", false),
                        remindDayBefore = o.optBoolean("remindDayBefore", true),
                        remindOnDay = o.optBoolean("remindOnDay", true),
                        classDay = o.optInt("classDay", -1).takeIf { it > 0 },
                        classPeriod = o.optInt("classPeriod", -1).takeIf { it > 0 },
                        classDate = o.optLong("classDate", -1).takeIf { it > 0 },
                        createdAt = o.optLong("createdAt", System.currentTimeMillis())
                    ))
                    val items = o.optJSONArray("items") ?: JSONArray()
                    for (j in 0 until items.length()) {
                        val it = items.getJSONObject(j)
                        db.homeworkItemDao().insert(HomeworkItem(homeworkId = id, content = it.getString("content"), isDone = it.getBoolean("isDone")))
                    }
                }
                // 考試
                val exArr = root.optJSONArray("exams") ?: JSONArray()
                for (i in 0 until exArr.length()) {
                    val o = exArr.getJSONObject(i)
                    val incoming = Exam(
                        subjectId = o.getLong("subjectId"), title = o.getString("title"),
                        type = ExamType.valueOf(o.getString("type")),
                        scope = o.optString("scope", "").ifBlank { null },
                        examAt = o.getLong("examAt"),
                        score = o.optInt("score", -1).takeIf { it >= 0 },
                        fullScore = o.optInt("fullScore", -1).takeIf { it >= 0 },
                        isDone = o.getBoolean("isDone"),
                        classDay = o.optInt("classDay", -1).takeIf { it > 0 },
                        classPeriod = o.optInt("classPeriod", -1).takeIf { it > 0 },
                        classDate = o.optLong("classDate", -1).takeIf { it > 0 },
                        remindDaysBefore = o.optInt("remindDaysBefore", 3),
                        createdAt = o.optLong("createdAt", System.currentTimeMillis())
                    )
                    val match = BackupRestorePolicy.matchExam(incoming, existingExams)
                    val examId = if (match != null) {
                        db.examDao().update(incoming.copy(id = match.id,
                            remindDaysBefore = if (o.has("remindDaysBefore")) incoming.remindDaysBefore else match.remindDaysBefore))
                        match.id
                    } else {
                        db.examDao().insert(incoming)
                    }
                    // 舊備份沒有 grade：保留現存明細，絕不以 DELETE/REPLACE 刪除父考試。
                    if (o.has("grade")) {
                        if (o.isNull("grade")) db.gradeDao().deleteByExam(examId)
                        else {
                            val g = o.getJSONObject("grade")
                            val current = db.gradeDao().getByExam(examId)
                            db.gradeDao().insert(Grade(id = current?.id ?: 0, examId = examId,
                                score = g.getDouble("score"), fullScore = g.getDouble("fullScore"),
                                rank = if (g.isNull("rank")) null else g.getInt("rank"),
                                classAvg = if (g.isNull("classAvg")) null else g.getDouble("classAvg"),
                                note = if (g.isNull("note")) null else g.getString("note"),
                                createdAt = g.getLong("createdAt")))
                        }
                    }
                }
                // 節次時間
                val ptArr = root.optJSONArray("periodTimes") ?: JSONArray()
                if (ptArr.length() > 0) {
                    val list = (0 until ptArr.length()).map {
                        val p = ptArr.getJSONObject(it)
                        PeriodTime(p.getInt("period"), p.getString("startTime"), p.getString("endTime"))
                    }
                    db.periodTimeDao().insertAll(list)
                }
                // 自主學習週記
                val ssArr = root.optJSONArray("selfStudyLogs") ?: JSONArray()
                for (i in 0 until ssArr.length()) {
                    val o = ssArr.getJSONObject(i)
                    db.selfStudyLogDao().insert(SelfStudyLog(
                        date = o.getString("date"),
                        period = o.getInt("period"),
                        content = o.getString("content"),
                        reflection = o.optString("reflection", "").ifBlank { null },
                        createdAt = o.optLong("createdAt", System.currentTimeMillis())
                    ))
                }
            }
            // 資料已提交；排程或小工具失敗不能誤報成資料還原失敗。
            try {
                oldHomeworkIds.forEach { com.example.timetable.notification.AlarmScheduler.cancelForHomework(context, it) }
                oldExamIds.forEach { com.example.timetable.notification.AlarmScheduler.cancelForExam(context, it) }
                com.example.timetable.notification.AlarmScheduler.rescheduleAll(context)
                AndroidTodayWidgetRefresher.refresh(context)
            } catch (t: Exception) {
                ErrorLog.log(context, "Backup", "資料已還原，提醒或小工具更新失敗，請重新開啟 App", t)
            }
            true
        } catch (t: Throwable) {
            ErrorLog.log(context, "Backup", "還原失敗，備份檔格式怪怪的？", t)
            false
        }
    }

    suspend fun restoreFromStream(context: Context, stream: java.io.InputStream): Boolean = withContext(Dispatchers.IO) {
        try {
            val tmp = File.createTempFile("restore", ".json", context.cacheDir)
            try {
                tmp.outputStream().use { stream.copyTo(it) }
                restoreFromFile(context, tmp)
            } finally { tmp.delete() }
        } catch (t: Throwable) {
            ErrorLog.log(context, "Backup", "讀取備份檔失敗，再試一次？", t)
            false
        }
    }

    /** 匯出到下載資料夾（回傳顯示名稱，失敗回傳 null） */
    suspend fun exportLatestToDownloads(context: Context): String? = withContext(Dispatchers.IO) {
        try {
            val src = backupNow(context) ?: return@withContext null
            val name = "timetable_backup_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())}.json"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    put(MediaStore.Downloads.MIME_TYPE, "application/json")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return@withContext null
                try {
                    checkNotNull(context.contentResolver.openOutputStream(uri)).use { out ->
                        src.inputStream().use { it.copyTo(out) }
                    }
                    check(context.contentResolver.update(uri, ContentValues().apply {
                        put(MediaStore.Downloads.IS_PENDING, 0)
                    }, null, null) == 1)
                    name
                } catch (t: Exception) {
                    context.contentResolver.delete(uri, null, null)
                    throw t
                }
            } else {
                val dest = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), name)
                src.copyTo(dest, overwrite = true)
                name
            }
        } catch (t: Throwable) {
            ErrorLog.log(context, "Backup", "匯出失敗，再試一次？", t)
            null
        }
    }
}
