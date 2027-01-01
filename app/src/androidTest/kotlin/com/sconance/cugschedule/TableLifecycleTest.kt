package com.sconance.cugschedule

import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import androidx.core.content.edit
import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.data.*
import com.sconance.cugschedule.importer.*
import com.sconance.cugschedule.ui.*
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class TableLifecycleTest {
    @Test fun copyRemapsColorsAndDeletionDetachesOnlyTheDeletedTable() = runBlocking {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val prefix = "table-test-${UUID.randomUUID()}-"
        val names = mutableSetOf<String>()
        val root = File(base.cacheDir, prefix)
        val context = object : ContextWrapper(base) {
            override fun getApplicationContext(): Context = this
            override fun getDataDir() = root
            override fun getNoBackupFilesDir() = File(root, "no_backup").apply { mkdirs() }
            override fun getSharedPreferences(name: String, mode: Int) =
                base.getSharedPreferences(prefix + name.also { names.add(it) }, mode)
            override fun deleteSharedPreferences(name: String) = base.deleteSharedPreferences(prefix + name)
        }
        try {
            assertNotEquals(base.noBackupFilesDir.canonicalPath, context.noBackupFilesDir.canonicalPath)
            val store = LocalCatalogSettings(context, true)
            val repo = DemoScheduleRepository(catalogSettings = store)
            fun prefs(id: String) = context.getSharedPreferences("display-$id", 0)
            val original = DisplayOptions(font = 17, height = 92, background = 42,
                photo = "content://test/photo", colors = mapOf("a" to 111, "c" to 222), weekends = false)
            original.save(prefs("demo"))
            val ghost = UUID.randomUUID().toString()
            val sibling = UUID.randomUUID().toString()
            val other = Timetable("另一个目录", Term(sibling, repo.term.startDate, 20), Campus.FUTURE_CITY)
            LocalCatalogSettings(context, false).save(TimetableCatalog(listOf(other), sibling))
            for (id in listOf(ghost, sibling)) {
                File(root, "shared_prefs/display-$id.xml").apply { parentFile!!.mkdirs(); createNewFile() }
                prefs(id).edit { putBoolean("test", true) }
            }
            val book = ExamBook(context)
            val exam = Exam(examFields.keys.associateWith { if (it == "kssj") "2026-09-08(10:15-11:50)" else "样例" })
            val examTable = ExamTable("期末", emptyList(), setOf("demo", ghost, sibling)).changeExam(null, exam)
            book.save(examTable)
            repo.listTerms()
            assertTrue(prefs(ghost).all.isEmpty())
            assertTrue(prefs(sibling).contains("test"))
            val cleaned = examTable.copy(targets = setOf("demo", sibling))
            assertEquals(cleaned, book.read(emptyList()).single())
            val id = (repo.editTable(TableEdit.Copy("demo", "副本")) as TableResult.Saved).id
            val copied = repo.loadWeek(id, 1).courses
            assertEquals(original.copy(colors = mapOf(copied[0].id to 111, copied[2].id to 222)), prefs(id).options())
            assertEquals(cleaned, book.read(emptyList()).single())
            book.save(cleaned.copy(targets = cleaned.targets + id))
            DisplayOptions(font = 10).save(prefs(id))
            assertEquals(original, prefs("demo").options())
            assertTrue(repo.editTable(TableEdit.Delete(id)) is TableResult.Saved)
            assertTrue(prefs(id).all.isEmpty())
            assertEquals(original, prefs("demo").options())
            assertEquals(cleaned, book.read(emptyList()).single())
            assertTrue(repo.editTable(TableEdit.Delete("demo")) is TableResult.Saved)
            assertEquals(cleaned.copy(targets = setOf(sibling)), book.read(emptyList()).single())
            assertTrue(prefs("demo").all.isEmpty())
        } finally {
            names.forEach { context.deleteSharedPreferences(it) }
            root.deleteRecursively()
        }
    }
}
