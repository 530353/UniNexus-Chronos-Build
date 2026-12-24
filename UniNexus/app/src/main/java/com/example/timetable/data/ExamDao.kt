package com.example.timetable.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ExamDao {
    @Query("SELECT * FROM exams ORDER BY examAt ASC")
    fun observeAll(): Flow<List<Exam>>

    @Query("SELECT * FROM exams ORDER BY examAt ASC")
    suspend fun getAll(): List<Exam>

    @Query("SELECT * FROM exams WHERE isDone = 0 ORDER BY examAt ASC")
    suspend fun getAllUndone(): List<Exam>

    @Query("SELECT * FROM exams WHERE id = :id")
    suspend fun getById(id: Long): Exam?

    @Query("SELECT * FROM exams WHERE classDay = :day AND classPeriod = :period ORDER BY examAt ASC")
    suspend fun getByBinding(day: Int, period: Int): List<Exam>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(exam: Exam): Long

    @Update
    suspend fun update(exam: Exam)

    @Query("UPDATE exams SET isDone = :done WHERE id = :id")
    suspend fun setDone(id: Long, done: Boolean)

    @Query("DELETE FROM exams WHERE id = :id")
    suspend fun deleteById(id: Long)
}
