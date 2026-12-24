package com.example.timetable.data

import androidx.sqlite.db.SupportSQLiteDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Proxy
import java.sql.Connection
import java.sql.DriverManager

/**
 * M3：DB Migration 自動測試。
 * 用真實 SQLite（sqlite-jdbc）依序執行 MIGRATION_1_2 → MIGRATION_2_3，
 * 驗證每步之後既有資料完整保留、新表/新欄位正確建立。
 * （踩過的坑：只能測 SQL 本體，Room 自動生成的 schema 由編譯期保證）
 */
class MigrationTest {

    private lateinit var conn: Connection
    private lateinit var db: SupportSQLiteDatabase

    /** 把 JDBC 包成 SupportSQLiteDatabase（支援 execSQL 參數綁定與 query Cursor 回填 UUIDv7） */
    private fun Connection.asSupportDb(): SupportSQLiteDatabase {
        val c = this
        return Proxy.newProxyInstance(
            javaClass.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java)
        ) { _, method, args ->
            when {
                method.name == "execSQL" && args != null && args.size == 1 && args[0] is String -> {
                    c.createStatement().use { it.execute(args[0] as String) }
                    null
                }
                method.name == "execSQL" && args != null && args.size == 2 && args[0] is String && args[1] is Array<*> -> {
                    val sql = args[0] as String
                    val bindArgs = args[1] as Array<*>
                    c.prepareStatement(sql).use { ps ->
                        bindArgs.forEachIndexed { idx, value -> ps.setObject(idx + 1, value) }
                        ps.executeUpdate()
                    }
                    null
                }
                method.name == "query" && args != null && args.isNotEmpty() && args[0] is String -> {
                    val st = c.createStatement()
                    val rs = st.executeQuery(args[0] as String)
                    Proxy.newProxyInstance(
                        javaClass.classLoader,
                        arrayOf(android.database.Cursor::class.java)
                    ) { _, cm, ca ->
                        when (cm.name) {
                            "moveToNext" -> rs.next()
                            "getLong" -> rs.getLong((ca?.get(0) as Int) + 1)
                            "getString" -> rs.getString((ca?.get(0) as Int) + 1)
                            "getInt" -> rs.getInt((ca?.get(0) as Int) + 1)
                            "close" -> { rs.close(); st.close(); null }
                            else -> when (cm.returnType) {
                                java.lang.Boolean.TYPE -> false
                                java.lang.Integer.TYPE -> 0
                                java.lang.Long.TYPE -> 0L
                                else -> null
                            }
                        }
                    }
                }
                else -> when (method.returnType) {
                    java.lang.Boolean.TYPE -> false
                    java.lang.Integer.TYPE -> 0
                    java.lang.Long.TYPE -> 0L
                    else -> null
                }
            }
        } as SupportSQLiteDatabase
    }

    private fun exec(sql: String) {
        conn.createStatement().use { it.execute(sql) }
    }

    private fun count(table: String): Int {
        conn.createStatement().use { st ->
            st.executeQuery("SELECT COUNT(*) FROM `$table`").use { rs ->
                rs.next()
                return rs.getInt(1)
            }
        }
    }

    private fun tableExists(name: String): Boolean {
        conn.prepareStatement("SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name=?").use { ps ->
            ps.setString(1, name)
            ps.executeQuery().use { rs -> rs.next(); return rs.getInt(1) > 0 }
        }
    }

    private fun columnNames(table: String): List<String> {
        conn.createStatement().use { st ->
            st.executeQuery("PRAGMA table_info(`$table`)").use { rs ->
                val list = mutableListOf<String>()
                while (rs.next()) list.add(rs.getString("name"))
                return list
            }
        }
    }

    @Before
    fun setup() {
        Class.forName("org.sqlite.JDBC")
        conn = DriverManager.getConnection("jdbc:sqlite::memory:")
        db = conn.asSupportDb()
        // ---- 模擬 v1 schema（與 Room v1 實體一致）＋種子資料 ----
        exec("CREATE TABLE `subjects` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `credits` INTEGER, `category` TEXT NOT NULL, `teacher` TEXT, `color` TEXT NOT NULL)")
        exec("CREATE TABLE `timetable_entries` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `dayOfWeek` INTEGER NOT NULL, `period` INTEGER NOT NULL, `subjectId` INTEGER NOT NULL, `isTutoring` INTEGER NOT NULL)")
        exec("CREATE TABLE `period_times` (`period` INTEGER NOT NULL, `startTime` TEXT NOT NULL, `endTime` TEXT NOT NULL, PRIMARY KEY(`period`))")
        exec("INSERT INTO `subjects` (`name`,`credits`,`category`,`teacher`,`color`) VALUES ('數學Ⅰ',4,'REQUIRED','陳露虹','#FFCC80')")
        exec("INSERT INTO `timetable_entries` (`dayOfWeek`,`period`,`subjectId`,`isTutoring`) VALUES (1,5,1,0)")
        exec("INSERT INTO `period_times` VALUES (1,'08:10','09:00')")
    }

    @Test fun t01_migration7to8_backfillsRemoteUuidAndCreatesChronosTables() {
        AppDatabase.MIGRATION_1_2.migrate(db)
        AppDatabase.MIGRATION_2_3.migrate(db)
        AppDatabase.MIGRATION_3_4.migrate(db)
        AppDatabase.MIGRATION_4_5.migrate(db)
        AppDatabase.MIGRATION_5_6.migrate(db)
        AppDatabase.MIGRATION_6_7.migrate(db)
        // Seed a Wednesday period 5 entry to verify is_calendar_driven flag
        exec("INSERT INTO `timetable_entries` (`dayOfWeek`,`period`,`subjectId`,`isTutoring`) VALUES (3,5,1,0)")
        exec("INSERT INTO `timetable_entries` (`dayOfWeek`,`period`,`subjectId`,`isTutoring`) VALUES (3,6,1,0)")

        AppDatabase.MIGRATION_7_8.migrate(db)

        // 1. All 7 new Chronos core tables exist
        listOf(
            "time_blocks", "period_overrides", "school_calendar_rules",
            "proposal_batches", "proposal_items", "audit_logs", "agent_connections"
        ).forEach { assertTrue("Table $it missing", tableExists(it)) }

        // 2. Period 0 (早自習) and 99 (午休) inserted via INSERT OR IGNORE
        conn.createStatement().use { st ->
            st.executeQuery("SELECT `period` FROM `period_times` WHERE `period` IN (0, 99) ORDER BY `period`").use { rs ->
                assertTrue(rs.next()); assertEquals(0, rs.getInt(1))
                assertTrue(rs.next()); assertEquals(99, rs.getInt(1))
            }
        }

        // 3. Existing subject got remote_uuid (UUIDv7) + sync_version + updated_at
        val subjCols = columnNames("subjects")
        assertTrue(subjCols.contains("remote_uuid"))
        assertTrue(subjCols.contains("sync_version"))
        assertTrue(subjCols.contains("updated_at"))
        assertTrue(subjCols.contains("deleted_at"))
        conn.createStatement().use { st ->
            st.executeQuery("SELECT `remote_uuid`, `sync_version` FROM `subjects` WHERE `id` = 1").use { rs ->
                assertTrue(rs.next())
                val uuid = rs.getString(1)
                assertTrue("Expected UUIDv7 string, got $uuid", !uuid.isNullOrBlank() && uuid.length == 36)
                assertEquals(1, rs.getInt(2))
            }
        }

        // 4. Wednesday periods 5 & 6 marked is_calendar_driven = 1, Monday period 5 = 0
        conn.createStatement().use { st ->
            st.executeQuery("SELECT `dayOfWeek`, `period`, `is_calendar_driven` FROM `timetable_entries`").use { rs ->
                while (rs.next()) {
                    val d = rs.getInt(1); val p = rs.getInt(2); val flag = rs.getInt(3)
                    if (d == 3 && p in 5..6) assertEquals(1, flag) else assertEquals(0, flag)
                }
            }
        }
    }

    @Test fun migration8to9_createsPackingItemsTable() {
        AppDatabase.MIGRATION_1_2.migrate(db)
        AppDatabase.MIGRATION_2_3.migrate(db)
        AppDatabase.MIGRATION_3_4.migrate(db)
        AppDatabase.MIGRATION_4_5.migrate(db)
        AppDatabase.MIGRATION_5_6.migrate(db)
        AppDatabase.MIGRATION_6_7.migrate(db)
        AppDatabase.MIGRATION_7_8.migrate(db)
        val subjectsBefore = count("subjects")

        AppDatabase.MIGRATION_8_9.migrate(db)

        assertTrue("packing_items table should exist", tableExists("packing_items"))
        assertEquals(subjectsBefore, count("subjects"))
        val cols = columnNames("packing_items")
        assertTrue(cols.contains("date"))
        assertTrue(cols.contains("item_key"))
        assertTrue(cols.contains("is_checked"))
    }

    @Test fun migration6to7_keepsExistingLearningRecordsAndAddsOptionalFields() {
        AppDatabase.MIGRATION_1_2.migrate(db)
        AppDatabase.MIGRATION_2_3.migrate(db)
        AppDatabase.MIGRATION_3_4.migrate(db)
        AppDatabase.MIGRATION_4_5.migrate(db)
        AppDatabase.MIGRATION_5_6.migrate(db)
        exec("INSERT INTO learning_items VALUES ('p','PLAN','舊計畫','原筆記','數學','2026-10-25',30,0,1,'',1000)")
        exec("INSERT INTO focus_sessions VALUES ('f','原計時',60000,45000,1000,'PAUSED',1000)")
        AppDatabase.MIGRATION_6_7.migrate(db)
        conn.createStatement().use { st ->
            st.executeQuery("SELECT * FROM learning_items WHERE id='p'").use { rs ->
                assertTrue(rs.next()); assertEquals("原筆記", rs.getString("detail"))
                assertEquals(1, rs.getInt("done")); assertEquals("[]", rs.getString("tasks"))
                assertEquals("", rs.getString("photoBase64"))
            }
            st.executeQuery("SELECT * FROM focus_sessions WHERE id='f'").use { rs ->
                assertTrue(rs.next()); assertEquals(45000, rs.getLong("remainingMs"))
                assertEquals("PAUSED", rs.getString("state")); assertEquals("", rs.getString("planId"))
            }
        }
        assertEquals(1, count("subjects"))
        assertEquals(1, count("timetable_entries"))
    }

    @After
    fun teardown() {
        conn.close()
    }

    @Test
    fun migration5to6_onlyAddsLearningTables() {
        AppDatabase.MIGRATION_1_2.migrate(db)
        AppDatabase.MIGRATION_2_3.migrate(db)
        AppDatabase.MIGRATION_3_4.migrate(db)
        AppDatabase.MIGRATION_4_5.migrate(db)
        exec("INSERT INTO exams (id,subjectId,title,type,examAt,isDone,createdAt,remindDaysBefore) VALUES (44,1,'保留考試','QUIZ',123,0,456,8)")
        exec("INSERT INTO grades (examId,score,fullScore,rank,classAvg,note,createdAt) VALUES (44,85.5,100,5,78.25,'完整明細',456)")
        AppDatabase.MIGRATION_5_6.migrate(db)
        assertTrue(tableExists("learning_items"))
        assertTrue(tableExists("focus_sessions"))
        assertEquals(1, count("subjects"))
        assertEquals(1, count("timetable_entries"))
        assertEquals(1, count("grades"))
        conn.createStatement().use { st -> st.executeQuery("SELECT score,rank,classAvg,note FROM grades WHERE examId=44").use {
            assertTrue(it.next()); assertEquals(85.5, it.getDouble(1), 0.0)
            assertEquals(5, it.getInt(2)); assertEquals(78.25, it.getDouble(3), 0.0)
            assertEquals("完整明細", it.getString(4))
        } }
    }

    @Test
    fun migration1to2_keepsData_andCreatesHomeworkTables() {
        AppDatabase.MIGRATION_1_2.migrate(db)

        assertTrue(tableExists("homeworks"))
        assertTrue(tableExists("homework_items"))
        // M1 資料完整保留
        assertEquals(1, count("subjects"))
        assertEquals(1, count("timetable_entries"))
        assertEquals(1, count("period_times"))
        conn.createStatement().use { st ->
            st.executeQuery("SELECT `name`,`credits` FROM `subjects` WHERE `id`=1").use { rs ->
                rs.next()
                assertEquals("數學Ⅰ", rs.getString(1))
                assertEquals(4, rs.getInt(2))
            }
        }
        // 新表可寫入（含外鍵）
        exec("INSERT INTO `homeworks` (`subjectId`,`title`,`type`,`estimatedMinutes`,`dueAt`,`isDone`,`remindTwoDaysBefore`,`remindDayBefore`,`remindOnDay`,`createdAt`) VALUES (1,'習作 Ch.3','ASSIGNMENT',30,1726000000000,0,0,1,1,1725900000000)")
        assertEquals(1, count("homeworks"))
    }

    @Test
    fun migration2to3_keepsAllData_andCreatesExamTableAndBindingColumns() {
        AppDatabase.MIGRATION_1_2.migrate(db)
        exec("INSERT INTO `homeworks` (`subjectId`,`title`,`type`,`estimatedMinutes`,`dueAt`,`isDone`,`remindTwoDaysBefore`,`remindDayBefore`,`remindOnDay`,`createdAt`) VALUES (1,'習作 Ch.3','ASSIGNMENT',30,1726000000000,0,0,1,1,1725900000000)")
        exec("INSERT INTO `homework_items` (`homeworkId`,`content`,`isDone`) VALUES (1,'P.12 練習題',0)")

        AppDatabase.MIGRATION_2_3.migrate(db)

        assertTrue(tableExists("exams"))
        val hwCols = columnNames("homeworks")
        assertTrue(hwCols.contains("classDay"))
        assertTrue(hwCols.contains("classPeriod"))
        assertTrue(hwCols.contains("classDate"))
        // 既有資料完整保留（含 null 綁定欄位）
        assertEquals(1, count("subjects"))
        assertEquals(1, count("timetable_entries"))
        assertEquals(1, count("homeworks"))
        assertEquals(1, count("homework_items"))
        conn.createStatement().use { st ->
            st.executeQuery("SELECT `title`,`classDay` FROM `homeworks` WHERE `id`=1").use { rs ->
                rs.next()
                assertEquals("習作 Ch.3", rs.getString(1))
                rs.getObject(2)
                assertTrue(rs.wasNull())
            }
        }
        // 新 exams 表可寫入
        exec("INSERT INTO `exams` (`subjectId`,`title`,`type`,`scope`,`examAt`,`score`,`fullScore`,`isDone`,`classDay`,`classPeriod`,`classDate`,`createdAt`) VALUES (1,'L3 小考','QUIZ','L3 單字',1726100000000,NULL,100,0,2,7,NULL,1725900000000)")
        assertEquals(1, count("exams"))
    }

    @Test
    fun migration3to4_keepsAllData_andCreatesGradeAndScheduleTables() {
        AppDatabase.MIGRATION_1_2.migrate(db)
        exec("INSERT INTO `homeworks` (`subjectId`,`title`,`type`,`estimatedMinutes`,`dueAt`,`isDone`,`remindTwoDaysBefore`,`remindDayBefore`,`remindOnDay`,`createdAt`) VALUES (1,'習作 Ch.3','ASSIGNMENT',30,1726000000000,0,0,1,1,1725900000000)")
        AppDatabase.MIGRATION_2_3.migrate(db)
        exec("UPDATE `homeworks` SET `classDay`=1, `classPeriod`=5, `classDate`=1725926400000 WHERE `id`=1")
        exec("INSERT INTO `exams` (`subjectId`,`title`,`type`,`scope`,`examAt`,`score`,`fullScore`,`isDone`,`classDay`,`classPeriod`,`classDate`,`createdAt`) VALUES (1,'L3 小考','QUIZ','L3 單字',1726100000000,85,100,1,2,7,NULL,1725900000000)")

        AppDatabase.MIGRATION_3_4.migrate(db)

        assertTrue(tableExists("grades"))
        assertTrue(tableExists("schedule_events"))
        val examCols = columnNames("exams")
        assertTrue(examCols.contains("remindDaysBefore"))
        // 既有資料完整保留＋新欄位預設 3
        assertEquals(1, count("subjects"))
        assertEquals(1, count("homeworks"))
        assertEquals(1, count("exams"))
        conn.createStatement().use { st ->
            st.executeQuery("SELECT `title`,`score`,`remindDaysBefore` FROM `exams` WHERE `id`=1").use { rs ->
                rs.next()
                assertEquals("L3 小考", rs.getString(1))
                assertEquals(85, rs.getInt(2))
                assertEquals(3, rs.getInt(3))
            }
            st.executeQuery("SELECT `title`,`classDay`,`classPeriod` FROM `homeworks` WHERE `id`=1").use { rs ->
                rs.next()
                assertEquals("習作 Ch.3", rs.getString(1))
                assertEquals(1, rs.getInt(2))
                assertEquals(5, rs.getInt(3))
            }
        }
        // 新表可寫入（含外鍵與唯一約束）
        exec("INSERT INTO `grades` (`examId`,`score`,`fullScore`,`rank`,`classAvg`,`note`,`createdAt`) VALUES (1,85.5,100,5,78.25,'加油',1726200000000)")
        assertEquals(1, count("grades"))
        exec("INSERT INTO `schedule_events` (`date`,`period`,`title`,`type`,`note`,`createdAt`) VALUES (1725926400000,0,'公假','LEAVE',NULL,1725900000000)")
        assertEquals(1, count("schedule_events"))
    }

    @Test
    fun migration4to5_keepsAllData_addsClassroom_andCreatesSelfStudyTable() {
        AppDatabase.MIGRATION_1_2.migrate(db)
        exec("INSERT INTO `homeworks` (`subjectId`,`title`,`type`,`estimatedMinutes`,`dueAt`,`isDone`,`remindTwoDaysBefore`,`remindDayBefore`,`remindOnDay`,`createdAt`) VALUES (1,'習作 Ch.3','ASSIGNMENT',30,1726000000000,0,0,1,1,1725900000000)")
        AppDatabase.MIGRATION_2_3.migrate(db)
        exec("INSERT INTO `exams` (`subjectId`,`title`,`type`,`scope`,`examAt`,`score`,`fullScore`,`isDone`,`classDay`,`classPeriod`,`classDate`,`createdAt`) VALUES (1,'L3 小考','QUIZ','L3 單字',1726100000000,85,100,1,2,7,NULL,1725900000000)")
        AppDatabase.MIGRATION_3_4.migrate(db)
        exec("INSERT INTO `grades` (`examId`,`score`,`fullScore`,`rank`,`classAvg`,`note`,`createdAt`) VALUES (1,85.5,100,5,78.25,'加油',1726200000000)")
        exec("INSERT INTO `subjects` (`name`,`credits`,`category`,`teacher`,`color`) VALUES ('化學',2,'REQUIRED','張英傑','#FFCC80')")

        AppDatabase.MIGRATION_4_5.migrate(db)

        assertTrue(tableExists("self_study_logs"))
        assertTrue(columnNames("subjects").contains("classroom"))
        // 既有資料完整保留
        assertEquals(2, count("subjects"))
        assertEquals(1, count("homeworks"))
        assertEquals(1, count("exams"))
        assertEquals(1, count("grades"))
        // classroom 回填：已知科目對應專屬地點，其餘回填本班教室
        conn.createStatement().use { st ->
            st.executeQuery("SELECT `classroom` FROM `subjects` WHERE `name`='化學'").use { rs ->
                rs.next()
                assertEquals("科學館實驗室", rs.getString(1))
            }
            st.executeQuery("SELECT `classroom` FROM `subjects` WHERE `name`='數學Ⅰ'").use { rs ->
                rs.next()
                assertEquals("本班教室", rs.getString(1))
            }
        }
        // 新表可寫入
        exec("INSERT INTO `self_study_logs` (`date`,`period`,`content`,`reflection`,`createdAt`) VALUES ('2026-10-17',5,'閱讀《科學人》','學到新知識',1729100000000)")
        assertEquals(1, count("self_study_logs"))
    }

    @Test
    fun fullMigrationChain1to5_keepsData_andAppliesClassroomMapping() {
        exec("INSERT INTO `subjects` (`name`,`credits`,`category`,`teacher`,`color`) VALUES ('化學',2,'REQUIRED','張英傑','#FFCC80')")

        AppDatabase.MIGRATION_1_2.migrate(db)
        exec("INSERT INTO `homeworks` (`subjectId`,`title`,`type`,`estimatedMinutes`,`dueAt`,`isDone`,`remindTwoDaysBefore`,`remindDayBefore`,`remindOnDay`,`createdAt`) VALUES (1,'習作 Ch.3','ASSIGNMENT',30,1726000000000,0,0,1,1,1725900000000)")
        AppDatabase.MIGRATION_2_3.migrate(db)
        exec("INSERT INTO `exams` (`subjectId`,`title`,`type`,`scope`,`examAt`,`score`,`fullScore`,`isDone`,`classDay`,`classPeriod`,`classDate`,`createdAt`) VALUES (1,'L3 小考','QUIZ','L3 單字',1726100000000,85,100,1,2,7,NULL,1725900000000)")
        AppDatabase.MIGRATION_3_4.migrate(db)
        exec("INSERT INTO `grades` (`examId`,`score`,`fullScore`,`rank`,`classAvg`,`note`,`createdAt`) VALUES (1,85.5,100,5,78.25,'加油',1726200000000)")
        exec("INSERT INTO `schedule_events` (`date`,`period`,`title`,`type`,`note`,`createdAt`) VALUES (1725926400000,0,'公假','LEAVE',NULL,1725900000000)")
        AppDatabase.MIGRATION_4_5.migrate(db)

        // 所有新表皆存在
        listOf("homeworks", "homework_items", "exams", "grades", "schedule_events", "self_study_logs").forEach {
            assertTrue(it, tableExists(it))
        }
        // v1 資料與各階段資料完整保留
        assertEquals(2, count("subjects"))
        assertEquals(1, count("timetable_entries"))
        assertEquals(1, count("period_times"))
        assertEquals(1, count("homeworks"))
        assertEquals(1, count("exams"))
        assertEquals(1, count("grades"))
        assertEquals(1, count("schedule_events"))
        // 教室對應
        conn.createStatement().use { st ->
            st.executeQuery("SELECT `classroom` FROM `subjects` WHERE `name`='化學'").use { rs ->
                rs.next()
                assertEquals("科學館實驗室", rs.getString(1))
            }
            st.executeQuery("SELECT `classroom` FROM `subjects` WHERE `name`='數學Ⅰ'").use { rs ->
                rs.next()
                assertEquals("本班教室", rs.getString(1))
            }
        }
    }
}
