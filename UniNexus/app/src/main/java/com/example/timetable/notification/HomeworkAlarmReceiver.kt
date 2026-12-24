package com.example.timetable.notification

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.timetable.MainActivity
import com.example.timetable.data.AppDatabase
import com.example.timetable.data.ErrorLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Calendar

class HomeworkAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(AlarmScheduler.EXTRA_HOMEWORK_ID, -1L)
        val type = intent.getIntExtra(AlarmScheduler.EXTRA_TYPE, 2)
        val kind = intent.getStringExtra(AlarmScheduler.EXTRA_KIND) ?: "homework"
        if (id == -1L) return
        NotificationHelper.ensureChannel(context)
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (kind == "exam") notifyExam(context, id, type)
                else notifyHomework(context, id, type)
            } catch (t: Throwable) {
                ErrorLog.log(context, "Alarm", "通知跳不出來，再試一次？", t)
            } finally { pending.finish() }
        }
    }

    private suspend fun notifyHomework(context: Context, hwId: Long, type: Int) {
        val db = AppDatabase.getInstance(context)
        val withItems = db.homeworkDao().getWithItems(hwId) ?: return
        val hw = withItems.homework
        if (hw.isDone) return
        val dueDayStart = Calendar.getInstance().apply { timeInMillis = hw.dueAt; set(Calendar.HOUR_OF_DAY,0); set(Calendar.MINUTE,0); set(Calendar.SECOND,0); set(Calendar.MILLISECOND,0) }.timeInMillis
        val dueDayEnd = dueDayStart + 86400000
        val allUndone = db.homeworkDao().getAllUndone()
        val sameDayIds = allUndone.filter { it.dueAt in dueDayStart until dueDayEnd }.map { it.id }
        val sameDayWithItems = sameDayIds.mapNotNull { db.homeworkDao().getWithItems(it) }.filter { !it.homework.isDone }
        val isMerged = sameDayWithItems.size > 1 && type != 99

        val nowCal = Calendar.getInstance()
        val todayDow = when (nowCal.get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> 1; Calendar.TUESDAY->2; Calendar.WEDNESDAY->3; Calendar.THURSDAY->4; Calendar.FRIDAY->5; else -> -1
        }

        val subject = db.subjectDao().getById(hw.subjectId)
        val title: String
        val content: String
        val style: NotificationCompat.Style
        if (isMerged) {
            title = when (type) {
                1 -> "明天要交 ${sameDayWithItems.size} 筆作業"
                else -> "今天要交 ${sameDayWithItems.size} 筆作業"
            }
            val inbox = NotificationCompat.InboxStyle()
            val names = mutableListOf<String>()
            for (w in sameDayWithItems) {
                val sub = db.subjectDao().getById(w.homework.subjectId)
                val und = w.items.count { !it.isDone }
                inbox.addLine("${sub?.name ?: ""} ${w.homework.title}" + if (und>0) "（還剩 $und 項）" else "")
                names.add(sub?.name ?: "")
            }
            inbox.setSummaryText("點開查看")
            style = inbox
            content = names.joinToString("、")
        } else {
            val undone = withItems.items.count { !it.isDone }
            val per = db.timetableDao().getAll().filter { it.subjectId == hw.subjectId && it.dayOfWeek == todayDow }.minByOrNull { it.period }?.period
            title = when (type) {
                1 -> "明天要交：${subject?.name ?: ""} ${hw.title}" + if (undone>0) "（還剩 $undone 項）" else ""
                99 -> "今晚提醒：${subject?.name ?: ""} ${hw.title}"
                else -> if (per != null) "今天第 $per 節${subject?.name ?: ""}課要交：${hw.title} ✅帶${subject?.name ?: "作業"}" else "今天要交：${subject?.name ?: ""} ${hw.title}" + if (undone>0) "（還剩 $undone 項）" else ""
            }
            content = if (undone>0) "尚有 $undone 項未完成" else "記得準時繳交"
            style = NotificationCompat.BigTextStyle().bigText(content)
        }

        val openIntent = PendingIntent.getActivity(context, hwId.toInt(), Intent(context, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val doneIntent = PendingIntent.getBroadcast(context, (hwId*10+1).toInt(),
            Intent(context, HomeworkActionReceiver::class.java).apply {
                action = NotificationHelper.ACTION_DONE
                putExtra(NotificationHelper.EXTRA_HOMEWORK_ID, hwId)
                putExtra(AlarmScheduler.EXTRA_KIND, "homework")
            }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val snoozeIntent = PendingIntent.getBroadcast(context, (hwId*10+2).toInt(),
            Intent(context, HomeworkActionReceiver::class.java).apply {
                action = NotificationHelper.ACTION_SNOOZE
                putExtra(NotificationHelper.EXTRA_HOMEWORK_ID, hwId)
                putExtra(AlarmScheduler.EXTRA_KIND, "homework")
            }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        val builder = NotificationHelper.builder(context)
            .setContentTitle(title)
            .setContentText(content)
            .setStyle(style)
            .setContentIntent(openIntent)
            .addAction(NotificationCompat.Action.Builder(android.R.drawable.checkbox_on_background, "✅ 完成", doneIntent).build())
            .addAction(NotificationCompat.Action.Builder(android.R.drawable.ic_popup_reminder, "今晚 9 點再提醒", snoozeIntent).build())
        if (isMerged) builder.setGroup("homework_${dueDayStart}").setGroupSummary(false)
        try { NotificationManagerCompat.from(context).notify(if(isMerged) dueDayStart.toInt() else hwId.toInt(), builder.build()) } catch (_: SecurityException) {}
    }

    private suspend fun notifyExam(context: Context, examId: Long, type: Int) {
        val db = AppDatabase.getInstance(context)
        val exam = db.examDao().getById(examId) ?: return
        if (exam.isDone) return
        val subject = db.subjectDao().getById(exam.subjectId)
        val scopeText = exam.scope?.takeIf { it.isNotBlank() }?.let { "（範圍：$it）" } ?: ""
        val title = when (type) {
            0 -> "📋 快要考試：${subject?.name ?: ""} ${exam.title}$scopeText"
            else -> "📋 今天考試：${subject?.name ?: ""} ${exam.title} ✅帶文具$scopeText"
        }
        val content = if (exam.score != null && exam.fullScore != null) "上次成績 ${exam.score}/${exam.fullScore}" else "記得準時應考"
        val openIntent = PendingIntent.getActivity(context, (50000 + examId).toInt(), Intent(context, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val doneIntent = PendingIntent.getBroadcast(context, (50000 + examId * 10 + 1).toInt(),
            Intent(context, HomeworkActionReceiver::class.java).apply {
                action = NotificationHelper.ACTION_DONE
                putExtra(NotificationHelper.EXTRA_HOMEWORK_ID, examId)
                putExtra(AlarmScheduler.EXTRA_KIND, "exam")
            }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notif = NotificationHelper.builder(context)
            .setContentTitle(title)
            .setContentText(content)
            .setStyle(NotificationCompat.BigTextStyle().bigText(content))
            .setContentIntent(openIntent)
            .addAction(NotificationCompat.Action.Builder(android.R.drawable.checkbox_on_background, "✅ 完成", doneIntent).build())
            .build()
        try { NotificationManagerCompat.from(context).notify((50000 + examId).toInt(), notif) } catch (_: SecurityException) {}
    }
}
