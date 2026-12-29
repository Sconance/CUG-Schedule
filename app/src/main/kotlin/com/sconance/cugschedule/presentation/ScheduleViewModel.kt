package com.sconance.cugschedule.presentation

import java.time.LocalDate
import com.sconance.cugschedule.contract.Campus
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sconance.cugschedule.contract.ScheduleRepository
import com.sconance.cugschedule.contract.Term
import com.sconance.cugschedule.contract.WeekSchedule
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface WeekContent {
    data object Loading : WeekContent
    data object NoTerms : WeekContent
    data object Error : WeekContent
    data class Ready(val schedule: WeekSchedule) : WeekContent
}

data class ScheduleUiState(
    val terms: List<Term> = emptyList(),
    val term: Term? = null,
    val week: Int = 1,
    val content: WeekContent = WeekContent.Loading,
    val today: LocalDate = LocalDate.now()
)

sealed interface ScheduleAction {
    data class SelectTerm(val id: String) : ScheduleAction
    data class SelectWeek(val week: Int) : ScheduleAction
    data class SelectCampus(val campus: Campus) : ScheduleAction
    data object Retry : ScheduleAction
}

class ScheduleViewModel(private val repository: ScheduleRepository) : ViewModel() {
    private val current = MutableStateFlow(ScheduleUiState())
    val state = current.asStateFlow()
    private var request: Job? = null

    init { load(current.value) }

    fun dispatch(action: ScheduleAction) {
        val old = current.value
        when (action) {
            is ScheduleAction.SelectTerm -> {
                val term = old.terms.find { it.id == action.id } ?: return
                load(old.copy(term = term, week = 1))
            }
            is ScheduleAction.SelectWeek -> {
                val term = old.term ?: return
                if (action.week in 1..term.weekCount) load(old.copy(week = action.week))
            }
            is ScheduleAction.SelectCampus -> {
                val term = old.term ?: return
                repository.setCampus(term.timetableId, action.campus)
                load(old)
            }
            ScheduleAction.Retry -> load(old)
        }
    }

    fun refreshDate() {
        val today = LocalDate.now()
        if (current.value.today != today) current.value = current.value.copy(today = today)
    }

    private fun load(selection: ScheduleUiState) {
        request?.cancel()
        current.value = selection.copy(content = WeekContent.Loading)
        request = viewModelScope.launch {
            try {
                val terms = selection.terms.ifEmpty { repository.listTerms() }
                ensureActive()
                val term = selection.term ?: terms.firstOrNull()
                if (term == null) {
                    current.value = ScheduleUiState(content = WeekContent.NoTerms)
                    return@launch
                }
                val pending = ScheduleUiState(terms, term, selection.week)
                current.value = pending
                val result = repository.loadWeek(term.id, pending.week)
                ensureActive()
                current.value = current.value.copy(content = WeekContent.Ready(result))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ensureActive()
                current.value = current.value.copy(content = WeekContent.Error)
            }
        }
    }
}
