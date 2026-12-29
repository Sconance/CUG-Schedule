package com.sconance.cugschedule

import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.data.DemoScheduleRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class TableConfigurationTest {
    private val start = LocalDate.of(2026, 4, 27)
    private val edit = TableEdit.Configure("demo", start, 20, Campus.NANWANGSHAN, null, start, true)

    @Test fun newAnchorChangesRegularDatesAndCampusChangesTimes() = runTest {
        val repo = DemoScheduleRepository()
        assertTrue(repo.editTable(edit) is TableResult.Saved)
        val week = repo.loadWeek("demo", 1)
        assertEquals(start, week.lessons.first().date)
        assertTrue(week.isMixed)
        assertEquals("14:00", week.periodsOn(start)[4].start.toString())
        assertEquals("14:30", week.periodsOn(start.plusDays(4))[4].start.toString())
        repo.editTable(edit.copy(campus = Campus.FUTURE_CITY, currentWeek = 3))
        val adjusted = repo.loadWeek("demo", 3)
        assertEquals(start, adjusted.monday)
        assertEquals("08:30", adjusted.timeOf(adjusted.lessons.first())!!.start.toString())
        assertFalse(adjusted.isMixed)
        assertEquals(week.lessons.first().courseId, adjusted.lessons.first().courseId)
    }

    @Test fun refusesChangesThatWouldHideCourses() = runTest {
        val repo = DemoScheduleRepository()
        val initial = repo.catalog()
        assertEquals(TableResult.Failed(TableIssue.OUTSIDE_TERM), repo.editTable(edit.copy(weeks = 2)))
        assertEquals(initial, repo.catalog())
        repo.editTable(edit.copy(campus = Campus.FUTURE_CITY))
        repo.editCourse("demo", CourseEdit.Add(CourseDraft("实验", listOf(
            Meeting(DayOfWeek.TUESDAY, 11, 12, setOf(1))))))
        assertEquals(TableResult.Failed(TableIssue.PERIOD_LIMIT), repo.editTable(edit))
        assertEquals(Campus.FUTURE_CITY, repo.loadWeek("demo", 1).campus)
    }
}
