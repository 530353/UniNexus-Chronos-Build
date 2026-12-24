package com.example.timetable.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface GradeDao {
    @Query("SELECT * FROM grades ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<Grade>>

    @Query("SELECT * FROM grades ORDER BY createdAt DESC")
    suspend fun getAll(): List<Grade>

    @Query("SELECT * FROM grades WHERE examId = :examId LIMIT 1")
    suspend fun getByExam(examId: Long): Grade?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(grade: Grade): Long

    @Update
    suspend fun update(grade: Grade)

    @Query("DELETE FROM grades WHERE examId = :examId")
    suspend fun deleteByExam(examId: Long)
}

@Dao
interface ScheduleEventDao {
    @Query("SELECT * FROM schedule_events ORDER BY date ASC, period ASC")
    fun observeAll(): Flow<List<ScheduleEvent>>

    @Query("SELECT * FROM schedule_events WHERE date >= :from ORDER BY date ASC, period ASC")
    suspend fun getUpcoming(from: Long): List<ScheduleEvent>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(event: ScheduleEvent): Long

    @Update
    suspend fun update(event: ScheduleEvent)

    @Query("DELETE FROM schedule_events WHERE id = :id")
    suspend fun deleteById(id: Long)
}
