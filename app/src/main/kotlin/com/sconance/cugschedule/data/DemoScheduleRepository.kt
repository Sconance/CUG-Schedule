package com.sconance.cugschedule.data

import com.sconance.cugschedule.contract.*
import java.time.DayOfWeek
import java.time.LocalDate


// Fictional test data only.
class DemoScheduleRepository(
    private val settings: CampusSettings? = null,
    private val termSettings: TermSettings? = null
) : ScheduleRepository {
    private var fallback = Campus.NANWANGSHAN
    override fun setCampus(timetableId: String, campus: Campus) {
        require(timetableId == term.timetableId)
        settings?.save(timetableId, campus) ?: run { fallback = campus }
    }

    private val initial = Term("demo", LocalDate.of(2026, 9, 7), 20)
    var term = termSettings?.read(initial) ?: initial
        private set

    override fun saveTerm(term: Term) {
        require(term.id == this.term.id && term.timetableId == this.term.timetableId)
        termSettings?.save(term)
        this.term = term
    }

    override suspend fun listTerms() = listOf(term)

    override suspend fun loadWeek(termId: String, week: Int): WeekSchedule {
        require(termId == term.id && week in 1..term.weekCount)
        val monday = term.firstMonday.plusWeeks(week.toLong() - 1)
        val campus = settings?.read(term.timetableId) ?: fallback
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
        return WeekSchedule(term, week, monday, campus, lessons.filter { it.date >= term.startsOn })
    }
}
