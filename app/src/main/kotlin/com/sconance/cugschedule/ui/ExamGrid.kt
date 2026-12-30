package com.sconance.cugschedule.ui

import com.sconance.cugschedule.contract.Period
import com.sconance.cugschedule.contract.WeekSchedule
import com.sconance.cugschedule.importer.Exam
import java.time.LocalDate
import java.time.LocalTime

import com.sconance.cugschedule.importer.TimedExam
import com.sconance.cugschedule.importer.timed

internal data class ExamBlock(val item: TimedExam, val top: Float, val bottom: Float) {
    fun overlaps(from: Float, to: Float) = top < to && bottom > from
}

// All columns share period boundaries. Expand only breaks containing an exam endpoint.
internal class ExamGrid(private val week: WeekSchedule, rows: List<Exam>, dates: List<LocalDate>) {
    private val timed = rows.mapNotNull { it.timed() }.filter { it.date in dates }
    val fallback = rows - timed.map { it.exam }.toSet()
    private val gaps = timed.flatMap { item ->
        val periods = week.periodsOn(item.date)
        listOf(item.start, item.end).mapNotNull { time ->
            if (periods.any { time >= it.start && time <= it.end }) null
            else periods.count { it.end < time }
        }
    }.toSet()
    fun gap(index: Int) = index in gaps
    fun top(index: Int) = (index + gaps.count { it <= index }).toFloat()
    val height = week.periods.size + gaps.size

    fun clockPosition(date: LocalDate, time: LocalTime): Float? {
        val rows = week.gridPeriods(date)
        val i = rows.count { it.end < time }
        if (rows.none { time in it.start..it.end } && !gap(i)) {
            return if (i in 1 until rows.size) top(i) else null
        }
        return position(rows, time)
    }

    private fun position(periods: List<Period>, time: LocalTime): Float {
        val minutes = time.toSecondOfDay() / 60
        periods.forEachIndexed { i, p ->
            if (time in p.start..p.end) return top(i) +
                (minutes - p.start.toSecondOfDay() / 60) * 60f / (p.end.toSecondOfDay() - p.start.toSecondOfDay())
        }
        val i = periods.count { it.end < time }
        val start = periods.getOrNull(i - 1)?.end?.toSecondOfDay()?.div(60) ?: 0
        val end = periods.getOrNull(i)?.start?.toSecondOfDay()?.div(60) ?: 1440
        return top(i) - 1 + (minutes - start).toFloat() / (end - start)
    }

    val blocks = timed.map {
        val periods = week.periodsOn(it.date)
        val start = position(periods, it.start)
        val end = position(periods, it.end)
        // A short exam may expand within its own row, never into a neighbouring class.
        val limit = kotlin.math.ceil(end)
        val top = minOf(start, limit - .65f)
        ExamBlock(it, top, maxOf(end, top + .65f).coerceAtMost(limit))
    }
}
