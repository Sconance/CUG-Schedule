package com.sconance.cugschedule

import android.content.Context
import android.webkit.CookieManager
import com.sconance.cugschedule.data.DemoScheduleRepository
import java.io.File
import kotlinx.coroutines.runBlocking
import androidx.test.core.app.ApplicationProvider
import com.sconance.cugschedule.ui.*
import org.junit.Assert.assertEquals
import org.junit.Test

class DisplayStorageTest {
    @Test fun clearCacheRemovesWebSessionAndTemporaryExportsOnly() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("test-cache-display", 0)
        val saved = DisplayOptions(colors = mapOf("course" to 123))
        saved.save(prefs)
        val file = File(context.cacheDir, "schedule-share/test.ics")
        file.parentFile!!.mkdirs()
        file.writeText("temporary")
        val local = File(context.filesDir, "test-cache-data.json")
        local.writeText("saved")
        try {
            val manager = CookieManager.getInstance()
            val url = "https://example.invalid/"
            manager.setCookie(url, "test=active; Path=/")
            assertEquals("test=active", manager.getCookie(url))
            clearAppCache(context)
            assertEquals(null, manager.getCookie(url))
            assertEquals(false, file.exists())
            assertEquals("saved", local.readText())
            assertEquals(saved, prefs.options())
            clearAppCache(context)
        } finally {
            local.delete()
        }
    }

    @Test fun changesAndResetsOnlyMatchingCourseNames() = runBlocking {
        val first = DemoScheduleRepository().loadWeek("demo", 1).courses.first()
        val same = first.copy(id = "same", details = first.details.copy(teacher = "其他老师"))
        val initial = DisplayOptions(colors = mapOf("other" to 456))
        val courses = listOf(first, same)
        val updated = initial.withCourseColor(courses, same, 123)
        assertEquals(mapOf("other" to 456, first.id to 123, same.id to 123), updated.colors)
        assertEquals(initial, updated.withCourseColor(courses, first, null))
    }

    @Test fun reloadAndResetAreIndependentPerTable() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        fun prefs(id: String) = context.getSharedPreferences("test-display-$id", 0)
        val custom = DisplayOptions(17, 88, false, true, true, false, false,
            background = 123, colors = mapOf("a" to 456), showExams = false)
        custom.save(prefs("one"))
        DisplayOptions(photo = "content://sample").save(prefs("two"))
        assertEquals(custom, prefs("one").options())
        DisplayOptions().save(prefs("one"))
        assertEquals(DisplayOptions(), prefs("one").options())
        assertEquals("content://sample", prefs("two").options().photo)
    }
}
