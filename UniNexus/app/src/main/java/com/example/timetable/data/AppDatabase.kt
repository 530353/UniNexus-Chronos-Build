package com.example.timetable.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.example.timetable.data.chronos.AgentConnection
import com.example.timetable.data.chronos.AgentConnectionDao
import com.example.timetable.data.chronos.AttendanceRecord
import com.example.timetable.data.chronos.AttendanceRecordDao
import com.example.timetable.data.chronos.AuditLog
import com.example.timetable.data.chronos.AuditLogDao
import com.example.timetable.data.chronos.LunchRating
import com.example.timetable.data.chronos.LunchRatingDao
import com.example.timetable.data.chronos.PackingItem
import com.example.timetable.data.chronos.PackingItemDao
import com.example.timetable.data.chronos.PeriodOverride
import com.example.timetable.data.chronos.PeriodOverrideDao
import com.example.timetable.data.chronos.ProposalBatch
import com.example.timetable.data.chronos.ProposalDao
import com.example.timetable.data.chronos.ProposalItem
import com.example.timetable.data.chronos.SchoolCalendarRule
import com.example.timetable.data.chronos.SchoolCalendarRuleDao
import com.example.timetable.data.chronos.TimeBlock
import com.example.timetable.data.chronos.TimeBlockDao
import com.example.timetable.data.chronos.UuidV7

/**
 * Room Database 版本 9（UniNexus × Chronos P2+P3 Batch 1）。
 * 升級只新增欄位與新表，保留既有所有資料表與資料。
 */
