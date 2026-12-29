package com.sconance.cugschedule

import com.sconance.cugschedule.contract.ScheduleRepository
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

    @Test fun ignoresInvalidSelections() = runTest {
        val model = ScheduleViewModel(demo)
        advanceUntilIdle()
        val initial = model.state.value
        model.dispatch(ScheduleAction.SelectWeek(0))
        model.dispatch(ScheduleAction.SelectWeek(21))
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
}
