package com.example.timetable.data.chronos

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface TimeBlockDao {
    @Query("SELECT * FROM time_blocks WHERE deleted_at IS NULL AND start_at < :endExclusive AND end_at > :startInclusive ORDER BY start_at ASC")
    fun observeInRange(startInclusive: Long, endExclusive: Long): Flow<List<TimeBlock>>

    @Query("SELECT * FROM time_blocks WHERE deleted_at IS NULL AND start_at < :endExclusive AND end_at > :startInclusive ORDER BY start_at ASC")
    suspend fun getInRange(startInclusive: Long, endExclusive: Long): List<TimeBlock>

    @Query("SELECT * FROM time_blocks WHERE deleted_at IS NULL AND lane = :lane AND start_at < :endExclusive AND end_at > :startInclusive ORDER BY start_at ASC")
    suspend fun getInRangeByLane(lane: String, startInclusive: Long, endExclusive: Long): List<TimeBlock>

    @Query("SELECT * FROM time_blocks WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): TimeBlock?

    @Query("SELECT * FROM time_blocks WHERE focus_session_id = :focusSessionId AND deleted_at IS NULL LIMIT 1")
    suspend fun getByFocusSessionId(focusSessionId: String): TimeBlock?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(block: TimeBlock)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(blocks: List<TimeBlock>)

    @Update
    suspend fun update(block: TimeBlock): Int

    @Query("UPDATE time_blocks SET deleted_at = :deletedAt, updated_at = :deletedAt, sync_version = sync_version + 1 WHERE id = :id")
    suspend fun softDelete(id: String, deletedAt: Long = System.currentTimeMillis())

    @Query("SELECT * FROM time_blocks WHERE deleted_at IS NULL ORDER BY start_at ASC")
    suspend fun getAllActive(): List<TimeBlock>
}

@Dao
interface PeriodOverrideDao {
    @Query("SELECT * FROM period_overrides WHERE date = :date AND deleted_at IS NULL ORDER BY period ASC")
    fun observeByDate(date: String): Flow<List<PeriodOverride>>

    @Query("SELECT * FROM period_overrides WHERE date = :date AND deleted_at IS NULL ORDER BY period ASC")
    suspend fun getByDate(date: String): List<PeriodOverride>

    @Query("SELECT * FROM period_overrides WHERE group_id = :groupId AND deleted_at IS NULL ORDER BY date ASC, period ASC")
    suspend fun getByGroupId(groupId: String): List<PeriodOverride>

    @Query("SELECT * FROM period_overrides WHERE deleted_at IS NULL ORDER BY date ASC, period ASC")
    suspend fun getAllActive(): List<PeriodOverride>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(override: PeriodOverride)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(overrides: List<PeriodOverride>)

    @Query("UPDATE period_overrides SET deleted_at = :deletedAt, updated_at = :deletedAt, sync_version = sync_version + 1 WHERE id = :id")
    suspend fun softDeleteById(id: String, deletedAt: Long = System.currentTimeMillis())

    @Query("UPDATE period_overrides SET deleted_at = :deletedAt, updated_at = :deletedAt, sync_version = sync_version + 1 WHERE group_id = :groupId")
    suspend fun softDeleteByGroupId(groupId: String, deletedAt: Long = System.currentTimeMillis())
}

@Dao
interface SchoolCalendarRuleDao {
    @Query("SELECT * FROM school_calendar_rules WHERE date = :date AND deleted_at IS NULL ORDER BY period ASC")
    fun observeByDate(date: String): Flow<List<SchoolCalendarRule>>

    @Query("SELECT * FROM school_calendar_rules WHERE date = :date AND deleted_at IS NULL ORDER BY period ASC")
    suspend fun getByDate(date: String): List<SchoolCalendarRule>

    @Query("SELECT * FROM school_calendar_rules WHERE deleted_at IS NULL ORDER BY date ASC, period ASC")
    suspend fun getAllActive(): List<SchoolCalendarRule>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: SchoolCalendarRule)

    @Query("UPDATE school_calendar_rules SET deleted_at = :deletedAt, updated_at = :deletedAt, sync_version = sync_version + 1 WHERE id = :id")
    suspend fun softDeleteById(id: String, deletedAt: Long = System.currentTimeMillis())
}

@Dao
interface ProposalDao {
    @Query("SELECT * FROM proposal_batches WHERE deleted_at IS NULL ORDER BY created_at DESC")
    fun observeBatches(): Flow<List<ProposalBatch>>

