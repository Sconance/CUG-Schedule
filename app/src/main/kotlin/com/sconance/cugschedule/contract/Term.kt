package com.sconance.cugschedule.contract

import java.time.DayOfWeek.MONDAY
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters.previousOrSame

data class Term(
    val id: String,
    val startDate: LocalDate,
    val weekCount: Int,
    val timetableId: String = id,
    val calibratedMonday: LocalDate? = null
) {
    init {
        require(weekCount > 0)
        require(calibratedMonday == null || calibratedMonday.dayOfWeek == MONDAY)
    }

    val firstMonday: LocalDate = calibratedMonday ?: startDate.with(previousOrSame(MONDAY))
    val startsOn: LocalDate = calibratedMonday ?: startDate
    val endsOn: LocalDate = firstMonday.plusWeeks(weekCount.toLong()).minusDays(1)

    fun weekOn(date: LocalDate): Int? {
        if (date < startsOn || date > endsOn) return null
        return ((date.toEpochDay() - firstMonday.toEpochDay()) / 7).toInt() + 1
    }

    fun displayWeek(date: LocalDate): Int =
        Math.floorDiv(date.toEpochDay() - firstMonday.toEpochDay(), 7L).toInt() + 1

    // Lazy pager offsets relative to week one, independent of the teaching period.
    val browsingWeeks get() = -52_000..maxOf(52_000, weekCount)

    fun calibrate(today: LocalDate, week: Int): Term {
        require(week in 1..weekCount)
        return copy(calibratedMonday = today.with(previousOrSame(MONDAY)).minusWeeks(week - 1L))
    }
}

interface TermSettings {
    fun read(default: Term): Term
    fun save(term: Term)
}
