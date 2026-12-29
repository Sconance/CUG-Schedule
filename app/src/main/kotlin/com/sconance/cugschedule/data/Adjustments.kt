package com.sconance.cugschedule.data

import com.sconance.cugschedule.contract.*
import java.util.UUID

internal fun Course.lessons(term: Term, week: Int): List<Lesson> {
    val replaced = changes.mapTo(hashSetOf()) { it.occurrenceId }
    val regular = regularLessons(term, week).filterNot { it.occurrenceId in replaced }
    val incoming = changes.mapNotNull { change ->
        val slot = change.target ?: return@mapNotNull null
        if (term.weekOn(slot.date) != week) return@mapNotNull null
        Lesson(change.occurrenceId, id, details.name, slot.date, slot.firstPeriod,
            slot.lastPeriod, slot.room, details.teacher, slot.campus)
    }
    return regular + incoming
}

internal fun Course.hasConflict(term: Term, campus: Campus): Boolean {
    val weeks = changes.mapNotNull { it.target?.let { slot -> term.weekOn(slot.date) } }.toMutableSet()
    return weeks.any { week ->
        lessons(term, week).groupBy { it.date }.values.any { day ->
            day.mapNotNull { it.slot().time(campus) }.sortedBy { it.start }.zipWithNext().any { (a, b) -> a.end > b.start }
        }
    }
}

internal fun MutableList<Course>.adjust(
    index: Int, edit: CourseEdit.Adjust, term: Term, campus: Campus
): CourseResult {
    val course = this[index]
    val previous = course.changes.find { it.occurrenceId == edit.occurrenceId }
    val missing = CourseResult.Failed(CourseIssue.NOT_FOUND)
    val next = course.changes.toMutableList()
    if (previous != null) next.remove(previous)

    if (edit is CourseEdit.Undo) {
        if (previous == null) return missing
    } else {
        val target = when (edit) {
            is CourseEdit.Move -> edit.target
            is CourseEdit.Extra -> edit.target
            is CourseEdit.Cancel -> null
            is CourseEdit.Undo -> error("Undo handled above")
        }
        if (target != null) {
            if (term.weekOn(target.date) == null) return CourseResult.Failed(CourseIssue.OUTSIDE_TERM)
            val limit = (target.campus ?: campus).scheduleOn(target.date).periods.size
            if (target.firstPeriod !in 1..limit || target.lastPeriod !in target.firstPeriod..limit)
                return CourseResult.Failed(CourseIssue.PERIODS)
        }
        val key = edit.occurrenceId ?: "extra:${UUID.randomUUID()}"
        val week = when {
            edit is CourseEdit.Extra -> null
            previous != null -> previous.originalWeek
            else -> course.details.meetings.firstNotNullOfOrNull { meeting ->
                meeting.weeks.firstOrNull { w ->
                    w in 1..term.weekCount &&
                        course.keyFor(w, meeting) == key &&
                        course.regularLessons(term, w).any { it.occurrenceId == key }
                }
            } ?: return missing
        }
        val normalized = target?.copy(room = target.room?.trim()?.ifEmpty { null })
        val original = week?.let { w -> course.regularLessons(term, w).find { it.occurrenceId == key } }
        // Cancelling an extra removes it. Moving back to the original slot clears the exception.
        if (normalized != original?.slot() || (week != null && original == null)) {
            next.add(LessonChange(key, week, normalized))
        }
    }
    val updated = course.copy(changes = next)
    if (updated.hasConflict(term, campus)) return CourseResult.Failed(CourseIssue.OVERLAP)
    this[index] = updated
    return CourseResult.Saved(course.id)
}
