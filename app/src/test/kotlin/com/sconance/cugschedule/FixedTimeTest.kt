package com.sconance.cugschedule

import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.data.*
import com.sconance.cugschedule.export.*
import com.sconance.cugschedule.ui.*
import com.sconance.cugschedule.importer.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import java.time.*

class FixedTimeTest {
    @get:Rule val dir = TemporaryFolder()
    private val day = LocalDate.of(2026, 8, 31)
    private val term = Term("fixed", day, 20)
    private val campus = Campus.NANWANGSHAN
    private fun at(a: String, b: String) = ClassTime(LocalTime.parse(a), LocalTime.parse(b))
    private val time = at("14:20", "15:20")
    private val meeting = Meeting(day.dayOfWeek, 1, 2, setOf(1, 15), fixed = time)
    private val course = Course("one", CourseDraft("实验", listOf(meeting)))
    private val week = WeekSchedule(term, 1, day, campus, course.lessons(term, 1), listOf(course))

    @Test fun persistsAcrossSeasonsAndUndo() = runBlocking {
        fun store() = LocalCourseStore(dir.root)
        val regular = course.copy(id = "two", details = CourseDraft("普通", listOf(meeting.copy(fixed = null))))
        store().replace(term, listOf(course, regular))
        val key = week.lessons.single().occurrenceId
        val slot = LessonSlot(day.plusWeeks(1), 1, 1, fixed = at("22:00", "23:59"))
        assertTrue(store().edit(term, campus, CourseEdit.Move(course.id, key, slot)) is CourseResult.Saved)
        val first = store().read(term).first()
        assertEquals(slot, first.lessons(term, 2).single().slot())
        assertEquals(time, first.lessons(term, 15).single().slot().time(campus))
        store().edit(term, campus, CourseEdit.Undo(course.id, key))
        assertEquals(listOf(course, regular), store().read(term))
    }

    @Test fun actualOverlapAndInvalidIntervals() {
        fun conflicts(value: ClassTime) = courseConflicts(Timetable("A", term, campus), listOf(course),
            emptyList(), CourseEdit.Extra(course.id, LessonSlot(day, 7, 8, campus = Campus.FUTURE_CITY, fixed = value)))
        assertTrue(conflicts(at("15:19", "15:55")).isNotEmpty())
        assertTrue(conflicts(at("15:20", "15:55")).isEmpty())
        assertNull(LessonSlot(day, 1, 2, fixed = at("23:00", "00:01")).time(campus))
        assertFalse(at("08:00", "08:00").valid)
    }

    @Test fun chartAndCalendarUseActualTimes() {
        val grid = ExamGrid(week, emptyList(), listOf(day))
        assertEquals(grid.clockPosition(day, time.start), grid.start(week.lessons.single()))
        val events = week.exportEvents(emptyList(), true, true, true)
        assertEquals(listOf(time.start, time.start), events.map { it.start })
        assertTrue(calendarText("x", "y", events).contains("20260831T062000Z"))
        val late = week.lessons.single().copy(fixed = at("23:55", "23:59"))
        val extra = ExamGrid(week, emptyList(), listOf(day), listOf(late))
        assertEquals(week.periods.size, extra.height)
        assertTrue(extra.finish(late) <= extra.height && extra.start(late) < extra.finish(late))
    }

    @Test fun upcomingIncludesMondayAcrossSunday() {
        val nextDay = day.plusWeeks(1)
        val item = week.lessons.single().copy(date = nextDay)
        val next = week.copy(week = 2, monday = nextDay, lessons = listOf(item))
        val sunday = nextDay.minusDays(1).atStartOfDay()
        assertEquals(listOf(item), week.widgetLessons(WidgetKind.AGENDA, sunday, 2, next))
        assertTrue(week.widgetLessons(WidgetKind.AGENDA, sunday, 1, next).isEmpty())
        assertTrue(week.widgetLessons(WidgetKind.TODAY, day.atTime(time.end)).isEmpty())
    }

    @Test fun calendarRoundTripPreservesFixedModeAndDeduplicates() {
        val table = Timetable("test", term, campus)
        val events = week.exportEvents(emptyList(), true, true, true)
        val parsed = IcsSource(calendarText(table.id, table.name, events)).parse(table)
        assertEquals(listOf(time, time), parsed.lessons.map { it.slot.fixed })
        assertEquals(2, buildPreview(table, false, parsed, listOf(course)).duplicates.size)
        val aligned = events.first().copy(start = LocalTime.of(8, 0), end = LocalTime.of(8, 45))
        val back = IcsSource(calendarText("a", "b", listOf(aligned))).parse(table)
        assertEquals(at("08:00", "08:45"), back.lessons.single().slot.fixed)
    }

    @Test fun oldOrdinalMigratesBeforeOrderChanges() {
        val later = meeting.copy(fixed = at("18:10", "18:20"))
        val old = course.copy(details = course.details.copy(meetings = listOf(meeting, later)),
            changes = listOf(LessonChange("one:1:1:1:1", 1, null)))
        val migrated = old.migrateKeys()
        val reordered = migrated.copy(details = migrated.details.copy(meetings = listOf(later, meeting)))
        assertEquals(time, reordered.lessons(term, 1).single().fixed)
        assertEquals(later.fixed, reordered.records(term).single().original?.fixed)
    }

    @Test fun adjacentShortMeetingsDoNotMerge() {
        val a = week.lessons.single().copy(fixed = at("08:01", "08:03"))
        val b = a.copy(fixed = at("08:03", "08:05"))
        val gap = a.copy(fixed = at("08:45", "08:50"))
        val items = listOf(a, b, gap)
        val grid = ExamGrid(week, emptyList(), listOf(day), items)
        assertEquals(3, lessonGroups(items, grid).size)
        assertEquals(grid.finish(a), grid.start(b), .0001f)
        assertTrue(items.all { grid.finish(it) > grid.start(it) })
    }

    @Test fun moveStartKeepsDurationWithinDate() {
        fun shift(start: String) = shiftedEnd(time.start, time.end, LocalTime.parse(start))
        assertEquals(LocalTime.of(10, 45), shift("09:45"))
        assertEquals(LocalTime.of(23, 59), shift("23:30"))
    }
}
