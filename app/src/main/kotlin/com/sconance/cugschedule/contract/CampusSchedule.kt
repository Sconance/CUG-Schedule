package com.sconance.cugschedule.contract

import java.time.LocalDate
import java.time.LocalTime

enum class Campus { NANWANGSHAN, FUTURE_CITY }

private fun periods(starts: String) = starts.split(" ").mapIndexed { index, value ->
    val start = LocalTime.parse(value)
    Period(index + 1, start, start.plusMinutes(45))
}

enum class BellSchedule(val periods: List<Period>) {
    WINTER(periods("08:00 08:50 10:05 10:55 14:00 14:50 16:05 16:55 19:00 19:50")),
    SUMMER(periods("08:00 08:50 10:05 10:55 14:30 15:20 16:35 17:25 19:30 20:20")),
    YEAR_ROUND(periods("08:30 09:20 10:15 11:05 14:00 14:50 15:45 16:35 18:30 19:20 20:15 21:05"))
}

fun Campus.scheduleOn(date: LocalDate = LocalDate.now()): BellSchedule = when {
    this == Campus.FUTURE_CITY -> BellSchedule.YEAR_ROUND
    date.monthValue in 5..9 -> BellSchedule.SUMMER
    else -> BellSchedule.WINTER
}

internal fun Campus.changeOn(date: LocalDate): BellSchedule? =
    scheduleOn(date).takeIf { it != scheduleOn(date.minusDays(1)) }

data class ClassTime(val start: LocalTime, val end: LocalTime) : java.io.Serializable

interface CampusSettings {
    fun read(timetableId: String): Campus
    fun save(timetableId: String, campus: Campus)
}
