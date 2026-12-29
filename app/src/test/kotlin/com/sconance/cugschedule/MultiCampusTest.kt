package com.sconance.cugschedule

import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.data.*
import com.sconance.cugschedule.importer.CugSource
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.DayOfWeek
import java.time.LocalDate

class MultiCampusTest {
    @get:Rule val folder = TemporaryFolder()
    private fun repo() = DemoScheduleRepository(courseStore = LocalCourseStore(folder.root))
    private val target = ImportTarget.Existing("demo")
    private val north = Campus.NANWANGSHAN
    private val future = Campus.FUTURE_CITY
    private fun WeekSchedule.times() = lessons.map { timeOf(it)!!.start.toString() }

    @Test fun importRecognizesEachMeetingAndExtendsGrid() = runTest {
        val source = CugSource("""{"rows":[
          {"name":"测试","cell":"1-1","room":"南望山校区 A","time":"(1-2节)1周"},
          {"name":"测试","cell":"2-1","room":"未来城校区 B","time":"(1-2节)1周"},
          {"name":"测试","cell":"3-1","room":"C","campus":"未来城","time":"(11-12节)1周"},
          {"name":"测试","cell":"4-1","room":"D","time":"(1-2节)1周"}
        ]}""")
        val r = repo()
        val plan = r.previewImport(source, target)
        assertEquals(listOf(north, future, future, null), plan.courses().single().meetings.map { it.campus })
        r.confirmImport(plan)
        val reopened = repo()
        val grid = reopened.loadWeek("demo", 1)
        assertEquals(12, grid.periods.size)
        assertEquals(listOf("08:00", "08:30", "20:15", "08:00"), grid.times())
        assertEquals("B", grid.lessons[1].room)
        assertEquals(4, reopened.previewImport(source, target).duplicates.size)
        reopened.setCampus("demo", future)
        assertEquals(listOf("08:00", "08:30", "20:15", "08:30"), reopened.loadWeek("demo", 1).times())
    }

    @Test fun manualEditSeasonalAndSingleOccurrenceOverride() = runTest {
        val r = repo()
        r.setCampus("demo", future)
        val start = LocalDate.of(2026,4,27)
        r.saveTerm(r.term.copy(startDate = start))
        val first = Meeting(DayOfWeek.MONDAY, 5, 6, setOf(1, 2))
        val draft = CourseDraft("实验", listOf(first, first.copy(day = DayOfWeek.FRIDAY, campus = north)))
        val id = (r.editCourse("demo", CourseEdit.Add(draft)) as CourseResult.Saved).id
        assertEquals(listOf("14:00","14:30"), r.loadWeek("demo", 1).times())
        val edited = draft.copy(meetings = listOf(first.copy(campus = north), first.copy(day = DayOfWeek.FRIDAY)))
        assertTrue(r.editCourse("demo", CourseEdit.Update(id, edited)) is CourseResult.Saved)
        val grid = r.loadWeek("demo", 2)
        assertEquals(listOf("14:30","14:00"), grid.times())
        val lesson = grid.lessons.first()
        val move = lesson.slot().copy(date = start.plusDays(2), campus = future, firstPeriod = 1, lastPeriod = 2)
        r.editCourse("demo", CourseEdit.Move(id, lesson.occurrenceId, move))
        val reopened = repo()
        reopened.saveTerm(r.term)
        reopened.setCampus("demo", future)
        val restored = reopened.loadWeek("demo", 1)
        val moved = restored.lessons.single { it.occurrenceId == lesson.occurrenceId }
        assertEquals(future, moved.campus)
        assertEquals("08:30", restored.timeOf(moved)!!.start.toString())
        r.editCourse("demo", CourseEdit.Undo(id, lesson.occurrenceId))
        assertEquals(north, r.loadWeek("demo", 2).lessons.first().campus)
    }

    @Test fun differentPeriodsCanOverlapAcrossCampuses() = runTest {
        val r = repo()
        val source = CugSource("""{"rows":[
          {"name":"甲","cell":"1-1","room":"未来城校区 A","time":"(1节)1周"},
          {"name":"乙","cell":"1-2","room":"南望山校区 B","time":"(2节)1周"}
        ]}""")
        assertEquals(1, r.previewImport(source, target).conflicts.size)
        r.setCampus("demo", future)
        val invalid = Meeting(DayOfWeek.FRIDAY, 11, 12, setOf(1), campus = north)
        assertEquals(CourseResult.Failed(CourseIssue.PERIODS, 0),
            r.editCourse("demo", CourseEdit.Add(CourseDraft("测试", listOf(invalid)))))
    }
}
