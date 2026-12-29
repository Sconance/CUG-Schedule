package com.sconance.cugschedule.data

import com.sconance.cugschedule.contract.*
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

// Fictional test data only.
class DemoScheduleRepository : ScheduleRepository {
    val term = Term("demo", LocalDate.of(2026, 9, 7), 20)

    override suspend fun listTerms() = listOf(term)

    override suspend fun loadWeek(termId: String, week: Int): WeekSchedule {
        require(termId == term.id && week in 1..term.weekCount)
        val monday = term.firstMonday.plusWeeks(week.toLong() - 1)
        val periods = (1..4).map {
            val start = LocalTime.of(8, 0).plusMinutes((it - 1) * 55L)
            Period(it, start, start.plusMinutes(45))
        }
        val lessons = buildList {
            if (week <= 16 && week % 2 == 1) {
                add(Lesson("a-$week", "a", "示例数学", monday, 1, 2, "示例楼 101", null))
            }
            if (week == 1) {
                add(Lesson("b-1", "b", "示例实验", monday, 2, 3, null, "示例教师"))
            }
            if (week in 2..16 && week % 2 == 0) {
                add(Lesson("c-$week", "c", "示例英语", monday.with(DayOfWeek.SUNDAY), 3, 4, null, null))
            }
        }
        return WeekSchedule(term, week, monday, periods, lessons)
    }
}
