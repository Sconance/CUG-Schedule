package com.sconance.cugschedule

import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.ui.*
import java.time.DayOfWeek
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class DisplayTest {
    private val date = LocalDate.of(2026, 9, 7)
    private val term = Term("table", date, 16)
    private val meeting = Meeting(DayOfWeek.MONDAY, 1, 2, setOf(2), "A")
    private val course = Course("a", CourseDraft("数学", listOf(meeting), "李老师"))
    private val week = WeekSchedule(term, 1, date, Campus.FUTURE_CITY, emptyList(), listOf(course))

    @Test fun placeholdersNeverCoverClassesOrRestoreCancelledLessons() {
        val placeholder = week.placeholders().single()
        assertTrue(week.copy(lessons = listOf(placeholder.copy(firstPeriod = 2))).placeholders().isEmpty())
        val cancelled = course.copy(changes = listOf(LessonChange(course.keyFor(2, meeting), 2, null)))
        assertTrue(week.copy(courses = listOf(cancelled)).placeholders().isEmpty())
        assertTrue(week.copy(week = 2, monday = date.plusWeeks(1)).placeholders().isEmpty())
        assertTrue(week.lessons.isEmpty())
    }

    @Test fun displayLabelsDoNotChangeStoredDetails() {
        val lesson = week.placeholders().single()
        assertEquals("数学\n@A", DisplayOptions().label(lesson))
        assertEquals("数学\n李老师", DisplayOptions(room = false, teacher = true).label(lesson))
        assertEquals("数学", DisplayOptions(room = false).label(lesson))
        assertEquals("A", lesson.room)
    }

    @Test fun weekendFilterUsesSameDatesForGridAndHeader() {
        val weekdays = DisplayOptions(weekends = false).dates(week)
        assertEquals((0L..4L).map { date.plusDays(it) }, weekdays)
        assertEquals(date.plusDays(6), DisplayOptions().dates(week).last())
    }
}
