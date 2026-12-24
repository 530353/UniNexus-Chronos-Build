package com.example.timetable.ui.homework

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.timetable.data.AppContainer
import com.example.timetable.data.BackupManager
import com.example.timetable.data.Exam
import com.example.timetable.data.ExamType
import com.example.timetable.data.Grade
import com.example.timetable.data.Homework
import com.example.timetable.data.HomeworkItem
import com.example.timetable.data.HomeworkType
import com.example.timetable.data.HomeworkWithItems
import com.example.timetable.data.ScheduleEvent
import com.example.timetable.data.ScheduleType
import com.example.timetable.notification.AlarmScheduler
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar

class HomeworkViewModel(private val container: AppContainer, private val appContext: Context) : ViewModel() {
    val homeworks = container.homeworkDao.observeAllWithItems().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val subjects = container.subjectDao.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val exams = container.examDao.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val grades = container.gradeDao.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val events = container.scheduleEventDao.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val settings = container.preferencesManager.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), com.example.timetable.data.AppSettings())

    // 未完成總預估時間
    val totalMinutes = combine(homeworks, subjects) { list, _ ->
        list.filter { !it.homework.isDone }.mapNotNull { it.homework.estimatedMinutes }.sum()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    /** M3：本週完成率（-1 表示本週還沒有作業） */
    val weeklyRate = combine(homeworks, settings) { list, s ->
        val start = weekStartMillis(s.weekStart)
        val end = start + 7 * 86400000L
        val inWeek = list.filter { it.homework.dueAt in start until end }
        if (inWeek.isEmpty()) -1f else inWeek.count { it.homework.isDone }.toFloat() / inWeek.size
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), -1f)

    private fun weekStartMillis(weekStart: Int): Long {
        // weekStart: 1=週一..7=週日；回傳最近一個該星期的 00:00
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        val targetCalDay = when (weekStart) {
            1 -> Calendar.MONDAY; 2 -> Calendar.TUESDAY; 3 -> Calendar.WEDNESDAY
            4 -> Calendar.THURSDAY; 5 -> Calendar.FRIDAY; 6 -> Calendar.SATURDAY
            else -> Calendar.SUNDAY
        }
        while (cal.get(Calendar.DAY_OF_WEEK) != targetCalDay) cal.add(Calendar.DAY_OF_YEAR, -1)
        return cal.timeInMillis
    }

    private var lastDeleted: HomeworkWithItems? = null

    private suspend fun persistAndRefreshWidget() {
        BackupManager.backupNow(appContext)
        container.refreshTodayWidget()
    }

    fun setDone(id: Long, done: Boolean) {
        viewModelScope.launch {
            container.homeworkDao.setDone(id, done)
            val withItems = container.homeworkDao.getWithItems(id)
            if (done) {
                withItems?.items?.forEach { container.homeworkItemDao.update(it.copy(isDone = true)) }
                AlarmScheduler.cancelForHomework(appContext, id)
            } else {
                withItems?.let { AlarmScheduler.scheduleForHomework(appContext, it.homework.copy(isDone = false)) }
            }
            persistAndRefreshWidget()
        }
    }

    fun deleteWithUndo(hw: HomeworkWithItems) {
        lastDeleted = hw
        viewModelScope.launch {
            container.homeworkDao.deleteById(hw.homework.id)
            AlarmScheduler.cancelForHomework(appContext, hw.homework.id)
            persistAndRefreshWidget()
        }
    }

    fun undoDelete() {
        val hw = lastDeleted ?: return
        lastDeleted = null
        viewModelScope.launch {
            val newId = container.homeworkDao.insert(hw.homework.copy(id = 0))
            hw.items.forEach { container.homeworkItemDao.insert(it.copy(id = 0, homeworkId = newId)) }
            val inserted = container.homeworkDao.getWithItems(newId)
            inserted?.let { AlarmScheduler.scheduleForHomework(appContext, it.homework) }
            persistAndRefreshWidget()
        }
    }

    fun toggleSubItem(item: HomeworkItem) {
        viewModelScope.launch {
            container.homeworkItemDao.update(item.copy(isDone = !item.isDone))
            persistAndRefreshWidget()
        }
    }
    fun updateSubItem(item: HomeworkItem) { viewModelScope.launch { container.homeworkItemDao.update(item); persistAndRefreshWidget() } }
    fun deleteSubItem(id: Long) { viewModelScope.launch { container.homeworkItemDao.deleteById(id); persistAndRefreshWidget() } }
    fun addSubItem(homeworkId: Long, content: String) {
        if (content.isBlank()) return
        viewModelScope.launch { container.homeworkItemDao.insert(HomeworkItem(homeworkId = homeworkId, content = content.trim())); persistAndRefreshWidget() }
    }

    fun addHomework(
        subjectId: Long, title: String, type: HomeworkType, estimatedMinutes: Int?,
        dueAt: Long, remindTwo: Boolean, remindDayBefore: Boolean, remindOnDay: Boolean,
        subContents: List<String>,
        classDay: Int? = null, classPeriod: Int? = null, classDate: Long? = null
    ) {
        viewModelScope.launch {
            val hw = Homework(subjectId = subjectId, title = title, type = type, estimatedMinutes = estimatedMinutes, dueAt = dueAt, remindTwoDaysBefore = remindTwo, remindDayBefore = remindDayBefore, remindOnDay = remindOnDay, classDay = classDay, classPeriod = classPeriod, classDate = classDate)
            val id = container.homeworkDao.insert(hw)
            subContents.filter { it.isNotBlank() }.forEach { container.homeworkItemDao.insert(HomeworkItem(homeworkId = id, content = it)) }
            val inserted = container.homeworkDao.getWithItems(id)
            inserted?.let { AlarmScheduler.scheduleForHomework(appContext, it.homework) }
            persistAndRefreshWidget()
        }
    }

    fun updateHomework(
        original: HomeworkWithItems, subjectId: Long, title: String, type: HomeworkType, estimatedMinutes: Int?,
        dueAt: Long, remindTwo: Boolean, remindDayBefore: Boolean, remindOnDay: Boolean,
        subContents: List<Pair<Long?, String>>
    ) {
        viewModelScope.launch {
            container.homeworkDao.update(original.homework.copy(subjectId = subjectId, title = title, type = type, estimatedMinutes = estimatedMinutes, dueAt = dueAt, remindTwoDaysBefore = remindTwo, remindDayBefore = remindDayBefore, remindOnDay = remindOnDay))
            container.homeworkItemDao.deleteByHomework(original.homework.id)
            subContents.filter { it.second.isNotBlank() }.forEach { container.homeworkItemDao.insert(HomeworkItem(homeworkId = original.homework.id, content = it.second)) }
            val updated = container.homeworkDao.getWithItems(original.homework.id)
            updated?.let {
                AlarmScheduler.cancelForHomework(appContext, it.homework.id)
                if (!it.homework.isDone) AlarmScheduler.scheduleForHomework(appContext, it.homework)
            }
            persistAndRefreshWidget()
        }
    }

    // ---- M3：考試 ----
    fun addExam(subjectId: Long, title: String, type: ExamType, scope: String?, examAt: Long, classDay: Int? = null, classPeriod: Int? = null, classDate: Long? = null, remindDays: Int? = null) {
        viewModelScope.launch {
            val settingsSnap = settings.value
            val id = container.examDao.insert(Exam(subjectId = subjectId, title = title, type = type, scope = scope?.ifBlank { null }, examAt = examAt, score = null, fullScore = null, classDay = classDay, classPeriod = classPeriod, classDate = classDate, remindDaysBefore = remindDays ?: settingsSnap.examAdvanceDays))
            container.examDao.getById(id)?.let { AlarmScheduler.scheduleForExam(appContext, it) }
            persistAndRefreshWidget()
        }
    }

    fun updateExamScore(exam: Exam, score: Int?, fullScore: Int?) {
        viewModelScope.launch {
            container.examDao.update(exam.copy(score = score, fullScore = fullScore))
            persistAndRefreshWidget()
        }
    }

    fun setExamDone(id: Long, done: Boolean) {
        viewModelScope.launch {
            container.examDao.setDone(id, done)
            if (done) AlarmScheduler.cancelForExam(appContext, id)
            else container.examDao.getById(id)?.let { AlarmScheduler.scheduleForExam(appContext, it) }
            persistAndRefreshWidget()
        }
    }

    fun deleteExam(id: Long) {
        viewModelScope.launch {
            container.examDao.deleteById(id)
            AlarmScheduler.cancelForExam(appContext, id)
            persistAndRefreshWidget()
        }
    }

    suspend fun bindingLists(day: Int, period: Int): Pair<List<HomeworkWithItems>, List<Exam>> {
        val hws = container.homeworkDao.getByBinding(day, period)
        val exams = container.examDao.getByBinding(day, period)
        return hws to exams
    }

    suspend fun nextDueForSubject(subjectId: Long): Long = AlarmScheduler.nextClassTime(appContext, subjectId)
    suspend fun nextSession(day: Int, period: Int): Long = AlarmScheduler.nextSessionTime(appContext, day, period)

    // ---- M4：成績 ----
    /** 同步新增考試並回傳 id（成績 dialog 先建考試再登記用） */
    suspend fun createExam(subjectId: Long, title: String, type: ExamType, scope: String?, examAt: Long): Long {
        val settingsSnap = settings.value
        val id = container.examDao.insert(Exam(subjectId = subjectId, title = title, type = type, scope = scope?.ifBlank { null }, examAt = examAt, score = null, fullScore = null, remindDaysBefore = settingsSnap.examAdvanceDays))
        container.examDao.getById(id)?.let { AlarmScheduler.scheduleForExam(appContext, it) }
        persistAndRefreshWidget()
        return id
    }
    /** 登記成績（一場考試一筆，存檔即覆蓋；同時回寫考試列顯示用分數） */
    fun saveGrade(examId: Long, score: Double, fullScore: Double, rank: Int?, classAvg: Double?, note: String?) {
        viewModelScope.launch {
            val existing = container.gradeDao.getByExam(examId)
            if (existing == null) {
                container.gradeDao.insert(Grade(examId = examId, score = score, fullScore = fullScore, rank = rank, classAvg = classAvg, note = note?.ifBlank { null }))
            } else {
                container.gradeDao.update(existing.copy(score = score, fullScore = fullScore, rank = rank, classAvg = classAvg, note = note?.ifBlank { null }))
            }
            container.examDao.getById(examId)?.let { container.examDao.update(it.copy(score = score.toInt(), fullScore = fullScore.toInt())) }
            persistAndRefreshWidget()
        }
    }

    /** 編輯考試基本資料（名稱／類型／日期／範圍）；同步重排提醒。 */
    fun updateExam(exam: Exam) {
        viewModelScope.launch {
            container.examDao.update(exam)
            AlarmScheduler.cancelForExam(appContext, exam.id)
            if (!exam.isDone) AlarmScheduler.scheduleForExam(appContext, exam)
            persistAndRefreshWidget()
        }
    }

    /** 刪除某場考試的成績，並清掉考試列上顯示用的分數。 */
    fun deleteGrade(examId: Long) {
        viewModelScope.launch {
            container.gradeDao.deleteByExam(examId)
            container.examDao.getById(examId)?.let { container.examDao.update(it.copy(score = null, fullScore = null)) }
            persistAndRefreshWidget()
        }
    }

    // ---- M4：時段行程 ----
    fun addEvent(date: Long, period: Int, title: String, type: ScheduleType, note: String?) {
        viewModelScope.launch {
            container.scheduleEventDao.insert(ScheduleEvent(date = date, period = period, title = title.trim(), type = type, note = note?.ifBlank { null }))
            persistAndRefreshWidget()
        }
    }

    fun deleteEvent(id: Long) {
        viewModelScope.launch {
            container.scheduleEventDao.deleteById(id)
            persistAndRefreshWidget()
        }
    }

    /**
     * M4 跨週：給定日期＋科目，回傳該日該科的（星期，節次）；
     * 該日無課回傳 null（純日期提醒）。preferPeriod 優先命中指定節次。
     */
    suspend fun bindingForDate(subjectId: Long, dateMillis: Long, preferPeriod: Int? = null): Pair<Int, Int>? {
        val cal = Calendar.getInstance().apply { timeInMillis = dateMillis }
        val dow = when (cal.get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> 1; Calendar.TUESDAY -> 2; Calendar.WEDNESDAY -> 3
            Calendar.THURSDAY -> 4; Calendar.FRIDAY -> 5; else -> return null
        }
        val dayEntries = container.timetableDao.getAll()
            .filter { it.subjectId == subjectId && it.dayOfWeek == dow }
        if (dayEntries.isEmpty()) return null
        val match = preferPeriod?.let { p -> dayEntries.find { it.period == p } }
            ?: dayEntries.minByOrNull { it.period } ?: return null
        return dow to match.period
    }

    /** M4：該科目未來有課的日期時間（供快速列日期選擇，本週＋下週） */
    suspend fun upcomingSessions(subjectId: Long, count: Int = 4): List<Long> {
        val entries = container.timetableDao.getAll().filter { it.subjectId == subjectId }
        if (entries.isEmpty()) return emptyList()
        val periodTimes = container.periodTimeDao.getAll().associateBy { it.period }
        val now = System.currentTimeMillis()
        val out = mutableListOf<Long>()
        for (offset in 0..21) {
            if (out.size >= count) break
            val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, offset) }
            val dow = when (cal.get(Calendar.DAY_OF_WEEK)) {
                Calendar.MONDAY -> 1; Calendar.TUESDAY -> 2; Calendar.WEDNESDAY -> 3
                Calendar.THURSDAY -> 4; Calendar.FRIDAY -> 5; else -> -1
            }
            if (dow == -1) continue
            val matched = entries.filter { it.dayOfWeek == dow }.minByOrNull { it.period } ?: continue
            val pt = periodTimes[matched.period] ?: continue
            val start = pt.startTime.split(":")
            cal.set(Calendar.HOUR_OF_DAY, start.getOrNull(0)?.toIntOrNull() ?: 8)
            cal.set(Calendar.MINUTE, start.getOrNull(1)?.toIntOrNull() ?: 10)
            cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
            if (cal.timeInMillis < now) continue
            out.add(cal.timeInMillis)
        }
        return out
    }
}
