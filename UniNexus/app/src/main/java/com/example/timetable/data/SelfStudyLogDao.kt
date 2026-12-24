package com.example.timetable.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface SelfStudyLogDao {
    @Query("SELECT * FROM self_study_logs ORDER BY date DESC, period ASC")
    fun observeAll(): Flow<List<SelfStudyLog>>

    @Query("SELECT * FROM self_study_logs ORDER BY date ASC, period ASC")
    suspend fun getAll(): List<SelfStudyLog>

    @Insert
    suspend fun insert(log: SelfStudyLog): Long

    @Update
    suspend fun update(log: SelfStudyLog)

    @Query("DELETE FROM self_study_logs WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM self_study_logs")
    suspend fun clearAll()
}
