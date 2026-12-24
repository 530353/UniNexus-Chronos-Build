package com.example.timetable.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 單科數位成績證明單：使用 Android 原生 PdfDocument，不增加網路或 PDF 外部依賴。 */
object CertificatePdfExporter {
    /** 產生完整正式成績單：所有科目、學分、考試紀錄、科目平均、學分加權平均。 */
    suspend fun exportTranscript(context: Context, settings: AppSettings): String? = withContext(Dispatchers.IO) {
        try {
            val db = AppDatabase.getInstance(context)
            val subjects = db.subjectDao().getAll().filter { it.category != SubjectCategory.FIXED }
            val exams = db.examDao().getAll().sortedBy { it.examAt }
            val grades = db.gradeDao().getAll().associateBy { it.examId }
            val bySubject = exams.groupBy { it.subjectId }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
            val fileName = "${settings.semesterName.ifBlank { "學期" }}_正式成績單_${stamp}.pdf"
            val code = "TRANSCRIPT-${SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(Date())}"
            val doc = PdfDocument()
            val title = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD; textSize = 24f; color = 0xFF1F6FEB.toInt() }
            val heading = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD; textSize = 16f; color = 0xFF222222.toInt() }
            val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f; color = 0xFF333333.toInt() }
            val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9f; color = 0xFF555555.toInt() }
            val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFD9E2EC.toInt(); strokeWidth = 1f }
            val dateFormat = SimpleDateFormat("yyyy/MM/dd", Locale.getDefault())
            var pageNo = 1
            var page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNo).create())
            var canvas = page.canvas
            var y = 55f

            fun header() {
                canvas.drawText(settings.schoolName.ifBlank { "學校正式名稱" }, 42f, 48f, title)
                canvas.drawText("正式數位成績單", 42f, 78f, heading)
                canvas.drawLine(42f, 92f, 553f, 92f, line)
                canvas.drawText("學生：${settings.studentName.ifBlank { "未填寫" }}", 42f, 120f, body)
                canvas.drawText("班級：${settings.studentClass.ifBlank { "未填寫" }}", 250f, 120f, body)
                canvas.drawText("學號：${settings.studentNumber.ifBlank { "未填寫" }}", 410f, 120f, body)
                canvas.drawText("學期：${settings.semesterName.ifBlank { "未填寫" }}", 42f, 144f, body)
                y = 180f
            }

            fun newPage() {
                doc.finishPage(page)
                pageNo++
                page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNo).create())
                canvas = page.canvas
                header()
            }

            header()
            canvas.drawText("科目成績明細", 42f, y, heading); y += 24f
            canvas.drawText("科目", 42f, y, body)
            canvas.drawText("學分", 178f, y, body)
            canvas.drawText("考試紀錄（日期／名稱／分數）", 235f, y, body)
            canvas.drawText("科目平均", 500f, y, body)
            y += 8f; canvas.drawLine(42f, y, 553f, y, line); y += 22f

            var weightedNumerator = 0.0
            var weightedCredits = 0.0
            for (subject in subjects) {
                val rows = bySubject[subject.id].orEmpty().mapNotNull { exam -> grades[exam.id]?.let { exam to it } }
                val average = rows.takeIf { it.isNotEmpty() }?.map { it.second.score / it.second.fullScore * 100.0 }?.average()
                val credits = (subject.credits ?: 0).toDouble()
                if (average != null && credits > 0) { weightedNumerator += average * credits; weightedCredits += credits }
                if (y > 770f) newPage()
                canvas.drawText(subject.name.take(14), 42f, y, body)
                canvas.drawText(subject.credits?.toString() ?: "—", 185f, y, body)
                canvas.drawText(average?.let { String.format("%.1f", it) } ?: "—", 505f, y, body)
                y += 18f
                if (rows.isEmpty()) {
                    canvas.drawText("尚無成績", 235f, y, small)
                    y += 18f
                } else {
                    rows.forEach { (exam, grade) ->
                        if (y > 770f) newPage()
                        var detail = "${dateFormat.format(Date(exam.examAt))} ${exam.title.take(18)}  ${grade.score}/${grade.fullScore}"
                        grade.rank?.let { detail += "  班排 $it" }
                        grade.classAvg?.let { detail += "  班平均 ${String.format("%.1f", it)}" }
                        canvas.drawText(detail, 235f, y, small)
                        y += 16f
                        grade.note?.takeIf { it.isNotBlank() }?.let { note ->
                            if (y > 770f) newPage()
                            canvas.drawText("備註：${note.take(40)}", 235f, y, small)
                            y += 16f
                        }
                    }
                }
                canvas.drawLine(42f, y, 553f, y, line); y += 10f
            }

            if (y > 745f) newPage()
            y += 12f
            canvas.drawText("學期統計", 42f, y, heading); y += 25f
            val weighted = if (weightedCredits > 0) weightedNumerator / weightedCredits else null
            canvas.drawText("總修習學分：${subjects.mapNotNull { it.credits }.sum()}", 42f, y, body)
            canvas.drawText("學分加權平均：${weighted?.let { String.format("%.1f", it) } ?: "—"}", 280f, y, body)
            y += 32f
            canvas.drawText("產生日期：${dateFormat.format(Date())}", 42f, y, body)
            if (settings.certificateCodeEnabled) {
                y += 20f
                canvas.drawText("證明編號：$code", 42f, y, body)
            }
            canvas.drawText("本成績單由UniNexus · Smart Campus 產生", 42f, 805f, small)
            doc.finishPage(page)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return@withContext null
                context.contentResolver.openOutputStream(uri)?.use { doc.writeTo(it) }
            } else {
                val target = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), fileName)
                target.outputStream().use { doc.writeTo(it) }
            }
            doc.close()
            fileName
        } catch (t: Throwable) {
            ErrorLog.log(context, "Transcript", "正式成績單匯出失敗，再試一次？", t)
            null
        }
    }

    suspend fun exportSubject(context: Context, subject: Subject, settings: AppSettings): String? = withContext(Dispatchers.IO) {
        try {
            val db = AppDatabase.getInstance(context)
            val exams = db.examDao().getAll().filter { it.subjectId == subject.id }.sortedBy { it.examAt }
            val grades = db.gradeDao().getAll().associateBy { it.examId }
            val rows = exams.mapNotNull { exam -> grades[exam.id]?.let { exam to it } }
            if (rows.isEmpty()) return@withContext null

            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
            val fileName = "${subject.name}_成績證明_${stamp}.pdf"
            val code = "CERT-${SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(Date())}-${subject.id}"
            val doc = PdfDocument()
            val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
            val canvas = page.canvas
            val title = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD; textSize = 25f; color = 0xFF1F6FEB.toInt() }
            val heading = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD; textSize = 17f; color = 0xFF222222.toInt() }
            val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 13f; color = 0xFF333333.toInt() }
            val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFD9E2EC.toInt(); strokeWidth = 1f }
            val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f; color = 0xFF555555.toInt() }
            var y = 55f
            canvas.drawText(settings.schoolName.ifBlank { "數位校園成績證明" }, 48f, y, title)
            y += 35f
            canvas.drawText("單科數位成績證明單", 48f, y, heading)
            y += 32f
            canvas.drawLine(48f, y, 547f, y, line)
            y += 28f
            canvas.drawText("學生姓名：${settings.studentName.ifBlank { "未填寫" }}", 48f, y, body)
            canvas.drawText("班級：${settings.studentClass.ifBlank { "未填寫" }}", 300f, y, body)
            y += 23f
            canvas.drawText("學號：${settings.studentNumber.ifBlank { "未填寫" }}", 48f, y, body)
            canvas.drawText("學期：${settings.semesterName.ifBlank { "未填寫" }}", 300f, y, body)
            y += 35f
            canvas.drawText("科目：${subject.name}", 48f, y, heading)
            y += 24f
            canvas.drawText("老師：${subject.teacher ?: "未填寫"}    學分：${subject.credits ?: "—"}", 48f, y, body)
            y += 32f
            canvas.drawLine(48f, y, 547f, y, line)
            y += 25f
            canvas.drawText("考試紀錄", 48f, y, heading)
            y += 25f
            canvas.drawText("日期", 48f, y, body)
            canvas.drawText("考試名稱", 145f, y, body)
            canvas.drawText("分數 / 滿分", 380f, y, body)
            canvas.drawText("班排", 500f, y, body)
            y += 8f
            canvas.drawLine(48f, y, 547f, y, line)
            y += 23f
            rows.forEach { (exam, grade) ->
                if (y > 745f) return@forEach
                canvas.drawText(SimpleDateFormat("yyyy/MM/dd", Locale.getDefault()).format(Date(exam.examAt)), 48f, y, body)
                canvas.drawText(exam.title.take(28), 145f, y, body)
                canvas.drawText("${grade.score} / ${grade.fullScore}", 380f, y, body)
                canvas.drawText(grade.rank?.toString() ?: "—", 500f, y, body)
                y += 23f
                grade.note?.takeIf { it.isNotBlank() }?.let { note ->
                    if (y <= 745f) {
                        canvas.drawText("　　備註：${note.take(50)}", 48f, y, small)
                        y += 20f
                    }
                }
            }
            val avg = rows.map { it.second.score / it.second.fullScore * 100.0 }.average()
            y += 12f
            canvas.drawText("本學期平均：${String.format("%.1f", avg)}", 48f, y, heading)
            y += 28f
            canvas.drawText("產生日期：${SimpleDateFormat("yyyy/MM/dd", Locale.getDefault()).format(Date())}", 48f, y, body)
            if (settings.certificateCodeEnabled) {
                y += 23f
                canvas.drawText("證明編號：$code", 48f, y, body)
            }
            canvas.drawText("本證明由UniNexus · Smart Campus 產生", 48f, 805f, body)
            doc.finishPage(page)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return@withContext null
                context.contentResolver.openOutputStream(uri)?.use { doc.writeTo(it) }
            } else {
                val target = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), fileName)
                target.outputStream().use { doc.writeTo(it) }
            }
            doc.close()
            fileName
        } catch (t: Throwable) {
            ErrorLog.log(context, "Certificate", "成績證明單匯出失敗，再試一次？", t)
            null
        }
    }
}
