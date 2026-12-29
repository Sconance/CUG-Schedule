package com.sconance.cugschedule.contract


import java.time.LocalDate
import java.time.LocalTime

data class Period(val number: Int, val start: LocalTime, val end: LocalTime)
data class Lesson(
    val occurrenceId: String,
    val courseId: String,
    val name: String,
    val date: LocalDate,
    val firstPeriod: Int,
    val lastPeriod: Int,
    val room: String?,
    val teacher: String?
)
data class WeekSchedule(
    val term: Term,
    val week: Int,
    val monday: LocalDate,
    val campus: Campus,
    val lessons: List<Lesson>,
    val courses: List<Course> = emptyList()
) {
    val weekChanges: List<ChangeRecord> get() = courses.flatMap { it.records(term) }.filter {
        it.change.originalWeek == week || it.change.target?.let { slot -> term.weekOn(slot.date) } == week
    }

    val days = (0L..6L).associate { offset ->
        val date = monday.plusDays(offset)
        date to campus.scheduleOn(date)
    }
    val isMixed = days.values.distinct().size > 1

    fun axisDate(preferred: LocalDate = LocalDate.now()): LocalDate =
        preferred.takeIf { it in days } ?: monday

    fun periodsOn(date: LocalDate): List<Period> = days.getValue(date).periods

    // Only for sizing the grid. Lesson times always use their own date.
    val periods: List<Period> get() = periodsOn(monday)

    fun timeOf(lesson: Lesson): ClassTime? {
        val slots = days[lesson.date]?.periods ?: return null
        if (lesson.firstPeriod !in 1..lesson.lastPeriod || lesson.lastPeriod > slots.size) return null
        return ClassTime(slots[lesson.firstPeriod - 1].start, slots[lesson.lastPeriod - 1].end)
    }
}

interface ScheduleRepository {
    suspend fun previewImport(source: ScheduleSource, target: ImportTarget): ImportPreview
    suspend fun confirmImport(plan: ImportPreview, includeConflicts: Boolean = false, choice: SyncChoice = SyncChoice()): String
    fun catalog(): TimetableCatalog
    suspend fun editTable(edit: TableEdit): TableResult
    suspend fun editCourse(termId: String, edit: CourseEdit): CourseResult
    fun saveTerm(term: Term)
    fun setCampus(timetableId: String, campus: Campus)
    suspend fun listTerms(): List<Term>
    suspend fun loadWeek(termId: String, week: Int): WeekSchedule
}
