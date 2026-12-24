package com.example.timetable.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class HomeworkType {
    ASSIGNMENT,   // 繳交作業 📖
    BRING_ITEM,   // 帶物品 📷
    SIGNATURE,    // 簽名回條 ✍️
    SELF_STUDY    // 自習進度 📝
}

enum class ExamType {
    QUIZ,     // 小考
    MIDTERM,  // 段考
    MOCK,     // 模擬考
    FIRST_MIDTERM,  // 第一次段考
    SECOND_MIDTERM, // 第二次段考
    FINAL_EXAM      // 期末考
}

/**
 * 作業主表 Homework
 */
@Entity(
    tableName = "homeworks",
    foreignKeys = [ForeignKey(entity = Subject::class, parentColumns = ["id"], childColumns = ["subjectId"], onDelete = ForeignKey.CASCADE)],
    indices = [
        Index("subjectId"),
        Index("dueAt"),
        Index(value = ["remote_uuid"], unique = true, name = "idx_homeworks_remote_uuid")
    ]
)
data class Homework(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val subjectId: Long,
    val title: String,
    val type: HomeworkType,
    val estimatedMinutes: Int?,
    val dueAt: Long, // epoch millis
    val isDone: Boolean = false,
    val remindTwoDaysBefore: Boolean = false,
    val remindDayBefore: Boolean = true,
    val remindOnDay: Boolean = true,
    // M3：綁定課堂（星期 1-5＋節次），null 表示未綁定
    val classDay: Int? = null,
    val classPeriod: Int? = null,
    val classDate: Long? = null, // 綁定場次的日期（當天 00:00 epoch millis）
    val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "remote_uuid") val remoteUuid: String? = null,
    @ColumnInfo(name = "sync_version", defaultValue = "1") val syncVersion: Int = 1,
    @ColumnInfo(name = "updated_at", defaultValue = "0") val updatedAt: Long = 0L,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null
)

/**
 * 考試表 Exam（M3 新增）
 */
@Entity(
    tableName = "exams",
    foreignKeys = [ForeignKey(entity = Subject::class, parentColumns = ["id"], childColumns = ["subjectId"], onDelete = ForeignKey.CASCADE)],
    indices = [
        Index("subjectId"),
        Index("examAt"),
        Index(value = ["remote_uuid"], unique = true, name = "idx_exams_remote_uuid")
    ]
)
data class Exam(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val subjectId: Long,
    val title: String,
    val type: ExamType,
    val scope: String?,
    val examAt: Long, // epoch millis
    val score: Int?,
    val fullScore: Int?,
    val isDone: Boolean = false,
    val classDay: Int? = null,
    val classPeriod: Int? = null,
    val classDate: Long? = null,
    val remindDaysBefore: Int = 3, // M4：每場考試自訂提前天數
    val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "remote_uuid") val remoteUuid: String? = null,
    @ColumnInfo(name = "sync_version", defaultValue = "1") val syncVersion: Int = 1,
    @ColumnInfo(name = "updated_at", defaultValue = "0") val updatedAt: Long = 0L,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null
)

/** M4：行程類型（公假/約談/其他） */
enum class ScheduleType {
    LEAVE,   // 公假
    MEETING, // 約談
    OTHER    // 其他
}

/**
 * M4：成績表 Grade（一場考試一筆，更新即覆蓋）
 */
@Entity(
    tableName = "grades",
    foreignKeys = [ForeignKey(entity = Exam::class, parentColumns = ["id"], childColumns = ["examId"], onDelete = ForeignKey.CASCADE)],
    indices = [
        Index(value = ["examId"], unique = true),
        Index(value = ["remote_uuid"], unique = true, name = "idx_grades_remote_uuid")
    ]
)
data class Grade(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val examId: Long,
    val score: Double,
    val fullScore: Double = 100.0,
    val rank: Int?,
    val classAvg: Double?,
    val note: String?,
    val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "remote_uuid") val remoteUuid: String? = null,
    @ColumnInfo(name = "sync_version", defaultValue = "1") val syncVersion: Int = 1,
    @ColumnInfo(name = "updated_at", defaultValue = "0") val updatedAt: Long = 0L,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null
)

/**
 * M4：時段行程表（公假/約談等）
 * period：1..8 節次；99=午休；0=早自習（舊資料向下相容）
 */
@Entity(
    tableName = "schedule_events",
    indices = [
        Index(value = ["date", "period"]),
        Index(value = ["remote_uuid"], unique = true, name = "idx_schedule_events_remote_uuid")
    ]
)
data class ScheduleEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: Long, // 當天 00:00 epoch millis
    val period: Int,
    val title: String,
    val type: ScheduleType,
    val note: String?,
    val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "remote_uuid") val remoteUuid: String? = null,
    @ColumnInfo(name = "sync_version", defaultValue = "1") val syncVersion: Int = 1,
    @ColumnInfo(name = "updated_at", defaultValue = "0") val updatedAt: Long = 0L,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null
)

/** M5：108 課綱彈性自主學習週記 */
@Entity(
    tableName = "self_study_logs",
    indices = [
        Index(value = ["date", "period"]),
        Index(value = ["remote_uuid"], unique = true, name = "idx_self_study_logs_remote_uuid")
    ]
)
data class SelfStudyLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: String, // YYYY-MM-DD
    val period: Int,
    val content: String,
    val reflection: String?,
    val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "remote_uuid") val remoteUuid: String? = null,
    @ColumnInfo(name = "sync_version", defaultValue = "1") val syncVersion: Int = 1,
    @ColumnInfo(name = "updated_at", defaultValue = "0") val updatedAt: Long = 0L,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null
)

@Entity(
    tableName = "homework_items",
    foreignKeys = [ForeignKey(entity = Homework::class, parentColumns = ["id"], childColumns = ["homeworkId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("homeworkId")]
)
data class HomeworkItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val homeworkId: Long,
    val content: String,
    val isDone: Boolean = false
)
