package com.sconance.cugschedule

import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.data.ExamTable
import com.sconance.cugschedule.importer.Exam
import java.time.*
import org.junit.Assert.*
import org.junit.Test

class ReminderTest {
    private val time=LocalDateTime.of(2027,1,2,8,30)
    private val first=Entry(EXAM,"离散",time,time.plusHours(2),emptyMap())
    private val second=first.copy(name="计网",start=time.plusDays(2),end=time.plusDays(2).plusHours(2))
    private val all=listOf(second,first)
    private val rules=Rules(mapOf(TIMER to "1",CLASS to "1",EXAM to "1"))
    @Test fun disabledByDefault() {
        val off=Rules(emptyMap())
        assertFalse(off.enabled)
        assertTrue(all.alerts(off).isEmpty())
        assertNull(all.countdown(off,first.end))
    }
    @Test fun boundaryAndDismiss() {
        assertNull(all.countdown(rules,time.minusMinutes(30)))
        assertNull(all.countdown(rules,time))
        assertEquals(second,all.countdown(rules,first.end))
        assertNull(all.countdown(rules,second.start))
        assertNull(all.countdown(rules,second.end))
        assertNull(all.countdown(Rules(rules.values+("dismiss" to second.id)),first.end))
        val manual=Rules(rules.values+mapOf("before" to "1","until" to "2027-01-03"))
        assertEquals(first,all.countdown(manual,time.minusDays(1)))
        assertNull(all.countdown(manual,first.end))
    }
    @Test fun urgency() {
        assertEquals("",second.phrase(time,rules))
        val funRules=Rules(rules.values+mapOf("fun" to "1","phrase3" to "加油"))
        assertEquals("加油",second.phrase(second.start.minusMinutes(60),funRules))
        thresholds.dropLast(1).forEachIndexed { i,m->assertEquals(phrases[i],second.phrase(second.start.minusMinutes(m),funRules)) }
    }
    @Test fun offsetsAndDuplicates() {
        val e=first.copy(kind=CLASS,override="a")
        assertEquals(3,listOf(first,first).alerts(rules).size)
        assertEquals(time.minusDays(1),all.alerts(rules).first().at)
        assertEquals(1,listOf(e,e.copy(override="b")).alerts(rules).size)
        assertEquals(0,listOf(e).alerts(Rules(rules.values+("a" to "off"))).size)
        assertEquals(listOf(time.minusMinutes(25),time),listOf(e).alerts(Rules(rules.values+("a" to "0,25,25,-1,20000"))).map { it.at })
    }
    @Test fun emptyFieldsAndTimes() {
        assertEquals("离散 · 08:30",render("[课程名称] · [教师] · [开始时间]\n[考场] · [座位号]",first.fields(time)))
        assertEquals("1天2小时30分钟",left(time,time.plusMinutes(1590)))
    }
    @Test fun examFields() {
        val row=Exam(mapOf("kcmc" to "高数","kssj" to "2027-01-02(08:30-10:30)","zwh" to "18"))
        val events=ExamTable("期末",listOf(row,Exam(row.fields+("kssj" to "待定"))),emptySet()).events()
        assertEquals("18",events.single().facts["座位号"])
        assertEquals(time,events.single().start)
    }
    @Test fun widgetAndCampus() {
        val day=time.toLocalDate()
        val lesson=Lesson("x","y","高数",day,1,2,null,null,Campus.FUTURE_CITY)
        val fixed=lesson.copy(fixed=ClassTime(LocalTime.NOON,LocalTime.of(13,0)))
        val week=WeekSchedule(Term("a",day,3),1,day.with(DayOfWeek.MONDAY),Campus.NANWANGSHAN,listOf(fixed,lesson))
        assertEquals(time,lesson.entry(week)!!.start)
        assertEquals(day.atTime(12,0),fixed.entry(week)!!.start)
        assertEquals(lesson,week.widgetLessons(WidgetKind.NEXT,time).first())
        assertEquals(fixed,week.widgetLessons(WidgetKind.NEXT,time.plusHours(3)).single())
        assertTrue(week.widgetLessons(WidgetKind.NEXT,day.atTime(13,0)).isEmpty())
    }

    @Test fun lateDelivery() {
        val early=Alert(first,time.minusMinutes(5))
        assertFalse(early.timely(time))
        assertTrue(early.timely(time.minusSeconds(1)))
        assertTrue(Alert(first,time).timely(time.plusSeconds(20)))
        assertFalse(Alert(first,time).timely(time.plusMinutes(2)))
        assertFalse(Alert(first,time.minusMinutes(30)).timely(time.minusMinutes(10)))
    }
    @Test fun delayedAndIgnored() {
        val delayed=time.minusMinutes(15).millis()
        val history=mapOf("later/"+first.id to delayed)
        val planned=listOf(first).planned(rules,history)
        assertEquals(time.minusMinutes(15),planned.single().at)
        assertTrue(listOf(first).planned(rules,history+("skip/"+first.id to 1L)).isEmpty())
        assertTrue(listOf(first).planned(rules,history+(planned.single().key to 1L)).isEmpty())
        assertEquals(first.id,first.copy(facts=mapOf("考场" to "更新")).id)
    }
    @Test fun seasonalLimit() {
        assertNull(all.countdown(Rules(rules.values+("limit" to "1")),first.end))
        assertNull(listOf(first.copy(source="old"),second).countdown(rules,first.end))
        val old=first.copy(start=time.minusMonths(4),end=first.end.minusMonths(4))
        assertNull(listOf(old,second).countdown(rules,time))
        assertEquals(second,all.countdown(rules,second.start.minusHours(1)))
    }
    @Test fun sourcesAndTemplate() {
        assertFalse("a" in Rules(mapOf("tables" to "-")).scope("tables","a"))
        assertEquals(setOf("a"),Rules(emptyMap()).scope("tables","a"))
        assertEquals("10:00",render("[空]–[结束] · [空]",mapOf("结束" to "10:00")))
        val text="自定义[课程名称] · [教师]\n[日期]"
        assertEquals(text,com.sconance.cugschedule.ui.pieces(text).joinToString(""))
    }
    @Test fun independentWidget() {
        val row=Exam(mapOf("kcmc" to "高数","kssj" to "2027-01-02(08:30-10:30)"))
        val books=listOf(ExamTable("期末",listOf(row),emptySet(),"one"))
        val style=WidgetStyle(null,-1,95,18)
        assertNull(books.nextExam("a",time.minusMinutes(5),style))
        assertEquals("高数",books.nextExam(null,time.minusMinutes(5),style.copy(books=setOf("one")))?.name)
    }

    @Test fun nextAcrossVacation() {
        val day=LocalDate.of(2026,8,31)
        val t=Term("gap",day,19)
        val course=Course("x",CourseDraft("地质",listOf(Meeting(DayOfWeek.MONDAY,1,2,setOf(12)))))
        val w=WeekSchedule(t,1,day,Campus.FUTURE_CITY,emptyList(),listOf(course))
        assertEquals(12,w.following(WidgetKind.NEXT,WidgetStyle(null,-1,88,12),day.atStartOfDay())?.week)
    }
}
