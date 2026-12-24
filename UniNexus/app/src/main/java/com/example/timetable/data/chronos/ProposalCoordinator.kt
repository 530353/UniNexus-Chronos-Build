package com.example.timetable.data.chronos

import androidx.room.withTransaction
import com.example.timetable.data.AppDatabase

/**
 * Atomic proposal apply, dismiss/expire separation, and conflict-aware PartialUndo coordinator.
 * All multi-step state mutations execute inside a single Room DB transaction.
 */
class ProposalCoordinator(private val db: AppDatabase) {

    sealed class ApplyResult {
        data class Success(val auditLogId: String, val appliedCount: Int) : ApplyResult()
        data class Stale(val message: String = "行程已更新，請重新檢查") : ApplyResult()
        data class Expired(val message: String = "此提案已逾期") : ApplyResult()
        data class NotFound(val message: String = "找不到提案批次") : ApplyResult()
    }

    data class UndoItemPreview(
        val entry: ChronosJson.AuditEntry,
        val currentVersion: Int?,
        val hasConflict: Boolean,
        val conflictReason: String?
    )

    data class UndoPreview(
        val auditLog: AuditLog,
        val items: List<UndoItemPreview>,
        val hasAnyConflict: Boolean
    )

    sealed class UndoResult {
        data class FullUndo(val revertedCount: Int) : UndoResult()
        data class PartialUndo(val revertedCount: Int, val keptNewerCount: Int) : UndoResult()
        data class AlreadyUndone(val message: String = "此變更已撤銷過") : UndoResult()
        data class NotFound(val message: String = "找不到變更紀錄") : UndoResult()
    }

    /** Marks any pending batches past expiresAt as expired (distinct from dismissed). */
    suspend fun expireStaleProposals(now: Long = System.currentTimeMillis()): Int {
        return db.withTransaction {
            val pending = db.proposalDao().getPendingBatches()
            var count = 0
            for (batch in pending) {
                if (batch.expiresAt <= now) {
                    db.proposalDao().updateBatchStatus(batch.id, "expired", now)
                    db.proposalDao().updatePendingItemsStatusByBatch(batch.id, "expired", now)
                    db.auditLogDao().insert(
                        AuditLog(
                            batchId = batch.id,
                            action = "proposal_expired",
                            summary = "提案逾期：${batch.title}",
                            entriesJson = "[]",
                            createdAt = now,
                            updatedAt = now
                        )
                    )
                    count++
                }
            }
            count
        }
    }

    suspend fun dismissBatch(batchId: String, now: Long = System.currentTimeMillis()): Boolean {
        return db.withTransaction {
            val batch = db.proposalDao().getBatchById(batchId) ?: return@withTransaction false
            if (batch.status != "pending") return@withTransaction false
            db.proposalDao().updateBatchStatus(batchId, "dismissed", now)
            db.proposalDao().updatePendingItemsStatusByBatch(batchId, "dismissed", now)
            db.auditLogDao().insert(
                AuditLog(
                    batchId = batchId,
                    action = "proposal_dismissed",
                    summary = "已略過提案：${batch.title}",
                    entriesJson = "[]",
                    createdAt = now,
                    updatedAt = now
                )
            )
            true
        }
    }

