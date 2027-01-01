package com.sconance.cugschedule.contract

import java.time.DayOfWeek

enum class WeekPattern { ALL, ODD, EVEN }

fun IntRange.teachingWeeks(pattern: WeekPattern = WeekPattern.ALL): Set<Int> =
    filterTo(sortedSetOf()) {
        when (pattern) {
            WeekPattern.ALL -> true
            WeekPattern.ODD -> it % 2 == 1
            WeekPattern.EVEN -> it % 2 == 0
        }
    }

data class Meeting(
    val day: DayOfWeek,
    val firstPeriod: Int,
    val lastPeriod: Int,
    val weeks: Set<Int>,
    val room: String? = null,
    val campus: Campus? = null,
    val fixed: ClassTime? = null
) : java.io.Serializable

data class CourseInfo(
    val credits: String = "",
    val code: String = "",
    val teachingClass: String = "",
    val assessment: String = "",
    val notes: String = ""
) : java.io.Serializable {
    val validCredits get() = credits.isBlank() || credits.trim().matches(Regex("[0-9]+([.][0-9]+)?"))

    fun normalized() = CourseInfo(credits.trim(), code.trim(), teachingClass.trim(), assessment.trim(), notes.trim())

    fun fillFrom(other: CourseInfo) = CourseInfo(
        credits.ifBlank { other.credits }, code.ifBlank { other.code },
        teachingClass.ifBlank { other.teachingClass }, assessment.ifBlank { other.assessment },
        notes.ifBlank { other.notes }
    )
}

data class CourseDraft(
    val name: String,
    val meetings: List<Meeting>,
    val teacher: String? = null,
    val info: CourseInfo = CourseInfo(),
    // Non-null only for explicitly unscheduled courses. Empty means weeks unknown.
    val pendingWeeks: String? = null
) : java.io.Serializable

data class Course(val id: String, val details: CourseDraft, val changes: List<LessonChange> = emptyList(),
                  val schoolName: String? = null, val locallyEdited: Boolean = false,
                  val originalInfo: CourseInfo? = null) : java.io.Serializable

sealed interface CourseEdit : java.io.Serializable {
    @ConsistentCopyVisibility
    data class Confirmed internal constructor(val edit: CourseEdit) : CourseEdit
    sealed interface Adjust : CourseEdit {
        val id: String
        val occurrenceId: String?
    }
    data class Move(override val id: String, override val occurrenceId: String, val target: LessonSlot) : Adjust
    data class Cancel(override val id: String, override val occurrenceId: String) : Adjust
    data class Extra(override val id: String, val target: LessonSlot) : Adjust {
        override val occurrenceId: String? = null
    }
    data class Undo(override val id: String, override val occurrenceId: String) : Adjust

    data class Add(val draft: CourseDraft) : CourseEdit
    data class Update(val id: String, val draft: CourseDraft) : CourseEdit
    @ConsistentCopyVisibility
    data class Restore internal constructor(val course: Course, val index: Int, val term: Term, val campus: Campus) : CourseEdit
    data class Delete(val id: String) : CourseEdit
}

enum class CourseIssue { NAME, CREDITS, NO_MEETINGS, PERIODS, WEEKS, BEFORE_START, OVERLAP, OUTSIDE_TERM, ACTIVE_CHANGE, NOT_FOUND, STORAGE }

sealed interface CourseResult {
    data object Saving : CourseResult
    data class Saved(val id: String) : CourseResult
    data class Failed(val issue: CourseIssue, val meetingIndex: Int? = null) : CourseResult
}


internal fun Meeting.overlaps(other: Meeting, term: Term, default: Campus): Boolean {
    if (day != other.day) return false
    return weeks.any { w ->
        if (w !in other.weeks) return@any false
        val date = term.firstMonday.plusWeeks(w - 1L).with(day)
        LessonSlot(date, firstPeriod, lastPeriod, room, campus, fixed).overlaps(
            LessonSlot(date, other.firstPeriod, other.lastPeriod, other.room, other.campus, other.fixed), default)
    }
}
