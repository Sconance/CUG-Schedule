package com.sconance.cugschedule

import com.sconance.cugschedule.contract.*
import com.sconance.cugschedule.data.*
import com.sconance.cugschedule.presentation.*
import java.time.DayOfWeek.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CourseTest {
    @get:Rule val folder = TemporaryFolder()
    private val odd = Meeting(MONDAY, 5, 6, (2..9).teachingWeeks(WeekPattern.ODD), "A101")
    private val even = odd.copy(weeks = (2..9).teachingWeeks(WeekPattern.EVEN), room = "B202")
    private val lab = Meeting(FRIDAY, 7, 8, setOf(3, 6, 9), "实验室")
    private val draft = CourseDraft(" 地图学 ", listOf(odd, even, lab), " 李老师 ")
    private fun repository() = DemoScheduleRepository(courseStore = LocalCourseStore(folder.root))

    @Test fun persistsMultiRoomScheduleAcrossReopen() = runTest {
        val created = repository().editCourse("demo", CourseEdit.Add(draft)) as CourseResult.Saved
        val repo = repository()
        val week = repo.loadWeek("demo", 3)
        assertEquals(listOf("A101", "实验室"), week.lessons.map { it.room })
        assertEquals(2, week.lessons.map { it.occurrenceId }.distinct().size)
        assertTrue(week.lessons.all { it.courseId == created.id && it.teacher == "李老师" })
        assertEquals("地图学", week.courses.single().details.name)
        assertEquals("B202", repo.loadWeek("demo", 2).lessons.single().room)
        assertTrue(repo.loadWeek("demo", 10).lessons.isEmpty())
        assertEquals(3, repo.loadWeek("demo", 10).courses.single().details.meetings.size)
    }

    @Test fun updateReplacesAllMeetingsAndDeleteIsScoped() = runTest {
        val repo = repository()
        val id = (repo.editCourse("demo", CourseEdit.Add(draft)) as CourseResult.Saved).id
        repo.editCourse("demo", CourseEdit.Add(draft))
        assertEquals(4, repo.loadWeek("demo", 3).lessons.size)
        val update = CourseDraft("新课", listOf(lab.copy(room = " ")))
        repo.editCourse("demo", CourseEdit.Update(id, update))
        val updated = repository().loadWeek("demo", 3).lessons.single { it.courseId == id }
        assertEquals("新课", updated.name)
        assertNull(updated.room)
        assertNull(updated.teacher)
        assertEquals(CourseResult.Saved(id), repo.editCourse("demo", CourseEdit.Delete(id)))
        assertEquals(1, repository().loadWeek("demo", 3).courses.size)
        assertEquals(CourseResult.Failed(CourseIssue.NOT_FOUND), repo.editCourse("demo", CourseEdit.Delete(id)))
    }

    @Test fun invalidUpdateNeverOverwritesOriginal() = runTest {
        val repo = repository()
        val id = (repo.editCourse("demo", CourseEdit.Add(draft)) as CourseResult.Saved).id
        val before = repo.loadWeek("demo", 3)
        val invalid = listOf(
            draft.copy(name = " ") to CourseIssue.NAME,
            draft.copy(meetings = emptyList()) to CourseIssue.NO_MEETINGS,
            draft.copy(meetings = listOf(odd.copy(firstPeriod = 7))) to CourseIssue.PERIODS,
            draft.copy(meetings = listOf(odd.copy(weeks = emptySet()))) to CourseIssue.WEEKS,
            draft.copy(meetings = listOf(odd.copy(weeks = setOf(0, 21)))) to CourseIssue.WEEKS,
            draft.copy(meetings = listOf(odd, odd.copy(firstPeriod = 6))) to CourseIssue.OVERLAP
        )
        for ((bad, issue) in invalid) {
            val result = repo.editCourse("demo", CourseEdit.Update(id, bad))
            assertEquals(issue, (result as CourseResult.Failed).issue)
        }
        assertEquals(before, repository().loadWeek("demo", 3))
    }

    @Test fun rejectsFirstWeekBeforeOpeningDay() = runTest {
        val repo = repository()
        repo.saveTerm(repo.term.copy(startDate = repo.term.startDate.plusDays(2)))
        val monday = draft.copy(meetings = listOf(odd.copy(weeks = setOf(1))))
        val result = repo.editCourse("demo", CourseEdit.Add(monday))
        assertEquals(CourseResult.Failed(CourseIssue.BEFORE_START, 0), result)
        assertTrue(repo.loadWeek("demo", 1).courses.isEmpty())
    }

    @Test fun campusAndTermChangesKeepOriginalRules() = runTest {
        val repo = repository()
        val late = CourseEdit.Add(draft.copy(meetings = listOf(lab.copy(firstPeriod = 11, lastPeriod = 12))))
        assertEquals(CourseResult.Failed(CourseIssue.PERIODS, 0), repo.editCourse("demo", late))
        repo.setCampus("demo", Campus.FUTURE_CITY)
        assertTrue(repo.editCourse("demo", late) is CourseResult.Saved)
        val week = repo.loadWeek("demo", 3)
        assertEquals("20:15", week.timeOf(week.lessons.single())?.start.toString())
        repo.saveTerm(repo.term.copy(weekCount = 4))
        assertEquals(lab.weeks, repo.loadWeek("demo", 1).courses.single().details.meetings.single().weeks)
        repo.setCampus("demo", Campus.NANWANGSHAN)
        assertNull(repo.loadWeek("demo", 3).timeOf(week.lessons.single()))
    }

    @Test fun tablesAreIsolatedAndDeletedSamplesStayDeleted() = runTest {
        val store = LocalCourseStore(folder.root, showSamples = true)
        val term = DemoScheduleRepository().term
        for (course in store.read(term)) store.edit(term, Campus.NANWANGSHAN, CourseEdit.Delete(course.id))
        assertTrue(LocalCourseStore(folder.root, true).read(term).isEmpty())
        assertEquals(3, store.read(term.copy(timetableId = "other")).size)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun viewModelRefreshesSelectedWeekAndClearsResult() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val vm = ScheduleViewModel(DemoScheduleRepository())
            advanceUntilIdle()
            vm.dispatch(ScheduleAction.SelectWeek(3))
            vm.dispatch(ScheduleAction.EditCourse(CourseEdit.Add(draft)))
            advanceUntilIdle()
            val state = vm.state.value
            val id = (state.courseResult as CourseResult.Saved).id
            val week = (state.content as WeekContent.Ready).schedule
            assertEquals(3, week.week)
            assertEquals(2, week.lessons.count { it.courseId == id })
            vm.dispatch(ScheduleAction.ClearCourseResult)
            assertNull(vm.state.value.courseResult)
        } finally {
            Dispatchers.resetMain()
        }
    }
}
