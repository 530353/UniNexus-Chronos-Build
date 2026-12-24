package com.example.timetable.data.chronos

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * Local rule-based rescheduling engine for Chronos Phase 1 MVP.
 *
 * Rules:
 * - Never moves or overlaps locked blocks (isLocked == true)
 * - Sleep forbidden zone: 23:00–07:00 (Asia/Taipei) cannot be scheduled
 * - Overflow:
 *   - Tier 1–3 with insufficient free slot -> operation = "defer_to_tomorrow"
 *   - Tier 4 (Routine) with insufficient free slot -> operation = "skip_today"
 * - Canonical case: English reading delayed 30 min, 09:00–09:50 Math locked
 *   -> proposes creating 10:00–10:45 Algorithm Practice and 10:45–11:00 Rest Buffer (expires at 11:00)
 */
object RescheduleEngine {
    const val SLEEP_START_HOUR = 23
    const val SLEEP_END_HOUR = 7

    data class TaskToSchedule(
        val id: String? = null,
        val title: String,
        val durationMinutes: Int,
        val tier: Int = 2,
        val homeworkId: Long? = null,
        val baseVersion: Int? = null,
        val beforeJson: String? = null,
        val source: String = "proposal",
        val colorHex: String? = null
    )

    data class GeneratedProposal(
        val batch: ProposalBatch,
        val items: List<ProposalItem>
    )

    /** Returns true if [startAt, endAt) touches the sleep forbidden zone (23:00–07:00 local). */
    fun overlapsSleepZone(
        startAt: Long,
        endAt: Long,
        zone: ZoneId = ChronosJson.TAIPEI_ZONE
    ): Boolean {
        val start = Instant.ofEpochMilli(startAt).atZone(zone)
        val end = Instant.ofEpochMilli(endAt).atZone(zone)
        var day = start.toLocalDate().minusDays(1)
        val lastDay = end.toLocalDate().plusDays(1)
        while (!day.isAfter(lastDay)) {
            val sleepStart = day.atTime(SLEEP_START_HOUR, 0).atZone(zone).toInstant().toEpochMilli()
            val sleepEnd = day.plusDays(1).atTime(SLEEP_END_HOUR, 0).atZone(zone).toInstant().toEpochMilli()
            if (startAt < sleepEnd && endAt > sleepStart) return true
            day = day.plusDays(1)
        }
        return false
    }

    /** Computes sorted free windows [start, end) within the active waking day [07:00, 23:00). */
    fun findFreeWindows(
        date: LocalDate,
        earliestStartMs: Long,
        busyBlocks: List<Pair<Long, Long>>,
        zone: ZoneId = ChronosJson.TAIPEI_ZONE
    ): List<Pair<Long, Long>> {
        val dayWakeStart = date.atTime(SLEEP_END_HOUR, 0).atZone(zone).toInstant().toEpochMilli()
        val daySleepStart = date.atTime(SLEEP_START_HOUR, 0).atZone(zone).toInstant().toEpochMilli()
        val windowStart = maxOf(dayWakeStart, earliestStartMs)
        if (windowStart >= daySleepStart) return emptyList()

        val sortedBusy = busyBlocks
            .map { (s, e) -> maxOf(s, windowStart) to minOf(e, daySleepStart) }
            .filter { (s, e) -> s < e }
            .sortedBy { it.first }

        val merged = mutableListOf<Pair<Long, Long>>()
        for (interval in sortedBusy) {
            if (merged.isEmpty() || interval.first > merged.last().second) {
                merged.add(interval)
            } else {
                val last = merged.removeAt(merged.lastIndex)
                merged.add(last.first to maxOf(last.second, interval.second))
            }
        }

        val free = mutableListOf<Pair<Long, Long>>()
        var cursor = windowStart
        for ((bs, be) in merged) {
            if (cursor < bs) free.add(cursor to bs)
            cursor = maxOf(cursor, be)
        }
        if (cursor < daySleepStart) free.add(cursor to daySleepStart)
        return free
    }

