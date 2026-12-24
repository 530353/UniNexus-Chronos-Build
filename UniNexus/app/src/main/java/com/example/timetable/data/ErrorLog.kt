package com.example.timetable.data

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** M3：本機錯誤記錄（不需網路），設定頁可匯出 */
object ErrorLog {
    private const val MAX_LINES = 200

    private fun logFile(context: Context): File {
        return File(context.filesDir, "error.log")
    }

    @Synchronized
    fun log(context: Context, tag: String, msg: String, tr: Throwable? = null) {
        try {
            val ts = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
            val line = "$ts [$tag] $msg" + (tr?.let { " | ${it::class.java.simpleName}: ${it.message}" } ?: "") + "\n"
            val f = logFile(context)
            f.appendText(line)
            // 裁剪保留最後 200 行
            val lines = f.readLines()
            if (lines.size > MAX_LINES) {
                f.writeText(lines.takeLast(MAX_LINES).joinToString("\n") + "\n")
            }
        } catch (_: Exception) {}
    }

    suspend fun readAll(context: Context): String = withContext(Dispatchers.IO) {
        try { logFile(context).takeIf { it.exists() }?.readText() ?: "" } catch (_: Exception) { "" }
    }

    suspend fun exportToDownloads(context: Context): String? = withContext(Dispatchers.IO) {
        try {
            val src = logFile(context).takeIf { it.exists() } ?: return@withContext null
            val name = "timetable_errors_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())}.log"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return@withContext null
                context.contentResolver.openOutputStream(uri)?.use { out -> src.inputStream().copyTo(out) }
                name
            } else {
                val dest = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), name)
                src.copyTo(dest, overwrite = true)
                name
            }
        } catch (t: Throwable) {
            log(context, "ErrorLog", "匯出錯誤記錄失敗", t)
            null
        }
    }
}
