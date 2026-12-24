package com.example.timetable.ui.subjects

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.timetable.data.AppContainer
import com.example.timetable.data.BackupManager
import com.example.timetable.data.Subject
import com.example.timetable.data.SubjectCategory
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SubjectsViewModel(private val container: AppContainer) : ViewModel() {
    val subjects = container.subjectDao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun updateSubject(subject: Subject) {
        viewModelScope.launch {
            container.subjectDao.update(subject)
            BackupManager.backupNow(container.appContext)
            container.refreshTodayWidget()
        }
    }

    fun addSubject(name: String, credits: Int?, category: SubjectCategory, teacher: String?, color: String, classroom: String?) {
        viewModelScope.launch {
            container.subjectDao.insert(Subject(name = name, credits = credits, category = category, teacher = teacher, color = color, classroom = classroom))
            BackupManager.backupNow(container.appContext)
            container.refreshTodayWidget()
        }
    }
}
