package com.sconance.cugschedule.data

import com.sconance.cugschedule.contract.*
import java.util.UUID

internal fun CourseDraft.validate(term: Term, campus: Campus, allowOverlap: Boolean = false): CourseResult.Failed? {
    if (!info.validCredits) return CourseResult.Failed(CourseIssue.CREDITS)
    if (name.isBlank()) return CourseResult.Failed(CourseIssue.NAME)
    if (meetings.isEmpty() != (pendingWeeks != null)) return CourseResult.Failed(CourseIssue.NO_MEETINGS)
    meetings.forEachIndexed { i, m ->
        val limit = (m.campus ?: campus).scheduleOn(term.firstMonday).periods.size
        if (m.fixed?.let { !it.valid } ?: (m.firstPeriod !in 1..limit || m.lastPeriod !in m.firstPeriod..limit))
            return CourseResult.Failed(CourseIssue.PERIODS, i)
        if (m.weeks.isEmpty() || m.weeks.any { it !in 1..term.weekCount })
            return CourseResult.Failed(CourseIssue.WEEKS, i)
        if (1 in m.weeks && term.firstMonday.with(m.day) < term.startsOn)
            return CourseResult.Failed(CourseIssue.BEFORE_START, i)
        if (!allowOverlap && meetings.take(i).any { m.overlaps(it, term, campus) }) return CourseResult.Failed(CourseIssue.OVERLAP, i)
    }
    return null
}

private fun CourseDraft.normalized() = copy(
    name = name.trim(),
    info = info.normalized(),
    teacher = teacher?.trim()?.ifEmpty { null },
    meetings = meetings.map { it.copy(room = it.room?.trim()?.ifEmpty { null }, weeks = it.weeks.toSortedSet()) }
)

internal fun MutableList<Course>.edit(edit: CourseEdit, term: Term, campus: Campus, allowOverlap: Boolean = false): CourseResult {
    if (edit is CourseEdit.Restore) {
        if (term != edit.term || campus != edit.campus || any { it.id == edit.course.id })
            return CourseResult.Failed(CourseIssue.NOT_FOUND)
        add(edit.index.coerceIn(0, size), edit.course)
        return CourseResult.Saved(edit.course.id)
    }
    val id = when (edit) {
        is CourseEdit.Restore -> error("Already restored")
        is CourseEdit.Confirmed -> return edit(edit.edit, term, campus, true)
        is CourseEdit.Add -> UUID.randomUUID().toString()
        is CourseEdit.Adjust -> edit.id
        is CourseEdit.Update -> edit.id
        is CourseEdit.Delete -> edit.id
    }
    val index = indexOfFirst { it.id == id }
    if (edit !is CourseEdit.Add && index < 0) return CourseResult.Failed(CourseIssue.NOT_FOUND)
    val draft = when (edit) {
        is CourseEdit.Restore, is CourseEdit.Confirmed -> error("Already unwrapped")
        is CourseEdit.Adjust -> return adjust(index, edit, term, campus, allowOverlap)
        is CourseEdit.Add -> edit.draft
        is CourseEdit.Update -> edit.draft
        is CourseEdit.Delete -> {
            removeAt(index)
            return CourseResult.Saved(id)
        }
    }
    draft.validate(term, campus, allowOverlap)?.let { return it }
    val course = Course(id, draft.normalized(), getOrNull(index)?.changes.orEmpty(),
        getOrNull(index)?.schoolName, locallyEdited = true,
        originalInfo = getOrNull(index)?.takeIf { it.schoolName != null }?.let { old ->
            old.originalInfo ?: CourseInfo(code = old.details.info.code, teachingClass = old.details.info.teachingClass)
        })
    if (course.records(term).any { it.change.originalWeek != null && it.original == null })
        return CourseResult.Failed(CourseIssue.ACTIVE_CHANGE)
    if (!allowOverlap && course.hasConflict(term, campus)) return CourseResult.Failed(CourseIssue.OVERLAP)
    if (index < 0) add(course) else this[index] = course
    return CourseResult.Saved(id)
}

internal fun List<Course>.expand(term: Term, week: Int): List<Lesson> {
    if (week !in 1..term.weekCount) return emptyList()
    return flatMap { it.lessons(term, week) }
        .sortedWith(compareBy(Lesson::date, Lesson::firstPeriod, Lesson::lastPeriod))
}

// Pager prefetch and committed navigation share immutable projections.
private object PagePool {
    private val pages=ArrayDeque<WeekSchedule>()
    @Synchronized fun get(base: WeekSchedule, number: Int): WeekSchedule? =
        pages.firstOrNull { it.week==number && it.courses===base.courses && it.term==base.term && it.campus==base.campus }

    @Synchronized fun put(page: WeekSchedule): WeekSchedule {
        get(page,page.week)?.let { return it }
        pages.removeAll { it.courses!==page.courses }
        if(pages.size>=5) pages.removeFirst()
        pages.addLast(page)
        return page
    }
}

internal fun WeekSchedule.forPage(number: Int): WeekSchedule {
    require(number in term.browsingWeeks)
    if (number == week) return this
    PagePool.get(this,number)?.let { return it }
    return PagePool.put(WeekSchedule(term, number, term.firstMonday.plusWeeks(number - 1L), campus,
        courses.expand(term, number), courses))
}
