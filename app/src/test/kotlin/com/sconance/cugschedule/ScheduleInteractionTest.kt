package com.sconance.cugschedule

import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.data.DemoScheduleRepository
import com.sconance.cugschedule.ui.*
import com.sconance.cugschedule.data.forPage
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class ScheduleInteractionTest {
    @Test fun previewEveryWeekMatchesRepository() = runTest {
        val repo = DemoScheduleRepository()
        val first = repo.loadWeek("demo", 1)
        for (week in 1..first.term.weekCount) {
            val preview = first.forPage(week)
            assertEquals(repo.loadWeek("demo", week), preview)
            assertEquals(preview, repo.projectWeek(first, week))
        }
    }

    @Test fun adjacentWeekPreviewRetainsMovedAndCancelledOccurrences() = runTest {
        val repo = DemoScheduleRepository()
        val first = repo.loadWeek("demo", 1)
        val lesson = first.lessons.first { it.courseId == "a" }
        val moved = lesson.slot().copy(date = lesson.date.plusWeeks(1), room = "测试新教室")
        assertTrue(repo.editCourse("demo", CourseEdit.Move("a", lesson.occurrenceId, moved)) is CourseResult.Saved)
        val updated = repo.loadWeek("demo", 1)
        assertEquals(repo.loadWeek("demo", 2), updated.forPage(2))
        assertEquals(moved, updated.forPage(2).lessons.single { it.courseId == "a" }.slot())
    }

    @Test fun examWeekOpensNearestUsefulWeekButTodayButtonStillMeansToday() {
        val first = LocalDate.of(2026,9,7)
        val range = ExamWeekRange(first, first.plusWeeks(19))
        val examWeeks = setOf(first.plusWeeks(4), first.plusWeeks(8))
        assertEquals(first.plusWeeks(4), range.firstUseful(first.plusWeeks(3), examWeeks))
        assertEquals(first.plusWeeks(8), range.firstUseful(first.plusWeeks(6), examWeeks))
        assertEquals(first.plusWeeks(8), range.firstUseful(first.plusWeeks(10), examWeeks))
        assertEquals(first.plusWeeks(6), range.initial(first.plusWeeks(6)))
        assertEquals(first.plusWeeks(6), range.firstUseful(first.plusWeeks(6), emptySet()))
    }
}
