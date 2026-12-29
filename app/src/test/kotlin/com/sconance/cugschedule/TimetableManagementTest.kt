package com.sconance.cugschedule

import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.data.DemoScheduleRepository
import com.sconance.cugschedule.presentation.*
import com.sconance.cugschedule.ui.isNewerVersion
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TimetableManagementTest {
    private val start = LocalDate.of(2026,9,7)
    @Test fun configureNameAndCampusTogetherKeepsIdentityAndCourses() = runTest {
        val repo = DemoScheduleRepository()
        val previous = repo.loadWeek("demo",1).courses
        val result = repo.editTable(TableEdit.Configure("demo", start, 20, Campus.FUTURE_CITY,
            null, start, true, "新名字"))
        assertEquals(TableResult.Saved("demo"), result)
        assertEquals("新名字", repo.catalog().tables.single().name)
        assertEquals(Campus.FUTURE_CITY, repo.catalog().tables.single().campus)
        assertEquals(previous, repo.loadWeek("demo",1).courses)
    }
    @Test fun duplicateNameDoesNotApplyOtherSettings() = runTest {
        val repo = DemoScheduleRepository()
        repo.editTable(TableEdit.Create("另一张",start,20))
        val previous = repo.catalog()
        assertEquals(TableResult.Failed(TableIssue.DUPLICATE_NAME),
            repo.editTable(TableEdit.Configure("demo",start,20,Campus.FUTURE_CITY,null,start,true,"另一张")))
        assertEquals(previous,repo.catalog())
    }
    @Test fun unchangedCalibrationSurvivesRenameOutsideTerm() = runTest {
        val repo = DemoScheduleRepository()
        val date = start.plusWeeks(3)
        val first = TableEdit.Configure("demo",start,20,Campus.NANWANGSHAN,4,date,true)
        assertTrue(repo.editTable(first) is TableResult.Saved)
        val anchor = repo.catalog().tables.single().term.calibratedMonday
        assertTrue(repo.editTable(first.copy(currentWeek=null,today=start.plusWeeks(30),
            name="新学期名称",preserveCalibration=true)) is TableResult.Saved)
        assertEquals(anchor,repo.catalog().tables.single().term.calibratedMonday)
    }
    @Test fun startupRestoresExistingTableOrFallsBackToDefault() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val repo = DemoScheduleRepository()
            val second = repo.editTable(TableEdit.Create("第二张",start,20)) as TableResult.Saved
            val restored = ScheduleViewModel(repo, initialTableId=second.id) { start }
            advanceUntilIdle()
            assertEquals(second.id, restored.state.value.activeTableId)
            assertEquals("demo", repo.catalog().defaultId)
            val fallback = ScheduleViewModel(repo, initialTableId="missing") { start }
            advanceUntilIdle()
            assertEquals("demo",fallback.state.value.activeTableId)
        } finally { Dispatchers.resetMain() }
    }
    @Test fun localBuildDoesNotTreatSameReleaseAsNewer() {
        assertEquals(false,isNewerVersion("v0.1.0","0.1.0-beta.2"))
        assertEquals(true,isNewerVersion("v0.1.1","0.1.0-beta.2"))
        assertEquals(false,isNewerVersion("v0.0.9","0.1.0-beta.2"))
        assertNull(isNewerVersion("nightly","0.1.0-beta.2"))
    }
}
