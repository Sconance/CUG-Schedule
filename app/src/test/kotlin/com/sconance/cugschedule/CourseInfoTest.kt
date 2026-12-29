package com.sconance.cugschedule

import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.data.*
import com.sconance.cugschedule.importer.CugSource
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CourseInfoTest {
    @get:Rule val folder = TemporaryFolder()
    private fun repo() = DemoScheduleRepository(courseStore = LocalCourseStore(folder.root))
    private val target = ImportTarget.Existing("demo")
    private fun grid(credits: String) = CugSource("""{"rows":[
        {"cell":"2-1","name":"实验","teacher":"老师","time":"(1-2节)1-3周"},
        {"cell":"3-3","name":"实验","teacher":"老师","time":"(3-4节)2周","credits":"$credits",
        "code":"001A","teachingClass":"实验-01","assessment":"考查","notes":"带教材"}
    ]}""")

    @Test fun metadataOnlyUpdatesKeepIdentityAndManualChanges() = runTest {
        val r = repo()
        r.confirmImport(r.previewImport(grid("2.5学分"), target))
        val original = repo().loadWeek("demo", 1).courses.single()
        assertEquals(CourseInfo("2.5","001A","实验-01","考查","带教材"), original.details.info)
        assertEquals(2, original.details.meetings.size)
        assertEquals(4, r.previewImport(grid("2.5"), target).duplicates.size)
        assertTrue(r.previewImport(grid(""), target).revisions.isEmpty())
        val update = r.previewImport(grid("3"), target)
        assertEquals("3", update.revisions.single().after.info.credits)
        r.confirmImport(update, choice = SyncChoice(updates = setOf(original.id)))
        val changed = repo().loadWeek("demo", 1).courses.single()
        assertEquals(original.id, changed.id)
        val draft = changed.details.copy(info = changed.details.info.copy(notes = "自定义"))
        r.editCourse("demo", CourseEdit.Update(original.id, draft))
        assertTrue(r.previewImport(grid("4"), target).revisions.isEmpty())
        assertEquals("自定义", repo().loadWeek("demo", 1).courses.single().details.info.notes)
    }

    @Test fun invalidCreditsDoNotDropCourse() = runTest {
        val plan = repo().previewImport(grid("未知"), target)
        assertEquals("", plan.courses().single().info.credits)
        assertTrue(plan.warnings.isNotEmpty())
        assertFalse(CourseInfo("-1").validCredits)
        assertTrue(CourseInfo("0").validCredits)
    }
}
