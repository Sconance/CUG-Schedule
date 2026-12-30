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

    @Test fun courseSyncChecksOnlySelectedRowsAndUpdatesAgainstLinkedExams() {
        val row = ImportedLesson("实验", null, LessonSlot(monday, 1, 1, null, Campus.FUTURE_CITY))
        val plan = ImportPreview(table, false, listOf(row), emptyList(),
            listOf(ImportConflict(row, row, true)), emptyList(), listOf(course),
            revisions = listOf(Revision(course, draft, emptyList())))
        assertTrue(importExamConflicts(plan, false, SyncChoice(), listOf(exams)).isEmpty())
        assertEquals(1, importExamConflicts(plan, true, SyncChoice(), listOf(exams)).size)
        assertEquals(1, importExamConflicts(plan, false, SyncChoice(updates = setOf("c")), listOf(exams)).size)
        assertTrue(importExamConflicts(plan, true, SyncChoice(), listOf(exams.copy(targets = emptySet()))).isEmpty())
    }

    @Test fun batchExamsCheckFinalRowsAndOnlyLoadEachWeekOnce() = runTest {
        val changed = exams.copy(rows = listOf(exam("08:50-09:10"), exam("09:00-10:00", "新课")))
        var calls = 0
        val clashes = batchExamConflicts(changed, listOf(exams), listOf(table)) { _, week ->
            calls++
            WeekSchedule(term, week, monday, table.campus, listOf(lesson))
        }
        assertEquals(1, calls)
        assertEquals(3, clashes.size)
        assertTrue(batchExamConflicts(changed, listOf(changed), listOf(table)) { _, _ -> error("unchanged") }.isEmpty())
        val independent = changed.copy(targets = emptySet())
        assertEquals(1, batchExamConflicts(independent, emptyList(), emptyList()) { _, _ -> error("independent") }.size)
        assertEquals(2, batchExamConflicts(changed, listOf(independent), listOf(table)) { _, week ->
            WeekSchedule(term, week, monday, table.campus, listOf(lesson))
        }.size)
    }

    @Test fun largeScheduleKeepsCancellationsAcrossTwentyWeeks() {
        val semester = term.copy(weekCount = 20)
        val courses = List(200) { index ->
            val regular = course.copy(id = "c$index", details = course.details.copy(
                meetings = listOf(meeting.copy(weeks = (1..20).toSet()))))
            val original = regular.regularLessons(semester, index % 20 + 1).single()
            regular.copy(changes = listOf(LessonChange(original.occurrenceId, index % 20 + 1, null)))
        }
        for (number in 1..20) {
            val rows = courses.expand(semester, number)
            assertEquals(190, rows.size)
            assertEquals(190, rows.map { it.occurrenceId }.toSet().size)
        }
    }

    @Test fun highVolumeExamChecksScaleByWeek() = runTest {
        val rows = (0 until 1000).map { n ->
            val day = monday.plusDays(n / 20L)
            val hour = n % 20
            Exam(mapOf("kcmc" to "科目$n", "kssj" to "%s(%02d:00-%02d:30)".format(java.util.Locale.ROOT, day, hour, hour)))
        }
        val many = exams.copy(rows = rows)
        var calls = 0
        val conflicts = batchExamConflicts(many, emptyList(), listOf(table)) { _, week ->
            calls++
            WeekSchedule(term, week, monday.plusWeeks(week - 1L), table.campus, emptyList())
        }
        assertEquals(8, calls)
        assertTrue(conflicts.isEmpty())
    }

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
