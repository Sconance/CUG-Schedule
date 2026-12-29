package com.sconance.cugschedule

import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.data.DemoScheduleRepository
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class CampusTest {
    private val mountain = Campus.NANWANGSHAN
    private val city = Campus.FUTURE_CITY

    @Test fun boundariesRepeatEveryYear() {
        for (year in 2024..2030) {
            for (day in listOf("04-30", "05-01", "09-30", "10-01", "12-31", "01-01")) {
                val date = LocalDate.parse("$year-$day")
                val summer = day == "05-01" || day == "09-30"
                assertEquals(if (summer) BellSchedule.SUMMER else BellSchedule.WINTER, mountain.scheduleOn(date))
                assertEquals(BellSchedule.YEAR_ROUND, city.scheduleOn(date))
            }
        }
    }

    @Test fun allPeriodsAreOrdered() {
        for (table in BellSchedule.entries) {
            assertEquals(if (table == BellSchedule.YEAR_ROUND) 12 else 10, table.periods.size)
            table.periods.forEachIndexed { i, p ->
                assertEquals(i + 1, p.number)
                assertEquals(p.start.plusMinutes(45), p.end)
                if (i > 0) assertTrue(table.periods[i - 1].end < p.start)
            }
        }
    }

    @Test fun springWeekUsesLessonDate() {
        val mon = LocalDate.of(2026, 4, 27)
        val thu = Lesson("1", "a", "A", mon.plusDays(3), 5, 6, null, null)
        val fri = thu.copy(date = mon.plusDays(4), occurrenceId = "2")
        val week = WeekSchedule(Term("t", mon, 1), 1, mon, mountain, listOf(thu, fri))
        assertTrue(week.isMixed)
        assertEquals(7, week.days.size)
        assertEquals(thu.date, week.axisDate(thu.date))
        assertEquals(mon, week.axisDate(mon.minusDays(1)))
        assertEquals(ClassTime(LocalTime.of(14,0), LocalTime.of(15,35)), week.timeOf(thu))
        assertEquals(ClassTime(LocalTime.of(14,30), LocalTime.of(16,5)), week.timeOf(fri))
        assertNull(week.timeOf(fri.copy(lastPeriod = 12)))
    }

    @Test fun changingCampusRebuildsAutumnWeekWithoutMovingLessons() = runTest {
        val repo = DemoScheduleRepository()
        val week = repo.loadWeek("demo", 4)
        assertTrue(week.isMixed)
        assertEquals(LocalTime.of(19,30), week.periodsOn(week.monday)[8].start)
        assertEquals(LocalTime.of(19,0), week.periodsOn(week.monday.plusDays(3))[8].start)
        repo.setCampus(week.term.timetableId, city)
        val changed = repo.loadWeek("demo", 4)
        assertFalse(changed.isMixed)
        assertEquals(week.lessons, changed.lessons)
        assertEquals(LocalTime.of(21,50), changed.periods.last().end)
    }

    @Test fun onlyFirstDayOfNewScheduleGetsMarker() {
        val first = LocalDate.of(2026, 1, 1)
        val days = (0L..364L).map(first::plusDays)
        assertEquals(listOf(LocalDate.of(2026, 5, 1), LocalDate.of(2026, 10, 1)),
            days.filter { mountain.changeOn(it) != null })
        assertEquals(listOf(BellSchedule.SUMMER, BellSchedule.WINTER), days.mapNotNull(mountain::changeOn))
        assertTrue(days.none { city.changeOn(it) != null })
        assertEquals(BellSchedule.SUMMER, mountain.changeOn(LocalDate.of(2028, 5, 1)))
    }
}
