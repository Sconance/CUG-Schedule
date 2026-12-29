package com.sconance.cugschedule.ui

import com.sconance.cugschedule.contract.Period
import com.sconance.cugschedule.contract.WeekSchedule
import com.sconance.cugschedule.importer.Exam
import java.time.LocalDate
import java.time.LocalTime

private val range = Regex("""(\d{4}-\d\d-\d\d)\s*[(（]?\s*(\d{1,2}):(\d\d)\s*[-~～至—–]\s*(\d{1,2}):(\d\d)\s*[)）]?""")

internal data class TimedExam(val exam: Exam, val date: LocalDate, val start: LocalTime, val end: LocalTime)

internal fun Exam.timed(): TimedExam? {
    val (date, h, m, eh, em) = range.matchEntire(time.trim())?.destructured ?: return null
    return runCatching {
        TimedExam(this, LocalDate.parse(date), LocalTime.of(h.toInt(), m.toInt()),
            LocalTime.of(eh.toInt(), em.toInt())).takeIf { it.start < it.end }
    }.getOrNull()
}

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
