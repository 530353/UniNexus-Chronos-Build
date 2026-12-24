package com.example.timetable.data

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 節次時間表：存 "HH:mm" 字串
 */
@Entity(tableName = "period_times")
data class PeriodTime(
    @PrimaryKey val period: Int, // 1..8
    val startTime: String, // "HH:mm"
    val endTime: String    // "HH:mm"
)
