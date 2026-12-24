package com.example.timetable.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 科目主檔 Entity
 * 類別：部定必修 / 選修 / 固定項目
 */
@Entity(
    tableName = "subjects",
    indices = [Index(value = ["remote_uuid"], unique = true, name = "idx_subjects_remote_uuid")]
)
data class Subject(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val credits: Int?, // 英語會話為 null
    val category: SubjectCategory,
    val teacher: String?,
    val color: String, // 色碼字串 e.g. "#42A5F5"
    val classroom: String? = null, // M5：上課教室／地點
    @ColumnInfo(name = "remote_uuid") val remoteUuid: String? = null,
    @ColumnInfo(name = "sync_version", defaultValue = "1") val syncVersion: Int = 1,
    @ColumnInfo(name = "updated_at", defaultValue = "0") val updatedAt: Long = 0L,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null
)

enum class SubjectCategory {
    REQUIRED,   // 部定必修
    ELECTIVE,   // 選修
    FIXED       // 固定項目
}