    /**
     * Generates a reschedule proposal batch for tasks displaced by a delay.
     */
    fun generateRescheduleProposal(
        date: LocalDate,
        reason: String,
        earliestStartMs: Long,
        lockedBlocks: List<TimeBlock>,
        existingFlexibleBlocks: List<TimeBlock>,
        tasks: List<TaskToSchedule>,
        expiresAt: Long,
        title: String = "延誤重排提案",
        includeRestBufferAfterMinutes: Int? = null,
        zone: ZoneId = ChronosJson.TAIPEI_ZONE,
        now: Long = System.currentTimeMillis()
    ): GeneratedProposal {
        val batchId = UuidV7.generate(now)
        val busy = (lockedBlocks + existingFlexibleBlocks)
            .filter { it.deletedAt == null && it.lane == "plan" }
            .map { it.startAt to it.endAt }
            .toMutableList()

        val items = mutableListOf<ProposalItem>()

        // Keep locked blocks visible in the proposal summary for transparency
        for (lb in lockedBlocks.filter { it.isLocked && it.startAt >= earliestStartMs }.take(2)) {
            items.add(
                ProposalItem(
                    batchId = batchId,
                    targetBlockId = lb.id,
                    operation = "keep_locked",
                    baseVersion = lb.syncVersion,
                    beforeJson = ChronosJson.timeBlockToJson(lb).toString(),
                    afterJson = ChronosJson.timeBlockToJson(lb).toString(),
                    summary = "保留鎖定：${lb.title}（${formatHm(lb.startAt, zone)}–${formatHm(lb.endAt, zone)}）",
                    status = "pending",
                    createdAt = now,
                    updatedAt = now
                )
            )
        }

        for (task in tasks) {
            val durationMs = task.durationMinutes * 60_000L
            val freeWindows = findFreeWindows(date, earliestStartMs, busy, zone)
            val chosen = freeWindows.firstOrNull { (s, e) -> (e - s) >= durationMs }

            if (chosen == null) {
                val overflowOp = if (task.tier >= 4) "skip_today" else "defer_to_tomorrow"
                val overflowLabel = if (task.tier >= 4) "今日略過（Routine）" else "順延至明日"
                items.add(
                    ProposalItem(
                        batchId = batchId,
                        targetBlockId = task.id,
                        operation = overflowOp,
                        baseVersion = task.baseVersion,
                        beforeJson = task.beforeJson,
                        afterJson = null,
                        summary = "$overflowLabel：${task.title}（${task.durationMinutes} 分鐘，今日空檔不足）",
                        status = "pending",
                        createdAt = now,
                        updatedAt = now
                    )
                )
            } else {
                val startAt = chosen.first
                val endAt = startAt + durationMs
                if (overlapsSleepZone(startAt, endAt, zone)) {
                    val overflowOp = if (task.tier >= 4) "skip_today" else "defer_to_tomorrow"
                    items.add(
                        ProposalItem(
                            batchId = batchId,
                            targetBlockId = task.id,
                            operation = overflowOp,
                            baseVersion = task.baseVersion,
                            beforeJson = task.beforeJson,
                            afterJson = null,
                            summary = "不可排入睡眠禁區（23:00–07:00）：${task.title}",
                            status = "pending",
                            createdAt = now,
                            updatedAt = now
                        )
                    )
                    continue
                }

                val newBlock = TimeBlock(
                    id = task.id ?: UuidV7.generate(now),
                    title = task.title,
                    lane = "plan",
                    startAt = startAt,
                    endAt = endAt,
                    tier = task.tier,
                    isLocked = false,
                    source = task.source,
                    homeworkId = task.homeworkId,
                    colorHex = task.colorHex,
                    syncVersion = (task.baseVersion ?: 0) + 1,
                    createdAt = now,
                    updatedAt = now
                )
                val op = if (task.id == null) "create" else "update"
                items.add(
                    ProposalItem(
                        batchId = batchId,
                        targetBlockId = newBlock.id,
                        operation = op,
                        baseVersion = task.baseVersion,
                        beforeJson = task.beforeJson,
                        afterJson = ChronosJson.timeBlockToJson(newBlock).toString(),
                        summary = "${if (op == "create") "新增" else "移動"}：${task.title}（${formatHm(startAt, zone)}–${formatHm(endAt, zone)}）",
                        status = "pending",
                        createdAt = now,
                        updatedAt = now
                    )
                )
                busy.add(startAt to endAt)

                // Optional rest buffer immediately following the scheduled task
                if (includeRestBufferAfterMinutes != null && includeRestBufferAfterMinutes > 0) {
                    val bufMs = includeRestBufferAfterMinutes * 60_000L
                    val bufEnd = endAt + bufMs
                    val canPlaceBuf = busy.none { (bs, be) -> endAt < be && bufEnd > bs } &&
                        !overlapsSleepZone(endAt, bufEnd, zone)
                    if (canPlaceBuf) {
                        val bufBlock = TimeBlock(
                            id = UuidV7.generate(now),
                            title = "預留休息",
                            lane = "plan",
                            startAt = endAt,
                            endAt = bufEnd,
                            tier = 4,
                            isLocked = false,
                            source = "proposal",
                            colorHex = "#DDE5DF",
                            syncVersion = 1,
                            createdAt = now,
                            updatedAt = now
                        )
                        items.add(
                            ProposalItem(
                                batchId = batchId,
                                targetBlockId = bufBlock.id,
                                operation = "create",
                                baseVersion = null,
                                beforeJson = null,
                                afterJson = ChronosJson.timeBlockToJson(bufBlock).toString(),
                                summary = "新增：預留休息（${formatHm(endAt, zone)}–${formatHm(bufEnd, zone)}）",
                                status = "pending",
                                createdAt = now,
                                updatedAt = now
                            )
                        )
                        busy.add(endAt to bufEnd)
                    }
                }
            }
        }

        val batch = ProposalBatch(
            id = batchId,
            title = title,
            reason = reason,
            source = "local_rule",
            status = "pending",
            expiresAt = expiresAt,
            syncVersion = 1,
            createdAt = now,
            updatedAt = now
        )
        return GeneratedProposal(batch, items)
    }

