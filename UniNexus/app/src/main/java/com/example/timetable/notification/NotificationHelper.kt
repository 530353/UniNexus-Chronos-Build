package com.example.timetable.notification

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import com.example.timetable.R

object NotificationHelper {
    const val CHANNEL_ID = "homework_reminders"
    const val ACTION_DONE = "com.example.timetable.ACTION_DONE"
    const val ACTION_SNOOZE = "com.example.timetable.ACTION_SNOOZE"
    const val EXTRA_HOMEWORK_ID = "homework_id"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL_ID, "作業提醒", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "作業繳交提醒"
            }
            (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(ch)
        }
    }

    fun builder(context: Context) = NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setAutoCancel(true)
        .setPriority(NotificationCompat.PRIORITY_HIGH)
}
