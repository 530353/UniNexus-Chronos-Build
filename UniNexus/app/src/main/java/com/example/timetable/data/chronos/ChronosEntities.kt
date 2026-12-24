package com.example.timetable.data.chronos

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Chronos Core Entities (AppDatabase v8, MIGRATION_7_8).
 * All timestamps are stored as exact Unix epoch milliseconds; dates as ISO YYYY-MM-DD (Asia/Taipei).
 */

@Entity(
    tableName = "time_blocks",
    indices = [
        Index(value = ["start_at", "end_at"], name = "idx_time_blocks_range"),
        Index(value = ["lane", "start_at"], name = "idx_time_blocks_lane_start"),
        Index(value = ["source_ref"], name = "idx_time_blocks_source_ref")
    ]
)
data class TimeBlock(
    @PrimaryKey val id: String = UuidV7.generate(),
    @ColumnInfo(name = "user_id", defaultValue = "'local'") val userId: String = "local",
    @ColumnInfo(name = "title") val title: String,
    /** "plan" or "actual" */
    @ColumnInfo(name = "lane", defaultValue = "'plan'") val lane: String = "plan",
    @ColumnInfo(name = "start_at") val startAt: Long,
    @ColumnInfo(name = "end_at") val endAt: Long,
    @ColumnInfo(name = "tier", defaultValue = "2") val tier: Int = 2,
    @ColumnInfo(name = "is_locked", defaultValue = "0") val isLocked: Boolean = false,
    /** manual | timetable | homework | focus | proposal | calendar_rule | period_override | routine */
    @ColumnInfo(name = "source", defaultValue = "'manual'") val source: String = "manual",
    @ColumnInfo(name = "source_ref") val sourceRef: String? = null,
    @ColumnInfo(name = "homework_id") val homeworkId: Long? = null,
    @ColumnInfo(name = "exam_id") val examId: Long? = null,
    @ColumnInfo(name = "subject_id") val subjectId: Long? = null,
    @ColumnInfo(name = "focus_session_id") val focusSessionId: String? = null,
    @ColumnInfo(name = "external_calendar_id") val externalCalendarId: String? = null,
    @ColumnInfo(name = "external_id") val externalId: String? = null,
    @ColumnInfo(name = "external_etag") val externalEtag: String? = null,
    @ColumnInfo(name = "note") val note: String? = null,
    @ColumnInfo(name = "color_hex") val colorHex: String? = null,
    @ColumnInfo(name = "sync_version", defaultValue = "1") val syncVersion: Int = 1,
    @ColumnInfo(name = "created_at", defaultValue = "0") val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "updated_at", defaultValue = "0") val updatedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null
)

@Entity(
    tableName = "period_overrides",
    indices = [
        Index(value = ["date", "period"], name = "idx_period_overrides_date_period"),
        Index(value = ["group_id"], name = "idx_period_overrides_group_id")
    ]
)
data class PeriodOverride(
    @PrimaryKey val id: String = UuidV7.generate(),
    @ColumnInfo(name = "user_id", defaultValue = "'local'") val userId: String = "local",
    /** Local ISO date YYYY-MM-DD in Asia/Taipei */
    @ColumnInfo(name = "date") val date: String,
    /** 0=早自習, 1..8=正課, 99=午休 */
    @ColumnInfo(name = "period") val period: Int,
    /** personal_leave | official_leave | absent | temp_swap | self_study */
    @ColumnInfo(name = "override_type") val overrideType: String,
    /** 事假 | 病假 | 生理假 | 喪假 | 公假 | 其他 */
    @ColumnInfo(name = "leave_subtype") val leaveSubtype: String? = null,
    @ColumnInfo(name = "title") val title: String,
    @ColumnInfo(name = "location") val location: String? = null,
    @ColumnInfo(name = "note") val note: String? = null,
    /** true=釋出為可用空檔, false=標記為休息或鎖定公假行程 */
    @ColumnInfo(name = "release_to_free_slot", defaultValue = "0") val releaseToFreeSlot: Boolean = false,
    /** 連續多節請假/公假（含跨午休）共用 group_id */
    @ColumnInfo(name = "group_id") val groupId: String? = null,
    /** Phase 2: 標記是否已於校務系統送出假單 */
    @ColumnInfo(name = "school_leave_submitted", defaultValue = "0") val schoolLeaveSubmitted: Boolean = false,
    @ColumnInfo(name = "sync_version", defaultValue = "1") val syncVersion: Int = 1,
    @ColumnInfo(name = "created_at", defaultValue = "0") val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "updated_at", defaultValue = "0") val updatedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null
)

