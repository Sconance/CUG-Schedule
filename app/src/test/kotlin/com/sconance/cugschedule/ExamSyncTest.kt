package com.sconance.cugschedule

import com.sconance.cugschedule.data.*
import com.sconance.cugschedule.importer.*
import org.junit.Assert.*
import org.junit.Test

class ExamSyncTest {
    private val math = Exam(examFields.keys.associateWith { key ->
        mapOf("xnmc" to "2026", "xqmmc" to "1", "kcmc" to "数学", "kch" to "001",
            "kssj" to "待定", "cdmc" to "A", "zwh" to "01")[key].orEmpty()
    })
    private val next = Exam(math.fields + mapOf("kssj" to "2026-10-07(08:00-10:00)", "cdmc" to "B", "zwh" to "02"))
    private val lab = Exam(math.fields + mapOf("kch" to "002", "kcmc" to "实验"))
    private val table = ExamTable("期末", listOf(math), emptySet())

    @Test fun onlySelectedChangesAreAppliedAndMissingRowsRemain() {
        val plan = table.compareExams(listOf(next, next, lab))
        assertEquals(listOf("kssj", "cdmc", "zwh"), plan.updates.single().changes)
        assertEquals(setOf(math, lab), plan.merge(table, emptySet()).toSet())
        val updated = table.copy(rows = plan.merge(table, setOf(math)))
        assertEquals(setOf(next, lab), updated.rows.toSet())
        val repeated = updated.compareExams(listOf(next))
        assertEquals(1, repeated.duplicates)
        assertEquals(updated.rows, repeated.merge(updated, emptySet()))
    }

    @Test fun protectAddedAndRenamedExams() {
        val renamed = Exam(math.fields + mapOf("kcmc" to "本地", "kch" to "009"))
        val local = table.copy(rows = listOf(renamed, lab), manual = mapOf(renamed to math, lab to lab))
        val plan = local.compareExams(listOf(next, Exam(lab.fields + ("zwh" to "07"))))
        assertEquals(2, plan.updates.count { it.locked })
        assertEquals(local.rows.toSet(), plan.merge(local, local.rows.toSet()).toSet())
    }

    @Test fun equivalentTimeFormatsAreDuplicates() {
        val other = Exam(next.fields + ("kssj" to "2026-10-07 8:00至10:00"))
        val local = table.copy(rows = listOf(next))
        assertEquals(listOf(next), listOf(next, other).distinctSessions())
        assertEquals(1, local.compareExams(listOf(other)).duplicates)
    }

    @Test fun ambiguousSittingsAndDifferentTermsCannotOverwrite() {
        val multi = table.copy(rows = listOf(math, next))
        val moved = Exam(next.fields + ("kssj" to "2026-10-08(09:00-10:00)"))
        val seat = Exam(next.fields + ("zwh" to "12"))
        assertEquals(next, multi.compareExams(listOf(seat)).updates.single().before)
        assertEquals(listOf(moved), multi.compareExams(listOf(moved)).ambiguous)
        assertEquals(next, multi.compareExams(listOf(math, moved)).updates.single().before)
        assertTrue(runCatching { table.compareExams(listOf(Exam(math.fields + ("xqmmc" to "2")))) }.isFailure)
    }
}