    /**
     * Atomically validates version, lock state, and time overlap before applying a proposal batch.
     * Any violation aborts the transaction and returns Stale ("行程已更新，請重新檢查").
     */
    suspend fun applyBatch(
        batchId: String,
        selectedItemIds: Set<String>? = null,
        now: Long = System.currentTimeMillis()
    ): ApplyResult {
        return db.withTransaction {
            val batch = db.proposalDao().getBatchById(batchId) ?: return@withTransaction ApplyResult.NotFound()
            if (batch.status != "pending") {
                return@withTransaction if (batch.status == "expired") ApplyResult.Expired()
                else ApplyResult.Stale("行程已更新，請重新檢查")
            }
            if (batch.expiresAt <= now) {
                db.proposalDao().updateBatchStatus(batchId, "expired", now)
                db.proposalDao().updatePendingItemsStatusByBatch(batchId, "expired", now)
                db.auditLogDao().insert(
                    AuditLog(
                        batchId = batchId,
                        action = "proposal_expired",
                        summary = "提案逾期：${batch.title}",
                        entriesJson = "[]",
                        createdAt = now,
                        updatedAt = now
                    )
                )
                return@withTransaction ApplyResult.Expired()
            }

            val allItems = db.proposalDao().getItemsByBatch(batchId)
            val toApply = allItems.filter { item ->
                item.status == "pending" && (selectedItemIds == null || item.id in selectedItemIds)
            }
            val blockDao = db.timeBlockDao()
            val auditEntries = mutableListOf<ChronosJson.AuditEntry>()

            // Validation phase (before any write)
            for (item in toApply) {
                when (item.operation) {
                    "create" -> {
                        val after = item.afterJson?.let { ChronosJson.timeBlockFromJson(org.json.JSONObject(it)) }
                            ?: return@withTransaction ApplyResult.Stale("提案資料不完整，請重新檢查")
                        val existing = blockDao.getInRangeByLane(after.lane, after.startAt, after.endAt)
                        if (existing.any { it.isLocked || it.id != after.id }) {
                            db.proposalDao().updateBatchStatus(batchId, "stale", now)
                            db.proposalDao().updateItemStatus(item.id, "stale", now)
                            return@withTransaction ApplyResult.Stale("行程已更新，請重新檢查")
                        }
                    }
                    "update", "delete" -> {
                        val targetId = item.targetBlockId
                            ?: return@withTransaction ApplyResult.Stale("行程已更新，請重新檢查")
                        val current = blockDao.getById(targetId)
                        if (current == null || current.deletedAt != null || current.isLocked ||
                            (item.baseVersion != null && current.syncVersion != item.baseVersion)
                        ) {
                            db.proposalDao().updateBatchStatus(batchId, "stale", now)
                            db.proposalDao().updateItemStatus(item.id, "stale", now)
                            return@withTransaction ApplyResult.Stale("行程已更新，請重新檢查")
                        }
                        if (item.operation == "update") {
                            val after = item.afterJson?.let { ChronosJson.timeBlockFromJson(org.json.JSONObject(it)) }
                                ?: return@withTransaction ApplyResult.Stale("提案資料不完整，請重新檢查")
                            val conflicts = blockDao.getInRangeByLane(after.lane, after.startAt, after.endAt)
                                .filter { it.id != current.id }
                            if (conflicts.isNotEmpty()) {
                                db.proposalDao().updateBatchStatus(batchId, "stale", now)
                                db.proposalDao().updateItemStatus(item.id, "stale", now)
                                return@withTransaction ApplyResult.Stale("行程已更新，請重新檢查")
                            }
                        }
                    }
                    else -> Unit // keep_locked, defer_to_tomorrow, skip_today
                }
            }

            // Apply phase
            var appliedCount = 0
            for (item in toApply) {
                when (item.operation) {
                    "create" -> {
                        val after = ChronosJson.timeBlockFromJson(org.json.JSONObject(item.afterJson!!))
                            .copy(syncVersion = 1, updatedAt = now, createdAt = now, deletedAt = null)
                        blockDao.upsert(after)
                        auditEntries.add(
                            ChronosJson.AuditEntry(
                                blockId = after.id,
                                title = after.title,
                                operation = "create",
                                beforeVersion = null,
                                afterVersion = after.syncVersion,
                                beforeJson = null,
                                afterJson = ChronosJson.timeBlockToJson(after).toString()
                            )
                        )
                        appliedCount++
                    }
                    "update" -> {
                        val current = blockDao.getById(item.targetBlockId!!)!!
                        val beforeJson = ChronosJson.timeBlockToJson(current).toString()
                        val after = ChronosJson.timeBlockFromJson(org.json.JSONObject(item.afterJson!!))
                            .copy(
                                id = current.id,
                                syncVersion = current.syncVersion + 1,
                                updatedAt = now,
                                createdAt = current.createdAt
                            )
                        blockDao.upsert(after)
                        auditEntries.add(
                            ChronosJson.AuditEntry(
                                blockId = after.id,
                                title = after.title,
                                operation = "update",
                                beforeVersion = current.syncVersion,
                                afterVersion = after.syncVersion,
                                beforeJson = beforeJson,
                                afterJson = ChronosJson.timeBlockToJson(after).toString()
                            )
                        )
                        appliedCount++
                    }
                    "delete" -> {
                        val current = blockDao.getById(item.targetBlockId!!)!!
                        val beforeJson = ChronosJson.timeBlockToJson(current).toString()
                        val newVersion = current.syncVersion + 1
                        blockDao.softDelete(current.id, now)
                        auditEntries.add(
                            ChronosJson.AuditEntry(
                                blockId = current.id,
                                title = current.title,
                                operation = "delete",
                                beforeVersion = current.syncVersion,
                                afterVersion = newVersion,
                                beforeJson = beforeJson,
                                afterJson = null
                            )
                        )
                        appliedCount++
                    }
                }
                db.proposalDao().updateItemStatus(item.id, "accepted", now)
            }

            // Dismiss any unselected items in partial accept
            val remainingPending = allItems.filter { it.status == "pending" && it.id !in toApply.map { a -> a.id } }
            for (rem in remainingPending) {
                db.proposalDao().updateItemStatus(rem.id, "dismissed", now)
            }

            val finalStatus = if (remainingPending.isEmpty()) "accepted" else "partially_accepted"
            db.proposalDao().updateBatchStatus(batchId, finalStatus, now)

            val logId = UuidV7.generate(now)
            db.auditLogDao().insert(
                AuditLog(
                    id = logId,
                    batchId = batchId,
                    action = "proposal_accepted",
                    summary = "已套用提案：${batch.title}（${appliedCount} 項變更）",
                    entriesJson = ChronosJson.encodeAuditEntries(auditEntries),
                    createdAt = now,
                    updatedAt = now
                )
            )
            ApplyResult.Success(logId, appliedCount)
        }
    }

