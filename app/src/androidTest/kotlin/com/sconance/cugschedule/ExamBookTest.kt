package com.sconance.cugschedule

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.data.*
import com.sconance.cugschedule.importer.*
import java.time.LocalDate
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class ExamBookTest {
    @Test fun manualEntryRescheduleAndRemoveLastExam() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val book = ExamBook(context)
        val id = UUID.randomUUID().toString()
        val table = ExamTable("测试手动", emptyList(), setOf(id))
        val monday = LocalDate.of(2026, 9, 7)
        val exam = Exam(examFields.keys.associateWith { if (it == "kssj") "2026-09-08(10:15-11:50)" else "示例" })
        fun read() = book.read(emptyList()).single { it.id == table.id }
        try {
            book.save(table.changeExam(null, exam))
            assertEquals(listOf(exam), listOf(read()).forWeek(id, monday))
            assertTrue(runCatching { read().changeExam(null, exam) }.isFailure)
            val moved = Exam(exam.fields + mapOf("kssj" to "2026-09-15(14:00-15:20)", "zwh" to "03"))
            book.save(read().changeExam(exam, moved))
            val protectedPlan = read().compareExams(listOf(exam))
            assertTrue(protectedPlan.updates.single().locked)
            assertEquals(listOf(moved), protectedPlan.merge(read(), setOf(moved)))
            assertTrue(listOf(read()).forWeek(id, monday).isEmpty())
            assertEquals(moved, listOf(read()).forWeek(id, monday.plusWeeks(1)).single())
            book.save(read().changeExam(moved, null))
            assertEquals(table, read())
            book.save(read().changeExam(null, exam))
            assertEquals(exam, read().rows.single())
        } finally { book.remove(table.id) }
    }

    @Test fun migrationBindingAndRemoval() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val monday = LocalDate.of(2026, 9, 7)
        val id = UUID.randomUUID().toString()
        val table = Timetable("测试", Term(id, monday, 20), Campus.FUTURE_CITY)
        val tables = listOf(table)
        val exam = Exam(examFields.keys.associateWith { if (it == "kssj") "2026-09-09(09:30-11:00)" else "样例" })
        val legacy = context.getSharedPreferences("exams-$id", 0)
        legacy.edit().putString("data", encodeExams(listOf(exam))).apply()
        val book = ExamBook(context)
        val original = book.read(tables).single { id in it.targets }
        val second = ExamTable("独立", listOf(exam), emptySet())
        book.save(second)
        book.save(original.copy(name = "期末", targets = setOf(id, "other-$id")))
        val entries = ExamBook(context).read(tables)
        assertEquals(listOf(exam), entries.forWeek(id, monday))
        assertEquals(listOf(exam), entries.forWeek("other-$id", monday))
        assertTrue(entries.forWeek(id, monday.plusWeeks(1)).isEmpty())
        book.save(original.copy(targets = setOf("other-$id")))
        assertTrue(book.read(tables).forWeek(id, monday).isEmpty())
        book.remove(original.id)
        assertFalse(book.read(tables).any { it.id == original.id })
        assertTrue(second in book.read(tables))
        book.remove(second.id)
        legacy.edit().clear().apply()
    }
}
