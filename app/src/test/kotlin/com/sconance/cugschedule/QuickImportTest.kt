package com.sconance.cugschedule

import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.importer.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class QuickImportTest {
    private val table = Timetable("样例", Term("term", LocalDate.of(2026,8,31),20), Campus.FUTURE_CITY)

    @Test fun semesterJsonMapsWeeksAndCampusToOriginalModel() {
        val json = JSONObject("""{"kbList":[{"kcmc":"样例理论","xm":"教师甲","cdmc":"公教2-402",
            "xqmc":"未来城校区","xqj":"1","jcs":"1-2","zcd":"4-5周,7-18周","xf":"3.5","kch":"10001","jxbmc":"班1","khfsmc":"考试"}],
            "sjkList":[{"kcmc":"实践课程","qsjsz":"13-16周"}]}""")
        val parsed = quickCourseSource(json,2026,1).parse(table)
        assertEquals(14,parsed.lessons.size)
        assertEquals(LocalDate.of(2026,9,21),parsed.lessons.first().slot.date)
        assertEquals(LocalDate.of(2026,12,28),parsed.lessons.last().slot.date)
        assertEquals(1,parsed.lessons.first().slot.firstPeriod)
        assertEquals(2,parsed.lessons.first().slot.lastPeriod)
        assertEquals(Campus.FUTURE_CITY,parsed.lessons.first().slot.campus)
        assertEquals("10001",parsed.lessons.first().info.code)
        assertEquals("13-16周", parsed.pending.single().pendingWeeks)
    }

    @Test fun emptyResultNeverReplacesExistingData() {
        assertTrue(runCatching { quickCourseSource(JSONObject("""{"kbList":[]}"""),2026,1) }.exceptionOrNull() is ImportError)
        assertTrue(runCatching { quickExams(JSONObject("""{"items":[],"totalCount":0}"""),2026,1) }.exceptionOrNull() is ImportError)
    }

    @Test fun examsMapIntoSameOriginalFieldsWithoutIdentityData() {
        val data = JSONObject("""{"totalCount":1,"items":[{"kcmc":"示例课程","kssj":"2026-12-31 (19:00-21:00)",
          "cdmc":"公教1-220","zwh":"22","ksfs":"笔试","xh_id":"must-not-store"}]}""")
        val exam = quickExams(data,2026,1).single()
        assertEquals("示例课程",exam.name)
        assertEquals("22",exam.fields["zwh"])
        assertEquals("2026-2027 学年第 1 学期",exam.term)
        assertFalse(exam.fields.containsKey("xh_id"))
        assertTrue(runCatching { quickExams(data.put("totalCount",2),2026,1) }.exceptionOrNull() is ImportError)
    }

    @Test fun onlyAuthenticatedAcademicOriginIsEligible() {
        assertTrue(academicPage("https://jwgl.cug.edu.cn/jwglxt/xtgl/index_initMenu.html"))
        assertFalse(academicPage("https://i.cug.edu.cn/"))
        assertFalse(academicPage("https://jwgl.cug.edu.cn/jwglxt/xtgl/login_slogin.html"))
        assertFalse(academicPage("https://jwgl.cug.edu.cn.example.org/jwglxt/schedule/week"))
        assertTrue(runCatching { quickRequest(QuickKind.EXAMS,2026,1,"//evil.example/x","key") }.isFailure)
    }

    @Test fun practiceAlonePersistsAndLaterBecomesScheduled() = kotlinx.coroutines.test.runTest {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        try {
            fun repo() = com.sconance.cugschedule.data.DemoScheduleRepository(
                courseStore = com.sconance.cugschedule.data.LocalCourseStore(dir))
            val target = ImportTarget.Existing("demo")
            fun source(extra: String) = quickCourseSource(JSONObject("""{"kbList":[],"sjkList":[
                {"kcmc":"实习","qsjsz":"13-16周","xf":"2","xm":"老师","kch":"321","jxbmc":"甲"$extra}]}"""), 2026, 1)
            val r = repo()
            val first = r.previewImport(source(""), target)
            assertEquals("13-16周", first.courses().single().pendingWeeks)
            r.confirmImport(first)
            val reopened = repo()
            val week = reopened.loadWeek("demo", 13)
            assertTrue(week.lessons.isEmpty())
            val course = week.courses.single()
            assertEquals("2", course.details.info.credits)
            assertTrue(reopened.previewImport(source(""), target).courses().isEmpty())
            val plan = reopened.previewImport(source(""","xqj":"1","jcs":"1-2""""), target)
            assertEquals(course.id, plan.revisions.single().before.id)
            reopened.confirmImport(plan, choice = SyncChoice(updates = setOf(course.id)))
            assertEquals(course.id, repo().loadWeek("demo", 13).lessons.single().courseId)
            assertTrue(repo().previewImport(source(""), target).missing.isEmpty())
        } finally { dir.deleteRecursively() }
    }

    @Test fun followsSecondSemesterAndRejectsWrongTarget() {
        val data = JSONObject("""{"kbList":[{"kcmc":"高数","xqj":"2","jcs":"1-2","zcd":"1周"}]}""")
        val source = quickCourseSource(data, 2026, 2)
        assertTrue(runCatching { source.parse(table) }.exceptionOrNull() is ImportError)
        assertEquals(LocalDate.of(2027, 3, 2), source.parse(table.copy(
            term = Term("spring", LocalDate.of(2027, 3, 1), 20))).lessons.single().slot.date)
    }
}
