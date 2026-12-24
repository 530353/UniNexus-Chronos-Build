package com.example.timetable.data

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 匯出給學分預警網頁使用的輕量交換檔，不會取代 App 自己的完整備份。
 * 格式直接使用網頁端的 courses 陣列，避免兩邊再做一次資料轉換。
 */
object CreditExchangeExporter {
    suspend fun exportToDownloads(context: Context, settings: AppSettings): String? = withContext(Dispatchers.IO) {
        try {
            val db = AppDatabase.getInstance(context)
            val subjects = db.subjectDao().getAll()
                .filter { it.category != SubjectCategory.FIXED }
            val exams = db.examDao().getAll()
            val grades = db.gradeDao().getAll().associateBy { it.examId }
            val courses = JSONArray()

            subjects.forEach { subject ->
                val percentages = exams
                    .filter { it.subjectId == subject.id }
                    .mapNotNull { exam ->
                        grades[exam.id]?.let { grade ->
                            if (grade.fullScore > 0) grade.score / grade.fullScore * 100.0 else null
                        }
                    }
                val course = JSONObject()
                    .put("id", subject.id)
                    .put("semester", settings.semesterName)
                    .put("name", subject.name)
                    .put("category", subject.category.name)
                    .put("type", if (subject.category == SubjectCategory.REQUIRED) "必修" else "選修")
                    .put("credits", subject.credits ?: 0)
                if (percentages.isNotEmpty()) {
                    course.put("score", (percentages.average() * 100.0).toInt() / 100.0)
                } else {
                    course.put("score", JSONObject.NULL)
                }
                courses.put(course)
            }

            val root = JSONObject()
                .put("format", "credit-exchange-v1")
                .put("exportedAt", System.currentTimeMillis())
                .put("settings", JSONObject()
                    .put("studentName", settings.studentName)
                    .put("studentClass", settings.studentClass)
                    .put("currentTerm", settings.semesterName)
                    .put("schoolName", settings.schoolName))
                .put("courses", courses)

            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
            val name = "credit_exchange_$stamp.json"
            val bytes = root.toString(2).toByteArray(Charsets.UTF_8)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    put(MediaStore.Downloads.MIME_TYPE, "application/json")
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return@withContext null
                context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                name
            } else {
                val dest = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), name)
                dest.writeBytes(bytes)
                name
            }
        } catch (t: Throwable) {
            ErrorLog.log(context, "CreditExchange", "匯出學分交換檔失敗，再試一次？", t)
            null
        }
    }
}
