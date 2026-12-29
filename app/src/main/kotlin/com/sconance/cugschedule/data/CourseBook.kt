package com.sconance.cugschedule.data

import com.sconance.cugschedule.contract.*
import java.util.UUID

internal fun CourseDraft.validate(term: Term, campus: Campus): CourseResult.Failed? {
    if (name.isBlank()) return CourseResult.Failed(CourseIssue.NAME)
    if (meetings.isEmpty()) return CourseResult.Failed(CourseIssue.NO_MEETINGS)
    val limit = campus.scheduleOn(term.firstMonday).periods.size
    meetings.forEachIndexed { i, m ->
        if (m.firstPeriod !in 1..limit || m.lastPeriod !in m.firstPeriod..limit)
            return CourseResult.Failed(CourseIssue.PERIODS, i)
        if (m.weeks.isEmpty() || m.weeks.any { it !in 1..term.weekCount })
            return CourseResult.Failed(CourseIssue.WEEKS, i)
        if (1 in m.weeks && term.firstMonday.with(m.day) < term.startsOn)
            return CourseResult.Failed(CourseIssue.BEFORE_START, i)
        if (meetings.take(i).any { other ->
            m.day == other.day && m.firstPeriod <= other.lastPeriod &&
                other.firstPeriod <= m.lastPeriod && m.weeks.any { it in other.weeks }
        }) return CourseResult.Failed(CourseIssue.OVERLAP, i)
    }
    return null
}

private fun CourseDraft.normalized() = copy(
    name = name.trim(),
    teacher = teacher?.trim()?.ifEmpty { null },
    meetings = meetings.map { it.copy(room = it.room?.trim()?.ifEmpty { null }, weeks = it.weeks.toSortedSet()) }
)

internal fun MutableList<Course>.edit(edit: CourseEdit, term: Term, campus: Campus): CourseResult {
    val id = when (edit) {
        is CourseEdit.Add -> UUID.randomUUID().toString()
        is CourseEdit.Adjust -> edit.id
        is CourseEdit.Update -> edit.id
        is CourseEdit.Delete -> edit.id
    }
    val index = indexOfFirst { it.id == id }
    if (edit !is CourseEdit.Add && index < 0) return CourseResult.Failed(CourseIssue.NOT_FOUND)
    val draft = when (edit) {
        is CourseEdit.Adjust -> return adjust(index, edit, term, campus)
        is CourseEdit.Add -> edit.draft
        is CourseEdit.Update -> edit.draft
        is CourseEdit.Delete -> {
            removeAt(index)
            return CourseResult.Saved(id)
        }
    }
    draft.validate(term, campus)?.let { return it }
    val course = Course(id, draft.normalized(), getOrNull(index)?.changes.orEmpty(),
        getOrNull(index)?.schoolName, locallyEdited = true)
    if (course.records(term).any { it.change.originalWeek != null && it.original == null })
        return CourseResult.Failed(CourseIssue.ACTIVE_CHANGE)
    if (course.hasConflict(term)) return CourseResult.Failed(CourseIssue.OVERLAP)
    if (index < 0) add(course) else this[index] = course
    return CourseResult.Saved(id)
}

internal fun List<Course>.expand(term: Term, week: Int): List<Lesson> {
    return flatMap { it.lessons(term, week) }
        .sortedWith(compareBy(Lesson::date, Lesson::firstPeriod, Lesson::lastPeriod))
}
