package com.sconance.cugschedule.contract


import java.time.LocalDate
import java.time.LocalTime

data class Term(val id: String, val firstMonday: LocalDate, val weekCount: Int)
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
    val periods: List<Period>,
    val lessons: List<Lesson>
)

interface ScheduleRepository {
    suspend fun listTerms(): List<Term>
    suspend fun loadWeek(termId: String, week: Int): WeekSchedule
}
