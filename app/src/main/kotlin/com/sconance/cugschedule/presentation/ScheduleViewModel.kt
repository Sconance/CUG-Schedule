package com.sconance.cugschedule.presentation

import java.time.LocalDate
import com.sconance.cugschedule.contract.SyncChoice
import com.sconance.cugschedule.contract.ImportState
import com.sconance.cugschedule.contract.ImportError
import com.sconance.cugschedule.contract.ImportTarget
import com.sconance.cugschedule.contract.ScheduleSource
import com.sconance.cugschedule.contract.Campus
import com.sconance.cugschedule.contract.CourseEdit
import com.sconance.cugschedule.contract.CourseResult
import com.sconance.cugschedule.contract.CourseIssue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sconance.cugschedule.contract.ScheduleRepository
import com.sconance.cugschedule.contract.TableEdit
import com.sconance.cugschedule.contract.TableIssue
import com.sconance.cugschedule.contract.TableResult
import com.sconance.cugschedule.contract.TimetableCatalog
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
    val pickedDate: LocalDate? = null,
    val revealWeekend: Boolean = false,
    val courseResult: CourseResult? = null,
    val catalog: TimetableCatalog = TimetableCatalog(),
    val tableResult: TableResult? = null,
    val importState: ImportState? = null
) {
    val activeTableId: String? get() = term?.timetableId
    val currentWeek: Int? get() = term?.weekOn(today)
}

