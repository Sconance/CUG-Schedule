package com.sconance.cugschedule

import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.importer.Exam
import com.sconance.cugschedule.ui.ExamGrid
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class ExamGridTest {
    private val monday = LocalDate.of(2026, 4, 27)
    private val week = WeekSchedule(Term("test", monday, 10), 1, monday, Campus.NANWANGSHAN, emptyList())
    private fun exam(time: String, day: Long = 0) =
        Exam(mapOf("kssj" to "${monday.plusDays(day)}($time)", "kcmc" to "示例考试"))
    private fun grid(vararg exams: Exam) = ExamGrid(week, exams.toList(), week.days.keys.toList())

    @Test fun sameTimeUsesEachDaysBellSchedule() {
        val (winter, summer) = grid(exam("14:30-16:30"), exam("14:30-16:30", 4)).blocks
        assertEquals(4f + 30f / 45, winter.top, .001f)
        assertEquals(4f, summer.top, .001f)
        assertFalse(summer.overlaps(3f, 4f))
        assertTrue(winter.overlaps(6f, 7f))
    }

    @Test fun exactBoundariesMatchCourseAndDoNotOverlapAdjacentPeriods() {
        val block = grid(exam("08:00-09:35")).blocks.single()
        assertEquals(0f, block.top, .001f)
        assertEquals(2f, block.bottom, .001f)
        assertFalse(block.overlaps(2f, 3f))
    }

    @Test fun breaksAndOutsideHoursRemainVisible() {
        val result = grid(exam("07:00-07:55"), exam("12:00-13:30"), exam("21:00-22:00"))
        assertEquals(week.periods.size, result.height)
        assertTrue(result.blocks.all { it.top >= 0 && it.bottom <= result.height && it.top < it.bottom })
        assertEquals(4f, result.top(4), .001f)
        assertEquals(0f, result.blocks.first().top, .001f)
        assertEquals(result.height.toFloat(), result.blocks.last().bottom, .001f)
    }

    @Test fun eveningExamKeepsTheBellAxisAndItsActualTime() {
        val future = week.copy(campus = Campus.FUTURE_CITY)
        val result = ExamGrid(future, listOf(exam("18:00-20:00")), future.days.keys.toList())
        assertEquals(12, result.height)
        future.periods.indices.forEach { assertEquals(it.toFloat(), result.top(it), .001f) }
        val exam = result.blocks.single()
        assertEquals(8f, exam.top, .001f)
        assertEquals("18:00", exam.item.start.toString())
        assertEquals("20:00", exam.item.end.toString())
    }

    @Test fun hiddenWeekendsAndUnknownTimesRemainAccessible() {
        val rows = listOf(exam("待定"), exam("19:00-21:00", 6))
        val result = ExamGrid(week, rows, week.days.keys.take(5))
        assertEquals(rows, result.fallback)
        assertTrue(result.blocks.isEmpty())
    }
}
