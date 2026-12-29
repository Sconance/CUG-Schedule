package com.sconance.cugschedule

import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.data.DemoScheduleRepository
import com.sconance.cugschedule.data.LocalCourseStore
import com.sconance.cugschedule.importer.CugSource
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.DayOfWeek

class SchoolSyncTest {
    @get:Rule val folder = TemporaryFolder()
    private fun repo() = DemoScheduleRepository(courseStore = LocalCourseStore(folder.root))
    private val target = ImportTarget.Existing("demo")
    private fun row(name: String, teacher: String = "甲", room: String = "A",
                    time: String = "(1-2节)1-3周", day: Int = 1) =
        """{"cell":"$day-1","name":"$name","time":"$time","teacher":"$teacher","room":"$room"}"""
    private fun grid(vararg rows: String) = CugSource("""{"rows":[${rows.joinToString()}]}""")
    private val math = row("数学")
    private val lab = row("实验", day = 2)
    private val changed = row("数学", "乙", "B", "(3-4节)2-5周", 3)

    @Test fun persistsOriginUpdatesInPlaceAndDeletesOnlyExplicitSelection() = runTest {
        val initial = repo()
        initial.confirmImport(initial.previewImport(grid(math, lab), target))
        val r = repo()
        val original = r.loadWeek("demo", 1).lessons.first().courseId
        val plan = r.previewImport(grid(changed, row("新增", day = 4)), target)
        assertEquals(original, plan.revisions.single().before.id)
        assertEquals("实验", plan.missing.single().details.name)
        assertEquals(1, plan.courses().size)
        r.confirmImport(plan, choice = SyncChoice(updates = setOf(original)))
        assertEquals(3, r.loadWeek("demo", 1).courses.size)
        val lesson = r.loadWeek("demo", 5).lessons.single()
        assertEquals(original, lesson.courseId)
        assertEquals("乙", lesson.teacher)
        assertEquals("B", lesson.room)
        assertEquals(3, lesson.firstPeriod)
        assertEquals(DayOfWeek.WEDNESDAY, lesson.date.dayOfWeek)
        val again = r.previewImport(grid(changed, row("新增", day = 4)), target)
        assertTrue(again.revisions.isEmpty())
        assertEquals(7, again.duplicates.size)
        r.confirmImport(again, choice = SyncChoice(removals = setOf(again.missing.single().id)))
        assertEquals(2, repo().loadWeek("demo", 1).courses.size)
    }

    @Test fun editedAdjustedAndManualCoursesAreProtected() = runTest {
        val r = repo()
        r.confirmImport(r.previewImport(grid(math, lab), target))
        val (a, b) = r.loadWeek("demo", 1).lessons
        val edited = CourseDraft("自己改名", listOf(Meeting(DayOfWeek.FRIDAY, 3, 4, setOf(1))))
        r.editCourse("demo", CourseEdit.Update(a.courseId, edited))
        r.editCourse("demo", CourseEdit.Cancel(b.courseId, b.occurrenceId))
        r.editCourse("demo", CourseEdit.Add(edited.copy(name = "手动")))
        val plan = repo().previewImport(grid(changed, row("新课", day = 6)), target)
        assertTrue(plan.missing.isEmpty())
        assertTrue(plan.revisions.isEmpty())
        assertEquals("新课", plan.courses().single().name)
        val forged = SyncChoice(removals = setOf(b.courseId))
        assertTrue(runCatching { r.confirmImport(plan, choice = forged) }.exceptionOrNull() is ImportError)
        r.confirmImport(plan)
        assertEquals(setOf("手动", "自己改名", "新课"), r.loadWeek("demo", 1).lessons.map { it.name }.toSet())
    }

    @Test fun incompleteResultsAndUnrelatedFilesCannotRemoveCourses() = runTest {
        val r = repo()
        r.confirmImport(r.previewImport(grid(math, lab), target))
        val partial = r.previewImport(grid(changed, "{}"), target)
        assertTrue(partial.missing.isEmpty() && partial.revisions.isEmpty() && partial.lessons.isEmpty())
        val file = ScheduleSource { grid(changed).parse(it) }
        val plan = r.previewImport(file, target)
        assertTrue(plan.missing.isEmpty() && plan.revisions.isEmpty())
    }

    @Test fun legacyLinkRequiresExactMatchAndConsent() = runTest {
        val r = repo()
        r.confirmImport(r.previewImport(ScheduleSource { grid(math).parse(it) }, target))
        val plan = r.previewImport(grid(math), target)
        val id = plan.linkable.single().id
        assertTrue(r.previewImport(grid(lab), target).missing.isEmpty())
        r.confirmImport(plan, choice = SyncChoice(links = setOf(id)))
        assertEquals(id, repo().previewImport(grid(changed), target).revisions.single().before.id)
    }
}
