package com.sconance.cugschedule

import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.data.*
import com.sconance.cugschedule.importer.Exam
import com.sconance.cugschedule.ui.ConflictCheck
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class TimeConflictTest {
    private val monday = LocalDate.of(2026, 4, 27)
    private val term = Term("a", monday, 8)
    private val table = Timetable("课表甲", term, Campus.NANWANGSHAN)
    private val meeting = Meeting(DayOfWeek.MONDAY, 2, 2, setOf(1, 3), "A")
    private val course = Course("c", CourseDraft("数学", listOf(meeting)))
    private val draft = CourseDraft("实验", listOf(meeting.copy(firstPeriod = 1, lastPeriod = 1,
        campus = Campus.FUTURE_CITY, weeks = setOf(1, 2))))
    private val lesson = course.regularLessons(term, 1).single()
    private fun exam(time: String, name: String = "英语") = Exam(mapOf("kcmc" to name,
        "kssj" to "$monday($time)", "cdxqmc" to "未来城", "cdmc" to "101"))
    private val test = exam("08:30-09:10")
    private val exams = ExamTable("考试", listOf(test), setOf("a"))

    @Test fun checksActualTimesAcrossCampusesAndOnlyMatchingWeeks() {
        val conflicts = courseConflicts(table, listOf(course), listOf(exams), CourseEdit.Add(draft))
        assertEquals(2, conflicts.size)
        assertTrue(conflicts.all { it.proposed.date == monday && it.proposed.start.toString() == "08:30" })
        assertTrue(conflicts.any { it.existing.start.toString() == "08:50" })
        assertTrue(courseConflicts(table, listOf(course), emptyList(), CourseEdit.Update(course.id, draft)).isEmpty())
    }

    @Test fun boundaryAndSeasonalClock() {
        val afternoon = CourseEdit.Add(draft.copy(meetings = listOf(meeting.copy(firstPeriod = 5, lastPeriod = 5))))
        val rows = listOf(exam("14:45-15:30"), exam("14:45-15:30").copy(fields = mapOf(
            "kcmc" to "五月", "kssj" to "${monday.plusWeeks(2)}(14:45-15:30)")))
        val conflicts = courseConflicts(table, emptyList(), listOf(exams.copy(rows = rows)), afternoon)
        assertEquals(monday.plusWeeks(2), conflicts.single().proposed.date)
    }

    @Test fun cancelledAndMovedOccurrencesOnlyOccupyTheirEffectiveDates() {
        val moved = course.copy(changes = listOf(LessonChange(lesson.occurrenceId, 1,
            lesson.slot().copy(date = monday.plusWeeks(1)))))
        val conflicts = courseConflicts(table, listOf(moved), emptyList(), CourseEdit.Add(draft))
        assertEquals(monday.plusWeeks(1), conflicts.single().proposed.date)
        val cancelled = course.copy(changes = listOf(LessonChange(lesson.occurrenceId, 1, null)))
        assertTrue(courseConflicts(table, listOf(cancelled), emptyList(), CourseEdit.Add(draft)).isEmpty())
        assertEquals(1, courseConflicts(table, listOf(cancelled), listOf(exams),
            CourseEdit.Undo(course.id, lesson.occurrenceId)).size)
    }

    @Test fun crossWeekMovesAndExtraCanBeConfirmedWithoutOverwriting() {
        val target = lesson.slot().copy(date = monday.plusWeeks(2))
        for (edit in listOf(CourseEdit.Move(course.id, lesson.occurrenceId, target), CourseEdit.Extra(course.id, target))) {
            val rows = mutableListOf(course)
            assertEquals(1, courseConflicts(table, rows, emptyList(), edit).size)
            assertEquals(course, rows.single())
            assertTrue(rows.edit(CourseEdit.Confirmed(edit), term, table.campus) is CourseResult.Saved)
            assertEquals(2, rows.expand(term, 3).size)
            val unrelated = CourseEdit.Extra(course.id, target.copy(date = monday.plusDays(1)))
            assertTrue(courseConflicts(table, rows, emptyList(), unrelated).isEmpty())
            assertTrue(rows.edit(unrelated, term, table.campus) is CourseResult.Saved)
        }
    }

    @Test fun sameStartGetsDistinctIdsAndInvalidSlotsStillFail() {
        val rows = mutableListOf<Course>()
        val double = CourseEdit.Add(draft.copy(meetings = listOf(meeting, meeting.copy(room = "B"))))
        assertEquals(2, courseConflicts(table, rows, emptyList(), double).size)
        rows.edit(CourseEdit.Confirmed(double), term, table.campus)
        val occurrences = rows.expand(term, 1)
        assertEquals(2, occurrences.map { it.occurrenceId }.distinct().size)
        rows.edit(CourseEdit.Cancel(rows.single().id, occurrences.last().occurrenceId), term, table.campus)
        assertEquals("A", rows.expand(term, 1).single().room)
        val bad = CourseEdit.Extra(rows.single().id, lesson.slot().copy(lastPeriod = 99))
        assertTrue(rows.edit(CourseEdit.Confirmed(bad), term, table.campus) is CourseResult.Failed)
    }

    @Test fun examChecksAllLinkedTablesAndExcludesOriginal() = runTest {
        val second = table.copy(term = term.copy(id = "b", timetableId = "b"), name = "课表乙")
        val updated = exam("09:00-10:00")
        val linked = exams.copy(targets = setOf("a","b"))
        val other = ExamTable("另一张", listOf(exam("09:15-10:30")), setOf("b"))
        val conflicts = examConflicts(linked, test, updated, listOf(linked, other), listOf(table, second)) { id, w ->
            WeekSchedule(term, w, monday, table.campus, if (id == "a") listOf(lesson) else emptyList())
        }
        assertEquals(listOf("课表甲","课表乙"), conflicts.map { it.table })
        val independent = exams.copy(targets = emptySet())
        assertEquals(1, examConflicts(independent, null, updated, listOf(independent), listOf(table)) { _, _ ->
            error("Unlinked exams must not load courses")
        }.size)
    }

    @Test fun cancelDoesNotWriteAndConfirmationCommitsOnce() = runBlocking {
        val check = ConflictCheck(this)
        var writes = 0
        suspend fun preview() {
            check.run({ courseConflicts(table, listOf(course), emptyList(), CourseEdit.Add(draft)) }) {
                assertTrue(it)
                writes++
            }
            withTimeout(5000) { while (check.pending.isEmpty()) yield() }
        }
        preview()
        check.finish(false)
        assertEquals(0, writes)
        preview()
        check.finish(true)
        check.finish(true)
        assertEquals(1, writes)
    }
}
