package com.sconance.cugschedule
import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.ui.todayAgenda
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import com.sconance.cugschedule.data.LocalCourseStore
import kotlinx.coroutines.test.runTest
import java.time.DayOfWeek
class TodayAgendaTest {
    @get:Rule val temp = TemporaryFolder()
    @Test fun existingDebugCoursesRemainReadableWithoutSeeding() = runTest {
        val existing = LocalCourseStore(temp.root, showSamples = true)
        val saved = listOf(Course("mine", CourseDraft("真实课程", listOf(Meeting(DayOfWeek.MONDAY, 1, 2, setOf(1))))))
        existing.replace(term, saved)
        val updated = LocalCourseStore(temp.root, showSamples = true, seedSamples = false)
        assertEquals(saved, updated.read(term))
        assertTrue(updated.read(Term("other", monday, 20)).isEmpty())
    }
    private val monday = LocalDate.of(2026, 9, 7)
    private val term = Term("test", monday, 20)
    private fun lesson(id: String, period: Int, campus: Campus, date: LocalDate = monday) =
        Lesson(id, id, id, date, period, period, "A101", null, campus)
    private val week = WeekSchedule(term, 1, monday, Campus.NANWANGSHAN, listOf(
        lesson("future", 5, Campus.FUTURE_CITY), lesson("south", 5, Campus.NANWANGSHAN),
        lesson("tomorrow", 1, Campus.FUTURE_CITY, monday.plusDays(1))))
    @Test fun nextUsesActualBellTimes() {
        val agenda = week.todayAgenda(monday, LocalTime.of(13,59))
        assertEquals(2, agenda.count)
        assertEquals("future", agenda.next!!.lesson.name)
        assertEquals(LocalTime.of(14,0), agenda.next!!.time.start)
    }
    @Test fun overlappingLessonsAreAllReported() {
        val agenda = week.todayAgenda(monday, LocalTime.of(14,35))
        assertEquals(setOf("future","south"), agenda.running.map { it.lesson.name }.toSet())
        assertNull(agenda.next)
    }
    @Test fun finalBoundaryIsExclusive() {
        val agenda = week.todayAgenda(monday, LocalTime.of(15,15))
        assertTrue(agenda.running.isEmpty())
        assertNull(agenda.next)
    }
    @Test fun otherDateDoesNotLeakLessons() {
        assertEquals(0, week.todayAgenda(monday.plusDays(3), LocalTime.NOON).count)
    }
}