    /** Convenience builder for the canonical Phase 1 MVP test scenario. */
    fun buildCanonicalDelayScenario(
        date: LocalDate,
        zone: ZoneId = ChronosJson.TAIPEI_ZONE,
        now: Long = date.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
    ): GeneratedProposal {
        val mathLocked = TimeBlock(
            id = "locked_math_${date}",
            title = "高中數學課",
            lane = "plan",
            startAt = date.atTime(9, 0).atZone(zone).toInstant().toEpochMilli(),
            endAt = date.atTime(9, 50).atZone(zone).toInstant().toEpochMilli(),
            tier = 1,
            isLocked = true,
            source = "timetable",
            syncVersion = 1,
            createdAt = now,
            updatedAt = now
        )
        // 10-minute transition buffer after locked math ends (09:50 -> 10:00)
        val transition = TimeBlock(
            id = "transition_${date}",
            title = "下課休息",
            lane = "plan",
            startAt = date.atTime(9, 50).atZone(zone).toInstant().toEpochMilli(),
            endAt = date.atTime(10, 0).atZone(zone).toInstant().toEpochMilli(),
            tier = 1,
            isLocked = true,
            source = "timetable",
            syncVersion = 1,
            createdAt = now,
            updatedAt = now
        )
        val earliest = date.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        val expiresAt = date.atTime(11, 0).atZone(zone).toInstant().toEpochMilli()

        return generateRescheduleProposal(
            date = date,
            reason = "英文閱讀延誤 30 分鐘；09:00–09:50 高中數學課已鎖定",
            earliestStartMs = earliest,
            lockedBlocks = listOf(mathLocked, transition),
            existingFlexibleBlocks = emptyList(),
            tasks = listOf(
                TaskToSchedule(
                    title = "演算法練習",
                    durationMinutes = 45,
                    tier = 2,
                    colorHex = "#2F5D46"
                )
            ),
            expiresAt = expiresAt,
            title = "英文閱讀延誤重排提案",
            includeRestBufferAfterMinutes = 15,
            zone = zone,
            now = now
        )
    }

    fun snapMinutes(minutes: Int, grid: Int = 5): Int {
        val g = if (grid == 10) 10 else 5
        return ((minutes + g / 2) / g) * g
    }

    fun formatHm(epochMs: Long, zone: ZoneId = ChronosJson.TAIPEI_ZONE): String {
        val lt = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalTime()
        return "%02d:%02d".format(lt.hour, lt.minute)
    }
}