sealed interface ScheduleAction {
    data class PreviewImport(val source: ScheduleSource, val target: ImportTarget) : ScheduleAction
    data class ConfirmImport(val includeConflicts: Boolean = false, val choice: SyncChoice = SyncChoice()) : ScheduleAction
    data object CloseImport : ScheduleAction
    data class SelectTable(val id: String) : ScheduleAction
    data class EditTable(val edit: TableEdit) : ScheduleAction
    data object ClearTableResult : ScheduleAction
    data class SelectTerm(val id: String) : ScheduleAction
    data class JumpDate(val date: LocalDate) : ScheduleAction
    data class PickDate(val date: LocalDate) : ScheduleAction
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
    initialTableId: String? = null,
    restoredWeek: Int? = null,
    restoredPick: LocalDate? = null,
    private val dateNow: () -> LocalDate = { LocalDate.now() }
) : ViewModel() {
    private val current = MutableStateFlow(run {
        val catalog = repository.catalog()
        val table = catalog.tables.firstOrNull { it.id == initialTableId }
            ?: catalog.tables.firstOrNull { it.id == catalog.defaultId }
        val week = restoredWeek?.takeIf { table != null && table.id == initialTableId && it in table.term.browsingWeeks }
        ScheduleUiState(today = dateNow(), catalog = catalog, term = table?.term, week = week ?: 1,
            followingToday = week == null, pickedDate = restoredPick?.takeIf { table?.id == initialTableId })
    })
    val state = current.asStateFlow()
    private var request: Job? = null

    init { load(current.value) }

    private var importing: Job? = null

    private fun runImport(block: suspend () -> ImportState) {
        importing?.cancel()
        importing = viewModelScope.launch {
            val result = try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ImportError) {
                ImportState.Failed(e.message ?: "课表解析失败")
            } catch (_: Exception) {
                ImportState.Failed("无法读取或写入，请检查来源和设备存储")
            }
            ensureActive()
            val next = current.value.copy(importState = result)
            if (result is ImportState.Saved) {
                val catalog = repository.catalog()
                load(next.copy(catalog = catalog, terms = catalog.tables.map { it.term },
                    term = catalog.tables.first { it.id == result.tableId }.term,
                    followingToday = true, courseResult = null, tableResult = null))
            } else current.value = next
        }
    }

    fun dispatch(action: ScheduleAction) {
        val old = current.value
        if (old.tableResult == TableResult.Saving || old.importState == ImportState.Saving) return
        if (old.courseResult == CourseResult.Saving && action !is ScheduleAction.SelectWeek &&
            action != ScheduleAction.GoToToday && action != ScheduleAction.Retry) return
        when (action) {
            is ScheduleAction.PreviewImport -> {
                current.value = old.copy(importState = ImportState.Reading)
                runImport { ImportState.Preview(repository.previewImport(action.source, action.target)) }
            }
            is ScheduleAction.ConfirmImport -> {
                val plan = (old.importState as? ImportState.Preview)?.plan ?: return
                current.value = old.copy(importState = ImportState.Saving)
                runImport {
                    val id = repository.confirmImport(plan, action.includeConflicts, action.choice)
                    ImportState.Saved(id, plan.selected(action.includeConflicts).size, action.choice)
                }
            }
            ScheduleAction.CloseImport -> {
                importing?.cancel()
                current.value = old.copy(importState = null)
            }
            is ScheduleAction.EditTable -> editTable(action.edit)
            ScheduleAction.ClearTableResult -> current.value = old.copy(tableResult = null)
            is ScheduleAction.SelectTable -> {
                val term = old.catalog.tables.find { it.id == action.id }?.term ?: return
                if (term == old.term && old.content is WeekContent.Ready) return
                load(old.copy(term = term, followingToday = true, courseResult = null, tableResult = null))
            }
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
            is ScheduleAction.JumpDate -> {
                val term = old.term ?: return
                val number = term.displayWeek(action.date)
                if (number in term.browsingWeeks) showWeek(old.copy(week = number, followingToday = false,
                    pickedDate = action.date, revealWeekend = action.date.dayOfWeek.value > 5))
            }
            is ScheduleAction.PickDate -> {
                val week = (old.content as? WeekContent.Ready)?.schedule ?: return
                if (action.date in week.days) current.value = old.copy(pickedDate = action.date, revealWeekend = action.date.dayOfWeek.value > 5)
            }
            is ScheduleAction.SelectWeek -> {
                val term = old.term ?: return
                if (action.week in term.browsingWeeks && (action.week != old.week || old.content !is WeekContent.Ready)) {
                    showWeek(old.copy(week = action.week, followingToday = false))
                }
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
            ScheduleAction.GoToToday -> {
                val date = dateNow()
                showWeek(old.copy(followingToday = true, pickedDate = null, revealWeekend = true, today = date, week = old.term?.displayWeek(date) ?: old.week))
            }
            ScheduleAction.Retry -> load(old)
        }
    }

    private fun editTable(edit: TableEdit) {
        current.value = current.value.copy(tableResult = TableResult.Saving)
        viewModelScope.launch {
            val result = try {
                repository.editTable(edit)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                TableResult.Failed(TableIssue.STORAGE)
            }
            val old = current.value
            if (result !is TableResult.Saved) {
                current.value = old.copy(tableResult = result)
                return@launch
            }
            val catalog = repository.catalog()
            val selected = when {
                edit is TableEdit.Create || edit is TableEdit.Copy -> result.id
                catalog.tables.any { it.id == old.activeTableId && !it.archived } -> old.activeTableId
                else -> catalog.defaultId
            }
            val next = old.copy(catalog = catalog, terms = catalog.tables.map { it.term }, tableResult = result)
            if (selected == old.activeTableId && selected != null && edit !is TableEdit.Configure) {
                current.value = next
            } else {
                val term = catalog.tables.find { it.id == selected }?.term
                val sameCalendar = term != null && old.term == term
                val keepWeek = sameCalendar && selected == old.activeTableId
                load(next.copy(term = term, followingToday = if (keepWeek) old.followingToday else true,
                    courseResult = null, today = dateNow()))
            }
        }
    }

    private fun update(term: Term) {
        repository.saveTerm(term)
        val old = current.value
        val terms = old.terms.map { if (it.id == term.id) term else it }
        load(old.copy(terms = terms, term = term, followingToday = true, today = dateNow()))
    }

    internal suspend fun weekForConflictCheck(termId: String, week: Int) = repository.loadWeek(termId, week)

    fun refreshDate() {
        val old = current.value
        val today = dateNow()
        if (today == old.today) return
        val next = old.copy(today = today, revealWeekend = false)
        if (old.followingToday && old.term != null && old.term.displayWeek(today) != old.week) {
            load(next)
        } else current.value = next
    }

    private fun showWeek(next: ScheduleUiState) {
        val snapshot = (next.content as? WeekContent.Ready)?.schedule
        val page = snapshot?.let { repository.projectWeek(it, next.week) }
        if (page == null) load(next)
        else current.value = next.copy(content = WeekContent.Ready(page))
    }

    private fun load(requested: ScheduleUiState) {
        val selection = if (requested.activeTableId == current.value.activeTableId) requested
            else requested.copy(pickedDate = null, revealWeekend = false)
        request?.cancel()
        val target = if (selection.followingToday) selection.term?.displayWeek(selection.today) else null
        current.value = selection.copy(content = WeekContent.Loading, week = target ?: selection.week)
        request = viewModelScope.launch {
            try {
                val terms = selection.terms.ifEmpty { repository.listTerms() }
                ensureActive()
                val catalog = repository.catalog()
                val term = selection.term?.takeIf { selected -> terms.any { it.id == selected.id } }
                    ?: terms.find { it.timetableId == catalog.defaultId } ?: terms.firstOrNull()
                if (term == null) {
                    current.value = ScheduleUiState(content = WeekContent.NoTerms, today = dateNow(),
                        catalog = catalog, tableResult = current.value.tableResult, importState = current.value.importState)
                    return@launch
                }
                val latest = current.value
                val week = if (latest.followingToday) term.displayWeek(latest.today) else latest.week
                val pending = latest.copy(terms = terms, term = term, week = week, catalog = catalog)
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
