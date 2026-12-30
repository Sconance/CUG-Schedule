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
    @Test fun wallpaperAndMigratedCopySurviveRemovalOfOriginal() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val source = File(context.cacheDir, "schedule-share/wall-" + java.util.UUID.randomUUID() + ".png")
        source.parentFile!!.mkdirs()
        val image = android.graphics.Bitmap.createBitmap(32, 16, android.graphics.Bitmap.Config.ARGB_8888)
        image.eraseColor(android.graphics.Color.CYAN)
        source.outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".files", source)
        val store = com.sconance.cugschedule.data.Wallpapers(context)
        val key = store.importImage(uri)
        assertEquals(32, store.read(uri.toString()).width)
        check(source.delete())
        runBlocking {
            val frame = WallpaperCache.prepare(context, key, 3)
            assertEquals(8, frame.image.width)
            check(frame === WallpaperCache.prepare(context, key, 3))
            WallpaperCache.clear()
            assertEquals(null, WallpaperCache.peek(key, 3))
            val restored = WallpaperCache.prepare(context, key, 3)
            assertEquals(frame.hue, restored.hue)
            check(frame.image.sameAs(restored.image))
        }
        for (saved in listOf(key, uri.toString())) {
            val copy = com.sconance.cugschedule.data.Wallpapers(context).read(saved)
            assertEquals(android.graphics.Color.CYAN, copy.getPixel(0, 0))
            assertEquals(16, copy.height)
        }
    }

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
