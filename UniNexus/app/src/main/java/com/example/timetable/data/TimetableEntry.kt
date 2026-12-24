package com.example.timetable.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 課表項目：星期 1-5 / 節次 1-8
 * isTutoring 標記輔導課
 */
@Entity(
    tableName = "timetable_entries",
    foreignKeys = [
        ForeignKey(
            entity = Subject::class,
            parentColumns = ["id"],
            childColumns = ["subjectId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("subjectId"), Index(value = ["dayOfWeek", "period"], unique = true)]
)
data class TimetableEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dayOfWeek: Int, // 1=週一 ... 5=週五
    val period: Int,    // 1..8
    val subjectId: Long,
    val isTutoring: Boolean = false,
    @ColumnInfo(name = "is_calendar_driven", defaultValue = "0") val isCalendarDriven: Boolean = false
)