@Entity(
    tableName = "school_calendar_rules",
    indices = [
        Index(value = ["date", "period"], name = "idx_school_calendar_rules_date_period")
    ]
)
data class SchoolCalendarRule(
    @PrimaryKey val id: String = UuidV7.generate(),
    @ColumnInfo(name = "user_id", defaultValue = "'local'") val userId: String = "local",
    /** Local ISO date YYYY-MM-DD in Asia/Taipei */
    @ColumnInfo(name = "date") val date: String,
    /** null applies to entire day (e.g. override_day_of_week / early_dismissal_time), otherwise specific period */
    @ColumnInfo(name = "period") val period: Int? = null,
    /** class_meeting | school_event | club | custom | makeup_day | exam_early_dismissal */
    @ColumnInfo(name = "rule_type") val ruleType: String,
    @ColumnInfo(name = "title") val title: String,
    @ColumnInfo(name = "location") val location: String? = null,
    @ColumnInfo(name = "note") val note: String? = null,
    /** Runbook #04: e.g. Saturday makeup day using Wednesday (3) timetable */
    @ColumnInfo(name = "override_day_of_week") val overrideDayOfWeek: Int? = null,
    /** Runbook #04: e.g. "12:00", periods starting at/after this time are not projected */
    @ColumnInfo(name = "early_dismissal_time") val earlyDismissalTime: String? = null,
    @ColumnInfo(name = "sync_version", defaultValue = "1") val syncVersion: Int = 1,
    @ColumnInfo(name = "created_at", defaultValue = "0") val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "updated_at", defaultValue = "0") val updatedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null
)

@Entity(
    tableName = "proposal_batches",
    indices = [
        Index(value = ["status", "expires_at"], name = "idx_proposal_batches_status_expires")
    ]
)
data class ProposalBatch(
    @PrimaryKey val id: String = UuidV7.generate(),
    @ColumnInfo(name = "user_id", defaultValue = "'local'") val userId: String = "local",
    @ColumnInfo(name = "title") val title: String,
    @ColumnInfo(name = "reason") val reason: String,
    /** local_rule | agent */
    @ColumnInfo(name = "source", defaultValue = "'local_rule'") val source: String = "local_rule",
    /** pending | accepted | partially_accepted | dismissed | expired | stale */
    @ColumnInfo(name = "status", defaultValue = "'pending'") val status: String = "pending",
    @ColumnInfo(name = "expires_at") val expiresAt: Long,
    @ColumnInfo(name = "sync_version", defaultValue = "1") val syncVersion: Int = 1,
    @ColumnInfo(name = "created_at", defaultValue = "0") val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "updated_at", defaultValue = "0") val updatedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null
)

@Entity(
    tableName = "proposal_items",
    foreignKeys = [
        ForeignKey(
            entity = ProposalBatch::class,
            parentColumns = ["id"],
            childColumns = ["batch_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["batch_id"], name = "idx_proposal_items_batch_id")
    ]
)
data class ProposalItem(
    @PrimaryKey val id: String = UuidV7.generate(),
    @ColumnInfo(name = "user_id", defaultValue = "'local'") val userId: String = "local",
    @ColumnInfo(name = "batch_id") val batchId: String,
    @ColumnInfo(name = "target_block_id") val targetBlockId: String? = null,
    /** create | update | delete | defer_to_tomorrow | skip_today | keep_locked */
    @ColumnInfo(name = "operation") val operation: String,
    @ColumnInfo(name = "base_version") val baseVersion: Int? = null,
    @ColumnInfo(name = "before_json") val beforeJson: String? = null,
    @ColumnInfo(name = "after_json") val afterJson: String? = null,
    @ColumnInfo(name = "summary") val summary: String,
    /** pending | accepted | dismissed | expired | stale */
    @ColumnInfo(name = "status", defaultValue = "'pending'") val status: String = "pending",
    @ColumnInfo(name = "sync_version", defaultValue = "1") val syncVersion: Int = 1,
    @ColumnInfo(name = "created_at", defaultValue = "0") val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "updated_at", defaultValue = "0") val updatedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null
)

@Entity(
    tableName = "audit_logs",
    indices = [
        Index(value = ["batch_id"], name = "idx_audit_logs_batch_id"),
        Index(value = ["created_at"], name = "idx_audit_logs_created_at")
    ]
)
data class AuditLog(
    @PrimaryKey val id: String = UuidV7.generate(),
    @ColumnInfo(name = "user_id", defaultValue = "'local'") val userId: String = "local",
    @ColumnInfo(name = "batch_id") val batchId: String? = null,
    /** proposal_accepted | proposal_dismissed | proposal_expired | batch_undone | partial_undo | manual_edit */
    @ColumnInfo(name = "action") val action: String,
    @ColumnInfo(name = "summary") val summary: String,
    /** JSON array of {blockId, operation, beforeVersion, afterVersion, beforeJson, afterJson} */
    @ColumnInfo(name = "entries_json", defaultValue = "'[]'") val entriesJson: String = "[]",
    @ColumnInfo(name = "undone_at") val undoneAt: Long? = null,
    @ColumnInfo(name = "sync_version", defaultValue = "1") val syncVersion: Int = 1,
    @ColumnInfo(name = "created_at", defaultValue = "0") val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "updated_at", defaultValue = "0") val updatedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null
)