@Database(
    entities = [
        Subject::class, TimetableEntry::class, PeriodTime::class,
        Homework::class, HomeworkItem::class, Exam::class, Grade::class,
        ScheduleEvent::class, SelfStudyLog::class, LearningItem::class, FocusSession::class,
        TimeBlock::class, PeriodOverride::class, SchoolCalendarRule::class,
        ProposalBatch::class, ProposalItem::class, AuditLog::class, AgentConnection::class,
        PackingItem::class, LunchRating::class, AttendanceRecord::class
    ],
    version = 10,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun subjectDao(): SubjectDao
    abstract fun timetableDao(): TimetableDao
    abstract fun periodTimeDao(): PeriodTimeDao
    abstract fun homeworkDao(): HomeworkDao
    abstract fun homeworkItemDao(): HomeworkItemDao
    abstract fun examDao(): ExamDao
    abstract fun gradeDao(): GradeDao
    abstract fun scheduleEventDao(): ScheduleEventDao
    abstract fun selfStudyLogDao(): SelfStudyLogDao
    abstract fun learningDao(): LearningDao

    // Chronos Phase 1–3 & v2.0 DAOs
    abstract fun timeBlockDao(): TimeBlockDao
    abstract fun periodOverrideDao(): PeriodOverrideDao
    abstract fun schoolCalendarRuleDao(): SchoolCalendarRuleDao
    abstract fun proposalDao(): ProposalDao
    abstract fun auditLogDao(): AuditLogDao
    abstract fun agentConnectionDao(): AgentConnectionDao
    abstract fun packingItemDao(): PackingItemDao
    abstract fun lunchRatingDao(): LunchRatingDao
    abstract fun attendanceRecordDao(): AttendanceRecordDao

    companion object {
        @Volatile private var INSTANCE: AppDatabase? = null

        val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `homeworks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `subjectId` INTEGER NOT NULL, `title` TEXT NOT NULL, `type` TEXT NOT NULL, `estimatedMinutes` INTEGER, `dueAt` INTEGER NOT NULL, `isDone` INTEGER NOT NULL, `remindTwoDaysBefore` INTEGER NOT NULL, `remindDayBefore` INTEGER NOT NULL, `remindOnDay` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`subjectId`) REFERENCES `subjects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_homeworks_subjectId` ON `homeworks` (`subjectId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_homeworks_dueAt` ON `homeworks` (`dueAt`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `homework_items` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `homeworkId` INTEGER NOT NULL, `content` TEXT NOT NULL, `isDone` INTEGER NOT NULL, FOREIGN KEY(`homeworkId`) REFERENCES `homeworks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_homework_items_homeworkId` ON `homework_items` (`homeworkId`)")
            }
        }

        val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `exams` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `subjectId` INTEGER NOT NULL, `title` TEXT NOT NULL, `type` TEXT NOT NULL, `scope` TEXT, `examAt` INTEGER NOT NULL, `score` INTEGER, `fullScore` INTEGER, `isDone` INTEGER NOT NULL, `classDay` INTEGER, `classPeriod` INTEGER, `classDate` INTEGER, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`subjectId`) REFERENCES `subjects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_exams_subjectId` ON `exams` (`subjectId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_exams_examAt` ON `exams` (`examAt`)")
                db.execSQL("ALTER TABLE `homeworks` ADD COLUMN `classDay` INTEGER")
                db.execSQL("ALTER TABLE `homeworks` ADD COLUMN `classPeriod` INTEGER")
                db.execSQL("ALTER TABLE `homeworks` ADD COLUMN `classDate` INTEGER")
            }
        }

        val MIGRATION_3_4 = object : androidx.room.migration.Migration(3, 4) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `exams` ADD COLUMN `remindDaysBefore` INTEGER NOT NULL DEFAULT 3")
                db.execSQL("CREATE TABLE IF NOT EXISTS `grades` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `examId` INTEGER NOT NULL, `score` REAL NOT NULL, `fullScore` REAL NOT NULL, `rank` INTEGER, `classAvg` REAL, `note` TEXT, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`examId`) REFERENCES `exams`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_grades_examId` ON `grades` (`examId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `schedule_events` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `date` INTEGER NOT NULL, `period` INTEGER NOT NULL, `title` TEXT NOT NULL, `type` TEXT NOT NULL, `note` TEXT, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_schedule_events_date_period` ON `schedule_events` (`date`, `period`)")
            }
        }

        val MIGRATION_4_5 = object : androidx.room.migration.Migration(4, 5) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `subjects` ADD COLUMN `classroom` TEXT")
                db.execSQL("UPDATE `subjects` SET `classroom`='圖書館電腦教室B' WHERE `name`='資訊科技'")
                db.execSQL("UPDATE `subjects` SET `classroom`='科學館實驗室' WHERE `name` IN ('化學','動手做科學')")
                db.execSQL("UPDATE `subjects` SET `classroom`='科學館' WHERE `name`='地球科學'")
                db.execSQL("UPDATE `subjects` SET `classroom`='活動中心／操場' WHERE `name`='體育Ⅰ'")
                db.execSQL("UPDATE `subjects` SET `classroom`='美術教室' WHERE `name`='美術Ⅰ'")
                db.execSQL("UPDATE `subjects` SET `classroom`='本班教室' WHERE `classroom` IS NULL")
                db.execSQL("CREATE TABLE IF NOT EXISTS `self_study_logs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `date` TEXT NOT NULL, `period` INTEGER NOT NULL, `content` TEXT NOT NULL, `reflection` TEXT, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_self_study_logs_date_period` ON `self_study_logs` (`date`, `period`)")
            }
        }

        val MIGRATION_5_6 = object : androidx.room.migration.Migration(5, 6) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `learning_items` (`id` TEXT NOT NULL, `kind` TEXT NOT NULL, `title` TEXT NOT NULL, `detail` TEXT NOT NULL, `subject` TEXT NOT NULL, `targetDate` TEXT NOT NULL, `total` INTEGER NOT NULL, `progress` INTEGER NOT NULL, `done` INTEGER NOT NULL, `checkedDates` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `focus_sessions` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `remainingMs` INTEGER NOT NULL, `startedAt` INTEGER NOT NULL, `state` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
            }
        }

        val MIGRATION_6_7 = object : androidx.room.migration.Migration(6, 7) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `learning_items` ADD COLUMN `tasks` TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE `learning_items` ADD COLUMN `photoBase64` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `focus_sessions` ADD COLUMN `planId` TEXT NOT NULL DEFAULT ''")
            }
        }

        /**
         * Runbook #01, #02, #04 compliant MIGRATION_7_8:
         * - 3-step remote_uuid migration (ADD COLUMN -> Kotlin Cursor backfill UUIDv7 -> CREATE UNIQUE INDEX)
         * - INSERT OR IGNORE period 0 (早自習) & 99 (午休)
         * - timetable_entries.is_calendar_driven (Wed periods 5 & 6 = 1)
         * - 7 new Chronos core tables
         */
        val MIGRATION_7_8 = object : androidx.room.migration.Migration(7, 8) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                val syncedTables = listOf(
                    "subjects", "homeworks", "exams", "grades", "schedule_events", "self_study_logs"
                )
                for (table in syncedTables) {
                    // Step 1: ADD COLUMN without UNIQUE/NOT NULL (SQLite forbids ADD COLUMN ... UNIQUE)
                    db.execSQL("ALTER TABLE `$table` ADD COLUMN `remote_uuid` TEXT")
                    db.execSQL("ALTER TABLE `$table` ADD COLUMN `sync_version` INTEGER NOT NULL DEFAULT 1")
                    db.execSQL("ALTER TABLE `$table` ADD COLUMN `updated_at` INTEGER NOT NULL DEFAULT 0")
                    db.execSQL("ALTER TABLE `$table` ADD COLUMN `deleted_at` INTEGER")

                    // Step 2: Backfill UUIDv7 for every existing row via Cursor
                    val ids = mutableListOf<Long>()
                    db.query("SELECT `id` FROM `$table` WHERE `remote_uuid` IS NULL").use { cursor ->
                        while (cursor.moveToNext()) {
                            ids.add(cursor.getLong(0))
                        }
                    }
                    val now = System.currentTimeMillis()
                    for (id in ids) {
                        val uuid = UuidV7.generate(now)
                        db.execSQL(
                            "UPDATE `$table` SET `remote_uuid` = ?, `updated_at` = ? WHERE `id` = ?",
                            arrayOf<Any>(uuid, now, id)
                        )
                    }

                    // Step 3: Enforce uniqueness with a UNIQUE INDEX
                    db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `idx_${table}_remote_uuid` ON `$table` (`remote_uuid`)")
                }

                // Runbook #01: Ensure period 0 (早自習) and 99 (午休) exist in period_times
                db.execSQL("INSERT OR IGNORE INTO `period_times` (`period`, `startTime`, `endTime`) VALUES (0, '07:50', '08:10')")
                db.execSQL("INSERT OR IGNORE INTO `period_times` (`period`, `startTime`, `endTime`) VALUES (99, '12:00', '13:05')")

                // Calendar-driven flag for Wed periods 5-6
                db.execSQL("ALTER TABLE `timetable_entries` ADD COLUMN `is_calendar_driven` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE `timetable_entries` SET `is_calendar_driven` = 1 WHERE `dayOfWeek` = 3 AND `period` IN (5, 6)")

                // 7 new Chronos core tables
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `time_blocks` (
                        `id` TEXT NOT NULL,
                        `user_id` TEXT NOT NULL DEFAULT 'local',
                        `title` TEXT NOT NULL,
                        `lane` TEXT NOT NULL DEFAULT 'plan',
                        `start_at` INTEGER NOT NULL,
                        `end_at` INTEGER NOT NULL,
                        `tier` INTEGER NOT NULL DEFAULT 2,
                        `is_locked` INTEGER NOT NULL DEFAULT 0,
                        `source` TEXT NOT NULL DEFAULT 'manual',
                        `source_ref` TEXT,
                        `homework_id` INTEGER,
                        `exam_id` INTEGER,
                        `subject_id` INTEGER,
                        `focus_session_id` TEXT,
                        `external_calendar_id` TEXT,
                        `external_id` TEXT,
                        `external_etag` TEXT,
                        `note` TEXT,
                        `color_hex` TEXT,
                        `sync_version` INTEGER NOT NULL DEFAULT 1,
                        `created_at` INTEGER NOT NULL DEFAULT 0,
                        `updated_at` INTEGER NOT NULL DEFAULT 0,
                        `deleted_at` INTEGER,
                        PRIMARY KEY(`id`)
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_time_blocks_range` ON `time_blocks` (`start_at`, `end_at`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_time_blocks_lane_start` ON `time_blocks` (`lane`, `start_at`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_time_blocks_source_ref` ON `time_blocks` (`source_ref`)")

                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `period_overrides` (
                        `id` TEXT NOT NULL,
                        `user_id` TEXT NOT NULL DEFAULT 'local',
                        `date` TEXT NOT NULL,
                        `period` INTEGER NOT NULL,
                        `override_type` TEXT NOT NULL,
                        `leave_subtype` TEXT,
                        `title` TEXT NOT NULL,
                        `location` TEXT,
                        `note` TEXT,
                        `release_to_free_slot` INTEGER NOT NULL DEFAULT 0,
                        `group_id` TEXT,
                        `school_leave_submitted` INTEGER NOT NULL DEFAULT 0,
                        `sync_version` INTEGER NOT NULL DEFAULT 1,
                        `created_at` INTEGER NOT NULL DEFAULT 0,
                        `updated_at` INTEGER NOT NULL DEFAULT 0,
                        `deleted_at` INTEGER,
                        PRIMARY KEY(`id`)
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_period_overrides_date_period` ON `period_overrides` (`date`, `period`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_period_overrides_group_id` ON `period_overrides` (`group_id`)")

                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `school_calendar_rules` (
                        `id` TEXT NOT NULL,
                        `user_id` TEXT NOT NULL DEFAULT 'local',
                        `date` TEXT NOT NULL,
                        `period` INTEGER,
                        `rule_type` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `location` TEXT,
                        `note` TEXT,
                        `override_day_of_week` INTEGER,
                        `early_dismissal_time` TEXT,
                        `sync_version` INTEGER NOT NULL DEFAULT 1,
                        `created_at` INTEGER NOT NULL DEFAULT 0,
                        `updated_at` INTEGER NOT NULL DEFAULT 0,
                        `deleted_at` INTEGER,
                        PRIMARY KEY(`id`)
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_school_calendar_rules_date_period` ON `school_calendar_rules` (`date`, `period`)")

                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `proposal_batches` (
                        `id` TEXT NOT NULL,
                        `user_id` TEXT NOT NULL DEFAULT 'local',
                        `title` TEXT NOT NULL,
                        `reason` TEXT NOT NULL,
                        `source` TEXT NOT NULL DEFAULT 'local_rule',
                        `status` TEXT NOT NULL DEFAULT 'pending',
                        `expires_at` INTEGER NOT NULL,
                        `sync_version` INTEGER NOT NULL DEFAULT 1,
                        `created_at` INTEGER NOT NULL DEFAULT 0,
                        `updated_at` INTEGER NOT NULL DEFAULT 0,
                        `deleted_at` INTEGER,
                        PRIMARY KEY(`id`)
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_proposal_batches_status_expires` ON `proposal_batches` (`status`, `expires_at`)")

                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `proposal_items` (
                        `id` TEXT NOT NULL,
                        `user_id` TEXT NOT NULL DEFAULT 'local',
                        `batch_id` TEXT NOT NULL,
                        `target_block_id` TEXT,
                        `operation` TEXT NOT NULL,
                        `base_version` INTEGER,
                        `before_json` TEXT,
                        `after_json` TEXT,
                        `summary` TEXT NOT NULL,
                        `status` TEXT NOT NULL DEFAULT 'pending',
                        `sync_version` INTEGER NOT NULL DEFAULT 1,
                        `created_at` INTEGER NOT NULL DEFAULT 0,
                        `updated_at` INTEGER NOT NULL DEFAULT 0,
                        `deleted_at` INTEGER,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`batch_id`) REFERENCES `proposal_batches`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_proposal_items_batch_id` ON `proposal_items` (`batch_id`)")

                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `audit_logs` (
                        `id` TEXT NOT NULL,
                        `user_id` TEXT NOT NULL DEFAULT 'local',
                        `batch_id` TEXT,
                        `action` TEXT NOT NULL,
                        `summary` TEXT NOT NULL,
                        `entries_json` TEXT NOT NULL DEFAULT '[]',
                        `undone_at` INTEGER,
                        `sync_version` INTEGER NOT NULL DEFAULT 1,
                        `created_at` INTEGER NOT NULL DEFAULT 0,
                        `updated_at` INTEGER NOT NULL DEFAULT 0,
                        `deleted_at` INTEGER,
                        PRIMARY KEY(`id`)
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_audit_logs_batch_id` ON `audit_logs` (`batch_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_audit_logs_created_at` ON `audit_logs` (`created_at`)")

                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `agent_connections` (
                        `id` TEXT NOT NULL,
                        `user_id` TEXT NOT NULL DEFAULT 'local',
                        `name` TEXT NOT NULL,
                        `provider` TEXT NOT NULL,
                        `scopes_json` TEXT NOT NULL DEFAULT '[]',
                        `status` TEXT NOT NULL DEFAULT 'inactive',
                        `last_seen_at` INTEGER,
                        `sync_version` INTEGER NOT NULL DEFAULT 1,
                        `created_at` INTEGER NOT NULL DEFAULT 0,
                        `updated_at` INTEGER NOT NULL DEFAULT 0,
                        `deleted_at` INTEGER,
                        PRIMARY KEY(`id`)
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_agent_connections_status` ON `agent_connections` (`status`)")
            }
        }

        /** Lossless MIGRATION_8_9: adds packing_items table for daily packing checklist. */
        val MIGRATION_8_9 = object : androidx.room.migration.Migration(8, 9) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `packing_items` (
                        `id` TEXT NOT NULL,
                        `user_id` TEXT NOT NULL DEFAULT 'local',
                        `date` TEXT NOT NULL,
                        `item_key` TEXT NOT NULL,
                        `label` TEXT NOT NULL,
                        `category` TEXT NOT NULL DEFAULT 'constant',
                        `reason` TEXT NOT NULL DEFAULT '',
                        `is_checked` INTEGER NOT NULL DEFAULT 0,
                        `sync_version` INTEGER NOT NULL DEFAULT 1,
                        `created_at` INTEGER NOT NULL DEFAULT 0,
                        `updated_at` INTEGER NOT NULL DEFAULT 0,
                        `deleted_at` INTEGER,
                        PRIMARY KEY(`id`)
                    )"""
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `idx_packing_items_date_key` ON `packing_items` (`date`, `item_key`)")
            }
        }

        /** Lossless MIGRATION_9_10: adds lunch_ratings and attendance_records tables for v2.0. */
        val MIGRATION_9_10 = object : androidx.room.migration.Migration(9, 10) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `lunch_ratings` (
                        `id` TEXT NOT NULL,
                        `user_id` TEXT NOT NULL DEFAULT 'local',
                        `date` TEXT NOT NULL,
                        `stars` INTEGER NOT NULL,
                        `note` TEXT NOT NULL DEFAULT '',
                        `sync_version` INTEGER NOT NULL DEFAULT 1,
                        `created_at` INTEGER NOT NULL DEFAULT 0,
                        `updated_at` INTEGER NOT NULL DEFAULT 0,
                        `deleted_at` INTEGER,
                        PRIMARY KEY(`id`)
                    )"""
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `idx_lunch_ratings_date` ON `lunch_ratings` (`date`)")

                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS `attendance_records` (
                        `id` TEXT NOT NULL,
                        `user_id` TEXT NOT NULL DEFAULT 'local',
                        `date` TEXT NOT NULL,
                        `periods` TEXT NOT NULL DEFAULT '',
                        `leave_type` TEXT NOT NULL,
                        `is_official_leave` INTEGER NOT NULL DEFAULT 0,
                        `reason` TEXT NOT NULL DEFAULT '',
                        `source` TEXT NOT NULL DEFAULT 'pjhs_portal',
                        `sync_version` INTEGER NOT NULL DEFAULT 1,
                        `created_at` INTEGER NOT NULL DEFAULT 0,
                        `updated_at` INTEGER NOT NULL DEFAULT 0,
                        `deleted_at` INTEGER,
                        PRIMARY KEY(`id`)
                    )"""
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `idx_attendance_records_date_periods` ON `attendance_records` (`date`, `periods`)")
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "timetable.db"
                ).addMigrations(
                    MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4,
                    MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7,
                    MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10
                ).build()
                INSTANCE = instance
                instance
            }
        }
    }
}
