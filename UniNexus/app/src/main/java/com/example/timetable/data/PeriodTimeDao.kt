package com.example.timetable.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PeriodTimeDao {
    @Query("SELECT * FROM period_times ORDER BY period ASC")
    fun observeAll(): Flow<List<PeriodTime>>

    @Query("SELECT * FROM period_times ORDER BY period ASC")
    suspend fun getAll(): List<PeriodTime>

    @Query("SELECT * FROM period_times WHERE period = :period")
    suspend fun getByPeriod(period: Int): PeriodTime?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(times: List<PeriodTime>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(time: PeriodTime)
}
