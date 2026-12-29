package com.sconance.cugschedule.contract

import java.time.LocalDate

data class LessonSlot(
    val date: LocalDate,
    val firstPeriod: Int,
    val lastPeriod: Int,
    val room: String? = null,
    val campus: Campus? = null
)

fun Lesson.slot() = LessonSlot(date, firstPeriod, lastPeriod, room, campus)

enum class ChangeKind { MOVED, CANCELLED, EXTRA }

data class LessonChange(
    val occurrenceId: String,
    val originalWeek: Int?,
    val target: LessonSlot?
) {
    init { require(originalWeek != null || target != null) }

    val kind: ChangeKind get() = when {
        originalWeek == null -> ChangeKind.EXTRA
        target == null -> ChangeKind.CANCELLED
        else -> ChangeKind.MOVED
    }
}

data class ChangeRecord(
    val course: Course,
    val change: LessonChange,
    val original: Lesson?
)

internal fun Course.keyFor(week: Int, meeting: Meeting, index: Int = details.meetings.indexOf(meeting)): String {
    val base = "$id:$week:${meeting.day.value}:${meeting.firstPeriod}"
    val ordinal = details.meetings.take(index.coerceAtLeast(0)).count {
        week in it.weeks && it.day == meeting.day && it.firstPeriod == meeting.firstPeriod
    }
    return if (ordinal == 0) base else "$base:$ordinal"
}

fun Course.regularLessons(term: Term, week: Int): List<Lesson> {
    val monday = term.firstMonday.plusWeeks(week - 1L)
    return details.meetings.mapIndexedNotNull { index, m ->
        val date = monday.with(m.day)
        if (week !in m.weeks || date < term.startsOn) return@mapIndexedNotNull null
        Lesson(keyFor(week, m, index), id, details.name, date,
            m.firstPeriod, m.lastPeriod, m.room, details.teacher, m.campus)
    }
}

fun Course.records(term: Term): List<ChangeRecord> = changes.map { change ->
    val original = change.originalWeek?.let { week ->
        regularLessons(term, week).find { it.occurrenceId == change.occurrenceId }
    }
    ChangeRecord(this, change, original)
}


fun LessonSlot.time(default: Campus): ClassTime? {
    val periods = (campus ?: default).scheduleOn(date).periods
    if (firstPeriod !in 1..lastPeriod || lastPeriod > periods.size) return null
    return ClassTime(periods[firstPeriod - 1].start, periods[lastPeriod - 1].end)
}

internal fun LessonSlot.overlaps(other: LessonSlot, default: Campus): Boolean {
    if (date != other.date) return false
    val a = time(default) ?: return false
    val b = other.time(default) ?: return false
    return a.start < b.end && b.start < a.end
}
