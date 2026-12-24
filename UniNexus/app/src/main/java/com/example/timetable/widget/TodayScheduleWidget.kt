package com.example.timetable.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.example.timetable.MainActivity
import com.example.timetable.R
import com.example.timetable.data.AppDatabase
import com.example.timetable.data.PreferencesManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** 中尺寸桌面小工具：今日課表＋下一節＋今日作業。 */
class TodayScheduleWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try { updateAll(context) } finally { pending.finish() }
        }
    }

    override fun onEnabled(context: Context) {
        updateAllAsync(context)
    }

    companion object {
        fun updateAllAsync(context: Context) {
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { updateAll(context) }
        }

        private suspend fun updateAll(context: Context) {
            val db = AppDatabase.getInstance(context)
            val showPeriod8 = PreferencesManager(context).settings.first().showPeriod8
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, TodayScheduleWidget::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return

            val views = RemoteViews(context.packageName, R.layout.widget_today_schedule)
            views.setOnClickPendingIntent(
                R.id.widget_root,
                PendingIntent.getActivity(
                    context, 0, Intent(context, MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )

            val calendar = Calendar.getInstance()
            val day = when (calendar.get(Calendar.DAY_OF_WEEK)) {
                Calendar.MONDAY -> 1; Calendar.TUESDAY -> 2; Calendar.WEDNESDAY -> 3
                Calendar.THURSDAY -> 4; Calendar.FRIDAY -> 5; else -> 0
            }
            val subjects = db.subjectDao().getAll().associateBy { it.id }
            val times = db.periodTimeDao().getAll().associateBy { it.period }
            val entries = db.timetableDao().getAll()
                .filter { it.dayOfWeek == day && (showPeriod8 || it.period != 8) }
                .sortedBy { it.period }
            val nowMinutes = calendar.get(Calendar.HOUR_OF_DAY) * 60 + calendar.get(Calendar.MINUTE)
            val lines = entries.joinToString("\n") { entry ->
                val subject = subjects[entry.subjectId]?.name ?: "—"
                val time = times[entry.period]?.let { "${it.startTime}-${it.endTime}" } ?: ""
                "${entry.period}. $subject  $time" + (subjects[entry.subjectId]?.classroom?.let { "  [$it]" } ?: "")
            }
            val next = entries.firstOrNull { entry ->
                val time = times[entry.period]?.startTime?.split(":")
                val minutes = (time?.getOrNull(0)?.toIntOrNull() ?: 0) * 60 + (time?.getOrNull(1)?.toIntOrNull() ?: 0)
                minutes >= nowMinutes
            }
            val nextText = if (day == 0) "週末：下週課表預覽" else if (next == null) "今天課程已結束" else {
                "下一節：第${next.period}節 ${subjects[next.subjectId]?.name ?: "—"}" + (subjects[next.subjectId]?.classroom?.let { " · $it" } ?: "")
            }
            val startOfDay = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val tomorrow = startOfDay + 86400000L
            val homework = db.homeworkDao().getAllWithDue().filter { !it.isDone && it.dueAt < tomorrow }.take(2)
            val hwText = if (homework.isEmpty()) "今天沒有待交作業" else "今日作業：" + homework.joinToString("、") { it.title }

            views.setTextViewText(R.id.widget_title, "今日課表 · ${SimpleDateFormat("MM/dd", Locale.getDefault()).format(calendar.time)}")
            views.setTextViewText(R.id.widget_next, nextText)
            views.setTextViewText(R.id.widget_schedule, if (lines.isBlank()) "今天沒有課程" else lines)
            views.setTextViewText(R.id.widget_homework, hwText)
            ids.forEach { manager.updateAppWidget(it, views) }
        }
    }
}
