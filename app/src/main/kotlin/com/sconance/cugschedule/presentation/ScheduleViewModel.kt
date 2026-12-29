package com.sconance.cugschedule.presentation

import java.time.LocalDate
import com.sconance.cugschedule.contract.Campus
import com.sconance.cugschedule.contract.CourseEdit
import com.sconance.cugschedule.contract.CourseResult
import com.sconance.cugschedule.contract.CourseIssue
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
    val today: LocalDate = LocalDate.now(),
    val followingToday: Boolean = true,
    val courseResult: CourseResult? = null
) {
    val currentWeek: Int? get() = term?.weekOn(today)
}

sealed interface ScheduleAction {
    data class SelectTerm(val id: String) : ScheduleAction
    data class SelectWeek(val week: Int) : ScheduleAction
    data class SelectCampus(val campus: Campus) : ScheduleAction
    data class UpdateTerm(val startDate: LocalDate, val weekCount: Int) : ScheduleAction
    data class SetCurrentWeek(val week: Int) : ScheduleAction
    data object ResetCurrentWeek : ScheduleAction
    data object GoToToday : ScheduleAction
    data class EditCourse(val edit: CourseEdit) : ScheduleAction
    data object ClearCourseResult : ScheduleAction
    data object Retry : ScheduleAction
}

class ScheduleViewModel(
    private val repository: ScheduleRepository,
    private val dateNow: () -> LocalDate = { LocalDate.now() }
) : ViewModel() {
    private val current = MutableStateFlow(ScheduleUiState(today = dateNow()))
    val state = current.asStateFlow()
    private var request: Job? = null

    init { load(current.value) }

    fun dispatch(action: ScheduleAction) {
        val old = current.value
        if (old.courseResult == CourseResult.Saving && action !is ScheduleAction.SelectWeek &&
            action != ScheduleAction.GoToToday && action != ScheduleAction.Retry) return
        when (action) {
            is ScheduleAction.EditCourse -> {
                val term = old.term ?: return
                current.value = old.copy(courseResult = CourseResult.Saving)
                viewModelScope.launch {
                    val result = try {
                        repository.editCourse(term.id, action.edit)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        CourseResult.Failed(CourseIssue.STORAGE)
                    }
                    val next = current.value.copy(courseResult = result)
                    if (result is CourseResult.Saved) load(next) else current.value = next
                }
            }
            ScheduleAction.ClearCourseResult -> current.value = old.copy(courseResult = null)
            is ScheduleAction.SelectTerm -> {
                val term = old.terms.find { it.id == action.id } ?: return
                load(old.copy(term = term, followingToday = true, courseResult = null))
            }
            is ScheduleAction.SelectWeek -> {
                val term = old.term ?: return
                if (action.week in 1..term.weekCount) load(old.copy(week = action.week, followingToday = false))
            }
            is ScheduleAction.SelectCampus -> {
                val term = old.term ?: return
                repository.setCampus(term.timetableId, action.campus)
                load(old)
            }
            is ScheduleAction.UpdateTerm -> {
                val term = old.term ?: return
                if (action.weekCount < 1) return
                val keepAnchor = action.startDate == term.startDate
                update(term.copy(
                    startDate = action.startDate,
                    weekCount = action.weekCount,
                    calibratedMonday = if (keepAnchor) term.calibratedMonday else null
                ))
            }
            is ScheduleAction.SetCurrentWeek -> {
                val term = old.term ?: return
                if (action.week !in 1..term.weekCount) return
                update(term.calibrate(dateNow(), action.week))
            }
            ScheduleAction.ResetCurrentWeek -> {
                val term = old.term ?: return
                update(term.copy(calibratedMonday = null))
            }
            ScheduleAction.GoToToday -> load(old.copy(followingToday = true, today = dateNow()))
            ScheduleAction.Retry -> load(old)
        }
    }

    private fun update(term: Term) {
        repository.saveTerm(term)
        val old = current.value
        val terms = old.terms.map { if (it.id == term.id) term else it }
        load(old.copy(terms = terms, term = term, followingToday = true, today = dateNow()))
    }

    fun refreshDate() {
        val old = current.value
        val today = dateNow()
        if (today == old.today) return
        val next = old.copy(today = today)
        if (old.followingToday && old.term != null && old.term.displayWeek(today) != old.week) {
            load(next)
        } else current.value = next
    }

    private fun load(selection: ScheduleUiState) {
        request?.cancel()
        val target = if (selection.followingToday) selection.term?.displayWeek(selection.today) else null
        current.value = selection.copy(content = WeekContent.Loading, week = target ?: selection.week)
        request = viewModelScope.launch {
            try {
                val terms = selection.terms.ifEmpty { repository.listTerms() }
                ensureActive()
                val term = selection.term ?: terms.firstOrNull()
                if (term == null) {
                    current.value = ScheduleUiState(content = WeekContent.NoTerms, today = dateNow())
                    return@launch
                }
                val latest = current.value
                val week = if (latest.followingToday) term.displayWeek(latest.today) else latest.week
                val pending = latest.copy(terms = terms, term = term, week = week)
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
