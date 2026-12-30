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
    val teacher: String?,
    val campus: Campus? = null,
    val fixed: ClassTime? = null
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

    // Keep the default campus axis, adding Future City evening rows only when needed.
    val extended = campus == Campus.NANWANGSHAN && (lessons.any { it.fixed == null && it.lastPeriod > 10 } ||
        courses.any { course -> course.details.meetings.any { it.fixed == null && it.lastPeriod > 10 && it.campus == Campus.FUTURE_CITY } })
    fun gridPeriods(date: LocalDate) = if (extended)
        periodsOn(date) + Campus.FUTURE_CITY.scheduleOn(date).periods.drop(10) else periodsOn(date)
    val periods: List<Period> get() = gridPeriods(monday)

    fun timeOf(lesson: Lesson): ClassTime? =
        if (lesson.date in days) lesson.slot().time(campus) else null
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
    /** Reuse a complete semester snapshot when the source supports it. */
    fun projectWeek(snapshot: WeekSchedule, week: Int): WeekSchedule? = null
    suspend fun loadWeek(termId: String, week: Int): WeekSchedule
}
