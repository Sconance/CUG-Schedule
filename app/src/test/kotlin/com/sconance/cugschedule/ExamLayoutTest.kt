package com.sconance.cugschedule

import com.sconance.cugschedule.contract.Term
import com.sconance.cugschedule.importer.Exam
import com.sconance.cugschedule.importer.examFields
import com.sconance.cugschedule.importer.timed
import com.sconance.cugschedule.ui.*
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.*
import org.junit.Test

class ExamLayoutTest {
    private fun exam(dateTime: String, name: String = "示例考试") =
        Exam(mapOf("kssj" to dateTime, "kcmc" to name, "cdmc" to "A101", "zwh" to "12", "ksbz" to "备注"))
    @Test fun columnSelectionOnlyDisplaysSelectedValidFieldsInStableOrder() {
        val chosen = setOf("zwh","cdmc","kcmc","kssj","unknown")
        assertEquals(listOf("kcmc","kssj","cdmc","zwh"), selectedExamColumns(chosen))
        assertEquals(listOf("ksbz"), selectedExamColumns(setOf("ksbz")))
        assertEquals(essentialExamColumns, selectedExamColumns(emptySet()).toSet())
        assertEquals(examFields.keys, selectedExamColumns(examFields.keys).toSet())
    }
    @Test fun completeWeekRangeIncludesEmptyWeeksAndSemesterBounds() {
        val monday=LocalDate.of(2026,9,7)
        val term=Term("demo",monday,20)
        val rows=listOf(exam("2026-12-29(09:00-11:00)"),exam("2027-02-02(14:30-16:30)"))
        val range=examWeekRange(rows,term,monday.plusWeeks(4))
        assertEquals(monday,range.first)
        assertEquals(LocalDate.of(2027,2,1),range.last)
        assertEquals(monday.plusWeeks(4),range.initial(monday.plusWeeks(4)))
        assertEquals(monday,examWeekRange(emptyList(),term,monday).first)
        assertEquals(monday.plusWeeks(19),examWeekRange(emptyList(),term,monday).last)
    }
    @Test fun independentWeeksIncludeGapsAndUnscheduledRowsRemainUnscheduled() {
        val rows=listOf(exam("2026-12-01(09:00-11:00)"),exam("2026-12-29(14:00-16:00)"),exam("待定"))
        val range=examWeekRange(rows,null,LocalDate.of(2026,12,14))
        assertEquals(LocalDate.of(2026,11,30),range.first)
        assertEquals(LocalDate.of(2026,12,28),range.last)
        assertEquals(LocalDate.of(2026,12,14),range.initial(LocalDate.of(2026,12,14)))
        assertEquals(2,examWeeks(rows).size)
    }
    @Test fun fullDailyAxisDoesNotShrinkToExamHours() {
        val rows=listOf(exam("2026-12-29(09:00-11:00)").timed()!!)
        val axis=examAxis(rows)
        assertEquals(8,axis.firstHour)
        assertEquals(22,axis.lastHour)
        assertEquals(14,axis.hours)
        assertEquals(1f,axis.offset(LocalTime.of(9,0)),.001f)
        assertEquals(axis,examAxis(emptyList()))
        val extended=examAxis(listOf(exam("2026-12-29(06:30-23:30)").timed()!!))
        assertEquals(6,extended.firstHour)
        assertEquals(24,extended.lastHour)
    }
    @Test fun overlapsGroupButAdjacentExamsRemainSeparate() {
        val rows=listOf(exam("2026-12-29(09:00-11:00)","A"),exam("2026-12-29(10:00-12:00)","B"),
            exam("2026-12-29(12:00-13:00)","C")).map { it.timed()!! }
        val groups=overlappingExamGroups(rows)
        assertEquals(listOf(2,1),groups.map { it.size })
        assertEquals(listOf("A","B","C"),groups.flatten().map { it.exam.name })
    }
}
