package com.sconance.cugschedule

import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.data.DemoScheduleRepository
import com.sconance.cugschedule.presentation.*
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TermTest {
    private val start = LocalDate.of(2026, 12, 30) // Wednesday
    private val term = Term("test", start, 2)

    @Before fun setup() = Dispatchers.setMain(StandardTestDispatcher())
    @After fun cleanup() = Dispatchers.resetMain()

    @Test fun partialWeekAndYearBoundary() {
        assertNull(term.weekOn(start.minusDays(1)))
        assertEquals(1, term.weekOn(start))
        assertEquals(1, term.weekOn(LocalDate.of(2027, 1, 3)))
        assertEquals(2, term.weekOn(LocalDate.of(2027, 1, 4)))
        assertEquals(2, term.weekOn(LocalDate.of(2027, 1, 10)))
        assertNull(term.weekOn(LocalDate.of(2027, 1, 11)))
    }

    @Test fun browsingDoesNotCalibrate() = runTest {
        val repo = DemoScheduleRepository()
        var today = repo.term.startDate.plusDays(6)
        val vm = ScheduleViewModel(repo) { today }
        advanceUntilIdle()
        vm.dispatch(ScheduleAction.SelectWeek(8))
        today = today.plusDays(1)
        vm.refreshDate()
        advanceUntilIdle()
        assertEquals(8, vm.state.value.week)
        assertEquals(2, vm.state.value.currentWeek)
        vm.dispatch(ScheduleAction.GoToToday)
        advanceUntilIdle()
        assertEquals(2, vm.state.value.week)
        assertNull(repo.term.calibratedMonday)
    }

    @Test fun calibrationFollowsMondaysAndRestoresOriginalDates() = runTest {
        var today = LocalDate.of(2026, 10, 4)
        val repo = DemoScheduleRepository()
        val vm = ScheduleViewModel(repo) { today }
        advanceUntilIdle()
        assertEquals(4, vm.state.value.currentWeek)
        vm.dispatch(ScheduleAction.SetCurrentWeek(7))
        advanceUntilIdle()
        val week = (vm.state.value.content as WeekContent.Ready).schedule
        assertTrue(week.isMixed)
        assertEquals(7, week.week)
        assertEquals(LocalDate.of(2026, 9, 28), week.monday)
        today = today.plusDays(1)
        vm.refreshDate()
        advanceUntilIdle()
        assertEquals(8, vm.state.value.currentWeek)
        assertEquals(8, vm.state.value.week)
        vm.dispatch(ScheduleAction.ResetCurrentWeek)
        advanceUntilIdle()
        assertEquals(5, vm.state.value.currentWeek)
    }

    @Test fun editingDatesAndShorteningTerm() = runTest {
        val repo = DemoScheduleRepository()
        val vm = ScheduleViewModel(repo) { start }
        advanceUntilIdle()
        vm.dispatch(ScheduleAction.SetCurrentWeek(10))
        vm.dispatch(ScheduleAction.UpdateTerm(repo.term.startDate, 4))
        advanceUntilIdle()
        assertNull(vm.state.value.currentWeek)
        assertEquals(10, vm.state.value.week)
        vm.dispatch(ScheduleAction.UpdateTerm(start, 2))
        advanceUntilIdle()
        assertNull(repo.term.calibratedMonday)
        assertEquals(1, vm.state.value.currentWeek)
        assertTrue(repo.loadWeek("demo", 1).lessons.isEmpty())
        vm.dispatch(ScheduleAction.SetCurrentWeek(3))
        vm.dispatch(ScheduleAction.UpdateTerm(start, 0))
        assertEquals(2, repo.term.weekCount)
        assertNull(repo.term.calibratedMonday)
    }

    @Test fun recreatedRepositoryReadsSavedAnchor() = runTest {
        val settings = object : TermSettings {
            var saved: Term? = null
            override fun read(default: Term) = saved ?: default
            override fun save(term: Term) { saved = term }
        }
        val first = DemoScheduleRepository(termSettings = settings)
        first.saveTerm(first.term.copy(startDate = start, weekCount = 18).calibrate(start, 6))
        val restored = DemoScheduleRepository(termSettings = settings)
        assertEquals(first.term, restored.term)
        assertEquals(7, restored.term.weekOn(start.plusWeeks(1)))
    }
}
