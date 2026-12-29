package com.sconance.cugschedule

import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.data.expand
import com.sconance.cugschedule.export.*
import com.sconance.cugschedule.importer.*
import org.junit.Assert.*
import org.junit.Test
import java.time.*

class ShareTest {
    private val monday = LocalDate.of(2026, 4, 27)
    private val term = Term("a", monday, 5)
    private val table = Timetable("测试", term, Campus.NANWANGSHAN)
    private val title = "实验,课;🌍".repeat(8)
    private val m = Meeting(DayOfWeek.MONDAY, 5, 6, setOf(1, 3, 5), "楼,101")
    private val base = Course("c", CourseDraft(title, listOf(m), "李老师", CourseInfo(notes = "私人备注")))
    private val courses = listOf(base.copy(changes = listOf(
        LessonChange(base.keyFor(5, m), 5, null),
        LessonChange("extra:1", null, LessonSlot(monday.plusDays(2), 11, 12, "B", Campus.FUTURE_CITY)),
        LessonChange(base.keyFor(3, m), 3, LessonSlot(monday.plusDays(12), 5, 6, "C"))
    )))
    private val week = WeekSchedule(term, 1, monday, table.campus, courses.expand(term, 1), courses)
    private val exam = Exam(mapOf("kcmc" to "测验", "kssj" to "$monday(09:30-11:30)", "zwh" to "秘密座位"))

    @Test fun semesterRoundTripUsesEffectiveDatesAndUtf8Folding() {
        val events = week.exportEvents(listOf(exam, exam), true, true, true)
        assertEquals(4, events.size)
        val text = calendarText("a", table.name, events)
        assertTrue(text.split("\r\n").all { it.toByteArray().size <= 75 })
        assertTrue(text.contains("DTSTART:20260427T060000Z"))
        assertTrue(text.contains("DTSTART:20260509T063000Z"))
        assertFalse(text.contains("秘密座位") || text.contains("私人备注") || text.contains("VALARM"))
        val result = IcsSource(text).parse(table)
        assertEquals(3, result.lessons.size)
        assertEquals(title, result.lessons.first().name)
        assertEquals("李老师", result.lessons.first().teacher)
        assertEquals("楼,101", result.lessons.first().slot.room)
        assertEquals(Campus.FUTURE_CITY, result.lessons[1].slot.campus)
        assertEquals(monday.plusDays(12), result.lessons.last().slot.date)
    }

    @Test fun weekAndPrivacy() {
        val events = week.exportEvents(emptyList(), false, false, false)
        assertEquals(2, events.size)
        val text = calendarText("a", table.name, events)
        assertFalse(text.contains("李老师") || text.contains("LOCATION:"))
        assertEquals(2, text.lines().filter { it.startsWith("UID:") }.distinct().size)
    }
}
