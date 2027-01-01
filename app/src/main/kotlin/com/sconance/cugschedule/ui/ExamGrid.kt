package com.sconance.cugschedule.ui

import com.sconance.cugschedule.contract.scheduleOn
import com.sconance.cugschedule.contract.Lesson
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

// All columns share period boundaries. Expand only breaks containing a timed endpoint.
internal class ExamGrid(private val week: WeekSchedule, rows: List<Exam>, dates: List<LocalDate>,
                        lessons: List<Lesson> = week.lessons) {
    private val timed = rows.mapNotNull { it.timed() }.filter { it.date in dates }
    val fallback = rows - timed.map { it.exam }.toSet()
    private val endpoints = timed.map { Triple(it.date, it.start, it.end) } +
        lessons.filter { it.date in dates }.mapNotNull { lesson ->
            lesson.fixed?.let { Triple(lesson.date, it.start, it.end) }
        }
    private val gaps = endpoints.flatMap { (date, from, to) ->
        val periods = week.gridPeriods(date)
        listOf(from, to).mapNotNull { time ->
            if (periods.any { time >= it.start && time <= it.end } &&
                !(time == from && periods.zipWithNext().any { (a, b) -> a.end == from && b.start == to })) null
            else periods.count { it.end <= time }
        }
    }.toSet()
    fun gap(index: Int) = index in gaps
    fun top(index: Int) = (index + gaps.count { it <= index }).toFloat()
    val height = week.periods.size + gaps.size

    // Stretch very short intervals within one row using the same monotone scale
    // for lessons, exams and the clock. Adjacent events always share one boundary.
    private val scales = endpoints.groupBy { it.first }.mapValues { (date, events) ->
        val periods = week.gridPeriods(date)
        val short = events.mapNotNull { (_, a, b) ->
            val start = position(periods, a)
            val end = position(periods, b)
            if (end - start < .55f && start.toInt() == kotlin.math.ceil(end).toInt() - 1) start to end else null
        }
        short.groupBy { it.first.toInt() }.mapValues { (row, ranges) ->
            val stops = (ranges.flatMap { listOf(it.first, it.second) } + listOf(row.toFloat(), row + 1f)).distinct().sorted()
            val weights = stops.zipWithNext().map { (a, b) ->
                if (ranges.any { it.first <= a && it.second >= b }) maxOf(1.25f, b - a) else b - a
            }
            val total = weights.sum()
            val targets = weights.runningFold(row.toFloat()) { y, w -> y + w / total }
            stops.zip(targets)
        }
    }
    private fun locate(date: LocalDate, time: LocalTime): Float {
        val y = position(week.gridPeriods(date), time)
        val points = scales[date]?.get(y.toInt()) ?: return y
        val next = points.indexOfFirst { it.first >= y }
        if (next <= 0) return y
        val (a, start) = points[next - 1]
        val (b, end) = points[next]
        return start + (y - a) * (end - start) / (b - a)
    }

    private fun span(lesson: Lesson): Pair<Float, Float> {
        val time = lesson.fixed ?: return top(lesson.firstPeriod - 1) to top(lesson.lastPeriod - 1) + 1
        return locate(lesson.date, time.start) to locate(lesson.date, time.end)
    }
    private val spans = lessons.filter { it.date in dates }.associateWith(::span)
    fun start(lesson: Lesson) = (spans[lesson] ?: span(lesson)).first
    fun finish(lesson: Lesson) = (spans[lesson] ?: span(lesson)).second

    fun clockPosition(date: LocalDate, time: LocalTime): Float? {
        // A live lesson follows its own bell times even if the left axis uses another campus.
        week.lessons.singleOrNull { l ->
            l.date == date &&
                week.timeOf(l)?.let { time >= it.start && time < it.end } == true
        }?.takeIf { it.fixed == null && it.campus != null && it.campus != week.campus }?.let { lesson ->
            val own = requireNotNull(lesson.campus).scheduleOn(date).periods
            val row = own.indexOfFirst { time in it.start..it.end }
            return if (row >= 0) position(own, time) else top(own.count { it.end < time })
        }
        val rows = week.gridPeriods(date)
        val i = rows.count { it.end < time }
        if (rows.none { time in it.start..it.end } && !gap(i)) {
            return if (i in 1 until rows.size) top(i) else null
        }
        return locate(date, time)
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
        ExamBlock(it, locate(it.date, it.start), locate(it.date, it.end))
    }
}
