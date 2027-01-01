package com.sconance.cugschedule

import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.data.*
import com.sconance.cugschedule.ui.*
import java.net.URL
import java.time.*
import org.junit.Assert.*
import org.junit.Test

class LookupTest {
    private val day = LocalDate.of(2026,8,31)
    private val term = Term("demo", day, 20)
    private val campus = Campus.FUTURE_CITY
    private val draft = CourseDraft("计算机网络",listOf(Meeting(DayOfWeek.MONDAY,1,2,setOf(1,2),"未来城校区 公教2-402")))
    private val course = Course("network",draft,schoolName=draft.name)

    @Test fun search() {
        val text = "计算机网络\n王老师\nCS101\n公教2-402"
        assertTrue(text.courseMatch("计网 402"))
        assertTrue(text.courseMatch("王老师 cs101"))
        assertFalse(text.courseMatch("计算 403"))
        assertFalse(text.courseMatch("网络计算"))
    }
    @Test fun roomNames() {
        assertEquals("田径场","未来城校区 未来城田径场".roomLabel(true))
        assertEquals("未来城校区","未来城校区".roomLabel(true))
        assertEquals("公教2-402", draft.meetings.first().room!!.roomLabel(true))
        assertEquals("未来城校区 公教2-402",draft.meetings.first().room!!.roomLabel(false))
    }
    @Test fun undoKeepsChanges() {
        val list = mutableListOf(course)
        val id = course.lessons(term,1).single().occurrenceId
        list.edit(CourseEdit.Move(course.id,id,LessonSlot(day.plusDays(9),3,4,"A")),term,campus)
        val saved = list.single()
        val restore = CourseEdit.Restore(saved,0,term,campus)
        assertTrue(list.edit(CourseEdit.Delete(course.id),term,campus) is CourseResult.Saved)
        assertTrue(list.edit(restore,term.copy(id="other"),campus) is CourseResult.Failed)
        assertTrue(list.edit(restore,term,campus) is CourseResult.Saved)
        assertTrue(list.edit(restore,term,campus) is CourseResult.Failed)
        assertEquals(saved,list.single())
        assertEquals(2,list.single().lessons(term,2).size)
        assertEquals(setOf(day.plusDays(7),day.plusDays(9)),list.single().actualLessons(term).map { it.date }.toSet())
    }
    @Test fun timelineUsesActualBellAndLunchBoundary() {
        val lesson = course.lessons(term,1).single().copy(campus = Campus.FUTURE_CITY)
        val schedule = WeekSchedule(term,1,day,Campus.NANWANGSHAN,listOf(lesson),listOf(course))
        val grid = ExamGrid(schedule, emptyList(), listOf(day))
        assertEquals(0f, grid.clockPosition(day,LocalTime.of(8,30))!!, 0.001f)
        assertEquals(4f, grid.clockPosition(day,LocalTime.NOON)!!, 0.001f)
    }

    @Test fun automaticFallbackOnly() {
        val calls = mutableListOf<UpdateSource>()
        val result = UpdateSource.AUTO.fetch { calls += it; if(it==UpdateSource.GITHUB) error("offline"); "ok" }
        assertEquals("ok",result)
        assertEquals(listOf(UpdateSource.GITHUB,UpdateSource.GITEE),calls)
        assertEquals(listOf(UpdateSource.GITEE),UpdateSource.GITEE.sites())
        assertEquals(listOf(UpdateSource.GITHUB),UpdateSource.GITHUB.sites())
    }
    @Test fun cancelIsFinal() {
        var calls = 0
        runCatching { UpdateSource.AUTO.fetch<Unit> { calls++;throw java.util.concurrent.CancellationException() } }
        assertEquals(1,calls)
    }
    @Test fun mirrorHosts() {
        assertTrue(trustedDownload(URL("https://foruda.gitee.com/attach_file/abc")))
        assertFalse(trustedDownload(URL("https://gitee.com.invalid/")))
        assertFalse(trustedDownload(URL("http://gitee.com/")))
    }
    @Test fun manifestValidation() {
        val path = "/releases/download/v1.0.0-beta.1/CUG-Schedule-v1.0.0-beta.1.apk"
        val text = """{"versionName":"1.0.0-beta.1","versionCode":22,"channel":"beta","changelog":"测试",
          "apk":{"name":"CUG-Schedule-v1.0.0-beta.1.apk","size":1536,"sha256":"${"a".repeat(64)}",
          "github":"$PROJECT_URL$path","gitee":"$MIRROR$path"}}"""
        assertEquals("v1.0.0-beta.1",mirrorRelease(text,true)?.tag)
        assertNull(mirrorRelease(text,false))
        for (bad in listOf(text.replace("1536","0"),text.replace("gitee.com","example.org"),text.replace("aaaa","xxx"))) {
            assertTrue(runCatching { mirrorRelease(bad,true) }.isFailure)
        }
    }
}
