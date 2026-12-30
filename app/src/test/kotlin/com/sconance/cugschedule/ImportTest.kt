package com.sconance.cugschedule

import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.data.DemoScheduleRepository
import com.sconance.cugschedule.data.LocalCourseStore
import com.sconance.cugschedule.importer.*
import java.time.LocalDate
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ImportTest {
    @Test fun upgradePortalLinksWithoutChangingEncodedParameters() {
        val suffix = "/jwglxt/?service=http%3A%2F%2Fa&x=1+2#tab"
        assertEquals("https://jwgl.cug.edu.cn$suffix", upgradeSchoolLink("http://jwgl.cug.edu.cn:80$suffix"))
        assertEquals("https://i.cug.edu.cn/", upgradeSchoolLink("http://i.cug.edu.cn/"))
        for (link in listOf("http://jwgl.cug.edu.cn.example.org", "http://x@i.cug.edu.cn",
            "http://i.cug.edu.cn:8080", "javascript:void(0)", "https://i.cug.edu.cn/")) {
            assertNull(upgradeSchoolLink(link))
        }
    }

    @get:Rule val folder = TemporaryFolder()
    private val repo by lazy { DemoScheduleRepository(courseStore = LocalCourseStore(folder.root, true)) }
    private val start = LocalDate.of(2026, 9, 7)
    private val new = ImportTarget.New(TableEdit.Create("测试学期", start, 20, Campus.FUTURE_CITY))
    private val existing = ImportTarget.Existing("demo")
    private val grid = CugSource("""{"other":true,"rows":[
        {"cell":"2-1","name":"【调】示例理论 *","time":"(1-2节)1-3周(单),4-6周(双),7-9周","teacher":"甲","room":"未来城校区 A101"},
        {"cell":"2-1","name":"示例理论*","time":"(1-2节)第2周","teacher":"乙","room":"未来城校区 A102"},
        {"cell":"2-1","name":"示例理论*","time":"(1-2节)第5周","teacher":"甲","room":"未来城校区 A103"},
        {"cell":"3-1","name":"待定","time":"(1-2节)第1周","pending":true}
    ]}""")
    private fun calendar(vararg events: String) = IcsSource(
        "BEGIN:VCALENDAR\r\n" + events.joinToString("") {
            "BEGIN:VEVENT\r\n" + it.trimIndent() + "\r\nEND:VEVENT\r\n"
        } + "END:VCALENDAR"
    )

    @Test fun gridPreviewHasNoSideEffectsThenReimportIsIdempotent() = runTest {
        val plan = repo.previewImport(grid, new)
        assertEquals(1, repo.catalog().tables.size)
        assertEquals(9, plan.lessons.size)
        assertEquals(2, plan.courses().size)
        assertEquals(2, plan.warnings.size)
        assertTrue(plan.conflicts.isEmpty())
        val id = repo.confirmImport(plan)
        assertEquals("A103", repo.loadWeek(id, 5).lessons.single().room)
        assertEquals("乙", repo.loadWeek(id, 2).lessons.single().teacher)
        assertEquals("示例理论", repo.loadWeek(id, 3).lessons.single().name)
        val again = repo.previewImport(grid, ImportTarget.Existing(id))
        assertEquals(9, again.duplicates.size)
        assertTrue(again.lessons.isEmpty())
        assertTrue(runCatching { repo.confirmImport(again) }.exceptionOrNull() is ImportError)
        assertEquals("demo", repo.catalog().defaultId)
    }

    @Test fun calendarRecurrenceExceptionsAndFolding() = runTest {
        val source = calendar("""
            UID:lab
            SUMMARY:实验
             课程
            DTSTART:20260907T003000Z
            DTEND:20260907T020500Z
            RRULE:FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,WE;COUNT=5
            EXDATE;TZID=Asia/Shanghai:20260909T083000
            LOCATION:A\,B
            DESCRIPTION:教师：甲
        """, """
            UID:lab
            RECURRENCE-ID:20260921T003000Z
            DTSTART;TZID=Asia/Shanghai:20260922T140000
            DURATION:PT95M
            SUMMARY:实验课程
        """)
        val rows = repo.previewImport(source, new).lessons
        assertEquals(listOf(7, 22, 23, 5), rows.map { it.slot.date.dayOfMonth })
        assertEquals(5, rows[1].slot.firstPeriod)
        assertEquals("A,B", rows.first().slot.room)
        assertEquals("甲", rows.first().teacher)
        assertEquals("实验课程", rows.first().name)
    }

    @Test fun calendarChecksSeasonAndIgnoredEvents() = runTest {
        val plan = repo.previewImport(calendar("""
            SUMMARY:夏季
            DTSTART:20260924T143000
            DTEND:20260924T160500
            RRULE:FREQ=WEEKLY;UNTIL=20261001
        """, """
            SUMMARY:全天
            DTSTART;VALUE=DATE:20260910
        """, """
            SUMMARY:取消
            STATUS:CANCELLED
        """), existing)
        assertEquals(1, plan.warnings.size)
        assertEquals(2, plan.lessons.size)
        assertEquals(5, plan.lessons.first().slot.firstPeriod)
        assertEquals("14:30", plan.lessons.last().slot.fixed?.start.toString())
    }

    @Test fun checksExistingAndInternalConflictsAndKeepsOldCourses() = runTest {
        val source = CugSource("""{"rows":[
            {"cell":"1-1","name":"甲","time":"(1-2节)1-2周"},
            {"cell":"3-3","name":"乙","time":"(3-4节)第2周"},
            {"cell":"3-4","name":"丙","time":"(4-5节)第2周"}
        ]}""")
        val plan = repo.previewImport(source, existing)
        assertEquals(2, plan.conflicts.count { it.otherIsExisting })
        assertEquals(1, plan.conflicts.count { !it.otherIsExisting })
        assertEquals(1, plan.selected().size)
        assertEquals(4, plan.selected(true).size)
        repo.confirmImport(plan)
        assertEquals(4, repo.loadWeek("demo", 1).courses.size)
        assertEquals(2, repo.loadWeek("demo", 1).lessons.size)
        val next = repo.previewImport(source, existing)
        val revision = next.revisions.single()
        assertEquals("甲", revision.before.details.name)
        val choice = SyncChoice(updates = setOf(revision.before.id))
        assertTrue(runCatching { repo.confirmImport(next, false, choice) }.exceptionOrNull() is ImportError)
        repo.confirmImport(next, true, choice)
        assertEquals(1, repo.loadWeek("demo", 1).courses.count { it.details.name == "甲" })
        assertEquals(3, repo.loadWeek("demo", 1).lessons.size)
    }

    @Test fun stalePlanDoesNotOverwriteEditsOrRestoreCancelledCourse() = runTest {
        val plan = repo.previewImport(grid, existing)
        val lesson = repo.loadWeek("demo", 1).lessons.first()
        repo.editCourse("demo", CourseEdit.Cancel(lesson.courseId, lesson.occurrenceId))
        assertTrue(runCatching { repo.confirmImport(plan) }.exceptionOrNull() is ImportError)
        val duplicate = ScheduleSource { ParsedSchedule(
            listOf(ImportedLesson(lesson.name, lesson.teacher, lesson.slot())), emptyList()
        ) }
        assertEquals(1, repo.previewImport(duplicate, existing).duplicates.size)
        assertEquals(1, repo.loadWeek("demo", 1).weekChanges.size)
    }

    @Test fun rejectsUntrustedNavigationAndInvalidFiles() = runTest {
        assertEquals("jwgl.cug.edu.cn", schoolHost("https://jwgl.cug.edu.cn/"))
        assertNull(schoolHost("https://jwgl.cug.edu.cn.example.org/"))
        assertNull(schoolHost("http://jwgl.cug.edu.cn/"))
        assertNull(schoolHost("https://evil.example@jwgl.cug.edu.cn/"))
        assertTrue(runCatching { repo.previewImport(IcsSource("bad"), new) }.exceptionOrNull() is ImportError)
        assertEquals(1, repo.catalog().tables.size)
    }
}
