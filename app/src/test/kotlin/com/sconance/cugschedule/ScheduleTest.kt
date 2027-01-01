package com.sconance.cugschedule

import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.contract.Term
import com.sconance.cugschedule.contract.WeekSchedule
import com.sconance.cugschedule.data.DemoScheduleRepository
import com.sconance.cugschedule.presentation.*
import java.time.DayOfWeek
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ScheduleTest {
    private val demo = DemoScheduleRepository()

    @Before fun setup() = Dispatchers.setMain(StandardTestDispatcher())
    @After fun cleanup() = Dispatchers.resetMain()

    @Test fun demoCoversConflictSundayAndEmptyWeek() = runTest {
        val first = demo.loadWeek("demo", 1)
        assertEquals(2, first.lessons.count {
            it.date == first.monday && 2 in it.firstPeriod..it.lastPeriod
        })
        assertEquals(DayOfWeek.SUNDAY, demo.loadWeek("demo", 2).lessons.single().date.dayOfWeek)
        assertTrue(demo.loadWeek("demo", 17).lessons.isEmpty())
    }

    @Test fun noTermIsDifferentFromEmptyWeek() = runTest {
        val model = ScheduleViewModel(object : ScheduleRepository by demo {
            override suspend fun listTerms() = emptyList<Term>()
        })
        advanceUntilIdle()
        assertEquals(WeekContent.NoTerms, model.state.value.content)
    }

    @Test fun naturalWeeksKeepTeachingBoundariesAndFollowToday() = runTest {
        val term = demo.term
        var today = term.firstMonday.minusDays(1)
        val model = ScheduleViewModel(demo) { today }
        advanceUntilIdle()
        fun page() = (model.state.value.content as WeekContent.Ready).schedule
        assertEquals(0, page().week)
        assertTrue(today in page().days)
        assertNull(model.state.value.currentWeek)
        assertTrue(page().lessons.isEmpty())
        assertEquals(-1, term.displayWeek(today.minusWeeks(1)))
        model.dispatch(ScheduleAction.SelectWeek(1))
        assertTrue(page().lessons.isNotEmpty())
        model.dispatch(ScheduleAction.SelectWeek(term.weekCount + 1))
        assertEquals(term.endsOn.plusDays(1), page().monday)
        assertTrue(page().lessons.isEmpty())
        assertEquals(demo.loadWeek(term.id, term.weekCount + 1), page())
        today = term.endsOn.plusDays(8)
        model.dispatch(ScheduleAction.GoToToday)
        assertEquals(term.weekCount + 2, page().week)
        assertTrue(today in page().days)
        assertNull(term.weekOn(today))
    }

    @Test fun jumpToWeekendAcrossWeeks() = runTest {
        val model = ScheduleViewModel(demo) { demo.term.firstMonday }
        advanceUntilIdle()
        val sunday = demo.term.firstMonday.plusDays(13)
        model.dispatch(ScheduleAction.JumpDate(sunday))
        advanceUntilIdle()
        assertEquals(sunday, model.state.value.pickedDate)
        assertEquals(true, model.state.value.revealWeekend)
        assertEquals(2, model.state.value.week)
        model.dispatch(ScheduleAction.GoToToday)
        assertNull(model.state.value.pickedDate)
    }

    @Test fun pickedDateSurvivesPageChangesUntilTodayOrSwitchingTables() = runTest {
        val model = ScheduleViewModel(demo) { demo.term.firstMonday }
        advanceUntilIdle()
        val selected = demo.term.firstMonday.plusDays(3)
        model.dispatch(ScheduleAction.PickDate(selected))
        model.dispatch(ScheduleAction.SelectWeek(2))
        model.dispatch(ScheduleAction.Retry)
        advanceUntilIdle()
        assertEquals(selected, model.state.value.pickedDate)
        model.dispatch(ScheduleAction.SelectWeek(1))
        assertEquals(selected, model.state.value.pickedDate)
        model.dispatch(ScheduleAction.GoToToday)
        assertNull(model.state.value.pickedDate)
        model.dispatch(ScheduleAction.PickDate(selected))
        model.dispatch(ScheduleAction.EditTable(TableEdit.Copy("demo", "副本")))
        advanceUntilIdle()
        assertNotEquals("demo", model.state.value.activeTableId)
        assertNull(model.state.value.pickedDate)
    }

    @Test fun ignoresInvalidSelections() = runTest {
        val model = ScheduleViewModel(demo)
        advanceUntilIdle()
        val initial = model.state.value
        model.dispatch(ScheduleAction.SelectWeek(Int.MIN_VALUE))
        model.dispatch(ScheduleAction.SelectWeek(Int.MAX_VALUE))
        model.dispatch(ScheduleAction.SelectTerm("unknown"))
        assertSame(initial, model.state.value)
    }

    @Test fun retriesFailedWeek() = runTest {
        var fail = true
        val model = ScheduleViewModel(object : ScheduleRepository by demo {
            override suspend fun loadWeek(termId: String, week: Int): WeekSchedule {
                if (fail) error("offline")
                return demo.loadWeek(termId, week)
            }
        })
        advanceUntilIdle()
        assertEquals(WeekContent.Error, model.state.value.content)
        fail = false
        model.dispatch(ScheduleAction.Retry)
        advanceUntilIdle()
        assertTrue(model.state.value.content is WeekContent.Ready)
    }

    @Test fun lateResponseDoesNotReplaceNewWeek() = runTest {
        val model = ScheduleViewModel(object : ScheduleRepository by demo {
            override suspend fun loadWeek(termId: String, week: Int): WeekSchedule {
                if (week == 1) withContext(NonCancellable) { delay(500) }
                return demo.loadWeek(termId, week)
            }
        }) { demo.term.startDate }
        runCurrent()
        assertEquals(WeekContent.Loading, model.state.value.content)
        model.dispatch(ScheduleAction.SelectWeek(2))
        advanceUntilIdle()
        assertEquals(2, (model.state.value.content as WeekContent.Ready).schedule.week)
    }

    @Test fun manualEditorRefreshesGridAndCanRestoreCancelledClass() = runTest {
        val model = ScheduleViewModel(demo) { demo.term.firstMonday }
        advanceUntilIdle()
        fun grid() = (model.state.value.content as WeekContent.Ready).schedule
        fun apply(edit: CourseEdit) {
            model.dispatch(ScheduleAction.EditCourse(edit))
            advanceUntilIdle()
            assertTrue(model.state.value.courseResult is CourseResult.Saved)
            model.dispatch(ScheduleAction.ClearCourseResult)
        }
        val draft = CourseDraft("测试课", listOf(
            Meeting(DayOfWeek.TUESDAY, 1, 2, (1..6).teachingWeeks(WeekPattern.ODD), "A"),
            Meeting(DayOfWeek.THURSDAY, 5, 6, setOf(1, 4), "B")
        ), "老师")
        apply(CourseEdit.Add(draft))
        val id = grid().courses.single { it.details.name == draft.name }.id
        apply(CourseEdit.Update(id, draft.copy(name = "改名")))
        val first = grid().lessons.first { it.courseId == id }
        assertEquals("改名", first.name)
        apply(CourseEdit.Cancel(id, first.occurrenceId))
        assertEquals(1, grid().lessons.count { it.courseId == id })
        apply(CourseEdit.Undo(id, grid().weekChanges.single().change.occurrenceId))
        assertEquals(2, grid().lessons.count { it.courseId == id })
        apply(CourseEdit.Move(id, first.occurrenceId, first.slot().copy(date = first.date.plusWeeks(1))))
        model.dispatch(ScheduleAction.SelectWeek(2))
        advanceUntilIdle()
        assertEquals(first.date.plusWeeks(1), grid().lessons.single { it.courseId == id }.date)
        apply(CourseEdit.Delete(id))
        assertFalse(grid().courses.any { it.id == id })
    }

    @Test fun canRecreateTableAfterRemovingLastOne() = runTest {
        val start = demo.term.firstMonday
        val model = ScheduleViewModel(demo) { start }
        advanceUntilIdle()
        model.dispatch(ScheduleAction.EditTable(TableEdit.Delete("demo")))
        advanceUntilIdle()
        assertEquals(WeekContent.NoTerms, model.state.value.content)
        model.dispatch(ScheduleAction.ClearTableResult)
        model.dispatch(ScheduleAction.EditTable(TableEdit.Create("新学期", start, 18)))
        advanceUntilIdle()
        assertTrue(model.state.value.content is WeekContent.Ready)
        assertEquals("新学期", model.state.value.catalog.tables.single().name)
    }
}