    /** Runbook #05: preview undo impacts by checking current.syncVersion == entry.afterVersion. */
    suspend fun previewUndo(auditLogId: String): UndoPreview? {
        val log = db.auditLogDao().getById(auditLogId) ?: return null
        val entries = ChronosJson.decodeAuditEntries(log.entriesJson)
        val previews = entries.map { entry ->
            val current = db.timeBlockDao().getById(entry.blockId)
            val conflictReason = when {
                entry.operation == "create" && current != null && current.deletedAt == null &&
                    current.syncVersion != entry.afterVersion ->
                    "套用後曾被手動或後續提案修改（v${entry.afterVersion} → v${current.syncVersion}）"
                entry.operation == "update" && (current == null || current.syncVersion != entry.afterVersion) ->
                    "套用後曾被手動或後續提案修改（v${entry.afterVersion} → v${current?.syncVersion ?: "已刪除"}）"
                entry.operation == "delete" && (current == null || current.syncVersion != entry.afterVersion) ->
                    "套用後狀態已變動（v${entry.afterVersion} → v${current?.syncVersion ?: "無"}）"
                else -> null
            }
            UndoItemPreview(
                entry = entry,
                currentVersion = current?.syncVersion,
                hasConflict = conflictReason != null,
                conflictReason = conflictReason
            )
        }
        return UndoPreview(
            auditLog = log,
            items = previews,
            hasAnyConflict = previews.any { it.hasConflict }
        )
    }

    /**
     * Executes conflict-aware undo. By default, conflicting items (edited after this batch)
     * are KEPT as their newer version (PartialUndo).
     */
    suspend fun executeUndo(
        auditLogId: String,
        forceUndoBlockIds: Set<String> = emptySet(),
        now: Long = System.currentTimeMillis()
    ): UndoResult {
        return db.withTransaction {
            val log = db.auditLogDao().getById(auditLogId) ?: return@withTransaction UndoResult.NotFound()
            if (log.undoneAt != null) return@withTransaction UndoResult.AlreadyUndone()

            val entries = ChronosJson.decodeAuditEntries(log.entriesJson)
            var reverted = 0
            var keptNewer = 0
            val blockDao = db.timeBlockDao()

            for (entry in entries) {
                val current = blockDao.getById(entry.blockId)
                val isConflicted = current != null && entry.afterVersion != null &&
                    current.syncVersion != entry.afterVersion

                if (isConflicted && entry.blockId !in forceUndoBlockIds) {
                    keptNewer++
                    continue
                }

                when (entry.operation) {
                    "create" -> {
                        if (current != null && current.deletedAt == null) {
                            blockDao.softDelete(current.id, now)
                            reverted++
                        }
                    }
                    "update", "delete" -> {
                        val before = entry.beforeJson?.let { ChronosJson.timeBlockFromJson(org.json.JSONObject(it)) }
                        if (before != null) {
                            val restored = before.copy(
                                syncVersion = (current?.syncVersion ?: before.syncVersion) + 1,
                                updatedAt = now,
                                deletedAt = null
                            )
                            blockDao.upsert(restored)
                            reverted++
                        }
                    }
                }
            }

            db.auditLogDao().markUndone(auditLogId, now)
            db.auditLogDao().insert(
                AuditLog(
                    batchId = log.batchId,
                    action = if (keptNewer > 0) "partial_undo" else "batch_undone",
                    summary = if (keptNewer > 0) {
                        "部分撤銷：${log.summary}（已還原 $reverted 項，保留 $keptNewer 項較新編輯）"
                    } else {
                        "已撤銷：${log.summary}（還原 $reverted 項）"
                    },
                    entriesJson = "[]",
                    createdAt = now,
                    updatedAt = now
                )
            )
            if (keptNewer > 0) UndoResult.PartialUndo(reverted, keptNewer)
            else UndoResult.FullUndo(reverted)
        }
    }
}
