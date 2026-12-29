package com.sconance.cugschedule

import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.data.*
import com.sconance.cugschedule.presentation.*
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class TimetableTest {
    @get:Rule val folder = TemporaryFolder()
    private val today = LocalDate.of(2026, 9, 14)
    private val settings = object : CatalogSettings {
        var raw: String? = null
        override fun read() = raw?.let(::decodeCatalog)
        override fun save(catalog: TimetableCatalog) { raw = catalog.encodeCatalog() }
    }
    private fun open() = DemoScheduleRepository(
        courseStore = LocalCourseStore(folder.root, true), catalogSettings = settings
    )
    private val create = TableEdit.Create(" 秋季 ", today, 16, Campus.FUTURE_CITY)

    @Before fun setup() = Dispatchers.setMain(StandardTestDispatcher())
    @After fun cleanup() = Dispatchers.resetMain()

    @Test fun legacyDataSurvivesFirstCatalogWrite() = runTest {
        val legacyCampus = object : CampusSettings {
            override fun read(timetableId: String) = Campus.FUTURE_CITY
            override fun save(timetableId: String, campus: Campus) = error("legacy write")
        }
        val legacyTerm = object : TermSettings {
            override fun read(default: Term) = default.copy(weekCount = 23).calibrate(today, 2)
            override fun save(term: Term) = error("legacy write")
        }
        val store = LocalCourseStore(folder.root, true)
        val old = DemoScheduleRepository(legacyCampus, legacyTerm, store)
        val first = old.loadWeek("demo", 1).lessons.first()
        old.editCourse("demo", CourseEdit.Cancel(first.courseId, first.occurrenceId))
        val expected = old.loadWeek("demo", 1)
        val upgraded = DemoScheduleRepository(legacyCampus, legacyTerm, store, settings)
        upgraded.editTable(TableEdit.Rename("demo", "旧课表"))
        assertEquals(expected, open().loadWeek("demo", 1))
        assertEquals("旧课表", open().catalog().tables.single().name)
    }

    @Test fun newTableIsEmptyAndRenameKeepsStableId() = runTest {
        val repo = open()
        val id = (repo.editTable(create) as TableResult.Saved).id
        assertEquals("秋季", repo.catalog().tables.last().name)
        val week = open().loadWeek(id, 1)
        assertTrue(week.courses.isEmpty())
        assertEquals(16, week.term.weekCount)
        assertEquals(Campus.FUTURE_CITY, week.campus)
        repo.editTable(TableEdit.Rename(id, "新学期"))
        assertEquals("新学期", open().catalog().tables.single { it.id == id }.name)
        assertEquals("demo", open().catalog().defaultId)
        assertEquals(3, open().loadWeek("demo", 1).courses.size)
    }

    @Test fun copyKeepsChangeLinksAndIsolatesWrites() = runTest {
        val repo = open()
        repo.setCampus("demo", Campus.FUTURE_CITY)
        repo.saveTerm(repo.term.calibrate(today, 2))
        val before = repo.loadWeek("demo", 1)
        val a = before.lessons.first()
        val b = before.lessons.last()
        val target = LessonSlot(today.plusDays(2), 5, 6, "实验楼")
        repo.editCourse("demo", CourseEdit.Move(a.courseId, a.occurrenceId, target))
        repo.editCourse("demo", CourseEdit.Cancel(b.courseId, b.occurrenceId))
        repo.editCourse("demo", CourseEdit.Extra(a.courseId, target.copy(firstPeriod = 7, lastPeriod = 8)))
        val source = repo.loadWeek("demo", 1)
        val id = (repo.editTable(TableEdit.Copy("demo", "副本")) as TableResult.Saved).id
        val copy = open().loadWeek(id, 1)
        assertEquals(source.term.calibratedMonday, copy.term.calibratedMonday)
        assertEquals(source.campus, copy.campus)
        assertEquals(2, copy.weekChanges.size)
        assertEquals(2, repo.loadWeek(id, 2).weekChanges.size)
        assertTrue(copy.courses.none { c -> source.courses.any { it.id == c.id } })
        for (record in copy.weekChanges) {
            assertNotNull(record.original)
            assertTrue(repo.editCourse(id, CourseEdit.Undo(record.course.id,
                record.change.occurrenceId)) is CourseResult.Saved)
        }
        assertEquals(2, repo.loadWeek(id, 1).lessons.size)
        repo.setCampus(id, Campus.NANWANGSHAN)
        repo.saveTerm(copy.term.copy(weekCount = 8, calibratedMonday = null))
        repo.editCourse(id, CourseEdit.Delete(copy.courses.first().id))
        assertEquals(2, open().loadWeek(id, 1).courses.size)
        assertEquals(source, open().loadWeek("demo", 1))
        repo.editTable(TableEdit.Delete(id))
        assertEquals(source, open().loadWeek("demo", 1))
        assertEquals(1, folder.root.listFiles()!!.size)
    }

    @Test fun invalidOperationsDoNotChangeCatalog() = runTest {
        val repo = open()
        val before = repo.catalog()
        val bad = listOf(
            create.copy(name = " ") to TableIssue.EMPTY_NAME,
            create.copy(weekCount = 0) to TableIssue.INVALID_WEEKS,
            TableEdit.Copy("demo", " 我的课表 ") to TableIssue.DUPLICATE_NAME,
            TableEdit.Delete("missing") to TableIssue.NOT_FOUND,
            TableEdit.SetDefault("missing") to TableIssue.NOT_FOUND
        )
        for ((operation, issue) in bad) {
            assertEquals(TableResult.Failed(issue), repo.editTable(operation))
            assertEquals(before, repo.catalog())
        }
    }

    @Test fun defaultAndCurrentAreIndependentAndEmptySurvivesRestart() = runTest {
        val vm = ScheduleViewModel(DemoScheduleRepository(catalogSettings = settings)) { today }
        advanceUntilIdle()
        fun edit(action: TableEdit) {
            vm.dispatch(ScheduleAction.EditTable(action))
            advanceUntilIdle()
        }
        edit(create)
        val id = vm.state.value.activeTableId!!
        assertNotEquals("demo", id)
        vm.dispatch(ScheduleAction.SelectTable("demo"))
        advanceUntilIdle()
        edit(TableEdit.SetDefault(id))
        assertEquals("demo", vm.state.value.activeTableId)
        val restart = ScheduleViewModel(open()) { today }
        advanceUntilIdle()
        assertEquals(id, restart.state.value.activeTableId)
        edit(TableEdit.Delete("demo"))
        assertEquals(id, vm.state.value.activeTableId)
        edit(TableEdit.Delete(id))
        assertEquals(WeekContent.NoTerms, vm.state.value.content)
        assertNull(vm.state.value.activeTableId)
        assertTrue(open().listTerms().isEmpty())
        edit(create)
        assertEquals(1, vm.state.value.catalog.tables.size)
        assertEquals(vm.state.value.activeTableId, vm.state.value.catalog.defaultId)
    }

    @Test fun deletingDefaultKeepsOtherTableSelected() = runTest {
        val vm = ScheduleViewModel(DemoScheduleRepository()) { today }
        advanceUntilIdle()
        vm.dispatch(ScheduleAction.EditTable(create))
        advanceUntilIdle()
        val id = vm.state.value.activeTableId
        vm.dispatch(ScheduleAction.EditTable(TableEdit.Copy("demo", "备份")))
        advanceUntilIdle()
        val third = vm.state.value.activeTableId
        vm.dispatch(ScheduleAction.EditTable(TableEdit.Delete("demo")))
        advanceUntilIdle()
        assertEquals(third, vm.state.value.activeTableId)
        assertEquals(id, vm.state.value.catalog.defaultId)
    }
}