    @Query("SELECT * FROM proposal_batches WHERE status = 'pending' AND deleted_at IS NULL ORDER BY created_at DESC")
    fun observePendingBatches(): Flow<List<ProposalBatch>>

    @Query("SELECT * FROM proposal_batches WHERE id = :id LIMIT 1")
    suspend fun getBatchById(id: String): ProposalBatch?

    @Query("SELECT * FROM proposal_batches WHERE status = 'pending' AND deleted_at IS NULL")
    suspend fun getPendingBatches(): List<ProposalBatch>

    @Query("SELECT * FROM proposal_items WHERE batch_id = :batchId AND deleted_at IS NULL ORDER BY created_at ASC")
    fun observeItemsByBatch(batchId: String): Flow<List<ProposalItem>>

    @Query("SELECT * FROM proposal_items WHERE batch_id = :batchId AND deleted_at IS NULL ORDER BY created_at ASC")
    suspend fun getItemsByBatch(batchId: String): List<ProposalItem>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBatch(batch: ProposalBatch)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertItems(items: List<ProposalItem>)

    @Query("UPDATE proposal_batches SET status = :status, updated_at = :updatedAt, sync_version = sync_version + 1 WHERE id = :id")
    suspend fun updateBatchStatus(id: String, status: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE proposal_items SET status = :status, updated_at = :updatedAt, sync_version = sync_version + 1 WHERE id = :id")
    suspend fun updateItemStatus(id: String, status: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE proposal_items SET status = :status, updated_at = :updatedAt, sync_version = sync_version + 1 WHERE batch_id = :batchId AND status = 'pending'")
    suspend fun updatePendingItemsStatusByBatch(batchId: String, status: String, updatedAt: Long = System.currentTimeMillis())
}

@Dao
interface AuditLogDao {
    @Query("SELECT * FROM audit_logs WHERE deleted_at IS NULL ORDER BY created_at DESC")
    fun observeAll(): Flow<List<AuditLog>>

    @Query("SELECT * FROM audit_logs WHERE deleted_at IS NULL ORDER BY created_at DESC")
    suspend fun getAll(): List<AuditLog>

    @Query("SELECT * FROM audit_logs WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): AuditLog?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: AuditLog)

    @Query("UPDATE audit_logs SET undone_at = :undoneAt, updated_at = :undoneAt, sync_version = sync_version + 1 WHERE id = :id")
    suspend fun markUndone(id: String, undoneAt: Long = System.currentTimeMillis())
}

@Dao
interface AgentConnectionDao {
    @Query("SELECT * FROM agent_connections WHERE deleted_at IS NULL ORDER BY created_at DESC")
    fun observeAll(): Flow<List<AgentConnection>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(conn: AgentConnection)
}

@Dao
interface PackingItemDao {
    @Query("SELECT * FROM packing_items WHERE date = :date AND deleted_at IS NULL ORDER BY category ASC, label ASC")
    fun observeByDate(date: String): Flow<List<PackingItem>>

    @Query("SELECT * FROM packing_items WHERE date = :date AND deleted_at IS NULL ORDER BY category ASC, label ASC")
    suspend fun getByDate(date: String): List<PackingItem>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: PackingItem)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<PackingItem>)

    @Query("DELETE FROM packing_items WHERE date = :date AND item_key = :itemKey")
    suspend fun deleteByDateAndKey(date: String, itemKey: String)
}

@Dao
interface LunchRatingDao {
    @Query("SELECT * FROM lunch_ratings WHERE deleted_at IS NULL ORDER BY date DESC")
    fun observeAll(): Flow<List<LunchRating>>

    @Query("SELECT * FROM lunch_ratings WHERE deleted_at IS NULL ORDER BY date DESC")
    suspend fun getAllActive(): List<LunchRating>

    @Query("SELECT * FROM lunch_ratings WHERE date = :date AND deleted_at IS NULL LIMIT 1")
    suspend fun getByDate(date: String): LunchRating?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rating: LunchRating)
}

@Dao
interface AttendanceRecordDao {
    @Query("SELECT * FROM attendance_records WHERE deleted_at IS NULL ORDER BY date DESC, periods ASC")
    fun observeAll(): Flow<List<AttendanceRecord>>

    @Query("SELECT * FROM attendance_records WHERE deleted_at IS NULL ORDER BY date DESC, periods ASC")
    suspend fun getAllActive(): List<AttendanceRecord>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(records: List<AttendanceRecord>)

    @Query("DELETE FROM attendance_records WHERE source = 'pjhs_portal'")
    suspend fun clearPortalRecords()
}
