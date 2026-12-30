package com.sconance.cugschedule

import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.ui.ExamGrid
import com.sconance.cugschedule.ui.compactWeeks
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class DailyScheduleTest {
    private val day = LocalDate.of(2026, 8, 31)
    private val morning = Lesson("1", "1", "A", day, 1, 2, null, null)
    private val other = morning.copy(courseId = "2", campus = Campus.FUTURE_CITY)
    private val tomorrow = morning.copy(date = day.plusDays(1))
    private val week = WeekSchedule(Term("a", day, 20), 1, day, Campus.NANWANGSHAN,
        listOf(other, tomorrow, morning))

    @Test fun rangesKeepCustomWeeks() {
        assertEquals("1–20", (1..20).toSet().compactWeeks())
        assertEquals("1、3、5–7、10", setOf(5, 3, 1, 6, 7, 10).compactWeeks())
    }

    @Test fun remainingUsesActualEndAndIncludesOngoing() {
        fun at(h: Int, m: Int) = week.widgetLessons(WidgetKind.TODAY, day.atTime(h, m))
        assertEquals(listOf(morning, other), at(8, 30))
        assertEquals(listOf(other), at(9, 35))
        assertTrue(at(10, 5).isEmpty())
        assertEquals(listOf(tomorrow), week.widgetLessons(WidgetKind.TODAY, day.plusDays(1).atStartOfDay()))
        assertEquals(3, week.widgetLessons(WidgetKind.AGENDA, day.atTime(23, 59)).size)
        assertEquals(2, week.widgetLessons(WidgetKind.CLOCK, day.atTime(23, 59)).size)
    }

    @Test fun clockLineUsesActualDateAndBreakBoundaries() {
        val grid = ExamGrid(week, emptyList(), week.days.keys.toList())
        fun position(h: Int, m: Int) = grid.clockPosition(day, day.atTime(h, m).toLocalTime())
        assertNull(position(6, 0))
        assertEquals(1f, position(8, 48))
        assertEquals(4f, position(14, 0))
        assertEquals(4.333f, position(14, 45)!!, .001f)
        assertNull(position(23, 0))
    }
}
