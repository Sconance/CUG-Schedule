package com.sconance.cugschedule

import com.sconance.cugschedule.data.*
import com.sconance.cugschedule.ui.*
import com.sconance.cugschedule.contract.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class UpdatesTest {
    @Test fun betaChannelSelectsHighestPublishedVersion() {
        val entries = """[
            {"tag_name":"v0.4.0-beta.10","prerelease":true},
            {"tag_name":"v1.0.0","draft":true},
            {"tag_name":"v0.4.0-beta.2","prerelease":true},
            {"tag_name":"v0.3.1"},
            {"tag_name":"nightly","prerelease":true}
        ]"""
        assertEquals("v0.4.0-beta.10", newestBetaOrStable(entries)?.tag)
        assertEquals(true, isNewerVersion("v0.4.0", "0.4.0-beta.10"))
        assertEquals(false, isNewerVersion("v0.4.0-beta.1", "0.4.0-beta.1"))
        assertNull(parseRelease("""{"tag_name":"v0.4.0-beta.1","prerelease":true}"""))
    }

    @Test fun readSemesterAndRejectBadInput() {
        assertEquals(SemesterDefault(2, LocalDate.of(2027, 3, 1)),
            parseSemester("""{"revision":2,"startDate":"2027-03-01"}"""))
        listOf("""{"revision":0,"startDate":"2027-03-01"}""",
            """{"revision":3,"startDate":"2027-02-29"}""", "{}").forEach {
            assertTrue(runCatching { parseSemester(it) }.isFailure)
        }
    }

    @Test fun releaseNotesAndStableTagsOnly() {
        assertEquals(Release("v1.0.0", "优化课表"),
            parseRelease("""{"tag_name":"v1.0.0","body":"优化课表"}"""))
        assertNull(parseRelease("""{"tag_name":"v1.0.0","prerelease":true}"""))
        assertNull(parseRelease("""{"draft":true}"""))
        assertTrue(runCatching { parseRelease("""{"tag_name":"../other"}""") }.isFailure)
    }

    @Test fun sameNameDoesNotConsumeExtraAutomaticColors() {
        val courses = listOf("数学", "数学 ", "英语").mapIndexed { i, name ->
            Course(i.toString(), CourseDraft(name, emptyList(), teacher = i.toString()))
        }
        val colors = DisplayOptions().resolved(courses).colors
        assertEquals(colors["0"], colors["1"])
        assertNotEquals(colors["0"], colors["2"])
    }
}
