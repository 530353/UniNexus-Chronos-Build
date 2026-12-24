package com.example.timetable.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import java.util.UUID

enum class LearningKind(val label: String, val description: String) {
    PLAN("讀書計畫", "目標日期、預計時間與完成進度"),
    MISTAKE("錯題本", "整理題目、解答與錯因"),
    COUNTDOWN("考試倒數", "追蹤多個考試與目標日期"),
    HABIT("每日打卡", "累積習慣與連續學習天數"),
    READING("閱讀清單", "記錄頁數進度與閱讀筆記"),
    CARD("複習卡片", "翻面回想、自評熟悉程度"),
    NOTE("學習筆記", "依科目整理筆記與重點"),
    GOAL("學習目標", "自訂數量目標與累積進度"),
    JOURNAL("每日回顧", "記下收穫、困難與下一步"),
    RESOURCE("資源收藏", "收藏教材網址與備註")
}

@Entity(tableName = "learning_items")
data class LearningItem(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val kind: String,
    val title: String,
    val detail: String = "",
    val subject: String = "",
    val targetDate: String = "",
    val total: Int = 0,
    val progress: Int = 0,
    val done: Boolean = false,
    val checkedDates: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "'[]'") val tasks: String = "[]",
    @ColumnInfo(defaultValue = "''") val photoBase64: String = ""
)

@Entity(tableName = "focus_sessions")
data class FocusSession(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val title: String,
    val durationMs: Long,
    val remainingMs: Long,
    val startedAt: Long,
    val state: String = "RUNNING",
    val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "''") val planId: String = ""
) {
    fun remaining(now: Long): Long = if (state == "RUNNING")
        (remainingMs - (now - startedAt).coerceAtLeast(0)).coerceAtLeast(0) else remainingMs
}

object LearningProgress {
    fun dates(item: LearningItem): Set<String> = item.checkedDates.lines().filter { it.isNotBlank() }.toSet()
    fun toggleToday(item: LearningItem, today: LocalDate): LearningItem {
        val dates = dates(item).toMutableSet()
        if (!dates.add(today.toString())) dates.remove(today.toString())
        return item.copy(checkedDates = dates.sorted().joinToString("\n"))
    }
    fun streak(item: LearningItem, today: LocalDate): Int {
        val dates = dates(item)
        var day = if (today.toString() in dates) today else today.minusDays(1)
        var count = 0
        while (day.toString() in dates) { count++; day = day.minusDays(1) }
        return count
    }
    fun validate(item: LearningItem) {
        val kind = LearningKind.valueOf(item.kind)
        require(item.id.isNotBlank() && item.title.isNotBlank())
        require(item.total >= 0 && item.progress >= 0)
        if (kind in listOf(LearningKind.READING, LearningKind.GOAL)) require(item.total > 0 && item.progress <= item.total)
        if (kind == LearningKind.RESOURCE) {
            val uri = java.net.URI(item.subject)
            require(uri.scheme in listOf("http", "https") && !uri.host.isNullOrBlank())
        }
        if (kind == LearningKind.PLAN) require(item.total in 1..1440)
        if (kind in listOf(LearningKind.COUNTDOWN, LearningKind.JOURNAL)) require(item.targetDate.isNotBlank())
        if (item.targetDate.isNotBlank()) LocalDate.parse(item.targetDate)
        dates(item).forEach { LocalDate.parse(it) }
        val tasks = PlanChecklist.decode(item.tasks)
        require(tasks.isEmpty() || kind == LearningKind.PLAN)
        require(item.photoBase64.isEmpty() || kind == LearningKind.MISTAKE)
        if (item.photoBase64.isNotEmpty()) {
            require(item.photoBase64.length <= 350000)
            val bytes = java.util.Base64.getDecoder().decode(item.photoBase64)
            require(bytes.size >= 4 && bytes[0] == 0xff.toByte() && bytes[1] == 0xd8.toByte() &&
                bytes[bytes.lastIndex - 1] == 0xff.toByte() && bytes.last() == 0xd9.toByte())
        }
    }
}

@Dao
abstract class LearningDao {
    @Query("SELECT * FROM learning_items ORDER BY done ASC, createdAt DESC")
    abstract fun observeItems(): Flow<List<LearningItem>>
    @Query("SELECT * FROM learning_items ORDER BY createdAt DESC")
    abstract suspend fun getItems(): List<LearningItem>
    @Upsert abstract suspend fun save(item: LearningItem)
    @Query("DELETE FROM learning_items WHERE id = :id") abstract suspend fun delete(id: String)
    @Query("SELECT * FROM focus_sessions ORDER BY createdAt DESC")
    abstract fun observeSessions(): Flow<List<FocusSession>>
    @Query("SELECT * FROM focus_sessions ORDER BY createdAt DESC")
    abstract suspend fun getSessions(): List<FocusSession>
    @Insert abstract suspend fun insertSession(session: FocusSession)
    @Upsert abstract suspend fun restoreSession(session: FocusSession)
    @Query("UPDATE focus_sessions SET state = :state, remainingMs = :remaining, startedAt = :now WHERE id = :id AND state = :expected")
    abstract suspend fun transition(id: String, expected: String, state: String, remaining: Long, now: Long): Int

    @Transaction
    open suspend fun start(title: String, minutes: Int, now: Long = System.currentTimeMillis(), planId: String = "") {
        require(minutes in 1..180)
        settle(now)
        check(getSessions().none { it.state == "RUNNING" || it.state == "PAUSED" }) { "請先結束目前的計時" }
        val plan = if (planId.isBlank()) null else getItems().firstOrNull { it.id == planId && it.kind == "PLAN" }
        require(planId.isBlank() || plan != null) { "讀書計畫已不存在，請重新選擇" }
        insertSession(FocusSession(title = title.ifBlank { "專注學習" }, durationMs = minutes * 60000L,
            remainingMs = minutes * 60000L, startedAt = now, planId = planId))
    }

    @Transaction
    open suspend fun settle(now: Long = System.currentTimeMillis()): Boolean {
        var changed = false
        getSessions().filter { it.state == "RUNNING" && it.remaining(now) == 0L }.forEach {
            changed = transition(it.id, "RUNNING", "COMPLETED", 0, now) > 0 || changed
        }
        return changed
    }

    @Transaction
    open suspend fun control(id: String, action: String, now: Long = System.currentTimeMillis()) {
        settle(now)
        val current = getSessions().firstOrNull { it.id == id } ?: return
        when {
            action == "PAUSE" && current.state == "RUNNING" -> transition(id, "RUNNING", "PAUSED", current.remaining(now), now)
            action == "RESUME" && current.state == "PAUSED" -> transition(id, "PAUSED", "RUNNING", current.remainingMs, now)
            action == "CANCEL" && current.state in listOf("RUNNING", "PAUSED") -> transition(id, current.state, "CANCELLED", current.remaining(now), now)
        }
    }
}
