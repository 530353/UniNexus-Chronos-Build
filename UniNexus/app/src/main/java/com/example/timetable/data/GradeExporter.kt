package com.example.timetable.data

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * M4：成績匯出 CSV（UTF-8 BOM，Excel 開中文不亂碼），存到 Download，不需網路。
 */
object GradeExporter {
    private fun esc(s: String): String {
        return if (s.contains(",") || s.contains("\"") || s.contains("\n")) {
            "\"" + s.replace("\"", "\"\"") + "\""
        } else s
    }

    suspend fun exportToDownloads(context: Context): String? = withContext(Dispatchers.IO) {
        try {
            val db = AppDatabase.getInstance(context)
            val exams = db.examDao().getAll()
            if (exams.isEmpty()) return@withContext null
            val subjects = db.subjectDao().getAll().associateBy { it.id }
            val grades = db.gradeDao().getAll().associateBy { it.examId }
            val sdf = SimpleDateFormat("yyyy/MM/dd", Locale.getDefault())
            val sb = StringBuilder()
            sb.append("科目,考試名稱,日期,分數,滿分,班排,班平均,備註\n")
            for (e in exams.sortedBy { it.examAt }) {
                val g = grades[e.id]
                val score = g?.score?.toString() ?: e.score?.toString() ?: ""
                val full = g?.fullScore?.toString() ?: e.fullScore?.toString() ?: ""
                val rank = g?.rank?.toString() ?: ""
                val avg = g?.classAvg?.toString() ?: ""
                val note = g?.note ?: ""
                sb.append(
                    listOf(
                        esc(subjects[e.subjectId]?.name ?: ""),
                        esc(e.title),
                        sdf.format(Date(e.examAt)),
                        score, full, rank, avg, esc(note)
                    ).joinToString(",")
                ).append("\n")
            }
            val stamp = SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(Date())
            val name = "成績_${stamp}.csv"
            val bytes = ("\uFEFF" + sb.toString()).toByteArray(Charsets.UTF_8)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    put(MediaStore.Downloads.MIME_TYPE, "text/csv")
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return@withContext null
                context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                name
            } else {
                val dest = java.io.File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), name)
                dest.writeBytes(bytes)
                name
            }
        } catch (t: Throwable) {
            ErrorLog.log(context, "Export", "匯出成績失敗，再試一次？", t)
            null
        }
    }
}
