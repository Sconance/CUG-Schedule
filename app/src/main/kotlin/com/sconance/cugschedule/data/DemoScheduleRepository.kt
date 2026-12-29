package com.sconance.cugschedule.data

import com.sconance.cugschedule.contract.*

import java.time.LocalDate


// Uses the sample term until a school calendar is available.
class DemoScheduleRepository(
    private val settings: CampusSettings? = null,
    private val termSettings: TermSettings? = null,
    private val courseStore: CourseStore = DemoCourses()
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
        val term = this.term
        val monday = term.firstMonday.plusWeeks(week.toLong() - 1)
        val campus = settings?.read(term.timetableId) ?: fallback
        val courses = courseStore.read(term)
        return WeekSchedule(term, week, monday, campus, courses.expand(term, week), courses)
    }

    override suspend fun editCourse(termId: String, edit: CourseEdit): CourseResult {
        require(termId == term.id)
        val campus = settings?.read(term.timetableId) ?: fallback
        return courseStore.edit(term, campus, edit)
    }
}
