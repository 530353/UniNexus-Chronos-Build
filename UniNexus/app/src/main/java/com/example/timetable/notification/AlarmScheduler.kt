package com.example.timetable.notification

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.timetable.data.AppDatabase
import com.example.timetable.data.Exam
import com.example.timetable.data.Homework
import com.example.timetable.data.PreferencesManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.Calendar

object AlarmScheduler {
    const val EXTRA_HOMEWORK_ID = "homework_id"
    const val EXTRA_TYPE = "remind_type" // 0=2daysBefore, 1=dayBefore, 2=onDay, 99=snooze
    const val EXTRA_KIND = "kind" // "homework" / "exam"
    const val REQ_BASE = 10000
    const val REQ_EXAM_BASE = 50000

    private fun canScheduleExact(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            return am.canScheduleExactAlarms()
        }
        return true
    }

    private fun parseTime(s: String): Pair<Int, Int> {
        val p = s.split(":")
        return (p.getOrNull(0)?.toIntOrNull() ?: 20) to (p.getOrNull(1)?.toIntOrNull() ?: 0)
    }

    private fun setAlarm(context: Context, triggerAt: Long, pi: PendingIntent) {
        if (triggerAt < System.currentTimeMillis()) return
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        try {
            if (canScheduleExact(context)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
        }
    }

    private fun homeworkPi(context: Context, homeworkId: Long, type: Int): PendingIntent {
        val intent = Intent(context, HomeworkAlarmReceiver::class.java).apply {
            putExtra(EXTRA_KIND, "homework")
            putExtra(EXTRA_HOMEWORK_ID, homeworkId)
            putExtra(EXTRA_TYPE, type)
        }
        val req = REQ_BASE + (homeworkId * 10 + type).toInt()
        return PendingIntent.getBroadcast(context, req, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun examPi(context: Context, examId: Long, type: Int): PendingIntent {
        val intent = Intent(context, HomeworkAlarmReceiver::class.java).apply {
            putExtra(EXTRA_KIND, "exam")
            putExtra(EXTRA_HOMEWORK_ID, examId)
            putExtra(EXTRA_TYPE, type)
        }
        val req = REQ_EXAM_BASE + (examId * 10 + type).toInt()
        return PendingIntent.getBroadcast(context, req, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /** M3：提醒時間吃設定（前一日/當日開關＋時間），仍需作業本身開關也開啟 */
    suspend fun scheduleForHomework(context: Context, hw: Homework) = withContext(Dispatchers.IO) {
        if (hw.isDone) { cancelForHomework(context, hw.id); return@withContext }
        val s = PreferencesManager(context).settings.first()
        val now = System.currentTimeMillis()
        fun makeTime(daysBefore: Int, timeStr: String): Long {
            val (h, m) = parseTime(timeStr)
            val c = Calendar.getInstance().apply { timeInMillis = hw.dueAt }
            c.add(Calendar.DAY_OF_YEAR, -daysBefore)
            c.set(Calendar.HOUR_OF_DAY, h); c.set(Calendar.MINUTE, m)
            c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
            // 測試支援：dueAt 在 10 分鐘內時，當天提醒直接用 dueAt 觸發
            if (hw.dueAt in (now + 60_000)..(now + 600_000) && daysBefore == 0) return hw.dueAt
            return c.timeInMillis
        }
        if (hw.remindTwoDaysBefore) setAlarm(context, makeTime(2, "20:00"), homeworkPi(context, hw.id, 0))
        if (hw.remindDayBefore && s.dayBeforeEnabled) setAlarm(context, makeTime(1, s.dayBeforeTime), homeworkPi(context, hw.id, 1))
        if (hw.remindOnDay && s.onDayEnabled) setAlarm(context, makeTime(0, s.onDayTime), homeworkPi(context, hw.id, 2))
    }

    /** M3：考試提醒（提前 N 天＋當天，時間吃設定） */
    suspend fun scheduleForExam(context: Context, exam: Exam) = withContext(Dispatchers.IO) {
        if (exam.isDone) { cancelForExam(context, exam.id); return@withContext }
        val s = PreferencesManager(context).settings.first()
        val now = System.currentTimeMillis()
        fun makeTime(daysBefore: Int, timeStr: String): Long {
            val (h, m) = parseTime(timeStr)
            val c = Calendar.getInstance().apply { timeInMillis = exam.examAt }
            c.add(Calendar.DAY_OF_YEAR, -daysBefore)
            c.set(Calendar.HOUR_OF_DAY, h); c.set(Calendar.MINUTE, m)
            c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
            return c.timeInMillis
        }
        if (s.dayBeforeEnabled) {
            val t = makeTime(exam.remindDaysBefore.coerceIn(0, 30), s.dayBeforeTime)
            if (t >= now) setAlarm(context, t, examPi(context, exam.id, 0))
        }
        if (s.onDayEnabled) {
            val t = makeTime(0, s.onDayTime)
            if (t >= now) setAlarm(context, t, examPi(context, exam.id, 1))
        }
    }

    fun cancelForHomework(context: Context, homeworkId: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        for (t in 0..2) {
            try { am.cancel(homeworkPi(context, homeworkId, t)) } catch (_: Exception) {}
        }
        cancelSnoozed(context, homeworkId)
    }

    fun cancelForExam(context: Context, examId: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        for (t in 0..1) {
            try { am.cancel(examPi(context, examId, t)) } catch (_: Exception) {}
        }
    }

    fun snoozeToTonight(context: Context, homeworkId: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(context, (REQ_BASE + 900000 + homeworkId).toInt(),
            Intent(context, HomeworkAlarmReceiver::class.java).apply {
                putExtra(EXTRA_KIND, "homework")
                putExtra(EXTRA_HOMEWORK_ID, homeworkId)
                putExtra(EXTRA_TYPE, 99)
            }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 21); cal.set(Calendar.MINUTE, 0); cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        var trigger = cal.timeInMillis
        if (trigger <= System.currentTimeMillis()) trigger += 86400000
        setAlarm(context, trigger, pi)
    }

    private fun cancelSnoozed(context: Context, homeworkId: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(context, (REQ_BASE + 900000 + homeworkId).toInt(),
            Intent(context, HomeworkAlarmReceiver::class.java), PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE) ?: return
        am.cancel(pi)
    }

    /** M3：啟動時檢查，未排程的重排（自我修復） */
    suspend fun rescheduleAll(context: Context) = withContext(Dispatchers.IO) {
        val db = AppDatabase.getInstance(context)
        db.homeworkDao().getAllUndone().forEach { scheduleForHomework(context, it) }
        db.examDao().getAllUndone().forEach { scheduleForExam(context, it) }
    }

    /** 推算該科目下一次上課日的該節開始時間（用於新增作業預設 dueAt） */
    suspend fun nextClassTime(context: Context, subjectId: Long): Long = withContext(Dispatchers.IO) {
        val db = AppDatabase.getInstance(context)
        val entries = db.timetableDao().getAll().filter { it.subjectId == subjectId }
        if (entries.isEmpty()) return@withContext System.currentTimeMillis() + 86400000
        val periodTimes = db.periodTimeDao().getAll().associateBy { it.period }
        val now = Calendar.getInstance()
        for (offset in 0..14) {
            val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, offset) }
            val dow = when (cal.get(Calendar.DAY_OF_WEEK)) {
                Calendar.MONDAY -> 1; Calendar.TUESDAY -> 2; Calendar.WEDNESDAY -> 3
                Calendar.THURSDAY -> 4; Calendar.FRIDAY -> 5; else -> -1
            }
            if (dow == -1) continue
            val matched = entries.filter { it.dayOfWeek == dow }.minByOrNull { it.period } ?: continue
            val pt = periodTimes[matched.period] ?: continue
            val start = pt.startTime.split(":")
            cal.set(Calendar.HOUR_OF_DAY, start.getOrNull(0)?.toIntOrNull() ?: 8)
            cal.set(Calendar.MINUTE, start.getOrNull(1)?.toIntOrNull() ?: 10)
            cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
            if (offset == 0 && cal.timeInMillis < now.timeInMillis) continue
            return@withContext cal.timeInMillis
        }
        return@withContext System.currentTimeMillis() + 86400000
    }

    /**
     * M3：指定星期＋節次的下一次上課時間（課堂 BottomSheet 預填用）。
     * 今天同節未過就用今天，否則往後找同一星期（跨週也成立：週三可記週五的）。
     */
    suspend fun nextSessionTime(context: Context, dayOfWeek: Int, period: Int): Long = withContext(Dispatchers.IO) {
        val db = AppDatabase.getInstance(context)
        val pt = db.periodTimeDao().getByPeriod(period)
        val start = pt?.startTime?.split(":")
        val sh = start?.getOrNull(0)?.toIntOrNull() ?: 8
        val sm = start?.getOrNull(1)?.toIntOrNull() ?: 10
        val now = Calendar.getInstance()
        for (offset in 0..7) {
            val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, offset) }
            val dow = when (cal.get(Calendar.DAY_OF_WEEK)) {
                Calendar.MONDAY -> 1; Calendar.TUESDAY -> 2; Calendar.WEDNESDAY -> 3
                Calendar.THURSDAY -> 4; Calendar.FRIDAY -> 5
                else -> -1
            }
            if (dow != dayOfWeek) continue
            cal.set(Calendar.HOUR_OF_DAY, sh); cal.set(Calendar.MINUTE, sm)
            cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
            if (cal.timeInMillis < now.timeInMillis) continue
            return@withContext cal.timeInMillis
        }
        // 理論上不會發生；保底明天早上
        val fallback = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, sh); set(Calendar.MINUTE, sm)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        return@withContext fallback.timeInMillis
    }
}
