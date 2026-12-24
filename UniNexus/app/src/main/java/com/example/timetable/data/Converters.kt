package com.example.timetable.data

import androidx.room.TypeConverter

class Converters {
    @TypeConverter
    fun fromCategory(value: SubjectCategory): String = value.name

    @TypeConverter
    fun toCategory(value: String): SubjectCategory = SubjectCategory.valueOf(value)

    @TypeConverter
    fun fromHomeworkType(value: HomeworkType): String = value.name

    @TypeConverter
    fun toHomeworkType(value: String): HomeworkType = HomeworkType.valueOf(value)

    @TypeConverter
    fun fromExamType(value: ExamType): String = value.name

    @TypeConverter
    fun toExamType(value: String): ExamType = ExamType.valueOf(value)

    @TypeConverter
    fun fromScheduleType(value: ScheduleType): String = value.name

    @TypeConverter
    fun toScheduleType(value: String): ScheduleType = ScheduleType.valueOf(value)
}
