package com.example.timetable.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.example.timetable.data.AppDatabase
import com.example.timetable.data.AndroidTodayWidgetRefresher
import com.example.timetable.data.ErrorLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class HomeworkActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(NotificationHelper.EXTRA_HOMEWORK_ID, -1L)
        val kind = intent.getStringExtra(AlarmScheduler.EXTRA_KIND) ?: "homework"
        if (id == -1L) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = AppDatabase.getInstance(context)
                when (intent.action) {
                    NotificationHelper.ACTION_DONE -> {
                        if (kind == "exam") {
                            db.examDao().setDone(id, true)
                            AlarmScheduler.cancelForExam(context, id)
                            NotificationManagerCompat.from(context).cancel((50000 + id).toInt())
                        } else {
                            db.homeworkDao().setDone(id, true)
                            AlarmScheduler.cancelForHomework(context, id)
                            NotificationManagerCompat.from(context).cancel(id.toInt())
                        }
                    }
                    NotificationHelper.ACTION_SNOOZE -> {
                        AlarmScheduler.snoozeToTonight(context, id)
                        NotificationManagerCompat.from(context).cancel(id.toInt())
                    }
                }
                AndroidTodayWidgetRefresher.refresh(context)
            } catch (t: Throwable) {
                ErrorLog.log(context, "Action", "按鈕沒反應，再試一次？", t)
            } finally { pending.finish() }
        }
    }
}
