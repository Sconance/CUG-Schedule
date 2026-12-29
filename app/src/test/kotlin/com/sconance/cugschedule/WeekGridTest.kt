package com.sconance.cugschedule

import com.sconance.cugschedule.contract.Lesson
import com.sconance.cugschedule.ui.lessonGroups
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class WeekGridTest {
    @Test fun overlappingChainKeepsEveryLessonAndSeparatesAdjacentClass() {
        fun lesson(start: Int, end: Int) = Lesson("$start", "$start", "课程",
            LocalDate.of(2026, 12, 29), start, end, null, null)
        val sorted = listOf(lesson(1, 2), lesson(2, 4), lesson(4, 5), lesson(6, 7))
        assertEquals(listOf(sorted.take(3), sorted.takeLast(1)), lessonGroups(sorted.reversed()))
        assertEquals(emptyList<List<Lesson>>(), lessonGroups(emptyList()))
    }
}