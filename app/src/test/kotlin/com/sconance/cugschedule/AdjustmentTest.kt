package com.sconance.cugschedule

import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.data.DemoScheduleRepository
import com.sconance.cugschedule.data.LocalCourseStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate
import java.time.LocalTime

class AdjustmentTest {
    @get:Rule val folder = TemporaryFolder()
    private fun open() = DemoScheduleRepository(courseStore = LocalCourseStore(folder.root, true))
    private suspend fun week(n: Int) = open().loadWeek("demo", n)
    private suspend fun edit(action: CourseEdit) = open().editCourse("demo", action)
    private suspend fun save(action: CourseEdit) {
        assertTrue(edit(action) is CourseResult.Saved)
    }
    private suspend fun first() = week(1).lessons.first { it.courseId == "a" }
    private val target = LessonSlot(LocalDate.of(2026, 10, 1), 5, 6, "新教室")

    @Test fun crossWeekSurvivesReopenAndUsesActualSeason() = runTest {
        val original = first()
        val third = week(3).lessons
        save(CourseEdit.Move("a", original.occurrenceId, target))
        assertFalse(week(1).lessons.contains(original))
        assertEquals(third, week(3).lessons)
        val fourth = week(4)
        val moved = fourth.lessons.single { it.courseId == "a" }
        assertEquals(target, moved.slot())
        assertEquals(LocalTime.of(14, 0), fourth.timeOf(moved)?.start)
        assertEquals(original, fourth.weekChanges.single().original)
        assertEquals(week(1).weekChanges, fourth.weekChanges)
        save(CourseEdit.Undo("a", moved.occurrenceId))
        assertEquals(original, first())
        assertTrue(week(4).weekChanges.isEmpty())
        assertFalse(week(4).lessons.any { it.courseId == "a" })
    }

    @Test fun roomOnlyThenMoveAgainThenCancelAndUndo() = runTest {
        val original = first()
        val key = original.occurrenceId
        save(CourseEdit.Move("a", key, original.slot().copy(room = "B")))
        assertEquals(original.copy(room = "B"), first())
        save(CourseEdit.Move("a", key, target))
        save(CourseEdit.Move("a", key, target.copy(date = target.date.minusWeeks(2))))
        assertTrue(week(4).weekChanges.isEmpty())
        assertEquals(1, week(2).weekChanges.size)
        save(CourseEdit.Cancel("a", key))
        assertEquals(ChangeKind.CANCELLED, week(1).weekChanges.single().change.kind)
        assertFalse(week(2).lessons.any { it.courseId == "a" })
        save(CourseEdit.Undo("a", key))
        assertEquals(original, first())
    }

    @Test fun extraIsIndependentOfCancelledLesson() = runTest {
        val original = first()
        save(CourseEdit.Cancel("a", original.occurrenceId))
        save(CourseEdit.Extra("a", target))
        val extra = week(4).weekChanges.single().change
        assertEquals(ChangeKind.EXTRA, extra.kind)
        save(CourseEdit.Undo("a", extra.occurrenceId))
        assertFalse(week(1).lessons.contains(original))
        assertTrue(week(4).weekChanges.isEmpty())
        save(CourseEdit.Undo("a", original.occurrenceId))
        assertEquals(original, first())
    }

    @Test fun invalidChangesAreAtomic() = runTest {
        val original = first()
        val key = original.occurrenceId
        val bad = listOf(
            CourseEdit.Cancel("a", "missing") to CourseIssue.NOT_FOUND,
            CourseEdit.Undo("a", key) to CourseIssue.NOT_FOUND,
            CourseEdit.Extra("a", original.slot()) to CourseIssue.OVERLAP,
            CourseEdit.Move("a", key, target.copy(lastPeriod = 11)) to CourseIssue.PERIODS,
            CourseEdit.Move("a", key, target.copy(date = original.date.minusDays(1))) to CourseIssue.OUTSIDE_TERM,
            CourseEdit.Move("a", key, original.slot().copy(date = original.date.plusWeeks(2))) to CourseIssue.OVERLAP
        )
        for ((action, issue) in bad) assertEquals(CourseResult.Failed(issue), edit(action))
        assertEquals(original, first())
        assertTrue(week(1).weekChanges.isEmpty())
    }

    @Test fun regularEditsPreserveChangeAndDeletionRemovesIt() = runTest {
        val original = first()
        save(CourseEdit.Move("a", original.occurrenceId, target))
        val draft = week(1).courses.single { it.id == "a" }.details
        save(CourseEdit.Update("a", draft.copy(name = "新名称")))
        assertEquals("新名称", week(4).lessons.single { it.courseId == "a" }.name)
        val revised = draft.copy(meetings = listOf(draft.meetings.single().copy(weeks = setOf(3))))
        assertEquals(CourseResult.Failed(CourseIssue.ACTIVE_CHANGE), edit(CourseEdit.Update("a", revised)))
        save(CourseEdit.Delete("a"))
        assertTrue(week(4).weekChanges.isEmpty())
    }
}
