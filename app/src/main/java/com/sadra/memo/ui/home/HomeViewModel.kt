package com.sadra.memo.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sadra.memo.data.preferences.SettingsRepository
import com.sadra.memo.domain.model.ClassItem
import com.sadra.memo.domain.model.Note
import com.sadra.memo.domain.model.SemesterConfig
import com.sadra.memo.domain.model.Task
import com.sadra.memo.domain.model.balanceOf
import com.sadra.memo.domain.repository.ClassRepository
import com.sadra.memo.domain.repository.FinanceRepository
import com.sadra.memo.domain.repository.NoteRepository
import com.sadra.memo.domain.repository.TaskRepository
import com.sadra.memo.ui.finance.currentMonthRange
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class HomeState(
    val recentNotes: List<Note> = emptyList(),
    val tasks: List<Task> = emptyList(),
    val classes: List<ClassItem> = emptyList(),
    val cancelled: Set<Pair<Long, Long>> = emptySet(),
    val semester: SemesterConfig = SemesterConfig(),
    val hasAccounts: Boolean = false,
    val totalBalance: Long = 0,
    val monthExpense: Long = 0
)

class HomeViewModel(
    noteRepository: NoteRepository,
    taskRepository: TaskRepository,
    classRepository: ClassRepository,
    settings: SettingsRepository,
    financeRepository: FinanceRepository
) : ViewModel() {

    private val base = combine(
        noteRepository.observeNotes(),
        taskRepository.observeAll(),
        classRepository.observeClasses(),
        classRepository.observeCancellations(),
        settings.semesterConfig
    ) { notes, tasks, classes, cancelled, sem ->
        HomeState(
            recentNotes = notes.sortedByDescending { it.updatedAt }.take(3),
            tasks = tasks,
            classes = classes,
            cancelled = cancelled,
            semester = sem
        )
    }

    private val money = combine(
        financeRepository.observeAccounts(),
        financeRepository.observeTransactions()
    ) { accounts, txs ->
        val (start, end) = currentMonthRange()
        Triple(
            accounts.isNotEmpty(),
            accounts.sumOf { balanceOf(it, txs) },
            txs.filter { it.type == 0 && it.dateMillis in start until end }.sumOf { it.amount }
        )
    }

    val state: StateFlow<HomeState> = combine(base, money) { b, m ->
        b.copy(hasAccounts = m.first, totalBalance = m.second, monthExpense = m.third)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HomeState())
}
