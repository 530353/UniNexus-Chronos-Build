package com.example.timetable.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class HomeworkWithItems(
    @androidx.room.Embedded val homework: Homework,
    @androidx.room.Relation(parentColumn = "id", entityColumn = "homeworkId") val items: List<HomeworkItem>
)

@Dao
interface HomeworkDao {
    @Transaction
    @Query("SELECT * FROM homeworks ORDER BY dueAt ASC")
    fun observeAllWithItems(): Flow<List<HomeworkWithItems>>

    @Transaction
    @Query("SELECT * FROM homeworks WHERE id = :id")
    suspend fun getWithItems(id: Long): HomeworkWithItems?

    @Query("SELECT * FROM homeworks WHERE isDone = 0 ORDER BY dueAt ASC")
    suspend fun getAllUndone(): List<Homework>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(homework: Homework): Long

    @Update
    suspend fun update(homework: Homework)

    @Query("DELETE FROM homeworks WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE homeworks SET isDone = :done WHERE id = :id")
    suspend fun setDone(id: Long, done: Boolean)

    @Transaction
    @Query("SELECT * FROM homeworks WHERE isDone = 0")
    fun observeUndoneWithItems(): Flow<List<HomeworkWithItems>>

    // M3：依課堂綁定查詢
    @Transaction
    @Query("SELECT * FROM homeworks WHERE classDay = :day AND classPeriod = :period ORDER BY dueAt ASC")
    suspend fun getByBinding(day: Int, period: Int): List<HomeworkWithItems>

    @Query("SELECT * FROM homeworks ORDER BY dueAt ASC")
    suspend fun getAllWithDue(): List<Homework>
}

@Dao
interface HomeworkItemDao {
    @Query("SELECT * FROM homework_items WHERE homeworkId = :homeworkId")
    fun observeByHomework(homeworkId: Long): Flow<List<HomeworkItem>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: HomeworkItem): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<HomeworkItem>)

    @Update
    suspend fun update(item: HomeworkItem)

    @Query("DELETE FROM homework_items WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM homework_items WHERE homeworkId = :homeworkId")
    suspend fun deleteByHomework(homeworkId: Long)
}
