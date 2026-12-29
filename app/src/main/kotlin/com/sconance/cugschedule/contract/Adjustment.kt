package com.sconance.cugschedule.contract

import java.time.LocalDate

data class LessonSlot(
    val date: LocalDate,
    val firstPeriod: Int,
    val lastPeriod: Int,
    val room: String? = null
)

fun Lesson.slot() = LessonSlot(date, firstPeriod, lastPeriod, room)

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

internal fun Course.keyFor(week: Int, meeting: Meeting) =
    "$id:$week:${meeting.day.value}:${meeting.firstPeriod}"

fun Course.regularLessons(term: Term, week: Int): List<Lesson> {
    val monday = term.firstMonday.plusWeeks(week - 1L)
    return details.meetings.mapNotNull { m ->
        val date = monday.with(m.day)
        if (week !in m.weeks || date < term.startsOn) return@mapNotNull null
        Lesson(keyFor(week, m), id, details.name, date,
            m.firstPeriod, m.lastPeriod, m.room, details.teacher)
    }
}

fun Course.records(term: Term): List<ChangeRecord> = changes.map { change ->
    val original = change.originalWeek?.let { week ->
        regularLessons(term, week).find { it.occurrenceId == change.occurrenceId }
    }
    ChangeRecord(this, change, original)
}
