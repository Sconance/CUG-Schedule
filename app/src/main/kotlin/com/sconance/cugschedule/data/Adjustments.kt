package com.sconance.cugschedule.data

import com.sconance.cugschedule.contract.*
import java.util.UUID

internal fun Course.lessons(term: Term, week: Int): List<Lesson> {
    if (changes.isEmpty()) return regularLessons(term, week)
    val replaced = changes.mapTo(hashSetOf()) { it.occurrenceId }
    val regular = regularLessons(term, week).filterNot { it.occurrenceId in replaced }
    val incoming = changes.mapNotNull { change ->
        val slot = change.target ?: return@mapNotNull null
        if (term.weekOn(slot.date) != week) return@mapNotNull null
        Lesson(change.occurrenceId, id, details.name, slot.date, slot.firstPeriod,
            slot.lastPeriod, slot.room, details.teacher, slot.campus, slot.fixed)
    }
    return regular + incoming
}

internal fun Course.actualLessons(term: Term): List<Lesson> {
    val weeks = details.meetings.flatMapTo(sortedSetOf()) { it.weeks }
    changes.mapNotNullTo(weeks) { it.target?.date?.let(term::weekOn) }
    return weeks.filter { it in 1..term.weekCount }.flatMap { lessons(term, it) }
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
    index: Int, edit: CourseEdit.Adjust, term: Term, campus: Campus, allowOverlap: Boolean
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
            if (target.time(campus) == null)
                return CourseResult.Failed(CourseIssue.PERIODS)
        }
        val key = edit.occurrenceId ?: "extra:${UUID.randomUUID()}"
        val week = when {
            edit is CourseEdit.Extra -> null
            previous != null -> previous.originalWeek
            else -> course.details.meetings.flatMap { it.weeks }.distinct().firstOrNull { w ->
                w in 1..term.weekCount && course.regularLessons(term, w).any { it.occurrenceId == key }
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
    if (!allowOverlap && edit !is CourseEdit.Cancel) {
        val affected = listOfNotNull(previous?.originalWeek, next.lastOrNull()?.target?.date?.let(term::weekOn))
        for (w in affected.distinct()) {
            val before = course.lessons(term, w).toSet()
            val after = updated.lessons(term, w)
            if (after.any { a -> a !in before && after.any { b ->
                    a.occurrenceId != b.occurrenceId && a.slot().overlaps(b.slot(), campus)
                } }) return CourseResult.Failed(CourseIssue.OVERLAP)
        }
    }
    this[index] = updated
    return CourseResult.Saved(course.id)
}