/** Schema reserved in Phase 1 for Phase 2+ MCP/Agent connections (no backend logic in Phase 1). */
@Entity(
    tableName = "agent_connections",
    indices = [
        Index(value = ["status"], name = "idx_agent_connections_status")
    ]
)
data class AgentConnection(
    @PrimaryKey val id: String = UuidV7.generate(),
    @ColumnInfo(name = "user_id", defaultValue = "'local'") val userId: String = "local",
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "provider") val provider: String,
    @ColumnInfo(name = "scopes_json", defaultValue = "'[]'") val scopesJson: String = "[]",
    @ColumnInfo(name = "status", defaultValue = "'inactive'") val status: String = "inactive",
    @ColumnInfo(name = "last_seen_at") val lastSeenAt: Long? = null,
    @ColumnInfo(name = "sync_version", defaultValue = "1") val syncVersion: Int = 1,
    @ColumnInfo(name = "created_at", defaultValue = "0") val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "updated_at", defaultValue = "0") val updatedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null
)

/** Module 1 (AppDatabase v9): Daily packing checklist check state (auto-resets per date). */
@Entity(
    tableName = "packing_items",
    indices = [
        Index(value = ["date", "item_key"], unique = true, name = "idx_packing_items_date_key")
    ]
)
data class PackingItem(
    @PrimaryKey val id: String = UuidV7.generate(),
    @ColumnInfo(name = "user_id", defaultValue = "'local'") val userId: String = "local",
    /** Local ISO date YYYY-MM-DD in Asia/Taipei */
    @ColumnInfo(name = "date") val date: String,
    @ColumnInfo(name = "item_key") val itemKey: String,
    @ColumnInfo(name = "label") val label: String,
    @ColumnInfo(name = "category", defaultValue = "'constant'") val category: String = "constant",
    @ColumnInfo(name = "reason", defaultValue = "''") val reason: String = "",
    @ColumnInfo(name = "is_checked", defaultValue = "0") val isChecked: Boolean = false,
    @ColumnInfo(name = "sync_version", defaultValue = "1") val syncVersion: Int = 1,
    @ColumnInfo(name = "created_at", defaultValue = "0") val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "updated_at", defaultValue = "0") val updatedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null
)

/** v2.0 (AppDatabase v10): 1-5 star lunch rating synced with Wear OS & Cloud D1. */
@Entity(
    tableName = "lunch_ratings",
    indices = [
        Index(value = ["date"], unique = true, name = "idx_lunch_ratings_date")
    ]
)
data class LunchRating(
    @PrimaryKey val id: String = UuidV7.generate(),
    @ColumnInfo(name = "user_id", defaultValue = "'local'") val userId: String = "local",
    /** Local ISO date YYYY-MM-DD in Asia/Taipei */
    @ColumnInfo(name = "date") val date: String,
    @ColumnInfo(name = "stars") val stars: Int,
    @ColumnInfo(name = "note", defaultValue = "''") val note: String = "",
    @ColumnInfo(name = "sync_version", defaultValue = "1") val syncVersion: Int = 1,
    @ColumnInfo(name = "created_at", defaultValue = "0") val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "updated_at", defaultValue = "0") val updatedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null
)

/** v2.0 (AppDatabase v10): Leave & attendance records synced from Pingzhen High School portal. */
@Entity(
    tableName = "attendance_records",
    indices = [
        Index(value = ["date", "periods"], name = "idx_attendance_records_date_periods")
    ]
)
data class AttendanceRecord(
    @PrimaryKey val id: String = UuidV7.generate(),
    @ColumnInfo(name = "user_id", defaultValue = "'local'") val userId: String = "local",
    @ColumnInfo(name = "date") val date: String,
    @ColumnInfo(name = "periods", defaultValue = "''") val periods: String = "",
    /** official_leave | personal_leave | sick_leave | absent | late | other */
    @ColumnInfo(name = "leave_type") val leaveType: String,
    /** Strict rule: official_leave is NEVER counted toward attendance warning/detention. */
    @ColumnInfo(name = "is_official_leave", defaultValue = "0") val isOfficialLeave: Boolean = false,
    @ColumnInfo(name = "reason", defaultValue = "''") val reason: String = "",
    @ColumnInfo(name = "source", defaultValue = "'pjhs_portal'") val source: String = "pjhs_portal",
    @ColumnInfo(name = "sync_version", defaultValue = "1") val syncVersion: Int = 1,
    @ColumnInfo(name = "created_at", defaultValue = "0") val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "updated_at", defaultValue = "0") val updatedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "deleted_at") val deletedAt: Long? = null
)
