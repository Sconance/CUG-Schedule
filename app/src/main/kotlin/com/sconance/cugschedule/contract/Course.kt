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
    val room: String? = null
)

data class CourseDraft(
    val name: String,
    val meetings: List<Meeting>,
    val teacher: String? = null
)

data class Course(val id: String, val details: CourseDraft)

sealed interface CourseEdit {
    data class Add(val draft: CourseDraft) : CourseEdit
    data class Update(val id: String, val draft: CourseDraft) : CourseEdit
    data class Delete(val id: String) : CourseEdit
}

enum class CourseIssue { NAME, NO_MEETINGS, PERIODS, WEEKS, BEFORE_START, OVERLAP, NOT_FOUND, STORAGE }

sealed interface CourseResult {
    data object Saving : CourseResult
    data class Saved(val id: String) : CourseResult
    data class Failed(val issue: CourseIssue, val meetingIndex: Int? = null) : CourseResult
}
