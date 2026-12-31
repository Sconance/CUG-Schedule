package com.sconance.cugschedule

import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.data.*
import com.sconance.cugschedule.importer.*
import com.sconance.cugschedule.ui.*
import kotlinx.coroutines.test.runTest
import java.time.*
import org.junit.Assert.*
import org.junit.Test

class PolishTest {
    private val date=LocalDate.of(2026,8,31)
    private val start=date.atTime(9,0)
    private fun exam(name:String,hour:Int)=Exam(mapOf("kcmc" to name,"kssj" to
        if(hour<0) "待定" else "$date($hour:00-${hour+1}:00)", "cdmc" to "教二", "kch" to "A001"))
    private val e=Entry(CLASS,"数学",start,start.plusHours(1),mapOf("教师" to "张老师"))
    @Test fun pauseUsesDeliveryDateAndResumes() {
        val r=Rules(mapOf(CLASS to "1","pauseStart" to date.toString(),"pauseEnd" to date.plusDays(2).toString()))
        assertFalse(r.paused(date.minusDays(1)))
        assertTrue(r.paused(date.plusDays(2)))
        assertTrue(listOf(e).planned(r,emptyMap<String,Long>()).isEmpty())
        val next=e.copy(start=start.plusDays(3),end=e.end.plusDays(3))
        assertEquals(1,listOf(next).planned(r,emptyMap<String,Long>()).size)
    }
    @Test fun identityAndMigration() {
        assertEquals(e.id,e.copy(facts=e.facts+("课程代码" to "X")).id)
        assertNotEquals(e.id,e.copy(facts=mapOf("教师" to "李老师")).id)
        assertTrue(listOf(e).planned(Rules(mapOf(CLASS to "1")),mapOf("skip/"+e.legacyId to 1L)).isEmpty())
    }
    @Test fun examFiltersAndEndBoundary() {
        val rows=listOf(exam("待排",-1),exam("计网",14),exam("高数",8))
        assertEquals(listOf("高数","计网","待排"),rows.visibleExams(start,0,"").map { it.name })
        assertEquals("高数",rows.visibleExams(start,2,"a001").single().name)
        assertEquals("计网",rows.visibleExams(start,1,"教二").single().name)
        assertEquals("待排",rows.visibleExams(start,3,"").single().name)
        assertEquals(1,rows.visibleExams(start,0,"计").size)
    }
    @Test fun archiveAndOrdering()=runTest {
        val repo=DemoScheduleRepository()
        val a=repo.catalog().defaultId!!
        val b=(repo.editTable(TableEdit.Create("历史",date,20)) as TableResult.Saved).id
        assertTrue(repo.editTable(TableEdit.Archive(a,true)) is TableResult.Failed)
        repo.editTable(TableEdit.Move(b,-1))
        assertEquals(b,repo.catalog().tables.first().id)
        repo.editTable(TableEdit.Archive(b,true))
        assertTrue(decodeCatalog(repo.catalog().encodeCatalog()).tables.first().archived)
        repo.editTable(TableEdit.Archive(b,false))
        assertFalse(repo.catalog().tables.first().archived)
        repo.editTable(TableEdit.Archive(b,true))
        repo.editTable(TableEdit.Delete(a))
        assertFalse(repo.catalog().tables.single().archived)
        assertEquals(b,repo.catalog().defaultId)
    }
    @Test fun examArchiveDoesNotLeak() {
        val book=ExamTable("期末",listOf(exam("数学",9)),setOf("a"),archived=true)
        assertTrue(listOf(book).indexByMonday("a").isEmpty())
        assertNull(listOf(book).nextExam("a",date.atStartOfDay(),WidgetStyle(null,-1,90,18)))
    }
    @Test fun touchingIntervalsAndClusters() {
        val spans=listOf(CardSpan(0f,2f),CardSpan(1f,3f),CardSpan(2f,4f),CardSpan(4f,6f))
        val folded=arrangeCards(spans,false)
        assertEquals(2,folded.size)
        assertEquals(3,folded.first().cluster.size)
        assertEquals(listOf(0,1,0,0),arrangeCards(spans,true).map { it.lane })
    }
    @Test fun detailAndChanges() {
        val a=CourseDraft("数学",listOf(Meeting(DayOfWeek.MONDAY,1,2,setOf(1),"教一")),info=CourseInfo(code="A001"))
        val c=Course("a",a)
        assertTrue(c.matchesExam(exam("高数",9)))
        val b=a.copy(meetings=listOf(a.meetings.single().copy(room="教二")))
        assertEquals(listOf("教室  教一 → 教二"),Revision(c,b,emptyList()).diffLines())
    }
    @Test fun mismatch() {
        val source=CugSource("""{"semester":"2025-1","rows":[]}""")
        assertTrue(runCatching { source.parse(Timetable("新学期",Term("a",date,20),Campus.FUTURE_CITY)) }
            .exceptionOrNull()?.message?.contains("不一致")==true)
    }
}
